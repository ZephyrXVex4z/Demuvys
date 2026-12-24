// Copyright © 2026 Zephyr. Todos los derechos reservados.
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)

package com.example.ui.screens

import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import com.example.model.MixedPlaybackUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import android.content.Context
import android.os.PowerManager
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.CapabilityIds
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.AppThemeMode
import com.example.model.AudioOutputDeviceType
import com.example.model.CapLimitPrompt
import com.example.model.EffectsLevel
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.FontStyle
import com.example.model.FontZone
import com.example.model.LyricsPanelSize
import com.example.model.LyricsSettings
import com.example.model.PersonalizationSettings
import com.example.model.PlayerStyle
import com.example.model.RepeatMode
import com.example.model.SafeVolumePreset
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.CapLimitConfirmationDialog
import com.example.ui.components.CastRouteIconButton
import com.example.ui.components.CastStatusAndDspNoticeBanner
import com.example.ui.components.LiveCavaVisualizer
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.NowPlayingLyricsLayout
import com.example.ui.components.OnlineCommunityBadge
import com.example.ui.components.PlayerVolumeLimitBar
import com.example.ui.components.SafeVolumePresetSheet
import com.example.ui.components.StarRatingBar
import com.example.ui.components.UnlimitedPresetWarningDialog
import com.example.ui.components.formatDurationMs
import com.example.ui.icons.AppVectorIcon
import com.example.ui.screens.nowplaying.ArtworkBassPulseHero
import com.example.ui.screens.nowplaying.NowPlayingBackdrop
import com.example.ui.screens.nowplaying.NowPlayingLiveVisualizerSection
import com.example.ui.screens.nowplaying.NowPlayingLufsBadge
import com.example.ui.screens.nowplaying.NowPlayingSheetsAndDialogs
import com.example.ui.screens.nowplaying.NowPlayingSkeuomorphicContainer
import com.example.ui.screens.nowplaying.NowPlayingWaveformAndTimeSection
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalFontResolver
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalRootHazeState
import com.example.ui.theme.LocalTypographyConfig
import com.example.ui.theme.LocalUserSettings
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.ZephyrMotion
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.HazeState
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.CancellationException

enum class NowPlayingLaunchMode {
    PLAYER,
    LYRICS,
    QUEUE
}

/**
 * Pantalla "Reproduciendo ahora" estilo Poweramp con soporte de modos (Moderno, Vinilo,
 * Minimalista, Esqueumórfico), transición compartida de carátula, deslizamiento para minimizar,
 * gestos táctiles, barra de forma de onda aislada y letras sincronizadas.
 *
 * Aislamiento estricto: este composable raíz NO recolecta flujos de alta frecuencia
 * (`playbackPositionMs`, `visualizerBars`, `waveformSamples`, `lufsTelemetry`).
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
    val canSafeVolumeCore = caps.isEnabled(CapabilityIds.SAFE_VOLUME_CORE)
    val canAutoMix = caps.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS)
    val typographyConfig = LocalTypographyConfig.current
    val fontResolver = LocalFontResolver.current

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var isPowerSaveMode by remember(context) {
        mutableStateOf(
            runCatching {
                (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
            }.getOrDefault(false)
        )
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, _ ->
            isLifecycleResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (isLifecycleResumed) {
                isPowerSaveMode = runCatching {
                    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
                }.getOrDefault(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val effectsAllowVisualizer = fxLevel != EffectsLevel.OFF && fxLevel != EffectsLevel.MIN
    val canUseVisualizerNow = settings.visualizerMasterEnabled &&
        !isPowerSaveMode &&
        effectsAllowVisualizer &&
        isLifecycleResumed

    val effectivePersonalization = if (canFullCustom) settings.personalization else PersonalizationSettings()
    val effectivePlayerStyle = if (canFullCustom) settings.playerStyle else PlayerStyle.MODERN
    val effectiveShowVisualizer = canUseVisualizerNow && (if (canFullCustom) settings.showVisualizer else true)
    val effectiveVisualizerStyle = if (canLabVis) settings.zephyrLab.experimentalVisualizerStyle else ExperimentalVisualizerStyle.SPECTRUM
    val effectiveLyricsSettings = if (canFullCustom) settings.lyrics else LyricsSettings()
    val effectiveFontStyle = if (canFullCustom) settings.fontStyle else FontStyle.DEFAULT
    val isAmoledTheme = (if (canFullCustom) settings.themeMode else AppThemeMode.AUTO) == AppThemeMode.AMOLED
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // Estado estructural sin flujos de alta frecuencia (positionMs/FFT/waveform/LUFS)
    val playbackState by playerViewModel.playbackMetaState.collectAsStateWithLifecycle()
    val mixedState by playerViewModel.mixedPlaybackState.collectAsStateWithLifecycle()
    val transitionSettings by playerViewModel.transitionSettings.collectAsStateWithLifecycle()
    val lyrics by playerViewModel.lyrics.collectAsStateWithLifecycle()
    val lyricsResolution by playerViewModel.lyricsResolution.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val albumPalette by playerViewModel.albumPalette.collectAsStateWithLifecycle()
    val activeDevice by playerViewModel.activeDevice.collectAsStateWithLifecycle()
    val activeOutputLatencyMs by playerViewModel.activeOutputLatencyMs.collectAsStateWithLifecycle()
    val ratingSettings by playerViewModel.ratingSettings.collectAsStateWithLifecycle()
    val currentSongRating by playerViewModel.currentSongRating.collectAsStateWithLifecycle()
    val onlineRatingSettings by playerViewModel.onlineRatingSettings.collectAsStateWithLifecycle()
    val currentSongOnlineRating by playerViewModel.currentSongOnlineRating.collectAsStateWithLifecycle()
    val castState by playerViewModel.castUiState.collectAsStateWithLifecycle()
    val hpState by playerViewModel.hearingProtectionState.collectAsStateWithLifecycle()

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
    var showSafeVolumeSheet by remember { mutableStateOf(false) }
    var showCapOverrideDialog by remember { mutableStateOf(false) }
    var capOverrideError by remember { mutableStateOf<String?>(null) }
    var showUnlimitedWarningDialog by remember { mutableStateOf(false) }
    var unlimitedWarningError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        playerViewModel.refreshSystemVolume()
    }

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

    val isMixMode = mixedState.isActive
    val song = if (isMixMode) mixedState.currentSong ?: playbackState.currentSong else playbackState.currentSong
    val effectiveIsPlaying = if (isMixMode) mixedState.isPlaying else playbackState.isPlaying
    val effectiveDurationMs = if (isMixMode) mixedState.trackDurationMs.coerceAtLeast(1L) else playbackState.durationMs
    val activeDeviceType = activeDevice?.deviceType ?: AudioOutputDeviceType.SPEAKER

    val visualizerActuallyVisible = song != null && !showLyricsMode && canUseVisualizerNow && (
        effectivePersonalization.cava.useAsPlayerBackground ||
            effectiveShowVisualizer ||
            (effectivePlayerStyle != PlayerStyle.SKEUOMORPHIC && animLevel == AnimationLevel.NORMAL)
        )
    LaunchedEffect(
        settings.visualizerMasterEnabled,
        isLifecycleResumed,
        isPowerSaveMode,
        effectsAllowVisualizer,
        settings.visualizerQuality,
        isMixMode,
        mixedState.isPlaying
    ) {
        playerViewModel.updateVisualizerPolicy(
            masterEnabled = settings.visualizerMasterEnabled,
            foreground = isLifecycleResumed,
            powerSave = isPowerSaveMode,
            effectsAllowed = effectsAllowVisualizer,
            minIntervalMs = settings.visualizerQuality.minIntervalMs
        )
        playerViewModel.setExternalVisualizerPlaying(isMixMode && mixedState.isPlaying)
    }
    DisposableEffect(visualizerActuallyVisible) {
        if (visualizerActuallyVisible) {
            playerViewModel.acquireVisualizer()
        }
        onDispose {
            if (visualizerActuallyVisible) {
                playerViewModel.releaseVisualizer()
            }
        }
    }

    LaunchedEffect(song?.id, onlineRatingSettings.enabled, canRatingsOnline) {
        if (song != null && canRatingsOnline && onlineRatingSettings.enabled) {
            playerViewModel.loadOrRefreshOnlineRating(song, forceRefresh = false)
        }
    }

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

    val activeTrackIndex = if (isMixMode) mixedState.currentSongIndex else playbackState.currentIndex
    var prevTrackIndex by remember { mutableIntStateOf(activeTrackIndex) }
    var slideDirection by remember { mutableIntStateOf(1) }
    LaunchedEffect(song?.id, activeTrackIndex) {
        val nextIdx = activeTrackIndex
        slideDirection = if (nextIdx >= prevTrackIndex) 1 else -1
        prevTrackIndex = nextIdx
    }

    val hostView = LocalView.current
    DisposableEffect(hostView, showLyricsMode, effectiveLyricsSettings.keepScreenOn) {
        val shouldKeepOn = showLyricsMode && effectiveLyricsSettings.keepScreenOn
        if (shouldKeepOn) hostView.keepScreenOn = true
        onDispose {
            if (shouldKeepOn) hostView.keepScreenOn = false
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

    val npBackdropHazeState = rememberHazeState()
    CompositionLocalProvider(LocalRootHazeState provides npBackdropHazeState) {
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
            animLevel = animLevel,
            backdropHazeState = npBackdropHazeState
        )
        if (canUseVisualizerNow && effectivePersonalization.cava.useAsPlayerBackground && song != null) {
            LiveCavaVisualizer(
                barsFlow = playerViewModel.visualizerBars,
                config = effectivePersonalization.cava,
                isPlaying = effectiveIsPlaying,
                albumAccentColor = albumAccentColor ?: albumPalette?.primary,
                backgroundMode = true,
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = npBackdropHazeState, zIndex = 1f)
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
                        text = if (isMixMode) "REPRODUCTOR DE MEZCLA" else "REPRODUCIENDO AHORA",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isMixMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                    )
                    if (isMixMode) {
                        Text(
                            text = if (mixedState.isTransitioning && mixedState.activeTransitionLabel.isNotBlank()) {
                                "${mixedState.activeTransitionLabel} • ${(mixedState.transitionProgress * 100f).roundToInt()}%"
                            } else {
                                "${mixedState.playlistName} (${mixedState.currentSongIndex + 1}/${mixedState.songs.size})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (canTechInfo) {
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
                if (canSafeVolumeCore) {
                    IconButton(
                        onClick = { showSafeVolumeSheet = true },
                        modifier = Modifier.testTag("now_playing_safe_volume_button")
                    ) {
                        AppVectorIcon(
                            icon = if (hpState.settings.enabled) AppIcon.SECURITY else AppIcon.SHIELD_OFF,
                            contentDescription = "Volumen seguro",
                            tint = if (hpState.settings.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
                    outputLatencyMs = activeOutputLatencyMs,
                    showFpsMeter = settings.zephyrLab.lyricsFpsMeterEnabled,
                    showDebugOverlay = settings.zephyrLab.lyricsDebugOverlayEnabled,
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
                    onTogglePlayPause = {
                        if (isMixMode) playerViewModel.toggleMixedPlayPause() else playerViewModel.togglePlayPause()
                    },
                    onNext = {
                        if (isMixMode) playerViewModel.nextMixedTrack() else playerViewModel.next()
                    },
                    onPrevious = {
                        if (isMixMode) playerViewModel.prevMixedTrack() else playerViewModel.previous()
                    },
                    onToggleShuffle = { playerViewModel.toggleShuffle() },
                    onCycleRepeat = { playerViewModel.cycleRepeat() },
                    onSeekTo = { pos ->
                        if (isMixMode) {
                            val trackBase = (mixedState.mixPositionMs - mixedState.trackPositionMs).coerceAtLeast(0L)
                            playerViewModel.seekMixedPosition(trackBase + pos)
                        } else {
                            playerViewModel.seekTo(pos)
                        }
                    },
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
                            durationMs = effectiveDurationMs,
                            positionMsFlow = playerViewModel.playbackPositionMs,
                            waveformConfig = effectivePersonalization.waveform,
                            onSeekTo = { pos ->
                                if (isMixMode) {
                                    val trackBase = (mixedState.mixPositionMs - mixedState.trackPositionMs).coerceAtLeast(0L)
                                    playerViewModel.seekMixedPosition(trackBase + pos)
                                } else {
                                    playerViewModel.seekTo(pos)
                                }
                            },
                            compact = compact
                        )
                    },
                    moreMenuItems = { onDismiss ->
                        if (canSafeVolumeCore) {
                            DropdownMenuItem(
                                text = { Text("Volumen seguro (${hpState.activeCapPercent}%)") },
                                leadingIcon = {
                                    AppVectorIcon(
                                        if (hpState.settings.enabled) AppIcon.SECURITY else AppIcon.SHIELD_OFF,
                                        null,
                                        size = 20.dp
                                    )
                                },
                                onClick = {
                                    onDismiss()
                                    showSafeVolumeSheet = true
                                }
                            )
                        }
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
                        NowPlayingSkeuomorphicContainer(
                            song = song,
                            playbackState = playbackState.copy(
                                currentSong = song,
                                isPlaying = effectiveIsPlaying,
                                durationMs = effectiveDurationMs
                            ),
                            positionMsFlow = playerViewModel.playbackPositionMs,
                            visualizerBarsFlow = playerViewModel.visualizerBars,
                            showVisualizer = effectiveShowVisualizer,
                            visualizerStyle = effectiveVisualizerStyle,
                            cavaConfig = effectivePersonalization.cava,
                            albumAccentColor = albumAccentColor ?: albumPalette?.primary,
                            isDarkTheme = isDarkTheme,
                            isAmoledTheme = isAmoledTheme,
                            canTechInfo = canTechInfo,
                            onSeekTo = { pos ->
                                if (isMixMode) {
                                    val trackBase = (mixedState.mixPositionMs - mixedState.trackPositionMs).coerceAtLeast(0L)
                                    playerViewModel.seekMixedPosition(trackBase + pos)
                                } else {
                                    playerViewModel.seekTo(pos)
                                }
                            },
                            onTogglePlayPause = {
                                if (isMixMode) playerViewModel.toggleMixedPlayPause() else playerViewModel.togglePlayPause()
                            },
                            onNext = {
                                if (isMixMode) playerViewModel.nextMixedTrack() else playerViewModel.next()
                            },
                            onPrevious = {
                                if (isMixMode) playerViewModel.prevMixedTrack() else playerViewModel.previous()
                            },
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                if (canRatings) {
                                    StarRatingBar(
                                        rating = currentSongRating,
                                        allowHalfStars = ratingSettings.allowHalfStars,
                                        onRatingChange = { playerViewModel.rateCurrentSong(it) },
                                        starSize = 22.dp,
                                        touchTargetSize = 40.dp,
                                        minTouchHeight = 48.dp,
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
                                        Text(
                                            text = "Editar",
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        ArtworkBassPulseHero(
                            song = song,
                            isPlaying = effectiveIsPlaying,
                            playerStyle = effectivePlayerStyle,
                            animLevel = animLevel,
                            fxLevel = fxLevel,
                            slideDirection = slideDirection,
                            visualizerBarsFlow = playerViewModel.visualizerBars,
                            artworkSharedModifier = sharedArtworkModifier,
                            gestures = effectivePersonalization.gestures,
                            onSeekDeltaMs = { deltaMs ->
                                if (isMixMode) {
                                    playerViewModel.seekMixedPosition((mixedState.mixPositionMs + deltaMs).coerceIn(0L, mixedState.mixTotalDurationMs.coerceAtLeast(1L)))
                                } else {
                                    val curPos = playerViewModel.playbackPositionMs.value
                                    val nextPos = (curPos + deltaMs).coerceIn(0L, playbackState.durationMs.coerceAtLeast(1L))
                                    playerViewModel.seekTo(nextPos)
                                }
                            },
                            onNextTrack = { if (isMixMode) playerViewModel.nextMixedTrack() else playerViewModel.next() },
                            onPrevTrack = { if (isMixMode) playerViewModel.prevMixedTrack() else playerViewModel.previous() },
                            onMinimize = onClose,
                            onOpenLyrics = { showLyricsMode = true },
                            visualCoverTransitionEnabled = transitionSettings.visualCoverTransitionEnabled,
                            visualizerEnabled = canUseVisualizerNow
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        if (effectiveShowVisualizer && effectivePlayerStyle != PlayerStyle.MINIMAL) {
                            NowPlayingLiveVisualizerSection(
                                useCavaInPlayer = useCavaInPlayer,
                                cavaConfig = effectivePersonalization.cava,
                                albumAccentColor = albumAccentColor ?: albumPalette?.primary,
                                style = effectiveVisualizerStyle,
                                isPlaying = effectiveIsPlaying,
                                barsFlow = playerViewModel.visualizerBars,
                                waveformSamplesFlow = playerViewModel.waveformSamples,
                                lufsFlow = playerViewModel.lufsTelemetry
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val titleAnimSpec = if (
                                transitionSettings.visualCoverTransitionEnabled &&
                                animLevel != AnimationLevel.OFF &&
                                fxLevel != EffectsLevel.OFF
                            ) {
                                fadeIn(tween(220)) togetherWith fadeOut(tween(180))
                            } else {
                                fadeIn(snap()) togetherWith fadeOut(snap())
                            }
                            AnimatedContent(
                                targetState = song,
                                contentKey = { it.id to it.uri },
                                transitionSpec = { titleAnimSpec },
                                label = "now_playing_title_fade",
                                modifier = Modifier.weight(1f)
                            ) { animSong ->
                                Column(modifier = Modifier.fillMaxWidth()) {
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
                                        text = fontResolver.applyTransform(animSong.title, playerZoneConfig.textTransform),
                                        style = titleTextStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val subtitleBase = if (canSingles && animSong.isSingle) {
                                        "${animSong.displayArtist()} • Sencillo"
                                    } else {
                                        "${animSong.displayArtist()} — ${animSong.album}"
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
                                if (canLabLufs && settings.zephyrLab.lufsAnalysisEnabled) {
                                    NowPlayingLufsBadge(lufsFlow = playerViewModel.lufsTelemetry)
                                }
                            }
                        }

                        if (canRatings || canRatingsOnline || currentSongOnlineRating != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                if (canRatings) {
                                    StarRatingBar(
                                        rating = currentSongRating,
                                        allowHalfStars = ratingSettings.allowHalfStars,
                                        onRatingChange = { playerViewModel.rateCurrentSong(it) },
                                        starSize = 22.dp,
                                        touchTargetSize = 40.dp,
                                        minTouchHeight = 48.dp,
                                        showNumericLabel = true,
                                        testTagPrefix = "now_playing",
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                } else {
                                    Spacer(modifier = Modifier.width(1.dp))
                                }
                                if (canRatingsOnline || currentSongOnlineRating != null) {
                                    val commRating = currentSongOnlineRating?.bestCommunityRating()
                                    val tooltipState = rememberTooltipState()
                                    TooltipBox(
                                        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                                        tooltip = {
                                            PlainTooltip {
                                                Text(
                                                    text = "Valoración de la comunidad",
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        },
                                        state = tooltipState
                                    ) {
                                        if (commRating != null && commRating > 0f) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .height(40.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable(
                                                        onClickLabel = "Valoración de la comunidad",
                                                        onClick = { showTechInfoDialog = true }
                                                    )
                                                    .padding(horizontal = 4.dp)
                                                    .testTag("now_playing_online_ratings_button")
                                            ) {
                                                OnlineCommunityBadge(rating = commRating)
                                            }
                                        } else {
                                            IconButton(
                                                onClick = { showTechInfoDialog = true },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("now_playing_online_ratings_button")
                                            ) {
                                                AppVectorIcon(
                                                    icon = AppIcon.PUBLIC,
                                                    contentDescription = "Valoración de la comunidad",
                                                    size = 20.dp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        if (isMixMode) {
                            MixedPlaylistTimelineCard(
                                mixedState = mixedState,
                                onSeekMix = { playerViewModel.seekMixedPosition(it) },
                                onJumpToPair = { playerViewModel.jumpToMixedPair(it) },
                                onStopMix = { playerViewModel.stopMixedPlayback() },
                                hazeState = npBackdropHazeState
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        } else {
                            NowPlayingWaveformAndTimeSection(
                                songSeed = song.id,
                                durationMs = playbackState.durationMs,
                                positionMsFlow = playerViewModel.playbackPositionMs,
                                waveformConfig = effectivePersonalization.waveform,
                                onSeekTo = { playerViewModel.seekTo(it) }
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        val playPauseCorner by animateDpAsState(
                            targetValue = if (effectiveIsPlaying) 20.dp else 38.dp,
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
                                    if (isMixMode) playerViewModel.prevMixedTrack() else playerViewModel.previous()
                                },
                                modifier = Modifier.size(56.dp)
                            ) {
                                AppVectorIcon(AppIcon.SKIP_PREVIOUS, contentDescription = "Anterior", size = 38.dp)
                            }

                            FilledIconButton(
                                onClick = {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (isMixMode) playerViewModel.toggleMixedPlayPause() else playerViewModel.togglePlayPause()
                                },
                                shape = RoundedCornerShape(playPauseCorner),
                                modifier = Modifier
                                    .size(76.dp)
                                    .testTag("now_playing_play_pause")
                            ) {
                                AppVectorIcon(
                                    icon = if (effectiveIsPlaying) AppIcon.PAUSE else AppIcon.PLAY,
                                    contentDescription = if (effectiveIsPlaying) "Pausar" else "Reproducir",
                                    size = 42.dp
                                )
                            }

                            IconButton(
                                onClick = {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (isMixMode) playerViewModel.nextMixedTrack() else playerViewModel.next()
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

                    if (canSafeVolumeCore) {
                        Spacer(modifier = Modifier.height(12.dp))
                        PlayerVolumeLimitBar(
                            hpState = hpState,
                            hapticsEnabled = hapticsEnabled,
                            onSetVolumePercent = { playerViewModel.setPlayerVolumePercent(it) },
                            onRequestOverride = {
                                capOverrideError = null
                                showCapOverrideDialog = true
                            },
                            onCancelOverride = { playerViewModel.cancelTenMinuteOverride() }
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Surface(
                        color = Color.Transparent,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .zephyrGlassSurface(
                                hazeState = npBackdropHazeState,
                                shape = MaterialTheme.shapes.large,
                                surfaceType = ZephyrGlassSurfaceType.CARD,
                                fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f)
                            )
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
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (settings.visualizerMasterEnabled) {
                                                    "Visualizador de audio: ON"
                                                } else {
                                                    "Visualizador de audio: OFF"
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            AppVectorIcon(AppIcon.GRAPHIC_EQ, contentDescription = null, size = 20.dp)
                                        },
                                        onClick = {
                                            showMoreActionsMenu = false
                                            settingsViewModel.setVisualizerMasterEnabled(!settings.visualizerMasterEnabled)
                                        },
                                        modifier = Modifier.testTag("now_playing_toggle_visualizer_menu_item")
                                    )
                                    if (canSafeVolumeCore) {
                                        DropdownMenuItem(
                                            text = { Text("Volumen seguro (${hpState.activeCapPercent}%)") },
                                            leadingIcon = {
                                                AppVectorIcon(
                                                    if (hpState.settings.enabled) AppIcon.SECURITY else AppIcon.SHIELD_OFF,
                                                    null,
                                                    size = 20.dp
                                                )
                                            },
                                            onClick = {
                                                showMoreActionsMenu = false
                                                showSafeVolumeSheet = true
                                            }
                                        )
                                    }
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

    NowPlayingSheetsAndDialogs(
        song = song,
        playbackState = playbackState,
        settings = settings,
        activeOutputDeviceType = activeDeviceType,
        albumAccentColor = albumAccentColor,
        castState = castState,
        currentSongRating = currentSongRating,
        canRatings = canRatings,
        canAutoLyrics = canAutoLyrics,
        playerViewModel = playerViewModel,
        settingsViewModel = settingsViewModel,
        showMetadataEditor = showMetadataEditor,
        onDismissMetadataEditor = { showMetadataEditor = false },
        showRatingDialog = showRatingDialog,
        onDismissRatingDialog = { showRatingDialog = false },
        showLyricsOptionsSheet = showLyricsOptionsSheet,
        onDismissLyricsOptionsSheet = { showLyricsOptionsSheet = false },
        showOnlineLyricsSearchSheet = showOnlineLyricsSearchSheet,
        onOpenOnlineLyricsSearchSheet = { showOnlineLyricsSearchSheet = true },
        onDismissOnlineLyricsSearchSheet = { showOnlineLyricsSearchSheet = false },
        showSavedLyricsManagerSheet = showSavedLyricsManagerSheet,
        onOpenSavedLyricsManagerSheet = { showSavedLyricsManagerSheet = true },
        onDismissSavedLyricsManagerSheet = { showSavedLyricsManagerSheet = false },
        showLyricsProvidersSheet = showLyricsProvidersSheet,
        onOpenLyricsProvidersSheet = { showLyricsProvidersSheet = true },
        onDismissLyricsProvidersSheet = { showLyricsProvidersSheet = false },
        showDiagnosticsSheet = showDiagnosticsSheet,
        onDismissDiagnosticsSheet = { showDiagnosticsSheet = false },
        showTechInfoDialog = showTechInfoDialog,
        onDismissTechInfoDialog = { showTechInfoDialog = false },
        showManualOnlineMatchDialog = showManualOnlineMatchDialog,
        onOpenManualOnlineMatchDialog = { showManualOnlineMatchDialog = true },
        onDismissManualOnlineMatchDialog = { showManualOnlineMatchDialog = false },
        showCastSheet = showCastSheet,
        onDismissCastSheet = { showCastSheet = false },
        showQueueSheet = showQueueSheet,
        onDismissQueueSheet = { showQueueSheet = false },
        showSleepDialog = showSleepDialog,
        onDismissSleepDialog = { showSleepDialog = false },
        onOpenEqualizer = onOpenEqualizer,
        onLaunchBatchLyricsImport = { importBatchLyricsLauncher.launch(arrayOf("*/*")) },
        canAutoMix = canAutoMix,
        onAutoMixQueue = { playerViewModel.applyAutoMixToCurrentQueue() }
    )

    if (showSafeVolumeSheet) {
        SafeVolumePresetSheet(
            hpState = hpState,
            onSelectPreset = { preset ->
                if (preset == SafeVolumePreset.UNLIMITED) {
                    unlimitedWarningError = null
                    showSafeVolumeSheet = false
                    showUnlimitedWarningDialog = true
                } else {
                    playerViewModel.applySafeVolumePreset(preset) { res ->
                        if (res.success) {
                            showSafeVolumeSheet = false
                        }
                    }
                }
            },
            onRequestTenMinOverride = {
                capOverrideError = null
                showSafeVolumeSheet = false
                showCapOverrideDialog = true
            },
            onCancelOverride = {
                playerViewModel.cancelTenMinuteOverride()
                showSafeVolumeSheet = false
            },
            onDismiss = { showSafeVolumeSheet = false }
        )
    }

    if (showCapOverrideDialog) {
        val activePrompt = hpState.pendingCapPrompt ?: CapLimitPrompt(
            deviceType = hpState.activeDeviceType,
            capPercent = hpState.activeCapPercent,
            attemptedPercent = (hpState.activeCapPercent + 10).coerceAtMost(100),
            timestampMs = System.currentTimeMillis()
        )
        CapLimitConfirmationDialog(
            prompt = activePrompt,
            isPinProtected = hpState.settings.isPinConfigured,
            errorMessage = capOverrideError,
            onConfirmTenMinutes = { pinAttempt ->
                playerViewModel.confirmTenMinuteOverride(pinAttempt = pinAttempt) { res ->
                    if (res.success) {
                        showCapOverrideDialog = false
                        capOverrideError = null
                    } else {
                        capOverrideError = res.message
                    }
                }
            },
            onDismiss = {
                showCapOverrideDialog = false
                capOverrideError = null
                playerViewModel.dismissHearingCapPrompt()
            }
        )
    }

    if (showUnlimitedWarningDialog) {
        UnlimitedPresetWarningDialog(
            isPinProtected = hpState.settings.isPinConfigured,
            errorMessage = unlimitedWarningError,
            onConfirm = { pinAttempt ->
                playerViewModel.applySafeVolumePreset(
                    preset = SafeVolumePreset.UNLIMITED,
                    confirmedUnlimited = true,
                    pinAttempt = pinAttempt
                ) { res ->
                    if (res.success) {
                        showUnlimitedWarningDialog = false
                        unlimitedWarningError = null
                    } else {
                        unlimitedWarningError = res.message
                    }
                }
            },
            onDismiss = {
                showUnlimitedWarningDialog = false
                unlimitedWarningError = null
            }
        )
    }
    }
}

@Composable
private fun MixedPlaylistTimelineCard(
    mixedState: MixedPlaybackUiState,
    onSeekMix: (Long) -> Unit,
    onJumpToPair: (Int) -> Unit,
    onStopMix: () -> Unit,
    hazeState: HazeState? = LocalRootHazeState.current
) {
    val totalMs = mixedState.mixTotalDurationMs.coerceAtLeast(1L)
    val posMs = mixedState.mixPositionMs.coerceIn(0L, totalMs)
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val trackBg = MaterialTheme.colorScheme.surfaceVariant

    Surface(
        color = Color.Transparent,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .zephyrGlassSurface(
                hazeState = hazeState,
                shape = MaterialTheme.shapes.large,
                surfaceType = ZephyrGlassSurfaceType.CARD,
                fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
            )
            .testTag("mixed_playlist_timeline_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppVectorIcon(AppIcon.DJ, contentDescription = null, size = 16.dp, tint = tertiary)
                    Text(
                        text = if (mixedState.isTransitioning) {
                            mixedState.activeTransitionLabel.ifBlank { "Transición activa" }
                        } else {
                            "Mezcla continua • ${mixedState.playlistName}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (mixedState.isTransitioning) tertiary else primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (abs(mixedState.tempoMatchRatio - 1f) > 0.004f) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2f× BPM", mixedState.tempoMatchRatio),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                TextButton(
                    onClick = onStopMix,
                    modifier = Modifier.testTag("stop_mixed_playback_button")
                ) {
                    Text("Salir")
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
            ) {
                val w = size.width
                val h = size.height
                drawLine(trackBg, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                mixedState.markers.forEach { marker ->
                    val startFrac = (marker.startMsInMix.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                    val endFrac = ((marker.startMsInMix + marker.durationMs).toFloat() / totalMs.toFloat()).coerceIn(startFrac, 1f)
                    drawLine(
                        color = tertiary.copy(alpha = 0.78f),
                        start = Offset(startFrac * w, h * 0.5f),
                        end = Offset(maxOf(startFrac * w + 4f, endFrac * w), h * 0.5f),
                        strokeWidth = 6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                val progFrac = (posMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                drawLine(primary, Offset(0f, h * 0.5f), Offset(progFrac * w, h * 0.5f), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            }

            Slider(
                value = posMs.toFloat(),
                onValueChange = { onSeekMix(it.toLong()) },
                valueRange = 0f..totalMs.toFloat(),
                modifier = Modifier.testTag("mixed_timeline_seek_slider")
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${formatDurationMs(mixedState.trackPositionMs)} / ${formatDurationMs(mixedState.trackDurationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Set: ${formatDurationMs(posMs)} / ${formatDurationMs(totalMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (mixedState.markers.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    mixedState.markers.forEach { marker ->
                        val isNear = posMs in (marker.startMsInMix - 2_000L)..(marker.startMsInMix + marker.durationMs + 1_000L)
                        FilterChip(
                            selected = isNear,
                            onClick = { onJumpToPair(marker.pairIndex) },
                            label = { Text("${marker.pairIndex + 1}→${marker.pairIndex + 2} (${marker.transitionType.label})") },
                            modifier = Modifier.testTag("mixed_marker_chip_${marker.pairIndex}")
                        )
                    }
                }
            }
        }
    }
}

