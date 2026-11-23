package com.example.di

import com.example.audio.PlaybackController
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.LibraryScanner
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
import com.example.ui.viewmodel.EqualizerViewModel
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

    single { SettingsRepository(androidContext()) }
    single { ScriptRepository(androidContext()) }

    single { ZephyrEqualizerAudioProcessor() }
    single { LibraryScanner(androidContext(), get(), get()) }

    single { LibraryRepository(androidContext(), get(), get(), get(), get()) }
    single { EqRepository(get(), get(), get()) }
    single { PlaybackController(androidContext(), get(), get()) }

    single {
        CommandRegistry().also { registry ->
            BuiltInCommands.registerAll(registry)
        }
    }
    single { TerminalEngine(get(), get(), get(), get(), get(), get()) }

    viewModel { LibraryViewModel(get(), get(), get()) }
    viewModel { PlayerViewModel(androidContext(), get(), get(), get()) }
    viewModel { EqualizerViewModel(androidContext(), get(), get()) }
    viewModel { TerminalViewModel(get(), get(), get()) }
    viewModel { SettingsViewModel(get()) }
}
