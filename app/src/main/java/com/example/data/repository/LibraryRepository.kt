package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.example.data.db.FolderDao
import com.example.data.db.PlaylistDao
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistSongCrossRef
import com.example.data.db.SongDao
import com.example.data.db.SongQueryBuilder
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.ScanProgressState
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.LrcDocument
import com.example.model.LrcParser
import com.example.model.MusicFolder
import com.example.model.PlaylistSummary
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Repositorio central de la biblioteca musical local (Room + SAF Scanner + Letras LRC).
 */
class LibraryRepository(
    private val context: Context,
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val playlistDao: PlaylistDao,
    private val scanner: LibraryScanner
) {
    val scanState: StateFlow<ScanProgressState> = scanner.scanState

    fun observeSongCount(): Flow<Int> = songDao.observeSongCount()

    /** Paginación Room para bibliotecas de +10,000 canciones sin consumo excesivo de RAM. */
    fun pagingSongs(
        searchQuery: String,
        sortField: SortField,
        sortOrder: SortOrder
    ): Flow<PagingData<Song>> {
        val query = SongQueryBuilder.buildQuery(searchQuery, sortField, sortOrder)
        return Pager(
            config = PagingConfig(
                pageSize = 60,
                prefetchDistance = 24,
                enablePlaceholders = false
            ),
            pagingSourceFactory = { songDao.pagingSongs(query) }
        ).flow.map { pagingData -> pagingData.map { it.toDomain() } }
    }

    fun observeSongsSorted(
        searchQuery: String,
        sortField: SortField,
        sortOrder: SortOrder
    ): Flow<List<Song>> {
        val query = SongQueryBuilder.buildQuery(searchQuery, sortField, sortOrder)
        return songDao.observeSongsSorted(query).map { list -> list.map { it.toDomain() } }
    }

    fun observeAlbums(searchQuery: String): Flow<List<AlbumSummary>> =
        songDao.observeAlbums(searchQuery).map { list -> list.map { it.toDomain() } }

    fun observeAlbumSongs(albumName: String): Flow<List<Song>> =
        songDao.observeAlbumSongs(albumName).map { list -> list.map { it.toDomain() } }

    fun observeArtists(searchQuery: String): Flow<List<ArtistSummary>> =
        songDao.observeArtists(searchQuery).map { list -> list.map { it.toDomain() } }

    fun observeArtistSongs(artistName: String): Flow<List<Song>> =
        songDao.observeArtistSongs(artistName).map { list -> list.map { it.toDomain() } }

    fun observeSingles(searchQuery: String): Flow<List<Song>> =
        songDao.observeSingles(searchQuery).map { list -> list.map { it.toDomain() } }

    fun observeFavorites(searchQuery: String): Flow<List<Song>> =
        songDao.observeFavorites(searchQuery).map { list -> list.map { it.toDomain() } }

    fun observeFolders(): Flow<List<MusicFolder>> =
        folderDao.observeFolders().map { list -> list.map { it.toDomain() } }

    fun observeDistinctFolderPaths(): Flow<List<String>> =
        songDao.observeDistinctFolderPaths()

    fun observeSongsByFolderPath(folderPath: String): Flow<List<Song>> =
        songDao.observeSongsByFolderPath(folderPath).map { list -> list.map { it.toDomain() } }

    fun observePlaylists(): Flow<List<PlaylistSummary>> =
        playlistDao.observePlaylists().map { list -> list.map { it.toDomain() } }

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        playlistDao.observePlaylistSongs(playlistId).map { list -> list.map { it.toDomain() } }

    suspend fun getSongById(id: Long): Song? = songDao.getSongById(id)?.toDomain()

    suspend fun addAndScanFolder(treeUri: Uri): Int {
        scanner.registerFolder(treeUri)
        return scanner.scanSingleFolder(treeUri)
    }

    suspend fun removeFolder(treeUri: String) {
        scanner.removeFolder(treeUri)
    }

    suspend fun rescanAll(): Int = scanner.scanAllFolders()

    /** Marca o desmarca una canción como Sencillo (excluida de Álbumes). */
    suspend fun setSingleStatus(songId: Long, isSingle: Boolean): Song? {
        songDao.setSingleStatus(songId, isSingle)
        return songDao.getSongById(songId)?.toDomain()
    }

    suspend fun setFavoriteStatus(songId: Long, isFavorite: Boolean): Song? {
        songDao.setFavoriteStatus(songId, isFavorite)
        return songDao.getSongById(songId)?.toDomain()
    }

    suspend fun createPlaylist(name: String): Long {
        val clean = name.trim().ifBlank { "Nueva playlist" }
        return playlistDao.createPlaylist(PlaylistEntity(name = clean))
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) playlistDao.renamePlaylist(playlistId, clean)
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        val nextPos = playlistDao.getMaxPosition(playlistId) + 1
        playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, songId, nextPos))
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        playlistDao.removeSongFromPlaylist(playlistId, songId)
    }

    suspend fun getRandomSongs(limit: Int = 100): List<Song> =
        songDao.getRandomSongs(limit).map { it.toDomain() }

    /**
     * Lee y parsea el archivo .lrc asociado a la canción.
     */
    suspend fun loadLyricsForSong(song: Song): LrcDocument = withContext(Dispatchers.IO) {
        val lrcUriStr = song.lrcUri ?: return@withContext LrcDocument()
        runCatching {
            context.contentResolver.openInputStream(Uri.parse(lrcUriStr))?.use { stream ->
                val text = stream.bufferedReader(Charsets.UTF_8).readText()
                LrcParser.parse(text)
            } ?: LrcDocument()
        }.getOrDefault(LrcDocument())
    }
}
