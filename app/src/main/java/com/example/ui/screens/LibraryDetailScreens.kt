@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dj.model.AutoDjSortMode
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjTrackAnalysis
import com.example.experience.CapabilityIds
import com.example.experience.FeatureStability
import com.example.model.AlbumSummary
import com.example.model.AppIcon
import com.example.model.AutoMixIntensity
import com.example.model.LastFmAlbumInfo
import com.example.model.LastFmArtistInfo
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingTargetType
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.SmartPlaylist
import com.example.model.Song
import com.example.ui.components.BatchMetadataEditorSheet
import com.example.ui.components.LastFmInfoCard
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.ManualOnlineMatchDialog
import com.example.ui.components.MediaDetailHeaderConfig
import com.example.ui.components.MediaDetailScaffold
import com.example.ui.components.OnlineRatingsSectionCard
import com.example.ui.orbs.OrbState
import com.example.ui.components.PlaylistEditDialog
import com.example.ui.components.SongArtwork
import com.example.ui.components.SongRatingPickerForSongDialog
import com.example.ui.components.SquareImageCropDialog
import com.example.ui.components.StabilityBadge
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.components.buildDetailStatsLine
import com.example.ui.icons.AppVectorIcon
import com.example.ui.viewmodel.LibraryViewModel
import kotlin.math.roundToInt

@Composable
fun AlbumDetailScreen(
    albumSummary: AlbumSummary,
    libraryViewModel: LibraryViewModel,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    playlists: List<PlaylistSummary>,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    sharedArtKey: String? = "album_art_${albumSummary.albumName}",
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenGenre: (String) -> Unit,
    onRequestAddSongToPlaylist: (Song) -> Unit,
    onRequestEditSongMetadata: ((Song) -> Unit)?,
    onRequestHideSongs: ((List<Song>) -> Unit)? = null,
    onRequestDeleteSongs: ((List<Song>, String?) -> Unit)? = null
) {
    val songs by libraryViewModel.observeAlbumSongs(albumSummary.albumName)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()
    val onlineRatingSettings by libraryViewModel.onlineRatingSettings.collectAsStateWithLifecycle()
    val onlineLoadingKeys by libraryViewModel.onlineLoadingKeys.collectAsStateWithLifecycle()

    var showAddCollectionToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    var showBatchEditForAlbum by remember { mutableStateOf(false) }
    var songToRate by remember { mutableStateOf<Song?>(null) }
    var showManualMatchDialog by remember { mutableStateOf(false) }

    val epSettings by libraryViewModel.epSettings.collectAsStateWithLifecycle()
    val albumReleaseTypes by libraryViewModel.albumReleaseTypes.collectAsStateWithLifecycle()
    val resolvedArtist = remember(songs, albumSummary) {
        albumSummary.displayArtist().takeIf { it.isNotBlank() && it != "Artista desconocido" }
            ?: songs.firstOrNull()?.displayArtist(preferAlbumArtist = true)
            ?: "Artista desconocido"
    }
    val releaseKey = remember(albumSummary, resolvedArtist) {
        com.example.model.ReleaseTypeDetector.buildAlbumKey(
            albumSummary.albumArtist.ifBlank { resolvedArtist },
            albumSummary.albumName
        )
    }
    val isEp = remember(albumSummary, albumReleaseTypes, releaseKey, epSettings.autoDetectMode) {
        val dbEntry = albumReleaseTypes[releaseKey]?.first
        when {
            dbEntry != null -> dbEntry == com.example.model.ReleaseType.EP
            albumSummary.releaseType == com.example.model.ReleaseType.EP -> true
            epSettings.autoDetectMode != com.example.model.EpAutoDetectMode.NEVER ->
                com.example.model.ReleaseTypeDetector.hasEpNameSuffix(albumSummary.albumName)
            else -> false
        }
    }
    val shownTitle = remember(albumSummary.albumName, epSettings.stripEpSuffixFromTitle) {
        albumSummary.displayTitle(epSettings.stripEpSuffixFromTitle)
    }
    val resolvedYear = remember(songs, albumSummary) {
        if (albumSummary.year > 0) albumSummary.year else songs.firstOrNull { it.year > 0 }?.year
    }
    val totalDurationMs = remember(songs, albumSummary) {
        if (songs.isNotEmpty()) songs.sumOf { it.durationMs } else albumSummary.totalDurationMs
    }
    val genres = remember(songs) {
        songs.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val coverUri = songs.firstOrNull()?.uri ?: albumSummary.representativeUri

    val sharedMod = if (
        sharedTransitionScope != null &&
        animatedVisibilityScope != null &&
        sharedArtKey != null
    ) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                state = rememberSharedContentState(key = sharedArtKey),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = { _, _ ->
                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                }
            )
        }
    } else Modifier

    val config = remember(shownTitle, isEp, resolvedArtist, resolvedYear, songs.size, totalDurationMs, genres, coverUri, sharedMod) {
        val baseStats = buildDetailStatsLine(
            year = resolvedYear,
            songCount = if (songs.isNotEmpty()) songs.size else albumSummary.trackCount,
            totalDurationMs = totalDurationMs
        )
        MediaDetailHeaderConfig(
            title = shownTitle,
            primarySubtitle = resolvedArtist,
            isPrimarySubtitleClickable = true,
            statsLine = if (isEp) "EP · $baseStats" else baseStats,
            genreTags = genres,
            artworkUris = listOfNotNull(coverUri.takeIf { it.isNotBlank() }),
            paletteSeedUri = coverUri,
            fallbackIcon = AppIcon.ALBUM,
            sharedArtModifier = sharedMod,
            showTrackNumberOrThumbToggle = true,
            defaultShowThumbnails = false,
            alwaysShowArtistInRows = false,
            albumArtistToCompare = resolvedArtist,
            enableMultiDiscGrouping = true,
            preserveManualOrderOnDefaultSort = false,
            defaultSortLabel = "Orden del álbum"
        )
    }

    val lastFmSettings by libraryViewModel.lastFmSettings.collectAsStateWithLifecycle()
    var lastFmAlbumInfo by remember(albumSummary.albumName, resolvedArtist) { mutableStateOf<LastFmAlbumInfo?>(null) }
    var lastFmAlbumLoading by remember(albumSummary.albumName, resolvedArtist) { mutableStateOf(false) }

    LaunchedEffect(resolvedArtist, albumSummary.albumName, lastFmSettings.enabled, lastFmSettings.networkEnabled) {
        if (lastFmSettings.enabled && resolvedArtist.isNotBlank() && albumSummary.albumName.isNotBlank()) {
            lastFmAlbumLoading = true
            lastFmAlbumInfo = libraryViewModel.loadLastFmAlbumInfo(resolvedArtist, albumSummary.albumName)?.getOrNull()
            lastFmAlbumLoading = false
        }
    }

    val albumOnlineKey = OnlineRatingKeyHelper.albumCacheKey(resolvedArtist, albumSummary.albumName)
    val albumOnlineRecord = onlineRatingLookup.forAlbum(resolvedArtist, albumSummary.albumName)
    val isAlbumOnlineLoading = albumOnlineKey in onlineLoadingKeys
    val albumUserSummary = remember(songs, ratingLookup) { ratingLookup.summarizeCollection(songs) }

    LaunchedEffect(resolvedArtist, albumSummary.albumName, onlineRatingSettings.enabled) {
        if (onlineRatingSettings.enabled && resolvedArtist.isNotBlank() && albumSummary.albumName.isNotBlank()) {
            libraryViewModel.loadOrRefreshAlbumOnlineRating(resolvedArtist, albumSummary.albumName, forceRefresh = false)
        }
    }

    MediaDetailScaffold(
        config = config,
        songs = songs,
        currentSongId = currentSongId,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        onBack = onBack,
        onPlayAll = { list -> libraryViewModel.playSongFromList(list, 0) },
        onShuffleAll = { list -> libraryViewModel.shufflePlaySongs(list) },
        onPlayNextCollection = { list -> libraryViewModel.playSongsNext(list) },
        onAddCollectionToQueue = { list -> libraryViewModel.addSongsToQueue(list) },
        onAddCollectionToPlaylist = { list -> showAddCollectionToPlaylist = list },
        onToggleCollectionFavorite = { list -> libraryViewModel.toggleCollectionFavorite(list) },
        onPrimarySubtitleClick = { onOpenArtist(resolvedArtist) },
        onGenreClick = onOpenGenre,
        onPlaySongAt = { list, idx ->
            val s = list[idx]
            if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
            else libraryViewModel.playSongFromList(list, idx)
        },
        onLongClickSong = { s -> libraryViewModel.toggleSongSelection(s.id) },
        onToggleSongSingle = { libraryViewModel.toggleSingle(it) },
        onToggleSongFavorite = { libraryViewModel.toggleFavorite(it) },
        onPlaySongNext = { libraryViewModel.playNext(it) },
        onAddSongToQueue = { libraryViewModel.addToQueue(it) },
        onAddSongToPlaylist = onRequestAddSongToPlaylist,
        onEditSongMetadata = onRequestEditSongMetadata,
        onBatchEditCollectionMetadata = if (onRequestEditSongMetadata != null) {
            { showBatchEditForAlbum = true }
        } else null,
        onHideSong = { song ->
            onRequestHideSongs?.invoke(listOf(song)) ?: libraryViewModel.hideSongs(listOf(song))
        },
        onDeleteSongFile = onRequestDeleteSongs?.let { cb -> { song -> cb(listOf(song), null) } },
        onHideCollection = { list ->
            onRequestHideSongs?.invoke(list) ?: libraryViewModel.hideSongs(list)
        },
        onDeleteCollectionFiles = onRequestDeleteSongs?.let { cb -> { list -> cb(list, albumSummary.albumName) } },
        ratingLookup = ratingLookup,
        onlineRatingLookup = onlineRatingLookup,
        onRateSong = { songToRate = it },
        showCollectionRatingHeader = true,
        detailMemoryKey = "library/album-detail/${albumSummary.albumName}",
        extraHeaderContent = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            if (isEp) {
                                libraryViewModel.removeAlbumFromEp(
                                    albumName = albumSummary.albumName,
                                    albumArtist = albumSummary.albumArtist.ifBlank { resolvedArtist }
                                )
                            } else {
                                libraryViewModel.moveAlbumToEp(
                                    albumName = albumSummary.albumName,
                                    albumArtist = albumSummary.albumArtist.ifBlank { resolvedArtist }
                                )
                            }
                        },
                        modifier = Modifier.testTag(if (isEp) "detail_remove_from_ep_button" else "detail_move_to_ep_button")
                    ) {
                        AppVectorIcon(AppIcon.ALBUM, contentDescription = null, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isEp) "Quitar de EP" else "Mover a EP")
                    }
                }
                OnlineRatingsSectionCard(
                    title = "Valoraciones del álbum",
                    userRating = albumUserSummary.averageRating,
                    userRatingSubtitle = albumUserSummary.formattedSummary(),
                    record = albumOnlineRecord,
                    onlineSettings = onlineRatingSettings,
                    isLoading = isAlbumOnlineLoading,
                    onRefresh = {
                        libraryViewModel.loadOrRefreshAlbumOnlineRating(
                            artist = resolvedArtist,
                            album = albumSummary.albumName,
                            forceRefresh = true
                        )
                    },
                    onOpenManualMatch = { showManualMatchDialog = true }
                )
                if (lastFmSettings.enabled && (lastFmAlbumLoading || lastFmAlbumInfo != null)) {
                    val info = lastFmAlbumInfo
                    LastFmInfoCard(
                        title = "Reseña del álbum (Last.fm)",
                        summary = info?.summary.orEmpty(),
                        fullText = info?.fullWiki.orEmpty(),
                        listeners = info?.listeners ?: 0L,
                        playCount = info?.playCount ?: 0L,
                        tags = info?.tags.orEmpty(),
                        fromCache = info?.fromCache ?: false,
                        isLoading = lastFmAlbumLoading
                    )
                }
            }
        }
    )

    if (showManualMatchDialog) {
        ManualOnlineMatchDialog(
            initialQuery = albumSummary.albumName,
            initialArtist = resolvedArtist,
            cachedCandidates = albumOnlineRecord?.candidates.orEmpty(),
            onSearch = { q ->
                libraryViewModel.searchManualOnlineCandidates(
                    targetType = OnlineRatingTargetType.ALBUM,
                    titleOrAlbum = q,
                    artist = resolvedArtist
                )
            },
            onSelectCandidate = { candidate ->
                libraryViewModel.applyManualOnlineMatch(
                    cacheKey = albumOnlineKey,
                    targetType = OnlineRatingTargetType.ALBUM,
                    stableKey = "${com.example.model.RatingKeyHelper.normalizePart(resolvedArtist)}|${com.example.model.RatingKeyHelper.normalizePart(albumSummary.albumName)}",
                    displayTitle = albumSummary.albumName,
                    displayArtist = resolvedArtist,
                    displayAlbum = albumSummary.albumName,
                    candidate = candidate
                )
            },
            onDismiss = { showManualMatchDialog = false }
        )
    }

    showAddCollectionToPlaylist?.let { targetSongs ->
        CollectionAddToPlaylistDialog(
            playlists = playlists,
            songCount = targetSongs.size,
            onSelectPlaylist = { pl ->
                libraryViewModel.addSongsToPlaylist(pl.id, targetSongs)
                showAddCollectionToPlaylist = null
            },
            onDismiss = { showAddCollectionToPlaylist = null }
        )
    }

    if (showBatchEditForAlbum && songs.isNotEmpty()) {
        BatchMetadataEditorSheet(
            songs = songs,
            onDismiss = { showBatchEditForAlbum = false },
            onApplyBatch = { batch ->
                libraryViewModel.editBatchMetadata(songs, batch)
                showBatchEditForAlbum = false
            }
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
}

@Composable
fun PlaylistDetailScreen(
    initialPlaylist: PlaylistSummary,
    libraryViewModel: LibraryViewModel,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    playlists: List<PlaylistSummary>,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    sharedArtKey: String? = "playlist_art_${initialPlaylist.id}",
    onBack: () -> Unit,
    onDuplicatedPlaylist: (PlaylistSummary) -> Unit = {},
    onGenreClick: (String) -> Unit,
    onRequestAddSongToPlaylist: (Song) -> Unit,
    onRequestEditSongMetadata: ((Song) -> Unit)?,
    onRequestHideSongs: ((List<Song>) -> Unit)? = null,
    onRequestDeleteSongs: ((List<Song>, String?) -> Unit)? = null
) {
    val livePlaylist by libraryViewModel.observePlaylistSummary(initialPlaylist.id)
        .collectAsStateWithLifecycle(initialValue = initialPlaylist)
    val playlist = livePlaylist ?: initialPlaylist

    val songs by libraryViewModel.observePlaylistSongs(playlist.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val transitions by libraryViewModel.observePlaylistTransitions(playlist.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val mixRenderState by libraryViewModel.mixRenderState.collectAsStateWithLifecycle()
    val autoMixProgress by libraryViewModel.autoMixProgress.collectAsStateWithLifecycle()
    val autoMixStatusText by libraryViewModel.autoMixStatusText.collectAsStateWithLifecycle()
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()

    val caps = LocalCapabilities.current
    val canMixedPlaylists = caps.isEnabled(CapabilityIds.MIXED_PLAYLISTS_CUSTOM)
    val canAutoMix = caps.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS)

    var showEditDetailsDialog by remember { mutableStateOf(false) }
    var pendingCropUri by remember { mutableStateOf<Uri?>(null) }
    var showAddCollectionToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    var songToRate by remember { mutableStateOf<Song?>(null) }
    var showMixEditorSheet by remember { mutableStateOf(false) }
    var showAutoMixDialog by remember { mutableStateOf(false) }
    var showRenderMixDialog by remember { mutableStateOf(false) }
    var cachedAnalyses by remember { mutableStateOf<Map<String, DjTrackAnalysis>>(emptyMap()) }
    LaunchedEffect(songs, showMixEditorSheet) {
        if ((showMixEditorSheet || playlist.isMixed) && songs.isNotEmpty()) {
            cachedAnalyses = libraryViewModel.loadCachedAnalysesForSongs(songs)
        }
    }

    // Android Photo Picker (cero permisos de almacenamiento)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingCropUri = uri
        }
    }

    val mosaicUris = remember(songs) {
        val byAlbum = songs
            .distinctBy { it.album.ifBlank { it.uri } }
            .map { it.uri }
        if (byAlbum.size >= 4) byAlbum.take(4)
        else songs.map { it.uri }.distinct().take(4)
    }
    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }
    val genres = remember(songs) {
        songs.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct()
    }

    val sharedMod = if (
        sharedTransitionScope != null &&
        animatedVisibilityScope != null &&
        sharedArtKey != null
    ) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                state = rememberSharedContentState(key = sharedArtKey),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = { _, _ ->
                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                }
            )
        }
    } else Modifier

    val config = remember(playlist, songs.size, totalDurationMs, mosaicUris, genres, sharedMod) {
        MediaDetailHeaderConfig(
            title = playlist.name,
            primarySubtitle = "Playlist local",
            isPrimarySubtitleClickable = false,
            statsLine = buildDetailStatsLine(
                songCount = songs.size,
                totalDurationMs = totalDurationMs
            ),
            description = playlist.description,
            genreTags = genres,
            artworkUris = mosaicUris,
            customCoverFilePath = playlist.coverImagePath,
            paletteSeedUri = mosaicUris.firstOrNull(),
            fallbackIcon = AppIcon.PLAYLIST,
            sharedArtModifier = sharedMod,
            showTrackNumberOrThumbToggle = true,
            defaultShowThumbnails = true,
            alwaysShowArtistInRows = true,
            enableMultiDiscGrouping = false,
            preserveManualOrderOnDefaultSort = true,
            defaultSortLabel = "Orden de playlist",
            isPlaylistEditable = true
        )
    }

    MediaDetailScaffold(
        config = config,
        songs = songs,
        currentSongId = currentSongId,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        onBack = onBack,
        onPlayAll = { list -> libraryViewModel.playSongFromList(list, 0) },
        onShuffleAll = { list -> libraryViewModel.shufflePlaySongs(list) },
        onPlayNextCollection = { list -> libraryViewModel.playSongsNext(list) },
        onAddCollectionToQueue = { list -> libraryViewModel.addSongsToQueue(list) },
        onAddCollectionToPlaylist = { list -> showAddCollectionToPlaylist = list },
        onToggleCollectionFavorite = { list -> libraryViewModel.toggleCollectionFavorite(list) },
        onGenreClick = onGenreClick,
        onPlaySongAt = { list, idx ->
            val s = list[idx]
            if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
            else libraryViewModel.playSongFromList(list, idx)
        },
        onLongClickSong = { s -> libraryViewModel.toggleSongSelection(s.id) },
        onToggleSongSingle = { libraryViewModel.toggleSingle(it) },
        onToggleSongFavorite = { libraryViewModel.toggleFavorite(it) },
        onPlaySongNext = { libraryViewModel.playNext(it) },
        onAddSongToQueue = { libraryViewModel.addToQueue(it) },
        onAddSongToPlaylist = onRequestAddSongToPlaylist,
        onEditSongMetadata = onRequestEditSongMetadata,
        onHideSong = { song ->
            onRequestHideSongs?.invoke(listOf(song)) ?: libraryViewModel.hideSongs(listOf(song))
        },
        onDeleteSongFile = onRequestDeleteSongs?.let { cb -> { song -> cb(listOf(song), null) } },
        onHideCollection = { list ->
            onRequestHideSongs?.invoke(list) ?: libraryViewModel.hideSongs(list)
        },
        onDeleteCollectionFiles = onRequestDeleteSongs?.let { cb -> { list -> cb(list, playlist.name) } },
        onEditPlaylistDetails = { showEditDetailsDialog = true },
        onChangePlaylistCover = {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        },
        onClearPlaylistCover = { libraryViewModel.clearPlaylistCustomCover(playlist.id) },
        onDuplicatePlaylist = {
            libraryViewModel.duplicatePlaylist(playlist.id) { created ->
                onDuplicatedPlaylist(created)
            }
        },
        onReorderPlaylist = { orderedIds ->
            libraryViewModel.reorderPlaylistSongs(playlist.id, orderedIds)
        },
        onRemoveSongFromPlaylist = { song, _ ->
            libraryViewModel.removeSongFromPlaylist(playlist.id, song.id)
        },
        onRestoreSongToPlaylist = { song, originalIdx ->
            libraryViewModel.restoreSongToPlaylist(playlist.id, song.id, originalIdx)
        },
        ratingLookup = ratingLookup,
        onlineRatingLookup = onlineRatingLookup,
        onRateSong = { songToRate = it },
        showCollectionRatingHeader = true,
        detailMemoryKey = "library/playlist-detail/${playlist.id}",
        extraHeaderContent = if (canMixedPlaylists || canAutoMix) {
            {
                PlaylistMixedControlsCard(
                    playlist = playlist,
                    songCount = songs.size,
                    transitionCount = transitions.size,
                    canMixedPlaylists = canMixedPlaylists,
                    canAutoMix = canAutoMix,
                    autoMixProgress = autoMixProgress,
                    autoMixStatusText = autoMixStatusText,
                    mixRenderState = mixRenderState,
                    onToggleMixed = { enabled -> libraryViewModel.setPlaylistMixed(playlist.id, enabled) },
                    onPlayMixed = { libraryViewModel.playMixedPlaylist(playlist) },
                    onOpenEditor = { showMixEditorSheet = true },
                    onOpenAutoMix = { showAutoMixDialog = true },
                    onOpenRender = { showRenderMixDialog = true },
                    onCancelRender = { libraryViewModel.cancelMixedPlaylistRender() }
                )
            }
        } else null
    )

    if (showEditDetailsDialog) {
        PlaylistEditDialog(
            initialName = playlist.name,
            initialDescription = playlist.description,
            onDismiss = { showEditDetailsDialog = false },
            onSave = { newName, newDesc ->
                libraryViewModel.updatePlaylistDetails(playlist.id, newName, newDesc)
                showEditDetailsDialog = false
            }
        )
    }

    pendingCropUri?.let { uri ->
        SquareImageCropDialog(
            imageUri = uri,
            onDismiss = { pendingCropUri = null },
            onCropped = { croppedBmp ->
                libraryViewModel.setPlaylistCustomCoverBitmap(playlist.id, croppedBmp)
                pendingCropUri = null
            }
        )
    }

    showAddCollectionToPlaylist?.let { targetSongs ->
        CollectionAddToPlaylistDialog(
            playlists = playlists.filter { it.id != playlist.id },
            songCount = targetSongs.size,
            onSelectPlaylist = { pl ->
                libraryViewModel.addSongsToPlaylist(pl.id, targetSongs)
                showAddCollectionToPlaylist = null
            },
            onDismiss = { showAddCollectionToPlaylist = null }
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

    if (showMixEditorSheet) {
        PlaylistMixEditorSheet(
            playlist = playlist,
            songs = songs,
            transitions = transitions,
            analyses = cachedAnalyses,
            isPreviewing = mixRenderState.isPreviewingTransition,
            onSavePair = { pair ->
                libraryViewModel.setPlaylistMixed(playlist.id, true)
                libraryViewModel.savePlaylistTransitionPair(pair)
                libraryViewModel.emitStatus("Transición ${pair.pairIndex + 1} guardada.")
            },
            onApplyPresetToAll = { preset ->
                libraryViewModel.applyTransitionPresetToAll(playlist.id, songs, preset)
            },
            onApplyPairToAll = { template ->
                if (songs.size >= 2) {
                    libraryViewModel.setPlaylistMixed(playlist.id, true)
                    for (idx in 0 until songs.lastIndex) {
                        libraryViewModel.savePlaylistTransitionPair(
                            template.copy(
                                id = 0L,
                                playlistId = playlist.id,
                                pairIndex = idx,
                                fromSongId = songs[idx].id,
                                toSongId = songs[idx + 1].id
                            )
                        )
                    }
                    libraryViewModel.emitStatus("Ajuste aplicado a todas las transiciones.")
                }
            },
            onPreviewPair = { pair ->
                libraryViewModel.previewPlaylistTransition(songs, pair, playlist.name)
            },
            onStopPreview = { libraryViewModel.stopPlaylistTransitionPreview() },
            onDismiss = { showMixEditorSheet = false }
        )
    }

    if (showAutoMixDialog) {
        PlaylistAutoMixConfigDialog(
            playlistName = playlist.name,
            onConfirm = { sortMode, intensity, maxSec, reanalyze, playAfter ->
                showAutoMixDialog = false
                libraryViewModel.generatePlaylistAutoMix(
                    playlist = playlist,
                    sortMode = sortMode,
                    intensity = intensity,
                    maxTransitionSec = maxSec,
                    forceReanalyze = reanalyze,
                    playAfter = playAfter
                )
            },
            onDismiss = { showAutoMixDialog = false }
        )
    }

    if (showRenderMixDialog) {
        RenderMixedPlaylistFormatDialog(
            playlistName = playlist.name,
            onSelectFormat = { format ->
                showRenderMixDialog = false
                libraryViewModel.renderMixedPlaylistToFile(playlist, format)
            },
            onDismiss = { showRenderMixDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistMixedControlsCard(
    playlist: PlaylistSummary,
    songCount: Int,
    transitionCount: Int,
    canMixedPlaylists: Boolean,
    canAutoMix: Boolean,
    autoMixProgress: Pair<Int, Int>?,
    autoMixStatusText: String?,
    mixRenderState: com.example.dj.model.MixRenderState,
    onToggleMixed: (Boolean) -> Unit,
    onPlayMixed: () -> Unit,
    onOpenEditor: () -> Unit,
    onOpenAutoMix: () -> Unit,
    onOpenRender: () -> Unit,
    onCancelRender: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .testTag("playlist_mixed_controls_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AppVectorIcon(AppIcon.DJ, contentDescription = null, size = 18.dp, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Playlist mixeada",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        if (playlist.autoMixEnabled) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "AutoMix",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = if (playlist.isMixed) {
                            "Activa ($transitionCount transiciones configuradas)"
                        } else {
                            "Reproduce con transiciones continuas y efectos entre cada par de pistas"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (canMixedPlaylists) {
                    Switch(
                        checked = playlist.isMixed,
                        onCheckedChange = onToggleMixed,
                        modifier = Modifier.testTag("playlist_mixed_switch")
                    )
                }
            }

            if (autoMixProgress != null) {
                val (cur, total) = autoMixProgress
                val frac = (cur.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThinkingOrb(
                        state = OrbState.COMPOSING,
                        size = 22.dp,
                        progress = frac,
                        active = true
                    )
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = autoMixStatusText ?: "Analizando pistas ($cur/$total)...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (mixRenderState.isRendering) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = mixRenderState.statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onCancelRender) {
                        Text("Cancelar")
                    }
                }
                val renderFrac = mixRenderState.progress.coerceIn(0f, 1f)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThinkingOrb(
                        state = OrbState.WORKING,
                        size = 22.dp,
                        progress = renderFrac,
                        active = true
                    )
                    LinearProgressIndicator(
                        progress = { renderFrac },
                        modifier = Modifier.weight(1f)
                    )
                }
            } else if (!mixRenderState.completedPathOrUri.isNullOrBlank()) {
                Text(
                    text = "Mezcla exportada: ${mixRenderState.completedPathOrUri}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (canMixedPlaylists && playlist.isMixed) {
                    Button(
                        onClick = onPlayMixed,
                        enabled = songCount >= 2,
                        modifier = Modifier.testTag("playlist_play_mixed_button")
                    ) {
                        AppVectorIcon(AppIcon.PLAY, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reproducir mezcla")
                    }
                    FilledTonalButton(
                        onClick = onOpenEditor,
                        enabled = songCount >= 2,
                        modifier = Modifier.testTag("playlist_edit_transitions_button")
                    ) {
                        AppVectorIcon(AppIcon.TUNE, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Editar transiciones")
                    }
                    OutlinedButton(
                        onClick = onOpenRender,
                        enabled = songCount >= 2 && !mixRenderState.isRendering,
                        modifier = Modifier.testTag("playlist_render_mix_button")
                    ) {
                        AppVectorIcon(AppIcon.SAVE, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Renderizar mezcla")
                    }
                }
                if (canAutoMix) {
                    FilledTonalButton(
                        onClick = onOpenAutoMix,
                        enabled = songCount >= 2 && autoMixProgress == null,
                        modifier = Modifier.testTag("playlist_auto_mix_button")
                    ) {
                        AppVectorIcon(AppIcon.AUTO_AWESOME, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (playlist.autoMixEnabled) "Rehacer AutoMix" else "Mezcla automática (BETA)")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistAutoMixConfigDialog(
    playlistName: String,
    onConfirm: (AutoDjSortMode, AutoMixIntensity, Int, Boolean, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var sortMode by remember { mutableStateOf(AutoDjSortMode.HARMONIC_BPM) }
    var intensity by remember { mutableStateOf(AutoMixIntensity.NORMAL) }
    var maxSec by remember(intensity) { mutableIntStateOf(intensity.defaultMaxSeconds) }
    var forceReanalyze by remember { mutableStateOf(false) }
    var playAfter by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Mezcla automática", modifier = Modifier.weight(1f, fill = false))
                StabilityBadge(FeatureStability.BETA)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Analiza BPM, tonalidad Camelot y energía en '$playlistName' para planificar transiciones coherentes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Orden de pistas", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutoDjSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Text("Intensidad", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutoMixIntensity.entries.forEach { lvl ->
                        FilterChip(
                            selected = intensity == lvl,
                            onClick = { intensity = lvl },
                            label = { Text(lvl.label) }
                        )
                    }
                }
                Text(
                    text = "Duración máxima de transición: $maxSec s",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = maxSec.toFloat(),
                    onValueChange = { maxSec = it.roundToInt() },
                    valueRange = 2f..16f,
                    steps = 13
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = forceReanalyze, onCheckedChange = { forceReanalyze = it })
                    Text("Rehacer análisis aunque ya exista caché", style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = playAfter, onCheckedChange = { playAfter = it })
                    Text("Reproducir mezcla al terminar", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(sortMode, intensity, maxSec, forceReanalyze, playAfter) },
                modifier = Modifier.testTag("playlist_auto_mix_confirm")
            ) {
                Text("Generar mezcla")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun RenderMixedPlaylistFormatDialog(
    playlistName: String,
    onSelectFormat: (DjExportFormat) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renderizar mezcla a archivo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Exporta '$playlistName' como un único archivo continuo en Música/MuZicBit Mixes usando el motor 32-bit float.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DjExportFormat.entries.forEach { fmt ->
                    OutlinedButton(
                        onClick = { onSelectFormat(fmt) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("${fmt.label} (.${fmt.extension})")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

@Composable
fun SmartPlaylistDetailScreen(
    smartPlaylist: SmartPlaylist,
    libraryViewModel: LibraryViewModel,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    playlists: List<PlaylistSummary>,
    onBack: () -> Unit,
    onGenreClick: (String) -> Unit,
    onRequestAddSongToPlaylist: (Song) -> Unit,
    onRequestEditSongMetadata: ((Song) -> Unit)?,
    onRequestHideSongs: ((List<Song>) -> Unit)? = null,
    onRequestDeleteSongs: ((List<Song>, String?) -> Unit)? = null
) {
    val songs by libraryViewModel.observeSmartPlaylistSongs(smartPlaylist)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()
    var showAddCollectionToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    var songToRate by remember { mutableStateOf<Song?>(null) }

    val mosaicUris = remember(songs) {
        val byAlbum = songs.distinctBy { it.album.ifBlank { it.uri } }.map { it.uri }
        if (byAlbum.size >= 4) byAlbum.take(4) else songs.map { it.uri }.distinct().take(4)
    }
    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }
    val genres = remember(songs) {
        songs.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct()
    }

    val config = remember(smartPlaylist, songs.size, totalDurationMs, mosaicUris, genres) {
        MediaDetailHeaderConfig(
            title = smartPlaylist.name,
            primarySubtitle = "Playlist inteligente",
            statsLine = buildDetailStatsLine(
                songCount = songs.size,
                totalDurationMs = totalDurationMs
            ),
            description = smartPlaylist.rulesSummary(),
            genreTags = genres,
            artworkUris = mosaicUris,
            paletteSeedUri = mosaicUris.firstOrNull(),
            fallbackIcon = AppIcon.AUTO_AWESOME,
            showTrackNumberOrThumbToggle = true,
            defaultShowThumbnails = true,
            alwaysShowArtistInRows = true,
            enableMultiDiscGrouping = false,
            preserveManualOrderOnDefaultSort = true,
            defaultSortLabel = "Orden inteligente"
        )
    }

    MediaDetailScaffold(
        config = config,
        songs = songs,
        currentSongId = currentSongId,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        onBack = onBack,
        onPlayAll = { list -> libraryViewModel.playSongFromList(list, 0) },
        onShuffleAll = { list -> libraryViewModel.shufflePlaySongs(list) },
        onPlayNextCollection = { list -> libraryViewModel.playSongsNext(list) },
        onAddCollectionToQueue = { list -> libraryViewModel.addSongsToQueue(list) },
        onAddCollectionToPlaylist = { list -> showAddCollectionToPlaylist = list },
        onToggleCollectionFavorite = { list -> libraryViewModel.toggleCollectionFavorite(list) },
        onGenreClick = onGenreClick,
        onPlaySongAt = { list, idx ->
            val s = list[idx]
            if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
            else libraryViewModel.playSongFromList(list, idx)
        },
        onLongClickSong = { s -> libraryViewModel.toggleSongSelection(s.id) },
        onToggleSongSingle = { libraryViewModel.toggleSingle(it) },
        onToggleSongFavorite = { libraryViewModel.toggleFavorite(it) },
        onPlaySongNext = { libraryViewModel.playNext(it) },
        onAddSongToQueue = { libraryViewModel.addToQueue(it) },
        onAddSongToPlaylist = onRequestAddSongToPlaylist,
        onEditSongMetadata = onRequestEditSongMetadata,
        onHideSong = { song ->
            onRequestHideSongs?.invoke(listOf(song)) ?: libraryViewModel.hideSongs(listOf(song))
        },
        onDeleteSongFile = onRequestDeleteSongs?.let { cb -> { song -> cb(listOf(song), null) } },
        onHideCollection = { list ->
            onRequestHideSongs?.invoke(list) ?: libraryViewModel.hideSongs(list)
        },
        onDeleteCollectionFiles = onRequestDeleteSongs?.let { cb -> { list -> cb(list, smartPlaylist.name) } },
        ratingLookup = ratingLookup,
        onlineRatingLookup = onlineRatingLookup,
        onRateSong = { songToRate = it },
        showCollectionRatingHeader = true,
        detailMemoryKey = "library/smart-playlist-detail/${smartPlaylist.id}"
    )

    showAddCollectionToPlaylist?.let { targetSongs ->
        CollectionAddToPlaylistDialog(
            playlists = playlists,
            songCount = targetSongs.size,
            onSelectPlaylist = { pl ->
                libraryViewModel.addSongsToPlaylist(pl.id, targetSongs)
                showAddCollectionToPlaylist = null
            },
            onDismiss = { showAddCollectionToPlaylist = null }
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
}

@Composable
fun ArtistDetailScreen(
    artistName: String,
    libraryViewModel: LibraryViewModel,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    playlists: List<PlaylistSummary>,
    onBack: () -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenGenre: (String) -> Unit,
    onRequestAddSongToPlaylist: (Song) -> Unit,
    onRequestEditSongMetadata: ((Song) -> Unit)?,
    onRequestHideSongs: ((List<Song>) -> Unit)? = null,
    onRequestDeleteSongs: ((List<Song>, String?) -> Unit)? = null
) {
    val songs by libraryViewModel.observeArtistSongs(artistName)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()
    val onlineRatingSettings by libraryViewModel.onlineRatingSettings.collectAsStateWithLifecycle()
    val onlineLoadingKeys by libraryViewModel.onlineLoadingKeys.collectAsStateWithLifecycle()
    var showAddCollectionToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    var songToRate by remember { mutableStateOf<Song?>(null) }
    var showManualArtistMatchDialog by remember { mutableStateOf(false) }

    val epSettings by libraryViewModel.epSettings.collectAsStateWithLifecycle()
    val albumReleaseTypes by libraryViewModel.albumReleaseTypes.collectAsStateWithLifecycle()

    val artistReleases = remember(songs, artistName, albumReleaseTypes, epSettings.autoDetectMode) {
        songs.filter { !it.isSingle && it.album.isNotBlank() }
            .groupBy { it.album }
            .map { (albumName, tracks) ->
                val rawArtist = tracks.firstOrNull { com.example.model.ArtistParser.isMeaningfulArtist(it.albumArtist) }?.albumArtist
                    ?: artistName
                val key = com.example.model.ReleaseTypeDetector.buildAlbumKey(rawArtist, albumName)
                val dbType = albumReleaseTypes[key]?.first
                val type = when {
                    dbType != null -> dbType
                    epSettings.autoDetectMode != com.example.model.EpAutoDetectMode.NEVER &&
                        com.example.model.ReleaseTypeDetector.hasEpNameSuffix(albumName) -> com.example.model.ReleaseType.EP
                    else -> com.example.model.ReleaseType.ALBUM
                }
                AlbumSummary(
                    albumName = albumName,
                    albumArtist = rawArtist,
                    year = tracks.maxOfOrNull { it.year } ?: 0,
                    trackCount = tracks.size,
                    representativeUri = tracks.first().uri,
                    totalDurationMs = tracks.sumOf { it.durationMs },
                    releaseType = type
                )
            }
            .sortedByDescending { it.year }
    }
    val artistAlbums = remember(artistReleases) {
        artistReleases.filter { it.releaseType == com.example.model.ReleaseType.ALBUM }
    }
    val artistEps = remember(artistReleases) {
        artistReleases.filter { it.releaseType == com.example.model.ReleaseType.EP }
    }
    val artistSingles = remember(songs) {
        songs.filter { it.isSingle }
    }
    val mosaicUris = remember(artistReleases, songs) {
        val fromAlbums = artistReleases.map { it.representativeUri }
        if (fromAlbums.size >= 4) fromAlbums.take(4)
        else songs.map { it.uri }.distinct().take(4)
    }
    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }
    val genres = remember(songs) {
        songs.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct()
    }

    val config = remember(artistName, artistAlbums.size, artistEps.size, artistSingles.size, songs.size, totalDurationMs, mosaicUris, genres) {
        val summaryParts = buildList {
            if (artistAlbums.isNotEmpty()) add(if (artistAlbums.size == 1) "1 álbum" else "${artistAlbums.size} álbumes")
            if (artistEps.isNotEmpty()) add("${artistEps.size} EP")
            if (artistSingles.isNotEmpty()) add(if (artistSingles.size == 1) "1 sencillo" else "${artistSingles.size} sencillos")
        }
        MediaDetailHeaderConfig(
            title = artistName,
            primarySubtitle = summaryParts.joinToString(" · ").ifBlank { "Artista" },
            statsLine = buildDetailStatsLine(
                songCount = songs.size,
                totalDurationMs = totalDurationMs
            ),
            genreTags = genres,
            artworkUris = mosaicUris,
            paletteSeedUri = mosaicUris.firstOrNull(),
            fallbackIcon = AppIcon.ARTIST,
            showTrackNumberOrThumbToggle = true,
            defaultShowThumbnails = true,
            alwaysShowArtistInRows = false,
            albumArtistToCompare = artistName,
            enableMultiDiscGrouping = false,
            defaultSortLabel = "Por álbum y pista"
        )
    }

    val lastFmSettings by libraryViewModel.lastFmSettings.collectAsStateWithLifecycle()
    var lastFmArtistInfo by remember(artistName) { mutableStateOf<LastFmArtistInfo?>(null) }
    var lastFmArtistLoading by remember(artistName) { mutableStateOf(false) }

    LaunchedEffect(artistName, lastFmSettings.enabled, lastFmSettings.networkEnabled) {
        if (lastFmSettings.enabled && artistName.isNotBlank()) {
            lastFmArtistLoading = true
            lastFmArtistInfo = libraryViewModel.loadLastFmArtistInfo(artistName)?.getOrNull()
            lastFmArtistLoading = false
        }
    }

    val showArtistBioCard = lastFmSettings.enabled && (lastFmArtistLoading || lastFmArtistInfo != null)
    val artistOnlineKey = OnlineRatingKeyHelper.artistCacheKey(artistName)
    val artistOnlineRecord = onlineRatingLookup.forArtist(artistName)
    val isArtistOnlineLoading = artistOnlineKey in onlineLoadingKeys
    val artistUserSummary = remember(songs, ratingLookup) { ratingLookup.summarizeCollection(songs) }

    LaunchedEffect(artistName, onlineRatingSettings.enabled) {
        if (onlineRatingSettings.enabled && artistName.isNotBlank()) {
            libraryViewModel.loadOrRefreshArtistOnlineRating(artistName, forceRefresh = false)
        }
    }

    MediaDetailScaffold(
        config = config,
        songs = songs,
        currentSongId = currentSongId,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        onBack = onBack,
        onPlayAll = { list -> libraryViewModel.playSongFromList(list, 0) },
        onShuffleAll = { list -> libraryViewModel.shufflePlaySongs(list) },
        onPlayNextCollection = { list -> libraryViewModel.playSongsNext(list) },
        onAddCollectionToQueue = { list -> libraryViewModel.addSongsToQueue(list) },
        onAddCollectionToPlaylist = { list -> showAddCollectionToPlaylist = list },
        onToggleCollectionFavorite = { list -> libraryViewModel.toggleCollectionFavorite(list) },
        onGenreClick = onOpenGenre,
        onPlaySongAt = { list, idx ->
            val s = list[idx]
            if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
            else libraryViewModel.playSongFromList(list, idx)
        },
        onLongClickSong = { s -> libraryViewModel.toggleSongSelection(s.id) },
        onToggleSongSingle = { libraryViewModel.toggleSingle(it) },
        onToggleSongFavorite = { libraryViewModel.toggleFavorite(it) },
        onPlaySongNext = { libraryViewModel.playNext(it) },
        onAddSongToQueue = { libraryViewModel.addToQueue(it) },
        onAddSongToPlaylist = onRequestAddSongToPlaylist,
        onEditSongMetadata = onRequestEditSongMetadata,
        onHideSong = { song ->
            onRequestHideSongs?.invoke(listOf(song)) ?: libraryViewModel.hideSongs(listOf(song))
        },
        onDeleteSongFile = onRequestDeleteSongs?.let { cb -> { song -> cb(listOf(song), null) } },
        onHideCollection = { list ->
            onRequestHideSongs?.invoke(list) ?: libraryViewModel.hideSongs(list)
        },
        onDeleteCollectionFiles = onRequestDeleteSongs?.let { cb -> { list -> cb(list, artistName) } },
        ratingLookup = ratingLookup,
        onlineRatingLookup = onlineRatingLookup,
        onRateSong = { songToRate = it },
        showCollectionRatingHeader = true,
        detailMemoryKey = "library/artist-detail/$artistName",
        extraHeaderContent = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OnlineRatingsSectionCard(
                    title = "Valoraciones del artista",
                    userRating = artistUserSummary.averageRating,
                    userRatingSubtitle = artistUserSummary.formattedSummary(),
                    record = artistOnlineRecord,
                    onlineSettings = onlineRatingSettings,
                    isLoading = isArtistOnlineLoading,
                    showArtistDiscogsHint = true,
                    onRefresh = {
                        libraryViewModel.loadOrRefreshArtistOnlineRating(
                            artist = artistName,
                            forceRefresh = true
                        )
                    },
                    onOpenManualMatch = { showManualArtistMatchDialog = true }
                )
                if (showArtistBioCard) {
                    val info = lastFmArtistInfo
                    LastFmInfoCard(
                        title = "Biografía del artista (Last.fm)",
                        summary = info?.summary.orEmpty(),
                        fullText = info?.fullBio.orEmpty(),
                        listeners = info?.listeners ?: 0L,
                        playCount = info?.playCount ?: 0L,
                        tags = info?.tags.orEmpty(),
                        fromCache = info?.fromCache ?: false,
                        isLoading = lastFmArtistLoading
                    )
                }
                if (artistAlbums.isNotEmpty()) {
                    ArtistReleaseCarousel(
                        heading = "Álbumes",
                        releases = artistAlbums,
                        stripEpSuffix = epSettings.stripEpSuffixFromTitle,
                        onOpenAlbum = onOpenAlbum
                    )
                }
                if (artistEps.isNotEmpty()) {
                    ArtistReleaseCarousel(
                        heading = "EP",
                        releases = artistEps,
                        stripEpSuffix = epSettings.stripEpSuffixFromTitle,
                        onOpenAlbum = onOpenAlbum
                    )
                }
                if (artistSingles.isNotEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Sencillos",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        artistSingles.take(6).forEachIndexed { idx, single ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { libraryViewModel.playSongFromList(artistSingles, idx) }
                                    .padding(vertical = 6.dp)
                            ) {
                                SongArtwork(
                                    audioUri = single.uri,
                                    contentDescription = single.title,
                                    size = 40.dp,
                                    targetDecodePx = 160,
                                    fallbackIcon = AppIcon.MUSIC_NOTE
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = single.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = single.displayArtist(),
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
    )

    if (showManualArtistMatchDialog) {
        ManualOnlineMatchDialog(
            initialQuery = artistName,
            initialArtist = artistName,
            cachedCandidates = artistOnlineRecord?.candidates.orEmpty(),
            onSearch = { q ->
                libraryViewModel.searchManualOnlineCandidates(
                    targetType = OnlineRatingTargetType.ARTIST,
                    titleOrAlbum = q,
                    artist = artistName
                )
            },
            onSelectCandidate = { candidate ->
                libraryViewModel.applyManualOnlineMatch(
                    cacheKey = artistOnlineKey,
                    targetType = OnlineRatingTargetType.ARTIST,
                    stableKey = com.example.model.RatingKeyHelper.normalizePart(artistName),
                    displayTitle = artistName,
                    displayArtist = artistName,
                    displayAlbum = "",
                    candidate = candidate
                )
            },
            onDismiss = { showManualArtistMatchDialog = false }
        )
    }

    showAddCollectionToPlaylist?.let { targetSongs ->
        CollectionAddToPlaylistDialog(
            playlists = playlists,
            songCount = targetSongs.size,
            onSelectPlaylist = { pl ->
                libraryViewModel.addSongsToPlaylist(pl.id, targetSongs)
                showAddCollectionToPlaylist = null
            },
            onDismiss = { showAddCollectionToPlaylist = null }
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
}

@Composable
private fun ArtistReleaseCarousel(
    heading: String,
    releases: List<AlbumSummary>,
    stripEpSuffix: Boolean,
    onOpenAlbum: (AlbumSummary) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(8.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            items(releases, key = { "${heading}_${it.albumName}" }, contentType = { "artist_album_card" }) { album ->
                val shownTitle = album.displayTitle(stripEpSuffix)
                ElevatedCard(
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .width(122.dp)
                        .clickable { onOpenAlbum(album) }
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        SongArtwork(
                            audioUri = album.representativeUri,
                            contentDescription = shownTitle,
                            targetDecodePx = 280,
                            seed = album.albumName,
                            fallbackIcon = AppIcon.ALBUM,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = shownTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (album.year > 0) "${album.year} • ${album.trackCount} pistas" else "${album.trackCount} pistas",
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
fun GenreDetailScreen(
    genreName: String,
    libraryViewModel: LibraryViewModel,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    playlists: List<PlaylistSummary>,
    onBack: () -> Unit,
    onRequestAddSongToPlaylist: (Song) -> Unit,
    onRequestEditSongMetadata: ((Song) -> Unit)?,
    onRequestHideSongs: ((List<Song>) -> Unit)? = null,
    onRequestDeleteSongs: ((List<Song>, String?) -> Unit)? = null
) {
    val songs by libraryViewModel.observeGenreSongs(genreName)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()
    var showAddCollectionToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    var songToRate by remember { mutableStateOf<Song?>(null) }

    val mosaicUris = remember(songs) {
        val byAlbum = songs.distinctBy { it.album.ifBlank { it.uri } }.map { it.uri }
        if (byAlbum.size >= 4) byAlbum.take(4) else songs.map { it.uri }.distinct().take(4)
    }
    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }

    val config = remember(genreName, songs.size, totalDurationMs, mosaicUris) {
        MediaDetailHeaderConfig(
            title = genreName,
            primarySubtitle = "Género",
            statsLine = buildDetailStatsLine(
                songCount = songs.size,
                totalDurationMs = totalDurationMs
            ),
            artworkUris = mosaicUris,
            paletteSeedUri = mosaicUris.firstOrNull(),
            fallbackIcon = AppIcon.TAG,
            showTrackNumberOrThumbToggle = true,
            defaultShowThumbnails = true,
            alwaysShowArtistInRows = true,
            defaultSortLabel = "Por álbum y pista"
        )
    }

    MediaDetailScaffold(
        config = config,
        songs = songs,
        currentSongId = currentSongId,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        onBack = onBack,
        onPlayAll = { list -> libraryViewModel.playSongFromList(list, 0) },
        onShuffleAll = { list -> libraryViewModel.shufflePlaySongs(list) },
        onPlayNextCollection = { list -> libraryViewModel.playSongsNext(list) },
        onAddCollectionToQueue = { list -> libraryViewModel.addSongsToQueue(list) },
        onAddCollectionToPlaylist = { list -> showAddCollectionToPlaylist = list },
        onToggleCollectionFavorite = { list -> libraryViewModel.toggleCollectionFavorite(list) },
        onPlaySongAt = { list, idx ->
            val s = list[idx]
            if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
            else libraryViewModel.playSongFromList(list, idx)
        },
        onLongClickSong = { s -> libraryViewModel.toggleSongSelection(s.id) },
        onToggleSongSingle = { libraryViewModel.toggleSingle(it) },
        onToggleSongFavorite = { libraryViewModel.toggleFavorite(it) },
        onPlaySongNext = { libraryViewModel.playNext(it) },
        onAddSongToQueue = { libraryViewModel.addToQueue(it) },
        onAddSongToPlaylist = onRequestAddSongToPlaylist,
        onEditSongMetadata = onRequestEditSongMetadata,
        onHideSong = { song ->
            onRequestHideSongs?.invoke(listOf(song)) ?: libraryViewModel.hideSongs(listOf(song))
        },
        onDeleteSongFile = onRequestDeleteSongs?.let { cb -> { song -> cb(listOf(song), null) } },
        onHideCollection = { list ->
            onRequestHideSongs?.invoke(list) ?: libraryViewModel.hideSongs(list)
        },
        onDeleteCollectionFiles = onRequestDeleteSongs?.let { cb -> { list -> cb(list, genreName) } },
        ratingLookup = ratingLookup,
        onlineRatingLookup = onlineRatingLookup,
        onRateSong = { songToRate = it },
        detailMemoryKey = "library/genre-detail/$genreName"
    )

    showAddCollectionToPlaylist?.let { targetSongs ->
        CollectionAddToPlaylistDialog(
            playlists = playlists,
            songCount = targetSongs.size,
            onSelectPlaylist = { pl ->
                libraryViewModel.addSongsToPlaylist(pl.id, targetSongs)
                showAddCollectionToPlaylist = null
            },
            onDismiss = { showAddCollectionToPlaylist = null }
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
}

@Composable
fun FolderDetailScreen(
    folderPath: String,
    libraryViewModel: LibraryViewModel,
    currentSongId: Long?,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    playlists: List<PlaylistSummary>,
    onBack: () -> Unit,
    onGenreClick: (String) -> Unit,
    onRequestAddSongToPlaylist: (Song) -> Unit,
    onRequestEditSongMetadata: ((Song) -> Unit)?,
    onRequestHideSongs: ((List<Song>) -> Unit)? = null,
    onRequestDeleteSongs: ((List<Song>, String?) -> Unit)? = null
) {
    val songs by libraryViewModel.observeFolderSongs(folderPath)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()
    var showAddCollectionToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    var songToRate by remember { mutableStateOf<Song?>(null) }

    val mosaicUris = remember(songs) {
        val byAlbum = songs.distinctBy { it.album.ifBlank { it.uri } }.map { it.uri }
        if (byAlbum.size >= 4) byAlbum.take(4) else songs.map { it.uri }.distinct().take(4)
    }
    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }
    val genres = remember(songs) {
        songs.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val folderTitle = remember(folderPath) {
        folderPath.substringAfterLast('/').ifBlank { folderPath }
    }

    val config = remember(folderTitle, folderPath, songs.size, totalDurationMs, mosaicUris, genres) {
        MediaDetailHeaderConfig(
            title = folderTitle,
            primarySubtitle = folderPath,
            statsLine = buildDetailStatsLine(
                songCount = songs.size,
                totalDurationMs = totalDurationMs
            ),
            genreTags = genres,
            artworkUris = mosaicUris,
            paletteSeedUri = mosaicUris.firstOrNull(),
            fallbackIcon = AppIcon.FOLDER,
            showTrackNumberOrThumbToggle = true,
            defaultShowThumbnails = true,
            alwaysShowArtistInRows = true,
            enableMultiDiscGrouping = false,
            defaultSortLabel = "Orden de carpeta"
        )
    }

    MediaDetailScaffold(
        config = config,
        songs = songs,
        currentSongId = currentSongId,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        onBack = onBack,
        onPlayAll = { list -> libraryViewModel.playSongFromList(list, 0) },
        onShuffleAll = { list -> libraryViewModel.shufflePlaySongs(list) },
        onPlayNextCollection = { list -> libraryViewModel.playSongsNext(list) },
        onAddCollectionToQueue = { list -> libraryViewModel.addSongsToQueue(list) },
        onAddCollectionToPlaylist = { list -> showAddCollectionToPlaylist = list },
        onToggleCollectionFavorite = { list -> libraryViewModel.toggleCollectionFavorite(list) },
        onGenreClick = onGenreClick,
        onPlaySongAt = { list, idx ->
            val s = list[idx]
            if (selectionMode) libraryViewModel.toggleSongSelection(s.id)
            else libraryViewModel.playSongFromList(list, idx)
        },
        onLongClickSong = { s -> libraryViewModel.toggleSongSelection(s.id) },
        onToggleSongSingle = { libraryViewModel.toggleSingle(it) },
        onToggleSongFavorite = { libraryViewModel.toggleFavorite(it) },
        onPlaySongNext = { libraryViewModel.playNext(it) },
        onAddSongToQueue = { libraryViewModel.addToQueue(it) },
        onAddSongToPlaylist = onRequestAddSongToPlaylist,
        onEditSongMetadata = onRequestEditSongMetadata,
        onHideSong = { song ->
            onRequestHideSongs?.invoke(listOf(song)) ?: libraryViewModel.hideSongs(listOf(song))
        },
        onDeleteSongFile = onRequestDeleteSongs?.let { cb -> { song -> cb(listOf(song), null) } },
        onHideCollection = { list ->
            onRequestHideSongs?.invoke(list) ?: libraryViewModel.hideSongs(list)
        },
        onDeleteCollectionFiles = onRequestDeleteSongs?.let { cb -> { list -> cb(list, folderTitle) } },
        ratingLookup = ratingLookup,
        onlineRatingLookup = onlineRatingLookup,
        onRateSong = { songToRate = it },
        detailMemoryKey = "library/folder-detail/$folderPath"
    )

    showAddCollectionToPlaylist?.let { targetSongs ->
        CollectionAddToPlaylistDialog(
            playlists = playlists,
            songCount = targetSongs.size,
            onSelectPlaylist = { pl ->
                libraryViewModel.addSongsToPlaylist(pl.id, targetSongs)
                showAddCollectionToPlaylist = null
            },
            onDismiss = { showAddCollectionToPlaylist = null }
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
}

@Composable
private fun CollectionAddToPlaylistDialog(
    playlists: List<PlaylistSummary>,
    songCount: Int,
    onSelectPlaylist: (PlaylistSummary) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir $songCount pistas a playlist") },
        text = {
            if (playlists.isEmpty()) {
                Text("No hay otras playlists disponibles. Crea una desde la pestaña Playlists.")
            } else {
                Column {
                    playlists.forEach { pl ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlaylist(pl) }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                text = pl.name,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${pl.songCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}
