// Copyright 2023, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// replaced kotlin.concurrent.atomics.AtomicBoolean with java.util.concurrent.atomic.AtomicBoolean
// and removed Compose 1.8 GraphicsLayer.setOutsets.

@file:OptIn(InternalHazeApi::class, ExperimentalHazeApi::class)

package com.example.vendor.haze

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

internal enum class HazeTraversableNodeKeys {
    Effect,
    Source,
}

internal data class HazeSourceElement(
    val state: HazeState,
    val zIndex: Float = 0f,
    val key: Any? = null,
    val inputSharing: HazeInputSharing = HazeInputSharing.Never,
) : ModifierNodeElement<HazeSourceNode>() {
    override fun create(): HazeSourceNode = HazeSourceNode(
        state = state,
        zIndex = zIndex,
        key = key,
        inputSharing = inputSharing,
    )

    override fun update(node: HazeSourceNode) {
        node.state = state
        node.zIndex = zIndex
        node.key = key
        node.inputSharing = inputSharing
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "hazeSource"
        properties["zIndex"] = zIndex
        properties["key"] = key
        properties["inputSharing"] = inputSharing
    }
}

internal class HazeSourceNode(
    state: HazeState,
    zIndex: Float = 0f,
    key: Any? = null,
    inputSharing: HazeInputSharing = HazeInputSharing.Never,
) : Modifier.Node(),
    CompositionLocalConsumerModifierNode,
    GlobalPositionAwareModifierNode,
    LayoutAwareModifierNode,
    LayoutModifierNode,
    DrawModifierNode,
    TraversableNode,
    ObserverModifierNode {

    override val traverseKey: Any get() = HazeTraversableNodeKeys.Source
    internal val area = HazeArea()

    init {
        area.zIndex = zIndex
        area.key = key
    }

    internal var zIndex: Float = zIndex
        set(value) {
            field = value
            area.zIndex = value
        }

    internal var state: HazeState = state
        set(value) {
            if (value === field) return
            val attachedToState = area in field.areas
            if (attachedToState) {
                field.removeArea(area)
            }
            field = value
            if (attachedToState) {
                value.addArea(area)
            }
            if (isAttached) {
                onObservedReadsChanged()
                invalidateDraw()
                invalidatePlacement()
            }
        }

    internal var key: Any?
        get() = area.key
        set(value) {
            area.key = value
        }

    internal var inputSharing: HazeInputSharing by mutableStateOf(inputSharing)

    private var hasCaptureDemand = false
    private var preDrawJob: Job? = null
    private var regularPreDrawPending = false
    private var snapshotApplyPending = false
    private var snapshotApplyObserver: ObserverHandle? = null

    override val shouldAutoInvalidate: Boolean = false

    override fun onAttach() {
        HazeLogger.d(TAG) { "onAttach. Adding HazeArea: $area" }
        state.addArea(area)
        clearHazeAreaLayerOnStop()
        onObservedReadsChanged()
    }

    override fun onObservedReadsChanged() {
        var observedCaptureDemand = false
        observeReads {
            observedCaptureDemand = state.hasSourceDemand
            if (area.preDrawListeners.isEmpty()) {
                disablePreDrawListener()
            } else {
                enablePreDrawListener()
            }
        }
        if (hasCaptureDemand != observedCaptureDemand) {
            hasCaptureDemand = observedCaptureDemand
            if (hasCaptureDemand) {
                invalidateDraw()
            } else {
                area.releaseLayer()
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (state.hasSourceDemand && area.hasCaptureDemand) {
                placeable.placeWithLayer(0, 0)
            } else {
                placeable.place(0, 0)
            }
        }
    }

    private fun enablePreDrawListener() {
        if (area.preDrawListeners.keys.any { it.needsSnapshotApplyObservation(area) }) {
            enableSnapshotApplyObserver()
        } else {
            disableSnapshotApplyObserver()
        }
        schedulePreDraw()
    }

    private fun enableSnapshotApplyObserver() {
        if (snapshotApplyObserver != null || !isAttached) return
        val nodeScope = coroutineScope
        val dispatchPending = AtomicBoolean(false)

        snapshotApplyObserver = Snapshot.registerApplyObserver { _, _ ->
            if (!isAttached) return@registerApplyObserver
            if (!dispatchPending.compareAndSet(false, true)) return@registerApplyObserver

            nodeScope.launch {
                dispatchPending.set(false)
                if (isAttached) {
                    schedulePreDraw(snapshotApplied = true)
                }
            }
        }
    }

    private fun disableSnapshotApplyObserver() {
        snapshotApplyObserver?.dispose()
        snapshotApplyObserver = null
    }

    private fun schedulePreDraw(snapshotApplied: Boolean = false) {
        if (!isAttached || area.preDrawListeners.isEmpty()) return
        if (snapshotApplied) {
            snapshotApplyPending = true
        } else {
            regularPreDrawPending = true
        }
        if (preDrawJob?.isActive != true) {
            preDrawJob = launchPreDraw()
        }
    }

    private fun launchPreDraw(): Job = coroutineScope.launch {
        withFrameNanos {
            val regularPreDraw = regularPreDrawPending
            val snapshotApplied = snapshotApplyPending
            regularPreDrawPending = false
            snapshotApplyPending = false
            area.notifyPreDrawListeners(
                regularPreDraw = regularPreDraw,
                snapshotApplied = snapshotApplied,
            )
        }
    }

    private fun disablePreDrawListener() {
        disableSnapshotApplyObserver()
        regularPreDrawPending = false
        snapshotApplyPending = false
        preDrawJob?.cancel()
        preDrawJob = null
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        Snapshot.withoutReadObservation {
            onPositioned(
                coordinates = coordinates,
                source = "onPlaced",
                updateScreenPosition = area.coordinates.screenPosition.isUnspecified,
            )
            if (Build.VERSION.SDK_INT < 31 && area.contentLayer != null) {
                area.releaseLayer()
                invalidateDraw()
            }
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        onPositioned(
            coordinates = coordinates,
            source = "onGloballyPositioned",
            updateScreenPosition = true,
        )
    }

    private fun onPositioned(
        coordinates: LayoutCoordinates,
        source: String,
        updateScreenPosition: Boolean,
    ) {
        if (!isAttached) return

        area.updateLayoutCoordinates(coordinates)
        area.coordinates.localPosition = try {
            coordinates.positionInRoot()
        } catch (_: Exception) {
            androidx.compose.ui.geometry.Offset.Unspecified
        }
        if (updateScreenPosition) {
            area.coordinates.screenPosition = coordinates.safePositionOnScreen()
        }
        area.size = coordinates.size.toSize()
        area.windowId = getWindowId()

        HazeLogger.d(TAG) {
            "$source: localPosition=${area.coordinates.localPosition}, " +
                "screenPosition=${area.coordinates.screenPosition}, size=${area.size}"
        }
    }

    override fun ContentDrawScope.draw() {
        var isContentDrawing = false
        try {
            if (!isAttached) return

            if (!hasCaptureDemand || !area.hasCaptureDemand) {
                area.releaseLayer()
                drawContentSafely()
                return
            }

            isContentDrawing = true
            area.contentDrawing = true

            if (size.minDimension.roundToInt() >= 1) {
                val graphicsContext = currentValueOf(LocalGraphicsContext)
                val contentLayer = area.contentLayer
                    ?.takeUnless { it.isReleased }
                    ?: graphicsContext.createGraphicsLayer().also {
                        area.contentLayer = it
                    }

                val sharing = inputSharing.isActive(area.captureConsumerCount)
                contentLayer.compositingStrategy =
                    if (sharing) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                area.inputBounds = null

                trace("HazeSource.record") {
                    contentLayer.record {
                        this@draw.drawContentSafely()
                    }
                }

                area.contentVersion++
                drawLayer(contentLayer)
            } else {
                area.releaseLayer()
                drawContentSafely()
            }
        } finally {
            if (isContentDrawing) {
                area.contentDrawing = false
            }
            Snapshot.withoutReadObservation {
                if (area.preDrawListeners.isNotEmpty()) {
                    enablePreDrawListener()
                }
            }
        }
    }

    override fun onDetach() {
        disablePreDrawListener()
        area.reset()
        area.releaseLayer()
        state.removeArea(area)
    }

    override fun onReset() {
        invalidatePlacement()
        disablePreDrawListener()
        area.releaseLayer()
        area.reset()
    }

    internal fun HazeArea.releaseLayer() {
        if (contentLayer != null) releaseContentLayer(currentValueOf(LocalGraphicsContext))
    }

    private fun clearHazeAreaLayerOnStop() {
        val activity = currentValueOf(LocalContext).findActivityOrNull() ?: return
        coroutineScope.launch {
            activity.lifecycle.currentStateFlow.collect { lifecycleState ->
                if (lifecycleState <= Lifecycle.State.CREATED) {
                    area.releaseLayer()
                }
            }
        }
    }

    private companion object {
        const val TAG = "HazeSource"
    }
}

private tailrec fun Context.findActivityOrNull(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}
