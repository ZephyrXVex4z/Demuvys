// Copyright 2024, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// merged common/android helpers, replaced androidx.tracing with android.os.Trace,
// and removed KMP/Skiko platform abstractions.

@file:Suppress("NOTHING_TO_INLINE")
@file:OptIn(InternalHazeApi::class)

package com.example.vendor.haze

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.BlendMode as AndroidBlendMode
import android.os.Build
import android.os.Trace
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isFinite
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.DisposableHandle
import kotlin.jvm.JvmInline

/** Marks Haze APIs that are experimental and may evolve. */
@RequiresOptIn(message = "Experimental Haze API", level = RequiresOptIn.Level.WARNING)
public annotation class ExperimentalHazeApi

/** Marks declarations reserved for Haze's internal implementation. */
@RequiresOptIn(
    message = "This is an internal Haze API and should not be used directly.",
)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.TYPEALIAS,
)
@Retention(AnnotationRetention.BINARY)
public annotation class InternalHazeApi

@InternalHazeApi
public typealias PlatformContext = Context

@InternalHazeApi
public fun CompositionLocalConsumerModifierNode.requirePlatformContext(): PlatformContext =
    currentValueOf(LocalContext)

@JvmInline
@InternalHazeApi
public value class Bitmask(private val value: Int = 0) {
    public operator fun plus(flag: Int): Bitmask = Bitmask(value or flag)
    public operator fun minus(flag: Int): Bitmask = Bitmask(value and flag.inv())
    public operator fun contains(flag: Int): Boolean = (flag and value) == flag
    public fun any(flag: Int): Boolean = (flag and value) != 0
    public fun isEmpty(): Boolean = value == 0
}

@InternalHazeApi
public inline fun <R> trace(sectionName: String, block: () -> R): R {
    Trace.beginSection(sectionName.take(127))
    return try {
        block()
    } finally {
        Trace.endSection()
    }
}

public object HazeLogger {
    public var enabled: Boolean = false

    @InternalHazeApi
    public inline fun d(tag: String, crossinline message: () -> String) {
        if (enabled) logEnabled(tag, null) { message() }
    }

    @InternalHazeApi
    public inline fun d(tag: String, throwable: Throwable?, crossinline message: () -> String) {
        if (enabled) logEnabled(tag, throwable) { message() }
    }

    @PublishedApi
    internal fun logEnabled(tag: String, throwable: Throwable?, message: () -> String) {
        Snapshot.withoutReadObservation {
            val formatted = buildString {
                append(message())
                if (throwable != null) {
                    append(". Throwable: ")
                    append(throwable)
                }
            }
            Log.d(tag, formatted)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
@InternalHazeApi
public fun BlendMode.toAndroidBlendMode(): AndroidBlendMode = when (this) {
    BlendMode.Clear -> AndroidBlendMode.CLEAR
    BlendMode.Src -> AndroidBlendMode.SRC
    BlendMode.Dst -> AndroidBlendMode.DST
    BlendMode.SrcOver -> AndroidBlendMode.SRC_OVER
    BlendMode.DstOver -> AndroidBlendMode.DST_OVER
    BlendMode.SrcIn -> AndroidBlendMode.SRC_IN
    BlendMode.DstIn -> AndroidBlendMode.DST_IN
    BlendMode.SrcOut -> AndroidBlendMode.SRC_OUT
    BlendMode.DstOut -> AndroidBlendMode.DST_OUT
    BlendMode.SrcAtop -> AndroidBlendMode.SRC_ATOP
    BlendMode.DstAtop -> AndroidBlendMode.DST_ATOP
    BlendMode.Xor -> AndroidBlendMode.XOR
    BlendMode.Plus -> AndroidBlendMode.PLUS
    BlendMode.Modulate -> AndroidBlendMode.MODULATE
    BlendMode.Screen -> AndroidBlendMode.SCREEN
    BlendMode.Overlay -> AndroidBlendMode.OVERLAY
    BlendMode.Darken -> AndroidBlendMode.DARKEN
    BlendMode.Lighten -> AndroidBlendMode.LIGHTEN
    BlendMode.ColorDodge -> AndroidBlendMode.COLOR_DODGE
    BlendMode.ColorBurn -> AndroidBlendMode.COLOR_BURN
    BlendMode.Hardlight -> AndroidBlendMode.HARD_LIGHT
    BlendMode.Softlight -> AndroidBlendMode.SOFT_LIGHT
    BlendMode.Difference -> AndroidBlendMode.DIFFERENCE
    BlendMode.Exclusion -> AndroidBlendMode.EXCLUSION
    BlendMode.Multiply -> AndroidBlendMode.MULTIPLY
    BlendMode.Hue -> AndroidBlendMode.HUE
    BlendMode.Saturation -> AndroidBlendMode.SATURATION
    BlendMode.Color -> AndroidBlendMode.COLOR
    BlendMode.Luminosity -> AndroidBlendMode.LUMINOSITY
    else -> AndroidBlendMode.SRC_OVER
}

@InternalHazeApi
public fun ColorFilter.toPlatformColorFilter(): PlatformColorFilter = asAndroidColorFilter()

public enum class TrimMemoryLevel(public val severity: Int) {
    UI_HIDDEN(severity = 10),
    BACKGROUND(severity = 20),
    MODERATE(severity = 40),
    COMPLETE(severity = 80),
}

@Suppress("DEPRECATION")
internal fun registerTrimMemoryCallback(
    context: PlatformContext,
    callback: (TrimMemoryLevel) -> Unit,
): DisposableHandle {
    val cb = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            callback(level.toTrimMemoryLevel())
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        override fun onLowMemory() = callback(TrimMemoryLevel.COMPLETE)
    }
    context.registerComponentCallbacks(cb)
    return DisposableHandle {
        runCatching { context.unregisterComponentCallbacks(cb) }
    }
}

@Suppress("DEPRECATION")
internal fun Int.toTrimMemoryLevel(sdkInt: Int = Build.VERSION.SDK_INT): TrimMemoryLevel = when {
    this >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> TrimMemoryLevel.COMPLETE
    this >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> TrimMemoryLevel.MODERATE
    this >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && sdkInt >= 34 -> TrimMemoryLevel.MODERATE
    this >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> TrimMemoryLevel.BACKGROUND
    this >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> TrimMemoryLevel.UI_HIDDEN
    this >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> TrimMemoryLevel.COMPLETE
    this >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> TrimMemoryLevel.MODERATE
    this >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> TrimMemoryLevel.BACKGROUND
    else -> TrimMemoryLevel.UI_HIDDEN
}

internal fun ContentDrawScope.drawContentSafely() {
    try {
        drawContent()
    } catch (e: Exception) {
        val message = e.message.orEmpty()
        if ("mViewFlags" in message || "LayoutNode" in message) {
            HazeLogger.d("ContentDrawScope", e) { "Error whilst drawing content" }
        } else {
            throw e
        }
    }
}

internal fun LayoutCoordinates.safePositionOnScreen(): Offset = try {
    positionOnScreen()
} catch (_: Exception) {
    Offset.Unspecified
}

internal fun LayoutCoordinates.safeTransformToScreen(): Matrix? =
    Matrix().takeIf { safeTransformToScreen(it) }

internal fun LayoutCoordinates.safeTransformToScreen(matrix: Matrix): Boolean = try {
    matrix.reset()
    transformToScreen(matrix)
    true
} catch (_: Exception) {
    false
}

internal fun LayoutCoordinates.positionForHaze(
    strategy: HazePositionStrategy,
): Offset = when (strategy) {
    HazePositionStrategy.Local, HazePositionStrategy.Auto -> try {
        positionInRoot()
    } catch (_: Exception) {
        Offset.Unspecified
    }
    HazePositionStrategy.Screen -> safePositionOnScreen()
}

internal fun LayoutCoordinates.transformToRoot(): Matrix = Matrix().also { transformToRoot(it) }

internal fun LayoutCoordinates.transformToRoot(matrix: Matrix) {
    matrix.reset()
    try {
        findRootCoordinates().transformFrom(this, matrix)
    } catch (_: Exception) {
        // Fallback identity when root coordinate lookup fails in detached trees
    }
}

internal fun LayoutCoordinates.transformToScreenOrRoot(matrix: Matrix) {
    if (!safeTransformToScreen(matrix)) transformToRoot(matrix)
}

internal fun CompositionLocalConsumerModifierNode.getWindowId(): Any? = try {
    currentValueOf(LocalView).windowId
} catch (_: Exception) {
    null
}

@InternalHazeApi
public inline fun DrawScope.translate(
    offset: Offset,
    block: DrawScope.() -> Unit,
) {
    if (offset.isFinite && offset != Offset.Zero) {
        translate(offset.x, offset.y, block)
    } else {
        block()
    }
}

internal inline fun <T> T.letIf(condition: Boolean, block: (T) -> T): T =
    if (condition) block(this) else this
