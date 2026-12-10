package com.example.model

import org.json.JSONObject

/**
 * Presets visuales del sistema propio de iconos vectoriales (AppIcons).
 */
enum class AppIconStyle(val key: String, val label: String, val description: String) {
    MINIMAL("minimal", "Minimal", "Trazo fino, solo contorno monocromo"),
    MODERN("modern", "Moderno", "Esquinas suaves y relleno duotono con acento"),
    BOLD("bold", "Bold", "Trazo grueso y relleno sólido"),
    SHARP("sharp", "Sharp", "Ángulos rectos y líneas definidas"),
    CUSTOM("custom", "Personalizado", "Grosor, redondez, relleno y color manual");

    companion object {
        fun fromKey(key: String?): AppIconStyle? = when (key?.trim()?.lowercase()) {
            "minimal", "minimo", "mínimo" -> MINIMAL
            "modern", "moderno", "default" -> MODERN
            "bold", "grueso", "solid" -> BOLD
            "sharp", "recto" -> SHARP
            "custom", "personalizado" -> CUSTOM
            else -> null
        }
    }
}

enum class AppIconFillMode(val key: String, val label: String) {
    OUTLINE("outline", "Contorno"),
    FILLED("filled", "Relleno"),
    DUOTONE("duotone", "Duotono");

    companion object {
        fun fromKey(key: String?): AppIconFillMode? = when (key?.trim()?.lowercase()) {
            "outline", "contorno", "stroke" -> OUTLINE
            "filled", "fill", "relleno", "solid" -> FILLED
            "duotone", "duo", "duotono" -> DUOTONE
            else -> null
        }
    }
}

enum class AppIconColorMode(val key: String, val label: String) {
    AUTO("auto", "Monocromo (Tema)"),
    ACCENT("accent", "Acento del tema"),
    CUSTOM("custom", "Color HEX");

    companion object {
        fun fromKey(key: String?): AppIconColorMode? = when (key?.trim()?.lowercase()) {
            "auto", "mono", "monocromo", "theme" -> AUTO
            "accent", "acento" -> ACCENT
            "custom", "hex", "personalizado" -> CUSTOM
            else -> null
        }
    }
}

/**
 * Configuración completa del motor propio de iconos vectoriales.
 */
data class IconCustomizationSettings(
    val style: AppIconStyle = AppIconStyle.MODERN,
    val strokeWidthDp: Float = 1.9f,
    val cornerRoundnessPercent: Int = 85,
    val fillMode: AppIconFillMode = AppIconFillMode.DUOTONE,
    val fillOpacityPercent: Int = 24,
    val colorMode: AppIconColorMode = AppIconColorMode.AUTO,
    val customColorHex: String = "#00E5FF",
    val activePackName: String = PACK_BUILTIN
) {
    fun effectiveStrokeWidthDp(): Float = when (style) {
        AppIconStyle.MINIMAL -> 1.4f
        AppIconStyle.MODERN -> 1.9f
        AppIconStyle.BOLD -> 2.35f
        AppIconStyle.SHARP -> 1.85f
        AppIconStyle.CUSTOM -> strokeWidthDp.coerceIn(0.8f, 3.2f)
    }

    fun effectiveRoundnessPercent(): Int = when (style) {
        AppIconStyle.MINIMAL -> 75
        AppIconStyle.MODERN -> 90
        AppIconStyle.BOLD -> 65
        AppIconStyle.SHARP -> 0
        AppIconStyle.CUSTOM -> cornerRoundnessPercent.coerceIn(0, 100)
    }

    fun effectiveFillMode(): AppIconFillMode = when (style) {
        AppIconStyle.MINIMAL -> AppIconFillMode.OUTLINE
        AppIconStyle.MODERN -> AppIconFillMode.DUOTONE
        AppIconStyle.BOLD -> AppIconFillMode.FILLED
        AppIconStyle.SHARP -> AppIconFillMode.OUTLINE
        AppIconStyle.CUSTOM -> fillMode
    }

    fun effectiveFillAlpha(): Float = when (style) {
        AppIconStyle.MINIMAL -> 0f
        AppIconStyle.MODERN -> 0.24f
        AppIconStyle.BOLD -> 1f
        AppIconStyle.SHARP -> 0f
        AppIconStyle.CUSTOM -> (fillOpacityPercent.coerceIn(0, 100) / 100f)
    }

    fun effectiveColorMode(): AppIconColorMode = when (style) {
        AppIconStyle.MINIMAL, AppIconStyle.MODERN, AppIconStyle.BOLD, AppIconStyle.SHARP -> AppIconColorMode.AUTO
        AppIconStyle.CUSTOM -> colorMode
    }

    companion object {
        const val PACK_BUILTIN = "builtin"
    }
}

object IconSettingsCodec {
    fun encode(settings: IconCustomizationSettings): JSONObject = JSONObject().apply {
        put("style", settings.style.key)
        put("strokeWidthDp", settings.strokeWidthDp.coerceIn(0.8f, 3.2f).toDouble())
        put("cornerRoundnessPercent", settings.cornerRoundnessPercent.coerceIn(0, 100))
        put("fillMode", settings.fillMode.key)
        put("fillOpacityPercent", settings.fillOpacityPercent.coerceIn(0, 100))
        put("colorMode", settings.colorMode.key)
        put("customColorHex", settings.customColorHex)
        put("activePackName", settings.activePackName.ifBlank { IconCustomizationSettings.PACK_BUILTIN })
    }

    fun decode(obj: JSONObject?): IconCustomizationSettings {
        if (obj == null) return IconCustomizationSettings()
        return IconCustomizationSettings(
            style = AppIconStyle.fromKey(obj.optString("style", AppIconStyle.MODERN.key))
                ?: AppIconStyle.MODERN,
            strokeWidthDp = obj.optDouble("strokeWidthDp", 1.9).toFloat().coerceIn(0.8f, 3.2f),
            cornerRoundnessPercent = obj.optInt("cornerRoundnessPercent", 85).coerceIn(0, 100),
            fillMode = AppIconFillMode.fromKey(obj.optString("fillMode", AppIconFillMode.DUOTONE.key))
                ?: AppIconFillMode.DUOTONE,
            fillOpacityPercent = obj.optInt("fillOpacityPercent", 24).coerceIn(0, 100),
            colorMode = AppIconColorMode.fromKey(obj.optString("colorMode", AppIconColorMode.AUTO.key))
                ?: AppIconColorMode.AUTO,
            customColorHex = normalizeHexColor(obj.optString("customColorHex", "#00E5FF")),
            activePackName = obj.optString("activePackName", IconCustomizationSettings.PACK_BUILTIN)
                .ifBlank { IconCustomizationSettings.PACK_BUILTIN }
        )
    }

    fun normalizeHexColor(raw: String): String {
        val cleaned = raw.trim().removePrefix("#").uppercase()
        return if (Regex("^[0-9A-F]{6}$").matches(cleaned)) "#$cleaned" else "#00E5FF"
    }
}

/**
 * Catálogo unificado de iconos vectoriales propios de MuZicBit (viewBox 24x24).
 * Cada entrada define trazado de contorno, geometría rellena y capa duotono opcional.
 */
enum class AppIcon(
    val key: String,
    val label: String,
    val outlinePath: String,
    val filledPath: String = outlinePath,
    val accentPath: String = ""
) {
    PLAY(
        key = "play",
        label = "Reproducir",
        outlinePath = "M7,5 L19,12 L7,19 Z",
        filledPath = "M7,4.5 L20,12 L7,19.5 Z"
    ),
    PLAY_CIRCLE(
        key = "play_circle",
        label = "Reproducir en círculo",
        outlinePath = "M12,2 A10,10 0 1,0 12,22 A10,10 0 1,0 12,2 Z M10,8.5 L16,12 L10,15.5 Z",
        filledPath = "M12,2 A10,10 0 1,0 12,22 A10,10 0 1,0 12,2 Z",
        accentPath = "M10,8.5 L16,12 L10,15.5 Z"
    ),
    PAUSE(
        key = "pause",
        label = "Pausa",
        outlinePath = "M7,5 H10 V19 H7 Z M14,5 H17 V19 H14 Z",
        filledPath = "M6.5,5 H10.5 V19 H6.5 Z M13.5,5 H17.5 V19 H13.5 Z"
    ),
    SKIP_NEXT(
        key = "skip_next",
        label = "Siguiente",
        outlinePath = "M6,6 L14,12 L6,18 Z M17,6 V18",
        filledPath = "M5.5,5.5 L14.5,12 L5.5,18.5 Z M16.5,6 H18.5 V18 H16.5 Z"
    ),
    SKIP_PREVIOUS(
        key = "skip_previous",
        label = "Anterior",
        outlinePath = "M18,6 L10,12 L18,18 Z M7,6 V18",
        filledPath = "M18.5,5.5 L9.5,12 L18.5,18.5 Z M5.5,6 H7.5 V18 H5.5 Z"
    ),
    SHUFFLE(
        key = "shuffle",
        label = "Aleatorio",
        outlinePath = "M3,7 H7 L15,17 H21 M18,14 L21,17 L18,20 M3,17 H7 L10,13.5 M14,10.5 L15,7 H21 M18,4 L21,7 L18,10"
    ),
    REPEAT(
        key = "repeat",
        label = "Repetir",
        outlinePath = "M17,2 L20,5 L17,8 M4,11 V8 A3,3 0 0,1 7,5 H20 M7,22 L4,19 L7,16 M20,13 V16 A3,3 0 0,1 17,19 H4"
    ),
    REPEAT_ONE(
        key = "repeat_one",
        label = "Repetir una",
        outlinePath = "M17,2 L20,5 L17,8 M4,11 V8 A3,3 0 0,1 7,5 H20 M7,22 L4,19 L7,16 M20,13 V16 A3,3 0 0,1 17,19 H4 M11,10 L12.5,9 V15 M11,15 H14"
    ),
    QUEUE(
        key = "queue",
        label = "Cola",
        outlinePath = "M3,6 H15 M3,10 H15 M3,14 H11 M16,13 L21,16 L16,19 Z",
        filledPath = "M3,5.5 H15 V7.5 H3 Z M3,9.5 H15 V11.5 H3 Z M3,13.5 H11 V15.5 H3 Z M16,12.5 L21.5,16 L16,19.5 Z"
    ),
    LYRICS(
        key = "lyrics",
        label = "Letras",
        outlinePath = "M4,4 H20 V16 H8 L4,20 Z M8,8 H16 M8,12 H13",
        filledPath = "M3.5,3.5 H20.5 V16.5 H8 L3.5,20.5 Z",
        accentPath = "M7.5,8 H16.5 V9.5 H7.5 Z M7.5,11.5 H13.5 V13 H7.5 Z"
    ),
    EQUALIZER(
        key = "equalizer",
        label = "Ecualizador",
        outlinePath = "M5,20 V12 M12,20 V4 M19,20 V9 M3,12 H7 M10,8 H14 M17,13 H21",
        filledPath = "M4,11 H7.5 V20 H4 Z M10.25,4 H13.75 V20 H10.25 Z M16.5,8.5 H20 V20 H16.5 Z"
    ),
    GRAPHIC_EQ(
        key = "graphic_eq",
        label = "Espectro",
        outlinePath = "M4,10 V14 M8,6 V18 M12,3 V21 M16,7 V17 M20,10 V14"
    ),
    TUNE(
        key = "tune",
        label = "Ajuste fino",
        outlinePath = "M3,6 H10 M14,6 H21 M10,4 V8 M3,12 H14 M18,12 H21 M14,10 V14 M3,18 H8 M12,18 H21 M8,16 V20"
    ),
    DJ(
        key = "dj",
        label = "Modo DJ / Crossfade",
        outlinePath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z M12,9 A3,3 0 1,0 12,15 A3,3 0 1,0 12,9 Z M18,5 L14.5,10.5",
        filledPath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z",
        accentPath = "M12,9 A3,3 0 1,0 12,15 A3,3 0 1,0 12,9 Z"
    ),
    FAVORITE(
        key = "favorite",
        label = "Favorito",
        outlinePath = "M12,20.3 L4.8,13.5 A4.6,4.6 0 0,1 11.4,7 L12,7.7 L12.6,7 A4.6,4.6 0 0,1 19.2,13.5 Z",
        filledPath = "M12,20.8 L4.4,13.6 A5,5 0 0,1 11.5,6.6 L12,7.2 L12.5,6.6 A5,5 0 0,1 19.6,13.6 Z"
    ),
    FAVORITE_BORDER(
        key = "favorite_border",
        label = "Añadir a favoritos",
        outlinePath = "M12,20.3 L4.8,13.5 A4.6,4.6 0 0,1 11.4,7 L12,7.7 L12.6,7 A4.6,4.6 0 0,1 19.2,13.5 Z",
        filledPath = "M12,20.3 L4.8,13.5 A4.6,4.6 0 0,1 11.4,7 L12,7.7 L12.6,7 A4.6,4.6 0 0,1 19.2,13.5 Z"
    ),
    STAR(
        key = "star",
        label = "Estrella llena",
        outlinePath = "M12,3 L14.8,8.8 L21,9.7 L16.5,14.1 L17.6,20.3 L12,17.4 L6.4,20.3 L7.5,14.1 L3,9.7 L9.2,8.8 Z",
        filledPath = "M12,3 L14.8,8.8 L21,9.7 L16.5,14.1 L17.6,20.3 L12,17.4 L6.4,20.3 L7.5,14.1 L3,9.7 L9.2,8.8 Z"
    ),
    STAR_BORDER(
        key = "star_border",
        label = "Estrella vacía",
        outlinePath = "M12,3 L14.8,8.8 L21,9.7 L16.5,14.1 L17.6,20.3 L12,17.4 L6.4,20.3 L7.5,14.1 L3,9.7 L9.2,8.8 Z",
        filledPath = "M12,3 L14.8,8.8 L21,9.7 L16.5,14.1 L17.6,20.3 L12,17.4 L6.4,20.3 L7.5,14.1 L3,9.7 L9.2,8.8 Z"
    ),
    STAR_HALF(
        key = "star_half",
        label = "Media estrella",
        outlinePath = "M12,3 L14.8,8.8 L21,9.7 L16.5,14.1 L17.6,20.3 L12,17.4 L6.4,20.3 L7.5,14.1 L3,9.7 L9.2,8.8 Z",
        filledPath = "M12,3 L9.2,8.8 L3,9.7 L7.5,14.1 L6.4,20.3 L12,17.4 Z",
        accentPath = "M12,3 L9.2,8.8 L3,9.7 L7.5,14.1 L6.4,20.3 L12,17.4 Z"
    ),
    ALBUM(
        key = "album",
        label = "Álbum",
        outlinePath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z M12,9 A3,3 0 1,0 12,15 A3,3 0 1,0 12,9 Z",
        filledPath = "M12,2.5 A9.5,9.5 0 1,0 12,21.5 A9.5,9.5 0 1,0 12,2.5 Z",
        accentPath = "M12,9 A3,3 0 1,0 12,15 A3,3 0 1,0 12,9 Z"
    ),
    ARTIST(
        key = "artist",
        label = "Artista",
        outlinePath = "M12,4 A4,4 0 1,0 12,12 A4,4 0 1,0 12,4 Z M5,20 C5,16.5 8,14.5 12,14.5 C16,14.5 19,16.5 19,20",
        filledPath = "M12,4 A4,4 0 1,0 12,12 A4,4 0 1,0 12,4 Z M4.5,20.5 C4.5,16.2 7.8,14 12,14 C16.2,14 19.5,16.2 19.5,20.5 Z"
    ),
    PLAYLIST(
        key = "playlist",
        label = "Playlist",
        outlinePath = "M3,6 H14 M3,11 H14 M3,16 H10 M17,6 V15 A2.5,2.5 0 1,1 14.5,12.5 A2.5,2.5 0 0,1 17,15 M17,6 L21,7",
        filledPath = "M3,5.5 H14 V7.5 H3 Z M3,10.5 H14 V12.5 H3 Z M3,15.5 H10 V17.5 H3 Z M16.5,5.5 L21,6.8 V8.8 L18,8 V15.5 A2.5,2.5 0 1,1 15.5,13 A2.5,2.5 0 0,1 16.5,13.2 Z"
    ),
    PLAYLIST_ADD(
        key = "playlist_add",
        label = "Añadir a playlist",
        outlinePath = "M3,7 H14 M3,12 H14 M3,17 H10 M17,12 V20 M13,16 H21"
    ),
    PLAYLIST_PLAY(
        key = "playlist_play",
        label = "Reproducir lista",
        outlinePath = "M3,6 H15 M3,11 H15 M3,16 H11 M16,14 L21,17 L16,20 Z"
    ),
    FOLDER(
        key = "folder",
        label = "Carpeta",
        outlinePath = "M3,6 A2,2 0 0,1 5,4 H9.5 L11.5,6.5 H19 A2,2 0 0,1 21,8.5 V18 A2,2 0 0,1 19,20 H5 A2,2 0 0,1 3,18 Z",
        filledPath = "M3,5.5 A2,2 0 0,1 5,3.5 H9.6 L11.8,6 H19 A2,2 0 0,1 21,8 V18 A2,2 0 0,1 19,20 H5 A2,2 0 0,1 3,18 Z"
    ),
    FOLDER_OPEN(
        key = "folder_open",
        label = "Carpeta abierta",
        outlinePath = "M3,7 A2,2 0 0,1 5,5 H9.5 L11.5,7.5 H19 A2,2 0 0,1 20.5,9.5 L21,11 H6 L3.5,19 H18.5 L21,11 M3,7 V18.5",
        filledPath = "M3,6.5 A2,2 0 0,1 5,4.5 H9.6 L11.6,7 H19 A2,2 0 0,1 21,9 V10.5 H5.5 L3,19 Z M5.8,11.5 H21 L18.7,19.5 H3.6 Z"
    ),
    FOLDER_SPECIAL(
        key = "folder_special",
        label = "Carpeta especial",
        outlinePath = "M3,6 A2,2 0 0,1 5,4 H9.5 L11.5,6.5 H19 A2,2 0 0,1 21,8.5 V18 A2,2 0 0,1 19,20 H5 A2,2 0 0,1 3,18 Z M15,10 L16,12.2 L18.3,12.5 L16.6,14.1 L17,16.5 L15,15.3 L13,16.5 L13.4,14.1 L11.7,12.5 L14,12.2 Z"
    ),
    CREATE_NEW_FOLDER(
        key = "create_new_folder",
        label = "Nueva carpeta",
        outlinePath = "M3,6 A2,2 0 0,1 5,4 H9.5 L11.5,6.5 H19 A2,2 0 0,1 21,8.5 V18 A2,2 0 0,1 19,20 H5 A2,2 0 0,1 3,18 Z M12,10.5 V15.5 M9.5,13 H14.5"
    ),
    SEARCH(
        key = "search",
        label = "Buscar",
        outlinePath = "M10.5,4 A6.5,6.5 0 1,0 10.5,17 A6.5,6.5 0 1,0 10.5,4 Z M15.4,15.4 L20.5,20.5",
        filledPath = "M10.5,4 A6.5,6.5 0 1,0 10.5,17 A6.5,6.5 0 1,0 10.5,4 Z",
        accentPath = "M10.5,6.5 A4,4 0 1,0 10.5,14.5 A4,4 0 1,0 10.5,6.5 Z"
    ),
    SETTINGS(
        key = "settings",
        label = "Ajustes",
        outlinePath = "M12,8.5 A3.5,3.5 0 1,0 12,15.5 A3.5,3.5 0 1,0 12,8.5 Z M12,3 V5.2 M12,18.8 V21 M3,12 H5.2 M18.8,12 H21 M5.6,5.6 L7.2,7.2 M16.8,16.8 L18.4,18.4 M18.4,5.6 L16.8,7.2 M7.2,16.8 L5.6,18.4 M12,5.3 A6.7,6.7 0 1,0 12,18.7 A6.7,6.7 0 1,0 12,5.3 Z",
        filledPath = "M12,5 A7,7 0 1,0 12,19 A7,7 0 1,0 12,5 Z M12,8.8 A3.2,3.2 0 1,1 12,15.2 A3.2,3.2 0 1,1 12,8.8 Z",
        accentPath = "M12,8.5 A3.5,3.5 0 1,0 12,15.5 A3.5,3.5 0 1,0 12,8.5 Z"
    ),
    TERMINAL(
        key = "terminal",
        label = "Terminal",
        outlinePath = "M3,5 A2,2 0 0,1 5,3 H19 A2,2 0 0,1 21,5 V19 A2,2 0 0,1 19,21 H5 A2,2 0 0,1 3,19 Z M7,9 L11,12 L7,15 M12.5,15 H17",
        filledPath = "M3,5 A2,2 0 0,1 5,3 H19 A2,2 0 0,1 21,5 V19 A2,2 0 0,1 19,21 H5 A2,2 0 0,1 3,19 Z",
        accentPath = "M7,9 L11,12 L7,15 M12.5,15 H17"
    ),
    DOWNLOAD(
        key = "download",
        label = "Descargar",
        outlinePath = "M12,4 V15 M7.5,11 L12,15.5 L16.5,11 M5,19 H19"
    ),
    UPLOAD(
        key = "upload",
        label = "Subir",
        outlinePath = "M12,16 V5 M7.5,9 L12,4.5 L16.5,9 M5,19 H19"
    ),
    UPLOAD_FILE(
        key = "upload_file",
        label = "Importar archivo",
        outlinePath = "M6,3 H14 L19,8 V21 H6 Z M14,3 V8 H19 M12,17 V11 M9.5,13.5 L12,11 L14.5,13.5"
    ),
    MORE_VERT(
        key = "more_vert",
        label = "Más opciones",
        outlinePath = "M12,5.5 A1.2,1.2 0 1,0 12,7.9 A1.2,1.2 0 1,0 12,5.5 Z M12,10.8 A1.2,1.2 0 1,0 12,13.2 A1.2,1.2 0 1,0 12,10.8 Z M12,16.1 A1.2,1.2 0 1,0 12,18.5 A1.2,1.2 0 1,0 12,16.1 Z"
    ),
    MORE_HORIZ(
        key = "more_horiz",
        label = "Más",
        outlinePath = "M5.5,12 A1.2,1.2 0 1,0 7.9,12 A1.2,1.2 0 1,0 5.5,12 Z M10.8,12 A1.2,1.2 0 1,0 13.2,12 A1.2,1.2 0 1,0 10.8,12 Z M16.1,12 A1.2,1.2 0 1,0 18.5,12 A1.2,1.2 0 1,0 16.1,12 Z"
    ),
    MUSIC_NOTE(
        key = "music_note",
        label = "Nota musical",
        outlinePath = "M12,4 V16 A3,3 0 1,1 9,13 A3,3 0 0,1 12,16 M12,4 L18,5.5 V9 L12,7.5",
        filledPath = "M11.5,3.5 L18.5,5.2 V9.2 L13.5,8 V16.2 A3.3,3.3 0 1,1 10.2,12.9 A3.3,3.3 0 0,1 11.5,13.2 Z"
    ),
    LIBRARY_MUSIC(
        key = "library_music",
        label = "Biblioteca musical",
        outlinePath = "M6,4 H20 V17 H6 Z M3,8 V20 H16 M12,13.5 A1.8,1.8 0 1,1 8.4,13.5 A1.8,1.8 0 1,1 12,13.5 M12,13.5 V7.5 L16,8.5",
        filledPath = "M6,3.5 H20.5 V17.5 H6 Z M2.5,7.5 H4.5 V19.5 H16.5 V21.5 H2.5 Z",
        accentPath = "M10.2,11.7 A1.8,1.8 0 1,0 10.2,15.3 A1.8,1.8 0 1,0 10.2,11.7 Z"
    ),
    LIBRARY_ADD(
        key = "library_add",
        label = "Añadir a biblioteca",
        outlinePath = "M6,4 H20 V17 H6 Z M3,8 V20 H16 M13,8 V13 M10.5,10.5 H15.5"
    ),
    MENU(
        key = "menu",
        label = "Menú",
        outlinePath = "M4,6.5 H20 M4,12 H20 M4,17.5 H20"
    ),
    ARROW_BACK(
        key = "arrow_back",
        label = "Atrás",
        outlinePath = "M19,12 H5 M11,6 L5,12 L11,18"
    ),
    CHEVRON_RIGHT(
        key = "chevron_right",
        label = "Siguiente paso",
        outlinePath = "M9,6 L15,12 L9,18"
    ),
    ARROW_UP(
        key = "arrow_up",
        label = "Subir",
        outlinePath = "M12,19 V5 M6,11 L12,5 L18,11"
    ),
    ARROW_DOWN(
        key = "arrow_down",
        label = "Bajar",
        outlinePath = "M12,5 V19 M6,13 L12,19 L18,13"
    ),
    EXPAND_LESS(
        key = "expand_less",
        label = "Contraer",
        outlinePath = "M6,15 L12,9 L18,15"
    ),
    EXPAND_MORE(
        key = "expand_more",
        label = "Expandir",
        outlinePath = "M6,9 L12,15 L18,9"
    ),
    ADD(
        key = "add",
        label = "Añadir",
        outlinePath = "M12,5 V19 M5,12 H19"
    ),
    CLOSE(
        key = "close",
        label = "Cerrar",
        outlinePath = "M6,6 L18,18 M18,6 L6,18"
    ),
    EDIT(
        key = "edit",
        label = "Editar",
        outlinePath = "M4,20 H8 L18.5,9.5 L14.5,5.5 L4,16 Z M13,7 L17,11"
    ),
    SAVE(
        key = "save",
        label = "Guardar",
        outlinePath = "M4,4 H17 L20,7 V20 H4 Z M7,4 V9 H15 V4 M8,20 V14 H16 V20"
    ),
    DELETE(
        key = "delete",
        label = "Eliminar",
        outlinePath = "M5,6 H19 M9,6 V4 H15 V6 M7,6 L8,20 H16 L17,6 M10,10 V16 M14,10 V16"
    ),
    COPY(
        key = "copy",
        label = "Copiar",
        outlinePath = "M8,8 H19 V20 H8 Z M5,15 V5 A1,1 0 0,1 6,4 H16"
    ),
    PASTE(
        key = "paste",
        label = "Pegar",
        outlinePath = "M9,4 H15 V7 H9 Z M5,5.5 H9 M15,5.5 H19 V20 H5 V5.5"
    ),
    MOVE_FILE(
        key = "move_file",
        label = "Mover",
        outlinePath = "M4,5 H11 L13,7 H20 V19 H4 Z M9,13 H16 M13,10 L16,13 L13,16"
    ),
    RENAME(
        key = "rename",
        label = "Renombrar",
        outlinePath = "M4,17 L15,6 L18,9 L7,20 H4 Z M13,20 H20"
    ),
    SELECT_ALL(
        key = "select_all",
        label = "Seleccionar todo",
        outlinePath = "M4,4 H7 M10,4 H14 M17,4 H20 M4,20 H7 M10,20 H14 M17,20 H20 M4,10 V14 M20,10 V14 M8,8 H16 V16 H8 Z"
    ),
    REFRESH(
        key = "refresh",
        label = "Recargar",
        outlinePath = "M19,8 A7.5,7.5 0 1,0 19.5,14 M15,8 H19.5 V3.5"
    ),
    SYNC(
        key = "sync",
        label = "Sincronizar",
        outlinePath = "M19,8 A7.5,7.5 0 0,0 6.5,6.5 M16,8 H19.5 V4.5 M5,16 A7.5,7.5 0 0,0 17.5,17.5 M8,16 H4.5 V19.5"
    ),
    RESTART(
        key = "restart",
        label = "Reiniciar",
        outlinePath = "M12,5 A7,7 0 1,1 6.5,16.5 M8,5 H12 V9"
    ),
    RESTORE(
        key = "restore",
        label = "Restaurar",
        outlinePath = "M12,5 A7,7 0 1,1 6.5,16.5 M8,5 H12 V9 M12,9 V12.5 L14.5,14"
    ),
    CHECK_CIRCLE(
        key = "check_circle",
        label = "Confirmado",
        outlinePath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z M8,12.5 L11,15.5 L16.5,9.5",
        filledPath = "M12,2.5 A9.5,9.5 0 1,0 12,21.5 A9.5,9.5 0 1,0 12,2.5 Z",
        accentPath = "M8,12.5 L11,15.5 L16.5,9.5"
    ),
    RADIO_UNCHECKED(
        key = "radio_unchecked",
        label = "Sin marcar",
        outlinePath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z"
    ),
    DRAG_HANDLE(
        key = "drag_handle",
        label = "Reordenar",
        outlinePath = "M5,9 H19 M5,15 H19"
    ),
    VISIBILITY(
        key = "visibility",
        label = "Visible",
        outlinePath = "M2,12 C5,7 8.5,5 12,5 C15.5,5 19,7 22,12 C19,17 15.5,19 12,19 C8.5,19 5,17 2,12 Z M12,9.5 A2.5,2.5 0 1,0 12,14.5 A2.5,2.5 0 1,0 12,9.5 Z"
    ),
    VISIBILITY_OFF(
        key = "visibility_off",
        label = "Oculto",
        outlinePath = "M3,3 L21,21 M5,7.5 C3.7,8.7 2.7,10.2 2,12 C5,17 8.5,19 12,19 C13.8,19 15.5,18.4 17.1,17.2 M9.5,5.3 C10.3,5.1 11.1,5 12,5 C15.5,5 19,7 22,12 C21.2,13.4 20.2,14.6 19.1,15.6"
    ),
    CROP(
        key = "crop",
        label = "Recortar",
        outlinePath = "M7,3 V17 H21 M3,7 H17 V21"
    ),
    CLEANING_SERVICES(
        key = "cleaning",
        label = "Limpiar",
        outlinePath = "M15,3 L16.5,7.5 L21,9 L16.5,10.5 L15,15 L13.5,10.5 L9,9 L13.5,7.5 Z M7,14 L8,16.5 L10.5,17.5 L8,18.5 L7,21 L6,18.5 L3.5,17.5 L6,16.5 Z"
    ),
    LINK(
        key = "link",
        label = "Conectar",
        outlinePath = "M10,13 A4,4 0 0,1 10,7 H13 A4,4 0 0,1 13,15 M14,11 A4,4 0 0,1 14,17 H11 A4,4 0 0,1 11,9"
    ),
    LINK_OFF(
        key = "link_off",
        label = "Desconectar",
        outlinePath = "M4,4 L20,20 M10,7 H13 A4,4 0 0,1 16.5,13 M7.5,11 A4,4 0 0,0 11,17 H14"
    ),
    LOCK(
        key = "lock",
        label = "Seguridad",
        outlinePath = "M6,10 H18 V20 H6 Z M8.5,10 V7 A3.5,3.5 0 0,1 15.5,7 V10 M12,14 V16.5"
    ),
    KEY(
        key = "key",
        label = "Clave",
        outlinePath = "M8,8 A4,4 0 1,0 8,16 A4,4 0 1,0 8,8 Z M12,12 H21 M18,12 V15 M21,12 V15"
    ),
    SECURITY(
        key = "security",
        label = "Protección",
        outlinePath = "M12,3 L19,6 V12 C19,16.5 15.8,19.8 12,21 C8.2,19.8 5,16.5 5,12 V6 Z M9.5,12 L11.5,14 L15,10"
    ),
    SHIELD(
        key = "shield",
        label = "Escudo",
        outlinePath = "M12,3 L19,6 V12 C19,16.5 15.8,19.8 12,21 C8.2,19.8 5,16.5 5,12 V6 Z",
        filledPath = "M12,3 L19,6 V12 C19,16.5 15.8,19.8 12,21 C8.2,19.8 5,16.5 5,12 V6 Z"
    ),
    SHIELD_OFF(
        key = "shield_off",
        label = "Protección desactivada",
        outlinePath = "M12,3 L19,6 V12 C19,14.2 18.2,16.2 16.9,17.8 M14.8,19.6 C13.9,20.2 13,20.7 12,21 C8.2,19.8 5,16.5 5,12 V6 L8.5,4.5 M3,3 L21,21"
    ),
    LOCK_OPEN(
        key = "lock_open",
        label = "Desbloqueado",
        outlinePath = "M6,10 H18 V20 H6 Z M8.5,10 V7 A3.5,3.5 0 0,1 15,5.5 M12,14 V16.5"
    ),
    VOLUME_UP(
        key = "volume_up",
        label = "Volumen alto",
        outlinePath = "M3,10 H7 L12,5 V19 L7,14 H3 Z M15.5,8.5 A5,5 0 0,1 15.5,15.5 M18.5,6 A8.5,8.5 0 0,1 18.5,18"
    ),
    VOLUME_DOWN(
        key = "volume_down",
        label = "Volumen bajo",
        outlinePath = "M3,10 H7 L12,5 V19 L7,14 H3 Z M15.5,8.5 A5,5 0 0,1 15.5,15.5"
    ),
    VOLUME_OFF(
        key = "volume_off",
        label = "Volumen silenciado",
        outlinePath = "M3,10 H7 L12,5 V19 L7,14 H3 Z M16,9 L21,15 M21,9 L16,15"
    ),
    HEADPHONES(
        key = "headphones",
        label = "Auriculares",
        outlinePath = "M4,15 V12 A8,8 0 0,1 20,12 V15 M4,14 H7 V20 H4 Z M17,14 H20 V20 H17 Z"
    ),
    SPEAKER(
        key = "speaker",
        label = "Altavoz",
        outlinePath = "M6,3 H18 V21 H6 Z M12,11 A3.5,3.5 0 1,0 12,18 A3.5,3.5 0 1,0 12,11 Z M12,6.5 A1,1 0 1,0 12,8.5 A1,1 0 1,0 12,6.5 Z"
    ),
    BLUETOOTH_AUDIO(
        key = "bluetooth_audio",
        label = "Bluetooth Audio",
        outlinePath = "M7,7 L17,17 L12,21 V3 L17,7 L7,17 M19.5,9.5 A4,4 0 0,1 19.5,14.5"
    ),
    USB(
        key = "usb",
        label = "USB DAC",
        outlinePath = "M12,4 V19 M9,7 L12,4 L15,7 M12,14 L17,11 V8 M12,16 L7,13 V10 M11,19 A1,1 0 1,0 13,19 A1,1 0 1,0 11,19 Z"
    ),
    WIDGETS(
        key = "widgets",
        label = "Widgets",
        outlinePath = "M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M17,12 L21,16 L17,20 L13,16 Z"
    ),
    DIRECTIONS_CAR(
        key = "car",
        label = "Android Auto",
        outlinePath = "M5,11 L7,5 H17 L19,11 V18 H17 V16 H7 V18 H5 Z M5,11 H19 M7.5,13.5 A1,1 0 1,0 9.5,13.5 A1,1 0 1,0 7.5,13.5 Z M14.5,13.5 A1,1 0 1,0 16.5,13.5 A1,1 0 1,0 14.5,13.5 Z"
    ),
    BEDTIME(
        key = "bedtime",
        label = "Temporizador",
        outlinePath = "M19,14.5 A7.5,7.5 0 1,1 10.5,4 A6,6 0 0,0 19,14.5 Z"
    ),
    PALETTE(
        key = "palette",
        label = "Tema y apariencia",
        outlinePath = "M12,3 A9,9 0 1,0 15.5,20.3 C16.5,19.8 16.5,18.2 15.5,17.5 C14.7,17 15,15.5 16.2,15.5 H18.5 A3,3 0 0,0 21,12 A9,9 0 0,0 12,3 Z M8,10 A1,1 0 1,0 10,10 A1,1 0 1,0 8,10 Z M11,7.5 A1,1 0 1,0 13,7.5 A1,1 0 1,0 11,7.5 Z M15,10 A1,1 0 1,0 17,10 A1,1 0 1,0 15,10 Z",
        filledPath = "M12,3 A9,9 0 1,0 15.5,20.3 C16.5,19.8 16.5,18.2 15.5,17.5 C14.7,17 15,15.5 16.2,15.5 H18.5 A3,3 0 0,0 21,12 A9,9 0 0,0 12,3 Z",
        accentPath = "M7.5,10.5 A1.2,1.2 0 1,0 9.9,10.5 A1.2,1.2 0 1,0 7.5,10.5 Z M11.2,7.2 A1.2,1.2 0 1,0 13.6,7.2 A1.2,1.2 0 1,0 11.2,7.2 Z M14.9,10.5 A1.2,1.2 0 1,0 17.3,10.5 A1.2,1.2 0 1,0 14.9,10.5 Z"
    ),
    AUTO_AWESOME(
        key = "auto_awesome",
        label = "Experiencia",
        outlinePath = "M11,3 L13,9 L19,11 L13,13 L11,19 L9,13 L3,11 L9,9 Z M18,15 L19,17.5 L21.5,18.5 L19,19.5 L18,22 L17,19.5 L14.5,18.5 L17,17.5 Z"
    ),
    SCIENCE(
        key = "science",
        label = "Experimental / Lab",
        outlinePath = "M9,3 H15 M10,3 V9 L5,19 A1.5,1.5 0 0,0 6.3,21 H17.7 A1.5,1.5 0 0,0 19,19 L14,9 V3 M7.5,15 H16.5"
    ),
    CODE(
        key = "code",
        label = "Código",
        outlinePath = "M8,8 L3,12 L8,16 M16,8 L21,12 L16,16 M13.5,5 L10.5,19"
    ),
    BOLT(
        key = "bolt",
        label = "Rápido / Macro",
        outlinePath = "M13,2 L5,13 H12 L11,22 L19,11 H12 Z",
        filledPath = "M13.5,2 L4.5,13.5 H11.5 L10.5,22 L19.5,10.5 H12.5 Z"
    ),
    BUG_REPORT(
        key = "bug_report",
        label = "Diagnóstico / Errores",
        outlinePath = "M8,9 A4,4 0 0,1 16,9 V15 A4,4 0 0,1 8,15 Z M9,5 L10.5,7 M15,5 L13.5,7 M4,10 H8 M16,10 H20 M4,15 H8 M16,15 H20 M12,10 V18"
    ),
    BUILD(
        key = "build",
        label = "Herramientas",
        outlinePath = "M19,7.5 A4.5,4.5 0 0,1 13,11.5 L7,17.5 A1.5,1.5 0 0,1 5,15.5 L11,9.5 A4.5,4.5 0 0,1 15,3.5 L13.5,6 L16,8.5 Z"
    ),
    DEVELOPER_MODE(
        key = "developer_mode",
        label = "Modo desarrollador",
        outlinePath = "M7,3 H17 V6 M7,21 H17 V18 M9,9 L6,12 L9,15 M15,9 L18,12 L15,15"
    ),
    QUERY_STATS(
        key = "query_stats",
        label = "Estadísticas",
        outlinePath = "M4,18 L9,12 L13,15 L19,8 M15,8 H19 V12 M4,20 H20"
    ),
    BAR_CHART(
        key = "bar_chart",
        label = "Gráfico",
        outlinePath = "M5,20 V12 H8 V20 M10.5,20 V6 H13.5 V20 M16,20 V9 H19 V20"
    ),
    EXPLORE(
        key = "explore",
        label = "Descubrir",
        outlinePath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z M15.5,8.5 L13.5,13.5 L8.5,15.5 L10.5,10.5 Z"
    ),
    PUBLIC(
        key = "public",
        label = "Red / Web",
        outlinePath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z M3,12 H21 M12,3 C14.5,6 15.5,9 15.5,12 C15.5,15 14.5,18 12,21 M12,3 C9.5,6 8.5,9 8.5,12 C8.5,15 9.5,18 12,21"
    ),
    CLOUD_DOWNLOAD(
        key = "cloud_download",
        label = "Descargar nube",
        outlinePath = "M7,18 H18 A4,4 0 0,0 18.5,10 A5.5,5.5 0 0,0 8,8.5 A4,4 0 0,0 7,18 Z M12,11 V17 M9.5,14.5 L12,17 L14.5,14.5"
    ),
    CLOUD_OFF(
        key = "cloud_off",
        label = "Modo Offline",
        outlinePath = "M3,3 L21,21 M7,18 H17.5 M19.5,16 A4,4 0 0,0 18.5,10 A5.5,5.5 0 0,0 9.5,7.5 M5.5,10.5 A4,4 0 0,0 7,18"
    ),
    CLOUD_QUEUE(
        key = "cloud_queue",
        label = "Cola en la nube",
        outlinePath = "M7,18 H18 A4,4 0 0,0 18.5,10 A5.5,5.5 0 0,0 8,8.5 A4,4 0 0,0 7,18 Z"
    ),
    CLOUD_SYNC(
        key = "cloud_sync",
        label = "Servicios en la nube",
        outlinePath = "M6.5,17 H17.5 A3.8,3.8 0 0,0 18,9.5 A5.2,5.2 0 0,0 8,8 A3.8,3.8 0 0,0 6.5,17 Z M12,10.5 A2.5,2.5 0 1,1 9.8,14"
    ),
    BACKUP(
        key = "backup",
        label = "Respaldo",
        outlinePath = "M6.5,18 H18 A4,4 0 0,0 18.5,10 A5.5,5.5 0 0,0 8,8.5 A4,4 0 0,0 6.5,18 Z M12,16 V11 M9.5,13.5 L12,11 L14.5,13.5"
    ),
    SD_STORAGE(
        key = "sd_storage",
        label = "Tarjeta SD",
        outlinePath = "M6,6 L10,3 H18 V21 H6 Z M10,6 V9 M13,6 V9 M16,6 V9"
    ),
    STORAGE(
        key = "storage",
        label = "Almacenamiento",
        outlinePath = "M4,5 H20 V10 H4 Z M4,14 H20 V19 H4 Z M7,7.5 H8 M7,16.5 H8"
    ),
    CAMERA(
        key = "camera",
        label = "Cámara / Foto",
        outlinePath = "M4,7 H8 L10,4 H14 L16,7 H20 V19 H4 Z M12,10 A3,3 0 1,0 12,16 A3,3 0 1,0 12,10 Z"
    ),
    DESCRIPTION(
        key = "description",
        label = "Archivo / Log",
        outlinePath = "M6,3 H14 L19,8 V21 H6 Z M14,3 V8 H19 M9,12 H16 M9,16 H16"
    ),
    IMAGE(
        key = "image",
        label = "Imagen",
        outlinePath = "M4,4 H20 V20 H4 Z M4,16 L9,11 L13,15 L16,12 L20,16 M9,8.5 A1.2,1.2 0 1,0 9,10.9 A1.2,1.2 0 1,0 9,8.5 Z"
    ),
    BROKEN_IMAGE(
        key = "broken_image",
        label = "Sin imagen",
        outlinePath = "M4,4 H20 V12 L16,9 L12,13 L8,9 L4,12 Z M4,14 L8,11 L12,15 L16,11 L20,14 V20 H4 Z"
    ),
    AUDIO_FILE(
        key = "audio_file",
        label = "Archivo de audio",
        outlinePath = "M6,3 H14 L19,8 V21 H6 Z M14,3 V8 H19 M12,16 A1.8,1.8 0 1,1 8.4,16 A1.8,1.8 0 1,1 12,16 M12,16 V11 L15,11.8"
    ),
    FORMAT_LIST_NUMBERED(
        key = "list_numbered",
        label = "Lista numerada",
        outlinePath = "M9,6 H20 M9,12 H20 M9,18 H20 M4,5 V8 M4,11.5 H6 L4,13.5 H6 M4,16.5 H6 V19.5 H4"
    ),
    SORT(
        key = "sort",
        label = "Ordenar",
        outlinePath = "M4,6 H20 M4,12 H15 M4,18 H10"
    ),
    GRID_VIEW(
        key = "grid_view",
        label = "Cuadrícula",
        outlinePath = "M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M14,14 H20 V20 H14 Z"
    ),
    VIEW_LIST(
        key = "view_list",
        label = "Lista",
        outlinePath = "M4,6 H7 M10,6 H20 M4,12 H7 M10,12 H20 M4,18 H7 M10,18 H20"
    ),
    HISTORY(
        key = "history",
        label = "Historial",
        outlinePath = "M12,4 A8,8 0 1,1 5,15.5 M4,9 L5,13 L9,12 M12,8 V12.5 L15,14"
    ),
    TAG(
        key = "tag",
        label = "Etiqueta / Género",
        outlinePath = "M10,4 H20 V14 L13,21 L3,11 Z M15,8 A1.2,1.2 0 1,0 15,10.4 A1.2,1.2 0 1,0 15,8 Z"
    ),
    OPEN_IN_BROWSER(
        key = "open_in_browser",
        label = "Abrir externo",
        outlinePath = "M14,4 H20 V10 M11,13 L20,4 M18,14 V19 H5 V6 H10"
    ),
    OPEN_IN_FULL(
        key = "open_in_full",
        label = "Pantalla completa",
        outlinePath = "M15,4 H20 V9 M14,10 L20,4 M9,20 H4 V15 M10,14 L4,20"
    ),
    CLOSE_FULLSCREEN(
        key = "close_fullscreen",
        label = "Contraer pantalla",
        outlinePath = "M19,10 H14 V5 M14,10 L20,4 M5,14 H10 V19 M10,14 L4,20"
    ),
    SEND(
        key = "send",
        label = "Enviar / Ejecutar",
        outlinePath = "M3,12 L21,4 L16,20 L11,14 Z M21,4 L11,14"
    ),
    INFO(
        key = "info",
        label = "Información",
        outlinePath = "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 Z M12,11 V16 M12,7.5 V8"
    ),
    WARNING(
        key = "warning",
        label = "Advertencia",
        outlinePath = "M12,4 L21,19 H3 Z M12,10 V14 M12,16.5 V17"
    ),
    GAVEL(
        key = "gavel",
        label = "Licencia",
        outlinePath = "M4,20 H14 M11,7 L15,3 L19,7 L15,11 Z M13,9 L7,15"
    ),
    RECORD(
        key = "record",
        label = "Grabar",
        outlinePath = "M12,4 A8,8 0 1,0 12,20 A8,8 0 1,0 12,4 Z M12,8.5 A3.5,3.5 0 1,0 12,15.5 A3.5,3.5 0 1,0 12,8.5 Z",
        filledPath = "M12,4 A8,8 0 1,0 12,20 A8,8 0 1,0 12,4 Z",
        accentPath = "M12,8.5 A3.5,3.5 0 1,0 12,15.5 A3.5,3.5 0 1,0 12,8.5 Z"
    ),
    STOP(
        key = "stop",
        label = "Detener",
        outlinePath = "M6,6 H18 V18 H6 Z",
        filledPath = "M5.5,5.5 H18.5 V18.5 H5.5 Z"
    ),
    LOOP(
        key = "loop",
        label = "Bucle",
        outlinePath = "M16,4 L20,7.5 L16,11 M4,13 V10 A2.5,2.5 0 0,1 6.5,7.5 H19.5 M8,20 L4,16.5 L8,13 M20,11 V14 A2.5,2.5 0 0,1 17.5,16.5 H4.5"
    ),
    SPEED(
        key = "speed",
        label = "Tempo / Velocidad",
        outlinePath = "M4,15 A8,8 0 1,1 20,15 M12,14 L16.5,9.5 M10.5,15 A1.5,1.5 0 1,0 13.5,15 A1.5,1.5 0 1,0 10.5,15 Z"
    ),
    TYPOGRAPHY(
        key = "typography",
        label = "Tipografía",
        outlinePath = "M4,6 H14 M9,6 V19 M14,12 H20 M17,12 V19"
    ),
    CAST(
        key = "cast",
        label = "Enviar a Cast",
        outlinePath = "M3,7 V5 A2,2 0 0,1 5,3 H19 A2,2 0 0,1 21,5 V19 A2,2 0 0,1 19,21 H14 M3,18 A3,3 0 0,1 6,21 M3,14 A7,7 0 0,1 10,21 M3,10 A11,11 0 0,1 14,21"
    ),
    CAST_CONNECTED(
        key = "cast_connected",
        label = "Cast conectado",
        outlinePath = "M3,7 V5 A2,2 0 0,1 5,3 H19 A2,2 0 0,1 21,5 V19 A2,2 0 0,1 19,21 H14 M3,18 A3,3 0 0,1 6,21 M3,14 A7,7 0 0,1 10,21 M3,10 A11,11 0 0,1 14,21 M7,7 H17 V14 H12.5",
        filledPath = "M3,7 V5 A2,2 0 0,1 5,3 H19 A2,2 0 0,1 21,5 V19 A2,2 0 0,1 19,21 H14 M3,18 A3,3 0 0,1 6,21 M3,14 A7,7 0 0,1 10,21 M3,10 A11,11 0 0,1 14,21 M6,6.5 H18 V15.5 H12.5 Z"
    ),
    ASSISTANT(
        key = "assistant",
        label = "Asistente IA",
        outlinePath = "M12,3 L14.4,9.6 L21,12 L14.4,14.4 L12,21 L9.6,14.4 L3,12 L9.6,9.6 Z",
        filledPath = "M12,3 L14.4,9.6 L21,12 L14.4,14.4 L12,21 L9.6,14.4 L3,12 L9.6,9.6 Z",
        accentPath = "M18.5,3.5 L19.2,5.3 L21,6 L19.2,6.7 L18.5,8.5 L17.8,6.7 L16,6 L17.8,5.3 Z"
    );

    companion object {
        private val byKey = entries.associateBy { it.key.lowercase() }

        fun fromKey(raw: String?): AppIcon? {
            if (raw.isNullOrBlank()) return null
            val clean = raw.trim().lowercase()
                .removePrefix("ic_")
                .removePrefix("icon_")
                .replace('-', '_')
            return byKey[clean] ?: when (clean) {
                "back" -> ARROW_BACK
                "prev", "previous" -> SKIP_PREVIOUS
                "next" -> SKIP_NEXT
                "heart", "like" -> FAVORITE
                "fav_border", "unlike" -> FAVORITE_BORDER
                "eq" -> EQUALIZER
                "more", "options" -> MORE_VERT
                "person" -> ARTIST
                "music", "note" -> MUSIC_NOTE
                "library" -> LIBRARY_MUSIC
                "home" -> FOLDER
                "dark_mode", "sleep" -> BEDTIME
                "chromecast", "cast_audio" -> CAST
                "cast_on", "chromecast_connected" -> CAST_CONNECTED
                "ai", "sparkle", "sparkles" -> ASSISTANT
                else -> null
            }
        }
    }
}
