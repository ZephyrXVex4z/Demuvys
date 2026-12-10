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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.coil.AlbumThemePalette
import com.example.data.icons.IconPackData
import com.example.experience.CapabilityIds
import com.example.experience.CapabilitySnapshot
import com.example.model.AccentMode
import com.example.model.AnimationLevel
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.EffectsLevel
import com.example.model.FontStyle
import com.example.model.GlassStyle
import com.example.model.IconCustomizationSettings
import com.example.model.PerformanceMode
import com.example.model.ThinkingOrbsMode
import com.example.model.UserSettings
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.ProvideThinkingOrbClock
import com.example.ui.icons.LocalIconPack
import com.example.ui.icons.LocalIconSettings

val LocalUserSettings = staticCompositionLocalOf { UserSettings() }

/**
 * Tema principal de Zephyr con soporte para Claro, Oscuro, Negro AMOLED (#000000 real),
 * Automático, Color Dinámico (Material You), acento de portada y tema completo basado en portada.
 */
@Composable
fun ZephyrTheme(
    settings: UserSettings,
    albumAccentColor: Color? = null,
    albumPalette: AlbumThemePalette? = null,
    capabilities: CapabilitySnapshot? = null,
    activeIconPack: IconPackData? = null,
    performanceAutoDowngradeLevel: EffectsLevel? = null,
    content: @Composable () -> Unit
) {
    val fullCustomization = capabilities?.isEnabled(CapabilityIds.CUSTOMIZATION_FULL) ?: true
    val customIconsAdvanced = capabilities?.isEnabled(CapabilityIds.CUSTOM_ICONS_ADVANCED) ?: true
    val typographyAdvanced = capabilities?.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED) ?: true
    val effectiveThemeMode = if (fullCustomization) {
        settings.themeMode
    } else if (settings.themeMode == AppThemeMode.AMOLED) {
        AppThemeMode.DARK
    } else {
        settings.themeMode
    }

    val systemDark = isSystemInDarkTheme()
    val useDark = when (effectiveThemeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
        AppThemeMode.AUTO -> systemDark
    }
    val isAmoled = effectiveThemeMode == AppThemeMode.AMOLED
    val coverFullTheme = fullCustomization &&
        settings.personalization.coverBasedThemeEnabled &&
        albumPalette != null

    val effectiveAccentMode = if (fullCustomization) settings.accentMode else AccentMode.DYNAMIC
    val customOrAlbumAccent = when {
        coverFullTheme -> albumPalette!!.primary
        effectiveAccentMode == AccentMode.ALBUM -> albumAccentColor ?: parseHexColorOrDefault(settings.customAccentHex)
        effectiveAccentMode == AccentMode.CUSTOM -> parseHexColorOrDefault(settings.customAccentHex)
        else -> parseHexColorOrDefault(settings.customAccentHex)
    }

    val colorScheme: ColorScheme = buildColorScheme(
        useDark = useDark,
        isAmoled = isAmoled,
        accentMode = if (coverFullTheme) AccentMode.ALBUM else effectiveAccentMode,
        accentColor = customOrAlbumAccent,
        albumPalette = if (coverFullTheme) albumPalette else null
    )

    val effectiveCornerStyle = if (fullCustomization) settings.cornerStyle else CornerStyle.ROUNDED
    val shapes = when (effectiveCornerStyle) {
        CornerStyle.SHARP -> Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(4.dp),
            medium = RoundedCornerShape(6.dp),
            large = RoundedCornerShape(8.dp),
            extraLarge = RoundedCornerShape(10.dp)
        )
        CornerStyle.ROUNDED -> Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(30.dp)
        )
        CornerStyle.PILL -> Shapes(
            extraSmall = RoundedCornerShape(12.dp),
            small = RoundedCornerShape(18.dp),
            medium = RoundedCornerShape(26.dp),
            large = RoundedCornerShape(32.dp),
            extraLarge = RoundedCornerShape(38.dp)
        )
    }

    val context = LocalContext.current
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

    val effectiveFontStyle = if (fullCustomization) settings.fontStyle else FontStyle.DEFAULT
    val userRequestedEffects = if (fullCustomization) settings.effectsLevel else EffectsLevel.BALANCED
    val performanceCappedEffects = when (settings.zephyrLab.performanceMode) {
        PerformanceMode.MAX -> userRequestedEffects
        PerformanceMode.BALANCED -> userRequestedEffects.capping(EffectsLevel.BALANCED)
        PerformanceMode.LOW -> userRequestedEffects.capping(EffectsLevel.MIN)
        PerformanceMode.AUTO -> performanceAutoDowngradeLevel?.let { userRequestedEffects.capping(it) }
            ?: userRequestedEffects
    }
    val effectiveEffectsLevel = resolveEffectiveEffectsLevel(context, performanceCappedEffects)
    val effectiveAnimLevel = when {
        !fullCustomization -> AnimationLevel.NORMAL
        settings.animationLevel == AnimationLevel.OFF || effectiveEffectsLevel == EffectsLevel.OFF -> AnimationLevel.OFF
        settings.animationLevel == AnimationLevel.REDUCED || effectiveEffectsLevel == EffectsLevel.MIN -> AnimationLevel.REDUCED
        else -> effectiveEffectsLevel.toAnimationLevel()
    }
    val effectiveHaptics = settings.hapticsEnabled && effectiveEffectsLevel != EffectsLevel.OFF

    val effectiveIconSettings = if (fullCustomization && customIconsAdvanced) {
        settings.icons
    } else {
        IconCustomizationSettings()
    }
    val effectiveIconPack = if (fullCustomization && customIconsAdvanced) activeIconPack else null

    val currentDensity = LocalDensity.current
    val baseSystemScale = if (settings.typography.followSystemFontScale) currentDensity.fontScale else 1.0f
    val globalScaleFactor = if (typographyAdvanced) {
        (settings.typography.globalScalePercent / 100f).coerceIn(0.80f, 1.50f)
    } else {
        1.0f
    }
    val effectiveFontScale = (baseSystemScale * globalScaleFactor).coerceIn(0.65f, 2.20f)
    val scaledDensity = Density(density = currentDensity.density, fontScale = effectiveFontScale)

    val effectiveGlassStyle = if (fullCustomization) settings.glassStyle else GlassStyle.SUBTLE
    val effectiveOrbsMode = settings.thinkingOrbsMode
    val forceCap30Fps = settings.zephyrLab.performanceMode == PerformanceMode.LOW ||
        effectiveEffectsLevel == EffectsLevel.BALANCED ||
        effectiveAnimLevel == AnimationLevel.REDUCED

    CompositionLocalProvider(
        LocalUserSettings provides settings,
        LocalCapabilities provides (capabilities ?: CapabilitySnapshot()),
        LocalAnimationLevel provides effectiveAnimLevel,
        LocalEffectsLevel provides effectiveEffectsLevel,
        LocalHapticsEnabled provides effectiveHaptics,
        LocalThinkingOrbsMode provides effectiveOrbsMode,
        LocalGlassStyle provides effectiveGlassStyle,
        LocalIconSettings provides effectiveIconSettings,
        LocalIconPack provides effectiveIconPack,
        LocalTypographyConfig provides settings.typography,
        LocalFontResolver provides ZephyrFontResolver,
        LocalDensity provides scaledDensity
    ) {
        ProvideThinkingOrbClock(capTo30Fps = forceCap30Fps) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = buildZephyrTypography(
                    fontStyle = effectiveFontStyle,
                    typography = settings.typography,
                    advancedZonesEnabled = typographyAdvanced
                ),
                shapes = shapes,
                content = content
            )
        }
    }
}

@Composable
private fun buildColorScheme(
    useDark: Boolean,
    isAmoled: Boolean,
    accentMode: AccentMode,
    accentColor: Color,
    albumPalette: AlbumThemePalette?
): ColorScheme {
    val context = LocalContext.current

    if (albumPalette == null && accentMode == AccentMode.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
    val primaryContainer = accentColor.copy(alpha = if (useDark) 0.24f else 0.16f)
    val onPrimaryContainer = if (useDark) accentColor else accentColor.copy(alpha = 0.9f)
    val secondaryColor = albumPalette?.secondary ?: ZephyrViolet
    val tertiaryColor = albumPalette?.tertiary ?: ZephyrCoral

    return if (!useDark) {
        val bg = if (albumPalette != null) lerp(LightBackground, albumPalette.lightMuted, 0.28f) else LightBackground
        val surf = if (albumPalette != null) lerp(LightSurface, albumPalette.lightMuted, 0.18f) else LightSurface
        val surfVar = if (albumPalette != null) lerp(LightSurfaceVariant, albumPalette.lightMuted, 0.35f) else LightSurfaceVariant
        lightColorScheme(
            primary = accentColor,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondaryColor,
            onSecondary = if (secondaryColor.luminance() > 0.45f) Color(0xFF061018) else Color.White,
            tertiary = tertiaryColor,
            background = bg,
            onBackground = Color(0xFF101422),
            surface = surf,
            onSurface = Color(0xFF101422),
            surfaceVariant = surfVar,
            onSurfaceVariant = Color(0xFF4C5670),
            surfaceContainerLowest = surf,
            surfaceContainerLow = bg,
            surfaceContainer = surfVar,
            surfaceContainerHigh = lerp(surfVar, accentColor, 0.08f),
            outline = LightOutline
        )
    } else if (isAmoled) {
        val containerTint = if (albumPalette != null) lerp(AmoledSurfaceContainer, albumPalette.darkMuted, 0.26f) else AmoledSurfaceContainer
        val variantTint = if (albumPalette != null) lerp(AmoledSurfaceVariant, albumPalette.darkMuted, 0.34f) else AmoledSurfaceVariant
        darkColorScheme(
            primary = accentColor,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = accentColor,
            secondary = secondaryColor,
            onSecondary = if (secondaryColor.luminance() > 0.45f) Color(0xFF061018) else Color.White,
            tertiary = tertiaryColor,
            background = AmoledBackground,
            onBackground = Color(0xFFF3F6FC),
            surface = AmoledSurface,
            onSurface = Color(0xFFF3F6FC),
            surfaceVariant = variantTint,
            onSurfaceVariant = Color(0xFF9BA4BD),
            surfaceContainerLowest = AmoledBackground,
            surfaceContainerLow = containerTint,
            surfaceContainer = containerTint,
            surfaceContainerHigh = variantTint,
            surfaceContainerHighest = lerp(Color(0xFF181C28), accentColor, 0.08f),
            outline = AmoledOutline
        )
    } else {
        val bg = if (albumPalette != null) lerp(DarkBackground, albumPalette.darkMuted, 0.46f) else DarkBackground
        val surf = if (albumPalette != null) lerp(DarkSurface, albumPalette.darkMuted, 0.40f) else DarkSurface
        val surfVar = if (albumPalette != null) lerp(DarkSurfaceVariant, albumPalette.darkMuted, 0.45f) else DarkSurfaceVariant
        darkColorScheme(
            primary = accentColor,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = accentColor,
            secondary = secondaryColor,
            onSecondary = if (secondaryColor.luminance() > 0.45f) Color(0xFF061018) else Color.White,
            tertiary = tertiaryColor,
            background = bg,
            onBackground = Color(0xFFEFF3FB),
            surface = surf,
            onSurface = Color(0xFFEFF3FB),
            surfaceVariant = surfVar,
            onSurfaceVariant = Color(0xFF9BA5C0),
            surfaceContainerLowest = bg,
            surfaceContainerLow = surf,
            surfaceContainer = surfVar,
            surfaceContainerHigh = lerp(Color(0xFF222940), albumPalette?.darkMuted ?: accentColor, 0.30f),
            outline = DarkOutline
        )
    }
}
