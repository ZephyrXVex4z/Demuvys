package com.example.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.model.AnimationLevel

val LocalAnimationLevel = staticCompositionLocalOf { AnimationLevel.NORMAL }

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
