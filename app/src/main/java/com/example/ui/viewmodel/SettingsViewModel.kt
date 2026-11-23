package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.preferences.SettingsRepository
import com.example.model.AccentMode
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.FontStyle
import com.example.model.LibraryTab
import com.example.model.PlayerStyle
import com.example.model.UiDensity
import com.example.model.UserSettings
import com.example.model.ViewMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel de Ajustes y Personalización visual/audio (sincronizado vía DataStore con la Terminal).
 */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    fun setAccentMode(mode: AccentMode) = viewModelScope.launch { settingsRepository.setAccentMode(mode) }
    fun setCustomAccentHex(hex: String) = viewModelScope.launch { settingsRepository.setCustomAccentHex(hex) }
    fun setCoverSize(size: CoverSize) = viewModelScope.launch { settingsRepository.setCoverSize(size) }
    fun setViewMode(mode: ViewMode) = viewModelScope.launch { settingsRepository.setViewMode(mode) }
    fun setGridColumns(cols: Int) = viewModelScope.launch { settingsRepository.setGridColumns(cols) }
    fun setUiDensity(density: UiDensity) = viewModelScope.launch { settingsRepository.setUiDensity(density) }
    fun setFontStyle(font: FontStyle) = viewModelScope.launch { settingsRepository.setFontStyle(font) }
    fun setAnimationsEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAnimationsEnabled(enabled) }
    fun setPlayerStyle(style: PlayerStyle) = viewModelScope.launch { settingsRepository.setPlayerStyle(style) }
    fun setCornerStyle(style: CornerStyle) = viewModelScope.launch { settingsRepository.setCornerStyle(style) }
    fun setVisibleTabs(tabs: List<LibraryTab>) = viewModelScope.launch { settingsRepository.setVisibleTabs(tabs) }
    fun setCrossfadeSeconds(seconds: Int) = viewModelScope.launch { settingsRepository.setCrossfadeSeconds(seconds) }
    fun setGaplessEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setGaplessEnabled(enabled) }
    fun setAutoScanOnLaunch(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoScanOnLaunch(enabled) }
    fun setShowVisualizer(enabled: Boolean) = viewModelScope.launch { settingsRepository.setShowVisualizer(enabled) }
}
