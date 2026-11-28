package com.illrock.driveplayer.drive

import kotlinx.serialization.Serializable

@Serializable
data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: String? = null,
    val modifiedTime: String? = null,
    val parents: List<String>? = null,
) {
    val isFolder: Boolean get() = mimeType == FOLDER_MIME
    val isAudio: Boolean get() = !isFolder && AudioFormats.isSupported(name, mimeType)
    val sizeBytes: Long? get() = size?.toLongOrNull()

    companion object {
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
    }
}

@Serializable
data class DriveFileList(
    val nextPageToken: String? = null,
    val files: List<DriveFile> = emptyList(),
)

@Serializable
data class DriveErrorBody(val error: DriveErrorDetail? = null)

@Serializable
data class DriveErrorDetail(val code: Int = 0, val message: String? = null)

/** A non-2xx answer from the Drive API. */
class DriveHttpException(val code: Int, message: String?) :
    java.io.IOException("Drive HTTP $code: ${message.orEmpty()}")
