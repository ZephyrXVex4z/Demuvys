// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.performance

import android.os.SystemClock
import android.view.Window
import androidx.compose.runtime.Immutable
import androidx.metrics.performance.FrameData
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import com.example.model.EffectsLevel
import com.example.model.PerformanceMode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Arrays
import kotlin.math.roundToInt

@Immutable
data class PerformanceTelemetrySnapshot(
    val fps: Int = 60,
    val avgFrameMs: Float = 16.6f,
    val p95FrameMs: Float = 16.6f,
    val totalFrames: Long = 0L,
    val jankFrames: Long = 0L,
    val recentJankCount: Int = 0,
    val recentWindowSize: Int = 0,
    val mode: PerformanceMode = PerformanceMode.AUTO,
    val autoDowngradedEffectsLevel: EffectsLevel? = null,
    val downgradeReason: String? = null,
    val isTracking: Boolean = false
)

@Immutable
data class RoutePerfStat(
    val route: String,
    val totalFrames: Long,
    val jankFrames: Long,
    val avgFrameMs: Float,
    val p95FrameMs: Float
)

/**
 * Monitor ligero de fluidez en tiempo real basado en AndroidX JankStats.
 *
 * - Usa buffer circular sin asignaciones por fotograma para evitar presión de GC.
 * - Limita la emisión hacia Compose (~4 Hz) para que el propio HUD no genere recomposiciones.
 * - En modo [PerformanceMode.AUTO], reduce automáticamente efectos pesados (glow, blur, partículas)
 *   cuando detecta jank sostenido y emite un aviso de estado.
 */
class ZephyrPerformanceMonitor {

    private val lock = Any()
    private var jankStats: JankStats? = null
    private var stateHolder: PerformanceMetricsState.Holder? = null

    private val windowDurationsMs = FloatArray(WINDOW_CAPACITY)
    private val windowJankFlags = BooleanArray(WINDOW_CAPACITY)
    private val scratchSortedMs = FloatArray(WINDOW_CAPACITY)
    private var windowCursor = 0
    private var windowCount = 0

    private var totalFrames = 0L
    private var totalJankFrames = 0L
    private var hudVisible = false
    private var currentMode = PerformanceMode.AUTO
    private var autoDowngradedLevel: EffectsLevel? = null
    private var downgradeReason: String? = null
    private var lastSnapshotEmitUptimeMs = 0L
    private var lastDowngradeUptimeMs = 0L

    // Tabla de capacidad fija por ruta (cero asignaciones por fotograma)
    private var activeRoute: String = "library"
    private var activeRouteSlot: Int = 0
    private val routeNames = arrayOfNulls<String>(MAX_TRACKED_ROUTES).apply { this[0] = "library" }
    private var routeCount: Int = 1
    private val routeTotalFrames = LongArray(MAX_TRACKED_ROUTES)
    private val routeJankFrames = LongArray(MAX_TRACKED_ROUTES)
    private val routeDurationSumMs = DoubleArray(MAX_TRACKED_ROUTES)
    private val routeWindowMs = Array(MAX_TRACKED_ROUTES) { FloatArray(ROUTE_WINDOW_CAPACITY) }
    private val routeWindowCursor = IntArray(MAX_TRACKED_ROUTES)
    private val routeWindowCount = IntArray(MAX_TRACKED_ROUTES)
    private val routeScratchMs = FloatArray(ROUTE_WINDOW_CAPACITY)

    private val _snapshot = MutableStateFlow(PerformanceTelemetrySnapshot())
    val snapshot: StateFlow<PerformanceTelemetrySnapshot> = _snapshot.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val frameListener = JankStats.OnFrameListener { frameData: FrameData ->
        recordSample(
            durationNanos = frameData.frameDurationUiNanos,
            isJank = frameData.isJank,
            uptimeMs = SystemClock.uptimeMillis()
        )
    }

    fun attachToWindow(window: Window) {
        synchronized(lock) {
            jankStats?.isTrackingEnabled = false
            jankStats = null
            runCatching {
                stateHolder = PerformanceMetricsState.getHolderForHierarchy(window.decorView)
                val tracker = JankStats.createAndTrack(window, frameListener)
                tracker.isTrackingEnabled = shouldTrackLocked()
                jankStats = tracker
                emitSnapshotLocked(force = true)
            }
        }
    }

    fun setRouteState(route: String) {
        val clean = route.ifBlank { "unknown" }
        synchronized(lock) {
            activeRoute = clean
            activeRouteSlot = findOrAllocRouteSlotLocked(clean)
            stateHolder?.state?.putState("Route", clean)
        }
    }

    private fun findOrAllocRouteSlotLocked(route: String): Int {
        for (i in 0 until routeCount) {
            if (routeNames[i] == route) return i
        }
        return if (routeCount < MAX_TRACKED_ROUTES) {
            val slot = routeCount++
            routeNames[slot] = route
            slot
        } else {
            // Reutilizar el último slot si se excede capacidad
            var minSlot = 0
            var minFrames = routeTotalFrames[0]
            for (i in 1 until MAX_TRACKED_ROUTES) {
                if (routeTotalFrames[i] < minFrames) {
                    minFrames = routeTotalFrames[i]
                    minSlot = i
                }
            }
            routeNames[minSlot] = route
            routeTotalFrames[minSlot] = 0L
            routeJankFrames[minSlot] = 0L
            routeDurationSumMs[minSlot] = 0.0
            routeWindowCursor[minSlot] = 0
            routeWindowCount[minSlot] = 0
            minSlot
        }
    }

    fun topSlowestRoutes(limit: Int = 10): List<RoutePerfStat> {
        synchronized(lock) {
            val list = ArrayList<RoutePerfStat>(routeCount)
            for (i in 0 until routeCount) {
                val name = routeNames[i] ?: continue
                val total = routeTotalFrames[i]
                if (total <= 0L) continue
                val avg = (routeDurationSumMs[i] / total.toDouble()).toFloat()
                val wn = routeWindowCount[i]
                val p95 = if (wn > 0) {
                    System.arraycopy(routeWindowMs[i], 0, routeScratchMs, 0, wn)
                    Arrays.sort(routeScratchMs, 0, wn)
                    routeScratchMs[((wn - 1) * 0.95f).toInt().coerceIn(0, wn - 1)]
                } else avg
                list.add(
                    RoutePerfStat(
                        route = name,
                        totalFrames = total,
                        jankFrames = routeJankFrames[i],
                        avgFrameMs = avg,
                        p95FrameMs = p95
                    )
                )
            }
            list.sortWith(compareByDescending<RoutePerfStat> { it.p95FrameMs }.thenByDescending { it.avgFrameMs })
            return if (list.size > limit) list.subList(0, limit.coerceAtLeast(0)) else list
        }
    }

    fun setMonitoring(hudEnabled: Boolean, mode: PerformanceMode) {
        synchronized(lock) {
            val modeChanged = currentMode != mode
            hudVisible = hudEnabled
            currentMode = mode
            if (modeChanged || mode != PerformanceMode.AUTO) {
                autoDowngradedLevel = null
                downgradeReason = null
                windowCursor = 0
                windowCount = 0
            }
            jankStats?.isTrackingEnabled = shouldTrackLocked()
            emitSnapshotLocked(force = true)
        }
    }

    fun setActiveTracking(active: Boolean) {
        synchronized(lock) {
            jankStats?.isTrackingEnabled = active && shouldTrackLocked()
            emitSnapshotLocked(force = true)
        }
    }

    fun resetAutoDowngrade() {
        synchronized(lock) {
            autoDowngradedLevel = null
            downgradeReason = null
            windowCursor = 0
            windowCount = 0
            lastDowngradeUptimeMs = 0L
            emitSnapshotLocked(force = true)
        }
    }

    fun effectiveEffectsLevel(requested: EffectsLevel, mode: PerformanceMode = currentMode): EffectsLevel {
        return when (mode) {
            PerformanceMode.MAX -> requested
            PerformanceMode.BALANCED -> requested.capping(EffectsLevel.BALANCED)
            PerformanceMode.LOW -> requested.capping(EffectsLevel.MIN)
            PerformanceMode.AUTO -> {
                val cap = synchronized(lock) { autoDowngradedLevel }
                if (cap != null) requested.capping(cap) else requested
            }
        }
    }

    fun release() {
        synchronized(lock) {
            jankStats?.isTrackingEnabled = false
            jankStats = null
            stateHolder = null
            emitSnapshotLocked(force = true)
        }
    }

    /**
     * Registra una muestra de cuadro. Expuesto también para pruebas deterministas sin ventana física.
     */
    fun recordSample(
        durationNanos: Long,
        isJank: Boolean,
        uptimeMs: Long = SystemClock.uptimeMillis()
    ) {
        if (durationNanos <= 0L) return
        val frameMs = (durationNanos / 1_000_000f).coerceIn(0.5f, 500f)
        var downgradedNotice: String? = null

        synchronized(lock) {
            totalFrames++
            if (isJank) totalJankFrames++

            val slot = activeRouteSlot
            if (slot in 0 until routeCount) {
                routeTotalFrames[slot]++
                if (isJank) routeJankFrames[slot]++
                routeDurationSumMs[slot] += frameMs.toDouble()
                val wc = routeWindowCursor[slot]
                routeWindowMs[slot][wc] = frameMs
                routeWindowCursor[slot] = (wc + 1) % ROUTE_WINDOW_CAPACITY
                if (routeWindowCount[slot] < ROUTE_WINDOW_CAPACITY) {
                    routeWindowCount[slot]++
                }
            }

            windowDurationsMs[windowCursor] = frameMs
            windowJankFlags[windowCursor] = isJank
            windowCursor = (windowCursor + 1) % WINDOW_CAPACITY
            if (windowCount < WINDOW_CAPACITY) windowCount++

            var jankInWindow = 0
            for (i in 0 until windowCount) {
                if (windowJankFlags[i]) jankInWindow++
            }

            if (currentMode == PerformanceMode.AUTO &&
                windowCount >= MIN_WINDOW_FOR_EVALUATION &&
                jankInWindow >= SUSTAINED_JANK_THRESHOLD &&
                (lastDowngradeUptimeMs == 0L || uptimeMs - lastDowngradeUptimeMs >= DOWNGRADE_COOLDOWN_MS)
            ) {
                val nextCap = when (autoDowngradedLevel) {
                    null -> EffectsLevel.BALANCED
                    EffectsLevel.BALANCED -> EffectsLevel.MIN
                    else -> null
                }
                if (nextCap != null) {
                    autoDowngradedLevel = nextCap
                    lastDowngradeUptimeMs = uptimeMs
                    val label = if (nextCap == EffectsLevel.BALANCED) "Balanceado" else "Mínimo"
                    val reason = "Jank sostenido ($jankInWindow/$windowCount cuadros) -> efectos en $label"
                    downgradeReason = reason
                    downgradedNotice = "Modo rendimiento: se redujeron efectos pesados ($label) para mantener 60 fps."
                    windowCursor = 0
                    windowCount = 0
                }
            }

            if (downgradedNotice != null || uptimeMs - lastSnapshotEmitUptimeMs >= SNAPSHOT_THROTTLE_MS) {
                lastSnapshotEmitUptimeMs = uptimeMs
                emitSnapshotLocked(force = true)
            }
        }

        if (downgradedNotice != null) {
            _events.tryEmit(downgradedNotice!!)
        }
    }

    private fun shouldTrackLocked(): Boolean = hudVisible || currentMode == PerformanceMode.AUTO

    private fun emitSnapshotLocked(force: Boolean) {
        if (!force) return
        val n = windowCount
        var sum = 0f
        var janks = 0
        for (i in 0 until n) {
            val d = windowDurationsMs[i]
            sum += d
            scratchSortedMs[i] = d
            if (windowJankFlags[i]) janks++
        }
        val avg = if (n > 0) sum / n else 16.6f
        val p95 = if (n > 0) {
            Arrays.sort(scratchSortedMs, 0, n)
            scratchSortedMs[((n - 1) * 0.95f).toInt().coerceIn(0, n - 1)]
        } else {
            16.6f
        }
        val fps = if (avg > 0.1f) (1000f / avg).roundToInt().coerceIn(1, 120) else 60
        _snapshot.value = PerformanceTelemetrySnapshot(
            fps = fps,
            avgFrameMs = avg,
            p95FrameMs = p95,
            totalFrames = totalFrames,
            jankFrames = totalJankFrames,
            recentJankCount = janks,
            recentWindowSize = n,
            mode = currentMode,
            autoDowngradedEffectsLevel = autoDowngradedLevel,
            downgradeReason = downgradeReason,
            isTracking = jankStats?.isTrackingEnabled ?: shouldTrackLocked()
        )
    }

    companion object {
        private const val WINDOW_CAPACITY = 45
        private const val MIN_WINDOW_FOR_EVALUATION = 30
        private const val SUSTAINED_JANK_THRESHOLD = 10
        private const val SNAPSHOT_THROTTLE_MS = 250L
        private const val DOWNGRADE_COOLDOWN_MS = 4_000L
        private const val MAX_TRACKED_ROUTES = 32
        private const val ROUTE_WINDOW_CAPACITY = 64
    }
}
