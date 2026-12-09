// Copyright 2024, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// includes HazeMaterials (ultraThin, thin, regular, thick, ultraThick + Spanish aliases) without Apple/Fluent extras.

@file:OptIn(InternalHazeApi::class)

package com.example.vendor.haze.blur.materials

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.example.vendor.haze.InternalHazeApi
import com.example.vendor.haze.blur.HazeBlurStyle
import com.example.vendor.haze.blur.HazeColorEffect
import com.example.vendor.haze.blur.valueBackedHazeBlurStyle

/**
 * Material-like [HazeBlurStyle] presets adapted for MuZicBit.
 */
public object HazeMaterials {

    @Composable
    @ReadOnlyComposable
    public fun ultraThin(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = hazeMaterial(
        containerColor = containerColor,
        lightAlpha = 0.35f,
        darkAlpha = 0.55f,
    )

    @Composable
    @ReadOnlyComposable
    public fun thin(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = hazeMaterial(
        containerColor = containerColor,
        lightAlpha = 0.6f,
        darkAlpha = 0.65f,
    )

    @Composable
    @ReadOnlyComposable
    public fun regular(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = hazeMaterial(
        containerColor = containerColor,
        lightAlpha = 0.73f,
        darkAlpha = 0.8f,
    )

    @Composable
    @ReadOnlyComposable
    public fun thick(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = hazeMaterial(
        containerColor = containerColor,
        lightAlpha = 0.83f,
        darkAlpha = 0.9f,
    )

    @Composable
    @ReadOnlyComposable
    public fun ultraThick(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = hazeMaterial(
        containerColor = containerColor,
        lightAlpha = 0.92f,
        darkAlpha = 0.97f,
    )

    // Spanish convenience aliases matching prompt specification
    @Composable
    @ReadOnlyComposable
    public fun ultraFina(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = ultraThin(containerColor)

    @Composable
    @ReadOnlyComposable
    public fun fina(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = thin(containerColor)

    @Composable
    @ReadOnlyComposable
    public fun gruesa(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = thick(containerColor)

    @Composable
    @ReadOnlyComposable
    public fun ultraGruesa(
        containerColor: Color = MaterialTheme.colorScheme.surface,
    ): HazeBlurStyle = ultraThick(containerColor)

    private fun hazeMaterial(
        containerColor: Color,
        lightAlpha: Float,
        darkAlpha: Float,
    ): HazeBlurStyle = valueBackedHazeBlurStyle("HazeMaterials", containerColor, lightAlpha, darkAlpha) {
        blurRadius(22.dp)
        backgroundColor(containerColor)
        colorEffects(
            listOf(
                HazeColorEffect.tint(
                    containerColor.copy(
                        alpha = if (containerColor.luminance() >= 0.5f) lightAlpha else darkAlpha,
                    ),
                ),
            ),
        )
    }
}
