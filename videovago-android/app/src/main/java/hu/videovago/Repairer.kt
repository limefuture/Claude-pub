package hu.videovago

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileOutputStream
import java.io.IOException

/**
 * Repairs videos whose beginning (or all of it) is skipped by some players: sound that is missing
 * or starts late, see [SoundFiller], cuts at an open keyframe, see [AvcStart], and wrong start points in the index, see [Mp4Timing].
 * A repaired copy is saved without re-encoding; the original is kept.
 */
class Repairer(private val ctx: Context) {
    @Volatile
    var cancelled = false

    /** @property saved the repaired copy, or null if there was nothing to correct */
    class Result(val name: String, val saved: Uri?, val report: Mp4Timing.Report, val open: Int, val sound: String?, val text: String)

    fun repair(src: Uri, onProgress: (Float) -> Unit): Result {
        var name = src.lastPathSegment ?: "video"
        var size = -1L
        ctx.contentResolver.query(src, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        val report = ctx.contentResolver.openFileDescriptor(src, "r")?.use { Mp4Timing.fix(it.fileDescriptor, dryRun = true) }
            ?: throw IOException("A videó nem olvasható.")
        val base = LosslessCutter.cleanName(name.substringBeforeLast('.').substringAfterLast('/')) ?: "video"

        val info = LosslessCutter.probe(ctx, src)
        val length = info.durationUs.coerceAtLeast(1).toFloat()
        var text = "${info.videoMime}, ${report.text}"
        val first = info.keyframes.firstOrNull() ?: 0L

        /** What is wrong with the sound of a file, in words; null if nothing. */
        fun fault(s: SoundFiller.Check?, first: Long): String? = when {
            s == null -> null
            s.samples == 0 -> "üres hangsáv volt benne, azt kivettem"
            s.firstUs - first > SoundFiller.HOLE_US -> "a hangja csak ${seconds(s.firstUs - first)} mp-nél kezdődött, előtte most csend van"
            s.holes.isNotEmpty() -> "a hangjából ${s.holes.size} helyen hiányzott egy rész, ott most csend van"
            else -> null
        }
        var sound = if (info.audioTrack < 0) null else SoundFiller.check(ctx, src, info.audioTrack) { cancelled }
        if (sound == null && report.emptySound) sound = SoundFiller.Check(0, 0, 0, emptyList())
        text += if (sound == null) ", no sound" else ", sound ${info.audioMime} ${info.audioRate}/${info.audioChannels} " +
            "samples ${sound.samples}, first ${sound.firstUs} (picture $first), last ${sound.lastUs} of ${info.durationUs}, holes ${sound.holes.size} ${sound.holes.take(6)}"
        val filler = if (info.audioTrack < 0) null else SoundFiller.of(ctx, src, info.audioTrack)
        if (filler == null) text += ", sound can't be filled"
        // a copy must not lose sound that is there but can't be read
        val lost = info.soundFault != null && !report.emptySound
        if (lost) text += ", sound: ${info.soundFault}"
        // holes can only be filled in a known format
        val bad = fault(sound, first).takeIf { !lost && (filler != null || sound?.samples == 0) }

        val check = if (info.videoMime != LosslessCrop.AVC) null
        else OpenStarts.inFile(ctx, src, info.videoTrack, { cancelled }) { onProgress(0.3f * it / length) }
        if (check != null) text += ", ${check.text}"
        val plan = check?.plan?.takeIf { !lost } ?: OpenStarts.NONE
        if (plan.times.isNotEmpty() || bad != null) {
            val cutter = LosslessCutter(ctx, src, info)
            val uri = cutter.repair("${base}_javitott.mp4", plan, keepAudio = sound != null && sound.samples > 0) {
                if (cancelled) cutter.cancelled = true
                onProgress(0.3f + 0.6f * it / length)
            }
            verify(uri, text) {
                val now = LosslessCutter.probe(ctx, uri)
                val after = if (check == null) null
                else OpenStarts.inFile(ctx, uri, now.videoTrack, { cancelled }) { onProgress(0.9f + 0.1f * it / length) }
                val heard = if (now.audioTrack < 0) null else SoundFiller.check(ctx, uri, now.audioTrack) { cancelled }
                (after == null || after.plan.times.isEmpty() && after.samples == check?.samples) &&
                    now.keyframes.size == info.keyframes.size &&
                    (bad == null || fault(heard, now.keyframes.first()) == null) && (heard?.samples ?: 0) >= (sound?.samples ?: 0) - 4
            }
            return Result(name, uri, report, plan.times.size, bad, text)
        }
        if (!report.changed) return Result(name, null, report, 0, null, text)

        val uri = LosslessCutter.saveVideo(ctx, "${base}_javitott.mp4") { fd ->       // saveVideo corrects the index
            val input = ctx.contentResolver.openInputStream(src) ?: throw IOException("A videó nem olvasható.")
            input.use {
                val out = FileOutputStream(fd)
                val buf = ByteArray(1 shl 20)
                var done = 0L
                while (true) {
                    if (cancelled) throw LosslessCutter.Cancelled()
                    val k = it.read(buf)
                    if (k < 0) break
                    out.write(buf, 0, k)
                    done += k
                    if (size > 0) onProgress(done.toFloat() / size)
                }
                if (size > 0 && done != size) throw IOException("A videó másolása félbeszakadt.")
            }
        }
        verify(uri, text) {
            val after = ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { Mp4Timing.fix(it.fileDescriptor, dryRun = true) }
            !after.changed && after.skipped == 0
        }
        return Result(name, uri, report, 0, null, text)
    }

    private fun seconds(us: Long) = String.format(java.util.Locale("hu"), "%.1f", us / 1e6)

    /** Only call it repaired if the copy really is. */
    private fun verify(uri: Uri, text: String, good: () -> Boolean) {
        try {
            if (!good()) throw IOException("A javítás nem sikerült. ($text)")
        } catch (e: Exception) {
            runCatching { ctx.contentResolver.delete(uri, null, null) }
            throw e
        }
    }
}
