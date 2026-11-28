package com.illrock.driveplayer.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.coroutineContext

/** Thin Google Drive REST v3 client. */
class DriveApi(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    /** All non-trashed children of a folder; folders first, then by natural name order. */
    suspend fun listChildren(folderId: String): List<DriveFile> {
        val result = mutableListOf<DriveFile>()
        var pageToken: String? = null
        do {
            val page = listPage(folderId, pageToken)
            result += page.files
            pageToken = page.nextPageToken
        } while (pageToken != null)
        return result
    }

    /** Every playable audio file below [folderId], depth-first, in folder/name order. */
    suspend fun listAudioRecursive(
        folderId: String,
        onProgress: (foundSoFar: Int) -> Unit = {},
    ): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        suspend fun walk(id: String, depth: Int) {
            coroutineContext.ensureActive()
            if (depth > 30) return // guard against shortcut loops
            val children = listChildren(id)
            children.filter { it.isAudio }.forEach { out += it }
            onProgress(out.size)
            children.filter { it.isFolder }.forEach { walk(it.id, depth + 1) }
        }
        walk(folderId, 0)
        return out
    }

    suspend fun getFile(fileId: String): DriveFile = withContext(Dispatchers.IO) {
        val url = "${DriveHttp.API_BASE}/files/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("supportsAllDrives", "true")
            .build()
        execute(Request.Builder().url(url).build()) { json.decodeFromString<DriveFile>(it) }
    }

    private suspend fun listPage(folderId: String, pageToken: String?): DriveFileList =
        withContext(Dispatchers.IO) {
            val url = "${DriveHttp.API_BASE}/files".toHttpUrl().newBuilder()
                .addQueryParameter(
                    "q",
                    if (folderId == SHARED_WITH_ME_ID) "sharedWithMe = true and trashed = false"
                    else "'$folderId' in parents and trashed = false",
                )
                .addQueryParameter("fields", "nextPageToken, files($FILE_FIELDS)")
                .addQueryParameter("orderBy", "folder,name_natural")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("supportsAllDrives", "true")
                .addQueryParameter("includeItemsFromAllDrives", "true")
                .apply { if (pageToken != null) addQueryParameter("pageToken", pageToken) }
                .build()
            execute(Request.Builder().url(url).build()) { json.decodeFromString<DriveFileList>(it) }
        }

    private inline fun <T> execute(request: Request, parse: (String) -> T): T {
        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                val msg = runCatching { json.decodeFromString<DriveErrorBody>(body).error?.message }.getOrNull()
                throw DriveHttpException(response.code, msg)
            }
            return parse(body)
        }
    }

    companion object {
        const val ROOT_ID = "root"
        /** Pseudo folder id for "Shared with me". */
        const val SHARED_WITH_ME_ID = "sharedWithMe"
        private const val FILE_FIELDS = "id, name, mimeType, size, modifiedTime, parents"
    }
}
