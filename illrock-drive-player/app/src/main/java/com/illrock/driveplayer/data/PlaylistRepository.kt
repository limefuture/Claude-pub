package com.illrock.driveplayer.data

import com.illrock.driveplayer.data.db.FavoriteTrackEntity
import com.illrock.driveplayer.data.db.PlaylistDao
import com.illrock.driveplayer.data.db.PlaylistEntity
import com.illrock.driveplayer.data.db.PlaylistItemEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Playlists and favorite tracks (both may hold any Drive audio file, not only library ones). */
class PlaylistRepository(val dao: PlaylistDao) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val playlists = dao.observePlaylists()
    val favoriteIds: StateFlow<Set<String>> = dao.observeFavoriteIds().map { it.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    suspend fun create(name: String): Long {
        val now = System.currentTimeMillis()
        return dao.insertPlaylist(PlaylistEntity(name = name.trim().ifBlank { "Új lista" }, createdAt = now, updatedAt = now))
    }

    fun rename(id: Long, name: String) = scope.launch { dao.rename(id, name.trim(), System.currentTimeMillis()) }
    fun delete(id: Long) = scope.launch { dao.deletePlaylist(id) }

    /** Appends [refs]; files already in the list are skipped. @return (added, skipped). */
    suspend fun add(playlistId: Long, refs: List<TrackRef>): Pair<Int, Int> {
        val existing = dao.items(playlistId)
        val have = existing.mapTo(HashSet()) { it.fileId }
        val now = System.currentTimeMillis()
        var pos = (existing.maxOfOrNull { it.position } ?: -1) + 1
        val fresh = refs.distinctBy { it.fileId }.filter { it.fileId !in have }
        dao.insertItems(fresh.mapIndexed { i, r ->
            PlaylistItemEntity(
                playlistId = playlistId, position = pos++, addedAt = now + i, fileId = r.fileId, name = r.name,
                mimeType = r.mimeType, size = r.size, folderName = r.folderName,
                modifiedTime = r.modifiedTime, createdTime = r.createdTime,
            )
        })
        dao.touch(playlistId, now)
        return fresh.size to (refs.size - fresh.size)
    }

    fun removeItem(itemId: Long) = scope.launch { dao.deleteItem(itemId) }
    fun reorder(orderedItemIds: List<Long>) = scope.launch { dao.reorder(orderedItemIds) }

    fun isFavorite(fileId: String) = fileId in favoriteIds.value

    /** @return true if it is a favorite afterwards. */
    fun toggleFavorite(r: TrackRef): Boolean {
        val nowFav = !isFavorite(r.fileId)
        scope.launch {
            if (nowFav) dao.upsertFavorite(
                FavoriteTrackEntity(r.fileId, System.currentTimeMillis(), r.name, r.mimeType, r.size, r.folderName, r.modifiedTime, r.createdTime)
            ) else dao.deleteFavorite(r.fileId)
        }
        return nowFav
    }
}
