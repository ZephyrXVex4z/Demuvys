// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.example.model.AiChatAppearance
import com.example.model.AiChatBackgroundType
import com.example.model.AiChatThemePalette
import com.example.model.AiOrbTintMode
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Paleta de colores propia e independiente para el chat del Asistente IA.
 * Provista mediante [LocalAiChatColors] para no alterar el tema global ni el resto de pantallas.
 */
@Immutable
data class AiChatColors(
    val isDark: Boolean,
    val followAppTheme: Boolean,
    val backgroundType: AiChatBackgroundType,
    val backgroundColor: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    val userBubble: Color,
    val userText: Color,
    val aiText: Color,
    val aiSubtext: Color,
    val accent: Color,
    val onAccent: Color,
    val actionCard: Color,
    val actionCardText: Color,
    val bars: Color,
    val barsContent: Color,
    val inputField: Color,
    val inputText: Color,
    val inputPlaceholder: Color,
    val orbTint: Color,
    val divider: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val errorAccent: Color = Color(0xFFF87171),
    val errorCardBackground: Color = Color(0xFF362A36),
    val onErrorCard: Color = Color(0xFFF5ECEF)
) {
    val userTextContrastRatio: Float
        get() = AiChatColorUtils.contrastRatio(userText, userBubble)

    val aiTextContrastRatio: Float
        get() {
            val effectiveBg = when (backgroundType) {
                AiChatBackgroundType.GRADIENT -> AiChatColorUtils.blend(gradientStart, gradientEnd, 0.5f)
                AiChatBackgroundType.ALBUM_ART -> if (isDark) Color(0xFF10131A) else Color(0xFFEAECEF)
                else -> backgroundColor
            }
            return AiChatColorUtils.contrastRatio(aiText, effectiveBg)
        }

    val hasLowContrastWarning: Boolean
        get() = userTextContrastRatio < AiChatColorUtils.MIN_AA_TEXT_CONTRAST ||
            aiTextContrastRatio < AiChatColorUtils.MIN_AA_TEXT_CONTRAST
}

val LocalAiChatColors = staticCompositionLocalOf {
    AiChatColorUtils.defaultDarkChatColors()
}

object AiChatColorUtils {
    const val MIN_AA_TEXT_CONTRAST = 4.5f

    fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = foreground.luminance().coerceIn(0f, 1f)
        val l2 = background.luminance().coerceIn(0f, 1f)
        val bright = max(l1, l2)
        val dark = min(l1, l2)
        return (bright + 0.05f) / (dark + 0.05f)
    }

    fun meetsWcagAaText(foreground: Color, background: Color): Boolean =
        contrastRatio(foreground, background) >= MIN_AA_TEXT_CONTRAST

    fun parseHexColorOrNull(raw: String?): Color? {
        val clean = raw?.trim()?.removePrefix("#")?.uppercase(Locale.US) ?: return null
        if (!Regex("^[0-9A-F]{6}$").matches(clean)) return null
        val rgb = clean.toLongOrNull(16) ?: return null
        return Color(0xFF000000L or rgb)
    }

    fun parseHexColor(raw: String?, fallback: Color): Color =
        parseHexColorOrNull(raw) ?: fallback

    fun colorToHex(color: Color): String {
        val argb = color.toArgb()
        return String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
    }

    fun blend(first: Color, second: Color, ratio: Float): Color {
        val t = ratio.coerceIn(0f, 1f)
        return Color(
            red = first.red * (1f - t) + second.red * t,
            green = first.green * (1f - t) + second.green * t,
            blue = first.blue * (1f - t) + second.blue * t,
            alpha = 1f
        )
    }

    fun idealOnColor(background: Color): Color =
        if (background.luminance() > 0.45f) Color(0xFF10131A) else Color.White

    fun defaultDarkChatColors(): AiChatColors {
        val p = AiChatThemePalette.DEFAULT_DARK
        val actionCard = parseHexColor(p.actionCardHex, Color(0xFF1C212E))
        val errAccent = Color(0xFFF87171)
        val (errBg, onErr) = resolveErrorCardColors(baseCard = actionCard, errorAccent = errAccent, isDark = true)
        return AiChatColors(
            isDark = true,
            followAppTheme = true,
            backgroundType = AiChatBackgroundType.THEME,
            backgroundColor = parseHexColor(p.bgHex, Color(0xFF121318)),
            gradientStart = parseHexColor(p.bgGradientStartHex, Color(0xFF151A28)),
            gradientEnd = parseHexColor(p.bgGradientEndHex, Color(0xFF0B0D13)),
            userBubble = parseHexColor(p.userBubbleHex, Color(0xFF24548C)),
            userText = parseHexColor(p.userTextHex, Color.White),
            aiText = parseHexColor(p.aiTextHex, Color(0xFFECEFF4)),
            aiSubtext = Color(0xFFA6B0C3),
            accent = parseHexColor(p.accentHex, Color(0xFF38BDF8)),
            onAccent = Color(0xFF08141C),
            actionCard = actionCard,
            actionCardText = Color(0xFFECEFF4),
            bars = parseHexColor(p.barsHex, Color(0xFF171A23)),
            barsContent = Color(0xFFECEFF4),
            inputField = parseHexColor(p.inputHex, Color(0xFF1E2330)),
            inputText = Color(0xFFECEFF4),
            inputPlaceholder = Color(0xFF98A3B8),
            orbTint = Color.Unspecified,
            divider = Color(0xFF2B3242),
            errorContainer = Color(0xFF5C1D24),
            onErrorContainer = Color(0xFFFFDAD9),
            errorAccent = errAccent,
            errorCardBackground = errBg,
            onErrorCard = onErr
        )
    }

    private fun resolveErrorCardColors(
        baseCard: Color,
        errorAccent: Color,
        isDark: Boolean
    ): Pair<Color, Color> {
        val safeBase = when {
            isDark && baseCard.luminance() < 0.015f -> Color(0xFF1A1D26)
            !isDark && baseCard.luminance() > 0.98f -> Color(0xFFFAFAFC)
            else -> baseCard
        }
        val bg = blend(safeBase, errorAccent, 0.12f)
        val candidate = if (isDark) Color(0xFFF5ECEF) else Color(0xFF2B1316)
        val onBg = if (contrastRatio(candidate, bg) >= MIN_AA_TEXT_CONTRAST) {
            candidate
        } else {
            idealOnColor(bg)
        }
        return bg to onBg
    }

    fun resolveAiChatColors(
        appearance: AiChatAppearance,
        appColorScheme: ColorScheme,
        isDark: Boolean,
        isAmoled: Boolean = false
    ): AiChatColors {
        val clean = appearance.normalized()
        if (clean.followAppTheme) {
            val bg = if (isAmoled && isDark) Color.Black else appColorScheme.background
            val accent = appColorScheme.primary
            val aiText = appColorScheme.onBackground
            val bars = if (isAmoled && isDark) Color(0xFF0D0D10) else appColorScheme.surfaceContainerLow
            val input = if (isAmoled && isDark) Color(0xFF16161B) else appColorScheme.surfaceContainerHigh
            val actionCard = if (isAmoled && isDark) Color(0xFF141419) else appColorScheme.surfaceContainer
            val errAccent = if (isDark) Color(0xFFF87171) else Color(0xFFC62828)
            val (errBg, onErr) = resolveErrorCardColors(baseCard = actionCard, errorAccent = errAccent, isDark = isDark)
            return AiChatColors(
                isDark = isDark,
                followAppTheme = true,
                backgroundType = AiChatBackgroundType.THEME,
                backgroundColor = bg,
                gradientStart = bg,
                gradientEnd = appColorScheme.surfaceContainerLow,
                userBubble = appColorScheme.primaryContainer,
                userText = appColorScheme.onPrimaryContainer,
                aiText = aiText,
                aiSubtext = appColorScheme.onSurfaceVariant,
                accent = accent,
                onAccent = appColorScheme.onPrimary,
                actionCard = actionCard,
                actionCardText = appColorScheme.onSurface,
                bars = bars,
                barsContent = appColorScheme.onSurface,
                inputField = input,
                inputText = appColorScheme.onSurface,
                inputPlaceholder = appColorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                orbTint = if (clean.orbTintMode == AiOrbTintMode.CHAT_ACCENT) accent else Color.Unspecified,
                divider = appColorScheme.outlineVariant,
                errorContainer = appColorScheme.errorContainer,
                onErrorContainer = appColorScheme.onErrorContainer,
                errorAccent = errAccent,
                errorCardBackground = errBg,
                onErrorCard = onErr
            )
        }

        val palette = clean.paletteFor(isDark)
        val rawBg = when (palette.backgroundType) {
            AiChatBackgroundType.THEME -> if (isAmoled && isDark) Color.Black else appColorScheme.background
            else -> parseHexColor(palette.bgHex, appColorScheme.background)
        }
        val gradStart = if (palette.backgroundType == AiChatBackgroundType.GRADIENT) {
            parseHexColor(palette.bgGradientStartHex, rawBg)
        } else {
            rawBg
        }
        val gradEnd = if (palette.backgroundType == AiChatBackgroundType.GRADIENT) {
            parseHexColor(palette.bgGradientEndHex, rawBg)
        } else {
            rawBg
        }
        val userBubble = parseHexColor(palette.userBubbleHex, appColorScheme.primaryContainer)
        val userText = parseHexColor(palette.userTextHex, appColorScheme.onPrimaryContainer)
        val aiText = parseHexColor(palette.aiTextHex, appColorScheme.onBackground)
        val accent = parseHexColor(palette.accentHex, appColorScheme.primary)
        val actionCard = parseHexColor(palette.actionCardHex, appColorScheme.surfaceContainer)
        val bars = parseHexColor(palette.barsHex, appColorScheme.surfaceContainerLow)
        val inputField = parseHexColor(palette.inputHex, appColorScheme.surfaceContainerHigh)

        val effectiveBg = when (palette.backgroundType) {
            AiChatBackgroundType.GRADIENT -> blend(gradStart, gradEnd, 0.5f)
            AiChatBackgroundType.ALBUM_ART -> if (isDark) Color(0xFF10131A) else Color(0xFFE6E9EF)
            else -> rawBg
        }
        val aiSubtext = blend(aiText, effectiveBg, 0.36f)
        val barsContent = idealOnColor(bars)
        val inputText = idealOnColor(inputField)
        val actionCardText = idealOnColor(actionCard)
        val divider = blend(aiText, effectiveBg, 0.80f)
        val errAccent = if (isDark) Color(0xFFF87171) else Color(0xFFC62828)
        val (errBg, onErr) = resolveErrorCardColors(baseCard = actionCard, errorAccent = errAccent, isDark = isDark)

        return AiChatColors(
            isDark = isDark,
            followAppTheme = false,
            backgroundType = palette.backgroundType,
            backgroundColor = rawBg,
            gradientStart = gradStart,
            gradientEnd = gradEnd,
            userBubble = userBubble,
            userText = userText,
            aiText = aiText,
            aiSubtext = aiSubtext,
            accent = accent,
            onAccent = idealOnColor(accent),
            actionCard = actionCard,
            actionCardText = actionCardText,
            bars = bars,
            barsContent = barsContent,
            inputField = inputField,
            inputText = inputText,
            inputPlaceholder = blend(inputText, inputField, 0.42f),
            orbTint = if (clean.orbTintMode == AiOrbTintMode.CHAT_ACCENT) accent else Color.Unspecified,
            divider = divider,
            errorContainer = appColorScheme.errorContainer,
            onErrorContainer = appColorScheme.onErrorContainer,
            errorAccent = errAccent,
            errorCardBackground = errBg,
            onErrorCard = onErr
        )
    }
}
