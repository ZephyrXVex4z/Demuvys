package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.rememberRestorableLazyGridState
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.model.AlbumSummary
import com.example.model.AlphaIndexMode
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.ArtistSummary
import com.example.model.CollectionCommunitySort
import com.example.model.OnlineRatingLookup
import com.example.data.coil.ArtworkCacheEngine
import com.example.ui.components.AlphabetFastScroller
import com.example.ui.components.ArtworkGridIdlePreloader
import com.example.ui.components.ArtworkListIdlePreloader
import com.example.ui.components.OnlineCommunityBadge
import com.example.ui.components.SongArtwork
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.LocalUserSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Pestañas Álbumes y Artistas de Biblioteca (extraídas de LibraryScreen para mejorar rendimiento y modularidad).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun AlbumsGridOrList(
    albums: List<AlbumSummary>,
    gridColumns: Int,
    canRatingsOnline: Boolean,
    onlineRatingLookup: OnlineRatingLookup,
    collectionSort: CollectionCommunitySort,
    scrollToTopTrigger: Int = 0,
    memoryKey: String = "library/albums",
    emptyMessage: String = "No hay álbumes disponibles (los Sencillos se muestran en su propia pestaña).",
    stripEpSuffix: Boolean = false,
    onCollectionSortChange: (CollectionCommunitySort) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onAlbumClick: (AlbumSummary) -> Unit,
    onMoveToEp: ((AlbumSummary) -> Unit)? = null,
    onRemoveFromEp: ((AlbumSummary) -> Unit)? = null,
    onHideAlbum: (AlbumSummary) -> Unit,
    onDeleteAlbumFiles: (AlbumSummary) -> Unit
) {
    val settings = LocalUserSettings.current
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
                        label = { Text(opt.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("albums_sort_${opt.key}_chip")
                    )
                }
            }
        }
        if (albums.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = emptyMessage,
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
            screenKey = memoryKey,
            itemCount = albums.size,
            findIndexByKey = { key -> albums.indexOfFirst { it.albumName == key }.takeIf { it >= 0 } }
        )
        LaunchedEffect(scrollToTopTrigger) {
            if (scrollToTopTrigger > 0) {
                scrollToTopAndClearMemory(gridState, memoryStore, memoryKey, animLevel != AnimationLevel.OFF)
            }
        }
        val scope = rememberCoroutineScope()
        var alphaRequested by remember(settings.alphaIndexMode) {
            mutableStateOf(settings.alphaIndexMode == AlphaIndexMode.ALWAYS)
        }
        val alphaData = rememberLazyAlphaIndex(
            items = albums,
            requested = alphaRequested,
            nameSelector = { it.albumName }
        )
        val isGridScrolling = gridState.isScrollInProgress
        val safeCols = gridColumns.coerceAtLeast(2)

        val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            val cardDecodePx = remember(maxWidth, safeCols, density.density) {
                val usableDp = (maxWidth - 24.dp - 12.dp * (safeCols - 1)).coerceAtLeast(80.dp)
                val cardDp = (usableDp / safeCols) - 16.dp
                ArtworkCacheEngine.normalizeBucketPx(with(density) { cardDp.toPx().roundToInt() })
            }
            ArtworkGridIdlePreloader(
                gridState = gridState,
                itemCount = albums.size,
                decodePx = cardDecodePx,
                windowMargin = 12,
                uriProvider = { idx -> albums.getOrNull(idx)?.representativeUri }
            )

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(safeCols),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = bottomClearance),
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
                    val albumCommunity = if (!isGridScrolling && canRatingsOnline) {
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
                                targetDecodePx = cardDecodePx,
                                seed = album.albumName,
                                fallbackIcon = AppIcon.ALBUM,
                                isScrolling = isGridScrolling,
                                modifier = sharedMod
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val shownTitle = album.displayTitle(stripEpSuffix)
                                val shownArtist = album.displayArtist()
                                val isEp = album.releaseType == com.example.model.ReleaseType.EP
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = shownTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isEp) "EP · $shownArtist • ${album.trackCount} pistas"
                                        else "$shownArtist • ${album.trackCount} pistas",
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
                                    IconButton(onClick = { albumMenuExpanded = true }) {
                                        AppVectorIcon(
                                            icon = AppIcon.MORE_VERT,
                                            contentDescription = "Opciones de $shownTitle",
                                            size = 18.dp
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = albumMenuExpanded,
                                        onDismissRequest = { albumMenuExpanded = false }
                                    ) {
                                        if (isEp && onRemoveFromEp != null) {
                                            DropdownMenuItem(
                                                text = { Text("Quitar de EP") },
                                                leadingIcon = { AppVectorIcon(AppIcon.ALBUM, null, size = 20.dp) },
                                                onClick = {
                                                    albumMenuExpanded = false
                                                    onRemoveFromEp(album)
                                                }
                                            )
                                        } else if (!isEp && onMoveToEp != null) {
                                            DropdownMenuItem(
                                                text = { Text("Mover a EP") },
                                                leadingIcon = { AppVectorIcon(AppIcon.ALBUM, null, size = 20.dp) },
                                                onClick = {
                                                    albumMenuExpanded = false
                                                    onMoveToEp(album)
                                                }
                                            )
                                        }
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
                letters = alphaData.letters,
                itemCount = albums.size,
                mode = settings.alphaIndexMode,
                isScrollInProgress = isGridScrolling,
                firstVisibleItemIndex = gridState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset,
                viewportItemsEstimate = safeCols * 3,
                onRequestIndex = { alphaRequested = true },
                onLetterSelected = { letter ->
                    val idx = alphaData.offsets[letter] ?: return@AlphabetFastScroller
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
internal fun ArtistsList(
    artists: List<ArtistSummary>,
    canRatingsOnline: Boolean,
    onlineRatingLookup: OnlineRatingLookup,
    collectionSort: CollectionCommunitySort,
    scrollToTopTrigger: Int = 0,
    onCollectionSortChange: (CollectionCommunitySort) -> Unit,
    onArtistClick: (ArtistSummary) -> Unit
) {
    val settings = LocalUserSettings.current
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
                        label = { Text(opt.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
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
        var alphaRequested by remember(settings.alphaIndexMode) {
            mutableStateOf(settings.alphaIndexMode == AlphaIndexMode.ALWAYS)
        }
        val alphaData = rememberLazyAlphaIndex(
            items = artists,
            requested = alphaRequested,
            nameSelector = { it.artistName }
        )
        val isListScrolling = listState.isScrollInProgress

        val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
        val artistDensity = LocalDensity.current
        val artistDecodePx = remember(artistDensity.density) {
            ArtworkCacheEngine.normalizeBucketPx(with(artistDensity) { 52.dp.toPx().roundToInt() })
        }
        ArtworkListIdlePreloader(
            listState = listState,
            itemCount = artists.size,
            decodePx = artistDecodePx,
            windowMargin = 12,
            uriProvider = { idx -> artists.getOrNull(idx)?.representativeUri }
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = bottomClearance),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = artists,
                    key = { it.artistName },
                    contentType = { "artist_row" }
                ) { artist ->
                    val artistCommunity = if (!isListScrolling && canRatingsOnline) {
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
                                fallbackIcon = AppIcon.ARTIST,
                                isScrolling = isListScrolling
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
                letters = alphaData.letters,
                itemCount = artists.size,
                mode = settings.alphaIndexMode,
                isScrollInProgress = isListScrolling,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                viewportItemsEstimate = 9,
                onRequestIndex = { alphaRequested = true },
                onLetterSelected = { letter ->
                    val idx = alphaData.offsets[letter] ?: return@AlphabetFastScroller
                    scope.launch { listState.scrollToItem(idx) }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp, bottom = LocalBottomOverlayPadding.current + 8.dp)
            )
        }
    }
}
