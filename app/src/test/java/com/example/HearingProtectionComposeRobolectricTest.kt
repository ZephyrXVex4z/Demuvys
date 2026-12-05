// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.model.AudioOutputDeviceType
import com.example.model.CapLimitPrompt
import com.example.model.DailyExposureRecord
import com.example.model.ExposureStatsState
import com.example.model.HEARING_PROTECTION_DISCLAIMER
import com.example.model.HearingProtectionSettings
import com.example.model.HearingProtectionUiState
import com.example.model.SafeVolumePreset
import com.example.model.UserSettings
import com.example.model.VolumeBand
import com.example.ui.components.HearingExposureChartCard
import com.example.ui.components.HearingProtectionDisclaimerBanner
import com.example.ui.components.PlayerVolumeLimitBar
import com.example.ui.theme.ZephyrTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HearingProtectionComposeRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `compose player bar shows limit notice and subscreen disclaimer matches required copy`() {
        val state = HearingProtectionUiState(
            settings = HearingProtectionSettings(enabled = true, activePreset = SafeVolumePreset.SAFE),
            exposureStats = ExposureStatsState(
                days = listOf(
                    DailyExposureRecord(
                        dateKey = "2026-12-04",
                        totalMillis = 45 * 60_000L,
                        highVolumeMillis = 15 * 60_000L,
                        byDeviceMillis = mapOf(AudioOutputDeviceType.BLUETOOTH to 45 * 60_000L),
                        byBandMillis = mapOf(
                            VolumeBand.MODERATE to 30 * 60_000L,
                            VolumeBand.HIGH to 15 * 60_000L
                        )
                    )
                )
            ),
            activeDeviceType = AudioOutputDeviceType.BLUETOOTH,
            currentVolumePercent = 75,
            activeCapPercent = 75,
            isPlayingLocally = true,
            pendingCapPrompt = CapLimitPrompt(
                deviceType = AudioOutputDeviceType.BLUETOOTH,
                capPercent = 75,
                attemptedPercent = 90,
                timestampMs = 1000L
            )
        )
        var overrideClicked = false

        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                Column {
                    PlayerVolumeLimitBar(
                        hpState = state,
                        hapticsEnabled = false,
                        onSetVolumePercent = {},
                        onRequestOverride = { overrideClicked = true },
                        onCancelOverride = {}
                    )
                    HearingProtectionDisclaimerBanner()
                    HearingExposureChartCard(
                        stats = state.exposureStats,
                        todayDateKey = "2026-12-04"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("player_volume_limit_bar").assertIsDisplayed()
        composeTestRule.onNodeWithText("Límite de protección activo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_allow_10min_button").assertIsDisplayed().performClick()
        assertTrue(overrideClicked)

        composeTestRule.onNodeWithText(HEARING_PROTECTION_DISCLAIMER).assertIsDisplayed()
        composeTestRule.onNodeWithTag("exposure_tab_week").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("exposure_weekly_canvas").assertIsDisplayed()
    }
}
