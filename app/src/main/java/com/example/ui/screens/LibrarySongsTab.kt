package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.rememberRestorableLazyGridState
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.CommunityRatingFilter
import com.example.model.GenreSummary
import com.example.model.OnlineMatchCandidate
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingLookup
import com.example.model.OnlineRatingSettings
import com.example.model.RatingFilter
import com.example.model.RatingLookup
import com.example.model.Song
import com.example.model.ViewMode
import com.example.data.coil.ArtworkCacheEngine
import com.example.ui.components.AlphabetFastScroller
import com.example.ui.components.ArtworkGridIdlePreloader
import com.example.ui.components.ArtworkListIdlePreloader
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.ManualOnlineMatchDialog
import com.example.ui.components.OnlineCommunityBadge
import com.example.ui.components.SongArtwork
import com.example.ui.components.SongListRow
import com.example.ui.components.SongRatingBadge
import com.example.ui.components.SongTechnicalInfoDialog
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.LocalUserSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Pestaña Canciones de Biblioteca (extraída de LibraryScreen para reducir recomposiciones y tamaño).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongsTabContent(
    pagedSongs: LazyPagingItems<Song>,
    alphaIndexData: AlphaIndexData,
    onRequestAlphaIndex: () -> Unit,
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
                Text("Aleatorio", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onRescan,
                modifier = Modifier.weight(1f).testTag("rescan_button")
            ) {
                AppVectorIcon(AppIcon.REFRESH, contentDescription = null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reescanear", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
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
                        label = { Text(filter.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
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
                        label = { Text(filter.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("community_filter_${filter.key}_chip")
                    )
                }
            }
        }

        val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            val safeCols = gridColumns.coerceAtLeast(2)
            val cardDecodePx = remember(maxWidth, safeCols, density.density) {
                val usableDp = (maxWidth - 24.dp - 10.dp * (safeCols - 1)).coerceAtLeast(80.dp)
                val cardDp = (usableDp / safeCols) - 16.dp
                ArtworkCacheEngine.normalizeBucketPx(with(density) { cardDp.toPx().roundToInt() })
            }
            val listRowDecodePx = remember(settings.coverSize, density.density) {
                ArtworkCacheEngine.normalizeBucketPx(with(density) { settings.coverSize.listDp.dp.toPx().roundToInt() })
            }

            if (viewMode == ViewMode.LIST) {
                val isListScrolling = listState.isScrollInProgress
                ArtworkListIdlePreloader(
                    listState = listState,
                    itemCount = pagedSongs.itemCount,
                    decodePx = listRowDecodePx,
                    headerOffset = headerOffset,
                    windowMargin = 12,
                    uriProvider = { idx -> pagedSongs.itemSnapshotList.items.getOrNull(idx)?.uri }
                )
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = bottomClearance),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (hasRecentStrip) {
                        item(key = "recent_strip", contentType = "recent_strip") {
                            RecentlyPlayedStrip(
                                songs = recentlyPlayed.take(12),
                                isScrolling = isListScrolling,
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
                            songRating = if (isListScrolling) 0f else ratingLookup.ratingFor(song),
                            onRateSong = { onRateSong(song) },
                            communityRating = if (isListScrolling) null else onlineRatingLookup.forSong(song)?.bestCommunityRating()
                        )
                    }
                }
            } else {
                val isGridScrolling = gridState.isScrollInProgress
                ArtworkGridIdlePreloader(
                    gridState = gridState,
                    itemCount = pagedSongs.itemCount,
                    decodePx = cardDecodePx,
                    windowMargin = 12,
                    uriProvider = { idx -> pagedSongs.itemSnapshotList.items.getOrNull(idx)?.uri }
                )
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(safeCols),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottomClearance),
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
                                        targetDecodePx = cardDecodePx,
                                        seed = song.album.ifBlank { song.title },
                                        fallbackIcon = AppIcon.MUSIC_NOTE,
                                        isScrolling = isGridScrolling,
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
                                            IconButton(onClick = { cardMenuExpanded = true }) {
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
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (!isGridScrolling && (canTechInfo || canRatings || canRatingsOnline)) {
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
                letters = alphaIndexData.letters,
                itemCount = pagedSongs.itemCount,
                mode = settings.alphaIndexMode,
                isScrollInProgress = if (viewMode == ViewMode.LIST) listState.isScrollInProgress else gridState.isScrollInProgress,
                firstVisibleItemIndex = if (viewMode == ViewMode.LIST) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = if (viewMode == ViewMode.LIST) listState.firstVisibleItemScrollOffset else gridState.firstVisibleItemScrollOffset,
                viewportItemsEstimate = if (viewMode == ViewMode.LIST) 9 else safeCols * 3,
                onRequestIndex = onRequestAlphaIndex,
                onLetterSelected = { letter ->
                    val rawIdx = alphaIndexData.offsets[letter] ?: return@AlphabetFastScroller
                    val maxItem = (pagedSongs.itemCount - 1).coerceAtLeast(0)
                    val clampedIdx = rawIdx.coerceIn(0, maxItem)
                    scope.launch {
                        if (viewMode == ViewMode.LIST) {
                            listState.scrollToItem(clampedIdx + headerOffset)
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
    isScrolling: Boolean,
    onPlayIndex: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = "Reproducidas recientemente",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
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
                            targetDecodePx = 260,
                            seed = song.album.ifBlank { song.title },
                            fallbackIcon = AppIcon.MUSIC_NOTE,
                            isScrolling = isScrolling,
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
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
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
                    label = {
                        Text(
                            text = "${genre.genreName} (${genre.trackCount})",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("genre_chip_${genre.genreName}")
                )
            }
        }
    }
}
