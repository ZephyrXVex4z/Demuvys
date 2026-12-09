// Copyright 2023, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// safe optional haze_noise drawable lookup via Resources.getIdentifier, API 33+ guarded RuntimeShader.

@file:OptIn(InternalHazeApi::class)

package com.example.vendor.haze.blur

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader.TileMode.REPEAT
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradient
import androidx.compose.ui.graphics.RadialGradient
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.SweepGradient
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.util.fastFold
import com.example.vendor.haze.ExperimentalHazeApi
import com.example.vendor.haze.HazeEffectRuntimeDrawScope
import com.example.vendor.haze.HazeLogger
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.InternalHazeApi
import com.example.vendor.haze.PlatformContext
import com.example.vendor.haze.PlatformRenderEffect
import com.example.vendor.haze.RuntimeShaderRenderEffectException
import com.example.vendor.haze.asBrush
import com.example.vendor.haze.blendForeground
import com.example.vendor.haze.createBlendColorFilter
import com.example.vendor.haze.createBlendRenderEffect
import com.example.vendor.haze.createBlurRenderEffect
import com.example.vendor.haze.createColorFilterRenderEffect
import com.example.vendor.haze.createOffsetRenderEffect
import com.example.vendor.haze.createProgressiveBlurRenderEffect
import com.example.vendor.haze.createRuntimeEffect
import com.example.vendor.haze.createRuntimeShaderRenderEffect
import com.example.vendor.haze.createShaderRenderEffect
import com.example.vendor.haze.isRuntimeShaderRenderEffectSupported
import com.example.vendor.haze.then
import com.example.vendor.haze.toPlatformColorFilter
import com.example.vendor.haze.trace
import com.example.vendor.haze.wrapRuntimeShaderConstruction
import kotlin.math.ceil

@Volatile
private var noiseLookupAttempted = false

@Volatile
private var noiseTexture: Bitmap? = null

internal fun Context.getNoiseTextureOrNull(): Bitmap? {
    val cached = noiseTexture
    if (cached != null && !cached.isRecycled) {
        return cached
    }
    if (noiseLookupAttempted) {
        return null
    }
    noiseLookupAttempted = true
    val resId = resources.getIdentifier("haze_noise", "drawable", packageName)
    if (resId == 0) {
        return null
    }
    return runCatching {
        BitmapFactory.decodeResource(resources, resId)
    }.getOrNull()?.also { decoded ->
        noiseTexture = decoded
    }
}

internal fun Context.createNoiseShaderOrNull(): BitmapShader? {
    val bitmap = getNoiseTextureOrNull() ?: return null
    return BitmapShader(bitmap, REPEAT, REPEAT)
}

internal class NoiseShaderCache {
    private var texture: Bitmap? = null
    private var shader: BitmapShader? = null

    fun getOrNull(context: Context): BitmapShader? {
        val currentTexture = context.getNoiseTextureOrNull() ?: return null
        shader?.takeIf { texture === currentTexture }?.let { return it }
        return BitmapShader(currentTexture, REPEAT, REPEAT).also {
            texture = currentTexture
            shader = it
        }
    }
}

internal const val COMBINED_NOISE_TINT_SKSL = """
  uniform shader content;
  uniform shader noise;
  uniform float noiseAlpha;
  layout(color) uniform half4 tintColor;

  half guardedDivide(half numerator, half denominator) {
    return denominator == 0.0 ? 0.0 : numerator / denominator;
  }

  half softLightComponent(half2 source, half2 destination) {
    if (2.0 * source.x <= source.y) {
      return guardedDivide(
        destination.x * destination.x * (source.y - 2.0 * source.x),
        destination.y
      ) + (1.0 - destination.y) * source.x
        + destination.x * (-source.y + 2.0 * source.x + 1.0);
    } else if (4.0 * destination.x <= source.y) {
      half destinationSquared = destination.x * destination.x;
      half destinationCubed = destinationSquared * destination.x;
      half destinationAlphaSquared = destination.y * destination.y;
      half destinationAlphaCubed = destinationAlphaSquared * destination.y;
      return guardedDivide(
        destinationAlphaSquared
          * (source.x - destination.x * (3.0 * source.y - 6.0 * source.x - 1.0))
          + 12.0 * destination.y * destinationSquared * (source.y - 2.0 * source.x)
          - 16.0 * destinationCubed * (source.y - 2.0 * source.x)
          - destinationAlphaCubed * source.x,
        destinationAlphaSquared
      );
    } else {
      return destination.x * (source.y - 2.0 * source.x + 1.0)
        + source.x
        - sqrt(destination.y * destination.x) * (source.y - 2.0 * source.x)
        - destination.y * source.x;
    }
  }

  half4 softLight(half4 source, half4 destination) {
    if (destination.a == 0.0) {
      return source;
    }
    return half4(
      softLightComponent(source.ra, destination.ra),
      softLightComponent(source.ga, destination.ga),
      softLightComponent(source.ba, destination.ba),
      source.a + (1.0 - source.a) * destination.a
    );
  }

  half4 main(float2 coord) {
    half4 blurred = content.eval(coord);
    half4 noiseColor = noise.eval(coord) * noiseAlpha;
    half4 withNoise = softLight(noiseColor, blurred);
    half4 tint = tintColor.rgb1 * tintColor.a;
    return tint + withNoise * (1.0 - tintColor.a);
  }
"""

private val CombinedNoiseTintEffect by lazy(LazyThreadSafetyMode.NONE) {
    createRuntimeEffect(COMBINED_NOISE_TINT_SKSL)
}

@RequiresApi(31)
internal fun createCombinedNoiseTintRenderEffectOrNull(
    context: PlatformContext,
    input: PlatformRenderEffect,
    noiseFactor: Float,
    tintColor: Color,
): PlatformRenderEffect? {
    if (Build.VERSION.SDK_INT < 33) return null
    val noiseShader = context.createNoiseShaderOrNull() ?: return null

    return trace("HazeBlur.combinedNoiseTint") {
        val postProcess = createRuntimeShaderRenderEffect(
            effect = CombinedNoiseTintEffect,
            shaderNames = arrayOf("content"),
            inputs = arrayOf(null),
        ) {
            setChildShader("noise", noiseShader)
            setFloatUniform("noiseAlpha", noiseFactor.coerceIn(0f, 1f))
            setColorUniform("tintColor", Color(tintColor.toArgb()))
        }
        input.then(postProcess)
    }
}

@RequiresApi(31)
internal fun createNoiseEffectOrNull(
    context: PlatformContext,
    noiseFactor: Float,
    mask: Shader?,
): PlatformRenderEffect? {
    val noiseShader = context.createNoiseShaderOrNull() ?: return null
    val noiseAlpha = noiseFactor.coerceIn(0f, 1f)
    val baseNoiseEffect = createShaderRenderEffect(noiseShader)
    val noiseEffect = if (noiseAlpha < 1f) {
        val matrix = ColorMatrix().apply { setScale(1f, 1f, 1f, noiseAlpha) }
        createColorFilterRenderEffect(ColorMatrixColorFilter(matrix), baseNoiseEffect)
    } else {
        baseNoiseEffect
    }

    return if (mask != null) {
        createBlendRenderEffect(
            blendMode = BlendMode.SrcIn,
            background = createShaderRenderEffect(mask),
            foreground = noiseEffect,
        )
    } else {
        noiseEffect
    }
}

internal fun ShaderBrush.createScaledShader(size: Size, scale: ScaleFactor, offset: Offset): Shader {
    val shader = createShader(size)
    if (scale.scaleX == 1f && scale.scaleY == 1f && offset == Offset.Zero) return shader

    if (!isCustomShaderBrush()) {
        return shader.apply {
            setLocalMatrix(
                Matrix().apply {
                    setValues(floatArrayOf(scale.scaleX, 0f, offset.x, 0f, scale.scaleY, offset.y, 0f, 0f, 1f))
                },
            )
        }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        return wrapRuntimeShaderConstruction {
            RuntimeShader(
                """
                  uniform shader source;
                  uniform float2 scale;
                  uniform float2 origin;
                  half4 main(float2 coord) { return source.eval((coord - origin) / scale); }
                """.trimIndent(),
            )
        }.apply {
            setInputShader("source", shader)
            setFloatUniform("scale", scale.scaleX, scale.scaleY)
            setFloatUniform("origin", offset.x, offset.y)
        }
    }
    error("API 31/32 custom shaders require logical output-stage styling")
}

internal fun BlurVisualEffect.constrainInputScaleForBrushes(scale: Float): Float {
    if (Build.VERSION.SDK_INT !in 31..32 || scale == 1f) return scale
    return if (hasCustomShaderBrush()) BLUR_FULL_RESOLUTION_SCALE else scale
}

internal fun BlurVisualEffect.hasCustomShaderBrush(): Boolean =
    mask?.isCustomShaderBrush() == true ||
        (progressive as? HazeProgressive.Brush)?.brush?.isCustomShaderBrush() == true ||
        colorEffects.any { it is TintBrushHazeColorEffect && it.brush.isCustomShaderBrush() }

internal fun Brush.isCustomShaderBrush(): Boolean = this is ShaderBrush &&
    this !is LinearGradient && this !is RadialGradient && this !is SweepGradient

@RequiresApi(31)
internal fun createRenderEffect(
    context: PlatformContext,
    density: Density,
    params: RenderEffectParams,
): PlatformRenderEffect {
    val blurRadius = params.blurRadius * params.scale
    require(blurRadius >= 0.dp) { "blurRadius needs to be equal or greater than 0.dp" }
    val scale = params.captureScale
    val size = Size(
        width = ceil(params.contentSize.width * scale.scaleX),
        height = ceil(params.contentSize.height * scale.scaleY),
    )
    val offset = Offset(params.contentOffset.x * scale.scaleX, params.contentOffset.y * scale.scaleY)

    val blurRadiusPx = params.resolveBlurRadiusPx(density)
    val progressiveBrush = params.progressive?.asBrush()
    val progressiveShader = progressiveBrush?.toShader(params.contentSize, scale)
    val positionedProgressiveShader = if (params.noiseFactor.hasVisibleNoise() || params.colorEffects.isNotEmpty()) {
        if (offset == Offset.Zero) progressiveShader else progressiveBrush?.toShader(params.contentSize, scale, offset)
    } else {
        null
    }

    val input: PlatformRenderEffect? = if (
        params.backgroundColor.isSpecified && params.backgroundColor.alpha > 0f
    ) {
        Brush.linearGradient(listOf(params.backgroundColor, params.backgroundColor))
            .toShader(size)
            ?.let(::createShaderRenderEffect)
            ?.let { background ->
                createBlendRenderEffect(
                    blendMode = BlendMode.SrcOver,
                    background = background,
                    foreground = createOffsetRenderEffect(0f, 0f),
                )
            }
    } else {
        null
    }

    val blur = if (progressiveShader != null && isRuntimeShaderRenderEffectSupported()) {
        val crop = progressiveCaptureCrop(params.contentSize, params.contentOffset, scale, params.captureSize)
        val progressive = createProgressiveBlurRenderEffect(
            blurRadiusPx = blurRadiusPx,
            size = crop.size,
            offset = crop.topLeft,
            mask = progressiveShader,
            maskOrigin = offset,
            repeatEdge = params.scale < 1f,
        )
        input?.then(progressive) ?: progressive
    } else {
        createBlurRenderEffect(
            radiusX = blurRadiusPx,
            radiusY = blurRadiusPx,
            tileMode = params.blurTileMode,
            input = input,
        ) ?: input ?: createOffsetRenderEffect(0f, 0f)
    }

    val combinedNoiseTintEffect = params.combinedNoiseTintColor()?.let { tintColor ->
        try {
            createCombinedNoiseTintRenderEffectOrNull(context, blur, params.noiseFactor, tintColor)
        } catch (failure: RuntimeShaderRenderEffectException) {
            HazeLogger.d(BlurVisualEffect.TAG) { "Combined noise/tint pass unavailable: $failure" }
            null
        }
    }

    val styled = combinedNoiseTintEffect ?: run {
        val noiseEffect = if (params.noiseFactor.hasVisibleNoise()) {
            createNoiseEffectOrNull(
                context = context,
                noiseFactor = params.noiseFactor,
                mask = positionedProgressiveShader,
            )
        } else {
            null
        }
        val blurWithNoise = if (noiseEffect != null) {
            blur.blendForeground(
                foreground = noiseEffect,
                blendMode = BlendMode.Softlight,
                offset = Offset.Zero,
            )
        } else {
            blur
        }

        blurWithNoise.withTints(
            params.colorEffects,
            params.contentSize,
            scale,
            offset,
            params.colorEffectsAlphaModulate,
            positionedProgressiveShader,
        )
    }

    val progressiveMasked = styled
        .withMask(params.progressiveMask, params.contentSize, scale, offset)
        .let { masked ->
            if (params.retainInputWhenMasked && params.progressiveMask != null) {
                createOffsetRenderEffect(0f, 0f).blendForeground(masked, BlendMode.SrcOver)
            } else {
                masked
            }
        }

    return progressiveMasked.withMask(params.mask, params.contentSize, scale, offset)
}

internal fun Float.hasVisibleNoise(): Boolean = this > 0f

internal fun RenderEffectParams.combinedNoiseTintColor(): Color? {
    if (!noiseFactor.hasVisibleNoise() || progressive != null || mask != null || progressiveMask != null) {
        return null
    }
    val tint = colorEffects.singleOrNull() as? TintColorHazeColorEffect ?: return null
    if (tint.blendMode != BlendMode.SrcOver) return null
    return tint.resolveColor(colorEffectsAlphaModulate)
}

@RequiresApi(31)
private fun PlatformRenderEffect.withTints(
    effects: List<HazeColorEffect>,
    size: Size,
    scale: ScaleFactor,
    offset: Offset,
    alphaModulate: Float = 1f,
    mask: Shader? = null,
): PlatformRenderEffect = effects.fastFold(this) { acc, effect ->
    acc.withColorEffect(effect, size, scale, offset, alphaModulate, mask)
}

@RequiresApi(31)
private fun PlatformRenderEffect.withColorEffect(
    effect: HazeColorEffect,
    size: Size,
    scale: ScaleFactor,
    offset: Offset,
    alphaModulate: Float = 1f,
    mask: Shader? = null,
): PlatformRenderEffect = when (effect) {
    is TintBrushHazeColorEffect -> withBrushTint(effect, size, scale, offset, alphaModulate, mask)
    is TintColorHazeColorEffect -> withColorTint(effect, alphaModulate, mask)
    is ColorFilterHazeColorEffect -> withColorFilter(effect, alphaModulate, mask)
}

@RequiresApi(31)
private fun PlatformRenderEffect.withBrushTint(
    effect: TintBrushHazeColorEffect,
    size: Size,
    scale: ScaleFactor,
    offset: Offset,
    alphaModulate: Float,
    mask: Shader?,
): PlatformRenderEffect {
    val tintBrush = effect.brush.toShader(size, scale, offset) ?: return this
    return applyMaskAndBlend(
        baseEffect = createShaderRenderEffect(tintBrush).withAlphaModulate(alphaModulate),
        blendMode = effect.blendMode,
        mask = mask,
    )
}

@RequiresApi(31)
private fun PlatformRenderEffect.withColorTint(
    effect: TintColorHazeColorEffect,
    alphaModulate: Float,
    mask: Shader?,
): PlatformRenderEffect {
    if (effect.blendMode == BlendMode.Dst) return this
    val tintColor = effect.resolveColor(alphaModulate) ?: return this

    val tintArgb = tintColor.toArgb()
    if (mask != null) {
        val maskedTint = createColorFilterRenderEffect(
            colorFilter = createBlendColorFilter(tintArgb, BlendMode.SrcIn),
            input = createShaderRenderEffect(mask),
        )
        return blendForeground(
            foreground = maskedTint,
            blendMode = effect.blendMode,
        )
    }
    if (effect.blendMode == BlendMode.DstIn && (tintArgb ushr 24) == 255) return this
    return createColorFilterRenderEffect(
        colorFilter = createBlendColorFilter(tintArgb, effect.blendMode),
        input = this,
    )
}

internal fun TintColorHazeColorEffect.resolveColor(alphaModulate: Float): Color? {
    val resolved = if (alphaModulate < 1f) color.copy(alpha = color.alpha * alphaModulate) else color
    return resolved.takeIf { it.alpha >= 0.005f }
}

@RequiresApi(31)
private fun PlatformRenderEffect.withColorFilter(
    effect: ColorFilterHazeColorEffect,
    alphaModulate: Float,
    mask: Shader?,
): PlatformRenderEffect {
    val filterEffect = createColorFilterRenderEffect(
        colorFilter = effect.colorFilter.toPlatformColorFilter(),
        input = this,
    ).withAlphaModulate(alphaModulate)

    val maskedFilter = if (mask != null) {
        createBlendRenderEffect(
            blendMode = BlendMode.SrcIn,
            background = createShaderRenderEffect(mask),
            foreground = filterEffect,
        )
    } else {
        filterEffect
    }

    return blendForeground(
        foreground = maskedFilter,
        blendMode = effect.blendMode,
    )
}

@RequiresApi(31)
private fun PlatformRenderEffect.withAlphaModulate(alphaModulate: Float): PlatformRenderEffect {
    if (alphaModulate >= 1f) return this
    return createColorFilterRenderEffect(
        colorFilter = createBlendColorFilter(
            color = Color.Black.copy(alpha = alphaModulate).toArgb(),
            blendMode = BlendMode.DstIn,
        ),
        input = this,
    )
}

@RequiresApi(31)
private fun PlatformRenderEffect.applyMaskAndBlend(
    baseEffect: PlatformRenderEffect,
    blendMode: BlendMode,
    mask: Shader?,
): PlatformRenderEffect {
    val effectWithMask = if (mask != null) {
        createBlendRenderEffect(
            blendMode = BlendMode.SrcIn,
            background = createShaderRenderEffect(mask),
            foreground = baseEffect,
        )
    } else {
        baseEffect
    }
    return blendForeground(foreground = effectWithMask, blendMode = blendMode)
}

private fun PlatformRenderEffect.withMask(
    brush: Brush?,
    size: Size,
    scale: ScaleFactor,
    offset: Offset,
): PlatformRenderEffect {
    val shader = brush?.toShader(size, scale, offset) ?: return this
    return blendForeground(
        foreground = createShaderRenderEffect(shader),
        blendMode = BlendMode.DstIn,
        offset = Offset.Zero,
    )
}

private fun Brush.toShader(
    size: Size,
    scale: ScaleFactor = ScaleFactor(1f, 1f),
    offset: Offset = Offset.Zero,
): Shader? = when (this) {
    is ShaderBrush -> createScaledShader(size, scale, offset)
    is SolidColor -> Brush.linearGradient(listOf(value, value)).toShader(size, scale, offset)
    else -> null
}

internal fun progressiveCaptureCrop(
    contentSize: Size,
    contentOffset: Offset,
    scale: ScaleFactor,
    captureSize: Size,
): Rect {
    val origin = Offset(contentOffset.x * scale.scaleX, contentOffset.y * scale.scaleY)
    val size = Size(contentSize.width * scale.scaleX, contentSize.height * scale.scaleY)
    if (!captureSize.isSpecified) return Rect(origin, Size(ceil(size.width), ceil(size.height)))
    return Rect(
        left = origin.x.coerceIn(0f, captureSize.width),
        top = origin.y.coerceIn(0f, captureSize.height),
        right = ((contentOffset.x + contentSize.width) * scale.scaleX).coerceIn(0f, captureSize.width),
        bottom = ((contentOffset.y + contentSize.height) * scale.scaleY).coerceIn(0f, captureSize.height),
    )
}

internal class RenderEffectParams(
    val blurRadius: Dp,
    val noiseFactor: Float,
    val scale: Float,
    val contentSize: Size,
    val contentOffset: Offset,
    val captureScale: ScaleFactor = ScaleFactor(scale, scale),
    val captureSize: Size = Size.Unspecified,
    val colorEffects: List<HazeColorEffect> = emptyList(),
    val colorEffectsAlphaModulate: Float = 1f,
    val backgroundColor: Color = Color.Transparent,
    val mask: Brush? = null,
    val progressiveMask: Brush? = null,
    val retainInputWhenMasked: Boolean = false,
    val progressive: HazeProgressive? = null,
    val blurTileMode: TileMode,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (
            other is RenderEffectParams &&
                blurRadius == other.blurRadius &&
                noiseFactor == other.noiseFactor &&
                scale == other.scale &&
                contentSize == other.contentSize &&
                contentOffset == other.contentOffset &&
                captureScale == other.captureScale &&
                captureSize == other.captureSize &&
                colorEffects == other.colorEffects &&
                colorEffectsAlphaModulate == other.colorEffectsAlphaModulate &&
                backgroundColor == other.backgroundColor &&
                mask == other.mask &&
                progressiveMask == other.progressiveMask &&
                retainInputWhenMasked == other.retainInputWhenMasked &&
                progressive == other.progressive &&
                blurTileMode == other.blurTileMode
            )

    override fun hashCode(): Int {
        var result = blurRadius.hashCode()
        result = 31 * result + noiseFactor.hashCode()
        result = 31 * result + scale.hashCode()
        result = 31 * result + contentSize.hashCode()
        result = 31 * result + contentOffset.hashCode()
        result = 31 * result + captureScale.hashCode()
        result = 31 * result + captureSize.hashCode()
        result = 31 * result + colorEffects.hashCode()
        result = 31 * result + colorEffectsAlphaModulate.hashCode()
        result = 31 * result + backgroundColor.hashCode()
        result = 31 * result + (mask?.hashCode() ?: 0)
        result = 31 * result + (progressiveMask?.hashCode() ?: 0)
        result = 31 * result + retainInputWhenMasked.hashCode()
        result = 31 * result + (progressive?.hashCode() ?: 0)
        return 31 * result + blurTileMode.hashCode()
    }
}

internal class RenderEffectCacheKey(
    val blurRadiusPx: Float,
    val noiseFactor: Float,
    val scale: Float,
    val contentSize: Size,
    val contentOffset: Offset,
    val captureScale: ScaleFactor,
    val captureSize: Size,
    val colorEffects: List<HazeColorEffect>,
    val colorEffectsAlphaModulate: Float,
    val backgroundColor: Color,
    val mask: Brush?,
    val progressiveMask: Brush?,
    val retainInputWhenMasked: Boolean,
    val progressive: HazeProgressive?,
    val blurTileMode: TileMode,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (
            other is RenderEffectCacheKey &&
                blurRadiusPx == other.blurRadiusPx &&
                noiseFactor == other.noiseFactor &&
                scale == other.scale &&
                contentSize == other.contentSize &&
                contentOffset == other.contentOffset &&
                captureScale == other.captureScale &&
                captureSize == other.captureSize &&
                colorEffects == other.colorEffects &&
                colorEffectsAlphaModulate == other.colorEffectsAlphaModulate &&
                backgroundColor == other.backgroundColor &&
                mask == other.mask &&
                progressiveMask == other.progressiveMask &&
                retainInputWhenMasked == other.retainInputWhenMasked &&
                progressive == other.progressive &&
                blurTileMode == other.blurTileMode
            )

    override fun hashCode(): Int {
        var result = blurRadiusPx.hashCode()
        result = 31 * result + noiseFactor.hashCode()
        result = 31 * result + scale.hashCode()
        result = 31 * result + contentSize.hashCode()
        result = 31 * result + contentOffset.hashCode()
        result = 31 * result + captureScale.hashCode()
        result = 31 * result + captureSize.hashCode()
        result = 31 * result + colorEffects.hashCode()
        result = 31 * result + colorEffectsAlphaModulate.hashCode()
        result = 31 * result + backgroundColor.hashCode()
        result = 31 * result + (mask?.hashCode() ?: 0)
        result = 31 * result + (progressiveMask?.hashCode() ?: 0)
        result = 31 * result + retainInputWhenMasked.hashCode()
        result = 31 * result + (progressive?.hashCode() ?: 0)
        return 31 * result + blurTileMode.hashCode()
    }
}

internal fun RenderEffectParams.resolveBlurRadiusPx(density: Density): Float =
    with(density) { (blurRadius * scale).toPx() }

internal fun RenderEffectParams.renderEffectCacheKey(density: Density): RenderEffectCacheKey {
    val hasBrushTint = colorEffects.any { it is TintBrushHazeColorEffect }
    val hasMask = progressive != null || mask != null || progressiveMask != null
    val usesContentSize = hasMask || hasBrushTint
    val usesContentOffset = hasMask || hasBrushTint
    val usesCaptureScale = progressive != null || mask is ShaderBrush || progressiveMask is ShaderBrush ||
        colorEffects.any { it is TintBrushHazeColorEffect && it.brush is ShaderBrush }

    return RenderEffectCacheKey(
        blurRadiusPx = resolveBlurRadiusPx(density),
        noiseFactor = if (noiseFactor.hasVisibleNoise()) noiseFactor else 0f,
        scale = scale,
        contentSize = if (usesContentSize) contentSize else Size.Zero,
        contentOffset = if (usesContentOffset) contentOffset else Offset.Zero,
        captureScale = if (usesCaptureScale) captureScale else ScaleFactor(1f, 1f),
        captureSize = if (progressive != null) captureSize else Size.Unspecified,
        colorEffects = colorEffects,
        colorEffectsAlphaModulate = colorEffectsAlphaModulate,
        backgroundColor = backgroundColor,
        mask = mask,
        progressiveMask = progressiveMask,
        retainInputWhenMasked = retainInputWhenMasked,
        progressive = progressive,
        blurTileMode = blurTileMode,
    )
}

@RequiresApi(31)
internal fun BlurVisualEffect.getOrCreateRenderEffect(
    context: HazeEffectRuntimeDrawScope,
    inputScale: Float = resolveInputScaleFactor(),
    captureScale: ScaleFactor = ScaleFactor(inputScale, inputScale),
    blurRadius: Dp = this.blurRadius.takeOrElse { 0.dp },
    noiseFactor: Float = this.noiseFactor,
    colorEffects: List<HazeColorEffect> = this.colorEffects,
    colorEffectsAlphaModulate: Float = 1f,
    backgroundColor: Color = Color.Transparent,
    contentSize: Size = context.size,
    contentOffset: Offset = context.layerOffset,
    captureSize: Size = Size.Unspecified,
    mask: Brush? = this.mask,
    progressiveMask: Brush? = null,
    retainInputWhenMasked: Boolean = false,
    progressive: HazeProgressive? = null,
    blurTileMode: TileMode = calculateBlurTileMode(),
    slot: BlurRenderEffectSlot? = null,
): PlatformRenderEffect {
    val densityScale = context.requireDensity().density
    slot?.lookup(
        generation = renderEffectGeneration,
        densityScale = densityScale,
        blurRadius = blurRadius,
        noiseFactor = noiseFactor,
        scale = inputScale,
        captureScale = captureScale,
        captureSize = captureSize,
        colorEffects = colorEffects,
        colorEffectsAlphaModulate = colorEffectsAlphaModulate,
        backgroundColor = backgroundColor,
        contentSize = contentSize,
        contentOffset = contentOffset,
        mask = mask,
        progressiveMask = progressiveMask,
        retainInputWhenMasked = retainInputWhenMasked,
        progressive = progressive,
        blurTileMode = blurTileMode,
    )?.let { return it }

    return trace("HazeEffectNode-getOrCreateRenderEffect") {
        val params = RenderEffectParams(
            blurRadius = blurRadius,
            noiseFactor = noiseFactor,
            scale = inputScale,
            captureScale = captureScale,
            captureSize = captureSize,
            colorEffects = colorEffects,
            colorEffectsAlphaModulate = colorEffectsAlphaModulate,
            backgroundColor = backgroundColor,
            contentSize = contentSize,
            contentOffset = contentOffset,
            mask = mask,
            progressiveMask = progressiveMask,
            retainInputWhenMasked = retainInputWhenMasked,
            progressive = progressive,
            blurTileMode = blurTileMode,
        )
        val density = context.requireDensity()
        val cacheKey = params.renderEffectCacheKey(density)
        val cached = renderEffectCache.get(cacheKey)
        val resolved = cached ?: createRenderEffect(
            context = context.requirePlatformContext(),
            density = density,
            params = params,
        ).also { created ->
            renderEffectCache.put(cacheKey, created)
        }
        slot?.store(renderEffectGeneration, densityScale, params, resolved)
        resolved
    }
}

private fun Dp.takeOrElse(block: () -> Dp): Dp = if (isSpecified) this else block()
