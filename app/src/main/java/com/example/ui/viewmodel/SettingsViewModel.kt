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
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsPreset
import com.example.model.PlayerStyle
import com.example.model.UiDensity
import com.example.model.UserSettings
import com.example.model.ViewMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel de Ajustes y Personalización visual/audio/letras (sincronizado vía DataStore con la Terminal).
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

    // Personalización de letras (.lrc)
    fun setLyricsFontSize(sizeSp: Float) = viewModelScope.launch { settingsRepository.setLyricsFontSize(sizeSp) }
    fun setLyricsFontOption(option: LyricsFontOption) = viewModelScope.launch { settingsRepository.setLyricsFontOption(option) }
    fun setLyricsFontWeight(weight: LyricsFontWeight) = viewModelScope.launch { settingsRepository.setLyricsFontWeight(weight) }
    fun setLyricsAlignment(alignment: LyricsAlignment) = viewModelScope.launch { settingsRepository.setLyricsAlignment(alignment) }
    fun setLyricsLineSpacing(spacingDp: Int) = viewModelScope.launch { settingsRepository.setLyricsLineSpacing(spacingDp) }
    fun setLyricsColorSource(source: LyricsColorSource) = viewModelScope.launch { settingsRepository.setLyricsColorSource(source) }
    fun setLyricsActiveColorHex(hex: String) = viewModelScope.launch { settingsRepository.setLyricsActiveColorHex(hex) }
    fun setLyricsInactiveColorHex(hexOrAuto: String) = viewModelScope.launch { settingsRepository.setLyricsInactiveColorHex(hexOrAuto) }
    fun setLyricsPastColorHex(hexOrAuto: String) = viewModelScope.launch { settingsRepository.setLyricsPastColorHex(hexOrAuto) }
    fun setLyricsInactiveOpacity(opacity: Float) = viewModelScope.launch { settingsRepository.setLyricsInactiveOpacity(opacity) }
    fun setLyricsInactiveBlur(blurDp: Float) = viewModelScope.launch { settingsRepository.setLyricsInactiveBlur(blurDp) }
    fun setLyricsActiveScale(scale: Float) = viewModelScope.launch { settingsRepository.setLyricsActiveScale(scale) }
    fun setLyricsAnimationType(type: LyricsAnimationType) = viewModelScope.launch { settingsRepository.setLyricsAnimationType(type) }
    fun setLyricsWordByWordHighlight(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsWordByWordHighlight(enabled) }
    fun setLyricsBackgroundMode(mode: LyricsBackgroundMode) = viewModelScope.launch { settingsRepository.setLyricsBackgroundMode(mode) }
    fun setLyricsSolidBackgroundHex(hex: String) = viewModelScope.launch { settingsRepository.setLyricsSolidBackgroundHex(hex) }
    fun setLyricsAutoScroll(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsAutoScroll(enabled) }
    fun setLyricsTapToSeek(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsTapToSeek(enabled) }
    fun setLyricsKeepScreenOn(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsKeepScreenOn(enabled) }
    fun applyLyricsPreset(preset: LyricsPreset) = viewModelScope.launch { settingsRepository.applyLyricsPreset(preset) }
    fun saveCustomLyricsPreset(name: String) = viewModelScope.launch { settingsRepository.saveCustomLyricsPreset(name) }
    fun deleteCustomLyricsPreset(name: String) = viewModelScope.launch { settingsRepository.deleteCustomLyricsPreset(name) }
    fun setSongLyricsOffset(songUri: String, offsetMs: Long) = viewModelScope.launch { settingsRepository.setSongLyricsOffset(songUri, offsetMs) }
    fun adjustSongLyricsOffset(songUri: String, deltaMs: Long) = viewModelScope.launch { settingsRepository.adjustSongLyricsOffset(songUri, deltaMs) }
    fun resetLyricsSettings() = viewModelScope.launch { settingsRepository.resetLyricsSettings() }
}
