// Copyright 2024, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// merged HazeBlur, HazeBlurDefaults, HazeBlurStyle, HazeTintExt; replaced @Poko with explicit value equality.

@file:OptIn(InternalHazeApi::class)

package com.example.vendor.haze.blur

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.takeOrElse
import com.example.vendor.haze.HazeEffectFactory
import com.example.vendor.haze.HazeEffectRenderer
import com.example.vendor.haze.HazeInput
import com.example.vendor.haze.HazePerformanceMode
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.InternalHazeApi
import com.example.vendor.haze.LocalHazePerformanceMode
import com.example.vendor.haze.hazeEffect

/**
 * Applies Blur to an explicit [input].
 *
 * Resolution starts from [HazeBlurDefaults.style], then applies [LocalHazeBlurStyle], then [style].
 */
@Stable
public fun Modifier.hazeBlur(
    input: HazeInput,
    style: HazeBlurStyle = HazeBlurStyle,
    performanceMode: HazePerformanceMode? = null,
    expandLayerBounds: Boolean = true,
): Modifier = hazeEffect(
    factory = HazeBlurFactory,
    input = input,
    style = BlurConfiguration(style, performanceMode),
    expandLayerBounds = expandLayerBounds,
)

internal class BlurConfiguration(
    val style: HazeBlurStyle,
    val performanceMode: HazePerformanceMode?,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is BlurConfiguration && style == other.style && performanceMode == other.performanceMode)

    override fun hashCode(): Int = 31 * style.hashCode() + (performanceMode?.hashCode() ?: 0)

    override fun toString(): String = "BlurConfiguration(style=$style, performanceMode=$performanceMode)"
}

internal object HazeBlurFactory : HazeEffectFactory<BlurConfiguration> {
    override fun createRenderer(): HazeEffectRenderer<BlurConfiguration> = BlurVisualEffect()
}

@Suppress("ktlint:standard:property-naming")
public object HazeBlurDefaults {
    public val blurRadius: Dp = 20.dp
    public const val noiseFactor: Float = 0.15f
    public val blurredEdgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle

    public val style: HazeBlurStyle = HazeBlurStyle {
        blurEnabled(isBlurEnabledByDefault())
        blurRadius(blurRadius)
        noiseFactor(noiseFactor)
        backgroundColor(Color.Transparent)
        colorEffects(emptyList())
        fallbackColorEffect(null)
        alpha(1f)
        mask(null)
        progressive(null)
        blurredEdgeTreatment(blurredEdgeTreatment)
    }

    public fun isBlurEnabledByDefault(): Boolean = Build.VERSION.SDK_INT >= 31
}

public val LocalHazeBlurStyle: ProvidableCompositionLocal<HazeBlurStyle> =
    compositionLocalOf { HazeBlurStyle }

@Immutable
public sealed interface HazeBlurStyle {
    public fun then(other: HazeBlurStyle): HazeBlurStyle = combineHazeBlurStyles(this, other)

    public fun then(block: HazeBlurStyleScope.() -> Unit): HazeBlurStyle =
        then(HazeBlurStyle(block))

    public companion object : HazeBlurStyle
}

@Immutable
private class LeafHazeBlurStyle(
    private val inputs: List<Any?>?,
    private val block: HazeBlurStyleScope.() -> Unit,
) : HazeBlurStyle {
    fun replay(scope: HazeBlurStyleScope) {
        scope.block()
    }

    override fun equals(other: Any?): Boolean =
        this === other || (inputs != null && other is LeafHazeBlurStyle && inputs == other.inputs)

    override fun hashCode(): Int = inputs?.hashCode() ?: super.hashCode()
}

@Immutable
private class CombinedHazeBlurStyle(
    val styles: List<HazeBlurStyle>,
) : HazeBlurStyle {
    override fun equals(other: Any?): Boolean =
        this === other || (other is CombinedHazeBlurStyle && styles == other.styles)

    override fun hashCode(): Int = styles.hashCode()

    fun replay(scope: HazeBlurStyleScope) {
        for (style in styles) {
            style.replay(scope)
        }
    }
}

public fun HazeBlurStyle(block: HazeBlurStyleScope.() -> Unit): HazeBlurStyle =
    LeafHazeBlurStyle(inputs = null, block = block)

@InternalHazeApi
public fun valueBackedHazeBlurStyle(
    vararg inputs: Any?,
    block: HazeBlurStyleScope.() -> Unit,
): HazeBlurStyle = LeafHazeBlurStyle(inputs.toList(), block)

private fun combineHazeBlurStyles(
    first: HazeBlurStyle,
    second: HazeBlurStyle,
): HazeBlurStyle {
    if (first === HazeBlurStyle) return second
    if (second === HazeBlurStyle) return first
    val firstStyles = if (first is CombinedHazeBlurStyle) first.styles else listOf(first)
    val secondStyles = if (second is CombinedHazeBlurStyle) second.styles else listOf(second)
    return CombinedHazeBlurStyle(firstStyles + secondStyles)
}

internal fun HazeBlurStyle.replay(scope: HazeBlurStyleScope) {
    when (this) {
        HazeBlurStyle -> Unit
        is LeafHazeBlurStyle -> replay(scope)
        is CombinedHazeBlurStyle -> replay(scope)
    }
}

public sealed interface HazeBlurStyleScope {
    public fun blurEnabled(enabled: Boolean)
    public fun blurRadius(radius: Dp)
    public fun noiseFactor(factor: Float)
    public fun backgroundColor(color: Color)
    public fun colorEffects(effects: List<HazeColorEffect>)
    public fun fallbackColorEffect(effect: HazeColorEffect?)
    public fun alpha(alpha: Float)
    public fun mask(mask: Brush?)
    public fun progressive(progressive: HazeProgressive?)
    public fun blurredEdgeTreatment(treatment: BlurredEdgeTreatment)
}

internal class ResolvedHazeBlurStyle(
    val blurEnabled: Boolean,
    val blurRadius: Dp,
    val noiseFactor: Float,
    val backgroundColor: Color,
    val colorEffects: List<HazeColorEffect>,
    val fallbackColorEffect: HazeColorEffect?,
    val alpha: Float,
    val mask: Brush?,
    val progressive: HazeProgressive?,
    val blurredEdgeTreatment: BlurredEdgeTreatment,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (
            other is ResolvedHazeBlurStyle &&
                blurEnabled == other.blurEnabled &&
                blurRadius == other.blurRadius &&
                noiseFactor == other.noiseFactor &&
                backgroundColor == other.backgroundColor &&
                colorEffects == other.colorEffects &&
                fallbackColorEffect == other.fallbackColorEffect &&
                alpha == other.alpha &&
                mask == other.mask &&
                progressive == other.progressive &&
                blurredEdgeTreatment == other.blurredEdgeTreatment
            )

    override fun hashCode(): Int {
        var result = blurEnabled.hashCode()
        result = 31 * result + blurRadius.hashCode()
        result = 31 * result + noiseFactor.hashCode()
        result = 31 * result + backgroundColor.hashCode()
        result = 31 * result + colorEffects.hashCode()
        result = 31 * result + (fallbackColorEffect?.hashCode() ?: 0)
        result = 31 * result + alpha.hashCode()
        result = 31 * result + (mask?.hashCode() ?: 0)
        result = 31 * result + (progressive?.hashCode() ?: 0)
        return 31 * result + blurredEdgeTreatment.hashCode()
    }
}

private class HazeBlurStyleAccumulator : HazeBlurStyleScope {
    private var blurEnabled: Boolean = HazeBlurDefaults.isBlurEnabledByDefault()
    private var blurRadius: Dp = HazeBlurDefaults.blurRadius
    private var noiseFactor: Float = HazeBlurDefaults.noiseFactor
    private var backgroundColor: Color = Color.Transparent
    private var colorEffects: List<HazeColorEffect> = emptyList()
    private var fallbackColorEffect: HazeColorEffect? = null
    private var alpha: Float = 1f
    private var mask: Brush? = null
    private var progressive: HazeProgressive? = null
    private var blurredEdgeTreatment: BlurredEdgeTreatment = HazeBlurDefaults.blurredEdgeTreatment

    override fun blurEnabled(enabled: Boolean) {
        blurEnabled = enabled
    }

    override fun blurRadius(radius: Dp) {
        require(radius.isSpecified) { "blurRadius must be specified" }
        require(radius.value.isFinite()) { "blurRadius must be finite" }
        blurRadius = if (radius < 0.dp) 0.dp else radius
    }

    override fun noiseFactor(factor: Float) {
        require(!factor.isNaN()) { "noiseFactor must not be NaN" }
        noiseFactor = factor.coerceIn(0f, 1f)
    }

    override fun backgroundColor(color: Color) {
        require(color.isSpecified) { "backgroundColor must be specified" }
        backgroundColor = color
    }

    override fun colorEffects(effects: List<HazeColorEffect>) {
        colorEffects = effects.toList()
    }

    override fun fallbackColorEffect(effect: HazeColorEffect?) {
        fallbackColorEffect = effect
    }

    override fun alpha(alpha: Float) {
        require(!alpha.isNaN()) { "alpha must not be NaN" }
        this.alpha = alpha.coerceIn(0f, 1f)
    }

    override fun mask(mask: Brush?) {
        this.mask = mask
    }

    override fun progressive(progressive: HazeProgressive?) {
        this.progressive = progressive
    }

    override fun blurredEdgeTreatment(treatment: BlurredEdgeTreatment) {
        blurredEdgeTreatment = treatment
    }

    fun snapshot(): ResolvedHazeBlurStyle = ResolvedHazeBlurStyle(
        blurEnabled = blurEnabled,
        blurRadius = blurRadius,
        noiseFactor = noiseFactor,
        backgroundColor = backgroundColor,
        colorEffects = colorEffects,
        fallbackColorEffect = fallbackColorEffect,
        alpha = alpha,
        mask = mask,
        progressive = progressive,
        blurredEdgeTreatment = blurredEdgeTreatment,
    )
}

internal fun resolveHazeBlurStyle(
    localStyle: HazeBlurStyle,
    explicitStyle: HazeBlurStyle,
): ResolvedHazeBlurStyle = HazeBlurStyleAccumulator().also { accumulator ->
    HazeBlurDefaults.style.replay(accumulator)
    localStyle.replay(accumulator)
    explicitStyle.replay(accumulator)
}.snapshot()

@Stable
public sealed interface HazeColorEffect {
    public companion object {
        public fun colorFilter(
            colorFilter: androidx.compose.ui.graphics.ColorFilter,
            blendMode: BlendMode = BlendMode.SrcOver,
        ): HazeColorEffect = ColorFilterHazeColorEffect(colorFilter, blendMode)

        public fun tint(
            color: Color,
            blendMode: BlendMode = BlendMode.SrcOver,
        ): HazeColorEffect {
            require(color.isSpecified) { "color must be specified" }
            return TintColorHazeColorEffect(color, blendMode)
        }

        public fun tint(
            brush: Brush,
            blendMode: BlendMode = BlendMode.SrcOver,
        ): HazeColorEffect = if (brush is SolidColor && brush.value.isSpecified) {
            TintColorHazeColorEffect(brush.value, blendMode)
        } else {
            TintBrushHazeColorEffect(brush, blendMode)
        }
    }
}

@Immutable
internal class ColorFilterHazeColorEffect(
    val colorFilter: androidx.compose.ui.graphics.ColorFilter,
    val blendMode: BlendMode,
) : HazeColorEffect {
    override fun equals(other: Any?): Boolean =
        this === other || (other is ColorFilterHazeColorEffect && colorFilter == other.colorFilter && blendMode == other.blendMode)

    override fun hashCode(): Int = 31 * colorFilter.hashCode() + blendMode.hashCode()
}

@Immutable
internal class TintColorHazeColorEffect(
    val color: Color,
    val blendMode: BlendMode,
) : HazeColorEffect {
    override fun equals(other: Any?): Boolean =
        this === other || (other is TintColorHazeColorEffect && color == other.color && blendMode == other.blendMode)

    override fun hashCode(): Int = 31 * color.hashCode() + blendMode.hashCode()
}

@Immutable
internal class TintBrushHazeColorEffect(
    val brush: Brush,
    val blendMode: BlendMode,
) : HazeColorEffect {
    override fun equals(other: Any?): Boolean =
        this === other || (other is TintBrushHazeColorEffect && brush == other.brush && blendMode == other.blendMode)

    override fun hashCode(): Int = 31 * brush.hashCode() + blendMode.hashCode()
}

internal fun HazeColorEffect.boostForFallback(blurRadius: Dp): HazeColorEffect = when (this) {
    is TintColorHazeColorEffect -> {
        val resolved = blurRadius.takeOrElse { HazeBlurDefaults.blurRadius }
        val boosted = color.boostAlphaForBlurRadius(resolved)
        HazeColorEffect.tint(color = boosted, blendMode = blendMode)
    }
    else -> this
}

private fun Color.boostAlphaForBlurRadius(blurRadius: Dp): Color {
    val factor = 1 + (blurRadius.value / 72)
    return copy(alpha = (alpha * factor).coerceAtMost(1f))
}
