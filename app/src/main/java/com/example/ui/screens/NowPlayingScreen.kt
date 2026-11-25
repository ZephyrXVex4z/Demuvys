package com.example.ui.screens

import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.coil.AlbumThemePalette
import com.example.data.coil.AudioArtRequest
import com.example.experience.CapabilityIds
import com.example.model.AppThemeMode
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.FontStyle
import com.example.model.LrcDocument
import com.example.model.LufsTelemetry
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsFontWeight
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
import com.example.ui.components.CavaVisualizer
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.LyricsBackgroundBackdrop
import com.example.ui.components.LyricsCustomizationSheet
import com.example.ui.components.SingleMetadataEditorSheet
import com.example.ui.components.SkeuomorphicPlayerView
import com.example.ui.components.SongArtwork
import com.example.ui.components.formatDurationMs
import com.example.ui.components.resolveLyricsColors
import com.example.ui.theme.LocalUserSettings
import com.example.ui.theme.resolveLyricsFontFamily
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pantalla "Reproduciendo ahora" con soporte de estilos (Moderno, Vinilo, Minimalista),
 * fondos personalizados y paleta de portada, barra de forma de onda configurable,
 * gestos personalizables en la portada, visualizadores experimentales y análisis LUFS.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    onClose: () -> Unit,
    onOpenEqualizer: () -> Unit,
    isEmbeddedTab: Boolean = false,
    modifier: Modifier = Modifier
) {
    val settings = LocalUserSettings.current
    val caps = LocalCapabilities.current
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canEditMeta = caps.isEnabled(CapabilityIds.METADATA_EDITOR)
    val canSingles = caps.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
    val canLabVis = caps.isEnabled(CapabilityIds.LAB_VISUALIZERS)
    val canLabLufs = caps.isEnabled(CapabilityIds.LAB_LUFS)

    val effectivePersonalization = if (canFullCustom) settings.personalization else PersonalizationSettings()
    val effectivePlayerStyle = if (canFullCustom) settings.playerStyle else PlayerStyle.MODERN
    val effectiveShowVisualizer = if (canFullCustom) settings.showVisualizer else true
    val effectiveVisualizerStyle = if (canLabVis) settings.zephyrLab.experimentalVisualizerStyle else ExperimentalVisualizerStyle.SPECTRUM
    val effectiveLyricsSettings = if (canFullCustom) settings.lyrics else LyricsSettings()
    val effectiveFontStyle = if (canFullCustom) settings.fontStyle else FontStyle.GEOMETRIC
    val effectiveAnimations = if (canFullCustom) settings.animationsEnabled else true
    val isAmoledTheme = (if (canFullCustom) settings.themeMode else AppThemeMode.AUTO) == AppThemeMode.AMOLED
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
    val visualizerBars by playerViewModel.visualizerBars.collectAsStateWithLifecycle()
    val waveformSamples by playerViewModel.waveformSamples.collectAsStateWithLifecycle()
    val lufsTelemetry by playerViewModel.lufsTelemetry.collectAsStateWithLifecycle()
    val lyrics by playerViewModel.lyrics.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val albumPalette by playerViewModel.albumPalette.collectAsStateWithLifecycle()
    val dspTelemetry by playerViewModel.dspTelemetry.collectAsStateWithLifecycle()
    val activeDevice by playerViewModel.activeDevice.collectAsStateWithLifecycle()

    var showLyricsMode by remember { mutableStateOf(false) }
    var isLyricsExpanded by remember { mutableStateOf(false) }
    var showLyricsOptionsSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showMetadataEditor by remember { mutableStateOf(false) }
    var showDiagnosticsSheet by remember { mutableStateOf(false) }

    val song = playbackState.currentSong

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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        NowPlayingBackdrop(
            personalization = effectivePersonalization,
            songUri = song?.uri,
            albumPalette = albumPalette,
            albumAccentColor = albumAccentColor,
            animationsEnabled = effectiveAnimations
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
                .widthIn(max = 620.dp)
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Barra superior
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("close_now_playing")) {
                    Icon(
                        imageVector = if (isEmbeddedTab) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.KeyboardArrowDown,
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
                if (canTechInfo) {
                    IconButton(
                        onClick = { showDiagnosticsSheet = true },
                        modifier = Modifier.testTag("now_playing_diagnostics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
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
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Opciones de letras",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = { showLyricsMode = !showLyricsMode },
                    modifier = Modifier.testTag("toggle_lyrics_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lyrics,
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

            Spacer(modifier = Modifier.height(14.dp))

            val useSkeuomorphicDeck = effectivePlayerStyle == PlayerStyle.SKEUOMORPHIC && !showLyricsMode
            val useCavaInPlayer = effectivePersonalization.cava.enabledInPlayer ||
                effectiveVisualizerStyle == ExperimentalVisualizerStyle.CAVA

            if (useSkeuomorphicDeck) {
                SkeuomorphicPlayerView(
                    song = song,
                    playbackState = playbackState,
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
                if (canEditMeta) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(
                            onClick = { showMetadataEditor = true },
                            modifier = Modifier.testTag("now_playing_edit_metadata_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Editar metadatos")
                        }
                    }
                }
            } else {
                // Zona central: Letras LRC personalizables o Carátula (Moderno / Vinilo / Minimalista)
                if (showLyricsMode) {
                    val songOffsetMs = settings.lyricsSongOffsets[song.uri] ?: 0L
                    SyncedLyricsPanel(
                        song = song,
                        lyrics = lyrics,
                        positionMs = playbackState.positionMs,
                        albumAccentColor = albumAccentColor,
                        lyricsSettings = effectiveLyricsSettings,
                        appFontStyle = effectiveFontStyle,
                        songOffsetMs = songOffsetMs,
                        isExpanded = isLyricsExpanded,
                        canCustomizeLyrics = canFullCustom,
                        onToggleExpand = { isLyricsExpanded = !isLyricsExpanded },
                        onOpenOptions = { showLyricsOptionsSheet = true },
                        onAdjustOffset = { delta -> settingsViewModel.adjustSongLyricsOffset(song.uri, delta) },
                        onSeekTo = { playerViewModel.seekTo(it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isLyricsExpanded) 480.dp else 330.dp)
                    )
                } else {
                    PlayerArtworkHero(
                        song = song,
                        isPlaying = playbackState.isPlaying,
                        playerStyle = effectivePlayerStyle,
                        animationsEnabled = effectiveAnimations,
                        gestures = effectivePersonalization.gestures,
                        onSeekDeltaMs = { deltaMs ->
                            val nextPos = (playbackState.positionMs + deltaMs).coerceIn(0L, playbackState.durationMs.coerceAtLeast(1L))
                            playerViewModel.seekTo(nextPos)
                        },
                        onNextTrack = { playerViewModel.next() },
                        onPrevTrack = { playerViewModel.previous() },
                        onMinimize = onClose,
                        onOpenLyrics = { showLyricsMode = true }
                    )
                }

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
                                .height(56.dp)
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
                                .height(50.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // Metadatos e insignia de calidad exacta (Formato, bit depth, sample rate, bitrate)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (canSingles && song.isSingle) "${song.artist} • Sencillo" else "${song.artist} — ${song.album}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (canEditMeta) {
                        IconButton(
                            onClick = { showMetadataEditor = true },
                            modifier = Modifier.testTag("now_playing_edit_metadata_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Editar metadatos",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { playerViewModel.toggleFavoriteCurrent() }) {
                        Icon(
                            imageVector = if (song.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = "Favorito",
                            tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (canTechInfo) {
                    Spacer(modifier = Modifier.height(8.dp))

                    // Insignia técnica Hi-Res + LRC + Dispositivo + Telemetría LUFS si está activa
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

                Spacer(modifier = Modifier.height(18.dp))

                // Barra de progreso con forma de onda personalizable
                val progress = if (playbackState.durationMs > 0L) {
                    (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f

                WaveformSeekBar(
                    songSeed = song.id,
                    progress = progress,
                    config = effectivePersonalization.waveform,
                    onSeekFraction = { frac ->
                        val target = (playbackState.durationMs * frac).toLong()
                        playerViewModel.seekTo(target)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                )

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = formatDurationMs(playbackState.positionMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatDurationMs(playbackState.durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Controles principales de reproducción
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(onClick = { playerViewModel.toggleShuffle() }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Shuffle,
                            contentDescription = "Aleatorio",
                            tint = if (playbackState.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(onClick = { playerViewModel.previous() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Anterior", modifier = Modifier.size(34.dp))
                    }

                    FilledIconButton(
                        onClick = { playerViewModel.togglePlayPause() },
                        shape = CircleShape,
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("now_playing_play_pause")
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pausar" else "Reproducir",
                            modifier = Modifier.size(38.dp)
                        )
                    }

                    IconButton(onClick = { playerViewModel.next() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Siguiente", modifier = Modifier.size(34.dp))
                    }

                    IconButton(onClick = { playerViewModel.cycleRepeat() }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = if (playbackState.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            contentDescription = "Repetir",
                            tint = if (playbackState.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Acciones secundarias: EQ, Cola, Sencillo, Temporizador
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(onClick = onOpenEqualizer) {
                    Icon(Icons.Filled.Equalizer, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("EQ")
                }

                TextButton(onClick = { showQueueSheet = true }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Cola (${playbackState.queue.size})")
                }

                if (canSingles) {
                    TextButton(onClick = { playerViewModel.toggleSingleCurrent() }) {
                        Icon(
                            Icons.Filled.Album,
                            null,
                            tint = if (song.isSingle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (song.isSingle) "Sencillo" else "Álbum")
                    }
                }

                TextButton(onClick = { showSleepDialog = true }) {
                    val timerLabel = when {
                        playbackState.sleepAfterCurrentTrack -> "Fin pista"
                        playbackState.sleepTimerRemainingMs != null -> formatDurationMs(playbackState.sleepTimerRemainingMs!!)
                        else -> "Sleep"
                    }
                    Icon(Icons.Filled.Bedtime, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(timerLabel)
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

    // Hoja inferior en vivo para personalizar letras desde la pantalla de letras
    if (showLyricsOptionsSheet) {
        LyricsCustomizationSheet(
            settings = settings,
            settingsViewModel = settingsViewModel,
            currentSong = song,
            albumAccentColor = albumAccentColor,
            onDismiss = { showLyricsOptionsSheet = false }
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
                    itemsIndexed(playbackState.queue) { idx, qSong ->
                        val isCurrent = idx == playbackState.currentIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { playerViewModel.jumpToQueueIndex(idx) }
                                .padding(vertical = 6.dp)
                        ) {
                            SongArtwork(audioUri = qSong.uri, contentDescription = null, size = 40.dp)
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
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Subir", modifier = Modifier.size(18.dp))
                                }
                            }
                            if (idx < playbackState.queue.lastIndex) {
                                IconButton(onClick = { playerViewModel.moveQueueItem(idx, idx + 1) }) {
                                    Icon(Icons.Filled.ArrowDownward, contentDescription = "Bajar", modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(onClick = { playerViewModel.removeFromQueue(idx) }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Quitar", modifier = Modifier.size(18.dp))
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
private fun NowPlayingBackdrop(
    personalization: PersonalizationSettings,
    songUri: String?,
    albumPalette: AlbumThemePalette?,
    albumAccentColor: Color?,
    animationsEnabled: Boolean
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
            if (!songUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(AudioArtRequest(songUri))
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(opacity * 0.72f)
                        .blur(32.dp)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                baseBg.copy(alpha = 0.35f),
                                baseBg.copy(alpha = 0.75f),
                                baseBg.copy(alpha = 0.94f)
                            )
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
            val phase by if (animationsEnabled) {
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
    animationsEnabled: Boolean,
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
        when (playerStyle) {
            PlayerStyle.VINYL -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .aspectRatio(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        tonalElevation = 8.dp,
                        color = Color(0xFF0E111A),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = if (isPlaying && animationsEnabled) angle else 0f
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            SongArtwork(
                                audioUri = song.uri,
                                contentDescription = song.title,
                                modifier = Modifier
                                    .fillMaxSize(0.68f)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }
            }

            PlayerStyle.MINIMAL -> {
                SongArtwork(
                    audioUri = song.uri,
                    contentDescription = song.title,
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .aspectRatio(1f)
                )
            }

            PlayerStyle.MODERN, PlayerStyle.SKEUOMORPHIC -> {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .aspectRatio(1f)
                ) {
                    SongArtwork(
                        audioUri = song.uri,
                        contentDescription = song.title,
                        modifier = Modifier.fillMaxSize()
                    )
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

@Composable
private fun SyncedLyricsPanel(
    song: Song,
    lyrics: LrcDocument,
    positionMs: Long,
    albumAccentColor: Color?,
    lyricsSettings: LyricsSettings,
    appFontStyle: FontStyle,
    songOffsetMs: Long,
    isExpanded: Boolean,
    canCustomizeLyrics: Boolean,
    onToggleExpand: () -> Unit,
    onOpenOptions: () -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val resolvedColors = resolveLyricsColors(
        lyricsSettings = lyricsSettings,
        primaryAccent = MaterialTheme.colorScheme.primary,
        albumAccentColor = albumAccentColor
    )
    val fontFamily = resolveLyricsFontFamily(lyricsSettings.fontOption, appFontStyle)
    val baseWeight = if (lyricsSettings.fontWeight == LyricsFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val textAlign = when (lyricsSettings.alignment) {
        LyricsAlignment.LEFT -> TextAlign.Start
        LyricsAlignment.CENTER -> TextAlign.Center
        LyricsAlignment.RIGHT -> TextAlign.End
    }
    val scaleOrigin = when (lyricsSettings.alignment) {
        LyricsAlignment.LEFT -> TransformOrigin(0f, 0.5f)
        LyricsAlignment.CENTER -> TransformOrigin(0.5f, 0.5f)
        LyricsAlignment.RIGHT -> TransformOrigin(1f, 0.5f)
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        tonalElevation = 4.dp,
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LyricsBackgroundBackdrop(
                songUri = song.uri,
                albumAccentColor = albumAccentColor,
                lyricsSettings = lyricsSettings
            )

            Column(modifier = Modifier.fillMaxSize()) {
                // Barra superior de la vista de letras: Sync rápida + Expandir + Opciones
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.28f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.14f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.clickable { onAdjustOffset(-100L) }
                        ) {
                            Text(
                                text = "-0.1s",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                        Text(
                            text = if (songOffsetMs == 0L) lyricsSettings.presetName
                            else "${if (songOffsetMs > 0) "+" else ""}${songOffsetMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        Surface(
                            color = Color.White.copy(alpha = 0.14f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.clickable { onAdjustOffset(100L) }
                        ) {
                            Text(
                                text = "+0.1s",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleExpand,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = if (isExpanded) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                                contentDescription = if (isExpanded) "Contraer letras" else "Expandir letras",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (canCustomizeLyrics) {
                            IconButton(
                                onClick = onOpenOptions,
                                modifier = Modifier
                                    .size(38.dp)
                                    .testTag("lyrics_options_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = "Opciones de letras",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                if (lyrics.isEmpty) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Text(
                            text = "Sin letras",
                            fontFamily = fontFamily,
                            fontWeight = baseWeight,
                            fontSize = lyricsSettings.fontSizeSp.sp,
                            color = resolvedColors.inactive
                        )
                    }
                } else {
                    val activeIndex = lyrics.activeLineIndex(positionMs, songOffsetMs)
                    val effectivePosMs = lyrics.adjustedPositionMs(positionMs, songOffsetMs)
                    val listState = rememberLazyListState()

                    LaunchedEffect(activeIndex, lyricsSettings.autoScroll, lyricsSettings.animationType) {
                        if (lyricsSettings.autoScroll && activeIndex >= 0) {
                            val targetIdx = (activeIndex - 2).coerceAtLeast(0)
                            if (lyricsSettings.animationType == LyricsAnimationType.NONE) {
                                listState.scrollToItem(targetIdx)
                            } else {
                                listState.animateScrollToItem(targetIdx)
                            }
                        }
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            horizontal = 18.dp,
                            vertical = 20.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(lyricsSettings.lineSpacingDp.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(lyrics.lines) { idx, line ->
                            val isCurrent = idx == activeIndex
                            val isPast = activeIndex >= 0 && idx < activeIndex

                            val targetScale = if (isCurrent) lyricsSettings.activeScale else 1f
                            val targetAlpha = if (isCurrent) 1f else lyricsSettings.inactiveOpacity
                            val targetBlur = if (isCurrent) 0f else lyricsSettings.inactiveBlurDp
                            val targetColor = when {
                                isCurrent -> resolvedColors.active
                                isPast -> resolvedColors.past
                                else -> resolvedColors.inactive
                            }

                            val scale by animateFloatAsState(
                                targetValue = targetScale,
                                animationSpec = when (lyricsSettings.animationType) {
                                    LyricsAnimationType.NONE -> snap()
                                    LyricsAnimationType.SMOOTH -> tween(durationMillis = 280)
                                    LyricsAnimationType.SPRING -> spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                },
                                label = "lyric_scale"
                            )
                            val alphaAnim by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = if (lyricsSettings.animationType == LyricsAnimationType.NONE) snap() else tween(260),
                                label = "lyric_alpha"
                            )
                            val blurAnim by animateFloatAsState(
                                targetValue = targetBlur,
                                animationSpec = if (lyricsSettings.animationType == LyricsAnimationType.NONE) snap() else tween(260),
                                label = "lyric_blur"
                            )
                            val colorAnim by animateColorAsState(
                                targetValue = targetColor,
                                animationSpec = if (lyricsSettings.animationType == LyricsAnimationType.NONE) snap() else tween(260),
                                label = "lyric_color"
                            )

                            val blurMod = if (blurAnim > 0.1f) Modifier.blur(blurAnim.dp) else Modifier
                            val clickMod = if (lyricsSettings.tapToSeek) {
                                Modifier.clickable {
                                    val seekTarget = (line.timestampMs + lyrics.offsetMs + songOffsetMs).coerceAtLeast(0L)
                                    onSeekTo(seekTarget)
                                }
                            } else Modifier

                            val lineTextModifier = Modifier
                                .fillMaxWidth()
                                .then(clickMod)
                                .alpha(alphaAnim)
                                .then(blurMod)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = scaleOrigin
                                }
                                .padding(vertical = 4.dp)

                            if (isCurrent && lyricsSettings.wordByWordHighlight && line.words.isNotEmpty()) {
                                val annotated = buildAnnotatedString {
                                    line.words.forEach { word ->
                                        val isSpokenOrActive = effectivePosMs >= word.startMs
                                        val wordColor = if (isSpokenOrActive) {
                                            colorAnim
                                        } else {
                                            colorAnim.copy(alpha = 0.40f)
                                        }
                                        withStyle(
                                            SpanStyle(
                                                color = wordColor,
                                                fontWeight = if (isSpokenOrActive && baseWeight == FontWeight.Bold) FontWeight.ExtraBold else baseWeight
                                            )
                                        ) {
                                            append(word.text)
                                        }
                                    }
                                }
                                Text(
                                    text = annotated,
                                    fontFamily = fontFamily,
                                    fontWeight = baseWeight,
                                    fontSize = lyricsSettings.fontSizeSp.sp,
                                    lineHeight = (lyricsSettings.fontSizeSp * 1.32f).sp,
                                    textAlign = textAlign,
                                    modifier = lineTextModifier
                                )
                            } else {
                                Text(
                                    text = line.text,
                                    fontFamily = fontFamily,
                                    fontWeight = baseWeight,
                                    fontSize = lyricsSettings.fontSizeSp.sp,
                                    lineHeight = (lyricsSettings.fontSizeSp * 1.32f).sp,
                                    color = colorAnim,
                                    textAlign = textAlign,
                                    modifier = lineTextModifier
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
