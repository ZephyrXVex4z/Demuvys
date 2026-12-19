// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.screens.nowplaying

import android.graphics.LinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.CapabilityIds
import com.example.model.CavaVisualizerConfig
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.FontZone
import com.example.model.LufsTelemetry
import com.example.model.PlaybackUiState
import com.example.model.Song
import com.example.model.WaveformConfig
import com.example.model.WaveformStyle
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.LiveCavaVisualizer
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.SkeuomorphicPlayerView
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalFontResolver
import com.example.ui.theme.LocalTypographyConfig
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun NowPlayingLufsBadge(
    lufsFlow: StateFlow<LufsTelemetry>
) {
    val lufsTelemetry by lufsFlow.collectAsStateWithLifecycle()
    if (lufsTelemetry.integratedLufs > -69f) {
        AudioQualityBadge(
            text = "${String.format("%.1f", lufsTelemetry.integratedLufs)} LUFS",
            isHiRes = true
        )
    }
}

@Composable
internal fun NowPlayingSkeuomorphicContainer(
    song: Song,
    playbackState: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    visualizerBarsFlow: StateFlow<FloatArray>,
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
    modifier: Modifier = Modifier
) {
    val bars = if (showVisualizer && playbackState.isPlaying) {
        val collected by visualizerBarsFlow.collectAsStateWithLifecycle()
        collected
    } else {
        EMPTY_FLOAT_ARRAY
    }
    SkeuomorphicPlayerView(
        song = song,
        playbackState = playbackState,
        positionMsFlow = positionMsFlow,
        visualizerBars = bars,
        showVisualizer = showVisualizer,
        visualizerStyle = visualizerStyle,
        cavaConfig = cavaConfig,
        albumAccentColor = albumAccentColor,
        isDarkTheme = isDarkTheme,
        isAmoledTheme = isAmoledTheme,
        canTechInfo = canTechInfo,
        onSeekTo = onSeekTo,
        onTogglePlayPause = onTogglePlayPause,
        onNext = onNext,
        onPrevious = onPrevious,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeat = onCycleRepeat,
        onToggleFavorite = onToggleFavorite,
        onOpenLyrics = onOpenLyrics,
        onOpenDiagnostics = onOpenDiagnostics,
        modifier = modifier
    )
}

@Composable
internal fun NowPlayingLiveVisualizerSection(
    useCavaInPlayer: Boolean,
    cavaConfig: CavaVisualizerConfig,
    albumAccentColor: Color?,
    style: ExperimentalVisualizerStyle,
    isPlaying: Boolean,
    barsFlow: StateFlow<FloatArray>,
    waveformSamplesFlow: StateFlow<FloatArray>,
    lufsFlow: StateFlow<LufsTelemetry>
) {
    if (useCavaInPlayer) {
        LiveCavaVisualizer(
            barsFlow = barsFlow,
            config = cavaConfig,
            isPlaying = isPlaying,
            albumAccentColor = albumAccentColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("player_cava_visualizer")
        )
    } else {
        LiveAudioVisualizer(
            barsFlow = barsFlow,
            waveformSamplesFlow = waveformSamplesFlow,
            lufsFlow = lufsFlow,
            style = style,
            isPlaying = isPlaying,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        )
    }
}

@Composable
private fun LiveAudioVisualizer(
    barsFlow: StateFlow<FloatArray>,
    waveformSamplesFlow: StateFlow<FloatArray>,
    lufsFlow: StateFlow<LufsTelemetry>,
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
            val bars = if (isPlaying) {
                val collected by barsFlow.collectAsStateWithLifecycle()
                collected
            } else EMPTY_FLOAT_ARRAY
            val barPath = remember { AndroidPath() }
            val barPaint = remember { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { setStyle(AndroidPaint.Style.FILL) } }
            Box(
                modifier = modifier.drawWithCache {
                    val h = size.height.coerceAtLeast(1f)
                    val w = size.width.coerceAtLeast(1f)
                    barPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        primary.toArgb(), secondary.toArgb(),
                        Shader.TileMode.CLAMP
                    )
                    val gap = 4.dp.toPx()
                    onDrawBehind {
                        val count = if (bars.isNotEmpty()) bars.size else 24
                        val barWidth = ((w - gap * (count - 1)) / count).coerceAtLeast(2f)
                        val corner = barWidth / 2f
                        barPath.rewind()
                        for (i in 0 until count) {
                            val level = if (isPlaying && i < bars.size) bars[i].coerceIn(0.06f, 1f) else 0.06f
                            val barH = h * level
                            val x = i * (barWidth + gap)
                            barPath.addRoundRect(x, h - barH, x + barWidth, h, corner, corner, AndroidPath.Direction.CW)
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawPath(barPath, barPaint)
                        }
                    }
                }
            )
        }

        ExperimentalVisualizerStyle.OSCILLOSCOPE -> {
            val waveformSamples = if (isPlaying) {
                val collected by waveformSamplesFlow.collectAsStateWithLifecycle()
                collected
            } else EMPTY_FLOAT_ARRAY
            val oscBrush = remember(secondary, primary, tertiary) {
                Brush.horizontalGradient(listOf(secondary, primary, tertiary))
            }
            val oscPath = remember { Path() }
            Canvas(modifier = modifier) {
                val count = waveformSamples.size.coerceAtLeast(2)
                val midY = size.height / 2f
                drawLine(
                    color = trackBg,
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.dp.toPx()
                )
                oscPath.rewind()
                for (i in 0 until count) {
                    val x = (i.toFloat() / (count - 1)) * size.width
                    val s = if (isPlaying) waveformSamples[i].coerceIn(-1f, 1f) else 0f
                    val y = midY - s * (size.height * 0.46f)
                    if (i == 0) oscPath.moveTo(x, y) else oscPath.lineTo(x, y)
                }
                drawPath(
                    path = oscPath,
                    brush = oscBrush,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        ExperimentalVisualizerStyle.RADIAL -> {
            val bars = if (isPlaying) {
                val collected by barsFlow.collectAsStateWithLifecycle()
                collected
            } else EMPTY_FLOAT_ARRAY
            Canvas(modifier = modifier) {
                val count = if (bars.isNotEmpty()) bars.size else 24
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
                    val level = if (isPlaying && i < bars.size) bars[i].coerceIn(0.08f, 1f) else 0.08f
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
            val bars = if (isPlaying) {
                val collected by barsFlow.collectAsStateWithLifecycle()
                collected
            } else EMPTY_FLOAT_ARRAY
            val mirrorPath = remember { AndroidPath() }
            val mirrorPaint = remember { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { setStyle(AndroidPaint.Style.FILL) } }
            Box(
                modifier = modifier.drawWithCache {
                    val h = size.height.coerceAtLeast(1f)
                    val w = size.width.coerceAtLeast(1f)
                    val midY = h / 2f
                    mirrorPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        intArrayOf(tertiary.toArgb(), primary.toArgb(), secondary.toArgb()),
                        null,
                        Shader.TileMode.CLAMP
                    )
                    val gap = 3.dp.toPx()
                    onDrawBehind {
                        val count = if (bars.isNotEmpty()) bars.size else 24
                        val barWidth = ((w - gap * (count - 1)) / count).coerceAtLeast(2f)
                        val corner = barWidth / 2f
                        mirrorPath.rewind()
                        for (i in 0 until count) {
                            val level = if (isPlaying && i < bars.size) bars[i].coerceIn(0.06f, 1f) else 0.06f
                            val halfH = (h * 0.48f) * level
                            val x = i * (barWidth + gap)
                            mirrorPath.addRoundRect(x, midY - halfH, x + barWidth, midY + halfH, corner, corner, AndroidPath.Direction.CW)
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawPath(mirrorPath, mirrorPaint)
                        }
                    }
                }
            )
        }

        ExperimentalVisualizerStyle.VU_LUFS -> {
            val lufsTelemetry by lufsFlow.collectAsStateWithLifecycle()
            val vuBrush = remember(secondary, primary, tertiary) {
                Brush.horizontalGradient(listOf(secondary, primary, tertiary))
            }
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
                        brush = vuBrush,
                        topLeft = Offset.Zero,
                        size = Size(size.width * lFrac, barH),
                        cornerRadius = CornerRadius(barH / 2f)
                    )
                    val y2 = barH + 6.dp.toPx()
                    drawRoundRect(trackBg, Offset(0f, y2), Size(size.width, barH), CornerRadius(barH / 2f))
                    drawRoundRect(
                        brush = vuBrush,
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
internal fun NowPlayingWaveformAndTimeSection(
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
private fun WaveformSeekBar(
    songSeed: Long,
    progress: Float,
    config: WaveformConfig,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val glowColor = remember(activeColor) { activeColor.copy(alpha = 0.28f) }
    val activeMirroredColor = remember(activeColor) { activeColor.copy(alpha = 0.65f) }
    val inactiveColor = MaterialTheme.colorScheme.surfaceVariant
    val inactiveMirroredColor = remember(inactiveColor) { inactiveColor.copy(alpha = 0.55f) }
    val inactiveMidColor = remember(inactiveColor) { inactiveColor.copy(alpha = 0.5f) }
    val barCount = config.barCount.coerceIn(24, 88)

    val amplitudes = remember(songSeed, barCount) {
        FloatArray(barCount) { idx ->
            val raw = abs(sin((idx + 1) * 0.43 + (songSeed % 97) * 0.17)).toFloat()
            val mod = abs(cos((idx + 3) * 0.19 + (songSeed % 31) * 0.11)).toFloat()
            (0.20f + raw * 0.55f + mod * 0.25f).coerceIn(0.18f, 1f)
        }
    }
    val activePath = remember { Path() }
    val fullPath = remember { Path() }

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
                    color = inactiveMidColor,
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
                        color = if (active) activeMirroredColor else inactiveMirroredColor,
                        topLeft = Offset(x, centerY + 1.5f),
                        size = Size(barWidth, halfH * 0.72f),
                        cornerRadius = CornerRadius(cornerR, cornerR)
                    )
                }
            }

            WaveformStyle.LINE -> {
                activePath.rewind()
                fullPath.rewind()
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

private val EMPTY_FLOAT_ARRAY = FloatArray(0)
