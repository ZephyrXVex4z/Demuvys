// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.model

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class AiProcessDisplayMode(val key: String, val label: String) {
    NONE("none", "Ninguno"),
    CURRENT_ONLY("current", "Solo el actual"),
    FULL_LIST("full", "Lista completa");

    companion object {
        fun fromKey(raw: String?): AiProcessDisplayMode = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "none", "ninguno", "off" -> NONE
            "current", "solo", "actual", "current_only" -> CURRENT_ONLY
            "full", "all", "lista", "completa", "full_list" -> FULL_LIST
            else -> FULL_LIST
        }
    }
}

enum class AiChatStyle(val key: String, val label: String) {
    MODERN("modern", "Moderno"),
    BUBBLES("bubbles", "Burbujas"),
    COMPACT("compact", "Compacto");

    companion object {
        fun fromKey(raw: String?): AiChatStyle = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "modern", "moderno" -> MODERN
            "bubbles", "burbujas", "bubble" -> BUBBLES
            "compact", "compacto" -> COMPACT
            else -> MODERN
        }
    }
}

enum class AiTypingSpeed(val key: String, val label: String, val msPerWord: Long) {
    FAST("fast", "Rápida", 18L),
    NORMAL("normal", "Normal", 36L),
    SLOW("slow", "Lenta", 68L),
    INSTANT("instant", "Instantánea", 0L);

    companion object {
        fun fromKey(raw: String?): AiTypingSpeed = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "fast", "rapida", "rápida" -> FAST
            "slow", "lenta" -> SLOW
            "instant", "instantanea", "instantánea", "off" -> INSTANT
            else -> NORMAL
        }
    }
}

enum class AiChatBackgroundType(val key: String, val label: String) {
    THEME("theme", "Color del tema"),
    SOLID("solid", "Color sólido"),
    GRADIENT("gradient", "Degradado"),
    ALBUM_ART("album", "Portada difuminada");

    companion object {
        fun fromKey(raw: String?): AiChatBackgroundType = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "solid", "solido", "sólido" -> SOLID
            "gradient", "degradado" -> GRADIENT
            "album", "album_art", "portada", "cover" -> ALBUM_ART
            else -> THEME
        }
    }
}

enum class AiChatDensity(val key: String, val label: String) {
    COMPACT("compact", "Compacta"),
    NORMAL("normal", "Normal"),
    SPACIOUS("spacious", "Amplia");

    companion object {
        fun fromKey(raw: String?): AiChatDensity = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "compact", "compacta" -> COMPACT
            "spacious", "amplia", "wide" -> SPACIOUS
            else -> NORMAL
        }
    }
}

enum class AiOrbTintMode(val key: String, val label: String) {
    DEFAULT("default", "Por defecto"),
    CHAT_ACCENT("accent", "Acento del chat");

    companion object {
        fun fromKey(raw: String?): AiOrbTintMode = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "accent", "acento", "chat_accent" -> CHAT_ACCENT
            else -> DEFAULT
        }
    }
}

@Immutable
data class AiChatThemePalette(
    val backgroundType: AiChatBackgroundType = AiChatBackgroundType.THEME,
    val bgHex: String = "#121318",
    val bgGradientStartHex: String = "#141824",
    val bgGradientEndHex: String = "#0B0D14",
    val userBubbleHex: String = "#254E7A",
    val userTextHex: String = "#FFFFFF",
    val aiTextHex: String = "#ECEFF4",
    val accentHex: String = "#38BDF8",
    val actionCardHex: String = "#1C212E",
    val barsHex: String = "#171A23",
    val inputHex: String = "#1E2330"
) {
    fun normalized(isDark: Boolean): AiChatThemePalette {
        val fallback = if (isDark) DEFAULT_DARK else DEFAULT_LIGHT
        return copy(
            bgHex = normalizeHex(bgHex, fallback.bgHex),
            bgGradientStartHex = normalizeHex(bgGradientStartHex, fallback.bgGradientStartHex),
            bgGradientEndHex = normalizeHex(bgGradientEndHex, fallback.bgGradientEndHex),
            userBubbleHex = normalizeHex(userBubbleHex, fallback.userBubbleHex),
            userTextHex = normalizeHex(userTextHex, fallback.userTextHex),
            aiTextHex = normalizeHex(aiTextHex, fallback.aiTextHex),
            accentHex = normalizeHex(accentHex, fallback.accentHex),
            actionCardHex = normalizeHex(actionCardHex, fallback.actionCardHex),
            barsHex = normalizeHex(barsHex, fallback.barsHex),
            inputHex = normalizeHex(inputHex, fallback.inputHex)
        )
    }

    companion object {
        val DEFAULT_LIGHT = AiChatThemePalette(
            backgroundType = AiChatBackgroundType.THEME,
            bgHex = "#F7F8FC",
            bgGradientStartHex = "#F7F8FC",
            bgGradientEndHex = "#E9EEF8",
            userBubbleHex = "#1E5BB8",
            userTextHex = "#FFFFFF",
            aiTextHex = "#151821",
            accentHex = "#1E5BB8",
            actionCardHex = "#ECEFF7",
            barsHex = "#F1F3F9",
            inputHex = "#E7EBF4"
        )

        val DEFAULT_DARK = AiChatThemePalette(
            backgroundType = AiChatBackgroundType.THEME,
            bgHex = "#121318",
            bgGradientStartHex = "#151A28",
            bgGradientEndHex = "#0B0D13",
            userBubbleHex = "#24548C",
            userTextHex = "#FFFFFF",
            aiTextHex = "#ECEFF4",
            accentHex = "#38BDF8",
            actionCardHex = "#1C212E",
            barsHex = "#171A23",
            inputHex = "#1E2330"
        )

        fun normalizeHex(raw: String?, fallback: String): String {
            val clean = raw?.trim()?.removePrefix("#")?.uppercase(Locale.US).orEmpty()
            return if (Regex("^[0-9A-F]{6}$").matches(clean)) "#$clean" else fallback
        }
    }
}

@Immutable
data class AiChatAppearancePreset(
    val name: String,
    val isBuiltIn: Boolean = false,
    val followAppTheme: Boolean = false,
    val lightPalette: AiChatThemePalette = AiChatThemePalette.DEFAULT_LIGHT,
    val darkPalette: AiChatThemePalette = AiChatThemePalette.DEFAULT_DARK,
    val orbTintMode: AiOrbTintMode = AiOrbTintMode.DEFAULT,
    val cornerRadiusDp: Int = 18
)

@Immutable
data class AiChatAppearance(
    val followAppTheme: Boolean = true,
    val lightPalette: AiChatThemePalette = AiChatThemePalette.DEFAULT_LIGHT,
    val darkPalette: AiChatThemePalette = AiChatThemePalette.DEFAULT_DARK,
    val orbTintMode: AiOrbTintMode = AiOrbTintMode.DEFAULT,
    val cornerRadiusDp: Int = 18,
    val textScalePercent: Int = 100,
    val lineHeightMultiplier: Float = 1.38f,
    val density: AiChatDensity = AiChatDensity.NORMAL,
    val bubbleMaxWidthFraction: Float = 0.86f,
    val activePresetName: String = "Seguir tema",
    val customPresets: List<AiChatAppearancePreset> = emptyList()
) {
    fun paletteFor(isDark: Boolean): AiChatThemePalette =
        if (isDark) darkPalette.normalized(true) else lightPalette.normalized(false)

    fun withPalette(isDark: Boolean, transform: (AiChatThemePalette) -> AiChatThemePalette): AiChatAppearance =
        if (isDark) {
            copy(
                followAppTheme = false,
                darkPalette = transform(darkPalette).normalized(true),
                activePresetName = "Personalizado"
            )
        } else {
            copy(
                followAppTheme = false,
                lightPalette = transform(lightPalette).normalized(false),
                activePresetName = "Personalizado"
            )
        }

    fun normalized(): AiChatAppearance = copy(
        lightPalette = lightPalette.normalized(false),
        darkPalette = darkPalette.normalized(true),
        cornerRadiusDp = cornerRadiusDp.coerceIn(4, 28),
        textScalePercent = textScalePercent.coerceIn(80, 150),
        lineHeightMultiplier = lineHeightMultiplier.coerceIn(1.1f, 1.8f),
        bubbleMaxWidthFraction = bubbleMaxWidthFraction.coerceIn(0.65f, 0.96f),
        activePresetName = activePresetName.trim().ifBlank { "Seguir tema" },
        customPresets = customPresets.take(24)
    )
}

object BuiltInAiChatPresets {
    val all: List<AiChatAppearancePreset> = listOf(
        AiChatAppearancePreset(
            name = "Seguir tema",
            isBuiltIn = true,
            followAppTheme = true,
            lightPalette = AiChatThemePalette.DEFAULT_LIGHT,
            darkPalette = AiChatThemePalette.DEFAULT_DARK,
            orbTintMode = AiOrbTintMode.DEFAULT,
            cornerRadiusDp = 18
        ),
        AiChatAppearancePreset(
            name = "Medianoche",
            isBuiltIn = true,
            followAppTheme = false,
            lightPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.GRADIENT,
                bgHex = "#ECEFF9",
                bgGradientStartHex = "#F4F6FD",
                bgGradientEndHex = "#E1E6F7",
                userBubbleHex = "#283593",
                userTextHex = "#FFFFFF",
                aiTextHex = "#14182B",
                accentHex = "#3949AB",
                actionCardHex = "#E4E8F5",
                barsHex = "#EAEDF8",
                inputHex = "#DFE4F3"
            ),
            darkPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.GRADIENT,
                bgHex = "#0B1021",
                bgGradientStartHex = "#111A36",
                bgGradientEndHex = "#060812",
                userBubbleHex = "#243B73",
                userTextHex = "#F8FAFF",
                aiTextHex = "#E7ECFF",
                accentHex = "#60A5FA",
                actionCardHex = "#141C33",
                barsHex = "#0D1326",
                inputHex = "#18213D"
            ),
            orbTintMode = AiOrbTintMode.CHAT_ACCENT,
            cornerRadiusDp = 18
        ),
        AiChatAppearancePreset(
            name = "Papel",
            isBuiltIn = true,
            followAppTheme = false,
            lightPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.SOLID,
                bgHex = "#FAF6EE",
                bgGradientStartHex = "#FAF6EE",
                bgGradientEndHex = "#F2ECE0",
                userBubbleHex = "#6B4F35",
                userTextHex = "#FFFDF9",
                aiTextHex = "#2B2219",
                accentHex = "#8B5E34",
                actionCardHex = "#EFE7D8",
                barsHex = "#F5EFE3",
                inputHex = "#EDE4D3"
            ),
            darkPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.SOLID,
                bgHex = "#1F1B16",
                bgGradientStartHex = "#1F1B16",
                bgGradientEndHex = "#17130F",
                userBubbleHex = "#6D4F34",
                userTextHex = "#FFF8F0",
                aiTextHex = "#EFE7DA",
                accentHex = "#D4A373",
                actionCardHex = "#2A241D",
                barsHex = "#241F19",
                inputHex = "#302820"
            ),
            orbTintMode = AiOrbTintMode.CHAT_ACCENT,
            cornerRadiusDp = 14
        ),
        AiChatAppearancePreset(
            name = "Neón",
            isBuiltIn = true,
            followAppTheme = false,
            lightPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.SOLID,
                bgHex = "#F3FAFC",
                bgGradientStartHex = "#F3FAFC",
                bgGradientEndHex = "#E4F4F9",
                userBubbleHex = "#006680",
                userTextHex = "#FFFFFF",
                aiTextHex = "#0E1D24",
                accentHex = "#00839E",
                actionCardHex = "#E2F2F7",
                barsHex = "#ECF7FA",
                inputHex = "#DDF0F6"
            ),
            darkPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.GRADIENT,
                bgHex = "#080B10",
                bgGradientStartHex = "#0D1520",
                bgGradientEndHex = "#05070B",
                userBubbleHex = "#0A4F5C",
                userTextHex = "#ECFEFF",
                aiTextHex = "#E6FBFF",
                accentHex = "#00E5FF",
                actionCardHex = "#111A24",
                barsHex = "#0A1017",
                inputHex = "#131F2B"
            ),
            orbTintMode = AiOrbTintMode.CHAT_ACCENT,
            cornerRadiusDp = 20
        ),
        AiChatAppearancePreset(
            name = "Mono",
            isBuiltIn = true,
            followAppTheme = false,
            lightPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.SOLID,
                bgHex = "#FFFFFF",
                bgGradientStartHex = "#FFFFFF",
                bgGradientEndHex = "#F2F2F2",
                userBubbleHex = "#18181B",
                userTextHex = "#FFFFFF",
                aiTextHex = "#18181B",
                accentHex = "#27272A",
                actionCardHex = "#F4F4F5",
                barsHex = "#FAFAFA",
                inputHex = "#ECECEE"
            ),
            darkPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.SOLID,
                bgHex = "#09090B",
                bgGradientStartHex = "#09090B",
                bgGradientEndHex = "#000000",
                userBubbleHex = "#27272A",
                userTextHex = "#FAFAFA",
                aiTextHex = "#F4F4F5",
                accentHex = "#E4E4E7",
                actionCardHex = "#18181B",
                barsHex = "#111113",
                inputHex = "#1C1C1F"
            ),
            orbTintMode = AiOrbTintMode.DEFAULT,
            cornerRadiusDp = 12
        ),
        AiChatAppearancePreset(
            name = "Océano",
            isBuiltIn = true,
            followAppTheme = false,
            lightPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.GRADIENT,
                bgHex = "#EFF8FA",
                bgGradientStartHex = "#F1FAFC",
                bgGradientEndHex = "#DCEFF4",
                userBubbleHex = "#0B5D69",
                userTextHex = "#FFFFFF",
                aiTextHex = "#0D2429",
                accentHex = "#0E7482",
                actionCardHex = "#DFEFF3",
                barsHex = "#E9F5F8",
                inputHex = "#D8ECF1"
            ),
            darkPalette = AiChatThemePalette(
                backgroundType = AiChatBackgroundType.GRADIENT,
                bgHex = "#09181D",
                bgGradientStartHex = "#0D2830",
                bgGradientEndHex = "#051014",
                userBubbleHex = "#0D5C6B",
                userTextHex = "#F0FDFF",
                aiTextHex = "#E0F5F8",
                accentHex = "#2DD4BF",
                actionCardHex = "#102830",
                barsHex = "#0A1D24",
                inputHex = "#132E37"
            ),
            orbTintMode = AiOrbTintMode.CHAT_ACCENT,
            cornerRadiusDp = 22
        )
    )

    fun findByName(raw: String?, customPresets: List<AiChatAppearancePreset> = emptyList()): AiChatAppearancePreset? {
        val clean = raw?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = when (clean) {
            "tema", "follow", "seguir", "seguir tema", "default" -> "Seguir tema"
            "midnight", "medianoche" -> "Medianoche"
            "paper", "papel" -> "Papel"
            "neon", "neón" -> "Neón"
            "mono", "monocromo" -> "Mono"
            "ocean", "oceano", "océano" -> "Océano"
            else -> null
        }
        return (all + customPresets).find { preset ->
            (normalized != null && preset.name.equals(normalized, ignoreCase = true)) ||
                preset.name.equals(clean, ignoreCase = true)
        }
    }

    fun applyPreset(current: AiChatAppearance, preset: AiChatAppearancePreset): AiChatAppearance =
        current.copy(
            followAppTheme = preset.followAppTheme,
            lightPalette = preset.lightPalette.normalized(false),
            darkPalette = preset.darkPalette.normalized(true),
            orbTintMode = preset.orbTintMode,
            cornerRadiusDp = preset.cornerRadiusDp.coerceIn(4, 28),
            activePresetName = preset.name
        ).normalized()
}

object AiChatAppearanceCodec {
    private const val PACKAGE_VERSION = 1

    fun encodePalette(p: AiChatThemePalette): JSONObject = JSONObject().apply {
        put("backgroundType", p.backgroundType.key)
        put("bgHex", p.bgHex)
        put("bgGradientStartHex", p.bgGradientStartHex)
        put("bgGradientEndHex", p.bgGradientEndHex)
        put("userBubbleHex", p.userBubbleHex)
        put("userTextHex", p.userTextHex)
        put("aiTextHex", p.aiTextHex)
        put("accentHex", p.accentHex)
        put("actionCardHex", p.actionCardHex)
        put("barsHex", p.barsHex)
        put("inputHex", p.inputHex)
    }

    fun decodePalette(obj: JSONObject?, isDark: Boolean): AiChatThemePalette {
        val def = if (isDark) AiChatThemePalette.DEFAULT_DARK else AiChatThemePalette.DEFAULT_LIGHT
        if (obj == null) return def
        return AiChatThemePalette(
            backgroundType = AiChatBackgroundType.fromKey(obj.optString("backgroundType", def.backgroundType.key)),
            bgHex = obj.optString("bgHex", def.bgHex),
            bgGradientStartHex = obj.optString("bgGradientStartHex", def.bgGradientStartHex),
            bgGradientEndHex = obj.optString("bgGradientEndHex", def.bgGradientEndHex),
            userBubbleHex = obj.optString("userBubbleHex", def.userBubbleHex),
            userTextHex = obj.optString("userTextHex", def.userTextHex),
            aiTextHex = obj.optString("aiTextHex", def.aiTextHex),
            accentHex = obj.optString("accentHex", def.accentHex),
            actionCardHex = obj.optString("actionCardHex", def.actionCardHex),
            barsHex = obj.optString("barsHex", def.barsHex),
            inputHex = obj.optString("inputHex", def.inputHex)
        ).normalized(isDark)
    }

    fun encodePreset(p: AiChatAppearancePreset): JSONObject = JSONObject().apply {
        put("name", p.name)
        put("followAppTheme", p.followAppTheme)
        put("lightPalette", encodePalette(p.lightPalette))
        put("darkPalette", encodePalette(p.darkPalette))
        put("orbTintMode", p.orbTintMode.key)
        put("cornerRadiusDp", p.cornerRadiusDp)
    }

    fun decodePreset(obj: JSONObject?, isBuiltIn: Boolean = false): AiChatAppearancePreset? {
        if (obj == null) return null
        val name = obj.optString("name").trim()
        if (name.isEmpty()) return null
        return AiChatAppearancePreset(
            name = name,
            isBuiltIn = isBuiltIn,
            followAppTheme = obj.optBoolean("followAppTheme", false),
            lightPalette = decodePalette(obj.optJSONObject("lightPalette"), isDark = false),
            darkPalette = decodePalette(obj.optJSONObject("darkPalette"), isDark = true),
            orbTintMode = AiOrbTintMode.fromKey(obj.optString("orbTintMode")),
            cornerRadiusDp = obj.optInt("cornerRadiusDp", 18).coerceIn(4, 28)
        )
    }

    fun encode(a: AiChatAppearance): JSONObject = JSONObject().apply {
        val clean = a.normalized()
        put("followAppTheme", clean.followAppTheme)
        put("lightPalette", encodePalette(clean.lightPalette))
        put("darkPalette", encodePalette(clean.darkPalette))
        put("orbTintMode", clean.orbTintMode.key)
        put("cornerRadiusDp", clean.cornerRadiusDp)
        put("textScalePercent", clean.textScalePercent)
        put("lineHeightMultiplier", clean.lineHeightMultiplier.toDouble())
        put("density", clean.density.key)
        put("bubbleMaxWidthFraction", clean.bubbleMaxWidthFraction.toDouble())
        put("activePresetName", clean.activePresetName)
        put("customPresets", JSONArray().apply {
            clean.customPresets.forEach { put(encodePreset(it)) }
        })
    }

    fun decode(obj: JSONObject?): AiChatAppearance {
        if (obj == null) return AiChatAppearance()
        val presetsArr = obj.optJSONArray("customPresets")
        val presets = buildList {
            if (presetsArr != null) {
                for (i in 0 until presetsArr.length()) {
                    decodePreset(presetsArr.optJSONObject(i), isBuiltIn = false)?.let { add(it) }
                }
            }
        }
        return AiChatAppearance(
            followAppTheme = obj.optBoolean("followAppTheme", true),
            lightPalette = decodePalette(obj.optJSONObject("lightPalette"), isDark = false),
            darkPalette = decodePalette(obj.optJSONObject("darkPalette"), isDark = true),
            orbTintMode = AiOrbTintMode.fromKey(obj.optString("orbTintMode")),
            cornerRadiusDp = obj.optInt("cornerRadiusDp", 18),
            textScalePercent = obj.optInt("textScalePercent", 100),
            lineHeightMultiplier = obj.optDouble("lineHeightMultiplier", 1.38).toFloat(),
            density = AiChatDensity.fromKey(obj.optString("density")),
            bubbleMaxWidthFraction = obj.optDouble("bubbleMaxWidthFraction", 0.86).toFloat(),
            activePresetName = obj.optString("activePresetName", "Seguir tema"),
            customPresets = presets
        ).normalized()
    }

    fun encodePackage(appearance: AiChatAppearance): String = JSONObject().apply {
        put("zephyrAiChatAppearanceVersion", PACKAGE_VERSION)
        put("app", "MuZicBit")
        put("exportedAtEpochMs", System.currentTimeMillis())
        put("appearance", encode(appearance))
    }.toString(2)

    fun decodePackage(rawJson: String?): AiChatAppearance? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(rawJson)
            val appObj = when {
                obj.has("zephyrAiChatAppearanceVersion") -> obj.optJSONObject("appearance")
                obj.has("lightPalette") || obj.has("darkPalette") -> obj
                else -> null
            } ?: return null
            decode(appObj)
        }.getOrNull()
    }
}
