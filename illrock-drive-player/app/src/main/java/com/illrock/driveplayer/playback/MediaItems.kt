package com.illrock.driveplayer.playback

import android.net.Uri
import android.os.Bundle
import com.illrock.driveplayer.data.db.TrackEntity
import java.io.File
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.illrock.driveplayer.drive.AudioFormats
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.drive.DriveHttp
import java.util.concurrent.atomic.AtomicLong

/**
 * Queue entries use a unique mediaId "<driveFileId>#<n>" so the same file can sit in the
 * queue twice and entries survive metadata updates. [fileIdOf] recovers the Drive id.
 */
object MediaKeys {
    const val FILE_ID = "fileId"
    const val EXT = "ext"
    const val SIZE = "size"
    const val FOLDER = "folder"
    const val TAGGED = "tagged"

    private val counter = AtomicLong(System.nanoTime() and 0xFFFFFF)
    fun newEntryId(fileId: String) = "$fileId#${counter.incrementAndGet()}"
    fun fileIdOf(mediaId: String) = mediaId.substringBefore('#')
}

fun DriveFile.toMediaItem(folderName: String?, known: TrackEntity? = null): MediaItem {
    if (known != null) return known.toMediaItem()
    val extras = Bundle().apply {
        putString(MediaKeys.FILE_ID, id)
        putString(MediaKeys.EXT, AudioFormats.extensionOf(name))
        sizeBytes?.let { putLong(MediaKeys.SIZE, it) }
        putString(MediaKeys.FOLDER, folderName)
    }
    return MediaItem.Builder()
        .setMediaId(MediaKeys.newEntryId(id))
        .setUri(DriveHttp.mediaUrl(id))
        .setMediaMetadata(
            MediaMetadata.Builder()
                // Filename/folder are fallbacks; real tags replace them once the stream is parsed.
                .setTitle(name.substringBeforeLast('.'))
                .setArtist(folderName)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(extras)
                .build()
        )
        .build()
}

/** Items arriving from a controller may lack their URI – rebuild it from the mediaId. */
fun MediaItem.withPlayableUri(): MediaItem =
    if (localConfiguration != null) this
    else buildUpon().setUri(DriveHttp.mediaUrl(MediaKeys.fileIdOf(mediaId))).build()

val MediaItem.fileId: String get() = MediaKeys.fileIdOf(mediaId)

/** "Artist - Album" (or whatever part exists). */
fun MediaMetadata.subtitleLine(): String =
    listOfNotNull(artist?.toString()?.takeIf { it.isNotBlank() }, albumTitle?.toString()?.takeIf { it.isNotBlank() })
        .distinct().joinToString(" - ")

/** Library track → MediaItem with real tags and the cached cover (shown before streaming starts). */
fun TrackEntity.toMediaItem(): MediaItem {
    val extras = Bundle().apply {
        putString(MediaKeys.FILE_ID, fileId)
        putString(MediaKeys.EXT, extension)
        size?.let { putLong(MediaKeys.SIZE, it) }
        putString(MediaKeys.FOLDER, folderName)
    }
    return MediaItem.Builder()
        .setMediaId(MediaKeys.newEntryId(fileId))
        .setUri(DriveHttp.mediaUrl(fileId))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(albumArtist)
                .setTrackNumber(trackNumber)
                .setReleaseYear(year)
                .setGenre(genre)
                .setDurationMs(durationMs)
                .apply { coverPath?.let { setArtworkUri(Uri.fromFile(File(it))) } }
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(extras)
                .build()
        )
        .build()
}
