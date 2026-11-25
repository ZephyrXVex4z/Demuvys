package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.CavaVisualizerConfig
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.PlaybackUiState
import com.example.model.RepeatMode
import com.example.model.Song
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class HardwareDeckPalette(
    val chassisTop: Color,
    val chassisMid: Color,
    val chassisBottom: Color,
    val chassisRimHighlight: Color,
    val chassisRimShadow: Color,
    val grainColor: Color,
    val screwBody: Color,
    val screwSlot: Color,
    val engravedText: Color,
    val screenBgTop: Color,
    val screenBgBottom: Color,
    val screenBevelOuter: Color,
    val screenBevelInner: Color,
    val oledTextPrimary: Color,
    val oledTextSecondary: Color,
    val oledAccent: Color,
    val oledAmber: Color,
    val buttonTop: Color,
    val buttonBottom: Color,
    val buttonBorderLight: Color,
    val buttonBorderDark: Color,
    val buttonIcon: Color,
    val knobWell: Color,
    val knobRingTrack: Color,
    val knobFaceLight: Color,
    val knobFaceDark: Color,
    val knobNotch: Color
)

@Composable
private fun rememberHardwarePalette(
    isDarkTheme: Boolean,
    isAmoledTheme: Boolean,
    accent: Color
): HardwareDeckPalette {
    return remember(isDarkTheme, isAmoledTheme, accent) {
        when {
            isAmoledTheme -> HardwareDeckPalette(
                chassisTop = Color(0xFF0B0D11),
                chassisMid = Color(0xFF050608),
                chassisBottom = Color(0xFF000000),
                chassisRimHighlight = Color(0xFF282E3A),
                chassisRimShadow = Color(0xFF000000),
                grainColor = Color.White.copy(alpha = 0.025f),
                screwBody = Color(0xFF1A1E26),
                screwSlot = Color(0xFF07080B),
                engravedText = Color(0xFF9EA9BC),
                screenBgTop = Color(0xFF030508),
                screenBgBottom = Color(0xFF000000),
                screenBevelOuter = Color(0xFF232834),
                screenBevelInner = Color(0xFF0A0D14),
                oledTextPrimary = Color(0xFFF3F7FF),
                oledTextSecondary = Color(0xFF8FA2BD),
                oledAccent = accent,
                oledAmber = Color(0xFFFFB74D),
                buttonTop = Color(0xFF1A1F28),
                buttonBottom = Color(0xFF090B0F),
                buttonBorderLight = Color(0xFF333B4A),
                buttonBorderDark = Color(0xFF000000),
                buttonIcon = Color(0xFFE6ECF7),
                knobWell = Color(0xFF020305),
                knobRingTrack = Color(0xFF1C222D),
                knobFaceLight = Color(0xFF272D39),
                knobFaceDark = Color(0xFF0D1016),
                knobNotch = accent
            )

            isDarkTheme -> HardwareDeckPalette(
                chassisTop = Color(0xFF2F3541),
                chassisMid = Color(0xFF222731),
                chassisBottom = Color(0xFF161921),
                chassisRimHighlight = Color(0xFF4A5365),
                chassisRimShadow = Color(0xFF0B0D12),
                grainColor = Color.White.copy(alpha = 0.035f),
                screwBody = Color(0xFF3F4756),
                screwSlot = Color(0xFF141820),
                engravedText = Color(0xFFAEB8C9),
                screenBgTop = Color(0xFF0B111A),
                screenBgBottom = Color(0xFF070B12),
                screenBevelOuter = Color(0xFF3E4656),
                screenBevelInner = Color(0xFF06090E),
                oledTextPrimary = Color(0xFFEBF2FA),
                oledTextSecondary = Color(0xFF93A5BE),
                oledAccent = accent,
                oledAmber = Color(0xFFFFB74D),
                buttonTop = Color(0xFF39404E),
                buttonBottom = Color(0xFF1E232C),
                buttonBorderLight = Color(0xFF566075),
                buttonBorderDark = Color(0xFF0F1218),
                buttonIcon = Color(0xFFF1F5FB),
                knobWell = Color(0xFF11151D),
                knobRingTrack = Color(0xFF293140),
                knobFaceLight = Color(0xFF475061),
                knobFaceDark = Color(0xFF20252F),
                knobNotch = accent
            )

            else -> HardwareDeckPalette(
                chassisTop = Color(0xFFECEFF4),
                chassisMid = Color(0xFFDCE1EA),
                chassisBottom = Color(0xFFC8CFD9),
                chassisRimHighlight = Color(0xFFFFFFFF),
                chassisRimShadow = Color(0xFF9BA5B5),
                grainColor = Color.Black.copy(alpha = 0.03f),
                screwBody = Color(0xFFC5CCD8),
                screwSlot = Color(0xFF5D6675),
                engravedText = Color(0xFF3B4352),
                screenBgTop = Color(0xFF131B26),
                screenBgBottom = Color(0xFF0C121A),
                screenBevelOuter = Color(0xFF9CA5B4),
                screenBevelInner = Color(0xFF0A0F16),
                oledTextPrimary = Color(0xFFF2F6FC),
                oledTextSecondary = Color(0xFF9EB0C9),
                oledAccent = accent,
                oledAmber = Color(0xFFFFCA62),
                buttonTop = Color(0xFFF7F9FC),
                buttonBottom = Color(0xFFC8D0DC),
                buttonBorderLight = Color(0xFFFFFFFF),
                buttonBorderDark = Color(0xFF96A0B0),
                buttonIcon = Color(0xFF1F2633),
                knobWell = Color(0xFFB5BDC9),
                knobRingTrack = Color(0xFF9BA4B3),
                knobFaceLight = Color(0xFFF7F9FC),
                knobFaceDark = Color(0xFFBCC4D1),
                knobNotch = accent
            )
        }
    }
}

/**
 * Reproductor "Esqueumórfico" estilo consola/deck Hi-Fi físico:
 * - Chasis de aluminio anodizado cepillado con tornillos en las esquinas
 * - Pantalla OLED/VFD empotrada con carátula, datos Hi-Res y visualizador CAVA opcional
 * - Perillas giratorias táctiles de Progreso (Jog) y Volumen maestro real
 * - Botonera mecánica con relieve, sombras y LEDs indicadores de estado
 */
@Composable
fun SkeuomorphicPlayerView(
    song: Song,
    playbackState: PlaybackUiState,
    visualizerBars: FloatArray,
    showVisualizer: Boolean,
    visualizerStyle: ExperimentalVisualizerStyle,
    cavaConfig: CavaVisualizerConfig,
    albumAccentColor: Color?,
    isDarkTheme: Boolean,
    isAmoledTheme: Boolean,
    canTechInfo: Boolean,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    positionMsFlow: StateFlow<Long>? = null
) {
    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    var volumeFraction by remember(audioManager, maxVolume) {
        val current = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(maxVolume / 2)
        mutableFloatStateOf((current.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f))
    }

    // Sincronizar perilla si el usuario usa botones físicos de volumen
    DisposableEffect(context, audioManager, maxVolume) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val vol = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
                volumeFraction = (vol.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f)
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    val accentColor = albumAccentColor ?: MaterialTheme.colorScheme.primary
    val palette = rememberHardwarePalette(isDarkTheme, isAmoledTheme, accentColor)

    val livePositionMs = if (positionMsFlow != null) {
        val collected by positionMsFlow.collectAsStateWithLifecycle()
        collected
    } else {
        playbackState.positionMs
    }
    val progressFraction = if (playbackState.durationMs > 0L) {
        (livePositionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    var scrubbingFraction by remember(song.id) { mutableStateOf<Float?>(null) }
    val effectiveProgress = scrubbingFraction ?: progressFraction

    val chassisShape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = if (isAmoledTheme) 4.dp else 14.dp, shape = chassisShape)
            .clip(chassisShape)
            .background(
                Brush.verticalGradient(
                    listOf(palette.chassisTop, palette.chassisMid, palette.chassisBottom)
                )
            )
            .border(width = 1.5.dp, color = palette.chassisRimHighlight, shape = chassisShape)
            .drawBehind {
                // Textura cepillada horizontal + tornillos en esquinas
                val step = 3.dp.toPx()
                var y = 0f
                while (y < size.height) {
                    drawLine(
                        color = palette.grainColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                    y += step
                }
                val inset = 14.dp.toPx()
                val r = 4.5.dp.toPx()
                drawHardwareScrew(Offset(inset, inset), r, palette)
                drawHardwareScrew(Offset(size.width - inset, inset), r, palette)
                drawHardwareScrew(Offset(inset, size.height - inset), r, palette)
                drawHardwareScrew(Offset(size.width - inset, size.height - inset), r, palette)
            }
            .padding(horizontal = 18.dp, vertical = 18.dp)
            .testTag("skeuomorphic_player_deck")
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            // Placa grabada superior con LED de encendido
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth()
            ) {
                LedIndicatorDot(
                    active = playbackState.isPlaying,
                    activeColor = Color(0xFF00E676),
                    idleColor = palette.oledAmber
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "ZEPHYR HI-FI DECK • 32-BIT FLOAT",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = palette.engravedText
                )
            }

            // Pantalla OLED / VFD empotrada con marco biselado
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.verticalGradient(listOf(palette.screenBgTop, palette.screenBgBottom))
                    )
                    .border(2.dp, palette.screenBevelOuter, RoundedCornerShape(14.dp))
                    .padding(2.dp)
                    .border(1.dp, palette.screenBevelInner, RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                        ) {
                            SongArtwork(
                                audioUri = song.uri,
                                contentDescription = song.title,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.oledTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${song.artist} — ${song.album}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.oledTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                            ) {
                                val displayedPosMs = if (scrubbingFraction != null) {
                                    (playbackState.durationMs * (scrubbingFraction ?: 0f)).toLong()
                                } else {
                                    livePositionMs
                                }
                                Text(
                                    text = "${formatDurationMs(displayedPosMs)} / ${formatDurationMs(playbackState.durationMs)}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = palette.oledAccent
                                )
                                if (canTechInfo) {
                                    Text(
                                        text = song.formatInfo().toDisplayBadge(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = palette.oledAmber,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { onOpenDiagnostics() }
                                    )
                                }
                            }
                        }
                    }

                    // Barra VFD de progreso dentro de la ventana OLED + CAVA integrado opcional
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(effectiveProgress.coerceIn(0f, 1f))
                                .height(6.dp)
                                .background(
                                    Brush.horizontalGradient(listOf(palette.oledAccent, palette.oledAmber))
                                )
                        )
                    }

                    if (showVisualizer) {
                        val effectiveCavaConfig = if (cavaConfig.enabledInPlayer || visualizerStyle == ExperimentalVisualizerStyle.CAVA) {
                            cavaConfig
                        } else {
                            cavaConfig.copy(
                                barCount = 24,
                                barThicknessDp = 5f,
                                barSpacingDp = 3f,
                                cornerRadiusDp = 2f
                            )
                        }
                        CavaVisualizer(
                            bars = visualizerBars,
                            config = effectiveCavaConfig,
                            isPlaying = playbackState.isPlaying,
                            albumAccentColor = albumAccentColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("skeuomorphic_cava_screen")
                        )
                    }
                }
            }

            // Fila dual de perillas rotatorias: Progreso (Jog) + Volumen Maestro
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                RotaryHardwareKnob(
                    label = "PROGRESO",
                    valueText = "${(effectiveProgress * 100).roundToInt()}%",
                    fraction = effectiveProgress,
                    palette = palette,
                    knobSize = 112.dp,
                    onFractionChange = { newFrac ->
                        scrubbingFraction = newFrac
                    },
                    onFractionCommit = { finalFrac ->
                        scrubbingFraction = null
                        val targetMs = (playbackState.durationMs * finalFrac).toLong()
                        onSeekTo(targetMs)
                    },
                    contentDescription = "Perilla rotatoria de progreso de reproducción",
                    modifier = Modifier.testTag("skeuomorphic_progress_knob")
                )

                RotaryHardwareKnob(
                    label = "VOLUMEN",
                    valueText = "${(volumeFraction * 100).roundToInt()}%",
                    fraction = volumeFraction,
                    palette = palette,
                    knobSize = 112.dp,
                    onFractionChange = { newFrac ->
                        volumeFraction = newFrac
                        val targetStep = (newFrac * maxVolume).roundToInt().coerceIn(0, maxVolume)
                        runCatching {
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                        }
                    },
                    onFractionCommit = {},
                    contentDescription = "Perilla rotatoria de volumen maestro",
                    modifier = Modifier.testTag("skeuomorphic_volume_knob")
                )
            }

            // Botonera mecánica de transporte principal con relieve y sombras
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                TactileHardwareButton(
                    icon = Icons.Filled.SkipPrevious,
                    contentDescription = "Anterior",
                    palette = palette,
                    size = 56.dp,
                    iconSize = 28.dp,
                    onClick = onPrevious,
                    modifier = Modifier.testTag("skeuomorphic_prev_button")
                )

                TactileHardwareButton(
                    icon = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playbackState.isPlaying) "Pausar" else "Reproducir",
                    palette = palette,
                    size = 74.dp,
                    iconSize = 36.dp,
                    ledActive = playbackState.isPlaying,
                    ledColor = palette.oledAccent,
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("now_playing_play_pause")
                )

                TactileHardwareButton(
                    icon = Icons.Filled.SkipNext,
                    contentDescription = "Siguiente",
                    palette = palette,
                    size = 56.dp,
                    iconSize = 28.dp,
                    onClick = onNext,
                    modifier = Modifier.testTag("skeuomorphic_next_button")
                )
            }

            // Interruptores secundarios estilo hardware con LED integrado
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                TactileHardwareButton(
                    icon = Icons.Filled.Shuffle,
                    contentDescription = "Aleatorio",
                    palette = palette,
                    size = 48.dp,
                    iconSize = 20.dp,
                    ledActive = playbackState.shuffleEnabled,
                    ledColor = palette.oledAccent,
                    onClick = onToggleShuffle,
                    modifier = Modifier.testTag("skeuomorphic_shuffle_button")
                )

                TactileHardwareButton(
                    icon = if (playbackState.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    contentDescription = "Repetir",
                    palette = palette,
                    size = 48.dp,
                    iconSize = 20.dp,
                    ledActive = playbackState.repeatMode != RepeatMode.OFF,
                    ledColor = palette.oledAccent,
                    onClick = onCycleRepeat,
                    modifier = Modifier.testTag("skeuomorphic_repeat_button")
                )

                TactileHardwareButton(
                    icon = if (song.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Favorito",
                    palette = palette,
                    size = 48.dp,
                    iconSize = 20.dp,
                    ledActive = song.isFavorite,
                    ledColor = Color(0xFFFF5277),
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("skeuomorphic_favorite_button")
                )

                TactileHardwareButton(
                    icon = Icons.Filled.Lyrics,
                    contentDescription = "Letras sincronizadas",
                    palette = palette,
                    size = 48.dp,
                    iconSize = 20.dp,
                    ledActive = song.lrcUri != null,
                    ledColor = palette.oledAmber,
                    onClick = onOpenLyrics,
                    modifier = Modifier.testTag("skeuomorphic_lyrics_button")
                )
            }
        }
    }
}

@Composable
private fun RotaryHardwareKnob(
    label: String,
    valueText: String,
    fraction: Float,
    palette: HardwareDeckPalette,
    knobSize: Dp,
    onFractionChange: (Float) -> Unit,
    onFractionCommit: (Float) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val clamped = fraction.coerceIn(0f, 1f)
    var latestFraction by remember { mutableFloatStateOf(clamped) }
    latestFraction = clamped

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.semantics { this.contentDescription = contentDescription }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(knobSize)
                .minimumInteractiveComponentSize()
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val frac = pointToKnobFraction(pos.x, pos.y, size.width / 2f, size.height / 2f)
                        latestFraction = frac
                        onFractionChange(frac)
                        onFractionCommit(frac)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { onFractionCommit(latestFraction) },
                        onDragCancel = { onFractionCommit(latestFraction) },
                        onDrag = { change, _ ->
                            change.consume()
                            val frac = pointToKnobFraction(
                                change.position.x,
                                change.position.y,
                                size.width / 2f,
                                size.height / 2f
                            )
                            latestFraction = frac
                            onFractionChange(frac)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerR = size.minDimension * 0.46f
                val arcR = size.minDimension * 0.43f
                val bodyR = size.minDimension * 0.34f

                // Marcas graduadas y arco LED (270 grados: desde 135° hasta 405°)
                val startAngleDeg = 135f
                val sweepMaxDeg = 270f
                val steps = 18
                for (i in 0..steps) {
                    val f = i.toFloat() / steps.toFloat()
                    val rad = Math.toRadians((startAngleDeg + f * sweepMaxDeg).toDouble())
                    val tickInner = outerR - 2.dp.toPx()
                    val tickOuter = outerR + 3.dp.toPx()
                    val activeTick = f <= clamped + 0.01f
                    drawLine(
                        color = if (activeTick) palette.knobNotch else palette.knobRingTrack,
                        start = Offset(
                            (center.x + tickInner * cos(rad)).toFloat(),
                            (center.y + tickInner * sin(rad)).toFloat()
                        ),
                        end = Offset(
                            (center.x + tickOuter * cos(rad)).toFloat(),
                            (center.y + tickOuter * sin(rad)).toFloat()
                        ),
                        strokeWidth = if (i % 6 == 0) 2.2.dp.toPx() else 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Arco indicador continuo
                drawArc(
                    color = palette.knobRingTrack,
                    startAngle = startAngleDeg,
                    sweepAngle = sweepMaxDeg,
                    useCenter = false,
                    topLeft = Offset(center.x - arcR, center.y - arcR),
                    size = Size(arcR * 2f, arcR * 2f),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )
                if (clamped > 0.005f) {
                    drawArc(
                        color = palette.knobNotch,
                        startAngle = startAngleDeg,
                        sweepAngle = sweepMaxDeg * clamped,
                        useCenter = false,
                        topLeft = Offset(center.x - arcR, center.y - arcR),
                        size = Size(arcR * 2f, arcR * 2f),
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Pozo empotrado de la perilla
                drawCircle(
                    color = palette.knobWell,
                    radius = bodyR + 4.dp.toPx(),
                    center = center
                )

                // Sombra proyectada debajo de la perilla
                drawCircle(
                    color = Color.Black.copy(alpha = 0.42f),
                    radius = bodyR,
                    center = Offset(center.x, center.y + 3.dp.toPx())
                )

                // Cuerpo metálico con degradado 3D
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(palette.knobFaceLight, palette.knobFaceDark),
                        start = Offset(center.x - bodyR, center.y - bodyR),
                        end = Offset(center.x + bodyR, center.y + bodyR)
                    ),
                    radius = bodyR,
                    center = center
                )

                // Aro especular del borde superior
                drawCircle(
                    color = palette.buttonBorderLight.copy(alpha = 0.55f),
                    radius = bodyR - 1.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )

                // Muesca indicadora giratoria
                val pointerAngleRad = Math.toRadians((startAngleDeg + clamped * sweepMaxDeg).toDouble())
                val pStart = bodyR * 0.34f
                val pEnd = bodyR * 0.84f
                drawLine(
                    color = palette.knobNotch,
                    start = Offset(
                        (center.x + pStart * cos(pointerAngleRad)).toFloat(),
                        (center.y + pStart * sin(pointerAngleRad)).toFloat()
                    ),
                    end = Offset(
                        (center.x + pEnd * cos(pointerAngleRad)).toFloat(),
                        (center.y + pEnd * sin(pointerAngleRad)).toFloat()
                    ),
                    strokeWidth = 3.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                ),
                color = palette.engravedText
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = palette.oledAccent
            )
        }
    }
}

@Composable
private fun TactileHardwareButton(
    icon: ImageVector,
    contentDescription: String,
    palette: HardwareDeckPalette,
    size: Dp,
    iconSize: Dp,
    ledActive: Boolean = false,
    ledColor: Color = palette.oledAccent,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shape = CircleShape

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .minimumInteractiveComponentSize()
            .shadow(
                elevation = if (pressed) 1.dp else 6.dp,
                shape = shape
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = if (pressed) {
                        listOf(palette.buttonBottom, palette.buttonTop)
                    } else {
                        listOf(palette.buttonTop, palette.buttonBottom)
                    }
                )
            )
            .border(
                width = 1.2.dp,
                brush = Brush.verticalGradient(
                    if (pressed) {
                        listOf(palette.buttonBorderDark, palette.buttonBorderLight)
                    } else {
                        listOf(palette.buttonBorderLight, palette.buttonBorderDark)
                    }
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .offset(y = if (pressed) 1.dp else 0.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (ledActive) ledColor else palette.buttonIcon,
                modifier = Modifier.size(iconSize)
            )
            if (ledActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 5.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(ledColor)
                )
            }
        }
    }
}

@Composable
private fun LedIndicatorDot(
    active: Boolean,
    activeColor: Color,
    idleColor: Color
) {
    val color = if (active) activeColor else idleColor
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, Color.Black.copy(alpha = 0.5f), CircleShape)
    )
}

private fun DrawScope.drawHardwareScrew(
    center: Offset,
    radius: Float,
    palette: HardwareDeckPalette
) {
    drawCircle(color = Color.Black.copy(alpha = 0.35f), radius = radius + 0.8f, center = Offset(center.x, center.y + 1f))
    drawCircle(color = palette.screwBody, radius = radius, center = center)
    drawLine(
        color = palette.screwSlot,
        start = Offset(center.x - radius * 0.6f, center.y - radius * 0.6f),
        end = Offset(center.x + radius * 0.6f, center.y + radius * 0.6f),
        strokeWidth = 1.4.dp.toPx(),
        cap = StrokeCap.Round
    )
}

/**
 * Convierte coordenadas táctiles alrededor del centro de la perilla a [0f..1f]
 * mapeado al recorrido angular clásico de 270° (desde 135° abajo-izquierda hasta 45° abajo-derecha).
 */
internal fun pointToKnobFraction(x: Float, y: Float, cx: Float, cy: Float): Float {
    val degRaw = Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()
    // Normalizar a [0, 360) donde 0° está a la derecha, 90° abajo, 135° abajo-izquierda
    val deg = (degRaw + 360f) % 360f
    // Desplazar para que 135° (inicio del recorrido) sea 0°
    val shifted = (deg - 135f + 360f) % 360f
    return when {
        shifted <= 270f -> (shifted / 270f).coerceIn(0f, 1f)
        shifted < 315f -> 1f // mitad derecha de la zona muerta inferior
        else -> 0f // mitad izquierda de la zona muerta inferior
    }
}
