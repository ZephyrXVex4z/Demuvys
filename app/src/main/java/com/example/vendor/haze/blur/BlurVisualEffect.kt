// Copyright 2025, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// uses android.util.LruCache, Paint.asFrameworkPaint(), and Scrim fallback on API < 31 / software canvases (no RenderScript).

@file:OptIn(InternalHazeApi::class, ExperimentalHazeApi::class)

package com.example.vendor.haze.blur

import android.graphics.Paint as FrameworkPaint
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Stable
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.takeOrElse
import com.example.vendor.haze.ExperimentalHazeApi
import com.example.vendor.haze.HazeEffectDrawScope
import com.example.vendor.haze.HazeEffectLayoutScope
import com.example.vendor.haze.HazeEffectLifecycleScope
import com.example.vendor.haze.HazeEffectRenderer
import com.example.vendor.haze.HazeEffectRendererDrawHooks
import com.example.vendor.haze.HazeEffectRendererLifecycle
import com.example.vendor.haze.HazeEffectRendererRetainedOutput
import com.example.vendor.haze.HazeEffectRuntimeDrawScope
import com.example.vendor.haze.HazeLogger
import com.example.vendor.haze.HazePerformanceMode
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.HazeSampling
import com.example.vendor.haze.InternalHazeApi
import com.example.vendor.haze.LocalHazePerformanceMode
import com.example.vendor.haze.PlatformRenderEffect
import com.example.vendor.haze.TrimMemoryLevel
import com.example.vendor.haze.asBrush
import com.example.vendor.haze.asComposeRenderEffect
import com.example.vendor.haze.translate
import kotlin.math.sqrt

internal const val BLUR_FULL_RESOLUTION_SCALE = 1f
private const val MIN_FIXED_PIXEL_FRACTION = 0.25f
private const val MAX_FIXED_PIXEL_FRACTION = 1f

internal fun HazePerformanceMode.resolveBlurInputScale(): Float = when (this) {
    is HazePerformanceMode.Fixed ->
        sqrt(MIN_FIXED_PIXEL_FRACTION + (MAX_FIXED_PIXEL_FRACTION - MIN_FIXED_PIXEL_FRACTION) * qualityFraction)
}

@Stable
internal class BlurVisualEffect(
    private val progressiveBrushFactory: (HazeProgressive) -> Brush = { it.asBrush() },
) : HazeEffectRenderer<BlurConfiguration>,
    HazeEffectRendererLifecycle<BlurConfiguration>,
    HazeEffectRendererDrawHooks<BlurConfiguration>,
    HazeEffectRendererRetainedOutput {

    private var isAttached: Boolean = false
    private var lifecycleScope: HazeEffectLifecycleScope? = null
    internal var needsDelegateSelection: Boolean = true
        private set

    internal var selectedForHardwareCanvas: Boolean? = null
    private var needsLayerBoundsInvalidation: Boolean = false
    internal val renderEffectCache = LruCache<RenderEffectCacheKey, PlatformRenderEffect>(50)
    internal var renderEffectGeneration: Int = 0
    private var progressiveBrushMemo: Brush? = null

    internal var styleChanged: Boolean = false
        private set

    private var resolvedStyle: ResolvedHazeBlurStyle =
        resolveHazeBlurStyle(HazeBlurStyle, HazeBlurStyle)

    internal var delegate: Delegate = ScrimBlurVisualEffectDelegate(this)
        set(value) {
            if (value != field) {
                if (isAttached) {
                    value.attach()
                    field.detach()
                }
                field = value
            }
        }

    override fun attach(scope: HazeEffectLifecycleScope) {
        if (!isAttached) {
            isAttached = true
            lifecycleScope = scope
            delegate.attach()
        }
    }

    override fun detach() {
        if (isAttached) {
            isAttached = false
            delegate.detach()
            clearRenderEffectCache()
            lifecycleScope = null
        }
    }

    override fun update(
        scope: HazeEffectLifecycleScope,
        style: BlurConfiguration,
        sampling: HazeSampling,
    ) {
        this.style = style.style
        val resolvedPerformanceMode = style.performanceMode ?: scope.currentValueOf(LocalHazePerformanceMode)
        if (performanceMode != resolvedPerformanceMode) {
            performanceMode = resolvedPerformanceMode
            scope.invalidateDraw()
        }
        compositionLocalStyle = scope.currentValueOf(LocalHazeBlurStyle)
        resolveStyle()
        if (styleChanged) {
            needsDelegateSelection = true
            if (needsLayerBoundsInvalidation) {
                needsLayerBoundsInvalidation = false
                scope.invalidateLayerBounds()
            } else {
                scope.invalidateDraw()
            }
        }
    }

    override fun HazeEffectRuntimeDrawScope.prepareDraw(style: BlurConfiguration) {
        with(this as DrawScope) {
            selectDelegateForDraw(this@prepareDraw)
        }
    }

    override fun shouldPrepareDraw(style: BlurConfiguration): Boolean {
        if (alpha != 0f) return true
        styleChanged = false
        return false
    }

    override fun HazeEffectDrawScope.draw(style: BlurConfiguration) {
        val runtimeScope = this as HazeEffectRuntimeDrawScope
        try {
            with(runtimeScope as DrawScope) {
                selectDelegateForDraw(runtimeScope)
                with(delegate) { draw(runtimeScope) }
            }
        } finally {
            styleChanged = false
        }
    }

    override fun shouldDrawContentBehind(): Boolean = delegate.drawsContentBehind

    override fun onTrimMemory(level: TrimMemoryLevel) {
        lifecycleScope?.let { delegate.onTrimMemory(it, level) }
        clearRenderEffectCache()
    }

    override fun canDrawRetainedOutput(): Boolean = delegate.canDrawRetainedOutput()
    override fun shouldDrawRetainedOutput(): Boolean = delegate.shouldDrawRetainedOutput()
    override fun clearRetainedOutput() = delegate.clearRetainedOutput()
    override fun invalidateRetainedOutput() = delegate.invalidateRetainedOutput()
    override fun shouldClipToNodeBounds(): Boolean = resolvedStyle.blurredEdgeTreatment.shape != null
    override fun dispose() = detach()

    private fun DrawScope.selectDelegateForDraw(context: HazeEffectRuntimeDrawScope) {
        delegate = updateDelegate(this)
        needsDelegateSelection = false
    }

    private fun updateDelegate(drawScope: DrawScope): Delegate {
        val isHardwareAccelerated = drawScope.drawContext.canvas.nativeCanvas.isHardwareAccelerated
        if (!needsDelegateSelection && selectedForHardwareCanvas == isHardwareAccelerated) return delegate
        selectedForHardwareCanvas = isHardwareAccelerated

        val canUseRenderEffect = Build.VERSION.SDK_INT >= 31 && isHardwareAccelerated
        if (blurEnabled && canUseRenderEffect) {
            return (delegate as? RenderEffectBlurVisualEffectDelegate)
                ?: RenderEffectBlurVisualEffectDelegate(this)
        }

        return (delegate as? ScrimBlurVisualEffectDelegate)
            ?: ScrimBlurVisualEffectDelegate(this)
    }

    internal val blurEnabled: Boolean get() = resolvedStyle.blurEnabled
    internal val blurRadius: Dp get() = resolvedStyle.blurRadius
    internal val noiseFactor: Float get() = resolvedStyle.noiseFactor
    internal val mask: Brush? get() = resolvedStyle.mask
    internal val backgroundColor: Color get() = resolvedStyle.backgroundColor
    internal val colorEffects: List<HazeColorEffect> get() = resolvedStyle.colorEffects
    internal val fallbackTint: HazeColorEffect? get() = resolvedStyle.fallbackColorEffect
    internal val alpha: Float get() = resolvedStyle.alpha
    internal val progressive: HazeProgressive? get() = resolvedStyle.progressive
    internal val blurredEdgeTreatment: BlurredEdgeTreatment get() = resolvedStyle.blurredEdgeTreatment

    internal val progressiveBrush: Brush?
        get() {
            val progressive = progressive ?: return null
            return progressiveBrushMemo ?: progressiveBrushFactory(progressive).also {
                progressiveBrushMemo = it
            }
        }

    internal fun resolveInputScaleFactor(): Float =
        constrainInputScaleForBrushes(performanceMode.resolveBlurInputScale())

    private var compositionLocalStyle: HazeBlurStyle = HazeBlurStyle
    private var style: HazeBlurStyle = HazeBlurStyle
    internal var performanceMode: HazePerformanceMode = HazePerformanceMode.Default
        private set

    private fun resolveStyle() {
        val previous = resolvedStyle
        val next = resolveHazeBlurStyle(compositionLocalStyle, style)
        if (previous != next) {
            resolvedStyle = next
            onResolvedStyleChanged(previous, next)
        }
    }

    override fun shouldPreferClipToInputBounds(): Boolean =
        backgroundColor.alpha > 0f && backgroundColor.alpha < 0.9f

    override fun HazeEffectLayoutScope.calculateLayerBounds(style: BlurConfiguration): Rect {
        val blurRadiusPx = blurRadius.toPx()
        return if (blurRadiusPx >= 1f) modifierBounds.inflate(blurRadiusPx) else modifierBounds
    }

    private fun onResolvedStyleChanged(
        old: ResolvedHazeBlurStyle,
        new: ResolvedHazeBlurStyle,
    ) {
        styleChanged = true
        if (old.progressive != new.progressive) {
            progressiveBrushMemo = null
        }
        if (
            old.blurRadius != new.blurRadius ||
            (old.backgroundColor.alpha in 0.001f..0.899f) != (new.backgroundColor.alpha in 0.001f..0.899f) ||
            (old.blurredEdgeTreatment.shape != null) != (new.blurredEdgeTreatment.shape != null)
        ) {
            needsLayerBoundsInvalidation = true
        }
    }

    internal fun calculateBlurTileMode(): TileMode = when (blurredEdgeTreatment) {
        BlurredEdgeTreatment.Unbounded -> TileMode.Decal
        else -> TileMode.Clamp
    }

    internal fun clearRenderEffectCache() {
        renderEffectCache.evictAll()
        renderEffectGeneration++
    }

    internal fun invalidateRenderEffectOnInputChange() {
        if (Build.VERSION.SDK_INT == 31) {
            clearRenderEffectCache()
        }
    }

    internal interface Delegate {
        fun attach() = Unit
        fun DrawScope.draw(context: HazeEffectRuntimeDrawScope)
        fun detach() = Unit
        fun onTrimMemory(context: HazeEffectLifecycleScope, level: TrimMemoryLevel) = Unit
        val drawsContentBehind: Boolean get() = false
        fun canDrawRetainedOutput(): Boolean = false
        fun shouldDrawRetainedOutput(): Boolean = canDrawRetainedOutput()
        fun clearRetainedOutput() = Unit
        fun invalidateRetainedOutput() = clearRetainedOutput()
    }

    internal companion object {
        const val TAG = "BlurVisualEffect"
    }
}

internal class ScrimBlurVisualEffectDelegate(
    private val blurVisualEffect: BlurVisualEffect,
) : BlurVisualEffect.Delegate {
    override val drawsContentBehind: Boolean get() = true

    override fun DrawScope.draw(context: HazeEffectRuntimeDrawScope) {
        val scrimTint = blurVisualEffect.fallbackTint
            ?: blurVisualEffect.colorEffects.firstOrNull()
                ?.boostForFallback(blurVisualEffect.blurRadius.takeOrElse { 0.dp })
            ?: return

        drawScrim(
            colorEffect = scrimTint,
            mask = blurVisualEffect.mask,
            progressiveMask = blurVisualEffect.progressiveBrush,
            alpha = blurVisualEffect.alpha,
        )
    }
}

internal fun DrawScope.drawScrim(
    colorEffect: HazeColorEffect,
    offset: Offset = Offset.Zero,
    expandedSize: Size = this.size,
    mask: Brush? = null,
    progressiveMask: Brush? = null,
    alpha: Float = 1f,
) {
    val blendMode = when (colorEffect) {
        is TintBrushHazeColorEffect -> colorEffect.blendMode
        is TintColorHazeColorEffect -> colorEffect.blendMode
        is ColorFilterHazeColorEffect -> colorEffect.blendMode
    }
    val masked = mask != null || progressiveMask != null
    val layered = masked || (blendMode.changesDestinationUnderTransparentSource() && alpha < 1f)
    if (!layered) return drawUnlayeredTint(colorEffect, blendMode, offset, expandedSize, alpha)
    when (blendMode) {
        BlendMode.Clear, BlendMode.SrcOut, BlendMode.DstAtop ->
            drawUnlayeredTint(colorEffect, blendMode, offset, expandedSize, alpha = 1f)
        BlendMode.Src -> drawInSaveLayer(offset, BlendMode.SrcOver, alpha) {
            drawTint(colorEffect, BlendMode.Src)
            drawMasks(progressiveMask, mask)
        }
        BlendMode.Modulate -> drawInSaveLayer(offset, BlendMode.Modulate, alpha = 1f) {
            drawTint(colorEffect, BlendMode.SrcOver, alpha)
            drawMasks(progressiveMask, mask)
            drawRect(Color.White, blendMode = BlendMode.DstOver)
        }
        BlendMode.SrcIn -> drawInSaveLayer(offset, BlendMode.SrcAtop, alpha) {
            drawTint(colorEffect, BlendMode.SrcOver)
            drawMasks(progressiveMask, mask)
        }
        BlendMode.DstIn -> drawInSaveLayer(offset, BlendMode.DstOut, alpha) {
            drawRect(Color.Black)
            drawTint(colorEffect, BlendMode.DstOut)
            drawMasks(progressiveMask, mask)
        }
        else -> drawInSaveLayer(offset, blendMode, alpha) {
            drawTint(colorEffect, BlendMode.SrcOver)
            drawMasks(progressiveMask, mask)
        }
    }
}

private fun DrawScope.drawUnlayeredTint(
    colorEffect: HazeColorEffect,
    blendMode: BlendMode,
    offset: Offset,
    expandedSize: Size,
    alpha: Float,
) {
    if (colorEffect is TintBrushHazeColorEffect) {
        translate(offset) { drawTint(colorEffect, blendMode, alpha) }
    } else {
        drawTint(colorEffect, blendMode, alpha, expandedSize)
    }
}

private fun DrawScope.drawTint(
    colorEffect: HazeColorEffect,
    blendMode: BlendMode,
    alpha: Float = 1f,
    size: Size = this.size,
) {
    when (colorEffect) {
        is TintBrushHazeColorEffect ->
            drawRect(brush = colorEffect.brush, size = size, alpha = alpha, blendMode = blendMode)
        is TintColorHazeColorEffect ->
            drawRect(color = colorEffect.color, size = size, alpha = alpha, blendMode = blendMode)
        is ColorFilterHazeColorEffect -> drawRect(
            color = Color.White,
            size = size,
            alpha = alpha,
            colorFilter = colorEffect.colorFilter,
            blendMode = blendMode,
        )
    }
}

private inline fun DrawScope.drawInSaveLayer(
    offset: Offset,
    blendMode: BlendMode,
    alpha: Float,
    block: DrawScope.() -> Unit,
) {
    translate(offset) {
        PaintPool.usePaint { paint ->
            paint.blendMode = blendMode
            paint.alpha = alpha
            val canvas = drawContext.canvas
            canvas.saveLayer(Rect(Offset.Zero, size), paint)
            block()
            canvas.restore()
        }
    }
}

private fun BlendMode.changesDestinationUnderTransparentSource(): Boolean = when (this) {
    BlendMode.Clear, BlendMode.Src, BlendMode.SrcIn, BlendMode.DstIn,
    BlendMode.SrcOut, BlendMode.DstAtop, BlendMode.Modulate -> true
    else -> false
}

private fun DrawScope.drawMasks(first: Brush?, second: Brush?) {
    if (first != null) drawRect(brush = first, blendMode = BlendMode.DstIn)
    if (second != null) drawRect(brush = second, blendMode = BlendMode.DstIn)
}

internal class BlurRenderEffectSlot {
    private var generation: Int = 0
    private var densityScale: Float = 0f
    private var params: RenderEffectParams? = null
    var platformEffect: PlatformRenderEffect? = null
        private set

    private var wrappedPlatformEffect: PlatformRenderEffect? = null
    private var wrappedEffect: RenderEffect? = null
    private var appliedLayer: GraphicsLayer? = null
    private var appliedEffect: RenderEffect? = null

    fun lookup(
        generation: Int,
        densityScale: Float,
        blurRadius: Dp,
        noiseFactor: Float,
        scale: Float,
        captureScale: ScaleFactor,
        captureSize: Size,
        colorEffects: List<HazeColorEffect>,
        colorEffectsAlphaModulate: Float,
        backgroundColor: Color,
        contentSize: Size,
        contentOffset: Offset,
        mask: Brush?,
        progressiveMask: Brush?,
        retainInputWhenMasked: Boolean,
        progressive: HazeProgressive?,
        blurTileMode: TileMode,
    ): PlatformRenderEffect? {
        val p = params ?: return null
        val effect = platformEffect ?: return null
        return effect.takeIf {
            generation == this.generation &&
                densityScale == this.densityScale &&
                blurRadius == p.blurRadius &&
                noiseFactor == p.noiseFactor &&
                scale == p.scale &&
                captureScale == p.captureScale &&
                captureSize == p.captureSize &&
                contentSize == p.contentSize &&
                contentOffset == p.contentOffset &&
                colorEffectsAlphaModulate == p.colorEffectsAlphaModulate &&
                backgroundColor == p.backgroundColor &&
                retainInputWhenMasked == p.retainInputWhenMasked &&
                blurTileMode == p.blurTileMode &&
                (colorEffects === p.colorEffects || colorEffects == p.colorEffects) &&
                (mask === p.mask || mask == p.mask) &&
                (progressiveMask === p.progressiveMask || progressiveMask == p.progressiveMask) &&
                (progressive === p.progressive || progressive == p.progressive)
        }
    }

    fun store(
        generation: Int,
        densityScale: Float,
        params: RenderEffectParams,
        effect: PlatformRenderEffect,
    ) {
        this.generation = generation
        this.densityScale = densityScale
        this.params = params
        platformEffect = effect
    }

    fun composeEffect(platform: PlatformRenderEffect?): RenderEffect? {
        if (platform == null || Build.VERSION.SDK_INT < 31) return null
        if (platform !== wrappedPlatformEffect) {
            wrappedEffect = platform.asComposeRenderEffect()
            wrappedPlatformEffect = platform
        }
        return wrappedEffect
    }

    fun apply(layer: GraphicsLayer, platform: PlatformRenderEffect?) {
        val effect = composeEffect(platform)
        if (layer !== appliedLayer || effect !== appliedEffect) {
            layer.renderEffect = effect
            appliedLayer = layer
            appliedEffect = effect
        }
    }

    fun reset() {
        params = null
        platformEffect = null
        wrappedPlatformEffect = null
        wrappedEffect = null
        appliedLayer = null
        appliedEffect = null
    }
}

internal class RetainedGraphicsLayer {
    private var owner: GraphicsContext? = null
    private var key: Long = 0L

    var layer: GraphicsLayer? = null
        private set

    fun acquire(graphicsContext: GraphicsContext, key: Long = 0L): GraphicsLayer {
        layer?.takeIf { !it.isReleased && this.key == key }?.let { return it }
        release()
        return graphicsContext.createGraphicsLayer().also {
            layer = it
            owner = graphicsContext
            this.key = key
        }
    }

    fun release() {
        layer?.takeUnless { it.isReleased }?.let { owner?.releaseGraphicsLayer(it) }
        layer = null
        owner = null
        key = 0L
    }
}

private const val MAX_PAINT_POOL_SIZE = 3
internal val PaintPool: ArrayDeque<Paint> = ArrayDeque(MAX_PAINT_POOL_SIZE)

internal fun Paint.resetForHaze() {
    val fw = asFrameworkPaint()
    fw.reset()
    fw.flags = fw.flags or
        FrameworkPaint.ANTI_ALIAS_FLAG or FrameworkPaint.FILTER_BITMAP_FLAG or FrameworkPaint.DITHER_FLAG
    shader = null
    colorFilter = null
    blendMode = BlendMode.SrcOver
    alpha = 1f
}

internal inline fun <R> ArrayDeque<Paint>.usePaint(block: (Paint) -> R): R {
    val paint = removeLastOrNull() ?: Paint()
    return try {
        block(paint)
    } finally {
        paint.resetForHaze()
        if (size < MAX_PAINT_POOL_SIZE) {
            addLast(paint)
        }
    }
}
