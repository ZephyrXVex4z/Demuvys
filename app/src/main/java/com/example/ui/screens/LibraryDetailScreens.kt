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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AlbumSummary
import com.example.model.AppIcon
import com.example.model.LastFmAlbumInfo
import com.example.model.LastFmArtistInfo
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingTargetType
import com.example.model.PlaylistSummary
import com.example.model.SmartPlaylist
import com.example.model.Song
import com.example.ui.components.BatchMetadataEditorSheet
import com.example.ui.components.LastFmInfoCard
import com.example.ui.components.ManualOnlineMatchDialog
import com.example.ui.components.MediaDetailHeaderConfig
import com.example.ui.components.MediaDetailScaffold
import com.example.ui.components.OnlineRatingsSectionCard
import com.example.ui.components.PlaylistEditDialog
import com.example.ui.components.SongArtwork
import com.example.ui.components.SongRatingPickerForSongDialog
import com.example.ui.components.SquareImageCropDialog
import com.example.ui.components.buildDetailStatsLine
import com.example.ui.viewmodel.LibraryViewModel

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

    val resolvedArtist = remember(songs, albumSummary) {
        albumSummary.albumArtist.ifBlank {
            songs.firstOrNull()?.albumArtist?.ifBlank { songs.firstOrNull()?.artist } ?: "Artista desconocido"
        }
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

    val config = remember(albumSummary.albumName, resolvedArtist, resolvedYear, songs.size, totalDurationMs, genres, coverUri, sharedMod) {
        MediaDetailHeaderConfig(
            title = albumSummary.albumName,
            primarySubtitle = resolvedArtist,
            isPrimarySubtitleClickable = true,
            statsLine = buildDetailStatsLine(
                year = resolvedYear,
                songCount = if (songs.isNotEmpty()) songs.size else albumSummary.trackCount,
                totalDurationMs = totalDurationMs
            ),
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
        extraHeaderContent = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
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
    val ratingLookup by libraryViewModel.ratingLookup.collectAsStateWithLifecycle()
    val ratingSettings by libraryViewModel.ratingSettings.collectAsStateWithLifecycle()
    val onlineRatingLookup by libraryViewModel.onlineRatingLookup.collectAsStateWithLifecycle()

    var showEditDetailsDialog by remember { mutableStateOf(false) }
    var pendingCropUri by remember { mutableStateOf<Uri?>(null) }
    var showAddCollectionToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    var songToRate by remember { mutableStateOf<Song?>(null) }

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
        showCollectionRatingHeader = true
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
        showCollectionRatingHeader = true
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

    val artistAlbums = remember(songs, artistName) {
        songs.filter { !it.isSingle && it.album.isNotBlank() }
            .groupBy { it.album }
            .map { (albumName, tracks) ->
                AlbumSummary(
                    albumName = albumName,
                    albumArtist = tracks.firstOrNull()?.albumArtist?.ifBlank { artistName } ?: artistName,
                    year = tracks.maxOfOrNull { it.year } ?: 0,
                    trackCount = tracks.size,
                    representativeUri = tracks.first().uri,
                    totalDurationMs = tracks.sumOf { it.durationMs }
                )
            }
            .sortedByDescending { it.year }
    }
    val mosaicUris = remember(artistAlbums, songs) {
        val fromAlbums = artistAlbums.map { it.representativeUri }
        if (fromAlbums.size >= 4) fromAlbums.take(4)
        else songs.map { it.uri }.distinct().take(4)
    }
    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }
    val genres = remember(songs) {
        songs.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct()
    }

    val config = remember(artistName, artistAlbums.size, songs.size, totalDurationMs, mosaicUris, genres) {
        val albumLabel = if (artistAlbums.size == 1) "1 álbum" else "${artistAlbums.size} álbumes"
        MediaDetailHeaderConfig(
            title = artistName,
            primarySubtitle = albumLabel,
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
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Álbumes",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(end = 8.dp)
                        ) {
                            items(artistAlbums, key = { it.albumName }, contentType = { "artist_album_card" }) { album ->
                                ElevatedCard(
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .width(122.dp)
                                        .clickable { onOpenAlbum(album) }
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        SongArtwork(
                                            audioUri = album.representativeUri,
                                            contentDescription = album.albumName,
                                            targetDecodePx = 280,
                                            seed = album.albumName,
                                            fallbackIcon = AppIcon.ALBUM,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1f)
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = album.albumName,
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
        onRateSong = { songToRate = it }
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
        onRateSong = { songToRate = it }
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
