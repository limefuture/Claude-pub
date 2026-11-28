package com.illrock.driveplayer.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.illrock.driveplayer.data.TrackRef
import com.illrock.driveplayer.sort.SortableFile

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "playlist_items", indices = [Index("playlistId")])
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    /** Custom (drag & drop) order. */
    val position: Int,
    val addedAt: Long,
    val fileId: String,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val folderName: String?,
    val modifiedTime: String?,
    val createdTime: String?,
) : SortableFile {
    override val sortName: String get() = name
    override val sortModified: String? get() = modifiedTime
    override val sortCreated: String? get() = createdTime
    override val sortSize: Long? get() = size
    override val sortAdded: Long get() = addedAt
    fun toRef() = TrackRef(fileId, name, mimeType, size, folderName, modifiedTime, createdTime)
}

@Entity(tableName = "favorite_tracks")
data class FavoriteTrackEntity(
    @PrimaryKey val fileId: String,
    val addedAt: Long,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val folderName: String?,
    val modifiedTime: String?,
    val createdTime: String?,
) : SortableFile {
    override val sortName: String get() = name
    override val sortModified: String? get() = modifiedTime
    override val sortCreated: String? get() = createdTime
    override val sortSize: Long? get() = size
    override val sortAdded: Long get() = addedAt
    fun toRef() = TrackRef(fileId, name, mimeType, size, folderName, modifiedTime, createdTime)
}

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val itemCount: Int,
    val firstFileId: String?,
)
