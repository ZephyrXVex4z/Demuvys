package com.example.ui.components

import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppIcon
import com.example.model.CavaColorMode
import com.example.model.CavaVisualizerConfig
import com.example.ui.icons.AppVectorIcon
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

private val EMPTY_CAVA_BARS = FloatArray(0)

/**
 * Contenedor aislado que recolecta el flujo de barras CAVA localmente solo cuando está reproduciendo.
 */
@Composable
fun LiveCavaVisualizer(
    barsFlow: StateFlow<FloatArray>,
    config: CavaVisualizerConfig,
    isPlaying: Boolean,
    albumAccentColor: Color? = null,
    backgroundMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bars = if (isPlaying) {
        val live by barsFlow.collectAsStateWithLifecycle()
        live
    } else {
        EMPTY_CAVA_BARS
    }
    CavaVisualizer(
        bars = bars,
        config = config,
        isPlaying = isPlaying,
        albumAccentColor = albumAccentColor,
        backgroundMode = backgroundMode,
        modifier = modifier
    )
}

/**
 * Visualizador estilo `cava` en tiempo real basado en bandas logarítmicas FFT.
 * Usa `drawWithCache` con un único `Path` y `Paint` reutilizados (cero asignaciones por frame).
 */
@Composable
fun CavaVisualizer(
    bars: FloatArray,
    config: CavaVisualizerConfig,
    isPlaying: Boolean,
    albumAccentColor: Color? = null,
    backgroundMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val count = config.barCount.coerceIn(8, 64)
    val smoothing = config.smoothing.coerceIn(0f, 0.95f)
    val sensitivity = config.sensitivity.coerceIn(0.3f, 3.0f)

    val smoothedBars = remember(count) { FloatArray(count) { 0.04f } }
    val topPath = remember { AndroidPath() }
    val mirrorPath = remember { AndroidPath() }
    val topPaint = remember { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { style = AndroidPaint.Style.FILL } }
    val mirrorPaint = remember { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { style = AndroidPaint.Style.FILL } }

    val solidColor = remember(config.solidColorHex, primary) {
        parseHexSafe(config.solidColorHex, primary)
    }
    val gradStart = remember(config.gradientStartHex, primary) {
        parseHexSafe(config.gradientStartHex, primary)
    }
    val gradEnd = remember(config.gradientEndHex, tertiary) {
        parseHexSafe(config.gradientEndHex, tertiary)
    }

    val topColor: Color
    val bottomColor: Color
    when (config.colorMode) {
        CavaColorMode.SOLID -> {
            topColor = solidColor
            bottomColor = solidColor
        }
        CavaColorMode.GRADIENT -> {
            topColor = gradEnd
            bottomColor = gradStart
        }
        CavaColorMode.ALBUM -> {
            val accent = albumAccentColor ?: primary
            topColor = lerp(accent, Color.White, 0.22f)
            bottomColor = accent
        }
        CavaColorMode.CUSTOM -> {
            topColor = tertiary
            bottomColor = primary
        }
    }

    val alphaScale = if (backgroundMode) 0.28f else 1f
    val renderedTop = topColor.copy(alpha = topColor.alpha * alphaScale)
    val renderedBottom = bottomColor.copy(alpha = bottomColor.alpha * alphaScale)
    val mirrorReflectionTop = renderedBottom.copy(alpha = renderedBottom.alpha * 0.72f)
    val mirrorReflectionBottom = renderedTop.copy(alpha = renderedTop.alpha * 0.48f)
    val dividerColor = renderedBottom.copy(alpha = renderedBottom.alpha * 0.24f)

    Box(
        modifier = modifier.drawWithCache {
            val h = size.height.coerceAtLeast(1f)
            val w = size.width.coerceAtLeast(1f)
            val midY = h * 0.5f

            if (config.mirrorMode) {
                topPaint.shader = LinearGradient(
                    0f, 0f, 0f, midY.coerceAtLeast(1f),
                    renderedTop.toArgb(), renderedBottom.toArgb(),
                    Shader.TileMode.CLAMP
                )
                mirrorPaint.shader = LinearGradient(
                    0f, midY, 0f, h.coerceAtLeast(midY + 1f),
                    mirrorReflectionTop.toArgb(), mirrorReflectionBottom.toArgb(),
                    Shader.TileMode.CLAMP
                )
            } else {
                topPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    renderedTop.toArgb(), renderedBottom.toArgb(),
                    Shader.TileMode.CLAMP
                )
                mirrorPaint.shader = null
            }

            val desiredBarPx = config.barThicknessDp.coerceIn(2f, 18f).dp.toPx()
            val desiredGapPx = config.barSpacingDp.coerceIn(0f, 12f).dp.toPx()
            val cornerPx = config.cornerRadiusDp.coerceIn(0f, 16f).dp.toPx()
            val dividerStrokePx = 1.dp.toPx()

            val minPitch = desiredBarPx + desiredGapPx
            val totalDesiredWidth = count * desiredBarPx + (count - 1).coerceAtLeast(0) * desiredGapPx
            val scale = if (totalDesiredWidth > w && totalDesiredWidth > 0f) w / totalDesiredWidth else 1f
            val barW = (desiredBarPx * scale).coerceAtLeast(1.5f)
            val gapW = if (minPitch > 0f) desiredGapPx * scale else 0f
            val totalRenderedWidth = count * barW + (count - 1).coerceAtLeast(0) * gapW
            val startX = ((w - totalRenderedWidth) / 2f).coerceAtLeast(0f)
            val clampedCorner = cornerPx.coerceAtMost(barW / 2f)

            onDrawBehind {
                val srcLen = bars.size
                for (i in 0 until count) {
                    val rawSample = if (isPlaying && srcLen > 0) {
                        val mappedIdx = ((i.toFloat() / count.toFloat()) * srcLen).toInt().coerceIn(0, srcLen - 1)
                        val mappedNext = (mappedIdx + 1).coerceIn(0, srcLen - 1)
                        ((bars[mappedIdx] + bars[mappedNext]) * 0.5f * sensitivity).coerceIn(0.03f, 1.0f)
                    } else {
                        0.03f
                    }
                    val prev = smoothedBars[i]
                    val factor = if (rawSample >= prev) {
                        (smoothing * 0.42f).coerceIn(0f, 0.85f)
                    } else {
                        smoothing
                    }
                    smoothedBars[i] = (prev * factor + rawSample * (1f - factor)).coerceIn(0.03f, 1.0f)
                }

                if (config.mirrorMode) {
                    drawLine(
                        color = dividerColor,
                        start = Offset(startX, midY),
                        end = Offset(startX + totalRenderedWidth, midY),
                        strokeWidth = dividerStrokePx
                    )
                    topPath.rewind()
                    mirrorPath.rewind()
                    for (i in 0 until count) {
                        val halfH = (h * 0.47f * smoothedBars[i]).coerceAtLeast(2f)
                        val x = startX + i * (barW + gapW)
                        topPath.addRoundRect(
                            x, midY - halfH, x + barW, midY,
                            clampedCorner, clampedCorner,
                            AndroidPath.Direction.CW
                        )
                        mirrorPath.addRoundRect(
                            x, midY, x + barW, midY + halfH,
                            clampedCorner, clampedCorner,
                            AndroidPath.Direction.CW
                        )
                    }
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawPath(topPath, topPaint)
                        canvas.nativeCanvas.drawPath(mirrorPath, mirrorPaint)
                    }
                } else {
                    topPath.rewind()
                    for (i in 0 until count) {
                        val barH = (h * smoothedBars[i]).coerceAtLeast(2.5f)
                        val x = startX + i * (barW + gapW)
                        topPath.addRoundRect(
                            x, h - barH, x + barW, h,
                            clampedCorner, clampedCorner,
                            AndroidPath.Direction.CW
                        )
                    }
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawPath(topPath, topPaint)
                    }
                }
            }
        }
    )
}

/**
 * Panel completo de personalización para el visualizador CAVA, con vista previa en vivo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CavaCustomizationSection(
    config: CavaVisualizerConfig,
    liveBars: FloatArray,
    isPlaying: Boolean,
    albumAccentColor: Color?,
    onUpdate: (CavaVisualizerConfig) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    var solidHexInput by remember(config.solidColorHex) { mutableStateOf(config.solidColorHex) }
    var gradStartInput by remember(config.gradientStartHex) { mutableStateOf(config.gradientStartHex) }
    var gradEndInput by remember(config.gradientEndHex) { mutableStateOf(config.gradientEndHex) }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            AppVectorIcon(AppIcon.GRAPHIC_EQ, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Visualizador estilo CAVA",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onReset,
                modifier = Modifier.testTag("cava_reset_button")
            ) {
                AppVectorIcon(AppIcon.RESTART, contentDescription = "Restablecer CAVA", size = 16.dp)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Restablecer")
            }
        }

        // Vista previa en vivo
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = MaterialTheme.shapes.medium,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            val demoBars = remember {
                FloatArray(64) { idx ->
                    val peak = kotlin.math.abs(kotlin.math.sin((idx + 2) * 0.27f)).toFloat()
                    (0.18f + peak * 0.72f).coerceIn(0.1f, 0.95f)
                }
            }
            CavaVisualizer(
                bars = if (isPlaying) liveBars else demoBars,
                config = config,
                isPlaying = isPlaying,
                albumAccentColor = albumAccentColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("cava_preview_canvas")
            )
        }

        CavaSwitchRow(
            title = "Activar CAVA en el reproductor",
            subtitle = "Muestra las barras CAVA dentro de Reproduciendo ahora",
            checked = config.enabledInPlayer,
            onCheckedChange = { onUpdate(config.copy(enabledInPlayer = it)) },
            testTag = "cava_enable_player_switch"
        )

        CavaSwitchRow(
            title = "Usar CAVA como fondo del reproductor",
            subtitle = "Proyecta las barras animadas suavemente detrás de la carátula",
            checked = config.useAsPlayerBackground,
            onCheckedChange = { onUpdate(config.copy(useAsPlayerBackground = it)) },
            testTag = "cava_background_switch"
        )

        CavaSwitchRow(
            title = "Modo espejo vertical",
            subtitle = "Refleja las barras simétricamente desde el eje central",
            checked = config.mirrorMode,
            onCheckedChange = { onUpdate(config.copy(mirrorMode = it)) },
            testTag = "cava_mirror_switch"
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

        CavaSliderRow(
            label = "Cantidad de barras",
            valueLabel = "${config.barCount}",
            value = config.barCount.toFloat(),
            range = 8f..64f,
            onValueChange = { onUpdate(config.copy(barCount = it.roundToInt().coerceIn(8, 64))) }
        )
        CavaSliderRow(
            label = "Grosor de barras",
            valueLabel = "${config.barThicknessDp.roundToInt()} dp",
            value = config.barThicknessDp,
            range = 2f..18f,
            onValueChange = { onUpdate(config.copy(barThicknessDp = it.coerceIn(2f, 18f))) }
        )
        CavaSliderRow(
            label = "Separación entre barras",
            valueLabel = "${config.barSpacingDp.roundToInt()} dp",
            value = config.barSpacingDp,
            range = 0f..12f,
            onValueChange = { onUpdate(config.copy(barSpacingDp = it.coerceIn(0f, 12f))) }
        )
        CavaSliderRow(
            label = "Redondeo de esquinas",
            valueLabel = "${config.cornerRadiusDp.roundToInt()} dp",
            value = config.cornerRadiusDp,
            range = 0f..16f,
            onValueChange = { onUpdate(config.copy(cornerRadiusDp = it.coerceIn(0f, 16f))) }
        )
        CavaSliderRow(
            label = "Sensibilidad",
            valueLabel = String.format("%.2fx", config.sensitivity),
            value = config.sensitivity,
            range = 0.3f..3.0f,
            onValueChange = { onUpdate(config.copy(sensitivity = it.coerceIn(0.3f, 3.0f))) }
        )
        CavaSliderRow(
            label = "Suavizado",
            valueLabel = "${(config.smoothing * 100f).roundToInt()}%",
            value = config.smoothing,
            range = 0f..0.95f,
            onValueChange = { onUpdate(config.copy(smoothing = it.coerceIn(0f, 0.95f))) }
        )

        Text("Modo de color", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CavaColorMode.entries.forEach { mode ->
                FilterChip(
                    selected = config.colorMode == mode,
                    onClick = { onUpdate(config.copy(colorMode = mode)) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("cava_color_${mode.key}")
                )
            }
        }

        if (config.colorMode == CavaColorMode.SOLID) {
            val swatches = listOf("#00E5FF", "#00E676", "#FF4081", "#FFAB40", "#7C4DFF", "#FFFFFF")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                swatches.forEach { hex ->
                    val swatchColor = parseHexSafe(hex, Color.Cyan)
                    val selected = config.solidColorHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Gray.copy(alpha = 0.4f),
                                shape = CircleShape
                            )
                            .clickable {
                                solidHexInput = hex
                                onUpdate(config.copy(solidColorHex = hex))
                            }
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = solidHexInput,
                    onValueChange = { solidHexInput = it },
                    label = { Text("Color sólido (#RRGGBB)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    normalizeHex(solidHexInput)?.let { onUpdate(config.copy(solidColorHex = it)) }
                }) { Text("Aplicar") }
            }
        }

        if (config.colorMode == CavaColorMode.GRADIENT) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = gradStartInput,
                    onValueChange = { gradStartInput = it },
                    label = { Text("Inicio (#RRGGBB)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = gradEndInput,
                    onValueChange = { gradEndInput = it },
                    label = { Text("Fin (#RRGGBB)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    val s = normalizeHex(gradStartInput) ?: config.gradientStartHex
                    val e = normalizeHex(gradEndInput) ?: config.gradientEndHex
                    onUpdate(config.copy(gradientStartHex = s, gradientEndHex = e))
                }) { Text("OK") }
            }
        }
    }
}

@Composable
private fun CavaSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun CavaSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

private fun normalizeHex(raw: String): String? {
    val clean = raw.trim()
    if (!Regex("^#?[0-9a-fA-F]{6}$").matches(clean)) return null
    return (if (clean.startsWith("#")) clean else "#$clean").uppercase()
}

private fun parseHexSafe(hex: String, fallback: Color): Color =
    runCatching { Color(AndroidColor.parseColor(hex.trim())) }.getOrElse { fallback }
