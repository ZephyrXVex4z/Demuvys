package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.R
import com.example.model.FontStyle
import com.example.model.LyricsFontOption
import com.example.model.TypographySystemSettings

/**
 * Familias tipográficas locales instaladas con font-util en res/font/.
 */
val RobotoFlexFamily = FontFamily(Font(R.font.roboto_flex, FontWeight.Normal))
val SpaceGroteskFamily = FontFamily(Font(R.font.space_grotesk, FontWeight.Normal))
val PlusJakartaFamily = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))
val PlayfairDisplayFamily = FontFamily(Font(R.font.playfair_display, FontWeight.Normal))
val JetBrainsMonoFamily = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))
val InterFamily = FontFamily(Font(R.font.inter, FontWeight.Normal))
val PoppinsFamily = FontFamily(Font(R.font.poppins, FontWeight.Normal))
val NunitoFamily = FontFamily(Font(R.font.nunito, FontWeight.Normal))
val LoraFamily = FontFamily(Font(R.font.lora, FontWeight.Normal))
val FiraCodeFamily = FontFamily(Font(R.font.fira_code, FontWeight.Normal))

/**
 * Resuelve la familia tipográfica para la pantalla de letras sincronizadas (sobrecarga compatible).
 */
fun resolveLyricsFontFamily(option: LyricsFontOption, appFontStyle: FontStyle): FontFamily {
    val effective = when (option) {
        LyricsFontOption.APP -> appFontStyle
        LyricsFontOption.DEFAULT -> FontStyle.DEFAULT
        LyricsFontOption.GEOMETRIC -> FontStyle.GEOMETRIC
        LyricsFontOption.EDITORIAL -> FontStyle.EDITORIAL
        LyricsFontOption.MONO -> FontStyle.MONO
    }
    return when (effective) {
        FontStyle.DEFAULT -> RobotoFlexFamily
        FontStyle.GEOMETRIC -> SpaceGroteskFamily
        FontStyle.EDITORIAL -> PlayfairDisplayFamily
        FontStyle.MONO -> JetBrainsMonoFamily
    }
}

fun resolveLyricsFontFamily(
    option: LyricsFontOption,
    appFontStyle: FontStyle,
    typography: TypographySystemSettings,
    advancedZonesEnabled: Boolean = true
): FontFamily = ZephyrFontResolver.resolveLyricsFontFamily(
    lyricsFontOption = option,
    legacyAppFontStyle = appFontStyle,
    typography = typography,
    advancedZonesEnabled = advancedZonesEnabled
)

/**
 * Construye el sistema tipográfico Material 3 adaptado al sistema de fuentes y zonas.
 */
fun buildZephyrTypography(
    fontStyle: FontStyle,
    typography: TypographySystemSettings = TypographySystemSettings.fromLegacyFontStyle(fontStyle),
    advancedZonesEnabled: Boolean = true
): Typography = ZephyrFontResolver.buildZephyrTypography(
    typography = typography,
    legacyFontStyle = fontStyle,
    advancedZonesEnabled = advancedZonesEnabled
)

