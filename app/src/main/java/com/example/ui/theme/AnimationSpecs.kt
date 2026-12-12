package com.example.ui.theme

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import com.example.model.AnimationLevel
import com.example.model.EffectsLevel
import com.example.model.ThinkingOrbsMode
import com.example.ui.orbs.OrbMotion

val LocalAnimationLevel = staticCompositionLocalOf { AnimationLevel.NORMAL }
val LocalEffectsLevel = staticCompositionLocalOf { EffectsLevel.MAX }
val LocalHapticsEnabled = staticCompositionLocalOf { true }

/**
 * Resuelve el modo efectivo de Thinking Orbs a partir de "Nivel de efectos" y el ajuste del usuario:
 * - Si Nivel de efectos es Mínimo o Desactivado (o animaciones OFF) -> OrbMotion.OFF.
 * - Si Nivel de efectos es Equilibrado -> OrbMotion.REDUCED (a menos que el usuario eligiera otra cosa).
 * - En otro caso usa el modo elegido por el usuario.
 */
fun resolveEffectiveOrbMotion(
    effectsLevel: EffectsLevel,
    animationLevel: AnimationLevel,
    userMode: ThinkingOrbsMode,
    explicitlySet: Boolean
): OrbMotion = when {
    effectsLevel == EffectsLevel.MIN ||
        effectsLevel == EffectsLevel.OFF ||
        animationLevel == AnimationLevel.OFF -> OrbMotion.OFF
    effectsLevel == EffectsLevel.BALANCED && !explicitlySet -> OrbMotion.REDUCED
    else -> when (userMode) {
        ThinkingOrbsMode.NORMAL -> OrbMotion.NORMAL
        ThinkingOrbsMode.REDUCED -> OrbMotion.REDUCED
        ThinkingOrbsMode.OFF -> OrbMotion.OFF
    }
}

/**
 * Ajusta automáticamente el nivel de efectos en dispositivos con poca RAM para conservar 60 fps.
 */
fun resolveEffectiveEffectsLevel(context: Context, requested: EffectsLevel): EffectsLevel {
    if (requested == EffectsLevel.OFF || requested == EffectsLevel.MIN) return requested
    val am = runCatching { context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
    val isLowRam = am?.isLowRamDevice == true
    val heapLow = Runtime.getRuntime().maxMemory() <= 192L * 1024L * 1024L
    return when {
        isLowRam -> EffectsLevel.MIN
        heapLow && requested == EffectsLevel.MAX -> EffectsLevel.BALANCED
        else -> requested
    }
}

@Composable
fun shimmerBrush(enabled: Boolean = true): Brush {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f)
    if (!enabled) {
        return remember(base, highlight) {
            Brush.linearGradient(colors = listOf(base, highlight))
        }
    }
    val transition = rememberInfiniteTransition(label = "muzicbit_shimmer")
    val translate by transition.animateFloat(
        initialValue = 0f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(translate - 320f, 0f),
        end = Offset(translate, 320f)
    )
}

object ZephyrMotion {
    @Composable
    fun currentLevel(): AnimationLevel = LocalAnimationLevel.current

    fun <T> expressiveSpring(level: AnimationLevel): FiniteAnimationSpec<T> = when (level) {
        AnimationLevel.NORMAL -> spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMediumLow
        )
        AnimationLevel.REDUCED -> tween(durationMillis = 140)
        AnimationLevel.OFF -> snap()
    }

    fun <T> snappySpring(level: AnimationLevel): FiniteAnimationSpec<T> = when (level) {
        AnimationLevel.NORMAL -> spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMedium
        )
        AnimationLevel.REDUCED -> tween(durationMillis = 100)
        AnimationLevel.OFF -> snap()
    }

    fun <T> floatSpec(level: AnimationLevel, durationMs: Int = 220): AnimationSpec<T> = when (level) {
        AnimationLevel.NORMAL -> spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
        AnimationLevel.REDUCED -> tween(durationMillis = (durationMs / 2).coerceAtLeast(80))
        AnimationLevel.OFF -> snap()
    }
}
