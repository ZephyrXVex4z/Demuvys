package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.example.R
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.LibraryTab
import com.example.model.PlaylistSummary
import com.example.model.SmartPlaylist
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.ViewMode
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.BatchMetadataEditorSheet
import com.example.ui.components.LibraryToolsSheet
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.SingleMetadataEditorSheet
import com.example.ui.components.SmartPlaylistBuilderDialog
import com.example.ui.components.SongArtwork
import com.example.ui.components.SongListRow
import com.example.ui.components.StatsAndHistorySheet
import com.example.ui.theme.LocalUserSettings
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel

/**
 * Pantalla principal de la biblioteca musical por carpetas.
 * Incluye pestañas personalizables, "Reproducidas recientemente", estadísticas e historial,
 * playlists inteligentes + manuales, editor de metadatos individual y por lotes, y herramientas offline.
 */
@Composable
fun LibraryScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenEqualizer: () -> Unit = {},
    onActiveTabChanged: (LibraryTab) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = LocalUserSettings.current
    val caps = LocalCapabilities.current
    val canManageFolders = caps.isEnabled(CapabilityIds.FOLDER_MANAGEMENT)
    val canEditMeta = caps.isEnabled(CapabilityIds.METADATA_EDITOR)
    val canSinglesSmart = caps.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)

    val searchQuery by libraryViewModel.searchQuery.collectAsStateWithLifecycle()
    val sortField by libraryViewModel.sortField.collectAsStateWithLifecycle()
    val sortOrder by libraryViewModel.sortOrder.collectAsStateWithLifecycle()
    val scanState by libraryViewModel.scanState.collectAsStateWithLifecycle()
    val songCount by libraryViewModel.songCount.collectAsStateWithLifecycle()
    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()

    val pagedSongs = libraryViewModel.pagedSongs.collectAsLazyPagingItems()
    val allSongsSnapshot by libraryViewModel.allSongsForQueue.collectAsStateWithLifecycle()
    val albums by libraryViewModel.albums.collectAsStateWithLifecycle()
    val artists by libraryViewModel.artists.collectAsStateWithLifecycle()
    val singles by libraryViewModel.singles.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favorites.collectAsStateWithLifecycle()
    val folders by libraryViewModel.folders.collectAsStateWithLifecycle()
    val folderPaths by libraryViewModel.folderPaths.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()
    val recentlyPlayed by libraryViewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val smartPlaylists by libraryViewModel.smartPlaylists.collectAsStateWithLifecycle()
    val smartCounts by libraryViewModel.smartPlaylistCounts.collectAsStateWithLifecycle()
    val selectedSongIds by libraryViewModel.selectedSongIds.collectAsStateWithLifecycle()

    val selectionMode = canEditMeta && selectedSongIds.isNotEmpty()
    val effectiveViewMode = if (canFullCustom) settings.viewMode else ViewMode.LIST
    val effectiveGridColumns = if (canFullCustom) settings.gridColumns else 2

    val tabs = remember(caps, settings.visibleTabs) {
        CapabilityManager.allowedLibraryTabs(caps, settings.visibleTabs)
    }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val safeTabIndex = selectedTabIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    val activeTab = tabs.getOrElse(safeTabIndex) { LibraryTab.SONGS }

    LaunchedEffect(activeTab) {
        onActiveTabChanged(activeTab)
    }

    // Sub-navegación interna dentro de Álbumes, Artistas, Carpetas o Playlists
    var selectedAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedArtist by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFolderPath by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var selectedSmartPlaylist by remember { mutableStateOf<SmartPlaylist?>(null) }

    // Diálogos y hojas
    var songForPlaylistDialog by remember { mutableStateOf<Song?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var showStatsSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var songForMetadataEditor by remember { mutableStateOf<Song?>(null) }
    var showBatchMetadataSheet by remember { mutableStateOf(false) }
    var smartBuilderTarget by remember { mutableStateOf<SmartPlaylist?>(null) }
    var showSmartBuilder by remember { mutableStateOf(false) }

    // Selector SAF de carpetas persistentes (intenta lectura+escritura para poder editar etiquetas)
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, rwFlags)
            }.onFailure {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            libraryViewModel.addFolderAndScan(treeUri)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Cabecera superior con acciones rápidas
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "MuZicBit",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (canTechInfo) "$songCount pistas locales • Hi-Res Offline" else "$songCount pistas locales",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = { showStatsSheet = true },
                modifier = Modifier.testTag("open_stats_button")
            ) {
                Icon(Icons.Filled.QueryStats, contentDescription = "Historial y estadísticas")
            }

            if (canEditMeta) {
                IconButton(
                    onClick = { showToolsSheet = true },
                    modifier = Modifier.testTag("open_tools_button")
                ) {
                    Icon(Icons.Filled.Build, contentDescription = "Herramientas offline")
                }
            }

            IconButton(
                onClick = { showSearchBar = !showSearchBar },
                modifier = Modifier.testTag("toggle_search_button")
            ) {
                Icon(
                    imageVector = if (showSearchBar) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = "Buscar"
                )
            }

            if (canFullCustom) {
                IconButton(
                    onClick = {
                        val nextMode = if (settings.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
                        settingsViewModel.setViewMode(nextMode)
                    },
                    modifier = Modifier.testTag("toggle_view_mode_button")
                ) {
                    Icon(
                        imageVector = if (settings.viewMode == ViewMode.LIST) Icons.Filled.GridView else Icons.Filled.ViewList,
                        contentDescription = "Cambiar vista lista/cuadrícula"
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { showSortMenu = true },
                    modifier = Modifier.testTag("sort_menu_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Ordenar")
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    SortField.entries.forEach { field ->
                        val selected = field == sortField
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (selected) "✓ ${field.label} (${if (sortOrder == SortOrder.ASC) "↑" else "↓"})"
                                    else field.label
                                )
                            },
                            onClick = {
                                if (selected) libraryViewModel.toggleSortOrder()
                                else libraryViewModel.setSort(field)
                                showSortMenu = false
                            }
                        )
                    }
                }
            }

            if (canManageFolders || folders.isEmpty()) {
                FilledTonalIconButton(
                    onClick = { folderPickerLauncher.launch(null) },
                    modifier = Modifier.testTag("add_folder_button")
                ) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = "Añadir carpeta de música")
                }
            }
        }

        // Barra contextual de selección múltiple (edición de metadatos por lotes)
        AnimatedVisibility(visible = selectionMode) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "${selectedSongIds.size} seleccionadas",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = { showBatchMetadataSheet = true },
                        modifier = Modifier.testTag("batch_edit_button")
                    ) {
                        Icon(Icons.Filled.Edit, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Editar lote")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(onClick = { libraryViewModel.clearSelection() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancelar selección")
                    }
                }
            }
        }

        // Barra de búsqueda expandible
        AnimatedVisibility(visible = showSearchBar) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { libraryViewModel.setSearchQuery(it) },
                placeholder = { Text("Buscar canción, artista o álbum...") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { libraryViewModel.setSearchQuery("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Limpiar búsqueda")
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("library_search_input")
            )
        }

        // Indicador de escaneo en progreso
        AnimatedVisibility(visible = scanState.isScanning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Escaneando: ${scanState.currentFolder}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${scanState.scannedFiles} pistas",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // Pestañas dinámicas configurables
        ScrollableTabRow(
            selectedTabIndex = safeTabIndex,
            edgePadding = 12.dp,
            divider = {}
        ) {
            tabs.forEachIndexed { index, tab ->
                Tab(
                    selected = index == safeTabIndex,
                    onClick = {
                        selectedTabIndex = index
                        selectedAlbum = null
                        selectedArtist = null
                        selectedFolderPath = null
                        selectedPlaylist = null
                        selectedSmartPlaylist = null
                    },
                    text = {
                        Text(
                            text = tab.label,
                            fontWeight = if (index == safeTabIndex) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    modifier = Modifier.testTag("tab_${tab.key}")
                )
            }
        }

        // Estado vacío si aún no hay carpetas ni pistas (excepto pestaña Reproduciendo ahora)
        if (songCount == 0 && folders.isEmpty() && !scanState.isScanning && activeTab != LibraryTab.NOW_PLAYING) {
            EmptyLibraryState(
                onAddFolder = { folderPickerLauncher.launch(null) }
            )
        } else {
            // Contenido de la pestaña activa
            when (activeTab) {
                LibraryTab.NOW_PLAYING -> NowPlayingScreen(
                    playerViewModel = playerViewModel,
                    settingsViewModel = settingsViewModel,
                    onClose = {
                        val fallbackIdx = tabs.indexOfFirst { it != LibraryTab.NOW_PLAYING }.coerceAtLeast(0)
                        selectedTabIndex = fallbackIdx
                    },
                    onOpenEqualizer = onOpenEqualizer,
                    isEmbeddedTab = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("embedded_now_playing_tab")
                )

                LibraryTab.SONGS -> SongsTabContent(
                    pagedSongs = pagedSongs,
                    recentlyPlayed = if (searchQuery.isBlank()) recentlyPlayed else emptyList(),
                    currentSongId = playbackState.currentSong?.id,
                    viewMode = effectiveViewMode,
                    gridColumns = effectiveGridColumns,
                    canTechInfo = canTechInfo,
                    selectionMode = selectionMode,
                    selectedIds = selectedSongIds,
                    onShuffleAll = { libraryViewModel.shuffleAll() },
                    onRescan = { libraryViewModel.rescanAll() },
                    onPlayRecentAt = { idx -> libraryViewModel.playSongFromList(recentlyPlayed, idx) },
                    onPlayPagedSong = { clickedSong ->
                        if (selectionMode) libraryViewModel.toggleSongSelection(clickedSong.id)
                        else libraryViewModel.playSongSoloOrWithLibrary(clickedSong)
                    },
                    onLongClickSong = { song -> if (canEditMeta) libraryViewModel.toggleSongSelection(song.id) },
                    onToggleSingle = { libraryViewModel.toggleSingle(it) },
                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                    onPlayNext = { libraryViewModel.playNext(it) },
                    onAddToQueue = { libraryViewModel.addToQueue(it) },
                    onAddToPlaylist = { songForPlaylistDialog = it },
                    onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                )

                LibraryTab.ALBUMS -> {
                    val albumName = selectedAlbum
                    if (albumName != null) {
                        val albumSongs by libraryViewModel.observeAlbumSongs(albumName)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        DetailSongsView(
                            title = albumName,
                            subtitle = if (canSinglesSmart) "${albumSongs.size} pistas (sin sencillos)" else "${albumSongs.size} pistas",
                            songs = albumSongs,
                            currentSongId = playbackState.currentSong?.id,
                            selectionMode = selectionMode,
                            selectedIds = selectedSongIds,
                            onBack = { selectedAlbum = null },
                            onPlayAll = { libraryViewModel.playSongFromList(albumSongs, 0) },
                            onPlayIndex = { idx ->
                                val s = albumSongs[idx]
                                if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                                else libraryViewModel.playSongFromList(albumSongs, idx)
                            },
                            onLongClickSong = { if (canEditMeta) libraryViewModel.toggleSongSelection(it.id) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it },
                            onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                        )
                    } else {
                        AlbumsGridOrList(
                            albums = albums,
                            gridColumns = effectiveGridColumns,
                            onAlbumClick = { selectedAlbum = it.albumName }
                        )
                    }
                }

                LibraryTab.ARTISTS -> {
                    val artistName = selectedArtist
                    if (artistName != null) {
                        val artistSongs by libraryViewModel.observeArtistSongs(artistName)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        DetailSongsView(
                            title = artistName,
                            subtitle = "${artistSongs.size} pistas",
                            songs = artistSongs,
                            currentSongId = playbackState.currentSong?.id,
                            selectionMode = selectionMode,
                            selectedIds = selectedSongIds,
                            onBack = { selectedArtist = null },
                            onPlayAll = { libraryViewModel.playSongFromList(artistSongs, 0) },
                            onPlayIndex = { idx ->
                                val s = artistSongs[idx]
                                if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                                else libraryViewModel.playSongFromList(artistSongs, idx)
                            },
                            onLongClickSong = { if (canEditMeta) libraryViewModel.toggleSongSelection(it.id) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it },
                            onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                        )
                    } else {
                        ArtistsList(
                            artists = artists,
                            onArtistClick = { selectedArtist = it.artistName }
                        )
                    }
                }

                LibraryTab.SINGLES -> SimpleSongsList(
                    emptyMessage = "No hay canciones marcadas como Sencillo.\nUsa el menú (⋮) de cualquier canción para marcarla como Sencillo y excluirla de Álbumes.",
                    songs = singles,
                    currentSongId = playbackState.currentSong?.id,
                    selectionMode = selectionMode,
                    selectedIds = selectedSongIds,
                    onPlayIndex = { idx ->
                        val s = singles[idx]
                        if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                        else libraryViewModel.playSongFromList(singles, idx)
                    },
                    onLongClickSong = { if (canEditMeta) libraryViewModel.toggleSongSelection(it.id) },
                    onToggleSingle = { libraryViewModel.toggleSingle(it) },
                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                    onPlayNext = { libraryViewModel.playNext(it) },
                    onAddToQueue = { libraryViewModel.addToQueue(it) },
                    onAddToPlaylist = { songForPlaylistDialog = it },
                    onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                )

                LibraryTab.FOLDERS -> {
                    val folderPath = selectedFolderPath
                    if (folderPath != null) {
                        val folderSongs by libraryViewModel.observeFolderSongs(folderPath)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        DetailSongsView(
                            title = folderPath.substringAfterLast('/'),
                            subtitle = folderPath,
                            songs = folderSongs,
                            currentSongId = playbackState.currentSong?.id,
                            selectionMode = selectionMode,
                            selectedIds = selectedSongIds,
                            onBack = { selectedFolderPath = null },
                            onPlayAll = { libraryViewModel.playSongFromList(folderSongs, 0) },
                            onPlayIndex = { idx ->
                                val s = folderSongs[idx]
                                if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                                else libraryViewModel.playSongFromList(folderSongs, idx)
                            },
                            onLongClickSong = { if (canEditMeta) libraryViewModel.toggleSongSelection(it.id) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it },
                            onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                        )
                    } else {
                        FoldersTabContent(
                            safFolders = folders,
                            folderPaths = folderPaths,
                            canManageFolders = canManageFolders,
                            onAddFolder = { folderPickerLauncher.launch(null) },
                            onRescan = { libraryViewModel.rescanAll() },
                            onRemoveFolder = { libraryViewModel.removeFolder(it) },
                            onOpenFolderPath = { selectedFolderPath = it }
                        )
                    }
                }

                LibraryTab.PLAYLISTS -> {
                    val smartPl = if (canSinglesSmart) selectedSmartPlaylist else null
                    val playlist = selectedPlaylist
                    when {
                        smartPl != null -> {
                            val spSongs by libraryViewModel.observeSmartPlaylistSongs(smartPl)
                                .collectAsStateWithLifecycle(initialValue = emptyList())
                            DetailSongsView(
                                title = smartPl.name,
                                subtitle = "${spSongs.size} pistas • ${smartPl.rulesSummary()}",
                                songs = spSongs,
                                currentSongId = playbackState.currentSong?.id,
                                selectionMode = selectionMode,
                                selectedIds = selectedSongIds,
                                onBack = { selectedSmartPlaylist = null },
                                onPlayAll = { libraryViewModel.playSongFromList(spSongs, 0) },
                                onPlayIndex = { idx ->
                                    val s = spSongs[idx]
                                    if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                                    else libraryViewModel.playSongFromList(spSongs, idx)
                                },
                                onLongClickSong = { if (canEditMeta) libraryViewModel.toggleSongSelection(it.id) },
                                onToggleSingle = { libraryViewModel.toggleSingle(it) },
                                onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                                onPlayNext = { libraryViewModel.playNext(it) },
                                onAddToQueue = { libraryViewModel.addToQueue(it) },
                                onAddToPlaylist = { songForPlaylistDialog = it },
                                onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                            )
                        }
                        playlist != null -> {
                            val plSongs by libraryViewModel.observePlaylistSongs(playlist.id)
                                .collectAsStateWithLifecycle(initialValue = emptyList())
                            DetailSongsView(
                                title = playlist.name,
                                subtitle = "${plSongs.size} canciones",
                                songs = plSongs,
                                currentSongId = playbackState.currentSong?.id,
                                selectionMode = selectionMode,
                                selectedIds = selectedSongIds,
                                onBack = { selectedPlaylist = null },
                                onPlayAll = { libraryViewModel.playSongFromList(plSongs, 0) },
                                onPlayIndex = { idx ->
                                    val s = plSongs[idx]
                                    if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                                    else libraryViewModel.playSongFromList(plSongs, idx)
                                },
                                onLongClickSong = { if (canEditMeta) libraryViewModel.toggleSongSelection(it.id) },
                                onToggleSingle = { libraryViewModel.toggleSingle(it) },
                                onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                                onPlayNext = { libraryViewModel.playNext(it) },
                                onAddToQueue = { libraryViewModel.addToQueue(it) },
                                onAddToPlaylist = { songForPlaylistDialog = it },
                                onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                            )
                        }
                        else -> PlaylistsTabContent(
                            allowSmartPlaylists = canSinglesSmart,
                            smartPlaylists = smartPlaylists,
                            smartCounts = smartCounts,
                            playlists = playlists,
                            onCreatePlaylist = { showCreatePlaylistDialog = true },
                            onCreateSmartPlaylist = {
                                smartBuilderTarget = null
                                showSmartBuilder = true
                            },
                            onOpenSmartPlaylist = { selectedSmartPlaylist = it },
                            onPlaySmartPlaylist = { libraryViewModel.playSmartPlaylist(it) },
                            onEditSmartPlaylist = {
                                smartBuilderTarget = it
                                showSmartBuilder = true
                            },
                            onDeleteSmartPlaylist = { libraryViewModel.deleteSmartPlaylist(it.id) },
                            onOpenPlaylist = { selectedPlaylist = it },
                            onRenamePlaylist = { pl, name -> libraryViewModel.renamePlaylist(pl.id, name) },
                            onDeletePlaylist = { libraryViewModel.deletePlaylist(it.id) }
                        )
                    }
                }

                LibraryTab.FAVORITES -> SimpleSongsList(
                    emptyMessage = "Aún no tienes canciones favoritas.\nToca el corazón en cualquier canción.",
                    songs = favorites,
                    currentSongId = playbackState.currentSong?.id,
                    selectionMode = selectionMode,
                    selectedIds = selectedSongIds,
                    onPlayIndex = { idx ->
                        val s = favorites[idx]
                        if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                        else libraryViewModel.playSongFromList(favorites, idx)
                    },
                    onLongClickSong = { if (canEditMeta) libraryViewModel.toggleSongSelection(it.id) },
                    onToggleSingle = { libraryViewModel.toggleSingle(it) },
                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                    onPlayNext = { libraryViewModel.playNext(it) },
                    onAddToQueue = { libraryViewModel.addToQueue(it) },
                    onAddToPlaylist = { songForPlaylistDialog = it },
                    onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null
                )
            }
        }
    }

    // Hojas y diálogos modales
    if (showStatsSheet) {
        StatsAndHistorySheet(
            libraryViewModel = libraryViewModel,
            onDismiss = { showStatsSheet = false }
        )
    }

    if (showToolsSheet) {
        LibraryToolsSheet(
            libraryViewModel = libraryViewModel,
            onEditSongMetadata = { song ->
                showToolsSheet = false
                songForMetadataEditor = song
            },
            onDismiss = { showToolsSheet = false }
        )
    }

    songForMetadataEditor?.let { target ->
        SingleMetadataEditorSheet(
            song = target,
            onDismiss = { songForMetadataEditor = null },
            onSave = { edit ->
                libraryViewModel.editSongMetadata(target, edit)
                songForMetadataEditor = null
            }
        )
    }

    if (showBatchMetadataSheet) {
        val selectedSongs = remember(selectedSongIds, allSongsSnapshot) {
            allSongsSnapshot.filter { it.id in selectedSongIds }
        }
        BatchMetadataEditorSheet(
            songs = selectedSongs,
            onDismiss = { showBatchMetadataSheet = false },
            onApplyBatch = { batch ->
                libraryViewModel.editBatchMetadata(selectedSongs, batch)
                showBatchMetadataSheet = false
            }
        )
    }

    if (showSmartBuilder) {
        SmartPlaylistBuilderDialog(
            initial = smartBuilderTarget,
            onDismiss = { showSmartBuilder = false },
            onSave = { sp ->
                libraryViewModel.saveSmartPlaylist(sp)
                showSmartBuilder = false
            }
        )
    }

    // Diálogo crear nueva playlist manual
    if (showCreatePlaylistDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("Nueva playlist") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Nombre") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank()) libraryViewModel.createPlaylist(newName)
                    showCreatePlaylistDialog = false
                }) { Text("Crear") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancelar") }
            }
        )
    }

    // Diálogo añadir canción a playlist
    songForPlaylistDialog?.let { song ->
        AlertDialog(
            onDismissRequest = { songForPlaylistDialog = null },
            title = { Text("Añadir a playlist") },
            text = {
                Column {
                    if (playlists.isEmpty()) {
                        Text("No hay playlists creadas todavía.")
                    } else {
                        playlists.forEach { pl ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        libraryViewModel.addSongToPlaylist(pl.id, song.id)
                                        songForPlaylistDialog = null
                                    }
                                    .padding(vertical = 10.dp)
                            ) {
                                Text(pl.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text("${pl.songCount}", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    songForPlaylistDialog = null
                    showCreatePlaylistDialog = true
                }) { Text("Nueva playlist") }
            },
            dismissButton = {
                TextButton(onClick = { songForPlaylistDialog = null }) { Text("Cerrar") }
            }
        )
    }
}

@Composable
private fun EmptyLibraryState(onAddFolder: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
    ) {
        Image(
            painter = painterResource(R.drawable.img_empty_library_1795414586107),
            contentDescription = "Biblioteca vacía",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .aspectRatio(4f / 3f)
                .clip(MaterialTheme.shapes.large)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Tu música local en máxima fidelidad",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Selecciona una o varias carpetas con archivos FLAC, WAV, ALAC, DSD, MP3, OGG u OPUS. Zephyr escanea todas las subcarpetas automáticamente.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onAddFolder,
            modifier = Modifier.testTag("empty_add_folder_button")
        ) {
            Icon(Icons.Filled.CreateNewFolder, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Elegir carpeta de música")
        }
    }
}

@Composable
private fun SongsTabContent(
    pagedSongs: LazyPagingItems<Song>,
    recentlyPlayed: List<Song>,
    currentSongId: Long?,
    viewMode: ViewMode,
    gridColumns: Int,
    canTechInfo: Boolean,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onShuffleAll: () -> Unit,
    onRescan: () -> Unit,
    onPlayRecentAt: (Int) -> Unit,
    onPlayPagedSong: (Song) -> Unit,
    onLongClickSong: (Song) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onEditMetadata: ((Song) -> Unit)?
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            FilledTonalButton(
                onClick = onShuffleAll,
                modifier = Modifier.weight(1f).testTag("shuffle_all_button")
            ) {
                Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Aleatorio")
            }
            OutlinedButton(
                onClick = onRescan,
                modifier = Modifier.weight(1f).testTag("rescan_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reescanear")
            }
        }

        if (viewMode == ViewMode.LIST) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 120.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (recentlyPlayed.isNotEmpty() && !selectionMode) {
                    item(key = "recent_strip") {
                        RecentlyPlayedStrip(
                            songs = recentlyPlayed.take(12),
                            onPlayIndex = onPlayRecentAt
                        )
                    }
                }
                items(
                    count = pagedSongs.itemCount,
                    key = pagedSongs.itemKey { it.id }
                ) { index ->
                    val song = pagedSongs[index] ?: return@items
                    SongListRow(
                        song = song,
                        isPlayingNow = song.id == currentSongId,
                        selectionMode = selectionMode,
                        isSelected = song.id in selectedIds,
                        onClick = { onPlayPagedSong(song) },
                        onLongClick = { onLongClickSong(song) },
                        onToggleSingle = { onToggleSingle(song) },
                        onToggleFavorite = { onToggleFavorite(song) },
                        onPlayNext = { onPlayNext(song) },
                        onAddToQueue = { onAddToQueue(song) },
                        onAddToPlaylist = { onAddToPlaylist(song) },
                        onEditMetadata = onEditMetadata?.let { editCb -> { editCb(song) } }
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    count = pagedSongs.itemCount,
                    key = pagedSongs.itemKey { it.id }
                ) { index ->
                    val song = pagedSongs[index] ?: return@items
                    ElevatedCard(
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayPagedSong(song) }
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            SongArtwork(
                                audioUri = song.uri,
                                contentDescription = song.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = song.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (canTechInfo) {
                                Spacer(modifier = Modifier.height(4.dp))
                                AudioQualityBadge(
                                    text = "${song.format} ${song.sampleRate / 1000}kHz",
                                    isHiRes = song.formatInfo().isHiRes
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentlyPlayedStrip(
    songs: List<Song>,
    onPlayIndex: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = "Reproducidas recientemente",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(songs, key = { _, s -> "strip_${s.id}" }) { idx, song ->
                ElevatedCard(
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .width(116.dp)
                        .clickable { onPlayIndex(idx) }
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        SongArtwork(
                            audioUri = song.uri,
                            contentDescription = song.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumsGridOrList(
    albums: List<AlbumSummary>,
    gridColumns: Int,
    onAlbumClick: (AlbumSummary) -> Unit
) {
    if (albums.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No hay álbumes disponibles (los Sencillos se muestran en su propia pestaña).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns.coerceAtLeast(2)),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 120.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(albums, key = { it.albumName }) { album ->
            ElevatedCard(
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAlbumClick(album) }
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    SongArtwork(
                        audioUri = album.representativeUri,
                        contentDescription = album.albumName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = album.albumName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${album.albumArtist} • ${album.trackCount} pistas",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistsList(
    artists: List<ArtistSummary>,
    onArtistClick: (ArtistSummary) -> Unit
) {
    if (artists.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Sin artistas indexados", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(artists, key = { it.artistName }) { artist ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onArtistClick(artist) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    SongArtwork(
                        audioUri = artist.representativeUri,
                        contentDescription = artist.artistName,
                        size = 52.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = artist.artistName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${artist.albumCount} álbumes • ${artist.trackCount} canciones",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun SimpleSongsList(
    emptyMessage: String,
    songs: List<Song>,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onPlayIndex: (Int) -> Unit,
    onLongClickSong: (Song) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onEditMetadata: ((Song) -> Unit)?
) {
    if (songs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(32.dp)
            )
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 120.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
            SongListRow(
                song = song,
                isPlayingNow = song.id == currentSongId,
                selectionMode = selectionMode,
                isSelected = song.id in selectedIds,
                onClick = { onPlayIndex(index) },
                onLongClick = { onLongClickSong(song) },
                onToggleSingle = { onToggleSingle(song) },
                onToggleFavorite = { onToggleFavorite(song) },
                onPlayNext = { onPlayNext(song) },
                onAddToQueue = { onAddToQueue(song) },
                onAddToPlaylist = { onAddToPlaylist(song) },
                onEditMetadata = onEditMetadata?.let { editCb -> { editCb(song) } }
            )
        }
    }
}

@Composable
private fun FoldersTabContent(
    safFolders: List<com.example.model.MusicFolder>,
    folderPaths: List<String>,
    canManageFolders: Boolean,
    onAddFolder: () -> Unit,
    onRescan: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onOpenFolderPath: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canManageFolders || safFolders.isEmpty()) {
                    Button(onClick = onAddFolder, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.CreateNewFolder, null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Añadir carpeta")
                    }
                }
                OutlinedButton(onClick = onRescan, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Refresh, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reescanear")
                }
            }
        }

        if (safFolders.isNotEmpty()) {
            item {
                Text(
                    text = "Carpetas autorizadas",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(safFolders, key = { it.treeUri }) { folder ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Filled.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(folder.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${folder.songCount} pistas indexadas",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (canManageFolders) {
                            IconButton(onClick = { onRemoveFolder(folder.treeUri) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Quitar carpeta")
                            }
                        }
                    }
                }
            }
        }

        if (folderPaths.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Carpetas detectadas",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(folderPaths, key = { it }) { path ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenFolderPath(path) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(path.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall)
                            Text(
                                path,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistsTabContent(
    allowSmartPlaylists: Boolean,
    smartPlaylists: List<SmartPlaylist>,
    smartCounts: Map<Long, Int>,
    playlists: List<PlaylistSummary>,
    onCreatePlaylist: () -> Unit,
    onCreateSmartPlaylist: () -> Unit,
    onOpenSmartPlaylist: (SmartPlaylist) -> Unit,
    onPlaySmartPlaylist: (SmartPlaylist) -> Unit,
    onEditSmartPlaylist: (SmartPlaylist) -> Unit,
    onDeleteSmartPlaylist: (SmartPlaylist) -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    onRenamePlaylist: (PlaylistSummary, String) -> Unit,
    onDeletePlaylist: (PlaylistSummary) -> Unit
) {
    var renamingTarget by remember { mutableStateOf<PlaylistSummary?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (allowSmartPlaylists) {
                    Button(
                        onClick = onCreateSmartPlaylist,
                        modifier = Modifier.weight(1f).testTag("create_smart_playlist_button")
                    ) {
                        Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Inteligente")
                    }
                }
                OutlinedButton(
                    onClick = onCreatePlaylist,
                    modifier = Modifier.weight(1f).testTag("create_playlist_button")
                ) {
                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (allowSmartPlaylists) "Manual" else "Nueva playlist")
                }
            }
        }

        if (allowSmartPlaylists && smartPlaylists.isNotEmpty()) {
            item {
                Text(
                    text = "Playlists Inteligentes",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(smartPlaylists, key = { "smart_${it.id}_${it.name}" }) { sp ->
                val count = smartCounts[sp.id] ?: 0
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSmartPlaylist(sp) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Icon(Icons.Filled.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sp.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "$count pistas • ${sp.rulesSummary()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onPlaySmartPlaylist(sp) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Reproducir")
                        }
                        if (!sp.isBuiltIn) {
                            IconButton(onClick = { onEditSmartPlaylist(sp) }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Editar")
                            }
                            IconButton(onClick = { onDeleteSmartPlaylist(sp) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Eliminar")
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Playlists Manuales",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (playlists.isEmpty()) {
            item {
                Text(
                    text = "Aún no tienes playlists manuales. Pulsa 'Manual' para crear una.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        } else {
            items(playlists, key = { it.id }) { pl ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenPlaylist(pl) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Icon(Icons.Filled.Album, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${pl.songCount} canciones",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { renamingTarget = pl }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Renombrar playlist")
                        }
                        IconButton(onClick = { onDeletePlaylist(pl) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Eliminar playlist")
                        }
                    }
                }
            }
        }
    }

    renamingTarget?.let { target ->
        var text by remember { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text("Renombrar playlist") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    onRenamePlaylist(target, text)
                    renamingTarget = null
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun DetailSongsView(
    title: String,
    subtitle: String,
    songs: List<Song>,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onLongClickSong: (Song) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onEditMetadata: ((Song) -> Unit)?
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (songs.isNotEmpty()) {
                FilledTonalButton(onClick = onPlayAll) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reproducir")
                }
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 120.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(songs, key = { _, song -> song.id }) { idx, song ->
                SongListRow(
                    song = song,
                    isPlayingNow = song.id == currentSongId,
                    selectionMode = selectionMode,
                    isSelected = song.id in selectedIds,
                    onClick = { onPlayIndex(idx) },
                    onLongClick = { onLongClickSong(song) },
                    onToggleSingle = { onToggleSingle(song) },
                    onToggleFavorite = { onToggleFavorite(song) },
                    onPlayNext = { onPlayNext(song) },
                    onAddToQueue = { onAddToQueue(song) },
                    onAddToPlaylist = { onAddToPlaylist(song) },
                    onEditMetadata = onEditMetadata?.let { editCb -> { editCb(song) } }
                )
            }
        }
    }
}
