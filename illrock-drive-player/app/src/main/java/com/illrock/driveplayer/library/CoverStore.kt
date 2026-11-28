package com.illrock.driveplayer.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest

/** Saves cover art as small JPEGs in app storage, de-duplicated by content hash. */
class CoverStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "covers").apply { mkdirs() }

    /** @return absolute path of the stored cover, or null if the bytes aren't a decodable image. */
    fun save(bytes: ByteArray): String? {
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        val file = File(dir, "$hash.jpg")
        if (file.exists()) return file.absolutePath
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIZE && bounds.outHeight / (sample * 2) >= MAX_SIZE) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val scaled = if (maxOf(bmp.width, bmp.height) > MAX_SIZE) {
            val f = MAX_SIZE.toFloat() / maxOf(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        } else bmp
        val tmp = File(dir, "$hash.tmp")
        tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        tmp.renameTo(file)
        return file.absolutePath
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    companion object { const val MAX_SIZE = 640 }
}
