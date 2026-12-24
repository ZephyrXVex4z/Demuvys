package com.example.di

import android.content.Intent
import android.net.Uri
import com.example.ai.AiAssistantRepository
import com.example.ai.AiCatalogBuilder
import com.example.ai.AiCatalogStore
import com.example.audio.AudioDeviceMonitor
import com.example.audio.HearingProtectionManager
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.cast.CastAudioTranscoder
import com.example.cast.CastLocalMediaServer
import com.example.cast.ZephyrCastManager
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.ZephyrDatabase
import com.example.data.explorer.FileExplorerRepository
import com.example.data.icons.IconPackManager
import com.example.data.memory.UiMemoryStore
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.AiAssistantClient
import com.example.data.remote.AppUpdateClient
import com.example.data.remote.DiscogsApiClient
import com.example.data.remote.FontsourceApiClient
import com.example.data.remote.LastFmApiClient
import com.example.data.remote.MusicBrainzApiClient
import com.example.data.repository.AppUpdateRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.FontRepository
import com.example.data.repository.LastFmRepository
import com.example.data.repository.LibraryRepository
import com.example.data.repository.OnlineLyricsRepository
import com.example.data.repository.OnlineRatingsRepository
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.data.security.AiCredentialStore
import com.example.data.security.DiscogsCredentialStore
import com.example.data.security.LastFmCredentialStore
import java.io.File
import com.example.dj.audio.DjAudioEngine
import com.example.dj.audio.DjAudioRecorder
import com.example.dj.mix.AutoDjPlanner
import com.example.dj.mix.MixOfflineRenderer
import com.example.dj.mix.MixRenderCoordinator
import com.example.dj.mix.MixedPlaylistPlaybackController
import com.example.experience.CapabilityManager
import com.example.logging.ZephyrLogManager
import com.example.performance.ZephyrPerformanceMonitor
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
import com.example.ui.viewmodel.AiAssistantViewModel
import com.example.ui.viewmodel.DjViewModel
import com.example.ui.viewmodel.EqualizerViewModel
import com.example.ui.viewmodel.FileExplorerViewModel
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.TerminalViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * Módulo de inyección de dependencias Koin para MuZicBit / Zephyr.
 */
val appModule = module {
    single { ZephyrDatabase.build(androidContext()) }
    single { get<ZephyrDatabase>().songDao() }
    single { get<ZephyrDatabase>().folderDao() }
    single { get<ZephyrDatabase>().playlistDao() }
    single { get<ZephyrDatabase>().eqPresetDao() }
    single { get<ZephyrDatabase>().playbackHistoryDao() }
    single { get<ZephyrDatabase>().smartPlaylistDao() }
    single { get<ZephyrDatabase>().scrobbleDao() }
    single { get<ZephyrDatabase>().savedLyricsDao() }
    single { get<ZephyrDatabase>().pendingLyricsDao() }
    single { get<ZephyrDatabase>().lastFmDao() }
    single { get<ZephyrDatabase>().djDao() }
    single { get<ZephyrDatabase>().hiddenSongDao() }
    single { get<ZephyrDatabase>().fontDao() }
    single { get<ZephyrDatabase>().songRatingDao() }
    single { get<ZephyrDatabase>().onlineRatingCacheDao() }
    single { get<ZephyrDatabase>().playlistTransitionDao() }
    single { get<ZephyrDatabase>().tagTextFixDao() }
    single { get<ZephyrDatabase>().songArtistDao() }
    single { get<ZephyrDatabase>().albumReleaseTypeDao() }

    single { ZephyrLogManager(androidContext()) }
    single { ZephyrPerformanceMonitor() }
    single { SettingsRepository(androidContext()) }
    single { UiMemoryStore(androidContext()) }
    single { ScriptRepository(androidContext()) }
    single { CapabilityManager(androidContext(), get()) }
    single { LastFmCredentialStore(androidContext()) }
    single { DiscogsCredentialStore(androidContext()) }
    single { LastFmApiClient() }
    single { MusicBrainzApiClient() }
    single { DiscogsApiClient() }
    single { AppUpdateClient() }
    single { AppUpdateRepository(androidContext(), get(), get(), get(), get()) }
    single { LastFmRepository(androidContext(), get(), get(), get(), get(), get(), get(), get()) }
    single {
        OnlineRatingsRepository(
            context = androidContext(),
            cacheDao = get(),
            songDao = get(),
            settingsRepository = get(),
            capabilityManager = get(),
            musicBrainzApiClient = get(),
            lastFmApiClient = get(),
            lastFmCredentialStore = get(),
            discogsApiClient = get(),
            discogsCredentialStore = get()
        )
    }
    single { IconPackManager(androidContext(), get(), get()) }
    single { FontsourceApiClient(File(androidContext().filesDir, "fonts/catalog_cache.json")) }
    single { FontRepository(androidContext(), get(), get(), get()) }

    single { ZephyrEqualizerAudioProcessor() }
    single { ZephyrDspCoordinator(get(), androidContext(), get()) }
    single { LibraryScanner(androidContext(), get(), get(), get(), get(), get(), get()) }
    single { AudioTagEditor(androidContext()) }
    single { LibraryToolsAnalyzer(androidContext(), get()) }

    single {
        OnlineLyricsRepository(
            context = androidContext(),
            settingsRepository = get(),
            savedLyricsDao = get(),
            songDao = get(),
            pendingLyricsDao = get(),
            capabilityManager = get()
        )
    }
    single {
        LibraryRepository(
            context = androidContext(),
            songDao = get(),
            folderDao = get(),
            playlistDao = get(),
            playbackHistoryDao = get(),
            smartPlaylistDao = get(),
            scanner = get(),
            tagEditor = get(),
            scrobbleDao = get(),
            savedLyricsDao = get(),
            onlineLyricsRepository = get(),
            lastFmRepository = get(),
            settingsRepository = get(),
            hiddenSongDao = get(),
            eqPresetDao = get(),
            pendingLyricsDao = get(),
            songRatingDao = get(),
            playlistTransitionDao = get(),
            uiMemoryStore = get(),
            tagTextFixDao = get(),
            songArtistDao = get(),
            albumReleaseTypeDao = get()
        )
    }
    single { FileExplorerRepository(androidContext(), get(), get()) }
    single { EqRepository(get(), get(), get(), get()) }
    single { AudioDeviceMonitor(androidContext(), get(), get(), get()) }
    single { HearingProtectionManager(androidContext(), get(), get(), get(), get(), get(), get()) }
    single { CastLocalMediaServer(androidContext(), get()) }
    single { CastAudioTranscoder(androidContext()) }
    single { ZephyrCastManager(androidContext(), get(), get(), get(), get(), get()) }
    single { PlaybackController(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { ZephyrBackupManager(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }

    // Motor DJ BETA completamente aislado del reproductor principal
    single { DjAudioRecorder(androidContext(), get(), get()) }
    single { DjAudioEngine(androidContext(), get(), get(), get()) }
    single { AutoDjPlanner(androidContext(), get()) }
    single { MixOfflineRenderer(androidContext(), get(), get(), get()) }
    single { MixRenderCoordinator(get()) }
    single { MixedPlaylistPlaybackController(androidContext(), get(), get(), get(), get()) }

    // Asistente IA conversacional (BETA • BYOK sin claves integradas)
    single { AiCredentialStore(androidContext()) }
    single { AiCatalogBuilder(get(), get()) }
    single { AiCatalogStore(androidContext(), get(), get()) }
    single { AiAssistantClient() }
    single { AiAssistantRepository(androidContext(), get(), get(), get(), get(), get(), get()) }

    single {
        CommandRegistry().also { registry ->
            BuiltInCommands.registerAll(registry)
        }
    }
    single {
        val ctx = androidContext()
        TerminalEngine(
            settingsRepository = get(),
            eqRepository = get(),
            libraryRepository = get(),
            playbackController = get(),
            scriptRepository = get(),
            registry = get(),
            libraryToolsAnalyzer = get(),
            backupManager = get(),
            dspCoordinator = get(),
            audioDeviceMonitor = get(),
            capabilityManager = get(),
            logManager = get(),
            lastFmRepository = get(),
            iconPackManager = get(),
            appContext = ctx,
            djAudioEngine = get(),
            autoDjPlanner = get(),
            djDao = get(),
            mixRenderCoordinator = get(),
            onlineLyricsRepository = get(),
            fontRepository = get(),
            onlineRatingsRepository = get(),
            castManager = get(),
            performanceMonitor = get(),
            hearingProtectionManager = get(),
            appUpdateRepository = get(),
            mixedPlaylistPlaybackController = get(),
            aiAssistantRepository = get(),
            uiMemoryStore = get(),
            urlOpener = { url ->
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(intent)
                }
            }
        )
    }

    viewModel { LibraryViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), androidContext(), get()) }
    viewModel { FileExplorerViewModel(get(), get(), get()) }
    viewModel { PlayerViewModel(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { EqualizerViewModel(androidContext(), get(), get(), get(), get(), get()) }
    viewModel { TerminalViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { SettingsViewModel(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { DjViewModel(androidContext(), get(), get(), get(), get(), get()) }
    viewModel { AiAssistantViewModel(get(), get(), get()) }
}
