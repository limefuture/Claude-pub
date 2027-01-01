package hu.videovago

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Writes parts of several videos into one MP4. Matching parts are copied sample by sample; the
 * others are first encoded to the target format into temporary files, then copied from there.
 */
class Joiner(private val ctx: Context, private val plan: JoinPlan, private val keepAudio: Boolean) {

    @Volatile
    var cancelled = false

    private class Src(val uri: Uri, val startUs: Long, val endUs: Long)

    fun export(name: String, onProgress: (Float, String) -> Unit): Uri {
        plan.blocked?.let { throw IOException(it) }
        val dir = File(ctx.cacheDir, "join").apply { deleteRecursively(); mkdirs() }
        try {
            val parts = plan.parts
            val share = if (plan.reencode.isEmpty()) 0f else 0.85f
            val encLen = plan.reencode.sumOf { it.lengthUs }.coerceAtLeast(1)
            var encDone = 0L
            val video = parts.mapIndexed { i, p ->
                if (p !in plan.reencode) return@mapIndexed Src(p.clip.uri, p.startUs, p.endUs)
                val f = File(dir, "v$i.mp4")
                VideoReencoder(ctx, p, plan.target, f, { cancelled }) { us ->
                    onProgress(share * (encDone + us.coerceIn(0, p.lengthUs)) / encLen, "Eltérő rész átalakítása")
                }.run()
                encDone += p.lengthUs
                Src(Uri.fromFile(f), 0, Long.MAX_VALUE)
            }
            val audio = if (keepAudio) prepareAudio(dir) { onProgress(share, "Hang egységesítése") } else null
            val open = video.mapIndexed { i, v ->
                val p = parts[i]
                if (p in plan.reencode || p.clip.info.videoMime != LosslessCrop.AVC) OpenStarts.NONE
                else OpenStarts.forCuts(ctx, v.uri, p.clip.info.videoTrack, listOf(v.startUs), p.clip.info.keyframes)
            }
            fun save(open: List<OpenStarts.Plan>, audio: List<Src>?) = LosslessCutter.saveVideo(ctx, "$name.mp4") { fd ->
                mux(fd, video, audio, open) { onProgress(share + (1 - share) * it, "Mentés") }
            }
            return try {
                save(open, audio)
            } catch (e: AvcStart.Unsupported) {
                Log.w("Videovago", "open keyframes stay as they are: $e")
                save(open.map { OpenStarts.NONE }, audio)
            } catch (e: LosslessCutter.NoSound) {
                save(open, null)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- audio

    /** One audio source per part, all in the same format; null if nothing has sound. */
    private fun prepareAudio(dir: File, onWork: () -> Unit): List<Src>? {
        val parts = plan.parts
        val formats = parts.map { JoinPlan.audioOf(it.clip) }
        if (formats.all { it == null }) return null
        if (formats.toSet().size == 1) return parts.map { Src(it.clip.uri, it.startUs, it.endUs) }
        // keep the most common phone format, convert only the others
        val target = parts.indices.filter { formats[it]?.let { f -> f.lc && f.channels in 1..2 } == true }
            .groupBy { formats[it]!! }
            .maxByOrNull { e -> e.value.sumOf { parts[it].lengthUs } }?.key
        val rate = target?.rate ?: 48_000
        val channels = target?.channels ?: 2
        return parts.mapIndexed { i, p ->
            if (target != null && formats[i] == target) return@mapIndexed Src(p.clip.uri, p.startUs, p.endUs)
            onWork()
            val f = File(dir, "a$i.m4a")
            AudioReencoder(ctx, p, rate, channels, f) { cancelled }.run()
            Src(Uri.fromFile(f), 0, p.lengthUs)
        }
    }

    // ---------------------------------------------------------------- copying

    private fun open(s: Src, kind: String): Triple<MediaExtractor, MediaFormat, Int> {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, s.uri, null)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true) {
                    ex.selectTrack(i)
                    return Triple(ex, f, i)
                }
            }
            throw IOException("Hiányzó sáv.")
        } catch (e: Throwable) {
            ex.release()
            throw e
        }
    }

    private fun formatOf(s: Src, kind: String): MediaFormat = open(s, kind).let { (ex, f) -> ex.release(); f }

    private fun mux(fd: FileDescriptor, video: List<Src>, audio: List<Src>?, open: List<OpenStarts.Plan>, progress: (Float) -> Unit) {
        val parts = plan.parts
        val mime = plan.target.mime
        // Streams of the same size may still have different parameter sets. Then each part
        // carries its own in front of its keyframes, so seeking works too.
        val sources = video.map { LosslessCutter.configOf(formatOf(it, "video/")) }
        val gaps = open.any { it.gaps }
        val configs = if (gaps) sources.map { AvcStart.allowGaps(it) } else sources
        val inBand = LosslessCrop.supports(mime) && configs.any { !it.contentEquals(configs[0]) }
        val lead = parts.indexOfFirst { it !in plan.reencode }

        val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val vFmt = formatOf(video[lead], "video/")
            if (vFmt.containsKey(MediaFormat.KEY_ROTATION)) vFmt.removeKey(MediaFormat.KEY_ROTATION)
            if (gaps) OpenStarts.allowGaps(vFmt)
            muxer.setOrientationHint(plan.target.rotation)
            parts.firstNotNullOfOrNull { it.clip.info.location }
                ?.let { (lat, lon) -> runCatching { muxer.setLocation(lat, lon) } }
            val outV = try {
                muxer.addTrack(vFmt)
            } catch (e: Exception) {
                throw IOException("Ezt a videókódeket ($mime) nem lehet MP4-be másolni ezen a telefonon.")
            }
            val outA = if (audio == null) -1 else try {
                muxer.addTrack(formatOf(audio[0], "audio/"))
            } catch (e: Exception) {
                throw IOException("A videók hangja nem másolható MP4-be. Kapcsold ki a hangot a kimeneti beállításokban.")
            }
            val filler = audio?.get(0)?.let { a -> SoundFiller.of(ctx, a.uri, open(a, "audio/").let { (ex, _, i) -> ex.release(); i }) }
            muxer.start()
            started = true

            val total = parts.sumOf { it.lengthUs }.coerceAtLeast(1)
            var doneUs = 0L
            var accUs = 0L
            var lastAudio = -1L
            val w = Writer(muxer)
            parts.forEachIndexed { i, part ->
                var (vEx, _, vTrack) = open(video[i], "video/")
                var aEx: MediaExtractor? = null
                try {
                    var aTrack = -1
                    if (audio != null) open(audio[i], "audio/").let { aEx = it.first; aTrack = it.third }
                    val v = video[i]
                    val fps = part.clip.info.fps
                    val frameUs = if (fps > 1) (1_000_000.0 / fps).toLong() else 33_333L
                    val keys = if (part in plan.reencode) LongArray(0) else part.clip.info.keyframes
                    vEx = Seek.video(ctx, v.uri, vTrack, vEx, v.startUs, keys)
                    val base = vEx.sampleTime
                    if (vEx.ended) return@forEachIndexed
                    // a copied part starts at its keyframe, so its sound does too
                    val a = audio?.get(i)
                    val aBase = if (a != null && a.uri == v.uri) base else a?.startUs ?: 0L
                    aEx = aEx?.let { Seek.audio(ctx, a!!.uri, aTrack, it, aBase) }

                    val avc = open[i].converter(sources[i])
                    var vDone = false
                    var aDone = aEx == null
                    var end = 0L
                    var prevA = Long.MAX_VALUE
                    while (!vDone || !aDone) {
                        if (cancelled) throw LosslessCutter.Cancelled()
                        val vt = vEx.sampleTime
                        if (!vDone && (vEx.ended || (vt >= v.endUs && vt > base))) { vDone = true; continue }
                        val at = aEx?.sampleTime ?: -1L
                        if (!aDone && (aEx!!.ended || at >= a!!.endUs)) { aDone = true; continue }
                        val silent = { b: ByteArray, us: Long -> w.write(outA, b, us); lastAudio = us }
                        if (!vDone && (aDone || vt - base <= at - aBase)) {
                            filler?.fill(if (aDone) Long.MAX_VALUE else at - aBase + accUs, vt - base + accUs, silent)
                            // pictures shown before the keyframe can't be decoded without the cut part
                            if (vt >= base) {
                                val sync = vEx.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                                w.copy(vEx, outV, vt - base + accUs, if (inBand && sync) configs[i] else null, mime, avc, sync && vt in open[i].times)
                                end = max(end, vt - base + frameUs)
                                progress((doneUs + (vt - base).coerceIn(0, part.lengthUs)).toFloat() / total)
                            }
                            vEx.advance()
                        } else {
                            val out = at - aBase + accUs
                            if (at >= aBase) filler?.fill(out, out, silent)
                            if (at >= aBase && out > lastAudio) {
                                filler?.real(out)
                                w.copy(aEx!!, outA, out, null, "")
                                lastAudio = out
                                if (at > prevA) end = max(end, at - aBase + (at - prevA))
                            }
                            prevA = at
                            aEx!!.advance()
                        }
                    }
                    accUs += end
                    doneUs += part.lengthUs
                } finally {
                    vEx.release()
                    aEx?.release()
                }
            }
            if (outA >= 0 && lastAudio < 0) throw LosslessCutter.NoSound()
            muxer.stop()
            started = false
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private class Writer(private val muxer: MediaMuxer) {
        private var buf = ByteBuffer.allocateDirect(8 * 1024 * 1024)
        private val bi = MediaCodec.BufferInfo()

        fun write(track: Int, bytes: ByteArray, ptsUs: Long) {
            buf.clear()
            buf.put(bytes)
            bi.set(0, bytes.size, ptsUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            muxer.writeSampleData(track, buf, bi)
        }

        fun copy(ex: MediaExtractor, track: Int, ptsUs: Long, headers: ByteArray?, mime: String, avc: AvcStart? = null, start: Boolean = false) {
            val need = ex.sampleSize
            if (need > buf.capacity()) buf = ByteBuffer.allocateDirect((need * 1.25).toInt())
            buf.clear()
            var size = ex.readSampleData(buf, 0)
            if (size < 0) return
            if (headers != null || start || avc?.active == true) {
                var bytes = ByteArray(size)
                buf.position(0)
                buf.get(bytes)
                if (avc != null) bytes = avc.convert(bytes, start)
                val full = if (headers != null) LosslessCrop.withHeaders(mime, bytes, headers) else bytes
                size = full.size
                if (size > buf.capacity()) buf = ByteBuffer.allocateDirect(size * 2)
                buf.clear()
                buf.put(full)
                buf.position(0)
            }
            val key = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            bi.set(0, size, ptsUs, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(track, buf, bi)
        }
    }
}
