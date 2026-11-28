package com.illrock.driveplayer.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import com.illrock.driveplayer.sort.SortSpec
import com.illrock.driveplayer.sort.comparatorFor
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

    /**
     * Every playable audio file below [folderId], depth-first. Within each folder the tracks
     * (and the subfolders) follow [sort].
     */
    suspend fun listAudioRecursive(
        folderId: String,
        sort: SortSpec = SortSpec(),
        onProgress: (foundSoFar: Int) -> Unit = {},
    ): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        val cmp = comparatorFor<DriveFile>(sort)
        suspend fun walk(id: String, depth: Int) {
            coroutineContext.ensureActive()
            if (depth > 30) return // guard against shortcut loops
            val children = listChildren(id)
            children.filter { it.isAudio }.sortedWith(cmp).forEach { out += it }
            onProgress(out.size)
            children.filter { it.isFolder }.sortedWith(cmp).forEach { walk(it.id, depth + 1) }
        }
        walk(folderId, 0)
        return out
    }

    /** Downloads bytes [start, endInclusive] of a file with an HTTP Range request. */
    suspend fun downloadRange(fileId: String, start: Long, endInclusive: Long): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(DriveHttp.mediaUrl(fileId))
            .header("Range", "bytes=$start-$endInclusive")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw DriveHttpException(response.code, null)
            val body = response.body
            if (response.code == 206) return@use body.bytes()
            // Server ignored Range (200): read only what we asked for.
            val want = (endInclusive - start + 1).toInt()
            val src = body.byteStream()
            if (start > 0) src.skip(start)
            val buf = ByteArray(want)
            var n = 0
            while (n < want) { val r = src.read(buf, n, want - n); if (r < 0) break; n += r }
            buf.copyOf(n)
        }
    }

    /** Whole (small) file, e.g. a folder cover image. */
    suspend fun download(fileId: String, maxBytes: Long = 15_000_000): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(DriveHttp.mediaUrl(fileId)).build()).execute().use { response ->
            if (!response.isSuccessful) throw DriveHttpException(response.code, null)
            val len = response.body.contentLength()
            if (len > maxBytes) throw DriveHttpException(413, "too large")
            response.body.bytes()
        }
    }

    /** Drive-wide name search: folders and audio files whose name contains [text]. */
    suspend fun search(text: String): List<DriveFile> = withContext(Dispatchers.IO) {
        val safe = text.replace("\\", "\\\\").replace("'", "\\'")
        val url = "${DriveHttp.API_BASE}/files".toHttpUrl().newBuilder()
            .addQueryParameter(
                "q",
                "name contains '$safe' and trashed = false and " +
                    "(mimeType = '${DriveFile.FOLDER_MIME}' or mimeType contains 'audio/' or mimeType = 'application/ogg' " +
                    "or mimeType = 'application/octet-stream')",
            )
            .addQueryParameter("fields", "files($FILE_FIELDS)")
            .addQueryParameter("pageSize", "200")
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("includeItemsFromAllDrives", "true")
            .build()
        execute(Request.Builder().url(url).build()) { json.decodeFromString<DriveFileList>(it) }.files
            .filter { it.isFolder || it.isAudio }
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
        private const val FILE_FIELDS = "id, name, mimeType, size, modifiedTime, createdTime, parents"
    }
}
