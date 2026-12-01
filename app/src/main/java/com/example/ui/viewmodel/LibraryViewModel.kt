package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.audio.PlaybackController
import com.example.data.db.HiddenSongEntity
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.AudioDeleteTarget
import com.example.data.repository.BatchDeleteResult
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.BatchAudioMetadataEdit
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.data.scanner.ScanProgressState
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.GenreSummary
import com.example.model.LibraryHealthSummary
import com.example.model.ListeningStatsSummary
import com.example.model.MusicFolder
import com.example.model.PlaybackHistoryEntry
import com.example.model.PlaylistSummary
import com.example.model.ScrobbleEntry
import com.example.data.repository.LastFmRepository
import com.example.model.LastFmAlbumInfo
import com.example.model.LastFmArtistInfo
import com.example.model.LastFmSettings
import com.example.model.RatingFilter
import com.example.model.RatingLookup
import com.example.model.RatingSettings
import com.example.model.RatingStatsSummary
import com.example.model.SmartPlaylist
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.TopAlbumStat
import com.example.model.TopArtistStat
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel principal de la biblioteca local por carpetas.
 * Soporta paginación para +10,000 canciones, estadísticas/historial, playlists inteligentes,
 * editor de metadatos individual y por lotes, y herramientas offline de diagnóstico.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val settingsRepository: SettingsRepository,
    private val toolsAnalyzer: LibraryToolsAnalyzer,
    private val lastFmRepository: LastFmRepository? = null
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortField = MutableStateFlow(SortField.TITLE)
    val sortField: StateFlow<SortField> = _sortField.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.ASC)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _statusMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val statusMessages: SharedFlow<String> = _statusMessages.asSharedFlow()

    private val _selectedSongIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedSongIds: StateFlow<Set<Long>> = _selectedSongIds.asStateFlow()

    data class HideUndoPrompt(
        val hiddenEntities: List<HiddenSongEntity>,
        val message: String,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private val _hideUndoPrompts = MutableSharedFlow<HideUndoPrompt>(extraBufferCapacity = 4)
    val hideUndoPrompts: SharedFlow<HideUndoPrompt> = _hideUndoPrompts.asSharedFlow()

    private val _batchDeleteResult = MutableStateFlow<BatchDeleteResult?>(null)
    val batchDeleteResult: StateFlow<BatchDeleteResult?> = _batchDeleteResult.asStateFlow()

    private val _healthSummary = MutableStateFlow(LibraryHealthSummary())
    val healthSummary: StateFlow<LibraryHealthSummary> = _healthSummary.asStateFlow()

    private val _isAnalyzingHealth = MutableStateFlow(false)
    val isAnalyzingHealth: StateFlow<Boolean> = _isAnalyzingHealth.asStateFlow()

    private val _ratingFilter = MutableStateFlow(RatingFilter.ALL)
    val ratingFilter: StateFlow<RatingFilter> = _ratingFilter.asStateFlow()

    val lastFmSettings: StateFlow<LastFmSettings> = settingsRepository.settingsFlow
        .map { it.lastFm }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LastFmSettings())

    val ratingSettings: StateFlow<RatingSettings> = settingsRepository.settingsFlow
        .map { it.ratingSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RatingSettings())

    val ratingLookup: StateFlow<RatingLookup> = libraryRepository.observeRatingLookup()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RatingLookup.EMPTY)

    val scanState: StateFlow<ScanProgressState> = libraryRepository.scanState

    val songCount: StateFlow<Int> = libraryRepository.observeSongCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val pagedSongs: Flow<PagingData<Song>> = combine(
        _searchQuery,
        _sortField,
        _sortOrder,
        _ratingFilter
    ) { q, f, o, rf ->
        listOf(q, f, o, rf)
    }.flatMapLatest { params ->
        val q = params[0] as String
        val f = params[1] as SortField
        val o = params[2] as SortOrder
        val rf = params[3] as RatingFilter
        if (f != SortField.RATING && rf == RatingFilter.ALL) {
            libraryRepository.pagingSongs(q, f, o)
        } else {
            val baseField = if (f == SortField.RATING) SortField.TITLE else f
            combine(
                libraryRepository.observeSongsSorted(q, baseField, o),
                libraryRepository.observeRatingLookup()
            ) { list, lookup ->
                PagingData.from(libraryRepository.filterAndSortSongsByRating(list, f, o, rf, lookup))
            }
        }
    }.cachedIn(viewModelScope)

    val allSongsForQueue: StateFlow<List<Song>> = combine(
        _searchQuery,
        _sortField,
        _sortOrder,
        _ratingFilter
    ) { q, f, o, rf ->
        listOf(q, f, o, rf)
    }.flatMapLatest { params ->
        val q = params[0] as String
        val f = params[1] as SortField
        val o = params[2] as SortOrder
        val rf = params[3] as RatingFilter
        val baseField = if (f == SortField.RATING) SortField.TITLE else f
        if (f != SortField.RATING && rf == RatingFilter.ALL) {
            libraryRepository.observeSongsSorted(q, f, o)
        } else {
            combine(
                libraryRepository.observeSongsSorted(q, baseField, o),
                libraryRepository.observeRatingLookup()
            ) { list, lookup ->
                libraryRepository.filterAndSortSongsByRating(list, f, o, rf, lookup)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val ratingStats: StateFlow<RatingStatsSummary> = combine(
        libraryRepository.observeSongsSorted("", SortField.TITLE, SortOrder.ASC),
        libraryRepository.observeRatingLookup()
    ) { allSongs, lookup ->
        libraryRepository.buildRatingStats(allSongs, lookup)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RatingStatsSummary())

    val albums: StateFlow<List<AlbumSummary>> = _searchQuery
        .flatMapLatest { libraryRepository.observeAlbums(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<ArtistSummary>> = _searchQuery
        .flatMapLatest { libraryRepository.observeArtists(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val genres: StateFlow<List<GenreSummary>> = libraryRepository.observeGenres()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val singles: StateFlow<List<Song>> = _searchQuery
        .flatMapLatest { libraryRepository.observeSingles(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favorites: StateFlow<List<Song>> = _searchQuery
        .flatMapLatest { libraryRepository.observeFavorites(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<MusicFolder>> = libraryRepository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folderPaths: StateFlow<List<String>> = libraryRepository.observeDistinctFolderPaths()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Historial y estadísticas
    val recentlyPlayed: StateFlow<List<Song>> = libraryRepository.observeRecentlyPlayed(25)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val topSongs: StateFlow<List<Song>> = libraryRepository.observeTopSongs(25)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val topArtists: StateFlow<List<TopArtistStat>> = libraryRepository.observeTopArtists(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val topAlbums: StateFlow<List<TopAlbumStat>> = libraryRepository.observeTopAlbums(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val listeningStats: StateFlow<ListeningStatsSummary> = libraryRepository.observeListeningStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListeningStatsSummary())

    val recentHistory: StateFlow<List<PlaybackHistoryEntry>> = libraryRepository.observeRecentHistory(100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scrobbleCount: StateFlow<Int> = libraryRepository.observeScrobbleCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val recentScrobbles: StateFlow<List<ScrobbleEntry>> = libraryRepository.observeRecentScrobbles(50)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Playlists inteligentes
    val smartPlaylists: StateFlow<List<SmartPlaylist>> = libraryRepository.observeSmartPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val smartPlaylistCounts: StateFlow<Map<Long, Int>> = libraryRepository.observeSmartPlaylistCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    init {
        viewModelScope.launch {
            delay(750L)
            val settings = settingsRepository.getCurrentSettings()
            if (settings.autoScanOnLaunch) {
                libraryRepository.rescanAll()
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSort(field: SortField, order: SortOrder = _sortOrder.value) {
        _sortField.value = field
        _sortOrder.value = order
    }

    fun toggleSortOrder() {
        _sortOrder.value = if (_sortOrder.value == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
    }

    fun setRatingFilter(filter: RatingFilter) {
        _ratingFilter.value = filter
    }

    fun rateSong(song: Song, stars: Float) {
        viewModelScope.launch {
            val res = libraryRepository.rateSong(song, stars)
            _statusMessages.tryEmit(res.message)
        }
    }

    fun rateSongs(songs: List<Song>, stars: Float) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val res = libraryRepository.rateSongs(songs, stars)
            _statusMessages.tryEmit(res.message)
        }
    }

    fun rateSelectedSongs(stars: Float) {
        val ids = _selectedSongIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val resolved = libraryRepository.getSongsByIds(ids)
            if (resolved.isNotEmpty()) {
                val res = libraryRepository.rateSongs(resolved, stars)
                _statusMessages.tryEmit(res.message)
            }
            _selectedSongIds.value = emptySet()
        }
    }

    fun addFolderAndScan(treeUri: Uri) {
        viewModelScope.launch {
            libraryRepository.addAndScanFolder(treeUri)
        }
    }

    fun removeFolder(treeUri: String) {
        viewModelScope.launch {
            libraryRepository.removeFolder(treeUri)
        }
    }

    fun rescanAll() {
        viewModelScope.launch {
            libraryRepository.rescanAll()
        }
    }

    fun playSongFromList(songs: List<Song>, index: Int) {
        playbackController.playQueue(songs, index)
    }

    fun playSongSoloOrWithLibrary(song: Song) {
        val currentList = allSongsForQueue.value
        val idx = currentList.indexOfFirst { it.id == song.id }
        if (idx >= 0) {
            playbackController.playQueue(currentList, idx)
        } else {
            playbackController.playQueue(listOf(song), 0)
        }
    }

    fun shuffleAll() {
        viewModelScope.launch {
            val songs = allSongsForQueue.value.ifEmpty { libraryRepository.getRandomSongs(200) }
            if (songs.isNotEmpty()) {
                playbackController.setShuffle(true)
                playbackController.playQueue(songs.shuffled(), 0)
            }
        }
    }

    fun playNext(song: Song) = playbackController.playNextInQueue(song)

    fun addToQueue(song: Song) = playbackController.addToQueue(song)

    fun shufflePlaySongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        playbackController.setShuffle(true)
        playbackController.playQueue(songs.shuffled(), 0)
    }

    fun playSongsNext(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (playbackController.uiState.value.queue.isEmpty()) {
            playbackController.playQueue(songs, 0)
        } else {
            songs.asReversed().forEach { playbackController.playNextInQueue(it) }
        }
        _statusMessages.tryEmit("${songs.size} pistas añadidas a continuación.")
    }

    fun addSongsToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (playbackController.uiState.value.queue.isEmpty()) {
            playbackController.playQueue(songs, 0)
        } else {
            songs.forEach { playbackController.addToQueue(it) }
        }
        _statusMessages.tryEmit("${songs.size} pistas añadidas a la cola.")
    }

    suspend fun loadLastFmArtistInfo(artistName: String): Result<LastFmArtistInfo>? =
        lastFmRepository?.loadArtistInfo(artistName)

    suspend fun loadLastFmAlbumInfo(artistName: String, albumName: String): Result<LastFmAlbumInfo>? =
        lastFmRepository?.loadAlbumInfo(artistName, albumName)

    fun playLocalSongById(songId: Long) {
        viewModelScope.launch {
            val song = libraryRepository.getSongById(songId)
            if (song != null) {
                playbackController.playQueue(listOf(song), 0)
            } else {
                _statusMessages.tryEmit("La canción ya no está en la biblioteca local.")
            }
        }
    }

    fun toggleSingle(song: Song) {
        viewModelScope.launch {
            val updated = libraryRepository.setSingleStatus(song.id, !song.isSingle)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun toggleFavorite(song: Song) {
        viewModelScope.launch {
            val updated = libraryRepository.setFavoriteStatus(song.id, !song.isFavorite)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun toggleCollectionFavorite(songs: List<Song>) {
        if (songs.isEmpty()) return
        val makeFavorite = songs.any { !it.isFavorite }
        viewModelScope.launch {
            libraryRepository.setSongsFavoriteStatus(songs.map { it.id }, makeFavorite)
            songs.forEach { song ->
                playbackController.updateSongInQueue(song.copy(isFavorite = makeFavorite))
            }
            _statusMessages.tryEmit(
                if (makeFavorite) "${songs.size} pistas marcadas como favoritas."
                else "${songs.size} pistas quitadas de favoritos."
            )
        }
    }

    fun observeAlbumSongs(albumName: String): Flow<List<Song>> =
        libraryRepository.observeAlbumSongs(albumName)

    fun observeArtistSongs(artistName: String): Flow<List<Song>> =
        libraryRepository.observeArtistSongs(artistName)

    fun observeGenreSongs(genreName: String): Flow<List<Song>> =
        libraryRepository.observeSongsByGenre(genreName)

    fun observeFolderSongs(folderPath: String): Flow<List<Song>> =
        libraryRepository.observeSongsByFolderPath(folderPath)

    fun observePlaylistSummary(playlistId: Long): Flow<PlaylistSummary?> =
        libraryRepository.observePlaylistSummary(playlistId)

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        libraryRepository.observePlaylistSongs(playlistId)

    fun observeSmartPlaylistSongs(smartPlaylist: SmartPlaylist): Flow<List<Song>> =
        libraryRepository.observeSmartPlaylistSongs(smartPlaylist)

    fun createPlaylist(name: String, description: String = "") {
        viewModelScope.launch { libraryRepository.createPlaylist(name, description) }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch { libraryRepository.renamePlaylist(playlistId, newName) }
    }

    fun updatePlaylistDetails(playlistId: Long, newName: String, newDescription: String) {
        viewModelScope.launch {
            libraryRepository.updatePlaylistDetails(playlistId, newName, newDescription)
            _statusMessages.tryEmit("Playlist actualizada.")
        }
    }

    fun setPlaylistCustomCoverBitmap(playlistId: Long, bitmap: Bitmap) {
        viewModelScope.launch {
            val savedPath = libraryRepository.savePlaylistCustomCoverBitmap(playlistId, bitmap)
            _statusMessages.tryEmit(
                if (savedPath != null) "Portada de playlist actualizada."
                else "No se pudo guardar la imagen seleccionada."
            )
        }
    }

    fun clearPlaylistCustomCover(playlistId: Long) {
        viewModelScope.launch {
            libraryRepository.clearPlaylistCustomCover(playlistId)
            _statusMessages.tryEmit("Portada personalizada eliminada (usando mosaico automático).")
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch { libraryRepository.deletePlaylist(playlistId) }
    }

    fun duplicatePlaylist(playlistId: Long, onDuplicated: (PlaylistSummary) -> Unit = {}) {
        viewModelScope.launch {
            val created = libraryRepository.duplicatePlaylist(playlistId)
            if (created != null) {
                _statusMessages.tryEmit("Playlist duplicada: '${created.name}'.")
                onDuplicated(created)
            }
        }
    }

    fun addSongToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { libraryRepository.addSongToPlaylist(playlistId, songId) }
    }

    fun addSongsToPlaylist(playlistId: Long, songs: List<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            songs.forEach { libraryRepository.addSongToPlaylist(playlistId, it.id) }
            _statusMessages.tryEmit("${songs.size} pistas añadidas a la playlist.")
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { libraryRepository.removeSongFromPlaylist(playlistId, songId) }
    }

    fun restoreSongToPlaylist(playlistId: Long, songId: Long, index: Int) {
        viewModelScope.launch { libraryRepository.insertSongInPlaylistAt(playlistId, songId, index) }
    }

    fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
        viewModelScope.launch { libraryRepository.reorderPlaylistSongs(playlistId, orderedSongIds) }
    }

    fun saveSmartPlaylist(playlist: SmartPlaylist) {
        viewModelScope.launch {
            libraryRepository.saveSmartPlaylist(playlist)
            _statusMessages.tryEmit("Playlist inteligente '${playlist.name}' guardada.")
        }
    }

    fun deleteSmartPlaylist(id: Long) {
        viewModelScope.launch {
            libraryRepository.deleteSmartPlaylist(id)
            _statusMessages.tryEmit("Playlist inteligente eliminada.")
        }
    }

    fun playSmartPlaylist(playlist: SmartPlaylist) {
        viewModelScope.launch {
            val songs = libraryRepository.evaluateSmartPlaylistNow(playlist)
            if (songs.isNotEmpty()) {
                playbackController.playQueue(songs, 0)
            } else {
                _statusMessages.tryEmit("La playlist '${playlist.name}' no tiene coincidencias.")
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            libraryRepository.clearPlaybackHistory()
            _statusMessages.tryEmit("Historial de reproducción limpiado.")
        }
    }

    suspend fun exportScrobblerLogContent(): String = libraryRepository.exportScrobblerLogContent()

    fun clearScrobbles() {
        viewModelScope.launch {
            libraryRepository.clearScrobbles()
            _statusMessages.tryEmit("Registro local de scrobbles limpiado.")
        }
    }

    fun emitStatus(message: String) {
        _statusMessages.tryEmit(message)
    }

    // Selección múltiple para edición por lotes
    fun toggleSongSelection(songId: Long) {
        _selectedSongIds.update { current ->
            if (songId in current) current - songId else current + songId
        }
    }

    fun selectSongs(ids: Collection<Long>) {
        _selectedSongIds.update { it + ids }
    }

    fun clearSelection() {
        _selectedSongIds.value = emptySet()
    }

    fun editSongMetadata(song: Song, edit: AudioMetadataEdit) {
        viewModelScope.launch {
            val (updated, outcome) = libraryRepository.editSongMetadata(song, edit)
            if (updated != null) {
                playbackController.updateSongInQueue(updated)
            }
            _statusMessages.tryEmit(outcome.message)
        }
    }

    fun editBatchMetadata(songs: List<Song>, batch: BatchAudioMetadataEdit) {
        viewModelScope.launch {
            val (updatedList, msg) = libraryRepository.editBatchMetadata(songs, batch)
            updatedList.forEach { playbackController.updateSongInQueue(it) }
            _selectedSongIds.value = emptySet()
            _statusMessages.tryEmit(msg)
        }
    }

    // Herramientas offline
    fun runHealthCheck(checkBrokenFiles: Boolean = true, checkEmbeddedCovers: Boolean = false) {
        if (_isAnalyzingHealth.value) return
        viewModelScope.launch {
            _isAnalyzingHealth.value = true
            try {
                _healthSummary.value = toolsAnalyzer.runFullHealthCheck(
                    checkBrokenFiles = checkBrokenFiles,
                    checkEmbeddedCovers = checkEmbeddedCovers
                )
            } finally {
                _isAnalyzingHealth.value = false
            }
        }
    }

    fun pruneBrokenSongs(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            libraryRepository.removeSongsByIds(ids)
            _statusMessages.tryEmit("${ids.size} pistas inaccesibles eliminadas de la biblioteca.")
            runHealthCheck()
        }
    }

    suspend fun resolveSongsByIds(ids: Set<Long>): List<Song> {
        if (ids.isEmpty()) return emptyList()
        return libraryRepository.getSongsByIds(ids)
    }

    fun hideSongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val saved = libraryRepository.hideSongs(songs)
            val uris = songs.map { it.uri }.toSet()
            playbackController.removeSongsByUris(uris)
            val hiddenOrigIds = saved.map { it.originalSongId }.toSet() + songs.map { it.id }.toSet()
            _selectedSongIds.update { it - hiddenOrigIds }
            if (saved.isNotEmpty()) {
                val msg = if (saved.size == 1) {
                    "'${saved.first().title}' quitada de la app."
                } else {
                    "${saved.size} canciones quitadas de la app."
                }
                _hideUndoPrompts.tryEmit(HideUndoPrompt(hiddenEntities = saved, message = msg))
            }
        }
    }

    fun hideSelectedSongs() {
        val ids = _selectedSongIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val resolved = libraryRepository.getSongsByIds(ids)
            if (resolved.isNotEmpty()) {
                val saved = libraryRepository.hideSongs(resolved)
                playbackController.removeSongsByUris(resolved.map { it.uri }.toSet())
                _selectedSongIds.value = emptySet()
                if (saved.isNotEmpty()) {
                    val msg = if (saved.size == 1) {
                        "'${saved.first().title}' quitada de la app."
                    } else {
                        "${saved.size} canciones quitadas de la app."
                    }
                    _hideUndoPrompts.tryEmit(HideUndoPrompt(hiddenEntities = saved, message = msg))
                }
            } else {
                _selectedSongIds.value = emptySet()
            }
        }
    }

    fun undoHideSongs(prompt: HideUndoPrompt) {
        val ids = prompt.hiddenEntities.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val restored = libraryRepository.restoreHiddenSongs(ids)
            if (restored.isNotEmpty()) {
                val msg = if (restored.size == 1) {
                    "'${restored.first().title}' restaurada en la biblioteca."
                } else {
                    "${restored.size} canciones restauradas en la biblioteca."
                }
                _statusMessages.tryEmit(msg)
            }
        }
    }

    fun deleteSongsPhysically(songs: List<Song>, deleteCompanionLrc: Boolean) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val targets = songs.distinctBy { it.uri }.map { AudioDeleteTarget(song = it, hiddenEntityId = null) }
            val result = libraryRepository.deleteSongFiles(targets, deleteCompanionLrc = deleteCompanionLrc)
            if (result.deletedUris.isNotEmpty()) {
                playbackController.removeSongsByUris(result.deletedUris)
            }
            val deletedIds = result.results.filter { it.deleted }.map { it.song.id }.toSet()
            _selectedSongIds.update { it - deletedIds }
            _batchDeleteResult.value = result
        }
    }

    fun dismissBatchDeleteResult() {
        _batchDeleteResult.value = null
    }

    fun hideFailedDeletedSongs(failedSongs: List<Song>) {
        _batchDeleteResult.value = null
        if (failedSongs.isNotEmpty()) {
            hideSongs(failedSongs)
        }
    }
}
