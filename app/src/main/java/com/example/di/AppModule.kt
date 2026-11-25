package com.example.di

import com.example.audio.AudioDeviceMonitor
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.ZephyrDatabase
import com.example.data.explorer.FileExplorerRepository
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.repository.OnlineLyricsRepository
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.experience.CapabilityManager
import com.example.logging.ZephyrLogManager
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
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
 * Módulo de inyección de dependencias Koin para Zephyr.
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

    single { ZephyrLogManager(androidContext()) }
    single { SettingsRepository(androidContext()) }
    single { ScriptRepository(androidContext()) }
    single { CapabilityManager(androidContext(), get()) }

    single { ZephyrEqualizerAudioProcessor() }
    single { ZephyrDspCoordinator(get(), androidContext(), get()) }
    single { LibraryScanner(androidContext(), get(), get()) }
    single { AudioTagEditor(androidContext()) }
    single { LibraryToolsAnalyzer(androidContext(), get()) }

    single { OnlineLyricsRepository(androidContext(), get(), get(), get()) }
    single { LibraryRepository(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { FileExplorerRepository(androidContext(), get(), get()) }
    single { EqRepository(get(), get(), get(), get()) }
    single { AudioDeviceMonitor(androidContext(), get(), get(), get()) }
    single { PlaybackController(androidContext(), get(), get(), get(), get(), get(), get()) }
    single { ZephyrBackupManager(androidContext(), get(), get(), get(), get(), get(), get(), get()) }

    single {
        CommandRegistry().also { registry ->
            BuiltInCommands.registerAll(registry)
        }
    }
    single { TerminalEngine(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }

    viewModel { LibraryViewModel(get(), get(), get(), get()) }
    viewModel { FileExplorerViewModel(get(), get()) }
    viewModel { PlayerViewModel(androidContext(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { EqualizerViewModel(androidContext(), get(), get(), get(), get(), get()) }
    viewModel { TerminalViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { SettingsViewModel(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
