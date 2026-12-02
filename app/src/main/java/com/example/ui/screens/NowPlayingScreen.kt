@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)

package com.example.ui.screens

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.coil.AlbumThemePalette
import com.example.data.coil.AudioArtRequest
import com.example.experience.CapabilityIds
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.AppThemeMode
import com.example.model.EffectsLevel
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.FontStyle
import com.example.model.FontZone
import com.example.model.LrcDocument
import com.example.model.LufsTelemetry
import com.example.model.LyricsPanelSize
import com.example.model.LyricsSettings
import com.example.model.PersonalizationSettings
import com.example.model.PlayerBackgroundMode
import com.example.model.PlayerGesturesConfig
import com.example.model.PlayerStyle
import com.example.model.RepeatMode
import com.example.model.Song
import com.example.model.WaveformConfig
import com.example.model.WaveformStyle
import com.example.ui.components.AudioDiagnosticsSheet
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.BatchLyricsImportReportDialog
import com.example.ui.components.CastCompatibilityDialog
import com.example.ui.components.CastDevicePickerSheet
import com.example.ui.components.CastRouteIconButton
import com.example.ui.components.CastStatusAndDspNoticeBanner
import com.example.ui.components.CavaVisualizer
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.LyricsCustomizationSheet
import com.example.ui.components.LyricsImportErrorDialog
import com.example.ui.components.LyricsImportPreviewDialog
import com.example.ui.components.LyricsProvidersSheet
import com.example.ui.components.ManualOnlineMatchDialog
import com.example.ui.components.NowPlayingLyricsLayout
import com.example.ui.components.OnlineCommunityBadge
import com.example.ui.components.OnlineLyricsSearchSheet
import com.example.ui.components.SavedLyricsManagerSheet
import com.example.ui.components.SingleMetadataEditorSheet
import com.example.ui.components.SkeuomorphicPlayerView
import com.example.ui.components.SongArtwork
import com.example.ui.components.SongRatingPickerForSongDialog
import com.example.ui.components.SongTechnicalInfoDialog
import com.example.ui.components.StarRatingBar
import com.example.ui.components.formatDurationMs
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalFontResolver
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalTypographyConfig
import com.example.ui.theme.LocalUserSettings
import com.example.ui.theme.ZephyrMotion
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class NowPlayingLaunchMode {
    PLAYER,
    LYRICS,
    QUEUE
}

/**
 * Pantalla "Reproduciendo ahora" estilo Poweramp con soporte de modos (Moderno, Vinilo,
 * Minimalista, Esqueumórfico), transición compartida de carátula, deslizamiento para minimizar,
 * gestos táctiles, barra de forma de onda aislada a 60fps y letras LRC personalizables.
 */
@Composable
fun NowPlayingScreen(
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    onClose: () -> Unit,
    onOpenEqualizer: () -> Unit,
    isEmbeddedTab: Boolean = false,
    modifier: Modifier = Modifier,
    launchMode: NowPlayingLaunchMode = NowPlayingLaunchMode.PLAYER,
    launchTrigger: Int = 0,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val settings = LocalUserSettings.current
    val animLevel = LocalAnimationLevel.current
    val fxLevel = LocalEffectsLevel.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    val caps = LocalCapabilities.current
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canEditMeta = caps.isEnabled(CapabilityIds.METADATA_EDITOR)
    val canSingles = caps.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
    val canLabVis = caps.isEnabled(CapabilityIds.LAB_VISUALIZERS)
    val canLabLufs = caps.isEnabled(CapabilityIds.LAB_LUFS)
    val canAutoLyrics = caps.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO)
    val canAdvancedFonts = caps.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED)
    val canRatings = caps.isEnabled(CapabilityIds.RATINGS_CORE)
    val canRatingsOnline = caps.isEnabled(CapabilityIds.RATINGS_ONLINE)
    val typographyConfig = LocalTypographyConfig.current
    val fontResolver = LocalFontResolver.current

    val effectivePersonalization = if (canFullCustom) settings.personalization else PersonalizationSettings()
    val effectivePlayerStyle = if (canFullCustom) settings.playerStyle else PlayerStyle.MODERN
    val effectiveShowVisualizer = if (canFullCustom) settings.showVisualizer else true
    val effectiveVisualizerStyle = if (canLabVis) settings.zephyrLab.experimentalVisualizerStyle else ExperimentalVisualizerStyle.SPECTRUM
    val effectiveLyricsSettings = if (canFullCustom) settings.lyrics else LyricsSettings()
    val effectiveFontStyle = if (canFullCustom) settings.fontStyle else FontStyle.DEFAULT
    val effectiveAnimations = animLevel != AnimationLevel.OFF
    val isAmoledTheme = (if (canFullCustom) settings.themeMode else AppThemeMode.AUTO) == AppThemeMode.AMOLED
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // Colección aislada SIN positionMs para evitar recomponer la pantalla entera cada 200ms
    val playbackState by playerViewModel.playbackMetaState.collectAsStateWithLifecycle()
    val visualizerBars by playerViewModel.visualizerBars.collectAsStateWithLifecycle()
    val waveformSamples by playerViewModel.waveformSamples.collectAsStateWithLifecycle()
    val lufsTelemetry by playerViewModel.lufsTelemetry.collectAsStateWithLifecycle()
    val lyrics by playerViewModel.lyrics.collectAsStateWithLifecycle()
    val lyricsResolution by playerViewModel.lyricsResolution.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val albumPalette by playerViewModel.albumPalette.collectAsStateWithLifecycle()
    val dspTelemetry by playerViewModel.dspTelemetry.collectAsStateWithLifecycle()
    val activeDevice by playerViewModel.activeDevice.collectAsStateWithLifecycle()
    val onlineSearchResults by playerViewModel.onlineSearchResults.collectAsStateWithLifecycle()
    val isSearchingOnlineLyrics by playerViewModel.isSearchingOnlineLyrics.collectAsStateWithLifecycle()
    val onlineLyricsError by playerViewModel.onlineLyricsError.collectAsStateWithLifecycle()
    val savedLyrics by settingsViewModel.savedLyrics.collectAsStateWithLifecycle()
    val savedLyricsCount by settingsViewModel.savedLyricsCount.collectAsStateWithLifecycle()
    val bulkLyricsProgress by settingsViewModel.bulkLyricsProgress.collectAsStateWithLifecycle()
    val pendingLyricsJobsCount by settingsViewModel.pendingLyricsJobsCount.collectAsStateWithLifecycle()
    val lyricsImportPreview by playerViewModel.lyricsImportPreview.collectAsStateWithLifecycle()
    val lyricsImportError by playerViewModel.lyricsImportError.collectAsStateWithLifecycle()
    val lyricsProvidersUiState by settingsViewModel.lyricsProvidersUiState.collectAsStateWithLifecycle()
    val batchLyricsImportReport by settingsViewModel.batchLyricsImportReport.collectAsStateWithLifecycle()
    val isBatchImportingLyrics by settingsViewModel.isBatchImportingLyrics.collectAsStateWithLifecycle()
    val ratingSettings by playerViewModel.ratingSettings.collectAsStateWithLifecycle()
    val currentSongRating by playerViewModel.currentSongRating.collectAsStateWithLifecycle()
    val onlineRatingSettings by playerViewModel.onlineRatingSettings.collectAsStateWithLifecycle()
    val currentSongOnlineRating by playerViewModel.currentSongOnlineRating.collectAsStateWithLifecycle()
    val isOnlineRatingLoading by playerViewModel.isOnlineRatingLoading.collectAsStateWithLifecycle()
    val castState by playerViewModel.castUiState.collectAsStateWithLifecycle()

    var showLyricsMode by remember { mutableStateOf(launchMode == NowPlayingLaunchMode.LYRICS) }
    var isLyricsFullscreen by remember(effectiveLyricsSettings.panelSize) {
        mutableStateOf(effectiveLyricsSettings.panelSize == LyricsPanelSize.FULL)
    }
    var showLyricsOptionsSheet by remember { mutableStateOf(false) }
    var showOnlineLyricsSearchSheet by remember { mutableStateOf(false) }
    var showSavedLyricsManagerSheet by remember { mutableStateOf(false) }
    var showLyricsProvidersSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(launchMode == NowPlayingLaunchMode.QUEUE) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showMetadataEditor by remember { mutableStateOf(false) }
    var showDiagnosticsSheet by remember { mutableStateOf(false) }
    var showTechInfoDialog by remember { mutableStateOf(false) }
    var showManualOnlineMatchDialog by remember { mutableStateOf(false) }
    var showMoreActionsMenu by remember { mutableStateOf(false) }
    var showRatingDialog by remember { mutableStateOf(false) }
    var showCastSheet by remember { mutableStateOf(false) }

    val importSingleLyricsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            playerViewModel.inspectLyricsImport(uri)
        }
    }

    val importBatchLyricsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            settingsViewModel.importBatchLyrics(uris)
        }
    }

    LaunchedEffect(batchLyricsImportReport) {
        if (batchLyricsImportReport != null) {
            playerViewModel.reloadCurrentLyrics()
        }
    }

    LaunchedEffect(launchTrigger, launchMode) {
        if (launchTrigger > 0) {
            when (launchMode) {
                NowPlayingLaunchMode.PLAYER -> {
                    showLyricsMode = false
                    showQueueSheet = false
                }
                NowPlayingLaunchMode.LYRICS -> {
                    showQueueSheet = false
                    showLyricsMode = true
                }
                NowPlayingLaunchMode.QUEUE -> {
                    showQueueSheet = true
                }
            }
        }
    }

    val song = playbackState.currentSong

    LaunchedEffect(song?.id, onlineRatingSettings.enabled, canRatingsOnline) {
        if (song != null && canRatingsOnline && onlineRatingSettings.enabled) {
            playerViewModel.loadOrRefreshOnlineRating(song, forceRefresh = false)
        }
    }

    // Predictive Back y deslizamiento vertical interactivo para minimizar la pantalla
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 128.dp.toPx() }
    var dragDismissOffsetY by remember { mutableFloatStateOf(0f) }
    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }

    if (!isEmbeddedTab) {
        PredictiveBackHandler(enabled = true) { progress ->
            try {
                progress.collect { backEvent ->
                    predictiveBackProgress = backEvent.progress
                }
                predictiveBackProgress = 0f
                onClose()
            } catch (e: CancellationException) {
                predictiveBackProgress = 0f
                throw e
            }
        }
    }

    val animatedDragY by animateFloatAsState(
        targetValue = dragDismissOffsetY + (predictiveBackProgress * 72f),
        animationSpec = ZephyrMotion.snappySpring(animLevel),
        label = "np_dismiss_drag_y"
    )
    val dragScale = (1f - (animatedDragY / 1800f).coerceIn(0f, 0.08f) - predictiveBackProgress * 0.06f)
        .coerceIn(0.88f, 1f)

    // Seguimiento de dirección de cambio de pista para AnimatedContent
    var prevTrackIndex by remember { mutableIntStateOf(playbackState.currentIndex) }
    var slideDirection by remember { mutableIntStateOf(1) }
    LaunchedEffect(song?.id, playbackState.currentIndex) {
        val nextIdx = playbackState.currentIndex
        slideDirection = if (nextIdx >= prevTrackIndex) 1 else -1
        prevTrackIndex = nextIdx
    }

    // Mantener pantalla encendida mientras se ven las letras (si está habilitado)
    val hostView = LocalView.current
    DisposableEffect(hostView, showLyricsMode, effectiveLyricsSettings.keepScreenOn) {
        val shouldKeepOn = showLyricsMode && effectiveLyricsSettings.keepScreenOn
        if (shouldKeepOn) {
            hostView.keepScreenOn = true
        }
        onDispose {
            if (shouldKeepOn) {
                hostView.keepScreenOn = false
            }
        }
    }

    val swipeToDismissMod = if (!isEmbeddedTab && !showLyricsMode) {
        Modifier.pointerInput(Unit) {
            detectVerticalDragGestures(
                onVerticalDrag = { _, dragAmount ->
                    if (dragAmount > 0f || dragDismissOffsetY > 0f) {
                        dragDismissOffsetY = (dragDismissOffsetY + dragAmount).coerceAtLeast(0f)
                    }
                },
                onDragEnd = {
                    if (dragDismissOffsetY >= dismissThresholdPx) {
                        dragDismissOffsetY = 0f
                        onClose()
                    } else {
                        dragDismissOffsetY = 0f
                    }
                },
                onDragCancel = { dragDismissOffsetY = 0f }
            )
        }
    } else Modifier

    val sharedArtworkModifier = if (
        sharedTransitionScope != null &&
        animatedVisibilityScope != null &&
        song != null &&
        animLevel != AnimationLevel.OFF
    ) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                state = rememberSharedContentState(key = "now_playing_artwork_${song.uri}"),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = { _, _ ->
                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                }
            )
        }
    } else Modifier

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = animatedDragY
                scaleX = dragScale
                scaleY = dragScale
            }
            .background(MaterialTheme.colorScheme.background)
    ) {
        NowPlayingBackdrop(
            personalization = effectivePersonalization,
            songUri = song?.uri,
            albumPalette = albumPalette,
            albumAccentColor = albumAccentColor,
            animLevel = animLevel
        )
        if (effectivePersonalization.cava.useAsPlayerBackground && song != null) {
            CavaVisualizer(
                bars = visualizerBars,
                config = effectivePersonalization.cava,
                isPlaying = playbackState.isPlaying,
                albumAccentColor = albumAccentColor ?: albumPalette?.primary,
                backgroundMode = true,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("cava_background_visualizer")
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (showLyricsMode) 1100.dp else 620.dp)
                .align(Alignment.Center)
                .padding(horizontal = if (showLyricsMode) 14.dp else 20.dp, vertical = 10.dp)
        ) {
            if (!isEmbeddedTab) {
                // Pill táctil superior para arrastrar y minimizar estilo Poweramp
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(swipeToDismissMod)
                        .padding(vertical = 4.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                    ) {}
                }
            }

            // Barra superior compacta estilo Poweramp
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(swipeToDismissMod)
            ) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("close_now_playing")) {
                    AppVectorIcon(
                        icon = if (isEmbeddedTab) AppIcon.ARROW_BACK else AppIcon.EXPAND_MORE,
                        contentDescription = if (isEmbeddedTab) "Volver a biblioteca" else "Minimizar reproductor"
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "REPRODUCIENDO AHORA",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (canTechInfo) {
                        Text(
                            text = buildString {
                                append(playbackState.outputEncodingLabel)
                                if (playbackState.outputSampleRateHz > 0) {
                                    append(" • ${playbackState.outputSampleRateHz / 1000} kHz")
                                }
                                activeDevice?.let { append(" • ${it.deviceType.label}") }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                CastRouteIconButton(
                    castState = castState,
                    onClick = { showCastSheet = true },
                    testTagName = "now_playing_cast_button"
                )
                if (canTechInfo) {
                    IconButton(
                        onClick = { showDiagnosticsSheet = true },
                        modifier = Modifier.testTag("now_playing_diagnostics_button")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.GRAPHIC_EQ,
                            contentDescription = "Diagnóstico de audio",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                if (canFullCustom && showLyricsMode) {
                    IconButton(
                        onClick = { showLyricsOptionsSheet = true },
                        modifier = Modifier.testTag("lyrics_topbar_options_button")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.TUNE,
                            contentDescription = "Opciones de letras",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = { showLyricsMode = !showLyricsMode },
                    modifier = Modifier.testTag("toggle_lyrics_button")
                ) {
                    AppVectorIcon(
                        icon = AppIcon.LYRICS,
                        contentDescription = "Letras sincronizadas",
                        tint = if (showLyricsMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (song == null) {
                Spacer(modifier = Modifier.height(80.dp))
                Text(
                    text = "Ninguna pista en reproducción",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            Spacer(modifier = Modifier.height(10.dp))

            CastStatusAndDspNoticeBanner(
                castState = castState,
                onOpenDevices = { showCastSheet = true },
                onDisconnect = { playerViewModel.disconnectCast() },
                onRetry = { playerViewModel.retryCastConnection() },
                onDismissError = { playerViewModel.dismissCastError() },
                modifier = Modifier.padding(bottom = 8.dp)
            )

            if (showLyricsMode) {
                val songOffsetMs = settings.lyricsSongOffsets[song.uri] ?: 0L
                NowPlayingLyricsLayout(
                    song = song,
                    playbackState = playbackState,
                    positionMsFlow = playerViewModel.playbackPositionMs,
                    lyrics = lyrics,
                    lyricsResolution = lyricsResolution,
                    albumAccentColor = albumAccentColor,
                    lyricsSettings = effectiveLyricsSettings,
                    appFontStyle = effectiveFontStyle,
                    songOffsetMs = songOffsetMs,
                    showFpsMeter = settings.zephyrLab.lyricsFpsMeterEnabled,
                    isLyricsFullscreen = isLyricsFullscreen,
                    canCustomizeLyrics = canFullCustom,
                    canEditMeta = canEditMeta,
                    canTechInfo = canTechInfo,
                    canSingles = canSingles,
                    showMoreActionsMenu = showMoreActionsMenu,
                    onToggleMoreActionsMenu = { showMoreActionsMenu = it },
                    onSetLyricsFullscreen = { isLyricsFullscreen = it },
                    onCloseLyrics = { showLyricsMode = false },
                    onToggleFavorite = { playerViewModel.toggleFavoriteCurrent() },
                    onTogglePlayPause = { playerViewModel.togglePlayPause() },
                    onNext = { playerViewModel.next() },
                    onPrevious = { playerViewModel.previous() },
                    onToggleShuffle = { playerViewModel.toggleShuffle() },
                    onCycleRepeat = { playerViewModel.cycleRepeat() },
                    onSeekTo = { playerViewModel.seekTo(it) },
                    onAdjustOffset = { delta -> settingsViewModel.adjustSongLyricsOffset(song.uri, delta) },
                    onOpenOptions = { showLyricsOptionsSheet = true },
                    onOpenOnlineSearch = { showOnlineLyricsSearchSheet = true },
                    onImportLyrics = { importSingleLyricsLauncher.launch(arrayOf("*/*")) },
                    onSaveLrcBesideSong = { playerViewModel.saveCurrentLyricsBesideSong() },
                    onSelectVersion = { choice -> playerViewModel.switchLyricsVersion(choice) },
                    onOpenQueue = { showQueueSheet = true },
                    onOpenEqualizer = onOpenEqualizer,
                    waveformSection = { compact ->
                        NowPlayingWaveformAndTimeSection(
                            songSeed = song.id,
                            durationMs = playbackState.durationMs,
                            positionMsFlow = playerViewModel.playbackPositionMs,
                            waveformConfig = effectivePersonalization.waveform,
                            onSeekTo = { playerViewModel.seekTo(it) },
                            compact = compact
                        )
                    },
                    moreMenuItems = { onDismiss ->
                        if (canRatings) {
                            DropdownMenuItem(
                                text = { Text("Calificar canción...") },
                                leadingIcon = { AppVectorIcon(AppIcon.STAR, null, size = 20.dp) },
                                onClick = {
                                    onDismiss()
                                    showRatingDialog = true
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                val timerLabel = when {
                                    playbackState.sleepAfterCurrentTrack -> "Temporizador: Fin pista"
                                    playbackState.sleepTimerRemainingMs != null ->
                                        "Temporizador (${formatDurationMs(playbackState.sleepTimerRemainingMs!!)})"
                                    else -> "Temporizador de apagado"
                                }
                                Text(timerLabel)
                            },
                            leadingIcon = { AppVectorIcon(AppIcon.BEDTIME, null, size = 20.dp) },
                            onClick = {
                                onDismiss()
                                showSleepDialog = true
                            }
                        )
                        if (canSingles) {
                            DropdownMenuItem(
                                text = {
                                    Text(if (song.isSingle) "Quitar marca de Sencillo" else "Marcar como Sencillo")
                                },
                                leadingIcon = { AppVectorIcon(AppIcon.ALBUM, null, size = 20.dp) },
                                onClick = {
                                    onDismiss()
                                    playerViewModel.toggleSingleCurrent()
                                }
                            )
                        }
                        if (canEditMeta) {
                            DropdownMenuItem(
                                text = { Text("Editar metadatos") },
                                leadingIcon = { AppVectorIcon(AppIcon.EDIT, null, size = 20.dp) },
                                onClick = {
                                    onDismiss()
                                    showMetadataEditor = true
                                }
                            )
                        }
                        if (canTechInfo) {
                            DropdownMenuItem(
                                text = { Text("Diagnóstico de audio") },
                                leadingIcon = { AppVectorIcon(AppIcon.GRAPHIC_EQ, null, size = 20.dp) },
                                onClick = {
                                    onDismiss()
                                    showDiagnosticsSheet = true
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Información técnica") },
                            leadingIcon = { AppVectorIcon(AppIcon.INFO, null, size = 20.dp) },
                            onClick = {
                                onDismiss()
                                showTechInfoDialog = true
                            }
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    val useSkeuomorphicDeck = effectivePlayerStyle == PlayerStyle.SKEUOMORPHIC
                    val useCavaInPlayer = effectivePersonalization.cava.enabledInPlayer ||
                        effectiveVisualizerStyle == ExperimentalVisualizerStyle.CAVA

                    if (useSkeuomorphicDeck) {
                        SkeuomorphicPlayerView(
                            song = song,
                            playbackState = playbackState,
                            positionMsFlow = playerViewModel.playbackPositionMs,
                            visualizerBars = visualizerBars,
                            showVisualizer = effectiveShowVisualizer,
                            visualizerStyle = effectiveVisualizerStyle,
                            cavaConfig = effectivePersonalization.cava,
                            albumAccentColor = albumAccentColor ?: albumPalette?.primary,
                            isDarkTheme = isDarkTheme,
                            isAmoledTheme = isAmoledTheme,
                            canTechInfo = canTechInfo,
                            onSeekTo = { playerViewModel.seekTo(it) },
                            onTogglePlayPause = { playerViewModel.togglePlayPause() },
                            onNext = { playerViewModel.next() },
                            onPrevious = { playerViewModel.previous() },
                            onToggleShuffle = { playerViewModel.toggleShuffle() },
                            onCycleRepeat = { playerViewModel.cycleRepeat() },
                            onToggleFavorite = { playerViewModel.toggleFavoriteCurrent() },
                            onOpenLyrics = { showLyricsMode = true },
                            onOpenDiagnostics = { showDiagnosticsSheet = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (canRatings || canEditMeta) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (canRatings) {
                                    StarRatingBar(
                                        rating = currentSongRating,
                                        allowHalfStars = ratingSettings.allowHalfStars,
                                        onRatingChange = { playerViewModel.rateCurrentSong(it) },
                                        starSize = 22.dp,
                                        touchTargetSize = 42.dp,
                                        showNumericLabel = true,
                                        testTagPrefix = "now_playing_skeuo"
                                    )
                                } else {
                                    Spacer(modifier = Modifier.width(1.dp))
                                }
                                if (canEditMeta) {
                                    TextButton(
                                        onClick = { showMetadataEditor = true },
                                        modifier = Modifier.testTag("now_playing_edit_metadata_button")
                                    ) {
                                        AppVectorIcon(AppIcon.EDIT, contentDescription = null, size = 16.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Editar")
                                    }
                                }
                            }
                        }
                    } else {
                        val bassEnergy = remember(visualizerBars, playbackState.isPlaying, animLevel) {
                            if (!playbackState.isPlaying || animLevel != AnimationLevel.NORMAL || visualizerBars.isEmpty()) {
                                0f
                            } else {
                                val bands = minOf(6, visualizerBars.size)
                                var sum = 0f
                                for (i in 0 until bands) sum += visualizerBars[i]
                                (sum / bands.toFloat()).coerceIn(0f, 1f)
                            }
                        }
                        val pulseScale by animateFloatAsState(
                            targetValue = 1f + bassEnergy * 0.030f,
                            animationSpec = if (animLevel == AnimationLevel.NORMAL) {
                                spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                            } else {
                                snap()
                            },
                            label = "artwork_bass_pulse"
                        )

                        PlayerArtworkHero(
                            song = song,
                            isPlaying = playbackState.isPlaying,
                            playerStyle = effectivePlayerStyle,
                            animLevel = animLevel,
                            fxLevel = fxLevel,
                            slideDirection = slideDirection,
                            pulseScale = pulseScale,
                            artworkSharedModifier = sharedArtworkModifier,
                            gestures = effectivePersonalization.gestures,
                            onSeekDeltaMs = { deltaMs ->
                                val curPos = playerViewModel.playbackPositionMs.value
                                val nextPos = (curPos + deltaMs).coerceIn(0L, playbackState.durationMs.coerceAtLeast(1L))
                                playerViewModel.seekTo(nextPos)
                            },
                            onNextTrack = { playerViewModel.next() },
                            onPrevTrack = { playerViewModel.previous() },
                            onMinimize = onClose,
                            onOpenLyrics = { showLyricsMode = true }
                        )

                Spacer(modifier = Modifier.height(14.dp))

                // Visualizador opcional en tiempo real (CAVA configurable o Zephyr Lab)
                if (effectiveShowVisualizer && effectivePlayerStyle != PlayerStyle.MINIMAL) {
                    if (useCavaInPlayer) {
                        CavaVisualizer(
                            bars = visualizerBars,
                            config = effectivePersonalization.cava,
                            isPlaying = playbackState.isPlaying,
                            albumAccentColor = albumAccentColor ?: albumPalette?.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("player_cava_visualizer")
                        )
                    } else {
                        LiveAudioVisualizer(
                            bars = visualizerBars,
                            waveformSamples = waveformSamples,
                            lufsTelemetry = lufsTelemetry,
                            style = effectiveVisualizerStyle,
                            isPlaying = playbackState.isPlaying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // Metadatos e insignia Hi-Res estilo Poweramp
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val playerZoneConfig = typographyConfig.styleForZone(FontZone.PLAYER)
                        val titleTextStyle = fontResolver.resolveZoneTextStyle(
                            baseStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            zone = FontZone.PLAYER,
                            settings = typographyConfig,
                            advancedZonesEnabled = canAdvancedFonts,
                            accentColor = MaterialTheme.colorScheme.primary,
                            fallbackColor = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = fontResolver.applyTransform(song.title, playerZoneConfig.textTransform),
                            style = titleTextStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val subtitleBase = if (canSingles && song.isSingle) {
                            "${song.artist} • Sencillo"
                        } else {
                            "${song.artist} — ${song.album}"
                        }
                        Text(
                            text = subtitleBase,
                            style = fontResolver.resolveZoneTextStyle(
                                baseStyle = MaterialTheme.typography.bodyMedium,
                                zone = FontZone.PLAYER,
                                settings = typographyConfig,
                                advancedZonesEnabled = canAdvancedFonts,
                                accentColor = MaterialTheme.colorScheme.primary,
                                fallbackColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (canEditMeta) {
                        IconButton(
                            onClick = { showMetadataEditor = true },
                            modifier = Modifier.testTag("now_playing_edit_metadata_button")
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.EDIT,
                                contentDescription = "Editar metadatos",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { playerViewModel.toggleFavoriteCurrent() }) {
                        AppVectorIcon(
                            icon = if (song.isFavorite) AppIcon.FAVORITE else AppIcon.FAVORITE_BORDER,
                            contentDescription = "Favorito",
                            tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (canTechInfo) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDiagnosticsSheet = true }
                    ) {
                        val info = song.formatInfo()
                        AudioQualityBadge(
                            text = info.toDisplayBadge(),
                            isHiRes = info.isHiRes
                        )
                        if (song.lrcUri != null) {
                            AudioQualityBadge(text = "LRC", isHiRes = true)
                        }
                        activeDevice?.let { dev ->
                            AudioQualityBadge(text = dev.deviceType.label, isHiRes = dev.isUsbDac)
                        }
                        if (canLabLufs && settings.zephyrLab.lufsAnalysisEnabled && lufsTelemetry.integratedLufs > -69f) {
                            AudioQualityBadge(
                                text = "${String.format("%.1f", lufsTelemetry.integratedLufs)} LUFS",
                                isHiRes = true
                            )
                        }
                    }
                }

                if (canRatings || canRatingsOnline || currentSongOnlineRating != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (canRatings) {
                            StarRatingBar(
                                rating = currentSongRating,
                                allowHalfStars = ratingSettings.allowHalfStars,
                                onRatingChange = { playerViewModel.rateCurrentSong(it) },
                                starSize = 24.dp,
                                touchTargetSize = 48.dp,
                                showNumericLabel = true,
                                testTagPrefix = "now_playing"
                            )
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }
                        if (canRatingsOnline || currentSongOnlineRating != null) {
                            val commRating = currentSongOnlineRating?.bestCommunityRating()
                            TextButton(
                                onClick = { showTechInfoDialog = true },
                                modifier = Modifier.testTag("now_playing_online_ratings_button")
                            ) {
                                if (commRating != null && commRating > 0f) {
                                    OnlineCommunityBadge(rating = commRating)
                                    Spacer(modifier = Modifier.width(4.dp))
                                } else {
                                    AppVectorIcon(AppIcon.PUBLIC, contentDescription = null, size = 15.dp)
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                Text(
                                    text = "Comunidad",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Barra de forma de onda gruesa y táctil aislada de recomposiciones globales
                NowPlayingWaveformAndTimeSection(
                    songSeed = song.id,
                    durationMs = playbackState.durationMs,
                    positionMsFlow = playerViewModel.playbackPositionMs,
                    waveformConfig = effectivePersonalization.waveform,
                    onSeekTo = { playerViewModel.seekTo(it) }
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Controles principales grandes de reproducción con morphing M3 Expressive y háptica
                val playPauseCorner by animateDpAsState(
                    targetValue = if (playbackState.isPlaying) 20.dp else 38.dp,
                    animationSpec = ZephyrMotion.snappySpring(animLevel),
                    label = "np_play_pause_morph"
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            playerViewModel.toggleShuffle()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.SHUFFLE,
                            contentDescription = "Aleatorio",
                            tint = if (playbackState.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            playerViewModel.previous()
                        },
                        modifier = Modifier.size(56.dp)
                    ) {
                        AppVectorIcon(AppIcon.SKIP_PREVIOUS, contentDescription = "Anterior", size = 38.dp)
                    }

                    FilledIconButton(
                        onClick = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            playerViewModel.togglePlayPause()
                        },
                        shape = RoundedCornerShape(playPauseCorner),
                        modifier = Modifier
                            .size(76.dp)
                            .testTag("now_playing_play_pause")
                    ) {
                        AppVectorIcon(
                            icon = if (playbackState.isPlaying) AppIcon.PAUSE else AppIcon.PLAY,
                            contentDescription = if (playbackState.isPlaying) "Pausar" else "Reproducir",
                            size = 42.dp
                        )
                    }

                    IconButton(
                        onClick = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            playerViewModel.next()
                        },
                        modifier = Modifier.size(56.dp)
                    ) {
                        AppVectorIcon(AppIcon.SKIP_NEXT, contentDescription = "Siguiente", size = 38.dp)
                    }

                    IconButton(
                        onClick = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            playerViewModel.cycleRepeat()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        AppVectorIcon(
                            icon = if (playbackState.repeatMode == RepeatMode.ONE) AppIcon.REPEAT_ONE else AppIcon.REPEAT,
                            contentDescription = "Repetir",
                            tint = if (playbackState.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Fila inferior estilo Poweramp: Cola, Letras, EQ, Sleep y Más opciones
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                ) {
                    TextButton(onClick = { showQueueSheet = true }) {
                        AppVectorIcon(AppIcon.QUEUE, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Cola (${playbackState.queue.size})", maxLines = 1)
                    }

                    TextButton(onClick = { showLyricsMode = !showLyricsMode }) {
                        AppVectorIcon(
                            AppIcon.LYRICS,
                            null,
                            tint = if (showLyricsMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            size = 18.dp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Letras", maxLines = 1)
                    }

                    TextButton(onClick = onOpenEqualizer) {
                        AppVectorIcon(AppIcon.EQUALIZER, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("EQ", maxLines = 1)
                    }

                    Box {
                        IconButton(onClick = { showMoreActionsMenu = true }) {
                            AppVectorIcon(AppIcon.MORE_HORIZ, contentDescription = "Más opciones")
                        }
                        DropdownMenu(
                            expanded = showMoreActionsMenu,
                            onDismissRequest = { showMoreActionsMenu = false }
                        ) {
                            if (canRatings) {
                                DropdownMenuItem(
                                    text = { Text("Calificar canción...") },
                                    leadingIcon = { AppVectorIcon(AppIcon.STAR, null, size = 20.dp) },
                                    onClick = {
                                        showMoreActionsMenu = false
                                        showRatingDialog = true
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    val timerLabel = when {
                                        playbackState.sleepAfterCurrentTrack -> "Temporizador: Fin pista"
                                        playbackState.sleepTimerRemainingMs != null ->
                                            "Temporizador (${formatDurationMs(playbackState.sleepTimerRemainingMs!!)})"
                                        else -> "Temporizador de apagado"
                                    }
                                    Text(timerLabel)
                                },
                                leadingIcon = { AppVectorIcon(AppIcon.BEDTIME, null, size = 20.dp) },
                                onClick = {
                                    showMoreActionsMenu = false
                                    showSleepDialog = true
                                }
                            )
                            if (canSingles) {
                                DropdownMenuItem(
                                    text = {
                                        Text(if (song.isSingle) "Quitar marca de Sencillo" else "Marcar como Sencillo")
                                    },
                                    leadingIcon = { AppVectorIcon(AppIcon.ALBUM, null, size = 20.dp) },
                                    onClick = {
                                        showMoreActionsMenu = false
                                        playerViewModel.toggleSingleCurrent()
                                    }
                                )
                            }
                            if (canEditMeta) {
                                DropdownMenuItem(
                                    text = { Text("Editar metadatos") },
                                    leadingIcon = { AppVectorIcon(AppIcon.EDIT, null, size = 20.dp) },
                                    onClick = {
                                        showMoreActionsMenu = false
                                        showMetadataEditor = true
                                    }
                                )
                            }
                            if (canTechInfo) {
                                DropdownMenuItem(
                                    text = { Text("Diagnóstico de audio") },
                                    leadingIcon = { AppVectorIcon(AppIcon.GRAPHIC_EQ, null, size = 20.dp) },
                                    onClick = {
                                        showMoreActionsMenu = false
                                        showDiagnosticsSheet = true
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Información y valoraciones") },
                                leadingIcon = { AppVectorIcon(AppIcon.INFO, null, size = 20.dp) },
                                onClick = {
                                    showMoreActionsMenu = false
                                    showTechInfoDialog = true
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

    // Editor de metadatos de la pista actual
    if (showMetadataEditor && song != null) {
        SingleMetadataEditorSheet(
            song = song,
            onDismiss = { showMetadataEditor = false },
            onSave = { edit ->
                playerViewModel.editCurrentSongMetadata(edit)
                showMetadataEditor = false
            }
        )
    }

    if (showRatingDialog && song != null) {
        SongRatingPickerForSongDialog(
            song = song,
            currentRating = currentSongRating,
            allowHalfStars = ratingSettings.allowHalfStars,
            onSelectRating = { playerViewModel.rateCurrentSong(it) },
            onDismiss = { showRatingDialog = false }
        )
    }

    // Hoja inferior en vivo para personalizar letras desde la pantalla de letras
    if (showLyricsOptionsSheet) {
        LyricsCustomizationSheet(
            settings = settings,
            settingsViewModel = settingsViewModel,
            currentSong = song,
            albumAccentColor = albumAccentColor,
            onDismiss = { showLyricsOptionsSheet = false },
            savedLyricsCount = savedLyricsCount,
            bulkProgress = bulkLyricsProgress,
            pendingJobsCount = pendingLyricsJobsCount,
            onOpenSavedLyricsManager = {
                showLyricsOptionsSheet = false
                showSavedLyricsManagerSheet = true
            },
            onOpenOnlineSearch = {
                showOnlineLyricsSearchSheet = true
            },
            onOpenLyricsProviders = {
                showLyricsOptionsSheet = false
                showLyricsProvidersSheet = true
            },
            onImportBatchLyrics = {
                importBatchLyricsLauncher.launch(arrayOf("*/*"))
            }
        )
    }

    // Hoja inferior para buscar letras en LRCLIB (respetando consentimiento offline por defecto)
    if (showOnlineLyricsSearchSheet && song != null) {
        OnlineLyricsSearchSheet(
            song = song,
            onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
            results = onlineSearchResults,
            isSearching = isSearchingOnlineLyrics,
            errorMessage = onlineLyricsError,
            onSearch = { title, artist, album ->
                playerViewModel.searchOnlineLyrics(title, artist, album)
            },
            onEnableAndSearch = { title, artist, album ->
                playerViewModel.enableOnlineLyricsAndSearch(title, artist, album)
            },
            onApplyCandidate = { candidate, saveBesideSong ->
                playerViewModel.applyOnlineLyrics(song, candidate, alsoSaveBesideSong = saveBesideSong)
            },
            onDismiss = {
                playerViewModel.clearOnlineLyricsSearch()
                showOnlineLyricsSearchSheet = false
            }
        )
    }

    if (showSavedLyricsManagerSheet) {
        SavedLyricsManagerSheet(
            savedLyrics = savedLyrics,
            bulkProgress = bulkLyricsProgress,
            onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
            onToggleOnlineSearch = { settingsViewModel.setOnlineLyricsSearchEnabled(it) },
            onStartBulkDownload = { settingsViewModel.startBulkLyricsDownload() },
            onCancelBulkDownload = { settingsViewModel.cancelBulkLyricsDownload() },
            onUpdateLyrics = { entry, raw ->
                settingsViewModel.saveEditedSavedLyrics(entry, raw)
                playerViewModel.reloadCurrentLyrics()
            },
            onExportBesideSong = { entry -> settingsViewModel.exportSavedLyricsBesideSong(entry) },
            onDeleteLyrics = { uri ->
                settingsViewModel.deleteSavedLyrics(uri)
                playerViewModel.reloadCurrentLyrics()
            },
            onDismiss = { showSavedLyricsManagerSheet = false },
            onlineLyricsMode = settings.onlineLyricsMode,
            wifiOnly = settings.onlineLyricsWifiOnly,
            autoLyricsAllowed = canAutoLyrics,
            pendingJobsCount = pendingLyricsJobsCount,
            onChangeOnlineMode = { settingsViewModel.setOnlineLyricsMode(it) },
            onToggleWifiOnly = { settingsViewModel.setOnlineLyricsWifiOnly(it) },
            onStartBulkUpgrade = { settingsViewModel.startBulkLyricsUpgrade() },
            onRevertToOriginal = { entry ->
                settingsViewModel.revertSavedLyricsToOriginal(entry)
                playerViewModel.reloadCurrentLyrics()
            },
            isBatchImportingLyrics = isBatchImportingLyrics,
            onImportBatchLyrics = { importBatchLyricsLauncher.launch(arrayOf("*/*")) },
            onOpenProviders = {
                showSavedLyricsManagerSheet = false
                showLyricsProvidersSheet = true
            }
        )
    }

    if (showLyricsProvidersSheet) {
        LyricsProvidersSheet(
            providers = lyricsProvidersUiState,
            onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
            onToggleOnlineSearch = { settingsViewModel.setOnlineLyricsSearchEnabled(it) },
            onToggleProviderEnabled = { id, enabled -> settingsViewModel.setLyricsProviderEnabled(id, enabled) },
            onMovePriority = { id, delta -> settingsViewModel.moveLyricsProviderPriority(id, delta) },
            onDismiss = { showLyricsProvidersSheet = false }
        )
    }

    lyricsImportPreview?.let { preview ->
        if (song != null) {
            LyricsImportPreviewDialog(
                preview = preview,
                songTitle = song.title,
                onConfirm = { alsoSave ->
                    playerViewModel.confirmLyricsImport(preview, alsoSaveLrcBesideSong = alsoSave)
                },
                onDismiss = { playerViewModel.dismissLyricsImportPreview() }
            )
        }
    }

    lyricsImportError?.let { errorMsg ->
        LyricsImportErrorDialog(
            message = errorMsg,
            onDismiss = { playerViewModel.clearLyricsImportError() }
        )
    }

    batchLyricsImportReport?.let { report ->
        BatchLyricsImportReportDialog(
            report = report,
            onDismiss = { settingsViewModel.dismissBatchLyricsReport() }
        )
    }

    // Hoja inferior de Diagnóstico de Audio en tiempo real
    if (showDiagnosticsSheet) {
        val report = remember(
            song?.id,
            playbackState.outputSampleRateHz,
            dspTelemetry,
            activeDevice
        ) {
            playerViewModel.buildDiagnosticsReport()
        }
        AudioDiagnosticsSheet(
            report = report,
            telemetry = dspTelemetry,
            onRefresh = { playerViewModel.refreshAudioDevices() },
            onOpenDspSettings = onOpenEqualizer,
            onDismiss = { showDiagnosticsSheet = false }
        )
    }

    if (showTechInfoDialog && song != null) {
        SongTechnicalInfoDialog(
            song = song,
            activeDecoderName = dspTelemetry.activeDecoderName.ifBlank { null },
            userRating = currentSongRating,
            allowHalfStars = ratingSettings.allowHalfStars,
            onlineRating = currentSongOnlineRating,
            onlineSettings = onlineRatingSettings,
            isOnlineLoading = isOnlineRatingLoading,
            onRateSong = if (canRatings) { { playerViewModel.rateCurrentSong(it) } } else null,
            onRefreshOnlineRating = { playerViewModel.loadOrRefreshOnlineRating(song, forceRefresh = true) },
            onOpenManualMatch = { showManualOnlineMatchDialog = true },
            onDismiss = { showTechInfoDialog = false }
        )
    }

    if (showManualOnlineMatchDialog && song != null) {
        ManualOnlineMatchDialog(
            initialQuery = song.title,
            initialArtist = song.artist,
            cachedCandidates = currentSongOnlineRating?.candidates.orEmpty(),
            onSearch = { q -> playerViewModel.searchManualOnlineCandidates(song, customQuery = q) },
            onSelectCandidate = { candidate -> playerViewModel.applyManualOnlineMatch(song, candidate) },
            onDismiss = { showManualOnlineMatchDialog = false }
        )
    }

    if (showCastSheet) {
        CastDevicePickerSheet(
            castState = castState,
            onRefreshDevices = { playerViewModel.refreshCastDevices() },
            onSelectDevice = { playerViewModel.connectToCastDevice(it) },
            onDisconnect = { playerViewModel.disconnectCast() },
            onVolumeChange = { playerViewModel.setCastVolume(it) },
            onToggleMute = { playerViewModel.toggleCastMute() },
            onRetryConnection = { playerViewModel.retryCastConnection() },
            onDismiss = { showCastSheet = false }
        )
    }

    castState.compatibilityPrompt?.let { prompt ->
        CastCompatibilityDialog(
            prompt = prompt,
            onTranscodeBeta = {
                playerViewModel.resolveCastCompatibility(transcodeWithBeta = true, skipIncompatible = false)
            },
            onSkipIncompatible = {
                playerViewModel.resolveCastCompatibility(transcodeWithBeta = false, skipIncompatible = true)
            },
            onCancel = { playerViewModel.dismissCastCompatibility() }
        )
    }

    // Hoja inferior de cola editable
    if (showQueueSheet) {
        ModalBottomSheet(onDismissRequest = { showQueueSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Cola de reproducción (${playbackState.queue.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { playerViewModel.clearQueue() }) {
                        Text("Limpiar")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    itemsIndexed(
                        items = playbackState.queue,
                        key = { idx, qSong -> "${qSong.id}_$idx" },
                        contentType = { _, _ -> "queue_song_row" }
                    ) { idx, qSong ->
                        val isCurrent = idx == playbackState.currentIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { playerViewModel.jumpToQueueIndex(idx) }
                                .padding(vertical = 6.dp)
                        ) {
                            SongArtwork(
                                audioUri = qSong.uri,
                                contentDescription = null,
                                size = 40.dp,
                                seed = qSong.album.ifBlank { qSong.title },
                                fallbackIcon = AppIcon.MUSIC_NOTE
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = qSong.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = qSong.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            if (idx > 0) {
                                IconButton(onClick = { playerViewModel.moveQueueItem(idx, idx - 1) }) {
                                    AppVectorIcon(AppIcon.ARROW_UP, contentDescription = "Subir", size = 18.dp)
                                }
                            }
                            if (idx < playbackState.queue.lastIndex) {
                                IconButton(onClick = { playerViewModel.moveQueueItem(idx, idx + 1) }) {
                                    AppVectorIcon(AppIcon.ARROW_DOWN, contentDescription = "Bajar", size = 18.dp)
                                }
                            }
                            IconButton(onClick = { playerViewModel.removeFromQueue(idx) }) {
                                AppVectorIcon(AppIcon.DELETE, contentDescription = "Quitar", size = 18.dp)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // Diálogo temporizador de apagado
    if (showSleepDialog) {
        var customMin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Temporizador de apagado") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 45, 60).forEach { min ->
                            FilledTonalButton(
                                onClick = {
                                    playerViewModel.startSleepTimer(min)
                                    showSleepDialog = false
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("${min}m") }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            playerViewModel.setSleepAfterCurrentTrack(true)
                            showSleepDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Detener al terminar esta canción")
                    }
                    OutlinedTextField(
                        value = customMin,
                        onValueChange = { customMin = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Minutos personalizados") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val m = customMin.toIntOrNull()
                    if (m != null && m > 0) playerViewModel.startSleepTimer(m)
                    showSleepDialog = false
                }) { Text("Activar") }
            },
            dismissButton = {
                TextButton(onClick = {
                    playerViewModel.startSleepTimer(0)
                    showSleepDialog = false
                }) { Text("Desactivar") }
            }
        )
    }
}

@Composable
private fun NowPlayingWaveformAndTimeSection(
    songSeed: Long,
    durationMs: Long,
    positionMsFlow: StateFlow<Long>,
    waveformConfig: WaveformConfig,
    onSeekTo: (Long) -> Unit,
    compact: Boolean = false
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val progress = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    WaveformSeekBar(
        songSeed = songSeed,
        progress = progress,
        config = waveformConfig,
        onSeekFraction = { frac ->
            val target = (durationMs * frac).toLong()
            onSeekTo(target)
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 38.dp else 54.dp)
    )

    Spacer(modifier = Modifier.height(if (compact) 2.dp else 4.dp))

    val typographyConfig = LocalTypographyConfig.current
    val fontResolver = LocalFontResolver.current
    val canAdvancedFonts = LocalCapabilities.current.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED)
    val timeTextStyle = fontResolver.resolveZoneTextStyle(
        baseStyle = MaterialTheme.typography.labelMedium,
        zone = FontZone.NUMBERS,
        settings = typographyConfig,
        advancedZonesEnabled = canAdvancedFonts,
        accentColor = MaterialTheme.colorScheme.primary,
        fallbackColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = formatDurationMs(positionMs),
            style = timeTextStyle
        )
        Text(
            text = formatDurationMs(durationMs),
            style = timeTextStyle
        )
    }
}

@Composable
private fun NowPlayingBackdrop(
    personalization: PersonalizationSettings,
    songUri: String?,
    albumPalette: AlbumThemePalette?,
    albumAccentColor: Color?,
    animLevel: AnimationLevel
) {
    val context = LocalContext.current
    val baseBg = MaterialTheme.colorScheme.background
    val primary = albumPalette?.primary ?: albumAccentColor ?: MaterialTheme.colorScheme.primary
    val secondary = albumPalette?.secondary ?: MaterialTheme.colorScheme.secondary
    val tertiary = albumPalette?.tertiary ?: MaterialTheme.colorScheme.tertiary
    val opacity = personalization.playerBackgroundOpacity.coerceIn(0.15f, 1.0f)

    when (personalization.playerBackgroundMode) {
        PlayerBackgroundMode.THEME_DEFAULT -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f * opacity),
                                baseBg,
                                baseBg
                            )
                        )
                    )
            )
        }

        PlayerBackgroundMode.COVER_GRADIENT -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.42f * opacity),
                                secondary.copy(alpha = 0.22f * opacity),
                                baseBg
                            )
                        )
                    )
            )
        }

        PlayerBackgroundMode.COVER_BLUR -> {
            val fxLevel = LocalEffectsLevel.current
            val useHardwareBlur = (fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED) &&
                animLevel == AnimationLevel.NORMAL &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            if (useHardwareBlur && !songUri.isNullOrBlank()) {
                val request = remember(context, songUri) {
                    ImageRequest.Builder(context)
                        .data(AudioArtRequest(songUri))
                        .size(256)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(opacity * 0.72f)
                        .blur(26.dp)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = if (useHardwareBlur) {
                                listOf(
                                    baseBg.copy(alpha = 0.35f),
                                    baseBg.copy(alpha = 0.75f),
                                    baseBg.copy(alpha = 0.94f)
                                )
                            } else {
                                listOf(
                                    primary.copy(alpha = 0.38f * opacity),
                                    secondary.copy(alpha = 0.20f * opacity),
                                    baseBg
                                )
                            }
                        )
                    )
            )
        }

        PlayerBackgroundMode.CUSTOM_SOLID -> {
            val solidColor = remember(personalization.playerBackgroundHex) {
                runCatching { Color(AndroidColor.parseColor(personalization.playerBackgroundHex)) }
                    .getOrElse { Color(0xFF0E1322) }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(solidColor.copy(alpha = opacity))
            )
        }

        PlayerBackgroundMode.CUSTOM_IMAGE -> {
            val imgFile = remember(personalization.playerBackgroundImagePath) {
                personalization.playerBackgroundImagePath.takeIf { it.isNotBlank() }?.let { File(it) }
            }
            if (imgFile != null && imgFile.exists()) {
                AsyncImage(
                    model = imgFile,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(opacity)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                baseBg.copy(alpha = 0.30f),
                                baseBg.copy(alpha = 0.65f),
                                baseBg.copy(alpha = 0.90f)
                            )
                        )
                    )
            )
        }

        PlayerBackgroundMode.AURORA_MESH -> {
            val phase by if (animLevel == AnimationLevel.NORMAL) {
                rememberInfiniteTransition(label = "aurora").animateFloat(
                    initialValue = 0f,
                    targetValue = (2f * PI).toFloat(),
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 14000, easing = LinearEasing),
                        repeatMode = AnimRepeatMode.Restart
                    ),
                    label = "aurora_phase"
                )
            } else {
                remember { mutableFloatStateOf(0.8f) }
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx1 = size.width * (0.28f + 0.14f * cos(phase))
                val cy1 = size.height * (0.22f + 0.08f * sin(phase))
                val cx2 = size.width * (0.76f + 0.12f * sin(phase * 0.7f))
                val cy2 = size.height * (0.46f + 0.10f * cos(phase * 0.7f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.48f * opacity), Color.Transparent),
                        center = Offset(cx1, cy1),
                        radius = size.maxDimension * 0.52f
                    ),
                    center = Offset(cx1, cy1),
                    radius = size.maxDimension * 0.52f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(tertiary.copy(alpha = 0.36f * opacity), Color.Transparent),
                        center = Offset(cx2, cy2),
                        radius = size.maxDimension * 0.48f
                    ),
                    center = Offset(cx2, cy2),
                    radius = size.maxDimension * 0.48f
                )
            }
        }
    }
}

@Composable
private fun PlayerArtworkHero(
    song: Song,
    isPlaying: Boolean,
    playerStyle: PlayerStyle,
    animLevel: AnimationLevel,
    fxLevel: EffectsLevel,
    slideDirection: Int,
    pulseScale: Float,
    artworkSharedModifier: Modifier,
    gestures: PlayerGesturesConfig,
    onSeekDeltaMs: (Long) -> Unit,
    onNextTrack: () -> Unit,
    onPrevTrack: () -> Unit,
    onMinimize: () -> Unit,
    onOpenLyrics: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
    val angle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = AnimRepeatMode.Restart
        ),
        label = "vinyl_angle"
    )
    val parallaxPhase = if (fxLevel == EffectsLevel.MAX && isPlaying && playerStyle == PlayerStyle.MODERN) {
        val p by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 9000, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "cover_parallax_phase"
        )
        p
    } else 0f
    val parallaxX = if (fxLevel == EffectsLevel.MAX && isPlaying && playerStyle == PlayerStyle.MODERN) {
        sin(parallaxPhase) * 6f
    } else 0f
    val parallaxY = if (fxLevel == EffectsLevel.MAX && isPlaying && playerStyle == PlayerStyle.MODERN) {
        cos(parallaxPhase * 0.8f) * 5f
    } else 0f

    var feedbackOverlayText by remember { mutableStateOf<String?>(null) }
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(feedbackOverlayText) {
        if (feedbackOverlayText != null) {
            delay(850L)
            feedbackOverlayText = null
        }
    }

    val gestureMod = Modifier
        .pointerInput(gestures, song.id) {
            detectTapGestures(
                onDoubleTap = { offset ->
                    if (!gestures.doubleTapSeekEnabled) return@detectTapGestures
                    val isRight = offset.x >= size.width / 2f
                    val deltaSec = gestures.doubleTapSeekSeconds
                    if (isRight) {
                        onSeekDeltaMs(deltaSec * 1000L)
                        feedbackOverlayText = "+${deltaSec}s >>"
                    } else {
                        onSeekDeltaMs(-deltaSec * 1000L)
                        feedbackOverlayText = "<< -${deltaSec}s"
                    }
                }
            )
        }
        .pointerInput(gestures) {
            if (!gestures.horizontalSwipeChangeTrack && !gestures.verticalSwipeCloseOrLyrics) return@pointerInput
            detectDragGestures(
                onDragStart = {
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onDragEnd = {
                    val absX = abs(dragAccumX)
                    val absY = abs(dragAccumY)
                    val thresholdPx = 110f
                    if (absX > absY && gestures.horizontalSwipeChangeTrack && absX >= thresholdPx) {
                        if (dragAccumX < 0f) onNextTrack() else onPrevTrack()
                    } else if (absY > absX && gestures.verticalSwipeCloseOrLyrics && absY >= thresholdPx) {
                        if (dragAccumY > 0f) onMinimize() else onOpenLyrics()
                    }
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onDragCancel = {
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onDrag = { change, dragAmount ->
                    dragAccumX += dragAmount.x
                    dragAccumY += dragAmount.y
                    if (abs(dragAccumX) > 24f || abs(dragAccumY) > 24f) {
                        change.consume()
                    }
                }
            )
        }

    Box(
        contentAlignment = Alignment.Center,
        modifier = gestureMod
    ) {
        AnimatedContent(
            targetState = song.id to song.uri,
            transitionSpec = {
                when (animLevel) {
                    AnimationLevel.OFF -> fadeIn(snap()) togetherWith fadeOut(snap())
                    AnimationLevel.REDUCED -> fadeIn(tween(140)) togetherWith fadeOut(tween(140))
                    AnimationLevel.NORMAL -> {
                        val offsetSign = if (slideDirection >= 0) 1 else -1
                        (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium)) { it / 3 * offsetSign } + fadeIn(tween(180)))
                            .togetherWith(
                                slideOutHorizontally(tween(160)) { -it / 3 * offsetSign } + fadeOut(tween(140))
                            )
                    }
                }
            },
            label = "now_playing_artwork_slide"
        ) { (_, targetUri) ->
            when (playerStyle) {
                PlayerStyle.VINYL -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                            }
                    ) {
                        Surface(
                            shape = CircleShape,
                            tonalElevation = 8.dp,
                            color = Color(0xFF0E111A),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    rotationZ = if (isPlaying && animLevel != AnimationLevel.OFF) angle else 0f
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                SongArtwork(
                                    audioUri = targetUri,
                                    contentDescription = song.title,
                                    targetDecodePx = 760,
                                    seed = song.album.ifBlank { song.title },
                                    fallbackIcon = AppIcon.ALBUM,
                                    modifier = artworkSharedModifier
                                        .fillMaxSize(0.68f)
                                        .clip(CircleShape)
                                )
                            }
                        }
                    }
                }

                PlayerStyle.MINIMAL -> {
                    SongArtwork(
                        audioUri = targetUri,
                        contentDescription = song.title,
                        targetDecodePx = 720,
                        seed = song.album.ifBlank { song.title },
                        fallbackIcon = AppIcon.ALBUM,
                        modifier = artworkSharedModifier
                            .fillMaxWidth(0.58f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                            }
                    )
                }

                PlayerStyle.MODERN, PlayerStyle.SKEUOMORPHIC -> {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        shadowElevation = 14.dp,
                        modifier = artworkSharedModifier
                            .fillMaxWidth(0.84f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                                translationX = parallaxX
                                translationY = parallaxY
                            }
                    ) {
                        SongArtwork(
                            audioUri = targetUri,
                            contentDescription = song.title,
                            targetDecodePx = 880,
                            seed = song.album.ifBlank { song.title },
                            fallbackIcon = AppIcon.ALBUM,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = feedbackOverlayText != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.84f),
                shape = CircleShape
            ) {
                Text(
                    text = feedbackOverlayText.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun LiveAudioVisualizer(
    bars: FloatArray,
    waveformSamples: FloatArray,
    lufsTelemetry: LufsTelemetry,
    style: ExperimentalVisualizerStyle,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)

    when (style) {
        ExperimentalVisualizerStyle.SPECTRUM, ExperimentalVisualizerStyle.CAVA -> {
            Canvas(modifier = modifier) {
                val count = bars.size.coerceAtLeast(1)
                val gap = 4.dp.toPx()
                val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                for (i in 0 until count) {
                    val level = if (isPlaying) bars[i].coerceIn(0.06f, 1f) else 0.06f
                    val h = size.height * level
                    val x = i * (barWidth + gap)
                    val y = size.height - h
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(primary, secondary)),
                        topLeft = Offset(x, y),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }
        }

        ExperimentalVisualizerStyle.OSCILLOSCOPE -> {
            Canvas(modifier = modifier) {
                val count = waveformSamples.size.coerceAtLeast(2)
                val midY = size.height / 2f
                drawLine(
                    color = trackBg,
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.dp.toPx()
                )
                val path = Path()
                for (i in 0 until count) {
                    val x = (i.toFloat() / (count - 1)) * size.width
                    val s = if (isPlaying) waveformSamples[i].coerceIn(-1f, 1f) else 0f
                    val y = midY - s * (size.height * 0.46f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    brush = Brush.horizontalGradient(listOf(secondary, primary, tertiary)),
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        ExperimentalVisualizerStyle.RADIAL -> {
            Canvas(modifier = modifier) {
                val count = bars.size.coerceAtLeast(1)
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseR = size.minDimension * 0.24f
                val maxExtend = size.minDimension * 0.25f
                drawCircle(
                    color = trackBg,
                    radius = baseR,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                for (i in 0 until count) {
                    val ang = (2.0 * PI * i / count) - PI / 2.0
                    val level = if (isPlaying) bars[i].coerceIn(0.08f, 1f) else 0.08f
                    val rOuter = baseR + maxExtend * level * 1.4f
                    val start = Offset(
                        (center.x + baseR * cos(ang)).toFloat(),
                        (center.y + baseR * sin(ang)).toFloat()
                    )
                    val end = Offset(
                        (center.x + rOuter * cos(ang)).toFloat(),
                        (center.y + rOuter * sin(ang)).toFloat()
                    )
                    drawLine(
                        color = if (i % 2 == 0) primary else secondary,
                        start = start,
                        end = end,
                        strokeWidth = 2.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        ExperimentalVisualizerStyle.DUAL_MIRROR -> {
            Canvas(modifier = modifier) {
                val count = bars.size.coerceAtLeast(1)
                val gap = 3.dp.toPx()
                val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                val midY = size.height / 2f
                for (i in 0 until count) {
                    val level = if (isPlaying) bars[i].coerceIn(0.06f, 1f) else 0.06f
                    val halfH = (size.height * 0.48f) * level
                    val x = i * (barWidth + gap)
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(tertiary, primary, secondary)),
                        topLeft = Offset(x, midY - halfH),
                        size = Size(barWidth, halfH * 2f),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }
        }

        ExperimentalVisualizerStyle.VU_LUFS -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = modifier
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "M ${String.format("%.1f", lufsTelemetry.momentaryLufs)} • I ${String.format("%.1f", lufsTelemetry.integratedLufs)} LUFS",
                        style = MaterialTheme.typography.labelSmall,
                        color = primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "TP ${String.format("%.1f", lufsTelemetry.truePeakDbTp)} dBTP",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (lufsTelemetry.truePeakDbTp > -0.5f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val barH = (size.height - 6.dp.toPx()) / 2f
                    val lFrac = (if (isPlaying) lufsTelemetry.leftRms * 2.1f else 0.02f).coerceIn(0f, 1f)
                    val rFrac = (if (isPlaying) lufsTelemetry.rightRms * 2.1f else 0.02f).coerceIn(0f, 1f)
                    drawRoundRect(trackBg, Offset.Zero, Size(size.width, barH), CornerRadius(barH / 2f))
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(secondary, primary, tertiary)),
                        topLeft = Offset.Zero,
                        size = Size(size.width * lFrac, barH),
                        cornerRadius = CornerRadius(barH / 2f)
                    )
                    val y2 = barH + 6.dp.toPx()
                    drawRoundRect(trackBg, Offset(0f, y2), Size(size.width, barH), CornerRadius(barH / 2f))
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(secondary, primary, tertiary)),
                        topLeft = Offset(0f, y2),
                        size = Size(size.width * rFrac, barH),
                        cornerRadius = CornerRadius(barH / 2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun WaveformSeekBar(
    songSeed: Long,
    progress: Float,
    config: WaveformConfig,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val glowColor = activeColor.copy(alpha = 0.28f)
    val inactiveColor = MaterialTheme.colorScheme.surfaceVariant
    val barCount = config.barCount.coerceIn(24, 88)

    val amplitudes = remember(songSeed, barCount) {
        FloatArray(barCount) { idx ->
            val raw = abs(sin((idx + 1) * 0.43 + (songSeed % 97) * 0.17)).toFloat()
            val mod = abs(cos((idx + 3) * 0.19 + (songSeed % 31) * 0.11)).toFloat()
            (0.20f + raw * 0.55f + mod * 0.25f).coerceIn(0.18f, 1f)
        }
    }

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            }
    ) {
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        val centerY = size.height / 2f
        val cornerScale = (config.roundnessPercent / 100f).coerceIn(0f, 1f)
        val cornerR = (barWidth / 2f) * cornerScale

        when (config.style) {
            WaveformStyle.BARS -> {
                for (i in 0 until barCount) {
                    val barFrac = i.toFloat() / (barCount - 1).coerceAtLeast(1).toFloat()
                    val h = size.height * amplitudes[i]
                    val x = i * (barWidth + gap)
                    val active = barFrac <= progress
                    if (active && config.glowEnabled) {
                        drawRoundRect(
                            color = glowColor,
                            topLeft = Offset(x - 1f, centerY - h / 2f - 2f),
                            size = Size(barWidth + 2f, h + 4f),
                            cornerRadius = CornerRadius(cornerR + 1f, cornerR + 1f)
                        )
                    }
                    drawRoundRect(
                        color = if (active) activeColor else inactiveColor,
                        topLeft = Offset(x, centerY - h / 2f),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(cornerR, cornerR)
                    )
                }
            }

            WaveformStyle.MIRRORED -> {
                drawLine(
                    color = inactiveColor.copy(alpha = 0.5f),
                    start = Offset(0f, centerY),
                    end = Offset(size.width, centerY),
                    strokeWidth = 1.dp.toPx()
                )
                for (i in 0 until barCount) {
                    val barFrac = i.toFloat() / (barCount - 1).coerceAtLeast(1).toFloat()
                    val halfH = (size.height * 0.46f) * amplitudes[i]
                    val x = i * (barWidth + gap)
                    val active = barFrac <= progress
                    drawRoundRect(
                        color = if (active) activeColor else inactiveColor,
                        topLeft = Offset(x, centerY - halfH),
                        size = Size(barWidth, halfH),
                        cornerRadius = CornerRadius(cornerR, cornerR)
                    )
                    drawRoundRect(
                        color = if (active) activeColor.copy(alpha = 0.65f) else inactiveColor.copy(alpha = 0.55f),
                        topLeft = Offset(x, centerY + 1.5f),
                        size = Size(barWidth, halfH * 0.72f),
                        cornerRadius = CornerRadius(cornerR, cornerR)
                    )
                }
            }

            WaveformStyle.LINE -> {
                val activePath = Path()
                val fullPath = Path()
                val splitX = size.width * progress
                for (i in 0 until barCount) {
                    val x = (i.toFloat() / (barCount - 1).coerceAtLeast(1).toFloat()) * size.width
                    val sign = if (i % 2 == 0) 1f else -1f
                    val y = centerY + sign * amplitudes[i] * (size.height * 0.42f)
                    if (i == 0) {
                        fullPath.moveTo(x, y)
                        activePath.moveTo(x, y)
                    } else {
                        fullPath.lineTo(x, y)
                        if (x <= splitX) activePath.lineTo(x, y)
                    }
                }
                drawPath(
                    path = fullPath,
                    color = inactiveColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                if (config.glowEnabled) {
                    drawPath(
                        path = activePath,
                        color = glowColor,
                        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
                drawPath(
                    path = activePath,
                    color = activeColor,
                    style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            WaveformStyle.DOTS -> {
                for (i in 0 until barCount) {
                    val barFrac = i.toFloat() / (barCount - 1).coerceAtLeast(1).toFloat()
                    val x = i * (barWidth + gap) + barWidth / 2f
                    val active = barFrac <= progress
                    val r = (barWidth * 0.48f * (0.65f + amplitudes[i] * 0.7f)).coerceAtLeast(2.5f)
                    val offset = (if (i % 2 == 0) -1f else 1f) * amplitudes[i] * (size.height * 0.28f)
                    if (active && config.glowEnabled) {
                        drawCircle(color = glowColor, radius = r + 3f, center = Offset(x, centerY + offset))
                    }
                    drawCircle(
                        color = if (active) activeColor else inactiveColor,
                        radius = r,
                        center = Offset(x, centerY + offset)
                    )
                }
            }
        }
    }
}

