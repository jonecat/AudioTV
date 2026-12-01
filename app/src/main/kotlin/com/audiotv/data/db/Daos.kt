package com.audiotv.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY addedAtMs DESC LIMIT :limit")
    fun observeRecentTracks(limit: Int = 20): Flow<List<TrackEntity>>

    @Query("SELECT COUNT(*) FROM tracks")
    fun observeTrackCount(): Flow<Int>

    @Query(
        """
        SELECT
            albumKey,
            album,
            albumArtist,
            MAX(year) AS year,
            COUNT(*) AS trackCount,
            SUM(durationMs) AS totalDurationMs,
            MAX(artworkPath) AS artworkPath,
            MAX(dominantColor) AS dominantColor,
            MAX(accentColor) AS accentColor
        FROM tracks
        GROUP BY albumKey
        ORDER BY CASE WHEN LOWER(album) LIKE 'the %' THEN SUBSTR(album, 5) ELSE album END COLLATE NOCASE ASC
        """
    )
    fun observeAlbums(): Flow<List<AlbumSummary>>

    @Query(
        """
        SELECT
            albumKey,
            album,
            albumArtist,
            MAX(year) AS year,
            COUNT(*) AS trackCount,
            SUM(durationMs) AS totalDurationMs,
            MAX(artworkPath) AS artworkPath,
            MAX(dominantColor) AS dominantColor,
            MAX(accentColor) AS accentColor
        FROM tracks
        GROUP BY albumKey
        ORDER BY MAX(addedAtMs) DESC
        LIMIT :limit
        """
    )
    fun observeRecentAlbums(limit: Int = 16): Flow<List<AlbumSummary>>

    @Query(
        """
        SELECT
            albumArtist AS name,
            COUNT(DISTINCT albumKey) AS albumCount,
            COUNT(*) AS trackCount,
            MAX(artworkPath) AS artworkPath,
            GROUP_CONCAT(DISTINCT artworkPath) AS artworkPathsCsv,
            MAX(dominantColor) AS dominantColor,
            MAX(accentColor) AS accentColor
        FROM tracks
        GROUP BY albumArtist COLLATE NOCASE
        ORDER BY CASE WHEN LOWER(albumArtist) LIKE 'the %' THEN SUBSTR(albumArtist, 5) ELSE albumArtist END COLLATE NOCASE ASC
        """
    )
    fun observeArtists(): Flow<List<ArtistSummary>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE albumKey = :albumKey
        ORDER BY discNumber ASC, trackNumber ASC, title COLLATE NOCASE ASC
        """
    )
    fun observeTracksByAlbum(albumKey: String): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT
            albumKey,
            album,
            albumArtist,
            MAX(year) AS year,
            COUNT(*) AS trackCount,
            SUM(durationMs) AS totalDurationMs,
            MAX(artworkPath) AS artworkPath,
            MAX(dominantColor) AS dominantColor,
            MAX(accentColor) AS accentColor
        FROM tracks
        WHERE albumArtist = :artistName COLLATE NOCASE
        GROUP BY albumKey
        ORDER BY CASE WHEN MAX(year) = 0 THEN 9999 ELSE MAX(year) END ASC,
                 CASE WHEN LOWER(album) LIKE 'the %' THEN SUBSTR(album, 5) ELSE album END COLLATE NOCASE ASC
        """
    )
    fun observeAlbumsByArtist(artistName: String): Flow<List<AlbumSummary>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE albumArtist = :artistName COLLATE NOCASE OR artist = :artistName COLLATE NOCASE
        ORDER BY CASE WHEN year = 0 THEN 9999 ELSE year END ASC, album COLLATE NOCASE ASC, discNumber ASC, trackNumber ASC, title COLLATE NOCASE ASC
        """
    )
    fun observeTracksByArtist(artistName: String): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE title LIKE '%' || :query || '%'
           OR artist LIKE '%' || :query || '%'
           OR album LIKE '%' || :query || '%'
        ORDER BY title COLLATE NOCASE ASC
        LIMIT 80
        """
    )
    fun searchTracks(query: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun getTrackById(trackId: Long): TrackEntity?

    @Query("SELECT id, smbPath, fileSizeBytes, lastModifiedMs, durationMs, lrcSmbPath, artworkPath FROM tracks")
    suspend fun getSyncSnapshots(): List<TrackSyncSnapshot>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query("UPDATE tracks SET lrcSmbPath = :lrcPath WHERE id = :trackId")
    suspend fun updateLrcPath(trackId: Long, lrcPath: String?)

    @Query("DELETE FROM tracks WHERE smbPath IN (:smbPaths)")
    suspend fun deleteByPaths(smbPaths: List<String>)

    @Query("DELETE FROM tracks")
    suspend fun clearAllTracks()
}

@Dao
interface PlaylistDao {

    @Query(
        """
        SELECT
            p.id AS id,
            p.name AS name,
            COUNT(pt.trackId) AS trackCount,
            COALESCE(SUM(t.durationMs), 0) AS totalDurationMs,
            MAX(t.artworkPath) AS artworkPath,
            GROUP_CONCAT(DISTINCT t.artworkPath) AS artworkPathsCsv,
            COALESCE(MAX(t.dominantColor), ${TrackEntity.DEFAULT_DOMINANT_COLOR}) AS dominantColor,
            COALESCE(MAX(t.accentColor), ${TrackEntity.DEFAULT_ACCENT_COLOR}) AS accentColor,
            p.updatedAtMs AS updatedAtMs
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON p.id = pt.playlistId
        LEFT JOIN tracks t ON pt.trackId = t.id
        GROUP BY p.id
        ORDER BY p.updatedAtMs DESC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query("SELECT name FROM playlists WHERE id = :playlistId")
    suspend fun getPlaylistName(playlistId: Long): String?

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC
        """
    )
    fun observePlaylistTracks(playlistId: Long): Flow<List<TrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, updatedAtMs = :updatedAtMs WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(crossRef: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long)

    @Query("UPDATE playlists SET updatedAtMs = :updatedAtMs WHERE id = :playlistId")
    suspend fun touchPlaylist(playlistId: Long, updatedAtMs: Long = System.currentTimeMillis())

    @Transaction
    suspend fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        val nextPos = getMaxPosition(playlistId) + 1
        insertPlaylistTrack(PlaylistTrackCrossRef(playlistId, trackId, nextPos))
        touchPlaylist(playlistId)
    }
}

@Dao
interface PlayHistoryDao {

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN play_history h ON t.id = h.trackId
        ORDER BY h.playedAtMs DESC, h.id DESC
        LIMIT :limit
        """
    )
    fun observeRecentlyPlayed(limit: Int = 100): Flow<List<TrackEntity>>

    @Insert
    suspend fun insertPlay(entry: PlayHistoryEntity)

    @Query(
        """
        DELETE FROM play_history
        WHERE id NOT IN (
            SELECT id FROM play_history
            ORDER BY playedAtMs DESC, id DESC
            LIMIT :keepCount
        )
        """
    )
    suspend fun trimToLimit(keepCount: Int = 100)

    @Transaction
    suspend fun recordPlay(trackId: Long, playedAtMs: Long = System.currentTimeMillis()) {
        insertPlay(PlayHistoryEntity(trackId = trackId, playedAtMs = playedAtMs))
        trimToLimit(100)
    }
}
