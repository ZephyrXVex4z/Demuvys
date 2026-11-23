package com.example.ui.screens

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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import com.example.model.FontStyle
import com.example.model.LrcDocument
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsFontWeight
import com.example.model.LyricsSettings
import com.example.model.PlayerStyle
import com.example.model.RepeatMode
import com.example.model.Song
import com.example.ui.components.AudioDiagnosticsSheet
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.LyricsBackgroundBackdrop
import com.example.ui.components.LyricsCustomizationSheet
import com.example.ui.components.SingleMetadataEditorSheet
import com.example.ui.components.SongArtwork
import com.example.ui.components.formatDurationMs
import com.example.ui.components.resolveLyricsColors
import com.example.ui.theme.LocalUserSettings
import com.example.ui.theme.resolveLyricsFontFamily
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import kotlin.math.abs
import kotlin.math.sin

/**
 * Pantalla "Reproduciendo ahora" con soporte de estilos (Moderno, Vinilo, Minimalista),
 * metadatos Hi-Res, visualizador en tiempo real, barra de progreso con forma de onda,
 * letras sincronizadas (.lrc) totalmente personalizables, temporizador de apagado y cola editable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    onClose: () -> Unit,
    onOpenEqualizer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = LocalUserSettings.current
    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
    val visualizerBars by playerViewModel.visualizerBars.collectAsStateWithLifecycle()
    val lyrics by playerViewModel.lyrics.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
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
    DisposableEffect(hostView, showLyricsMode, settings.lyrics.keepScreenOn) {
        val shouldKeepOn = showLyricsMode && settings.lyrics.keepScreenOn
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
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
    ) {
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
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimizar reproductor")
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
                if (showLyricsMode) {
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

            // Zona central: Letras LRC personalizables o Carátula (Moderno / Vinilo / Minimalista)
            if (showLyricsMode) {
                val songOffsetMs = settings.lyricsSongOffsets[song.uri] ?: 0L
                SyncedLyricsPanel(
                    song = song,
                    lyrics = lyrics,
                    positionMs = playbackState.positionMs,
                    albumAccentColor = albumAccentColor,
                    lyricsSettings = settings.lyrics,
                    appFontStyle = settings.fontStyle,
                    songOffsetMs = songOffsetMs,
                    isExpanded = isLyricsExpanded,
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
                    playerStyle = settings.playerStyle,
                    animationsEnabled = settings.animationsEnabled
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Visualizador opcional en tiempo real
            if (settings.showVisualizer && settings.playerStyle != PlayerStyle.MINIMAL) {
                LiveAudioVisualizer(
                    bars = visualizerBars,
                    isPlaying = playbackState.isPlaying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                )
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
                        text = if (song.isSingle) "${song.artist} • Sencillo" else "${song.artist} — ${song.album}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
                IconButton(onClick = { playerViewModel.toggleFavoriteCurrent() }) {
                    Icon(
                        imageVector = if (song.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Insignia técnica Hi-Res solicitada (tocable para abrir Diagnóstico completo)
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
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Barra de progreso con forma de onda interactiva
            val progress = if (playbackState.durationMs > 0L) {
                (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f

            WaveformSeekBar(
                songSeed = song.id,
                progress = progress,
                onSeekFraction = { frac ->
                    val target = (playbackState.durationMs * frac).toLong()
                    playerViewModel.seekTo(target)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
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
private fun PlayerArtworkHero(
    song: Song,
    isPlaying: Boolean,
    playerStyle: PlayerStyle,
    animationsEnabled: Boolean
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
        PlayerStyle.MODERN -> {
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
}

@Composable
private fun LiveAudioVisualizer(
    bars: FloatArray,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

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

@Composable
private fun WaveformSeekBar(
    songSeed: Long,
    progress: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.surfaceVariant
    val barCount = 52

    val amplitudes = remember(songSeed) {
        FloatArray(barCount) { idx ->
            val raw = abs(sin((idx + 1) * 0.43 + (songSeed % 97) * 0.17)).toFloat()
            (0.22f + raw * 0.78f).coerceIn(0.2f, 1f)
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

        for (i in 0 until barCount) {
            val barFrac = i.toFloat() / (barCount - 1).toFloat()
            val h = size.height * amplitudes[i]
            val x = i * (barWidth + gap)
            drawRoundRect(
                color = if (barFrac <= progress) activeColor else inactiveColor,
                topLeft = Offset(x, centerY - h / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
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
