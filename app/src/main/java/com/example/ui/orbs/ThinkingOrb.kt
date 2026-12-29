/*
 * ThinkingOrb.kt
 *
 * Componente de Jetpack Compose para los "Thinking Orbs" de Demuvys.
 * Usa el motor ThinkingOrbsEngine.kt (port de https://github.com/Jakubantalik/thinking-orbs,
 * MIT License, Copyright (c) 2026 Jakub Antalik; ver LICENSE-thinking-orbs.txt).
 *
 * Comportamiento:
 *  - Un solo reloj compartido: todos los orbes visibles quedan en fase.
 *  - Se detiene solo cuando la pantalla no está visible (ciclo de vida) o active = false.
 *  - Reducción de movimiento: animaciones del sistema en 0 -> cuadro estático.
 *    OrbMotion.REDUCED -> más lento y a 30 fps; OrbMotion.OFF -> cuadro estático.
 *  - Ahorro de batería del sistema -> 30 fps.
 *  - Colores: tinta en escala de grises que se adapta al tema (claro, oscuro y AMOLED), o un
 *    color de acento con el parámetro [tint].
 *  - Si hay [progress] se dibuja además un anillo de progreso determinado.
 */
package com.example.ui.orbs

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** Ajuste "Orbes animados" de la app. */
enum class OrbMotion { NORMAL, REDUCED, OFF }

/**
 * Provee el ajuste "Orbes animados" a toda la jerarquía. Por defecto NORMAL; la app lo debe
 * sustituir con el valor guardado (y con OFF/REDUCED si el "Nivel de efectos" es bajo).
 */
val LocalOrbMotion = compositionLocalOf { OrbMotion.NORMAL }

/** Reloj compartido: todos los orbes leen el mismo tiempo, así que quedan en fase. */
internal object OrbClock {
    private val epoch = System.nanoTime()
    fun seconds(): Double = (System.nanoTime() - epoch) / 1_000_000_000.0
}

private class SystemFlags(val animatorsOff: Boolean, val powerSave: Boolean)

private fun readSystemFlags(context: Context): SystemFlags {
    val scale = try {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    } catch (e: Exception) {
        1f
    }
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return SystemFlags(animatorsOff = scale == 0f, powerSave = pm?.isPowerSaveMode == true)
}

private fun inkColor(white: Double, alpha: Double, dark: Boolean, tint: Color): Color {
    val w = white.coerceIn(0.0, 1.0)
    val a = alpha.coerceIn(0.0, 1.0)
    return if (!tint.isSpecified) {
        val g = (if (dark) 1.0 - w else w).toFloat()
        Color(g, g, g, a.toFloat())
    } else {
        // Con color de acento, la profundidad se expresa con la opacidad: lo cercano es más fuerte
        tint.copy(alpha = (a * (0.25 + 0.75 * (1.0 - w))).toFloat().coerceIn(0f, 1f))
    }
}

/**
 * Orbe animado. Dibuja puntos en 3D con una de nueve animaciones ([OrbState]).
 *
 * @param state    qué está haciendo la app (Working, Searching, Solving, Listening, Connecting,
 *                 Weaving/Responding, Composing, Breathing, Shaping).
 * @param size     tamaño en dp. Hasta 36 dp usa el ajuste "pequeño" (20) y más usa el "grande" (64).
 * @param progress si no es nulo, dibuja además un anillo de progreso determinado (0f..1f).
 * @param label    texto que leen los lectores de pantalla (por defecto, el del estado).
 * @param active   false = congela la animación en el cuadro actual.
 * @param speed    multiplicador de velocidad sobre el del preset.
 * @param tint     color de acento opcional; si es Unspecified usa la tinta gris del tema.
 * @param motion   ajuste de movimiento (por defecto el de [LocalOrbMotion]).
 */
@Composable
fun ThinkingOrb(
    state: OrbState,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    progress: Float? = null,
    label: String? = null,
    active: Boolean = true,
    speed: Float = 1f,
    tint: Color = Color.Unspecified,
    motion: OrbMotion = LocalOrbMotion.current
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifeState by lifecycle.currentStateFlow.collectAsState()
    val visible = lifeState.isAtLeast(Lifecycle.State.STARTED)

    // Se vuelve a leer cuando la app regresa al primer plano
    val flags = remember(lifeState, context) { readSystemFlags(context) }

    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sizeDp = size.value
    val presetSize = ThinkingOrbsEngine.presetFor(sizeDp)
    val resolved = remember(state, presetSize) { ThinkingOrbsEngine.resolve(state, presetSize) }

    val staticFrame = motion == OrbMotion.OFF || flags.animatorsOff
    val animate = active && visible && !staticFrame
    val frameBudgetNanos = if (flags.powerSave || motion == OrbMotion.REDUCED) 33_000_000L else 0L
    val speedFactor = (speed * (if (motion == OrbMotion.REDUCED) 0.5f else 1f)).toDouble()

    val tickState = remember { mutableDoubleStateOf(OrbClock.seconds()) }
    LaunchedEffect(animate, frameBudgetNanos) {
        if (animate) {
            var last = 0L
            while (true) {
                androidx.compose.runtime.withFrameNanos { now ->
                    if (frameBudgetNanos == 0L || now - last >= frameBudgetNanos) {
                        last = now
                        tickState.doubleValue = OrbClock.seconds()
                    }
                }
            }
        }
    }

    val ringColor = if (tint.isSpecified) tint else MaterialTheme.colorScheme.primary
    val description = label ?: state.labelEs

    Canvas(
        modifier = modifier
            .size(size)
            .semantics {
                contentDescription = description
                role = Role.Image
                liveRegion = LiveRegionMode.Polite
            }
    ) {
        val dens = density
        val tSeconds = if (staticFrame) {
            ThinkingOrbsEngine.STATIC_TIME
        } else {
            tickState.doubleValue * resolved.speed * speedFactor
        }
        val frame = ThinkingOrbsEngine.frame(resolved.mode, sizeDp.toDouble(), tSeconds, resolved.opts)

        // Las líneas (modo Connecting) se dibujan primero, para que los nodos queden encima
        for (l in frame.lines) {
            drawLine(
                color = inkColor(l.white, l.a, dark, tint),
                start = Offset((l.x1 * dens).toFloat(), (l.y1 * dens).toFloat()),
                end = Offset((l.x2 * dens).toFloat(), (l.y2 * dens).toFloat()),
                strokeWidth = (l.w * dens).toFloat()
            )
        }
        for (d in frame.dots) {
            drawCircle(
                color = inkColor(d.white, d.a, dark, tint),
                radius = (d.r * dens).toFloat(),
                center = Offset((d.x * dens).toFloat(), (d.y * dens).toFloat())
            )
        }

        if (progress != null) {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2f + 0.5f
            val arcSize = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
            drawArc(
                color = ringColor.copy(alpha = 0.2f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Orbe + texto del paso actual, con tiempo máximo: si pasan [timeoutMs] sin progreso conocido,
 * el orbe se congela, el texto cambia a [timeoutText] y se llama a [onTimeout] (para que la
 * pantalla muestre su estado de error y el botón de reintentar). Un orbe indeterminado nunca
 * gira para siempre.
 */
@Composable
fun OrbStatus(
    state: OrbState,
    modifier: Modifier = Modifier,
    label: String? = null,
    progress: Float? = null,
    orbSize: Dp = 28.dp,
    active: Boolean = true,
    timeoutMs: Long = 30_000L,
    timeoutText: String = "Está tardando demasiado…",
    tint: Color = Color.Unspecified,
    onTimeout: (() -> Unit)? = null
) {
    var timedOut by remember(state, active) { mutableStateOf(false) }
    val currentOnTimeout by rememberUpdatedState(onTimeout)
    val hasProgress = progress != null

    LaunchedEffect(state, active, hasProgress, timeoutMs) {
        timedOut = false
        if (active && !hasProgress && timeoutMs > 0L) {
            delay(timeoutMs)
            timedOut = true
            currentOnTimeout?.invoke()
        }
    }

    val text = if (timedOut) timeoutText else (label ?: state.labelEs)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ThinkingOrb(
            state = state,
            size = orbSize,
            progress = progress,
            label = text,
            active = active && !timedOut,
            tint = tint
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Galería para Demuvys Lab: los nueve estados, en tamaño grande y pequeño, con controles. */
@Composable
fun ThinkingOrbsGallery(modifier: Modifier = Modifier) {
    var speed by remember { mutableFloatStateOf(1f) }
    var useAccent by remember { mutableStateOf(false) }
    var motion by remember { mutableStateOf(OrbMotion.NORMAL) }
    val accent = MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Thinking Orbs", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OrbMotion.values().forEach { m ->
                FilterChip(
                    selected = motion == m,
                    onClick = { motion = m },
                    label = {
                        Text(
                            when (m) {
                                OrbMotion.NORMAL -> "Normal"
                                OrbMotion.REDUCED -> "Reducido"
                                OrbMotion.OFF -> "Desactivado"
                            }
                        )
                    }
                )
            }
        }
        Text("Velocidad ×${"%.2f".format(speed)}", style = MaterialTheme.typography.bodyMedium)
        Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.25f..3f)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = useAccent, onCheckedChange = { useAccent = it })
            Text("Usar color de acento")
        }
        OrbState.values().forEach { st ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ThinkingOrb(
                    state = st,
                    size = 64.dp,
                    speed = speed,
                    tint = if (useAccent) accent else Color.Unspecified,
                    motion = motion
                )
                ThinkingOrb(
                    state = st,
                    size = 20.dp,
                    speed = speed,
                    tint = if (useAccent) accent else Color.Unspecified,
                    motion = motion
                )
                Column {
                    Text(st.labelEs, style = MaterialTheme.typography.titleMedium)
                    Text(st.name.lowercase(), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.size(24.dp))
    }
}
