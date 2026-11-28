package com.illrock.driveplayer.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query(
        """SELECT p.id, p.name, p.createdAt, p.updatedAt,
           (SELECT COUNT(*) FROM playlist_items i WHERE i.playlistId = p.id) AS itemCount,
           (SELECT i.fileId FROM playlist_items i WHERE i.playlistId = p.id ORDER BY i.position LIMIT 1) AS firstFileId
           FROM playlists p ORDER BY p.name COLLATE NOCASE"""
    )
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists WHERE id = :id") fun observePlaylist(id: Long): Flow<PlaylistEntity?>
    @Query("SELECT * FROM playlist_items WHERE playlistId = :id ORDER BY position") fun observeItems(id: Long): Flow<List<PlaylistItemEntity>>
    @Query("SELECT * FROM playlist_items WHERE playlistId = :id ORDER BY position") suspend fun items(id: Long): List<PlaylistItemEntity>

    @Insert suspend fun insertPlaylist(p: PlaylistEntity): Long
    @Query("UPDATE playlists SET name = :name, updatedAt = :now WHERE id = :id") suspend fun rename(id: Long, name: String, now: Long)
    @Query("UPDATE playlists SET updatedAt = :now WHERE id = :id") suspend fun touch(id: Long, now: Long)
    @Query("DELETE FROM playlists WHERE id = :id") suspend fun deletePlaylistRow(id: Long)
    @Query("DELETE FROM playlist_items WHERE playlistId = :id") suspend fun deleteItemsOf(id: Long)

    @Transaction
    suspend fun deletePlaylist(id: Long) { deleteItemsOf(id); deletePlaylistRow(id) }

    @Insert suspend fun insertItems(items: List<PlaylistItemEntity>)
    @Query("DELETE FROM playlist_items WHERE id = :itemId") suspend fun deleteItem(itemId: Long)
    @Query("UPDATE playlist_items SET position = :position WHERE id = :itemId") suspend fun setPosition(itemId: Long, position: Int)

    /** Rewrites positions so they follow [orderedIds]. */
    @Transaction
    suspend fun reorder(orderedIds: List<Long>) { orderedIds.forEachIndexed { i, id -> setPosition(id, i) } }

    // --- favorites ---
    @Upsert suspend fun upsertFavorite(f: FavoriteTrackEntity)
    @Query("DELETE FROM favorite_tracks WHERE fileId = :fileId") suspend fun deleteFavorite(fileId: String)
    @Query("SELECT * FROM favorite_tracks ORDER BY addedAt DESC") fun observeFavorites(): Flow<List<FavoriteTrackEntity>>
    @Query("SELECT fileId FROM favorite_tracks") fun observeFavoriteIds(): Flow<List<String>>
}
