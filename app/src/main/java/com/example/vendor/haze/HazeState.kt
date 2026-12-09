// Copyright 2024, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// merged Haze, HazeInput, HazeInputSharing, HazePerformanceMode, HazePositionStrategy, HazeProgressive;
// replaced mutableStateSetOf with mutableStateMapOf and @Poko with explicit value equality.

@file:OptIn(InternalHazeApi::class, ExperimentalHazeApi::class)

package com.example.vendor.haze

import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.util.lerp
import kotlin.jvm.JvmInline
import kotlin.math.roundToInt

/** Creates and remembers a [HazeState] for coordinating Haze sources and effects. */
@Composable
public fun rememberHazeState(): HazeState = remember { HazeState() }

internal enum class HazePositionStrategy {
    Local,
    Screen,
    Auto,
}

/** Shared state that associates [hazeSource] content with source-backed Haze effects. */
@Stable
public class HazeState {
    internal var positionStrategy: HazePositionStrategy = HazePositionStrategy.Auto

    private val _areas = mutableStateListOf<HazeArea>()
    internal val areas: List<HazeArea> get() = _areas

    // Compose 1.7 compatibility: mutableStateMapOf instead of 1.8 mutableStateSetOf
    private val sourceDemand = mutableStateMapOf<Any, Unit>()

    internal val hasSourceDemand: Boolean
        get() = sourceDemand.isNotEmpty()

    internal fun addSourceDemand(key: Any) {
        sourceDemand[key] = Unit
    }

    internal fun removeSourceDemand(key: Any) {
        sourceDemand.remove(key)
    }

    internal fun addArea(area: HazeArea) {
        _areas += area
    }

    internal fun removeArea(area: HazeArea) {
        _areas -= area
    }
}

internal fun resolvePositionStrategy(
    configured: HazePositionStrategy,
    areas: List<HazeArea>,
    windowId: Any?,
    hasDifferentRoot: Boolean = false,
): HazePositionStrategy = when (configured) {
    HazePositionStrategy.Auto -> {
        if (hasDifferentRoot || areas.any { it.windowId != null && it.windowId != windowId }) {
            HazePositionStrategy.Screen
        } else {
            HazePositionStrategy.Local
        }
    }
    else -> configured
}

@Stable
internal class HazeCoordinates(
    localPosition: Offset = Offset.Unspecified,
    screenPosition: Offset = Offset.Unspecified,
) {
    internal var localPosition: Offset by mutableStateOf(localPosition)
    internal var screenPosition: Offset by mutableStateOf(screenPosition)

    internal fun positionFor(strategy: HazePositionStrategy): Offset = when (strategy) {
        HazePositionStrategy.Local,
        HazePositionStrategy.Auto -> localPosition
        HazePositionStrategy.Screen -> screenPosition
    }
}

@Stable
internal class HazeArea {
    internal val coordinates: HazeCoordinates = HazeCoordinates()

    internal var layoutCoordinates: LayoutCoordinates? = null
        private set

    internal var rootCoordinates: LayoutCoordinates? = null
        private set

    private var coordinateTransformValues: FloatArray? = null
    private val coordinateTransformScratch = Matrix()

    internal var coordinateVersion: Int by mutableIntStateOf(0)
        private set

    internal fun updateLayoutCoordinates(coordinates: LayoutCoordinates) {
        layoutCoordinates = coordinates
        val root = try {
            coordinates.findRootCoordinates()
        } catch (_: Exception) {
            null
        }
        coordinates.transformToScreenOrRoot(coordinateTransformScratch)
        val transform = coordinateTransformScratch.values
        if (rootCoordinates !== root || coordinateTransformValues?.contentEquals(transform) != true) {
            rootCoordinates = root
            coordinateTransformValues = transform.copyOf()
            coordinateVersion++
        }
    }

    internal fun clearLayoutCoordinates() {
        layoutCoordinates = null
        rootCoordinates = null
        coordinateTransformValues = null
    }

    internal var size: Size by mutableStateOf(Size.Unspecified)
    private var zIndexState by mutableFloatStateOf(0f)
    private var keyState by mutableStateOf<Any?>(null)

    internal var selectionVersion: Int by mutableIntStateOf(0)
        private set

    internal var zIndex: Float
        get() = zIndexState
        set(value) {
            if (value != zIndexState) {
                zIndexState = value
                selectionVersion++
            }
        }

    internal var key: Any?
        get() = keyState
        set(value) {
            if (value != keyState) {
                keyState = value
                selectionVersion++
            }
        }

    internal var windowId: Any? = null

    internal val preDrawListeners = mutableStateMapOf<OnPreDrawListener, Unit>()
    private val captureConsumers = mutableStateMapOf<Any, Unit>()

    internal val hasCaptureDemand: Boolean
        get() = captureConsumers.isNotEmpty()

    internal val captureConsumerCount: Int
        get() = captureConsumers.size

    internal fun addCaptureConsumer(consumer: Any) {
        captureConsumers[consumer] = Unit
    }

    internal fun removeCaptureConsumer(consumer: Any) {
        captureConsumers.remove(consumer)
    }

    internal var contentLayer: GraphicsLayer? by mutableStateOf(null)
    internal var inputBounds: Rect? by mutableStateOf(null)

    internal fun releaseContentLayer(graphicsContext: GraphicsContext) {
        contentLayer?.let { layer ->
            HazeLogger.d("HazeArea") { "Releasing content layer: $layer" }
            graphicsContext.releaseGraphicsLayer(layer)
        }
        contentLayer = null
        inputBounds = null
    }

    internal val drawableContentLayer: GraphicsLayer?
        get() {
            inputBounds
            if (!size.isSpecified || size.minDimension.roundToInt() < 1) return null
            return contentLayer?.takeUnless { it.isReleased || it.size.width <= 0 || it.size.height <= 0 }
        }

    internal var contentDrawing: Boolean = false
    internal var contentVersion: Long = 0

    internal val isContentDrawing: Boolean
        get() = contentDrawing

    override fun toString(): String = buildString {
        append("HazeArea(")
        append("localPosition=${coordinates.localPosition}, ")
        append("screenPosition=${coordinates.screenPosition}, ")
        append("size=$size, ")
        append("zIndex=$zIndex")
        append(")")
    }
}

internal fun HazeArea.reset() {
    clearLayoutCoordinates()
    coordinates.localPosition = Offset.Unspecified
    coordinates.screenPosition = Offset.Unspecified
    size = Size.Unspecified
    inputBounds = null
    windowId = null
    contentDrawing = false
}

internal class OnPreDrawListener(
    private val effectWindowId: () -> Any?,
    private val onPreDraw: (invalidateInputCapture: Boolean) -> Unit,
) {
    fun needsSnapshotApplyObservation(area: HazeArea): Boolean =
        area.windowId != effectWindowId() || observesSameWindowSourceSnapshots()

    operator fun invoke(invalidateInputCapture: Boolean) = onPreDraw(invalidateInputCapture)
}

internal fun HazeArea.notifyPreDrawListeners(
    regularPreDraw: Boolean,
    snapshotApplied: Boolean,
) {
    preDrawListeners.keys.toList().forEach { listener ->
        val invalidateInputCapture =
            snapshotApplied && listener.needsSnapshotApplyObservation(this)
        if (regularPreDraw || invalidateInputCapture) {
            listener(invalidateInputCapture)
        }
    }
}

/**
 * Captures background content for [hazeEffect] / [hazeBlur] child or sibling nodes.
 */
@Stable
public fun Modifier.hazeSource(
    state: HazeState,
    zIndex: Float = 0f,
    key: Any? = null,
): Modifier = this then HazeSourceElement(state, zIndex, key)

@ExperimentalHazeApi
@Stable
public fun Modifier.hazeSource(
    state: HazeState,
    zIndex: Float = 0f,
    key: Any? = null,
    inputSharing: HazeInputSharing,
): Modifier = this then HazeSourceElement(state, zIndex, key, inputSharing)

/** The content consumed by a Haze visual effect. */
public sealed interface HazeInput {
    @Stable
    public data class Sources(
        public val state: HazeState,
        public val selection: HazeSourceSelection = HazeSourceSelection.Behind,
        public val retention: HazeSourceRetention = HazeSourceRetention.KeepLastFrame,
    ) : HazeInput

    /**
     * Reduced Android-only Backdrop input: uses [fallback] (source-backed capture) cleanly
     * without relying on unreleased Android 37.2 window backdrop APIs.
     */
    @Stable
    public data class Backdrop(
        public val fallback: Sources?,
    ) : HazeInput {
        public constructor(state: HazeState? = null) : this(state?.let(::Sources))
    }

    /** The content of the composable carrying the effect modifier. */
    public data object Content : HazeInput
}

public class HazeSourceMetadata internal constructor(
    public val key: Any?,
    public val zIndex: Float,
)

public sealed interface HazeSourceSelection {
    public fun where(
        predicate: (HazeSourceMetadata) -> Boolean,
    ): HazeSourceSelection = FilteredHazeSourceSelection(
        selection = this,
        predicate = predicate,
    )

    public data object Behind : HazeSourceSelection
    public data object All : HazeSourceSelection
}

private class FilteredHazeSourceSelection(
    val selection: HazeSourceSelection,
    val predicate: (HazeSourceMetadata) -> Boolean,
) : HazeSourceSelection {
    override fun equals(other: Any?): Boolean =
        this === other || (other is FilteredHazeSourceSelection && selection == other.selection && predicate == other.predicate)

    override fun hashCode(): Int = 31 * selection.hashCode() + predicate.hashCode()

    override fun toString(): String = "FilteredHazeSourceSelection(selection=$selection)"
}

internal fun HazeSourceSelection.baseSelection(): HazeSourceSelection = when (this) {
    HazeSourceSelection.All,
    HazeSourceSelection.Behind -> this
    is FilteredHazeSourceSelection -> selection.baseSelection()
}

internal fun HazeSourceSelection.matches(metadata: HazeSourceMetadata): Boolean = when (this) {
    HazeSourceSelection.All,
    HazeSourceSelection.Behind -> true
    is FilteredHazeSourceSelection -> selection.matches(metadata) && predicate(metadata)
}

internal fun HazeSourceSelection.hasRefinements(): Boolean = this is FilteredHazeSourceSelection

public sealed interface HazeSourceRetention {
    public data object KeepLastFrame : HazeSourceRetention
    public data object ClearWhenUnavailable : HazeSourceRetention
}

internal fun HazeSourceRetention.keepsLastFrame(): Boolean = when (this) {
    HazeSourceRetention.KeepLastFrame -> true
    HazeSourceRetention.ClearWhenUnavailable -> false
}

@ExperimentalHazeApi
public enum class HazeInputSharing {
    Auto,
    Always,
    Never,
}

internal fun HazeInputSharing.isActive(
    consumerCount: Int,
): Boolean = when (this) {
    HazeInputSharing.Auto -> consumerCount >= 2
    HazeInputSharing.Always -> consumerCount >= 1
    HazeInputSharing.Never -> false
}

public sealed interface HazePerformanceMode {
    public companion object {
        public val Balanced: HazePerformanceMode = Fixed(0.5f)
        public val Default: HazePerformanceMode = Balanced
        public val Quality: HazePerformanceMode = Fixed(1f)
        public val Performance: HazePerformanceMode = Fixed(0f)
    }

    @JvmInline
    public value class Fixed(public val qualityFraction: Float) : HazePerformanceMode {
        init {
            require(qualityFraction.isFinite() && qualityFraction in 0f..1f) {
                "qualityFraction needs to be finite and in the range 0 <= x <= 1f"
            }
        }
    }
}

public val LocalHazePerformanceMode: ProvidableCompositionLocal<HazePerformanceMode> =
    compositionLocalOf { HazePerformanceMode.Default }

public sealed interface HazeSampling {
    public companion object {
        public val Default: HazeSampling = Adaptive
    }

    public data object FullResolution : HazeSampling
    public data object Adaptive : HazeSampling

    @JvmInline
    public value class Fixed(public val pixelFraction: Float) : HazeSampling {
        init {
            require(pixelFraction.isFinite() && pixelFraction > 0f && pixelFraction <= 1f) {
                "pixelFraction needs to be finite and in the range 0 < x <= 1f"
            }
        }
    }
}

@Immutable
public sealed interface HazeProgressive {
    public data class LinearGradient(
        public val easing: Easing = EaseIn,
        public val start: Offset = Offset.Zero,
        public val startIntensity: Float = 0f,
        public val end: Offset = Offset.Infinite,
        public val endIntensity: Float = 1f,
    ) : HazeProgressive {
        init {
            requireIntensity("startIntensity", startIntensity)
            requireIntensity("endIntensity", endIntensity)
        }
    }

    public class RadialGradient(
        public val easing: Easing = EaseIn,
        public val center: Offset = Offset.Unspecified,
        public val centerIntensity: Float = 1f,
        public val radius: Float = Float.POSITIVE_INFINITY,
        public val radiusIntensity: Float = 0f,
    ) : HazeProgressive {
        init {
            requireIntensity("centerIntensity", centerIntensity)
            requireIntensity("radiusIntensity", radiusIntensity)
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is RadialGradient) return false
            return easing == other.easing &&
                center == other.center &&
                centerIntensity.compareTo(other.centerIntensity) == 0 &&
                radius.compareTo(other.radius) == 0 &&
                radiusIntensity.compareTo(other.radiusIntensity) == 0
        }

        override fun hashCode(): Int {
            var result = easing.hashCode()
            result = 31 * result + center.hashCode()
            result = 31 * result + centerIntensity.hashCode()
            result = 31 * result + radius.hashCode()
            return 31 * result + radiusIntensity.hashCode()
        }

        override fun toString(): String =
            "RadialGradient(easing=$easing, center=$center, centerIntensity=$centerIntensity, " +
                "radius=$radius, radiusIntensity=$radiusIntensity)"
    }

    @JvmInline
    public value class Brush(public val brush: androidx.compose.ui.graphics.Brush) : HazeProgressive

    public companion object {
        public fun verticalGradient(
            easing: Easing = EaseIn,
            startY: Float = 0f,
            startIntensity: Float = 0f,
            endY: Float = Float.POSITIVE_INFINITY,
            endIntensity: Float = 1f,
        ): LinearGradient = LinearGradient(
            easing = easing,
            start = Offset(0f, startY),
            startIntensity = startIntensity,
            end = Offset(0f, endY),
            endIntensity = endIntensity,
        )

        public fun horizontalGradient(
            easing: Easing = EaseIn,
            startX: Float = 0f,
            startIntensity: Float = 0f,
            endX: Float = Float.POSITIVE_INFINITY,
            endIntensity: Float = 1f,
        ): LinearGradient = LinearGradient(
            easing = easing,
            start = Offset(startX, 0f),
            startIntensity = startIntensity,
            end = Offset(endX, 0f),
            endIntensity = endIntensity,
        )

        public inline fun forShader(
            crossinline block: (Size) -> Shader,
        ): Brush = Brush(
            object : ShaderBrush() {
                override fun createShader(size: Size): Shader = block(size)
            },
        )
    }
}

@InternalHazeApi
public fun HazeProgressive.asBrush(numStops: Int = 20): Brush = when (this) {
    is HazeProgressive.LinearGradient -> asBrush(numStops)
    is HazeProgressive.RadialGradient -> asBrush(numStops)
    is HazeProgressive.Brush -> brush
}

private fun HazeProgressive.LinearGradient.asBrush(numStops: Int = 20): Brush {
    require(numStops >= 2) { "numStops must be at least 2" }
    return Brush.linearGradient(
        colors = List(numStops) { i ->
            val x = i * 1f / (numStops - 1)
            Color.Magenta.copy(alpha = lerp(startIntensity, endIntensity, easing.transform(x)))
        },
        start = start,
        end = end,
    )
}

private fun HazeProgressive.RadialGradient.asBrush(numStops: Int = 20): Brush {
    require(numStops >= 2) { "numStops must be at least 2" }
    return Brush.radialGradient(
        colors = List(numStops) { i ->
            val x = i * 1f / (numStops - 1)
            Color.Magenta.copy(alpha = lerp(centerIntensity, radiusIntensity, easing.transform(x)))
        },
        center = center,
        radius = radius,
    )
}

private fun requireIntensity(property: String, value: Float) {
    require(value.isFinite() && value in 0f..1f) {
        "$property must be finite and in 0f..1f"
    }
}
