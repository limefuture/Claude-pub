package com.illrock.driveplayer.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.illrock.driveplayer.sort.SortableFile

/** One audio file found under a library (favorite) folder. */
@Entity(
    tableName = "tracks",
    indices = [Index("folderId"), Index("rootId"), Index("albumKey"), Index("artist")],
)
data class TrackEntity(
    @PrimaryKey val fileId: String,
    val name: String,
    val folderId: String,
    val folderName: String,
    val rootId: String,
    val mimeType: String,
    val size: Long?,
    val modifiedTime: String?,
    val createdTime: String?,
    // Tags (or guesses from the file/folder names when the file has none)
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val year: Int?,
    val genre: String?,
    val durationMs: Long?,
    val sampleRate: Int?,
    val bitrateKbps: Int?,
    val rgTrackGain: Float?,
    val rgTrackPeak: Float?,
    val rgAlbumGain: Float?,
    val rgAlbumPeak: Float?,
    /** Local cover file (embedded art, else the folder's cover.jpg …). */
    val coverPath: String?,
    /** True when values came from real tags, false when guessed from names. */
    val hasTags: Boolean,
    /** Groups tracks into albums: "albumartist|album" (lower-case). */
    val albumKey: String,
    val scannedAt: Long,
) : SortableFile {
    override val sortName: String get() = name
    override val sortModified: String? get() = modifiedTime
    override val sortCreated: String? get() = createdTime
    override val sortSize: Long? get() = size
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
}

/** Folders seen while scanning; used for folder covers in the browser. */
@Entity(tableName = "folders", indices = [Index("rootId")])
data class FolderEntity(
    @PrimaryKey val folderId: String,
    val name: String,
    val parentId: String?,
    val rootId: String,
    val coverFileId: String?,
    val coverModified: String?,
    val coverPath: String?,
)

data class AlbumRow(
    val albumKey: String,
    val album: String,
    val artist: String,
    val year: Int?,
    val trackCount: Int,
    val durationMs: Long?,
    val coverPath: String?,
)

data class ArtistRow(
    val artist: String,
    @ColumnInfo(name = "albumCount") val albumCount: Int,
    @ColumnInfo(name = "trackCount") val trackCount: Int,
    val coverPath: String?,
)
