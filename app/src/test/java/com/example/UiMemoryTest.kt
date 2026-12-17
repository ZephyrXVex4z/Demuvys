// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.audio.PlaybackController
import com.example.data.memory.UiMemoryStore
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.experience.CapabilityIds
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceMode
import com.example.experience.ExperienceState
import com.example.model.AppStartDestination
import com.example.model.CrossDetailRef
import com.example.model.DetailUiMemory
import com.example.model.LibraryUiMemory
import com.example.model.ScrollAnchor
import com.example.model.ThinkingOrbsMode
import com.example.model.UiMemoryCodec
import com.example.model.UiMemoryMode
import com.example.model.UiMemorySnapshot
import com.example.terminal.TerminalEngine
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.ui.screens.AppearanceSettingsSubscreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ProvideZephyrGlassHazeDefaults
import com.example.ui.theme.ZephyrTheme
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.rememberHazeState
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.robolectric.Shadows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class UiMemoryTest {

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

    private fun startAppKoin(memoryStore: UiMemoryStore = UiMemoryStore.inMemory()): org.koin.core.Koin {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return GlobalContext.getOrNull() ?: startKoin {
            allowOverride(true)
            androidContext(context)
            modules(
                appModule,
                module {
                    single { memoryStore }
                    single {
                        PlaybackController(
                            context = androidContext(),
                            equalizerProcessor = get(),
                            settingsRepository = get(),
                            libraryRepository = get(),
                            dspCoordinator = get(),
                            audioDeviceMonitor = get(),
                            logManager = get(),
                            lastFmRepository = get(),
                            castManager = get(),
                            hearingProtectionManager = get(),
                            autoConnectToService = false
                        )
                    }
                }
            )
        }.koin
    }

    private fun fullCapsSnapshot(): CapabilitySnapshot {
        val enabled = setOf(
            CapabilityIds.CUSTOMIZATION_FULL,
            CapabilityIds.CUSTOM_ICONS_ADVANCED,
            CapabilityIds.TYPOGRAPHY_ADVANCED,
            CapabilityIds.AUDIO_TECHNICAL_INFO,
            CapabilityIds.AUDIO_DSP_PRO,
            CapabilityIds.TERMINAL_SHELL,
            CapabilityIds.AI_ASSISTANT,
            CapabilityIds.LASTFM_SERVICES,
            CapabilityIds.BACKUP_RESTORE
        )
        return CapabilitySnapshot(
            experienceState = ExperienceState(
                hasSelectedExperience = true,
                mode = ExperienceMode.EXPERIMENTAL
            ),
            enabledCapabilityIds = enabled
        )
    }

    @Test
    fun uiMemoryStore_modesAndTtlExpiration_behaveAccurately() = runBlocking {
        var nowMs = 1_000_000L
        val store = UiMemoryStore.inMemory(clockMs = { nowMs })

        // OFF clears everything and prevents storing
        store.configure(UiMemoryMode.OFF, ttlHours = 24, startDestination = AppStartDestination.RESUME)
        store.saveScrollAnchor("library/songs", itemKey = "song_5", index = 5, offsetPx = 42)
        store.setCurrentRoute("settings")
        assertNull(store.getScrollAnchor("library/songs"))
        assertEquals("library", store.getCurrentRoute())
        assertFalse(store.shouldRestoreOnColdStart())

        // SESSION retains in RAM but skips cold start restore
        store.configure(UiMemoryMode.SESSION, ttlHours = 1, startDestination = AppStartDestination.RESUME)
        store.saveScrollAnchor("library/songs", itemKey = "song_12", index = 12, offsetPx = 88)
        store.setCurrentRoute("equalizer")
        assertEquals("song_12", store.getScrollAnchor("library/songs")?.itemKey)
        assertEquals("equalizer", store.getCurrentRoute())
        assertFalse(store.shouldRestoreOnColdStart())

        // TTL expiration after > 1 hour
        nowMs += 3_600_001L
        assertNull(store.getScrollAnchor("library/songs"))
        assertEquals("library", store.getCurrentRoute())

        // ALWAYS with RESUME enables cold start restore; LIBRARY_START disables cold start route restore
        store.configure(UiMemoryMode.ALWAYS, ttlHours = 6, startDestination = AppStartDestination.RESUME)
        store.setCurrentRoute("assistant")
        store.saveScrollAnchor("assistant", itemKey = "msg_9", index = 9, offsetPx = 15)
        assertTrue(store.shouldRestoreOnColdStart())

        store.configure(UiMemoryMode.ALWAYS, ttlHours = 6, startDestination = AppStartDestination.LIBRARY_START)
        assertFalse(store.shouldRestoreOnColdStart())
        val policyReset = store.applyLibraryStartPolicy(
            UiMemorySnapshot(
                currentRoute = "assistant",
                library = LibraryUiMemory(
                    activeTabKey = "albums",
                    selectedAlbumName = "Alive 2007",
                    showSearchBar = true,
                    searchQuery = "daft",
                    details = mapOf("library/album-detail/Alive 2007" to DetailUiMemory(sortKey = "title"))
                ),
                scrolls = mapOf(
                    "library/songs" to ScrollAnchor(itemKey = "s1", index = 10, offsetPx = 50),
                    "library/album-detail/Alive 2007" to ScrollAnchor(itemKey = "s2", index = 3, offsetPx = 12)
                )
            )
        )
        assertEquals("library", policyReset.currentRoute)
        assertEquals("songs", policyReset.library.activeTabKey)
        assertNull(policyReset.library.selectedAlbumName)
        assertFalse(policyReset.library.showSearchBar)
        assertNull(policyReset.scrolls["library/songs"])
        assertNotNull(policyReset.scrolls["library/album-detail/Alive 2007"])

        // TTL = 0 (Nunca) never expires even after 100 days
        store.configure(UiMemoryMode.ALWAYS, ttlHours = 0, startDestination = AppStartDestination.RESUME)
        nowMs += 100L * 24L * 3_600_000L
        assertEquals("msg_9", store.getScrollAnchor("assistant")?.itemKey)
        assertTrue(store.shouldRestoreOnColdStart())

        // clearAll wipes RAM state cleanly
        store.clearAll()
        assertNull(store.getScrollAnchor("assistant"))
        assertEquals("library", store.getCurrentRoute())
    }

    @Test
    fun uiMemoryCodec_roundTripPreservesNavigationAndStripsSearchQueries() {
        val original = UiMemorySnapshot(
            currentRoute = "settings",
            library = LibraryUiMemory(
                activeTabKey = "albums",
                selectedAlbumName = "Random Access Memories",
                crossDetailStack = listOf(CrossDetailRef("artist", "Daft Punk")),
                showSearchBar = true,
                searchQuery = "secret query",
                sortFieldKey = "YEAR",
                sortOrderKey = "DESC",
                details = mapOf(
                    "library/album-detail/Random Access Memories" to DetailUiMemory(
                        sortKey = "title",
                        searchVisible = true,
                        searchQuery = "secret track",
                        showThumbnails = true
                    )
                )
            ),
            scrolls = mapOf(
                "library/albums" to ScrollAnchor(
                    itemKey = "Random Access Memories",
                    index = 14,
                    offsetPx = 120,
                    updatedAtMs = 5_000L
                )
            ),
            lastUpdatedMs = 5_000L
        )

        val json = UiMemoryCodec.encodeForDisk(original)
        assertFalse(json.contains("secret query"))
        assertFalse(json.contains("secret track"))

        val decoded = UiMemoryCodec.decodeFromDisk(json)
        assertNotNull(decoded)
        decoded!!
        assertEquals("settings", decoded.currentRoute)
        assertEquals("albums", decoded.library.activeTabKey)
        assertEquals("Random Access Memories", decoded.library.selectedAlbumName)
        assertEquals("", decoded.library.searchQuery)
        assertFalse(decoded.library.showSearchBar)
        assertEquals(listOf(CrossDetailRef("artist", "Daft Punk")), decoded.library.crossDetailStack)
        val detail = decoded.library.details["library/album-detail/Random Access Memories"]
        assertNotNull(detail)
        assertEquals("title", detail!!.sortKey)
        assertEquals("", detail.searchQuery)
        assertFalse(detail.searchVisible)
        assertEquals(true, detail.showThumbnails)
        assertEquals(14, decoded.scrolls["library/albums"]?.index)
        assertEquals(120, decoded.scrolls["library/albums"]?.offsetPx)
    }

    @Test
    fun uiMemoryStore_invalidateMissingEntities_clearsDeletedEntitiesAndKeepsValidOnes() {
        val store = UiMemoryStore.inMemory()
        store.configure(UiMemoryMode.SESSION, ttlHours = 24, startDestination = AppStartDestination.RESUME)
        store.updateLibraryMemory {
            it.copy(
                selectedAlbumName = "Deleted Album",
                selectedArtistName = "Valid Artist",
                selectedPlaylistId = 99L,
                selectedSmartPlaylistId = 4L,
                selectedFolderPath = "/music/valid",
                crossDetailStack = listOf(
                    CrossDetailRef("album", "Deleted Album"),
                    CrossDetailRef("artist", "Valid Artist")
                ),
                details = mapOf(
                    "library/album-detail/Deleted Album" to DetailUiMemory(),
                    "library/artist-detail/Valid Artist" to DetailUiMemory()
                )
            )
        }
        store.saveScrollAnchor("library/album-detail/Deleted Album", itemKey = "1", index = 3, offsetPx = 20)
        store.saveScrollAnchor("library/artist-detail/Valid Artist", itemKey = "2", index = 4, offsetPx = 10)

        store.invalidateMissingEntities(
            validAlbumNames = setOf("Other Album"),
            validArtistNames = setOf("Valid Artist"),
            validPlaylistIds = setOf(1L, 2L),
            validSmartPlaylistIds = setOf(4L),
            validFolderPaths = setOf("/music/valid")
        )

        val lib = store.getLibraryMemory()
        assertNull(lib.selectedAlbumName)
        assertNull(lib.selectedPlaylistId)
        assertEquals("Valid Artist", lib.selectedArtistName)
        assertEquals(4L, lib.selectedSmartPlaylistId)
        assertEquals("/music/valid", lib.selectedFolderPath)
        assertEquals(listOf(CrossDetailRef("artist", "Valid Artist")), lib.crossDetailStack)
        assertFalse(lib.details.containsKey("library/album-detail/Deleted Album"))
        assertTrue(lib.details.containsKey("library/artist-detail/Valid Artist"))
        assertNull(store.getScrollAnchor("library/album-detail/Deleted Album"))
        assertNotNull(store.getScrollAnchor("library/artist-detail/Valid Artist"))
    }

    @Test
    fun memoryTerminalCommand_changesModeTtlStatusAndClearsStore() = runBlocking {
        val store = UiMemoryStore.inMemory()
        val koin = startAppKoin(store)
        val terminalEngine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()

        store.saveScrollAnchor("library/songs", itemKey = "s1", index = 8, offsetPx = 40)

        val statusRes = terminalEngine.executeCommand("memory status")
        assertFalse(statusRes.isError)
        assertTrue(statusRes.message.contains("Memoria UI:"))

        val sessionRes = terminalEngine.executeCommand("memory session")
        assertFalse(sessionRes.isError)
        assertEquals(UiMemoryMode.SESSION, settingsRepo.settingsFlow.first().uiMemoryMode)

        val ttlRes = terminalEngine.executeCommand("memory ttl 6")
        assertFalse(ttlRes.isError)
        assertEquals(6, settingsRepo.settingsFlow.first().uiMemoryTtlHours)

        val ttlNeverRes = terminalEngine.executeCommand("memory ttl never")
        assertFalse(ttlNeverRes.isError)
        assertEquals(0, settingsRepo.settingsFlow.first().uiMemoryTtlHours)

        val badTtlRes = terminalEngine.executeCommand("memory ttl abc")
        assertTrue(badTtlRes.isError)

        val clearRes = terminalEngine.executeCommand("memory clear")
        assertFalse(clearRes.isError)
        assertNull(store.getScrollAnchor("library/songs"))

        val offRes = terminalEngine.executeCommand("memory off")
        assertFalse(offRes.isError)
        assertEquals(UiMemoryMode.OFF, settingsRepo.settingsFlow.first().uiMemoryMode)

        val onRes = terminalEngine.executeCommand("memory always")
        assertFalse(onRes.isError)
        assertEquals(UiMemoryMode.ALWAYS, settingsRepo.settingsFlow.first().uiMemoryMode)
    }

    @Test
    fun restorableLazyListState_resolvesMovedKeyAndClampsMissingKey() {
        val store = UiMemoryStore.inMemory()
        store.configure(UiMemoryMode.SESSION, ttlHours = 24, startDestination = AppStartDestination.RESUME)
        store.saveScrollAnchor("test/list", itemKey = "item_25", index = 25, offsetPx = 0)

        // Item "item_25" moved to index 8 in a 40-item list -> should resolve to index 8
        var itemsList by mutableStateOf((0 until 40).map { idx ->
            if (idx == 8) "item_25" else "other_$idx"
        })
        var showList by mutableStateOf(true)
        var capturedState: LazyListState? = null
        var clearAction: (() -> Unit)? = null

        composeRule.setContent {
            val scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalUiMemoryStore provides store) {
                if (showList) {
                    val state = rememberRestorableLazyListState(
                        screenKey = "test/list",
                        itemCount = itemsList.size,
                        findIndexByKey = { key -> itemsList.indexOf(key).takeIf { it >= 0 } }
                    )
                    capturedState = state
                    clearAction = {
                        scope.launch {
                            scrollToTopAndClearMemory(state, store, "test/list", animate = false)
                        }
                    }
                    LazyColumn(
                        state = state,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                    ) {
                        items(itemsList, key = { it }) { label ->
                            Text(label, modifier = Modifier.height(56.dp))
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals(8, capturedState?.firstVisibleItemIndex)

        // Dispose, clear key match, shrink list to 12 items with saved index 25 -> clamps cleanly to index 11
        composeRule.runOnUiThread { showList = false }
        composeRule.waitForIdle()
        store.saveScrollAnchor("test/list", itemKey = "non_existent", index = 25, offsetPx = 0)
        composeRule.runOnUiThread {
            itemsList = (0 until 12).map { "small_$it" }
            showList = true
        }
        composeRule.waitForIdle()
        assertEquals(11, capturedState?.firstVisibleItemIndex)

        // Tapping scrollToTopAndClearMemory scrolls to 0 and deletes saved anchor
        composeRule.runOnUiThread { clearAction?.invoke() }
        composeRule.waitForIdle()
        assertEquals(0, capturedState?.firstVisibleItemIndex)
        assertNull(store.getScrollAnchor("test/list"))
    }

    @Test
    fun appearanceSettingsSubscreen_uiMemoryChipsAndClearButtonUpdateState() {
        val store = UiMemoryStore.inMemory()
        val koin = startAppKoin(store)
        val settingsViewModel: SettingsViewModel = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val caps = fullCapsSnapshot()

        runBlocking {
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
            settingsRepo.setUiMemoryMode(UiMemoryMode.ALWAYS)
            settingsRepo.setUiMemoryTtlHours(24)
            settingsRepo.setAppStartDestination(AppStartDestination.RESUME)
        }
        store.saveScrollAnchor("library/songs", itemKey = "k1", index = 5, offsetPx = 12)

        val setupDeadline = System.currentTimeMillis() + 5_000L
        while (
            System.currentTimeMillis() < setupDeadline &&
            (!settingsViewModel.settingsLoaded.value ||
                settingsViewModel.settings.value.thinkingOrbsMode != ThinkingOrbsMode.OFF ||
                settingsViewModel.settings.value.uiMemoryMode != UiMemoryMode.ALWAYS)
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }

        try {
            composeRule.setContent {
                val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                val activeIconPack by settingsViewModel.activeIconPack.collectAsStateWithLifecycle()
                val installedPacks by settingsViewModel.installedIconPacks.collectAsStateWithLifecycle()
                val hazeState = rememberHazeState()
                ZephyrTheme(settings = settings, capabilities = caps, activeIconPack = activeIconPack) {
                    CompositionLocalProvider(
                        LocalCapabilities provides caps,
                        LocalBottomOverlayPadding provides 0.dp,
                        LocalUiMemoryStore provides store
                    ) {
                        ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                AppearanceSettingsSubscreen(
                                    settings = settings,
                                    canFullCustom = false,
                                    canCustomIconsAdvanced = false,
                                    canAdvancedFonts = false,
                                    activeIconPack = activeIconPack,
                                    installedIconPacks = installedPacks,
                                    currentSong = null,
                                    settingsViewModel = settingsViewModel,
                                    onImportSvgFolder = {},
                                    onImportIconJsonPack = {},
                                    onExportIconJsonPack = {},
                                    onImportLocalFonts = {},
                                    onExportTypographyJson = {},
                                    onImportTypographyJson = {}
                                )
                            }
                        }
                    }
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("settings_ui_memory_mode_session").performScrollTo().performClick()
            composeRule.waitUntil(5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                settingsViewModel.settings.value.uiMemoryMode == UiMemoryMode.SESSION
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_ui_memory_mode_session").assertIsSelected()

            composeRule.onNodeWithTag("settings_ui_memory_ttl_6").performScrollTo().performClick()
            composeRule.waitUntil(5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                settingsViewModel.settings.value.uiMemoryTtlHours == 6
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_ui_memory_ttl_6").assertIsSelected()

            composeRule.onNodeWithTag("settings_ui_memory_mode_always").performScrollTo().performClick()
            composeRule.waitUntil(5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                settingsViewModel.settings.value.uiMemoryMode == UiMemoryMode.ALWAYS
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_ui_memory_start_library_start").performScrollTo().performClick()
            composeRule.waitUntil(5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                settingsViewModel.settings.value.appStartDestination == AppStartDestination.LIBRARY_START
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_ui_memory_start_library_start").assertIsSelected()

            composeRule.onNodeWithTag("settings_ui_memory_clear_button").performScrollTo().performClick()
            composeRule.waitUntil(5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                store.getScrollAnchor("library/songs") == null
            }
            composeRule.waitForIdle()
            assertNull(store.getScrollAnchor("library/songs"))
            composeRule.onNodeWithText("Memoria de posición borrada.").performScrollTo().assertIsDisplayed()
        } finally {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            runBlocking(Dispatchers.IO) {
                withTimeout(5_000L) {
                    settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
                    settingsRepo.setUiMemoryMode(UiMemoryMode.ALWAYS)
                    settingsRepo.setUiMemoryTtlHours(24)
                    settingsRepo.setAppStartDestination(AppStartDestination.RESUME)
                }
            }
        }
    }

    @Test
    fun settingsScreen_restoresCategoryAfterLeaveAndReturn() {
        val store = UiMemoryStore.inMemory()
        store.configure(UiMemoryMode.SESSION, ttlHours = 24, startDestination = AppStartDestination.RESUME)
        val koin = startAppKoin(store)
        val settingsViewModel: SettingsViewModel = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val playerViewModel: PlayerViewModel = koin.get()
        val caps = fullCapsSnapshot()

        runBlocking {
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
        }

        var showSettings by mutableStateOf(true)

        composeRule.setContent {
            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            val activeIconPack by settingsViewModel.activeIconPack.collectAsStateWithLifecycle()
            val hazeState = rememberHazeState()
            ZephyrTheme(settings = settings, capabilities = caps, activeIconPack = activeIconPack) {
                CompositionLocalProvider(
                    LocalCapabilities provides caps,
                    LocalBottomOverlayPadding provides 0.dp,
                    LocalUiMemoryStore provides store
                ) {
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        if (showSettings) {
                            SettingsScreen(
                                settingsViewModel = settingsViewModel,
                                playerViewModel = playerViewModel
                            )
                        } else {
                            Text("Otra pantalla", modifier = Modifier.testTag("other_screen_marker"))
                        }
                    }
                }
            }
        }

        // Open "Temas y apariencia" category
        composeRule.onNodeWithTag("settings_category_appearance").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_back_button").assertIsDisplayed()
        assertEquals("appearance", store.getSettingsMemory().activeCategoryId)

        // Leave SettingsScreen completely and return -> must reopen "appearance" category
        composeRule.runOnUiThread { showSettings = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("other_screen_marker").assertIsDisplayed()

        composeRule.runOnUiThread { showSettings = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_back_button").assertIsDisplayed()
        composeRule.onNodeWithText("Temas y apariencia").assertIsDisplayed()
    }

    @Test
    fun saveableStateProvider_preservesTabStateAcrossDestinationSwitches() {
        var activeTab by mutableStateOf("tab_a")
        composeRule.setContent {
            val holder = rememberSaveableStateHolder()
            holder.SaveableStateProvider(activeTab) {
                if (activeTab == "tab_a") {
                    var count by rememberSaveable { mutableIntStateOf(0) }
                    Button(
                        onClick = { count++ },
                        modifier = Modifier.testTag("tab_a_increment")
                    ) {
                        Text("Count: $count")
                    }
                } else {
                    Text("Tab B", modifier = Modifier.testTag("tab_b_label"))
                }
            }
        }

        composeRule.onNodeWithTag("tab_a_increment").performClick()
        composeRule.onNodeWithTag("tab_a_increment").performClick()
        composeRule.onNodeWithText("Count: 2").assertIsDisplayed()

        composeRule.runOnUiThread { activeTab = "tab_b" }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_b_label").assertIsDisplayed()

        composeRule.runOnUiThread { activeTab = "tab_a" }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Count: 2").assertIsDisplayed()
    }
}
