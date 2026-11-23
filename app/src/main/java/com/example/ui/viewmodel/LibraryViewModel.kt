package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.audio.PlaybackController
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.ScanProgressState
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.MusicFolder
import com.example.model.PlaylistSummary
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel principal de la biblioteca local por carpetas.
 * Soporta paginación para +10,000 canciones, búsqueda, ordenamiento, Sencillos y Playlists.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortField = MutableStateFlow(SortField.TITLE)
    val sortField: StateFlow<SortField> = _sortField.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.ASC)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    val scanState: StateFlow<ScanProgressState> = libraryRepository.scanState

    val songCount: StateFlow<Int> = libraryRepository.observeSongCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val pagedSongs: Flow<PagingData<Song>> = combine(_searchQuery, _sortField, _sortOrder) { q, f, o ->
        Triple(q, f, o)
    }.flatMapLatest { (q, f, o) ->
        libraryRepository.pagingSongs(q, f, o)
    }.cachedIn(viewModelScope)

    val allSongsForQueue: StateFlow<List<Song>> = combine(_searchQuery, _sortField, _sortOrder) { q, f, o ->
        Triple(q, f, o)
    }.flatMapLatest { (q, f, o) ->
        libraryRepository.observeSongsSorted(q, f, o)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<AlbumSummary>> = _searchQuery
        .flatMapLatest { libraryRepository.observeAlbums(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<ArtistSummary>> = _searchQuery
        .flatMapLatest { libraryRepository.observeArtists(it) }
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

    init {
        viewModelScope.launch {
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

    fun observeAlbumSongs(albumName: String): Flow<List<Song>> =
        libraryRepository.observeAlbumSongs(albumName)

    fun observeArtistSongs(artistName: String): Flow<List<Song>> =
        libraryRepository.observeArtistSongs(artistName)

    fun observeFolderSongs(folderPath: String): Flow<List<Song>> =
        libraryRepository.observeSongsByFolderPath(folderPath)

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        libraryRepository.observePlaylistSongs(playlistId)

    fun createPlaylist(name: String) {
        viewModelScope.launch { libraryRepository.createPlaylist(name) }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch { libraryRepository.renamePlaylist(playlistId, newName) }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch { libraryRepository.deletePlaylist(playlistId) }
    }

    fun addSongToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { libraryRepository.addSongToPlaylist(playlistId, songId) }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { libraryRepository.removeSongFromPlaylist(playlistId, songId) }
    }
}
