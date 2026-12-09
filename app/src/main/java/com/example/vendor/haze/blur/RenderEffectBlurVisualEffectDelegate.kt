// Copyright 2025, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// RenderEffect-backed blur delegate with API 31/32 fallback and safe optional noise shader.

@file:OptIn(InternalHazeApi::class, ExperimentalHazeApi::class)

package com.example.vendor.haze.blur

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.example.vendor.haze.ExperimentalHazeApi
import com.example.vendor.haze.HazeEffectInputSnapshot
import com.example.vendor.haze.HazeEffectLifecycleScope
import com.example.vendor.haze.HazeEffectRuntimeDrawScope
import com.example.vendor.haze.HazeLogger
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.InternalHazeApi
import com.example.vendor.haze.RuntimeShaderRenderEffectException
import com.example.vendor.haze.TrimMemoryLevel
import com.example.vendor.haze.createScaledContentLayer
import com.example.vendor.haze.drawScaledContent
import com.example.vendor.haze.scaledContentScale
import kotlin.math.ceil
import kotlin.math.hypot

@RequiresApi(31)
internal class RenderEffectBlurVisualEffectDelegate(
    val blurVisualEffect: BlurVisualEffect,
) : BlurVisualEffect.Delegate {

    internal val effectSlot: BlurRenderEffectSlot = BlurRenderEffectSlot()
    private val bands = mutableListOf<Band>()
    internal val bandMasks = BandMasks()
    internal val logicalLayer = RetainedGraphicsLayer()
    internal val logicalSlot = BlurRenderEffectSlot()
    internal var logicalPathActive = false
    internal var runtimeShaderFallback = false
    internal var scaledContentLayer: GraphicsLayer? = null
        private set
    private var lastScaledLayerSize: Size? = null
    private var graphicsContext: GraphicsContext? = null
    private var retainedOutputAvailable: Boolean = false
    private var inputCaptureKey: InputCaptureKey? = null

    override fun DrawScope.draw(context: HazeEffectRuntimeDrawScope) {
        if (blurVisualEffect.alpha == 0f) return

        val scaleFactor = blurVisualEffect.resolveInputScaleFactor()
        val currentScaledSize = (context.layerSize * scaleFactor).roundToIntSize().let {
            Size(it.width.toFloat(), it.height.toFloat())
        }
        if (blurVisualEffect.progressive != null && currentScaledSize.minDimension > 0f && progressiveCaptureCrop(
                context.size,
                context.layerOffset,
                scaledContentScale(context.layerSize, scaleFactor),
                currentScaledSize,
            ).isEmpty
        ) {
            clearRetainedOutput()
            return
        }
        val hasDrawableSourceLayers = context.hasDrawableInput

        if (!hasDrawableSourceLayers) {
            val retainedLayer = scaledContentLayer
                ?.takeUnless {
                    if (it.isReleased) {
                        inputCaptureKey = null
                        retainedOutputAvailable = false
                        true
                    } else {
                        false
                    }
                }
                ?.takeIf { retainedOutputAvailable }
                ?: return

            if (lastScaledLayerSize != currentScaledSize) {
                retainedOutputAvailable = false
                return
            }

            drawRetainedLayer(retainedLayer, context, scaleFactor)
            return
        }

        val currentCaptureKey = InputCaptureKey(
            inputSnapshot = context.inputSnapshot,
            scaleFactor = scaleFactor,
            scaledLayerSize = currentScaledSize,
            captureScale = scaledContentScale(context.layerSize, scaleFactor),
            layerOffset = context.layerOffset,
            backgroundColor = blurVisualEffect.backgroundColor,
        )

        if (scaledContentLayer == null || scaledContentLayer!!.isReleased) {
            graphicsContext = context.requireGraphicsContext()
            scaledContentLayer = graphicsContext!!.createGraphicsLayer()
            lastScaledLayerSize = currentScaledSize
            retainedOutputAvailable = false
            inputCaptureKey = null
        } else if (lastScaledLayerSize != currentScaledSize) {
            lastScaledLayerSize = currentScaledSize
            retainedOutputAvailable = false
            inputCaptureKey = null
        }

        val layer = scaledContentLayer!!
        val resultLayer = if (inputCaptureKey == currentCaptureKey) {
            layer
        } else {
            blurVisualEffect.invalidateRenderEffectOnInputChange()
            createScaledContentLayer(
                context = context,
                scaleFactor = scaleFactor,
                layerSize = context.layerSize,
                backgroundColor = blurVisualEffect.backgroundColor,
                existingLayer = layer,
                fillCapture = true,
            )?.also {
                inputCaptureKey = currentCaptureKey
            } ?: return
        }

        retainedOutputAvailable = true
        drawRetainedLayer(resultLayer, context, scaleFactor)
    }

    private fun DrawScope.drawRetainedLayer(
        layer: GraphicsLayer,
        context: HazeEffectRuntimeDrawScope,
        scaleFactor: Float,
    ) {
        try {
            drawRetainedLayerOnce(layer, context, scaleFactor)
        } catch (failure: RuntimeShaderRenderEffectException) {
            if (runtimeShaderFallback) throw failure
            runtimeShaderFallback = true
            HazeLogger.d(TAG) { "Runtime shader rendering failed; using API 31/32 path: $failure" }
            effectSlot.reset()
            drawRetainedLayerOnce(layer, context, scaleFactor)
        }
    }

    private fun DrawScope.drawRetainedLayerOnce(
        layer: GraphicsLayer,
        context: HazeEffectRuntimeDrawScope,
        scaleFactor: Float,
    ) {
        val clip = blurVisualEffect.shouldClipToNodeBounds()
        layer.clip = clip
        if (drawLogicalCustomStyle(this, layer, context, scaleFactor)) return
        if (logicalPathActive) {
            logicalPathActive = false
            logicalLayer.release()
            logicalSlot.reset()
            effectSlot.reset()
        }
        drawScaledContent(
            offset = -context.layerOffset,
            captureScale = scaledContentScale(context.layerSize, scaleFactor),
            clip = clip,
        ) {
            val p = blurVisualEffect.progressive
            if (p != null) {
                drawProgressiveEffect(
                    drawScope = this,
                    progressive = p,
                    contentLayer = layer,
                    context = context,
                    inputScale = scaleFactor,
                )
            } else {
                trimBandSlots(0)
                effectSlot.apply(
                    layer,
                    blurVisualEffect.getOrCreateRenderEffect(
                        context = context,
                        inputScale = scaleFactor,
                        captureScale = scaledContentScale(context.layerSize, scaleFactor),
                        captureSize = layer.size.toSize(),
                        slot = effectSlot,
                    ),
                )
                layer.alpha = blurVisualEffect.alpha
                drawLayer(layer)
            }
        }
    }

    override fun canDrawRetainedOutput(): Boolean =
        retainedOutputAvailable && scaledContentLayer?.isReleased == false

    override fun clearRetainedOutput() = releaseRetainedResources()

    override fun invalidateRetainedOutput() {
        retainedOutputAvailable = false
        inputCaptureKey = null
    }

    override fun detach() {
        releaseRetainedResources()
        runtimeShaderFallback = false
    }

    override fun onTrimMemory(context: HazeEffectLifecycleScope, level: TrimMemoryLevel) {
        if (level.severity >= TrimMemoryLevel.MODERATE.severity) {
            releaseRetainedResources()
            context.invalidateDraw()
        }
    }

    private fun releaseRetainedResources() {
        scaledContentLayer?.let { layer ->
            graphicsContext?.releaseGraphicsLayer(layer)
        }
        scaledContentLayer = null
        lastScaledLayerSize = null
        effectSlot.reset()
        logicalSlot.reset()
        logicalLayer.release()
        logicalPathActive = false
        trimBandSlots(0)
        graphicsContext = null
        retainedOutputAvailable = false
        inputCaptureKey = null
    }

    internal fun bandSlot(index: Int): BlurRenderEffectSlot = band(index).slot
    internal fun bandLayer(index: Int): RetainedGraphicsLayer = band(index).layer

    private fun band(index: Int): Band {
        while (bands.size <= index) bands += Band(BlurRenderEffectSlot())
        return bands[index]
    }

    internal fun trimBandSlots(count: Int) {
        while (bands.size > count) {
            bands.removeAt(bands.lastIndex).let {
                it.slot.reset()
                it.layer.release()
            }
        }
        if (count == 0) bandMasks.clear()
    }

    private fun drawProgressiveEffect(
        drawScope: DrawScope,
        progressive: HazeProgressive,
        contentLayer: GraphicsLayer,
        context: HazeEffectRuntimeDrawScope,
        inputScale: Float,
    ) {
        if (Build.VERSION.SDK_INT >= 33 && !runtimeShaderFallback) {
            trimBandSlots(0)
            with(drawScope) {
                effectSlot.apply(
                    contentLayer,
                    blurVisualEffect.getOrCreateRenderEffect(
                        context = context,
                        inputScale = inputScale,
                        captureScale = scaledContentScale(context.layerSize, inputScale),
                        captureSize = contentLayer.size.toSize(),
                        progressive = progressive,
                        slot = effectSlot,
                    ),
                )
                contentLayer.alpha = blurVisualEffect.alpha
                drawLayer(contentLayer)
            }
        } else if (
            progressive is HazeProgressive.LinearGradient &&
            shouldDrawProgressiveWithLayers(progressive, inputScale)
        ) {
            drawLinearGradientProgressiveEffectUsingLayers(
                drawScope = drawScope,
                progressive = progressive,
                contentLayer = contentLayer,
                context = context,
                inputScale = inputScale,
            )
        } else {
            trimBandSlots(0)
            with(drawScope) {
                effectSlot.apply(
                    contentLayer,
                    blurVisualEffect.getOrCreateRenderEffect(
                        context = context,
                        inputScale = inputScale,
                        captureScale = scaledContentScale(context.layerSize, inputScale),
                        captureSize = contentLayer.size.toSize(),
                        progressiveMask = checkNotNull(blurVisualEffect.progressiveBrush),
                        retainInputWhenMasked = progressive is HazeProgressive.LinearGradient,
                        slot = effectSlot,
                    ),
                )
                contentLayer.alpha = blurVisualEffect.alpha
                drawLayer(contentLayer)
            }
        }
    }

    private fun drawLinearGradientProgressiveEffectUsingLayers(
        drawScope: DrawScope,
        progressive: HazeProgressive.LinearGradient,
        contentLayer: GraphicsLayer,
        context: HazeEffectRuntimeDrawScope,
        inputScale: Float,
    ) = with(drawScope) {
        effectSlot.apply(contentLayer, null)
        contentLayer.alpha = 1f

        val colorEffects = blurVisualEffect.colorEffects
        val noiseFactor = blurVisualEffect.noiseFactor
        val blurRadius = blurVisualEffect.blurRadius.takeOrElse { 0.dp }
        val userMask = blurVisualEffect.mask
        val alpha = blurVisualEffect.alpha
        val layerSize = contentLayer.size.toSize()
        val compositeLayer = userMask != null || alpha < 1f
        if (compositeLayer) {
            PaintPool.usePaint { paint ->
                paint.alpha = alpha
                drawContext.canvas.saveLayer(Rect(Offset.Zero, layerSize), paint)
            }
        }
        try {
            var band = 0
            drawProgressiveWithMultipleLayers(progressive, masks = bandMasks) { mask, intensity ->
                val index = band++
                val slot = bandSlot(index)
                val layer = bandLayer(index).acquire(context.requireGraphicsContext())
                layer.record(contentLayer.size) { drawLayer(contentLayer) }

                slot.apply(
                    layer,
                    blurVisualEffect.getOrCreateRenderEffect(
                        context = context,
                        inputScale = inputScale,
                        captureScale = scaledContentScale(context.layerSize, inputScale),
                        captureSize = contentLayer.size.toSize(),
                        blurRadius = blurRadius * intensity,
                        noiseFactor = noiseFactor * intensity,
                        colorEffects = colorEffects,
                        colorEffectsAlphaModulate = intensity,
                        mask = mask,
                        slot = slot,
                    ),
                )
                layer.alpha = 1f
                drawLayer(layer)
            }
            trimBandSlots(band)

            if (userMask != null) {
                val captureScale = scaledContentScale(context.layerSize, inputScale)
                val offset = Offset(context.layerOffset.x * captureScale.scaleX, context.layerOffset.y * captureScale.scaleY)
                withTransform({
                    translate(offset.x, offset.y)
                    scale(captureScale.scaleX, captureScale.scaleY, pivot = Offset.Zero)
                }) {
                    PaintPool.usePaint { paint ->
                        userMask.applyTo(context.size, paint, 1f)
                        paint.blendMode = BlendMode.DstIn
                        drawContext.canvas.drawRect(
                            Rect(
                                left = -offset.x / captureScale.scaleX,
                                top = -offset.y / captureScale.scaleY,
                                right = (layerSize.width - offset.x) / captureScale.scaleX,
                                bottom = (layerSize.height - offset.y) / captureScale.scaleY,
                            ),
                            paint,
                        )
                    }
                }
            }
        } finally {
            if (compositeLayer) drawContext.canvas.restore()
        }
    }

    private fun drawLogicalCustomStyle(
        drawScope: DrawScope,
        contentLayer: GraphicsLayer,
        context: HazeEffectRuntimeDrawScope,
        inputScale: Float,
    ): Boolean {
        if (Build.VERSION.SDK_INT !in 31..32 && !runtimeShaderFallback) return false
        val effect = blurVisualEffect
        if (!effect.hasCustomShaderBrush()) return false

        if (!logicalPathActive) {
            effectSlot.apply(contentLayer, null)
            effectSlot.reset()
            logicalPathActive = true
        }
        contentLayer.alpha = 1f
        val captureScale = scaledContentScale(context.layerSize, inputScale)
        val offset = context.layerOffset
        val expandedSize = context.layerSize
        val bounds = Rect(-offset, expandedSize)
        val clip = effect.shouldClipToNodeBounds()

        fun DrawScope.present(layer: GraphicsLayer) {
            drawScaledContent(offset = -offset, captureScale = captureScale, clip = false) { drawLayer(layer) }
        }

        fun DrawScope.prepare(layer: GraphicsLayer, slot: BlurRenderEffectSlot, intensity: Float) {
            layer.record(contentLayer.size) { drawLayer(contentLayer) }
            layer.alpha = 1f
            layer.clip = false
            slot.apply(
                layer,
                effect.getOrCreateRenderEffect(
                    context = context,
                    inputScale = inputScale,
                    captureScale = captureScale,
                    captureSize = contentLayer.size.toSize(),
                    blurRadius = effect.blurRadius.takeOrElse { 0.dp } * intensity,
                    noiseFactor = 0f,
                    colorEffects = emptyList(),
                    mask = null,
                    progressiveMask = null,
                    progressive = null,
                    slot = slot,
                ),
            )
        }

        fun DrawScope.drawLogicalRect(brush: Brush, alpha: Float, blendMode: BlendMode) {
            if (brush is ShaderBrush && context.size.isEmpty()) return
            brush.applyTo(context.size, LogicalRectPaint, alpha)
            LogicalRectPaint.blendMode = blendMode
            drawContext.canvas.drawRect(bounds, LogicalRectPaint)
            LogicalRectPaint.shader = null
        }

        fun DrawScope.mask(brush: Brush) = drawLogicalRect(brush, 1f, BlendMode.DstIn)

        fun DrawScope.style(layer: GraphicsLayer, intensity: Float) {
            val effects = effect.colorEffects
            val canvas = drawContext.canvas

            fun DrawScope.drawStack(count: Int) {
                if (count == 0) {
                    present(layer)
                    val noiseFactor = effect.noiseFactor * intensity
                    if (noiseFactor.hasVisibleNoise()) {
                        val noiseShader = LogicalNoiseShaders.getOrNull(context.requirePlatformContext())
                        if (noiseShader != null) {
                            PaintPool.usePaint { paint ->
                                paint.blendMode = BlendMode.Softlight
                                canvas.withSaveLayer(bounds, paint) {
                                    val noise = ShaderBrush(noiseShader)
                                    translate(-offset.x, -offset.y) {
                                        drawRect(brush = noise, size = expandedSize, alpha = noiseFactor.coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                    }
                    return
                }
                drawStack(count - 1)
                when (val colorEffect = effects[count - 1]) {
                    is TintBrushHazeColorEffect ->
                        drawLogicalRect(colorEffect.brush, intensity.coerceIn(0f, 1f), colorEffect.blendMode)
                    is TintColorHazeColorEffect -> {
                        colorEffect.resolveColor(intensity)?.let { color ->
                            drawRect(color, topLeft = -offset, size = expandedSize, blendMode = colorEffect.blendMode)
                        }
                    }
                    is ColorFilterHazeColorEffect -> PaintPool.usePaint { blend ->
                        blend.blendMode = colorEffect.blendMode
                        blend.alpha = intensity
                        canvas.withSaveLayer(bounds, blend) {
                            PaintPool.usePaint { filter ->
                                filter.colorFilter = colorEffect.colorFilter
                                canvas.withSaveLayer(bounds, filter) { drawStack(count - 1) }
                            }
                        }
                    }
                }
            }
            drawStack(effects.size)
        }

        fun DrawScope.drawOutput() {
            val canvas = drawContext.canvas
            PaintPool.usePaint { alpha ->
                alpha.alpha = effect.alpha
                canvas.withSaveLayer(bounds, alpha) {
                    val progressive = effect.progressive
                    if (progressive is HazeProgressive.LinearGradient && shouldDrawProgressiveWithLayers(progressive, inputScale)) {
                        logicalSlot.reset()
                        logicalLayer.release()
                        var band = 0
                        drawProgressiveWithMultipleLayers(progressive, masks = bandMasks) { bandMask, intensity ->
                            val index = band++
                            val layer = bandLayer(index).acquire(context.requireGraphicsContext())
                            prepare(layer, bandSlot(index), intensity)
                            canvas.withSaveLayer(bounds, LogicalLayerPaint) {
                                style(layer, intensity)
                                mask(bandMask)
                            }
                        }
                        trimBandSlots(band)
                    } else {
                        trimBandSlots(0)
                        val layer = logicalLayer.acquire(context.requireGraphicsContext())
                        prepare(layer, logicalSlot, 1f)
                        if (progressive is HazeProgressive.LinearGradient) present(contentLayer)
                        if (progressive != null) {
                            canvas.withSaveLayer(bounds, LogicalLayerPaint) {
                                style(layer, 1f)
                                effect.progressiveBrush?.let { mask(it) }
                            }
                        } else {
                            style(layer, 1f)
                        }
                    }
                    effect.mask?.let { mask(it) }
                }
            }
        }

        with(drawScope) {
            if (clip) clipRect { drawOutput() } else drawOutput()
        }
        return true
    }

    private class Band(val slot: BlurRenderEffectSlot) {
        val layer = RetainedGraphicsLayer()
    }

    private class InputCaptureKey(
        val inputSnapshot: HazeEffectInputSnapshot?,
        val scaleFactor: Float,
        val scaledLayerSize: Size,
        val captureScale: ScaleFactor,
        val layerOffset: Offset,
        val backgroundColor: Color,
    ) {
        override fun equals(other: Any?): Boolean =
            this === other || (
                other is InputCaptureKey &&
                    inputSnapshot == other.inputSnapshot &&
                    scaleFactor == other.scaleFactor &&
                    scaledLayerSize == other.scaledLayerSize &&
                    captureScale == other.captureScale &&
                    layerOffset == other.layerOffset &&
                    backgroundColor == other.backgroundColor
                )

        override fun hashCode(): Int {
            var result = inputSnapshot?.hashCode() ?: 0
            result = 31 * result + scaleFactor.hashCode()
            result = 31 * result + scaledLayerSize.hashCode()
            result = 31 * result + captureScale.hashCode()
            result = 31 * result + layerOffset.hashCode()
            return 31 * result + backgroundColor.hashCode()
        }
    }

    companion object {
        const val TAG = "RenderEffectBlurDelegate"
    }
}

private val LogicalLayerPaint = Paint()
private val LogicalRectPaint = Paint()
private val LogicalNoiseShaders = NoiseShaderCache()

internal class BandMasks {
    private var start: Offset = Offset.Unspecified
    private var end: Offset = Offset.Unspecified
    private var steps: Int = -1
    private var masks: Array<Brush?> = emptyArray()

    fun maskFor(progressive: HazeProgressive.LinearGradient, steps: Int, index: Int): Brush {
        if (steps != this.steps || progressive.start != start || progressive.end != end) {
            this.steps = steps
            start = progressive.start
            end = progressive.end
            masks = arrayOfNulls(steps + 1)
        }
        return masks[index] ?: bandMask(progressive, steps, index).also {
            masks[index] = it
        }
    }

    fun clear() {
        steps = -1
        masks = emptyArray()
    }
}

private fun bandMask(
    progressive: HazeProgressive.LinearGradient,
    steps: Int,
    index: Int,
): Brush = Brush.linearGradient(
    (index - 2f) / steps to Color.Transparent,
    (index - 1f) / steps to Color.Black,
    (index + 0f) / steps to Color.Black,
    (index + 1f) / steps to Color.Transparent,
    start = progressive.start,
    end = progressive.end,
)

internal fun shouldDrawProgressiveWithLayers(
    progressive: HazeProgressive,
    inputScale: Float,
): Boolean = progressive is HazeProgressive.LinearGradient &&
    inputScale == BLUR_FULL_RESOLUTION_SCALE

internal fun DrawScope.drawProgressiveWithMultipleLayers(
    progressive: HazeProgressive.LinearGradient,
    stepHeight: Dp = 64.dp,
    masks: BandMasks? = null,
    block: (mask: Brush, intensity: Float) -> Unit,
) {
    val stepHeightPx = with(drawContext.density) { stepHeight.toPx() }
    val length = calculateLength(progressive.start, progressive.end, size)
    require(length.isFinite() && length >= 0f) { "Gradient length must be finite and nonnegative" }
    require(stepHeightPx.isFinite() && stepHeightPx > 0f) { "Step height must be finite and positive" }
    val derivedSteps = ceil(length / stepHeightPx)
    val steps = derivedSteps.toInt().coerceAtLeast(2)

    val seq = when {
        progressive.endIntensity >= progressive.startIntensity -> 0..steps
        else -> steps downTo 0
    }

    for (i in seq) {
        val fraction = i / steps.toFloat()
        val intensity = lerp(
            progressive.startIntensity,
            progressive.endIntensity,
            progressive.easing.transform(fraction),
        ).coerceIn(0f, 1f)

        val mask = masks?.maskFor(progressive, steps, i) ?: bandMask(progressive, steps, i)
        block(mask, intensity)
    }
}

private fun calculateLength(start: Offset, end: Offset, size: Size): Float {
    val startX = if (start.x == Float.POSITIVE_INFINITY) size.width else start.x
    val startY = if (start.y == Float.POSITIVE_INFINITY) size.height else start.y
    val endX = (if (end.x == Float.POSITIVE_INFINITY) size.width else end.x).coerceAtMost(size.width)
    val endY = (if (end.y == Float.POSITIVE_INFINITY) size.height else end.y).coerceAtMost(size.height)
    return hypot(endX - startX, endY - startY)
}
