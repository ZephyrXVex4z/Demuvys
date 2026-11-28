package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.dj.model.DeckUiState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perilla rotatoria táctil Material 3 con arco de valor, centro opcional bipolar y doble toque para reiniciar.
 */
@Composable
fun DjRotaryKnob(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = -1f..1f,
    defaultValue: Float = 0f,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    valueLabel: String? = null,
    bipolar: Boolean = true,
    hapticsEnabled: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val currentValue by rememberUpdatedState(value)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val norm = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var dragAccum by remember { mutableFloatStateOf(norm) }

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val dialColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.semantics {
            contentDescription = "$label: ${valueLabel ?: String.format("%.2f", value)}"
        }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .pointerInput(valueRange, defaultValue) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onValueChange(defaultValue)
                        }
                    )
                }
                .pointerInput(valueRange) {
                    detectDragGestures(
                        onDragStart = {
                            dragAccum = ((currentValue - valueRange.start) / span).coerceIn(0f, 1f)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val delta = (-dragAmount.y + dragAmount.x * 0.45f) / 170f
                            dragAccum = (dragAccum + delta).coerceIn(0f, 1f)
                            val mapped = valueRange.start + dragAccum * span
                            onValueChange(mapped)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = this.size.minDimension * 0.11f
                val inset = strokeW * 0.8f
                val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
                val arcTopLeft = Offset(inset, inset)

                // Arco base (270 grados, desde 135° hasta 405°)
                drawArc(
                    color = trackColor,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                // Arco de valor activo
                if (bipolar) {
                    val centerNorm = ((defaultValue - valueRange.start) / span).coerceIn(0f, 1f)
                    val startA = 135f + centerNorm * 270f
                    val sweepA = (norm - centerNorm) * 270f
                    drawArc(
                        color = accentColor,
                        startAngle = startA,
                        sweepAngle = sweepA,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                } else {
                    drawArc(
                        color = accentColor,
                        startAngle = 135f,
                        sweepAngle = norm * 270f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }

                // Cuerpo táctil del dial
                val dialRadius = (this.size.minDimension * 0.34f)
                drawCircle(
                    color = dialColor,
                    radius = dialRadius,
                    center = center
                )
                drawCircle(
                    color = borderColor,
                    radius = dialRadius,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                // Indicador radial
                val angleRad = Math.toRadians((135f + norm * 270f).toDouble())
                val pStart = Offset(
                    x = center.x + cos(angleRad).toFloat() * (dialRadius * 0.25f),
                    y = center.y + sin(angleRad).toFloat() * (dialRadius * 0.25f)
                )
                val pEnd = Offset(
                    x = center.x + cos(angleRad).toFloat() * (dialRadius * 0.85f),
                    y = center.y + sin(angleRad).toFloat() * (dialRadius * 0.85f)
                )
                drawLine(
                    color = accentColor,
                    start = pStart,
                    end = pEnd,
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (valueLabel != null) {
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}

/**
 * Fader vertical táctil para volumen de canal o control de Tempo.
 */
@Composable
fun DjVerticalFader(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    defaultValue: Float = 0.85f,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 128.dp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    showCenterDetent: Boolean = false,
    hapticsEnabled: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val currentVal by rememberUpdatedState(value)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val norm = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val bgTrack = MaterialTheme.colorScheme.surfaceContainerHighest
    val thumbBg = MaterialTheme.colorScheme.surface
    val thumbBorder = accentColor

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(50.dp)
                .height(height)
                .pointerInput(valueRange, defaultValue) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onValueChange(defaultValue)
                        }
                    )
                }
                .pointerInput(valueRange) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val padPx = 14.dp.toPx()
                        val usable = (size.height - padPx * 2f).coerceAtLeast(1f)
                        val rel = 1f - ((change.position.y - padPx) / usable).coerceIn(0f, 1f)
                        val next = valueRange.start + rel * span
                        if (abs(next - currentVal) > 1e-4f) {
                            onValueChange(next)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackW = 8.dp.toPx()
                val pad = 14.dp.toPx()
                val usableH = (this.size.height - pad * 2f).coerceAtLeast(1f)
                val cx = this.size.width / 2f

                // Carril
                drawRoundRect(
                    color = bgTrack,
                    topLeft = Offset(cx - trackW / 2f, pad),
                    size = Size(trackW, usableH),
                    cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
                )

                // Marca central para Tempo
                if (showCenterDetent) {
                    val midY = pad + usableH * 0.5f
                    drawLine(
                        color = thumbBorder.copy(alpha = 0.5f),
                        start = Offset(cx - 14.dp.toPx(), midY),
                        end = Offset(cx + 14.dp.toPx(), midY),
                        strokeWidth = 1.5.dp.toPx()
                    )
                }

                // Relleno activo
                val thumbY = pad + (1f - norm) * usableH
                if (showCenterDetent) {
                    val midY = pad + usableH * 0.5f
                    val topY = minOf(midY, thumbY)
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(cx - trackW / 2f, topY),
                        size = Size(trackW, abs(thumbY - midY)),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
                    )
                } else {
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(cx - trackW / 2f, thumbY),
                        size = Size(trackW, (pad + usableH - thumbY).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
                    )
                }

                // Capuchón del fader
                val capW = 34.dp.toPx()
                val capH = 18.dp.toPx()
                drawRoundRect(
                    color = thumbBg,
                    topLeft = Offset(cx - capW / 2f, thumbY - capH / 2f),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
                drawRoundRect(
                    color = thumbBorder,
                    topLeft = Offset(cx - capW / 2f, thumbY - capH / 2f),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawLine(
                    color = accentColor,
                    start = Offset(cx - capW * 0.35f, thumbY),
                    end = Offset(cx + capW * 0.35f, thumbY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

/**
 * Crossfader horizontal A <-> B con doble toque al centro.
 */
@Composable
fun DjCrossfaderBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    colorA: Color = MaterialTheme.colorScheme.primary,
    colorB: Color = MaterialTheme.colorScheme.tertiary,
    hapticsEnabled: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val bgTrack = MaterialTheme.colorScheme.surfaceContainerHighest
    val thumbFill = MaterialTheme.colorScheme.surface
    val centerMark = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onValueChange(0.5f)
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val padPx = 22.dp.toPx()
                    val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val norm = ((change.position.x - padPx) / usable).coerceIn(0f, 1f)
                    onValueChange(norm)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 22.dp.toPx()
            val usableW = (this.size.width - pad * 2f).coerceAtLeast(1f)
            val cy = this.size.height / 2f
            val trackH = 10.dp.toPx()

            drawRoundRect(
                color = bgTrack,
                topLeft = Offset(pad, cy - trackH / 2f),
                size = Size(usableW, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )

            // Marcas A / Centro / B
            val centerX = pad + usableW * 0.5f
            drawLine(
                color = centerMark,
                start = Offset(centerX, cy - 16.dp.toPx()),
                end = Offset(centerX, cy + 16.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )

            val thumbX = pad + value.coerceIn(0f, 1f) * usableW
            // Relleno desde el centro hacia el lado activo
            val leftFill = minOf(centerX, thumbX)
            val fillCol = if (value < 0.5f) colorA else colorB
            drawRoundRect(
                color = fillCol.copy(alpha = 0.55f),
                topLeft = Offset(leftFill, cy - trackH / 2f),
                size = Size(abs(thumbX - centerX), trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )

            val capW = 24.dp.toPx()
            val capH = 36.dp.toPx()
            drawRoundRect(
                color = thumbFill,
                topLeft = Offset(thumbX - capW / 2f, cy - capH / 2f),
                size = Size(capW, capH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawRoundRect(
                color = fillCol,
                topLeft = Offset(thumbX - capW / 2f, cy - capH / 2f),
                size = Size(capW, capH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                style = Stroke(width = 2.dp.toPx())
            )
            drawLine(
                color = fillCol,
                start = Offset(thumbX, cy - capH * 0.34f),
                end = Offset(thumbX, cy + capH * 0.34f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Forma de onda interactiva con rejilla de beats, compases, bucle activo, hot cues, zoom y barra de visión general.
 */
@Composable
fun DjBeatGridWaveform(
    deck: DeckUiState,
    zoom: Float,
    lowLoadMode: Boolean,
    accentColor: Color,
    onSeekMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val bgContainer = MaterialTheme.colorScheme.surfaceContainerLowest
    val overviewBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val gridBeatCol = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val gridBarCol = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val needleCol = MaterialTheme.colorScheme.error
    val loopShadeCol = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.24f)

    val durMs = deck.durationMs.coerceAtLeast(1L)
    val progressFrac = (deck.positionMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier.fillMaxWidth()) {
        // Onda principal con zoom centrado en la posición actual
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bgContainer)
                .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                .pointerInput(deck.song?.uri, durMs, zoom) {
                    detectTapGestures { tap ->
                        if (deck.song == null) return@detectTapGestures
                        val windowSpanMs = (durMs / zoom.coerceIn(1f, 8f)).toLong().coerceAtLeast(2_000L)
                        val startMs = (deck.positionMs - windowSpanMs / 2L).coerceIn(0L, (durMs - windowSpanMs).coerceAtLeast(0L))
                        val frac = (tap.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        onSeekMs((startMs + (frac * windowSpanMs).toLong()).coerceIn(0L, durMs))
                    }
                }
                .pointerInput(deck.song?.uri, durMs, zoom) {
                    detectDragGestures { change, dragAmount ->
                        if (deck.song == null) return@detectDragGestures
                        change.consume()
                        val windowSpanMs = (durMs / zoom.coerceIn(1f, 8f)).toLong().coerceAtLeast(2_000L)
                        val deltaMs = (-(dragAmount.x / size.width.toFloat().coerceAtLeast(1f)) * windowSpanMs).toLong()
                        onSeekMs((deck.positionMs + deltaMs).coerceIn(0L, durMs))
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cy = h / 2f
                val peaks = deck.waveformPeaks
                if (deck.song == null || peaks.isEmpty()) {
                    drawLine(
                        color = gridBeatCol,
                        start = Offset(0f, cy),
                        end = Offset(w, cy),
                        strokeWidth = 1.5.dp.toPx()
                    )
                    return@Canvas
                }

                val windowSpanMs = (durMs / zoom.coerceIn(1f, 8f)).toDouble().coerceAtLeast(2_000.0)
                val winStartMs = (deck.positionMs - windowSpanMs / 2.0)
                    .coerceIn(0.0, (durMs - windowSpanMs).coerceAtLeast(0.0))
                val winEndMs = (winStartMs + windowSpanMs).coerceAtMost(durMs.toDouble())

                // Sombra de bucle activo
                if (deck.loop.enabled && deck.loop.endMs > deck.loop.startMs) {
                    val ls = ((deck.loop.startMs - winStartMs) / windowSpanMs).toFloat().coerceIn(0f, 1f) * w
                    val le = ((deck.loop.endMs - winStartMs) / windowSpanMs).toFloat().coerceIn(0f, 1f) * w
                    if (le > ls) {
                        drawRect(
                            color = loopShadeCol,
                            topLeft = Offset(ls, 0f),
                            size = Size(le - ls, h)
                        )
                    }
                }

                // Barras de onda en la ventana visible
                val barCount = if (lowLoadMode) 48 else 88
                val stepW = w / barCount
                for (b in 0 until barCount) {
                    val sampleMs = winStartMs + ((b + 0.5f) / barCount) * windowSpanMs
                    val peakIdx = (((sampleMs / durMs) * peaks.size).toInt()).coerceIn(0, peaks.lastIndex)
                    val amp = peaks[peakIdx].coerceIn(0.05f, 1f)
                    val barH = amp * h * 0.86f
                    val isPlayed = sampleMs <= deck.positionMs
                    val barCol = if (isPlayed) accentColor.copy(alpha = 0.9f) else accentColor.copy(alpha = 0.42f)
                    val x = b * stepW + stepW * 0.15f
                    drawRoundRect(
                        color = barCol,
                        topLeft = Offset(x, cy - barH / 2f),
                        size = Size((stepW * 0.72f).coerceAtLeast(1.5f), barH),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }

                // Rejilla de beats / compases
                deck.beatGridMs.forEachIndexed { idx, beatMs ->
                    if (beatMs >= winStartMs && beatMs <= winEndMs) {
                        val x = (((beatMs - winStartMs) / windowSpanMs) * w).toFloat()
                        val isBarDownbeat = idx % 4 == 0
                        drawLine(
                            color = if (isBarDownbeat) gridBarCol else gridBeatCol,
                            start = Offset(x, 0f),
                            end = Offset(x, h),
                            strokeWidth = if (isBarDownbeat) 2.dp.toPx() else 1.dp.toPx()
                        )
                    }
                }

                // Marcadores Hot Cue
                deck.hotCues.forEach { cue ->
                    if (cue.positionMs >= winStartMs && cue.positionMs <= winEndMs) {
                        val x = (((cue.positionMs - winStartMs) / windowSpanMs) * w).toFloat()
                        val col = runCatching { Color(android.graphics.Color.parseColor(cue.colorHex)) }
                            .getOrDefault(accentColor)
                        drawLine(
                            color = col,
                            start = Offset(x, 0f),
                            end = Offset(x, h),
                            strokeWidth = 2.5.dp.toPx()
                        )
                        drawCircle(color = col, radius = 4.dp.toPx(), center = Offset(x, 7.dp.toPx()))
                    }
                }

                // Aguja de reproducción actual
                val headX = (((deck.positionMs - winStartMs) / windowSpanMs) * w).toFloat().coerceIn(0f, w)
                drawLine(
                    color = needleCol,
                    start = Offset(headX, 0f),
                    end = Offset(headX, h),
                    strokeWidth = 2.5.dp.toPx()
                )
            }
        }

        // Visión general completa con salto rápido táctil
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(overviewBg)
                .pointerInput(deck.song?.uri, durMs) {
                    detectTapGestures { tap ->
                        if (deck.song == null) return@detectTapGestures
                        val frac = (tap.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        onSeekMs((frac * durMs).toLong())
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val peaks = deck.waveformPeaks
                if (peaks.isNotEmpty()) {
                    val step = w / peaks.size.coerceAtLeast(1)
                    val stride = if (lowLoadMode) 4 else 2
                    var i = 0
                    while (i < peaks.size) {
                        val p = peaks[i].coerceIn(0.05f, 1f)
                        val bh = p * h * 0.85f
                        val x = i * step
                        val played = (i.toFloat() / peaks.size) <= progressFrac
                        drawLine(
                            color = if (played) accentColor else accentColor.copy(alpha = 0.32f),
                            start = Offset(x, (h - bh) / 2f),
                            end = Offset(x, (h + bh) / 2f),
                            strokeWidth = maxOf(1.2f, step * stride * 0.7f)
                        )
                        i += stride
                    }
                }
                if (deck.loop.enabled && deck.loop.endMs > deck.loop.startMs) {
                    val ls = (deck.loop.startMs.toFloat() / durMs) * w
                    val le = (deck.loop.endMs.toFloat() / durMs) * w
                    drawRect(color = loopShadeCol, topLeft = Offset(ls, 0f), size = Size((le - ls).coerceAtLeast(2f), h))
                }
                val headX = progressFrac * w
                drawLine(
                    color = needleCol,
                    start = Offset(headX, 0f),
                    end = Offset(headX, h),
                    strokeWidth = 2.dp.toPx()
                )
            }
        }
    }
}

/**
 * Plato giradiscos virtual opcional con marca de posición y gesto pitch-bend al deslizar.
 */
@Composable
fun DjTurntablePlatter(
    deck: DeckUiState,
    accentColor: Color,
    onNudgeMs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp
) {
    val platterBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val grooveColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val labelBg = accentColor.copy(alpha = 0.22f)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .pointerInput(deck.song?.uri) {
                detectDragGestures { change, dragAmount ->
                    if (deck.song == null) return@detectDragGestures
                    change.consume()
                    val deltaMs = (dragAmount.x * 2.5f).roundToInt().toLong()
                    if (deltaMs != 0L) onNudgeMs(deltaMs)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            drawCircle(color = platterBg, radius = r, center = center)
            drawCircle(color = grooveColor, radius = r * 0.86f, center = center, style = Stroke(width = 1.dp.toPx()))
            drawCircle(color = grooveColor, radius = r * 0.70f, center = center, style = Stroke(width = 1.dp.toPx()))
            drawCircle(color = grooveColor, radius = r * 0.54f, center = center, style = Stroke(width = 1.dp.toPx()))
            drawCircle(color = labelBg, radius = r * 0.34f, center = center)

            rotate(degrees = deck.turntableAngleDeg, pivot = center) {
                drawLine(
                    color = accentColor,
                    start = center,
                    end = Offset(center.x, center.y - r * 0.88f),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = accentColor,
                    radius = 4.dp.toPx(),
                    center = Offset(center.x, center.y - r * 0.72f)
                )
            }
            drawCircle(color = accentColor, radius = r * 0.1f, center = center)
        }
    }
}

/**
 * Medidor VU estéreo L/R con zona verde, ámbar y roja de saturación.
 */
@Composable
fun DjVuMeterBar(
    levelL: Float,
    levelR: Float,
    modifier: Modifier = Modifier,
    limiterActive: Boolean = false
) {
    val bgTrack = MaterialTheme.colorScheme.surfaceContainerHighest
    val safeCol = MaterialTheme.colorScheme.primary
    val warnCol = MaterialTheme.colorScheme.tertiary
    val clipCol = MaterialTheme.colorScheme.error

    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.height(18.dp)
    ) {
        listOf(levelL, levelR).forEach { lvl ->
            val clamped = lvl.coerceIn(0f, 1f)
            val barCol = when {
                limiterActive || clamped > 0.90f -> clipCol
                clamped > 0.72f -> warnCol
                else -> safeCol
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(bgTrack)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .background(barCol)
                )
            }
        }
    }
}

@Composable
fun DjBadgePill(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
