package hu.videovago

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileOutputStream
import java.io.IOException

/**
 * Repairs videos whose beginning (or all of it) is skipped by some players: cuts that start at
 * an open keyframe, see [AvcStart], and wrong start points in the index, see [Mp4Timing].
 * A repaired copy is saved without re-encoding; the original is kept.
 */
class Repairer(private val ctx: Context) {
    @Volatile
    var cancelled = false

    /** @property saved the repaired copy, or null if there was nothing to correct */
    class Result(val name: String, val saved: Uri?, val report: Mp4Timing.Report, val open: Int, val text: String)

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
        if (info.videoMime == LosslessCrop.AVC) {
            val check = OpenStarts.inFile(ctx, src, info.videoTrack, { cancelled }) { onProgress(0.3f * it / length) }
            text += ", ${check.text}"
            if (check.plan.times.isNotEmpty()) {
                val cutter = LosslessCutter(ctx, src, info)
                val uri = cutter.repair("${base}_javitott.mp4", check.plan) {
                    if (cancelled) cutter.cancelled = true
                    onProgress(0.3f + 0.6f * it / length)
                }
                verify(uri, text) {
                    val now = LosslessCutter.probe(ctx, uri)
                    val after = OpenStarts.inFile(ctx, uri, now.videoTrack, { cancelled }) { onProgress(0.9f + 0.1f * it / length) }
                    after.plan.times.isEmpty() && after.samples == check.samples
                }
                return Result(name, uri, report, check.plan.times.size, text)
            }
        }
        if (!report.changed) return Result(name, null, report, 0, text)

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
        return Result(name, uri, report, 0, text)
    }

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
