package com.example.ui.icons

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.icons.IconPackData
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.AppIconColorMode
import com.example.model.AppIconFillMode
import com.example.model.IconCustomizationSettings
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.parseHexColorOrDefault
import java.util.Collections
import kotlin.math.roundToInt

val LocalIconSettings = staticCompositionLocalOf { IconCustomizationSettings() }
val LocalIconPack = staticCompositionLocalOf<IconPackData?> { null }

/**
 * Motor vectorial propio de MuZicBit basado en PathParser + caché LRU en memoria.
 * Convierte rutas SVG (24x24 o viewBox de paquete externo) en ImageVector configurables en vivo.
 */
object AppIcons {
    private const val MAX_VECTOR_CACHE = 512
    private const val MAX_PATH_NODE_CACHE = 512

    private val vectorCache: MutableMap<String, ImageVector> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageVector>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageVector>?): Boolean {
                return size > MAX_VECTOR_CACHE
            }
        }
    )

    private val nodeCache: MutableMap<String, List<PathNode>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, List<PathNode>>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PathNode>>?): Boolean {
                return size > MAX_PATH_NODE_CACHE
            }
        }
    )

    fun catalog(): List<AppIcon> = AppIcon.entries

    fun clearCache() {
        vectorCache.clear()
        nodeCache.clear()
    }

    fun cacheSize(): Int = vectorCache.size

    fun parseNodesCached(pathData: String): List<PathNode> {
        if (pathData.isBlank()) return emptyList()
        return nodeCache[pathData] ?: runCatching {
            PathParser().parsePathString(pathData).toNodes()
        }.getOrDefault(emptyList()).also { parsed ->
            if (parsed.isNotEmpty()) {
                nodeCache[pathData] = parsed
            }
        }
    }

    fun vectorFor(
        icon: AppIcon,
        settings: IconCustomizationSettings = IconCustomizationSettings(),
        primaryColor: Color = Color.White,
        accentColor: Color = Color(0xFF00E5FF),
        activePack: IconPackData? = null,
        strokeWidthDpOverride: Float? = null,
        fillAlphaOverride: Float? = null,
        sizeDp: Float = 24f
    ): ImageVector {
        val effStroke = (strokeWidthDpOverride ?: settings.effectiveStrokeWidthDp()).coerceIn(0.6f, 3.6f)
        val effRoundness = settings.effectiveRoundnessPercent()
        val effFillMode = settings.effectiveFillMode()
        val effFillAlpha = (fillAlphaOverride ?: settings.effectiveFillAlpha()).coerceIn(0f, 1f)

        val customGlyph = activePack?.glyphs?.get(icon.key)
        val packRev = if (customGlyph != null) activePack.revision else 0L

        val strokeQuant = (effStroke * 20f).roundToInt()
        val alphaQuant = (effFillAlpha * 100f).roundToInt()
        val roundQuant = when {
            effRoundness >= 50 -> 2
            effRoundness >= 20 -> 1
            else -> 0
        }

        val cacheKey = buildString {
            append(icon.key)
            append('|').append(packRev)
            append('|').append(strokeQuant)
            append('|').append(roundQuant)
            append('|').append(effFillMode.key)
            append('|').append(alphaQuant)
            append('|').append(primaryColor.toArgb())
            append('|').append(accentColor.toArgb())
        }

        vectorCache[cacheKey]?.let { return it }

        val strokeCap = when (roundQuant) {
            2 -> StrokeCap.Round
            1 -> StrokeCap.Square
            else -> StrokeCap.Butt
        }
        val strokeJoin = when (roundQuant) {
            2 -> StrokeJoin.Round
            1 -> StrokeJoin.Bevel
            else -> StrokeJoin.Miter
        }

        val viewportW = customGlyph?.viewportWidth ?: 24f
        val viewportH = customGlyph?.viewportHeight ?: 24f
        val strokeScale = viewportW / 24f

        val builder = ImageVector.Builder(
            name = "app_icon_${icon.key}",
            defaultWidth = sizeDp.dp,
            defaultHeight = sizeDp.dp,
            viewportWidth = viewportW,
            viewportHeight = viewportH
        )

        if (customGlyph != null) {
            val nodes = parseNodesCached(customGlyph.pathData)
            if (effFillMode == AppIconFillMode.DUOTONE && effFillAlpha > 0.01f) {
                builder.addPath(
                    pathData = nodes,
                    pathFillType = PathFillType.EvenOdd,
                    fill = SolidColor(accentColor.copy(alpha = effFillAlpha))
                )
            }
            if (effFillMode == AppIconFillMode.FILLED) {
                builder.addPath(
                    pathData = nodes,
                    pathFillType = PathFillType.EvenOdd,
                    fill = SolidColor(primaryColor),
                    stroke = SolidColor(primaryColor),
                    strokeLineWidth = (effStroke * 0.25f) * strokeScale,
                    strokeLineCap = strokeCap,
                    strokeLineJoin = strokeJoin
                )
            } else {
                builder.addPath(
                    pathData = nodes,
                    pathFillType = PathFillType.NonZero,
                    stroke = SolidColor(primaryColor),
                    strokeLineWidth = effStroke * strokeScale,
                    strokeLineCap = strokeCap,
                    strokeLineJoin = strokeJoin
                )
            }
        } else {
            val outlineNodes = parseNodesCached(icon.outlinePath)
            val filledNodes = parseNodesCached(icon.filledPath)
            val accentNodes = parseNodesCached(icon.accentPath.ifBlank { icon.filledPath })

            when (effFillMode) {
                AppIconFillMode.OUTLINE -> {
                    builder.addPath(
                        pathData = outlineNodes,
                        fill = null,
                        stroke = SolidColor(primaryColor),
                        strokeLineWidth = effStroke,
                        strokeLineCap = strokeCap,
                        strokeLineJoin = strokeJoin
                    )
                }
                AppIconFillMode.FILLED -> {
                    val hasDistinctFill = icon.filledPath != icon.outlinePath
                    if (hasDistinctFill) {
                        builder.addPath(
                            pathData = filledNodes,
                            pathFillType = PathFillType.EvenOdd,
                            fill = SolidColor(primaryColor),
                            stroke = SolidColor(primaryColor),
                            strokeLineWidth = (effStroke * 0.35f).coerceAtLeast(0.4f),
                            strokeLineCap = strokeCap,
                            strokeLineJoin = strokeJoin
                        )
                    } else {
                        builder.addPath(
                            pathData = outlineNodes,
                            fill = null,
                            stroke = SolidColor(primaryColor),
                            strokeLineWidth = effStroke.coerceAtLeast(2.25f),
                            strokeLineCap = strokeCap,
                            strokeLineJoin = strokeJoin
                        )
                    }
                }
                AppIconFillMode.DUOTONE -> {
                    if (effFillAlpha > 0.01f && accentNodes.isNotEmpty()) {
                        builder.addPath(
                            pathData = accentNodes,
                            pathFillType = PathFillType.EvenOdd,
                            fill = SolidColor(accentColor.copy(alpha = effFillAlpha))
                        )
                    }
                    builder.addPath(
                        pathData = outlineNodes,
                        fill = null,
                        stroke = SolidColor(primaryColor),
                        strokeLineWidth = effStroke,
                        strokeLineCap = strokeCap,
                        strokeLineJoin = strokeJoin
                    )
                }
            }
        }

        return builder.build().also { built ->
            vectorCache[cacheKey] = built
        }
    }
}

@Composable
fun rememberAppIconVector(
    icon: AppIcon,
    tint: Color = Color.Unspecified,
    overrideSettings: IconCustomizationSettings? = null
): ImageVector {
    val iconSettings = overrideSettings ?: LocalIconSettings.current
    val activePack = LocalIconPack.current
    val localContent = LocalContentColor.current
    val scheme = MaterialTheme.colorScheme
    val animLevel = LocalAnimationLevel.current

    val isSolidInverseContainer = localContent == scheme.onPrimary || localContent == scheme.onError

    val targetPrimaryColor = when {
        tint != Color.Unspecified -> tint
        isSolidInverseContainer -> localContent
        else -> when (iconSettings.effectiveColorMode()) {
            AppIconColorMode.AUTO -> localContent
            AppIconColorMode.ACCENT -> scheme.primary
            AppIconColorMode.CUSTOM -> parseHexColorOrDefault(iconSettings.customColorHex, scheme.primary)
        }
    }

    val targetAccentColor = if (targetPrimaryColor == scheme.primary) {
        scheme.tertiary
    } else {
        scheme.primary
    }

    val animDuration = when (animLevel) {
        AnimationLevel.OFF -> 0
        AnimationLevel.REDUCED -> 120
        AnimationLevel.NORMAL -> 220
    }

    val animatedStroke by animateFloatAsState(
        targetValue = iconSettings.effectiveStrokeWidthDp(),
        animationSpec = if (animDuration == 0) snap() else tween(animDuration),
        label = "icon_stroke"
    )
    val animatedFillAlpha by animateFloatAsState(
        targetValue = iconSettings.effectiveFillAlpha(),
        animationSpec = if (animDuration == 0) snap() else tween(animDuration),
        label = "icon_fill_alpha"
    )
    val animatedPrimary by animateColorAsState(
        targetValue = targetPrimaryColor,
        animationSpec = if (animDuration == 0) snap() else tween(animDuration),
        label = "icon_primary"
    )
    val animatedAccent by animateColorAsState(
        targetValue = targetAccentColor,
        animationSpec = if (animDuration == 0) snap() else tween(animDuration),
        label = "icon_accent"
    )

    return remember(
        icon,
        iconSettings.style,
        iconSettings.cornerRoundnessPercent,
        iconSettings.fillMode,
        iconSettings.activePackName,
        activePack?.revision,
        animatedStroke,
        animatedFillAlpha,
        animatedPrimary,
        animatedAccent
    ) {
        AppIcons.vectorFor(
            icon = icon,
            settings = iconSettings,
            primaryColor = animatedPrimary,
            accentColor = animatedAccent,
            activePack = activePack,
            strokeWidthDpOverride = animatedStroke,
            fillAlphaOverride = animatedFillAlpha
        )
    }
}

/**
 * Composable unificado de iconos vectoriales propios.
 * Respeta tint, estilo configurado, duotono bicolor y descripción de accesibilidad.
 */
@Composable
fun AppVectorIcon(
    icon: AppIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    size: Dp = 24.dp,
    overrideSettings: IconCustomizationSettings? = null
) {
    val vector = rememberAppIconVector(
        icon = icon,
        tint = tint,
        overrideSettings = overrideSettings
    )
    val resolvedModifier = if (size != 24.dp) {
        modifier.size(size)
    } else {
        modifier
    }
    Image(
        painter = rememberVectorPainter(image = vector),
        contentDescription = contentDescription,
        modifier = resolvedModifier
    )
}
