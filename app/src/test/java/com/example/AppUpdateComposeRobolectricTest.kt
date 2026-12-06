// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.model.AppUpdateDownloadState
import com.example.model.AppUpdateManifest
import com.example.model.AppUpdateUiState
import com.example.model.DEFAULT_UPDATE_APK_URL
import com.example.model.DEFAULT_UPDATE_PAGE_URL
import com.example.model.OFFLINE_OPTIONAL_DISCLOSURE
import com.example.model.UPDATE_CONSENT_PROMPT_TEXT
import com.example.model.UserSettings
import com.example.ui.components.AppUpdateAvailableDialog
import com.example.ui.components.UpdateConsentDialog
import com.example.ui.screens.AboutSettingsSubscreenContent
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
class AppUpdateComposeRobolectricTest {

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

    private fun sampleManifest(minSupported: Long = 1L) = AppUpdateManifest(
        versionCode = 42L,
        versionName = "2.4.0",
        apkUrl = DEFAULT_UPDATE_APK_URL,
        pageUrl = DEFAULT_UPDATE_PAGE_URL,
        sha256 = "a".repeat(64),
        sizeBytes = 15L * 1024L * 1024L,
        minSupportedVersionCode = minSupported,
        releasedAt = "2026-12-06",
        releaseNotes = "Correcciones de estabilidad y rendimiento."
    )

    @Test
    fun `update consent dialog shows exact question and invokes allow or decline`() {
        var allowed = false
        var declined = false

        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                UpdateConsentDialog(
                    onAllow = { allowed = true },
                    onDecline = { declined = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(UPDATE_CONSENT_PROMPT_TEXT).assertIsDisplayed()
        composeTestRule.onNodeWithTag("update_consent_yes_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(allowed)

        composeTestRule.onNodeWithTag("update_consent_no_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(declined)
    }

    @Test
    fun `mandatory update dialog hides skip button and scrolls to in-app download`() {
        val manifest = sampleManifest(minSupported = 50L)

        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                AppUpdateAvailableDialog(
                    manifest = manifest,
                    installedVersionCode = 10L,
                    installedVersionName = "1.0.1",
                    isMandatory = true,
                    canAdvancedMode = true,
                    downloadState = AppUpdateDownloadState(),
                    onSnoozeTomorrow = {},
                    onSkipVersion = {},
                    onDismissTemporarily = {},
                    onStartInAppDownload = {},
                    onCancelInAppDownload = {},
                    onInstallApk = {},
                    onOpenInstallPermissionSettings = {},
                    onRefreshInstallPermission = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("update_mandatory_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("update_dialog_download_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("update_dialog_later_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("update_in_app_download_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("update_dialog_skip_button").assertDoesNotExist()
    }

    @Test
    fun `optional update dialog shows skip button`() {
        val manifest = sampleManifest(minSupported = 1L)
        var skipped = false

        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                AppUpdateAvailableDialog(
                    manifest = manifest,
                    installedVersionCode = 10L,
                    installedVersionName = "1.0.1",
                    isMandatory = false,
                    canAdvancedMode = false,
                    downloadState = AppUpdateDownloadState(),
                    onSnoozeTomorrow = {},
                    onSkipVersion = { skipped = true },
                    onDismissTemporarily = {},
                    onStartInAppDownload = {},
                    onCancelInAppDownload = {},
                    onInstallApk = {},
                    onOpenInstallPermissionSettings = {},
                    onRefreshInstallPermission = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("update_dialog_skip_button").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(skipped)
        composeTestRule.onNodeWithTag("update_in_app_download_button").assertDoesNotExist()
    }

    @Test
    fun `about subscreen displays offline disclosure installed and cached version and check button`() {
        var checkClicked = false
        val uiState = AppUpdateUiState(
            installedVersionCode = 10L,
            installedVersionName = "1.0.1",
            availableManifest = sampleManifest(),
            cachedManifest = sampleManifest(),
            hasDiscreteBadge = true
        )

        composeTestRule.setContent {
            ZephyrTheme(settings = UserSettings()) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    AboutSettingsSubscreenContent(
                        settings = UserSettings(),
                        appUpdateUiState = uiState,
                        updateConfigFeedback = null,
                        canAdvancedUpdates = true,
                        onOpenProprietaryLicense = {},
                        onOpenThirdPartyLicenses = {},
                        onCheckUpdatesNow = { checkClicked = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("about_offline_disclosure").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(OFFLINE_OPTIONAL_DISCLOSURE).assertIsDisplayed()
        composeTestRule.onNodeWithTag("about_installed_version").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("about_available_version").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("about_update_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("about_check_updates_now_button").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(checkClicked)
        composeTestRule.onNodeWithTag("about_update_custom_url_input").performScrollTo().assertIsDisplayed()
    }
}
