package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.db.EqPresetCodec
import com.example.model.AccentMode
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.EqBandGenerator
import com.example.model.EqMode
import com.example.model.EqState
import com.example.model.FontStyle
import com.example.model.LibraryTab
import com.example.model.PlayerStyle
import com.example.model.UiDensity
import com.example.model.UserSettings
import com.example.model.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.zephyrDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zephyr_settings"
)

/**
 * Repositorio único de configuración basado en DataStore Preferences.
 * Es compartido entre la interfaz gráfica de Ajustes, el Reproductor y la Terminal integrada.
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_MODE = stringPreferencesKey("accent_mode")
        val CUSTOM_ACCENT_HEX = stringPreferencesKey("custom_accent_hex")
        val COVER_SIZE = stringPreferencesKey("cover_size")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val UI_DENSITY = stringPreferencesKey("ui_density")
        val FONT_STYLE = stringPreferencesKey("font_style")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val PLAYER_STYLE = stringPreferencesKey("player_style")
        val CORNER_STYLE = stringPreferencesKey("corner_style")
        val VISIBLE_TABS = stringPreferencesKey("visible_tabs")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val GAPLESS_ENABLED = booleanPreferencesKey("gapless_enabled")
        val AUTO_SCAN_ON_LAUNCH = booleanPreferencesKey("auto_scan_on_launch")
        val SHOW_VISUALIZER = booleanPreferencesKey("show_visualizer")
        val STARTUP_SCRIPT_NAME = stringPreferencesKey("startup_script_name")

        // Estado del ecualizador persistido
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_MODE = stringPreferencesKey("eq_mode")
        val EQ_PRESET_NAME = stringPreferencesKey("eq_preset_name")
        val EQ_BAND_COUNT = intPreferencesKey("eq_band_count")
        val EQ_BANDS_JSON = stringPreferencesKey("eq_bands_json")
        val EQ_BASIC_BASS = floatPreferencesKey("eq_basic_bass")
        val EQ_BASIC_MID = floatPreferencesKey("eq_basic_mid")
        val EQ_BASIC_TREBLE = floatPreferencesKey("eq_basic_treble")
        val EQ_BASS_BOOST = intPreferencesKey("eq_bass_boost")
        val EQ_VIRTUALIZER = intPreferencesKey("eq_virtualizer")
        val EQ_PREAMP = floatPreferencesKey("eq_preamp")
        val EQ_LIMITER_ENABLED = booleanPreferencesKey("eq_limiter_enabled")
        val EQ_LIMITER_THRESHOLD = floatPreferencesKey("eq_limiter_threshold")
        val EQ_BALANCE_LR = floatPreferencesKey("eq_balance_lr")
        val EQ_AUTO_PER_TRACK = booleanPreferencesKey("eq_auto_per_track")
    }

    val settingsFlow: Flow<UserSettings> = context.zephyrDataStore.data.map { prefs ->
        val rawTabs = prefs[Keys.VISIBLE_TABS]
        val parsedTabs = if (rawTabs.isNullOrBlank()) {
            LibraryTab.entries
        } else {
            rawTabs.split(",")
                .mapNotNull { LibraryTab.fromKey(it) }
                .distinct()
                .ifEmpty { LibraryTab.entries }
        }

        UserSettings(
            themeMode = AppThemeMode.fromKey(prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.key),
            accentMode = AccentMode.fromKey(prefs[Keys.ACCENT_MODE] ?: AccentMode.ALBUM.key),
            customAccentHex = prefs[Keys.CUSTOM_ACCENT_HEX] ?: "#00E5FF",
            coverSize = CoverSize.fromKey(prefs[Keys.COVER_SIZE] ?: CoverSize.MEDIUM.key),
            viewMode = ViewMode.fromKey(prefs[Keys.VIEW_MODE] ?: ViewMode.LIST.key),
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: 2).coerceIn(2, 4),
            uiDensity = UiDensity.fromKey(prefs[Keys.UI_DENSITY] ?: UiDensity.COMFORTABLE.key),
            fontStyle = FontStyle.fromKey(prefs[Keys.FONT_STYLE] ?: FontStyle.GEOMETRIC.key),
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            playerStyle = PlayerStyle.fromKey(prefs[Keys.PLAYER_STYLE] ?: PlayerStyle.MODERN.key),
            cornerStyle = CornerStyle.fromKey(prefs[Keys.CORNER_STYLE] ?: CornerStyle.ROUNDED.key),
            visibleTabs = parsedTabs,
            crossfadeSeconds = (prefs[Keys.CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
            gaplessEnabled = prefs[Keys.GAPLESS_ENABLED] ?: true,
            autoScanOnLaunch = prefs[Keys.AUTO_SCAN_ON_LAUNCH] ?: true,
            showVisualizer = prefs[Keys.SHOW_VISUALIZER] ?: true,
            startupScriptName = prefs[Keys.STARTUP_SCRIPT_NAME] ?: "startup.zx"
        )
    }

    val eqStateFlow: Flow<EqState> = context.zephyrDataStore.data.map { prefs ->
        val bandCount = (prefs[Keys.EQ_BAND_COUNT] ?: 10).coerceIn(10, 31)
        val bandsJson = prefs[Keys.EQ_BANDS_JSON]
        val bands = if (!bandsJson.isNullOrBlank()) {
            val decoded = EqPresetCodec.decodeBands(bandsJson)
            if (decoded.size == bandCount) decoded else EqBandGenerator.createBands(bandCount)
        } else {
            EqBandGenerator.createBands(bandCount)
        }
        EqState(
            enabled = prefs[Keys.EQ_ENABLED] ?: true,
            mode = if (prefs[Keys.EQ_MODE] == EqMode.ADVANCED.key) EqMode.ADVANCED else EqMode.BASIC,
            presetName = prefs[Keys.EQ_PRESET_NAME] ?: "Plano",
            bandCount = bandCount,
            bands = bands,
            basicBassDb = prefs[Keys.EQ_BASIC_BASS] ?: 0f,
            basicMidDb = prefs[Keys.EQ_BASIC_MID] ?: 0f,
            basicTrebleDb = prefs[Keys.EQ_BASIC_TREBLE] ?: 0f,
            bassBoostPercent = (prefs[Keys.EQ_BASS_BOOST] ?: 0).coerceIn(0, 100),
            virtualizerPercent = (prefs[Keys.EQ_VIRTUALIZER] ?: 0).coerceIn(0, 100),
            preampDb = (prefs[Keys.EQ_PREAMP] ?: 0f).coerceIn(-15f, 12f),
            limiterEnabled = prefs[Keys.EQ_LIMITER_ENABLED] ?: true,
            limiterThresholdDb = (prefs[Keys.EQ_LIMITER_THRESHOLD] ?: -0.3f).coerceIn(-6f, 0f),
            balanceLr = (prefs[Keys.EQ_BALANCE_LR] ?: 0f).coerceIn(-1f, 1f),
            autoEqPerTrack = prefs[Keys.EQ_AUTO_PER_TRACK] ?: false
        )
    }

    suspend fun getCurrentSettings(): UserSettings = settingsFlow.first()

    suspend fun getCurrentEqState(): EqState = eqStateFlow.first()

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.zephyrDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setAccentMode(mode: AccentMode) {
        context.zephyrDataStore.edit { it[Keys.ACCENT_MODE] = mode.key }
    }

    suspend fun setCustomAccentHex(hex: String) {
        val normalized = if (hex.startsWith("#")) hex.uppercase() else "#${hex.uppercase()}"
        context.zephyrDataStore.edit {
            it[Keys.CUSTOM_ACCENT_HEX] = normalized
            it[Keys.ACCENT_MODE] = AccentMode.CUSTOM.key
        }
    }

    suspend fun setCoverSize(size: CoverSize) {
        context.zephyrDataStore.edit { it[Keys.COVER_SIZE] = size.key }
    }

    suspend fun setViewMode(mode: ViewMode) {
        context.zephyrDataStore.edit { it[Keys.VIEW_MODE] = mode.key }
    }

    suspend fun setGridColumns(columns: Int) {
        context.zephyrDataStore.edit {
            it[Keys.GRID_COLUMNS] = columns.coerceIn(2, 4)
            it[Keys.VIEW_MODE] = ViewMode.GRID.key
        }
    }

    suspend fun setUiDensity(density: UiDensity) {
        context.zephyrDataStore.edit { it[Keys.UI_DENSITY] = density.key }
    }

    suspend fun setFontStyle(fontStyle: FontStyle) {
        context.zephyrDataStore.edit { it[Keys.FONT_STYLE] = fontStyle.key }
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.ANIMATIONS_ENABLED] = enabled }
    }

    suspend fun setPlayerStyle(style: PlayerStyle) {
        context.zephyrDataStore.edit { it[Keys.PLAYER_STYLE] = style.key }
    }

    suspend fun setCornerStyle(style: CornerStyle) {
        context.zephyrDataStore.edit { it[Keys.CORNER_STYLE] = style.key }
    }

    suspend fun setVisibleTabs(tabs: List<LibraryTab>) {
        if (tabs.isEmpty()) return
        context.zephyrDataStore.edit {
            it[Keys.VISIBLE_TABS] = tabs.distinct().joinToString(",") { tab -> tab.key }
        }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        context.zephyrDataStore.edit { it[Keys.CROSSFADE_SECONDS] = seconds.coerceIn(0, 12) }
    }

    suspend fun setGaplessEnabled(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.GAPLESS_ENABLED] = enabled }
    }

    suspend fun setAutoScanOnLaunch(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.AUTO_SCAN_ON_LAUNCH] = enabled }
    }

    suspend fun setShowVisualizer(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.SHOW_VISUALIZER] = enabled }
    }

    suspend fun setStartupScriptName(name: String) {
        context.zephyrDataStore.edit { it[Keys.STARTUP_SCRIPT_NAME] = name }
    }

    suspend fun saveEqState(state: EqState) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.EQ_ENABLED] = state.enabled
            prefs[Keys.EQ_MODE] = state.mode.key
            prefs[Keys.EQ_PRESET_NAME] = state.presetName
            prefs[Keys.EQ_BAND_COUNT] = state.bandCount.coerceIn(10, 31)
            prefs[Keys.EQ_BANDS_JSON] = EqPresetCodec.encodeBands(state.bands)
            prefs[Keys.EQ_BASIC_BASS] = state.basicBassDb
            prefs[Keys.EQ_BASIC_MID] = state.basicMidDb
            prefs[Keys.EQ_BASIC_TREBLE] = state.basicTrebleDb
            prefs[Keys.EQ_BASS_BOOST] = state.bassBoostPercent
            prefs[Keys.EQ_VIRTUALIZER] = state.virtualizerPercent
            prefs[Keys.EQ_PREAMP] = state.preampDb
            prefs[Keys.EQ_LIMITER_ENABLED] = state.limiterEnabled
            prefs[Keys.EQ_LIMITER_THRESHOLD] = state.limiterThresholdDb
            prefs[Keys.EQ_BALANCE_LR] = state.balanceLr
            prefs[Keys.EQ_AUTO_PER_TRACK] = state.autoEqPerTrack
        }
    }
}
