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

    /** Returns what was done, for the log. */
    fun fix(fd: FileDescriptor): String {
        val inp = FileInputStream(fd).channel
        val size = inp.size()
        var pos = 0L
        while (pos + 8 <= size) {
            val h = read(inp, pos, minOf(16L, size - pos).toInt())
            var len = h.getInt(0).toLong() and 0xffffffffL
            if (len == 1L && h.limit() == 16) len = h.getLong(8)
            if (len == 0L) len = size - pos
            if (len < 8 || pos + len > size) return "unreadable box"
            if (h.getInt(4) == 0x6d6f6f76) {        // moov
                if (len > 256L * 1024 * 1024) return "index too large"
                val moov = read(inp, pos, len.toInt())
                val before = moov.array().copyOf()
                val result = fixMoov(moov)
                if (!before.contentEquals(moov.array())) write(FileOutputStream(fd).channel, moov, pos)
                return result
            }
            pos += len
        }
        return "no index"
    }

    private fun fixMoov(b: ByteBuffer): String {
        val moov = boxes(b, 0, b.limit()).firstOrNull() ?: return "no index"
        for (trak in boxes(b, moov.body, moov.end).filter { it.type == "trak" }) {
            val mdia = child(b, trak, "mdia") ?: continue
            val hdlr = child(b, mdia, "hdlr") ?: continue
            if (b.getInt(hdlr.body + 8) != 0x76696465) continue      // vide
            val edts = child(b, trak, "edts") ?: return "no edit list"
            val elst = child(b, edts, "elst") ?: return "no edit list"
            val stbl = child(b, mdia, "minf")?.let { child(b, it, "stbl") } ?: return "no sample table"

            val long = b.get(elst.body).toInt() == 1
            val entry = if (long) 20 else 12
            val n = b.getInt(elst.body + 4)
            if (n < 1 || elst.body + 8 + n * entry > elst.end) return "odd edit list"
            fun mediaAt(i: Int) = elst.body + 8 + i * entry + if (long) 8 else 4
            fun media(i: Int) = if (long) b.getLong(mediaAt(i)) else b.getInt(mediaAt(i)).toLong()
            // pauses in front (a late picture track) stay; exactly one real edit may follow
            if (media(n - 1) < 0 || (0 until n - 1).any { media(it) != -1L }) return "odd edit list"

            val ctts = child(b, stbl, "ctts")
            val first = if (ctts != null && b.getInt(ctts.body + 4) > 0) b.getInt(ctts.body + 12) else 0
            val note = "edits $n, start ${media(n - 1)}, first picture $first"
            if (ctts != null && first != 0) {
                val m = b.getInt(ctts.body + 4)
                if (ctts.body + 8L + m * 8L > ctts.end) return "odd offsets"
                for (i in 0 until m) {
                    val at = ctts.body + 12 + i * 8
                    b.putInt(at, b.getInt(at) - first)
                }
                b.put(ctts.body, 1)        // version 1: signed offsets
            }
            if (n == 1) {
                b.putInt(edts.start + 4, 0x66726565)        // free
            } else if (long) {
                b.putLong(mediaAt(n - 1), 0L)
            } else {
                b.putInt(mediaAt(n - 1), 0)
            }
            return "fixed: $note"
        }
        return "no picture track"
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
