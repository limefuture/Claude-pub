package hu.videovago

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/** A kept range of the source, in microseconds. */
data class Segment(var startUs: Long, var endUs: Long)

class VideoInfo(
    val name: String,
    val sizeBytes: Long,
    val durationUs: Long,
    val width: Int,
    val height: Int,
    /** Clockwise display rotation already stored in the source. */
    val rotation: Int,
    val fps: Double,
    val videoMime: String,
    val audioMime: String?,
    val videoTrack: Int,
    val audioTrack: Int,
    val keyframes: LongArray,
    val location: Pair<Float, Float>?,
    /** The picture can be cropped by rewriting the stream header. */
    val canCrop: Boolean,
    /** 10-bit or HDR picture: not something that can be mixed with ordinary video. */
    val highDepth: Boolean,
    val audioRate: Int,
    val audioChannels: Int,
    /** Plain AAC-LC, the kind every phone's encoder produces. */
    val audioIsLc: Boolean,
    /** Android can't read all of the sound, in words; without any readable sound [audioTrack] is -1. */
    val soundFault: String? = null,
)

/**
 * Cuts and rotates without re-encoding: compressed samples are copied from
 * MediaExtractor straight into MediaMuxer, rotation goes into the MP4
 * display matrix (setOrientationHint), cropping into the stream header (LosslessCrop).
 */
class LosslessCutter(
    private val ctx: Context,
    private val src: Uri,
    private val info: VideoInfo,
) {
    class Cancelled : Exception()

    @Volatile
    var cancelled = false

    /** Tracks the muxer could not take, e.g. an audio codec MP4 doesn't support. */
    val skipped = mutableListOf<String>()

    fun export(
        segments: List<Segment>,
        rotationCw: Int,
        keepAudio: Boolean,
        separate: Boolean,
        outputName: String? = null,
        crop: PxRect? = null,       // in stored (unrotated) pixels
        onProgress: (Float, String) -> Unit,
    ): List<Uri> {
        val segs = segments.filter { it.endUs - it.startUs > 1_000 }.sortedBy { it.startUs }
        require(segs.isNotEmpty()) { "Nincs kijelölt szakasz." }
        val total = segs.sumOf { it.endUs - it.startUs }.coerceAtLeast(1)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val base = cleanName(outputName)
            ?: (info.name.substringBeforeLast('.').ifBlank { "video" } + "_vagott_" + stamp)
        val outs = mutableListOf<Uri>()
        if (separate && segs.size > 1) {
            var done = 0L
            segs.forEachIndexed { i, s ->
                val label = "Szakasz ${i + 1}/${segs.size} mentése"
                outs += writeFile("${base}_${i + 1}.mp4", listOf(s), rotationCw, keepAudio, crop) { us ->
                    onProgress((done + us).toFloat() / total, label)
                }
                done += s.endUs - s.startUs
            }
        } else {
            outs += writeFile("$base.mp4", segs, rotationCw, keepAudio, crop) { us ->
                onProgress(us.toFloat() / total, "Mentés")
            }
        }
        return outs
    }

    private fun writeFile(
        name: String,
        segs: List<Segment>,
        rotationCw: Int,
        keepAudio: Boolean,
        crop: PxRect?,
        progress: (Long) -> Unit,
    ): Uri {
        val open = if (info.videoMime != LosslessCrop.AVC) OpenStarts.NONE
        else OpenStarts.forCuts(ctx, src, info.videoTrack, segs.map { it.startUs }, info.keyframes)
        return try {
            saveVideo(ctx, name) { mux(it, segs, rotationCw, keepAudio, crop, open, progress) }
        } catch (e: AvcStart.Unsupported) {
            Log.w("Videovago", "open keyframes stay as they are: $e")
            saveVideo(ctx, name) { mux(it, segs, rotationCw, keepAudio, crop, OpenStarts.NONE, progress) }
        } catch (e: NoSound) {
            writeFile(name, segs, rotationCw, false, crop, progress)
        }
    }

    /** Nothing was written to the sound track. Players may refuse a file with an empty one. */
    class NoSound : Exception()

    /** Copies the whole video, converting the keyframes of [open] and filling holes in the sound. */
    fun repair(name: String, open: OpenStarts.Plan, keepAudio: Boolean, progress: (Long) -> Unit): Uri = saveVideo(ctx, name) {
        mux(it, listOf(Segment(0, info.durationUs + 10_000_000)), 0, keepAudio, null, open, progress)
    }

    private fun mux(
        fd: FileDescriptor,
        segs: List<Segment>,
        rotationCw: Int,
        keepAudio: Boolean,
        crop: PxRect?,
        open: OpenStarts.Plan,
        progress: (Long) -> Unit,
    ) {
        var vEx = MediaExtractor()
        var aEx: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false
        try {
            vEx.setDataSource(ctx, src, null)
            val m = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m

            val vFmt = vEx.getTrackFormat(info.videoTrack)
            // Rotation is set once, explicitly, below.
            if (vFmt.containsKey(MediaFormat.KEY_ROTATION)) vFmt.removeKey(MediaFormat.KEY_ROTATION)
            val avc = open.converter(configOf(vFmt))
            if (crop != null) cropFormat(vFmt, crop)
            if (open.gaps) OpenStarts.allowGaps(vFmt)
            m.setOrientationHint(((info.rotation + rotationCw) % 360 + 360) % 360)
            info.location?.let { (lat, lon) -> runCatching { m.setLocation(lat, lon) } }
            val outV = try {
                m.addTrack(vFmt)
            } catch (e: Exception) {
                throw IOException("Ezt a videókódeket (${info.videoMime}) nem lehet MP4-be másolni ezen a telefonon.")
            }
            vEx.selectTrack(info.videoTrack)
            var bufSize = maxInput(vFmt)

            var outA = -1
            var filler: SoundFiller? = null
            if (keepAudio && info.audioTrack >= 0) {
                val ex = MediaExtractor()
                ex.setDataSource(ctx, src, null)
                val aFmt = ex.getTrackFormat(info.audioTrack)
                try {
                    outA = m.addTrack(aFmt)
                    ex.selectTrack(info.audioTrack)
                    aEx = ex
                    filler = SoundFiller.of(ctx, src, info.audioTrack)
                    bufSize = max(bufSize, maxInput(aFmt))
                } catch (e: Exception) {
                    skipped += "hang (${info.audioMime})"
                    ex.release()
                }
            }

            m.start()
            started = true

            var buf = ByteBuffer.allocateDirect(bufSize)
            val bi = MediaCodec.BufferInfo()
            val frameUs = if (info.fps > 1) (1_000_000.0 / info.fps).toLong() else 33_333L
            var accUs = 0L          // where the current segment starts in the output
            var doneUs = 0L         // for progress
            var lastAudioOut = -1L
            var lastProgress = 0L

            for (seg in segs) {
                val segLen = seg.endUs - seg.startUs
                // Lossless cuts can only start on a keyframe.
                vEx = Seek.video(ctx, src, info.videoTrack, vEx, seg.startUs, info.keyframes)
                var baseUs = -1L
                while (true) {
                    val t = vEx.sampleTime
                    if (t < 0) break
                    if (vEx.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                        baseUs = t; break
                    }
                    vEx.advance()
                }
                if (baseUs < 0) continue
                aEx = aEx?.let { Seek.audio(ctx, src, info.audioTrack, it, baseUs) }

                var vDone = false
                var aDone = aEx == null
                var vEnd = 0L       // end of written video, relative to baseUs
                var aEnd = 0L
                var prevAudioIn = -1L
                var audioDur = 0L

                while (!vDone || !aDone) {
                    if (cancelled) throw Cancelled()
                    val vt = if (vDone) Long.MAX_VALUE else vEx.sampleTime
                    // Stop at the first frame (decode order) shown at/after the end point:
                    // every frame before it only references earlier frames, so the tail decodes cleanly.
                    if (!vDone && (vt < 0 || (vt >= seg.endUs && vt > baseUs))) {
                        vDone = true; continue
                    }
                    val at = if (aDone) Long.MAX_VALUE else aEx!!.sampleTime
                    if (!aDone && (at < 0 || at >= seg.endUs)) {
                        aDone = true; continue
                    }
                    val silent = { b: ByteArray, us: Long ->
                        buf.clear()
                        buf.put(b)
                        bi.set(0, b.size, us, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        m.writeSampleData(outA, buf, bi)
                        lastAudioOut = us
                    }
                    if (!vDone && vt <= at) {
                        filler?.fill(if (aDone) Long.MAX_VALUE else at - baseUs + accUs, vt - baseUs + accUs, silent)
                        // Frames shown before the keyframe (open-GOP leading pictures) can't be decoded: skip.
                        if (vt >= baseUs) {
                            buf = copySample(vEx, m, outV, buf, bi, vt - baseUs + accUs, crop, avc,
                                start = vt in open.times && vEx.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0, gaps = open.gaps)
                            vEnd = max(vEnd, vt - baseUs + frameUs)
                            val now = System.nanoTime()
                            if (now - lastProgress > 80_000_000L) {
                                lastProgress = now
                                progress(doneUs + (vt - seg.startUs).coerceIn(0, segLen))
                            }
                        }
                        vEx.advance()
                    } else {
                        val ex = aEx!!
                        if (prevAudioIn >= 0 && at > prevAudioIn) audioDur = at - prevAudioIn
                        prevAudioIn = at
                        if (at >= baseUs) {
                            val out = at - baseUs + accUs
                            filler?.fill(out, out, silent)
                            if (out > lastAudioOut) {
                                filler?.real(out)
                                buf = copySample(ex, m, outA, buf, bi, out)
                                lastAudioOut = out
                                aEnd = max(aEnd, at - baseUs + audioDur)
                            }
                        }
                        ex.advance()
                    }
                }
                accUs += max(vEnd, aEnd)
                doneUs += segLen
                progress(doneUs)
            }
            if (outA >= 0 && lastAudioOut < 0) throw NoSound()
            m.stop()
            started = false
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { vEx.release() }
            runCatching { aEx?.release() }
        }
    }

    /** Puts the crop into the codec config and the container's frame size. */
    private fun cropFormat(f: MediaFormat, crop: PxRect) {
        val csd = f.getByteBuffer("csd-0") ?: throw IOException("A videó fejléce nem olvasható, nem vágható ki belőle.")
        val bytes = ByteArray(csd.remaining()).also { csd.duplicate().get(it) }
        val cropped = LosslessCrop.rewrite(info.videoMime, bytes, crop)
        check(LosslessCrop.sizeOf(info.videoMime, cropped) == crop.w to crop.h) { "A kivágás nem sikerült." }
        f.setByteBuffer("csd-0", ByteBuffer.wrap(cropped))
        f.setInteger(MediaFormat.KEY_WIDTH, crop.w)
        f.setInteger(MediaFormat.KEY_HEIGHT, crop.h)
        // leftovers that would still describe the uncropped picture
        for (k in listOf("csd-avc", "csd-hevc", "display-width", "display-height",
            "crop-left", "crop-top", "crop-right", "crop-bottom")) {
            if (f.containsKey(k)) f.removeKey(k)
        }
    }

    private fun copySample(
        ex: MediaExtractor,
        muxer: MediaMuxer,
        track: Int,
        buf0: ByteBuffer,
        bi: MediaCodec.BufferInfo,
        ptsUs: Long,
        crop: PxRect? = null,
        avc: AvcStart? = null,
        start: Boolean = false,
        gaps: Boolean = false,
    ): ByteBuffer {
        var buf = buf0
        val need = ex.sampleSize
        if (need > buf.capacity()) buf = ByteBuffer.allocateDirect((need * 1.25).toInt())
        buf.clear()
        var size = ex.readSampleData(buf, 0)
        if (size < 0) return buf
        // Some recorders repeat the sequence header inside the stream: crop those as well.
        val raw = buf
        val hasSps = (crop != null || avc != null) && LosslessCrop.hasSps(info.videoMime, size) { raw.get(it) }
        if (hasSps || start || avc?.active == true) {
            var bytes = ByteArray(size)
            buf.position(0)
            buf.get(bytes)
            if (avc != null) bytes = avc.convert(bytes, start)
            if (hasSps && crop != null) bytes = LosslessCrop.rewrite(info.videoMime, bytes, crop)
            if (hasSps && gaps) bytes = AvcStart.allowGaps(bytes)
            val cropped = bytes
            size = cropped.size
            if (size > buf.capacity()) buf = ByteBuffer.allocateDirect(size * 2)
            buf.clear()
            buf.put(cropped)
            buf.position(0)
        }
        var flags = 0
        if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        bi.set(0, size, ptsUs, flags)
        muxer.writeSampleData(track, buf, bi)
        return buf
    }

    private fun maxInput(f: MediaFormat): Int {
        val declared = if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
        return max(declared, 8 * 1024 * 1024)
    }

    companion object {
        fun cleanName(name: String?): String? =
            name?.trim()?.removeSuffix(".mp4")?.replace(Regex("""[\\/:*?"<>|]"""), "_")?.takeIf { it.isNotBlank() }

        /** Creates Movies/Videovago/[name] and lets [write] fill it; nothing is left behind on failure. */
        fun saveVideo(ctx: Context, name: String, write: (FileDescriptor) -> Unit): Uri {
            val resolver = ctx.contentResolver
            // MediaStore adds " (1)" etc. itself if the name is taken.
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Videovago")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Nem sikerült létrehozni a kimeneti fájlt.")
            try {
                val pfd = resolver.openFileDescriptor(uri, "rw")
                    ?: throw IOException("Nem írható a kimeneti fájl.")
                pfd.use {
                    write(it.fileDescriptor)
                    // the file is complete already: a failure here must not lose it
                    val r = runCatching { Mp4Timing.fix(it.fileDescriptor) }
                    Log.i("Videovago", "timing: " + r.fold({ x -> x.text }, { e -> "failed: $e" }))
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                try {
                    resolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    // The media library may still list a deleted file with this name.
                    // Do not lose a finished export over that: use another name.
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    values.put(MediaStore.Video.Media.DISPLAY_NAME, name.removeSuffix(".mp4") + "_$stamp.mp4")
                    resolver.update(uri, values, null, null)
                }
                return uri
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        }

        /** Codec config buffers of a track, joined. */
        fun configOf(f: MediaFormat): ByteArray {
            var out = ByteArray(0)
            for (k in listOf("csd-0", "csd-1")) {
                val b = if (f.containsKey(k)) f.getByteBuffer(k) ?: continue else continue
                out += ByteArray(b.remaining()).also { b.duplicate().get(it) }
            }
            return out
        }

        /** Reads stream info and every keyframe position (from the sample table, no decoding). */
        fun probe(ctx: Context, uri: Uri): VideoInfo {
            var name = uri.lastPathSegment ?: "video"
            var size = 0L
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }

            val ex = MediaExtractor()
            try {
                ex.setDataSource(ctx, uri, null)
                var vt = -1
                var at = -1
                for (i in 0 until ex.trackCount) {
                    val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                    if (vt < 0 && mime.startsWith("video/")) vt = i
                    else if (at < 0 && mime.startsWith("audio/")) at = i
                }
                require(vt >= 0) { "Nincs videósáv a fájlban." }
                val vf = ex.getTrackFormat(vt)
                var af = if (at >= 0) ex.getTrackFormat(at) else null

                val mmr = MediaMetadataRetriever()
                var rotation = 0
                var location: Pair<Float, Float>? = null
                var durationUs = if (vf.containsKey(MediaFormat.KEY_DURATION)) vf.getLong(MediaFormat.KEY_DURATION) else 0L
                try {
                    mmr.setDataSource(ctx, uri)
                    rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (durationUs <= 0) {
                        durationUs = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
                    }
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let { loc ->
                        Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(loc)?.let {
                            location = it.groupValues[1].toFloat() to it.groupValues[2].toFloat()
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { mmr.release() }
                }
                if (rotation == 0 && vf.containsKey(MediaFormat.KEY_ROTATION)) rotation = vf.getInteger(MediaFormat.KEY_ROTATION)

                ex.selectTrack(vt)
                val keys = ArrayList<Long>()
                var count = 0
                var lastT = 0L
                while (true) {
                    val t = ex.sampleTime
                    if (t < 0) break
                    if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) keys.add(t)
                    lastT = max(lastT, t)
                    count++
                    ex.advance()
                }
                if (durationUs <= 0) durationUs = lastT
                var fps = 0.0
                if (vf.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    fps = runCatching { vf.getNumber(MediaFormat.KEY_FRAME_RATE)?.toDouble() ?: 0.0 }.getOrDefault(0.0)
                }
                if (fps <= 1 && durationUs > 0) fps = count * 1_000_000.0 / durationUs

                // the stated length can leave out the end when the first picture doesn't come at zero
                if (fps > 1) durationUs = max(durationUs, lastT + (1_000_000 / fps).toLong())

                // In some fragmented files the extractor gives up on the sound early, or at once.
                var soundFault: String? = null
                if (at >= 0) {
                    val s = SoundFiller.check(ctx, uri, at) { false }
                    val stated = if (af!!.containsKey(MediaFormat.KEY_DURATION)) af.getLong(MediaFormat.KEY_DURATION) else 0L
                    Log.i("Videovago", "sound: samples ${s.samples}, ${s.firstUs}..${s.lastUs}, stated $stated, video $durationUs, holes ${s.holes.take(4)}")
                    if (s.samples == 0) {
                        soundFault = "nem olvasható"
                        at = -1
                        af = null
                    } else if (s.lastUs + 1_000_000 < durationUs && (s.lastUs + 1_000_000 < stated || runCatching {
                            ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { Mp4Timing.fragmented(it.fileDescriptor) }
                        }.getOrDefault(false))) {
                        soundFault = "csak ${fmt(s.lastUs)}-ig olvasható"
                    }
                }

                val mime = vf.getString(MediaFormat.KEY_MIME) ?: "?"
                val width = vf.getInteger(MediaFormat.KEY_WIDTH)
                val height = vf.getInteger(MediaFormat.KEY_HEIGHT)
                val canCrop = LosslessCrop.supports(mime) && runCatching {
                    val csd = vf.getByteBuffer("csd-0")!!
                    val bytes = ByteArray(csd.remaining()).also { csd.duplicate().get(it) }
                    val (w, h) = LosslessCrop.sizeOf(mime, bytes)!!
                    w >= width && h >= height
                }.getOrDefault(false)

                val transfer = if (vf.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) vf.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
                val highDepth = transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084 ||
                    LosslessCrop.supports(mime) &&
                    runCatching { LosslessCrop.isHighBitDepth(mime, configOf(vf)) }.getOrDefault(false)
                val sf = af
                fun audioInt(k: String) = if (sf != null && sf.containsKey(k)) sf.getInteger(k) else 0
                val audioLc = sf != null && sf.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC &&
                    configOf(sf).firstOrNull()?.let { (it.toInt() and 0xff) shr 3 == 2 } == true

                return VideoInfo(
                    name = name,
                    sizeBytes = size,
                    durationUs = durationUs,
                    width = width,
                    height = height,
                    rotation = ((rotation % 360) + 360) % 360,
                    fps = fps,
                    videoMime = mime,
                    audioMime = sf?.getString(MediaFormat.KEY_MIME),
                    videoTrack = vt,
                    audioTrack = at,
                    keyframes = keys.sorted().toLongArray(),
                    location = location,
                    canCrop = canCrop,
                    highDepth = highDepth,
                    audioRate = audioInt(MediaFormat.KEY_SAMPLE_RATE),
                    audioChannels = audioInt(MediaFormat.KEY_CHANNEL_COUNT),
                    audioIsLc = audioLc,
                    soundFault = soundFault,
                )
            } finally {
                ex.release()
            }
        }

        /**
         * Decodes the first picture of a cropped file with this phone's default decoder and checks
         * its size. Some decoders mishandle large crops (Android's software H.264 decoder keeps only
         * 8 bits of each offset). Null when it could not be decided.
         */
        fun decodesCropped(ctx: Context, uri: Uri, crop: PxRect): Boolean? {
            val ex = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                ex.setDataSource(ctx, uri, null)
                val track = (0 until ex.trackCount).first {
                    ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
                }
                val fmt = ex.getTrackFormat(track)
                ex.selectTrack(track)
                val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
                codec = c
                c.configure(fmt, null, null, 0)
                c.start()
                val bi = MediaCodec.BufferInfo()
                var fed = false
                val deadline = System.nanoTime() + 4_000_000_000L
                while (System.nanoTime() < deadline) {
                    if (!fed) {
                        val i = c.dequeueInputBuffer(5_000)
                        if (i >= 0) {
                            val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                            if (n < 0) {
                                c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                fed = true
                            } else {
                                c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val o = c.dequeueOutputBuffer(bi, 5_000)
                    if (o < 0) continue
                    val f = c.getOutputFormat(o)
                    fun size(from: String, to: String, whole: String) =
                        if (f.containsKey(from) && f.containsKey(to)) f.getInteger(to) - f.getInteger(from) + 1
                        else f.getInteger(whole)
                    return size("crop-left", "crop-right", MediaFormat.KEY_WIDTH) == crop.w &&
                        size("crop-top", "crop-bottom", MediaFormat.KEY_HEIGHT) == crop.h
                }
                return null
            } catch (e: Exception) {
                return null
            } finally {
                runCatching { codec?.release() }
                ex.release()
            }
        }

        fun prevKey(keys: LongArray, t: Long, strict: Boolean = false): Long {
            if (keys.isEmpty()) return t
            var lo = 0
            var hi = keys.size - 1
            var ans = keys[0]
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val ok = if (strict) keys[mid] < t - 500 else keys[mid] <= t + 500
                if (ok) { ans = keys[mid]; lo = mid + 1 } else hi = mid - 1
            }
            return ans
        }

        fun nextKey(keys: LongArray, t: Long, fallback: Long): Long {
            var lo = 0
            var hi = keys.size - 1
            var ans = fallback
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (keys[mid] > t + 500) { ans = keys[mid]; hi = mid - 1 } else lo = mid + 1
            }
            return ans
        }

        fun fmt(us: Long): String {
            val ms = max(us, 0) / 1000
            val h = ms / 3_600_000
            val m = (ms / 60_000) % 60
            val s = (ms / 1000) % 60
            val f = ms % 1000
            return if (h > 0) String.format(Locale.US, "%d:%02d:%02d.%03d", h, m, s, f)
            else String.format(Locale.US, "%02d:%02d.%03d", m, s, f)
        }
    }
}
