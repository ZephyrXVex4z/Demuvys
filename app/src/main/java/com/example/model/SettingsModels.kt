package com.example.model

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
    MINIMAL("minimal", "Minimalista");

    companion object {
        fun fromKey(key: String): PlayerStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: MODERN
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
    val playerStyle: PlayerStyle = PlayerStyle.MODERN,
    val cornerStyle: CornerStyle = CornerStyle.ROUNDED,
    val visibleTabs: List<LibraryTab> = LibraryTab.entries,
    val crossfadeSeconds: Int = 0,
    val gaplessEnabled: Boolean = true,
    val autoScanOnLaunch: Boolean = true,
    val showVisualizer: Boolean = true,
    val startupScriptName: String = "startup.zx"
)
