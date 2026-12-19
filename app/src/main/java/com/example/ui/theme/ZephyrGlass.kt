package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.EffectsLevel
import com.example.model.GlassStyle
import com.example.vendor.haze.HazeInput
import com.example.vendor.haze.HazePerformanceMode
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.HazeSourceSelection
import com.example.vendor.haze.HazeState
import com.example.vendor.haze.LocalHazePerformanceMode
import com.example.vendor.haze.blur.HazeBlurDefaults
import com.example.vendor.haze.blur.HazeBlurStyle
import com.example.vendor.haze.blur.HazeColorEffect
import com.example.vendor.haze.blur.hazeBlur

val LocalGlassStyle = staticCompositionLocalOf { GlassStyle.NORMAL }
val LocalRootHazeState = staticCompositionLocalOf<HazeState?> { null }
val LocalBottomOverlayPadding = staticCompositionLocalOf { 0.dp }

enum class ZephyrGlassSurfaceType {
    BAR,
    CARD,
    SHEET,
    PILL
}

@Immutable
data class ZephyrGlassPolicy(
    val style: GlassStyle,
    val effectsLevel: EffectsLevel,
    val surfaceType: ZephyrGlassSurfaceType,
    val isGlassVisualEnabled: Boolean,
    val blurEnabled: Boolean,
    val blurRadius: Dp,
    val performanceMode: HazePerformanceMode,
    val tintAlpha: Float,
    val fallbackAlpha: Float,
    val borderAlpha: Float,
    val noiseFactor: Float
)

fun resolveZephyrGlassPolicy(
    glassStyle: GlassStyle,
    effectsLevel: EffectsLevel,
    surfaceType: ZephyrGlassSurfaceType = ZephyrGlassSurfaceType.CARD,
    sdkInt: Int = Build.VERSION.SDK_INT
): ZephyrGlassPolicy {
    if (glassStyle == GlassStyle.OFF || effectsLevel == EffectsLevel.OFF) {
        return ZephyrGlassPolicy(
            style = glassStyle,
            effectsLevel = effectsLevel,
            surfaceType = surfaceType,
            isGlassVisualEnabled = false,
            blurEnabled = false,
            blurRadius = 0.dp,
            performanceMode = HazePerformanceMode.Performance,
            tintAlpha = 1f,
            fallbackAlpha = 1f,
            borderAlpha = 0.20f,
            noiseFactor = 0f
        )
    }

    val isBalanced = effectsLevel == EffectsLevel.BALANCED
    val allowHardwareBlur = (effectsLevel == EffectsLevel.MAX || isBalanced) &&
        sdkInt >= Build.VERSION_CODES.S

    val baseRadiusDp = when (glassStyle) {
        GlassStyle.OFF -> 0f
        GlassStyle.SUBTLE -> 11f
        GlassStyle.NORMAL -> 16f
        GlassStyle.STRONG -> 22f
    }
    val radiusDp = if (isBalanced) (baseRadiusDp * 0.80f).coerceAtMost(18f) else baseRadiusDp.coerceAtMost(22f)

    val perfFraction = when (glassStyle) {
        GlassStyle.OFF -> 0f
        GlassStyle.SUBTLE -> if (isBalanced) 0.25f else 0.35f
        GlassStyle.NORMAL -> if (isBalanced) 0.35f else 0.48f
        GlassStyle.STRONG -> if (isBalanced) 0.42f else 0.58f
    }

    val baseTintAlpha = when (surfaceType) {
        ZephyrGlassSurfaceType.BAR -> when (glassStyle) {
            GlassStyle.OFF -> 1f
            GlassStyle.SUBTLE -> 0.78f
            GlassStyle.NORMAL -> 0.68f
            GlassStyle.STRONG -> 0.56f
        }
        ZephyrGlassSurfaceType.SHEET -> when (glassStyle) {
            GlassStyle.OFF -> 1f
            GlassStyle.SUBTLE -> 0.84f
            GlassStyle.NORMAL -> 0.75f
            GlassStyle.STRONG -> 0.64f
        }
        ZephyrGlassSurfaceType.CARD -> when (glassStyle) {
            GlassStyle.OFF -> 1f
            GlassStyle.SUBTLE -> 0.74f
            GlassStyle.NORMAL -> 0.62f
            GlassStyle.STRONG -> 0.50f
        }
        ZephyrGlassSurfaceType.PILL -> when (glassStyle) {
            GlassStyle.OFF -> 1f
            GlassStyle.SUBTLE -> 0.68f
            GlassStyle.NORMAL -> 0.56f
            GlassStyle.STRONG -> 0.44f
        }
    }

    val fallbackAlpha = when (surfaceType) {
        ZephyrGlassSurfaceType.BAR, ZephyrGlassSurfaceType.SHEET -> 0.94f
        ZephyrGlassSurfaceType.CARD -> 0.90f
        ZephyrGlassSurfaceType.PILL -> 0.86f
    }

    val borderAlpha = when (glassStyle) {
        GlassStyle.OFF -> 0.18f
        GlassStyle.SUBTLE -> 0.14f
        GlassStyle.NORMAL -> 0.20f
        GlassStyle.STRONG -> 0.28f
    }

    val noiseFactor = when {
        !allowHardwareBlur -> 0f
        glassStyle == GlassStyle.SUBTLE -> 0.04f
        glassStyle == GlassStyle.NORMAL -> 0.08f
        else -> 0.11f
    }

    return ZephyrGlassPolicy(
        style = glassStyle,
        effectsLevel = effectsLevel,
        surfaceType = surfaceType,
        isGlassVisualEnabled = true,
        blurEnabled = allowHardwareBlur,
        blurRadius = radiusDp.dp,
        performanceMode = HazePerformanceMode.Fixed(perfFraction),
        tintAlpha = baseTintAlpha,
        fallbackAlpha = fallbackAlpha,
        borderAlpha = borderAlpha,
        noiseFactor = noiseFactor
    )
}

@Composable
@ReadOnlyComposable
fun currentZephyrGlassPolicy(
    surfaceType: ZephyrGlassSurfaceType = ZephyrGlassSurfaceType.CARD,
    glassStyle: GlassStyle = LocalGlassStyle.current,
    effectsLevel: EffectsLevel = LocalEffectsLevel.current
): ZephyrGlassPolicy = resolveZephyrGlassPolicy(
    glassStyle = glassStyle,
    effectsLevel = effectsLevel,
    surfaceType = surfaceType
)

val LocalSuppressGlassBlur = androidx.compose.runtime.compositionLocalOf { false }

fun Modifier.zephyrGlassSurface(
    hazeState: HazeState?,
    shape: Shape = RectangleShape,
    surfaceType: ZephyrGlassSurfaceType = ZephyrGlassSurfaceType.CARD,
    isActive: Boolean = true,
    tintColor: Color = Color.Unspecified,
    fallbackColor: Color = Color.Unspecified,
    borderColor: Color = Color.Unspecified,
    borderWidth: Dp = 0.8.dp,
    progressive: HazeProgressive? = null,
    blurRadiusOverride: Dp? = null,
    glassStyleOverride: GlassStyle? = null
): Modifier = composed {
    val glassStyle = glassStyleOverride ?: LocalGlassStyle.current
    val effectsLevel = LocalEffectsLevel.current
    val suppressBlur = LocalSuppressGlassBlur.current
    val policy = remember(glassStyle, effectsLevel, surfaceType) {
        resolveZephyrGlassPolicy(glassStyle, effectsLevel, surfaceType)
    }

    val colorScheme = MaterialTheme.colorScheme
    val resolvedTint = if (tintColor != Color.Unspecified) {
        tintColor
    } else {
        when (surfaceType) {
            ZephyrGlassSurfaceType.BAR -> colorScheme.surfaceContainer
            ZephyrGlassSurfaceType.SHEET -> colorScheme.surfaceContainerHigh
            ZephyrGlassSurfaceType.CARD -> colorScheme.surfaceContainerHigh
            ZephyrGlassSurfaceType.PILL -> colorScheme.surfaceContainerHighest
        }
    }
    val resolvedFallback = if (fallbackColor != Color.Unspecified) fallbackColor else resolvedTint
    val isDarkSurface = resolvedTint.luminance() < 0.5f
    val resolvedBorder = if (borderColor != Color.Unspecified) {
        borderColor
    } else if (isDarkSurface) {
        Color.White.copy(alpha = policy.borderAlpha * 0.72f)
    } else {
        colorScheme.outline.copy(alpha = policy.borderAlpha)
    }

    if (!isActive || !policy.isGlassVisualEnabled) {
        val solidColor = if (isActive) resolvedFallback else Color.Transparent
        return@composed this
            .clip(shape)
            .background(solidColor, shape)
    }

    if (suppressBlur || !policy.blurEnabled || hazeState == null) {
        return@composed this
            .clip(shape)
            .background(resolvedFallback.copy(alpha = policy.fallbackAlpha), shape)
            .then(
                if (borderWidth > 0.dp) Modifier.border(borderWidth, resolvedBorder, shape) else Modifier
            )
    }

    val radius = (blurRadiusOverride ?: policy.blurRadius).coerceAtMost(22.dp)
    val tintAlpha = if (isDarkSurface) policy.tintAlpha else (policy.tintAlpha + 0.08f).coerceAtMost(0.92f)
    val blurStyle = remember(resolvedTint, tintAlpha, radius, policy.noiseFactor, progressive) {
        HazeBlurStyle {
            blurEnabled(true)
            blurRadius(radius)
            noiseFactor(policy.noiseFactor)
            backgroundColor(resolvedTint.copy(alpha = 0.12f))
            colorEffects(listOf(HazeColorEffect.tint(resolvedTint.copy(alpha = tintAlpha))))
            fallbackColorEffect(HazeColorEffect.tint(resolvedTint.copy(alpha = policy.fallbackAlpha)))
            progressive(progressive)
        }
    }

    this
        .clip(shape)
        .hazeBlur(
            input = HazeInput.Sources(
                state = hazeState,
                selection = HazeSourceSelection.Behind
            ),
            style = blurStyle,
            performanceMode = policy.performanceMode,
            expandLayerBounds = true
        )
        .then(
            if (borderWidth > 0.dp) Modifier.border(borderWidth, resolvedBorder, shape) else Modifier
        )
}

@Composable
fun ProvideZephyrGlassHazeDefaults(
    hazeState: HazeState?,
    content: @Composable () -> Unit
) {
    val policy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.CARD)
    CompositionLocalProvider(
        LocalRootHazeState provides hazeState,
        LocalHazePerformanceMode provides policy.performanceMode,
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZephyrModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties,
    content: @Composable ColumnScope.() -> Unit
) {
    val hazeState = LocalRootHazeState.current
    val policy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.SHEET)
    val useGlassSheet = policy.isGlassVisualEnabled && hazeState != null && containerColor != Color.Transparent

    if (!useGlassSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            sheetState = sheetState,
            sheetMaxWidth = sheetMaxWidth,
            shape = shape,
            containerColor = containerColor,
            contentColor = contentColor,
            tonalElevation = tonalElevation,
            scrimColor = scrimColor,
            dragHandle = dragHandle,
            contentWindowInsets = contentWindowInsets,
            properties = properties,
            content = content
        )
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        shape = shape,
        containerColor = Color.Transparent,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        scrimColor = scrimColor.copy(alpha = (scrimColor.alpha * 0.85f).coerceIn(0.24f, 0.45f)),
        dragHandle = null,
        contentWindowInsets = contentWindowInsets,
        properties = properties
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .zephyrGlassSurface(
                    hazeState = hazeState,
                    shape = shape,
                    surfaceType = ZephyrGlassSurfaceType.SHEET,
                    tintColor = containerColor,
                    fallbackColor = containerColor,
                    borderWidth = 0.8.dp
                )
        ) {
            if (dragHandle != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    dragHandle()
                }
            }
            content()
        }
    }
}
