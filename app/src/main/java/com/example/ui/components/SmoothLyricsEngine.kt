package com.example.ui.components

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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.example.model.EffectsLevel
import com.example.model.LrcLine
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsLineTransition
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsSettings
import com.example.model.LyricsWordEffect
import com.example.ui.theme.LocalEffectsLevel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
    trackKey: Any?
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
        clock.reset(playerPositionFlow.value)
        posState.longValue = playerPositionFlow.value.coerceAtLeast(0L)
        playerPositionFlow.collect { reportedMs ->
            val updated = clock.onPlayerSample(
                reportedPositionMs = reportedMs,
                isPlaying = latestIsPlaying,
                playbackSpeed = latestSpeed,
                isBuffering = latestBuffering
            )
            if (!latestSmooth || !latestIsPlaying || latestBuffering) {
                posState.longValue = if (latestSmooth) updated else reportedMs.coerceAtLeast(0L)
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
            posState.longValue = clock.currentDiscreteOrFrozenMs(
                reportedPositionMs = playerPositionFlow.value,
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

private data class GlowHaloKey(
    val text: String,
    val fontSizePxBucket: Int,
    val radiusBucketPx: Int,
    val typefaceHash: Int,
    val layoutWidthPx: Int,
    val layoutHeightPx: Int
)

private data class GlowHaloBitmapEntry(
    val imageBitmap: ImageBitmap,
    val padPx: Int
)

private object GlobalGlowHaloCache {
    private val cache = LruCache<GlowHaloKey, GlowHaloBitmapEntry>(32)

    fun getOrCreate(
        piece: MeasuredWordPiece,
        fontSizePx: Float,
        blurRadiusPx: Float,
        typeface: Typeface?,
        isFakeBold: Boolean
    ): GlowHaloBitmapEntry? {
        val safeRadius = blurRadiusPx.coerceIn(2f, 24f)
        val radiusBucket = ((safeRadius / 2f).roundToInt() * 2).coerceIn(2, 24)
        val sizeBucket = fontSizePx.roundToInt().coerceIn(10, 200)
        val tfHash = (typeface?.hashCode() ?: 0) xor if (isFakeBold) 0x5A5A else 0
        val key = GlowHaloKey(
            text = piece.text,
            fontSizePxBucket = sizeBucket,
            radiusBucketPx = radiusBucket,
            typefaceHash = tfHash,
            layoutWidthPx = piece.layout.size.width,
            layoutHeightPx = piece.layout.size.height
        )
        synchronized(cache) {
            cache.get(key)?.let { return it }
        }
        return runCatching {
            val padPx = ceil(radiusBucket * 1.4f).toInt().coerceIn(4, 34)
            val bmpW = (piece.layout.size.width + padPx * 2).coerceIn(8, 1024)
            val bmpH = (piece.layout.size.height + padPx * 2).coerceIn(8, 512)
            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val androidCanvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = fontSizePx
                textAlign = android.graphics.Paint.Align.LEFT
                this.typeface = typeface
                isFakeBoldText = typeface == null && isFakeBold
                maskFilter = BlurMaskFilter(radiusBucket.toFloat(), BlurMaskFilter.Blur.NORMAL)
            }
            val baseline = if (piece.layout.lineCount > 0) {
                piece.layout.getLineBaseline(0)
            } else {
                fontSizePx
            }
            androidCanvas.drawText(
                piece.text,
                padPx.toFloat(),
                padPx.toFloat() + baseline,
                paint
            )
            GlowHaloBitmapEntry(bitmap.asImageBitmap(), padPx).also { entry ->
                synchronized(cache) {
                    cache.put(key, entry)
                }
            }
        }.getOrNull()
    }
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
        val allowHaloBitmap = fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED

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
                                val prog = computeWordProgress(piece.startMs, piece.endMs, posMs)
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
                val fillProg = ((posMs - piece.startMs).toFloat() / rawSpan.toFloat()).coerceIn(0f, 1f)
                // Acotar el efecto al inicio de la palabra siguiente para que nunca invada antes de tiempo
                val nextStartMs = allPieces.getOrNull(pIdx + 1)?.startMs
                val maxEndMs = if (nextStartMs != null && nextStartMs > piece.startMs) {
                    min(piece.startMs + max(rawSpan, effectMinDurationMs), nextStartMs)
                } else {
                    piece.startMs + max(rawSpan, effectMinDurationMs)
                }
                val effectSpan = max(maxEndMs - piece.startMs, MIN_WORD_WIPE_DURATION_MS)
                val effectProg = ((posMs - piece.startMs).toFloat() / effectSpan.toFloat()).coerceIn(0f, 1f)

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
                                    val targetRadius = (haloMaxRadiusPx * (0.55f + 0.45f * envelope) * intensity)
                                        .coerceAtLeast(2f)
                                    val haloEntry = GlobalGlowHaloCache.getOrCreate(
                                        piece = piece,
                                        fontSizePx = fontSizePx,
                                        blurRadiusPx = targetRadius,
                                        typeface = resolvedTypeface,
                                        isFakeBold = baseWeight >= FontWeight.Bold
                                    )
                                    if (haloEntry != null) {
                                        val nextActive = nextPiece != null && posMs > nextPiece.startMs
                                        val leftClip = if (prevPiece != null && prevPiece.visualLineIndex == piece.visualLineIndex) {
                                            min(piece.leftPx - 2f, (prevPiece.rightPx + piece.leftPx) * 0.5f)
                                        } else {
                                            0f
                                        }.coerceAtLeast(0f)
                                        val rightClip = if (nextPiece != null && nextPiece.visualLineIndex == piece.visualLineIndex && !nextActive) {
                                            min(
                                                nextPiece.leftPx - 0.5f,
                                                max(piece.rightPx + 2f, (piece.rightPx + nextPiece.leftPx) * 0.5f)
                                            )
                                        } else if (nextPiece != null && nextPiece.visualLineIndex == piece.visualLineIndex) {
                                            min(size.width, max(piece.rightPx + 4f, (piece.rightPx + nextPiece.leftPx) * 0.5f))
                                        } else {
                                            size.width
                                        }.coerceAtLeast(leftClip + 1f)
                                        clipRect(
                                            left = leftClip,
                                            top = 0f,
                                            right = rightClip,
                                            bottom = size.height
                                        ) {
                                            drawImage(
                                                image = haloEntry.imageBitmap,
                                                topLeft = Offset(piece.leftPx - haloEntry.padPx, piece.topPx - haloEntry.padPx),
                                                alpha = (0.35f + 0.55f * envelope) * intensity,
                                                colorFilter = ColorFilter.tint(resolvedColors.activeWord)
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
                                val nextActive = nextPiece != null && posMs > nextPiece.startMs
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
                                    val haloEntry = GlobalGlowHaloCache.getOrCreate(
                                        piece = piece,
                                        fontSizePx = fontSizePx,
                                        blurRadiusPx = (haloMaxRadiusPx * 0.65f * intensity).coerceAtLeast(2f),
                                        typeface = resolvedTypeface,
                                        isFakeBold = baseWeight >= FontWeight.Bold
                                    )
                                    if (haloEntry != null) {
                                        clipRect(
                                            left = auraLeft,
                                            top = 0f,
                                            right = maxRightBound.coerceAtLeast(auraLeft + 1f),
                                            bottom = size.height
                                        ) {
                                            drawImage(
                                                image = haloEntry.imageBitmap,
                                                topLeft = Offset(piece.leftPx - haloEntry.padPx, piece.topPx - haloEntry.padPx),
                                                alpha = 0.50f * intensity * envelope,
                                                colorFilter = ColorFilter.tint(resolvedColors.activeWord)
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
                text = "${sample.fps} FPS • ${String.format("%.1f", sample.avgFrameMs)} ms",
                style = MaterialTheme.typography.labelSmall,
                color = if (sample.fps >= 55) Color(0xFF69F0AE) else Color(0xFFFFD54F),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private const val MIN_WORD_WIPE_DURATION_MS = 100L
private const val MANUAL_SCROLL_PAUSE_MS = 420L
private const val INSTRUMENTAL_MIN_GAP_MS = 5_000L
