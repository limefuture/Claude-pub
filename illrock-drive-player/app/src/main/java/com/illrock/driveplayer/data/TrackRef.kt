package com.illrock.driveplayer.data

import com.illrock.driveplayer.data.db.TrackEntity
import com.illrock.driveplayer.drive.DriveFile

/**
 * Enough about a Drive audio file to show and play it later, even if it isn't in the
 * library (playlists and favorites can hold any Drive file).
 */
data class TrackRef(
    val fileId: String,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val folderName: String?,
    val modifiedTime: String?,
    val createdTime: String?,
)

fun DriveFile.toRef(folderName: String?) = TrackRef(id, name, mimeType, sizeBytes, folderName, modifiedTime, createdTime)
fun TrackEntity.toRef() = TrackRef(fileId, name, mimeType, size, folderName, modifiedTime, createdTime)
fun TrackRef.toDriveFile() = DriveFile(fileId, name, mimeType, size?.toString(), modifiedTime, createdTime)
