package com.example.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Modos de tema soportados por Zephyr.
 */
enum class AppThemeMode(val key: String, val label: String) {
    AUTO("auto", "Automático (Sistema)"),
    LIGHT("light", "Claro"),
    DARK("dark", "Oscuro"),
    AMOLED("amoled", "Negro AMOLED");

    companion object {
        fun fromKey(key: String): AppThemeMode =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: AUTO
    }
}

/**
 * Origen del color de acento.
 */
enum class AccentMode(val key: String, val label: String) {
    DYNAMIC("dynamic", "Material You (Sistema)"),
    CUSTOM("custom", "Color personalizado"),
    ALBUM("album", "Extraído de la portada");

    companion object {
        fun fromKey(key: String): AccentMode =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: ALBUM
    }
}

enum class CoverSize(val key: String, val label: String, val listDp: Int) {
    SMALL("small", "Pequeño", 44),
    MEDIUM("medium", "Mediano", 56),
    LARGE("large", "Grande", 68);

    companion object {
        fun fromKey(key: String): CoverSize =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: MEDIUM
    }
}

enum class ViewMode(val key: String, val label: String) {
    LIST("list", "Lista"),
    GRID("grid", "Cuadrícula");

    companion object {
        fun fromKey(key: String): ViewMode =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: LIST
    }
}

enum class UiDensity(val key: String, val label: String, val verticalPaddingDp: Int) {
    COMPACT("compact", "Compacta", 4),
    COMFORTABLE("comfortable", "Cómoda", 8),
    SPACIOUS("spacious", "Amplia", 14);

    companion object {
        fun fromKey(key: String): UiDensity =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: COMFORTABLE
    }
}

enum class FontStyle(val key: String, val label: String) {
    DEFAULT("default", "Estándar (Plus Jakarta)"),
    GEOMETRIC("geometric", "Geométrica (Space Grotesk)"),
    EDITORIAL("editorial", "Editorial (Playfair)"),
    MONO("mono", "Consola (JetBrains Mono)");

    companion object {
        fun fromKey(key: String): FontStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: GEOMETRIC
    }
}

enum class CornerStyle(val key: String, val label: String, val cardRadiusDp: Int) {
    SHARP("sharp", "Recto", 6),
    ROUNDED("rounded", "Redondeado", 16),
    PILL("pill", "Suave / Píldora", 26);

    companion object {
        fun fromKey(key: String): CornerStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: ROUNDED
    }
}

enum class PlayerStyle(val key: String, val label: String) {
    MODERN("modern", "Moderno"),
    VINYL("vinyl", "Vinilo giratorio"),
    MINIMAL("minimal", "Minimalista"),
    SKEUOMORPHIC("skeuomorphic", "Esqueumórfico");

    companion object {
        fun fromKey(key: String): PlayerStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: MODERN
    }
}

enum class AnimationLevel(val key: String, val label: String) {
    NORMAL("normal", "Normal"),
    REDUCED("reduced", "Reducida"),
    OFF("off", "Desactivada");

    companion object {
        fun fromKey(key: String): AnimationLevel? = when (key.trim().lowercase()) {
            "normal", "full", "on", "alta" -> NORMAL
            "reduced", "reducida", "low", "baja", "suave" -> REDUCED
            "off", "none", "desactivada", "ninguna" -> OFF
            else -> null
        }
    }
}

// ==========================================
// Personalización completa de Letras (.lrc)
// ==========================================

enum class LyricsFontOption(val key: String, val label: String) {
    APP("app", "Igual que la app"),
    DEFAULT("default", "Plus Jakarta"),
    GEOMETRIC("geometric", "Space Grotesk"),
    EDITORIAL("editorial", "Playfair Display"),
    MONO("mono", "JetBrains Mono");

    companion object {
        fun fromKey(key: String): LyricsFontOption =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: APP
    }
}

enum class LyricsFontWeight(val key: String, val label: String) {
    NORMAL("normal", "Normal"),
    BOLD("bold", "Negrita");

    companion object {
        fun fromKey(key: String): LyricsFontWeight =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: BOLD
    }
}

enum class LyricsAlignment(val key: String, val label: String) {
    LEFT("left", "Izquierda"),
    CENTER("center", "Centro"),
    RIGHT("right", "Derecha");

    companion object {
        fun fromKey(key: String): LyricsAlignment? = when (key.trim().lowercase()) {
            "left", "start", "izquierda", "izq" -> LEFT
            "center", "centro" -> CENTER
            "right", "end", "derecha", "der" -> RIGHT
            else -> null
        }
    }
}

enum class LyricsColorSource(val key: String, val label: String) {
    ACCENT("accent", "Color de acento"),
    ALBUM("album", "Extraído de portada"),
    CUSTOM("custom", "Personalizado");

    companion object {
        fun fromKey(key: String): LyricsColorSource =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: ACCENT
    }
}

enum class LyricsAnimationType(val key: String, val label: String) {
    NONE("none", "Ninguna"),
    SMOOTH("smooth", "Suave"),
    SPRING("spring", "Resorte");

    companion object {
        fun fromKey(key: String): LyricsAnimationType? = when (key.trim().lowercase()) {
            "none", "ninguna", "off" -> NONE
            "smooth", "suave" -> SMOOTH
            "spring", "resorte" -> SPRING
            else -> null
        }
    }
}

enum class LyricsBackgroundMode(val key: String, val label: String) {
    BLURRED_COVER("blur", "Portada difuminada"),
    COVER_GRADIENT("gradient", "Degradado de portada"),
    SOLID_COLOR("solid", "Color sólido"),
    AMOLED_BLACK("amoled", "Negro AMOLED");

    companion object {
        fun fromKey(key: String): LyricsBackgroundMode? = when (key.trim().lowercase()) {
            "blur", "blurred", "cover_blur", "portada" -> BLURRED_COVER
            "gradient", "degradado" -> COVER_GRADIENT
            "solid", "solido", "sólido" -> SOLID_COLOR
            "amoled", "black", "negro" -> AMOLED_BLACK
            else -> null
        }
    }
}

/**
 * Todas las opciones de personalización visual y de comportamiento de las letras .lrc.
 */
data class LyricsSettings(
    val presetName: String = "Clásico",
    val fontSizeSp: Float = 21f,
    val fontOption: LyricsFontOption = LyricsFontOption.APP,
    val fontWeight: LyricsFontWeight = LyricsFontWeight.BOLD,
    val alignment: LyricsAlignment = LyricsAlignment.CENTER,
    val lineSpacingDp: Int = 10,
    val colorSource: LyricsColorSource = LyricsColorSource.ACCENT,
    val activeColorHex: String = "#00E5FF",
    val inactiveColorHex: String = "",
    val pastColorHex: String = "",
    val inactiveOpacity: Float = 0.55f,
    val inactiveBlurDp: Float = 0f,
    val activeScale: Float = 1.10f,
    val animationType: LyricsAnimationType = LyricsAnimationType.SMOOTH,
    val wordByWordHighlight: Boolean = true,
    val backgroundMode: LyricsBackgroundMode = LyricsBackgroundMode.COVER_GRADIENT,
    val solidBackgroundHex: String = "#111622",
    val autoScroll: Boolean = true,
    val tapToSeek: Boolean = true,
    val keepScreenOn: Boolean = true
)

data class LyricsPreset(
    val name: String,
    val isBuiltIn: Boolean,
    val settings: LyricsSettings
)

object DefaultLyricsPresets {
    val builtInPresets: List<LyricsPreset> = listOf(
        LyricsPreset(
            name = "Clásico",
            isBuiltIn = true,
            settings = LyricsSettings(
                presetName = "Clásico",
                fontSizeSp = 21f,
                fontOption = LyricsFontOption.APP,
                fontWeight = LyricsFontWeight.BOLD,
                alignment = LyricsAlignment.CENTER,
                lineSpacingDp = 10,
                colorSource = LyricsColorSource.ACCENT,
                activeColorHex = "#00E5FF",
                inactiveOpacity = 0.58f,
                inactiveBlurDp = 0f,
                activeScale = 1.08f,
                animationType = LyricsAnimationType.SMOOTH,
                wordByWordHighlight = true,
                backgroundMode = LyricsBackgroundMode.COVER_GRADIENT
            )
        ),
        LyricsPreset(
            name = "Minimal",
            isBuiltIn = true,
            settings = LyricsSettings(
                presetName = "Minimal",
                fontSizeSp = 18f,
                fontOption = LyricsFontOption.DEFAULT,
                fontWeight = LyricsFontWeight.NORMAL,
                alignment = LyricsAlignment.LEFT,
                lineSpacingDp = 12,
                colorSource = LyricsColorSource.ACCENT,
                activeColorHex = "#E2E8F0",
                inactiveOpacity = 0.44f,
                inactiveBlurDp = 0f,
                activeScale = 1.03f,
                animationType = LyricsAnimationType.SMOOTH,
                wordByWordHighlight = false,
                backgroundMode = LyricsBackgroundMode.AMOLED_BLACK
            )
        ),
        LyricsPreset(
            name = "Karaoke",
            isBuiltIn = true,
            settings = LyricsSettings(
                presetName = "Karaoke",
                fontSizeSp = 25f,
                fontOption = LyricsFontOption.GEOMETRIC,
                fontWeight = LyricsFontWeight.BOLD,
                alignment = LyricsAlignment.CENTER,
                lineSpacingDp = 14,
                colorSource = LyricsColorSource.CUSTOM,
                activeColorHex = "#FF4081",
                inactiveOpacity = 0.46f,
                inactiveBlurDp = 2f,
                activeScale = 1.20f,
                animationType = LyricsAnimationType.SPRING,
                wordByWordHighlight = true,
                backgroundMode = LyricsBackgroundMode.BLURRED_COVER
            )
        ),
        LyricsPreset(
            name = "Cine",
            isBuiltIn = true,
            settings = LyricsSettings(
                presetName = "Cine",
                fontSizeSp = 22f,
                fontOption = LyricsFontOption.EDITORIAL,
                fontWeight = LyricsFontWeight.NORMAL,
                alignment = LyricsAlignment.CENTER,
                lineSpacingDp = 16,
                colorSource = LyricsColorSource.ALBUM,
                activeColorHex = "#FFAB40",
                inactiveOpacity = 0.36f,
                inactiveBlurDp = 4f,
                activeScale = 1.14f,
                animationType = LyricsAnimationType.SMOOTH,
                wordByWordHighlight = true,
                backgroundMode = LyricsBackgroundMode.BLURRED_COVER
            )
        )
    )
}

object LyricsPresetCodec {
    fun encodePresets(presets: List<LyricsPreset>): String {
        val arr = JSONArray()
        presets.forEach { preset ->
            val s = preset.settings
            val obj = JSONObject().apply {
                put("name", preset.name)
                put("fontSizeSp", s.fontSizeSp.toDouble())
                put("fontOption", s.fontOption.key)
                put("fontWeight", s.fontWeight.key)
                put("alignment", s.alignment.key)
                put("lineSpacingDp", s.lineSpacingDp)
                put("colorSource", s.colorSource.key)
                put("activeColorHex", s.activeColorHex)
                put("inactiveColorHex", s.inactiveColorHex)
                put("pastColorHex", s.pastColorHex)
                put("inactiveOpacity", s.inactiveOpacity.toDouble())
                put("inactiveBlurDp", s.inactiveBlurDp.toDouble())
                put("activeScale", s.activeScale.toDouble())
                put("animationType", s.animationType.key)
                put("wordByWordHighlight", s.wordByWordHighlight)
                put("backgroundMode", s.backgroundMode.key)
                put("solidBackgroundHex", s.solidBackgroundHex)
                put("autoScroll", s.autoScroll)
                put("tapToSeek", s.tapToSeek)
                put("keepScreenOn", s.keepScreenOn)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decodePresets(rawJson: String?): List<LyricsPreset> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val result = mutableListOf<LyricsPreset>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val settings = LyricsSettings(
                    presetName = name,
                    fontSizeSp = obj.optDouble("fontSizeSp", 21.0).toFloat().coerceIn(14f, 40f),
                    fontOption = LyricsFontOption.fromKey(obj.optString("fontOption", "app")),
                    fontWeight = LyricsFontWeight.fromKey(obj.optString("fontWeight", "bold")),
                    alignment = LyricsAlignment.fromKey(obj.optString("alignment", "center")) ?: LyricsAlignment.CENTER,
                    lineSpacingDp = obj.optInt("lineSpacingDp", 10).coerceIn(2, 28),
                    colorSource = LyricsColorSource.fromKey(obj.optString("colorSource", "accent")),
                    activeColorHex = obj.optString("activeColorHex", "#00E5FF"),
                    inactiveColorHex = obj.optString("inactiveColorHex", ""),
                    pastColorHex = obj.optString("pastColorHex", ""),
                    inactiveOpacity = obj.optDouble("inactiveOpacity", 0.55).toFloat().coerceIn(0.15f, 1.0f),
                    inactiveBlurDp = obj.optDouble("inactiveBlurDp", 0.0).toFloat().coerceIn(0f, 12f),
                    activeScale = obj.optDouble("activeScale", 1.10).toFloat().coerceIn(1.0f, 1.4f),
                    animationType = LyricsAnimationType.fromKey(obj.optString("animationType", "smooth"))
                        ?: LyricsAnimationType.SMOOTH,
                    wordByWordHighlight = obj.optBoolean("wordByWordHighlight", true),
                    backgroundMode = LyricsBackgroundMode.fromKey(obj.optString("backgroundMode", "gradient"))
                        ?: LyricsBackgroundMode.COVER_GRADIENT,
                    solidBackgroundHex = obj.optString("solidBackgroundHex", "#111622"),
                    autoScroll = obj.optBoolean("autoScroll", true),
                    tapToSeek = obj.optBoolean("tapToSeek", true),
                    keepScreenOn = obj.optBoolean("keepScreenOn", true)
                )
                result += LyricsPreset(name = name, isBuiltIn = false, settings = settings)
            }
        }
        return result
    }

    fun encodeOffsets(offsets: Map<String, Long>): String {
        val obj = JSONObject()
        offsets.forEach { (uri, offset) ->
            if (uri.isNotBlank() && offset != 0L) {
                obj.put(uri, offset)
            }
        }
        return obj.toString()
    }

    fun decodeOffsets(rawJson: String?): Map<String, Long> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, Long>()
        runCatching {
            val obj = JSONObject(rawJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optLong(key, 0L)
                if (value != 0L) map[key] = value
            }
        }
        return map
    }
}

/**
 * Todas las preferencias persistidas en DataStore y sincronizadas en vivo entre UI y Terminal.
 */
data class UserSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val accentMode: AccentMode = AccentMode.ALBUM,
    val customAccentHex: String = "#00E5FF",
    val coverSize: CoverSize = CoverSize.MEDIUM,
    val viewMode: ViewMode = ViewMode.LIST,
    val gridColumns: Int = 2,
    val uiDensity: UiDensity = UiDensity.COMFORTABLE,
    val fontStyle: FontStyle = FontStyle.GEOMETRIC,
    val animationsEnabled: Boolean = true,
    val animationLevel: AnimationLevel = AnimationLevel.NORMAL,
    val playerStyle: PlayerStyle = PlayerStyle.MODERN,
    val cornerStyle: CornerStyle = CornerStyle.ROUNDED,
    val visibleTabs: List<LibraryTab> = LibraryTab.defaultTabs(),
    val crossfadeSeconds: Int = 0,
    val gaplessEnabled: Boolean = true,
    val autoScanOnLaunch: Boolean = true,
    val showVisualizer: Boolean = true,
    val startupScriptName: String = "startup.zx",
    val lyrics: LyricsSettings = LyricsSettings(),
    val customLyricsPresets: List<LyricsPreset> = emptyList(),
    val lyricsSongOffsets: Map<String, Long> = emptyMap(),
    val audioDsp: AudioDspSettings = AudioDspSettings(),
    val deviceProfilesAutoSwitch: Boolean = true,
    val deviceProfiles: Map<AudioOutputDeviceType, DeviceAudioProfile> = DeviceAudioProfileCodec.defaultProfiles(),
    val notificationSettings: NotificationCustomizationSettings = NotificationCustomizationSettings(),
    val personalization: PersonalizationSettings = PersonalizationSettings(),
    val zephyrLab: ZephyrLabSettings = ZephyrLabSettings(),
    val explorerRecents: List<ExplorerRecentEntry> = emptyList(),
    val terminalAliases: Map<String, String> = emptyMap(),
    val macros: List<ZephyrMacro> = emptyList(),
    val customCommands: List<CustomTerminalCommandDef> = emptyList()
)
