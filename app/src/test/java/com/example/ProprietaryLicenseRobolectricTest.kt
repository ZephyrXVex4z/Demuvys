// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.LicenseCatalog
import com.example.terminal.TerminalEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProprietaryLicenseRobolectricTest {

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `proprietary license resource and credits strings have zero open-source or GPL references`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val creditsMaker = context.getString(R.string.credits_maker)
        val creditsCopyright = context.getString(R.string.credits_copyright)
        val licenseText = LicenseCatalog.loadProprietaryLicenseText(context)

        assertEquals("Maked by: Zephyr", creditsMaker)
        assertEquals("© 2026 Zephyr. Todos los derechos reservados.", creditsCopyright)
        assertTrue(licenseText.contains("Maked by: Zephyr"))
        assertTrue(licenseText.contains("© 2026 Zephyr. Todos los derechos reservados."))
        assertTrue(licenseText.contains("software propietario", ignoreCase = true))

        val combined = "$creditsMaker\n$creditsCopyright\n$licenseText".lowercase()
        assertFalse(combined.contains("open source"))
        assertFalse(combined.contains("código abierto"))
        assertFalse(combined.contains("gpl"))
        assertFalse(combined.contains("gnu "))
    }

    @Test
    fun `third-party notice catalog lists all active dependencies and bundled fonts without GPL`() {
        val notices = LicenseCatalog.allThirdPartyNotices
        val ids = notices.map { it.id }.toSet()
        listOf(
            "media3", "compose", "room", "koin", "coil",
            "datastore", "paging", "nanohttpd", "cast_framework"
        ).forEach { expectedId ->
            assertTrue("Missing dependency notice: $expectedId", expectedId in ids)
        }
        assertTrue(LicenseCatalog.fontNotices.size >= 10)
        notices.forEach { notice ->
            assertTrue(notice.name.isNotBlank())
            assertTrue(notice.version.isNotBlank())
            assertTrue(notice.licenseName.isNotBlank())
            assertTrue(notice.licenseText.isNotBlank())
            assertFalse(notice.licenseName.contains("GPL", ignoreCase = true))
            assertFalse(notice.name.contains("Jellyfin", ignoreCase = true))
        }
        val licenseFile = File("LICENSE")
        if (licenseFile.exists()) {
            val rootLicense = licenseFile.readText()
            assertTrue(rootLicense.contains("© 2026 Zephyr. Todos los derechos reservados."))
            assertFalse(rootLicense.contains("GNU GPL", ignoreCase = true))
        }
    }

    @Test
    fun `first-launch license toggle defaults to false persists in DataStore and roundtrips in backup`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()

        try {
            val initial = settingsRepo.settingsFlow.first()
            assertFalse(initial.showLicenseOnFirstLaunch)
            assertFalse(initial.hasAcceptedLicense)

            settingsRepo.setShowLicenseOnFirstLaunch(true)
            settingsRepo.acceptAppLicense()
            val updated = settingsRepo.settingsFlow.first()
            assertTrue(updated.showLicenseOnFirstLaunch)
            assertTrue(updated.hasAcceptedLicense)

            val json = backupManager.exportBackupJson()
            assertTrue(json.contains("\"showLicenseOnFirstLaunch\": true"))
            assertTrue(json.contains("\"hasAcceptedLicense\": true"))

            settingsRepo.setShowLicenseOnFirstLaunch(false)
            settingsRepo.resetLicenseAcceptance()
            val importRes = backupManager.importBackupJson(json)
            assertTrue(importRes.success)

            val restored = settingsRepo.settingsFlow.first()
            assertTrue(restored.showLicenseOnFirstLaunch)
            assertTrue(restored.hasAcceptedLicense)
        } finally {
            settingsRepo.setShowLicenseOnFirstLaunch(false)
            settingsRepo.resetLicenseAcceptance()
        }
    }

    @Test
    fun `terminal about license and help commands work cleanly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val capManager: CapabilityManager = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)

            val aboutRes = engine.executeCommand("about")
            assertFalse(aboutRes.isError)
            assertTrue(aboutRes.message.contains("Maked by: Zephyr"))
            assertTrue(aboutRes.message.contains("© 2026 Zephyr. Todos los derechos reservados."))
            assertTrue(aboutRes.message.contains(BuildConfig.VERSION_NAME))
            assertFalse(aboutRes.message.contains("GPL", ignoreCase = true))
            assertFalse(aboutRes.message.contains("Open Source", ignoreCase = true))

            val licRes = engine.executeCommand("license")
            assertFalse(licRes.isError)
            assertTrue(licRes.message.contains("LICENCIA DE SOFTWARE PROPIETARIO DE MUZICBIT"))
            assertTrue(licRes.message.contains("© 2026 Zephyr. Todos los derechos reservados."))

            val thirdRes = engine.executeCommand("license third-party")
            assertFalse(thirdRes.isError)
            assertTrue(thirdRes.message.contains("AndroidX Media3"))
            assertTrue(thirdRes.message.contains("NanoHTTPD"))
            assertFalse(thirdRes.message.contains("GPL", ignoreCase = true))

            val helpRes = engine.executeCommand("help about")
            assertFalse(helpRes.isError)
            assertTrue(helpRes.message.contains("about"))
        } finally {
            capManager.resetForTesting()
        }
    }
}
