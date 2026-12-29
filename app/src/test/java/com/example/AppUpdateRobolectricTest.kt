// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.AppUpdateClient
import com.example.data.remote.AppUpdateFetchResult
import com.example.data.repository.AppUpdateRepository
import com.example.di.appModule
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.AppUpdateManifest
import com.example.model.AppUpdateSettingsCodec
import com.example.model.AppUpdateValidator
import com.example.model.AppUpdateVersionComparator
import com.example.model.DEFAULT_UPDATE_APK_URL
import com.example.model.DEFAULT_UPDATE_PAGE_URL
import com.example.model.DEFAULT_UPDATE_VERSION_URL
import com.example.model.LEGACY_UPDATE_VERSION_URL
import com.example.terminal.TerminalEngine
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
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateRobolectricTest {

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `version comparator detects newer and mandatory updates correctly`() {
        assertFalse(AppUpdateVersionComparator.isNewerVersion(10L, 10L))
        assertFalse(AppUpdateVersionComparator.isNewerVersion(10L, 9L))
        assertFalse(AppUpdateVersionComparator.isNewerVersion(10L, 0L))
        assertTrue(AppUpdateVersionComparator.isNewerVersion(10L, 11L))

        assertFalse(AppUpdateVersionComparator.isMandatoryUpdate(10L, 0L))
        assertFalse(AppUpdateVersionComparator.isMandatoryUpdate(10L, 10L))
        assertTrue(AppUpdateVersionComparator.isMandatoryUpdate(9L, 10L))
    }

    @Test
    fun `manifest parser rejects malformed json missing required fields or non https`() {
        assertNull(AppUpdateValidator.parseAndValidateManifest("", DEFAULT_UPDATE_VERSION_URL))
        assertNull(AppUpdateValidator.parseAndValidateManifest("{not-json", DEFAULT_UPDATE_VERSION_URL))

        val missingVersionName = """
            {
              "versionCode": 25,
              "pageUrl": "https://musicfile.site/Demuvys/",
              "apkUrl": "https://musicfile.site/Demuvys.apk"
            }
        """.trimIndent()
        assertNull(AppUpdateValidator.parseAndValidateManifest(missingVersionName, DEFAULT_UPDATE_VERSION_URL))

        val stringVersionCode = """
            {
              "versionCode": "25",
              "versionName": "2.0.0",
              "pageUrl": "https://musicfile.site/Demuvys/"
            }
        """.trimIndent()
        assertNull(AppUpdateValidator.parseAndValidateManifest(stringVersionCode, DEFAULT_UPDATE_VERSION_URL))

        val httpPage = """
            {
              "versionCode": 25,
              "versionName": "2.0.0",
              "pageUrl": "http://musicfile.site/Demuvys/",
              "apkUrl": "https://musicfile.site/Demuvys.apk"
            }
        """.trimIndent()
        assertNull(AppUpdateValidator.parseAndValidateManifest(httpPage, DEFAULT_UPDATE_VERSION_URL))
    }

    @Test
    fun `manifest validator strictly locks apkUrl and pageUrl host to version json host`() {
        val mismatchedApkHost = """
            {
              "versionCode": 25,
              "versionName": "2.0.0",
              "pageUrl": "https://musicfile.site/Demuvys/",
              "apkUrl": "https://evil-mirror.example/Demuvys.apk"
            }
        """.trimIndent()
        assertNull(AppUpdateValidator.parseAndValidateManifest(mismatchedApkHost, DEFAULT_UPDATE_VERSION_URL))

        val mismatchedPageHost = """
            {
              "versionCode": 25,
              "versionName": "2.0.0",
              "pageUrl": "https://sub.musicfile.site/Demuvys/",
              "apkUrl": "https://musicfile.site/Demuvys.apk"
            }
        """.trimIndent()
        assertNull(AppUpdateValidator.parseAndValidateManifest(mismatchedPageHost, DEFAULT_UPDATE_VERSION_URL))

        val userInfoSpoof = """
            {
              "versionCode": 25,
              "versionName": "2.0.0",
              "pageUrl": "https://musicfile.site@evil.com/Demuvys/",
              "apkUrl": "https://musicfile.site/Demuvys.apk"
            }
        """.trimIndent()
        assertNull(AppUpdateValidator.parseAndValidateManifest(userInfoSpoof, DEFAULT_UPDATE_VERSION_URL))

        val validJson = """
            {
              "versionCode": 25,
              "versionName": "2.0.0",
              "apkUrl": "$DEFAULT_UPDATE_APK_URL",
              "pageUrl": "$DEFAULT_UPDATE_PAGE_URL",
              "sha256": "${"a".repeat(64)}",
              "sizeBytes": 1234567,
              "minSupportedVersionCode": 12,
              "releasedAt": "2026-12-06",
              "releaseNotes": "Mejoras Hi-Res"
            }
        """.trimIndent()
        val parsed = AppUpdateValidator.parseAndValidateManifest(validJson, DEFAULT_UPDATE_VERSION_URL)
        assertNotNull(parsed)
        assertEquals(25L, parsed!!.versionCode)
        assertEquals("2.0.0", parsed.versionName)
        assertEquals(DEFAULT_UPDATE_APK_URL, parsed.apkUrl)
        assertEquals(DEFAULT_UPDATE_PAGE_URL, parsed.pageUrl)
        assertEquals(1234567L, parsed.sizeBytes)
        assertEquals(12L, parsed.minSupportedVersionCode)
    }

    @Test
    fun `cache buster appends timestamp query safely`() {
        val base = AppUpdateValidator.appendCacheBusterTimestamp(DEFAULT_UPDATE_VERSION_URL, 1700000000L)
        assertEquals("https://musicfile.site/Demuvys/version.json?t=1700000000", base)

        val withQuery = AppUpdateValidator.appendCacheBusterTimestamp(
            "https://musicfile.site/Demuvys/version.json?channel=stable",
            1700000000L
        )
        assertEquals("https://musicfile.site/Demuvys/version.json?channel=stable&t=1700000000", withQuery)
    }

    @Test
    fun `client appends timestamp checks manifest and verifies sha256 and sizeBytes`() = runBlocking {
        var capturedUrl = ""
        val payloadBytes = "fake-apk-binary-payload-for-sha256".toByteArray()
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(payloadBytes)
            .joinToString("") { "%02x".format(it) }

        val client = AppUpdateClient(
            clockMs = { 987654321L },
            jsonFetcher = { url ->
                capturedUrl = url
                """
                {
                  "versionCode": 99,
                  "versionName": "3.0.0",
                  "apkUrl": "$DEFAULT_UPDATE_APK_URL",
                  "pageUrl": "$DEFAULT_UPDATE_PAGE_URL",
                  "sha256": "$expectedSha",
                  "sizeBytes": ${payloadBytes.size},
                  "minSupportedVersionCode": 10,
                  "releasedAt": "2026-12-06",
                  "releaseNotes": "Notas"
                }
                """.trimIndent()
            }
        )

        val result = client.fetchVersionManifest(DEFAULT_UPDATE_VERSION_URL)
        assertTrue(result is AppUpdateFetchResult.Success)
        assertEquals("https://musicfile.site/Demuvys/version.json?t=987654321", capturedUrl)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempApk = File(context.cacheDir, "verify_test.apk")
        try {
            tempApk.writeBytes(payloadBytes)
            assertTrue(
                AppUpdateClient.verifyFileIntegrity(
                    file = tempApk,
                    expectedSizeBytes = payloadBytes.size.toLong(),
                    expectedSha256 = expectedSha
                ).isSuccess
            )
            assertTrue(
                AppUpdateClient.verifyFileIntegrity(
                    file = tempApk,
                    expectedSizeBytes = payloadBytes.size.toLong() + 1L,
                    expectedSha256 = expectedSha
                ).isFailure
            )
            assertTrue(
                AppUpdateClient.verifyFileIntegrity(
                    file = tempApk,
                    expectedSizeBytes = payloadBytes.size.toLong(),
                    expectedSha256 = "f".repeat(64)
                ).isFailure
            )

            // Downloading with mismatched host fails without saving a file
            val mismatchedManifest = AppUpdateManifest(
                versionCode = 99L,
                versionName = "3.0.0",
                apkUrl = "https://other.site/Demuvys.apk",
                pageUrl = DEFAULT_UPDATE_PAGE_URL,
                sha256 = expectedSha,
                sizeBytes = payloadBytes.size.toLong(),
                minSupportedVersionCode = 0L,
                releasedAt = "",
                releaseNotes = ""
            )
            val dlRes = client.downloadAndVerifyApk(
                manifest = mismatchedManifest,
                referenceVersionJsonUrl = DEFAULT_UPDATE_VERSION_URL,
                destinationFile = tempApk,
                onProgress = { _, _ -> }
            )
            assertTrue(dlRes.isFailure)
        } finally {
            AppUpdateClient.deleteQuietly(tempApk)
        }
    }

    @Test
    fun `repository manages consent silent errors snooze skip mandatory and offline cache`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val capManager: CapabilityManager = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.ADVANCED)

            var nowMs = 1_000_000L
            var shouldThrow = false
            val validJson = """
                {
                  "versionCode": 50,
                  "versionName": "2.5.0",
                  "apkUrl": "$DEFAULT_UPDATE_APK_URL",
                  "pageUrl": "$DEFAULT_UPDATE_PAGE_URL",
                  "sha256": "${"b".repeat(64)}",
                  "sizeBytes": 2048,
                  "minSupportedVersionCode": 5,
                  "releasedAt": "2026-12-06",
                  "releaseNotes": "Nuevo motor"
                }
            """.trimIndent()

            val fakeClient = AppUpdateClient(
                clockMs = { nowMs },
                jsonFetcher = {
                    if (shouldThrow) throw IllegalStateException("Sin red")
                    validJson
                }
            )

            val repo = AppUpdateRepository(
                context = context,
                settingsRepository = settingsRepo,
                capabilityManager = capManager,
                client = fakeClient,
                clockMs = { nowMs },
                installedVersionProvider = { 10L to "1.0.0" },
                connectivityInspector = { true }
            )

            // Consentimiento "Sí" activa las comprobaciones y consulta al momento
            val outcome = repo.answerUpdateConsent(true)
            assertTrue(outcome.isUpdateAvailable)
            assertEquals(50L, outcome.manifest?.versionCode)

            val afterAllow = settingsRepo.settingsFlow.first().appUpdate
            assertTrue(afterAllow.consentAnswered)
            assertTrue(afterAllow.enabled)
            assertTrue(afterAllow.lastResponseJson.contains("\"versionCode\":50"))

            // Auto-check error es silencioso; manual error se reporta
            shouldThrow = true
            nowMs += 48L * 3_600_000L
            val autoErr = repo.checkForUpdates(isManual = false)
            assertNull(autoErr.errorMessage)
            assertNull(repo.uiState.value.errorMessage)

            val manualErr = repo.checkForUpdates(isManual = true)
            assertNotNull(manualErr.errorMessage)
            assertNotNull(repo.uiState.value.errorMessage)

            // Snooze ("Más tarde") oculta el diálogo pero mantiene la insignia discreta
            repo.snoozeUntilTomorrow()
            assertFalse(repo.uiState.value.shouldShowPromptDialog)
            assertTrue(repo.uiState.value.hasDiscreteBadge)

            // Skip ("Omitir esta versión") oculta diálogo e insignia cuando es opcional
            repo.skipVersion(50L)
            assertFalse(repo.uiState.value.shouldShowPromptDialog)
            assertFalse(repo.uiState.value.hasDiscreteBadge)

            // Backup export/import preserva preferencias sin fallar
            val exported = backupManager.exportBackupJson()
            assertTrue(exported.contains("\"appUpdate\""))
            val decoded = AppUpdateSettingsCodec.decode(
                org.json.JSONObject(exported).getJSONObject("settings").getJSONObject("appUpdate")
            )
            assertTrue(decoded.enabled)
            assertEquals(50L, decoded.skippedVersionCode)
        } finally {
            capManager.resetForTesting()
            settingsRepo.updateAppUpdateSettings {
                com.example.model.AppUpdateSettings()
            }
        }
    }

    @Test
    fun `terminal update check command toggles status and enforces advanced mode for url`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val capManager: CapabilityManager = koin.get()
        val settingsRepo: SettingsRepository = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.SIMPLE)

            val onRes = engine.executeCommand("update check on")
            assertFalse(onRes.isError)
            assertTrue(settingsRepo.getCurrentSettings().appUpdate.enabled)

            val blockedUrl = engine.executeCommand("update check url https://mirror.example.com/version.json")
            assertTrue(blockedUrl.isError)
            assertTrue(blockedUrl.message.contains("Avanzado", ignoreCase = true))

            capManager.switchExperience(ExperienceMode.ADVANCED)
            val httpRejected = engine.executeCommand("update check url http://mirror.example.com/version.json")
            assertTrue(httpRejected.isError)

            val okUrl = engine.executeCommand("update check url https://mirror.example.com/version.json")
            assertFalse(okUrl.isError)
            assertEquals(
                "https://mirror.example.com/version.json",
                settingsRepo.getCurrentSettings().appUpdate.effectiveVersionUrl
            )

            val statusRes = engine.executeCommand("update check status")
            assertFalse(statusRes.isError)
            assertTrue(statusRes.message.contains("mirror.example.com"))
            assertTrue(statusRes.message.contains("100% offline salvo funciones opcionales"))

            val offRes = engine.executeCommand("update check off")
            assertFalse(offRes.isError)
            assertFalse(settingsRepo.getCurrentSettings().appUpdate.enabled)

            val helpRes = engine.executeCommand("help update")
            assertFalse(helpRes.isError)
            assertTrue(helpRes.message.contains("update check"))
        } finally {
            capManager.resetForTesting()
            settingsRepo.updateAppUpdateSettings {
                com.example.model.AppUpdateSettings()
            }
        }
    }

    @Test
    fun `default demuvys update url falls back to legacy muzicbit url on error and cleans both apk names`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val capManager: CapabilityManager = koin.get()
        val requestedUrls = mutableListOf<String>()

        try {
            settingsRepo.updateAppUpdateSettings { com.example.model.AppUpdateSettings() }
            val upgraded = AppUpdateSettingsCodec.decode("""{"customVersionUrl":"$LEGACY_UPDATE_VERSION_URL"}""")
            assertEquals(DEFAULT_UPDATE_VERSION_URL, upgraded.effectiveVersionUrl)

            val fallbackClient = AppUpdateClient(
                clockMs = { 1234L },
                jsonFetcher = { url ->
                    requestedUrls += url
                    if (url.startsWith(DEFAULT_UPDATE_VERSION_URL)) {
                        throw IllegalStateException("HTTP 404")
                    }
                    """
                    {
                      "versionCode": 42,
                      "versionName": "2.1.0",
                      "pageUrl": "https://musicfile.site/MuZicBit/",
                      "apkUrl": "https://musicfile.site/MuZicBit.apk",
                      "sha256": "${"c".repeat(64)}",
                      "sizeBytes": 1024
                    }
                    """.trimIndent()
                }
            )
            val repo = AppUpdateRepository(
                context = context,
                settingsRepository = settingsRepo,
                capabilityManager = capManager,
                client = fallbackClient,
                clockMs = { 1234L },
                installedVersionProvider = { 42L to "2.1.0" },
                connectivityInspector = { true }
            )

            val outcome = repo.checkForUpdates(isManual = true)
            assertEquals(42L, outcome.manifest?.versionCode)
            assertEquals(2, requestedUrls.size)
            assertTrue(requestedUrls[0].startsWith(DEFAULT_UPDATE_VERSION_URL))
            assertTrue(requestedUrls[1].startsWith(LEGACY_UPDATE_VERSION_URL))

            val updatesDir = File(context.filesDir, AppUpdateRepository.APK_UPDATES_DIR).apply { mkdirs() }
            val legacyApk = File(updatesDir, "MuZicBit-v42.apk").apply { writeText("old") }
            val newApk = File(updatesDir, "Demuvys-v41.apk").apply { writeText("cur") }
            val futureApk = File(updatesDir, "Demuvys-v99.apk").apply { writeText("future") }
            repo.cleanupDownloadedApksIfInstalledOrStale()
            assertFalse(legacyApk.exists())
            assertFalse(newApk.exists())
            assertTrue(futureApk.exists())
            futureApk.delete()
        } finally {
            settingsRepo.updateAppUpdateSettings { com.example.model.AppUpdateSettings() }
        }
    }
}
