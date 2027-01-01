package hu.videovago

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.nio.ByteBuffer

/** Finds the keyframes of a video where a cut needs [AvcStart]. */
object OpenStarts {
    /**
     * @property times keyframes to convert
     * @property gaps the sequence header needs [AvcStart.allowGaps]
     */
    class Plan(val times: Set<Long>, val gaps: Boolean) {
        fun converter(headers: ByteArray): AvcStart? = if (times.isEmpty()) null else AvcStart().also { it.headers(headers) }
    }

    val NONE = Plan(emptySet(), false)

    /** For cuts that begin at the keyframe at or before each of [starts]. */
    fun forCuts(ctx: Context, uri: Uri, track: Int, starts: List<Long>): Plan = try {
        scan(ctx, uri, track) { ex, headers ->
            val times = HashSet<Long>()
            var gaps = false
            for (s in starts.distinct()) {
                ex.seekTo(s, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                while (ex.sampleTime >= 0 && ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC == 0) ex.advance()
                val base = ex.sampleTime
                if (base < 0 || base in times || AvcStart.isIdr(read(ex)) != false) continue
                // a hole from skipped pictures shows up right behind the keyframe
                val c = AvcStart().also { it.headers(headers) }
                var n = 0
                while (n < 24 && ex.sampleTime >= 0) {
                    if (ex.sampleTime >= base) {
                        c.convert(read(ex), n == 0)
                        n++
                        if (!c.active) break
                    }
                    ex.advance()
                }
                gaps = gaps || c.gap
                times += base
            }
            Plan(times, gaps)
        }
    } catch (e: Exception) {
        Log.w("Videovago", "open keyframes stay as they are: $e")
        NONE
    }

    class Check(val plan: Plan, val samples: Int, val text: String)

    /**
     * Looks through a whole video for open keyframes that nothing behind them looks past:
     * places where it was cut before.
     */
    fun inFile(ctx: Context, uri: Uri, track: Int, cancelled: () -> Boolean, progress: (Long) -> Unit): Check =
        scan(ctx, uri, track) { ex, headers ->
            val times = HashSet<Long>()
            var samples = 0
            var keys = 0
            var first = ""
            var key = -1L               // the open keyframe being looked at
            var c: AvcStart? = null
            var gaps = false
            var leading = false
            var n = 0
            fun close() {
                if (key >= 0 && !leading) {
                    times += key
                    gaps = gaps || c?.gap == true
                }
            }
            while (ex.sampleTime >= 0) {
                if (cancelled()) throw LosslessCutter.Cancelled()
                val t = ex.sampleTime
                if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                    close()
                    keys++
                    leading = false
                    n = 0
                    val sample = read(ex)
                    if (samples == 0) first = AvcStart.types(sample).take(8).toString()
                    key = if (AvcStart.isIdr(sample) == false) t else -1L
                    c = if (key >= 0) AvcStart().also { it.headers(headers); it.convert(sample, true) } else null
                    progress(t)
                } else if (key >= 0) {
                    if (t < key) leading = true
                    if (!leading && n++ < 24 && c?.active == true) c?.convert(read(ex), false)
                }
                samples++
                ex.advance()
            }
            close()
            Check(Plan(times, gaps), samples, "first units $first, open starts ${times.size} of $keys")
        }

    private fun <T> scan(ctx: Context, uri: Uri, track: Int, body: (MediaExtractor, ByteArray) -> T): T {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            val f = ex.getTrackFormat(track)
            ex.selectTrack(track)
            if (f.getString(MediaFormat.KEY_MIME) != LosslessCrop.AVC) throw IllegalArgumentException("not H.264")
            return body(ex, LosslessCutter.configOf(f))
        } finally {
            ex.release()
        }
    }

    private fun read(ex: MediaExtractor): ByteArray {
        val buf = ByteBuffer.allocate(ex.sampleSize.toInt().coerceAtLeast(1))
        val n = ex.readSampleData(buf, 0).coerceAtLeast(0)
        return buf.array().copyOf(n)
    }

    /** Marks the codec config of [f] as having holes in the picture numbers. */
    fun allowGaps(f: MediaFormat) {
        val csd = f.getByteBuffer("csd-0") ?: return
        val b = ByteArray(csd.remaining()).also { csd.duplicate().get(it) }
        f.setByteBuffer("csd-0", ByteBuffer.wrap(AvcStart.allowGaps(b)))
    }
}
