package com.example.model

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

/**
 * Modos de tema soportados por MuZicBit.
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

enum class DetailCoverStyle(val key: String, val label: String) {
    LARGE("large", "Grande"),
    COMPACT("compact", "Compacta");

    companion object {
        fun fromKey(key: String): DetailCoverStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: LARGE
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
    DEFAULT("default", "Pixel (Roboto Flex)"),
    GEOMETRIC("geometric", "Geométrica (Space Grotesk)"),
    EDITORIAL("editorial", "Editorial (Playfair)"),
    MONO("mono", "Consola (JetBrains Mono)");

    companion object {
        fun fromKey(key: String): FontStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: DEFAULT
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

enum class GlassStyle(val key: String, val label: String, val description: String) {
    OFF("off", "Desactivado", "Superficies sólidas sin desenfoque en tiempo real"),
    SUBTLE("subtle", "Sutil", "Vidrio esmerilado ligero con radio reducido y máximo rendimiento"),
    NORMAL("normal", "Normal", "Vidrio translúcido equilibrado con contraste Material 3"),
    STRONG("strong", "Intenso", "Efecto vidrio profundo de alta densidad para barras y hojas");

    companion object {
        fun fromKey(key: String?): GlassStyle? = when (key?.trim()?.lowercase()) {
            "off", "none", "desactivado", "ninguno" -> OFF
            "subtle", "sutil", "soft", "suave", "light", "ligero" -> SUBTLE
            "normal", "medium", "medio", "default" -> NORMAL
            "strong", "intenso", "heavy", "high", "alto", "ultra" -> STRONG
            else -> null
        }
    }
}

enum class ThinkingOrbsMode(val key: String, val label: String) {
    NORMAL("normal", "Normal"),
    REDUCED("reduced", "Reducido"),
    OFF("off", "Desactivado");

    companion object {
        fun fromKey(key: String?): ThinkingOrbsMode? = when (key?.trim()?.lowercase()) {
            "normal", "on", "full", "default" -> NORMAL
            "reduced", "reducido", "low", "bajo" -> REDUCED
            "off", "none", "desactivado" -> OFF
            else -> null
        }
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

/**
 * Control unificado del nivel de efectos visuales y animaciones (Material 3 Expressive).
 * Permite equilibrar fluidez a 60 fps y efectos en dispositivos de gama baja o alta.
 */
enum class EffectsLevel(val key: String, val label: String, val description: String) {
    MAX("max", "Máximo", "Transiciones expresivas, blur, brillo de letras, parallax y háptica"),
    BALANCED("balanced", "Equilibrado", "Mantiene animaciones clave con blur ligero y bajo impacto"),
    MIN("min", "Mínimo", "Sin blur pesado ni partículas; transiciones rápidas y limpias"),
    OFF("off", "Desactivado", "Sin animaciones ni efectos costosos para ahorro máximo");

    fun toAnimationLevel(): AnimationLevel = when (this) {
        MAX, BALANCED -> AnimationLevel.NORMAL
        MIN -> AnimationLevel.REDUCED
        OFF -> AnimationLevel.OFF
    }

    fun capping(cap: EffectsLevel): EffectsLevel = when {
        this == OFF || cap == OFF -> OFF
        this == MIN || cap == MIN -> MIN
        this == BALANCED || cap == BALANCED -> BALANCED
        else -> MAX
    }

    companion object {
        fun fromKey(key: String): EffectsLevel? = when (key.trim().lowercase()) {
            "max", "máximo", "maximo", "high", "alto" -> MAX
            "balanced", "equilibrado", "medium", "medio", "normal" -> BALANCED
            "min", "mínimo", "minimo", "low", "bajo", "reduced", "reducido" -> MIN
            "off", "none", "desactivado", "ninguno" -> OFF
            else -> null
        }

        fun fromAnimationLevel(level: AnimationLevel): EffectsLevel = when (level) {
            AnimationLevel.NORMAL -> MAX
            AnimationLevel.REDUCED -> MIN
            AnimationLevel.OFF -> OFF
        }
    }
}

// ==========================================
// Personalización completa de Letras (.lrc / Word-by-Word)
// ==========================================

enum class LyricsFontOption(val key: String, val label: String) {
    APP("app", "Igual que la app"),
    DEFAULT("default", "Roboto Flex"),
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

/**
 * Efecto visual sobre la palabra activa en letras sincronizadas palabra por palabra.
 */
enum class LyricsWordEffect(val key: String, val label: String) {
    PROGRESSIVE_FILL("fill", "Relleno progresivo"),
    GLOW("glow", "Brillo (Glow)"),
    SOFT_AURA("aura", "Resplandor suave"),
    LIFT("lift", "Subida (Levantar)"),
    SCALE("scale", "Escala"),
    SUBTLE_VIBRATION("vibration", "Vibración sutil"),
    WAVE("wave", "Onda");

    companion object {
        fun fromKey(key: String): LyricsWordEffect? = when (key.trim().lowercase()) {
            "fill", "relleno", "progressive", "progressive_fill" -> PROGRESSIVE_FILL
            "glow", "brillo" -> GLOW
            "aura", "soft_aura", "resplandor" -> SOFT_AURA
            "lift", "subida", "levantar", "float" -> LIFT
            "scale", "escala", "zoom" -> SCALE
            "vibration", "subtle_vibration", "vibracion", "vibración" -> SUBTLE_VIBRATION
            "wave", "onda" -> WAVE
            else -> null
        }
    }
}

/**
 * Estilo de transición entre líneas de letra.
 */
enum class LyricsLineTransition(val key: String, val label: String) {
    FADE("fade", "Fade"),
    BLUR("blur", "Blur"),
    SLIDE("slide", "Slide"),
    ZOOM("zoom", "Zoom"),
    APPLE_MUSIC("apple", "Apple Music");

    fun toLegacyAnimationType(): LyricsAnimationType = when (this) {
        APPLE_MUSIC, ZOOM -> LyricsAnimationType.SPRING
        FADE, BLUR, SLIDE -> LyricsAnimationType.SMOOTH
    }

    companion object {
        fun fromKey(key: String): LyricsLineTransition? = when (key.trim().lowercase()) {
            "fade", "desvanecer" -> FADE
            "blur", "desenfoque" -> BLUR
            "slide", "deslizar" -> SLIDE
            "zoom", "escala" -> ZOOM
            "apple", "apple_music", "resorte" -> APPLE_MUSIC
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

enum class LyricsScrollSpeed(val key: String, val label: String, val durationMs: Int) {
    SLOW("slow", "Lento", 560),
    NORMAL("normal", "Normal", 440),
    FAST("fast", "Rápido", 320);

    companion object {
        fun fromKey(key: String): LyricsScrollSpeed? = when (key.trim().lowercase()) {
            "slow", "lento", "suave" -> SLOW
            "normal", "medium", "medio" -> NORMAL
            "fast", "rapido", "rápido" -> FAST
            else -> null
        }
    }
}

enum class OnlineLyricsMode(val key: String, val label: String, val description: String) {
    MANUAL("manual", "Manual", "Solo busca cuando pulsas Buscar letra"),
    AUTO_SEARCH("auto_search", "Auto-buscar", "Busca automáticamente si falta letra o solo hay texto"),
    AUTO_UPGRADE("auto_upgrade", "Auto-mejorar", "Reemplaza solo si encuentra una versión de mayor calidad"),
    PREFER_LOCAL("prefer_local", "Preferir local", "Usa siempre el archivo .lrc local si existe");

    val allowsBackgroundAuto: Boolean
        get() = this == AUTO_SEARCH || this == AUTO_UPGRADE

    companion object {
        fun fromKey(key: String?): OnlineLyricsMode? = when (key?.trim()?.lowercase()) {
            "manual" -> MANUAL
            "auto_search", "auto-search", "autosearch", "auto" -> AUTO_SEARCH
            "auto_upgrade", "auto-upgrade", "autoupgrade", "upgrade" -> AUTO_UPGRADE
            "prefer_local", "prefer-local", "preferlocal", "local" -> PREFER_LOCAL
            else -> null
        }
    }
}

enum class LyricsPanelSize(val key: String, val label: String, val heightFraction: Float) {
    HALF("half", "Mitad", 0.50f),
    LARGE("large", "Grande", 0.64f),
    FULL("full", "Pantalla completa", 1.0f);

    companion object {
        fun fromKey(key: String?): LyricsPanelSize? = when (key?.trim()?.lowercase()) {
            "half", "mitad", "medium", "compact" -> HALF
            "large", "grande", "default" -> LARGE
            "full", "fullscreen", "pantalla_completa", "completa" -> FULL
            else -> null
        }
    }
}

enum class LyricsVersionChoice(val key: String, val label: String) {
    LOCAL("local", "Local"),
    ONLINE("online", "Online"),
    ORIGINAL("original", "Original");

    companion object {
        fun fromKey(key: String?): LyricsVersionChoice? = when (key?.trim()?.lowercase()) {
            "local" -> LOCAL
            "online", "lrclib", "guardada" -> ONLINE
            "original", "previous", "previa", "anterior" -> ORIGINAL
            else -> null
        }
    }
}

/**
 * Todas las opciones de personalización visual y de comportamiento de las letras .lrc / palabra por palabra.
 */
@Immutable
data class LyricsSettings(
    val presetName: String = "Pixel",
    val fontSizeSp: Float = 22f,
    val fontOption: LyricsFontOption = LyricsFontOption.APP,
    val fontWeight: LyricsFontWeight = LyricsFontWeight.BOLD,
    val alignment: LyricsAlignment = LyricsAlignment.CENTER,
    val lineSpacingDp: Int = 12,
    val colorSource: LyricsColorSource = LyricsColorSource.ACCENT,
    val activeColorHex: String = "#00E5FF",
    val activeWordColorHex: String = "",
    val sungWordColorHex: String = "",
    val inactiveColorHex: String = "",
    val pastColorHex: String = "",
    val gradientEnabled: Boolean = true,
    val secondaryGradientHex: String = "#7C4DFF",
    val inactiveOpacity: Float = 0.50f,
    val inactiveBlurDp: Float = 1.5f,
    val activeScale: Float = 1.10f,
    val animationType: LyricsAnimationType = LyricsAnimationType.SMOOTH,
    val lineTransition: LyricsLineTransition = LyricsLineTransition.APPLE_MUSIC,
    val wordByWordHighlight: Boolean = true,
    val wordEffect: LyricsWordEffect = LyricsWordEffect.PROGRESSIVE_FILL,
    val wordEffectIntensity: Float = 0.72f,
    val wordEffectDurationMs: Int = 260,
    val showTranslatedLyrics: Boolean = true,
    val backgroundMode: LyricsBackgroundMode = LyricsBackgroundMode.COVER_GRADIENT,
    val solidBackgroundHex: String = "#111622",
    val autoScroll: Boolean = true,
    val tapToSeek: Boolean = true,
    val keepScreenOn: Boolean = true,
    val smoothClockEnabled: Boolean = true,
    val scrollSpeed: LyricsScrollSpeed = LyricsScrollSpeed.NORMAL,
    val staggerEnabled: Boolean = true,
    val panelSize: LyricsPanelSize = LyricsPanelSize.LARGE,
    val wordOffsetMs: Int = 0
)

data class LyricsPreset(
    val name: String,
    val isBuiltIn: Boolean,
    val settings: LyricsSettings
)

object DefaultLyricsPresets {
    val builtInPresets: List<LyricsPreset> = listOf(
        LyricsPreset(
            name = "Pixel",
            isBuiltIn = true,
            settings = LyricsSettings(
                presetName = "Pixel",
                fontSizeSp = 22f,
                fontOption = LyricsFontOption.DEFAULT,
                fontWeight = LyricsFontWeight.BOLD,
                alignment = LyricsAlignment.LEFT,
                lineSpacingDp = 12,
                colorSource = LyricsColorSource.ACCENT,
                activeColorHex = "#8AB4F8",
                activeWordColorHex = "#FFFFFF",
                sungWordColorHex = "#A8C7FA",
                gradientEnabled = true,
                secondaryGradientHex = "#34A853",
                inactiveOpacity = 0.52f,
                inactiveBlurDp = 0.5f,
                activeScale = 1.07f,
                animationType = LyricsAnimationType.SMOOTH,
                lineTransition = LyricsLineTransition.SLIDE,
                wordByWordHighlight = true,
                wordEffect = LyricsWordEffect.PROGRESSIVE_FILL,
                wordEffectIntensity = 0.75f,
                wordEffectDurationMs = 240,
                backgroundMode = LyricsBackgroundMode.COVER_GRADIENT
            )
        ),
        LyricsPreset(
            name = "Apple",
            isBuiltIn = true,
            settings = LyricsSettings(
                presetName = "Apple",
                fontSizeSp = 25f,
                fontOption = LyricsFontOption.APP,
                fontWeight = LyricsFontWeight.BOLD,
                alignment = LyricsAlignment.LEFT,
                lineSpacingDp = 16,
                colorSource = LyricsColorSource.ALBUM,
                activeColorHex = "#FFFFFF",
                activeWordColorHex = "#FFFFFF",
                sungWordColorHex = "#E2E8F0",
                gradientEnabled = true,
                secondaryGradientHex = "#38BDF8",
                inactiveOpacity = 0.36f,
                inactiveBlurDp = 3.5f,
                activeScale = 1.12f,
                animationType = LyricsAnimationType.SPRING,
                lineTransition = LyricsLineTransition.APPLE_MUSIC,
                wordByWordHighlight = true,
                wordEffect = LyricsWordEffect.LIFT,
                wordEffectIntensity = 0.85f,
                wordEffectDurationMs = 280,
                backgroundMode = LyricsBackgroundMode.BLURRED_COVER
            )
        ),
        LyricsPreset(
            name = "Neón",
            isBuiltIn = true,
            settings = LyricsSettings(
                presetName = "Neón",
                fontSizeSp = 23f,
                fontOption = LyricsFontOption.GEOMETRIC,
                fontWeight = LyricsFontWeight.BOLD,
                alignment = LyricsAlignment.CENTER,
                lineSpacingDp = 14,
                colorSource = LyricsColorSource.CUSTOM,
                activeColorHex = "#00F5D4",
                activeWordColorHex = "#FF3DFF",
                sungWordColorHex = "#00BBF9",
                gradientEnabled = true,
                secondaryGradientHex = "#FF3DFF",
                inactiveOpacity = 0.42f,
                inactiveBlurDp = 2.0f,
                activeScale = 1.14f,
                animationType = LyricsAnimationType.SPRING,
                lineTransition = LyricsLineTransition.ZOOM,
                wordByWordHighlight = true,
                wordEffect = LyricsWordEffect.GLOW,
                wordEffectIntensity = 0.95f,
                wordEffectDurationMs = 300,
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
                activeWordColorHex = "#FFD54F",
                sungWordColorHex = "#FF80AB",
                gradientEnabled = true,
                secondaryGradientHex = "#FF9100",
                inactiveOpacity = 0.46f,
                inactiveBlurDp = 2f,
                activeScale = 1.20f,
                animationType = LyricsAnimationType.SPRING,
                lineTransition = LyricsLineTransition.ZOOM,
                wordByWordHighlight = true,
                wordEffect = LyricsWordEffect.WAVE,
                wordEffectIntensity = 0.90f,
                wordEffectDurationMs = 260,
                backgroundMode = LyricsBackgroundMode.BLURRED_COVER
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
                activeWordColorHex = "#FFFFFF",
                sungWordColorHex = "#94A3B8",
                gradientEnabled = false,
                inactiveOpacity = 0.44f,
                inactiveBlurDp = 0f,
                activeScale = 1.03f,
                animationType = LyricsAnimationType.SMOOTH,
                lineTransition = LyricsLineTransition.FADE,
                wordByWordHighlight = false,
                wordEffect = LyricsWordEffect.PROGRESSIVE_FILL,
                wordEffectIntensity = 0.40f,
                wordEffectDurationMs = 200,
                backgroundMode = LyricsBackgroundMode.AMOLED_BLACK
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
                put("activeWordColorHex", s.activeWordColorHex)
                put("sungWordColorHex", s.sungWordColorHex)
                put("inactiveColorHex", s.inactiveColorHex)
                put("pastColorHex", s.pastColorHex)
                put("gradientEnabled", s.gradientEnabled)
                put("secondaryGradientHex", s.secondaryGradientHex)
                put("inactiveOpacity", s.inactiveOpacity.toDouble())
                put("inactiveBlurDp", s.inactiveBlurDp.toDouble())
                put("activeScale", s.activeScale.toDouble())
                put("animationType", s.animationType.key)
                put("lineTransition", s.lineTransition.key)
                put("wordByWordHighlight", s.wordByWordHighlight)
                put("wordEffect", s.wordEffect.key)
                put("wordEffectIntensity", s.wordEffectIntensity.toDouble())
                put("wordEffectDurationMs", s.wordEffectDurationMs)
                put("showTranslatedLyrics", s.showTranslatedLyrics)
                put("backgroundMode", s.backgroundMode.key)
                put("solidBackgroundHex", s.solidBackgroundHex)
                put("autoScroll", s.autoScroll)
                put("tapToSeek", s.tapToSeek)
                put("keepScreenOn", s.keepScreenOn)
                put("smoothClockEnabled", s.smoothClockEnabled)
                put("scrollSpeed", s.scrollSpeed.key)
                put("staggerEnabled", s.staggerEnabled)
                put("panelSize", s.panelSize.key)
                put("wordOffsetMs", s.wordOffsetMs.coerceIn(-300, 300))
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
                    fontSizeSp = obj.optDouble("fontSizeSp", 22.0).toFloat().coerceIn(14f, 40f),
                    fontOption = LyricsFontOption.fromKey(obj.optString("fontOption", "app")),
                    fontWeight = LyricsFontWeight.fromKey(obj.optString("fontWeight", "bold")),
                    alignment = LyricsAlignment.fromKey(obj.optString("alignment", "center")) ?: LyricsAlignment.CENTER,
                    lineSpacingDp = obj.optInt("lineSpacingDp", 12).coerceIn(2, 28),
                    colorSource = LyricsColorSource.fromKey(obj.optString("colorSource", "accent")),
                    activeColorHex = obj.optString("activeColorHex", "#00E5FF"),
                    activeWordColorHex = obj.optString("activeWordColorHex", ""),
                    sungWordColorHex = obj.optString("sungWordColorHex", ""),
                    inactiveColorHex = obj.optString("inactiveColorHex", ""),
                    pastColorHex = obj.optString("pastColorHex", ""),
                    gradientEnabled = obj.optBoolean("gradientEnabled", true),
                    secondaryGradientHex = obj.optString("secondaryGradientHex", "#7C4DFF"),
                    inactiveOpacity = obj.optDouble("inactiveOpacity", 0.50).toFloat().coerceIn(0.15f, 1.0f),
                    inactiveBlurDp = obj.optDouble("inactiveBlurDp", 1.5).toFloat().coerceIn(0f, 12f),
                    activeScale = obj.optDouble("activeScale", 1.10).toFloat().coerceIn(1.0f, 1.4f),
                    animationType = LyricsAnimationType.fromKey(obj.optString("animationType", "smooth"))
                        ?: LyricsAnimationType.SMOOTH,
                    lineTransition = LyricsLineTransition.fromKey(obj.optString("lineTransition", "apple"))
                        ?: LyricsLineTransition.APPLE_MUSIC,
                    wordByWordHighlight = obj.optBoolean("wordByWordHighlight", true),
                    wordEffect = LyricsWordEffect.fromKey(obj.optString("wordEffect", "fill"))
                        ?: LyricsWordEffect.PROGRESSIVE_FILL,
                    wordEffectIntensity = obj.optDouble("wordEffectIntensity", 0.72).toFloat().coerceIn(0f, 1f),
                    wordEffectDurationMs = obj.optInt("wordEffectDurationMs", 260).coerceIn(120, 800),
                    showTranslatedLyrics = obj.optBoolean("showTranslatedLyrics", true),
                    backgroundMode = LyricsBackgroundMode.fromKey(obj.optString("backgroundMode", "gradient"))
                        ?: LyricsBackgroundMode.COVER_GRADIENT,
                    solidBackgroundHex = obj.optString("solidBackgroundHex", "#111622"),
                    autoScroll = obj.optBoolean("autoScroll", true),
                    tapToSeek = obj.optBoolean("tapToSeek", true),
                    keepScreenOn = obj.optBoolean("keepScreenOn", true),
                    smoothClockEnabled = obj.optBoolean("smoothClockEnabled", true),
                    scrollSpeed = LyricsScrollSpeed.fromKey(obj.optString("scrollSpeed", "normal"))
                        ?: LyricsScrollSpeed.NORMAL,
                    staggerEnabled = obj.optBoolean("staggerEnabled", true),
                    panelSize = LyricsPanelSize.fromKey(obj.optString("panelSize", "large"))
                        ?: LyricsPanelSize.LARGE,
                    wordOffsetMs = obj.optInt("wordOffsetMs", 0).coerceIn(-300, 300)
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

data class LyricsProviderPref(
    val id: String,
    val enabled: Boolean = true,
    val priority: Int = 100
)

object LyricsProviderCodec {
    fun defaultPrefs(): List<LyricsProviderPref> = listOf(
        LyricsProviderPref(id = "lrclib", enabled = true, priority = 100)
    )

    fun encode(prefs: List<LyricsProviderPref>): String {
        val arr = JSONArray()
        prefs.distinctBy { it.id.trim().lowercase() }
            .filter { it.id.isNotBlank() }
            .forEach { item ->
                arr.put(
                    JSONObject()
                        .put("id", item.id.trim().lowercase())
                        .put("enabled", item.enabled)
                        .put("priority", item.priority)
                )
            }
        return arr.toString()
    }

    fun decode(rawJson: String?): List<LyricsProviderPref> {
        if (rawJson.isNullOrBlank()) return defaultPrefs()
        val list = mutableListOf<LyricsProviderPref>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim().lowercase()
                if (id.isNotEmpty()) {
                    list += LyricsProviderPref(
                        id = id,
                        enabled = obj.optBoolean("enabled", true),
                        priority = obj.optInt("priority", 100)
                    )
                }
            }
        }
        return list.ifEmpty { defaultPrefs() }
    }
}

object LyricsOutputLatencyCodec {
    const val MIN_LATENCY_MS = -300L
    const val MAX_LATENCY_MS = 500L

    fun clamp(valueMs: Long): Long = valueMs.coerceIn(MIN_LATENCY_MS, MAX_LATENCY_MS)

    fun encode(latencies: Map<AudioOutputDeviceType, Long>): String {
        val obj = JSONObject()
        latencies.forEach { (device, valueMs) ->
            val clamped = clamp(valueMs)
            if (clamped != 0L) {
                obj.put(device.key, clamped)
            }
        }
        return obj.toString()
    }

    fun decode(rawJson: String?): Map<AudioOutputDeviceType, Long> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<AudioOutputDeviceType, Long>()
        runCatching {
            val obj = JSONObject(rawJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val device = AudioOutputDeviceType.fromKey(key) ?: continue
                val value = clamp(obj.optLong(key, 0L))
                if (value != 0L) map[device] = value
            }
        }
        return map
    }
}

/**
 * Acciones de la barra superior de Biblioteca que el usuario puede fijar fuera del menú "⋯" (máx. 2, por defecto ninguna).
 */
enum class LibraryToolbarAction(
    val key: String,
    val label: String,
    val shortLabel: String
) {
    SEARCH("search", "Buscar", "Buscar"),
    VIEW_MODE("view", "Cambiar vista", "Vista"),
    SORT("sort", "Ordenar", "Ordenar"),
    STATS("stats", "Historial y estadísticas", "Estadísticas"),
    TOOLS("tools", "Herramientas offline", "Herramientas"),
    ADD_FOLDER("folder", "Añadir carpeta", "Carpeta");

    companion object {
        const val MAX_PINNED = 2

        fun fromKey(raw: String?): LibraryToolbarAction? = when (raw?.trim()?.lowercase()) {
            "search", "buscar" -> SEARCH
            "view", "view_mode", "vista" -> VIEW_MODE
            "sort", "ordenar", "orden" -> SORT
            "stats", "estadisticas", "estadísticas", "history", "historial" -> STATS
            "tools", "herramientas" -> TOOLS
            "folder", "add_folder", "carpeta" -> ADD_FOLDER
            else -> null
        }

        fun decodeList(raw: String?): List<LibraryToolbarAction> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(",")
                .mapNotNull { fromKey(it) }
                .distinct()
                .take(MAX_PINNED)
        }

        fun encodeList(actions: List<LibraryToolbarAction>): String =
            actions.distinct().take(MAX_PINNED).joinToString(",") { it.key }
    }
}

/**
 * Modo de visibilidad del índice alfabético (A–Z) en Biblioteca.
 */
enum class AlphaIndexMode(
    val key: String,
    val label: String
) {
    NEVER("never", "Nunca"),
    AUTO("auto", "Al desplazar rápido"),
    ALWAYS("always", "Siempre");

    companion object {
        fun fromKey(raw: String?): AlphaIndexMode? = when (raw?.trim()?.lowercase()) {
            "never", "nunca", "off", "false", "0" -> NEVER
            "auto", "automatico", "automático", "fast", "rapido", "rápido" -> AUTO
            "always", "siempre", "on", "true", "1" -> ALWAYS
            else -> null
        }
    }
}

/**
 * Porcentaje de memoria RAM asignado a la caché de portadas de Coil.
 */
enum class ArtworkMemoryCacheMode(
    val percent: Int,
    val key: String,
    val label: String
) {
    LOW(10, "low", "Baja (10%)"),
    NORMAL(20, "normal", "Normal (20%)"),
    HIGH(30, "high", "Alta (30%)");

    companion object {
        fun fromKey(raw: String?): ArtworkMemoryCacheMode? = when (raw?.trim()?.lowercase()) {
            "low", "baja", "10", "10%" -> LOW
            "normal", "media", "default", "20", "20%" -> NORMAL
            "high", "alta", "30", "30%" -> HIGH
            else -> null
        }
    }
}

/**
 * Calidad / resolución del cálculo y renderizado del visualizador de audio.
 */
enum class VisualizerQuality(
    val key: String,
    val label: String,
    val defaultBarCount: Int,
    val minIntervalMs: Long
) {
    LOW("low", "Baja", 20, 48L),
    MEDIUM("medium", "Media", 32, 33L),
    HIGH("high", "Alta", 48, 33L);

    companion object {
        fun fromKey(raw: String?): VisualizerQuality? = when (raw?.trim()?.lowercase()) {
            "low", "baja" -> LOW
            "medium", "media", "normal", "med" -> MEDIUM
            "high", "alta" -> HIGH
            else -> null
        }
    }
}

/**
 * Todas las preferencias persistidas en DataStore y sincronizadas en vivo entre UI y Terminal.
 */
@Immutable
data class UserSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val accentMode: AccentMode = AccentMode.ALBUM,
    val customAccentHex: String = "#00E5FF",
    val coverSize: CoverSize = CoverSize.MEDIUM,
    val detailCoverStyle: DetailCoverStyle = DetailCoverStyle.LARGE,
    val showQualityBadges: Boolean = true,
    val showBottomNavBar: Boolean = false,
    val pinnedLibraryToolbarActions: List<LibraryToolbarAction> = emptyList(),
    val alphaIndexMode: AlphaIndexMode = AlphaIndexMode.AUTO,
    val viewMode: ViewMode = ViewMode.LIST,
    val gridColumns: Int = 2,
    val uiDensity: UiDensity = UiDensity.COMFORTABLE,
    val fontStyle: FontStyle = FontStyle.DEFAULT,
    val animationsEnabled: Boolean = true,
    val animationLevel: AnimationLevel = AnimationLevel.NORMAL,
    val effectsLevel: EffectsLevel = EffectsLevel.MAX,
    val hapticsEnabled: Boolean = true,
    val onlineLyricsSearchEnabled: Boolean = false,
    val onlineLyricsMode: OnlineLyricsMode = OnlineLyricsMode.MANUAL,
    val onlineLyricsWifiOnly: Boolean = false,
    val playerStyle: PlayerStyle = PlayerStyle.MODERN,
    val cornerStyle: CornerStyle = CornerStyle.ROUNDED,
    val glassStyle: GlassStyle = GlassStyle.NORMAL,
    val thinkingOrbsMode: ThinkingOrbsMode = ThinkingOrbsMode.NORMAL,
    val thinkingOrbsModeExplicitlySet: Boolean = false,
    val visibleTabs: List<LibraryTab> = LibraryTab.defaultTabs(),
    val crossfadeSeconds: Int = 0,
    val gaplessEnabled: Boolean = true,
    val autoScanOnLaunch: Boolean = true,
    val showVisualizer: Boolean = true,
    val visualizerMasterEnabled: Boolean = true,
    val visualizerQuality: VisualizerQuality = VisualizerQuality.MEDIUM,
    val startupScriptName: String = "startup.zx",
    val lyrics: LyricsSettings = LyricsSettings(),
    val customLyricsPresets: List<LyricsPreset> = emptyList(),
    val lyricsSongOffsets: Map<String, Long> = emptyMap(),
    val lyricsOutputLatenciesMs: Map<AudioOutputDeviceType, Long> = emptyMap(),
    val audioDsp: AudioDspSettings = AudioDspSettings(),
    val deviceProfilesAutoSwitch: Boolean = true,
    val deviceProfiles: Map<AudioOutputDeviceType, DeviceAudioProfile> = DeviceAudioProfileCodec.defaultProfiles(),
    val notificationSettings: NotificationCustomizationSettings = NotificationCustomizationSettings(),
    val personalization: PersonalizationSettings = PersonalizationSettings(),
    val zephyrLab: ZephyrLabSettings = ZephyrLabSettings(),
    val explorerRecents: List<ExplorerRecentEntry> = emptyList(),
    val terminalAliases: Map<String, String> = emptyMap(),
    val macros: List<ZephyrMacro> = emptyList(),
    val customCommands: List<CustomTerminalCommandDef> = emptyList(),
    val lastFm: LastFmSettings = LastFmSettings(),
    val icons: IconCustomizationSettings = IconCustomizationSettings(),
    val typography: TypographySystemSettings = TypographySystemSettings(),
    val lyricsProviderPrefs: List<LyricsProviderPref> = LyricsProviderCodec.defaultPrefs(),
    val ratingSettings: RatingSettings = RatingSettings(),
    val onlineRatingSettings: OnlineRatingSettings = OnlineRatingSettings(),
    val castSettings: CastSettings = CastSettings(),
    val hearingProtection: HearingProtectionSettings = HearingProtectionSettings(),
    val appUpdate: AppUpdateSettings = AppUpdateSettings(),
    val transition: TransitionSettings = TransitionSettings(),
    val aiAssistant: AiAssistantSettings = AiAssistantSettings(),
    val uiMemoryMode: UiMemoryMode = UiMemoryMode.ALWAYS,
    val uiMemoryTtlHours: Int = UiMemoryTtl.TWENTY_FOUR_HOURS.hours,
    val appStartDestination: AppStartDestination = AppStartDestination.RESUME,
    val sectionTransitionMode: SectionTransitionMode = SectionTransitionMode.CROSSFADE,
    val backToExitMode: BackToExitMode = BackToExitMode.DOUBLE_TAP,
    val backToInitialLibraryTab: Boolean = false,
    val showLicenseOnFirstLaunch: Boolean = false,
    val hasAcceptedLicense: Boolean = false,
    val artworkMemoryCacheMode: ArtworkMemoryCacheMode = ArtworkMemoryCacheMode.NORMAL,
    val artworkDiskCacheMb: Int = 100,
    val textFallbackEncoding: com.example.text.TextFallbackEncoding = com.example.text.TextFallbackEncoding.AUTO,
    val id3WriteVersion: com.example.text.Id3WriteVersion = com.example.text.Id3WriteVersion.V2_3_UTF16,
    val tagTextReviewPending: Boolean = true,
    val artistSettings: ArtistSettings = ArtistSettings(),
    val epSettings: EpSettings = EpSettings(),
    val launcherIconVariant: String = "dark"
) {
    fun lyricsLatencyFor(deviceType: AudioOutputDeviceType): Long =
        LyricsOutputLatencyCodec.clamp(lyricsOutputLatenciesMs[deviceType] ?: 0L)
}

enum class SectionTransitionMode(val key: String, val label: String) {
    CROSSFADE("fade", "Crossfade"),
    SLIDE("slide", "Deslizar"),
    NONE("none", "Ninguna");

    companion object {
        fun fromKey(key: String?): SectionTransitionMode? =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}

enum class BackToExitMode(val key: String, val label: String) {
    DOUBLE_TAP("double", "Doble toque"),
    SINGLE_TAP("single", "Un toque");

    companion object {
        fun fromKey(key: String?): BackToExitMode? =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}
