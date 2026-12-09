// Copyright © 2026 Zephyr. Todos los derechos reservados.
@file:OptIn(InternalHazeApi::class)

package com.example

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.EffectsLevel
import com.example.model.GlassStyle
import com.example.model.LicenseCatalog
import com.example.terminal.TerminalEngine
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.resolveZephyrGlassPolicy
import com.example.vendor.haze.HazePerformanceMode
import com.example.vendor.haze.InternalHazeApi
import com.example.vendor.haze.blur.createCombinedNoiseTintRenderEffectOrNull
import com.example.vendor.haze.blur.createNoiseEffectOrNull
import com.example.vendor.haze.blur.getNoiseTextureOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HazeGlassAndLicenseTest {

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `missing haze_noise drawable returns null safely without throwing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val noiseBmp = context.getNoiseTextureOrNull()
        assertNull(noiseBmp)

        val noiseEffect = createNoiseEffectOrNull(
            context = context,
            noiseFactor = 0.12f,
            mask = null
        )
        assertNull(noiseEffect)

        val dummyEffect = android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
        val combined = createCombinedNoiseTintRenderEffectOrNull(
            context = context,
            input = dummyEffect,
            noiseFactor = 0.08f,
            tintColor = Color(AndroidColor.argb(128, 32, 48, 80))
        )
        assertNull(combined)
    }

    @Test
    fun `resolveZephyrGlassPolicy respects EffectsLevel and GlassStyle bounds`() {
        val offByStyle = resolveZephyrGlassPolicy(
            glassStyle = GlassStyle.OFF,
            effectsLevel = EffectsLevel.MAX,
            surfaceType = ZephyrGlassSurfaceType.BAR,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertFalse(offByStyle.isGlassVisualEnabled)
        assertFalse(offByStyle.blurEnabled)
        assertEquals(0.dp, offByStyle.blurRadius)

        val offByEffects = resolveZephyrGlassPolicy(
            glassStyle = GlassStyle.STRONG,
            effectsLevel = EffectsLevel.OFF,
            surfaceType = ZephyrGlassSurfaceType.BAR,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertFalse(offByEffects.isGlassVisualEnabled)
        assertFalse(offByEffects.blurEnabled)

        val minEffects = resolveZephyrGlassPolicy(
            glassStyle = GlassStyle.NORMAL,
            effectsLevel = EffectsLevel.MIN,
            surfaceType = ZephyrGlassSurfaceType.SHEET,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertTrue(minEffects.isGlassVisualEnabled)
        assertFalse(minEffects.blurEnabled)

        val maxStrong = resolveZephyrGlassPolicy(
            glassStyle = GlassStyle.STRONG,
            effectsLevel = EffectsLevel.MAX,
            surfaceType = ZephyrGlassSurfaceType.CARD,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertTrue(maxStrong.isGlassVisualEnabled)
        assertTrue(maxStrong.blurEnabled)
        assertTrue(maxStrong.blurRadius <= 22.dp)
        assertTrue(maxStrong.performanceMode is HazePerformanceMode.Fixed)

        val preAndroidS = resolveZephyrGlassPolicy(
            glassStyle = GlassStyle.NORMAL,
            effectsLevel = EffectsLevel.MAX,
            surfaceType = ZephyrGlassSurfaceType.CARD,
            sdkInt = Build.VERSION_CODES.Q
        )
        assertTrue(preAndroidS.isGlassVisualEnabled)
        assertFalse(preAndroidS.blurEnabled)
    }

    @Test
    fun `glassStyle persists in DataStore, roundtrips in backup, and updates via ui glass command`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val terminalEngine: TerminalEngine = koin.get()
        val capabilityManager: CapabilityManager = koin.get()

        try {
            capabilityManager.resetForTesting()
            capabilityManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)

            settingsRepo.setGlassStyle(GlassStyle.SUBTLE)
            assertEquals(GlassStyle.SUBTLE, settingsRepo.settingsFlow.first().glassStyle)

            val cmdRes = terminalEngine.executeCommand("ui glass strong")
            assertFalse(cmdRes.isError)
            assertEquals(GlassStyle.STRONG, settingsRepo.settingsFlow.first().glassStyle)

            val badCmd = terminalEngine.executeCommand("ui glass invalid_value")
            assertTrue(badCmd.isError)

            val backupJson = backupManager.exportBackupJson()
            assertTrue(backupJson.contains("\"glassStyle\": \"strong\""))

            settingsRepo.setGlassStyle(GlassStyle.OFF)
            assertEquals(GlassStyle.OFF, settingsRepo.settingsFlow.first().glassStyle)

            val importRes = backupManager.importBackupJson(backupJson)
            assertTrue(importRes.success)
            assertEquals(GlassStyle.STRONG, settingsRepo.settingsFlow.first().glassStyle)
        } finally {
            settingsRepo.setGlassStyle(GlassStyle.NORMAL)
            capabilityManager.resetForTesting()
        }
    }

    @Test
    fun `third party license catalog includes Haze 2_2_0 Apache 2_0 attribution`() {
        val hazeNotice = LicenseCatalog.allThirdPartyNotices.find { it.id == "haze_blur" }
        assertNotNull(hazeNotice)
        assertEquals("2.2.0", hazeNotice!!.version)
        assertTrue(hazeNotice.licenseName.contains("Apache License 2.0"))
        assertTrue(hazeNotice.copyrightOwner.contains("Christopher Banes"))
        assertTrue(hazeNotice.licenseText.contains("Apache License"))
    }
}
