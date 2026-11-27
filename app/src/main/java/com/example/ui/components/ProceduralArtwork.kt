package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AppIcon
import com.example.model.AppIconStyle
import com.example.ui.icons.AppVectorIcon
import com.example.ui.icons.LocalIconSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal fun fnv1aHash(seed: String): Int {
    var hash = 0x811c9dc5.toInt()
    val prime = 0x01000193
    for (ch in seed) {
        hash = hash xor ch.code
        hash *= prime
    }
    return hash
}

/**
 * Carátula procedural 100% vectorial basada en un seed determinista (álbum, artista, playlist, carpeta).
 * Se adapta automáticamente al tema (Claro/Oscuro/AMOLED), al color de acento actual y al estilo de iconos.
 */
@Composable
fun ProceduralCover(
    seed: String,
    categoryIcon: AppIcon = AppIcon.MUSIC_NOTE,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    showInitial: Boolean = true
) {
    val iconStyle = LocalIconSettings.current.style
    val scheme = MaterialTheme.colorScheme
    val normalizedSeed = seed.trim().ifBlank { categoryIcon.key }
    val hash = remember(normalizedSeed) { fnv1aHash(normalizedSeed) }

    val patternType = remember(hash) { abs(hash) % 4 }
    val colorMix = remember(hash) { (abs(hash ushr 8) % 100) / 100f }
    val angleShift = remember(hash) { ((abs(hash ushr 16) % 60) - 30) }

    val baseStart = remember(scheme.primary, scheme.secondary, scheme.primaryContainer, iconStyle, hash) {
        when (iconStyle) {
            AppIconStyle.MINIMAL -> lerp(scheme.surfaceVariant, scheme.primaryContainer, 0.42f)
            AppIconStyle.BOLD -> lerp(scheme.primary, scheme.secondary, colorMix * 0.45f)
            else -> when (abs(hash) % 3) {
                0 -> lerp(scheme.primaryContainer, scheme.primary, 0.35f + colorMix * 0.25f)
                1 -> lerp(scheme.secondaryContainer, scheme.secondary, 0.38f + colorMix * 0.22f)
                else -> lerp(scheme.tertiaryContainer, scheme.primary, 0.32f + colorMix * 0.25f)
            }
        }
    }

    val baseEnd = remember(scheme.secondaryContainer, scheme.tertiaryContainer, scheme.surfaceContainerHigh, iconStyle, hash) {
        when (iconStyle) {
            AppIconStyle.MINIMAL -> lerp(scheme.surfaceContainerHigh, scheme.secondaryContainer, 0.35f)
            AppIconStyle.BOLD -> lerp(scheme.tertiary, scheme.primaryContainer, 0.45f + colorMix * 0.25f)
            else -> when (abs(hash ushr 4) % 3) {
                0 -> lerp(scheme.tertiaryContainer, scheme.secondary, 0.32f)
                1 -> lerp(scheme.primaryContainer, scheme.tertiary, 0.35f)
                else -> lerp(scheme.secondaryContainer, scheme.surfaceVariant, 0.4f)
            }
        }
    }

    val strokeColor = if (iconStyle == AppIconStyle.BOLD) {
        scheme.onPrimary.copy(alpha = 0.22f)
    } else {
        scheme.onPrimaryContainer.copy(alpha = if (iconStyle == AppIconStyle.MINIMAL) 0.14f else 0.22f)
    }

    val accentGlowColor = scheme.primary.copy(alpha = if (iconStyle == AppIconStyle.MINIMAL) 0.16f else 0.28f)
    val effectiveCorner = if (iconStyle == AppIconStyle.SHARP) (cornerRadius * 0.35f) else cornerRadius
    val initialChar = remember(seed) {
        seed.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString().orEmpty()
    }

    val semanticsMod = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = semanticsMod
            .clip(RoundedCornerShape(effectiveCorner))
            .background(Brush.linearGradient(listOf(baseStart, baseEnd)))
    ) {
        val minSide = if (maxWidth < maxHeight) maxWidth else maxHeight
        val isCompact = minSide < 72.dp
        val isMedium = minSide in 72.dp..140.dp

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val m = min(w, h)
            val cx = w / 2f
            val cy = h / 2f

            if (iconStyle == AppIconStyle.SHARP) {
                // Geometría angular Sharp: bloques rectangulares y líneas paralelas definidas
                val step = (m / 5f).coerceAtLeast(8f)
                for (idx in 0..4) {
                    val offset = idx * step
                    drawLine(
                        color = strokeColor,
                        start = Offset(0f, h - offset),
                        end = Offset(w - offset, 0f),
                        strokeWidth = (m * 0.018f).coerceIn(1.2f, 4f),
                        cap = StrokeCap.Butt
                    )
                }
                drawRect(
                    color = accentGlowColor,
                    topLeft = Offset(w * 0.12f, h * 0.12f),
                    size = Size(w * 0.32f, h * 0.32f)
                )
            } else {
                when (patternType) {
                    0 -> {
                        // Surcos concéntricos de vinilo / onda acústica
                        val rings = if (isCompact) 3 else 5
                        for (i in 1..rings) {
                            val r = m * (0.18f + i * 0.11f)
                            drawCircle(
                                color = if (i % 2 == 0) accentGlowColor else strokeColor,
                                radius = r,
                                center = Offset(cx, cy),
                                style = Stroke(width = (m * 0.014f).coerceIn(1f, 3.5f))
                            )
                        }
                    }
                    1 -> {
                        // Franjas de espectro diagonal
                        val barCount = if (isCompact) 5 else 8
                        val barW = w / (barCount * 1.6f)
                        val gap = barW * 0.6f
                        val startX = (w - (barCount * barW + (barCount - 1) * gap)) / 2f
                        for (i in 0 until barCount) {
                            val wave = 0.25f + 0.58f * abs(sin((i * 0.85f + angleShift * 0.1f)))
                            val barH = h * wave
                            drawRoundRect(
                                color = if (i % 2 == 0) accentGlowColor else strokeColor,
                                topLeft = Offset(startX + i * (barW + gap), (h - barH) / 2f),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                    }
                    2 -> {
                        // Orbes de acento desplazados con arco suave
                        val orbOffset = (angleShift / 60f) * m * 0.18f
                        drawCircle(
                            color = accentGlowColor,
                            radius = m * 0.38f,
                            center = Offset(w * 0.24f + orbOffset, h * 0.28f)
                        )
                        drawCircle(
                            color = strokeColor,
                            radius = m * 0.30f,
                            center = Offset(w * 0.78f - orbOffset, h * 0.76f)
                        )
                    }
                    else -> {
                        // Malla geométrica de onda senoidal
                        val wavePath = Path()
                        val lines = if (isCompact) 2 else 4
                        for (l in 0 until lines) {
                            wavePath.reset()
                            val baseY = h * (0.28f + l * 0.16f)
                            val amp = m * 0.08f
                            val segments = 16
                            for (s in 0..segments) {
                                val t = s.toFloat() / segments
                                val x = w * t
                                val y = baseY + sin(t * PI.toFloat() * 2f + l * 0.9f + angleShift * 0.05f) * amp
                                if (s == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                            }
                            drawPath(
                                path = wavePath,
                                color = if (l % 2 == 0) accentGlowColor else strokeColor,
                                style = Stroke(width = (m * 0.02f).coerceIn(1.2f, 4f), cap = StrokeCap.Round)
                            )
                        }
                    }
                }
            }
        }

        val iconFg = if (iconStyle == AppIconStyle.BOLD) {
            scheme.onPrimary
        } else {
            scheme.onPrimaryContainer
        }

        if (isCompact) {
            AppVectorIcon(
                icon = categoryIcon,
                contentDescription = null,
                tint = iconFg.copy(alpha = 0.88f),
                size = (minSide * 0.46f).coerceIn(18.dp, 28.dp)
            )
        } else {
            val badgeSize = if (isMedium) 46.dp else 74.dp
            val iconSize = if (isMedium) 22.dp else 34.dp
            val badgeBg = scheme.surface.copy(alpha = if (iconStyle == AppIconStyle.MINIMAL) 0.46f else 0.34f)
            val badgeShape = if (iconStyle == AppIconStyle.SHARP) RoundedCornerShape(10.dp) else CircleShape

            Surface(
                color = badgeBg,
                shape = badgeShape,
                modifier = Modifier.size(badgeSize)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (showInitial && initialChar.isNotEmpty() && !isMedium) {
                        Text(
                            text = initialChar,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = iconFg,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    AppVectorIcon(
                        icon = categoryIcon,
                        contentDescription = null,
                        tint = iconFg,
                        size = iconSize
                    )
                }
            }
        }
    }
}

/**
 * Ilustración vectorial nativa para el estado de biblioteca vacía (sin imágenes raster).
 */
@Composable
fun ProceduralEmptyLibraryArtwork(
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val iconStyle = LocalIconSettings.current.style
    val corner = if (iconStyle == AppIconStyle.SHARP) 10.dp else 22.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    listOf(
                        scheme.primaryContainer.copy(alpha = 0.65f),
                        scheme.surfaceContainerHigh,
                        scheme.secondaryContainer.copy(alpha = 0.55f)
                    )
                )
            )
            .semantics { contentDescription = "Biblioteca musical vacía" }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val m = min(w, h)

            // Anillos concéntricos exteriores
            listOf(0.42f, 0.33f, 0.24f).forEachIndexed { idx, factor ->
                drawCircle(
                    color = if (idx == 1) scheme.primary.copy(alpha = 0.24f) else scheme.outline.copy(alpha = 0.22f),
                    radius = m * factor,
                    center = Offset(cx, cy),
                    style = Stroke(width = (m * 0.012f).coerceIn(1.5f, 3.5f))
                )
            }

            // Barras de espectro acústico simétricas en laterales
            val sideBars = 6
            val barW = (w * 0.022f).coerceAtLeast(4f)
            val gap = barW * 0.9f
            for (i in 0 until sideBars) {
                val amp = 0.18f + 0.34f * abs(cos(i * 0.65f))
                val barH = h * amp
                val top = (h - barH) / 2f
                val leftX = w * 0.12f + i * (barW + gap)
                val rightX = w * 0.88f - barW - i * (barW + gap)
                val barColor = if (i % 2 == 0) scheme.primary.copy(alpha = 0.42f) else scheme.tertiary.copy(alpha = 0.34f)
                val r = if (iconStyle == AppIconStyle.SHARP) 0f else barW / 2f
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(leftX, top),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(r, r)
                )
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(rightX, top),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(r, r)
                )
            }
        }

        Surface(
            color = scheme.primaryContainer,
            shape = if (iconStyle == AppIconStyle.SHARP) RoundedCornerShape(14.dp) else CircleShape,
            shadowElevation = 4.dp,
            modifier = Modifier.size(80.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                AppVectorIcon(
                    icon = AppIcon.LIBRARY_MUSIC,
                    contentDescription = null,
                    tint = scheme.onPrimaryContainer,
                    size = 38.dp
                )
            }
        }
    }
}

/**
 * Generador de Bitmap procedural offline sin assets raster para widgets RemoteViews
 * cuando la canción actual no tiene carátula incrustada o la cola está vacía.
 */
object ProceduralCoverBitmapRenderer {
    fun render(
        seed: String,
        sizePx: Int = 180,
        primaryArgb: Int = 0xFF00E5FF.toInt(),
        secondaryArgb: Int = 0xFF7C4DFF.toInt(),
        backgroundDarkArgb: Int = 0xFF0E1525.toInt(),
        style: AppIconStyle = AppIconStyle.MODERN
    ): Bitmap {
        val safeSide = sizePx.coerceIn(64, 384)
        val bmp = Bitmap.createBitmap(safeSide, safeSide, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        val hash = fnv1aHash(seed.ifBlank { "MuZicBit" })

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                safeSide.toFloat(),
                safeSide.toFloat(),
                backgroundDarkArgb,
                blendArgb(backgroundDarkArgb, secondaryArgb, 0.32f),
                Shader.TileMode.CLAMP
            )
        }
        val radius = if (style == AppIconStyle.SHARP) 8f else safeSide * 0.14f
        canvas.drawRoundRect(
            RectF(0f, 0f, safeSide.toFloat(), safeSide.toFloat()),
            radius,
            radius,
            bgPaint
        )

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryArgb
            alpha = 68
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryArgb
            alpha = 115
            this.style = Paint.Style.STROKE
            strokeWidth = (safeSide * 0.025f).coerceAtLeast(2f)
        }

        val cx = safeSide / 2f
        val cy = safeSide / 2f
        when (abs(hash) % 3) {
            0 -> {
                canvas.drawCircle(cx, cy, safeSide * 0.34f, ringPaint)
                canvas.drawCircle(cx, cy, safeSide * 0.22f, accentPaint)
            }
            1 -> {
                val barCount = 5
                val barW = safeSide * 0.085f
                val gap = safeSide * 0.045f
                val startX = (safeSide - (barCount * barW + (barCount - 1) * gap)) / 2f
                for (i in 0 until barCount) {
                    val hFrac = 0.28f + 0.42f * abs(sin(i * 0.9f + (abs(hash) % 7)))
                    val bh = safeSide * hFrac
                    val top = (safeSide - bh) / 2f
                    canvas.drawRoundRect(
                        RectF(startX + i * (barW + gap), top, startX + i * (barW + gap) + barW, top + bh),
                        barW / 2f,
                        barW / 2f,
                        accentPaint
                    )
                }
            }
            else -> {
                canvas.drawCircle(safeSide * 0.28f, safeSide * 0.3f, safeSide * 0.26f, accentPaint)
                canvas.drawCircle(safeSide * 0.72f, safeSide * 0.7f, safeSide * 0.24f, ringPaint)
            }
        }

        // Nota musical vectorial central estilizada
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF8FAFC.toInt()
            this.style = Paint.Style.STROKE
            strokeWidth = (safeSide * 0.045f).coerceAtLeast(3f)
            strokeCap = if (style == AppIconStyle.SHARP) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = if (style == AppIconStyle.SHARP) Paint.Join.MITER else Paint.Join.ROUND
        }
        val noteHeadR = safeSide * 0.075f
        val headCx = cx - safeSide * 0.04f
        val headCy = cy + safeSide * 0.11f
        canvas.drawCircle(headCx, headCy, noteHeadR, notePaint)
        val stemX = headCx + noteHeadR
        val stemTopY = cy - safeSide * 0.16f
        canvas.drawLine(stemX, headCy, stemX, stemTopY, notePaint)
        canvas.drawLine(stemX, stemTopY, stemX + safeSide * 0.13f, stemTopY + safeSide * 0.055f, notePaint)

        return bmp
    }

    private fun blendArgb(c1: Int, c2: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val a = ((android.graphics.Color.alpha(c1) * (1f - t)) + (android.graphics.Color.alpha(c2) * t)).toInt()
        val r = ((android.graphics.Color.red(c1) * (1f - t)) + (android.graphics.Color.red(c2) * t)).toInt()
        val g = ((android.graphics.Color.green(c1) * (1f - t)) + (android.graphics.Color.green(c2) * t)).toInt()
        val b = ((android.graphics.Color.blue(c1) * (1f - t)) + (android.graphics.Color.blue(c2) * t)).toInt()
        return android.graphics.Color.argb(a, r, g, b)
    }
}
