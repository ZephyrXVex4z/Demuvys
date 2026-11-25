package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.FontStyle
import com.example.model.LyricsFontOption

/**
 * Familias tipográficas locales instaladas con font-util en res/font/.
 */
val RobotoFlexFamily = FontFamily(Font(R.font.roboto_flex, FontWeight.Normal))
val SpaceGroteskFamily = FontFamily(Font(R.font.space_grotesk, FontWeight.Normal))
val PlusJakartaFamily = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))
val PlayfairDisplayFamily = FontFamily(Font(R.font.playfair_display, FontWeight.Normal))
val JetBrainsMonoFamily = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))

/**
 * Resuelve la familia tipográfica para la pantalla de letras sincronizadas.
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

/**
 * Construye el sistema tipográfico Material 3 adaptado a la preferencia del usuario.
 */
fun buildZephyrTypography(fontStyle: FontStyle): Typography {
    val (displayFamily, bodyFamily) = when (fontStyle) {
        FontStyle.DEFAULT -> RobotoFlexFamily to RobotoFlexFamily
        FontStyle.GEOMETRIC -> SpaceGroteskFamily to PlusJakartaFamily
        FontStyle.EDITORIAL -> PlayfairDisplayFamily to PlusJakartaFamily
        FontStyle.MONO -> JetBrainsMonoFamily to JetBrainsMonoFamily
    }

    return Typography(
        displaySmall = TextStyle(
            fontFamily = displayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 38.sp
        ),
        headlineMedium = TextStyle(
            fontFamily = displayFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 24.sp,
            lineHeight = 30.sp
        ),
        headlineSmall = TextStyle(
            fontFamily = displayFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            lineHeight = 26.sp
        ),
        titleLarge = TextStyle(
            fontFamily = displayFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 19.sp,
            lineHeight = 25.sp
        ),
        titleMedium = TextStyle(
            fontFamily = displayFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            lineHeight = 22.sp
        ),
        titleSmall = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 22.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 19.sp
        ),
        bodySmall = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 16.sp
        ),
        labelLarge = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 18.sp
        ),
        labelMedium = TextStyle(
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 15.sp
        ),
        labelSmall = TextStyle(
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            lineHeight = 14.sp
        )
    )
}
