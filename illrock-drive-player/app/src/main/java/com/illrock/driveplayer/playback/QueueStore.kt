package com.illrock.driveplayer.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.illrock.driveplayer.drive.DriveHttp
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors

@Serializable
data class SavedItem(
    val mediaId: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val durationMs: Long? = null,
    val artworkUri: String? = null,
    val ext: String? = null,
    val size: Long? = null,
    val folder: String? = null,
)

@Serializable
data class SavedQueue(
    val items: List<SavedItem>,
    /** mediaIds in unshuffled order while shuffle was on. */
    val originalOrder: List<String>? = null,
)

/**
 * Persists the play queue (JSON file, written only when the queue changes) and the
 * current index/position (SharedPreferences, written often and cheaply).
 */
class QueueStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "queue.json")
    private val prefs = context.applicationContext.getSharedPreferences("queue", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val io = Executors.newSingleThreadExecutor()

    data class Restored(val items: List<MediaItem>, val index: Int, val positionMs: Long, val originalOrder: List<String>?)

    fun saveQueue(items: List<MediaItem>, originalOrder: List<String>?) {
        val saved = SavedQueue(items.map { it.toSaved() }, originalOrder)
        io.execute {
            runCatching {
                val tmp = File(file.parentFile, "queue.json.tmp")
                tmp.writeText(json.encodeToString(saved))
                tmp.renameTo(file)
            }
        }
    }

    fun savePosition(mediaId: String?, index: Int, positionMs: Long) {
        prefs.edit().putString("mediaId", mediaId).putInt("index", index).putLong("position", positionMs).apply()
    }

    fun load(): Restored? = runCatching {
        if (!file.exists()) return null
        val q = json.decodeFromString<SavedQueue>(file.readText())
        if (q.items.isEmpty()) return null
        val items = q.items.map { it.toMediaItem() }
        val savedId = prefs.getString("mediaId", null)
        val index = items.indexOfFirst { it.mediaId == savedId }.takeIf { it >= 0 }
            ?: prefs.getInt("index", 0).coerceIn(items.indices)
        Restored(items, index, prefs.getLong("position", 0L).coerceAtLeast(0), q.originalOrder)
    }.getOrNull()

    private fun MediaItem.toSaved(): SavedItem {
        val m = mediaMetadata
        val e = m.extras
        return SavedItem(
            mediaId = mediaId,
            title = m.title?.toString(), artist = m.artist?.toString(), album = m.albumTitle?.toString(),
            albumArtist = m.albumArtist?.toString(), trackNumber = m.trackNumber, durationMs = m.durationMs,
            artworkUri = m.artworkUri?.toString(),
            ext = e?.getString(MediaKeys.EXT), size = e?.getLong(MediaKeys.SIZE)?.takeIf { it > 0 },
            folder = e?.getString(MediaKeys.FOLDER),
        )
    }

    private fun SavedItem.toMediaItem(): MediaItem {
        val fileId = MediaKeys.fileIdOf(mediaId)
        val extras = Bundle().apply {
            putString(MediaKeys.FILE_ID, fileId)
            putString(MediaKeys.EXT, ext)
            size?.let { putLong(MediaKeys.SIZE, it) }
            putString(MediaKeys.FOLDER, folder)
        }
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(DriveHttp.mediaUrl(fileId))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title).setArtist(artist).setAlbumTitle(album).setAlbumArtist(albumArtist)
                    .setTrackNumber(trackNumber).setDurationMs(durationMs)
                    .apply { artworkUri?.let { setArtworkUri(Uri.parse(it)) } }
                    .setIsPlayable(true).setIsBrowsable(false)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }
}
