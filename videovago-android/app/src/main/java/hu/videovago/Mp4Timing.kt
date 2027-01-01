package hu.videovago

import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Makes the picture track of a finished MP4 start at zero without an edit list.
 *
 * With B-frames MediaMuxer stores the pictures late and adds an edit list that says where to
 * start. ExoPlayer based players (many gallery apps) jump to the NEXT keyframe if that point
 * doesn't land exactly on one: the beginning is skipped, or everything if there is no other
 * keyframe. So the shift goes into the composition offsets and the edit list is dropped.
 * Only numbers in the index change, in place; the coded pictures are not touched.
 */
object Mp4Timing {
    private class Box(val type: String, val start: Int, val body: Int, val end: Int)

    /**
     * @property skipped pictures an ExoPlayer based player would leave out at the beginning
     * @property changed whether the index needs (or got) a correction
     */
    class Report(val changed: Boolean, val skipped: Int, val pictures: Int, val text: String, val emptySound: Boolean = false)

    /** Looks at the index, and corrects it unless [dryRun]. */
    fun fix(fd: FileDescriptor, dryRun: Boolean = false): Report {
        val inp = FileInputStream(fd).channel
        val size = inp.size()
        var pos = 0L
        while (pos + 8 <= size) {
            val h = read(inp, pos, minOf(16L, size - pos).toInt())
            var len = h.getInt(0).toLong() and 0xffffffffL
            if (len == 1L && h.limit() == 16) len = h.getLong(8)
            if (len == 0L) len = size - pos
            if (len < 8 || pos + len > size) return nothing("unreadable box at $pos")
            if (h.getInt(4) == 0x6d6f6f76) {        // moov
                if (len > 256L * 1024 * 1024) return nothing("index too large")
                val moov = read(inp, pos, len.toInt())
                val before = moov.array().copyOf()
                val tracks = runCatching { tracks(moov) }.getOrDefault(emptyList())
                val (skipped, pictures, text) = fixMoov(moov)
                val changed = !before.contentEquals(moov.array())
                if (changed && !dryRun) write(FileOutputStream(fd).channel, moov, pos)
                return Report(changed, skipped, pictures, "$text, tracks $tracks", tracks.any { it.startsWith("soun 0 ") || it.startsWith("soun null ") })
            }
            pos += len
        }
        return nothing("no index")
    }

    /** One line per track: kind, samples, length in seconds, edits (length, start). */
    private fun tracks(b: ByteBuffer): List<String> {
        val moov = boxes(b, 0, b.limit()).first()
        return boxes(b, moov.body, moov.end).filter { it.type == "trak" }.mapNotNull { trak ->
            val mdia = child(b, trak, "mdia") ?: return@mapNotNull null
            val kind = child(b, mdia, "hdlr")?.let { String(b.array(), it.body + 8, 4, Charsets.ISO_8859_1) }
            val samples = child(b, mdia, "minf")?.let { child(b, it, "stbl") }?.let { child(b, it, "stsz") }?.let { b.getInt(it.body + 8) }
            val length = child(b, mdia, "mdhd")?.let {
                if (b.get(it.body).toInt() == 1) b.getLong(it.body + 24).toDouble() / b.getInt(it.body + 20)
                else b.getInt(it.body + 16).toDouble() / b.getInt(it.body + 12)
            }
            val edits = child(b, trak, "edts")?.let { child(b, it, "elst") }?.let { e ->
                if (b.get(e.body).toInt() == 1) listOf("long")
                else (0 until b.getInt(e.body + 4).coerceIn(0, minOf(5, (e.end - e.body - 8) / 12))).map {
                    "${b.getInt(e.body + 8 + it * 12)}/${b.getInt(e.body + 12 + it * 12)}"
                }
            }
            "$kind $samples ${"%.3f".format(java.util.Locale.US, length)}s edits $edits"
        }
    }

    /** The index is spread over the file (moof boxes), as in downloaded or streamed videos. */
    fun fragmented(fd: FileDescriptor): Boolean {
        val inp = FileInputStream(fd).channel
        val size = inp.size()
        var pos = 0L
        while (pos + 16 <= size) {
            val h = read(inp, pos, 16)
            if (h.getInt(4) == 0x6d6f6f66) return true
            val len = h.getInt(0).toLong() and 0xffffffffL
            pos += if (len == 1L) h.getLong(8) else len
            if (len == 0L || pos < 0) return false
            if (len != 1L && len < 8) return false
        }
        return false
    }

    private fun nothing(text: String) = Report(false, 0, 0, text)

    private fun fixMoov(b: ByteBuffer): Triple<Int, Int, String> {
        val moov = boxes(b, 0, b.limit()).firstOrNull() ?: return Triple(0, 0, "no index")
        for (trak in boxes(b, moov.body, moov.end).filter { it.type == "trak" }) {
            val mdia = child(b, trak, "mdia") ?: continue
            val hdlr = child(b, mdia, "hdlr") ?: continue
            if (b.getInt(hdlr.body + 8) != 0x76696465) continue      // vide
            val stbl = child(b, mdia, "minf")?.let { child(b, it, "stbl") } ?: return Triple(0, 0, "no sample table")
            val edts = child(b, trak, "edts")
            val elst = edts?.let { child(b, it, "elst") }
            val ctts = child(b, stbl, "ctts")
            val stss = child(b, stbl, "stss")

            val times = pictureTimes(b, stbl, ctts)
            val first = times.firstOrNull() ?: return Triple(0, 0, "no pictures")
            val syncs = if (stss == null) null else
                IntArray(b.getInt(stss.body + 4).coerceIn(0, (stss.end - stss.body - 8) / 4)) { b.getInt(stss.body + 8 + it * 4) }

            val long = elst != null && b.get(elst.body).toInt() == 1
            val entry = if (long) 20 else 12
            val n = if (elst == null) 0 else b.getInt(elst.body + 4).coerceIn(0, (elst.end - elst.body - 8) / entry)
            fun mediaAt(i: Int) = elst!!.body + 8 + i * entry + if (long) 8 else 4
            fun media(i: Int) = if (long) b.getLong(mediaAt(i)) else b.getInt(mediaAt(i)).toLong()
            val starts = (0 until n).map { media(it) }

            // where such a player starts: at the edit's picture, then on to the next keyframe
            var from = 0
            starts.firstOrNull { it >= 0 }?.let { m ->
                from = times.binarySearch(m)
                if (from < 0) from = (-from - 2).coerceAtLeast(0)
            }
            val skipped = if (syncs == null) from else (syncs.firstOrNull { it > from } ?: (times.size + 1)) - 1
            val text = "pictures ${times.size}, first times ${times.take(6)}, edits $starts, " +
                "keyframes ${syncs?.size ?: "all"} ${syncs?.take(5) ?: ""}, skipped $skipped"

            // The first picture of a file is always a keyframe, whatever the list says.
            if (syncs != null && syncs.firstOrNull() != 1) {
                if (syncs.isEmpty()) b.putInt(stss!!.start + 4, FREE) else b.putInt(stss!!.body + 8, 1)
            }

            // pauses in front (a late picture track) stay; exactly one real edit may follow
            if (n > 0 && starts.last() >= 0 && starts.dropLast(1).all { it == -1L }) {
                if (ctts != null && first != 0L) {
                    for (i in 0 until b.getInt(ctts.body + 4)) {
                        val at = ctts.body + 12 + i * 8
                        b.putInt(at, b.getInt(at) - first.toInt())
                    }
                    b.put(ctts.body, 1)        // version 1: signed offsets
                }
                when {
                    n == 1 -> b.putInt(edts!!.start + 4, FREE)
                    long -> b.putLong(mediaAt(n - 1), 0L)
                    else -> b.putInt(mediaAt(n - 1), 0)
                }
            }
            return Triple(skipped, times.size, text)
        }
        return Triple(0, 0, "no picture track")
    }

    private const val FREE = 0x66726565

    /** When each picture is shown, in file order and track time units. */
    private fun pictureTimes(b: ByteBuffer, stbl: Box, ctts: Box?): LongArray {
        val stts = child(b, stbl, "stts") ?: return LongArray(0)
        val runs = b.getInt(stts.body + 4)
        check(runs >= 0 && stts.body + 8 + runs * 8L <= stts.end) { "odd stts" }
        var total = 0L
        for (i in 0 until runs) total += b.getInt(stts.body + 8 + i * 8)
        check(total in 0..20_000_000) { "odd stts" }
        val out = LongArray(total.toInt())
        var k = 0
        var t = 0L
        for (i in 0 until runs) {
            val d = b.getInt(stts.body + 12 + i * 8)
            repeat(b.getInt(stts.body + 8 + i * 8)) { out[k++] = t; t += d }
        }
        if (ctts != null) {
            val m = b.getInt(ctts.body + 4)
            check(m >= 0 && ctts.body + 8 + m * 8L <= ctts.end) { "odd ctts" }
            k = 0
            for (i in 0 until m) {
                val o = b.getInt(ctts.body + 12 + i * 8)
                repeat(b.getInt(ctts.body + 8 + i * 8)) { if (k < out.size) out[k++] += o.toLong() }
            }
        }
        return out
    }

    private fun child(b: ByteBuffer, parent: Box, type: String) =
        boxes(b, parent.body, parent.end).firstOrNull { it.type == type }

    private fun boxes(b: ByteBuffer, from: Int, to: Int): List<Box> {
        val out = mutableListOf<Box>()
        var p = from
        while (p + 8 <= to) {
            var len = b.getInt(p).toLong() and 0xffffffffL
            var head = 8
            if (len == 1L && p + 16 <= to) {
                len = b.getLong(p + 8)
                head = 16
            }
            if (len < head || p + len > to) break
            out += Box(String(b.array(), p + 4, 4, Charsets.ISO_8859_1), p, p + head, (p + len).toInt())
            p += len.toInt()
        }
        return out
    }

    private fun read(ch: FileChannel, pos: Long, len: Int): ByteBuffer {
        val b = ByteBuffer.allocate(len)
        while (b.hasRemaining()) if (ch.read(b, pos + b.position()) < 0) break
        check(!b.hasRemaining()) { "short read" }
        b.flip()
        return b
    }

    private fun write(ch: FileChannel, b: ByteBuffer, pos: Long) {
        b.rewind()
        while (b.hasRemaining()) ch.write(b, pos + b.position())
    }
}
