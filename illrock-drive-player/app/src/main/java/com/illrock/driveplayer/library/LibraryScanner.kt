package com.illrock.driveplayer.library

import android.util.Log
import com.illrock.driveplayer.data.FavoriteFolder
import com.illrock.driveplayer.data.db.FolderEntity
import com.illrock.driveplayer.data.db.LibraryDao
import com.illrock.driveplayer.data.db.TrackEntity
import com.illrock.driveplayer.drive.AudioFormats
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.auth.AuthRequiredException
import com.illrock.driveplayer.tags.TagReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.coroutineContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class ScanProgress(val phase: Phase, val rootName: String, val done: Int, val total: Int) {
    enum class Phase { LISTING, COVERS, TAGS }
}

data class ScanSummary(val tracks: Int, val newOrChanged: Int, val removed: Int, val failed: Int, val bytesRead: Long)

/**
 * Builds the local library from the favorite (library) folders:
 * 1) walk the folder tree, 2) drop files that disappeared, 3) fetch folder cover images,
 * 4) read tags of new/changed files with Range requests. Unchanged files are never re-read.
 */
class LibraryScanner(
    private val drive: DriveApi,
    private val dao: LibraryDao,
    private val tagReader: TagReader,
    private val covers: CoverStore,
) {
    private data class Found(val file: DriveFile, val folderId: String, val folderName: String, val parentName: String?)
    private data class FolderInfo(val id: String, val name: String, val parentId: String?, val cover: DriveFile?)

    suspend fun scan(roots: List<FavoriteFolder>, onProgress: suspend (ScanProgress) -> Unit): ScanSummary {
        val rootIds = roots.map { it.id }
        if (rootIds.isEmpty()) {
            dao.deleteAllTracks(); dao.deleteAllFolders()
            return ScanSummary(0, 0, 0, 0, 0)
        }
        dao.deleteTracksOutside(rootIds)
        dao.deleteFoldersOutside(rootIds)

        // Nested favorites (a folder and one of its subfolders) must not scan a file twice:
        // the first root that reaches a file owns it.
        val known = dao.allTracks().associateBy { it.fileId }
        val claimed = HashSet<String>()
        var total = 0; var changed = 0; var removed = 0
        val failed = AtomicInteger(); val bytes = AtomicLong()
        for (root in roots) {
            // 1) Walk.
            val found = mutableListOf<Found>()
            val folders = mutableListOf<FolderInfo>()
            suspend fun walk(id: String, name: String, parentId: String?, parentName: String?, depth: Int) {
                coroutineContext.ensureActive()
                if (depth > 30) return
                val children = drive.listChildren(id)
                folders += FolderInfo(id, name, parentId, pickCover(children))
                children.filter { it.isAudio && claimed.add(it.id) }.forEach { found += Found(it, id, name, parentName) }
                onProgress(ScanProgress(ScanProgress.Phase.LISTING, root.name, folders.size, found.size))
                children.filter { it.isFolder }.forEach { walk(it.id, it.name, id, name, depth + 1) }
            }
            walk(root.id, root.name, null, null, 0)

            // 2) Diff against the database.
            val existing = known
            val foundIds = found.mapTo(HashSet()) { it.file.id }
            val gone = dao.tracksOfRoot(root.id).map { it.fileId }.filterNot { it in foundIds || it in claimed }
            if (gone.isNotEmpty()) gone.chunked(500).forEach { dao.deleteTracks(it) }
            removed += gone.size
            val oldFolders = dao.foldersOfRoot(root.id).associateBy { it.folderId }
            val folderIds = folders.mapTo(HashSet()) { it.id }
            oldFolders.keys.filterNot { it in folderIds }.chunked(500).forEach { dao.deleteFolders(it) }

            // 3) Folder covers (cover.jpg, folder.jpg, front.jpg …).
            val folderCover = mutableMapOf<String, String?>()
            val coverJobs = folders.filter { it.cover != null }
            folders.forEach { f -> if (f.cover == null) folderCover[f.id] = null }
            val folderEntities = mutableListOf<FolderEntity>()
            coverJobs.forEachIndexed { i, f ->
                coroutineContext.ensureActive()
                onProgress(ScanProgress(ScanProgress.Phase.COVERS, root.name, i, coverJobs.size))
                val old = oldFolders[f.id]
                val path = if (old?.coverFileId == f.cover!!.id && old.coverModified == f.cover.modifiedTime && old.coverPath != null) {
                    old.coverPath
                } else try {
                    covers.save(drive.download(f.cover.id))
                } catch (e: CancellationException) { throw e } catch (e: AuthRequiredException) { throw e } catch (e: Exception) {
                    Log.w(TAG, "Cover download failed for ${f.name}", e); null
                }
                folderCover[f.id] = path
                if (path != old?.coverPath) dao.setFolderCover(f.id, path, old?.coverPath)
            }
            folders.forEach { f ->
                folderEntities += FolderEntity(f.id, f.name, f.parentId, root.id, f.cover?.id, f.cover?.modifiedTime, folderCover[f.id])
            }
            folderEntities.chunked(500).forEach { dao.upsertFolders(it) }

            // 4) Tags for new / modified files.
            val todo = found.filter { f ->
                val old = existing[f.file.id]
                old == null || old.modifiedTime != f.file.modifiedTime || old.size != f.file.sizeBytes
            }
            changed += todo.size
            total += found.size
            var done = 0
            onProgress(ScanProgress(ScanProgress.Phase.TAGS, root.name, 0, todo.size))
            val gate = Semaphore(PARALLEL)
            todo.chunked(BATCH).forEach { batch ->
                coroutineContext.ensureActive()
                val entities = coroutineScope {
                    batch.map { f ->
                        async {
                            gate.withPermit {
                                val (entity, read) = buildTrack(f, root.id, folderCover[f.folderId])
                                if (read < 0) failed.incrementAndGet()
                                bytes.addAndGet(maxOf(read, 0))
                                entity
                            }
                        }
                    }.awaitAll()
                }
                dao.upsertTracks(entities)
                done += batch.size
                onProgress(ScanProgress(ScanProgress.Phase.TAGS, root.name, done, todo.size))
            }
        }
        return ScanSummary(total, changed, removed, failed.get(), bytes.get())
    }

    /** @return entity + bytes read (-1 when the tag read failed and names were used instead). */
    private suspend fun buildTrack(f: Found, rootId: String, folderCover: String?): Pair<TrackEntity, Long> {
        val file = f.file
        val ext = AudioFormats.extensionOf(file.name)
        val result = try {
            tagReader.read(file.id, file.sizeBytes, ext)
        } catch (e: CancellationException) { throw e } catch (e: AuthRequiredException) { throw e } catch (e: Exception) {
            Log.w(TAG, "Tag read failed: ${file.name}", e); null
        }
        val t = result?.tags
        val guess = NameGuess.fromFileName(file.name)
        val embeddedCover = t?.picture?.let { runCatching { covers.save(it) }.getOrNull() }
        val title = t?.title?.takeIf { it.isNotBlank() } ?: guess.title
        val artist = t?.artist?.takeIf { it.isNotBlank() } ?: guess.artist ?: f.parentName ?: UNKNOWN_ARTIST
        val album = t?.album?.takeIf { it.isNotBlank() } ?: f.folderName
        val albumArtist = t?.albumArtist?.takeIf { it.isNotBlank() }
        val entity = TrackEntity(
            fileId = file.id,
            name = file.name,
            folderId = f.folderId,
            folderName = f.folderName,
            rootId = rootId,
            mimeType = file.mimeType,
            size = file.sizeBytes,
            modifiedTime = file.modifiedTime,
            createdTime = file.createdTime,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            trackNumber = t?.trackNumber ?: guess.trackNumber,
            discNumber = t?.discNumber,
            year = t?.year,
            genre = t?.genre,
            durationMs = t?.durationMs,
            sampleRate = t?.sampleRate,
            bitrateKbps = t?.bitrateKbps,
            rgTrackGain = t?.rgTrackGain,
            rgTrackPeak = t?.rgTrackPeak,
            rgAlbumGain = t?.rgAlbumGain,
            rgAlbumPeak = t?.rgAlbumPeak,
            coverPath = embeddedCover ?: folderCover,
            hasTags = t?.title != null || t?.artist != null,
            // Untagged albums are grouped per folder so different folders never merge.
            albumKey = album.lowercase() + "|" + (albumArtist?.lowercase() ?: f.folderId),
            scannedAt = System.currentTimeMillis(),
        )
        return entity to (result?.bytesFetched ?: -1L)
    }

    private fun pickCover(children: List<DriveFile>): DriveFile? {
        val images = children.filter { it.isImage && (it.sizeBytes ?: 0) < 15_000_000 }
        if (images.isEmpty()) return null
        for (name in COVER_NAMES) {
            images.firstOrNull { it.name.substringBeforeLast('.').equals(name, ignoreCase = true) }?.let { return it }
        }
        images.firstOrNull { n -> COVER_NAMES.any { n.name.lowercase().startsWith(it) } }?.let { return it }
        return images.singleOrNull()
    }

    companion object {
        private const val TAG = "LibraryScanner"
        private const val PARALLEL = 4
        private const val BATCH = 24
        const val UNKNOWN_ARTIST = "Ismeretlen előadó"
        private val COVER_NAMES = listOf("cover", "folder", "front", "album", "albumart", "albumartlarge", "artwork", "art")
    }
}
