package com.example.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Identificadores estables de las fuentes incluidas por defecto en MuZicBit.
 */
object FontIds {
    const val SYSTEM_DEFAULT = "system_default"
    const val ROBOTO_FLEX = "builtin_roboto_flex"
    const val PLUS_JAKARTA_SANS = "builtin_plus_jakarta_sans"
    const val SPACE_GROTESK = "builtin_space_grotesk"
    const val PLAYFAIR_DISPLAY = "builtin_playfair_display"
    const val JETBRAINS_MONO = "builtin_jetbrains_mono"
    const val INTER = "builtin_inter"
    const val POPPINS = "builtin_poppins"
    const val NUNITO = "builtin_nunito"
    const val LORA = "builtin_lora"
    const val FIRA_CODE = "builtin_fira_code"

    fun importedId(slug: String): String = "imported_${slug.lowercase()}"
    fun downloadedId(fontsourceId: String): String = "fontsource_${fontsourceId.lowercase()}"
}

/**
 * Origen de una fuente gestionada por MuZicBit.
 */
enum class FontOrigin(val key: String, val label: String) {
    SYSTEM("system", "Sistema"),
    BUILT_IN("builtin", "Incluida"),
    IMPORTED("imported", "Importada"),
    DOWNLOADED("downloaded", "Descargada");

    val isMutableByUser: Boolean
        get() = this == IMPORTED || this == DOWNLOADED

    companion object {
        fun fromKey(key: String?): FontOrigin = when (key?.trim()?.lowercase()) {
            "system", "sistema", "default" -> SYSTEM
            "builtin", "built_in", "incluida", "app" -> BUILT_IN
            "imported", "importada", "local" -> IMPORTED
            "downloaded", "descargada", "fontsource", "online" -> DOWNLOADED
            else -> BUILT_IN
        }
    }
}

/**
 * Zonas tipográficas independientes en la app.
 */
enum class FontZone(
    val key: String,
    val label: String,
    val description: String,
    val defaultFontId: String,
    val defaultFontName: String,
    val defaultWeight: Int
) {
    ALL(
        key = "all",
        label = "Toda la app",
        description = "Fuente base global heredada por toda la interfaz",
        defaultFontId = FontIds.SYSTEM_DEFAULT,
        defaultFontName = "Fuente del sistema",
        defaultWeight = 400
    ),
    TITLES(
        key = "titles",
        label = "Títulos",
        description = "Cabeceras, tarjetas destacadas y títulos de listas",
        defaultFontId = FontIds.SYSTEM_DEFAULT,
        defaultFontName = "Fuente del sistema",
        defaultWeight = 700
    ),
    BODY(
        key = "body",
        label = "Cuerpo",
        description = "Textos secundarios, descripciones, ajustes y menús",
        defaultFontId = FontIds.SYSTEM_DEFAULT,
        defaultFontName = "Fuente del sistema",
        defaultWeight = 400
    ),
    PLAYER(
        key = "player",
        label = "Reproductor",
        description = "Título y artista en la pantalla Reproduciendo ahora",
        defaultFontId = FontIds.SYSTEM_DEFAULT,
        defaultFontName = "Fuente del sistema",
        defaultWeight = 700
    ),
    LYRICS(
        key = "lyrics",
        label = "Letras",
        description = "Panel de letras sincronizadas y karaoke palabra por palabra",
        defaultFontId = FontIds.SYSTEM_DEFAULT,
        defaultFontName = "Fuente del sistema",
        defaultWeight = 700
    ),
    TERMINAL(
        key = "terminal",
        label = "Terminal",
        description = "Consola de comandos y editor .zx (recomendada monoespaciada)",
        defaultFontId = FontIds.JETBRAINS_MONO,
        defaultFontName = "JetBrains Mono",
        defaultWeight = 400
    ),
    NUMBERS(
        key = "numbers",
        label = "Números y tiempos",
        description = "Duraciones, números de pista y contadores tabulares (tnum)",
        defaultFontId = FontIds.JETBRAINS_MONO,
        defaultFontName = "JetBrains Mono",
        defaultWeight = 500
    ),
    AI_CHAT(
        key = "ai_chat",
        label = "Chat IA",
        description = "Mensajes y respuestas del Asistente IA",
        defaultFontId = FontIds.SYSTEM_DEFAULT,
        defaultFontName = "Fuente del sistema",
        defaultWeight = 400
    );

    companion object {
        fun fromKey(raw: String?): FontZone? = when (raw?.trim()?.lowercase()) {
            "all", "toda", "global", "app" -> ALL
            "titles", "title", "titulos", "títulos", "headers" -> TITLES
            "body", "cuerpo", "text", "texto" -> BODY
            "player", "reproductor", "nowplaying" -> PLAYER
            "lyrics", "letras", "lrc" -> LYRICS
            "terminal", "console", "consola", "zx" -> TERMINAL
            "numbers", "numeros", "números", "time", "tiempos", "tabular" -> NUMBERS
            "ai_chat", "aichat", "chat_ia", "chatia", "chat", "assistant", "asistente" -> AI_CHAT
            else -> null
        }
    }
}

enum class ZoneColorMode(val key: String, val label: String) {
    AUTO("auto", "Automático (Tema)"),
    ACCENT("accent", "Acento"),
    CUSTOM("custom", "Color personalizado");

    companion object {
        fun fromKey(raw: String?): ZoneColorMode = when (raw?.trim()?.lowercase()) {
            "auto", "automatico", "automático", "theme" -> AUTO
            "accent", "acento", "primary" -> ACCENT
            "custom", "hex", "personalizado" -> CUSTOM
            else -> AUTO
        }
    }
}

enum class ZoneTextTransform(val key: String, val label: String) {
    NONE("none", "Normal"),
    UPPERCASE("uppercase", "MAYÚSCULAS"),
    LOWERCASE("lowercase", "minúsculas");

    companion object {
        fun fromKey(raw: String?): ZoneTextTransform = when (raw?.trim()?.lowercase()) {
            "none", "normal", "default" -> NONE
            "uppercase", "upper", "mayus", "mayusculas", "mayúsculas" -> UPPERCASE
            "lowercase", "lower", "minus", "minusculas", "minúsculas" -> LOWERCASE
            else -> NONE
        }
    }
}

enum class FontCatalogSort(val key: String, val label: String) {
    ALPHABETICAL("alpha", "A–Z"),
    RECENT("recent", "Más recientes");

    companion object {
        fun fromKey(raw: String?): FontCatalogSort = when (raw?.trim()?.lowercase()) {
            "recent", "recientes", "date", "latest" -> RECENT
            else -> ALPHABETICAL
        }
    }
}

/**
 * Eje variable de OpenType detectado en tabla `fvar`.
 */
data class FontAxisInfo(
    val tag: String,
    val name: String,
    val minValue: Float,
    val defaultValue: Float,
    val maxValue: Float
)

/**
 * Variante individual perteneciente a una familia tipográfica.
 */
data class FontVariantInfo(
    val id: Long = 0L,
    val familyId: String,
    val weight: Int = 400,
    val isItalic: Boolean = false,
    val subset: String = "latin",
    val filePath: String? = null,
    val assetResName: String? = null,
    val sizeBytes: Long = 0L
)

/**
 * Registro completo de una familia tipográfica en Room / repositorio.
 */
data class FontFamilyRecord(
    val id: String,
    val displayName: String,
    val familyName: String,
    val origin: FontOrigin,
    val category: String = "sans-serif",
    val subsets: List<String> = listOf("latin"),
    val weights: List<Int> = listOf(400),
    val supportsItalic: Boolean = false,
    val isVariable: Boolean = false,
    val axes: List<FontAxisInfo> = emptyList(),
    val isFavorite: Boolean = false,
    val createdAt: Long = 0L,
    val sizeBytes: Long = 0L,
    val sourceUrl: String = "",
    val licenseName: String = "SIL OFL 1.1",
    val licenseUrl: String = "",
    val variants: List<FontVariantInfo> = emptyList()
) {
    fun supportsWeightRange(): String = when {
        isVariable -> {
            val wght = axes.find { it.tag == "wght" }
            if (wght != null) "${wght.minValue.toInt()}–${wght.maxValue.toInt()} (Variable)"
            else "Variable"
        }
        weights.size > 1 -> "${weights.min()}–${weights.max()} (${weights.size} pesos)"
        else -> "${weights.firstOrNull() ?: 400}"
    }
}

/**
 * Estilo tipográfico completo aplicable a una zona de la interfaz.
 */
data class ZoneTypographyStyle(
    val fontId: String = FontIds.SYSTEM_DEFAULT,
    val fontName: String = "Fuente del sistema",
    val sizeScalePercent: Int = 100,
    val weight: Int = 400,
    val variableWght: Float? = null,
    val variableSlant: Float? = null,
    val italic: Boolean = false,
    val letterSpacingEm: Float = 0f,
    val lineHeightMultiplier: Float = 1.0f,
    val colorMode: ZoneColorMode = ZoneColorMode.AUTO,
    val customColorHex: String = "#00E5FF",
    val textTransform: ZoneTextTransform = ZoneTextTransform.NONE
) {
    fun sanitized(): ZoneTypographyStyle = copy(
        fontId = fontId.ifBlank { FontIds.SYSTEM_DEFAULT },
        fontName = fontName.ifBlank { "Fuente del sistema" },
        sizeScalePercent = sizeScalePercent.coerceIn(80, 150),
        weight = weight.coerceIn(100, 900),
        variableWght = variableWght?.coerceIn(100f, 900f),
        variableSlant = variableSlant?.coerceIn(-24f, 24f),
        letterSpacingEm = letterSpacingEm.coerceIn(-0.06f, 0.25f),
        lineHeightMultiplier = lineHeightMultiplier.coerceIn(0.85f, 1.65f),
        customColorHex = normalizeHexOrDefault(customColorHex, "#00E5FF")
    )

    companion object {
        fun normalizeHexOrDefault(raw: String, fallback: String): String {
            val clean = raw.trim().removePrefix("#").uppercase()
            return if (Regex("^[0-9A-F]{6}$").matches(clean)) "#$clean" else fallback
        }
    }
}

/**
 * Preset completo de tipografía (incluidos + creados por el usuario).
 */
data class TypographyPreset(
    val name: String,
    val isBuiltIn: Boolean,
    val useSameForAll: Boolean,
    val allStyle: ZoneTypographyStyle,
    val zoneStyles: Map<FontZone, ZoneTypographyStyle> = emptyMap(),
    val globalScalePercent: Int = 100,
    val followSystemFontScale: Boolean = true
)

/**
 * Configuración global del sistema de fuentes tipográficas persistida en DataStore.
 */
data class TypographySystemSettings(
    val useSameForAll: Boolean = true,
    val allStyle: ZoneTypographyStyle = ZoneTypographyStyle(
        fontId = FontIds.SYSTEM_DEFAULT,
        fontName = "Fuente del sistema",
        weight = 400
    ),
    val zoneStyles: Map<FontZone, ZoneTypographyStyle> = defaultZoneStyles(),
    val globalScalePercent: Int = 100,
    val followSystemFontScale: Boolean = true,
    val internetSearchEnabled: Boolean = false,
    val activePresetName: String = "Sistema",
    val customPresets: List<TypographyPreset> = emptyList()
) {
    fun styleForZone(zone: FontZone): ZoneTypographyStyle {
        if (zone == FontZone.ALL) return allStyle.sanitized()
        val zoneSpecific = (zoneStyles[zone] ?: defaultStyleFor(zone)).sanitized()
        return if (useSameForAll) {
            allStyle.sanitized().copy(
                weight = if (zone == FontZone.TITLES || zone == FontZone.PLAYER || zone == FontZone.LYRICS) {
                    maxOf(allStyle.weight, zoneSpecific.weight)
                } else {
                    allStyle.weight
                },
                sizeScalePercent = zoneSpecific.sizeScalePercent,
                colorMode = zoneSpecific.colorMode,
                customColorHex = zoneSpecific.customColorHex,
                textTransform = zoneSpecific.textTransform
            )
        } else {
            zoneSpecific
        }
    }

    fun withZoneStyle(zone: FontZone, updater: (ZoneTypographyStyle) -> ZoneTypographyStyle): TypographySystemSettings {
        if (zone == FontZone.ALL) {
            val updated = updater(allStyle).sanitized()
            return copy(allStyle = updated, activePresetName = "Personalizado")
        }
        val current = (zoneStyles[zone] ?: defaultStyleFor(zone)).sanitized()
        val updated = updater(current).sanitized()
        val nextMap = zoneStyles.toMutableMap().apply { put(zone, updated) }
        return copy(
            useSameForAll = false,
            zoneStyles = nextMap,
            activePresetName = "Personalizado"
        )
    }

    companion object {
        fun defaultStyleFor(zone: FontZone): ZoneTypographyStyle = ZoneTypographyStyle(
            fontId = zone.defaultFontId,
            fontName = zone.defaultFontName,
            weight = zone.defaultWeight
        )

        fun defaultZoneStyles(): Map<FontZone, ZoneTypographyStyle> = FontZone.entries
            .filter { it != FontZone.ALL }
            .associateWith { defaultStyleFor(it) }

        fun fromLegacyFontStyle(fontStyle: FontStyle): TypographySystemSettings {
            val (fontId, fontName) = when (fontStyle) {
                FontStyle.DEFAULT -> FontIds.SYSTEM_DEFAULT to "Fuente del sistema"
                FontStyle.GEOMETRIC -> FontIds.SPACE_GROTESK to "Space Grotesk"
                FontStyle.EDITORIAL -> FontIds.PLAYFAIR_DISPLAY to "Playfair Display"
                FontStyle.MONO -> FontIds.JETBRAINS_MONO to "JetBrains Mono"
            }
            return TypographySystemSettings(
                useSameForAll = true,
                allStyle = ZoneTypographyStyle(fontId = fontId, fontName = fontName),
                activePresetName = fontStyle.label
            )
        }
    }
}

/**
 * Entrada de catálogo remoto obtenida desde Fontsource API.
 */
data class FontsourceCatalogEntry(
    val id: String,
    val family: String,
    val category: String,
    val subsets: List<String>,
    val weights: List<Int>,
    val styles: List<String>,
    val isVariable: Boolean,
    val lastModified: String = "",
    val license: String = "OFL-1.1"
)

data class FontsourceDetail(
    val id: String,
    val family: String,
    val category: String,
    val subsets: List<String>,
    val weights: List<Int>,
    val styles: List<String>,
    val isVariable: Boolean,
    val licenseName: String,
    val licenseUrl: String,
    val lastModified: String = ""
)

data class FontDownloadState(
    val fontId: String = "",
    val familyName: String = "",
    val isDownloading: Boolean = false,
    val progress: Float = 0f,
    val statusMessage: String = ""
)

data class FontLicenseNotice(
    val familyName: String,
    val fontId: String,
    val origin: FontOrigin,
    val licenseName: String,
    val licenseUrl: String,
    val notes: String
)

/**
 * Definiciones integradas por defecto (Sistema + fuentes tipográficas ligeras incluidas en res/font/).
 */
object BuiltInFontCatalog {
    val entries: List<FontFamilyRecord> = listOf(
        FontFamilyRecord(
            id = FontIds.SYSTEM_DEFAULT,
            displayName = "Fuente del sistema",
            familyName = "Sistema",
            origin = FontOrigin.SYSTEM,
            category = "system",
            subsets = listOf("latin", "latin-ext", "cyrillic", "greek", "cjk"),
            weights = listOf(300, 400, 500, 600, 700, 800),
            supportsItalic = true,
            isVariable = false,
            licenseName = "Sistema Android (Predeterminada)",
            licenseUrl = "",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.SYSTEM_DEFAULT, weight = 400, assetResName = null)
            )
        ),
        FontFamilyRecord(
            id = FontIds.ROBOTO_FLEX,
            displayName = "Roboto Flex",
            familyName = "Roboto Flex",
            origin = FontOrigin.BUILT_IN,
            category = "sans-serif",
            subsets = listOf("latin", "latin-ext"),
            weights = listOf(100, 200, 300, 400, 500, 600, 700, 800, 900),
            supportsItalic = true,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 100f, 400f, 900f)),
            licenseName = "Apache-2.0",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.ROBOTO_FLEX, weight = 400, assetResName = "roboto_flex")
            )
        ),
        FontFamilyRecord(
            id = FontIds.INTER,
            displayName = "Inter",
            familyName = "Inter",
            origin = FontOrigin.BUILT_IN,
            category = "sans-serif",
            subsets = listOf("latin", "latin-ext", "cyrillic", "greek"),
            weights = listOf(300, 400, 500, 600, 700, 800),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 100f, 400f, 900f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.INTER, weight = 400, assetResName = "inter")
            )
        ),
        FontFamilyRecord(
            id = FontIds.PLUS_JAKARTA_SANS,
            displayName = "Plus Jakarta Sans",
            familyName = "Plus Jakarta Sans",
            origin = FontOrigin.BUILT_IN,
            category = "sans-serif",
            subsets = listOf("latin", "latin-ext"),
            weights = listOf(300, 400, 500, 600, 700, 800),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 200f, 400f, 800f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.PLUS_JAKARTA_SANS, weight = 400, assetResName = "plus_jakarta_sans")
            )
        ),
        FontFamilyRecord(
            id = FontIds.SPACE_GROTESK,
            displayName = "Space Grotesk",
            familyName = "Space Grotesk",
            origin = FontOrigin.BUILT_IN,
            category = "display",
            subsets = listOf("latin", "latin-ext"),
            weights = listOf(300, 400, 500, 600, 700),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 300f, 400f, 700f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.SPACE_GROTESK, weight = 400, assetResName = "space_grotesk")
            )
        ),
        FontFamilyRecord(
            id = FontIds.POPPINS,
            displayName = "Poppins",
            familyName = "Poppins",
            origin = FontOrigin.BUILT_IN,
            category = "sans-serif",
            subsets = listOf("latin", "latin-ext", "devanagari"),
            weights = listOf(400, 500, 600, 700),
            supportsItalic = false,
            isVariable = false,
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.POPPINS, weight = 400, assetResName = "poppins")
            )
        ),
        FontFamilyRecord(
            id = FontIds.NUNITO,
            displayName = "Nunito",
            familyName = "Nunito",
            origin = FontOrigin.BUILT_IN,
            category = "sans-serif",
            subsets = listOf("latin", "latin-ext", "cyrillic"),
            weights = listOf(300, 400, 500, 600, 700, 800),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 200f, 400f, 900f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.NUNITO, weight = 400, assetResName = "nunito")
            )
        ),
        FontFamilyRecord(
            id = FontIds.PLAYFAIR_DISPLAY,
            displayName = "Playfair Display",
            familyName = "Playfair Display",
            origin = FontOrigin.BUILT_IN,
            category = "serif",
            subsets = listOf("latin", "latin-ext", "cyrillic"),
            weights = listOf(400, 500, 600, 700, 800),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 400f, 400f, 900f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.PLAYFAIR_DISPLAY, weight = 400, assetResName = "playfair_display")
            )
        ),
        FontFamilyRecord(
            id = FontIds.LORA,
            displayName = "Lora",
            familyName = "Lora",
            origin = FontOrigin.BUILT_IN,
            category = "serif",
            subsets = listOf("latin", "latin-ext", "cyrillic"),
            weights = listOf(400, 500, 600, 700),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 400f, 400f, 700f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.LORA, weight = 400, assetResName = "lora")
            )
        ),
        FontFamilyRecord(
            id = FontIds.JETBRAINS_MONO,
            displayName = "JetBrains Mono",
            familyName = "JetBrains Mono",
            origin = FontOrigin.BUILT_IN,
            category = "monospace",
            subsets = listOf("latin", "latin-ext", "cyrillic", "greek"),
            weights = listOf(300, 400, 500, 600, 700, 800),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 100f, 400f, 800f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.JETBRAINS_MONO, weight = 400, assetResName = "jetbrains_mono")
            )
        ),
        FontFamilyRecord(
            id = FontIds.FIRA_CODE,
            displayName = "Fira Code",
            familyName = "Fira Code",
            origin = FontOrigin.BUILT_IN,
            category = "monospace",
            subsets = listOf("latin", "latin-ext", "cyrillic", "greek"),
            weights = listOf(300, 400, 500, 600, 700),
            supportsItalic = false,
            isVariable = true,
            axes = listOf(FontAxisInfo("wght", "Weight", 300f, 400f, 700f)),
            licenseName = "SIL OFL 1.1",
            licenseUrl = "https://openfontlicense.org/",
            variants = listOf(
                FontVariantInfo(familyId = FontIds.FIRA_CODE, weight = 400, assetResName = "fira_code")
            )
        )
    )

    val licenseNotices: List<FontLicenseNotice> = entries.map { rec ->
        FontLicenseNotice(
            familyName = rec.displayName,
            fontId = rec.id,
            origin = rec.origin,
            licenseName = rec.licenseName,
            licenseUrl = rec.licenseUrl,
            notes = when (rec.id) {
                FontIds.SYSTEM_DEFAULT -> "Usa la familia sans-serif nativa configurada por Android en el dispositivo."
                FontIds.ROBOTO_FLEX -> "Google Fonts • Licencia Apache 2.0 (fuente variable OpenType)."
                else -> "Tipografía empaquetada localmente bajo ${rec.licenseName}."
            }
        )
    }

    fun resolveLegacyFontId(style: FontStyle): String = when (style) {
        FontStyle.DEFAULT -> FontIds.SYSTEM_DEFAULT
        FontStyle.GEOMETRIC -> FontIds.SPACE_GROTESK
        FontStyle.EDITORIAL -> FontIds.PLAYFAIR_DISPLAY
        FontStyle.MONO -> FontIds.JETBRAINS_MONO
    }

    fun resolveLegacyFontStyle(fontId: String): FontStyle = when (fontId) {
        FontIds.SPACE_GROTESK -> FontStyle.GEOMETRIC
        FontIds.PLAYFAIR_DISPLAY, FontIds.LORA -> FontStyle.EDITORIAL
        FontIds.JETBRAINS_MONO, FontIds.FIRA_CODE -> FontStyle.MONO
        else -> FontStyle.DEFAULT
    }

    fun resolveLyricsFontId(option: LyricsFontOption, fallbackFontId: String): String = when (option) {
        LyricsFontOption.APP -> fallbackFontId
        LyricsFontOption.DEFAULT -> FontIds.ROBOTO_FLEX
        LyricsFontOption.GEOMETRIC -> FontIds.SPACE_GROTESK
        LyricsFontOption.EDITORIAL -> FontIds.PLAYFAIR_DISPLAY
        LyricsFontOption.MONO -> FontIds.JETBRAINS_MONO
    }
}

/**
 * Presets tipográficos integrados de alta legibilidad.
 */
object DefaultTypographyPresets {
    val builtInPresets: List<TypographyPreset> = listOf(
        TypographyPreset(
            name = "Sistema",
            isBuiltIn = true,
            useSameForAll = true,
            allStyle = ZoneTypographyStyle(
                fontId = FontIds.SYSTEM_DEFAULT,
                fontName = "Fuente del sistema",
                weight = 400
            ),
            zoneStyles = TypographySystemSettings.defaultZoneStyles()
        ),
        TypographyPreset(
            name = "Moderno",
            isBuiltIn = true,
            useSameForAll = false,
            allStyle = ZoneTypographyStyle(fontId = FontIds.INTER, fontName = "Inter", weight = 400),
            zoneStyles = mapOf(
                FontZone.TITLES to ZoneTypographyStyle(FontIds.PLUS_JAKARTA_SANS, "Plus Jakarta Sans", weight = 700),
                FontZone.BODY to ZoneTypographyStyle(FontIds.INTER, "Inter", weight = 400),
                FontZone.PLAYER to ZoneTypographyStyle(FontIds.PLUS_JAKARTA_SANS, "Plus Jakarta Sans", weight = 700, sizeScalePercent = 104),
                FontZone.LYRICS to ZoneTypographyStyle(FontIds.INTER, "Inter", weight = 700),
                FontZone.TERMINAL to ZoneTypographyStyle(FontIds.JETBRAINS_MONO, "JetBrains Mono", weight = 400),
                FontZone.NUMBERS to ZoneTypographyStyle(FontIds.JETBRAINS_MONO, "JetBrains Mono", weight = 500)
            )
        ),
        TypographyPreset(
            name = "Minimalista",
            isBuiltIn = true,
            useSameForAll = false,
            allStyle = ZoneTypographyStyle(FontIds.NUNITO, "Nunito", weight = 400, letterSpacingEm = 0.01f),
            zoneStyles = mapOf(
                FontZone.TITLES to ZoneTypographyStyle(FontIds.INTER, "Inter", weight = 600),
                FontZone.BODY to ZoneTypographyStyle(FontIds.INTER, "Inter", weight = 400),
                FontZone.PLAYER to ZoneTypographyStyle(FontIds.POPPINS, "Poppins", weight = 600),
                FontZone.LYRICS to ZoneTypographyStyle(FontIds.INTER, "Inter", weight = 500),
                FontZone.TERMINAL to ZoneTypographyStyle(FontIds.FIRA_CODE, "Fira Code", weight = 400),
                FontZone.NUMBERS to ZoneTypographyStyle(FontIds.INTER, "Inter", weight = 500)
            )
        ),
        TypographyPreset(
            name = "Editorial",
            isBuiltIn = true,
            useSameForAll = false,
            allStyle = ZoneTypographyStyle(FontIds.LORA, "Lora", weight = 400),
            zoneStyles = mapOf(
                FontZone.TITLES to ZoneTypographyStyle(FontIds.PLAYFAIR_DISPLAY, "Playfair Display", weight = 700, sizeScalePercent = 106),
                FontZone.BODY to ZoneTypographyStyle(FontIds.LORA, "Lora", weight = 400, lineHeightMultiplier = 1.08f),
                FontZone.PLAYER to ZoneTypographyStyle(FontIds.PLAYFAIR_DISPLAY, "Playfair Display", weight = 700, sizeScalePercent = 105),
                FontZone.LYRICS to ZoneTypographyStyle(FontIds.PLAYFAIR_DISPLAY, "Playfair Display", weight = 600),
                FontZone.TERMINAL to ZoneTypographyStyle(FontIds.JETBRAINS_MONO, "JetBrains Mono", weight = 400),
                FontZone.NUMBERS to ZoneTypographyStyle(FontIds.LORA, "Lora", weight = 500)
            )
        ),
        TypographyPreset(
            name = "Código",
            isBuiltIn = true,
            useSameForAll = false,
            allStyle = ZoneTypographyStyle(FontIds.FIRA_CODE, "Fira Code", weight = 400),
            zoneStyles = mapOf(
                FontZone.TITLES to ZoneTypographyStyle(FontIds.SPACE_GROTESK, "Space Grotesk", weight = 700),
                FontZone.BODY to ZoneTypographyStyle(FontIds.JETBRAINS_MONO, "JetBrains Mono", weight = 400, sizeScalePercent = 96),
                FontZone.PLAYER to ZoneTypographyStyle(FontIds.SPACE_GROTESK, "Space Grotesk", weight = 700),
                FontZone.LYRICS to ZoneTypographyStyle(FontIds.JETBRAINS_MONO, "JetBrains Mono", weight = 600),
                FontZone.TERMINAL to ZoneTypographyStyle(FontIds.FIRA_CODE, "Fira Code", weight = 500),
                FontZone.NUMBERS to ZoneTypographyStyle(FontIds.FIRA_CODE, "Fira Code", weight = 600)
            )
        )
    )

    fun findByName(name: String, customPresets: List<TypographyPreset>): TypographyPreset? {
        val clean = name.trim()
        return (builtInPresets + customPresets).find { it.name.equals(clean, ignoreCase = true) }
    }

    fun applyPreset(
        current: TypographySystemSettings,
        preset: TypographyPreset
    ): TypographySystemSettings = current.copy(
        useSameForAll = preset.useSameForAll,
        allStyle = preset.allStyle.sanitized(),
        zoneStyles = if (preset.zoneStyles.isEmpty()) {
            TypographySystemSettings.defaultZoneStyles()
        } else {
            val base = TypographySystemSettings.defaultZoneStyles().toMutableMap()
            preset.zoneStyles.forEach { (zone, style) ->
                if (zone != FontZone.ALL) base[zone] = style.sanitized()
            }
            base
        },
        globalScalePercent = preset.globalScalePercent.coerceIn(80, 150),
        followSystemFontScale = preset.followSystemFontScale,
        activePresetName = preset.name
    )
}

/**
 * Serialización JSON segura y sin pérdida para TypographySystemSettings, presets y paquetes portables.
 */
object TypographySettingsCodec {
    private const val PACKAGE_VERSION = 1

    fun encodeZoneStyle(style: ZoneTypographyStyle): JSONObject = JSONObject().apply {
        val clean = style.sanitized()
        put("fontId", clean.fontId)
        put("fontName", clean.fontName)
        put("sizeScalePercent", clean.sizeScalePercent)
        put("weight", clean.weight)
        clean.variableWght?.let { put("variableWght", it.toDouble()) }
        clean.variableSlant?.let { put("variableSlant", it.toDouble()) }
        put("italic", clean.italic)
        put("letterSpacingEm", clean.letterSpacingEm.toDouble())
        put("lineHeightMultiplier", clean.lineHeightMultiplier.toDouble())
        put("colorMode", clean.colorMode.key)
        put("customColorHex", clean.customColorHex)
        put("textTransform", clean.textTransform.key)
    }

    fun decodeZoneStyle(obj: JSONObject?, fallback: ZoneTypographyStyle = ZoneTypographyStyle()): ZoneTypographyStyle {
        if (obj == null) return fallback
        val varWght = if (obj.has("variableWght") && !obj.isNull("variableWght")) {
            obj.optDouble("variableWght").toFloat().takeIf { !it.isNaN() }
        } else null
        val varSlant = if (obj.has("variableSlant") && !obj.isNull("variableSlant")) {
            obj.optDouble("variableSlant").toFloat().takeIf { !it.isNaN() }
        } else null
        return ZoneTypographyStyle(
            fontId = obj.optString("fontId", fallback.fontId).ifBlank { fallback.fontId },
            fontName = obj.optString("fontName", fallback.fontName).ifBlank { fallback.fontName },
            sizeScalePercent = obj.optInt("sizeScalePercent", fallback.sizeScalePercent),
            weight = obj.optInt("weight", fallback.weight),
            variableWght = varWght,
            variableSlant = varSlant,
            italic = obj.optBoolean("italic", fallback.italic),
            letterSpacingEm = obj.optDouble("letterSpacingEm", fallback.letterSpacingEm.toDouble()).toFloat(),
            lineHeightMultiplier = obj.optDouble("lineHeightMultiplier", fallback.lineHeightMultiplier.toDouble()).toFloat(),
            colorMode = ZoneColorMode.fromKey(obj.optString("colorMode", fallback.colorMode.key)),
            customColorHex = obj.optString("customColorHex", fallback.customColorHex),
            textTransform = ZoneTextTransform.fromKey(obj.optString("textTransform", fallback.textTransform.key))
        ).sanitized()
    }

    fun encodePreset(preset: TypographyPreset): JSONObject = JSONObject().apply {
        put("name", preset.name)
        put("useSameForAll", preset.useSameForAll)
        put("allStyle", encodeZoneStyle(preset.allStyle))
        put("globalScalePercent", preset.globalScalePercent)
        put("followSystemFontScale", preset.followSystemFontScale)
        put("zoneStyles", JSONObject().apply {
            preset.zoneStyles.forEach { (zone, st) ->
                if (zone != FontZone.ALL) put(zone.key, encodeZoneStyle(st))
            }
        })
    }

    fun decodePreset(obj: JSONObject?, isBuiltIn: Boolean = false): TypographyPreset? {
        if (obj == null) return null
        val name = obj.optString("name").trim()
        if (name.isEmpty()) return null
        val allStyle = decodeZoneStyle(obj.optJSONObject("allStyle"))
        val zonesObj = obj.optJSONObject("zoneStyles")
        val zones = TypographySystemSettings.defaultZoneStyles().toMutableMap()
        if (zonesObj != null) {
            FontZone.entries.filter { it != FontZone.ALL }.forEach { zone ->
                zonesObj.optJSONObject(zone.key)?.let { zJson ->
                    zones[zone] = decodeZoneStyle(zJson, TypographySystemSettings.defaultStyleFor(zone))
                }
            }
        }
        return TypographyPreset(
            name = name,
            isBuiltIn = isBuiltIn,
            useSameForAll = obj.optBoolean("useSameForAll", true),
            allStyle = allStyle,
            zoneStyles = zones,
            globalScalePercent = obj.optInt("globalScalePercent", 100).coerceIn(80, 150),
            followSystemFontScale = obj.optBoolean("followSystemFontScale", true)
        )
    }

    fun encodeSettings(settings: TypographySystemSettings): String = JSONObject().apply {
        put("useSameForAll", settings.useSameForAll)
        put("allStyle", encodeZoneStyle(settings.allStyle))
        put("zoneStyles", JSONObject().apply {
            FontZone.entries.filter { it != FontZone.ALL }.forEach { zone ->
                val st = settings.zoneStyles[zone] ?: TypographySystemSettings.defaultStyleFor(zone)
                put(zone.key, encodeZoneStyle(st))
            }
        })
        put("globalScalePercent", settings.globalScalePercent.coerceIn(80, 150))
        put("followSystemFontScale", settings.followSystemFontScale)
        put("internetSearchEnabled", settings.internetSearchEnabled)
        put("activePresetName", settings.activePresetName)
        put("customPresets", JSONArray().apply {
            settings.customPresets.forEach { put(encodePreset(it)) }
        })
    }.toString()

    fun decodeSettings(raw: String?): TypographySystemSettings {
        if (raw.isNullOrBlank()) return TypographySystemSettings()
        return runCatching {
            val obj = JSONObject(raw)
            val allStyle = decodeZoneStyle(obj.optJSONObject("allStyle"))
            val zonesObj = obj.optJSONObject("zoneStyles")
            val zones = TypographySystemSettings.defaultZoneStyles().toMutableMap()
            if (zonesObj != null) {
                FontZone.entries.filter { it != FontZone.ALL }.forEach { zone ->
                    zonesObj.optJSONObject(zone.key)?.let { zObj ->
                        zones[zone] = decodeZoneStyle(zObj, TypographySystemSettings.defaultStyleFor(zone))
                    }
                }
            }
            val presetsArr = obj.optJSONArray("customPresets")
            val presets = mutableListOf<TypographyPreset>()
            if (presetsArr != null) {
                for (i in 0 until presetsArr.length()) {
                    decodePreset(presetsArr.optJSONObject(i), isBuiltIn = false)?.let { presets += it }
                }
            }
            TypographySystemSettings(
                useSameForAll = obj.optBoolean("useSameForAll", true),
                allStyle = allStyle,
                zoneStyles = zones,
                globalScalePercent = obj.optInt("globalScalePercent", 100).coerceIn(80, 150),
                followSystemFontScale = obj.optBoolean("followSystemFontScale", true),
                internetSearchEnabled = obj.optBoolean("internetSearchEnabled", false),
                activePresetName = obj.optString("activePresetName", "Sistema").ifBlank { "Sistema" },
                customPresets = presets
            )
        }.getOrElse { TypographySystemSettings() }
    }

    fun encodeAxes(axes: List<FontAxisInfo>): String = JSONArray().apply {
        axes.forEach { axis ->
            put(
                JSONObject().apply {
                    put("tag", axis.tag)
                    put("name", axis.name)
                    put("min", axis.minValue.toDouble())
                    put("default", axis.defaultValue.toDouble())
                    put("max", axis.maxValue.toDouble())
                }
            )
        }
    }.toString()

    fun decodeAxes(raw: String?): List<FontAxisInfo> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val tag = o.optString("tag").trim()
                    if (tag.isNotEmpty()) {
                        add(
                            FontAxisInfo(
                                tag = tag,
                                name = o.optString("name", tag),
                                minValue = o.optDouble("min", 100.0).toFloat(),
                                defaultValue = o.optDouble("default", 400.0).toFloat(),
                                maxValue = o.optDouble("max", 900.0).toFloat()
                            )
                        )
                    }
                }
            }
        }.getOrElse { emptyList() }
    }

    /**
     * Exporta un paquete JSON portable de tipografía (configuración + presets).
     */
    fun encodeTypographyPackage(settings: TypographySystemSettings, packageName: String = "MuZicBit Tipografía"): String {
        return JSONObject().apply {
            put("zephyrTypographyPackageVersion", PACKAGE_VERSION)
            put("app", "MuZicBit")
            put("packageName", packageName)
            put("exportedAtEpochMs", System.currentTimeMillis())
            put("settings", JSONObject(encodeSettings(settings)))
        }.toString(2)
    }

    /**
     * Importa un paquete JSON de tipografía validando su esquema.
     * No activa la búsqueda en internet automáticamente si el paquete intenta encenderla sin permiso.
     */
    fun decodeTypographyPackage(rawJson: String?): TypographySystemSettings? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(rawJson)
            val version = obj.optInt("zephyrTypographyPackageVersion", -1)
            val settingsObj = when {
                version >= 1 -> obj.optJSONObject("settings")
                obj.has("allStyle") && obj.has("zoneStyles") -> obj
                else -> null
            } ?: return null
            val decoded = decodeSettings(settingsObj.toString())
            decoded.copy(internetSearchEnabled = false)
        }.getOrNull()
    }
}
