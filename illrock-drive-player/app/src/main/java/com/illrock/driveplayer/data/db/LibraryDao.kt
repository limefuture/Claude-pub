package com.illrock.driveplayer.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    // --- tracks ---
    @Upsert suspend fun upsertTracks(tracks: List<TrackEntity>)
    @Query("SELECT * FROM tracks WHERE rootId = :rootId") suspend fun tracksOfRoot(rootId: String): List<TrackEntity>
    @Query("SELECT * FROM tracks") suspend fun allTracks(): List<TrackEntity>
    @Query("DELETE FROM tracks WHERE fileId IN (:ids)") suspend fun deleteTracks(ids: List<String>)
    @Query("DELETE FROM tracks WHERE rootId NOT IN (:rootIds)") suspend fun deleteTracksOutside(rootIds: List<String>)
    @Query("DELETE FROM tracks") suspend fun deleteAllTracks()
    @Query("UPDATE tracks SET coverPath = :path WHERE folderId = :folderId AND (coverPath IS NULL OR coverPath = :oldPath)")
    suspend fun setFolderCover(folderId: String, path: String?, oldPath: String?)

    @Query("SELECT * FROM tracks") fun observeAllTracks(): Flow<List<TrackEntity>>
    @Query("SELECT * FROM tracks WHERE folderId = :folderId") fun observeFolder(folderId: String): Flow<List<TrackEntity>>
    @Query("SELECT * FROM tracks WHERE albumKey = :albumKey ORDER BY discNumber, trackNumber, name")
    fun observeAlbum(albumKey: String): Flow<List<TrackEntity>>
    @Query("SELECT * FROM tracks WHERE artist = :artist OR albumArtist = :artist ORDER BY album, discNumber, trackNumber, name")
    fun observeArtist(artist: String): Flow<List<TrackEntity>>
    @Query("SELECT COUNT(*) FROM tracks") fun observeTrackCount(): Flow<Int>

    @Query(
        """SELECT albumKey, album, COALESCE(MAX(albumArtist), MAX(artist)) AS artist, MAX(year) AS year,
           COUNT(*) AS trackCount, SUM(durationMs) AS durationMs, MAX(coverPath) AS coverPath
           FROM tracks GROUP BY albumKey ORDER BY album COLLATE NOCASE"""
    )
    fun observeAlbums(): Flow<List<AlbumRow>>

    @Query(
        """SELECT albumKey, album, COALESCE(MAX(albumArtist), MAX(artist)) AS artist, MAX(year) AS year,
           COUNT(*) AS trackCount, SUM(durationMs) AS durationMs, MAX(coverPath) AS coverPath
           FROM tracks WHERE artist = :artist OR albumArtist = :artist GROUP BY albumKey ORDER BY year, album COLLATE NOCASE"""
    )
    fun observeAlbumsOfArtist(artist: String): Flow<List<AlbumRow>>

    @Query(
        """SELECT COALESCE(albumArtist, artist) AS artist, COUNT(DISTINCT albumKey) AS albumCount,
           COUNT(*) AS trackCount, MAX(coverPath) AS coverPath
           FROM tracks GROUP BY COALESCE(albumArtist, artist) ORDER BY artist COLLATE NOCASE"""
    )
    fun observeArtists(): Flow<List<ArtistRow>>

    // --- folders ---
    @Upsert suspend fun upsertFolders(folders: List<FolderEntity>)
    @Query("SELECT * FROM folders WHERE rootId = :rootId") suspend fun foldersOfRoot(rootId: String): List<FolderEntity>
    @Query("DELETE FROM folders WHERE folderId IN (:ids)") suspend fun deleteFolders(ids: List<String>)
    @Query("DELETE FROM folders WHERE rootId NOT IN (:rootIds)") suspend fun deleteFoldersOutside(rootIds: List<String>)
    @Query("DELETE FROM folders") suspend fun deleteAllFolders()
    @Query("SELECT * FROM folders WHERE folderId IN (:ids)") fun observeFolders(ids: List<String>): Flow<List<FolderEntity>>
}
