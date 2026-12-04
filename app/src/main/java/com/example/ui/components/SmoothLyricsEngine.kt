package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.example.model.EffectsLevel
import com.example.model.LrcDocument
import com.example.model.LrcLine
import com.example.model.LrcWordSpan
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsLineTransition
import com.example.model.LyricsQualityType
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsSettings
import com.example.model.LyricsWordEffect
import com.example.model.Song
import com.example.ui.theme.LocalEffectsLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Curva orgánica tipo Apple Music para el desplazamiento de letras sincronizadas.
 */
val LyricsScrollEasing: CubicBezierEasing = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)
private val StaggerSettleEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Reloj de letras a 60+ FPS independiente del ticker de 200 ms del reproductor.
 * - Extrapola usando `TimeSource.Monotonic` multiplicado por `playbackSpeed`.
 * - Absorbe pequeñas derivas (<= 500 ms) ajustando suavemente la tasa efectiva sin retroceder nunca.
 * - Hace snap instantáneo ante seeks explícitos (> 500 ms) o cambios de pista.
 * - Se congela exactamente al pausar o entrar en buffering.
 */
class SmoothLyricsClock(
    private val timeSource: TimeSource = TimeSource.Monotonic
) {
    private var initialized: Boolean = false
    private var anchorPositionMs: Double = 0.0
    private var anchorMark: TimeMark = timeSource.markNow()
    private var lastSamplePosMs: Long = 0L
    private var lastEmittedMs: Long = 0L
    private var rateCorrectionMultiplier: Double = 1.0

    fun reset(initialPositionMs: Long = 0L) {
        val safe = initialPositionMs.coerceAtLeast(0L)
        initialized = true
        anchorPositionMs = safe.toDouble()
        anchorMark = timeSource.markNow()
        lastSamplePosMs = safe
        lastEmittedMs = safe
        rateCorrectionMultiplier = 1.0
    }

    fun onPlayerSample(
        reportedPositionMs: Long,
        isPlaying: Boolean,
        playbackSpeed: Float,
        isBuffering: Boolean
    ): Long {
        val safePos = reportedPositionMs.coerceAtLeast(0L)
        val safeSpeed = playbackSpeed.coerceIn(0.1f, 4.0f)
        lastSamplePosMs = safePos

        if (!initialized) {
            reset(safePos)
            return lastEmittedMs
        }

        if (!isPlaying || isBuffering) {
            anchorPositionMs = safePos.toDouble()
            anchorMark = timeSource.markNow()
            lastEmittedMs = safePos
            rateCorrectionMultiplier = 1.0
            return lastEmittedMs
        }

        val currentEst = currentEstimateDouble(isPlaying = true, playbackSpeed = safeSpeed, isBuffering = false)
        val delta = safePos.toDouble() - currentEst

        if (abs(delta) > SEEK_SNAP_THRESHOLD_MS) {
            // Seek / salto real de reproducción: re-anclar inmediatamente.
            anchorPositionMs = safePos.toDouble()
            anchorMark = timeSource.markNow()
            lastEmittedMs = safePos
            rateCorrectionMultiplier = 1.0
            return lastEmittedMs
        }

        // Deriva normal del ticker (<= 500 ms): re-anclar desde la posición actual extrapolada
        // y compensar gradualmente en los próximos ~220 ms sin retroceder jamás.
        val monotonicBase = max(currentEst, lastEmittedMs.toDouble())
        anchorPositionMs = monotonicBase
        anchorMark = timeSource.markNow()
        val remainingDelta = safePos.toDouble() - monotonicBase
        rateCorrectionMultiplier = ((220.0 + remainingDelta) / 220.0).coerceIn(0.65, 1.35)
        lastEmittedMs = monotonicBase.roundToLong().coerceAtLeast(lastEmittedMs)
        return lastEmittedMs
    }

    fun stepFrame(
        isPlaying: Boolean,
        playbackSpeed: Float,
        isBuffering: Boolean,
        smoothEnabled: Boolean
    ): Long {
        if (!smoothEnabled) {
            lastEmittedMs = lastSamplePosMs
            return lastSamplePosMs
        }
        if (!initialized) {
            return lastSamplePosMs
        }
        if (!isPlaying || isBuffering) {
            return lastEmittedMs
        }
        val safeSpeed = playbackSpeed.coerceIn(0.1f, 4.0f)
        val est = currentEstimateDouble(isPlaying = true, playbackSpeed = safeSpeed, isBuffering = false)
        val candidate = est.roundToLong().coerceAtLeast(lastEmittedMs)
        lastEmittedMs = candidate
        return candidate
    }

    fun currentDiscreteOrFrozenMs(
        reportedPositionMs: Long,
        isPlaying: Boolean,
        isBuffering: Boolean,
        smoothEnabled: Boolean
    ): Long {
        if (!smoothEnabled || !isPlaying || isBuffering) {
            val safe = reportedPositionMs.coerceAtLeast(0L)
            lastSamplePosMs = safe
            anchorPositionMs = safe.toDouble()
            anchorMark = timeSource.markNow()
            lastEmittedMs = safe
            rateCorrectionMultiplier = 1.0
            return safe
        }
        return lastEmittedMs
    }

    private fun currentEstimateDouble(
        isPlaying: Boolean,
        playbackSpeed: Float,
        isBuffering: Boolean
    ): Double {
        if (!isPlaying || isBuffering) return anchorPositionMs
        val elapsedMs = anchorMark.elapsedNow().inWholeNanoseconds / 1_000_000.0
        // Limitar ganancia/deriva acumulada si no llegan muestras durante mucho tiempo.
        val clampedElapsed = elapsedMs.coerceAtLeast(0.0)
        return anchorPositionMs + clampedElapsed * playbackSpeed.toDouble() * rateCorrectionMultiplier
    }

    companion object {
        const val SEEK_SNAP_THRESHOLD_MS = 500L
    }
}

/**
 * Devuelve un `State<Long>` actualizado por `withFrameNanos` sin recomponer el árbol Compose
 * cuando los consumidores lo leen únicamente dentro de `derivedStateOf`, `graphicsLayer` o `Canvas`.
 */
@Composable
fun rememberSmoothLyricsPosition(
    playerPositionFlow: StateFlow<Long>,
    isPlaying: Boolean,
    playbackSpeed: Float,
    isBuffering: Boolean,
    smoothEnabled: Boolean,
    trackKey: Any?,
    lastPlayerSampleState: MutableLongState? = null
): State<Long> {
    val clock = remember(trackKey) {
        SmoothLyricsClock().apply { reset(playerPositionFlow.value) }
    }
    val posState = remember(trackKey) { mutableLongStateOf(playerPositionFlow.value.coerceAtLeast(0L)) }

    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestSpeed by rememberUpdatedState(playbackSpeed.coerceIn(0.1f, 4.0f))
    val latestBuffering by rememberUpdatedState(isBuffering)
    val latestSmooth by rememberUpdatedState(smoothEnabled)

    LaunchedEffect(trackKey, playerPositionFlow) {
        val initial = playerPositionFlow.value.coerceAtLeast(0L)
        clock.reset(initial)
        posState.longValue = initial
        lastPlayerSampleState?.longValue = initial
        playerPositionFlow.collect { reportedMs ->
            val safeReported = reportedMs.coerceAtLeast(0L)
            lastPlayerSampleState?.longValue = safeReported
            val updated = clock.onPlayerSample(
                reportedPositionMs = safeReported,
                isPlaying = latestIsPlaying,
                playbackSpeed = latestSpeed,
                isBuffering = latestBuffering
            )
            if (!latestSmooth || !latestIsPlaying || latestBuffering) {
                posState.longValue = if (latestSmooth) updated else safeReported
            }
        }
    }

    LaunchedEffect(trackKey, smoothEnabled, isPlaying, isBuffering) {
        if (smoothEnabled && isPlaying && !isBuffering) {
            while (isActive) {
                withFrameNanos {
                    posState.longValue = clock.stepFrame(
                        isPlaying = true,
                        playbackSpeed = latestSpeed,
                        isBuffering = false,
                        smoothEnabled = true
                    )
                }
            }
        } else {
            val safe = playerPositionFlow.value.coerceAtLeast(0L)
            lastPlayerSampleState?.longValue = safe
            posState.longValue = clock.currentDiscreteOrFrozenMs(
                reportedPositionMs = safe,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                smoothEnabled = smoothEnabled
            )
        }
    }

    return posState
}

/**
 * Controla el desplazamiento fluido de la lista al 1/3 superior del visor, pausa automática
 * durante ~420 ms tras interacción manual y devuelve el `Animatable` de cascada escalonada.
 */
@Composable
fun rememberSmoothLyricsScrollController(
    listState: LazyListState,
    activeIndex: Int,
    autoScrollEnabled: Boolean,
    scrollSpeed: LyricsScrollSpeed,
    useMotion: Boolean,
    staggerEnabled: Boolean,
    lineCount: Int
): CascadeScrollMotionState {
    val cascadeAnim = remember { Animatable(1f) }
    var lastTargetIndex by remember { mutableStateOf(-1) }
    var cascadeDirection by remember { mutableStateOf(1f) }
    var manualHoldUntilNs by remember { mutableLongStateOf(0L) }
    var resumeTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(listState.interactionSource) {
        var dragging = false
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    dragging = true
                    manualHoldUntilNs = Long.MAX_VALUE
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    if (dragging) {
                        dragging = false
                        manualHoldUntilNs = System.nanoTime() + MANUAL_SCROLL_PAUSE_MS * 1_000_000L
                        launch {
                            delay(MANUAL_SCROLL_PAUSE_MS + 16L)
                            if (System.nanoTime() >= manualHoldUntilNs) {
                                resumeTrigger++
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(activeIndex, autoScrollEnabled, scrollSpeed, useMotion, staggerEnabled, lineCount, resumeTrigger) {
        if (!autoScrollEnabled || activeIndex < 0 || activeIndex >= lineCount) return@LaunchedEffect

        val nowNs = System.nanoTime()
        if (nowNs < manualHoldUntilNs) return@LaunchedEffect

        val prevIndex = lastTargetIndex
        if (prevIndex >= 0 && prevIndex != activeIndex) {
            cascadeDirection = if (activeIndex >= prevIndex) 1f else -1f
        }
        lastTargetIndex = activeIndex

        val viewportHeight = listState.layoutInfo.viewportSize.height
        val targetOffsetPx = if (viewportHeight > 0) (viewportHeight / 3f).roundToInt() else 120

        var itemInfo = listState.layoutInfo.visibleItemsInfo.find { it.index == activeIndex }
        val firstVisible = listState.firstVisibleItemIndex

        if (itemInfo == null) {
            val farJump = abs(activeIndex - firstVisible) > 10 || viewportHeight == 0
            val anchorIdx = (activeIndex - 1).coerceAtLeast(0)
            if (!useMotion) {
                listState.scrollToItem(anchorIdx, scrollOffset = if (anchorIdx == activeIndex) -targetOffsetPx else 0)
                return@LaunchedEffect
            }
            if (farJump) {
                listState.scrollToItem(anchorIdx)
                withFrameNanos { }
                itemInfo = listState.layoutInfo.visibleItemsInfo.find { it.index == activeIndex }
            }
        }

        if (itemInfo == null) {
            // Fallback por si el ítem acaba de entrar fuera de pantalla tras un cambio rápido.
            val fallbackIdx = (activeIndex - 1).coerceAtLeast(0)
            listState.scrollToItem(fallbackIdx)
            withFrameNanos { }
            itemInfo = listState.layoutInfo.visibleItemsInfo.find { it.index == activeIndex }
        }

        val deltaPx = (itemInfo?.offset?.minus(targetOffsetPx))?.toFloat() ?: 0f
        val maxScreenDistance = (viewportHeight.coerceAtLeast(300) * 2).toFloat()

        if (!useMotion) {
            if (abs(deltaPx) > 1f) {
                listState.scroll { scrollBy(deltaPx) }
            }
            return@LaunchedEffect
        }

        val isLongSeek = abs(deltaPx) > maxScreenDistance
        val animDuration = if (isLongSeek) {
            min(260, scrollSpeed.durationMs)
        } else {
            scrollSpeed.durationMs
        }

        if (staggerEnabled && prevIndex != activeIndex && abs(activeIndex - prevIndex) in 1..6) {
            launch {
                cascadeAnim.snapTo(0f)
                cascadeAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = animDuration + 260,
                        easing = FastOutSlowInEasing
                    )
                )
            }
        } else {
            cascadeAnim.snapTo(1f)
        }

        if (abs(deltaPx) > 1.5f) {
            val scrollAnim = Animatable(0f)
            var lastValue = 0f
            listState.scroll {
                scrollAnim.animateTo(
                    targetValue = deltaPx,
                    animationSpec = tween(
                        durationMillis = animDuration,
                        easing = LyricsScrollEasing
                    )
                ) {
                    val step = value - lastValue
                    lastValue = value
                    if (step != 0f) {
                        scrollBy(step)
                    }
                }
            }
        }
    }

    return remember(cascadeAnim) {
        CascadeScrollMotionState(
            progressProvider = { cascadeAnim.value },
            directionProvider = { cascadeDirection }
        )
    }
}

@Stable
class CascadeScrollMotionState(
    val progressProvider: () -> Float,
    val directionProvider: () -> Float
)

/**
 * Contenedor de fila con UN solo `Animatable` de foco (`0f..1f`) y transformaciones leídas
 * exclusivamente dentro de `graphicsLayer`, usando `BlurEffect` en API 31+ cuantizado.
 */
@Composable
fun SmoothLyricsLineContainer(
    lineIndex: Int,
    activeIndex: Int,
    isHighlighted: Boolean,
    isPlainOnly: Boolean,
    lyricsSettings: LyricsSettings,
    useMotion: Boolean,
    allowBlur: Boolean,
    scaleOrigin: TransformOrigin,
    cascadeState: CascadeScrollMotionState,
    modifier: Modifier = Modifier,
    content: @Composable (focusProvider: () -> Float) -> Unit
) {
    val isFocused = if (isPlainOnly) true else isHighlighted
    val focus = remember { Animatable(if (isFocused) 1f else 0f) }
    val density = LocalDensity.current

    val transDuration = lyricsSettings.wordEffectDurationMs.coerceIn(140, 800)
    val useSpring = lyricsSettings.lineTransition == LyricsLineTransition.APPLE_MUSIC ||
        lyricsSettings.lineTransition == LyricsLineTransition.ZOOM ||
        lyricsSettings.animationType == LyricsAnimationType.SPRING

    LaunchedEffect(isFocused, useMotion, useSpring, transDuration, lyricsSettings.staggerEnabled) {
        val target = if (isFocused) 1f else 0f
        if (!useMotion) {
            focus.snapTo(target)
            return@LaunchedEffect
        }
        val dist = abs(lineIndex - activeIndex).coerceIn(0, 12)
        if (lyricsSettings.staggerEnabled && !isFocused && dist in 1..6) {
            delay((dist * 24L).coerceAtMost(140L))
        }
        if (useSpring) {
            focus.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.80f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else {
            focus.animateTo(
                targetValue = target,
                animationSpec = tween(
                    durationMillis = transDuration,
                    easing = FastOutSlowInEasing
                )
            )
        }
    }

    val targetScale = when {
        isPlainOnly -> 1f
        lyricsSettings.lineTransition == LyricsLineTransition.ZOOM ||
            lyricsSettings.lineTransition == LyricsLineTransition.APPLE_MUSIC -> lyricsSettings.activeScale
        else -> lyricsSettings.activeScale.coerceAtMost(1.06f)
    }
    val targetBlurDp = when {
        !allowBlur || isPlainOnly -> 0f
        lyricsSettings.lineTransition == LyricsLineTransition.BLUR ->
            lyricsSettings.inactiveBlurDp.coerceAtLeast(2.5f)
        else -> lyricsSettings.inactiveBlurDp
    }
    val slideOffsetPx = with(density) { 8.dp.toPx() }
    val staggerAmplitudePx = with(density) { 12.dp.toPx() }
    val maxBlurPx = with(density) { targetBlurDp.dp.toPx() }
    val nearbyBlurEligible = allowBlur &&
        !isPlainOnly &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        maxBlurPx >= 0.75f &&
        (activeIndex < 0 || abs(lineIndex - activeIndex) <= 3)

    Box(
        modifier = modifier.graphicsLayer {
            val f = focus.value.coerceIn(0f, 1.15f)
            val clampedF = f.coerceIn(0f, 1f)
            alpha = lerp(lyricsSettings.inactiveOpacity, 1f, clampedF)
            val s = lerp(1f, targetScale, f)
            scaleX = s
            scaleY = s
            transformOrigin = scaleOrigin

            if (useMotion && !isPlainOnly && lyricsSettings.lineTransition == LyricsLineTransition.SLIDE) {
                translationX = (1f - clampedF) * slideOffsetPx
            }

            if (useMotion && lyricsSettings.staggerEnabled && !isPlainOnly) {
                val p = cascadeState.progressProvider()
                if (p < 0.999f) {
                    val dist = abs(lineIndex - activeIndex).coerceIn(0, 12)
                    val delayFrac = (dist * 0.052f).coerceAtMost(0.55f)
                    val localP = ((p - delayFrac) / (1f - delayFrac)).coerceIn(0f, 1f)
                    val settled = StaggerSettleEasing.transform(localP)
                    val distWeight = (0.35f + dist * 0.14f).coerceAtMost(1.6f)
                    translationY = (1f - settled) * cascadeState.directionProvider() * staggerAmplitudePx * distWeight
                }
            }

            if (nearbyBlurEligible && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val rawBlur = (1f - clampedF) * maxBlurPx
                val quantized = ((rawBlur / 0.75f).roundToInt() * 0.75f).coerceAtMost(24f)
                renderEffect = if (quantized >= 0.75f) {
                    BlurEffect(quantized, quantized, TileMode.Decal)
                } else {
                    null
                }
            } else {
                renderEffect = null
            }
        }
    ) {
        content { focus.value }
    }
}

@Immutable
data class MeasuredWordPiece(
    val wordIndex: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val visualLineIndex: Int,
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float,
    val layout: TextLayoutResult
) {
    val widthPx: Float get() = (rightPx - leftPx).coerceAtLeast(layout.size.width.toFloat())
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(layout.size.height.toFloat())
    val center: Offset get() = Offset(leftPx + widthPx * 0.5f, topPx + heightPx * 0.5f)
    val origin: Offset get() = Offset(leftPx, topPx)
}

@Immutable
data class MeasuredLyricsLine(
    val fullLayout: TextLayoutResult,
    val wordPieces: List<MeasuredWordPiece>,
    val piecesByVisualLine: Map<Int, List<MeasuredWordPiece>>,
    val totalVisualLinesWidthPx: Float
)

internal data class GlowHaloKey(
    val text: String,
    val fontSizePxBucket: Int,
    val typefaceHash: Int,
    val weightValue: Int
)

internal data class GlowHaloConfigSignature(
    val fontSizePxBucket: Int,
    val typefaceHash: Int,
    val weightValue: Int,
    val maxBlurRadiusBucketPx: Int,
    val isFakeBold: Boolean
)

internal data class GlowHaloBitmapEntry(
    val imageBitmap: ImageBitmap,
    val rawBitmap: Bitmap,
    val padLogicalPx: Float,
    val logicalWidthPx: Float,
    val logicalHeightPx: Float,
    val byteCount: Int
)

private data class PooledHaloBitmap(
    val bitmap: Bitmap,
    val evictedAtNs: Long
)

/**
 * Caché por memoria (12 MB) para halos `GLOW` y `SOFT_AURA`:
 * - Clave independiente del radio animado (texto, tamaño de fuente, tipografía, peso).
 * - Un solo bitmap por palabra a media resolución (0.5x) con límite de tamaño máximo.
 * - Generación exclusivamente fuera del hilo principal (`Dispatchers.Default`); en dibujo es O(1) no bloqueante.
 * - Reutilización y reciclaje seguro con cuarentena para evitar presionar el GC o usar bitmaps en vuelo.
 */
internal object GlobalGlowHaloCache {
    const val MAX_CACHE_BYTES = 12 * 1024 * 1024 // 12 MB (rango 8..16 MB)
    const val HALO_RENDER_SCALE = 0.5f
    const val MAX_BITMAP_WIDTH_PX = 512
    const val MAX_BITMAP_HEIGHT_PX = 256
    private const val MAX_REUSE_POOL_ITEMS = 24
    private const val MAX_REUSE_POOL_BYTES = 2 * 1024 * 1024
    private const val REUSE_QUARANTINE_NS = 100_000_000L

    private val lock = Any()
    private var activeConfig: GlowHaloConfigSignature? = null
    private val inFlightKeys = HashSet<GlowHaloKey>()
    private val reusePool = ArrayDeque<PooledHaloBitmap>()
    private var reusePoolBytes = 0

    private val cache = object : LruCache<GlowHaloKey, GlowHaloBitmapEntry>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: GlowHaloKey, value: GlowHaloBitmapEntry): Int =
            value.byteCount.coerceAtLeast(1)

        override fun entryRemoved(
            evicted: Boolean,
            key: GlowHaloKey,
            oldValue: GlowHaloBitmapEntry,
            newValue: GlowHaloBitmapEntry?
        ) {
            if (newValue == null || oldValue.rawBitmap !== newValue.rawBitmap) {
                enqueueForReuseOrRecycleLocked(oldValue.rawBitmap)
            }
        }
    }

    fun resolveMaxBlurRadiusPx(
        wordEffect: LyricsWordEffect,
        haloMaxRadiusPx: Float,
        intensity: Float
    ): Float {
        val factor = if (wordEffect == LyricsWordEffect.SOFT_AURA) 0.65f else 1.0f
        return (haloMaxRadiusPx * factor * intensity.coerceAtLeast(0.15f)).coerceIn(2f, 24f)
    }

    fun buildConfigSignature(
        fontSizePx: Float,
        maxBlurRadiusPx: Float,
        typeface: Typeface?,
        weightValue: Int,
        isFakeBold: Boolean
    ): GlowHaloConfigSignature = GlowHaloConfigSignature(
        fontSizePxBucket = fontSizePx.roundToInt().coerceIn(10, 200),
        typefaceHash = typeface?.hashCode() ?: 0,
        weightValue = weightValue,
        maxBlurRadiusBucketPx = maxBlurRadiusPx.roundToInt().coerceIn(2, 24),
        isFakeBold = isFakeBold
    )

    fun invalidateIfConfigChanged(signature: GlowHaloConfigSignature) {
        synchronized(lock) {
            if (activeConfig != signature) {
                activeConfig = signature
                inFlightKeys.clear()
                cache.evictAll()
            }
        }
    }

    fun invalidate() {
        synchronized(lock) {
            activeConfig = null
            inFlightKeys.clear()
            cache.evictAll()
        }
    }

    fun cacheSizeBytes(): Int = synchronized(lock) { cache.size() }

    fun cacheEntryCount(): Int = synchronized(lock) { cache.snapshot().size }

    fun reusePoolCount(): Int = synchronized(lock) { reusePool.size }

    /**
     * Consulta rápida O(1) para la fase de dibujo: nunca genera bitmaps ni bloquea el hilo UI.
     */
    fun getIfReady(
        text: String,
        fontSizePx: Float,
        typeface: Typeface?,
        weightValue: Int
    ): GlowHaloBitmapEntry? {
        if (text.isBlank()) return null
        val key = GlowHaloKey(
            text = text,
            fontSizePxBucket = fontSizePx.roundToInt().coerceIn(10, 200),
            typefaceHash = typeface?.hashCode() ?: 0,
            weightValue = weightValue
        )
        return synchronized(lock) {
            cache.get(key)
        }
    }

    /**
     * Precalienta los halos de la línea activa y las siguientes en `Dispatchers.Default`.
     */
    suspend fun preheatLines(
        lines: List<LrcLine>,
        startIndex: Int,
        lookaheadLines: Int = 3,
        fontSizePx: Float,
        maxBlurRadiusPx: Float,
        typeface: Typeface?,
        weightValue: Int,
        isFakeBold: Boolean
    ) {
        if (lines.isEmpty()) return
        val from = startIndex.coerceIn(0, lines.lastIndex)
        val to = min(lines.lastIndex, from + lookaheadLines.coerceAtLeast(0))
        withContext(Dispatchers.Default) {
            val signature = buildConfigSignature(
                fontSizePx = fontSizePx,
                maxBlurRadiusPx = maxBlurRadiusPx,
                typeface = typeface,
                weightValue = weightValue,
                isFakeBold = isFakeBold
            )
            invalidateIfConfigChanged(signature)
            for (idx in from..to) {
                val line = lines[idx]
                for (word in line.words) {
                    ensureActive()
                    val clean = word.text.trim()
                    if (clean.isEmpty()) continue
                    ensureGeneratedOffThread(
                        text = clean,
                        fontSizePx = fontSizePx,
                        maxBlurRadiusPx = maxBlurRadiusPx,
                        typeface = typeface,
                        weightValue = weightValue,
                        isFakeBold = isFakeBold,
                        signature = signature
                    )
                }
            }
        }
    }

    /**
     * Precalienta piezas ya medidas (cubre palabras largas partidas en múltiples líneas visuales).
     */
    suspend fun preheatPieces(
        pieces: List<MeasuredWordPiece>,
        fontSizePx: Float,
        maxBlurRadiusPx: Float,
        typeface: Typeface?,
        weightValue: Int,
        isFakeBold: Boolean
    ) {
        if (pieces.isEmpty()) return
        withContext(Dispatchers.Default) {
            val signature = buildConfigSignature(
                fontSizePx = fontSizePx,
                maxBlurRadiusPx = maxBlurRadiusPx,
                typeface = typeface,
                weightValue = weightValue,
                isFakeBold = isFakeBold
            )
            invalidateIfConfigChanged(signature)
            for (piece in pieces) {
                ensureActive()
                val clean = piece.text.trim()
                if (clean.isEmpty()) continue
                ensureGeneratedOffThread(
                    text = clean,
                    fontSizePx = fontSizePx,
                    maxBlurRadiusPx = maxBlurRadiusPx,
                    typeface = typeface,
                    weightValue = weightValue,
                    isFakeBold = isFakeBold,
                    signature = signature
                )
            }
        }
    }

    private fun ensureGeneratedOffThread(
        text: String,
        fontSizePx: Float,
        maxBlurRadiusPx: Float,
        typeface: Typeface?,
        weightValue: Int,
        isFakeBold: Boolean,
        signature: GlowHaloConfigSignature
    ) {
        val key = GlowHaloKey(
            text = text,
            fontSizePxBucket = signature.fontSizePxBucket,
            typefaceHash = signature.typefaceHash,
            weightValue = signature.weightValue
        )
        synchronized(lock) {
            if (activeConfig != signature) return
            if (cache.get(key) != null) return
            if (!inFlightKeys.add(key)) return
        }

        var generatedEntry: GlowHaloBitmapEntry? = null
        try {
            generatedEntry = renderHaloBitmap(
                text = text,
                fontSizePx = fontSizePx,
                maxBlurRadiusPx = maxBlurRadiusPx,
                typeface = typeface,
                isFakeBold = isFakeBold
            )
        } finally {
            synchronized(lock) {
                inFlightKeys.remove(key)
                val entry = generatedEntry
                if (entry != null) {
                    if (activeConfig == signature) {
                        cache.put(key, entry)
                    } else {
                        enqueueForReuseOrRecycleLocked(entry.rawBitmap)
                    }
                }
            }
        }
    }

    private fun renderHaloBitmap(
        text: String,
        fontSizePx: Float,
        maxBlurRadiusPx: Float,
        typeface: Typeface?,
        isFakeBold: Boolean
    ): GlowHaloBitmapEntry? = runCatching {
        val safeRadius = maxBlurRadiusPx.coerceIn(2f, 24f)
        val padLogicalPx = ceil(safeRadius * 1.4f).toInt().coerceIn(4, 34).toFloat()

        val measurePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSizePx
            this.typeface = typeface
            isFakeBoldText = typeface == null && isFakeBold
        }
        val textWidthLogical = measurePaint.measureText(text).coerceAtLeast(fontSizePx * 0.35f)
        val lineHeightLogical = (fontSizePx * 1.32f).coerceAtLeast(fontSizePx)

        val logicalW = (textWidthLogical + padLogicalPx * 2f).coerceAtLeast(8f)
        val logicalH = (lineHeightLogical + padLogicalPx * 2f).coerceAtLeast(8f)

        val scaleFactor = min(
            HALO_RENDER_SCALE,
            min(MAX_BITMAP_WIDTH_PX.toFloat() / logicalW, MAX_BITMAP_HEIGHT_PX.toFloat() / logicalH)
        ).coerceIn(0.15f, HALO_RENDER_SCALE)

        val bmpW = ceil(logicalW * scaleFactor).toInt().coerceIn(8, MAX_BITMAP_WIDTH_PX)
        val bmpH = ceil(logicalH * scaleFactor).toInt().coerceIn(8, MAX_BITMAP_HEIGHT_PX)

        val bitmap = acquirePooledBitmap(bmpW, bmpH)
            ?: Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val androidCanvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = fontSizePx * scaleFactor
            textAlign = android.graphics.Paint.Align.LEFT
            this.typeface = typeface
            isFakeBoldText = typeface == null && isFakeBold
            maskFilter = BlurMaskFilter((safeRadius * scaleFactor).coerceAtLeast(1.5f), BlurMaskFilter.Blur.NORMAL)
        }
        val fm = paint.fontMetrics
        val scaledLineH = lineHeightLogical * scaleFactor
        val scaledTextH = (fm.descent - fm.ascent).coerceAtLeast(1f)
        val topLeading = ((scaledLineH - scaledTextH) * 0.5f).coerceAtLeast(0f)
        val drawX = padLogicalPx * scaleFactor
        val drawBaselineY = padLogicalPx * scaleFactor + (-fm.ascent + topLeading)
        androidCanvas.drawText(text, drawX, drawBaselineY, paint)

        val byteCount = max(bitmap.allocationByteCount, bmpW * bmpH * 4)
        GlowHaloBitmapEntry(
            imageBitmap = bitmap.asImageBitmap(),
            rawBitmap = bitmap,
            padLogicalPx = padLogicalPx,
            logicalWidthPx = logicalW,
            logicalHeightPx = logicalH,
            byteCount = byteCount
        )
    }.getOrNull()

    private fun acquirePooledBitmap(reqW: Int, reqH: Int): Bitmap? {
        val nowNs = System.nanoTime()
        synchronized(lock) {
            // 1. Coincidencia exacta fuera de cuarentena
            for (i in reusePool.indices) {
                val entry = reusePool[i]
                val bmp = entry.bitmap
                if (nowNs - entry.evictedAtNs < REUSE_QUARANTINE_NS) continue
                if (!bmp.isRecycled && bmp.isMutable && bmp.width == reqW && bmp.height == reqH) {
                    reusePool.removeAt(i)
                    reusePoolBytes = (reusePoolBytes - bmp.allocationByteCount).coerceAtLeast(0)
                    bmp.eraseColor(android.graphics.Color.TRANSPARENT)
                    return bmp
                }
            }
            // 2. Reconfiguración si hay memoria suficiente en un bitmap reciclable
            val neededBytes = reqW * reqH * 4
            for (i in reusePool.indices) {
                val entry = reusePool[i]
                val bmp = entry.bitmap
                if (nowNs - entry.evictedAtNs < REUSE_QUARANTINE_NS) continue
                if (!bmp.isRecycled && bmp.isMutable && bmp.allocationByteCount >= neededBytes) {
                    val removedBytes = bmp.allocationByteCount
                    val ok = runCatching {
                        bmp.reconfigure(reqW, reqH, Bitmap.Config.ARGB_8888)
                    }.isSuccess
                    if (ok) {
                        reusePool.removeAt(i)
                        reusePoolBytes = (reusePoolBytes - removedBytes).coerceAtLeast(0)
                        bmp.eraseColor(android.graphics.Color.TRANSPARENT)
                        return bmp
                    }
                }
            }
        }
        return null
    }

    private fun enqueueForReuseOrRecycleLocked(bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val nowNs = System.nanoTime()
        if (bitmap.isMutable) {
            reusePool.addLast(PooledHaloBitmap(bitmap = bitmap, evictedAtNs = nowNs))
            reusePoolBytes += bitmap.allocationByteCount.coerceAtLeast(0)
        }
        // Limpiar bitmaps viejos fuera de la ventana de RenderThread si excedemos límites
        while ((reusePool.size > MAX_REUSE_POOL_ITEMS || reusePoolBytes > MAX_REUSE_POOL_BYTES) &&
            reusePool.isNotEmpty()
        ) {
            val oldest = reusePool.first()
            if (nowNs - oldest.evictedAtNs < REUSE_QUARANTINE_NS) break
            reusePool.removeFirst()
            reusePoolBytes = (reusePoolBytes - oldest.bitmap.allocationByteCount).coerceAtLeast(0)
            if (!oldest.bitmap.isRecycled) {
                runCatching { oldest.bitmap.recycle() }
            }
        }
    }
}

internal data class HaloClipBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

internal fun computeHaloClipBounds(
    piece: MeasuredWordPiece,
    prevPiece: MeasuredWordPiece?,
    nextPiece: MeasuredWordPiece?,
    wordPosMs: Long,
    canvasWidth: Float,
    canvasHeight: Float,
    verticalMarginPx: Float,
    extraLeftPadPx: Float = 2f
): HaloClipBounds {
    val nextActive = nextPiece != null && wordPosMs > nextPiece.startMs
    val leftClip = if (prevPiece != null && prevPiece.visualLineIndex == piece.visualLineIndex) {
        min(piece.leftPx - extraLeftPadPx, (prevPiece.rightPx + piece.leftPx) * 0.5f)
    } else {
        (piece.leftPx - extraLeftPadPx * 4f).coerceAtLeast(0f)
    }.coerceAtLeast(0f)

    val rightClip = if (nextPiece != null && nextPiece.visualLineIndex == piece.visualLineIndex && !nextActive) {
        min(
            nextPiece.leftPx - 0.5f,
            max(piece.rightPx + extraLeftPadPx, (piece.rightPx + nextPiece.leftPx) * 0.5f)
        )
    } else if (nextPiece != null && nextPiece.visualLineIndex == piece.visualLineIndex) {
        min(canvasWidth, max(piece.rightPx + 4f, (piece.rightPx + nextPiece.leftPx) * 0.5f))
    } else {
        canvasWidth
    }.coerceAtLeast(leftClip + 1f)

    val safeMargin = verticalMarginPx.coerceIn(0f, piece.heightPx * 0.22f)
    val topClip = (piece.topPx - safeMargin).coerceAtLeast(0f)
    val bottomClip = (piece.bottomPx + safeMargin)
        .coerceAtMost(canvasHeight)
        .coerceAtLeast(topClip + 1f)

    return HaloClipBounds(
        left = leftClip,
        top = topClip,
        right = rightClip,
        bottom = bottomClip
    )
}

/**
 * Mapea los spans de palabras de `line.words` sobre un `TextLayoutResult` ya medido,
 * preservando cortes por salto de línea y alineación (`LEFT`, `CENTER`, `RIGHT`).
 */
fun buildMeasuredLyricsLine(
    line: LrcLine,
    fullLayout: TextLayoutResult,
    style: TextStyle,
    textMeasurer: TextMeasurer
): MeasuredLyricsLine {
    val text = line.text
    val pieces = mutableListOf<MeasuredWordPiece>()

    if (line.words.isNotEmpty() && text.isNotEmpty()) {
        var cursor = 0
        line.words.forEachIndexed { wIdx, word ->
            val rawWord = word.text
            if (rawWord.isEmpty()) return@forEachIndexed

            val trimmed = rawWord.trim()
            val matchIdx = when {
                text.startsWith(rawWord, startIndex = cursor) -> cursor
                trimmed.isNotEmpty() -> text.indexOf(trimmed, startIndex = cursor)
                else -> -1
            }

            if (matchIdx < 0) return@forEachIndexed

            val matchLen = if (text.startsWith(rawWord, startIndex = matchIdx)) rawWord.length else trimmed.length
            val rawEnd = (matchIdx + matchLen).coerceAtMost(text.length)
            cursor = rawEnd

            // Recortar espacios iniciales/finales del bounding box para que glow/aura y wipe sean precisos.
            var inkStart = matchIdx
            while (inkStart < rawEnd && text[inkStart].isWhitespace()) inkStart++
            var inkEnd = rawEnd
            while (inkEnd > inkStart && text[inkEnd - 1].isWhitespace()) inkEnd--

            if (inkEnd <= inkStart) return@forEachIndexed

            val safeStartMs = word.startMs
            val safeEndMs = max(word.endMs, safeStartMs + MIN_WORD_WIPE_DURATION_MS)

            val firstLine = fullLayout.getLineForOffset(inkStart)
            val lastLine = fullLayout.getLineForOffset(inkEnd - 1)

            for (vLine in firstLine..lastLine) {
                val segStart = if (vLine == firstLine) inkStart else fullLayout.getLineStart(vLine)
                val segEnd = if (vLine == lastLine) inkEnd else fullLayout.getLineEnd(vLine, visibleEnd = true)

                var cleanSegStart = segStart
                while (cleanSegStart < segEnd && text[cleanSegStart].isWhitespace()) cleanSegStart++
                var cleanSegEnd = segEnd
                while (cleanSegEnd > cleanSegStart && text[cleanSegEnd - 1].isWhitespace()) cleanSegEnd--

                if (cleanSegEnd <= cleanSegStart) continue

                val segText = text.substring(cleanSegStart, cleanSegEnd)
                val firstBox = fullLayout.getBoundingBox(cleanSegStart)
                val lastBox = fullLayout.getBoundingBox(cleanSegEnd - 1)
                val topPx = fullLayout.getLineTop(vLine)
                val bottomPx = fullLayout.getLineBottom(vLine)
                val leftPx = min(firstBox.left, lastBox.left)
                val rightPx = max(firstBox.right, lastBox.right)
                val pieceLayout = textMeasurer.measure(text = segText, style = style)

                pieces += MeasuredWordPiece(
                    wordIndex = wIdx,
                    text = segText,
                    startMs = safeStartMs,
                    endMs = safeEndMs,
                    visualLineIndex = vLine,
                    leftPx = leftPx,
                    topPx = topPx,
                    rightPx = rightPx,
                    bottomPx = bottomPx,
                    layout = pieceLayout
                )
            }
        }
    }

    var totalLineW = 0f
    for (v in 0 until fullLayout.lineCount) {
        totalLineW += (fullLayout.getLineRight(v) - fullLayout.getLineLeft(v)).coerceAtLeast(0f)
    }

    return MeasuredLyricsLine(
        fullLayout = fullLayout,
        wordPieces = pieces,
        piecesByVisualLine = pieces.groupBy { it.visualLineIndex },
        totalVisualLinesWidthPx = totalLineW.coerceAtLeast(1f)
    )
}

fun computeWordProgress(startMs: Long, endMs: Long, positionMs: Long): Float {
    if (positionMs <= startMs) return 0f
    val span = max(endMs - startMs, MIN_WORD_WIPE_DURATION_MS)
    if (positionMs >= startMs + span) return 1f
    return ((positionMs - startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
}

/**
 * Renderizador de letras de alto rendimiento basado en `TextMeasurer` + `Canvas`.
 * - Cero `buildAnnotatedString` o recomposiciones por frame.
 * - Soporta relleno progresivo con borde difuminado, degradado, todos los efectos `LyricsWordEffect`,
 *   respaldo progresivo suave para `.lrc` de línea completa y color interpolado en fase de dibujo.
 */
@Composable
fun LyricsCanvasText(
    line: LrcLine,
    nextLineTimestampMs: Long?,
    isHighlighted: Boolean,
    isPast: Boolean,
    isPlainOnly: Boolean,
    fontFamily: FontFamily,
    baseWeight: FontWeight,
    textAlign: TextAlign,
    lyricsSettings: LyricsSettings,
    resolvedColors: ResolvedLyricsColors,
    effectivePositionProvider: () -> Long,
    focusProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val fxLevel = LocalEffectsLevel.current
    val fontFamilyResolver = LocalFontFamilyResolver.current
    // Mantener estilo estable entre estados activo/inactivo para evitar remedir TextLayoutResult en el hilo UI
    val effectiveStyle = remember(
        fontFamily,
        baseWeight,
        lyricsSettings.fontSizeSp,
        textAlign
    ) {
        TextStyle(
            fontFamily = fontFamily,
            fontWeight = baseWeight,
            fontSize = lyricsSettings.fontSizeSp.sp,
            lineHeight = (lyricsSettings.fontSizeSp * 1.32f).sp,
            textAlign = textAlign
        )
    }
    val resolvedTypeface = remember(fontFamilyResolver, fontFamily, baseWeight) {
        runCatching {
            fontFamilyResolver.resolve(
                fontFamily = fontFamily,
                fontWeight = baseWeight
            ).value as? Typeface
        }.getOrNull()
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val safeWidthPx = constraints.maxWidth.coerceAtLeast(1)

        val measured = remember(line.text, line.words, effectiveStyle, safeWidthPx) {
            val fullLayout = textMeasurer.measure(
                text = line.text,
                style = effectiveStyle,
                constraints = Constraints(maxWidth = safeWidthPx)
            )
            buildMeasuredLyricsLine(
                line = line,
                fullLayout = fullLayout,
                style = effectiveStyle,
                textMeasurer = textMeasurer
            )
        }

        val heightDp = with(density) { measured.fullLayout.size.height.toDp() }
        val widthFloat = safeWidthPx.toFloat().coerceAtLeast(1f)
        val sungBrush = remember(
            lyricsSettings.gradientEnabled,
            resolvedColors.sungWord,
            resolvedColors.activeWord,
            resolvedColors.secondaryGradient,
            widthFloat
        ) {
            if (lyricsSettings.gradientEnabled) {
                Brush.horizontalGradient(
                    colors = listOf(resolvedColors.sungWord, resolvedColors.activeWord, resolvedColors.secondaryGradient),
                    startX = 0f,
                    endX = widthFloat
                )
            } else {
                Brush.horizontalGradient(
                    colors = listOf(resolvedColors.activeWord, resolvedColors.activeWord),
                    startX = 0f,
                    endX = widthFloat
                )
            }
        }
        val layerPaint = remember { Paint() }
        val fontSizePx = with(density) { lyricsSettings.fontSizeSp.sp.toPx() }
        val featherWidthPx = with(density) { 14.dp.toPx() }
        val haloMaxRadiusPx = with(density) { 10.dp.toPx() }
        val haloVerticalMarginPx = with(density) { 3.5.dp.toPx() }
        val allowHaloBitmap = fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED
        val usesHaloEffect = lyricsSettings.wordEffect == LyricsWordEffect.GLOW ||
            lyricsSettings.wordEffect == LyricsWordEffect.SOFT_AURA
        val fixedHaloRadiusPx = GlobalGlowHaloCache.resolveMaxBlurRadiusPx(
            wordEffect = lyricsSettings.wordEffect,
            haloMaxRadiusPx = haloMaxRadiusPx,
            intensity = lyricsSettings.wordEffectIntensity
        )

        LaunchedEffect(
            isHighlighted,
            isPlainOnly,
            lyricsSettings.wordByWordHighlight,
            lyricsSettings.wordEffect,
            lyricsSettings.wordEffectIntensity,
            allowHaloBitmap,
            measured.wordPieces,
            fontSizePx,
            resolvedTypeface,
            baseWeight
        ) {
            if (!isPlainOnly &&
                isHighlighted &&
                lyricsSettings.wordByWordHighlight &&
                allowHaloBitmap &&
                usesHaloEffect &&
                measured.wordPieces.isNotEmpty()
            ) {
                GlobalGlowHaloCache.preheatPieces(
                    pieces = measured.wordPieces,
                    fontSizePx = fontSizePx,
                    maxBlurRadiusPx = fixedHaloRadiusPx,
                    typeface = resolvedTypeface,
                    weightValue = baseWeight.weight,
                    isFakeBold = baseWeight >= FontWeight.Bold
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp.coerceAtLeast(1.dp))
                .semantics { text = AnnotatedString(line.text) }
        ) {
            val layout = measured.fullLayout
            val f = focusProvider().coerceIn(0f, 1f)
            val nonActiveTarget = if (isPast) resolvedColors.past else resolvedColors.inactive
            val baseLineColor = lerp(nonActiveTarget, resolvedColors.active, f)

            val shouldAnimateWords = !isPlainOnly && isHighlighted && lyricsSettings.wordByWordHighlight
            if (!shouldAnimateWords) {
                drawText(
                    textLayoutResult = layout,
                    color = baseLineColor
                )
                return@Canvas
            }

            val posMs = effectivePositionProvider()
            val wordPosMs = posMs + lyricsSettings.wordOffsetMs
            val futureColor = baseLineColor.copy(alpha = 0.42f)

            if (line.words.isEmpty() || lyricsSettings.wordEffect == LyricsWordEffect.PROGRESSIVE_FILL) {
                // Relleno progresivo suave por máscara horizontal (funciona para word-timed y respaldo line-timed)
                drawText(
                    textLayoutResult = layout,
                    color = futureColor
                )

                val lineDurationMs = ((nextLineTimestampMs ?: (line.timestampMs + 3600L)) - line.timestampMs)
                    .coerceIn(1000L, 12_000L)

                drawContext.canvas.saveLayer(
                    Rect(0f, 0f, size.width, size.height),
                    layerPaint
                )
                drawText(
                    textLayoutResult = layout,
                    brush = sungBrush
                )

                if (measured.wordPieces.isNotEmpty()) {
                    for (v in 0 until layout.lineCount) {
                        val vTop = layout.getLineTop(v)
                        val vBottom = layout.getLineBottom(v)
                        val vLeft = layout.getLineLeft(v)
                        val vRight = layout.getLineRight(v)
                        val rowPieces = measured.piecesByVisualLine[v].orEmpty()

                        val wipeX: Float = if (rowPieces.isEmpty()) {
                            vLeft
                        } else {
                            var computedX = rowPieces.first().leftPx
                            var allDone = true
                            for (pIdx in rowPieces.indices) {
                                val piece = rowPieces[pIdx]
                                val prog = computeWordProgress(piece.startMs, piece.endMs, wordPosMs)
                                if (prog <= 0f) {
                                    allDone = false
                                    break
                                } else if (prog < 1f) {
                                    allDone = false
                                    computedX = max(computedX, lerp(piece.leftPx, piece.rightPx, prog))
                                    break
                                } else {
                                    computedX = max(computedX, piece.rightPx)
                                }
                            }
                            if (allDone) vRight else computedX
                        }

                        applyHorizontalWipeMask(
                            wipeX = wipeX,
                            lineLeft = vLeft,
                            lineRight = vRight,
                            lineTop = vTop,
                            lineBottom = vBottom,
                            canvasWidth = size.width,
                            featherPx = featherWidthPx
                        )
                    }
                } else {
                    // Respaldo suave distribuido a lo largo de la duración de la línea completa (.lrc normal)
                    val lineProg = ((posMs - line.timestampMs).toFloat() / lineDurationMs.toFloat()).coerceIn(0f, 1f)
                    var remainingDist = lineProg * measured.totalVisualLinesWidthPx
                    for (v in 0 until layout.lineCount) {
                        val vTop = layout.getLineTop(v)
                        val vBottom = layout.getLineBottom(v)
                        val vLeft = layout.getLineLeft(v)
                        val vRight = layout.getLineRight(v)
                        val segWidth = (vRight - vLeft).coerceAtLeast(0f)
                        val wipeX = (vLeft + remainingDist).coerceIn(vLeft, vRight)
                        remainingDist = (remainingDist - segWidth).coerceAtLeast(0f)

                        applyHorizontalWipeMask(
                            wipeX = wipeX,
                            lineLeft = vLeft,
                            lineRight = vRight,
                            lineTop = vTop,
                            lineBottom = vBottom,
                            canvasWidth = size.width,
                            featherPx = featherWidthPx
                        )
                    }
                }

                drawContext.canvas.restore()
                return@Canvas
            }

            // Efectos por palabra dedicados (GLOW, SOFT_AURA, LIFT, SCALE, SUBTLE_VIBRATION, WAVE)
            val intensity = lyricsSettings.wordEffectIntensity.coerceIn(0f, 1f)
            val effectMinDurationMs = lyricsSettings.wordEffectDurationMs.toLong().coerceIn(120L, 800L)
            val allPieces = measured.wordPieces

            for (pIdx in allPieces.indices) {
                val piece = allPieces[pIdx]
                val rawSpan = max(piece.endMs - piece.startMs, MIN_WORD_WIPE_DURATION_MS)
                val fillProg = ((wordPosMs - piece.startMs).toFloat() / rawSpan.toFloat()).coerceIn(0f, 1f)
                // Acotar el efecto al inicio de la palabra siguiente para que nunca invada antes de tiempo
                val nextStartMs = allPieces.getOrNull(pIdx + 1)?.startMs
                val maxEndMs = if (nextStartMs != null && nextStartMs > piece.startMs) {
                    min(piece.startMs + max(rawSpan, effectMinDurationMs), nextStartMs)
                } else {
                    piece.startMs + max(rawSpan, effectMinDurationMs)
                }
                val effectSpan = max(maxEndMs - piece.startMs, MIN_WORD_WIPE_DURATION_MS)
                val effectProg = ((wordPosMs - piece.startMs).toFloat() / effectSpan.toFloat()).coerceIn(0f, 1f)

                when {
                    fillProg <= 0f -> {
                        drawText(
                            textLayoutResult = piece.layout,
                            color = futureColor,
                            topLeft = piece.origin
                        )
                    }
                    effectProg >= 1f -> {
                        drawText(
                            textLayoutResult = piece.layout,
                            color = resolvedColors.sungWord,
                            topLeft = piece.origin
                        )
                    }
                    else -> {
                        val envelope = sin(effectProg * PI).toFloat().coerceIn(0f, 1f)
                        val activeTarget = if (lyricsSettings.gradientEnabled) {
                            lerp(resolvedColors.activeWord, resolvedColors.secondaryGradient, fillProg)
                        } else {
                            resolvedColors.activeWord
                        }
                        val wordColor = lerp(futureColor, activeTarget, fillProg)

                        when (lyricsSettings.wordEffect) {
                            LyricsWordEffect.PROGRESSIVE_FILL -> {
                                drawText(
                                    textLayoutResult = piece.layout,
                                    color = wordColor,
                                    topLeft = piece.origin
                                )
                            }
                            LyricsWordEffect.GLOW -> {
                                val nextPiece = allPieces.getOrNull(pIdx + 1)
                                val prevPiece = allPieces.getOrNull(pIdx - 1)
                                if (allowHaloBitmap && intensity > 0.05f) {
                                    val haloEntry = GlobalGlowHaloCache.getIfReady(
                                        text = piece.text,
                                        fontSizePx = fontSizePx,
                                        typeface = resolvedTypeface,
                                        weightValue = baseWeight.weight
                                    )
                                    if (haloEntry != null) {
                                        val clip = computeHaloClipBounds(
                                            piece = piece,
                                            prevPiece = prevPiece,
                                            nextPiece = nextPiece,
                                            wordPosMs = wordPosMs,
                                            canvasWidth = size.width,
                                            canvasHeight = size.height,
                                            verticalMarginPx = haloVerticalMarginPx,
                                            extraLeftPadPx = 2f
                                        )
                                        val haloScale = 1f + (0.04f + 0.08f * intensity) * envelope
                                        val centerX = piece.leftPx + piece.widthPx * 0.5f
                                        val centerY = piece.topPx + piece.heightPx * 0.5f
                                        val baseLeft = piece.leftPx - haloEntry.padLogicalPx
                                        val baseTop = piece.topPx - haloEntry.padLogicalPx
                                        val dstLeft = (centerX - (centerX - baseLeft) * haloScale).roundToInt()
                                        val dstTop = (centerY - (centerY - baseTop) * haloScale).roundToInt()
                                        val dstW = (haloEntry.logicalWidthPx * haloScale).roundToInt().coerceAtLeast(1)
                                        val dstH = (haloEntry.logicalHeightPx * haloScale).roundToInt().coerceAtLeast(1)

                                        clipRect(
                                            left = clip.left,
                                            top = clip.top,
                                            right = clip.right,
                                            bottom = clip.bottom
                                        ) {
                                            drawImage(
                                                image = haloEntry.imageBitmap,
                                                dstOffset = IntOffset(dstLeft, dstTop),
                                                dstSize = IntSize(dstW, dstH),
                                                alpha = (0.32f + 0.60f * envelope) * intensity,
                                                colorFilter = ColorFilter.tint(resolvedColors.activeWord),
                                                filterQuality = FilterQuality.Low
                                            )
                                        }
                                    }
                                }
                                drawText(
                                    textLayoutResult = piece.layout,
                                    color = wordColor,
                                    topLeft = piece.origin
                                )
                            }
                            LyricsWordEffect.SOFT_AURA -> {
                                val nextPiece = allPieces.getOrNull(pIdx + 1)
                                val prevPiece = allPieces.getOrNull(pIdx - 1)
                                val nextActive = nextPiece != null && wordPosMs > nextPiece.startMs
                                val maxRightBound = if (nextPiece != null && nextPiece.visualLineIndex == piece.visualLineIndex && !nextActive) {
                                    (nextPiece.leftPx - 1f).coerceAtLeast(piece.rightPx)
                                } else {
                                    piece.rightPx + 6f
                                }
                                val auraLeft = (piece.leftPx - 6f).coerceAtLeast(0f)
                                val auraWidth = (maxRightBound - auraLeft).coerceAtLeast(4f)
                                drawRoundRect(
                                    color = resolvedColors.activeWord.copy(alpha = 0.24f * intensity * envelope),
                                    topLeft = Offset(auraLeft, piece.topPx + 1f),
                                    size = Size(auraWidth, (piece.heightPx - 2f).coerceAtLeast(4f)),
                                    cornerRadius = CornerRadius(12f, 12f)
                                )
                                if (allowHaloBitmap && intensity > 0.08f) {
                                    val haloEntry = GlobalGlowHaloCache.getIfReady(
                                        text = piece.text,
                                        fontSizePx = fontSizePx,
                                        typeface = resolvedTypeface,
                                        weightValue = baseWeight.weight
                                    )
                                    if (haloEntry != null) {
                                        val clip = computeHaloClipBounds(
                                            piece = piece,
                                            prevPiece = prevPiece,
                                            nextPiece = nextPiece,
                                            wordPosMs = wordPosMs,
                                            canvasWidth = size.width,
                                            canvasHeight = size.height,
                                            verticalMarginPx = haloVerticalMarginPx,
                                            extraLeftPadPx = 6f
                                        )
                                        val haloScale = 1f + 0.05f * intensity * envelope
                                        val centerX = piece.leftPx + piece.widthPx * 0.5f
                                        val centerY = piece.topPx + piece.heightPx * 0.5f
                                        val baseLeft = piece.leftPx - haloEntry.padLogicalPx
                                        val baseTop = piece.topPx - haloEntry.padLogicalPx
                                        val dstLeft = (centerX - (centerX - baseLeft) * haloScale).roundToInt()
                                        val dstTop = (centerY - (centerY - baseTop) * haloScale).roundToInt()
                                        val dstW = (haloEntry.logicalWidthPx * haloScale).roundToInt().coerceAtLeast(1)
                                        val dstH = (haloEntry.logicalHeightPx * haloScale).roundToInt().coerceAtLeast(1)

                                        clipRect(
                                            left = auraLeft.coerceAtLeast(clip.left),
                                            top = clip.top,
                                            right = min(maxRightBound, clip.right).coerceAtLeast(auraLeft + 1f),
                                            bottom = clip.bottom
                                        ) {
                                            drawImage(
                                                image = haloEntry.imageBitmap,
                                                dstOffset = IntOffset(dstLeft, dstTop),
                                                dstSize = IntSize(dstW, dstH),
                                                alpha = 0.50f * intensity * envelope,
                                                colorFilter = ColorFilter.tint(resolvedColors.activeWord),
                                                filterQuality = FilterQuality.Low
                                            )
                                        }
                                    }
                                }
                                drawText(
                                    textLayoutResult = piece.layout,
                                    color = wordColor,
                                    topLeft = piece.origin
                                )
                            }
                            LyricsWordEffect.LIFT -> {
                                val dy = -fontSizePx * 0.18f * intensity * envelope
                                withTransform({ translate(top = dy) }) {
                                    drawText(
                                        textLayoutResult = piece.layout,
                                        color = wordColor,
                                        topLeft = piece.origin
                                    )
                                }
                            }
                            LyricsWordEffect.SCALE -> {
                                val s = 1f + 0.14f * intensity * envelope
                                withTransform({ scale(scaleX = s, scaleY = s, pivot = piece.center) }) {
                                    drawText(
                                        textLayoutResult = piece.layout,
                                        color = wordColor,
                                        topLeft = piece.origin
                                    )
                                }
                            }
                            LyricsWordEffect.SUBTLE_VIBRATION -> {
                                val vib = sin((effectProg * 14f) + piece.wordIndex)
                                val dy = fontSizePx * 0.055f * intensity * vib
                                withTransform({ translate(top = dy) }) {
                                    drawText(
                                        textLayoutResult = piece.layout,
                                        color = wordColor,
                                        topLeft = piece.origin
                                    )
                                }
                            }
                            LyricsWordEffect.WAVE -> {
                                val wavePhase = sin((effectProg * PI * 2f) + piece.wordIndex * 0.7f).toFloat()
                                val dy = -fontSizePx * 0.15f * intensity * wavePhase
                                withTransform({ translate(top = dy) }) {
                                    drawText(
                                        textLayoutResult = piece.layout,
                                        color = wordColor,
                                        topLeft = piece.origin
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.applyHorizontalWipeMask(
    wipeX: Float,
    lineLeft: Float,
    lineRight: Float,
    lineTop: Float,
    lineBottom: Float,
    canvasWidth: Float,
    featherPx: Float
) {
    val rowHeight = (lineBottom - lineTop).coerceAtLeast(1f)
    if (wipeX <= lineLeft + 0.5f) {
        drawRect(
            color = Color.Transparent,
            topLeft = Offset(0f, lineTop),
            size = Size(canvasWidth, rowHeight),
            blendMode = BlendMode.Clear
        )
        return
    }
    if (wipeX >= lineRight - 0.5f) {
        return
    }
    val halfFeather = min(featherPx * 0.5f, (lineRight - lineLeft).coerceAtLeast(2f) * 0.35f)
    val startX = (wipeX - halfFeather).coerceAtLeast(0f)
    val endX = (wipeX + halfFeather).coerceAtLeast(startX + 1f)
    val maskBrush = Brush.horizontalGradient(
        colors = listOf(Color.Black, Color.Transparent),
        startX = startX,
        endX = endX,
        tileMode = TileMode.Clamp
    )
    drawRect(
        brush = maskBrush,
        topLeft = Offset(0f, lineTop),
        size = Size(canvasWidth, rowHeight),
        blendMode = BlendMode.DstIn
    )
}

/**
 * Estado de una pausa instrumental larga entre versos o al inicio de la canción.
 */
data class InstrumentalGapState(
    val afterLineIndex: Int,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(1L)

    fun opacityAt(positionMs: Long): Float {
        if (positionMs <= startMs || positionMs >= endMs) return 0f
        val fadeIn = ((positionMs - startMs).toFloat() / 420f).coerceIn(0f, 1f)
        val fadeOut = ((endMs - positionMs).toFloat() / 380f).coerceIn(0f, 1f)
        return min(fadeIn, fadeOut)
    }

    fun progressAt(positionMs: Long): Float {
        val activeStart = startMs + 250L
        val activeEnd = (endMs - 250L).coerceAtLeast(activeStart + 1L)
        return ((positionMs - activeStart).toFloat() / (activeEnd - activeStart).toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * Detecta si en `positionMs` existe una pausa instrumental (> `minGapMs`, 5 s por defecto)
 * antes de la primera línea o después de terminar el contenido de la línea activa.
 */
fun findInstrumentalGap(
    lines: List<LrcLine>,
    positionMs: Long,
    minGapMs: Long = INSTRUMENTAL_MIN_GAP_MS
): InstrumentalGapState? {
    if (lines.isEmpty() || positionMs < 0L) return null

    val first = lines.first()
    if (first.timestampMs >= minGapMs && positionMs < first.timestampMs) {
        return InstrumentalGapState(
            afterLineIndex = -1,
            startMs = 200L,
            endMs = first.timestampMs
        )
    }

    var activeIdx = -1
    for (i in lines.indices) {
        if (lines[i].timestampMs <= positionMs) activeIdx = i else break
    }
    if (activeIdx < 0 || activeIdx >= lines.lastIndex) return null

    val current = lines[activeIdx]
    val next = lines[activeIdx + 1]
    val spokenEndMs = if (current.words.isNotEmpty()) {
        current.words.maxOf { it.endMs }.coerceIn(current.timestampMs, next.timestampMs)
    } else {
        val approxSpeech = (current.text.length * 65L).coerceIn(1200L, 3200L)
        (current.timestampMs + approxSpeech).coerceAtMost(next.timestampMs)
    }

    val gapMs = next.timestampMs - spokenEndMs
    if (gapMs >= minGapMs && positionMs in spokenEndMs until next.timestampMs) {
        return InstrumentalGapState(
            afterLineIndex = activeIdx,
            startMs = spokenEndMs + 200L,
            endMs = next.timestampMs
        )
    }
    return null
}

/**
 * Tres puntos respirando/llenándose progresivamente en Canvas para interludios instrumentales largos.
 */
@Composable
fun InstrumentalPauseDots(
    gapState: InstrumentalGapState?,
    alignment: LyricsAlignment,
    activeColor: Color,
    secondaryColor: Color,
    effectivePositionProvider: () -> Long,
    modifier: Modifier = Modifier
) {
    if (gapState == null) return

    val dotHorizontalArrangement = when (alignment) {
        LyricsAlignment.LEFT -> Alignment.CenterStart
        LyricsAlignment.CENTER -> Alignment.Center
        LyricsAlignment.RIGHT -> Alignment.CenterEnd
    }

    Box(
        contentAlignment = dotHorizontalArrangement,
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp)
            .testTag("lyrics_instrumental_dots")
    ) {
        Canvas(modifier = Modifier.size(width = 64.dp, height = 18.dp)) {
            val posMs = effectivePositionProvider()
            val overallOpacity = gapState.opacityAt(posMs)
            if (overallOpacity <= 0.01f) return@Canvas

            val gapProgress = gapState.progressAt(posMs)
            val baseRadius = 4.2.dp.toPx()
            val spacing = 16.dp.toPx()
            val startX = when (alignment) {
                LyricsAlignment.LEFT -> baseRadius * 1.4f
                LyricsAlignment.CENTER -> size.width * 0.5f - spacing
                LyricsAlignment.RIGHT -> size.width - baseRadius * 1.4f - spacing * 2f
            }
            val cy = size.height * 0.5f
            val timeSec = posMs / 1000.0

            for (i in 0..2) {
                val segStart = i / 3f
                val localFill = ((gapProgress - segStart) * 3f).coerceIn(0f, 1f)
                val breath = sin(timeSec * 3.0 - i * 0.65).toFloat()
                val scale = 0.88f + 0.16f * localFill + 0.10f * breath
                val radius = baseRadius * scale
                val dotAlpha = (0.28f + 0.72f * localFill) * overallOpacity
                val col = lerp(activeColor, secondaryColor, localFill * 0.45f)

                drawCircle(
                    color = col.copy(alpha = dotAlpha.coerceIn(0f, 1f)),
                    radius = radius,
                    center = Offset(startX + i * spacing, cy)
                )
            }
        }
    }
}

data class LyricsFpsSample(
    val fps: Int = 60,
    val avgFrameMs: Float = 16.7f
)

@Composable
fun rememberLyricsFpsTracker(enabled: Boolean): LyricsFpsSample {
    var sample by remember { mutableStateOf(LyricsFpsSample()) }

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        var lastFrameNs = 0L
        var frames = 0
        var windowNs = 0L
        while (isActive) {
            withFrameNanos { frameNs ->
                if (lastFrameNs != 0L) {
                    val delta = (frameNs - lastFrameNs).coerceIn(1_000_000L, 500_000_000L)
                    frames++
                    windowNs += delta
                    if (windowNs >= 350_000_000L) {
                        val avgMs = (windowNs.toFloat() / frames.toFloat()) / 1_000_000f
                        val fps = (1000f / avgMs.coerceAtLeast(1f)).roundToInt().coerceIn(1, 144)
                        sample = LyricsFpsSample(fps = fps, avgFrameMs = avgMs)
                        frames = 0
                        windowNs = 0L
                    }
                }
                lastFrameNs = frameNs
            }
        }
    }

    return sample
}

@Composable
fun LyricsFpsMeterBadge(
    sample: LyricsFpsSample,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.Black.copy(alpha = 0.58f),
        shape = MaterialTheme.shapes.small,
        modifier = modifier.testTag("lyrics_fps_meter_badge")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = "${sample.fps} FPS • ${String.format(Locale.US, "%.1f", sample.avgFrameMs)} ms",
                style = MaterialTheme.typography.labelSmall,
                color = if (sample.fps >= 55) Color(0xFF69F0AE) else Color(0xFFFFD54F),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Envuelve el tracker de FPS en un sub-árbol aislado para que sus actualizaciones cada 350 ms
 * no recompongan el `LazyColumn` completo de letras.
 */
@Composable
fun IsolatedLyricsFpsMeterOverlay(
    modifier: Modifier = Modifier
) {
    val sample = rememberLyricsFpsTracker(enabled = true)
    LyricsFpsMeterBadge(sample = sample, modifier = modifier)
}

internal data class ActiveWordDebugInfo(
    val wordIndex: Int,
    val span: LrcWordSpan
)

internal fun findActiveWordDebugInfo(
    line: LrcLine?,
    wordEffectiveMs: Long
): ActiveWordDebugInfo? {
    if (line == null || line.words.isEmpty()) return null
    var lastStartedIdx = -1
    for (idx in line.words.indices) {
        val w = line.words[idx]
        if (wordEffectiveMs in w.startMs..w.endMs) {
            return ActiveWordDebugInfo(wordIndex = idx, span = w)
        }
        if (w.startMs <= wordEffectiveMs) {
            lastStartedIdx = idx
        }
    }
    val chosenIdx = if (lastStartedIdx >= 0) lastStartedIdx else 0
    return ActiveWordDebugInfo(wordIndex = chosenIdx, span = line.words[chosenIdx])
}

internal fun buildLyricsDebugReport(
    song: Song,
    lyrics: LrcDocument,
    activeIndex: Int,
    smoothClockMs: Long,
    lastPlayerSampleMs: Long,
    songOffsetMs: Long,
    outputLatencyMs: Long,
    wordOffsetMs: Int,
    effectiveQuality: LyricsQualityType,
    effectiveSource: String
): String {
    val diffMs = smoothClockMs - lastPlayerSampleMs
    val combinedLineOffset = songOffsetMs + outputLatencyMs
    val lineEffectiveMs = lyrics.adjustedPositionMs(smoothClockMs, combinedLineOffset)
    val wordEffectiveMs = lineEffectiveMs + wordOffsetMs
    val activeLine = lyrics.lines.getOrNull(activeIndex)
    val activeWord = findActiveWordDebugInfo(activeLine, wordEffectiveMs)

    return buildString {
        appendLine("=== MuZicBit Depurar Letras ===")
        appendLine("Pista: ${song.title} — ${song.artist}")
        appendLine("Calidad/Fuente: ${effectiveQuality.badgeLabel} • $effectiveSource")
        appendLine("Reloj suave: $smoothClockMs ms | Muestra reproductor: $lastPlayerSampleMs ms | Dif: ${formatSignedDebugMs(diffMs)}")
        appendLine("Offsets: canción=${formatSignedDebugMs(songOffsetMs)} | salida=${formatSignedDebugMs(outputLatencyMs)} | archivo=${formatSignedDebugMs(lyrics.offsetMs)} | adelanto palabras=${formatSignedDebugMs(wordOffsetMs.toLong())}")
        appendLine("Posición efectiva línea: $lineEffectiveMs ms | Posición efectiva palabras: $wordEffectiveMs ms")
        if (activeLine != null) {
            appendLine("Línea activa #$activeIndex @ ${activeLine.timestampMs} ms: ${activeLine.text}")
            if (activeWord != null) {
                appendLine("Palabra activa #${activeWord.wordIndex} \"${activeWord.span.text.trim()}\" [${activeWord.span.startMs}..${activeWord.span.endMs} ms]")
            }
            if (activeLine.words.isEmpty()) {
                appendLine("Palabras de la línea activa: (sin tiempos por palabra)")
            } else {
                appendLine("Tiempos de la línea activa (${activeLine.words.size} palabras):")
                activeLine.words.forEachIndexed { idx, word ->
                    appendLine("  [$idx] \"${word.text.trim()}\": ${word.startMs}..${word.endMs} ms")
                }
            }
        } else {
            appendLine("Línea activa: ninguna (#$activeIndex)")
        }
    }.trimEnd()
}

private fun formatSignedDebugMs(ms: Long): String =
    if (ms > 0L) "+${ms} ms" else "$ms ms"

@Composable
fun LyricsSyncDebugOverlay(
    song: Song,
    lyrics: LrcDocument,
    activeIndex: Int,
    smoothPositionProvider: () -> Long,
    lastPlayerSampleProvider: () -> Long,
    songOffsetMs: Long,
    outputLatencyMs: Long,
    wordOffsetMs: Int,
    effectiveQuality: LyricsQualityType,
    effectiveSource: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1800L)
            copiedFeedback = false
        }
    }

    val smoothMs = smoothPositionProvider()
    val sampleMs = lastPlayerSampleProvider()
    val diffMs = smoothMs - sampleMs
    val lineEffectiveMs = lyrics.adjustedPositionMs(smoothMs, songOffsetMs + outputLatencyMs)
    val wordEffectiveMs = lineEffectiveMs + wordOffsetMs
    val activeLine = lyrics.lines.getOrNull(activeIndex)
    val activeWord = findActiveWordDebugInfo(activeLine, wordEffectiveMs)

    Surface(
        color = Color(0xCC090D16),
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 6.dp,
        modifier = modifier
            .widthIn(max = 380.dp)
            .testTag("lyrics_sync_debug_overlay")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Depurar letras • ${effectiveQuality.badgeLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF69F0AE)
                )
                Surface(
                    color = if (copiedFeedback) Color(0xFF2E7D32) else Color.White.copy(alpha = 0.16f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .clickable {
                            val report = buildLyricsDebugReport(
                                song = song,
                                lyrics = lyrics,
                                activeIndex = activeIndex,
                                smoothClockMs = smoothMs,
                                lastPlayerSampleMs = sampleMs,
                                songOffsetMs = songOffsetMs,
                                outputLatencyMs = outputLatencyMs,
                                wordOffsetMs = wordOffsetMs,
                                effectiveQuality = effectiveQuality,
                                effectiveSource = effectiveSource
                            )
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("MuZicBit Lyrics Debug", report))
                            copiedFeedback = true
                        }
                        .testTag("lyrics_copy_diagnostics_button")
                ) {
                    Text(
                        text = if (copiedFeedback) "Copiado" else "Copiar diagnóstico",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Reloj: ${smoothMs} ms | Muestra: ${sampleMs} ms | Dif: ${formatSignedDebugMs(diffMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White
            )
            Text(
                text = "Línea: #${if (activeIndex >= 0) activeIndex else "—"} (${activeLine?.timestampMs ?: 0L} ms) | Adelanto pal.: ${formatSignedDebugMs(wordOffsetMs.toLong())}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF90CAF9),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (activeWord != null) {
                    "Palabra #${activeWord.wordIndex} \"${activeWord.span.text.trim()}\" [${activeWord.span.startMs}..${activeWord.span.endMs} ms]"
                } else {
                    "Palabra: — (sin spans por palabra)"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFFFD54F),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private const val MIN_WORD_WIPE_DURATION_MS = 100L
private const val MANUAL_SCROLL_PAUSE_MS = 420L
private const val INSTRUMENTAL_MIN_GAP_MS = 5_000L
