package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.PlaybackController
import com.example.data.explorer.ExplorerItem
import com.example.data.explorer.ExplorerRoot
import com.example.data.explorer.FileExplorerRepository
import com.example.data.memory.UiMemoryStore
import com.example.model.ExplorerRecentEntry
import com.example.model.ExplorerUiMemory
import com.example.model.Song
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TransferOperation {
    COPY, MOVE
}

data class PendingFileTransfer(
    val items: List<ExplorerItem>,
    val move: Boolean
)

data class FileExplorerUiState(
    val roots: List<ExplorerRoot> = emptyList(),
    val activeRoot: ExplorerRoot? = null,
    val breadcrumbs: List<Pair<String, String>> = emptyList(),
    val items: List<ExplorerItem> = emptyList(),
    val selectedUris: Set<String> = emptySet(),
    val searchQuery: String = "",
    val audioOnly: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val showRecents: Boolean = false,
    val pendingTransfer: PendingFileTransfer? = null
) {
    val currentDirectoryUri: String? get() = breadcrumbs.lastOrNull()?.first
    val isMultiSelectActive: Boolean get() = selectedUris.isNotEmpty()
    val canGoUp: Boolean get() = breadcrumbs.size > 1
    val selectedItems: List<ExplorerItem> get() = items.filter { it.uri in selectedUris }
    val filteredItems: List<ExplorerItem>
        get() {
            val q = searchQuery.trim()
            return if (q.isEmpty()) items else items.filter { it.name.contains(q, ignoreCase = true) }
        }
}

class FileExplorerViewModel(
    private val explorerRepository: FileExplorerRepository,
    private val playbackController: PlaybackController,
    private val uiMemoryStore: UiMemoryStore? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(FileExplorerUiState())
    val uiState: StateFlow<FileExplorerUiState> = _uiState.asStateFlow()

    val recents: StateFlow<List<ExplorerRecentEntry>> = explorerRepository.observeRecents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var userInteractedExplorer = false
    private var appliedHydratedExplorer = false

    init {
        val initialMem = uiMemoryStore?.getExplorerMemory()
        if (initialMem != null && hasSavedExplorerState(initialMem)) {
            appliedHydratedExplorer = true
            applyExplorerMemory(initialMem)
            refreshRoots(autoOpenFirst = initialMem.breadcrumbs.isEmpty())
        } else {
            refreshRoots(autoOpenFirst = true)
        }
        if (uiMemoryStore != null) {
            viewModelScope.launch {
                uiMemoryStore.revision.collect { rev ->
                    if (rev > 0L && !userInteractedExplorer && !appliedHydratedExplorer) {
                        val mem = uiMemoryStore.getExplorerMemory()
                        if (hasSavedExplorerState(mem)) {
                            appliedHydratedExplorer = true
                            applyExplorerMemory(mem)
                            refreshRoots(autoOpenFirst = mem.breadcrumbs.isEmpty())
                        }
                    }
                }
            }
        }
    }

    private fun hasSavedExplorerState(mem: ExplorerUiMemory): Boolean =
        mem.breadcrumbs.isNotEmpty() || mem.showRecents || !mem.audioOnly ||
            mem.searchQuery.isNotEmpty() || mem.activeRootUri != null

    private fun applyExplorerMemory(mem: ExplorerUiMemory) {
        _uiState.update { state ->
            state.copy(
                breadcrumbs = if (mem.breadcrumbs.isNotEmpty()) mem.breadcrumbs else state.breadcrumbs,
                showRecents = mem.showRecents,
                audioOnly = mem.audioOnly,
                searchQuery = mem.searchQuery
            )
        }
        val targetDir = mem.breadcrumbs.lastOrNull()?.first
        if (!targetDir.isNullOrBlank()) {
            loadDirectory(targetDir)
        }
    }

    private fun persistExplorerMemory() {
        val st = _uiState.value
        uiMemoryStore?.updateExplorerMemory { cur ->
            cur.copy(
                activeRootUri = st.activeRoot?.uri ?: cur.activeRootUri,
                breadcrumbs = st.breadcrumbs,
                showRecents = st.showRecents,
                audioOnly = st.audioOnly,
                searchQuery = st.searchQuery
            )
        }
    }

    fun refreshRoots(autoOpenFirst: Boolean = false) {
        viewModelScope.launch {
            val roots = explorerRepository.discoverRoots()
            val currentActive = _uiState.value.activeRoot
            val savedRootUri = uiMemoryStore?.getExplorerMemory()?.activeRootUri
            val matched = roots.find { it.uri == (currentActive?.uri ?: savedRootUri) }
                ?: if (autoOpenFirst) roots.firstOrNull() else currentActive
            _uiState.update { state ->
                state.copy(
                    roots = roots,
                    activeRoot = state.activeRoot ?: matched
                )
            }
            if (matched != null && (_uiState.value.breadcrumbs.isEmpty() || (autoOpenFirst && currentActive == null && _uiState.value.breadcrumbs.isEmpty()))) {
                selectRootInternal(matched, recordMemory = false)
            }
        }
    }

    fun selectRoot(root: ExplorerRoot) {
        userInteractedExplorer = true
        selectRootInternal(root, recordMemory = true)
    }

    private fun selectRootInternal(root: ExplorerRoot, recordMemory: Boolean) {
        _uiState.update {
            it.copy(
                activeRoot = root,
                breadcrumbs = listOf(root.uri to root.label),
                selectedUris = emptySet(),
                showRecents = false,
                errorMessage = null
            )
        }
        if (recordMemory) persistExplorerMemory()
        loadDirectory(root.uri)
    }

    fun openDirectory(item: ExplorerItem) {
        if (!item.isDirectory) return
        userInteractedExplorer = true
        _uiState.update {
            it.copy(
                breadcrumbs = it.breadcrumbs + (item.uri to item.name),
                selectedUris = emptySet(),
                errorMessage = null
            )
        }
        persistExplorerMemory()
        loadDirectory(item.uri)
    }

    fun navigateUp(): Boolean {
        val crumbs = _uiState.value.breadcrumbs
        if (crumbs.size <= 1) return false
        userInteractedExplorer = true
        val next = crumbs.dropLast(1)
        _uiState.update { it.copy(breadcrumbs = next, selectedUris = emptySet(), errorMessage = null) }
        persistExplorerMemory()
        loadDirectory(next.last().first)
        return true
    }

    fun navigateToBreadcrumb(index: Int) {
        val crumbs = _uiState.value.breadcrumbs
        if (index !in crumbs.indices) return
        userInteractedExplorer = true
        val next = crumbs.take(index + 1)
        _uiState.update { it.copy(breadcrumbs = next, selectedUris = emptySet(), errorMessage = null) }
        persistExplorerMemory()
        loadDirectory(next.last().first)
    }

    fun refreshCurrentDirectory() {
        val dirUri = _uiState.value.currentDirectoryUri ?: return
        loadDirectory(dirUri)
    }

    private fun loadDirectory(dirUri: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = explorerRepository.listDirectory(dirUri, audioOnly = _uiState.value.audioOnly)
            result.fold(
                onSuccess = { list ->
                    _uiState.update {
                        it.copy(
                            items = list,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            items = emptyList(),
                            isLoading = false,
                            errorMessage = err.message ?: "No se pudo leer la carpeta."
                        )
                    }
                }
            )
        }
    }

    fun toggleAudioOnlyFilter() {
        userInteractedExplorer = true
        _uiState.update { it.copy(audioOnly = !it.audioOnly, selectedUris = emptySet()) }
        persistExplorerMemory()
        refreshCurrentDirectory()
    }

    fun updateSearchQuery(query: String) {
        userInteractedExplorer = true
        _uiState.update { it.copy(searchQuery = query) }
        persistExplorerMemory()
    }

    fun setShowRecents(show: Boolean) {
        userInteractedExplorer = true
        _uiState.update { it.copy(showRecents = show) }
        persistExplorerMemory()
    }

    fun toggleSelection(uri: String) {
        _uiState.update { state ->
            val next = if (uri in state.selectedUris) state.selectedUris - uri else state.selectedUris + uri
            state.copy(selectedUris = next)
        }
    }

    fun selectAllAudioInFolder() {
        _uiState.update { state ->
            val audioUris = state.filteredItems.filter { it.isAudio }.map { it.uri }.toSet()
            state.copy(selectedUris = audioUris)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedUris = emptySet()) }
    }

    fun playAudioItem(item: ExplorerItem) {
        if (!item.isAudio) {
            _events.tryEmit("Archivo '${item.name}' no es un formato de audio reproducible.")
            return
        }
        viewModelScope.launch {
            val allAudioInFolder = _uiState.value.items.filter { it.isAudio }
            val startIdx = allAudioInFolder.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
            val targetSong = explorerRepository.buildExternalSongFromUri(
                uriStr = item.uri,
                displayNameHint = item.name,
                sizeHint = item.sizeBytes,
                folderLabel = item.parentLabel.ifBlank { "Explorador" }
            )
            if (targetSong == null) {
                _events.tryEmit("No se pudo abrir '${item.name}'.")
                return@launch
            }
            val queue = if (allAudioInFolder.size <= 1) {
                listOf(targetSong)
            } else {
                // Construye la cola de la carpeta colocando la pista seleccionada lista para reproducir
                allAudioInFolder.mapIndexed { idx, entry ->
                    if (idx == startIdx) targetSong else buildLightweightQueueSong(entry)
                }
            }
            if (targetSong.isPlayable) {
                _events.tryEmit("Reproduciendo: ${targetSong.title}")
            }
            playbackController.playQueue(queue, startIndex = if (queue.size == 1) 0 else startIdx)
        }
    }

    fun playSelectedItems() {
        val selectedAudio = _uiState.value.selectedItems.filter { it.isAudio }
        if (selectedAudio.isEmpty()) {
            _events.tryEmit("Selecciona al menos un archivo de audio.")
            return
        }
        viewModelScope.launch {
            val songs = selectedAudio.mapNotNull { item ->
                explorerRepository.buildExternalSongFromUri(
                    uriStr = item.uri,
                    displayNameHint = item.name,
                    sizeHint = item.sizeBytes,
                    folderLabel = item.parentLabel.ifBlank { "Explorador" }
                )
            }
            if (songs.isNotEmpty()) {
                playbackController.playQueue(songs, 0)
                _uiState.update { it.copy(selectedUris = emptySet()) }
                _events.tryEmit("Cola externa iniciada (${songs.size} pistas).")
            }
        }
    }

    fun addItemToQueue(item: ExplorerItem) {
        if (!item.isAudio) return
        viewModelScope.launch {
            val song = explorerRepository.buildExternalSongFromUri(
                uriStr = item.uri,
                displayNameHint = item.name,
                sizeHint = item.sizeBytes,
                folderLabel = item.parentLabel.ifBlank { "Explorador" }
            ) ?: return@launch
            playbackController.addToQueue(song)
            _events.tryEmit("Añadida a cola: ${song.title}")
        }
    }

    fun addSelectedToQueue() {
        val selectedAudio = _uiState.value.selectedItems.filter { it.isAudio }
        if (selectedAudio.isEmpty()) return
        viewModelScope.launch {
            var added = 0
            selectedAudio.forEach { item ->
                val song = explorerRepository.buildExternalSongFromUri(
                    uriStr = item.uri,
                    displayNameHint = item.name,
                    sizeHint = item.sizeBytes,
                    folderLabel = item.parentLabel.ifBlank { "Explorador" }
                )
                if (song != null) {
                    playbackController.addToQueue(song)
                    added++
                }
            }
            _uiState.update { it.copy(selectedUris = emptySet()) }
            _events.tryEmit("$added pistas añadidas a la cola.")
        }
    }

    fun openExternalUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val songs = uris.mapNotNull { uri ->
                explorerRepository.buildExternalSongFromUri(uriStr = uri.toString(), folderLabel = "Archivo externo")
            }
            if (songs.isNotEmpty()) {
                playbackController.playQueue(songs, 0)
                _events.tryEmit("Abierto desde selector: ${songs.size} archivo(s).")
            } else {
                _events.tryEmit("No se pudo decodificar el archivo seleccionado.")
            }
        }
    }

    fun playRecentEntry(entry: ExplorerRecentEntry) {
        viewModelScope.launch {
            val song = explorerRepository.buildExternalSongFromUri(
                uriStr = entry.uri,
                displayNameHint = entry.displayName,
                sizeHint = entry.sizeBytes,
                folderLabel = entry.folderLabel
            )
            if (song != null) {
                playbackController.playQueue(listOf(song), 0)
            } else {
                explorerRepository.removeRecent(entry.uri)
                _events.tryEmit("El archivo reciente ya no es accesible.")
            }
        }
    }

    fun removeRecent(uri: String) {
        viewModelScope.launch { explorerRepository.removeRecent(uri) }
    }

    fun clearRecents() {
        viewModelScope.launch {
            explorerRepository.clearRecents()
            _events.tryEmit("Historial de recientes del explorador borrado.")
        }
    }

    fun authorizeSafFolder(treeUri: Uri) {
        viewModelScope.launch {
            explorerRepository.authorizeSafFolder(treeUri).fold(
                onSuccess = { root ->
                    refreshRoots(autoOpenFirst = false)
                    selectRoot(root)
                    _events.tryEmit("Carpeta '${root.label}' autorizada en el explorador.")
                },
                onFailure = { err ->
                    _events.tryEmit(err.message ?: "No se pudo autorizar la carpeta.")
                }
            )
        }
    }

    fun createFolder(name: String) {
        val parentUri = _uiState.value.currentDirectoryUri ?: return
        viewModelScope.launch {
            explorerRepository.createFolder(parentUri, name).fold(
                onSuccess = {
                    _events.tryEmit("Carpeta '${it.name}' creada.")
                    refreshCurrentDirectory()
                },
                onFailure = { err ->
                    _events.tryEmit(err.message ?: "Error al crear carpeta.")
                }
            )
        }
    }

    fun renameItem(item: ExplorerItem, newName: String) {
        viewModelScope.launch {
            explorerRepository.renameItem(item, newName).fold(
                onSuccess = {
                    _events.tryEmit("Renombrado a '${it.name}'.")
                    refreshCurrentDirectory()
                },
                onFailure = { err ->
                    _events.tryEmit(err.message ?: "No se pudo renombrar.")
                }
            )
        }
    }

    fun deleteItems(items: List<ExplorerItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val result = explorerRepository.deleteItems(items)
            _uiState.update { it.copy(selectedUris = emptySet()) }
            _events.tryEmit(result.message)
            refreshCurrentDirectory()
        }
    }

    fun stageTransfer(items: List<ExplorerItem>, move: Boolean) {
        if (items.isEmpty()) return
        _uiState.update {
            it.copy(
                pendingTransfer = PendingFileTransfer(items = items, move = move),
                selectedUris = emptySet()
            )
        }
        val modeLabel = if (move) "mover" else "copiar"
        _events.tryEmit("${items.size} elemento(s) listos para $modeLabel. Navega al destino y pulsa Pegar.")
    }

    fun executeTransferToCurrentDirectory() {
        val transfer = _uiState.value.pendingTransfer ?: return
        val destUri = _uiState.value.currentDirectoryUri ?: return
        viewModelScope.launch {
            val res = explorerRepository.copyOrMoveItems(transfer.items, destUri, transfer.move)
            _uiState.update { it.copy(pendingTransfer = null) }
            _events.tryEmit(res.message)
            refreshCurrentDirectory()
        }
    }

    fun cancelPendingTransfer() {
        _uiState.update { it.copy(pendingTransfer = null) }
    }

    fun importRootToLibrary(root: ExplorerRoot) {
        viewModelScope.launch {
            explorerRepository.importFolderToLibrary(root.uri).fold(
                onSuccess = { count ->
                    _events.tryEmit("Biblioteca sincronizada: $count nuevas canciones desde '${root.label}'.")
                    refreshRoots(autoOpenFirst = false)
                    refreshCurrentDirectory()
                },
                onFailure = { err ->
                    _events.tryEmit(err.message ?: "Error al importar carpeta a la biblioteca.")
                }
            )
        }
    }

    private suspend fun buildLightweightQueueSong(item: ExplorerItem): Song {
        return explorerRepository.buildExternalSongFromUri(
            uriStr = item.uri,
            displayNameHint = item.name,
            sizeHint = item.sizeBytes,
            folderLabel = item.parentLabel.ifBlank { "Explorador" }
        ) ?: Song(
            id = -kotlin.math.abs(item.uri.hashCode().toLong()).coerceAtLeast(1L),
            uri = item.uri,
            fileName = item.name,
            folderPath = item.parentLabel,
            folderUri = "",
            title = item.name.substringBeforeLast('.'),
            artist = "Archivo externo",
            album = item.parentLabel.ifBlank { "Explorador" },
            albumArtist = "Archivo externo",
            year = 0,
            genre = "",
            trackNumber = 0,
            discNumber = 1,
            durationMs = 0L,
            sizeBytes = item.sizeBytes,
            format = item.extension.uppercase().ifBlank { "AUDIO" },
            bitDepth = 16,
            sampleRate = 44100,
            bitrateKbps = 0,
            channels = 2,
            lrcUri = null,
            isSingle = false,
            isFavorite = false,
            dateAdded = item.lastModifiedMs,
            dateModified = item.lastModifiedMs
        )
    }
}
