package com.example.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.data.coil.AlbumThemePalette
import com.example.experience.CapabilityIds
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.AppThemeMode
import com.example.model.DetailCoverStyle
import com.example.model.DetailSortOption
import com.example.model.EffectsLevel
import com.example.model.FontZone
import com.example.model.OnlineRatingLookup
import com.example.model.RatingKeyHelper
import com.example.model.RatingLookup
import com.example.model.Song
import com.example.model.UiMemoryMode
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalFontResolver
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalTypographyConfig
import com.example.ui.theme.LocalUserSettings
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Grupo de pistas por disco para álbumes multidisco.
 */
data class DiscTrackGroup(
    val discNumber: Int,
    val label: String,
    val tracks: List<Song>
)

/**
 * Formatea la duración total en estilo Metrolist ("1 h 21 min", "42 min", "< 1 min").
 */
fun formatCollectionDuration(totalMs: Long): String {
    val safeMs = totalMs.coerceAtLeast(0L)
    if (safeMs == 0L) return "0 min"
    val totalMinutes = (safeMs / 60_000L).toInt()
    if (totalMinutes <= 0) return "< 1 min"
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours > 0 && mins > 0 -> "$hours h $mins min"
        hours > 0 -> "$hours h"
        else -> "$mins min"
    }
}

/**
 * Construye la línea estadística Metrolist: "Año • N canciones • X h Y min".
 */
fun buildDetailStatsLine(
    year: Int? = null,
    songCount: Int,
    totalDurationMs: Long,
    prefix: String? = null
): String {
    val parts = mutableListOf<String>()
    if (!prefix.isNullOrBlank()) parts += prefix
    if (year != null && year > 0) parts += year.toString()
    parts += if (songCount == 1) "1 canción" else "$songCount canciones"
    parts += formatCollectionDuration(totalDurationMs)
    return parts.joinToString(" • ")
}

/**
 * Formatea el badge técnico compacto para filas de detalle (ej. "FLAC 24/96", "MP3 320").
 */
fun formatCompactTrackBadge(song: Song): String {
    val fmt = song.format.uppercase().ifBlank { "AUDIO" }
    val khz = if (song.sampleRate >= 1000) {
        val k = song.sampleRate / 1000.0
        if (k % 1.0 == 0.0) k.toInt().toString() else String.format(Locale.US, "%.1f", k)
    } else ""
    return when {
        song.bitDepth > 0 && khz.isNotEmpty() -> "$fmt ${song.bitDepth}/$khz"
        song.bitrateKbps > 0 -> "$fmt ${song.bitrateKbps}"
        khz.isNotEmpty() -> "$fmt ${khz}k"
        else -> fmt
    }
}

/**
 * Agrupa canciones por disco cuando el álbum tiene múltiples discos (>1 disco distinto o discNumber > 1).
 */
fun groupAlbumTracksByDisc(songs: List<Song>): List<DiscTrackGroup> {
    if (songs.isEmpty()) return emptyList()
    val distinctDiscs = songs.map { it.discNumber.coerceAtLeast(1) }.distinct()
    if (distinctDiscs.size <= 1 && distinctDiscs.firstOrNull() == 1) {
        return listOf(DiscTrackGroup(discNumber = 1, label = "", tracks = songs))
    }
    return songs
        .groupBy { it.discNumber.coerceAtLeast(1) }
        .entries
        .sortedBy { it.key }
        .map { (disc, list) ->
            DiscTrackGroup(
                discNumber = disc,
                label = "Disco $disc",
                tracks = list
            )
        }
}

/**
 * Ordena las canciones según la opción activa del detalle.
 */
fun sortDetailSongs(
    songs: List<Song>,
    sortOption: DetailSortOption,
    preserveDefaultOrder: Boolean,
    ratingLookup: RatingLookup = RatingLookup.EMPTY,
    onlineRatingLookup: OnlineRatingLookup = OnlineRatingLookup.EMPTY
): List<Song> {
    if (songs.size <= 1) return songs
    return when (sortOption) {
        DetailSortOption.ALBUM_ORDER -> if (preserveDefaultOrder) {
            songs
        } else {
            songs.sortedWith(
                compareBy<Song>(
                    { it.discNumber.coerceAtLeast(1) },
                    { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE },
                    { it.title.lowercase() }
                )
            )
        }
        DetailSortOption.TITLE -> songs.sortedBy { it.title.lowercase() }
        DetailSortOption.ARTIST -> songs.sortedWith(
            compareBy<Song>(
                { it.artist.lowercase() },
                { it.album.lowercase() },
                { it.discNumber },
                { it.trackNumber }
            )
        )
        DetailSortOption.DURATION -> songs.sortedByDescending { it.durationMs }
        DetailSortOption.DATE_ADDED -> songs.sortedByDescending { it.dateAdded }
        DetailSortOption.RATING_DESC -> songs.sortedWith(
            compareByDescending<Song> { ratingLookup.ratingFor(it) }
                .thenByDescending { it.playCount }
                .thenBy { it.title.lowercase() }
        )
        DetailSortOption.COMMUNITY_RATING_DESC -> songs.sortedWith(
            compareByDescending<Song> { onlineRatingLookup.communityRatingForSong(it) }
                .thenByDescending { onlineRatingLookup.popularityForSong(it) }
                .thenBy { it.title.lowercase() }
        )
    }
}

/**
 * Configuración de cabecera y capacidades para la pantalla de detalle reutilizable estilo Metrolist
 * (compartida entre Álbum, Playlist, Playlist Inteligente, Artista, Género y Carpeta).
 */
data class MediaDetailHeaderConfig(
    val title: String,
    val primarySubtitle: String? = null,
    val isPrimarySubtitleClickable: Boolean = false,
    val statsLine: String,
    val description: String = "",
    val genreTags: List<String> = emptyList(),
    val artworkUris: List<String>,
    val customCoverFilePath: String? = null,
    val paletteSeedUri: String? = null,
    val fallbackIcon: AppIcon = AppIcon.ALBUM,
    val sharedArtModifier: Modifier = Modifier,
    val showTrackNumberOrThumbToggle: Boolean = true,
    val defaultShowThumbnails: Boolean = false,
    val alwaysShowArtistInRows: Boolean = true,
    val albumArtistToCompare: String? = null,
    val enableMultiDiscGrouping: Boolean = false,
    val preserveManualOrderOnDefaultSort: Boolean = false,
    val defaultSortLabel: String = "Orden del álbum",
    val isPlaylistEditable: Boolean = false
)

/**
 * Pantalla de detalle estilo Metrolist reutilizable con:
 * - Cabecera colapsable con parallax y Shared Element Transition
 * - Fondo degradado sutil desde la paleta de portada adaptado a Claro / Oscuro / AMOLED
 * - Fila de acciones (Reproducir, Aleatorio, Añadir a la cola, Favorito)
 * - Barra superior translúcida al hacer scroll + menú ⋮ completo
 * - Lista con número de pista o miniatura, agrupación multidisco, badge Hi-Res configurable
 * - Reordenar por arrastre y deslizar para quitar con Deshacer en playlists manuales
 * - Chip flotante de ordenamiento y FAB de búsqueda dentro del detalle
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaDetailScaffold(
    config: MediaDetailHeaderConfig,
    songs: List<Song>,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onBack: () -> Unit,
    onPlayAll: (List<Song>) -> Unit,
    onShuffleAll: (List<Song>) -> Unit,
    onPlayNextCollection: (List<Song>) -> Unit,
    onAddCollectionToQueue: (List<Song>) -> Unit,
    onAddCollectionToPlaylist: (List<Song>) -> Unit,
    onToggleCollectionFavorite: (List<Song>) -> Unit,
    onPrimarySubtitleClick: (() -> Unit)? = null,
    onGenreClick: ((String) -> Unit)? = null,
    onPlaySongAt: (List<Song>, Int) -> Unit,
    onLongClickSong: (Song) -> Unit,
    onToggleSongSingle: (Song) -> Unit,
    onToggleSongFavorite: (Song) -> Unit,
    onPlaySongNext: (Song) -> Unit,
    onAddSongToQueue: (Song) -> Unit,
    onAddSongToPlaylist: (Song) -> Unit,
    onEditSongMetadata: ((Song) -> Unit)? = null,
    onBatchEditCollectionMetadata: (() -> Unit)? = null,
    onHideSong: ((Song) -> Unit)? = null,
    onDeleteSongFile: ((Song) -> Unit)? = null,
    onHideCollection: ((List<Song>) -> Unit)? = null,
    onDeleteCollectionFiles: ((List<Song>) -> Unit)? = null,
    // Acciones específicas de Playlist editable
    onEditPlaylistDetails: (() -> Unit)? = null,
    onChangePlaylistCover: (() -> Unit)? = null,
    onClearPlaylistCover: (() -> Unit)? = null,
    onDuplicatePlaylist: (() -> Unit)? = null,
    onReorderPlaylist: ((List<Long>) -> Unit)? = null,
    onRemoveSongFromPlaylist: ((song: Song, originalIndex: Int) -> Unit)? = null,
    onRestoreSongToPlaylist: ((song: Song, originalIndex: Int) -> Unit)? = null,
    ratingLookup: RatingLookup = RatingLookup.EMPTY,
    onlineRatingLookup: OnlineRatingLookup = OnlineRatingLookup.EMPTY,
    onRateSong: ((Song) -> Unit)? = null,
    showCollectionRatingHeader: Boolean = false,
    detailMemoryKey: String? = null,
    modifier: Modifier = Modifier,
    extraHeaderContent: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val settings = LocalUserSettings.current
    val caps = LocalCapabilities.current
    val animLevel = LocalAnimationLevel.current
    val fxLevel = LocalEffectsLevel.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canEditMeta = caps.isEnabled(CapabilityIds.METADATA_EDITOR)
    val canSingles = caps.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
    val canRatings = caps.isEnabled(CapabilityIds.RATINGS_CORE)
    val canRatingsAdvanced = caps.isEnabled(CapabilityIds.RATINGS_ADVANCED)
    val canRatingsOnline = caps.isEnabled(CapabilityIds.RATINGS_ONLINE)
    val animationsActive = animLevel != AnimationLevel.OFF && fxLevel != EffectsLevel.OFF
    val isCompactCover = settings.detailCoverStyle == DetailCoverStyle.COMPACT

    // Gestos atrás predictivos
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = true) { progress ->
        try {
            progress.collect { ev -> backProgress = ev.progress }
            backProgress = 0f
            onBack()
        } catch (e: CancellationException) {
            backProgress = 0f
            throw e
        }
    }

    // Extracción de paleta para fondo degradado sutil
    var palette by remember(config.customCoverFilePath, config.paletteSeedUri) {
        mutableStateOf<AlbumThemePalette?>(null)
    }
    LaunchedEffect(config.customCoverFilePath, config.paletteSeedUri, fxLevel) {
        if (fxLevel == EffectsLevel.OFF) {
            palette = null
        } else {
            palette = extractDetailPalette(context, config.customCoverFilePath, config.paletteSeedUri)
        }
    }

    val surfaceBase = when (settings.themeMode) {
        AppThemeMode.AMOLED -> Color.Black
        else -> MaterialTheme.colorScheme.surface
    }
    val targetTopTint = remember(palette, settings.themeMode, surfaceBase) {
        val p = palette
        if (p == null) {
            when (settings.themeMode) {
                AppThemeMode.AMOLED -> lerp(Color.Black, Color(0xFF141824), 0.7f)
                AppThemeMode.DARK -> lerp(surfaceBase, Color(0xFF1A2233), 0.5f)
                else -> lerp(surfaceBase, Color(0xFFE6ECF8), 0.5f)
            }
        } else {
            when (settings.themeMode) {
                AppThemeMode.LIGHT -> lerp(surfaceBase, p.lightMuted, 0.55f).let { lerp(it, p.primary, 0.14f) }
                AppThemeMode.AMOLED -> lerp(Color.Black, p.darkMuted, 0.42f)
                AppThemeMode.DARK, AppThemeMode.AUTO -> lerp(surfaceBase, p.darkMuted, 0.58f).let { lerp(it, p.primary, 0.14f) }
            }
        }
    }
    val animatedTopTint by animateColorAsState(
        targetValue = targetTopTint,
        animationSpec = if (animationsActive) tween(360) else snap(),
        label = "detail_bg_top_tint"
    )
    val animatedMidTint by animateColorAsState(
        targetValue = lerp(surfaceBase, targetTopTint, 0.35f),
        animationSpec = if (animationsActive) tween(360) else snap(),
        label = "detail_bg_mid_tint"
    )

    val memoryStore = LocalUiMemoryStore.current
    val memoryEnabled = memoryStore != null && memoryStore.mode != UiMemoryMode.OFF && !detailMemoryKey.isNullOrBlank()
    val initialDetailMem = remember(detailMemoryKey, memoryStore, memoryEnabled) {
        if (memoryEnabled && detailMemoryKey != null) memoryStore?.getDetailMemory(detailMemoryKey) else null
    }

    // Estado interno de búsqueda, ordenamiento, vista pista/miniatura y diálogos
    var sortOption by remember(detailMemoryKey) {
        mutableStateOf(
            initialDetailMem?.sortKey?.let { key -> DetailSortOption.entries.find { it.key == key } }
                ?: DetailSortOption.ALBUM_ORDER
        )
    }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSearchField by remember(detailMemoryKey) {
        mutableStateOf(initialDetailMem?.searchVisible == true)
    }
    var searchFilter by remember(detailMemoryKey) {
        mutableStateOf(initialDetailMem?.searchQuery.orEmpty())
    }
    var showTrackThumbnails by remember(detailMemoryKey, config.defaultShowThumbnails) {
        mutableStateOf(initialDetailMem?.showThumbnails ?: config.defaultShowThumbnails)
    }
    var showTopMenu by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var songForTechInfo by remember { mutableStateOf<Song?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(memoryEnabled, detailMemoryKey, sortOption, showSearchField, searchFilter, showTrackThumbnails) {
        val key = detailMemoryKey ?: return@LaunchedEffect
        if (!memoryEnabled || memoryStore == null) return@LaunchedEffect
        memoryStore.updateDetailMemory(key) {
            it.copy(
                sortKey = sortOption.key,
                searchVisible = showSearchField,
                searchQuery = searchFilter,
                showThumbnails = showTrackThumbnails
            )
        }
    }

    // Lista mutable local para drag-and-drop instantáneo a 60fps en playlists editables
    val localOrderedSongs = remember { mutableStateListOf<Song>() }
    var draggedIndex by remember { mutableIntStateOf(-1) }
    var dragAccumulatedY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(songs) {
        if (draggedIndex == -1) {
            localOrderedSongs.clear()
            localOrderedSongs.addAll(songs)
        }
    }

    val workingSongs = if (config.isPlaylistEditable && localOrderedSongs.isNotEmpty()) {
        localOrderedSongs.toList()
    } else {
        songs
    }

    val sortedSongs = remember(workingSongs, sortOption, config.preserveManualOrderOnDefaultSort, ratingLookup, onlineRatingLookup) {
        sortDetailSongs(
            songs = workingSongs,
            sortOption = sortOption,
            preserveDefaultOrder = config.preserveManualOrderOnDefaultSort,
            ratingLookup = ratingLookup,
            onlineRatingLookup = onlineRatingLookup
        )
    }

    val displayedSongs = remember(sortedSongs, searchFilter) {
        val q = searchFilter.trim()
        if (q.isEmpty()) sortedSongs
        else sortedSongs.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }
    }

    val canDragReorder = config.isPlaylistEditable &&
        onReorderPlaylist != null &&
        sortOption == DetailSortOption.ALBUM_ORDER &&
        searchFilter.isBlank() &&
        !selectionMode &&
        displayedSongs.size > 1

    val allFavorites = remember(songs) {
        songs.isNotEmpty() && songs.all { it.isFavorite }
    }

    val discGroups = remember(displayedSongs, config.enableMultiDiscGrouping, sortOption, searchFilter) {
        if (config.enableMultiDiscGrouping &&
            sortOption == DetailSortOption.ALBUM_ORDER &&
            searchFilter.isBlank()
        ) {
            groupAlbumTracksByDisc(displayedSongs)
        } else {
            emptyList()
        }
    }
    val useDiscSections = discGroups.size > 1 || (discGroups.size == 1 && discGroups[0].label.isNotEmpty())

    val flatItemKeys = remember(displayedSongs, useDiscSections, discGroups) {
        buildList {
            add("detail_hero_header")
            if (displayedSongs.isEmpty()) {
                add("detail_empty")
            } else if (useDiscSections) {
                discGroups.forEach { group ->
                    if (group.label.isNotBlank()) add("disc_header_${group.discNumber}")
                    group.tracks.forEach { add(it.id.toString()) }
                }
            } else {
                displayedSongs.forEach { add(it.id.toString()) }
            }
        }
    }

    val listState = if (!detailMemoryKey.isNullOrBlank()) {
        rememberRestorableLazyListState(
            screenKey = detailMemoryKey,
            itemCount = flatItemKeys.size,
            findIndexByKey = { key -> flatItemKeys.indexOf(key).takeIf { it >= 0 } }
        )
    } else {
        rememberLazyListState()
    }
    val headerScrollCollapseThreshold = if (isCompactCover) 140 else 320
    val showTopTitle by remember(headerScrollCollapseThreshold) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > headerScrollCollapseThreshold
        }
    }
    val topBarBgAlpha by remember {
        derivedStateOf {
            when {
                listState.firstVisibleItemIndex > 0 -> 0.94f
                else -> (listState.firstVisibleItemScrollOffset / 240f).coerceIn(0f, 0.94f)
            }
        }
    }
    val topTitleAlpha by animateFloatAsState(
        targetValue = if (showTopTitle) 1f else 0f,
        animationSpec = if (animationsActive) tween(180) else snap(),
        label = "detail_topbar_title_alpha"
    )

    val backScale = (1f - backProgress * 0.05f).coerceIn(0.93f, 1f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = backScale
                scaleY = backScale
                translationX = backProgress * 26f
            }
            .background(
                Brush.verticalGradient(
                    0.0f to animatedTopTint,
                    0.42f to animatedMidTint,
                    0.82f to surfaceBase,
                    1.0f to surfaceBase
                )
            )
    ) {
        val isWideViewport = maxWidth >= 560.dp
        val bottomOverlay = LocalBottomOverlayPadding.current
        val floatingBottomClearance = maxOf(if (isWideViewport) 96.dp else 14.dp, bottomOverlay + 8.dp)
        val listBottomPadding = maxOf(if (isWideViewport) 172.dp else 104.dp, bottomOverlay + 24.dp)
        val detailHazeState = rememberHazeState()

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 60.dp, bottom = listBottomPadding),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = detailHazeState, zIndex = 0f)
        ) {
            // 1. Cabecera Hero estilo Metrolist con parallax y resize al hacer scroll
            item(key = "detail_hero_header", contentType = "detail_hero") {
                val heroParallaxMod = if (!animationsActive) {
                    Modifier
                } else {
                    Modifier.graphicsLayer {
                        if (listState.firstVisibleItemIndex == 0) {
                            val offset = listState.firstVisibleItemScrollOffset.toFloat()
                            translationY = offset * 0.28f
                            val factor = (1f - (offset / 900f)).coerceIn(0.84f, 1f)
                            scaleX = factor
                            scaleY = factor
                            alpha = (1f - (offset / 760f)).coerceIn(0.35f, 1f)
                        }
                    }
                }

                Column(
                    horizontalAlignment = if (isCompactCover) Alignment.Start else Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .widthIn(max = 640.dp)
                ) {
                    if (isCompactCover) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        ) {
                            HeroArtworkFrame(
                                config = config,
                                onChangePlaylistCover = onChangePlaylistCover,
                                modifier = heroParallaxMod
                                    .size(136.dp)
                                    .shadow(
                                        elevation = 14.dp,
                                        shape = RoundedCornerShape(18.dp),
                                        ambientColor = Color.Black.copy(alpha = 0.35f),
                                        spotColor = Color.Black.copy(alpha = 0.35f)
                                    )
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = config.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                PrimaryArtistSubtitle(
                                    text = config.primarySubtitle,
                                    clickable = config.isPrimarySubtitleClickable && onPrimarySubtitleClick != null,
                                    centered = false,
                                    onClick = onPrimarySubtitleClick
                                )
                                Text(
                                    text = config.statsLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                        HeroArtworkFrame(
                            config = config,
                            onChangePlaylistCover = onChangePlaylistCover,
                            modifier = heroParallaxMod
                                .fillMaxWidth(0.76f)
                                .widthIn(max = 310.dp)
                                .aspectRatio(1f)
                                .shadow(
                                    elevation = 20.dp,
                                    shape = RoundedCornerShape(24.dp),
                                    ambientColor = Color.Black.copy(alpha = 0.38f),
                                    spotColor = Color.Black.copy(alpha = 0.38f)
                                )
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Text(
                            text = config.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        PrimaryArtistSubtitle(
                            text = config.primarySubtitle,
                            clickable = config.isPrimarySubtitleClickable && onPrimarySubtitleClick != null,
                            centered = true,
                            onClick = onPrimarySubtitleClick
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = config.statsLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }

                    if (config.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = config.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (isCompactCover) TextAlign.Start else TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (canRatings && showCollectionRatingHeader) {
                        val ratingSummary = remember(songs, ratingLookup) {
                            ratingLookup.summarizeCollection(songs)
                        }
                        if (ratingSummary.hasRatings) {
                            Spacer(modifier = Modifier.height(8.dp))
                            CollectionRatingHeaderPill(summary = ratingSummary)
                        }
                    }

                    if (config.genreTags.isNotEmpty() && onGenreClick != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(
                                6.dp,
                                if (isCompactCover) Alignment.Start else Alignment.CenterHorizontally
                            ),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            config.genreTags.take(3).forEach { genre ->
                                AssistChip(
                                    onClick = { onGenreClick(genre) },
                                    leadingIcon = {
                                        AppVectorIcon(
                                            AppIcon.TAG,
                                            contentDescription = null,
                                            size = 14.dp
                                        )
                                    },
                                    label = { Text(genre, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("detail_genre_chip_$genre")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Fila de acciones Metrolist: Reproducir, Aleatorio, Añadir a la cola, Favorito
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            enabled = displayedSongs.isNotEmpty(),
                            onClick = {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onPlayAll(displayedSongs)
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("detail_play_button")
                        ) {
                            AppVectorIcon(AppIcon.PLAY, contentDescription = null, size = 20.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reproducir", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        FilledTonalButton(
                            enabled = displayedSongs.isNotEmpty(),
                            onClick = {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onShuffleAll(displayedSongs)
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("detail_shuffle_button")
                        ) {
                            AppVectorIcon(AppIcon.SHUFFLE, contentDescription = null, size = 19.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Aleatorio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        FilledTonalIconButton(
                            enabled = displayedSongs.isNotEmpty(),
                            onClick = { onAddCollectionToQueue(displayedSongs) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("detail_queue_button")
                        ) {
                            AppVectorIcon(
                                AppIcon.QUEUE,
                                contentDescription = "Añadir a la cola"
                            )
                        }

                        FilledTonalIconButton(
                            enabled = songs.isNotEmpty(),
                            onClick = { onToggleCollectionFavorite(songs) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("detail_favorite_button")
                        ) {
                            AppVectorIcon(
                                icon = if (allFavorites) AppIcon.FAVORITE else AppIcon.FAVORITE_BORDER,
                                contentDescription = if (allFavorites) "Quitar de favoritos" else "Marcar como favorito",
                                tint = if (allFavorites) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    if (extraHeaderContent != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        extraHeaderContent()
                    }

                    // Barra de búsqueda expandible dentro del detalle
                    AnimatedVisibility(
                        visible = showSearchField,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        OutlinedTextField(
                            value = searchFilter,
                            onValueChange = { searchFilter = it },
                            placeholder = { Text("Filtrar canciones aquí...") },
                            leadingIcon = { AppVectorIcon(AppIcon.SEARCH, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = {
                                    if (searchFilter.isNotEmpty()) searchFilter = ""
                                    else showSearchField = false
                                }) {
                                    AppVectorIcon(AppIcon.CLOSE, contentDescription = "Limpiar filtro")
                                }
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .testTag("detail_search_input")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }
            }

            // 2. Estado vacío si no hay canciones o sin coincidencias de búsqueda
            if (displayedSongs.isEmpty()) {
                item(key = "detail_empty", contentType = "detail_empty") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 42.dp)
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.MUSIC_NOTE,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            size = 44.dp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (searchFilter.isNotBlank()) "Sin canciones que coincidan con '$searchFilter'." else "No hay canciones en esta lista todavía.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (useDiscSections) {
                var globalOffset = 0
                discGroups.forEach { group ->
                    val startOffset = globalOffset
                    if (group.label.isNotBlank()) {
                        item(key = "disc_header_${group.discNumber}", contentType = "disc_header") {
                            Text(
                                text = group.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                    }
                    itemsIndexed(
                        items = group.tracks,
                        key = { _, song -> song.id },
                        contentType = { _, _ -> "detail_track_row" }
                    ) { idxInDisc, song ->
                        val flatIndex = startOffset + idxInDisc
                        DetailTrackRow(
                            song = song,
                            displayIndex = if (song.trackNumber > 0) song.trackNumber else flatIndex + 1,
                            isPlayingNow = song.id == currentSongId,
                            showThumbnail = showTrackThumbnails,
                            showArtist = config.alwaysShowArtistInRows ||
                                (!config.albumArtistToCompare.isNullOrBlank() &&
                                    !song.artist.equals(config.albumArtistToCompare, ignoreCase = true)),
                            showQualityBadge = canTechInfo && settings.showQualityBadges,
                            canSingles = canSingles,
                            canEditMetadata = canEditMeta && onEditSongMetadata != null,
                            selectionMode = selectionMode,
                            isSelected = song.id in selectedIds,
                            canReorder = false,
                            isDragging = false,
                            canSwipeRemove = false,
                            animateEntrance = animationsActive,
                            staggerIndex = flatIndex,
                            onClick = { onPlaySongAt(displayedSongs, flatIndex) },
                            onLongClick = { onLongClickSong(song) },
                            onToggleSingle = { onToggleSongSingle(song) },
                            onToggleFavorite = { onToggleSongFavorite(song) },
                            onPlayNext = { onPlaySongNext(song) },
                            onAddToQueue = { onAddSongToQueue(song) },
                            onAddToPlaylist = { onAddSongToPlaylist(song) },
                            onEditMetadata = onEditSongMetadata?.let { cb -> { cb(song) } },
                            onShowInfo = { songForTechInfo = song },
                            songRating = ratingLookup.ratingFor(song),
                            communityRating = onlineRatingLookup.forSong(song)?.bestCommunityRating(),
                            onRateSong = onRateSong?.let { cb -> { cb(song) } }
                        )
                    }
                    globalOffset += group.tracks.size
                }
            } else {
                itemsIndexed(
                    items = displayedSongs,
                    key = { _, song -> song.id },
                    contentType = { _, _ -> "detail_track_row" }
                ) { idx, song ->
                    DetailTrackRow(
                        song = song,
                        displayIndex = if (config.enableMultiDiscGrouping && song.trackNumber > 0) song.trackNumber else idx + 1,
                        isPlayingNow = song.id == currentSongId,
                        showThumbnail = showTrackThumbnails,
                        showArtist = config.alwaysShowArtistInRows ||
                            (!config.albumArtistToCompare.isNullOrBlank() &&
                                !song.artist.equals(config.albumArtistToCompare, ignoreCase = true)),
                        showQualityBadge = canTechInfo && settings.showQualityBadges,
                        canSingles = canSingles,
                        canEditMetadata = canEditMeta && onEditSongMetadata != null,
                        selectionMode = selectionMode,
                        isSelected = song.id in selectedIds,
                        canReorder = canDragReorder,
                        isDragging = draggedIndex == idx,
                        dragTranslationY = if (draggedIndex == idx) dragAccumulatedY else 0f,
                        onDragStart = {
                            draggedIndex = idx
                            dragAccumulatedY = 0f
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDragDelta = { dy ->
                            dragAccumulatedY += dy
                            val rowStepPx = 152f
                            if (draggedIndex in localOrderedSongs.indices) {
                                if (dragAccumulatedY > rowStepPx && draggedIndex < localOrderedSongs.lastIndex) {
                                    val moved = localOrderedSongs.removeAt(draggedIndex)
                                    localOrderedSongs.add(draggedIndex + 1, moved)
                                    draggedIndex++
                                    dragAccumulatedY -= rowStepPx
                                } else if (dragAccumulatedY < -rowStepPx && draggedIndex > 0) {
                                    val moved = localOrderedSongs.removeAt(draggedIndex)
                                    localOrderedSongs.add(draggedIndex - 1, moved)
                                    draggedIndex--
                                    dragAccumulatedY += rowStepPx
                                }
                            }
                        },
                        onDragEnd = {
                            if (draggedIndex != -1) {
                                val ids = localOrderedSongs.map { it.id }
                                draggedIndex = -1
                                dragAccumulatedY = 0f
                                onReorderPlaylist?.invoke(ids)
                            }
                        },
                        canSwipeRemove = config.isPlaylistEditable && onRemoveSongFromPlaylist != null && !selectionMode,
                        onSwipeRemove = {
                            val originalIdx = localOrderedSongs.indexOfFirst { it.id == song.id }.takeIf { it >= 0 } ?: idx
                            if (originalIdx in localOrderedSongs.indices) {
                                localOrderedSongs.removeAt(originalIdx)
                            }
                            onRemoveSongFromPlaylist?.invoke(song, originalIdx)
                            scope.launch {
                                val res = snackbarHostState.showSnackbar(
                                    message = "Quitada '${song.title}' de la playlist",
                                    actionLabel = "Deshacer",
                                    withDismissAction = true
                                )
                                if (res == SnackbarResult.ActionPerformed) {
                                    val restoreAt = originalIdx.coerceIn(0, localOrderedSongs.size)
                                    if (localOrderedSongs.none { it.id == song.id }) {
                                        localOrderedSongs.add(restoreAt, song)
                                    }
                                    onRestoreSongToPlaylist?.invoke(song, originalIdx)
                                }
                            }
                        },
                        animateEntrance = animationsActive,
                        staggerIndex = idx,
                        onClick = { onPlaySongAt(displayedSongs, idx) },
                        onLongClick = { onLongClickSong(song) },
                        onToggleSingle = { onToggleSongSingle(song) },
                        onToggleFavorite = { onToggleSongFavorite(song) },
                        onPlayNext = { onPlaySongNext(song) },
                        onAddToQueue = { onAddSongToQueue(song) },
                        onAddToPlaylist = { onAddSongToPlaylist(song) },
                        onEditMetadata = onEditSongMetadata?.let { cb -> { cb(song) } },
                        onHideFromApp = onHideSong?.let { cb -> { cb(song) } },
                        onDeleteFile = onDeleteSongFile?.let { cb -> { cb(song) } },
                        onShowInfo = { songForTechInfo = song },
                        songRating = ratingLookup.ratingFor(song),
                        communityRating = onlineRatingLookup.forSong(song)?.bestCommunityRating(),
                        onRateSong = onRateSong?.let { cb -> { cb(song) } },
                        onRemoveFromPlaylistAction = if (config.isPlaylistEditable && onRemoveSongFromPlaylist != null) {
                            {
                                val originalIdx = localOrderedSongs.indexOfFirst { it.id == song.id }.takeIf { it >= 0 } ?: idx
                                if (originalIdx in localOrderedSongs.indices) {
                                    localOrderedSongs.removeAt(originalIdx)
                                }
                                onRemoveSongFromPlaylist(song, originalIdx)
                                scope.launch {
                                    val res = snackbarHostState.showSnackbar(
                                        message = "Quitada '${song.title}' de la playlist",
                                        actionLabel = "Deshacer",
                                        withDismissAction = true
                                    )
                                    if (res == SnackbarResult.ActionPerformed) {
                                        val restoreAt = originalIdx.coerceIn(0, localOrderedSongs.size)
                                        if (localOrderedSongs.none { it.id == song.id }) {
                                            localOrderedSongs.add(restoreAt, song)
                                        }
                                        onRestoreSongToPlaylist?.invoke(song, originalIdx)
                                    }
                                }
                            }
                        } else null
                    )
                }
            }
        }

        // 3. Barra superior translúcida con vidrio Haze que revela el título al hacer scroll
        val barGlassPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
        val isTopBarScrolled = topBarBgAlpha > 0.05f
        val topBarGlassActive = isTopBarScrolled && barGlassPolicy.isGlassVisualEnabled
        val topBarTint = lerp(surfaceBase, animatedTopTint, 0.35f)
        Surface(
            color = if (topBarGlassActive) Color.Transparent else surfaceBase.copy(alpha = topBarBgAlpha),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(58.dp)
                .zephyrGlassSurface(
                    hazeState = detailHazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = isTopBarScrolled,
                    tintColor = topBarTint,
                    fallbackColor = surfaceBase.copy(alpha = topBarBgAlpha),
                    borderWidth = if (isTopBarScrolled) 0.6.dp else 0.dp,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("detail_back_button")
                ) {
                    AppVectorIcon(
                        icon = AppIcon.ARROW_BACK,
                        contentDescription = "Volver"
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { alpha = topTitleAlpha }
                        .clickable(enabled = showTopTitle) {
                            scope.launch {
                                if (!detailMemoryKey.isNullOrBlank()) {
                                    scrollToTopAndClearMemory(listState, memoryStore, detailMemoryKey, animationsActive)
                                } else {
                                    listState.animateScrollToItem(0, 0)
                                }
                            }
                        }
                        .padding(horizontal = 4.dp)
                ) {
                    Text(
                        text = config.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!config.primarySubtitle.isNullOrBlank()) {
                        Text(
                            text = config.primarySubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { showTopMenu = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("detail_top_menu_button")
                    ) {
                        AppVectorIcon(AppIcon.MORE_VERT, contentDescription = "Opciones")
                    }

                    DropdownMenu(
                        expanded = showTopMenu,
                        onDismissRequest = { showTopMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Reproducir siguiente") },
                            leadingIcon = { AppVectorIcon(AppIcon.QUEUE, null) },
                            enabled = displayedSongs.isNotEmpty(),
                            onClick = {
                                showTopMenu = false
                                onPlayNextCollection(displayedSongs)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Añadir a la cola") },
                            leadingIcon = { AppVectorIcon(AppIcon.QUEUE, null) },
                            enabled = displayedSongs.isNotEmpty(),
                            onClick = {
                                showTopMenu = false
                                onAddCollectionToQueue(displayedSongs)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Añadir a playlist") },
                            leadingIcon = { AppVectorIcon(AppIcon.PLAYLIST_ADD, null) },
                            enabled = displayedSongs.isNotEmpty(),
                            onClick = {
                                showTopMenu = false
                                onAddCollectionToPlaylist(displayedSongs)
                            }
                        )
                        if (config.showTrackNumberOrThumbToggle) {
                            DropdownMenuItem(
                                text = { Text(if (showTrackThumbnails) "Mostrar números de pista" else "Mostrar miniaturas") },
                                leadingIcon = { AppVectorIcon(AppIcon.FORMAT_LIST_NUMBERED, null) },
                                onClick = {
                                    showTrackThumbnails = !showTrackThumbnails
                                    showTopMenu = false
                                }
                            )
                        }
                        if (canEditMeta && onBatchEditCollectionMetadata != null && songs.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("Editar metadatos") },
                                leadingIcon = { AppVectorIcon(AppIcon.EDIT, null) },
                                onClick = {
                                    showTopMenu = false
                                    onBatchEditCollectionMetadata()
                                }
                            )
                        }
                        if (config.isPlaylistEditable) {
                            HorizontalDivider()
                            if (onEditPlaylistDetails != null) {
                                DropdownMenuItem(
                                    text = { Text("Editar nombre y descripción") },
                                    leadingIcon = { AppVectorIcon(AppIcon.EDIT, null) },
                                    onClick = {
                                        showTopMenu = false
                                        onEditPlaylistDetails()
                                    }
                                )
                            }
                            if (onChangePlaylistCover != null) {
                                DropdownMenuItem(
                                    text = { Text("Cambiar imagen") },
                                    leadingIcon = { AppVectorIcon(AppIcon.IMAGE, null) },
                                    onClick = {
                                        showTopMenu = false
                                        onChangePlaylistCover()
                                    }
                                )
                            }
                            if (onClearPlaylistCover != null && !config.customCoverFilePath.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Quitar imagen") },
                                    leadingIcon = { AppVectorIcon(AppIcon.DELETE, null) },
                                    onClick = {
                                        showTopMenu = false
                                        onClearPlaylistCover()
                                    }
                                )
                            }
                            if (onDuplicatePlaylist != null) {
                                DropdownMenuItem(
                                    text = { Text("Duplicar playlist") },
                                    leadingIcon = { AppVectorIcon(AppIcon.COPY, null) },
                                    onClick = {
                                        showTopMenu = false
                                        onDuplicatePlaylist()
                                    }
                                )
                            }
                        }
                        if ((onHideCollection != null || onDeleteCollectionFiles != null) && displayedSongs.isNotEmpty()) {
                            HorizontalDivider()
                            if (onHideCollection != null) {
                                DropdownMenuItem(
                                    text = { Text("Quitar de la app (${displayedSongs.size})") },
                                    leadingIcon = { AppVectorIcon(AppIcon.VISIBILITY_OFF, null) },
                                    onClick = {
                                        showTopMenu = false
                                        onHideCollection(displayedSongs)
                                    }
                                )
                            }
                            if (onDeleteCollectionFiles != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "Eliminar archivos (${displayedSongs.size})",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        AppVectorIcon(
                                            AppIcon.DELETE,
                                            null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showTopMenu = false
                                        onDeleteCollectionFiles(displayedSongs)
                                    }
                                )
                            }
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Información") },
                            leadingIcon = { AppVectorIcon(AppIcon.INFO, null) },
                            onClick = {
                                showTopMenu = false
                                showInfoDialog = true
                            }
                        )
                    }
                }
            }
        }

        // 4. Controles flotantes inferiores: chip de ordenamiento + FAB de búsqueda
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = floatingBottomClearance)
        ) {
            Box {
                val activeSortLabel = if (sortOption == DetailSortOption.ALBUM_ORDER) {
                    config.defaultSortLabel
                } else {
                    sortOption.label
                }
                ElevatedFilterChip(
                    selected = sortOption != DetailSortOption.ALBUM_ORDER,
                    onClick = { showSortMenu = true },
                    leadingIcon = {
                        AppVectorIcon(
                            AppIcon.SORT,
                            contentDescription = null,
                            size = 18.dp
                        )
                    },
                    label = { Text(activeSortLabel) },
                    modifier = Modifier.testTag("detail_sort_chip")
                )

                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    val sortOptions = DetailSortOption.entries.filter { option ->
                        when (option) {
                            DetailSortOption.RATING_DESC -> canRatingsAdvanced
                            DetailSortOption.COMMUNITY_RATING_DESC -> canRatingsOnline
                            else -> true
                        }
                    }
                    sortOptions.forEach { option ->
                        val label = if (option == DetailSortOption.ALBUM_ORDER) config.defaultSortLabel else option.label
                        val selected = sortOption == option
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (selected) "✓ $label" else label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                sortOption = option
                                showSortMenu = false
                            }
                        )
                    }
                }
            }

            SmallFloatingActionButton(
                onClick = {
                    val next = !showSearchField
                    showSearchField = next
                    if (!next) searchFilter = ""
                },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                modifier = Modifier.testTag("detail_search_fab")
            ) {
                AppVectorIcon(
                    icon = if (showSearchField) AppIcon.CLOSE else AppIcon.SEARCH,
                    contentDescription = if (showSearchField) "Cerrar búsqueda" else "Buscar en la lista"
                )
            }
        }

        // Snackbar local para Deshacer al deslizar para quitar en Playlists
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = floatingBottomClearance + 56.dp, start = 12.dp, end = 12.dp)
        )
    }

    if (showInfoDialog) {
        MediaCollectionInfoDialog(
            title = config.title,
            subtitle = listOfNotNull(config.primarySubtitle, config.statsLine).joinToString(" • "),
            songs = songs,
            extraNotes = config.description.takeIf { it.isNotBlank() },
            onDismiss = { showInfoDialog = false }
        )
    }

    songForTechInfo?.let { targetSong ->
        SongTechnicalInfoDialog(
            song = targetSong,
            userRating = ratingLookup.ratingFor(targetSong),
            allowHalfStars = settings.ratingSettings.allowHalfStars,
            onlineRating = onlineRatingLookup.forSong(targetSong),
            onlineSettings = settings.onlineRatingSettings,
            onDismiss = { songForTechInfo = null }
        )
    }
}

@Composable
private fun HeroArtworkFrame(
    config: MediaDetailHeaderConfig,
    onChangePlaylistCover: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.then(config.sharedArtModifier)) {
        DetailArtworkHero(
            artworkUris = config.artworkUris,
            contentDescription = config.title,
            customCoverFilePath = config.customCoverFilePath,
            cornerRadius = 24.dp,
            targetDecodePx = 760,
            fallbackIcon = config.fallbackIcon,
            seed = config.title,
            modifier = Modifier.fillMaxSize()
        )
        if (config.isPlaylistEditable && onChangePlaylistCover != null) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                shape = CircleShape,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(40.dp)
                    .clickable(onClick = onChangePlaylistCover)
                    .testTag("playlist_change_cover_badge")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppVectorIcon(
                        icon = AppIcon.CAMERA,
                        contentDescription = "Cambiar imagen",
                        tint = MaterialTheme.colorScheme.primary,
                        size = 20.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryArtistSubtitle(
    text: String?,
    clickable: Boolean,
    centered: Boolean,
    onClick: (() -> Unit)?
) {
    if (text.isNullOrBlank()) return
    val baseMod = if (clickable && onClick != null) {
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("detail_artist_link")
    } else {
        Modifier
    }
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = baseMod
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailTrackRow(
    song: Song,
    displayIndex: Int,
    isPlayingNow: Boolean,
    showThumbnail: Boolean,
    showArtist: Boolean,
    showQualityBadge: Boolean,
    canSingles: Boolean,
    canEditMetadata: Boolean,
    selectionMode: Boolean,
    isSelected: Boolean,
    canReorder: Boolean,
    isDragging: Boolean,
    dragTranslationY: Float = 0f,
    onDragStart: () -> Unit = {},
    onDragDelta: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
    canSwipeRemove: Boolean,
    onSwipeRemove: () -> Unit = {},
    animateEntrance: Boolean,
    staggerIndex: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSingle: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onEditMetadata: (() -> Unit)?,
    onHideFromApp: (() -> Unit)? = null,
    onDeleteFile: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    songRating: Float = 0f,
    communityRating: Float? = null,
    onRateSong: (() -> Unit)? = null,
    onRemoveFromPlaylistAction: (() -> Unit)? = null
) {
    val detailSettings = LocalUserSettings.current
    val detailCanRatings = LocalCapabilities.current.isEnabled(CapabilityIds.RATINGS_CORE)
    val detailCanRatingsOnline = LocalCapabilities.current.isEnabled(CapabilityIds.RATINGS_ONLINE)
    var menuExpanded by remember { mutableStateOf(false) }

    // Animación de entrada escalonada suave sin jank (solo cuando animaciones están activas)
    var entered by remember(song.id) { mutableStateOf(!animateEntrance) }
    LaunchedEffect(song.id, animateEntrance) {
        if (animateEntrance && !entered) {
            val delayMs = (staggerIndex.coerceAtMost(8) * 18L)
            if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
            entered = true
        }
    }
    val entryAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = if (animateEntrance) tween(180) else snap(),
        label = "detail_row_entry_alpha"
    )
    val entryOffsetY by animateFloatAsState(
        targetValue = if (entered) 0f else 18f,
        animationSpec = if (animateEntrance) spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f) else snap(),
        label = "detail_row_entry_y"
    )

    // Deslizar para quitar en Playlists editables
    val density = LocalDensity.current
    val removeThresholdPx = with(density) { 108.dp.toPx() }
    var swipeOffsetX by remember(song.id) { mutableFloatStateOf(0f) }
    val animatedSwipeX by animateFloatAsState(
        targetValue = swipeOffsetX,
        animationSpec = if (animateEntrance) spring(stiffness = 520f, dampingRatio = 0.85f) else snap(),
        label = "playlist_row_swipe_x"
    )

    val swipeModifier = if (!canSwipeRemove) {
        Modifier
    } else {
        Modifier.pointerInput(song.id, canSwipeRemove) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (abs(swipeOffsetX) >= removeThresholdPx) {
                        swipeOffsetX = 0f
                        onSwipeRemove()
                    } else {
                        swipeOffsetX = 0f
                    }
                },
                onDragCancel = { swipeOffsetX = 0f },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    swipeOffsetX = (swipeOffsetX + dragAmount).coerceIn(-removeThresholdPx * 1.4f, 0f)
                }
            )
        }
    }

    val rowBg = when {
        isDragging -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
        isSelected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
        isPlayingNow -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        else -> Color.Transparent
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = entryAlpha
                translationY = if (isDragging) dragTranslationY else entryOffsetY
            }
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.medium)
    ) {
        if (canSwipeRemove && abs(animatedSwipeX) > 6f) {
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 20.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppVectorIcon(
                        icon = AppIcon.DELETE,
                        contentDescription = "Quitar de la playlist",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        size = 20.dp
                    )
                    Text(
                        text = "Quitar",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        Surface(
            color = rowBg,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(animatedSwipeX.roundToInt(), 0) }
                .then(swipeModifier)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (selectionMode) {
                    AppVectorIcon(
                        icon = if (isSelected) AppIcon.CHECK_CIRCLE else AppIcon.RADIO_UNCHECKED,
                        contentDescription = if (isSelected) "Seleccionada" else "Sin seleccionar",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 22.dp,
                        modifier = Modifier.padding(end = 10.dp)
                    )
                } else if (showThumbnail) {
                    Box(contentAlignment = Alignment.Center) {
                        SongArtwork(
                            audioUri = song.uri,
                            contentDescription = song.title,
                            size = 46.dp,
                            targetDecodePx = 180,
                            seed = "${song.album}|${song.artist}|${song.title}"
                        )
                        if (isPlayingNow) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(Color.Black.copy(alpha = 0.45f))
                            ) {
                                AppVectorIcon(
                                    icon = AppIcon.GRAPHIC_EQ,
                                    contentDescription = "Reproduciendo",
                                    tint = Color.White,
                                    size = 20.dp
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.width(34.dp)
                    ) {
                        if (isPlayingNow) {
                            AppVectorIcon(
                                icon = AppIcon.GRAPHIC_EQ,
                                contentDescription = "Reproduciendo ahora",
                                tint = MaterialTheme.colorScheme.primary,
                                size = 20.dp
                            )
                        } else {
                            val typographyCfg = LocalTypographyConfig.current
                            val fontResolver = LocalFontResolver.current
                            val canAdvFonts = LocalCapabilities.current.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED)
                            Text(
                                text = displayIndex.toString(),
                                style = fontResolver.resolveZoneTextStyle(
                                    baseStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    zone = FontZone.NUMBERS,
                                    settings = typographyCfg,
                                    advancedZonesEnabled = canAdvFonts,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    fallbackColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isPlayingNow) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                !song.isPlayable -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
                                isPlayingNow -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (canSingles && song.isSingle) {
                            Spacer(modifier = Modifier.width(6.dp))
                            AudioQualityBadge(text = "SENCILLO", isHiRes = true)
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (showArtist) {
                            Text(
                                text = song.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = formatDurationMs(song.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!song.isPlayable) {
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
                        } else if (showQualityBadge) {
                            AudioQualityBadge(
                                text = formatCompactTrackBadge(song),
                                isHiRes = song.formatInfo().isHiRes
                            )
                        }
                        if (detailCanRatings) {
                            SongRatingBadge(
                                rating = songRating,
                                displayMode = detailSettings.ratingSettings.rowDisplayMode
                            )
                        }
                        if (detailCanRatingsOnline && communityRating != null && communityRating > 0f) {
                            OnlineCommunityBadge(rating = communityRating)
                        }
                    }
                }

                if (canReorder) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .pointerInput(song.id) {
                                detectDragGestures(
                                    onDragStart = { onDragStart() },
                                    onDragEnd = { onDragEnd() },
                                    onDragCancel = { onDragEnd() },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        onDragDelta(dragAmount.y)
                                    }
                                )
                            }
                            .testTag("playlist_drag_handle_${song.id}")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.DRAG_HANDLE,
                            contentDescription = "Reordenar pista",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            size = 20.dp
                        )
                    }
                }

                if (!selectionMode) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("detail_row_menu_${song.id}")
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.MORE_VERT,
                                contentDescription = "Opciones de canción"
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Reproducir siguiente") },
                                onClick = {
                                    menuExpanded = false
                                    onPlayNext()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Añadir a la cola") },
                                onClick = {
                                    menuExpanded = false
                                    onAddToQueue()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Añadir a playlist") },
                                onClick = {
                                    menuExpanded = false
                                    onAddToPlaylist()
                                }
                            )
                            if (detailCanRatings && onRateSong != null) {
                                DropdownMenuItem(
                                    text = { Text("Calificar...") },
                                    leadingIcon = { AppVectorIcon(AppIcon.STAR, null, size = 20.dp) },
                                    onClick = {
                                        menuExpanded = false
                                        onRateSong()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (song.isFavorite) "Quitar de favoritos" else "Marcar favorito") },
                                onClick = {
                                    menuExpanded = false
                                    onToggleFavorite()
                                }
                            )
                            if (canSingles) {
                                DropdownMenuItem(
                                    text = { Text(if (song.isSingle) "Incluir en Álbumes" else "Marcar como Sencillo") },
                                    onClick = {
                                        menuExpanded = false
                                        onToggleSingle()
                                    }
                                )
                            }
                            if (canEditMetadata && onEditMetadata != null) {
                                DropdownMenuItem(
                                    text = { Text("Editar metadatos") },
                                    onClick = {
                                        menuExpanded = false
                                        onEditMetadata()
                                    }
                                )
                            }
                            if (onShowInfo != null) {
                                DropdownMenuItem(
                                    text = { Text("Información") },
                                    leadingIcon = { AppVectorIcon(AppIcon.INFO, null, size = 20.dp) },
                                    onClick = {
                                        menuExpanded = false
                                        onShowInfo()
                                    }
                                )
                            }
                            if (onRemoveFromPlaylistAction != null) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Quitar de la playlist") },
                                    onClick = {
                                        menuExpanded = false
                                        onRemoveFromPlaylistAction()
                                    }
                                )
                            }
                            if (onHideFromApp != null || onDeleteFile != null) {
                                HorizontalDivider()
                                if (onHideFromApp != null) {
                                    DropdownMenuItem(
                                        text = { Text("Quitar de la app") },
                                        leadingIcon = { AppVectorIcon(AppIcon.VISIBILITY_OFF, null, size = 20.dp) },
                                        onClick = {
                                            menuExpanded = false
                                            onHideFromApp()
                                        }
                                    )
                                }
                                if (onDeleteFile != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "Eliminar archivo",
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        leadingIcon = {
                                            AppVectorIcon(
                                                AppIcon.DELETE,
                                                null,
                                                tint = MaterialTheme.colorScheme.error,
                                                size = 20.dp
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            onDeleteFile()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
