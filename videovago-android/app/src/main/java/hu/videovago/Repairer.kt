package hu.videovago

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileOutputStream
import java.io.IOException

/**
 * Repairs videos whose beginning (or all of it) is skipped by some players, see [Mp4Timing].
 * The repaired video is a byte-for-byte copy with a corrected index; the original is kept.
 */
class Repairer(private val ctx: Context) {
    @Volatile
    var cancelled = false

    /** @property saved the repaired copy, or null if there was nothing to correct */
    class Result(val name: String, val saved: Uri?, val report: Mp4Timing.Report)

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
        if (!report.changed) return Result(name, null, report)

        val base = LosslessCutter.cleanName(name.substringBeforeLast('.').substringAfterLast('/')) ?: "video"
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
        // only call it repaired if the copy really is
        val after = ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { Mp4Timing.fix(it.fileDescriptor, dryRun = true) }
        if (after.changed || after.skipped > 0) {
            runCatching { ctx.contentResolver.delete(uri, null, null) }
            throw IOException("A javítás nem sikerült. (${report.text})")
        }
        return Result(name, uri, report)
    }
}
