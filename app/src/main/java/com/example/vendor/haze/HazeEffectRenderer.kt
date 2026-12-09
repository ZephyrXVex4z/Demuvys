// Copyright 2023, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// omitted SurfaceRelocation/HazeBackdropRenderer (API 37.2) and Compose 1.8 outsets/UnplacedAware APIs.

@file:OptIn(InternalHazeApi::class, ExperimentalHazeApi::class)

package com.example.vendor.haze

import androidx.compose.runtime.CompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.findNearestAncestor
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.roundToIntSize
import kotlinx.coroutines.CoroutineScope
import kotlin.math.ceil
import kotlin.math.max

public fun interface HazeEffectFactory<Style> {
    public fun createRenderer(): HazeEffectRenderer<Style>
}

public interface HazeEffectRenderer<Style> {
    public fun HazeEffectDrawScope.draw(style: Style)
    public fun HazeEffectLayoutScope.calculateLayerBounds(style: Style): Rect = modifierBounds
    public fun onTrimMemory(level: TrimMemoryLevel): Unit = Unit
    public fun dispose(): Unit = Unit
}

public interface HazeEffectDrawScope : DrawScope {
    public val modifierBounds: Rect
    public val sampling: HazeSampling
    public fun drawInput()
    public fun <T> currentValueOf(local: CompositionLocal<T>): T
}

public interface HazeEffectLayoutScope : Density {
    public val modifierBounds: Rect
    public fun <T> currentValueOf(local: CompositionLocal<T>): T
}

@InternalHazeApi
public interface HazeEffectRendererLifecycle<Style> {
    public fun attach(scope: HazeEffectLifecycleScope): Unit = Unit
    public fun update(
        scope: HazeEffectLifecycleScope,
        style: Style,
        sampling: HazeSampling,
    ): Unit = Unit
    public fun detach(): Unit = Unit
}

@InternalHazeApi
public interface HazeEffectLifecycleScope {
    public val modifierSize: Size
    public val coroutineScope: CoroutineScope
    public fun requirePlatformContext(): PlatformContext
    public fun requireGraphicsContext(): GraphicsContext
    public fun requireDensity(): Density
    public fun <T> currentValueOf(local: CompositionLocal<T>): T
    public fun invalidateDraw()
    public fun invalidateLayerBounds()
}

@InternalHazeApi
public interface HazeEffectRendererDrawHooks<Style> {
    public fun shouldPrepareDraw(style: Style): Boolean = true
    public fun HazeEffectRuntimeDrawScope.prepareDraw(style: Style): Unit = Unit
    public fun HazeEffectRuntimeDrawScope.drawForeground(style: Style): Unit = Unit
    public fun shouldDrawContentBehind(): Boolean = false
    public fun shouldClipToNodeBounds(): Boolean = false
    public fun nodeClipOutsetPx(): Float = 0f
    public fun shouldPreferClipToInputBounds(): Boolean = false
}

@InternalHazeApi
public interface HazeEffectRendererRetainedOutput {
    public fun canDrawRetainedOutput(): Boolean
    public fun shouldDrawRetainedOutput(): Boolean = canDrawRetainedOutput()
    public fun clearRetainedOutput()
    public fun invalidateRetainedOutput(): Unit = clearRetainedOutput()
}

@InternalHazeApi
public interface HazeEffectInputSnapshot

@InternalHazeApi
public interface HazeEffectRuntimeDrawScope : HazeEffectDrawScope {
    public val modifierSize: Size
    public val layerSize: Size
    public val layerOffset: Offset
    public val hasDrawableInput: Boolean
    public val inputSnapshot: HazeEffectInputSnapshot?
    public val coroutineScope: CoroutineScope
    public fun requirePlatformContext(): PlatformContext
    public fun requireGraphicsContext(): GraphicsContext
    public fun requireDensity(): Density = this
    public fun invalidateDraw()
    public fun DrawScope.drawInput()
}

@Stable
public fun <Style> Modifier.hazeEffect(
    factory: HazeEffectFactory<Style>,
    input: HazeInput,
    style: Style,
    sampling: HazeSampling = HazeSampling.Default,
    expandLayerBounds: Boolean = true,
): Modifier {
    val effect = this then LifecycleOwnerInvalidationElement then TypedHazeEffectNodeElement(
        factory = factory,
        input = input,
        style = style,
        sampling = sampling,
        expandLayerBounds = expandLayerBounds,
    )
    return if (input === HazeInput.Content) {
        effect.graphicsLayer() then ForegroundContentInvalidationElement
    } else {
        effect
    }
}

private class TypedHazeEffectNodeElement<Style>(
    val factory: HazeEffectFactory<Style>,
    val input: HazeInput,
    val style: Style,
    val sampling: HazeSampling,
    val expandLayerBounds: Boolean,
) : ModifierNodeElement<HazeEffectNode>() {

    override fun create(): HazeEffectNode = HazeEffectNode().also { node ->
        node.explicitInput = input
        node.expandLayerBounds = expandLayerBounds
        node.updateTypedEffect(factory, style, sampling)
    }

    override fun update(node: HazeEffectNode) {
        node.explicitInput = input
        node.expandLayerBounds = expandLayerBounds
        node.updateTypedEffect(factory, style, sampling)
        node.update()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "HazeEffect"
        properties["factory"] = factory
        properties["input"] = input
        properties["style"] = style
        properties["sampling"] = sampling
        properties["expandLayerBounds"] = expandLayerBounds
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TypedHazeEffectNodeElement<*>) return false
        return factory === other.factory &&
            input == other.input &&
            style == other.style &&
            sampling == other.sampling &&
            expandLayerBounds == other.expandLayerBounds
    }

    override fun hashCode(): Int {
        var result = input.hashCode()
        result = 31 * result + (style?.hashCode() ?: 0)
        result = 31 * result + sampling.hashCode()
        return 31 * result + expandLayerBounds.hashCode()
    }
}

private data object ForegroundContentInvalidationElement :
    ModifierNodeElement<ForegroundContentInvalidationNode>() {
    override fun create() = ForegroundContentInvalidationNode()
    override fun update(node: ForegroundContentInvalidationNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "hazeForegroundContent"
    }
}

private class ForegroundContentInvalidationNode : Modifier.Node(), DrawModifierNode {
    private var effectNode: HazeEffectNode? = null

    override fun onAttach() {
        effectNode = findNearestAncestor(HazeTraversableNodeKeys.Effect) as? HazeEffectNode
    }

    override fun onDetach() {
        effectNode = null
    }

    override fun ContentDrawScope.draw() {
        effectNode?.onForegroundContentDraw()
        drawContent()
    }
}

private data object LifecycleOwnerInvalidationElement :
    ModifierNodeElement<LifecycleOwnerInvalidationNode>() {
    override fun create() = LifecycleOwnerInvalidationNode()
    override fun update(node: LifecycleOwnerInvalidationNode) = Unit
}

private class LifecycleOwnerInvalidationNode :
    Modifier.Node(),
    CompositionLocalConsumerModifierNode,
    DrawModifierNode {
    override fun ContentDrawScope.draw() = drawContent()
}

@InternalHazeApi
public fun DrawScope.drawScaledContent(
    offset: Offset,
    captureScale: ScaleFactor,
    clip: Boolean = true,
    block: DrawScope.() -> Unit,
) {
    withTransform({ if (clip) clipRect() }) {
        translate(offset) {
            scale(scaleX = 1f / captureScale.scaleX, scaleY = 1f / captureScale.scaleY, pivot = Offset.Zero) {
                block()
            }
        }
    }
}

@InternalHazeApi
public fun scaledContentScale(layerSize: Size, scaleFactor: Float): ScaleFactor {
    val captureSize = (layerSize * scaleFactor).roundToIntSize()
    if (captureSize.width <= 0 || captureSize.height <= 0) return ScaleFactor(scaleFactor, scaleFactor)
    return ScaleFactor(captureSize.width / layerSize.width, captureSize.height / layerSize.height)
}

@InternalHazeApi
public fun DrawScope.createScaledContentLayer(
    context: HazeEffectRuntimeDrawScope,
    backgroundColor: Color,
    scaleFactor: Float,
    layerSize: Size,
    existingLayer: GraphicsLayer? = null,
    backgroundShader: (() -> Shader?)? = null,
    fillCapture: Boolean = false,
): GraphicsLayer? {
    val scaledLayerSize = (layerSize * scaleFactor).roundToIntSize()
    if (scaledLayerSize.width <= 0 || scaledLayerSize.height <= 0) return null

    val existing = existingLayer?.takeUnless { it.isReleased }
    val created = existing == null
    val layer = existing ?: context.requireGraphicsContext().createGraphicsLayer()

    try {
        layer.record(size = scaledLayerSize) {
            val shader = backgroundShader?.invoke()
            if (shader != null) {
                drawRect(ShaderBrush(shader))
            } else if (backgroundColor.alpha > 0f) {
                drawRect(backgroundColor)
            }

            val actualScale = if (fillCapture) scaledContentScale(layerSize, scaleFactor) else ScaleFactor(scaleFactor, scaleFactor)
            scale(scaleX = actualScale.scaleX, scaleY = actualScale.scaleY, pivot = Offset.Zero) {
                with(context) { this@record.drawInput() }
            }
        }
    } catch (t: Throwable) {
        if (created) context.requireGraphicsContext().releaseGraphicsLayer(layer)
        throw t
    }

    val outlineSize = if (fillCapture) {
        Size(scaledLayerSize.width.toFloat(), scaledLayerSize.height.toFloat())
    } else {
        layerSize * scaleFactor
    }
    layer.setRectOutline(size = Size(ceil(outlineSize.width), ceil(outlineSize.height)))

    return layer
}

internal class HazeEffectDrawScopeImpl(
    private val drawScope: DrawScope,
    private val node: HazeEffectNode,
    override val sampling: HazeSampling,
) : HazeEffectRuntimeDrawScope, DrawScope by drawScope {
    override val modifierBounds: Rect get() = Rect(offset = node.layerOffset, size = node.size)
    override val modifierSize: Size get() = node.size
    override val layerSize: Size get() = node.layerSize
    override val layerOffset: Offset get() = node.layerOffset
    override val hasDrawableInput: Boolean get() = node.hasDrawableInput()
    override val inputSnapshot: HazeEffectInputSnapshot? get() = node.inputSnapshot()
    override val coroutineScope: CoroutineScope get() = node.coroutineScope

    override fun drawInput() {
        with(this) { drawScope.drawInput() }
    }

    override fun DrawScope.drawInput() {
        val owner = this@HazeEffectDrawScopeImpl.node
        translate(left = owner.layerOffset.x, top = owner.layerOffset.y) {
            for (area in owner.areas) {
                val sourceTransform = Snapshot.withoutReadObservation {
                    owner.sourceTransformInEffect(area)
                }
                withTransform({ transform(sourceTransform) }) {
                    val layer = area.drawableContentLayer
                    if (layer != null) {
                        drawLayer(layer)
                    }
                }
            }
        }
    }

    override fun <T> currentValueOf(local: CompositionLocal<T>): T = node.currentValueOf(local)
    override fun requirePlatformContext(): PlatformContext = node.requirePlatformContext()
    override fun requireGraphicsContext(): GraphicsContext = node.requireGraphicsContext()
    override fun requireDensity(): Density = node.requireDensity()
    override fun invalidateDraw() = node.invalidateVisualEffectDraw()
}

internal class HazeEffectLayoutScopeImpl(
    density: Density,
    private val node: HazeEffectNode,
    override val modifierBounds: Rect,
) : HazeEffectLayoutScope, Density by density {
    override fun <T> currentValueOf(local: CompositionLocal<T>): T = node.currentValueOf(local)
}

internal class HazeEffectLifecycleScopeImpl(
    private val node: HazeEffectNode,
) : HazeEffectLifecycleScope {
    override val modifierSize: Size get() = node.size
    override val coroutineScope: CoroutineScope get() = node.coroutineScope
    override fun requirePlatformContext(): PlatformContext = node.requirePlatformContext()
    override fun requireGraphicsContext(): GraphicsContext = node.requireGraphicsContext()
    override fun requireDensity(): Density = node.requireDensity()

    private var dependencies = mutableMapOf<CompositionLocal<*>, Any?>()
    private var recording: MutableMap<CompositionLocal<*>, Any?>? = null

    override fun <T> currentValueOf(local: CompositionLocal<T>): T = node.currentValueOf(local).also {
        recording?.set(local, it)
    }

    fun recordUpdate(block: () -> Unit) {
        val next = mutableMapOf<CompositionLocal<*>, Any?>()
        recording = next
        try {
            block()
            dependencies = next
        } finally {
            recording = null
        }
    }

    fun localsChanged(): Boolean = node.isAttached && Snapshot.withoutReadObservation {
        dependencies.any { (local, value) -> node.currentValueOf(local) != value }
    }

    fun clearLocals() = dependencies.clear()

    override fun invalidateDraw() = node.invalidateVisualEffectDraw()
    override fun invalidateLayerBounds() = node.invalidateVisualEffectLayerBounds()
}
