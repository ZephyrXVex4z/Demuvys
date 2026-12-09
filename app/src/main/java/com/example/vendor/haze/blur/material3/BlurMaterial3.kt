// Copyright 2026, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port).

@file:OptIn(InternalHazeApi::class)

package com.example.vendor.haze.blur.material3

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.example.vendor.haze.InternalHazeApi
import com.example.vendor.haze.blur.HazeBlurStyle
import com.example.vendor.haze.blur.HazeBlurStyleScope
import com.example.vendor.haze.blur.valueBackedHazeBlurStyle

@Composable
public fun HazeBlurStyle.Companion.Material3(
    containerColor: Color = MaterialTheme.colorScheme.surface,
): HazeBlurStyle = remember(containerColor) {
    HazeBlurStyle { backgroundColor(containerColor) }
}

@Composable
@ReadOnlyComposable
public fun HazeBlurStyle.Companion.Material3(
    containerColor: Color = MaterialTheme.colorScheme.surface,
    block: HazeBlurStyleScope.() -> Unit,
): HazeBlurStyle = valueBackedHazeBlurStyle("Material3", containerColor, block) {
    backgroundColor(containerColor)
    block()
}
