package com.example.data.preferences

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.db.EqPresetCodec
import com.example.model.AccentMode
import com.example.model.AdaptiveEqMode
import com.example.model.AdaptiveEqSettings
import com.example.model.AdaptiveEqSpeed
import com.example.model.AiAssistantSettings
import com.example.model.AiAssistantSettingsCodec
import com.example.model.AiUsageStats
import com.example.model.AiUsageStatsCodec
import com.example.model.AlphaIndexMode
import com.example.model.AnimationLevel
import com.example.model.AppThemeMode
import com.example.model.AppUpdateSettings
import com.example.model.AppUpdateSettingsCodec
import com.example.model.ArtistGroupingMode
import com.example.model.ArtistJoinerOption
import com.example.model.ArtistParser
import com.example.model.ArtistSettings
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.CrossfeedPreset
import com.example.model.CustomTerminalCommandDef
import com.example.model.CustomizationAndLabCodec
import com.example.model.DecoderPreference
import com.example.model.DefaultLyricsPresets
import com.example.model.DetailCoverStyle
import com.example.model.DeviceAudioProfile
import com.example.model.DeviceAudioProfileCodec
import com.example.model.EffectsLevel
import com.example.model.EpAutoDetectMode
import com.example.model.EpSettings
import com.example.model.EqBandGenerator
import com.example.model.EqMode
import com.example.model.EqState
import com.example.model.ScrobbleArtistMode
import com.example.model.ExplorerRecentEntry
import com.example.model.ExposureStatsState
import com.example.model.FontStyle
import com.example.model.GlassStyle
import com.example.model.HearingProtectionCodec
import com.example.model.HearingProtectionSettings
import com.example.model.IconCustomizationSettings
import com.example.model.IconSettingsCodec
import com.example.model.LastFmSettings
import com.example.model.LastFmSettingsCodec
import com.example.model.LibraryTab
import com.example.model.LibraryToolbarAction
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsLineTransition
import com.example.model.LyricsPanelSize
import com.example.model.LyricsPreset
import com.example.model.LyricsPresetCodec
import com.example.model.LyricsOutputLatencyCodec
import com.example.model.LyricsProviderCodec
import com.example.model.LyricsProviderPref
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsSettings
import com.example.model.LyricsWordEffect
import com.example.model.MacroAndCommandCodec
import com.example.model.NotificationCustomizationSettings
import com.example.model.OnlineLyricsMode
import com.example.model.OutputEncodingPreference
import com.example.model.PerformanceMode
import com.example.model.PersonalizationSettings
import com.example.model.PlaybackSessionSnapshot
import com.example.model.PlayerBackgroundMode
import com.example.model.PlayerStyle
import com.example.model.RatingDisplayMode
import com.example.model.RatingSettings
import com.example.model.RatingSettingsCodec
import com.example.model.RepeatMode
import com.example.model.ReplayGainMode
import com.example.model.ThinkingOrbsMode
import com.example.model.TypographySettingsCodec
import com.example.model.TypographySystemSettings
import com.example.model.UiDensity
import com.example.model.UiMemoryMode
import com.example.model.UiMemoryTtl
import com.example.model.AppStartDestination
import com.example.model.BackToExitMode
import com.example.model.SectionTransitionMode
import com.example.model.UserSettings
import com.example.model.ViewMode
import com.example.model.VisualizerQuality
import com.example.model.ZephyrLabSettings
import com.example.model.ZephyrMacro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val Context.zephyrDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zephyr_settings"
)

/**
 * Repositorio único de configuración basado en DataStore Preferences.
 * Es compartido entre la interfaz gráfica de Ajustes, el Reproductor, Opciones de Letras y la Terminal integrada.
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_MODE = stringPreferencesKey("accent_mode")
        val CUSTOM_ACCENT_HEX = stringPreferencesKey("custom_accent_hex")
        val COVER_SIZE = stringPreferencesKey("cover_size")
        val DETAIL_COVER_STYLE = stringPreferencesKey("detail_cover_style")
        val SHOW_QUALITY_BADGES = booleanPreferencesKey("show_quality_badges")
        val SHOW_BOTTOM_NAV_BAR = booleanPreferencesKey("show_bottom_nav_bar")
        val PINNED_LIBRARY_TOOLBAR_ACTIONS = stringPreferencesKey("pinned_library_toolbar_actions")
        val ALPHA_INDEX_MODE = stringPreferencesKey("alpha_index_mode")
        val ARTWORK_MEMORY_CACHE_MODE = stringPreferencesKey("artwork_memory_cache_mode")
        val ARTWORK_DISK_CACHE_MB = intPreferencesKey("artwork_disk_cache_mb")
        val TEXT_FALLBACK_ENCODING = stringPreferencesKey("text_fallback_encoding")
        val ID3_WRITE_VERSION = stringPreferencesKey("id3_write_version")
        val TAG_TEXT_REVIEW_PENDING = booleanPreferencesKey("tag_text_review_pending")
        val ARTIST_SETTINGS_JSON = stringPreferencesKey("artist_settings_json")
        val EP_SETTINGS_JSON = stringPreferencesKey("ep_settings_json")
        val LAUNCHER_ICON_VARIANT = stringPreferencesKey("launcher_icon_variant")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val UI_DENSITY = stringPreferencesKey("ui_density")
        val FONT_STYLE = stringPreferencesKey("font_style")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val ANIMATION_LEVEL = stringPreferencesKey("animation_level")
        val EFFECTS_LEVEL = stringPreferencesKey("effects_level")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val ONLINE_LYRICS_SEARCH_ENABLED = booleanPreferencesKey("online_lyrics_search_enabled")
        val ONLINE_LYRICS_MODE = stringPreferencesKey("online_lyrics_mode")
        val ONLINE_LYRICS_WIFI_ONLY = booleanPreferencesKey("online_lyrics_wifi_only")
        val PLAYER_STYLE = stringPreferencesKey("player_style")
        val CORNER_STYLE = stringPreferencesKey("corner_style")
        val GLASS_STYLE = stringPreferencesKey("glass_style")
        val THINKING_ORBS_MODE = stringPreferencesKey("thinking_orbs_mode")
        val THINKING_ORBS_MODE_EXPLICIT = booleanPreferencesKey("thinking_orbs_mode_explicit")
        val VISIBLE_TABS = stringPreferencesKey("visible_tabs")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val GAPLESS_ENABLED = booleanPreferencesKey("gapless_enabled")
        val AUTO_SCAN_ON_LAUNCH = booleanPreferencesKey("auto_scan_on_launch")
        val LAST_RESCAN_APP_VERSION = intPreferencesKey("last_rescan_app_version")
        val SHOW_VISUALIZER = booleanPreferencesKey("show_visualizer")
        val VISUALIZER_MASTER_ENABLED = booleanPreferencesKey("visualizer_master_enabled")
        val VISUALIZER_QUALITY = stringPreferencesKey("visualizer_quality")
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
        val EQ_ADAPTIVE_ENABLED = booleanPreferencesKey("eq_adaptive_enabled")
        val EQ_ADAPTIVE_INTENSITY = intPreferencesKey("eq_adaptive_intensity")
        val EQ_ADAPTIVE_SPEED = stringPreferencesKey("eq_adaptive_speed")
        val EQ_ADAPTIVE_MODE = stringPreferencesKey("eq_adaptive_mode")
        val EQ_ADAPTIVE_FROZEN = booleanPreferencesKey("eq_adaptive_frozen")
        val EQ_ADAPTIVE_FROZEN_OFFSETS = stringPreferencesKey("eq_adaptive_frozen_offsets")

        // Personalización de letras (.lrc / Word-by-Word)
        val LYRICS_PRESET_NAME = stringPreferencesKey("lyrics_preset_name")
        val LYRICS_FONT_SIZE = floatPreferencesKey("lyrics_font_size")
        val LYRICS_FONT_OPTION = stringPreferencesKey("lyrics_font_option")
        val LYRICS_FONT_WEIGHT = stringPreferencesKey("lyrics_font_weight")
        val LYRICS_ALIGNMENT = stringPreferencesKey("lyrics_alignment")
        val LYRICS_LINE_SPACING = intPreferencesKey("lyrics_line_spacing")
        val LYRICS_COLOR_SOURCE = stringPreferencesKey("lyrics_color_source")
        val LYRICS_ACTIVE_COLOR = stringPreferencesKey("lyrics_active_color")
        val LYRICS_ACTIVE_WORD_COLOR = stringPreferencesKey("lyrics_active_word_color")
        val LYRICS_SUNG_WORD_COLOR = stringPreferencesKey("lyrics_sung_word_color")
        val LYRICS_INACTIVE_COLOR = stringPreferencesKey("lyrics_inactive_color")
        val LYRICS_PAST_COLOR = stringPreferencesKey("lyrics_past_color")
        val LYRICS_GRADIENT_ENABLED = booleanPreferencesKey("lyrics_gradient_enabled")
        val LYRICS_SECONDARY_GRADIENT = stringPreferencesKey("lyrics_secondary_gradient")
        val LYRICS_INACTIVE_OPACITY = floatPreferencesKey("lyrics_inactive_opacity")
        val LYRICS_INACTIVE_BLUR = floatPreferencesKey("lyrics_inactive_blur")
        val LYRICS_ACTIVE_SCALE = floatPreferencesKey("lyrics_active_scale")
        val LYRICS_ANIMATION_TYPE = stringPreferencesKey("lyrics_animation_type")
        val LYRICS_LINE_TRANSITION = stringPreferencesKey("lyrics_line_transition")
        val LYRICS_WORD_HIGHLIGHT = booleanPreferencesKey("lyrics_word_highlight")
        val LYRICS_WORD_EFFECT = stringPreferencesKey("lyrics_word_effect")
        val LYRICS_WORD_EFFECT_INTENSITY = floatPreferencesKey("lyrics_word_effect_intensity")
        val LYRICS_WORD_EFFECT_DURATION = intPreferencesKey("lyrics_word_effect_duration")
        val LYRICS_SHOW_TRANSLATED = booleanPreferencesKey("lyrics_show_translated")
        val LYRICS_BACKGROUND_MODE = stringPreferencesKey("lyrics_background_mode")
        val LYRICS_SOLID_BG_HEX = stringPreferencesKey("lyrics_solid_bg_hex")
        val LYRICS_AUTO_SCROLL = booleanPreferencesKey("lyrics_auto_scroll")
        val LYRICS_TAP_TO_SEEK = booleanPreferencesKey("lyrics_tap_to_seek")
        val LYRICS_KEEP_SCREEN_ON = booleanPreferencesKey("lyrics_keep_screen_on")
        val LYRICS_SMOOTH_CLOCK = booleanPreferencesKey("lyrics_smooth_clock")
        val LYRICS_SCROLL_SPEED = stringPreferencesKey("lyrics_scroll_speed")
        val LYRICS_STAGGER_ENABLED = booleanPreferencesKey("lyrics_stagger_enabled")
        val LYRICS_PANEL_SIZE = stringPreferencesKey("lyrics_panel_size")
        val LYRICS_WORD_OFFSET_MS = intPreferencesKey("lyrics_word_offset_ms")
        val LYRICS_CUSTOM_PRESETS_JSON = stringPreferencesKey("lyrics_custom_presets_json")
        val LYRICS_SONG_OFFSETS_JSON = stringPreferencesKey("lyrics_song_offsets_json")
        val LYRICS_OUTPUT_LATENCIES_JSON = stringPreferencesKey("lyrics_output_latencies_json")

        // Última sesión de reproducción (cola y posición)
        val SESSION_QUEUE_URIS_JSON = stringPreferencesKey("session_queue_uris_json")
        val SESSION_CURRENT_INDEX = intPreferencesKey("session_current_index")
        val SESSION_POSITION_MS = longPreferencesKey("session_position_ms")
        val SESSION_SHUFFLE = booleanPreferencesKey("session_shuffle")
        val SESSION_REPEAT = stringPreferencesKey("session_repeat")
        val SESSION_SAVED_AT = longPreferencesKey("session_saved_at")

        // Cadena de procesamiento DSP float 32-bit
        val DSP_OUTPUT_ENCODING = stringPreferencesKey("dsp_output_encoding")
        val DSP_DECODER_PREF = stringPreferencesKey("dsp_decoder_pref")
        val DSP_RG_ENABLED = booleanPreferencesKey("dsp_rg_enabled")
        val DSP_RG_MODE = stringPreferencesKey("dsp_rg_mode")
        val DSP_RG_PREAMP = floatPreferencesKey("dsp_rg_preamp")
        val DSP_RG_FALLBACK = floatPreferencesKey("dsp_rg_fallback")
        val DSP_RG_PREVENT_CLIP = booleanPreferencesKey("dsp_rg_prevent_clip")
        val DSP_NORM_ENABLED = booleanPreferencesKey("dsp_norm_enabled")
        val DSP_NORM_TARGET = floatPreferencesKey("dsp_norm_target")
        val DSP_MONO_ENABLED = booleanPreferencesKey("dsp_mono_enabled")
        val DSP_SWAP_CHANNELS = booleanPreferencesKey("dsp_swap_channels")
        val DSP_INVERT_LEFT = booleanPreferencesKey("dsp_invert_left")
        val DSP_INVERT_RIGHT = booleanPreferencesKey("dsp_invert_right")
        val DSP_CROSSFEED_ENABLED = booleanPreferencesKey("dsp_crossfeed_enabled")
        val DSP_CROSSFEED_PRESET = stringPreferencesKey("dsp_crossfeed_preset")
        val DSP_CROSSFEED_LEVEL = intPreferencesKey("dsp_crossfeed_level")
        val DSP_COMP_ENABLED = booleanPreferencesKey("dsp_comp_enabled")
        val DSP_COMP_THRESHOLD = floatPreferencesKey("dsp_comp_threshold")
        val DSP_COMP_RATIO = floatPreferencesKey("dsp_comp_ratio")
        val DSP_COMP_ATTACK = floatPreferencesKey("dsp_comp_attack")
        val DSP_COMP_RELEASE = floatPreferencesKey("dsp_comp_release")
        val DSP_COMP_MAKEUP = floatPreferencesKey("dsp_comp_makeup")
        val DSP_DITHER_ENABLED = booleanPreferencesKey("dsp_dither_enabled")
        val DSP_DITHER_BITS = intPreferencesKey("dsp_dither_bits")
        val DSP_DITHER_SHAPING = booleanPreferencesKey("dsp_dither_shaping")
        val DSP_AUDIO_SAFE_MODE = booleanPreferencesKey("dsp_audio_safe_mode")

        // Perfiles por tipo de dispositivo
        val DEVICE_PROFILES_AUTO_SWITCH = booleanPreferencesKey("device_profiles_auto_switch")
        val DEVICE_PROFILES_JSON = stringPreferencesKey("device_profiles_json")

        // Notificación multimedia personalizable
        val NOTIF_SHOW_SEEK = booleanPreferencesKey("notif_show_seek")
        val NOTIF_SHOW_FAV = booleanPreferencesKey("notif_show_fav")
        val NOTIF_SHOW_SHUFFLE = booleanPreferencesKey("notif_show_shuffle")
        val NOTIF_SHOW_FORMAT = booleanPreferencesKey("notif_show_format")
        val NOTIF_COLORIZED = booleanPreferencesKey("notif_colorized")

        // Personalización avanzada, Demuvys Lab, Explorador recientes y Alias de Terminal
        val PERSONALIZATION_JSON = stringPreferencesKey("personalization_json")
        val ZEPHYR_LAB_JSON = stringPreferencesKey("zephyr_lab_json")
        val EXPLORER_RECENTS_JSON = stringPreferencesKey("explorer_recents_json")
        val TERMINAL_ALIASES_JSON = stringPreferencesKey("terminal_aliases_json")
        val MACROS_JSON = stringPreferencesKey("macros_json")
        val CUSTOM_COMMANDS_JSON = stringPreferencesKey("custom_commands_json")
        val LASTFM_SETTINGS_JSON = stringPreferencesKey("lastfm_settings_json")
        val ICONS_JSON = stringPreferencesKey("icons_json")
        val TYPOGRAPHY_JSON = stringPreferencesKey("typography_json")
        val LYRICS_PROVIDERS_JSON = stringPreferencesKey("lyrics_providers_json")
        val RATING_SETTINGS_JSON = stringPreferencesKey("rating_settings_json")
        val ONLINE_RATING_SETTINGS_JSON = stringPreferencesKey("online_rating_settings_json")
        val CAST_SETTINGS_JSON = stringPreferencesKey("cast_settings_json")
        val HEARING_PROTECTION_JSON = stringPreferencesKey("hearing_protection_json")
        val EXPOSURE_STATS_JSON = stringPreferencesKey("hearing_exposure_stats_json")
        val APP_UPDATE_JSON = stringPreferencesKey("app_update_json")
        val TRANSITION_JSON = stringPreferencesKey("transition_settings_json")
        val AI_ASSISTANT_SETTINGS_JSON = stringPreferencesKey("ai_assistant_settings_json")
        val AI_USAGE_JSON = stringPreferencesKey("ai_usage_json")
        val UI_MEMORY_MODE = stringPreferencesKey("ui_memory_mode")
        val UI_MEMORY_TTL_HOURS = intPreferencesKey("ui_memory_ttl_hours")
        val APP_START_DESTINATION = stringPreferencesKey("app_start_destination")
        val SECTION_TRANSITION_MODE = stringPreferencesKey("section_transition_mode")
        val BACK_TO_EXIT_MODE = stringPreferencesKey("back_to_exit_mode")
        val BACK_TO_INITIAL_LIBRARY_TAB = booleanPreferencesKey("back_to_initial_library_tab")
        val SHOW_LICENSE_ON_FIRST_LAUNCH = booleanPreferencesKey("show_license_on_first_launch")
        val HAS_ACCEPTED_LICENSE = booleanPreferencesKey("has_accepted_license")
    }

    val settingsFlow: Flow<UserSettings> = context.zephyrDataStore.data.map { prefs ->
        val rawTabs = prefs[Keys.VISIBLE_TABS]
        val parsedTabs = if (rawTabs.isNullOrBlank()) {
            LibraryTab.defaultTabs()
        } else {
            rawTabs.split(",")
                .mapNotNull { LibraryTab.fromKey(it) }
                .distinct()
                .ifEmpty { LibraryTab.defaultTabs() }
        }

        val lyrics = LyricsSettings(
            presetName = prefs[Keys.LYRICS_PRESET_NAME] ?: "Pixel",
            fontSizeSp = (prefs[Keys.LYRICS_FONT_SIZE] ?: 22f).coerceIn(14f, 40f),
            fontOption = LyricsFontOption.fromKey(prefs[Keys.LYRICS_FONT_OPTION] ?: LyricsFontOption.APP.key),
            fontWeight = LyricsFontWeight.fromKey(prefs[Keys.LYRICS_FONT_WEIGHT] ?: LyricsFontWeight.BOLD.key),
            alignment = LyricsAlignment.fromKey(prefs[Keys.LYRICS_ALIGNMENT] ?: LyricsAlignment.CENTER.key)
                ?: LyricsAlignment.CENTER,
            lineSpacingDp = (prefs[Keys.LYRICS_LINE_SPACING] ?: 12).coerceIn(2, 28),
            colorSource = LyricsColorSource.fromKey(prefs[Keys.LYRICS_COLOR_SOURCE] ?: LyricsColorSource.ACCENT.key),
            activeColorHex = prefs[Keys.LYRICS_ACTIVE_COLOR] ?: "#00E5FF",
            activeWordColorHex = prefs[Keys.LYRICS_ACTIVE_WORD_COLOR] ?: "",
            sungWordColorHex = prefs[Keys.LYRICS_SUNG_WORD_COLOR] ?: "",
            inactiveColorHex = prefs[Keys.LYRICS_INACTIVE_COLOR] ?: "",
            pastColorHex = prefs[Keys.LYRICS_PAST_COLOR] ?: "",
            gradientEnabled = prefs[Keys.LYRICS_GRADIENT_ENABLED] ?: true,
            secondaryGradientHex = prefs[Keys.LYRICS_SECONDARY_GRADIENT] ?: "#7C4DFF",
            inactiveOpacity = (prefs[Keys.LYRICS_INACTIVE_OPACITY] ?: 0.50f).coerceIn(0.15f, 1.0f),
            inactiveBlurDp = (prefs[Keys.LYRICS_INACTIVE_BLUR] ?: 1.5f).coerceIn(0f, 12f),
            activeScale = (prefs[Keys.LYRICS_ACTIVE_SCALE] ?: 1.10f).coerceIn(1.0f, 1.4f),
            animationType = LyricsAnimationType.fromKey(
                prefs[Keys.LYRICS_ANIMATION_TYPE] ?: LyricsAnimationType.SMOOTH.key
            ) ?: LyricsAnimationType.SMOOTH,
            lineTransition = LyricsLineTransition.fromKey(
                prefs[Keys.LYRICS_LINE_TRANSITION] ?: LyricsLineTransition.APPLE_MUSIC.key
            ) ?: LyricsLineTransition.APPLE_MUSIC,
            wordByWordHighlight = prefs[Keys.LYRICS_WORD_HIGHLIGHT] ?: true,
            wordEffect = LyricsWordEffect.fromKey(
                prefs[Keys.LYRICS_WORD_EFFECT] ?: LyricsWordEffect.PROGRESSIVE_FILL.key
            ) ?: LyricsWordEffect.PROGRESSIVE_FILL,
            wordEffectIntensity = (prefs[Keys.LYRICS_WORD_EFFECT_INTENSITY] ?: 0.72f).coerceIn(0f, 1f),
            wordEffectDurationMs = (prefs[Keys.LYRICS_WORD_EFFECT_DURATION] ?: 260).coerceIn(120, 800),
            showTranslatedLyrics = prefs[Keys.LYRICS_SHOW_TRANSLATED] ?: true,
            backgroundMode = LyricsBackgroundMode.fromKey(
                prefs[Keys.LYRICS_BACKGROUND_MODE] ?: LyricsBackgroundMode.COVER_GRADIENT.key
            ) ?: LyricsBackgroundMode.COVER_GRADIENT,
            solidBackgroundHex = prefs[Keys.LYRICS_SOLID_BG_HEX] ?: "#111622",
            autoScroll = prefs[Keys.LYRICS_AUTO_SCROLL] ?: true,
            tapToSeek = prefs[Keys.LYRICS_TAP_TO_SEEK] ?: true,
            keepScreenOn = prefs[Keys.LYRICS_KEEP_SCREEN_ON] ?: true,
            smoothClockEnabled = prefs[Keys.LYRICS_SMOOTH_CLOCK] ?: true,
            scrollSpeed = prefs[Keys.LYRICS_SCROLL_SPEED]?.let { LyricsScrollSpeed.fromKey(it) }
                ?: LyricsScrollSpeed.NORMAL,
            staggerEnabled = prefs[Keys.LYRICS_STAGGER_ENABLED] ?: true,
            panelSize = prefs[Keys.LYRICS_PANEL_SIZE]?.let { LyricsPanelSize.fromKey(it) }
                ?: LyricsPanelSize.LARGE,
            wordOffsetMs = (prefs[Keys.LYRICS_WORD_OFFSET_MS] ?: 0).coerceIn(-300, 300)
        )

        val audioDsp = AudioDspSettings(
            outputEncodingPreference = OutputEncodingPreference.fromKey(
                prefs[Keys.DSP_OUTPUT_ENCODING] ?: OutputEncodingPreference.FLOAT_32.key
            ),
            decoderPreference = DecoderPreference.fromKey(
                prefs[Keys.DSP_DECODER_PREF] ?: DecoderPreference.AUTO.key
            ),
            replayGainEnabled = prefs[Keys.DSP_RG_ENABLED] ?: false,
            replayGainMode = ReplayGainMode.fromKey(prefs[Keys.DSP_RG_MODE] ?: ReplayGainMode.TRACK.key),
            replayGainPreampDb = (prefs[Keys.DSP_RG_PREAMP] ?: 0f).coerceIn(-12f, 12f),
            replayGainFallbackDb = (prefs[Keys.DSP_RG_FALLBACK] ?: 0f).coerceIn(-12f, 12f),
            replayGainPreventClipping = prefs[Keys.DSP_RG_PREVENT_CLIP] ?: true,
            normalizationEnabled = prefs[Keys.DSP_NORM_ENABLED] ?: false,
            normalizationTargetDb = (prefs[Keys.DSP_NORM_TARGET] ?: -14f).coerceIn(-24f, -6f),
            monoEnabled = prefs[Keys.DSP_MONO_ENABLED] ?: false,
            swapChannels = prefs[Keys.DSP_SWAP_CHANNELS] ?: false,
            invertPhaseLeft = prefs[Keys.DSP_INVERT_LEFT] ?: false,
            invertPhaseRight = prefs[Keys.DSP_INVERT_RIGHT] ?: false,
            crossfeedEnabled = prefs[Keys.DSP_CROSSFEED_ENABLED] ?: false,
            crossfeedPreset = CrossfeedPreset.fromKey(prefs[Keys.DSP_CROSSFEED_PRESET] ?: CrossfeedPreset.BAUER.key),
            crossfeedLevelPercent = (prefs[Keys.DSP_CROSSFEED_LEVEL] ?: 35).coerceIn(0, 100),
            compressorEnabled = prefs[Keys.DSP_COMP_ENABLED] ?: false,
            compressorThresholdDb = (prefs[Keys.DSP_COMP_THRESHOLD] ?: -18f).coerceIn(-36f, 0f),
            compressorRatio = (prefs[Keys.DSP_COMP_RATIO] ?: 3.0f).coerceIn(1.2f, 12f),
            compressorAttackMs = (prefs[Keys.DSP_COMP_ATTACK] ?: 12f).coerceIn(1f, 100f),
            compressorReleaseMs = (prefs[Keys.DSP_COMP_RELEASE] ?: 180f).coerceIn(30f, 1000f),
            compressorMakeupGainDb = (prefs[Keys.DSP_COMP_MAKEUP] ?: 3.0f).coerceIn(0f, 18f),
            ditherEnabled = prefs[Keys.DSP_DITHER_ENABLED] ?: false,
            ditherTargetBits = (prefs[Keys.DSP_DITHER_BITS] ?: 16).coerceIn(16, 24),
            ditherNoiseShaping = prefs[Keys.DSP_DITHER_SHAPING] ?: true,
            audioSafeModeEnabled = prefs[Keys.DSP_AUDIO_SAFE_MODE] ?: false
        )

        val notifSettings = NotificationCustomizationSettings(
            showSeekButtons = prefs[Keys.NOTIF_SHOW_SEEK] ?: true,
            showFavoriteButton = prefs[Keys.NOTIF_SHOW_FAV] ?: true,
            showShuffleButton = prefs[Keys.NOTIF_SHOW_SHUFFLE] ?: true,
            showFormatInSubtitle = prefs[Keys.NOTIF_SHOW_FORMAT] ?: true,
            colorized = prefs[Keys.NOTIF_COLORIZED] ?: true
        )

        val personalization = runCatching {
            prefs[Keys.PERSONALIZATION_JSON]?.let { CustomizationAndLabCodec.decodePersonalization(JSONObject(it)) }
        }.getOrNull() ?: PersonalizationSettings()

        val zephyrLab = runCatching {
            prefs[Keys.ZEPHYR_LAB_JSON]?.let { CustomizationAndLabCodec.decodeLab(JSONObject(it)) }
        }.getOrNull() ?: ZephyrLabSettings()

        val explorerRecents = CustomizationAndLabCodec.decodeRecents(prefs[Keys.EXPLORER_RECENTS_JSON])
        val terminalAliases = CustomizationAndLabCodec.decodeAliases(prefs[Keys.TERMINAL_ALIASES_JSON])
        val macros = MacroAndCommandCodec.decodeMacros(prefs[Keys.MACROS_JSON])
        val customCommands = MacroAndCommandCodec.decodeCustomCommands(prefs[Keys.CUSTOM_COMMANDS_JSON])
        val lastFm = runCatching {
            prefs[Keys.LASTFM_SETTINGS_JSON]?.let { LastFmSettingsCodec.decode(JSONObject(it)) }
        }.getOrNull() ?: LastFmSettings()
        val icons = runCatching {
            prefs[Keys.ICONS_JSON]?.let { IconSettingsCodec.decode(JSONObject(it)) }
        }.getOrNull() ?: IconCustomizationSettings()
        val fontStyle = FontStyle.fromKey(prefs[Keys.FONT_STYLE] ?: FontStyle.DEFAULT.key)
        val typography = prefs[Keys.TYPOGRAPHY_JSON]?.let { raw ->
            TypographySettingsCodec.decodeSettings(raw)
        } ?: TypographySystemSettings.fromLegacyFontStyle(fontStyle)

        val legacyAnimations = prefs[Keys.ANIMATIONS_ENABLED] ?: true
        val resolvedAnimationLevel = prefs[Keys.ANIMATION_LEVEL]?.let { AnimationLevel.fromKey(it) }
            ?: if (legacyAnimations) AnimationLevel.NORMAL else AnimationLevel.OFF
        val resolvedEffectsLevel = prefs[Keys.EFFECTS_LEVEL]?.let { EffectsLevel.fromKey(it) }
            ?: EffectsLevel.fromAnimationLevel(resolvedAnimationLevel)

        UserSettings(
            themeMode = AppThemeMode.fromKey(prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.key),
            accentMode = AccentMode.fromKey(prefs[Keys.ACCENT_MODE] ?: AccentMode.ALBUM.key),
            customAccentHex = prefs[Keys.CUSTOM_ACCENT_HEX] ?: "#00E5FF",
            coverSize = CoverSize.fromKey(prefs[Keys.COVER_SIZE] ?: CoverSize.MEDIUM.key),
            detailCoverStyle = DetailCoverStyle.fromKey(prefs[Keys.DETAIL_COVER_STYLE] ?: DetailCoverStyle.LARGE.key),
            showQualityBadges = prefs[Keys.SHOW_QUALITY_BADGES] ?: true,
            showBottomNavBar = prefs[Keys.SHOW_BOTTOM_NAV_BAR] ?: false,
            pinnedLibraryToolbarActions = LibraryToolbarAction.decodeList(prefs[Keys.PINNED_LIBRARY_TOOLBAR_ACTIONS]),
            alphaIndexMode = AlphaIndexMode.fromKey(prefs[Keys.ALPHA_INDEX_MODE]) ?: AlphaIndexMode.AUTO,
            viewMode = ViewMode.fromKey(prefs[Keys.VIEW_MODE] ?: ViewMode.LIST.key),
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: 2).coerceIn(2, 4),
            uiDensity = UiDensity.fromKey(prefs[Keys.UI_DENSITY] ?: UiDensity.COMFORTABLE.key),
            fontStyle = fontStyle,
            animationsEnabled = resolvedAnimationLevel != AnimationLevel.OFF,
            animationLevel = resolvedAnimationLevel,
            effectsLevel = resolvedEffectsLevel,
            hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
            onlineLyricsSearchEnabled = prefs[Keys.ONLINE_LYRICS_SEARCH_ENABLED] ?: false,
            onlineLyricsMode = OnlineLyricsMode.fromKey(prefs[Keys.ONLINE_LYRICS_MODE]) ?: OnlineLyricsMode.MANUAL,
            onlineLyricsWifiOnly = prefs[Keys.ONLINE_LYRICS_WIFI_ONLY] ?: false,
            playerStyle = PlayerStyle.fromKey(prefs[Keys.PLAYER_STYLE] ?: PlayerStyle.MODERN.key),
            cornerStyle = CornerStyle.fromKey(prefs[Keys.CORNER_STYLE] ?: CornerStyle.ROUNDED.key),
            glassStyle = GlassStyle.fromKey(prefs[Keys.GLASS_STYLE]) ?: GlassStyle.NORMAL,
            thinkingOrbsMode = ThinkingOrbsMode.fromKey(prefs[Keys.THINKING_ORBS_MODE]) ?: ThinkingOrbsMode.NORMAL,
            thinkingOrbsModeExplicitlySet = prefs[Keys.THINKING_ORBS_MODE_EXPLICIT] ?: false,
            visibleTabs = parsedTabs,
            crossfadeSeconds = (prefs[Keys.CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
            gaplessEnabled = prefs[Keys.GAPLESS_ENABLED] ?: true,
            autoScanOnLaunch = prefs[Keys.AUTO_SCAN_ON_LAUNCH] ?: true,
            showVisualizer = prefs[Keys.SHOW_VISUALIZER] ?: true,
            visualizerMasterEnabled = prefs[Keys.VISUALIZER_MASTER_ENABLED] ?: run {
                val legacyShow = prefs[Keys.SHOW_VISUALIZER] ?: true
                val legacyCavaOn = personalization.cava.enabledInPlayer || personalization.cava.useAsPlayerBackground
                legacyShow || legacyCavaOn
            },
            visualizerQuality = VisualizerQuality.fromKey(prefs[Keys.VISUALIZER_QUALITY]) ?: VisualizerQuality.MEDIUM,
            startupScriptName = prefs[Keys.STARTUP_SCRIPT_NAME] ?: "startup.zx",
            lyrics = lyrics,
            customLyricsPresets = LyricsPresetCodec.decodePresets(prefs[Keys.LYRICS_CUSTOM_PRESETS_JSON]),
            lyricsSongOffsets = LyricsPresetCodec.decodeOffsets(prefs[Keys.LYRICS_SONG_OFFSETS_JSON]),
            lyricsOutputLatenciesMs = LyricsOutputLatencyCodec.decode(prefs[Keys.LYRICS_OUTPUT_LATENCIES_JSON]),
            audioDsp = audioDsp,
            deviceProfilesAutoSwitch = prefs[Keys.DEVICE_PROFILES_AUTO_SWITCH] ?: true,
            deviceProfiles = DeviceAudioProfileCodec.decodeMap(prefs[Keys.DEVICE_PROFILES_JSON]),
            notificationSettings = notifSettings,
            personalization = personalization,
            zephyrLab = zephyrLab,
            explorerRecents = explorerRecents,
            terminalAliases = terminalAliases,
            macros = macros,
            customCommands = customCommands,
            lastFm = lastFm,
            icons = icons,
            typography = typography,
            lyricsProviderPrefs = LyricsProviderCodec.decode(prefs[Keys.LYRICS_PROVIDERS_JSON]),
            ratingSettings = RatingSettingsCodec.decode(prefs[Keys.RATING_SETTINGS_JSON]),
            onlineRatingSettings = com.example.model.OnlineRatingSettingsCodec.decode(prefs[Keys.ONLINE_RATING_SETTINGS_JSON]),
            castSettings = com.example.model.CastSettingsCodec.decode(prefs[Keys.CAST_SETTINGS_JSON]),
            hearingProtection = HearingProtectionCodec.decodeSettings(prefs[Keys.HEARING_PROTECTION_JSON]),
            appUpdate = AppUpdateSettingsCodec.decode(prefs[Keys.APP_UPDATE_JSON]),
            transition = com.example.model.TransitionSettingsCodec.decode(prefs[Keys.TRANSITION_JSON]),
            aiAssistant = AiAssistantSettingsCodec.decode(prefs[Keys.AI_ASSISTANT_SETTINGS_JSON]),
            uiMemoryMode = UiMemoryMode.fromKey(prefs[Keys.UI_MEMORY_MODE]) ?: UiMemoryMode.ALWAYS,
            uiMemoryTtlHours = (prefs[Keys.UI_MEMORY_TTL_HOURS] ?: UiMemoryTtl.TWENTY_FOUR_HOURS.hours).coerceAtLeast(0),
            appStartDestination = AppStartDestination.fromKey(prefs[Keys.APP_START_DESTINATION]) ?: AppStartDestination.RESUME,
            sectionTransitionMode = SectionTransitionMode.fromKey(prefs[Keys.SECTION_TRANSITION_MODE])
                ?: SectionTransitionMode.CROSSFADE,
            backToExitMode = BackToExitMode.fromKey(prefs[Keys.BACK_TO_EXIT_MODE])
                ?: BackToExitMode.DOUBLE_TAP,
            backToInitialLibraryTab = prefs[Keys.BACK_TO_INITIAL_LIBRARY_TAB] ?: false,
            showLicenseOnFirstLaunch = prefs[Keys.SHOW_LICENSE_ON_FIRST_LAUNCH] ?: false,
            hasAcceptedLicense = prefs[Keys.HAS_ACCEPTED_LICENSE] ?: false,
            artworkMemoryCacheMode = com.example.model.ArtworkMemoryCacheMode.fromKey(prefs[Keys.ARTWORK_MEMORY_CACHE_MODE])
                ?: com.example.model.ArtworkMemoryCacheMode.NORMAL,
            artworkDiskCacheMb = (prefs[Keys.ARTWORK_DISK_CACHE_MB] ?: 100).coerceIn(20, 1024),
            textFallbackEncoding = (com.example.text.TextFallbackEncoding.fromKey(prefs[Keys.TEXT_FALLBACK_ENCODING])
                ?: com.example.text.TextFallbackEncoding.AUTO).also {
                com.example.text.TextEncodingFixer.activeFallbackEncoding = it
            },
            id3WriteVersion = com.example.text.Id3WriteVersion.fromKey(prefs[Keys.ID3_WRITE_VERSION])
                ?: com.example.text.Id3WriteVersion.V2_3_UTF16,
            tagTextReviewPending = prefs[Keys.TAG_TEXT_REVIEW_PENDING] ?: true,
            artistSettings = decodeArtistSettings(prefs[Keys.ARTIST_SETTINGS_JSON]).also {
                ArtistParser.activeSettings = it
            },
            epSettings = decodeEpSettings(prefs[Keys.EP_SETTINGS_JSON]),
            launcherIconVariant = prefs[Keys.LAUNCHER_ICON_VARIANT] ?: "dark"
        )
    }

    val aiUsageFlow: Flow<AiUsageStats> = context.zephyrDataStore.data.map { prefs ->
        AiUsageStatsCodec.decode(prefs[Keys.AI_USAGE_JSON])
    }

    val exposureStatsFlow: Flow<ExposureStatsState> = context.zephyrDataStore.data.map { prefs ->
        HearingProtectionCodec.decodeExposureStats(prefs[Keys.EXPOSURE_STATS_JSON])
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
        val frozenOffsets = decodeAdaptiveOffsets(prefs[Keys.EQ_ADAPTIVE_FROZEN_OFFSETS])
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
            autoEqPerTrack = prefs[Keys.EQ_AUTO_PER_TRACK] ?: false,
            adaptive = AdaptiveEqSettings(
                enabled = prefs[Keys.EQ_ADAPTIVE_ENABLED] ?: false,
                intensityPercent = (prefs[Keys.EQ_ADAPTIVE_INTENSITY] ?: 60).coerceIn(0, 100),
                speed = AdaptiveEqSpeed.fromKey(prefs[Keys.EQ_ADAPTIVE_SPEED]) ?: AdaptiveEqSpeed.MEDIUM,
                mode = AdaptiveEqMode.fromKey(prefs[Keys.EQ_ADAPTIVE_MODE]) ?: AdaptiveEqMode.BOTH,
                frozen = prefs[Keys.EQ_ADAPTIVE_FROZEN] ?: false,
                frozenOffsetsDb = frozenOffsets
            )
        )
    }

    suspend fun getCurrentSettings(): UserSettings = settingsFlow.first()

    suspend fun getCurrentEqState(): EqState = eqStateFlow.first()

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.zephyrDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setLauncherIconVariant(variantKey: String) {
        context.zephyrDataStore.edit { it[Keys.LAUNCHER_ICON_VARIANT] = variantKey }
    }

    suspend fun setAccentMode(mode: AccentMode) {
        context.zephyrDataStore.edit { it[Keys.ACCENT_MODE] = mode.key }
    }

    suspend fun setCustomAccentHex(hex: String) {
        val normalized = normalizeHex(hex)
        context.zephyrDataStore.edit {
            it[Keys.CUSTOM_ACCENT_HEX] = normalized
            it[Keys.ACCENT_MODE] = AccentMode.CUSTOM.key
        }
    }

    suspend fun setCoverSize(size: CoverSize) {
        context.zephyrDataStore.edit { it[Keys.COVER_SIZE] = size.key }
    }

    suspend fun setDetailCoverStyle(style: DetailCoverStyle) {
        context.zephyrDataStore.edit { it[Keys.DETAIL_COVER_STYLE] = style.key }
    }

    suspend fun setShowQualityBadges(show: Boolean) {
        context.zephyrDataStore.edit { it[Keys.SHOW_QUALITY_BADGES] = show }
    }

    suspend fun setShowBottomNavBar(show: Boolean) {
        context.zephyrDataStore.edit { it[Keys.SHOW_BOTTOM_NAV_BAR] = show }
    }

    suspend fun setPinnedLibraryToolbarActions(actions: List<LibraryToolbarAction>) {
        context.zephyrDataStore.edit {
            it[Keys.PINNED_LIBRARY_TOOLBAR_ACTIONS] = LibraryToolbarAction.encodeList(actions)
        }
    }

    suspend fun togglePinnedLibraryToolbarAction(action: LibraryToolbarAction) {
        context.zephyrDataStore.edit { prefs ->
            val current = LibraryToolbarAction.decodeList(prefs[Keys.PINNED_LIBRARY_TOOLBAR_ACTIONS])
            val next = if (action in current) {
                current - action
            } else {
                (current + action).takeLast(LibraryToolbarAction.MAX_PINNED)
            }
            prefs[Keys.PINNED_LIBRARY_TOOLBAR_ACTIONS] = LibraryToolbarAction.encodeList(next)
        }
    }

    suspend fun resetPinnedLibraryToolbarActions() {
        context.zephyrDataStore.edit {
            it[Keys.PINNED_LIBRARY_TOOLBAR_ACTIONS] = ""
        }
    }

    suspend fun setThinkingOrbsMode(mode: ThinkingOrbsMode) {
        withContext(Dispatchers.IO) {
            context.zephyrDataStore.edit {
                it[Keys.THINKING_ORBS_MODE] = mode.key
                it[Keys.THINKING_ORBS_MODE_EXPLICIT] = true
            }
        }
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
        val currentTypo = getCurrentSettings().typography
        val legacyFontId = com.example.model.BuiltInFontCatalog.resolveLegacyFontId(fontStyle)
        val updatedTypo = currentTypo.copy(
            useSameForAll = true,
            allStyle = currentTypo.allStyle.copy(
                fontId = legacyFontId,
                fontName = fontStyle.label
            ),
            activePresetName = fontStyle.label
        )
        context.zephyrDataStore.edit {
            it[Keys.FONT_STYLE] = fontStyle.key
            it[Keys.TYPOGRAPHY_JSON] = TypographySettingsCodec.encodeSettings(updatedTypo)
        }
    }

    suspend fun updateTypographySettings(transform: (TypographySystemSettings) -> TypographySystemSettings) {
        val next = transform(getCurrentSettings().typography)
        val compatStyle = com.example.model.BuiltInFontCatalog.resolveLegacyFontStyle(next.allStyle.fontId)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.TYPOGRAPHY_JSON] = TypographySettingsCodec.encodeSettings(next)
            prefs[Keys.FONT_STYLE] = compatStyle.key
        }
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        val level = if (enabled) AnimationLevel.NORMAL else AnimationLevel.OFF
        val fx = EffectsLevel.fromAnimationLevel(level)
        context.zephyrDataStore.edit {
            it[Keys.ANIMATIONS_ENABLED] = enabled
            it[Keys.ANIMATION_LEVEL] = level.key
            it[Keys.EFFECTS_LEVEL] = fx.key
        }
    }

    suspend fun setAnimationLevel(level: AnimationLevel) {
        val fx = EffectsLevel.fromAnimationLevel(level)
        context.zephyrDataStore.edit {
            it[Keys.ANIMATION_LEVEL] = level.key
            it[Keys.ANIMATIONS_ENABLED] = level != AnimationLevel.OFF
            it[Keys.EFFECTS_LEVEL] = fx.key
        }
    }

    suspend fun setEffectsLevel(level: EffectsLevel) {
        val anim = level.toAnimationLevel()
        context.zephyrDataStore.edit {
            it[Keys.EFFECTS_LEVEL] = level.key
            it[Keys.ANIMATION_LEVEL] = anim.key
            it[Keys.ANIMATIONS_ENABLED] = anim != AnimationLevel.OFF
        }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setOnlineLyricsSearchEnabled(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.ONLINE_LYRICS_SEARCH_ENABLED] = enabled }
    }

    suspend fun setOnlineLyricsMode(mode: OnlineLyricsMode) {
        context.zephyrDataStore.edit { it[Keys.ONLINE_LYRICS_MODE] = mode.key }
    }

    suspend fun setOnlineLyricsWifiOnly(wifiOnly: Boolean) {
        context.zephyrDataStore.edit { it[Keys.ONLINE_LYRICS_WIFI_ONLY] = wifiOnly }
    }

    suspend fun setPlayerStyle(style: PlayerStyle) {
        context.zephyrDataStore.edit { it[Keys.PLAYER_STYLE] = style.key }
    }

    suspend fun setCornerStyle(style: CornerStyle) {
        context.zephyrDataStore.edit { it[Keys.CORNER_STYLE] = style.key }
    }

    suspend fun setGlassStyle(style: GlassStyle) {
        context.zephyrDataStore.edit { it[Keys.GLASS_STYLE] = style.key }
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

    suspend fun getLastRescanAppVersion(): Int =
        context.zephyrDataStore.data.map { it[Keys.LAST_RESCAN_APP_VERSION] ?: -1 }.first()

    suspend fun setLastRescanAppVersion(versionCode: Int) {
        context.zephyrDataStore.edit { it[Keys.LAST_RESCAN_APP_VERSION] = versionCode }
    }

    suspend fun setAlphaIndexMode(mode: AlphaIndexMode) {
        context.zephyrDataStore.edit { it[Keys.ALPHA_INDEX_MODE] = mode.key }
    }

    suspend fun setArtworkMemoryCacheMode(mode: com.example.model.ArtworkMemoryCacheMode) {
        context.zephyrDataStore.edit { it[Keys.ARTWORK_MEMORY_CACHE_MODE] = mode.key }
    }

    suspend fun setArtworkDiskCacheMb(maxMb: Int) {
        context.zephyrDataStore.edit { it[Keys.ARTWORK_DISK_CACHE_MB] = maxMb.coerceIn(20, 1024) }
    }

    suspend fun setTextFallbackEncoding(encoding: com.example.text.TextFallbackEncoding) {
        com.example.text.TextEncodingFixer.activeFallbackEncoding = encoding
        context.zephyrDataStore.edit { it[Keys.TEXT_FALLBACK_ENCODING] = encoding.key }
    }

    suspend fun setId3WriteVersion(version: com.example.text.Id3WriteVersion) {
        context.zephyrDataStore.edit { it[Keys.ID3_WRITE_VERSION] = version.key }
    }

    suspend fun setTagTextReviewPending(pending: Boolean) {
        context.zephyrDataStore.edit { it[Keys.TAG_TEXT_REVIEW_PENDING] = pending }
    }

    suspend fun setShowVisualizer(enabled: Boolean) {
        context.zephyrDataStore.edit {
            it[Keys.SHOW_VISUALIZER] = enabled
            if (enabled) {
                it[Keys.VISUALIZER_MASTER_ENABLED] = true
            }
        }
    }

    suspend fun setVisualizerMasterEnabled(enabled: Boolean) {
        context.zephyrDataStore.edit {
            it[Keys.VISUALIZER_MASTER_ENABLED] = enabled
            if (!enabled) {
                it[Keys.SHOW_VISUALIZER] = false
            } else {
                it[Keys.SHOW_VISUALIZER] = true
            }
        }
    }

    suspend fun setVisualizerQuality(quality: VisualizerQuality) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.VISUALIZER_QUALITY] = quality.key
            val currentPers = runCatching {
                prefs[Keys.PERSONALIZATION_JSON]?.let { CustomizationAndLabCodec.decodePersonalization(JSONObject(it)) }
            }.getOrNull() ?: PersonalizationSettings()
            val updated = currentPers.copy(cava = currentPers.cava.copy(barCount = quality.defaultBarCount))
            prefs[Keys.PERSONALIZATION_JSON] = CustomizationAndLabCodec.encodePersonalization(updated).toString()
        }
    }

    suspend fun setStartupScriptName(name: String) {
        context.zephyrDataStore.edit { it[Keys.STARTUP_SCRIPT_NAME] = name }
    }

    // ==========================================
    // Métodos de personalización de Letras (.lrc)
    // ==========================================

    suspend fun setLyricsFontSize(sizeSp: Float) = updateLyricsVisual {
        it.copy(fontSizeSp = sizeSp.coerceIn(14f, 40f), presetName = "Personalizado")
    }

    suspend fun setLyricsFontOption(option: LyricsFontOption) = updateLyricsVisual {
        it.copy(fontOption = option, presetName = "Personalizado")
    }

    suspend fun setLyricsFontWeight(weight: LyricsFontWeight) = updateLyricsVisual {
        it.copy(fontWeight = weight, presetName = "Personalizado")
    }

    suspend fun setLyricsAlignment(alignment: LyricsAlignment) = updateLyricsVisual {
        it.copy(alignment = alignment, presetName = "Personalizado")
    }

    suspend fun setLyricsLineSpacing(spacingDp: Int) = updateLyricsVisual {
        it.copy(lineSpacingDp = spacingDp.coerceIn(2, 28), presetName = "Personalizado")
    }

    suspend fun setLyricsColorSource(source: LyricsColorSource) = updateLyricsVisual {
        it.copy(colorSource = source, presetName = "Personalizado")
    }

    suspend fun setLyricsActiveColorHex(hex: String) = updateLyricsVisual {
        it.copy(
            colorSource = LyricsColorSource.CUSTOM,
            activeColorHex = normalizeHex(hex),
            presetName = "Personalizado"
        )
    }

    suspend fun setLyricsInactiveColorHex(hexOrAuto: String) = updateLyricsVisual {
        val cleaned = if (hexOrAuto.isBlank() || hexOrAuto.equals("auto", true)) "" else normalizeHex(hexOrAuto)
        it.copy(inactiveColorHex = cleaned, presetName = "Personalizado")
    }

    suspend fun setLyricsPastColorHex(hexOrAuto: String) = updateLyricsVisual {
        val cleaned = if (hexOrAuto.isBlank() || hexOrAuto.equals("auto", true)) "" else normalizeHex(hexOrAuto)
        it.copy(pastColorHex = cleaned, presetName = "Personalizado")
    }

    suspend fun setLyricsInactiveOpacity(opacity: Float) = updateLyricsVisual {
        it.copy(inactiveOpacity = opacity.coerceIn(0.15f, 1.0f), presetName = "Personalizado")
    }

    suspend fun setLyricsInactiveBlur(blurDp: Float) = updateLyricsVisual {
        it.copy(inactiveBlurDp = blurDp.coerceIn(0f, 12f), presetName = "Personalizado")
    }

    suspend fun setLyricsActiveScale(scale: Float) = updateLyricsVisual {
        it.copy(activeScale = scale.coerceIn(1.0f, 1.4f), presetName = "Personalizado")
    }

    suspend fun setLyricsActiveWordColorHex(hexOrAuto: String) = updateLyricsVisual {
        val cleaned = if (hexOrAuto.isBlank() || hexOrAuto.equals("auto", true)) "" else normalizeHex(hexOrAuto)
        it.copy(activeWordColorHex = cleaned, presetName = "Personalizado")
    }

    suspend fun setLyricsSungWordColorHex(hexOrAuto: String) = updateLyricsVisual {
        val cleaned = if (hexOrAuto.isBlank() || hexOrAuto.equals("auto", true)) "" else normalizeHex(hexOrAuto)
        it.copy(sungWordColorHex = cleaned, presetName = "Personalizado")
    }

    suspend fun setLyricsGradientEnabled(enabled: Boolean) = updateLyricsVisual {
        it.copy(gradientEnabled = enabled, presetName = "Personalizado")
    }

    suspend fun setLyricsSecondaryGradientHex(hex: String) = updateLyricsVisual {
        it.copy(secondaryGradientHex = normalizeHex(hex), presetName = "Personalizado")
    }

    suspend fun setLyricsAnimationType(type: LyricsAnimationType) = updateLyricsVisual {
        it.copy(animationType = type, presetName = "Personalizado")
    }

    suspend fun setLyricsLineTransition(transition: LyricsLineTransition) = updateLyricsVisual {
        it.copy(
            lineTransition = transition,
            animationType = transition.toLegacyAnimationType(),
            presetName = "Personalizado"
        )
    }

    suspend fun setLyricsWordByWordHighlight(enabled: Boolean) = updateLyricsVisual {
        it.copy(wordByWordHighlight = enabled, presetName = "Personalizado")
    }

    suspend fun setLyricsWordEffect(effect: LyricsWordEffect) = updateLyricsVisual {
        it.copy(wordEffect = effect, presetName = "Personalizado")
    }

    suspend fun setLyricsWordEffectIntensity(intensity: Float) = updateLyricsVisual {
        it.copy(wordEffectIntensity = intensity.coerceIn(0f, 1f), presetName = "Personalizado")
    }

    suspend fun setLyricsWordEffectDurationMs(durationMs: Int) = updateLyricsVisual {
        it.copy(wordEffectDurationMs = durationMs.coerceIn(120, 800), presetName = "Personalizado")
    }

    suspend fun setLyricsShowTranslated(enabled: Boolean) = updateLyricsVisual {
        it.copy(showTranslatedLyrics = enabled)
    }

    suspend fun setLyricsBackgroundMode(mode: LyricsBackgroundMode) = updateLyricsVisual {
        it.copy(backgroundMode = mode, presetName = "Personalizado")
    }

    suspend fun setLyricsSolidBackgroundHex(hex: String) = updateLyricsVisual {
        it.copy(
            backgroundMode = LyricsBackgroundMode.SOLID_COLOR,
            solidBackgroundHex = normalizeHex(hex),
            presetName = "Personalizado"
        )
    }

    suspend fun setLyricsAutoScroll(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.LYRICS_AUTO_SCROLL] = enabled }
    }

    suspend fun setLyricsTapToSeek(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.LYRICS_TAP_TO_SEEK] = enabled }
    }

    suspend fun setLyricsKeepScreenOn(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.LYRICS_KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setLyricsSmoothClockEnabled(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.LYRICS_SMOOTH_CLOCK] = enabled }
    }

    suspend fun setLyricsScrollSpeed(speed: LyricsScrollSpeed) {
        context.zephyrDataStore.edit { it[Keys.LYRICS_SCROLL_SPEED] = speed.key }
    }

    suspend fun setLyricsStaggerEnabled(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.LYRICS_STAGGER_ENABLED] = enabled }
    }

    suspend fun setLyricsPanelSize(panelSize: LyricsPanelSize) {
        context.zephyrDataStore.edit { it[Keys.LYRICS_PANEL_SIZE] = panelSize.key }
    }

    suspend fun setLyricsWordOffsetMs(offsetMs: Int) {
        val clamped = offsetMs.coerceIn(-300, 300)
        context.zephyrDataStore.edit { it[Keys.LYRICS_WORD_OFFSET_MS] = clamped }
    }

    suspend fun applyLyricsPreset(preset: LyricsPreset) {
        val current = getCurrentSettings().lyrics
        val merged = preset.settings.copy(
            presetName = preset.name,
            autoScroll = current.autoScroll,
            tapToSeek = current.tapToSeek,
            keepScreenOn = current.keepScreenOn,
            smoothClockEnabled = current.smoothClockEnabled,
            scrollSpeed = current.scrollSpeed,
            staggerEnabled = current.staggerEnabled,
            panelSize = current.panelSize,
            wordOffsetMs = current.wordOffsetMs
        )
        writeLyricsSettings(merged)
    }

    suspend fun applyLyricsPresetByName(name: String): LyricsPreset? {
        val clean = name.trim()
        val allPresets = DefaultLyricsPresets.builtInPresets + getCurrentSettings().customLyricsPresets
        val match = allPresets.find { it.name.equals(clean, ignoreCase = true) } ?: return null
        applyLyricsPreset(match)
        return match
    }

    suspend fun saveCustomLyricsPreset(name: String): LyricsPreset? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        if (DefaultLyricsPresets.builtInPresets.any { it.name.equals(clean, ignoreCase = true) }) {
            return null
        }
        val current = getCurrentSettings()
        val updatedSettings = current.lyrics.copy(presetName = clean)
        val newPreset = LyricsPreset(name = clean, isBuiltIn = false, settings = updatedSettings)
        val nextList = current.customLyricsPresets
            .filterNot { it.name.equals(clean, ignoreCase = true) } + newPreset
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.LYRICS_CUSTOM_PRESETS_JSON] = LyricsPresetCodec.encodePresets(nextList)
            prefs[Keys.LYRICS_PRESET_NAME] = clean
        }
        return newPreset
    }

    suspend fun deleteCustomLyricsPreset(name: String): Boolean {
        val clean = name.trim()
        val current = getCurrentSettings()
        val nextList = current.customLyricsPresets.filterNot { it.name.equals(clean, ignoreCase = true) }
        if (nextList.size == current.customLyricsPresets.size) return false
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.LYRICS_CUSTOM_PRESETS_JSON] = LyricsPresetCodec.encodePresets(nextList)
            if (current.lyrics.presetName.equals(clean, ignoreCase = true)) {
                prefs[Keys.LYRICS_PRESET_NAME] = "Personalizado"
            }
        }
        return true
    }

    suspend fun setSongLyricsOffset(songUri: String, offsetMs: Long) {
        if (songUri.isBlank()) return
        val clamped = offsetMs.coerceIn(-30_000L, 30_000L)
        val currentMap = getCurrentSettings().lyricsSongOffsets.toMutableMap()
        if (clamped == 0L) {
            currentMap.remove(songUri)
        } else {
            currentMap[songUri] = clamped
        }
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.LYRICS_SONG_OFFSETS_JSON] = LyricsPresetCodec.encodeOffsets(currentMap)
        }
    }

    suspend fun adjustSongLyricsOffset(songUri: String, deltaMs: Long): Long {
        val currentOffset = getCurrentSettings().lyricsSongOffsets[songUri] ?: 0L
        val nextOffset = (currentOffset + deltaMs).coerceIn(-30_000L, 30_000L)
        setSongLyricsOffset(songUri, nextOffset)
        return nextOffset
    }

    suspend fun setLyricsOutputLatency(deviceType: AudioOutputDeviceType, latencyMs: Long) {
        val clamped = LyricsOutputLatencyCodec.clamp(latencyMs)
        val currentMap = getCurrentSettings().lyricsOutputLatenciesMs.toMutableMap()
        if (clamped == 0L) {
            currentMap.remove(deviceType)
        } else {
            currentMap[deviceType] = clamped
        }
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.LYRICS_OUTPUT_LATENCIES_JSON] = LyricsOutputLatencyCodec.encode(currentMap)
        }
    }

    suspend fun resetLyricsOutputLatency(deviceType: AudioOutputDeviceType? = null) {
        if (deviceType == null) {
            context.zephyrDataStore.edit { prefs ->
                prefs[Keys.LYRICS_OUTPUT_LATENCIES_JSON] = "{}"
            }
        } else {
            setLyricsOutputLatency(deviceType, 0L)
        }
    }

    suspend fun setPerformanceMode(mode: PerformanceMode) {
        updateZephyrLab { it.copy(performanceMode = mode) }
    }

    suspend fun setPerfMonitorEnabled(enabled: Boolean) {
        updateZephyrLab { it.copy(perfMonitorEnabled = enabled) }
    }

    suspend fun setDebugInsetsOverlayEnabled(enabled: Boolean) {
        updateZephyrLab { it.copy(debugInsetsOverlayEnabled = enabled) }
    }

    suspend fun resetLyricsSettings() {
        writeLyricsSettings(LyricsSettings())
    }

    private suspend fun updateLyricsVisual(transform: (LyricsSettings) -> LyricsSettings) {
        val updated = transform(getCurrentSettings().lyrics)
        writeLyricsSettings(updated)
    }

    private suspend fun writeLyricsSettings(s: LyricsSettings) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.LYRICS_PRESET_NAME] = s.presetName
            prefs[Keys.LYRICS_FONT_SIZE] = s.fontSizeSp.coerceIn(14f, 40f)
            prefs[Keys.LYRICS_FONT_OPTION] = s.fontOption.key
            prefs[Keys.LYRICS_FONT_WEIGHT] = s.fontWeight.key
            prefs[Keys.LYRICS_ALIGNMENT] = s.alignment.key
            prefs[Keys.LYRICS_LINE_SPACING] = s.lineSpacingDp.coerceIn(2, 28)
            prefs[Keys.LYRICS_COLOR_SOURCE] = s.colorSource.key
            prefs[Keys.LYRICS_ACTIVE_COLOR] = s.activeColorHex
            prefs[Keys.LYRICS_ACTIVE_WORD_COLOR] = s.activeWordColorHex
            prefs[Keys.LYRICS_SUNG_WORD_COLOR] = s.sungWordColorHex
            prefs[Keys.LYRICS_INACTIVE_COLOR] = s.inactiveColorHex
            prefs[Keys.LYRICS_PAST_COLOR] = s.pastColorHex
            prefs[Keys.LYRICS_GRADIENT_ENABLED] = s.gradientEnabled
            prefs[Keys.LYRICS_SECONDARY_GRADIENT] = s.secondaryGradientHex
            prefs[Keys.LYRICS_INACTIVE_OPACITY] = s.inactiveOpacity.coerceIn(0.15f, 1.0f)
            prefs[Keys.LYRICS_INACTIVE_BLUR] = s.inactiveBlurDp.coerceIn(0f, 12f)
            prefs[Keys.LYRICS_ACTIVE_SCALE] = s.activeScale.coerceIn(1.0f, 1.4f)
            prefs[Keys.LYRICS_ANIMATION_TYPE] = s.animationType.key
            prefs[Keys.LYRICS_LINE_TRANSITION] = s.lineTransition.key
            prefs[Keys.LYRICS_WORD_HIGHLIGHT] = s.wordByWordHighlight
            prefs[Keys.LYRICS_WORD_EFFECT] = s.wordEffect.key
            prefs[Keys.LYRICS_WORD_EFFECT_INTENSITY] = s.wordEffectIntensity.coerceIn(0f, 1f)
            prefs[Keys.LYRICS_WORD_EFFECT_DURATION] = s.wordEffectDurationMs.coerceIn(120, 800)
            prefs[Keys.LYRICS_SHOW_TRANSLATED] = s.showTranslatedLyrics
            prefs[Keys.LYRICS_BACKGROUND_MODE] = s.backgroundMode.key
            prefs[Keys.LYRICS_SOLID_BG_HEX] = s.solidBackgroundHex
            prefs[Keys.LYRICS_AUTO_SCROLL] = s.autoScroll
            prefs[Keys.LYRICS_TAP_TO_SEEK] = s.tapToSeek
            prefs[Keys.LYRICS_KEEP_SCREEN_ON] = s.keepScreenOn
            prefs[Keys.LYRICS_SMOOTH_CLOCK] = s.smoothClockEnabled
            prefs[Keys.LYRICS_SCROLL_SPEED] = s.scrollSpeed.key
            prefs[Keys.LYRICS_STAGGER_ENABLED] = s.staggerEnabled
            prefs[Keys.LYRICS_PANEL_SIZE] = s.panelSize.key
            prefs[Keys.LYRICS_WORD_OFFSET_MS] = s.wordOffsetMs.coerceIn(-300, 300)
        }
    }

    private fun normalizeHex(hex: String): String {
        val trimmed = hex.trim()
        return if (trimmed.startsWith("#")) trimmed.uppercase() else "#${trimmed.uppercase()}"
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
            prefs[Keys.EQ_ADAPTIVE_ENABLED] = state.adaptive.enabled
            prefs[Keys.EQ_ADAPTIVE_INTENSITY] = state.adaptive.intensityPercent.coerceIn(0, 100)
            prefs[Keys.EQ_ADAPTIVE_SPEED] = state.adaptive.speed.key
            prefs[Keys.EQ_ADAPTIVE_MODE] = state.adaptive.mode.key
            prefs[Keys.EQ_ADAPTIVE_FROZEN] = state.adaptive.frozen
            prefs[Keys.EQ_ADAPTIVE_FROZEN_OFFSETS] = encodeAdaptiveOffsets(state.adaptive.frozenOffsetsDb)
        }
    }

    private fun encodeAdaptiveOffsets(offsets: List<Float>): String {
        val arr = JSONArray()
        for (i in 0 until 5) {
            arr.put(offsets.getOrElse(i) { 0f }.coerceIn(-6f, 6f).toDouble())
        }
        return arr.toString()
    }

    private fun decodeAdaptiveOffsets(raw: String?): List<Float> {
        if (raw.isNullOrBlank()) return listOf(0f, 0f, 0f, 0f, 0f)
        return runCatching {
            val arr = JSONArray(raw)
            List(5) { idx ->
                arr.optDouble(idx, 0.0).toFloat().coerceIn(-6f, 6f)
            }
        }.getOrElse { listOf(0f, 0f, 0f, 0f, 0f) }
    }

    suspend fun savePlaybackSession(snapshot: PlaybackSessionSnapshot) {
        val arr = JSONArray()
        snapshot.queueUris.take(2000).forEach { arr.put(it) }
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.SESSION_QUEUE_URIS_JSON] = arr.toString()
            prefs[Keys.SESSION_CURRENT_INDEX] = snapshot.currentIndex
            prefs[Keys.SESSION_POSITION_MS] = snapshot.positionMs.coerceAtLeast(0L)
            prefs[Keys.SESSION_SHUFFLE] = snapshot.shuffleEnabled
            prefs[Keys.SESSION_REPEAT] = snapshot.repeatMode.name
            prefs[Keys.SESSION_SAVED_AT] = snapshot.savedAt
        }
    }

    suspend fun getPlaybackSession(): PlaybackSessionSnapshot {
        val prefs = context.zephyrDataStore.data.first()
        val raw = prefs[Keys.SESSION_QUEUE_URIS_JSON]
        val uris = mutableListOf<String>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i)
                    if (u.isNotBlank()) uris += u
                }
            }
        }
        val repeat = runCatching {
            RepeatMode.valueOf(prefs[Keys.SESSION_REPEAT] ?: RepeatMode.OFF.name)
        }.getOrDefault(RepeatMode.OFF)
        return PlaybackSessionSnapshot(
            queueUris = uris,
            currentIndex = (prefs[Keys.SESSION_CURRENT_INDEX] ?: 0).coerceAtLeast(0),
            positionMs = (prefs[Keys.SESSION_POSITION_MS] ?: 0L).coerceAtLeast(0L),
            shuffleEnabled = prefs[Keys.SESSION_SHUFFLE] ?: false,
            repeatMode = repeat,
            savedAt = prefs[Keys.SESSION_SAVED_AT] ?: 0L
        )
    }

    suspend fun clearPlaybackSession() {
        context.zephyrDataStore.edit { prefs ->
            prefs.remove(Keys.SESSION_QUEUE_URIS_JSON)
            prefs.remove(Keys.SESSION_CURRENT_INDEX)
            prefs.remove(Keys.SESSION_POSITION_MS)
        }
    }

    suspend fun restoreUserSettings(s: UserSettings) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = s.themeMode.key
            prefs[Keys.ACCENT_MODE] = s.accentMode.key
            prefs[Keys.CUSTOM_ACCENT_HEX] = normalizeHex(s.customAccentHex)
            prefs[Keys.COVER_SIZE] = s.coverSize.key
            prefs[Keys.DETAIL_COVER_STYLE] = s.detailCoverStyle.key
            prefs[Keys.SHOW_QUALITY_BADGES] = s.showQualityBadges
            prefs[Keys.SHOW_BOTTOM_NAV_BAR] = s.showBottomNavBar
            prefs[Keys.VIEW_MODE] = s.viewMode.key
            prefs[Keys.GRID_COLUMNS] = s.gridColumns.coerceIn(2, 4)
            prefs[Keys.UI_DENSITY] = s.uiDensity.key
            prefs[Keys.FONT_STYLE] = s.fontStyle.key
            prefs[Keys.ANIMATIONS_ENABLED] = s.animationLevel != AnimationLevel.OFF
            prefs[Keys.ANIMATION_LEVEL] = s.animationLevel.key
            prefs[Keys.EFFECTS_LEVEL] = s.effectsLevel.key
            prefs[Keys.HAPTICS_ENABLED] = s.hapticsEnabled
            prefs[Keys.ONLINE_LYRICS_SEARCH_ENABLED] = s.onlineLyricsSearchEnabled
            prefs[Keys.ONLINE_LYRICS_MODE] = s.onlineLyricsMode.key
            prefs[Keys.ONLINE_LYRICS_WIFI_ONLY] = s.onlineLyricsWifiOnly
            prefs[Keys.PLAYER_STYLE] = s.playerStyle.key
            prefs[Keys.CORNER_STYLE] = s.cornerStyle.key
            prefs[Keys.GLASS_STYLE] = s.glassStyle.key
            prefs[Keys.THINKING_ORBS_MODE] = s.thinkingOrbsMode.key
            prefs[Keys.THINKING_ORBS_MODE_EXPLICIT] = s.thinkingOrbsModeExplicitlySet
            prefs[Keys.VISIBLE_TABS] = s.visibleTabs.ifEmpty { LibraryTab.defaultTabs() }.joinToString(",") { it.key }
            prefs[Keys.CROSSFADE_SECONDS] = s.crossfadeSeconds.coerceIn(0, 12)
            prefs[Keys.GAPLESS_ENABLED] = s.gaplessEnabled
            prefs[Keys.AUTO_SCAN_ON_LAUNCH] = s.autoScanOnLaunch
            prefs[Keys.ALPHA_INDEX_MODE] = s.alphaIndexMode.key
            prefs[Keys.SHOW_VISUALIZER] = s.showVisualizer
            prefs[Keys.VISUALIZER_MASTER_ENABLED] = s.visualizerMasterEnabled
            prefs[Keys.VISUALIZER_QUALITY] = s.visualizerQuality.key
            prefs[Keys.STARTUP_SCRIPT_NAME] = s.startupScriptName
            prefs[Keys.LYRICS_CUSTOM_PRESETS_JSON] = LyricsPresetCodec.encodePresets(s.customLyricsPresets)
            prefs[Keys.LYRICS_SONG_OFFSETS_JSON] = LyricsPresetCodec.encodeOffsets(s.lyricsSongOffsets)
            prefs[Keys.LYRICS_OUTPUT_LATENCIES_JSON] = LyricsOutputLatencyCodec.encode(s.lyricsOutputLatenciesMs)
            prefs[Keys.DEVICE_PROFILES_AUTO_SWITCH] = s.deviceProfilesAutoSwitch
            prefs[Keys.DEVICE_PROFILES_JSON] = DeviceAudioProfileCodec.encodeMap(s.deviceProfiles)
            prefs[Keys.PERSONALIZATION_JSON] = CustomizationAndLabCodec.encodePersonalization(s.personalization).toString()
            prefs[Keys.ZEPHYR_LAB_JSON] = CustomizationAndLabCodec.encodeLab(s.zephyrLab).toString()
            prefs[Keys.TERMINAL_ALIASES_JSON] = CustomizationAndLabCodec.encodeAliases(s.terminalAliases)
            prefs[Keys.MACROS_JSON] = MacroAndCommandCodec.encodeMacros(s.macros)
            prefs[Keys.CUSTOM_COMMANDS_JSON] = MacroAndCommandCodec.encodeCustomCommands(s.customCommands)
            prefs[Keys.LASTFM_SETTINGS_JSON] = LastFmSettingsCodec.encode(s.lastFm).toString()
            prefs[Keys.ICONS_JSON] = IconSettingsCodec.encode(s.icons).toString()
            prefs[Keys.TYPOGRAPHY_JSON] = TypographySettingsCodec.encodeSettings(s.typography)
            prefs[Keys.LYRICS_PROVIDERS_JSON] = LyricsProviderCodec.encode(s.lyricsProviderPrefs)
            prefs[Keys.RATING_SETTINGS_JSON] = RatingSettingsCodec.encode(s.ratingSettings)
            prefs[Keys.ONLINE_RATING_SETTINGS_JSON] = com.example.model.OnlineRatingSettingsCodec.encode(s.onlineRatingSettings)
            prefs[Keys.CAST_SETTINGS_JSON] = com.example.model.CastSettingsCodec.encode(s.castSettings).toString()
            prefs[Keys.HEARING_PROTECTION_JSON] = HearingProtectionCodec.encodeSettings(s.hearingProtection).toString()
            prefs[Keys.APP_UPDATE_JSON] = AppUpdateSettingsCodec.encode(s.appUpdate).toString()
            prefs[Keys.TRANSITION_JSON] = com.example.model.TransitionSettingsCodec.encode(s.transition)
            prefs[Keys.AI_ASSISTANT_SETTINGS_JSON] = AiAssistantSettingsCodec.encode(s.aiAssistant).toString()
            prefs[Keys.UI_MEMORY_MODE] = s.uiMemoryMode.key
            prefs[Keys.UI_MEMORY_TTL_HOURS] = s.uiMemoryTtlHours.coerceAtLeast(0)
            prefs[Keys.APP_START_DESTINATION] = s.appStartDestination.key
            prefs[Keys.SECTION_TRANSITION_MODE] = s.sectionTransitionMode.key
            prefs[Keys.BACK_TO_EXIT_MODE] = s.backToExitMode.key
            prefs[Keys.BACK_TO_INITIAL_LIBRARY_TAB] = s.backToInitialLibraryTab
            prefs[Keys.SHOW_LICENSE_ON_FIRST_LAUNCH] = s.showLicenseOnFirstLaunch
            prefs[Keys.HAS_ACCEPTED_LICENSE] = s.hasAcceptedLicense
            prefs[Keys.ARTWORK_MEMORY_CACHE_MODE] = s.artworkMemoryCacheMode.key
            prefs[Keys.ARTWORK_DISK_CACHE_MB] = s.artworkDiskCacheMb.coerceIn(20, 1024)
            prefs[Keys.TEXT_FALLBACK_ENCODING] = s.textFallbackEncoding.key
            prefs[Keys.ID3_WRITE_VERSION] = s.id3WriteVersion.key
            prefs[Keys.TAG_TEXT_REVIEW_PENDING] = s.tagTextReviewPending
            prefs[Keys.ARTIST_SETTINGS_JSON] = encodeArtistSettings(s.artistSettings)
            prefs[Keys.EP_SETTINGS_JSON] = encodeEpSettings(s.epSettings)
        }
        ArtistParser.activeSettings = s.artistSettings
        writeLyricsSettings(s.lyrics)
        writeAudioDspSettings(s.audioDsp)
        writeNotificationSettings(s.notificationSettings)
    }

    suspend fun updateArtistSettings(transform: (ArtistSettings) -> ArtistSettings) {
        var next = ArtistParser.activeSettings
        context.zephyrDataStore.edit { prefs ->
            val current = decodeArtistSettings(prefs[Keys.ARTIST_SETTINGS_JSON])
            next = transform(current)
            prefs[Keys.ARTIST_SETTINGS_JSON] = encodeArtistSettings(next)
        }
        ArtistParser.activeSettings = next
    }

    suspend fun updateEpSettings(transform: (EpSettings) -> EpSettings) {
        context.zephyrDataStore.edit { prefs ->
            val current = decodeEpSettings(prefs[Keys.EP_SETTINGS_JSON])
            val next = transform(current)
            prefs[Keys.EP_SETTINGS_JSON] = encodeEpSettings(next)
        }
    }

    private fun encodeArtistSettings(s: ArtistSettings): String = runCatching {
        JSONObject().apply {
            put("splitSlash", s.splitSlash)
            put("splitAmpersand", s.splitAmpersand)
            put("splitTimesX", s.splitTimesX)
            put("splitComma", s.splitComma)
            put("customSeparators", JSONArray(s.customSeparators))
            put("exceptions", JSONArray(s.exceptions))
            put("joiner", s.joiner)
            put("groupingMode", s.groupingMode.id)
            put("scrobbleArtistMode", s.scrobbleArtistMode.id)
            put("id3v23Separator", s.id3v23Separator)
        }.toString()
    }.getOrDefault("{}")

    private fun decodeArtistSettings(raw: String?): ArtistSettings {
        if (raw.isNullOrBlank()) return ArtistSettings()
        return runCatching {
            val obj = JSONObject(raw)
            val customArr = obj.optJSONArray("customSeparators")
            val customList = if (customArr != null) {
                (0 until customArr.length()).mapNotNull { customArr.optString(it).takeIf { sep -> sep.isNotEmpty() } }
            } else emptyList()
            val excArr = obj.optJSONArray("exceptions")
            val excList = if (excArr != null) {
                (0 until excArr.length()).mapNotNull { excArr.optString(it).trim().takeIf { e -> e.isNotEmpty() } }
            } else ArtistParser.DEFAULT_EXCEPTIONS
            ArtistSettings(
                splitSlash = obj.optBoolean("splitSlash", false),
                splitAmpersand = obj.optBoolean("splitAmpersand", false),
                splitTimesX = obj.optBoolean("splitTimesX", false),
                splitComma = obj.optBoolean("splitComma", false),
                customSeparators = customList,
                exceptions = excList,
                joiner = obj.optString("joiner", ArtistJoinerOption.COMMA.token).ifEmpty { ArtistJoinerOption.COMMA.token },
                groupingMode = ArtistGroupingMode.fromId(obj.optString("groupingMode", null)),
                scrobbleArtistMode = ScrobbleArtistMode.fromId(obj.optString("scrobbleArtistMode", null)),
                id3v23Separator = obj.optString("id3v23Separator", ";").ifEmpty { ";" }
            )
        }.getOrDefault(ArtistSettings())
    }

    private fun encodeEpSettings(s: EpSettings): String = runCatching {
        JSONObject().apply {
            put("showEpsInAlbums", s.showEpsInAlbums)
            put("autoDetectMode", s.autoDetectMode.id)
            put("stripEpSuffixFromTitle", s.stripEpSuffixFromTitle)
            put("dismissedSuggestionKeys", JSONArray(s.dismissedSuggestionKeys.toList()))
        }.toString()
    }.getOrDefault("{}")

    private fun decodeEpSettings(raw: String?): EpSettings {
        if (raw.isNullOrBlank()) return EpSettings()
        return runCatching {
            val obj = JSONObject(raw)
            val dismissedArr = obj.optJSONArray("dismissedSuggestionKeys")
            val dismissedSet = if (dismissedArr != null) {
                (0 until dismissedArr.length()).mapNotNull { dismissedArr.optString(it).takeIf { k -> k.isNotBlank() } }.toSet()
            } else emptySet()
            EpSettings(
                showEpsInAlbums = obj.optBoolean("showEpsInAlbums", false),
                autoDetectMode = EpAutoDetectMode.fromId(obj.optString("autoDetectMode", null)),
                stripEpSuffixFromTitle = obj.optBoolean("stripEpSuffixFromTitle", false),
                dismissedSuggestionKeys = dismissedSet
            )
        }.getOrDefault(EpSettings())
    }

    suspend fun setSectionTransitionMode(mode: SectionTransitionMode) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.SECTION_TRANSITION_MODE] = mode.key
        }
    }

    suspend fun setBackToExitMode(mode: BackToExitMode) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.BACK_TO_EXIT_MODE] = mode.key
        }
    }

    suspend fun setBackToInitialLibraryTab(enabled: Boolean) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.BACK_TO_INITIAL_LIBRARY_TAB] = enabled
        }
    }

    suspend fun setShowLicenseOnFirstLaunch(enabled: Boolean) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.SHOW_LICENSE_ON_FIRST_LAUNCH] = enabled
        }
    }

    suspend fun acceptAppLicense() {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.HAS_ACCEPTED_LICENSE] = true
        }
    }

    suspend fun resetLicenseAcceptance() {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.HAS_ACCEPTED_LICENSE] = false
        }
    }

    suspend fun updateCastSettings(
        transform: (com.example.model.CastSettings) -> com.example.model.CastSettings
    ) {
        val next = transform(getCurrentSettings().castSettings)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.CAST_SETTINGS_JSON] = com.example.model.CastSettingsCodec.encode(next).toString()
        }
    }

    suspend fun updateHearingProtectionSettings(
        transform: (HearingProtectionSettings) -> HearingProtectionSettings
    ) {
        context.zephyrDataStore.edit { prefs ->
            val current = HearingProtectionCodec.decodeSettings(prefs[Keys.HEARING_PROTECTION_JSON])
            val next = transform(current)
            prefs[Keys.HEARING_PROTECTION_JSON] = HearingProtectionCodec.encodeSettings(next).toString()
        }
    }

    suspend fun updateAppUpdateSettings(
        transform: (AppUpdateSettings) -> AppUpdateSettings
    ) {
        context.zephyrDataStore.edit { prefs ->
            val current = AppUpdateSettingsCodec.decode(prefs[Keys.APP_UPDATE_JSON])
            val next = transform(current)
            prefs[Keys.APP_UPDATE_JSON] = AppUpdateSettingsCodec.encode(next).toString()
        }
    }

    suspend fun updateTransitionSettings(
        transform: (com.example.model.TransitionSettings) -> com.example.model.TransitionSettings
    ) {
        context.zephyrDataStore.edit { prefs ->
            val current = com.example.model.TransitionSettingsCodec.decode(prefs[Keys.TRANSITION_JSON])
            val next = transform(current).normalized()
            prefs[Keys.TRANSITION_JSON] = com.example.model.TransitionSettingsCodec.encode(next)
            // Mantener sincronizada la clave clásica crossfadeSeconds para compatibilidad retroactiva
            prefs[Keys.CROSSFADE_SECONDS] = if (next.naturalMode != com.example.model.NaturalTransitionMode.OFF) {
                next.realCrossfadeSeconds.coerceIn(1, 12)
            } else {
                0
            }
        }
    }

    suspend fun saveExposureStats(stats: ExposureStatsState) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.EXPOSURE_STATS_JSON] = HearingProtectionCodec.encodeExposureStats(stats)
        }
    }

    suspend fun getExposureStats(): ExposureStatsState = exposureStatsFlow.first()

    suspend fun updateOnlineRatingSettings(
        transform: (com.example.model.OnlineRatingSettings) -> com.example.model.OnlineRatingSettings
    ) {
        val next = transform(getCurrentSettings().onlineRatingSettings)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.ONLINE_RATING_SETTINGS_JSON] = com.example.model.OnlineRatingSettingsCodec.encode(next)
        }
    }

    suspend fun setOnlineRatingsEnabled(enabled: Boolean) = updateOnlineRatingSettings {
        it.copy(enabled = enabled)
    }

    suspend fun updateRatingSettings(transform: (RatingSettings) -> RatingSettings) {
        val next = transform(getCurrentSettings().ratingSettings)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.RATING_SETTINGS_JSON] = RatingSettingsCodec.encode(next)
        }
    }

    suspend fun setAllowHalfStars(enabled: Boolean) = updateRatingSettings {
        it.copy(allowHalfStars = enabled)
    }

    suspend fun setRatingDisplayMode(mode: RatingDisplayMode) = updateRatingSettings {
        it.copy(rowDisplayMode = mode)
    }

    suspend fun setWriteRatingToFileTags(enabled: Boolean) = updateRatingSettings {
        it.copy(writeRatingToFileTags = enabled)
    }

    suspend fun updateLastFmSettings(transform: (LastFmSettings) -> LastFmSettings) {
        val next = transform(getCurrentSettings().lastFm)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.LASTFM_SETTINGS_JSON] = LastFmSettingsCodec.encode(next).toString()
        }
    }

    suspend fun updateIconSettings(transform: (IconCustomizationSettings) -> IconCustomizationSettings) {
        val next = transform(getCurrentSettings().icons)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.ICONS_JSON] = IconSettingsCodec.encode(next).toString()
        }
    }

    suspend fun resetIconSettings() {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.ICONS_JSON] = IconSettingsCodec.encode(IconCustomizationSettings()).toString()
        }
    }

    // ==========================================
    // Cadena DSP Float 32-bit, Dispositivos y Notificación
    // ==========================================

    suspend fun updateAudioDsp(transform: (AudioDspSettings) -> AudioDspSettings) {
        val next = transform(getCurrentSettings().audioDsp)
        writeAudioDspSettings(next)
    }

    private suspend fun writeAudioDspSettings(d: AudioDspSettings) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.DSP_OUTPUT_ENCODING] = d.outputEncodingPreference.key
            prefs[Keys.DSP_DECODER_PREF] = d.decoderPreference.key
            prefs[Keys.DSP_RG_ENABLED] = d.replayGainEnabled
            prefs[Keys.DSP_RG_MODE] = d.replayGainMode.key
            prefs[Keys.DSP_RG_PREAMP] = d.replayGainPreampDb.coerceIn(-12f, 12f)
            prefs[Keys.DSP_RG_FALLBACK] = d.replayGainFallbackDb.coerceIn(-12f, 12f)
            prefs[Keys.DSP_RG_PREVENT_CLIP] = d.replayGainPreventClipping
            prefs[Keys.DSP_NORM_ENABLED] = d.normalizationEnabled
            prefs[Keys.DSP_NORM_TARGET] = d.normalizationTargetDb.coerceIn(-24f, -6f)
            prefs[Keys.DSP_MONO_ENABLED] = d.monoEnabled
            prefs[Keys.DSP_SWAP_CHANNELS] = d.swapChannels
            prefs[Keys.DSP_INVERT_LEFT] = d.invertPhaseLeft
            prefs[Keys.DSP_INVERT_RIGHT] = d.invertPhaseRight
            prefs[Keys.DSP_CROSSFEED_ENABLED] = d.crossfeedEnabled
            prefs[Keys.DSP_CROSSFEED_PRESET] = d.crossfeedPreset.key
            prefs[Keys.DSP_CROSSFEED_LEVEL] = d.crossfeedLevelPercent.coerceIn(0, 100)
            prefs[Keys.DSP_COMP_ENABLED] = d.compressorEnabled
            prefs[Keys.DSP_COMP_THRESHOLD] = d.compressorThresholdDb.coerceIn(-36f, 0f)
            prefs[Keys.DSP_COMP_RATIO] = d.compressorRatio.coerceIn(1.2f, 12f)
            prefs[Keys.DSP_COMP_ATTACK] = d.compressorAttackMs.coerceIn(1f, 100f)
            prefs[Keys.DSP_COMP_RELEASE] = d.compressorReleaseMs.coerceIn(30f, 1000f)
            prefs[Keys.DSP_COMP_MAKEUP] = d.compressorMakeupGainDb.coerceIn(0f, 18f)
            prefs[Keys.DSP_DITHER_ENABLED] = d.ditherEnabled
            prefs[Keys.DSP_DITHER_BITS] = d.ditherTargetBits.coerceIn(16, 24)
            prefs[Keys.DSP_DITHER_SHAPING] = d.ditherNoiseShaping
            prefs[Keys.DSP_AUDIO_SAFE_MODE] = d.audioSafeModeEnabled
        }
    }

    suspend fun setAudioSafeModeEnabled(enabled: Boolean) {
        updateAudioDsp { it.copy(audioSafeModeEnabled = enabled) }
    }

    suspend fun setDeviceProfilesAutoSwitch(enabled: Boolean) {
        context.zephyrDataStore.edit { it[Keys.DEVICE_PROFILES_AUTO_SWITCH] = enabled }
    }

    suspend fun saveDeviceProfile(profile: DeviceAudioProfile) {
        val currentMap = getCurrentSettings().deviceProfiles.toMutableMap()
        currentMap[profile.deviceType] = profile.copy(updatedAt = System.currentTimeMillis())
        context.zephyrDataStore.edit {
            it[Keys.DEVICE_PROFILES_JSON] = DeviceAudioProfileCodec.encodeMap(currentMap)
        }
    }

    suspend fun resetDeviceProfile(type: AudioOutputDeviceType) {
        val defaults = DeviceAudioProfileCodec.defaultProfiles()[type] ?: DeviceAudioProfile(type)
        saveDeviceProfile(defaults)
    }

    suspend fun updateNotificationSettings(
        transform: (NotificationCustomizationSettings) -> NotificationCustomizationSettings
    ) {
        val next = transform(getCurrentSettings().notificationSettings)
        writeNotificationSettings(next)
    }

    private suspend fun writeNotificationSettings(n: NotificationCustomizationSettings) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.NOTIF_SHOW_SEEK] = n.showSeekButtons
            prefs[Keys.NOTIF_SHOW_FAV] = n.showFavoriteButton
            prefs[Keys.NOTIF_SHOW_SHUFFLE] = n.showShuffleButton
            prefs[Keys.NOTIF_SHOW_FORMAT] = n.showFormatInSubtitle
            prefs[Keys.NOTIF_COLORIZED] = n.colorized
        }
    }

    // ==========================================
    // Personalización avanzada, Demuvys Lab, Recientes del Explorador y Alias
    // ==========================================

    suspend fun updatePersonalization(transform: (PersonalizationSettings) -> PersonalizationSettings) {
        val next = transform(getCurrentSettings().personalization)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.PERSONALIZATION_JSON] = CustomizationAndLabCodec.encodePersonalization(next).toString()
        }
    }

    suspend fun copyCustomBackgroundImage(uri: Uri): String? = withContext(Dispatchers.IO) {
        val bgDir = File(context.filesDir, "backgrounds").apply { if (!exists()) mkdirs() }
        val target = File(bgDir, "custom_player_bg_${System.currentTimeMillis()}.jpg")
        // Limpiar fondos previos para no acumular ficheros
        bgDir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } != null
        }.getOrDefault(false)
        if (!copied || !target.exists() || target.length() == 0L) {
            return@withContext null
        }
        updatePersonalization {
            it.copy(
                playerBackgroundMode = PlayerBackgroundMode.CUSTOM_IMAGE,
                playerBackgroundImagePath = target.absolutePath
            )
        }
        target.absolutePath
    }

    suspend fun clearCustomBackgroundImage() {
        withContext(Dispatchers.IO) {
            File(context.filesDir, "backgrounds").listFiles()?.forEach { it.delete() }
        }
        updatePersonalization {
            it.copy(
                playerBackgroundImagePath = "",
                playerBackgroundMode = if (it.playerBackgroundMode == PlayerBackgroundMode.CUSTOM_IMAGE) {
                    PlayerBackgroundMode.COVER_GRADIENT
                } else it.playerBackgroundMode
            )
        }
    }

    suspend fun updateZephyrLab(transform: (ZephyrLabSettings) -> ZephyrLabSettings) {
        val next = transform(getCurrentSettings().zephyrLab)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.ZEPHYR_LAB_JSON] = CustomizationAndLabCodec.encodeLab(next).toString()
        }
    }

    suspend fun addExplorerRecent(entry: ExplorerRecentEntry) {
        val current = getCurrentSettings().explorerRecents
        val next = (listOf(entry) + current.filterNot { it.uri == entry.uri }).take(40)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.EXPLORER_RECENTS_JSON] = CustomizationAndLabCodec.encodeRecents(next)
        }
    }

    suspend fun removeExplorerRecent(uri: String) {
        val current = getCurrentSettings().explorerRecents
        val next = current.filterNot { it.uri == uri }
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.EXPLORER_RECENTS_JSON] = CustomizationAndLabCodec.encodeRecents(next)
        }
    }

    suspend fun clearExplorerRecents() {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.EXPLORER_RECENTS_JSON] = "[]"
        }
    }

    suspend fun setTerminalAlias(name: String, commandTemplate: String) {
        val cleanName = name.trim().lowercase()
        val cleanCmd = commandTemplate.trim()
        if (cleanName.isEmpty() || cleanCmd.isEmpty()) return
        val current = getCurrentSettings().terminalAliases.toMutableMap()
        current[cleanName] = cleanCmd
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.TERMINAL_ALIASES_JSON] = CustomizationAndLabCodec.encodeAliases(current)
        }
    }

    suspend fun removeTerminalAlias(name: String): Boolean {
        val cleanName = name.trim().lowercase()
        val current = getCurrentSettings().terminalAliases.toMutableMap()
        if (!current.containsKey(cleanName)) return false
        current.remove(cleanName)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.TERMINAL_ALIASES_JSON] = CustomizationAndLabCodec.encodeAliases(current)
        }
        return true
    }

    // ==========================================
    // Macros y Comandos Personalizados (Modo Experimental)
    // ==========================================

    suspend fun saveMacro(macro: ZephyrMacro) {
        val current = getCurrentSettings().macros.toMutableList()
        val idx = current.indexOfFirst { it.id == macro.id || it.name.equals(macro.name, ignoreCase = true) }
        if (idx >= 0) {
            current[idx] = macro
        } else {
            current += macro
        }
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.MACROS_JSON] = MacroAndCommandCodec.encodeMacros(current)
        }
    }

    suspend fun deleteMacro(nameOrId: String): Boolean {
        val target = nameOrId.trim()
        val current = getCurrentSettings().macros
        val next = current.filterNot { it.id == target || it.name.equals(target, ignoreCase = true) }
        if (next.size == current.size) return false
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.MACROS_JSON] = MacroAndCommandCodec.encodeMacros(next)
        }
        return true
    }

    suspend fun saveCustomCommand(def: CustomTerminalCommandDef) {
        val cleanName = def.name.trim().lowercase()
        if (cleanName.isBlank()) return
        val normalized = def.copy(name = cleanName, syntax = def.syntax.ifBlank { cleanName })
        val current = getCurrentSettings().customCommands.toMutableList()
        val idx = current.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
        if (idx >= 0) {
            current[idx] = normalized
        } else {
            current += normalized
        }
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_COMMANDS_JSON] = MacroAndCommandCodec.encodeCustomCommands(current)
        }
    }

    suspend fun setCustomCommandEnabled(name: String, enabled: Boolean): Boolean {
        val cleanName = name.trim().lowercase()
        val current = getCurrentSettings().customCommands.toMutableList()
        val idx = current.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
        if (idx < 0) return false
        current[idx] = current[idx].copy(enabled = enabled)
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_COMMANDS_JSON] = MacroAndCommandCodec.encodeCustomCommands(current)
        }
        return true
    }

    suspend fun deleteCustomCommand(name: String): Boolean {
        val cleanName = name.trim().lowercase()
        val current = getCurrentSettings().customCommands
        val next = current.filterNot { it.name.equals(cleanName, ignoreCase = true) }
        if (next.size == current.size) return false
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_COMMANDS_JSON] = MacroAndCommandCodec.encodeCustomCommands(next)
        }
        return true
    }

    // ==========================================
    // Proveedores de letras (habilitación y prioridad)
    // ==========================================

    suspend fun setLyricsProviderPrefs(list: List<LyricsProviderPref>) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.LYRICS_PROVIDERS_JSON] = LyricsProviderCodec.encode(list)
        }
    }

    suspend fun setLyricsProviderEnabled(providerId: String, enabled: Boolean, defaultPriority: Int = 100) {
        val cleanId = providerId.trim().lowercase()
        if (cleanId.isBlank()) return
        val current = getCurrentSettings().lyricsProviderPrefs.toMutableList()
        val idx = current.indexOfFirst { it.id.equals(cleanId, ignoreCase = true) }
        if (idx >= 0) {
            current[idx] = current[idx].copy(enabled = enabled)
        } else {
            current += LyricsProviderPref(id = cleanId, enabled = enabled, priority = defaultPriority)
        }
        setLyricsProviderPrefs(current)
    }

    suspend fun setLyricsProviderPriority(providerId: String, priority: Int, defaultEnabled: Boolean = true) {
        val cleanId = providerId.trim().lowercase()
        if (cleanId.isBlank()) return
        val clamped = priority.coerceIn(-999, 9999)
        val current = getCurrentSettings().lyricsProviderPrefs.toMutableList()
        val idx = current.indexOfFirst { it.id.equals(cleanId, ignoreCase = true) }
        if (idx >= 0) {
            current[idx] = current[idx].copy(priority = clamped)
        } else {
            current += LyricsProviderPref(id = cleanId, enabled = defaultEnabled, priority = clamped)
        }
        setLyricsProviderPrefs(current)
    }

    // ==========================================
    // Asistente IA (BETA - BYOK)
    // ==========================================

    suspend fun getCurrentAiUsage(): AiUsageStats =
        aiUsageFlow.first().normalizedForNow()

    suspend fun saveAiUsage(stats: AiUsageStats) {
        val normalized = stats.normalizedForNow()
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.AI_USAGE_JSON] = AiUsageStatsCodec.encode(normalized)
        }
    }

    suspend fun updateAiAssistantSettings(transform: (AiAssistantSettings) -> AiAssistantSettings) {
        context.zephyrDataStore.edit { prefs ->
            val current = AiAssistantSettingsCodec.decode(prefs[Keys.AI_ASSISTANT_SETTINGS_JSON])
            val next = transform(current).normalized()
            prefs[Keys.AI_ASSISTANT_SETTINGS_JSON] = AiAssistantSettingsCodec.encode(next).toString()
        }
    }

    // ==========================================
    // Memoria de interfaz
    // ==========================================

    suspend fun setUiMemoryMode(mode: UiMemoryMode) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.UI_MEMORY_MODE] = mode.key
        }
    }

    suspend fun setUiMemoryTtlHours(hours: Int) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.UI_MEMORY_TTL_HOURS] = hours.coerceAtLeast(0)
        }
    }

    suspend fun setAppStartDestination(destination: AppStartDestination) {
        context.zephyrDataStore.edit { prefs ->
            prefs[Keys.APP_START_DESTINATION] = destination.key
        }
    }
}
