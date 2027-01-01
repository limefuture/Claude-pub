package hu.videovago

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri

/**
 * Fills holes in a sound track with silence.
 *
 * ExoPlayer based players (many gallery apps) follow the clock of the sound. If the first sound
 * comes later than the first picture, or the sound has a hole, they jump there and the pictures
 * in between are never shown. Silent AAC frames keep that clock running. The pictures and the
 * existing sound are copied unchanged.
 */
class SoundFiller private constructor(private val frame: ByteArray, private val frameUs: Double) {
    private var next = 0.0          // end of the sound written so far
    private var filling = false

    /** Writes silence up to [realUs], the next real sound, but not beyond [upToUs]. */
    fun fill(realUs: Long, upToUs: Long, write: (ByteArray, Long) -> Unit) {
        val limit = minOf(realUs, upToUs)
        if (!filling && limit - next <= HOLE_US) return
        filling = true
        while (next + frameUs / 2 <= limit) {
            write(frame, next.toLong())
            next += frameUs
        }
    }

    fun real(us: Long) {
        next = us + frameUs
        filling = false
    }

    /** What a whole sound track looks like. */
    class Check(val samples: Int, val firstUs: Long, val lastUs: Long, val holes: List<Pair<Long, Long>>)

    companion object {
        /** Shorter holes are normal: players bridge them. */
        const val HOLE_US = 60_000L

        /** Null if the format is unknown, or its samples are not single AAC frames. */
        fun of(ctx: Context, uri: Uri, track: Int): SoundFiller? = runCatching {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(ctx, uri, null)
                val f = ex.getTrackFormat(track)
                if (f.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC) return null
                val (bytes, us) = silence(LosslessCutter.configOf(f)) ?: return null
                // some containers hand out several frames at once
                ex.selectTrack(track)
                val t = ArrayList<Long>()
                while (t.size < 8 && !ex.ended) { t += ex.sampleTime; ex.advance() }
                val step = t.zipWithNext { a, b -> b - a }.filter { it > 0 }.minOrNull()
                if (step != null && step > us * 2.5) return null
                SoundFiller(bytes, us)
            } finally {
                ex.release()
            }
        }.getOrNull()

        /** A silent frame for this AudioSpecificConfig, and its length in microseconds. */
        private fun silence(config: ByteArray): Pair<ByteArray, Double>? {
            val r = LosslessCrop.BitReader(config)
            fun type(): Int = r.u(5).let { if (it == 31) 32 + r.u(6) else it }
            fun rate(): Int = r.u(4).let { if (it == 15) r.u(24) else RATES.getOrElse(it) { 0 } }
            var type = type()
            val rate = rate()               // of the core stream, also for HE-AAC
            val channels = r.u(4)
            if (type == 5 || type == 29) { rate(); type = type() }
            if (type != 2 || rate <= 0) return null
            val samples = if (r.bit() == 1) 960 else 1024
            // elements per channel layout: single, pair, low frequency
            val layout = listOf("", "S", "P", "SP", "SPS", "SPP", "SPPL", "SPPPL").getOrNull(channels)
            if (layout.isNullOrEmpty()) return null
            val w = LosslessCrop.BitWriter()
            val count = HashMap<Char, Int>()
            for (e in layout) {
                val tag = count[e] ?: 0
                count[e] = tag + 1
                w.u(when (e) { 'S' -> 0; 'P' -> 1; else -> 3 }, 3)
                w.u(tag, 4)
                if (e == 'P') {
                    w.u(1, 1)               // common window
                    w.u(0, 11)              // long window, no bands, no prediction
                    w.u(0, 2)               // no mid/side
                    w.u(0, 11)              // per channel: gain, no pulse, no TNS, no gain control
                    w.u(0, 11)
                } else {
                    w.u(0, 8 + 11 + 3)
                }
            }
            w.u(7, 3)                       // end
            return w.bytes() to samples * 1e6 / rate
        }

        private val RATES = listOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

        fun check(ctx: Context, uri: Uri, track: Int, cancelled: () -> Boolean): Check {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(ctx, uri, null)
                ex.selectTrack(track)
                var n = 0
                var first = 0L
                var prev = -1L
                val holes = ArrayList<Pair<Long, Long>>()
                while (!ex.ended) {
                    if (cancelled()) throw LosslessCutter.Cancelled()
                    val t = ex.sampleTime
                    if (n++ == 0) first = t else if (t - prev > HOLE_US) holes += prev to t
                    prev = t
                    ex.advance()
                }
                return Check(n, first, prev, holes)
            } finally {
                ex.release()
            }
        }
    }
}

/**
 * No more samples. A negative sampleTime doesn't mean that: sound usually begins a little before
 * zero, and taking that for the end used to lose the sound of cuts from the very beginning.
 */
val MediaExtractor.ended get() = sampleTrackIndex < 0

/**
 * Seeking that can be relied on. In fragmented MP4 files (typical for downloaded videos)
 * MediaExtractor may land far from the wanted place, or behind the last sample.
 */
object Seek {
    private fun open(ctx: Context, uri: Uri, track: Int): MediaExtractor {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            ex.selectTrack(track)
            return ex
        } catch (e: Throwable) {
            ex.release()
            throw e
        }
    }

    private fun MediaExtractor.onKey() = sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0

    /**
     * Stands on the keyframe at or before [startUs]; [keys] are the keyframes found by reading the
     * file through. Returns the extractor to go on with: [ex], or a new one in its place.
     */
    fun video(ctx: Context, uri: Uri, track: Int, ex: MediaExtractor, startUs: Long, keys: LongArray): MediaExtractor {
        ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        while (!ex.ended && !ex.onKey()) ex.advance()
        if (keys.isEmpty()) return ex
        val want = LosslessCutter.prevKey(keys, startUs)
        fun there(e: MediaExtractor) = !e.ended && e.onKey() && e.sampleTime in want - 1000..want + 1000
        if (there(ex)) return ex
        ex.release()
        val fresh = open(ctx, uri, track)
        while (!fresh.ended && !there(fresh)) fresh.advance()
        return fresh
    }

    /** Stands on a sample at or before [baseUs], or on the first one of the track. */
    fun audio(ctx: Context, uri: Uri, track: Int, ex: MediaExtractor, baseUs: Long): MediaExtractor {
        ex.seekTo(baseUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        if (!ex.ended && ex.sampleTime <= baseUs + 30_000) return ex
        ex.release()
        return open(ctx, uri, track)
    }
}
