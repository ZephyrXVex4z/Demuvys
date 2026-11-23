package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.model.AccentMode
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.UserSettings

val LocalUserSettings = staticCompositionLocalOf { UserSettings() }

/**
 * Tema principal de Zephyr con soporte para Claro, Oscuro, Negro AMOLED (#000000 real),
 * Automático, Color Dinámico (Material You) y acento extraído de la portada del álbum.
 */
@Composable
fun ZephyrTheme(
    settings: UserSettings,
    albumAccentColor: Color? = null,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (settings.themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
        AppThemeMode.AUTO -> systemDark
    }
    val isAmoled = settings.themeMode == AppThemeMode.AMOLED

    val customOrAlbumAccent = when (settings.accentMode) {
        AccentMode.ALBUM -> albumAccentColor ?: parseHexColorOrDefault(settings.customAccentHex)
        AccentMode.CUSTOM -> parseHexColorOrDefault(settings.customAccentHex)
        AccentMode.DYNAMIC -> parseHexColorOrDefault(settings.customAccentHex)
    }

    val colorScheme: ColorScheme = buildColorScheme(
        useDark = useDark,
        isAmoled = isAmoled,
        accentMode = settings.accentMode,
        accentColor = customOrAlbumAccent
    )

    val shapes = when (settings.cornerStyle) {
        CornerStyle.SHARP -> Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(4.dp),
            medium = RoundedCornerShape(6.dp),
            large = RoundedCornerShape(8.dp),
            extraLarge = RoundedCornerShape(10.dp)
        )
        CornerStyle.ROUNDED -> Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(22.dp),
            extraLarge = RoundedCornerShape(28.dp)
        )
        CornerStyle.PILL -> Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(16.dp),
            medium = RoundedCornerShape(24.dp),
            large = RoundedCornerShape(30.dp),
            extraLarge = RoundedCornerShape(36.dp)
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !useDark
                isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(LocalUserSettings provides settings) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildZephyrTypography(settings.fontStyle),
            shapes = shapes,
            content = content
        )
    }
}

@Composable
private fun buildColorScheme(
    useDark: Boolean,
    isAmoled: Boolean,
    accentMode: AccentMode,
    accentColor: Color
): ColorScheme {
    val context = LocalContext.current

    if (accentMode == AccentMode.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dynamic = if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return if (isAmoled) {
            dynamic.copy(
                background = AmoledBackground,
                surface = AmoledSurface,
                surfaceContainerLowest = AmoledBackground,
                surfaceContainerLow = AmoledSurfaceContainer,
                surfaceContainer = AmoledSurfaceContainer,
                surfaceContainerHigh = AmoledSurfaceVariant,
                surfaceContainerHighest = AmoledSurfaceVariant
            )
        } else {
            dynamic
        }
    }

    val onPrimary = if (accentColor.luminance() > 0.45f) Color(0xFF061018) else Color.White
    val primaryContainer = accentColor.copy(alpha = if (useDark) 0.22f else 0.16f)
    val onPrimaryContainer = if (useDark) accentColor else accentColor.copy(alpha = 0.9f)

    return if (!useDark) {
        lightColorScheme(
            primary = accentColor,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = ZephyrViolet,
            onSecondary = Color.White,
            tertiary = ZephyrCoral,
            background = LightBackground,
            onBackground = Color(0xFF101422),
            surface = LightSurface,
            onSurface = Color(0xFF101422),
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = Color(0xFF4C5670),
            surfaceContainerLowest = LightSurface,
            surfaceContainerLow = LightBackground,
            surfaceContainer = LightSurfaceVariant,
            surfaceContainerHigh = Color(0xFFE1E7F4),
            outline = LightOutline
        )
    } else if (isAmoled) {
        darkColorScheme(
            primary = accentColor,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = accentColor,
            secondary = ZephyrViolet,
            onSecondary = Color.White,
            tertiary = ZephyrCoral,
            background = AmoledBackground,
            onBackground = Color(0xFFF3F6FC),
            surface = AmoledSurface,
            onSurface = Color(0xFFF3F6FC),
            surfaceVariant = AmoledSurfaceVariant,
            onSurfaceVariant = Color(0xFF9BA4BD),
            surfaceContainerLowest = AmoledBackground,
            surfaceContainerLow = AmoledSurfaceContainer,
            surfaceContainer = AmoledSurfaceContainer,
            surfaceContainerHigh = AmoledSurfaceVariant,
            surfaceContainerHighest = Color(0xFF181C28),
            outline = AmoledOutline
        )
    } else {
        darkColorScheme(
            primary = accentColor,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = accentColor,
            secondary = ZephyrViolet,
            onSecondary = Color.White,
            tertiary = ZephyrCoral,
            background = DarkBackground,
            onBackground = Color(0xFFEFF3FB),
            surface = DarkSurface,
            onSurface = Color(0xFFEFF3FB),
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = Color(0xFF9BA5C0),
            surfaceContainerLowest = DarkBackground,
            surfaceContainerLow = DarkSurface,
            surfaceContainer = DarkSurfaceVariant,
            surfaceContainerHigh = Color(0xFF222940),
            outline = DarkOutline
        )
    }
}
