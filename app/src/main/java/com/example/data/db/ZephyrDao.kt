package com.example.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

data class SongScanMetadataProjection(
    val id: Long,
    val uri: String,
    val sizeBytes: Long,
    val dateModified: Long,
    val isPlayable: Boolean,
    val unsupportedReason: String?,
    val containerFormat: String,
    val codecName: String,
    val durationMs: Long,
    val bitDepth: Int,
    val sampleRate: Int,
    val bitrateKbps: Int,
    val channels: Int
)

data class SongRescanUpdate(
    val songId: Long,
    val fileName: String,
    val folderPath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val format: String,
    val containerFormat: String,
    val codecName: String,
    val bitDepth: Int,
    val sampleRate: Int,
    val bitrateKbps: Int,
    val channels: Int,
    val lrcUri: String?,
    val dateModified: Long,
    val isPlayable: Boolean,
    val unsupportedReason: String?,
    val artist: String? = null,
    val artistsJson: String? = null,
    val artistDisplay: String? = null
)

@Dao
interface SongDao {

    @Query("SELECT COUNT(*) FROM songs")
    fun observeSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun getSongCount(): Int

    @Query("SELECT * FROM songs WHERE id = :id")
    suspend fun getSongById(id: Long): SongEntity?

    @Query("SELECT * FROM songs WHERE uri = :uri LIMIT 1")
    suspend fun getSongByUri(uri: String): SongEntity?

    @Query("SELECT * FROM songs ORDER BY title COLLATE NOCASE ASC")
    fun observeAllSongs(): Flow<List<SongEntity>>

    @RawQuery(observedEntities = [SongEntity::class])
    fun pagingSongs(query: SupportSQLiteQuery): PagingSource<Int, SongEntity>

    @RawQuery(observedEntities = [SongEntity::class])
    fun observeSongsSorted(query: SupportSQLiteQuery): Flow<List<SongEntity>>

    /**
     * Álbumes: excluye automáticamente canciones marcadas como Sencillo (isSingle = 0).
     */
    @Query(
        """
        SELECT album AS albumName,
               COALESCE(NULLIF(albumArtist, ''), artist) AS albumArtist,
               MAX(year) AS year,
               COUNT(*) AS trackCount,
               MIN(uri) AS representativeUri,
               SUM(durationMs) AS totalDurationMs
        FROM songs
        WHERE isSingle = 0
          AND (:searchQuery = '' OR album LIKE '%' || :searchQuery || '%' OR albumArtist LIKE '%' || :searchQuery || '%' OR artist LIKE '%' || :searchQuery || '%')
        GROUP BY album
        ORDER BY album COLLATE NOCASE ASC
        """
    )
    fun observeAlbums(searchQuery: String): Flow<List<AlbumProjection>>

    @Query(
        """
        SELECT * FROM songs
        WHERE isSingle = 0 AND album = :albumName
        ORDER BY discNumber ASC, trackNumber ASC, title COLLATE NOCASE ASC
        """
    )
    fun observeAlbumSongs(albumName: String): Flow<List<SongEntity>>

    /**
     * Artistas agrupados.
     */
    @Query(
        """
        SELECT artist AS artistName,
               COUNT(*) AS trackCount,
               COUNT(DISTINCT CASE WHEN isSingle = 0 THEN album END) AS albumCount,
               MIN(uri) AS representativeUri
        FROM songs
        WHERE (:searchQuery = '' OR artist LIKE '%' || :searchQuery || '%')
        GROUP BY artist
        ORDER BY artist COLLATE NOCASE ASC
        """
    )
    fun observeArtists(searchQuery: String): Flow<List<ArtistProjection>>

    @Query("SELECT * FROM songs WHERE artist = :artistName ORDER BY album COLLATE NOCASE ASC, trackNumber ASC")
    fun observeArtistSongs(artistName: String): Flow<List<SongEntity>>

    @Query(
        """
        SELECT TRIM(genre) AS genreName,
               COUNT(*) AS trackCount,
               MIN(uri) AS representativeUri
        FROM songs
        WHERE TRIM(genre) != ''
        GROUP BY LOWER(TRIM(genre))
        ORDER BY genreName COLLATE NOCASE ASC
        """
    )
    fun observeGenres(): Flow<List<GenreProjection>>

    @Query(
        """
        SELECT * FROM songs
        WHERE LOWER(TRIM(genre)) = LOWER(TRIM(:genreName))
        ORDER BY album COLLATE NOCASE ASC, discNumber ASC, trackNumber ASC, title COLLATE NOCASE ASC
        """
    )
    fun observeSongsByGenre(genreName: String): Flow<List<SongEntity>>

    /**
     * Sencillos: únicamente las canciones marcadas como isSingle = 1.
     */
    @Query(
        """
        SELECT * FROM songs
        WHERE isSingle = 1
          AND (:searchQuery = '' OR title LIKE '%' || :searchQuery || '%' OR artist LIKE '%' || :searchQuery || '%')
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun observeSingles(searchQuery: String): Flow<List<SongEntity>>

    @Query(
        """
        SELECT * FROM songs
        WHERE isFavorite = 1
          AND (:searchQuery = '' OR title LIKE '%' || :searchQuery || '%' OR artist LIKE '%' || :searchQuery || '%' OR album LIKE '%' || :searchQuery || '%')
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun observeFavorites(searchQuery: String): Flow<List<SongEntity>>

    @Query(
        """
        SELECT * FROM songs
        WHERE folderPath = :folderPath
        ORDER BY discNumber ASC, trackNumber ASC, title COLLATE NOCASE ASC
        """
    )
    fun observeSongsByFolderPath(folderPath: String): Flow<List<SongEntity>>

    @Query("SELECT DISTINCT folderPath FROM songs ORDER BY folderPath COLLATE NOCASE ASC")
    fun observeDistinctFolderPaths(): Flow<List<String>>

    @Query("SELECT uri FROM songs")
    suspend fun getAllSongUris(): List<String>

    @Query("SELECT uri FROM songs WHERE folderUri = :folderUri")
    suspend fun getSongUrisForFolder(folderUri: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongsIgnore(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSong(song: SongEntity): Long

    @Query("DELETE FROM songs WHERE folderUri = :folderUri AND uri NOT IN (:activeUris)")
    suspend fun deleteRemovedSongsInFolder(folderUri: String, activeUris: List<String>)

    @Query("DELETE FROM songs WHERE folderUri = :folderUri AND uri IN (:orphanUris)")
    suspend fun deleteSongsByUris(folderUri: String, orphanUris: List<String>)

    @Query("DELETE FROM songs WHERE folderUri = :folderUri")
    suspend fun deleteAllSongsInFolder(folderUri: String)

    @Query("UPDATE songs SET isSingle = :isSingle WHERE id = :songId")
    suspend fun setSingleStatus(songId: Long, isSingle: Boolean)

    @Query("UPDATE songs SET isFavorite = :isFavorite WHERE id = :songId")
    suspend fun setFavoriteStatus(songId: Long, isFavorite: Boolean)

    @Query("UPDATE songs SET isFavorite = :isFavorite WHERE id IN (:songIds)")
    suspend fun setFavoriteStatusForIds(songIds: List<Long>, isFavorite: Boolean)

    @Query("SELECT COUNT(*) FROM songs WHERE folderUri = :folderUri")
    suspend fun countSongsInFolder(folderUri: String): Int

    @Query("SELECT * FROM songs WHERE uri IN (:uris)")
    suspend fun getSongsByUris(uris: List<String>): List<SongEntity>

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun getSongsByIds(ids: List<Long>): List<SongEntity>

    @Query("SELECT * FROM songs ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAllSongsSnapshot(): List<SongEntity>

    @Query(
        """
        SELECT * FROM songs
        WHERE title LIKE '%' || :query || '%'
           OR artist LIKE '%' || :query || '%'
           OR album LIKE '%' || :query || '%'
           OR genre LIKE '%' || :query || '%'
           OR composer LIKE '%' || :query || '%'
           OR format LIKE '%' || :query || '%'
        ORDER BY title COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun searchSongs(query: String, limit: Int = 100): List<SongEntity>

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    suspend fun deleteSongsByIds(ids: List<Long>)

    @Query(
        """
        UPDATE songs SET
            title = :title,
            artist = :artist,
            album = :album,
            albumArtist = :albumArtist,
            genre = :genre,
            composer = :composer,
            trackNumber = :trackNumber,
            discNumber = :discNumber,
            year = :year,
            dateModified = :modifiedAt
        WHERE id = :songId
        """
    )
    suspend fun updateSongMetadata(
        songId: Long,
        title: String,
        artist: String,
        album: String,
        albumArtist: String,
        genre: String,
        composer: String,
        trackNumber: Int,
        discNumber: Int,
        year: Int,
        modifiedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE songs SET
            artist = :artist,
            artistsJson = :artistsJson,
            artistDisplay = :artistDisplay
        WHERE id = :songId
        """
    )
    suspend fun updateSongArtists(
        songId: Long,
        artist: String,
        artistsJson: String,
        artistDisplay: String
    )

    @Query("UPDATE songs SET fileHash = :hash WHERE id = :songId")
    suspend fun updateSongHash(songId: Long, hash: String)

    @Query("UPDATE songs SET lrcUri = :lrcUri WHERE id = :songId")
    suspend fun updateLrcUri(songId: Long, lrcUri: String?)

    @Query("UPDATE songs SET isPlayable = :isPlayable, unsupportedReason = :unsupportedReason WHERE id = :songId")
    suspend fun updatePlayability(songId: Long, isPlayable: Boolean, unsupportedReason: String?)

    @Query("UPDATE songs SET lastPlaybackError = :error, lastPlaybackErrorAt = :errorAt WHERE id = :songId")
    suspend fun recordPlaybackError(songId: Long, error: String?, errorAt: Long)

    @Query(
        """
        UPDATE songs
        SET isPlayable = 1,
            unsupportedReason = NULL,
            lastPlaybackError = NULL,
            lastPlaybackErrorAt = 0
        WHERE id = :songId
        """
    )
    suspend fun clearPlaybackFailureAndMarkPlayable(songId: Long)

    @Query("UPDATE songs SET lastPlaybackError = NULL, lastPlaybackErrorAt = 0 WHERE id = :songId")
    suspend fun clearPlaybackError(songId: Long)

    @Query("SELECT * FROM songs WHERE isPlayable = 0 ORDER BY title COLLATE NOCASE ASC")
    suspend fun getNonPlayableSongsSnapshot(): List<SongEntity>

    @Query(
        """
        SELECT id, uri, sizeBytes, dateModified, isPlayable, unsupportedReason,
               containerFormat, codecName, durationMs, bitDepth, sampleRate, bitrateKbps, channels
        FROM songs
        """
    )
    suspend fun getAllScanMetadata(): List<SongScanMetadataProjection>

    @Query(
        """
        UPDATE songs SET
            fileName = :fileName,
            folderPath = :folderPath,
            durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END,
            sizeBytes = :sizeBytes,
            format = :format,
            containerFormat = :containerFormat,
            codecName = :codecName,
            bitDepth = :bitDepth,
            sampleRate = :sampleRate,
            bitrateKbps = :bitrateKbps,
            channels = :channels,
            lrcUri = COALESCE(:lrcUri, lrcUri),
            dateModified = :dateModified,
            isPlayable = :isPlayable,
            unsupportedReason = :unsupportedReason,
            lastPlaybackError = CASE WHEN :isPlayable = 1 THEN NULL ELSE lastPlaybackError END,
            lastPlaybackErrorAt = CASE WHEN :isPlayable = 1 THEN 0 ELSE lastPlaybackErrorAt END
        WHERE id = :songId
        """
    )
    suspend fun updateRescannedSongInfo(
        songId: Long,
        fileName: String,
        folderPath: String,
        durationMs: Long,
        sizeBytes: Long,
        format: String,
        containerFormat: String,
        codecName: String,
        bitDepth: Int,
        sampleRate: Int,
        bitrateKbps: Int,
        channels: Int,
        lrcUri: String?,
        dateModified: Long,
        isPlayable: Boolean,
        unsupportedReason: String?
    )

    @Transaction
    suspend fun applyRescannedUpdatesBatch(updates: List<SongRescanUpdate>) {
        for (item in updates) {
            updateRescannedSongInfo(
                songId = item.songId,
                fileName = item.fileName,
                folderPath = item.folderPath,
                durationMs = item.durationMs,
                sizeBytes = item.sizeBytes,
                format = item.format,
                containerFormat = item.containerFormat,
                codecName = item.codecName,
                bitDepth = item.bitDepth,
                sampleRate = item.sampleRate,
                bitrateKbps = item.bitrateKbps,
                channels = item.channels,
                lrcUri = item.lrcUri,
                dateModified = item.dateModified,
                isPlayable = item.isPlayable,
                unsupportedReason = item.unsupportedReason
            )
            if (!item.artist.isNullOrBlank() && item.artistsJson != null && item.artistDisplay != null) {
                updateSongArtists(
                    songId = item.songId,
                    artist = item.artist,
                    artistsJson = item.artistsJson,
                    artistDisplay = item.artistDisplay
                )
            }
        }
    }

    @Query(
        """
        UPDATE songs
        SET playCount = playCount + 1,
            lastPlayedAt = :playedAt
        WHERE id = :songId
        """
    )
    suspend fun incrementPlayCount(songId: Long, playedAt: Long)

    @Query("UPDATE songs SET totalPlayedMs = totalPlayedMs + :deltaMs WHERE id = :songId")
    suspend fun addPlayedDuration(songId: Long, deltaMs: Long)

    @Query("SELECT * FROM songs WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun observeRecentlyPlayed(limit: Int = 40): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    fun observeTopSongs(limit: Int = 40): Flow<List<SongEntity>>

    @Query(
        """
        SELECT artist AS artistName,
               SUM(playCount) AS totalPlays,
               SUM(totalPlayedMs) AS totalListenedMs,
               COUNT(*) AS trackCount,
               MIN(uri) AS representativeUri
        FROM songs
        WHERE playCount > 0
        GROUP BY artist
        ORDER BY totalPlays DESC, totalListenedMs DESC
        LIMIT :limit
        """
    )
    fun observeTopArtists(limit: Int = 25): Flow<List<TopArtistProjection>>

    @Query(
        """
        SELECT album AS albumName,
               COALESCE(NULLIF(albumArtist, ''), artist) AS albumArtist,
               SUM(playCount) AS totalPlays,
               SUM(totalPlayedMs) AS totalListenedMs,
               COUNT(*) AS trackCount,
               MIN(uri) AS representativeUri
        FROM songs
        WHERE isSingle = 0 AND playCount > 0
        GROUP BY album
        ORDER BY totalPlays DESC, totalListenedMs DESC
        LIMIT :limit
        """
    )
    fun observeTopAlbums(limit: Int = 25): Flow<List<TopAlbumProjection>>

    @Query(
        """
        SELECT COUNT(*) AS totalSongs,
               COALESCE(SUM(durationMs), 0) AS totalLibraryDurationMs,
               COALESCE(SUM(sizeBytes), 0) AS totalSizeBytes,
               COALESCE(SUM(playCount), 0) AS totalPlays,
               COALESCE(SUM(totalPlayedMs), 0) AS totalListenedMs,
               SUM(CASE WHEN playCount > 0 THEN 1 ELSE 0 END) AS playedUniqueSongs
        FROM songs
        """
    )
    fun observeListeningStats(): Flow<ListeningAggregateProjection>

    @Query("SELECT * FROM songs ORDER BY RANDOM() LIMIT :limit")
    suspend fun getRandomSongs(limit: Int = 100): List<SongEntity>
}

@Dao
interface PlaybackHistoryDao {
    @Query(
        """
        SELECT h.id AS historyId,
               h.playedAt AS playedAt,
               h.listenedMs AS listenedMs,
               s.id AS songId,
               s.uri, s.fileName, s.folderPath, s.folderUri, s.title, s.artist, s.album,
               s.albumArtist, s.year, s.genre, s.composer, s.trackNumber, s.discNumber,
               s.durationMs, s.sizeBytes, s.format, s.containerFormat, s.codecName, s.bitDepth, s.sampleRate, s.bitrateKbps,
               s.channels, s.lrcUri, s.isSingle, s.isFavorite, s.dateAdded, s.dateModified,
               s.playCount, s.lastPlayedAt, s.totalPlayedMs, s.fileHash, s.isPlayable, s.unsupportedReason,
               s.artistsJson, s.artistDisplay
        FROM playback_history h
        INNER JOIN songs s ON s.id = h.songId
        ORDER BY h.playedAt DESC
        LIMIT :limit
        """
    )
    fun observeRecentHistory(limit: Int = 150): Flow<List<HistoryRowProjection>>

    @Insert
    suspend fun insertHistory(entry: PlaybackHistoryEntity): Long

    @Query("UPDATE playback_history SET listenedMs = listenedMs + :deltaMs WHERE id = :historyId")
    suspend fun addListenedMs(historyId: Long, deltaMs: Long)

    @Query("SELECT * FROM playback_history WHERE songId = :songId ORDER BY playedAt ASC")
    suspend fun getHistoryForSong(songId: Long): List<PlaybackHistoryEntity>

    @Query("DELETE FROM playback_history WHERE songId IN (:songIds)")
    suspend fun deleteHistoryForSongIds(songIds: List<Long>)

    @Query("DELETE FROM playback_history")
    suspend fun clearHistory()
}

@Dao
interface ScrobbleDao {
    @Insert
    suspend fun insertScrobble(entry: ScrobbleEntity): Long

    @Query("SELECT * FROM scrobbles ORDER BY playedAtEpochSec DESC LIMIT :limit")
    fun observeRecentScrobbles(limit: Int = 100): Flow<List<ScrobbleEntity>>

    @Query("SELECT COUNT(*) FROM scrobbles")
    fun observeScrobbleCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM scrobbles WHERE syncStatus = 'PENDING'")
    fun observePendingSyncCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM scrobbles WHERE syncStatus = 'SYNCED'")
    fun observeSyncedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM scrobbles WHERE syncStatus = 'FAILED'")
    fun observeFailedSyncCount(): Flow<Int>

    @Query("SELECT * FROM scrobbles ORDER BY playedAtEpochSec ASC")
    suspend fun getAllScrobblesChronological(): List<ScrobbleEntity>

    @Query(
        """
        SELECT * FROM scrobbles
        WHERE syncStatus IN ('PENDING', 'FAILED')
        ORDER BY playedAtEpochSec ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingOrFailedScrobblesBatch(limit: Int = 50): List<ScrobbleEntity>

    @Query(
        """
        UPDATE scrobbles
        SET syncStatus = 'SYNCED',
            syncedAtEpochSec = :syncedAtEpochSec,
            lastError = ''
        WHERE id IN (:ids)
        """
    )
    suspend fun markScrobblesSynced(ids: List<Long>, syncedAtEpochSec: Long)

    @Query(
        """
        UPDATE scrobbles
        SET syncStatus = 'FAILED',
            retryCount = retryCount + 1,
            lastError = :errorMessage
        WHERE id IN (:ids)
        """
    )
    suspend fun markScrobblesFailed(ids: List<Long>, errorMessage: String)

    @Query("DELETE FROM scrobbles")
    suspend fun clearScrobbles()
}

@Dao
interface LastFmDao {
    @Insert
    suspend fun enqueueAction(action: PendingLastFmActionEntity): Long

    @Query("SELECT * FROM pending_lastfm_actions ORDER BY createdAtEpochSec ASC LIMIT :limit")
    suspend fun getPendingActions(limit: Int = 100): List<PendingLastFmActionEntity>

    @Query("SELECT COUNT(*) FROM pending_lastfm_actions")
    fun observePendingActionCount(): Flow<Int>

    @Query("DELETE FROM pending_lastfm_actions WHERE id = :id")
    suspend fun deleteAction(id: Long)

    @Query(
        """
        UPDATE pending_lastfm_actions
        SET retryCount = retryCount + 1,
            lastError = :errorMessage
        WHERE id = :id
        """
    )
    suspend fun markActionFailed(id: Long, errorMessage: String)

    @Query("DELETE FROM pending_lastfm_actions")
    suspend fun clearPendingActions()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCache(entry: LastFmCacheEntity)

    @Query("SELECT * FROM lastfm_metadata_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getCache(cacheKey: String): LastFmCacheEntity?

    @Query("DELETE FROM lastfm_metadata_cache")
    suspend fun clearCache()
}

@Dao
interface SavedLyricsDao {
    @Query("SELECT * FROM saved_lyrics ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SavedLyricsEntity>>

    @Query("SELECT COUNT(*) FROM saved_lyrics")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM saved_lyrics ORDER BY updatedAt DESC")
    suspend fun getAllSnapshot(): List<SavedLyricsEntity>

    @Query("SELECT * FROM saved_lyrics WHERE songUri = :songUri LIMIT 1")
    suspend fun getBySongUri(songUri: String): SavedLyricsEntity?

    @Query("SELECT * FROM saved_lyrics WHERE LOWER(title) = LOWER(:title) AND LOWER(artist) = LOWER(:artist) LIMIT 1")
    suspend fun findByMetadata(title: String, artist: String): SavedLyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedLyricsEntity)

    @Query("UPDATE saved_lyrics SET activeVersion = :activeVersion, updatedAt = :updatedAt WHERE songUri = :songUri")
    suspend fun updateActiveVersion(songUri: String, activeVersion: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM saved_lyrics WHERE songUri = :songUri")
    suspend fun deleteBySongUri(songUri: String)

    @Query("DELETE FROM saved_lyrics")
    suspend fun clearAll()
}

@Dao
interface PendingLyricsDao {
    @Query("SELECT * FROM pending_lyrics_jobs WHERE nextRetryAtMs <= :nowMs ORDER BY nextRetryAtMs ASC, attemptCount ASC LIMIT :limit")
    suspend fun getDueJobs(nowMs: Long, limit: Int = 25): List<PendingLyricsJobEntity>

    @Query("SELECT * FROM pending_lyrics_jobs ORDER BY nextRetryAtMs ASC")
    suspend fun getAllSnapshot(): List<PendingLyricsJobEntity>

    @Query("SELECT COUNT(*) FROM pending_lyrics_jobs")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: PendingLyricsJobEntity)

    @Query("DELETE FROM pending_lyrics_jobs WHERE songUri = :songUri")
    suspend fun deleteBySongUri(songUri: String)

    @Query("DELETE FROM pending_lyrics_jobs")
    suspend fun clearAll()
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY displayName COLLATE NOCASE ASC")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    suspend fun getAllFolders(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE treeUri = :treeUri")
    suspend fun deleteFolder(treeUri: String)

    @Query("UPDATE folders SET songCount = :songCount, lastScannedAt = :scannedAt WHERE treeUri = :treeUri")
    suspend fun updateFolderStats(treeUri: String, songCount: Int, scannedAt: Long)
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, COUNT(ps.songId) AS songCount, p.createdAt, p.description, p.coverImagePath,
               p.isMixed, p.autoMixEnabled, p.autoMixSortModeKey
        FROM playlists p
        LEFT JOIN playlist_songs ps ON p.id = ps.playlistId
        GROUP BY p.id
        ORDER BY p.createdAt DESC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistWithCountProjection>>

    @Query(
        """
        SELECT p.id, p.name, COUNT(ps.songId) AS songCount, p.createdAt, p.description, p.coverImagePath,
               p.isMixed, p.autoMixEnabled, p.autoMixSortModeKey
        FROM playlists p
        LEFT JOIN playlist_songs ps ON p.id = ps.playlistId
        WHERE p.id = :playlistId
        GROUP BY p.id
        """
    )
    fun observePlaylistById(playlistId: Long): Flow<PlaylistWithCountProjection?>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    suspend fun getAllPlaylistsSnapshot(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getPlaylistByName(name: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun createPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :newName WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, newName: String)

    @Query("UPDATE playlists SET name = :name, description = :description WHERE id = :playlistId")
    suspend fun updatePlaylistDetails(playlistId: Long, name: String, description: String)

    @Query("UPDATE playlists SET coverImagePath = :coverImagePath WHERE id = :playlistId")
    suspend fun updatePlaylistCover(playlistId: Long, coverImagePath: String)

    @Query("UPDATE playlists SET isMixed = :isMixed WHERE id = :playlistId")
    suspend fun setPlaylistMixed(playlistId: Long, isMixed: Boolean)

    @Query("UPDATE playlists SET autoMixEnabled = :enabled, autoMixSortModeKey = :sortModeKey WHERE id = :playlistId")
    suspend fun setPlaylistAutoMix(playlistId: Long, enabled: Boolean, sortModeKey: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query(
        """
        SELECT s.* FROM songs s
        INNER JOIN playlist_songs ps ON s.id = ps.songId
        WHERE ps.playlistId = :playlistId
        ORDER BY ps.position ASC
        """
    )
    fun observePlaylistSongs(playlistId: Long): Flow<List<SongEntity>>

    @Query(
        """
        SELECT s.* FROM songs s
        INNER JOIN playlist_songs ps ON s.id = ps.songId
        WHERE ps.playlistId = :playlistId
        ORDER BY ps.position ASC
        """
    )
    suspend fun getPlaylistSongsSnapshot(playlistId: Long): List<SongEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSongToPlaylist(crossRef: PlaylistSongCrossRef)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylistCrossRef(crossRef: PlaylistSongCrossRef)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun clearPlaylistSongs(playlistId: Long)

    @Query("SELECT * FROM playlist_songs WHERE songId = :songId")
    suspend fun getPlaylistRefsForSong(songId: Long): List<PlaylistSongCrossRef>

    @Query("DELETE FROM playlist_songs WHERE songId IN (:songIds)")
    suspend fun deleteCrossRefsForSongIds(songIds: List<Long>)

    @Transaction
    suspend fun replacePlaylistOrder(playlistId: Long, orderedSongIds: List<Long>) {
        clearPlaylistSongs(playlistId)
        orderedSongIds.distinct().forEachIndexed { index, songId ->
            upsertPlaylistCrossRef(PlaylistSongCrossRef(playlistId = playlistId, songId = songId, position = index))
        }
    }
}

@Dao
interface SmartPlaylistDao {
    @Query("SELECT * FROM smart_playlists ORDER BY isBuiltIn DESC, createdAt DESC")
    fun observeSmartPlaylists(): Flow<List<SmartPlaylistEntity>>

    @Query("SELECT * FROM smart_playlists ORDER BY isBuiltIn DESC, createdAt DESC")
    suspend fun getAllSmartPlaylistsSnapshot(): List<SmartPlaylistEntity>

    @Query("SELECT * FROM smart_playlists WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getByName(name: String): SmartPlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(playlists: List<SmartPlaylistEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(playlist: SmartPlaylistEntity): Long

    @Query("DELETE FROM smart_playlists WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustom(id: Long)

    @Query("DELETE FROM smart_playlists WHERE LOWER(name) = LOWER(:name) AND isBuiltIn = 0")
    suspend fun deleteCustomByName(name: String): Int
}

@Dao
interface EqPresetDao {
    @Query("SELECT * FROM eq_presets ORDER BY isBuiltIn DESC, name COLLATE NOCASE ASC")
    fun observePresets(): Flow<List<EqPresetEntity>>

    @Query("SELECT * FROM eq_presets WHERE isBuiltIn = 0")
    suspend fun getCustomPresetsSnapshot(): List<EqPresetEntity>

    @Query("SELECT * FROM eq_assignments")
    suspend fun getAllAssignmentsSnapshot(): List<EqAssignmentEntity>

    @Query("SELECT * FROM eq_presets WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getPresetByName(name: String): EqPresetEntity?

    @Query("SELECT COUNT(*) FROM eq_presets")
    suspend fun getPresetCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreset(preset: EqPresetEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPresetsIgnore(presets: List<EqPresetEntity>)

    @Update
    suspend fun updatePreset(preset: EqPresetEntity)

    @Query("UPDATE eq_presets SET name = :newName WHERE id = :id AND isBuiltIn = 0")
    suspend fun renamePreset(id: Long, newName: String)

    @Query("DELETE FROM eq_presets WHERE id = :id AND isBuiltIn = 0")
    suspend fun deletePreset(id: Long)

    @Query("SELECT presetName FROM eq_assignments WHERE targetKey = :targetKey LIMIT 1")
    suspend fun getAssignedPresetName(targetKey: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setAssignment(assignment: EqAssignmentEntity)

    @Query("DELETE FROM eq_assignments WHERE targetKey = :targetKey")
    suspend fun clearAssignment(targetKey: String)
}

/**
 * Constructor dinámico de consultas SQLite seguras y parametrizadas para paginación y ordenamiento.
 */
object SongQueryBuilder {
    fun buildQuery(
        searchQuery: String,
        sortField: com.example.model.SortField,
        sortOrder: com.example.model.SortOrder
    ): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val whereClause = if (searchQuery.isNotBlank()) {
            val pattern = "%${searchQuery.trim()}%"
            args.add(pattern)
            args.add(pattern)
            args.add(pattern)
            "WHERE title LIKE ? OR artist LIKE ? OR album LIKE ?"
        } else {
            ""
        }

        val dir = if (sortOrder == com.example.model.SortOrder.ASC) "ASC" else "DESC"
        val orderBy = when (sortField) {
            com.example.model.SortField.TITLE -> "ORDER BY title COLLATE NOCASE $dir"
            com.example.model.SortField.ARTIST -> "ORDER BY artist COLLATE NOCASE $dir, album COLLATE NOCASE ASC, trackNumber ASC"
            com.example.model.SortField.ALBUM -> "ORDER BY album COLLATE NOCASE $dir, discNumber ASC, trackNumber ASC"
            com.example.model.SortField.YEAR -> "ORDER BY year $dir, title COLLATE NOCASE ASC"
            com.example.model.SortField.DURATION -> "ORDER BY durationMs $dir"
            com.example.model.SortField.DATE_ADDED -> "ORDER BY dateAdded $dir"
            com.example.model.SortField.QUALITY -> "ORDER BY sampleRate $dir, bitDepth $dir, bitrateKbps $dir"
            com.example.model.SortField.RATING -> "ORDER BY title COLLATE NOCASE ASC"
            com.example.model.SortField.COMMUNITY_RATING -> "ORDER BY title COLLATE NOCASE ASC"
        }

        val sql = "SELECT * FROM songs $whereClause $orderBy"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }
}

@Dao
interface HiddenSongDao {
    @Query("SELECT * FROM hidden_songs ORDER BY hiddenAt DESC")
    fun observeAll(): Flow<List<HiddenSongEntity>>

    @Query("SELECT COUNT(*) FROM hidden_songs")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM hidden_songs ORDER BY hiddenAt DESC")
    suspend fun getAllSnapshot(): List<HiddenSongEntity>

    @Query("SELECT uri FROM hidden_songs")
    suspend fun getAllUris(): List<String>

    @Query("SELECT * FROM hidden_songs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): HiddenSongEntity?

    @Query("SELECT * FROM hidden_songs WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<HiddenSongEntity>

    @Query("SELECT * FROM hidden_songs WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): HiddenSongEntity?

    @Query("SELECT * FROM hidden_songs WHERE originalSongId = :originalSongId LIMIT 1")
    suspend fun getByOriginalSongId(originalSongId: Long): HiddenSongEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HiddenSongEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<HiddenSongEntity>)

    @Query("DELETE FROM hidden_songs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM hidden_songs WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM hidden_songs WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM hidden_songs WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("DELETE FROM hidden_songs")
    suspend fun clearAll()
}

@Dao
interface FontDao {
    @Transaction
    @Query("SELECT * FROM font_families ORDER BY isFavorite DESC, CASE originKey WHEN 'system' THEN 0 WHEN 'builtin' THEN 1 WHEN 'imported' THEN 2 ELSE 3 END ASC, displayName COLLATE NOCASE ASC")
    fun observeAllWithVariants(): Flow<List<FontFamilyWithVariants>>

    @Transaction
    @Query("SELECT * FROM font_families ORDER BY displayName COLLATE NOCASE ASC")
    suspend fun getAllWithVariantsSnapshot(): List<FontFamilyWithVariants>

    @Transaction
    @Query("SELECT * FROM font_families WHERE id = :familyId LIMIT 1")
    suspend fun getWithVariantsById(familyId: String): FontFamilyWithVariants?

    @Query("SELECT * FROM font_families WHERE id = :familyId LIMIT 1")
    suspend fun getFamilyById(familyId: String): FontFamilyEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFamiliesIgnore(families: List<FontFamilyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFamily(family: FontFamilyEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVariants(variants: List<FontVariantEntity>)

    @Query("DELETE FROM font_variants WHERE familyId = :familyId")
    suspend fun deleteVariantsForFamily(familyId: String)

    @Query("SELECT * FROM font_variants WHERE familyId = :familyId")
    suspend fun getVariantsForFamily(familyId: String): List<FontVariantEntity>

    @Query("UPDATE font_families SET isFavorite = :isFavorite WHERE id = :familyId")
    suspend fun setFavorite(familyId: String, isFavorite: Boolean)

    @Query("UPDATE font_families SET displayName = :newName WHERE id = :familyId")
    suspend fun renameFamily(familyId: String, newName: String)

    @Query("DELETE FROM font_families WHERE id = :familyId")
    suspend fun deleteFamilyById(familyId: String)
}

@Dao
interface SongRatingDao {
    @Query("SELECT * FROM song_ratings ORDER BY ratedAtMs DESC")
    fun observeAll(): Flow<List<SongRatingEntity>>

    @Query("SELECT * FROM song_ratings ORDER BY ratedAtMs DESC")
    suspend fun getAllSnapshot(): List<SongRatingEntity>

    @Query("SELECT * FROM song_ratings WHERE stableKey = :stableKey LIMIT 1")
    suspend fun getByStableKey(stableKey: String): SongRatingEntity?

    @Query("SELECT * FROM song_ratings WHERE fallbackUri = :uri LIMIT 1")
    suspend fun getByFallbackUri(uri: String): SongRatingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SongRatingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SongRatingEntity>)

    @Query("DELETE FROM song_ratings WHERE stableKey = :stableKey")
    suspend fun deleteByStableKey(stableKey: String)

    @Query("DELETE FROM song_ratings WHERE fallbackUri = :uri")
    suspend fun deleteByFallbackUri(uri: String)

    @Query("DELETE FROM song_ratings")
    suspend fun deleteAll()
}

@Dao
interface OnlineRatingCacheDao {
    @Query("SELECT * FROM online_ratings_cache ORDER BY fetchedAtMs DESC")
    fun observeAll(): Flow<List<OnlineRatingCacheEntity>>

    @Query("SELECT * FROM online_ratings_cache WHERE cacheKey = :cacheKey LIMIT 1")
    fun observeByCacheKey(cacheKey: String): Flow<OnlineRatingCacheEntity?>

    @Query("SELECT * FROM online_ratings_cache ORDER BY fetchedAtMs DESC")
    suspend fun getAllSnapshot(): List<OnlineRatingCacheEntity>

    @Query("SELECT * FROM online_ratings_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByCacheKey(cacheKey: String): OnlineRatingCacheEntity?

    @Query("SELECT * FROM online_ratings_cache WHERE targetType = :targetType ORDER BY fetchedAtMs DESC")
    suspend fun getByTargetType(targetType: String): List<OnlineRatingCacheEntity>

    @Query("SELECT COUNT(*) FROM online_ratings_cache")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OnlineRatingCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<OnlineRatingCacheEntity>)

    @Query("DELETE FROM online_ratings_cache WHERE cacheKey = :cacheKey")
    suspend fun deleteByCacheKey(cacheKey: String)

    @Query("DELETE FROM online_ratings_cache")
    suspend fun clearAll()
}

@Dao
interface PlaylistTransitionDao {
    @Query("SELECT * FROM playlist_transitions WHERE playlistId = :playlistId ORDER BY pairIndex ASC")
    fun observeTransitionsForPlaylist(playlistId: Long): Flow<List<PlaylistTransitionEntity>>

    @Query("SELECT * FROM playlist_transitions WHERE playlistId = :playlistId ORDER BY pairIndex ASC")
    suspend fun getTransitionsSnapshot(playlistId: Long): List<PlaylistTransitionEntity>

    @Query("SELECT * FROM playlist_transitions ORDER BY playlistId ASC, pairIndex ASC")
    suspend fun getAllSnapshot(): List<PlaylistTransitionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransition(entity: PlaylistTransitionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<PlaylistTransitionEntity>)

    @Query("DELETE FROM playlist_transitions WHERE playlistId = :playlistId")
    suspend fun deleteByPlaylistId(playlistId: Long)

    @Transaction
    suspend fun replaceForPlaylist(playlistId: Long, entities: List<PlaylistTransitionEntity>) {
        deleteByPlaylistId(playlistId)
        if (entities.isNotEmpty()) {
            upsertAll(entities)
        }
    }
}

@Dao
interface TagTextFixDao {
    @Query("SELECT * FROM tag_text_fixes ORDER BY fixedAtMs DESC")
    fun observeAll(): Flow<List<TagTextFixEntity>>

    @Query("SELECT * FROM tag_text_fixes WHERE isApplied = 1 ORDER BY fixedAtMs DESC")
    fun observeApplied(): Flow<List<TagTextFixEntity>>

    @Query("SELECT * FROM tag_text_fixes ORDER BY fixedAtMs DESC")
    suspend fun getAllSnapshot(): List<TagTextFixEntity>

    @Query("SELECT * FROM tag_text_fixes WHERE isApplied = 1")
    suspend fun getAppliedSnapshot(): List<TagTextFixEntity>

    @Query("SELECT * FROM tag_text_fixes WHERE songId = :songId")
    suspend fun getForSong(songId: Long): List<TagTextFixEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<TagTextFixEntity>)

    @Query("DELETE FROM tag_text_fixes WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM tag_text_fixes WHERE songId = :songId")
    suspend fun deleteForSong(songId: Long)

    @Query("DELETE FROM tag_text_fixes")
    suspend fun deleteAll()
}

@Dao
interface SongArtistDao {
    @Query("DELETE FROM song_artists WHERE songId = :songId")
    suspend fun deleteForSong(songId: Long)

    @Query("DELETE FROM song_artists WHERE songId IN (:songIds)")
    suspend fun deleteForSongs(songIds: List<Long>)

    @Query("DELETE FROM song_artists")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<SongArtistEntity>)

    @Transaction
    suspend fun replaceForSong(songId: Long, entries: List<SongArtistEntity>) {
        deleteForSong(songId)
        if (entries.isNotEmpty()) {
            upsertAll(entries)
        }
    }

    @Transaction
    suspend fun replaceForSongs(songIds: List<Long>, entries: List<SongArtistEntity>) {
        if (songIds.isEmpty()) return
        songIds.chunked(400).forEach { chunk ->
            deleteForSongs(chunk)
        }
        if (entries.isNotEmpty()) {
            entries.chunked(400).forEach { chunk ->
                upsertAll(chunk)
            }
        }
    }

    @Query(
        """
        SELECT sa.artistName AS artistName,
               COUNT(DISTINCT sa.songId) AS trackCount,
               COUNT(DISTINCT CASE WHEN s.isSingle = 0 THEN s.album END) AS albumCount,
               MIN(s.uri) AS representativeUri
        FROM song_artists sa
        INNER JOIN songs s ON s.id = sa.songId
        WHERE (:searchQuery = '' OR sa.artistName LIKE '%' || :searchQuery || '%')
        GROUP BY LOWER(sa.artistName)
        ORDER BY sa.artistName COLLATE NOCASE ASC
        """
    )
    fun observeSeparateArtists(searchQuery: String): Flow<List<ArtistProjection>>

    @Query(
        """
        SELECT s.*
        FROM songs s
        INNER JOIN song_artists sa ON sa.songId = s.id
        WHERE LOWER(sa.artistName) = LOWER(:artistName)
        GROUP BY s.id
        ORDER BY s.album COLLATE NOCASE ASC, s.discNumber ASC, s.trackNumber ASC, s.title COLLATE NOCASE ASC
        """
    )
    fun observeSongsForArtist(artistName: String): Flow<List<SongEntity>>

    @Query(
        """
        SELECT sa.artistName AS artistName,
               SUM(s.playCount) AS totalPlays,
               SUM(s.totalPlayedMs) AS totalListenedMs,
               COUNT(DISTINCT s.id) AS trackCount,
               MIN(s.uri) AS representativeUri
        FROM song_artists sa
        INNER JOIN songs s ON s.id = sa.songId
        WHERE s.playCount > 0
        GROUP BY LOWER(sa.artistName)
        ORDER BY totalPlays DESC, totalListenedMs DESC
        LIMIT :limit
        """
    )
    fun observeTopArtistsSeparate(limit: Int = 25): Flow<List<TopArtistProjection>>

    @Query("SELECT COUNT(*) FROM song_artists")
    suspend fun getCount(): Int
}

@Dao
interface AlbumReleaseTypeDao {
    @Query("SELECT * FROM album_release_types ORDER BY albumName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AlbumReleaseTypeEntity>>

    @Query("SELECT * FROM album_release_types ORDER BY albumName COLLATE NOCASE ASC")
    suspend fun getAllSnapshot(): List<AlbumReleaseTypeEntity>

    @Query("SELECT * FROM album_release_types WHERE albumKey = :albumKey LIMIT 1")
    suspend fun getByKey(albumKey: String): AlbumReleaseTypeEntity?

    @Query("SELECT * FROM album_release_types WHERE type = :type ORDER BY albumName COLLATE NOCASE ASC")
    fun observeByType(type: String): Flow<List<AlbumReleaseTypeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AlbumReleaseTypeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<AlbumReleaseTypeEntity>)

    @Query("DELETE FROM album_release_types WHERE albumKey = :albumKey")
    suspend fun deleteByKey(albumKey: String)

    @Query("DELETE FROM album_release_types WHERE source != 'MANUAL'")
    suspend fun clearNonManual()

    @Query("DELETE FROM album_release_types")
    suspend fun clearAll()
}
