@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)

package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.AlbumSummary
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.ArtistSummary
import com.example.model.CollectionCommunitySort
import com.example.model.CrossDetailRef
import com.example.ui.orbs.OrbMotion
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.model.CommunityRatingFilter
import com.example.model.GenreSummary
import com.example.model.LibraryTab
import com.example.model.LibraryToolbarAction
import com.example.model.OnlineMatchCandidate
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingLookup
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import com.example.model.OnlineRatingSettings
import com.example.model.OnlineRatingTargetType
import com.example.model.PlaylistSummary
import com.example.model.RatingFilter
import com.example.model.RatingKeyHelper
import com.example.model.RatingLookup
import com.example.model.SmartPlaylist
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.UiMemoryMode
import com.example.model.ViewMode
import com.example.ui.components.AlphabetFastScroller
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.BatchDeleteResultDialog
import com.example.ui.components.BatchMetadataEditorSheet
import com.example.ui.components.DeleteAudioFilesConfirmationDialog
import com.example.ui.components.LibraryToolsSheet
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.ManualOnlineMatchDialog
import com.example.ui.components.OnlineCommunityBadge
import com.example.ui.components.PlaylistCardThumbnail
import com.example.ui.components.ProceduralEmptyLibraryArtwork
import com.example.ui.components.SingleMetadataEditorSheet
import com.example.ui.components.SmartPlaylistBuilderDialog
import com.example.ui.components.SongArtwork
import com.example.ui.components.SongListRow
import com.example.ui.components.SongRatingBadge
import com.example.ui.components.SongRatingPickerDialog
import com.example.ui.components.SongRatingPickerForSongDialog
import com.example.ui.components.SongTechnicalInfoDialog
import com.example.ui.components.StatsAndHistorySheet
import com.example.ui.components.rememberRestorableLazyGridState
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalUserSettings
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private sealed interface CrossDetailTarget {
    data class Album(val summary: AlbumSummary) : CrossDetailTarget
    data class Artist(val artistName: String) : CrossDetailTarget
    data class Genre(val genreName: String) : CrossDetailTarget
}

private fun encodeCrossRef(ref: CrossDetailRef): String = "${ref.type}\t${ref.id}"

private fun decodeCrossRef(token: String): CrossDetailRef? {
    val idx = token.indexOf('\t')
    if (idx <= 0 || idx >= token.lastIndex) return null
    val type = token.substring(0, idx)
    val id = token.substring(idx + 1)
    return if (id.isNotBlank()) CrossDetailRef(type, id) else null
}

/**
 * Pantalla principal de la biblioteca musical estilo Poweramp:
 * encabezado compacto con menú lateral, pestañas deslizables (HorizontalPager),
 * scroll alfabético rápido A-Z, transición compartida de álbum a detalle y herramientas offline.
 */
@Composable
fun LibraryScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenEqualizer: () -> Unit = {},
    onOpenAssistant: (() -> Unit)? = null,
    onActiveTabChanged: (LibraryTab) -> Unit = {},
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    requestedTab: LibraryTab? = null,
    requestedTabTrigger: Int = 0,
    onRequestedTabConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val settings = LocalUserSettings.current
    val animLevel = LocalAnimationLevel.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    val caps = LocalCapabilities.current
    val canManageFolders = caps.isEnabled(CapabilityIds.FOLDER_MANAGEMENT)
    val canEditMeta = caps.isEnabled(CapabilityIds.METADATA_EDITOR)
    val canSinglesSmart = caps.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canRatings = caps.isEnabled(CapabilityIds.RATINGS_CORE)
    val canRatingsAdvanced = caps.isEnabled(CapabilityIds.RATINGS_ADVANCED)
    val canRatingsOnline = caps.isEnabled(CapabilityIds.RATINGS_ONLINE)

    val searchQuery by libraryViewModel.searchQuery.collectAsStateWithLifecycle()
    val sortField by libraryViewModel.sortField.collectAsStateWithLifecycle()
    val sortOrder by libraryViewModel.sortOrder.collectAsStateWithLifecycle()
    val ratingFilter by libraryViewModel.ratingFilter.collectAsStateWithLifecycle()
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()
    val onlineRatingSettings by libraryViewModel.onlineRatingSettings.collectAsStateWithLifecycle()
    val onlineLoadingKeys by libraryViewModel.onlineLoadingKeys.collectAsStateWithLifecycle()
    val communityRatingFilter by libraryViewModel.communityRatingFilter.collectAsStateWithLifecycle()
    val albumCollectionSort by libraryViewModel.albumCollectionSort.collectAsStateWithLifecycle()
    val artistCollectionSort by libraryViewModel.artistCollectionSort.collectAsStateWithLifecycle()
    val scanState by libraryViewModel.scanState.collectAsStateWithLifecycle()
    val songCount by libraryViewModel.songCount.collectAsStateWithLifecycle()
    val playbackState by playerViewModel.playbackMetaState.collectAsStateWithLifecycle()

    val pagedSongs = libraryViewModel.pagedSongs.collectAsLazyPagingItems()
    val allSongsSnapshot by libraryViewModel.allSongsForQueue.collectAsStateWithLifecycle()
    val albums by libraryViewModel.albums.collectAsStateWithLifecycle()
    val artists by libraryViewModel.artists.collectAsStateWithLifecycle()
    val genres by libraryViewModel.genres.collectAsStateWithLifecycle()
    val singles by libraryViewModel.singles.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favorites.collectAsStateWithLifecycle()
    val folders by libraryViewModel.folders.collectAsStateWithLifecycle()
    val folderPaths by libraryViewModel.folderPaths.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()
    val recentlyPlayed by libraryViewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val smartPlaylists by libraryViewModel.smartPlaylists.collectAsStateWithLifecycle()
    val smartCounts by libraryViewModel.smartPlaylistCounts.collectAsStateWithLifecycle()
    val selectedSongIds by libraryViewModel.selectedSongIds.collectAsStateWithLifecycle()
    val batchDeleteResult by libraryViewModel.batchDeleteResult.collectAsStateWithLifecycle()

    val selectionMode = selectedSongIds.isNotEmpty()
    val effectiveViewMode = if (canFullCustom) settings.viewMode else ViewMode.LIST
    val effectiveGridColumns = if (canFullCustom) settings.gridColumns else 2

    val tabs = remember(caps, settings.visibleTabs) {
        CapabilityManager.allowedLibraryTabs(caps, settings.visibleTabs)
    }
    val memoryStore = LocalUiMemoryStore.current
    val memoryEnabled = memoryStore != null && memoryStore.mode != UiMemoryMode.OFF
    val memoryRevision by (memoryStore?.revision ?: remember { MutableStateFlow(0L) }).collectAsStateWithLifecycle()

    val initialTabKey = remember(memoryStore, memoryEnabled) {
        if (memoryEnabled) memoryStore?.getLibraryMemory()?.activeTabKey else null
    }
    val initialPageIndex = remember(tabs, initialTabKey) {
        val idx = if (initialTabKey != null) tabs.indexOfFirst { it.key == initialTabKey } else -1
        if (idx >= 0) idx else 0
    }
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = initialPageIndex) { tabs.size.coerceAtLeast(1) }
    val safeTabIndex = pagerState.currentPage.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    val activeTab = tabs.getOrElse(safeTabIndex) { LibraryTab.SONGS }

    var userInteractedLibrary by rememberSaveable { mutableStateOf(false) }
    var appliedHydratedLibrary by rememberSaveable { mutableStateOf(false) }
    var scrollToTopTabAndSeq by remember { mutableStateOf<Pair<String, Int>?>(null) }

    LaunchedEffect(activeTab) {
        onActiveTabChanged(activeTab)
        if (memoryEnabled) {
            memoryStore?.updateLibraryMemory { it.copy(activeTabKey = activeTab.key) }
        }
    }

    // Sub-navegación interna dentro de Álbumes, Artistas, Carpetas o Playlists + pila cruzada (Artista/Género/Álbum)
    var selectedAlbumName by rememberSaveable {
        mutableStateOf(if (memoryEnabled) memoryStore?.getLibraryMemory()?.selectedAlbumName else null)
    }
    var selectedArtist by rememberSaveable {
        mutableStateOf(if (memoryEnabled) memoryStore?.getLibraryMemory()?.selectedArtistName else null)
    }
    var selectedFolderPath by rememberSaveable {
        mutableStateOf(if (memoryEnabled) memoryStore?.getLibraryMemory()?.selectedFolderPath else null)
    }
    var selectedPlaylistId by rememberSaveable {
        mutableStateOf(if (memoryEnabled) memoryStore?.getLibraryMemory()?.selectedPlaylistId else null)
    }
    var selectedSmartPlaylistId by rememberSaveable {
        mutableStateOf(if (memoryEnabled) memoryStore?.getLibraryMemory()?.selectedSmartPlaylistId else null)
    }
    var crossDetailTokens by rememberSaveable {
        mutableStateOf(
            if (memoryEnabled) {
                memoryStore?.getLibraryMemory()?.crossDetailStack?.map(::encodeCrossRef).orEmpty()
            } else {
                emptyList()
            }
        )
    }
    var showSearchBar by rememberSaveable {
        mutableStateOf(if (memoryEnabled) memoryStore?.getLibraryMemory()?.showSearchBar == true else false)
    }

    LaunchedEffect(memoryRevision, tabs, requestedTab) {
        if (!memoryEnabled || memoryStore == null || memoryRevision <= 0L) return@LaunchedEffect
        if (userInteractedLibrary || appliedHydratedLibrary || requestedTab != null) return@LaunchedEffect
        val libMem = memoryStore.getLibraryMemory()
        val idx = tabs.indexOfFirst { it.key == libMem.activeTabKey }
        if (idx >= 0 && idx != pagerState.currentPage) {
            pagerState.scrollToPage(idx)
        }
        selectedAlbumName = libMem.selectedAlbumName
        selectedArtist = libMem.selectedArtistName
        selectedFolderPath = libMem.selectedFolderPath
        selectedPlaylistId = libMem.selectedPlaylistId
        selectedSmartPlaylistId = libMem.selectedSmartPlaylistId
        crossDetailTokens = libMem.crossDetailStack.map(::encodeCrossRef)
        showSearchBar = libMem.showSearchBar
        appliedHydratedLibrary = true
    }

    LaunchedEffect(
        memoryEnabled,
        selectedAlbumName,
        selectedArtist,
        selectedFolderPath,
        selectedPlaylistId,
        selectedSmartPlaylistId,
        crossDetailTokens,
        showSearchBar
    ) {
        if (!memoryEnabled || memoryStore == null) return@LaunchedEffect
        val crossRefs = crossDetailTokens.mapNotNull(::decodeCrossRef)
        memoryStore.updateLibraryMemory {
            it.copy(
                selectedAlbumName = selectedAlbumName,
                selectedArtistName = selectedArtist,
                selectedFolderPath = selectedFolderPath,
                selectedPlaylistId = selectedPlaylistId,
                selectedSmartPlaylistId = selectedSmartPlaylistId,
                crossDetailStack = crossRefs,
                showSearchBar = showSearchBar
            )
        }
    }

    val selectedAlbum = remember(selectedAlbumName, albums) {
        val name = selectedAlbumName ?: return@remember null
        albums.find { it.albumName == name } ?: if (albums.isEmpty()) {
            AlbumSummary(
                albumName = name,
                albumArtist = "",
                year = 0,
                trackCount = 0,
                representativeUri = "",
                totalDurationMs = 0L
            )
        } else null
    }
    val selectedPlaylist = remember(selectedPlaylistId, playlists) {
        val id = selectedPlaylistId ?: return@remember null
        playlists.find { it.id == id }
    }
    val selectedSmartPlaylist = remember(selectedSmartPlaylistId, smartPlaylists) {
        val id = selectedSmartPlaylistId ?: return@remember null
        smartPlaylists.find { it.id == id }
    }
    val crossDetailStack = remember(crossDetailTokens, albums) {
        crossDetailTokens.mapNotNull { token ->
            val ref = decodeCrossRef(token) ?: return@mapNotNull null
            when (ref.type) {
                "album" -> {
                    val summary = albums.find { it.albumName == ref.id } ?: AlbumSummary(
                        albumName = ref.id,
                        albumArtist = "",
                        year = 0,
                        trackCount = 0,
                        representativeUri = "",
                        totalDurationMs = 0L
                    )
                    CrossDetailTarget.Album(summary)
                }
                "artist" -> CrossDetailTarget.Artist(ref.id)
                "genre" -> CrossDetailTarget.Genre(ref.id)
                else -> null
            }
        }
    }

    // Limpia detalles abiertos si la entidad ya no existe tras borrar o reescanear.
    LaunchedEffect(albums, artists, folderPaths, playlists, smartPlaylists, scanState.isScanning) {
        if (scanState.isScanning) return@LaunchedEffect
        delay(450L)
        if (selectedAlbumName != null && albums.none { it.albumName == selectedAlbumName }) {
            selectedAlbumName = null
        }
        if (selectedArtist != null && artists.none { it.artistName == selectedArtist }) {
            selectedArtist = null
        }
        if (selectedFolderPath != null && folderPaths.none { it == selectedFolderPath }) {
            selectedFolderPath = null
        }
        if (selectedPlaylistId != null && playlists.none { it.id == selectedPlaylistId }) {
            selectedPlaylistId = null
        }
        if (selectedSmartPlaylistId != null && smartPlaylists.none { it.id == selectedSmartPlaylistId }) {
            selectedSmartPlaylistId = null
        }
    }

    val isTabDetailOpen = when (activeTab) {
        LibraryTab.ALBUMS -> selectedAlbum != null
        LibraryTab.ARTISTS -> selectedArtist != null
        LibraryTab.FOLDERS -> selectedFolderPath != null
        LibraryTab.PLAYLISTS -> selectedPlaylist != null || selectedSmartPlaylist != null
        else -> false
    }
    val isDetailOpen = isTabDetailOpen || crossDetailStack.isNotEmpty()

    LaunchedEffect(requestedTabTrigger, requestedTab, tabs) {
        if (requestedTabTrigger > 0 && requestedTab != null) {
            val targetIdx = tabs.indexOf(requestedTab)
            if (targetIdx >= 0) {
                userInteractedLibrary = true
                selectedAlbumName = null
                selectedArtist = null
                selectedFolderPath = null
                selectedPlaylistId = null
                selectedSmartPlaylistId = null
                crossDetailTokens = emptyList()
                pagerState.scrollToPage(targetIdx)
            }
            onRequestedTabConsumed()
        }
    }

    // Diálogos y hojas
    var songForPlaylistDialog by remember { mutableStateOf<Song?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var sortExpandedInMenu by remember { mutableStateOf(false) }
    var showPinnedSortMenu by remember { mutableStateOf(false) }
    var showStatsSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var songForMetadataEditor by remember { mutableStateOf<Song?>(null) }
    var showBatchMetadataSheet by remember { mutableStateOf(false) }
    var songToRate by remember { mutableStateOf<Song?>(null) }
    var showBatchRatingDialog by remember { mutableStateOf(false) }
    var smartBuilderTarget by remember { mutableStateOf<SmartPlaylist?>(null) }
    var showSmartBuilder by remember { mutableStateOf(false) }
    var pendingDeleteRequest by remember { mutableStateOf<Pair<List<Song>, String?>?>(null) }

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

    val libraryHazeState = rememberHazeState()
    val headerGlassPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val headerGlassActive = headerGlassPolicy.isGlassVisualEnabled && !isDetailOpen
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Column(modifier = modifier.fillMaxSize()) {
        // Cabecera compacta estilo Poweramp (oculta cuando hay una pantalla de detalle Metrolist abierta)
        AnimatedVisibility(
            visible = !isDetailOpen,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .zephyrGlassSurface(
                        hazeState = libraryHazeState,
                        surfaceType = ZephyrGlassSurfaceType.BAR,
                        isActive = headerGlassActive,
                        tintColor = MaterialTheme.colorScheme.surfaceContainer,
                        fallbackColor = MaterialTheme.colorScheme.surface,
                        borderWidth = 0.dp
                    )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    if (onOpenDrawer != null) {
                        IconButton(
                            onClick = onOpenDrawer,
                            modifier = Modifier.testTag("open_drawer_button")
                        ) {
                            AppVectorIcon(AppIcon.MENU, contentDescription = "Menú lateral")
                        }
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        val nextSeq = (scrollToTopTabAndSeq?.second ?: 0) + 1
                        scrollToTopTabAndSeq = activeTab.key to nextSeq
                    }
                    .testTag("library_header_title")
            ) {
                val showIdleBreathing = !playbackState.isPlaying &&
                    !scanState.isScanning &&
                    searchQuery.isBlank() &&
                    !isDetailOpen &&
                    !selectionMode &&
                    activeTab != LibraryTab.NOW_PLAYING
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "MuZicBit",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (showIdleBreathing) {
                        ThinkingOrb(
                            state = OrbState.BREATHING,
                            size = 16.dp,
                            active = true,
                            modifier = Modifier.testTag("library_idle_breathing_orb")
                        )
                    }
                }
                Text(
                    text = if (canTechInfo) "$songCount pistas • Hi-Res" else "$songCount pistas locales",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val isActionAllowed: (LibraryToolbarAction) -> Boolean = { action ->
                when (action) {
                    LibraryToolbarAction.SEARCH -> true
                    LibraryToolbarAction.VIEW_MODE -> canFullCustom
                    LibraryToolbarAction.SORT -> true
                    LibraryToolbarAction.STATS -> true
                    LibraryToolbarAction.TOOLS -> canEditMeta
                    LibraryToolbarAction.ADD_FOLDER -> canManageFolders || folders.isEmpty()
                }
            }
            val allowedSortFields = SortField.entries.filter { field ->
                when (field) {
                    SortField.RATING -> canRatingsAdvanced
                    SortField.COMMUNITY_RATING -> canRatingsOnline
                    else -> true
                }
            }
            val pinnedActions = settings.pinnedLibraryToolbarActions
                .filter(isActionAllowed)
                .take(LibraryToolbarAction.MAX_PINNED)

            pinnedActions.forEach { action ->
                when (action) {
                    LibraryToolbarAction.SEARCH -> {
                        IconButton(
                            onClick = { showSearchBar = !showSearchBar },
                            modifier = Modifier.testTag("toggle_search_button")
                        ) {
                            AppVectorIcon(
                                icon = if (showSearchBar) AppIcon.CLOSE else AppIcon.SEARCH,
                                contentDescription = "Buscar"
                            )
                        }
                    }
                    LibraryToolbarAction.VIEW_MODE -> {
                        IconButton(
                            onClick = {
                                val nextMode = if (settings.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
                                settingsViewModel.setViewMode(nextMode)
                            },
                            modifier = Modifier.testTag("toggle_view_mode_button")
                        ) {
                            AppVectorIcon(
                                icon = if (settings.viewMode == ViewMode.LIST) AppIcon.GRID_VIEW else AppIcon.VIEW_LIST,
                                contentDescription = "Cambiar vista lista/cuadrícula"
                            )
                        }
                    }
                    LibraryToolbarAction.SORT -> {
                        Box {
                            IconButton(
                                onClick = { showPinnedSortMenu = true },
                                modifier = Modifier.testTag("sort_menu_button")
                            ) {
                                AppVectorIcon(AppIcon.SORT, contentDescription = "Ordenar")
                            }
                            DropdownMenu(
                                expanded = showPinnedSortMenu,
                                onDismissRequest = { showPinnedSortMenu = false },
                                shape = MaterialTheme.shapes.large
                            ) {
                                allowedSortFields.forEach { field ->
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
                                            showPinnedSortMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                    LibraryToolbarAction.STATS -> {
                        IconButton(
                            onClick = { showStatsSheet = true },
                            modifier = Modifier.testTag("open_stats_button")
                        ) {
                            AppVectorIcon(AppIcon.QUERY_STATS, contentDescription = "Historial y estadísticas")
                        }
                    }
                    LibraryToolbarAction.TOOLS -> {
                        IconButton(
                            onClick = { showToolsSheet = true },
                            modifier = Modifier.testTag("open_tools_button")
                        ) {
                            AppVectorIcon(AppIcon.BUILD, contentDescription = "Herramientas offline")
                        }
                    }
                    LibraryToolbarAction.ADD_FOLDER -> {
                        FilledTonalIconButton(
                            onClick = { folderPickerLauncher.launch(null) },
                            modifier = Modifier.testTag("add_folder_button")
                        ) {
                            AppVectorIcon(AppIcon.CREATE_NEW_FOLDER, contentDescription = "Añadir carpeta de música")
                        }
                    }
                }
            }

            val showLibraryAssistantButton = onOpenAssistant != null &&
                caps.mode == ExperienceMode.EXPERIMENTAL &&
                caps.isEnabled(CapabilityIds.AI_ASSISTANT)
            if (showLibraryAssistantButton) {
                IconButton(
                    onClick = { onOpenAssistant.invoke() },
                    modifier = Modifier.testTag("library_assistant_button")
                ) {
                    ThinkingOrb(
                        state = OrbState.BREATHING,
                        size = 20.dp,
                        active = false,
                        motion = OrbMotion.OFF
                    )
                }
            }

            Box {
                IconButton(
                    onClick = {
                        sortExpandedInMenu = false
                        showOverflowMenu = true
                    },
                    modifier = Modifier.testTag("library_overflow_menu_button")
                ) {
                    AppVectorIcon(AppIcon.MORE_HORIZ, contentDescription = "Más opciones de biblioteca")
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = {
                        showOverflowMenu = false
                        sortExpandedInMenu = false
                    },
                    shape = MaterialTheme.shapes.large
                ) {
                    DropdownMenuItem(
                        leadingIcon = {
                            AppVectorIcon(
                                icon = if (showSearchBar) AppIcon.CLOSE else AppIcon.SEARCH,
                                contentDescription = null
                            )
                        },
                        text = {
                            Text(if (showSearchBar) "Cerrar búsqueda" else "Buscar")
                        },
                        onClick = {
                            showSearchBar = !showSearchBar
                            showOverflowMenu = false
                            sortExpandedInMenu = false
                        },
                        modifier = if (LibraryToolbarAction.SEARCH !in pinnedActions) {
                            Modifier.testTag("toggle_search_button")
                        } else {
                            Modifier
                        }
                    )

                    if (canFullCustom) {
                        val currentViewLabel = if (settings.viewMode == ViewMode.LIST) "Lista" else "Cuadrícula"
                        DropdownMenuItem(
                            leadingIcon = {
                                AppVectorIcon(
                                    icon = if (settings.viewMode == ViewMode.LIST) AppIcon.GRID_VIEW else AppIcon.VIEW_LIST,
                                    contentDescription = null
                                )
                            },
                            text = { Text("Cambiar vista ($currentViewLabel)") },
                            onClick = {
                                val nextMode = if (settings.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
                                settingsViewModel.setViewMode(nextMode)
                                showOverflowMenu = false
                                sortExpandedInMenu = false
                            },
                            modifier = if (LibraryToolbarAction.VIEW_MODE !in pinnedActions) {
                                Modifier.testTag("toggle_view_mode_button")
                            } else {
                                Modifier
                            }
                        )
                    }

                    DropdownMenuItem(
                        leadingIcon = { AppVectorIcon(AppIcon.SORT, contentDescription = null) },
                        trailingIcon = {
                            AppVectorIcon(
                                icon = if (sortExpandedInMenu) AppIcon.EXPAND_LESS else AppIcon.CHEVRON_RIGHT,
                                contentDescription = null,
                                size = 18.dp
                            )
                        },
                        text = {
                            Text("Ordenar (${sortField.label} ${if (sortOrder == SortOrder.ASC) "↑" else "↓"})")
                        },
                        onClick = { sortExpandedInMenu = !sortExpandedInMenu },
                        modifier = if (LibraryToolbarAction.SORT !in pinnedActions) {
                            Modifier.testTag("sort_menu_button")
                        } else {
                            Modifier
                        }
                    )

                    if (sortExpandedInMenu) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                        allowedSortFields.forEach { field ->
                            val selected = field == sortField
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (selected) {
                                            "✓ ${field.label} (${if (sortOrder == SortOrder.ASC) "↑" else "↓"})"
                                        } else {
                                            "   ${field.label}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    if (selected) libraryViewModel.toggleSortOrder()
                                    else libraryViewModel.setSort(field)
                                    sortExpandedInMenu = false
                                    showOverflowMenu = false
                                },
                                modifier = Modifier.testTag("sort_field_${field.name.lowercase()}")
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    }

                    DropdownMenuItem(
                        leadingIcon = { AppVectorIcon(AppIcon.QUERY_STATS, contentDescription = null) },
                        text = { Text("Historial y estadísticas") },
                        onClick = {
                            showStatsSheet = true
                            showOverflowMenu = false
                            sortExpandedInMenu = false
                        },
                        modifier = if (LibraryToolbarAction.STATS !in pinnedActions) {
                            Modifier.testTag("open_stats_button")
                        } else {
                            Modifier
                        }
                    )

                    if (canEditMeta) {
                        DropdownMenuItem(
                            leadingIcon = { AppVectorIcon(AppIcon.BUILD, contentDescription = null) },
                            text = { Text("Herramientas offline") },
                            onClick = {
                                showToolsSheet = true
                                showOverflowMenu = false
                                sortExpandedInMenu = false
                            },
                            modifier = if (LibraryToolbarAction.TOOLS !in pinnedActions) {
                                Modifier.testTag("open_tools_button")
                            } else {
                                Modifier
                            }
                        )
                    }

                    if (canManageFolders || folders.isEmpty()) {
                        DropdownMenuItem(
                            leadingIcon = { AppVectorIcon(AppIcon.CREATE_NEW_FOLDER, contentDescription = null) },
                            text = { Text("Añadir carpeta de música") },
                            onClick = {
                                showOverflowMenu = false
                                sortExpandedInMenu = false
                                folderPickerLauncher.launch(null)
                            },
                            modifier = if (LibraryToolbarAction.ADD_FOLDER !in pinnedActions) {
                                Modifier.testTag("add_folder_button")
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }
        }
        }
        }

        // Barra contextual de selección múltiple (ocultar, eliminar o editar lote)
        AnimatedVisibility(visible = selectionMode) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${selectedSongIds.size} seleccionada(s)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { libraryViewModel.clearSelection() },
                            modifier = Modifier.testTag("batch_clear_selection_button")
                        ) {
                            AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cancelar selección")
                        }
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (canRatings) {
                            item {
                                FilledTonalButton(
                                    onClick = { showBatchRatingDialog = true },
                                    modifier = Modifier.testTag("batch_rate_button")
                                ) {
                                    AppVectorIcon(AppIcon.STAR, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Calificar", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        item {
                            FilledTonalButton(
                                onClick = { libraryViewModel.hideSelectedSongs() },
                                modifier = Modifier.testTag("batch_hide_button")
                            ) {
                                AppVectorIcon(AppIcon.VISIBILITY_OFF, null, size = 16.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ocultar", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = {
                                    val idsSnapshot = selectedSongIds
                                    coroutineScope.launch {
                                        val resolved = libraryViewModel.resolveSongsByIds(idsSnapshot)
                                        if (resolved.isNotEmpty()) {
                                            pendingDeleteRequest = resolved to null
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("batch_delete_button")
                            ) {
                                AppVectorIcon(
                                    AppIcon.DELETE,
                                    null,
                                    tint = MaterialTheme.colorScheme.error,
                                    size = 16.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Eliminar",
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (canEditMeta) {
                            item {
                                FilledTonalButton(
                                    onClick = { showBatchMetadataSheet = true },
                                    modifier = Modifier.testTag("batch_edit_button")
                                ) {
                                    AppVectorIcon(AppIcon.EDIT, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Editar", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Barra de búsqueda expandible (en modo biblioteca)
        AnimatedVisibility(visible = !isDetailOpen && showSearchBar) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { libraryViewModel.setSearchQuery(it) },
                placeholder = { Text("Buscar canción, artista o álbum...") },
                leadingIcon = {
                    if (searchQuery.isNotBlank()) {
                        ThinkingOrb(
                            state = OrbState.SEARCHING,
                            size = 20.dp,
                            active = true,
                            modifier = Modifier.testTag("library_search_orb")
                        )
                    } else {
                        AppVectorIcon(AppIcon.SEARCH, null)
                    }
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { libraryViewModel.setSearchQuery("") }) {
                            AppVectorIcon(AppIcon.CLOSE, contentDescription = "Limpiar búsqueda")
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThinkingOrb(
                        state = OrbState.SHAPING,
                        size = 22.dp,
                        active = true,
                        modifier = Modifier.testTag("library_scan_orb")
                    )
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

        // Pestañas dinámicas deslizables (se ocultan al entrar en un detalle para no duplicar barras)
        AnimatedVisibility(
            visible = !isDetailOpen,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            ScrollableTabRow(
                selectedTabIndex = safeTabIndex,
                containerColor = if (headerGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface,
                edgePadding = 12.dp,
                divider = {},
                modifier = Modifier.zephyrGlassSurface(
                    hazeState = libraryHazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = headerGlassActive,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.surface,
                    borderWidth = 0.5.dp,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.78f
                    )
                )
            ) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = index == safeTabIndex,
                        onClick = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            userInteractedLibrary = true
                            val alreadySelected = index == safeTabIndex && !isDetailOpen
                            selectedAlbumName = null
                            selectedArtist = null
                            selectedFolderPath = null
                            selectedPlaylistId = null
                            selectedSmartPlaylistId = null
                            crossDetailTokens = emptyList()
                            if (alreadySelected) {
                                val nextSeq = (scrollToTopTabAndSeq?.second ?: 0) + 1
                                scrollToTopTabAndSeq = tab.key to nextSeq
                            } else {
                                coroutineScope.launch {
                                    if (animLevel == AnimationLevel.OFF) {
                                        pagerState.scrollToPage(index)
                                    } else {
                                        pagerState.animateScrollToPage(index)
                                    }
                                }
                            }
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
        }

        // Estado vacío si aún no hay carpetas ni pistas (excepto pestaña Reproduciendo ahora)
        if (songCount == 0 && folders.isEmpty() && !scanState.isScanning && activeTab != LibraryTab.NOW_PLAYING) {
            EmptyLibraryState(
                onAddFolder = { folderPickerLauncher.launch(null) }
            )
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .hazeSource(state = libraryHazeState, zIndex = 0f)
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 0,
                    userScrollEnabled = !isDetailOpen,
                    key = { page -> tabs.getOrNull(page)?.key ?: page.toString() },
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val pageTab = tabs.getOrElse(page) { LibraryTab.SONGS }
                    val tabScrollTrigger = if (scrollToTopTabAndSeq?.first == pageTab.key) {
                        scrollToTopTabAndSeq?.second ?: 0
                    } else 0
                    when (pageTab) {
                        LibraryTab.NOW_PLAYING -> NowPlayingScreen(
                            playerViewModel = playerViewModel,
                            settingsViewModel = settingsViewModel,
                            onClose = {
                                val fallbackIdx = tabs.indexOfFirst { it != LibraryTab.NOW_PLAYING }.coerceAtLeast(0)
                                coroutineScope.launch { pagerState.animateScrollToPage(fallbackIdx) }
                            },
                            onOpenEqualizer = onOpenEqualizer,
                            isEmbeddedTab = true,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = bottomOverlayPadding)
                                .testTag("embedded_now_playing_tab")
                        )

                        LibraryTab.SONGS -> SongsTabContent(
                            pagedSongs = pagedSongs,
                            allSongsSnapshot = allSongsSnapshot,
                            recentlyPlayed = if (searchQuery.isBlank()) recentlyPlayed else emptyList(),
                            genres = if (searchQuery.isBlank()) genres else emptyList(),
                            currentSongId = playbackState.currentSong?.id,
                            viewMode = effectiveViewMode,
                            gridColumns = effectiveGridColumns,
                            canTechInfo = canTechInfo && settings.showQualityBadges,
                            canRatings = canRatings,
                            canRatingsAdvanced = canRatingsAdvanced,
                            canRatingsOnline = canRatingsOnline,
                            ratingFilter = ratingFilter,
                            communityRatingFilter = communityRatingFilter,
                            ratingLookup = ratingLookup,
                            onlineRatingLookup = onlineRatingLookup,
                            onlineRatingSettings = onlineRatingSettings,
                            onlineLoadingKeys = onlineLoadingKeys,
                            selectionMode = selectionMode,
                            selectedIds = selectedSongIds,
                            scrollToTopTrigger = tabScrollTrigger,
                            onRatingFilterChange = { libraryViewModel.setRatingFilter(it) },
                            onCommunityRatingFilterChange = { libraryViewModel.setCommunityRatingFilter(it) },
                            onRateSong = { songToRate = it },
                            onRefreshSongOnlineRating = { libraryViewModel.loadOrRefreshSongOnlineRating(it, forceRefresh = true) },
                            onSearchManualSongMatch = { target, customQ ->
                                libraryViewModel.searchManualOnlineCandidates(
                                    targetType = OnlineRatingTargetType.SONG,
                                    titleOrAlbum = target.title,
                                    artist = target.artist,
                                    durationMs = target.durationMs,
                                    customQuery = customQ
                                )
                            },
                            onSelectManualSongMatch = { target, cand ->
                                libraryViewModel.applyManualOnlineMatch(
                                    cacheKey = OnlineRatingKeyHelper.songCacheKey(target),
                                    targetType = OnlineRatingTargetType.SONG,
                                    stableKey = RatingKeyHelper.computeStableKey(target),
                                    displayTitle = target.title,
                                    displayArtist = target.artist,
                                    displayAlbum = target.album,
                                    candidate = cand
                                )
                            },
                            onShuffleAll = { libraryViewModel.shuffleAll() },
                            onRescan = { libraryViewModel.rescanAll() },
                            onOpenGenre = { genre ->
                                userInteractedLibrary = true
                                crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                            },
                            onPlayRecentAt = { idx -> libraryViewModel.playSongFromList(recentlyPlayed, idx) },
                            onPlayPagedSong = { clickedSong ->
                                if (selectionMode) libraryViewModel.toggleSongSelection(clickedSong.id)
                                else libraryViewModel.playSongSoloOrWithLibrary(clickedSong)
                            },
                            onLongClickSong = { song -> libraryViewModel.toggleSongSelection(song.id) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it },
                            onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                            onHideFromApp = { song -> libraryViewModel.hideSongs(listOf(song)) },
                            onDeleteFile = { song -> pendingDeleteRequest = listOf(song) to null }
                        )

                        LibraryTab.ALBUMS -> SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                            AnimatedContent(
                                targetState = selectedAlbum,
                                transitionSpec = {
                                    if (animLevel == AnimationLevel.OFF) {
                                        fadeIn(snap()) togetherWith fadeOut(snap())
                                    } else {
                                        fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                                    }
                                },
                                label = "albums_detail_transition"
                            ) { albumSummary ->
                                if (albumSummary != null) {
                                    AlbumDetailScreen(
                                        albumSummary = albumSummary,
                                        libraryViewModel = libraryViewModel,
                                        currentSongId = playbackState.currentSong?.id,
                                        selectionMode = selectionMode,
                                        selectedIds = selectedSongIds,
                                        playlists = playlists,
                                        sharedTransitionScope = if (animLevel != AnimationLevel.OFF) this@SharedTransitionLayout else null,
                                        animatedVisibilityScope = if (animLevel != AnimationLevel.OFF) this@AnimatedContent else null,
                                        sharedArtKey = "album_art_${albumSummary.albumName}",
                                        onBack = {
                                            userInteractedLibrary = true
                                            selectedAlbumName = null
                                        },
                                        onOpenArtist = { artist ->
                                            userInteractedLibrary = true
                                            crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("artist", artist))
                                        },
                                        onOpenGenre = { genre ->
                                            userInteractedLibrary = true
                                            crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                                        },
                                        onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                        onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                        onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                        onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                                    )
                                } else {
                                    AlbumsGridOrList(
                                        albums = albums,
                                        gridColumns = effectiveGridColumns,
                                        canRatingsOnline = canRatingsOnline,
                                        onlineRatingLookup = onlineRatingLookup,
                                        collectionSort = albumCollectionSort,
                                        scrollToTopTrigger = tabScrollTrigger,
                                        onCollectionSortChange = { libraryViewModel.setAlbumCollectionSort(it) },
                                        sharedTransitionScope = if (animLevel != AnimationLevel.OFF) this@SharedTransitionLayout else null,
                                        animatedVisibilityScope = if (animLevel != AnimationLevel.OFF) this@AnimatedContent else null,
                                        onAlbumClick = {
                                            userInteractedLibrary = true
                                            selectedAlbumName = it.albumName
                                        },
                                        onHideAlbum = { album ->
                                            coroutineScope.launch {
                                                val albumSongs = libraryViewModel.observeAlbumSongs(album.albumName).first()
                                                if (albumSongs.isNotEmpty()) {
                                                    libraryViewModel.hideSongs(albumSongs)
                                                }
                                            }
                                        },
                                        onDeleteAlbumFiles = { album ->
                                            coroutineScope.launch {
                                                val albumSongs = libraryViewModel.observeAlbumSongs(album.albumName).first()
                                                if (albumSongs.isNotEmpty()) {
                                                    pendingDeleteRequest = albumSongs to album.albumName
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        LibraryTab.ARTISTS -> {
                            AnimatedContent(
                                targetState = selectedArtist,
                                transitionSpec = {
                                    if (animLevel == AnimationLevel.OFF) {
                                        fadeIn(snap()) togetherWith fadeOut(snap())
                                    } else {
                                        fadeIn(tween(190)) togetherWith fadeOut(tween(140))
                                    }
                                },
                                label = "artists_detail_transition"
                            ) { artistName ->
                                if (artistName != null) {
                                    ArtistDetailScreen(
                                        artistName = artistName,
                                        libraryViewModel = libraryViewModel,
                                        currentSongId = playbackState.currentSong?.id,
                                        selectionMode = selectionMode,
                                        selectedIds = selectedSongIds,
                                        playlists = playlists,
                                        onBack = {
                                            userInteractedLibrary = true
                                            selectedArtist = null
                                        },
                                        onOpenAlbum = { album ->
                                            userInteractedLibrary = true
                                            crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("album", album.albumName))
                                        },
                                        onOpenGenre = { genre ->
                                            userInteractedLibrary = true
                                            crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                                        },
                                        onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                        onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                        onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                        onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                                    )
                                } else {
                                    ArtistsList(
                                        artists = artists,
                                        canRatingsOnline = canRatingsOnline,
                                        onlineRatingLookup = onlineRatingLookup,
                                        collectionSort = artistCollectionSort,
                                        scrollToTopTrigger = tabScrollTrigger,
                                        onCollectionSortChange = { libraryViewModel.setArtistCollectionSort(it) },
                                        onArtistClick = {
                                            userInteractedLibrary = true
                                            selectedArtist = it.artistName
                                        }
                                    )
                                }
                            }
                        }

                        LibraryTab.SINGLES -> SimpleSongsList(
                            memoryKey = "library/singles",
                            emptyMessage = "No hay canciones marcadas como Sencillo.\nUsa el menú (⋮) de cualquier canción para marcarla como Sencillo y excluirla de Álbumes.",
                            songs = singles,
                            currentSongId = playbackState.currentSong?.id,
                            ratingLookup = ratingLookup,
                            onlineRatingLookup = onlineRatingLookup,
                            selectionMode = selectionMode,
                            selectedIds = selectedSongIds,
                            scrollToTopTrigger = tabScrollTrigger,
                            onRateSong = { songToRate = it },
                            onPlayIndex = { idx ->
                                val s = singles[idx]
                                if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                                else libraryViewModel.playSongFromList(singles, idx)
                            },
                            onLongClickSong = { libraryViewModel.toggleSongSelection(it.id) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it },
                            onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                            onHideFromApp = { song -> libraryViewModel.hideSongs(listOf(song)) },
                            onDeleteFile = { song -> pendingDeleteRequest = listOf(song) to null }
                        )

                        LibraryTab.FOLDERS -> {
                            AnimatedContent(
                                targetState = selectedFolderPath,
                                transitionSpec = {
                                    if (animLevel == AnimationLevel.OFF) {
                                        fadeIn(snap()) togetherWith fadeOut(snap())
                                    } else {
                                        fadeIn(tween(190)) togetherWith fadeOut(tween(140))
                                    }
                                },
                                label = "folders_detail_transition"
                            ) { folderPath ->
                                if (folderPath != null) {
                                    FolderDetailScreen(
                                        folderPath = folderPath,
                                        libraryViewModel = libraryViewModel,
                                        currentSongId = playbackState.currentSong?.id,
                                        selectionMode = selectionMode,
                                        selectedIds = selectedSongIds,
                                        playlists = playlists,
                                        onBack = {
                                            userInteractedLibrary = true
                                            selectedFolderPath = null
                                        },
                                        onGenreClick = { genre ->
                                            userInteractedLibrary = true
                                            crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                                        },
                                        onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                        onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                        onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                        onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                                    )
                                } else {
                                    FoldersTabContent(
                                        safFolders = folders,
                                        folderPaths = folderPaths,
                                        canManageFolders = canManageFolders,
                                        scrollToTopTrigger = tabScrollTrigger,
                                        onAddFolder = { folderPickerLauncher.launch(null) },
                                        onRescan = { libraryViewModel.rescanAll() },
                                        onRemoveFolder = { libraryViewModel.removeFolder(it) },
                                        onOpenFolderPath = {
                                            userInteractedLibrary = true
                                            selectedFolderPath = it
                                        }
                                    )
                                }
                            }
                        }

                        LibraryTab.PLAYLISTS -> {
                            val smartPl = if (canSinglesSmart) selectedSmartPlaylist else null
                            val playlist = selectedPlaylist
                            SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                                val detailKey: Any = smartPl ?: playlist ?: "playlists_list"
                                AnimatedContent(
                                    targetState = detailKey,
                                    transitionSpec = {
                                        if (animLevel == AnimationLevel.OFF) {
                                            fadeIn(snap()) togetherWith fadeOut(snap())
                                        } else {
                                            fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                                        }
                                    },
                                    label = "playlists_detail_transition"
                                ) { target ->
                                    when (target) {
                                        is SmartPlaylist -> SmartPlaylistDetailScreen(
                                            smartPlaylist = target,
                                            libraryViewModel = libraryViewModel,
                                            currentSongId = playbackState.currentSong?.id,
                                            selectionMode = selectionMode,
                                            selectedIds = selectedSongIds,
                                            playlists = playlists,
                                            onBack = {
                                                userInteractedLibrary = true
                                                selectedSmartPlaylistId = null
                                            },
                                            onGenreClick = { genre ->
                                                userInteractedLibrary = true
                                                crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                                            },
                                            onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                            onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                            onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                            onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                                        )
                                        is PlaylistSummary -> PlaylistDetailScreen(
                                            initialPlaylist = target,
                                            libraryViewModel = libraryViewModel,
                                            currentSongId = playbackState.currentSong?.id,
                                            selectionMode = selectionMode,
                                            selectedIds = selectedSongIds,
                                            playlists = playlists,
                                            sharedTransitionScope = if (animLevel != AnimationLevel.OFF) this@SharedTransitionLayout else null,
                                            animatedVisibilityScope = if (animLevel != AnimationLevel.OFF) this@AnimatedContent else null,
                                            sharedArtKey = "playlist_art_${target.id}",
                                            onBack = {
                                                userInteractedLibrary = true
                                                selectedPlaylistId = null
                                            },
                                            onDuplicatedPlaylist = { duplicated ->
                                                userInteractedLibrary = true
                                                selectedPlaylistId = duplicated.id
                                            },
                                            onGenreClick = { genre ->
                                                userInteractedLibrary = true
                                                crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                                            },
                                            onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                            onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                            onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                            onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                                        )
                                        else -> PlaylistsTabContent(
                                            allowSmartPlaylists = canSinglesSmart,
                                            smartPlaylists = smartPlaylists,
                                            smartCounts = smartCounts,
                                            playlists = playlists,
                                            libraryViewModel = libraryViewModel,
                                            scrollToTopTrigger = tabScrollTrigger,
                                            sharedTransitionScope = if (animLevel != AnimationLevel.OFF) this@SharedTransitionLayout else null,
                                            animatedVisibilityScope = if (animLevel != AnimationLevel.OFF) this@AnimatedContent else null,
                                            onCreatePlaylist = { showCreatePlaylistDialog = true },
                                            onCreateSmartPlaylist = {
                                                smartBuilderTarget = null
                                                showSmartBuilder = true
                                            },
                                            onOpenSmartPlaylist = {
                                                userInteractedLibrary = true
                                                selectedSmartPlaylistId = it.id
                                            },
                                            onPlaySmartPlaylist = { libraryViewModel.playSmartPlaylist(it) },
                                            onEditSmartPlaylist = {
                                                smartBuilderTarget = it
                                                showSmartBuilder = true
                                            },
                                            onDeleteSmartPlaylist = { libraryViewModel.deleteSmartPlaylist(it.id) },
                                            onOpenPlaylist = {
                                                userInteractedLibrary = true
                                                selectedPlaylistId = it.id
                                            },
                                            onRenamePlaylist = { pl, name -> libraryViewModel.renamePlaylist(pl.id, name) },
                                            onDeletePlaylist = { libraryViewModel.deletePlaylist(it.id) },
                                            onHidePlaylistSongs = { pl ->
                                                coroutineScope.launch {
                                                    val plSongs = libraryViewModel.observePlaylistSongs(pl.id).first()
                                                    if (plSongs.isNotEmpty()) {
                                                        libraryViewModel.hideSongs(plSongs)
                                                    }
                                                }
                                            },
                                            onDeletePlaylistFiles = { pl ->
                                                coroutineScope.launch {
                                                    val plSongs = libraryViewModel.observePlaylistSongs(pl.id).first()
                                                    if (plSongs.isNotEmpty()) {
                                                        pendingDeleteRequest = plSongs to pl.name
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        LibraryTab.FAVORITES -> SimpleSongsList(
                            memoryKey = "library/favorites",
                            emptyMessage = "Aún no tienes canciones favoritas.\nToca el corazón en cualquier canción.",
                            songs = favorites,
                            currentSongId = playbackState.currentSong?.id,
                            ratingLookup = ratingLookup,
                            onlineRatingLookup = onlineRatingLookup,
                            selectionMode = selectionMode,
                            selectedIds = selectedSongIds,
                            scrollToTopTrigger = tabScrollTrigger,
                            onRateSong = { songToRate = it },
                            onPlayIndex = { idx ->
                                val s = favorites[idx]
                                if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
                                else libraryViewModel.playSongFromList(favorites, idx)
                            },
                            onLongClickSong = { libraryViewModel.toggleSongSelection(it.id) },
                            onToggleSingle = { libraryViewModel.toggleSingle(it) },
                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                            onPlayNext = { libraryViewModel.playNext(it) },
                            onAddToQueue = { libraryViewModel.addToQueue(it) },
                            onAddToPlaylist = { songForPlaylistDialog = it },
                            onEditMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                            onHideFromApp = { song -> libraryViewModel.hideSongs(listOf(song)) },
                            onDeleteFile = { song -> pendingDeleteRequest = listOf(song) to null }
                        )
                    }
                }

                // Capa de navegación cruzada (ej. Álbum -> Artista -> Álbum / Género)
                val topCrossTarget = crossDetailStack.lastOrNull()
                if (topCrossTarget != null) {
                    AnimatedContent(
                        targetState = topCrossTarget,
                        transitionSpec = {
                            if (animLevel == AnimationLevel.OFF) {
                                fadeIn(snap()) togetherWith fadeOut(snap())
                            } else {
                                fadeIn(tween(190)) togetherWith fadeOut(tween(140))
                            }
                        },
                        label = "cross_detail_overlay",
                        modifier = Modifier.fillMaxSize()
                    ) { cross ->
                        when (cross) {
                            is CrossDetailTarget.Album -> AlbumDetailScreen(
                                albumSummary = cross.summary,
                                libraryViewModel = libraryViewModel,
                                currentSongId = playbackState.currentSong?.id,
                                selectionMode = selectionMode,
                                selectedIds = selectedSongIds,
                                playlists = playlists,
                                onBack = {
                                    userInteractedLibrary = true
                                    if (crossDetailTokens.isNotEmpty()) crossDetailTokens = crossDetailTokens.dropLast(1)
                                },
                                onOpenArtist = { artist ->
                                    userInteractedLibrary = true
                                    crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("artist", artist))
                                },
                                onOpenGenre = { genre ->
                                    userInteractedLibrary = true
                                    crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                                },
                                onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                            )
                            is CrossDetailTarget.Artist -> ArtistDetailScreen(
                                artistName = cross.artistName,
                                libraryViewModel = libraryViewModel,
                                currentSongId = playbackState.currentSong?.id,
                                selectionMode = selectionMode,
                                selectedIds = selectedSongIds,
                                playlists = playlists,
                                onBack = {
                                    userInteractedLibrary = true
                                    if (crossDetailTokens.isNotEmpty()) crossDetailTokens = crossDetailTokens.dropLast(1)
                                },
                                onOpenAlbum = { album ->
                                    userInteractedLibrary = true
                                    crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("album", album.albumName))
                                },
                                onOpenGenre = { genre ->
                                    userInteractedLibrary = true
                                    crossDetailTokens = crossDetailTokens + encodeCrossRef(CrossDetailRef("genre", genre))
                                },
                                onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                            )
                            is CrossDetailTarget.Genre -> GenreDetailScreen(
                                genreName = cross.genreName,
                                libraryViewModel = libraryViewModel,
                                currentSongId = playbackState.currentSong?.id,
                                selectionMode = selectionMode,
                                selectedIds = selectedSongIds,
                                playlists = playlists,
                                onBack = {
                                    userInteractedLibrary = true
                                    if (crossDetailTokens.isNotEmpty()) crossDetailTokens = crossDetailTokens.dropLast(1)
                                },
                                onRequestAddSongToPlaylist = { songForPlaylistDialog = it },
                                onRequestEditSongMetadata = if (canEditMeta) { { songForMetadataEditor = it } } else null,
                                onRequestHideSongs = { libraryViewModel.hideSongs(it) },
                                onRequestDeleteSongs = { list, label -> pendingDeleteRequest = list to label }
                            )
                        }
                    }
                }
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

    pendingDeleteRequest?.let { (targetSongs, contextLabel) ->
        DeleteAudioFilesConfirmationDialog(
            songs = targetSongs,
            contextTitle = contextLabel,
            onConfirm = { deleteCompanionLrc ->
                libraryViewModel.deleteSongsPhysically(targetSongs, deleteCompanionLrc = deleteCompanionLrc)
                pendingDeleteRequest = null
            },
            onDismiss = { pendingDeleteRequest = null }
        )
    }

    batchDeleteResult?.let { result ->
        BatchDeleteResultDialog(
            result = result,
            onHideFailed = { failedSongs ->
                libraryViewModel.hideFailedDeletedSongs(failedSongs)
            },
            onDismiss = { libraryViewModel.dismissBatchDeleteResult() }
        )
    }

    songToRate?.let { target ->
        SongRatingPickerForSongDialog(
            song = target,
            currentRating = ratingLookup.ratingFor(target),
            allowHalfStars = ratingSettings.allowHalfStars,
            onSelectRating = { libraryViewModel.rateSong(target, it) },
            onDismiss = { songToRate = null }
        )
    }

    if (showBatchRatingDialog && selectedSongIds.isNotEmpty()) {
        SongRatingPickerDialog(
            title = "Calificar ${selectedSongIds.size} canción(es)",
            subtitle = "Se aplicará la misma calificación con estrellas a todas las pistas seleccionadas.",
            initialRating = 0f,
            allowHalfStars = ratingSettings.allowHalfStars,
            onSelectRating = { newRating ->
                libraryViewModel.rateSelectedSongs(newRating)
            },
            onDismiss = { showBatchRatingDialog = false }
        )
    }
}

private fun initialLetterFor(text: String): String {
    val ch = text.trim().firstOrNull()?.uppercaseChar() ?: return "#"
    val normalized = when (ch) {
        'Á', 'À', 'Ä', 'Â' -> 'A'
        'É', 'È', 'Ë', 'Ê' -> 'E'
        'Í', 'Ì', 'Ï', 'Î' -> 'I'
        'Ó', 'Ò', 'Ö', 'Ô' -> 'O'
        'Ú', 'Ù', 'Ü', 'Û' -> 'U'
        else -> ch
    }
    return if (normalized in 'A'..'Z') normalized.toString() else "#"
}

private fun buildAlphaIndex(names: List<String>): Pair<List<String>, Map<String, Int>> {
    val map = LinkedHashMap<String, Int>()
    names.forEachIndexed { idx, name ->
        val letter = initialLetterFor(name)
        if (!map.containsKey(letter)) {
            map[letter] = idx
        }
    }
    val orderedLetters = map.keys.sortedWith { a, b ->
        when {
            a == b -> 0
            a == "#" -> 1
            b == "#" -> -1
            else -> a.compareTo(b)
        }
    }
    return orderedLetters to map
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
        ProceduralEmptyLibraryArtwork(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .aspectRatio(4f / 3f)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Tu música local en máxima fidelidad",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Selecciona una o varias carpetas con archivos FLAC, WAV, ALAC, DSD, MP3, OGG u OPUS. MuZicBit escanea todas las subcarpetas automáticamente.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onAddFolder,
            modifier = Modifier.testTag("empty_add_folder_button")
        ) {
            AppVectorIcon(AppIcon.CREATE_NEW_FOLDER, contentDescription = null, size = 18.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Elegir carpeta de música")
        }
    }
}

@Composable
private fun SongsTabContent(
    pagedSongs: LazyPagingItems<Song>,
    allSongsSnapshot: List<Song>,
    recentlyPlayed: List<Song>,
    genres: List<GenreSummary>,
    currentSongId: Long?,
    viewMode: ViewMode,
    gridColumns: Int,
    canTechInfo: Boolean,
    canRatings: Boolean,
    canRatingsAdvanced: Boolean,
    canRatingsOnline: Boolean,
    ratingFilter: RatingFilter,
    communityRatingFilter: CommunityRatingFilter,
    ratingLookup: RatingLookup,
    onlineRatingLookup: OnlineRatingLookup,
    onlineRatingSettings: OnlineRatingSettings,
    onlineLoadingKeys: Set<String>,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    scrollToTopTrigger: Int = 0,
    onRatingFilterChange: (RatingFilter) -> Unit,
    onCommunityRatingFilterChange: (CommunityRatingFilter) -> Unit,
    onRateSong: (Song) -> Unit,
    onRefreshSongOnlineRating: (Song) -> Unit,
    onSearchManualSongMatch: suspend (Song, String) -> Result<List<OnlineMatchCandidate>>,
    onSelectManualSongMatch: (Song, OnlineMatchCandidate) -> Unit,
    onShuffleAll: () -> Unit,
    onRescan: () -> Unit,
    onOpenGenre: (String) -> Unit,
    onPlayRecentAt: (Int) -> Unit,
    onPlayPagedSong: (Song) -> Unit,
    onLongClickSong: (Song) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onEditMetadata: ((Song) -> Unit)?,
    onHideFromApp: (Song) -> Unit,
    onDeleteFile: (Song) -> Unit
) {
    val settings = LocalUserSettings.current
    val memoryStore = LocalUiMemoryStore.current
    val animLevel = LocalAnimationLevel.current
    val scope = rememberCoroutineScope()
    var songForTechInfo by remember { mutableStateOf<Song?>(null) }
    var songForManualOnlineMatch by remember { mutableStateOf<Song?>(null) }

    val (letters, alphaIndex) = remember(allSongsSnapshot) {
        buildAlphaIndex(allSongsSnapshot.map { it.title })
    }
    val hasRecentStrip = recentlyPlayed.isNotEmpty() && !selectionMode &&
        ratingFilter == RatingFilter.ALL && communityRatingFilter == CommunityRatingFilter.ALL
    val hasGenresStrip = genres.isNotEmpty() && !selectionMode &&
        ratingFilter == RatingFilter.ALL && communityRatingFilter == CommunityRatingFilter.ALL
    val headerOffset = (if (hasRecentStrip) 1 else 0) + (if (hasGenresStrip) 1 else 0)
    val totalListCount = headerOffset + pagedSongs.itemCount

    val listState = rememberRestorableLazyListState(
        screenKey = "library/songs",
        itemCount = totalListCount,
        findIndexByKey = { key ->
            when (key) {
                "recent_strip" -> if (hasRecentStrip) 0 else null
                "genres_strip" -> if (hasGenresStrip) (if (hasRecentStrip) 1 else 0) else null
                else -> key.toLongOrNull()?.let { id ->
                    val idx = pagedSongs.itemSnapshotList.items.indexOfFirst { it.id == id }
                    if (idx >= 0) idx + headerOffset else null
                }
            }
        }
    )
    val gridState = rememberRestorableLazyGridState(
        screenKey = "library/songs-grid",
        itemCount = pagedSongs.itemCount,
        findIndexByKey = { key ->
            key.toLongOrNull()?.let { id ->
                pagedSongs.itemSnapshotList.items.indexOfFirst { it.id == id }.takeIf { it >= 0 }
            }
        }
    )

    LaunchedEffect(scrollToTopTrigger, viewMode) {
        if (scrollToTopTrigger > 0) {
            val animate = animLevel != AnimationLevel.OFF
            if (viewMode == ViewMode.LIST) {
                scrollToTopAndClearMemory(listState, memoryStore, "library/songs", animate)
            } else {
                scrollToTopAndClearMemory(gridState, memoryStore, "library/songs-grid", animate)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            FilledTonalButton(
                onClick = onShuffleAll,
                modifier = Modifier.weight(1f).testTag("shuffle_all_button")
            ) {
                AppVectorIcon(AppIcon.SHUFFLE, contentDescription = null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Aleatorio")
            }
            OutlinedButton(
                onClick = onRescan,
                modifier = Modifier.weight(1f).testTag("rescan_button")
            ) {
                AppVectorIcon(AppIcon.REFRESH, contentDescription = null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reescanear")
            }
        }

        if (canRatingsAdvanced && !selectionMode) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
            ) {
                items(RatingFilter.entries, key = { it.key }, contentType = { "rating_filter_chip" }) { filter ->
                    FilterChip(
                        selected = ratingFilter == filter,
                        onClick = { onRatingFilterChange(filter) },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("rating_filter_${filter.key}_chip")
                    )
                }
            }
        }

        if (canRatingsOnline && !selectionMode) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
            ) {
                items(CommunityRatingFilter.entries, key = { it.key }, contentType = { "community_filter_chip" }) { filter ->
                    FilterChip(
                        selected = communityRatingFilter == filter,
                        onClick = { onCommunityRatingFilterChange(filter) },
                        leadingIcon = if (filter != CommunityRatingFilter.ALL) {
                            { AppVectorIcon(AppIcon.PUBLIC, contentDescription = null, size = 14.dp) }
                        } else null,
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("community_filter_${filter.key}_chip")
                    )
                }
            }
        }

        val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (viewMode == ViewMode.LIST) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(end = 26.dp, bottom = bottomClearance),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (hasRecentStrip) {
                        item(key = "recent_strip", contentType = "recent_strip") {
                            RecentlyPlayedStrip(
                                songs = recentlyPlayed.take(12),
                                onPlayIndex = onPlayRecentAt
                            )
                        }
                    }
                    if (hasGenresStrip) {
                        item(key = "genres_strip", contentType = "genres_strip") {
                            GenresQuickStrip(
                                genres = genres,
                                onOpenGenre = onOpenGenre
                            )
                        }
                    }
                    items(
                        count = pagedSongs.itemCount,
                        key = pagedSongs.itemKey { it.id },
                        contentType = pagedSongs.itemContentType { "song_row" }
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
                            onEditMetadata = onEditMetadata?.let { editCb -> { editCb(song) } },
                            onHideFromApp = { onHideFromApp(song) },
                            onDeleteFile = { onDeleteFile(song) },
                            onShowInfo = { songForTechInfo = song },
                            songRating = ratingLookup.ratingFor(song),
                            onRateSong = { onRateSong(song) },
                            communityRating = onlineRatingLookup.forSong(song)?.bestCommunityRating()
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    contentPadding = PaddingValues(start = 12.dp, end = 30.dp, top = 4.dp, bottom = bottomClearance),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        count = pagedSongs.itemCount,
                        key = pagedSongs.itemKey { it.id },
                        contentType = pagedSongs.itemContentType { "song_grid_card" }
                    ) { index ->
                        val song = pagedSongs[index] ?: return@items
                        val isSelected = song.id in selectedIds
                        var cardMenuExpanded by remember(song.id) { mutableStateOf(false) }
                        ElevatedCard(
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { onPlayPagedSong(song) },
                                    onLongClick = { onLongClickSong(song) }
                                )
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Box {
                                    SongArtwork(
                                        audioUri = song.uri,
                                        contentDescription = song.title,
                                        targetDecodePx = 360,
                                        seed = song.album.ifBlank { song.title },
                                        fallbackIcon = AppIcon.MUSIC_NOTE,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                    )
                                    if (selectionMode) {
                                        AppVectorIcon(
                                            icon = if (isSelected) AppIcon.CHECK_CIRCLE else AppIcon.RADIO_UNCHECKED,
                                            contentDescription = if (isSelected) "Seleccionada" else "Sin seleccionar",
                                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            size = 24.dp,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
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
                                    }
                                    if (!selectionMode) {
                                        Box {
                                            IconButton(
                                                onClick = { cardMenuExpanded = true },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                AppVectorIcon(
                                                    icon = AppIcon.MORE_VERT,
                                                    contentDescription = "Opciones de ${song.title}",
                                                    size = 18.dp
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = cardMenuExpanded,
                                                onDismissRequest = { cardMenuExpanded = false }
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("Reproducir siguiente") },
                                                    leadingIcon = { AppVectorIcon(AppIcon.QUEUE, null, size = 20.dp) },
                                                    onClick = {
                                                        cardMenuExpanded = false
                                                        onPlayNext(song)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Añadir a la cola") },
                                                    leadingIcon = { AppVectorIcon(AppIcon.MUSIC_NOTE, null, size = 20.dp) },
                                                    onClick = {
                                                        cardMenuExpanded = false
                                                        onAddToQueue(song)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Añadir a playlist") },
                                                    leadingIcon = { AppVectorIcon(AppIcon.PLAYLIST_ADD, null, size = 20.dp) },
                                                    onClick = {
                                                        cardMenuExpanded = false
                                                        onAddToPlaylist(song)
                                                    }
                                                )
                                                if (canRatings) {
                                                    DropdownMenuItem(
                                                        text = { Text("Calificar...") },
                                                        leadingIcon = { AppVectorIcon(AppIcon.STAR, null, size = 20.dp) },
                                                        onClick = {
                                                            cardMenuExpanded = false
                                                            onRateSong(song)
                                                        }
                                                    )
                                                }
                                                if (onEditMetadata != null) {
                                                    DropdownMenuItem(
                                                        text = { Text("Editar metadatos") },
                                                        leadingIcon = { AppVectorIcon(AppIcon.EDIT, null, size = 20.dp) },
                                                        onClick = {
                                                            cardMenuExpanded = false
                                                            onEditMetadata(song)
                                                        }
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = { Text("Información") },
                                                    leadingIcon = { AppVectorIcon(AppIcon.INFO, null, size = 20.dp) },
                                                    onClick = {
                                                        cardMenuExpanded = false
                                                        songForTechInfo = song
                                                    }
                                                )
                                                HorizontalDivider()
                                                DropdownMenuItem(
                                                    text = { Text("Quitar de la app") },
                                                    leadingIcon = { AppVectorIcon(AppIcon.VISIBILITY_OFF, null, size = 20.dp) },
                                                    onClick = {
                                                        cardMenuExpanded = false
                                                        onHideFromApp(song)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Eliminar archivo", color = MaterialTheme.colorScheme.error) },
                                                    leadingIcon = {
                                                        AppVectorIcon(AppIcon.DELETE, null, tint = MaterialTheme.colorScheme.error, size = 20.dp)
                                                    },
                                                    onClick = {
                                                        cardMenuExpanded = false
                                                        onDeleteFile(song)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                                if (!song.isPlayable) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Text(
                                            text = "No soportado",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (canTechInfo || canRatings || canRatingsOnline) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (canTechInfo) {
                                            AudioQualityBadge(
                                                text = "${song.format} ${if (song.sampleRate > 0) "${song.sampleRate / 1000}kHz" else ""}".trim(),
                                                isHiRes = song.formatInfo().isHiRes
                                            )
                                        }
                                        if (canRatings) {
                                            SongRatingBadge(
                                                rating = ratingLookup.ratingFor(song),
                                                displayMode = settings.ratingSettings.rowDisplayMode
                                            )
                                        }
                                        if (canRatingsOnline) {
                                            OnlineCommunityBadge(
                                                rating = onlineRatingLookup.forSong(song)?.bestCommunityRating()
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AlphabetFastScroller(
                letters = letters,
                onLetterSelected = { letter ->
                    val rawIdx = alphaIndex[letter] ?: return@AlphabetFastScroller
                    val maxItem = (pagedSongs.itemCount - 1).coerceAtLeast(0)
                    val clampedIdx = rawIdx.coerceIn(0, maxItem)
                    scope.launch {
                        if (viewMode == ViewMode.LIST) {
                            val offset = if (hasRecentStrip) 1 else 0
                            listState.scrollToItem(clampedIdx + offset)
                        } else {
                            gridState.scrollToItem(clampedIdx)
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp, bottom = LocalBottomOverlayPadding.current + 8.dp)
            )
        }
    }

    songForTechInfo?.let { target ->
        val cacheKey = OnlineRatingKeyHelper.songCacheKey(target)
        val onlineRecord = onlineRatingLookup.forSong(target)
        SongTechnicalInfoDialog(
            song = target,
            userRating = ratingLookup.ratingFor(target),
            allowHalfStars = settings.ratingSettings.allowHalfStars,
            onlineRating = onlineRecord,
            onlineSettings = onlineRatingSettings,
            isOnlineLoading = cacheKey in onlineLoadingKeys,
            onRefreshOnlineRating = { onRefreshSongOnlineRating(target) },
            onOpenManualMatch = { songForManualOnlineMatch = target },
            onDismiss = { songForTechInfo = null }
        )
    }

    songForManualOnlineMatch?.let { target ->
        val onlineRecord = onlineRatingLookup.forSong(target)
        ManualOnlineMatchDialog(
            initialQuery = target.title,
            initialArtist = target.artist,
            cachedCandidates = onlineRecord?.candidates.orEmpty(),
            onSearch = { q -> onSearchManualSongMatch(target, q) },
            onSelectCandidate = { cand -> onSelectManualSongMatch(target, cand) },
            onDismiss = { songForManualOnlineMatch = null }
        )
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
            itemsIndexed(
                items = songs,
                key = { _, s -> "strip_${s.id}" },
                contentType = { _, _ -> "recent_song_card" }
            ) { idx, song ->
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
                            targetDecodePx = 280,
                            seed = song.album.ifBlank { song.title },
                            fallbackIcon = AppIcon.MUSIC_NOTE,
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
private fun GenresQuickStrip(
    genres: List<GenreSummary>,
    onOpenGenre: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = "Géneros",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                items = genres,
                key = { "genre_${it.genreName}" },
                contentType = { "genre_chip" }
            ) { genre ->
                AssistChip(
                    onClick = { onOpenGenre(genre.genreName) },
                    leadingIcon = {
                        AppVectorIcon(
                            AppIcon.TAG,
                            contentDescription = null,
                            size = 16.dp
                        )
                    },
                    label = { Text("${genre.genreName} (${genre.trackCount})") },
                    modifier = Modifier.testTag("genre_chip_${genre.genreName}")
                )
            }
        }
    }
}

@Composable
private fun AlbumsGridOrList(
    albums: List<AlbumSummary>,
    gridColumns: Int,
    canRatingsOnline: Boolean,
    onlineRatingLookup: OnlineRatingLookup,
    collectionSort: CollectionCommunitySort,
    scrollToTopTrigger: Int = 0,
    onCollectionSortChange: (CollectionCommunitySort) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onAlbumClick: (AlbumSummary) -> Unit,
    onHideAlbum: (AlbumSummary) -> Unit,
    onDeleteAlbumFiles: (AlbumSummary) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (canRatingsOnline) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(CollectionCommunitySort.entries, key = { it.key }, contentType = { "collection_sort_chip" }) { opt ->
                    FilterChip(
                        selected = collectionSort == opt,
                        onClick = { onCollectionSortChange(opt) },
                        label = { Text(opt.label) },
                        modifier = Modifier.testTag("albums_sort_${opt.key}_chip")
                    )
                }
            }
        }
        if (albums.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No hay álbumes disponibles (los Sencillos se muestran en su propia pestaña).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
            return
        }
        val memoryStore = LocalUiMemoryStore.current
        val animLevel = LocalAnimationLevel.current
        val gridState = rememberRestorableLazyGridState(
            screenKey = "library/albums",
            itemCount = albums.size,
            findIndexByKey = { key -> albums.indexOfFirst { it.albumName == key }.takeIf { it >= 0 } }
        )
        LaunchedEffect(scrollToTopTrigger) {
            if (scrollToTopTrigger > 0) {
                scrollToTopAndClearMemory(gridState, memoryStore, "library/albums", animLevel != AnimationLevel.OFF)
            }
        }
        val scope = rememberCoroutineScope()
        val (letters, alphaIndex) = remember(albums) {
            buildAlphaIndex(albums.map { it.albumName })
        }

        val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(gridColumns.coerceAtLeast(2)),
                contentPadding = PaddingValues(start = 12.dp, end = 30.dp, top = 10.dp, bottom = bottomClearance),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = albums,
                    key = { it.albumName },
                    contentType = { "album_card" }
                ) { album ->
                    var albumMenuExpanded by remember(album.albumName) { mutableStateOf(false) }
                    val albumCommunity = if (canRatingsOnline) {
                        onlineRatingLookup.forAlbum(album.albumArtist, album.albumName)?.bestCommunityRating()
                    } else null
                    val sharedMod = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                        with(sharedTransitionScope) {
                            Modifier.sharedElement(
                                state = rememberSharedContentState(key = "album_art_${album.albumName}"),
                                animatedVisibilityScope = animatedVisibilityScope,
                                boundsTransform = { _, _ ->
                                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                                }
                            )
                        }
                    } else Modifier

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
                                targetDecodePx = 380,
                                seed = album.albumName,
                                fallbackIcon = AppIcon.ALBUM,
                                modifier = sharedMod
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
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
                                    if (albumCommunity != null && albumCommunity > 0f) {
                                        Spacer(modifier = Modifier.height(3.dp))
                                        OnlineCommunityBadge(rating = albumCommunity)
                                    }
                                }
                                Box {
                                    IconButton(
                                        onClick = { albumMenuExpanded = true },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        AppVectorIcon(
                                            icon = AppIcon.MORE_VERT,
                                            contentDescription = "Opciones de ${album.albumName}",
                                            size = 18.dp
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = albumMenuExpanded,
                                        onDismissRequest = { albumMenuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Quitar de la app") },
                                            leadingIcon = { AppVectorIcon(AppIcon.VISIBILITY_OFF, null, size = 20.dp) },
                                            onClick = {
                                                albumMenuExpanded = false
                                                onHideAlbum(album)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Eliminar archivos", color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = {
                                                AppVectorIcon(AppIcon.DELETE, null, tint = MaterialTheme.colorScheme.error, size = 20.dp)
                                            },
                                            onClick = {
                                                albumMenuExpanded = false
                                                onDeleteAlbumFiles(album)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AlphabetFastScroller(
                letters = letters,
                onLetterSelected = { letter ->
                    val idx = alphaIndex[letter] ?: return@AlphabetFastScroller
                    scope.launch { gridState.scrollToItem(idx) }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp, bottom = LocalBottomOverlayPadding.current + 8.dp)
            )
        }
    }
}

@Composable
private fun ArtistsList(
    artists: List<ArtistSummary>,
    canRatingsOnline: Boolean,
    onlineRatingLookup: OnlineRatingLookup,
    collectionSort: CollectionCommunitySort,
    scrollToTopTrigger: Int = 0,
    onCollectionSortChange: (CollectionCommunitySort) -> Unit,
    onArtistClick: (ArtistSummary) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (canRatingsOnline) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(CollectionCommunitySort.entries, key = { it.key }, contentType = { "collection_sort_chip" }) { opt ->
                    FilterChip(
                        selected = collectionSort == opt,
                        onClick = { onCollectionSortChange(opt) },
                        label = { Text(opt.label) },
                        modifier = Modifier.testTag("artists_sort_${opt.key}_chip")
                    )
                }
            }
        }
        if (artists.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Sin artistas indexados", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return
        }
        val memoryStore = LocalUiMemoryStore.current
        val animLevel = LocalAnimationLevel.current
        val listState = rememberRestorableLazyListState(
            screenKey = "library/artists",
            itemCount = artists.size,
            findIndexByKey = { key -> artists.indexOfFirst { it.artistName == key }.takeIf { it >= 0 } }
        )
        LaunchedEffect(scrollToTopTrigger) {
            if (scrollToTopTrigger > 0) {
                scrollToTopAndClearMemory(listState, memoryStore, "library/artists", animLevel != AnimationLevel.OFF)
            }
        }
        val scope = rememberCoroutineScope()
        val (letters, alphaIndex) = remember(artists) {
            buildAlphaIndex(artists.map { it.artistName })
        }

        val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 12.dp, end = 32.dp, top = 8.dp, bottom = bottomClearance),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = artists,
                    key = { it.artistName },
                    contentType = { "artist_row" }
                ) { artist ->
                    val artistCommunity = if (canRatingsOnline) {
                        onlineRatingLookup.forArtist(artist.artistName)?.bestCommunityRating()
                    } else null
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
                                size = 52.dp,
                                seed = artist.artistName,
                                fallbackIcon = AppIcon.ARTIST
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
                                if (artistCommunity != null && artistCommunity > 0f) {
                                    Spacer(modifier = Modifier.height(3.dp))
                                    OnlineCommunityBadge(rating = artistCommunity)
                                }
                            }
                            AppVectorIcon(AppIcon.ARTIST, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            AlphabetFastScroller(
                letters = letters,
                onLetterSelected = { letter ->
                    val idx = alphaIndex[letter] ?: return@AlphabetFastScroller
                    scope.launch { listState.scrollToItem(idx) }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp, bottom = LocalBottomOverlayPadding.current + 8.dp)
            )
        }
    }
}

@Composable
private fun SimpleSongsList(
    memoryKey: String,
    emptyMessage: String,
    songs: List<Song>,
    currentSongId: Long?,
    ratingLookup: RatingLookup,
    onlineRatingLookup: OnlineRatingLookup = OnlineRatingLookup.EMPTY,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    scrollToTopTrigger: Int = 0,
    onRateSong: (Song) -> Unit,
    onPlayIndex: (Int) -> Unit,
    onLongClickSong: (Song) -> Unit,
    onToggleSingle: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onEditMetadata: ((Song) -> Unit)?,
    onHideFromApp: (Song) -> Unit,
    onDeleteFile: (Song) -> Unit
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
    val memoryStore = LocalUiMemoryStore.current
    val animLevel = LocalAnimationLevel.current
    val listState = rememberRestorableLazyListState(
        screenKey = memoryKey,
        itemCount = songs.size,
        findIndexByKey = { key ->
            key.toLongOrNull()?.let { id -> songs.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        }
    )
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            scrollToTopAndClearMemory(listState, memoryStore, memoryKey, animLevel != AnimationLevel.OFF)
        }
    }
    val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = bottomClearance),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(
            items = songs,
            key = { _, song -> song.id },
            contentType = { _, _ -> "simple_song_row" }
        ) { index, song ->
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
                onEditMetadata = onEditMetadata?.let { editCb -> { editCb(song) } },
                onHideFromApp = { onHideFromApp(song) },
                onDeleteFile = { onDeleteFile(song) },
                songRating = ratingLookup.ratingFor(song),
                onRateSong = { onRateSong(song) },
                communityRating = onlineRatingLookup.forSong(song)?.bestCommunityRating()
            )
        }
    }
}

@Composable
private fun FoldersTabContent(
    safFolders: List<com.example.model.MusicFolder>,
    folderPaths: List<String>,
    canManageFolders: Boolean,
    scrollToTopTrigger: Int = 0,
    onAddFolder: () -> Unit,
    onRescan: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onOpenFolderPath: (String) -> Unit
) {
    val memoryStore = LocalUiMemoryStore.current
    val animLevel = LocalAnimationLevel.current
    val folderKeys = remember(safFolders, folderPaths) {
        buildList {
            add("folder_actions")
            if (safFolders.isNotEmpty()) {
                add("saf_header")
                safFolders.forEach { add(it.treeUri) }
            }
            if (folderPaths.isNotEmpty()) {
                add("detected_header")
                folderPaths.forEach { add(it) }
            }
        }
    }
    val listState = rememberRestorableLazyListState(
        screenKey = "library/folders",
        itemCount = folderKeys.size,
        findIndexByKey = { key -> folderKeys.indexOf(key).takeIf { it >= 0 } }
    )
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            scrollToTopAndClearMemory(listState, memoryStore, "library/folders", animLevel != AnimationLevel.OFF)
        }
    }
    val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "folder_actions", contentType = "folder_actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canManageFolders || safFolders.isEmpty()) {
                    Button(onClick = onAddFolder, modifier = Modifier.weight(1f)) {
                        AppVectorIcon(AppIcon.CREATE_NEW_FOLDER, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Añadir carpeta")
                    }
                }
                OutlinedButton(onClick = onRescan, modifier = Modifier.weight(1f)) {
                    AppVectorIcon(AppIcon.REFRESH, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reescanear")
                }
            }
        }

        if (safFolders.isNotEmpty()) {
            item(key = "saf_header", contentType = "header") {
                Text(
                    text = "Carpetas autorizadas",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(safFolders, key = { it.treeUri }, contentType = { "saf_folder_card" }) { folder ->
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
                        AppVectorIcon(AppIcon.FOLDER_OPEN, null, tint = MaterialTheme.colorScheme.primary)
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
                                AppVectorIcon(AppIcon.DELETE, contentDescription = "Quitar carpeta")
                            }
                        }
                    }
                }
            }
        }

        if (folderPaths.isNotEmpty()) {
            item(key = "detected_header", contentType = "header") {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Carpetas detectadas",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(folderPaths, key = { it }, contentType = { "folder_path_card" }) { path ->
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
                        AppVectorIcon(AppIcon.FOLDER, null, tint = MaterialTheme.colorScheme.secondary)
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
    libraryViewModel: LibraryViewModel,
    scrollToTopTrigger: Int = 0,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onCreatePlaylist: () -> Unit,
    onCreateSmartPlaylist: () -> Unit,
    onOpenSmartPlaylist: (SmartPlaylist) -> Unit,
    onPlaySmartPlaylist: (SmartPlaylist) -> Unit,
    onEditSmartPlaylist: (SmartPlaylist) -> Unit,
    onDeleteSmartPlaylist: (SmartPlaylist) -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    onRenamePlaylist: (PlaylistSummary, String) -> Unit,
    onDeletePlaylist: (PlaylistSummary) -> Unit,
    onHidePlaylistSongs: (PlaylistSummary) -> Unit,
    onDeletePlaylistFiles: (PlaylistSummary) -> Unit
) {
    var renamingTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    val memoryStore = LocalUiMemoryStore.current
    val animLevel = LocalAnimationLevel.current
    val playlistKeys = remember(allowSmartPlaylists, smartPlaylists, playlists) {
        buildList {
            add("playlist_actions")
            if (allowSmartPlaylists && smartPlaylists.isNotEmpty()) {
                add("smart_header")
                smartPlaylists.forEach { add("smart_${it.id}_${it.name}") }
            }
            add("manual_header")
            if (playlists.isEmpty()) add("manual_empty")
            else playlists.forEach { add(it.id.toString()) }
        }
    }
    val listState = rememberRestorableLazyListState(
        screenKey = "library/playlists",
        itemCount = playlistKeys.size,
        findIndexByKey = { key -> playlistKeys.indexOf(key).takeIf { it >= 0 } }
    )
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            scrollToTopAndClearMemory(listState, memoryStore, "library/playlists", animLevel != AnimationLevel.OFF)
        }
    }

    val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "playlist_actions", contentType = "playlist_actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (allowSmartPlaylists) {
                    Button(
                        onClick = onCreateSmartPlaylist,
                        modifier = Modifier.weight(1f).testTag("create_smart_playlist_button")
                    ) {
                        AppVectorIcon(AppIcon.AUTO_AWESOME, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Inteligente")
                    }
                }
                OutlinedButton(
                    onClick = onCreatePlaylist,
                    modifier = Modifier.weight(1f).testTag("create_playlist_button")
                ) {
                    AppVectorIcon(AppIcon.ADD, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (allowSmartPlaylists) "Manual" else "Nueva playlist")
                }
            }
        }

        if (allowSmartPlaylists && smartPlaylists.isNotEmpty()) {
            item(key = "smart_header", contentType = "header") {
                Text(
                    text = "Playlists Inteligentes",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(
                items = smartPlaylists,
                key = { "smart_${it.id}_${it.name}" },
                contentType = { "smart_playlist_card" }
            ) { sp ->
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
                        AppVectorIcon(AppIcon.AUTO_AWESOME, null, tint = MaterialTheme.colorScheme.primary)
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
                            AppVectorIcon(AppIcon.PLAY, contentDescription = "Reproducir")
                        }
                        if (!sp.isBuiltIn) {
                            IconButton(onClick = { onEditSmartPlaylist(sp) }) {
                                AppVectorIcon(AppIcon.EDIT, contentDescription = "Editar")
                            }
                            IconButton(onClick = { onDeleteSmartPlaylist(sp) }) {
                                AppVectorIcon(AppIcon.DELETE, contentDescription = "Eliminar")
                            }
                        }
                    }
                }
            }
        }

        item(key = "manual_header", contentType = "header") {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Playlists Manuales",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (playlists.isEmpty()) {
            item(key = "manual_empty", contentType = "empty") {
                Text(
                    text = "Aún no tienes playlists manuales. Pulsa 'Manual' para crear una.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        } else {
            items(playlists, key = { it.id }, contentType = { "manual_playlist_card" }) { pl ->
                val plSongs by libraryViewModel.observePlaylistSongs(pl.id)
                    .collectAsStateWithLifecycle(initialValue = emptyList())
                val mosaicUris = remember(plSongs) {
                    val byAlbum = plSongs.distinctBy { it.album.ifBlank { it.uri } }.map { it.uri }
                    if (byAlbum.size >= 4) byAlbum.take(4) else plSongs.map { it.uri }.distinct().take(4)
                }
                val sharedMod = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                    with(sharedTransitionScope) {
                        Modifier.sharedElement(
                            state = rememberSharedContentState(key = "playlist_art_${pl.id}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ ->
                                spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                            }
                        )
                    }
                } else Modifier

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
                        PlaylistCardThumbnail(
                            customCoverFilePath = pl.coverImagePath,
                            artworkUris = mosaicUris,
                            contentDescription = pl.name,
                            size = 54.dp,
                            seed = pl.name,
                            fallbackIcon = AppIcon.PLAYLIST,
                            modifier = sharedMod
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (pl.isMixed) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = if (pl.autoMixEnabled) "MIX • AUTO" else "MIX",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (pl.description.isNotBlank()) "${pl.songCount} canciones • ${pl.description}" else "${pl.songCount} canciones",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        var plMenuExpanded by remember(pl.id) { mutableStateOf(false) }
                        IconButton(onClick = { renamingTarget = pl }) {
                            AppVectorIcon(AppIcon.EDIT, contentDescription = "Renombrar playlist")
                        }
                        Box {
                            IconButton(
                                onClick = { plMenuExpanded = true },
                                modifier = Modifier.testTag("playlist_card_menu_${pl.id}")
                            ) {
                                AppVectorIcon(AppIcon.MORE_VERT, contentDescription = "Opciones de playlist")
                            }
                            DropdownMenu(
                                expanded = plMenuExpanded,
                                onDismissRequest = { plMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Quitar canciones de la app") },
                                    leadingIcon = { AppVectorIcon(AppIcon.VISIBILITY_OFF, null, size = 20.dp) },
                                    enabled = pl.songCount > 0,
                                    onClick = {
                                        plMenuExpanded = false
                                        onHidePlaylistSongs(pl)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Eliminar archivos de la lista", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        AppVectorIcon(AppIcon.DELETE, null, tint = MaterialTheme.colorScheme.error, size = 20.dp)
                                    },
                                    enabled = pl.songCount > 0,
                                    onClick = {
                                        plMenuExpanded = false
                                        onDeletePlaylistFiles(pl)
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Quitar playlist") },
                                    leadingIcon = { AppVectorIcon(AppIcon.CLOSE, null, size = 20.dp) },
                                    onClick = {
                                        plMenuExpanded = false
                                        onDeletePlaylist(pl)
                                    }
                                )
                            }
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
