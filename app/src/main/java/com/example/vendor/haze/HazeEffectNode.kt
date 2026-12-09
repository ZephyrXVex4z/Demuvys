// Copyright 2024, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// removed Compose 1.8 UnplacedAwareModifierNode, experimental API 37.2 backdrop renderer, and relocation surface owner.

@file:OptIn(ExperimentalHazeApi::class, InternalHazeApi::class)
@file:Suppress("UNCHECKED_CAST")

package com.example.vendor.haze

import android.os.Build
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toIntSize
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.math.max
import kotlin.math.min

internal class HazeEffectNode :
    DelegatingNode(),
    CompositionLocalConsumerModifierNode,
    GlobalPositionAwareModifierNode,
    LayoutAwareModifierNode,
    ObserverModifierNode,
    DrawModifierNode,
    TraversableNode {

    override val traverseKey: Any get() = HazeTraversableNodeKeys.Effect
    override val shouldAutoInvalidate: Boolean = false

    internal var dirtyTracker = Bitmask(DirtyFields.Areas)

    internal var state: HazeState? = null
        set(value) {
            if (value != field) {
                clearRetainedOutput()
                dirtyTracker += DirtyFields.Areas
                field = value
                reconcileSourceDemand()
            }
        }

    internal var explicitInput: HazeInput? = null
        set(value) {
            if (value != field) {
                val previousInput = field
                val previousSources = resolvedSourcesInput()
                field = value
                if (isAttached && previousInput === HazeInput.Content) {
                    contentDrawArea.releaseContentLayer(requireGraphicsContext())
                }
                refreshResolvedSourcesInput(previousSources)
            }
        }

    private val captureConsumer = Any()
    private var captureDemandAreas: List<HazeArea> = emptyList()
    private var preDrawListenerAreas: List<HazeArea> = emptyList()

    private fun resolvedSourcesInput(): HazeInput.Sources? = when (val input = explicitInput) {
        is HazeInput.Sources -> input
        is HazeInput.Backdrop -> input.fallback
        HazeInput.Content, null -> null
    }

    private fun refreshResolvedSourcesInput(previous: HazeInput.Sources?) {
        val current = resolvedSourcesInput()
        if (previous == null || current == null || previous.state !== current.state) {
            clearRetainedOutput()
        }
        sourceSelectionSnapshotObserver?.clear(sourceSelectionObservationScope)
        if (current?.selection?.hasRefinements() != true) {
            stopSourceSelectionSnapshotObserver()
        }
        retainOutputWhenSourceUnavailable = current?.retention?.keepsLastFrame() ?: true
        state = current?.state
        dirtyTracker += DirtyFields.Areas
        syncCaptureDemand()
    }

    private var needsPreDrawInvalidation = false
    private var needsDirtyFieldsInvalidation = false
    private var needsVisualEffectInvalidation = false
    private var needsNextFrameVisualEffectInvalidation = false
    private var needsNextFrameLayerBounds = false
    private var layerBoundsRefreshPending = false
    private var needsContentInvalidation = false
    private val sourceDemandKey = Any()
    private var sourceDemandState: HazeState? = null
    private var hasRenderedTypedSourceOutput = false
    private var lastInputSnapshot: HazeEffectInputSnapshotImpl? = null
    private var inputCaptureGeneration = 0L
    private var isDrawing = false
    private var lastKnownCoordinates: LayoutCoordinates? = null
    private var observedUpdateCompleted = false

    private val geometryObserver = delegate(
        HazeEffectGeometryObserverNode {
            refreshGeometry(fromObserver = true)
        },
    )

    private var screenToEffectTransform: Matrix? = null
    private var sourceSelectionSnapshotObserver: SnapshotStateObserver? = null
    private var sourceSelectionObserverGeneration: Int = 0
    private val sourceSelectionObservationScope = Any()
    private val onObservedSourceSelectionChanged: (Any) -> Unit = {
        dirtyTracker += DirtyFields.Areas
        update()
    }

    private fun getOrCreateSourceSelectionSnapshotObserver(): SnapshotStateObserver {
        sourceSelectionSnapshotObserver?.let { return it }
        val observerGeneration = ++sourceSelectionObserverGeneration
        val attachedScope = coroutineScope
        return SnapshotStateObserver { command ->
            attachedScope.launch {
                if (isAttached && sourceSelectionObserverGeneration == observerGeneration) {
                    command()
                }
            }
        }.also {
            sourceSelectionSnapshotObserver = it
            it.start()
        }
    }

    private fun stopSourceSelectionSnapshotObserver() {
        sourceSelectionObserverGeneration++
        sourceSelectionSnapshotObserver?.stop()
        sourceSelectionSnapshotObserver = null
    }

    private var _position: Offset = Offset.Unspecified
    internal val position: Offset get() = _position
    internal var rootBounds: Rect = Rect.Zero

    private val areaTransforms = mutableMapOf<HazeArea, Matrix>()
    private val areaTransformScratch = Matrix()

    private var _size: Size = Size.Unspecified
        set(value) {
            if (value != field) {
                invalidateRetainedOutput()
                dirtyTracker += DirtyFields.Size
                field = value
            }
        }
    internal val size: Size get() = _size

    private var _layerSize: Size = Size.Unspecified
        set(value) {
            if (value != field) {
                invalidateRetainedOutput()
                dirtyTracker += DirtyFields.LayerSize
                field = value
            }
        }
    internal val layerSize: Size get() = _layerSize

    private var _layerOffset: Offset = Offset.Zero
        set(value) {
            if (value != field) {
                invalidateRetainedOutput()
                dirtyTracker += DirtyFields.LayerOffset
                field = value
            }
        }
    internal val layerOffset: Offset get() = _layerOffset

    private var visibleLayerBounds: Rect = Rect.Zero
        set(value) {
            if (value != field) {
                dirtyTracker += DirtyFields.VisibleLayerBounds
                field = value
            }
        }

    internal var windowId: Any? = null
    internal var resolvedPositionStrategy: HazePositionStrategy = HazePositionStrategy.Local

    private val typedLifecycleScope: HazeEffectLifecycleScopeImpl by lazy(LazyThreadSafetyMode.NONE) {
        HazeEffectLifecycleScopeImpl(this)
    }

    internal var lastSeenStateAreas: List<HazeArea> = emptyList()
        private set
    private var lastSeenSelectionVersions = IntArray(0)

    private var _areas: List<HazeArea> = emptyList()
        set(value) {
            if (value != field) {
                dirtyTracker += DirtyFields.Areas
                field = value
                syncCaptureDemand()
            }
        }
    internal val areas: List<HazeArea> get() = _areas

    private fun syncPreDrawListeners() {
        val desiredAreas = if (isAttached && shouldUsePreDrawListener()) _areas else emptyList()
        if (desiredAreas === preDrawListenerAreas) return
        for (area in preDrawListenerAreas) {
            if (area !in desiredAreas) area.preDrawListeners.remove(areaPreDrawListener)
        }
        for (area in desiredAreas) {
            if (area !in preDrawListenerAreas) area.preDrawListeners[areaPreDrawListener] = Unit
        }
        preDrawListenerAreas = desiredAreas
    }

    private fun syncCaptureDemand() {
        val desiredAreas = if (resolvedSourcesInput() != null) _areas else emptyList()
        for (area in captureDemandAreas) {
            if (area !in desiredAreas) area.removeCaptureConsumer(captureConsumer)
        }
        for (area in desiredAreas) {
            if (area !in captureDemandAreas) area.addCaptureConsumer(captureConsumer)
        }
        captureDemandAreas = desiredAreas
    }

    private val lazyContentDrawArea = lazy { HazeArea() }
    private val contentDrawArea by lazyContentDrawArea
    internal val hasContentDrawArea: Boolean get() = lazyContentDrawArea.isInitialized()

    private var typedEffectFactory: Any? = null
    private var typedEffectStyle: Any? = null
    private var typedEffectSampling: HazeSampling = HazeSampling.Default
    internal var typedEffectRenderer: HazeEffectRenderer<Any?>? = null
        private set
    private var typedRendererAttached: Boolean = false
    private var createTypedRenderer: (() -> HazeEffectRenderer<Any?>)? = null

    internal fun <Style> updateTypedEffect(
        factory: HazeEffectFactory<Style>,
        style: Style,
        sampling: HazeSampling,
    ) {
        val createRenderer = { factory.createRenderer() as HazeEffectRenderer<Any?> }
        if (typedEffectFactory !== factory) {
            val newRenderer = createRenderer()
            clearRetainedOutput()
            disposeTypedRenderer()
            if (isAttached) {
                attachTypedRenderer(newRenderer)
            }
            typedEffectFactory = factory
            typedEffectStyle = style
            typedEffectSampling = sampling
            typedEffectRenderer = newRenderer
            createTypedRenderer = createRenderer
            if (isAttached) {
                typedRendererAttached = true
                updateTypedRenderer()
            }
            dirtyTracker += DirtyFields.VisualEffectLayerBounds
            layerBoundsRefreshPending = true
            if (isAttached) {
                invalidateVisualEffectDraw()
            }
        } else if (typedEffectStyle != style || typedEffectSampling != sampling) {
            typedEffectStyle = style
            typedEffectSampling = sampling
            invalidateVisualEffectLayerBounds()
        } else {
            createTypedRenderer = createRenderer
        }
    }

    private fun attachTypedRenderer(renderer: HazeEffectRenderer<Any?>) {
        (renderer as? HazeEffectRendererLifecycle<Any?>)?.attach(typedLifecycleScope)
    }

    private fun updateTypedRenderer() {
        val renderer = typedEffectRenderer ?: return
        typedLifecycleScope.recordUpdate {
            (renderer as? HazeEffectRendererLifecycle<Any?>)?.update(
                scope = typedLifecycleScope,
                style = typedEffectStyle,
                sampling = typedEffectSampling,
            )
        }
    }

    private fun disposeTypedRenderer() {
        typedLifecycleScope.clearLocals()
        val renderer = typedEffectRenderer ?: return
        val wasAttached = typedRendererAttached
        typedEffectRenderer = null
        typedRendererAttached = false
        if (wasAttached) {
            try {
                (renderer as? HazeEffectRendererLifecycle<Any?>)?.detach()
            } finally {
                renderer.dispose()
            }
        } else {
            renderer.dispose()
        }
    }

    internal var expandLayerBounds: Boolean = true
        set(value) {
            if (value != field) {
                dirtyTracker += DirtyFields.ExpandLayer
                field = value
            }
        }

    private var retainOutputWhenSourceUnavailable: Boolean = true
    private val areaPreDrawListener by lazy(LazyThreadSafetyMode.NONE) {
        OnPreDrawListener(
            effectWindowId = { windowId },
            onPreDraw = { invalidateInputCapture ->
                if (invalidateInputCapture) inputCaptureGeneration++
                if (!needsPreDrawInvalidation) {
                    needsPreDrawInvalidation = true
                    invalidateDraw()
                }
            },
        )
    }

    internal fun update() {
        if (!isAttached) return
        onObservedReadsChanged()
    }

    private var lifecycle: Lifecycle? = null
    private var trimMemoryCallbackDisposable: DisposableHandle? = null

    override fun onAttach() {
        lifecycle = currentValueOf(LocalLifecycleOwner).lifecycle
        val previousSources = resolvedSourcesInput()
        refreshResolvedSourcesInput(previousSources)
        val typedRenderer = typedEffectRenderer ?: createTypedRenderer?.invoke()?.also {
            typedEffectRenderer = it
        }
        checkNotNull(typedRenderer) { "A typed Haze renderer must be configured before attachment" }
        attachTypedRenderer(typedRenderer)
        typedRendererAttached = true
        updateTypedRenderer()
        rebindTrimMemoryCallback()
        update()
        reconcileSourceDemand()

        val coordinates = requireLayoutCoordinates()
        if (coordinates.isAttached && coordinates.size != IntSize.Zero) {
            onPositioned(coordinates, fromPlacement = false)
        }
    }

    override fun onDetach() {
        unregisterSourceDemand()
        stopSourceSelectionSnapshotObserver()
        trimMemoryCallbackDisposable?.dispose()
        trimMemoryCallbackDisposable = null
        lifecycle = null
        resetPendingInvalidations()
        _areas = emptyList()
        syncPreDrawListeners()
        areaTransforms.clear()
        lastSeenStateAreas = emptyList()
        if (hasContentDrawArea) contentDrawArea.releaseContentLayer(requireGraphicsContext())
        clearRetainedOutput()
        lastKnownCoordinates = null
        observedUpdateCompleted = false
        visibleLayerBounds = Rect.Zero
        screenToEffectTransform = null
        lastInputSnapshot = null
        disposeTypedRenderer()
        typedEffectRenderer = null
    }

    private fun reconcileSourceDemand() {
        val demandState = resolvedSourcesInput()?.state
        if (!isAttached) return
        if (sourceDemandState !== demandState) {
            sourceDemandState?.removeSourceDemand(sourceDemandKey)
            demandState?.addSourceDemand(sourceDemandKey)
            sourceDemandState = demandState
        }
    }

    private fun unregisterSourceDemand() {
        sourceDemandState?.removeSourceDemand(sourceDemandKey)
        sourceDemandState = null
    }

    override fun onObservedReadsChanged() {
        refreshObservedReads()
    }

    private fun refreshObservedReads() {
        observedUpdateCompleted = false
        observeReads(::updateConfiguration)
    }

    private fun refreshGeometry(fromObserver: Boolean = false) {
        if (!isAttached) return
        val membershipChanged = Snapshot.withoutReadObservation {
            val stateAreas = state?.areas
            stateAreas != null && !stateAreasMatchLastSeen(stateAreas)
        }
        if (membershipChanged) {
            if (!fromObserver) refreshObservedReads()
            return
        }
        if (!observeGeometry()) observedUpdateCompleted = false
    }

    private fun observeGeometry(): Boolean {
        var completed = false
        Snapshot.withoutReadObservation {
            geometryObserver.observe { completed = updateGeometry() }
        }
        return completed
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        Snapshot.withoutReadObservation {
            lastKnownCoordinates = coordinates
            if (resolvedPositionStrategy != HazePositionStrategy.Screen || position.isUnspecified) {
                onPositioned(coordinates, fromPlacement = true)
            }
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        onPositioned(coordinates, fromPlacement = false)
    }

    private fun onPositioned(coordinates: LayoutCoordinates, fromPlacement: Boolean) {
        if (!isAttached) return
        lastKnownCoordinates = coordinates
        val previousSize = _size
        updatePositionGeometry(coordinates, if (fromPlacement) "onPlaced" else "onGloballyPositioned")
        if (!observedUpdateCompleted || _size != previousSize) {
            refreshObservedReads()
        } else {
            refreshGeometry()
        }
    }

    private fun updatePositionGeometry(coordinates: LayoutCoordinates, source: String) {
        _position = coordinates.positionForHaze(resolvedPositionStrategy)
        _size = coordinates.size.toSize()
        windowId = getWindowId()
        screenToEffectTransform = if (resolvedPositionStrategy == HazePositionStrategy.Screen) {
            coordinates.safeTransformToScreen()?.also { it.invert() }
        } else {
            null
        }

        val rootLayoutCoords = try {
            coordinates.findRootCoordinates()
        } catch (_: Exception) {
            null
        }
        rootBounds = if (rootLayoutCoords != null && rootLayoutCoords.isAttached) {
            Rect(
                offset = rootLayoutCoords.positionForHaze(resolvedPositionStrategy),
                size = rootLayoutCoords.size.toSize(),
            )
        } else {
            Rect.Zero
        }

        HazeLogger.d(TAG) { "$source: position=$position, size=$size" }
    }

    override fun ContentDrawScope.draw() {
        if (isAttached) updateLifecycle(currentValueOf(LocalLifecycleOwner).lifecycle)
        try {
            if (!isAttached) return
            if (layerBoundsRefreshPending || typedLifecycleScope.localsChanged()) {
                refreshObservedReads()
            }
            isDrawing = true
            for (area in areas) {
                if (area.isContentDrawing) {
                    // Guard against recursive draw if an ancestor shares the same HazeState
                    drawContentSafely()
                    return
                }
            }

            if (this@HazeEffectNode.size.isSpecified && this@HazeEffectNode.layerSize.isSpecified) {
                val shouldPrepareDraw = shouldPrepareEffectDraw()
                when {
                    state != null -> drawSourceBackedEffect(shouldPrepareDraw)
                    explicitInput === HazeInput.Content && shouldPrepareDraw -> drawContentEffect()
                    else -> drawContentSafely()
                }
            } else {
                drawContentSafely()
            }
        } finally {
            isDrawing = false
            onPostDraw()
        }
    }

    private fun ContentDrawScope.drawSourceBackedEffect(shouldPrepareDraw: Boolean) {
        val hasDrawableSourceLayers = hasDrawableSourceLayers()
        if (!retainOutputWhenSourceUnavailable && !hasDrawableSourceLayers) {
            clearRetainedOutput()
        }

        val scope = if (shouldDrawEffect(shouldPrepareDraw, hasDrawableSourceLayers)) effectDrawScope() else null
        if (scope != null) {
            prepareEffectDraw(scope)
            drawEffect(scope)
            if (typedEffectRenderer != null && hasDrawableSourceLayers) {
                hasRenderedTypedSourceOutput = true
            }
        }
        drawContentSafely()
        if (scope != null) {
            drawEffectForeground(scope)
        }
    }

    private fun shouldDrawEffect(
        shouldPrepareDraw: Boolean,
        hasDrawableSourceLayers: Boolean = hasDrawableSourceLayers(),
    ): Boolean = shouldPrepareDraw && when {
        state == null -> true
        retainOutputWhenSourceUnavailable -> areas.isNotEmpty() || shouldDrawRetainedOutput()
        else -> hasDrawableSourceLayers
    }

    private fun ContentDrawScope.drawContentEffect() {
        recordSurfaceContent()
        val contentLayer = contentDrawArea.contentLayer ?: run {
            drawContentSafely()
            return
        }
        val scope = effectDrawScope()
        prepareEffectDraw(scope)
        if (shouldDrawContentBehindEffect()) {
            drawLayer(contentLayer)
        }
        drawEffect(scope)
        drawEffectForeground(scope)
    }

    private fun ContentDrawScope.recordSurfaceContent() {
        val contentLayer = contentDrawArea.contentLayer
            ?.takeUnless { it.isReleased }
            ?: requireGraphicsContext().createGraphicsLayer().also {
                contentDrawArea.contentLayer = it
            }
        contentLayer.record(size.toIntSize()) {
            this@recordSurfaceContent.drawContentSafely()
        }
        val effectOnlyDraw = needsVisualEffectInvalidation &&
            !needsPreDrawInvalidation &&
            !needsDirtyFieldsInvalidation &&
            !needsContentInvalidation
        if (!effectOnlyDraw) {
            contentDrawArea.contentVersion++
        }
    }

    private fun shouldPrepareEffectDraw(): Boolean {
        val renderer = typedEffectRenderer ?: return true
        val hooks = renderer as? HazeEffectRendererDrawHooks<Any?> ?: return true
        return hooks.shouldPrepareDraw(typedEffectStyle)
    }

    private fun prepareEffectDraw(scope: HazeEffectDrawScopeImpl) {
        val renderer = typedEffectRenderer ?: return
        val hooks = renderer as? HazeEffectRendererDrawHooks<Any?> ?: return
        with(hooks) { scope.prepareDraw(typedEffectStyle) }
    }

    private fun ContentDrawScope.effectDrawScope() =
        HazeEffectDrawScopeImpl(this, this@HazeEffectNode, typedEffectSampling)

    private fun drawEffect(scope: HazeEffectDrawScopeImpl) {
        val renderer = typedEffectRenderer ?: return
        with(renderer) { scope.draw(typedEffectStyle) }
    }

    private fun drawEffectForeground(scope: HazeEffectDrawScopeImpl) {
        val renderer = typedEffectRenderer ?: return
        val hooks = renderer as? HazeEffectRendererDrawHooks<Any?> ?: return
        with(hooks) { scope.drawForeground(typedEffectStyle) }
    }

    private fun shouldDrawContentBehindEffect(): Boolean {
        val renderer = typedEffectRenderer ?: return false
        return (renderer as? HazeEffectRendererDrawHooks<Any?>)?.shouldDrawContentBehind() == true
    }

    private fun updateConfiguration(): Unit = trace("HazeEffectNode-updateConfiguration") {
        if (!isAttached) return@trace
        windowId = getWindowId()

        val state = this.state
        if (state != null) {
            val stateAreas = state.areas
            if (!stateAreasMatchLastSeen(stateAreas)) {
                lastSeenStateAreas = stateAreas.toList()
                if (lastSeenSelectionVersions.size < stateAreas.size) {
                    lastSeenSelectionVersions = IntArray(stateAreas.size)
                }
                for (i in stateAreas.indices) {
                    lastSeenSelectionVersions[i] = stateAreas[i].selectionVersion
                }
                dirtyTracker += DirtyFields.Areas
            }

            if (DirtyFields.Areas in dirtyTracker) {
                val selection = checkNotNull(resolvedSourcesInput()).selection
                var nearestAncestorZIndex: Float? = null
                val ancestorAreas = mutableListOf<HazeArea>()
                if (selection.baseSelection() == HazeSourceSelection.Behind) {
                    traverseAncestors(HazeTraversableNodeKeys.Source) { node ->
                        val sourceNode = node as? HazeSourceNode
                        if (sourceNode?.state === state) {
                            if (nearestAncestorZIndex == null) nearestAncestorZIndex = sourceNode.zIndex
                            ancestorAreas += sourceNode.area
                        }
                        true
                    }
                }

                val relatedSources = stateAreas.mapNotNull { area ->
                    val metadata = HazeSourceMetadata(key = area.key, zIndex = area.zIndex)
                    val relationshipMatches = when (selection.baseSelection()) {
                        HazeSourceSelection.All -> true
                        HazeSourceSelection.Behind -> {
                            area !in ancestorAreas &&
                                (nearestAncestorZIndex == null || metadata.zIndex < nearestAncestorZIndex)
                        }
                        else -> false
                    }
                    if (relationshipMatches) area to metadata else null
                }

                val selectedSources = if (selection.hasRefinements()) {
                    Snapshot.withoutReadObservation {
                        lateinit var result: List<Pair<HazeArea, HazeSourceMetadata>>
                        getOrCreateSourceSelectionSnapshotObserver().observeReads(
                            sourceSelectionObservationScope,
                            onObservedSourceSelectionChanged,
                        ) {
                            result = relatedSources.filter { (_, metadata) ->
                                selection.matches(metadata)
                            }
                        }
                        result
                    }
                } else {
                    relatedSources
                }

                _areas = selectedSources
                    .sortedBy { (_, metadata) -> metadata.zIndex }
                    .map { (area) -> area }

                if (!retainOutputWhenSourceUnavailable && !Snapshot.withoutReadObservation { hasDrawableSourceLayers() }) {
                    clearRetainedOutput()
                }
            }
        } else if (explicitInput === HazeInput.Content) {
            lastSeenStateAreas = emptyList()
            _areas = listOf(contentDrawArea)
        } else {
            lastSeenStateAreas = emptyList()
            _areas = emptyList()
        }

        updateTypedRenderer()
        observedUpdateCompleted = observeGeometry()
    }

    private fun updateGeometry(): Boolean = trace("HazeEffectNode-updateGeometry") {
        if (!isAttached) return@trace true

        if (explicitInput === HazeInput.Content) {
            contentDrawArea.size = size
            contentDrawArea.coordinates.localPosition = position
            contentDrawArea.coordinates.screenPosition = position
            contentDrawArea.windowId = windowId
        }
        syncPreDrawListeners()

        state?.let { hazeState ->
            val effectRoot = lastKnownCoordinates?.takeIf { it.isAttached }?.let {
                runCatching { it.findRootCoordinates() }.getOrNull()
            }
            val hasDifferentRoot = effectRoot != null && _areas.any { area ->
                val sourceCoordinates = area.observedLayoutCoordinates
                val sourceRoot = area.rootCoordinates
                sourceCoordinates?.isAttached == true && sourceRoot?.isAttached == true && sourceRoot !== effectRoot
            }
            val newResolved = resolvePositionStrategy(
                configured = hazeState.positionStrategy,
                areas = _areas,
                windowId = windowId,
                hasDifferentRoot = hasDifferentRoot,
            )
            if (resolvedPositionStrategy != newResolved) {
                resolvedPositionStrategy = newResolved
                val coordinates = lastKnownCoordinates
                if (coordinates == null || !coordinates.isAttached) {
                    invalidateIfNeeded()
                    return@trace false
                }
                updatePositionGeometry(coordinates, "positionStrategyChanged")
            }
        }

        val effectRoot = localEffectRoot()
        updateAreaTransforms(effectRoot)

        layerBoundsRefreshPending = false
        val rootInEffect = rootBoundsInEffect(effectRoot)
        val canUseSources = state != null && size.isSpecified && position.isSpecified
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY

        if (canUseSources) {
            for (area in areas) {
                val bounds = areaBoundsInEffect(area) ?: continue
                left = min(left, bounds.left)
                top = min(top, bounds.top)
                right = max(right, bounds.right)
                bottom = max(bottom, bounds.bottom)
            }
        }

        if (canUseSources && left <= right && top <= bottom) {
            val nodeRect = Rect(Offset.Zero, size)
            val expanded = if (shouldExpandLayer()) {
                calculateEffectLayerBounds(nodeRect, requireDensity())
            } else {
                nodeRect.inflate(nodeClipOutsetPx())
            }
            val clippedLayerBounds = expanded
                .letIf(shouldClipToAreaBounds()) { rect ->
                    rect.intersect(left, top, right, bottom)
                }
                .intersect(rootInEffect.extendedToAreas(left, top, right, bottom))

            _layerSize = Size(
                width = clippedLayerBounds.width.coerceAtLeast(0f),
                height = clippedLayerBounds.height.coerceAtLeast(0f),
            )
            _layerOffset = Offset.Zero - clippedLayerBounds.topLeft
        } else if (shouldDrawRetainedOutput()) {
            // Keep previous layer bounds during temporary transition gaps
        } else if (
            explicitInput === HazeInput.Content &&
            size.isSpecified &&
            !shouldClipEffectToNodeBounds() &&
            shouldExpandLayer()
        ) {
            val rect = size.toRect()
            val expanded = calculateEffectLayerBounds(rect, requireDensity())
            _layerSize = expanded.size
            _layerOffset = rect.topLeft - expanded.topLeft
        } else if (
            explicitInput === HazeInput.Content &&
            size.isSpecified &&
            nodeClipOutsetPx() > 0f
        ) {
            val expanded = size.toRect().inflate(nodeClipOutsetPx())
            _layerSize = expanded.size
            _layerOffset = -expanded.topLeft
        } else {
            _layerSize = size
            _layerOffset = Offset.Zero
        }

        if (_layerSize.isSpecified) {
            val visible = Rect(Offset.Zero - _layerOffset, _layerSize).intersect(rootInEffect)
            visibleLayerBounds = if (visible.isEmpty) Rect.Zero else visible
        }

        invalidateIfNeeded()
        true
    }

    internal fun updateLifecycle(lifecycle: Lifecycle) {
        if (this.lifecycle !== lifecycle) {
            this.lifecycle = lifecycle
            if (isAttached) {
                rebindTrimMemoryCallback()
            }
        }
    }

    private fun calculateEffectLayerBounds(rect: Rect, density: Density): Rect {
        val renderer = typedEffectRenderer ?: return rect
        val modifierBounds = Rect(offset = Offset.Zero, size = rect.size)
        val scope = HazeEffectLayoutScopeImpl(density = density, node = this, modifierBounds = modifierBounds)
        val requiredBounds = with(renderer) {
            scope.calculateLayerBounds(typedEffectStyle)
        }
        return Rect(offset = rect.topLeft + requiredBounds.topLeft, size = requiredBounds.size)
    }

    private fun shouldClipEffectToNodeBounds(): Boolean =
        (typedEffectRenderer as? HazeEffectRendererDrawHooks<Any?>)?.shouldClipToNodeBounds() == true

    private fun nodeClipOutsetPx(): Float {
        val outset = (typedEffectRenderer as? HazeEffectRendererDrawHooks<Any?>)?.nodeClipOutsetPx() ?: return 0f
        return if (outset.isFinite() && outset > 0f) outset else 0f
    }

    private fun rebindTrimMemoryCallback() {
        if (trimMemoryCallbackDisposable != null) return
        trimMemoryCallbackDisposable = registerTrimMemoryCallback(
            context = requirePlatformContext(),
            callback = ::dispatchTrimMemory,
        )
    }

    private fun dispatchTrimMemory(level: TrimMemoryLevel) {
        typedEffectRenderer?.onTrimMemory(level)
    }

    internal fun invalidateVisualEffectLayerBounds() {
        if (isDrawing) needsNextFrameLayerBounds = true else layerBoundsRefreshPending = true
        dirtyTracker += DirtyFields.VisualEffectLayerBounds
        invalidateVisualEffectDraw()
    }

    internal fun invalidateVisualEffectDraw() {
        when {
            isDrawing && !needsNextFrameVisualEffectInvalidation -> {
                needsNextFrameVisualEffectInvalidation = true
            }
            !isDrawing && !needsVisualEffectInvalidation -> {
                needsVisualEffectInvalidation = true
                invalidateDraw()
            }
        }
    }

    internal fun onForegroundContentDraw() {
        if (!needsContentInvalidation) {
            needsContentInvalidation = true
            if (!isDrawing) invalidateDraw()
        }
    }

    private fun onPostDraw() {
        val carryLayerBounds = needsNextFrameLayerBounds
        dirtyTracker = if (carryLayerBounds) {
            Bitmask(DirtyFields.VisualEffectLayerBounds)
        } else {
            Bitmask()
        }
        val invalidateNextFrame = needsNextFrameVisualEffectInvalidation
        resetPendingInvalidations()
        layerBoundsRefreshPending = carryLayerBounds
        if (invalidateNextFrame) {
            coroutineScope.launch {
                yield()
                if (isAttached) invalidateVisualEffectDraw()
            }
        }
    }

    private fun resetPendingInvalidations() {
        needsPreDrawInvalidation = false
        needsDirtyFieldsInvalidation = false
        needsVisualEffectInvalidation = false
        needsNextFrameVisualEffectInvalidation = false
        needsNextFrameLayerBounds = false
        layerBoundsRefreshPending = false
        needsContentInvalidation = false
    }

    private fun invalidateIfNeeded() {
        val invalidateRequired = dirtyTracker.any(DirtyFields.InvalidateFlags)
        if (
            invalidateRequired &&
            !needsDirtyFieldsInvalidation &&
            !needsVisualEffectInvalidation &&
            !needsPreDrawInvalidation &&
            !needsContentInvalidation
        ) {
            needsDirtyFieldsInvalidation = true
            invalidateDraw()
        }
    }

    private fun updateAreaTransforms(effectRoot: LayoutCoordinates?) {
        var haveAreaTransformsChanged = areaTransforms.keys.removeAll { it !in areas }
        val scratch = areaTransformScratch
        for (area in areas) {
            calculateSourceTransformInEffect(area, effectRoot, scratch)
            if (areaTransforms[area]?.hasSameValues(scratch) != true) {
                areaTransforms[area] = Matrix(scratch.values.copyOf())
                haveAreaTransformsChanged = true
            }
        }
        if (haveAreaTransformsChanged) {
            dirtyTracker += DirtyFields.AreaTransforms
        }
    }

    internal fun sourceTransformInEffect(area: HazeArea): Matrix =
        areaTransforms[area] ?: Matrix().also { calculateSourceTransformInEffect(area, localEffectRoot(), it) }

    private fun localEffectRoot(): LayoutCoordinates? {
        if (resolvedPositionStrategy != HazePositionStrategy.Local) return null
        return lastKnownCoordinates?.takeIf { it.isAttached }?.let {
            runCatching { it.findRootCoordinates() }.getOrNull()
        }
    }

    private fun calculateSourceTransformInEffect(
        area: HazeArea,
        effectRoot: LayoutCoordinates?,
        transform: Matrix,
    ) {
        val effectCoordinates = lastKnownCoordinates
        val sourceCoordinates = area.observedLayoutCoordinates
        if (effectCoordinates != null && sourceCoordinates != null && effectCoordinates.isAttached && sourceCoordinates.isAttached) {
            if (
                resolvedPositionStrategy == HazePositionStrategy.Local &&
                effectRoot != null &&
                runCatching { sourceCoordinates.findRootCoordinates() === effectRoot }.getOrDefault(false)
            ) {
                try {
                    transform.reset()
                    effectCoordinates.transformFrom(sourceCoordinates, transform)
                    return
                } catch (_: Exception) {
                    // Fall through to coordinate difference
                }
            }

            if (resolvedPositionStrategy == HazePositionStrategy.Screen) {
                val screenToEffect = screenToEffectTransform
                if (screenToEffect != null && sourceCoordinates.safeTransformToScreen(transform)) {
                    transform *= screenToEffect
                    return
                }
            }
        }

        transform.reset()
        val sourcePosition = area.coordinates.positionFor(resolvedPositionStrategy)
        if (sourcePosition.isSpecified && position.isSpecified) {
            val relativePosition = sourcePosition - position
            transform.translate(relativePosition.x, relativePosition.y)
        }
    }

    private fun areaBoundsInEffect(area: HazeArea): Rect? {
        if (!area.size.isSpecified) return null
        return sourceTransformInEffect(area).map(area.inputBounds ?: Rect(Offset.Zero, area.size))
    }

    private fun rootBoundsInEffect(effectRoot: LayoutCoordinates?): Rect {
        val effectCoordinates = lastKnownCoordinates
        if (
            resolvedPositionStrategy == HazePositionStrategy.Local &&
            effectCoordinates != null &&
            effectCoordinates.isAttached &&
            effectRoot?.isAttached == true
        ) {
            try {
                return effectCoordinates.localBoundingBoxOf(effectRoot, clipBounds = false)
            } catch (_: Exception) {
                // Fall back to position arithmetic below
            }
        }

        if (resolvedPositionStrategy == HazePositionStrategy.Screen) {
            screenToEffectTransform?.let { return it.map(rootBounds) }
        }

        return if (position.isSpecified) {
            Rect(offset = rootBounds.topLeft - position, size = rootBounds.size)
        } else {
            Rect.Zero
        }
    }

    private fun stateAreasMatchLastSeen(stateAreas: List<HazeArea>): Boolean {
        var matches = stateAreas.size == lastSeenStateAreas.size
        for (i in stateAreas.indices) {
            val area = stateAreas[i]
            val version = area.selectionVersion
            if (matches && (area !== lastSeenStateAreas[i] || version != lastSeenSelectionVersions[i])) {
                matches = false
            }
        }
        return matches
    }

    private fun clearRetainedOutput() {
        hasRenderedTypedSourceOutput = false
        (typedEffectRenderer as? HazeEffectRendererRetainedOutput)?.clearRetainedOutput()
    }

    private fun invalidateRetainedOutput() {
        hasRenderedTypedSourceOutput = false
        (typedEffectRenderer as? HazeEffectRendererRetainedOutput)?.invalidateRetainedOutput()
    }

    private fun shouldDrawRetainedOutput(): Boolean =
        retainOutputWhenSourceUnavailable &&
            hasRenderedTypedSourceOutput &&
            ((typedEffectRenderer as? HazeEffectRendererRetainedOutput)?.shouldDrawRetainedOutput() ?: true)

    internal fun hasDrawableSourceLayers(): Boolean = areas.any { it.drawableContentLayer != null }

    internal fun hasDrawableInput(): Boolean = hasDrawableSourceLayers()

    internal fun inputSnapshot(): HazeEffectInputSnapshot? {
        lastInputSnapshot?.takeIf { it.matches(this, inputCaptureGeneration) }?.let { return it }
        val snapshots = ArrayList<HazeEffectInputSnapshotEntry>(areas.size)
        for (area in areas) {
            val layer = area.drawableContentLayer ?: continue
            val sourceTransform = Snapshot.withoutReadObservation { sourceTransformInEffect(area) }
            snapshots += HazeEffectInputSnapshotEntry(
                areaIdentity = area,
                layerIdentity = layer,
                contentVersion = area.contentVersion,
                transform = sourceTransform,
                size = area.size,
            )
        }
        return snapshots
            .takeIf { it.isNotEmpty() }
            ?.let { HazeEffectInputSnapshotImpl(it, inputCaptureGeneration) }
            .also { lastInputSnapshot = it }
    }

    private companion object {
        const val TAG = "HazeEffect"
    }
}

private class HazeEffectGeometryObserverNode(
    private val onChanged: () -> Unit,
) : Modifier.Node(), ObserverModifierNode {
    fun observe(block: () -> Unit) = observeReads(block)
    override fun onObservedReadsChanged() = onChanged()
}

private class HazeEffectInputSnapshotImpl(
    private val entries: List<HazeEffectInputSnapshotEntry>,
    private val captureGeneration: Long,
) : HazeEffectInputSnapshot {
    fun matches(node: HazeEffectNode, captureGeneration: Long): Boolean {
        if (this.captureGeneration != captureGeneration) return false
        var drawableIndex = 0
        for (area in node.areas) {
            val layer = area.drawableContentLayer ?: continue
            val sourceTransform = Snapshot.withoutReadObservation { node.sourceTransformInEffect(area) }
            val entry = entries.getOrNull(drawableIndex++) ?: return false
            if (!entry.matches(area, layer, area.contentVersion, sourceTransform, area.size)) {
                return false
            }
        }
        return drawableIndex == entries.size
    }

    override fun equals(other: Any?): Boolean =
        other is HazeEffectInputSnapshotImpl &&
            captureGeneration == other.captureGeneration &&
            entries == other.entries

    override fun hashCode(): Int = 31 * entries.hashCode() + captureGeneration.hashCode()
}

private class HazeEffectInputSnapshotEntry(
    private val areaIdentity: Any,
    private val layerIdentity: Any,
    private val contentVersion: Long,
    transform: Matrix,
    private val size: Size,
) {
    private val transformValues: FloatArray = transform.values.copyOf()

    fun matches(
        areaIdentity: Any,
        layerIdentity: Any,
        contentVersion: Long,
        transform: Matrix,
        size: Size,
    ): Boolean =
        this.areaIdentity === areaIdentity &&
            this.layerIdentity === layerIdentity &&
            this.contentVersion == contentVersion &&
            transformValues.contentEquals(transform.values) &&
            this.size == size

    override fun equals(other: Any?): Boolean =
        other is HazeEffectInputSnapshotEntry &&
            areaIdentity === other.areaIdentity &&
            layerIdentity === other.layerIdentity &&
            contentVersion == other.contentVersion &&
            transformValues.contentEquals(other.transformValues) &&
            size == other.size

    override fun hashCode(): Int {
        var result = areaIdentity.hashCode()
        result = 31 * result + layerIdentity.hashCode()
        result = 31 * result + contentVersion.hashCode()
        result = 31 * result + transformValues.contentHashCode()
        return 31 * result + size.hashCode()
    }
}

private fun Matrix.hasSameValues(other: Matrix): Boolean = values.contentEquals(other.values)

private fun Rect.extendedToAreas(left: Float, top: Float, right: Float, bottom: Float): Rect {
    if (left > right || top > bottom) return this
    return Rect(
        left = if (left <= this.left) left else Float.NEGATIVE_INFINITY,
        top = if (top <= this.top) top else Float.NEGATIVE_INFINITY,
        right = if (right >= this.right) right else Float.POSITIVE_INFINITY,
        bottom = if (bottom >= this.bottom) bottom else Float.POSITIVE_INFINITY,
    )
}

private val HazeArea.observedLayoutCoordinates: LayoutCoordinates?
    get() {
        coordinateVersion
        return layoutCoordinates
    }

internal fun invalidateOnHazeAreaPreDraw(): Boolean = Build.VERSION.SDK_INT < 32
internal fun observesSameWindowSourceSnapshots(): Boolean = Build.VERSION.SDK_INT == 31

internal fun HazeEffectNode.shouldClipToAreaBounds(): Boolean =
    (typedEffectRenderer as? HazeEffectRendererDrawHooks<Any?>)?.shouldPreferClipToInputBounds() == true

internal fun HazeEffectNode.shouldExpandLayer(): Boolean = expandLayerBounds

internal fun HazeEffectNode.shouldUsePreDrawListener(): Boolean {
    if (invalidateOnHazeAreaPreDraw()) return true
    if (areas.any { it.windowId != windowId }) return true
    return false
}

internal object DirtyFields {
    const val AreaTransforms: Int = 0b1
    const val Size: Int = AreaTransforms shl 1
    const val Areas: Int = Size shl 1
    const val LayerSize: Int = Areas shl 1
    const val LayerOffset: Int = LayerSize shl 1
    const val ExpandLayer: Int = LayerOffset shl 1
    const val VisualEffectLayerBounds: Int = ExpandLayer shl 1
    const val VisibleLayerBounds: Int = VisualEffectLayerBounds shl 1

    const val InvalidateFlags: Int =
        Size or AreaTransforms or LayerSize or LayerOffset or Areas or
            ExpandLayer or VisualEffectLayerBounds or VisibleLayerBounds
}
