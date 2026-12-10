// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.EffectsLevel
import com.example.model.ThinkingOrbsMode
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalThinkingOrbsMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

enum class OrbState(
    val key: String,
    val displayName: String,
    val a11yDescription: String
) {
    WORKING("working", "Trabajando", "Procesando tarea en segundo plano"),
    SEARCHING("searching", "Buscando", "Buscando contenido en biblioteca o red"),
    SOLVING("solving", "Analizando", "Analizando y conectando nodos de datos"),
    LISTENING("listening", "Escuchando", "Escuchando nivel de señal de audio"),
    COMPOSING("composing", "Componiendo", "Componiendo y mezclando elementos"),
    SHAPING("shaping", "Ordenando", "Organizando y dando forma a los elementos"),
    CONNECTING("connecting", "Conectando", "Enlazando dispositivos o servicios"),
    RESPONDING("responding", "Respondiendo", "Confirmando resultado de la operación"),
    BREATHING("breathing", "En reposo", "Indicador ambiental de reposo");

    companion object {
        fun fromKey(raw: String?): OrbState? {
            val clean = raw?.trim()?.lowercase() ?: return null
            return entries.find { it.key == clean }
        }
    }
}

data class OrbMotionPolicy(
    val shouldAnimate: Boolean,
    val reducedMotion: Boolean,
    val cap30Fps: Boolean,
    val speedFactor: Float
)

fun resolveOrbMotionPolicy(
    animatorDurationScale: Float,
    isPowerSaveMode: Boolean,
    effectsLevel: EffectsLevel,
    animationLevel: AnimationLevel,
    userMode: ThinkingOrbsMode
): OrbMotionPolicy {
    if (
        animatorDurationScale <= 0f ||
        isPowerSaveMode ||
        effectsLevel == EffectsLevel.OFF ||
        effectsLevel == EffectsLevel.MIN ||
        animationLevel == AnimationLevel.OFF ||
        userMode == ThinkingOrbsMode.OFF
    ) {
        return OrbMotionPolicy(
            shouldAnimate = false,
            reducedMotion = true,
            cap30Fps = true,
            speedFactor = 0f
        )
    }

    val reduced = userMode == ThinkingOrbsMode.REDUCED ||
        animationLevel == AnimationLevel.REDUCED ||
        effectsLevel == EffectsLevel.BALANCED
    val cap30 = reduced || effectsLevel == EffectsLevel.BALANCED
    val baseFactor = if (reduced) 0.55f else 1.0f
    return OrbMotionPolicy(
        shouldAnimate = true,
        reducedMotion = reduced,
        cap30Fps = cap30,
        speedFactor = baseFactor
    )
}

@Stable
class ThinkingOrbClockState internal constructor(
    initialPolicy: OrbMotionPolicy
) {
    var phaseSeconds by mutableFloatStateOf(0f)
        internal set

    var motionPolicy by mutableStateOf(initialPolicy)
        internal set

    private var activeSubscribers by mutableIntStateOf(0)

    val hasActiveSubscribers: Boolean
        get() = activeSubscribers > 0

    internal fun acquire() {
        activeSubscribers += 1
    }

    internal fun release() {
        if (activeSubscribers > 0) {
            activeSubscribers -= 1
        }
    }
}

val LocalThinkingOrbClock = staticCompositionLocalOf<ThinkingOrbClockState?> { null }

private const val TWO_PI = (PI * 2.0).toFloat()
private const val FRAME_NS_30FPS = 33_333_333L

@Composable
fun ProvideThinkingOrbClock(
    capTo30Fps: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val effectsLevel = LocalEffectsLevel.current
    val animationLevel = LocalAnimationLevel.current
    val userMode = LocalThinkingOrbsMode.current

    var animatorScale by remember(context) {
        mutableFloatStateOf(readAnimatorDurationScale(context))
    }
    var powerSaveMode by remember(context) {
        mutableStateOf(readPowerSaveMode(context))
    }
    var lifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(context) {
        val resolver = context.contentResolver
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animatorScale = readAnimatorDurationScale(context)
            }
        }
        runCatching { resolver.registerContentObserver(uri, false, observer) }
        onDispose { runCatching { resolver.unregisterContentObserver(observer) } }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                powerSaveMode = readPowerSaveMode(context)
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            lifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        lifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val policy = remember(animatorScale, powerSaveMode, effectsLevel, animationLevel, userMode, capTo30Fps) {
        val base = resolveOrbMotionPolicy(
            animatorDurationScale = animatorScale,
            isPowerSaveMode = powerSaveMode,
            effectsLevel = effectsLevel,
            animationLevel = animationLevel,
            userMode = userMode
        )
        if (capTo30Fps) base.copy(cap30Fps = true) else base
    }

    val clockState = remember { ThinkingOrbClockState(policy) }
    clockState.motionPolicy = policy

    LaunchedEffect(clockState) {
        snapshotFlow {
            clockState.hasActiveSubscribers && lifecycleStarted && clockState.motionPolicy.shouldAnimate
        }
            .distinctUntilChanged()
            .collectLatest { isActiveTicking ->
                if (!isActiveTicking) {
                    return@collectLatest
                }
                var lastFrameNs = 0L
                var lastPublishNs = 0L
                while (true) {
                    withFrameNanos { frameNs ->
                        if (lastFrameNs == 0L) {
                            lastFrameNs = frameNs
                            lastPublishNs = frameNs
                            clockState.phaseSeconds += 0.016f * clockState.motionPolicy.speedFactor
                            return@withFrameNanos
                        }
                        val minStepNs = if (clockState.motionPolicy.cap30Fps) FRAME_NS_30FPS else 0L
                        val elapsedSincePublish = frameNs - lastPublishNs
                        if (elapsedSincePublish >= minStepNs) {
                            val dtSec = ((frameNs - lastFrameNs).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
                            lastFrameNs = frameNs
                            lastPublishNs = frameNs
                            clockState.phaseSeconds = (clockState.phaseSeconds + dtSec * clockState.motionPolicy.speedFactor) % 3600f
                        }
                    }
                }
            }
    }

    CompositionLocalProvider(LocalThinkingOrbClock provides clockState) {
        content()
    }
}

private fun readAnimatorDurationScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}.getOrDefault(1f)

private fun readPowerSaveMode(context: Context): Boolean = runCatching {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    pm?.isPowerSaveMode == true
}.getOrDefault(false)

/**
 * Indicador reutilizable "Thinking Orbs" dibujado con [drawWithCache] sin asignaciones por frame,
 * alimentado por el reloj compartido [ProvideThinkingOrbClock].
 */
@Composable
fun ThinkingOrb(
    state: OrbState,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    progress: Float? = null,
    label: String? = null,
    active: Boolean = true,
    audioLevel: Float = 0f,
    speedMultiplier: Float = 1f,
    colorOverride: Color? = null,
    maxIndeterminateMs: Long = 0L,
    onRetry: (() -> Unit)? = null
) {
    val sharedClock = LocalThinkingOrbClock.current
    val effectsLevel = LocalEffectsLevel.current
    val animationLevel = LocalAnimationLevel.current
    val orbsMode = LocalThinkingOrbsMode.current
    val fallbackPolicy = remember(effectsLevel, animationLevel, orbsMode) {
        resolveOrbMotionPolicy(
            animatorDurationScale = 1f,
            isPowerSaveMode = false,
            effectsLevel = effectsLevel,
            animationLevel = animationLevel,
            userMode = orbsMode
        )
    }
    val motionPolicy = sharedClock?.motionPolicy ?: fallbackPolicy

    var timedOut by remember(state, active, progress == null) { mutableStateOf(false) }
    var retryNonce by remember { mutableIntStateOf(0) }

    val canTimeout = active &&
        progress == null &&
        maxIndeterminateMs > 0L &&
        state != OrbState.BREATHING &&
        state != OrbState.RESPONDING

    LaunchedEffect(canTimeout, maxIndeterminateMs, retryNonce, state) {
        if (!canTimeout) {
            timedOut = false
            return@LaunchedEffect
        }
        timedOut = false
        delay(maxIndeterminateMs)
        timedOut = true
    }

    val subscribeToClock = active && !timedOut && sharedClock != null && motionPolicy.shouldAnimate
    DisposableEffect(sharedClock, subscribeToClock) {
        val clock = sharedClock
        if (subscribeToClock) {
            clock?.acquire()
            onDispose { clock?.release() }
        } else {
            onDispose { }
        }
    }

    val primaryColor = colorOverride ?: MaterialTheme.colorScheme.primary
    val secondaryColor = colorOverride?.let { lerp(it, MaterialTheme.colorScheme.secondary, 0.45f) }
        ?: MaterialTheme.colorScheme.secondary
    val tertiaryColor = colorOverride?.let { lerp(it, MaterialTheme.colorScheme.tertiary, 0.55f) }
        ?: MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f)
    val errorColor = MaterialTheme.colorScheme.error
    val safeProgress = progress?.coerceIn(0f, 1f)
    val clampedAudio = audioLevel.coerceIn(0f, 1f)
    val clampedSpeed = speedMultiplier.coerceIn(0.25f, 3.0f)

    val timeoutLabel = stringResource(R.string.thinking_orbs_timeout)
    val retryLabel = stringResource(R.string.thinking_orbs_retry)
    val semanticText = remember(state, label, safeProgress, timedOut, timeoutLabel) {
        when {
            timedOut -> "${state.displayName}: $timeoutLabel"
            safeProgress != null -> {
                val pct = (safeProgress * 100f).toInt().coerceIn(0, 100)
                if (!label.isNullOrBlank()) "$label ($pct%)" else "${state.a11yDescription} ($pct%)"
            }
            !label.isNullOrBlank() -> "$label (${state.displayName})"
            else -> state.a11yDescription
        }
    }

    val displayLabel = remember(label, safeProgress, timedOut, timeoutLabel) {
        when {
            timedOut -> timeoutLabel
            label.isNullOrBlank() -> null
            safeProgress != null -> {
                val pct = (safeProgress * 100f).toInt().coerceIn(0, 100)
                "$label ($pct%)"
            }
            else -> label
        }
    }

    val containerModifier = modifier.semantics {
        liveRegion = LiveRegionMode.Polite
        contentDescription = semanticText
        if (safeProgress != null) {
            val pct = (safeProgress * 100f).toInt().coerceIn(0, 100)
            stateDescription = "$pct%"
        }
    }

    if (timedOut) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = containerModifier
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(errorColor.copy(alpha = 0.16f))
                    .testTag("thinking_orb_error_badge")
            ) {
                AppVectorIcon(
                    icon = AppIcon.WARNING,
                    contentDescription = timeoutLabel,
                    tint = errorColor,
                    size = (size * 0.62f).coerceAtLeast(14.dp)
                )
            }
            if (!displayLabel.isNullOrBlank()) {
                Text(
                    text = displayLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = errorColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onRetry != null) {
                OutlinedButton(
                    onClick = {
                        timedOut = false
                        retryNonce += 1
                        onRetry()
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("thinking_orb_retry_button")
                ) {
                    AppVectorIcon(AppIcon.REFRESH, contentDescription = null, size = 14.dp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(retryLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        return
    }

    val orbCanvas = @Composable {
        Box(
            modifier = Modifier
                .size(size)
                .drawWithCache {
                    val strokeThin = Stroke(
                        width = (this.size.minDimension * 0.095f).coerceIn(1.5f, 5.5f),
                        cap = StrokeCap.Round
                    )
                    val strokeMedium = Stroke(
                        width = (this.size.minDimension * 0.135f).coerceIn(2f, 7.5f),
                        cap = StrokeCap.Round
                    )
                    val cachedPath = Path()
                    val nodesX = FloatArray(6)
                    val nodesY = FloatArray(6)
                    val ambientBrush = Brush.radialGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.24f),
                            secondaryColor.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                        radius = this.size.minDimension * 0.5f
                    )
                    onDrawBehind {
                        val phase = if (active && motionPolicy.shouldAnimate && sharedClock != null) {
                            sharedClock.phaseSeconds * clampedSpeed
                        } else {
                            0.35f
                        }
                        val minDim = this.size.minDimension
                        val cx = this.size.width * 0.5f
                        val cy = this.size.height * 0.5f
                        val radius = minDim * 0.42f

                        drawCircle(
                            brush = ambientBrush,
                            radius = radius * 1.16f,
                            center = Offset(cx, cy)
                        )

                        if (safeProgress != null) {
                            drawDeterminateRing(
                                cx = cx,
                                cy = cy,
                                radius = radius,
                                progress = safeProgress,
                                phase = phase,
                                isAnimating = active && motionPolicy.shouldAnimate,
                                primaryColor = primaryColor,
                                secondaryColor = secondaryColor,
                                trackColor = trackColor,
                                stroke = strokeMedium
                            )
                        } else {
                            drawOrbState(
                                state = state,
                                phase = phase,
                                isAnimating = active && motionPolicy.shouldAnimate,
                                reducedMotion = motionPolicy.reducedMotion,
                                audioLevel = clampedAudio,
                                cx = cx,
                                cy = cy,
                                radius = radius,
                                primaryColor = primaryColor,
                                secondaryColor = secondaryColor,
                                tertiaryColor = tertiaryColor,
                                trackColor = trackColor,
                                strokeThin = strokeThin,
                                strokeMedium = strokeMedium,
                                path = cachedPath,
                                nodesX = nodesX,
                                nodesY = nodesY
                            )
                        }
                    }
                }
        )
    }

    if (displayLabel != null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = containerModifier
        ) {
            orbCanvas()
            Text(
                text = displayLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = containerModifier
        ) {
            orbCanvas()
        }
    }
}

private fun DrawScope.drawDeterminateRing(
    cx: Float,
    cy: Float,
    radius: Float,
    progress: Float,
    phase: Float,
    isAnimating: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    trackColor: Color,
    stroke: Stroke
) {
    val diameter = radius * 2f
    val topLeft = Offset(cx - radius, cy - radius)
    val arcSize = Size(diameter, diameter)
    drawCircle(
        color = trackColor,
        radius = radius,
        center = Offset(cx, cy),
        style = stroke
    )
    drawArc(
        color = primaryColor,
        startAngle = -90f,
        sweepAngle = (progress * 360f).coerceIn(4f, 360f),
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = stroke
    )
    val corePulse = if (isAnimating) 0.34f + 0.08f * sin(phase * 3.1f) else 0.34f
    drawCircle(
        color = secondaryColor.copy(alpha = 0.85f),
        radius = radius * corePulse,
        center = Offset(cx, cy)
    )
}

private fun DrawScope.drawOrbState(
    state: OrbState,
    phase: Float,
    isAnimating: Boolean,
    reducedMotion: Boolean,
    audioLevel: Float,
    cx: Float,
    cy: Float,
    radius: Float,
    primaryColor: Color,
    secondaryColor: Color,
    tertiaryColor: Color,
    trackColor: Color,
    strokeThin: Stroke,
    strokeMedium: Stroke,
    path: Path,
    nodesX: FloatArray,
    nodesY: FloatArray
) {
    when (state) {
        OrbState.WORKING -> {
            drawCircle(color = trackColor, radius = radius, center = Offset(cx, cy), style = strokeThin)
            val rotA = (phase * 170f) % 360f
            val rotB = (-phase * 115f + 120f) % 360f
            drawArc(
                color = primaryColor,
                startAngle = rotA,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(cx - radius, cy - radius),
                size = Size(radius * 2f, radius * 2f),
                style = strokeMedium
            )
            val rInner = radius * 0.64f
            drawArc(
                color = secondaryColor,
                startAngle = rotB,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(cx - rInner, cy - rInner),
                size = Size(rInner * 2f, rInner * 2f),
                style = strokeThin
            )
            drawCircle(color = tertiaryColor.copy(alpha = 0.9f), radius = radius * 0.22f, center = Offset(cx, cy))
        }

        OrbState.SEARCHING -> {
            drawCircle(color = trackColor, radius = radius, center = Offset(cx, cy), style = strokeThin)
            val sweep = (phase * 150f) % 360f
            drawArc(
                color = primaryColor.copy(alpha = 0.88f),
                startAngle = sweep,
                sweepAngle = 72f,
                useCenter = false,
                topLeft = Offset(cx - radius, cy - radius),
                size = Size(radius * 2f, radius * 2f),
                style = strokeMedium
            )
            val scanRad = Math.toRadians(sweep.toDouble()).toFloat()
            val dotR = radius * 0.72f
            val dotX = cx + cos(scanRad) * dotR
            val dotY = cy + sin(scanRad) * dotR
            drawCircle(color = tertiaryColor, radius = radius * 0.16f, center = Offset(dotX, dotY))
            val pulse = if (isAnimating) 0.28f + 0.16f * (0.5f + 0.5f * sin(phase * 3.4f)) else 0.34f
            drawCircle(
                color = secondaryColor.copy(alpha = 0.45f),
                radius = radius * pulse,
                center = Offset(cx, cy),
                style = strokeThin
            )
        }

        OrbState.SOLVING -> {
            val count = 5
            val ringR = radius * 0.74f
            val rotOffset = phase * (if (reducedMotion) 0.45f else 0.9f)
            for (i in 0 until count) {
                val angle = rotOffset + (TWO_PI * i / count)
                nodesX[i] = cx + cos(angle) * ringR
                nodesY[i] = cy + sin(angle) * ringR
            }
            for (i in 0 until count) {
                val next = (i + 1) % count
                val diag = (i + 2) % count
                drawLine(
                    color = primaryColor.copy(alpha = 0.42f),
                    start = Offset(nodesX[i], nodesY[i]),
                    end = Offset(nodesX[next], nodesY[next]),
                    strokeWidth = strokeThin.width * 0.7f
                )
                drawLine(
                    color = secondaryColor.copy(alpha = 0.25f),
                    start = Offset(nodesX[i], nodesY[i]),
                    end = Offset(nodesX[diag], nodesY[diag]),
                    strokeWidth = strokeThin.width * 0.55f
                )
            }
            for (i in 0 until count) {
                val pulse = if (isAnimating) 0.14f + 0.05f * sin(phase * 3.6f + i * 1.1f) else 0.15f
                drawCircle(
                    color = if (i % 2 == 0) primaryColor else tertiaryColor,
                    radius = radius * pulse,
                    center = Offset(nodesX[i], nodesY[i])
                )
            }
            drawCircle(color = secondaryColor.copy(alpha = 0.85f), radius = radius * 0.18f, center = Offset(cx, cy))
        }

        OrbState.LISTENING -> {
            val dynamicAmp = if (isAnimating) {
                (audioLevel * 0.7f + 0.3f * (0.5f + 0.5f * sin(phase * 4.5f))).coerceIn(0.15f, 1f)
            } else {
                0.45f
            }
            for (ring in 0 until 3) {
                val wavePhase = ((phase * 1.1f + ring * 0.33f) % 1f)
                val ringScale = 0.38f + wavePhase * 0.62f * (0.75f + 0.25f * dynamicAmp)
                val alpha = ((1f - wavePhase) * (0.45f + 0.45f * dynamicAmp)).coerceIn(0.12f, 0.9f)
                val c = if (ring == 0) primaryColor else if (ring == 1) secondaryColor else tertiaryColor
                drawCircle(
                    color = c.copy(alpha = alpha),
                    radius = radius * ringScale,
                    center = Offset(cx, cy),
                    style = strokeThin
                )
            }
            drawCircle(
                color = primaryColor,
                radius = radius * (0.24f + 0.14f * dynamicAmp),
                center = Offset(cx, cy)
            )
        }

        OrbState.COMPOSING -> {
            val flow = phase * 1.4f
            val offset1 = Offset(cx + cos(flow) * radius * 0.22f, cy + sin(flow * 1.2f) * radius * 0.22f)
            val offset2 = Offset(cx + cos(flow + 2.1f) * radius * 0.24f, cy + sin(flow * 0.9f + 1.8f) * radius * 0.24f)
            val offset3 = Offset(cx + cos(flow + 4.2f) * radius * 0.18f, cy + sin(flow * 1.1f + 3.6f) * radius * 0.18f)
            drawCircle(color = primaryColor.copy(alpha = 0.52f), radius = radius * 0.64f, center = offset1)
            drawCircle(color = secondaryColor.copy(alpha = 0.50f), radius = radius * 0.58f, center = offset2)
            drawCircle(color = tertiaryColor.copy(alpha = 0.48f), radius = radius * 0.50f, center = offset3)
            drawCircle(
                color = primaryColor.copy(alpha = 0.85f),
                radius = radius * 0.95f,
                center = Offset(cx, cy),
                style = strokeThin
            )
        }

        OrbState.SHAPING -> {
            val morph = 0.5f + 0.5f * sin(phase * 1.6f)
            val sides = 6
            path.reset()
            val rot = phase * 0.85f
            for (i in 0 until sides) {
                val baseAngle = rot + TWO_PI * i / sides
                val radial = radius * (0.68f + 0.24f * (if (i % 2 == 0) morph else 1f - morph))
                val x = cx + cos(baseAngle) * radial
                val y = cy + sin(baseAngle) * radial
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path = path, color = primaryColor.copy(alpha = 0.26f))
            drawPath(path = path, color = primaryColor, style = strokeThin)
            drawCircle(
                color = secondaryColor,
                radius = radius * (0.24f + 0.08f * morph),
                center = Offset(cx, cy)
            )
        }

        OrbState.CONNECTING -> {
            val orbitAngle = phase * 1.9f
            val sep = radius * 0.38f
            val leftCenter = Offset(cx - sep * 0.72f, cy + sin(orbitAngle) * radius * 0.12f)
            val rightCenter = Offset(cx + sep * 0.72f, cy - sin(orbitAngle) * radius * 0.12f)
            drawCircle(color = primaryColor, radius = radius * 0.48f, center = leftCenter, style = strokeThin)
            drawCircle(color = secondaryColor, radius = radius * 0.48f, center = rightCenter, style = strokeThin)
            val travel = 0.5f + 0.5f * sin(phase * 3.0f)
            val bridgeX = leftCenter.x + (rightCenter.x - leftCenter.x) * travel
            val bridgeY = leftCenter.y + (rightCenter.y - leftCenter.y) * travel
            drawCircle(color = tertiaryColor, radius = radius * 0.16f, center = Offset(bridgeX, bridgeY))
        }

        OrbState.RESPONDING -> {
            val cycle = (phase * 0.75f) % 1f
            val settle = if (isAnimating) cycle else 0.45f
            val fadeAlpha = (1f - settle * 0.65f).coerceIn(0.25f, 1f)
            val ringScale = 0.45f + settle * 0.52f
            drawCircle(
                color = primaryColor.copy(alpha = fadeAlpha * 0.30f),
                radius = radius * ringScale,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = primaryColor.copy(alpha = fadeAlpha),
                radius = radius * ringScale,
                center = Offset(cx, cy),
                style = strokeMedium
            )
            drawCircle(
                color = secondaryColor.copy(alpha = 0.9f),
                radius = radius * 0.30f,
                center = Offset(cx, cy)
            )
        }

        OrbState.BREATHING -> {
            // Ciclo lento de 5.5 segundos para reposo en pantalla principal
            val breathWave = if (isAnimating) {
                0.5f + 0.5f * sin((phase / 5.5f) * TWO_PI)
            } else {
                0.5f
            }
            val outerScale = 0.68f + 0.24f * breathWave
            val innerScale = 0.30f + 0.10f * breathWave
            drawCircle(
                color = primaryColor.copy(alpha = 0.16f + 0.14f * breathWave),
                radius = radius * outerScale,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = primaryColor.copy(alpha = 0.55f + 0.25f * breathWave),
                radius = radius * outerScale,
                center = Offset(cx, cy),
                style = strokeThin
            )
            drawCircle(
                color = secondaryColor.copy(alpha = 0.75f + 0.2f * breathWave),
                radius = radius * innerScale,
                center = Offset(cx, cy)
            )
        }
    }
}
