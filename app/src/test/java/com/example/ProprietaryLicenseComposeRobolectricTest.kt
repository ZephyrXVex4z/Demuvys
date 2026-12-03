// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.model.UserSettings
import com.example.ui.screens.FirstLaunchLicenseDialog
import com.example.ui.screens.MuZicBitLicenseSubscreen
import com.example.ui.screens.ThirdPartyLicensesSubscreen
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
class ProprietaryLicenseComposeRobolectricTest {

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
    fun `proprietary license subscreen renders offline text and credits`() {
        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                MuZicBitLicenseSubscreen(onBack = {})
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_header_version").assertIsDisplayed()
        composeTestRule.onNodeWithText("Maked by: Zephyr").assertIsDisplayed()
        composeTestRule.onNodeWithTag("proprietary_license_body").assertIsDisplayed()
    }

    @Test
    fun `third party licenses subscreen filters and expands notices`() {
        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                ThirdPartyLicensesSubscreen(onBack = {})
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("third_party_search_input").performTextInput("Koin")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("third_party_card_koin").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Titular: Kotzilla / InsertKoinIO").assertIsDisplayed()
    }

    @Test
    fun `first launch license dialog renders and invokes accept callback`() {
        var accepted = false
        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                FirstLaunchLicenseDialog(onAccept = { accepted = true })
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("first_launch_license_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("first_launch_license_accept_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(accepted)
    }
}
