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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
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
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.LibraryTab
import com.example.model.PlaylistSummary
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.ViewMode
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.SongArtwork
import com.example.ui.components.SongListRow
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalUserSettings
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel

/**
 * Pantalla principal de la biblioteca musical por carpetas.
 * Incluye pestañas personalizables (Canciones, Álbumes, Artistas, Sencillos, Carpetas, Playlists, Favoritos),
 * búsqueda, ordenamiento, vista Lista/Cuadrícula y paginación Paging 3 para +10,000 canciones.
 */
@Composable
fun LibraryScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = LocalUserSettings.current

    val searchQuery by libraryViewModel.searchQuery.collectAsStateWithLifecycle()
    val sortField by libraryViewModel.sortField.collectAsStateWithLifecycle()
    val sortOrder by libraryViewModel.sortOrder.collectAsStateWithLifecycle()
    val scanState by libraryViewModel.scanState.collectAsStateWithLifecycle()
    val songCount by libraryViewModel.songCount.collectAsStateWithLifecycle()
    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()

    val pagedSongs = libraryViewModel.pagedSongs.collectAsLazyPagingItems()
    val albums by libraryViewModel.albums.collectAsStateWithLifecycle()
    val artists by libraryViewModel.artists.collectAsStateWithLifecycle()
    val singles by libraryViewModel.singles.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favorites.collectAsStateWithLifecycle()
    val folders by libraryViewModel.folders.collectAsStateWithLifecycle()
    val folderPaths by libraryViewModel.folderPaths.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()

    val tabs = settings.visibleTabs
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val safeTabIndex = selectedTabIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    val activeTab = tabs.getOrElse(safeTabIndex) { LibraryTab.SONGS }

    // Sub-navegación interna dentro de Álbumes, Artistas, Carpetas o Playlists
    var selectedAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedArtist by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFolderPath by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }

    // Diálogos
    var songForPlaylistDialog by remember { mutableStateOf<Song?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }

    // Selector SAF de carpetas persistentes
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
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
                    text = "Zephyr",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$songCount pistas locales • Hi-Res Offline",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

            FilledTonalIconButton(
                onClick = { folderPickerLauncher.launch(null) },
                modifier = Modifier.testTag("add_folder_button")
            ) {
                Icon(Icons.Filled.CreateNewFolder, contentDescription = "Añadir carpeta de música")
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

        // Estado vacío si aún no hay carpetas ni pistas
        if (songCount == 0 && folders.isEmpty() && !scanState.isScanning) {
            EmptyLibraryState(
                onAddFolder = { folderPickerLauncher.launch(null) }
            )
        } else {
            // Contenido de la pestaña activa
            when (activeTab) {
                LibraryTab.SONGS -> SongsTabContent(
                    pagedSongs = pagedSongs,
                    currentSongId = playbackState.currentSong?.id,
                    viewMode = settings.viewMode,
                    gridColumns = settings.gridColumns,
                    onShuffleAll = { libraryViewModel.shuffleAll() },
                    onRescan = { libraryViewModel.rescanAll() },
                    onPlayPagedSong = { clickedSong ->
                        libraryViewModel.playSongSoloOrWithLibrary(clickedSong)
                    },
                    onToggleSingle = { libraryViewModel.toggleSingle(it) },
                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                    onPlayNext = { libraryViewModel.playNext(it) },
                    onAddToQueue = { libraryViewModel.addToQueue(it) },
                    onAddToPlaylist = { songForPlaylistDialog = it }
                )

                LibraryTab.ALBUMS -> {
                    val albumName = selectedAlbum
                    if (albumName != null) {
                        val albumSongs by libraryViewModel.observeAlbumSongs(albumName)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        DetailSongsView(
                            title = albumName,
                            subtitle = "${albumSongs.size} pistas (sin sencillos)",
                            songs = albumSongs,
                            currentSongId = playbackState.currentSong?.id,
                            onBack = { selectedAlbum = null },
                            onPlayAll = { libraryViewModel.playSongFromList(albumSongs, 0) },
                            onPlayIndex = { idx -> libraryViewModel.playSongFromList(albumSongs, idx) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it }
                        )
                    } else {
                        AlbumsGridOrList(
                            albums = albums,
                            gridColumns = settings.gridColumns,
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
                            onBack = { selectedArtist = null },
                            onPlayAll = { libraryViewModel.playSongFromList(artistSongs, 0) },
                            onPlayIndex = { idx -> libraryViewModel.playSongFromList(artistSongs, idx) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it }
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
                    onPlayIndex = { idx -> libraryViewModel.playSongFromList(singles, idx) },
                    onToggleSingle = { libraryViewModel.toggleSingle(it) },
                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                    onPlayNext = { libraryViewModel.playNext(it) },
                    onAddToQueue = { libraryViewModel.addToQueue(it) },
                    onAddToPlaylist = { songForPlaylistDialog = it }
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
                            onBack = { selectedFolderPath = null },
                            onPlayAll = { libraryViewModel.playSongFromList(folderSongs, 0) },
                            onPlayIndex = { idx -> libraryViewModel.playSongFromList(folderSongs, idx) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it }
                        )
                    } else {
                        FoldersTabContent(
                            safFolders = folders,
                            folderPaths = folderPaths,
                            onAddFolder = { folderPickerLauncher.launch(null) },
                            onRescan = { libraryViewModel.rescanAll() },
                            onRemoveFolder = { libraryViewModel.removeFolder(it) },
                            onOpenFolderPath = { selectedFolderPath = it }
                        )
                    }
                }

                LibraryTab.PLAYLISTS -> {
                    val playlist = selectedPlaylist
                    if (playlist != null) {
                        val plSongs by libraryViewModel.observePlaylistSongs(playlist.id)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        DetailSongsView(
                            title = playlist.name,
                            subtitle = "${plSongs.size} canciones",
                            songs = plSongs,
                            currentSongId = playbackState.currentSong?.id,
                            onBack = { selectedPlaylist = null },
                            onPlayAll = { libraryViewModel.playSongFromList(plSongs, 0) },
                            onPlayIndex = { idx -> libraryViewModel.playSongFromList(plSongs, idx) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it }
                        )
                    } else {
                        PlaylistsTabContent(
                            playlists = playlists,
                            onCreatePlaylist = { showCreatePlaylistDialog = true },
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
                    onPlayIndex = { idx -> libraryViewModel.playSongFromList(favorites, idx) },
                    onToggleSingle = { libraryViewModel.toggleSingle(it) },
                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                    onPlayNext = { libraryViewModel.playNext(it) },
                    onAddToQueue = { libraryViewModel.addToQueue(it) },
                    onAddToPlaylist = { songForPlaylistDialog = it }
                )
            }
        }
    }

    // Diálogo crear nueva playlist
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
    currentSongId: Long?,
    viewMode: ViewMode,
    gridColumns: Int,
    onShuffleAll: () -> Unit,
    onRescan: () -> Unit,
    onPlayPagedSong: (Song) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit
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
                items(
                    count = pagedSongs.itemCount,
                    key = pagedSongs.itemKey { it.id }
                ) { index ->
                    val song = pagedSongs[index] ?: return@items
                    SongListRow(
                        song = song,
                        isPlayingNow = song.id == currentSongId,
                        onClick = { onPlayPagedSong(song) },
                        onToggleSingle = { onToggleSingle(song) },
                        onToggleFavorite = { onToggleFavorite(song) },
                        onPlayNext = { onPlayNext(song) },
                        onAddToQueue = { onAddToQueue(song) },
                        onAddToPlaylist = { onAddToPlaylist(song) }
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
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp).let {
            PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 120.dp)
        },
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
    onPlayIndex: (Int) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit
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
                onClick = { onPlayIndex(index) },
                onToggleSingle = { onToggleSingle(song) },
                onToggleFavorite = { onToggleFavorite(song) },
                onPlayNext = { onPlayNext(song) },
                onAddToQueue = { onAddToQueue(song) },
                onAddToPlaylist = { onAddToPlaylist(song) }
            )
        }
    }
}

@Composable
private fun FoldersTabContent(
    safFolders: List<com.example.model.MusicFolder>,
    folderPaths: List<String>,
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
                Button(onClick = onAddFolder, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.CreateNewFolder, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Añadir carpeta")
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
                    text = "Carpetas raíz autorizadas (SAF)",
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
                        IconButton(onClick = { onRemoveFolder(folder.treeUri) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Quitar carpeta")
                        }
                    }
                }
            }
        }

        if (folderPaths.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Subcarpetas detectadas",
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
    playlists: List<PlaylistSummary>,
    onCreatePlaylist: () -> Unit,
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
            Button(onClick = onCreatePlaylist, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Crear nueva playlist")
            }
        }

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
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit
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
                    onClick = { onPlayIndex(idx) },
                    onToggleSingle = { onToggleSingle(song) },
                    onToggleFavorite = { onToggleFavorite(song) },
                    onPlayNext = { onPlayNext(song) },
                    onAddToQueue = { onAddToQueue(song) },
                    onAddToPlaylist = { onAddToPlaylist(song) }
                )
            }
        }
    }
}
