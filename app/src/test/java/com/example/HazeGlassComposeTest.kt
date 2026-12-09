// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.example.model.EffectsLevel
import com.example.model.GlassStyle
import com.example.model.UserSettings
import com.example.ui.theme.ProvideZephyrGlassHazeDefaults
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.ui.theme.ZephyrTheme
import com.example.ui.theme.zephyrGlassSurface
import com.example.vendor.haze.HazeInput
import com.example.vendor.haze.HazePerformanceMode
import com.example.vendor.haze.HazeSourceSelection
import com.example.vendor.haze.blur.HazeBlurStyle
import com.example.vendor.haze.blur.hazeBlur
import com.example.vendor.haze.blur.material3.Material3
import com.example.vendor.haze.blur.materials.HazeMaterials
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class HazeGlassComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    @Config(sdk = [34])
    fun `haze source blur materials and zephyr glass render cleanly on API 34`() {
        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(glassStyle = GlassStyle.NORMAL, effectsLevel = EffectsLevel.MAX)) {
                val hazeState = rememberHazeState()
                ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                    val thinStyle = HazeMaterials.thin()
                    val m3Style = HazeBlurStyle.Material3(MaterialTheme.colorScheme.surface) {
                        blurRadius(16.dp)
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .hazeSource(hazeState, zIndex = 0f)
                                .background(Color(0xFF1A2238))
                        ) {
                            Text("Contenido fuente", color = Color.White)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .hazeBlur(
                                    input = HazeInput.Sources(hazeState, HazeSourceSelection.Behind),
                                    style = thinStyle.then(m3Style),
                                    performanceMode = HazePerformanceMode.Fixed(0.45f)
                                )
                                .testTag("haze_api34_overlay")
                        ) {
                            Text("Overlay Haze")
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .zephyrGlassSurface(
                                    hazeState = hazeState,
                                    surfaceType = ZephyrGlassSurfaceType.BAR
                                )
                                .testTag("zephyr_glass_api34_bar")
                        ) {
                            Text("Barra vidrio")
                        }
                        ZephyrModalBottomSheet(onDismissRequest = {}) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("Hoja de vidrio", modifier = Modifier.testTag("zephyr_sheet_text"))
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("haze_api34_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("zephyr_glass_api34_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("zephyr_sheet_text").assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    @Config(sdk = [29])
    fun `haze blur and zephyr glass fall back safely without crash on API 29`() {
        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(glassStyle = GlassStyle.STRONG, effectsLevel = EffectsLevel.MAX)) {
                val hazeState = rememberHazeState()
                ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                    val ultraThin = HazeMaterials.ultraFina()
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .hazeSource(hazeState)
                                .background(Color(0xFF101828))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .hazeBlur(
                                    input = HazeInput.Sources(hazeState, HazeSourceSelection.Behind),
                                    style = ultraThin
                                )
                                .testTag("haze_api29_overlay")
                        ) {
                            Text("Fallback API 29")
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .zephyrGlassSurface(
                                    hazeState = hazeState,
                                    surfaceType = ZephyrGlassSurfaceType.CARD
                                )
                                .testTag("zephyr_glass_api29_card")
                        ) {
                            Text("Tarjeta fallback")
                        }
                        ZephyrModalBottomSheet(onDismissRequest = {}) {
                            Text("Hoja fallback", modifier = Modifier.testTag("zephyr_sheet_api29"))
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("haze_api29_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("zephyr_glass_api29_card").assertIsDisplayed()
        composeRule.onNodeWithTag("zephyr_sheet_api29").assertIsDisplayed()
    }
}
