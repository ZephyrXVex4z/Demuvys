package com.example.ui.theme

import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BuiltInFontCatalog
import com.example.model.FontFamilyRecord
import com.example.model.FontIds
import com.example.model.FontOrigin
import com.example.model.FontStyle
import com.example.model.FontVariantInfo
import com.example.model.FontZone
import com.example.model.LyricsFontOption
import com.example.model.TypographySystemSettings
import com.example.model.ZoneColorMode
import com.example.model.ZoneTextTransform
import com.example.model.ZoneTypographyStyle
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Resolutor y caché global en memoria de familias tipográficas para Jetpack Compose.
 * Soporta fuentes del sistema, empaquetadas (res/font), importadas y descargadas,
 * incluyendo ejes variables OpenType (wght / slnt) con fallback seguro a FontFamily.Default.
 */
object ZephyrFontResolver {
    private val familyCache = ConcurrentHashMap<String, FontFamily>()
    private val previewFileCache = ConcurrentHashMap<String, FontFamily>()
    private val verifiedFilePaths = ConcurrentHashMap<String, Boolean>()

    @Volatile
    private var recordsById: Map<String, FontFamilyRecord> =
        BuiltInFontCatalog.entries.associateBy { it.id }

    fun updateCatalog(records: List<FontFamilyRecord>) {
        if (records.isEmpty()) return
        val merged = BuiltInFontCatalog.entries.associateBy { it.id }.toMutableMap()
        records.forEach { rec -> merged[rec.id] = rec }
        recordsById = merged
    }

    fun getRecord(fontId: String): FontFamilyRecord? = recordsById[fontId]

    fun invalidateFont(fontId: String) {
        val prefix = "$fontId|"
        familyCache.keys.filter { it.startsWith(prefix) || it == fontId }.forEach {
            familyCache.remove(it)
        }
    }

    fun clearAllCaches() {
        familyCache.clear()
        previewFileCache.clear()
        verifiedFilePaths.clear()
    }

    @OptIn(ExperimentalTextApi::class)
    fun resolveFontFamily(
        fontId: String,
        targetWeight: Int = 400,
        italic: Boolean = false,
        variableWght: Float? = null,
        variableSlant: Float? = null
    ): FontFamily {
        if (fontId.isBlank() || fontId == FontIds.SYSTEM_DEFAULT) {
            return FontFamily.Default
        }
        val cleanWeight = targetWeight.coerceIn(100, 900)
        val wghtKey = variableWght?.let { ((it / 10f).toInt() * 10) } ?: -1
        val slntKey = variableSlant?.let { (it * 10f).toInt() } ?: 0
        val cacheKey = "$fontId|$cleanWeight|$italic|$wghtKey|$slntKey"

        familyCache[cacheKey]?.let { return it }

        val resolved = runCatching {
            val record = recordsById[fontId]
            if (record == null) {
                resolveBuiltInFallbackById(fontId, cleanWeight, italic, variableWght, variableSlant)
            } else {
                when (record.origin) {
                    FontOrigin.SYSTEM -> FontFamily.Default
                    FontOrigin.BUILT_IN -> {
                        val resName = record.variants.firstOrNull()?.assetResName
                        val resId = resolveBuiltInResId(fontId, resName)
                        if (resId == null) {
                            FontFamily.Default
                        } else {
                            buildResourceFontFamily(
                                resId = resId,
                                isVariable = record.isVariable,
                                targetWeight = cleanWeight,
                                italic = italic,
                                variableWght = variableWght,
                                variableSlant = variableSlant
                            )
                        }
                    }
                    FontOrigin.IMPORTED, FontOrigin.DOWNLOADED -> {
                        buildFileBackedFontFamily(
                            variants = record.variants,
                            isVariable = record.isVariable,
                            targetWeight = cleanWeight,
                            italic = italic,
                            variableWght = variableWght,
                            variableSlant = variableSlant
                        )
                    }
                }
            }
        }.getOrElse { FontFamily.Default }

        familyCache[cacheKey] = resolved
        return resolved
    }

    fun resolvePreviewFile(file: File): FontFamily {
        val path = file.absolutePath
        previewFileCache[path]?.let { return it }
        if (!isValidReadableFontFile(file)) return FontFamily.Default
        val ff = runCatching {
            FontFamily(Font(file, FontWeight.Normal, ComposeFontStyle.Normal))
        }.getOrElse { FontFamily.Default }
        previewFileCache[path] = ff
        return ff
    }

    @OptIn(ExperimentalTextApi::class)
    private fun resolveBuiltInFallbackById(
        fontId: String,
        targetWeight: Int,
        italic: Boolean,
        variableWght: Float?,
        variableSlant: Float?
    ): FontFamily {
        val resId = resolveBuiltInResId(fontId, null) ?: return FontFamily.Default
        val isVar = BuiltInFontCatalog.entries.find { it.id == fontId }?.isVariable ?: false
        return buildResourceFontFamily(resId, isVar, targetWeight, italic, variableWght, variableSlant)
    }

    @OptIn(ExperimentalTextApi::class)
    private fun buildResourceFontFamily(
        @FontRes resId: Int,
        isVariable: Boolean,
        targetWeight: Int,
        italic: Boolean,
        variableWght: Float?,
        variableSlant: Float?
    ): FontFamily {
        val style = if (italic) ComposeFontStyle.Italic else ComposeFontStyle.Normal
        if (isVariable) {
            val effWeight = (variableWght ?: targetWeight.toFloat()).coerceIn(100f, 900f)
            val settings = buildList {
                add(FontVariation.weight(effWeight.toInt()))
                if (variableSlant != null) {
                    add(FontVariation.slant(variableSlant.coerceIn(-24f, 24f)))
                } else if (italic) {
                    add(FontVariation.slant(-10f))
                }
            }
            return runCatching {
                FontFamily(
                    Font(
                        resId = resId,
                        weight = FontWeight(effWeight.toInt().coerceIn(1, 1000)),
                        style = style,
                        variationSettings = FontVariation.Settings(*settings.toTypedArray())
                    )
                )
            }.getOrElse {
                FontFamily(Font(resId, FontWeight.Normal, ComposeFontStyle.Normal))
            }
        }
        return FontFamily(Font(resId, FontWeight(targetWeight.coerceIn(1, 1000)), style))
    }

    @OptIn(ExperimentalTextApi::class)
    private fun buildFileBackedFontFamily(
        variants: List<FontVariantInfo>,
        isVariable: Boolean,
        targetWeight: Int,
        italic: Boolean,
        variableWght: Float?,
        variableSlant: Float?
    ): FontFamily {
        val validVariants = variants.filter { info ->
            val path = info.filePath
            !path.isNullOrBlank() && isValidReadableFontFile(File(path))
        }
        if (validVariants.isEmpty()) return FontFamily.Default

        if (isVariable) {
            val chosen = validVariants.minByOrNull { abs(it.weight - targetWeight) + if (it.isItalic == italic) 0 else 500 }
                ?: validVariants.first()
            val file = File(chosen.filePath!!)
            val effW = (variableWght ?: targetWeight.toFloat()).coerceIn(100f, 900f).toInt()
            val settings = buildList {
                add(FontVariation.weight(effW))
                if (variableSlant != null) {
                    add(FontVariation.slant(variableSlant.coerceIn(-24f, 24f)))
                } else if (italic) {
                    add(FontVariation.slant(-10f))
                }
            }
            val varFont = runCatching {
                Font(
                    file = file,
                    weight = FontWeight(effW),
                    style = if (italic) ComposeFontStyle.Italic else ComposeFontStyle.Normal,
                    variationSettings = FontVariation.Settings(*settings.toTypedArray())
                )
            }.getOrNull()
            if (varFont != null) {
                return FontFamily(varFont)
            }
        }

        val fonts = validVariants.mapNotNull { variant ->
            runCatching {
                Font(
                    file = File(variant.filePath!!),
                    weight = FontWeight(variant.weight.coerceIn(1, 1000)),
                    style = if (variant.isItalic) ComposeFontStyle.Italic else ComposeFontStyle.Normal
                )
            }.getOrNull()
        }.distinctBy { it.weight.weight to it.style }

        if (fonts.isNotEmpty()) {
            return FontFamily(fonts)
        }
        return FontFamily.Default
    }

    private fun isValidReadableFontFile(file: File): Boolean {
        val path = file.absolutePath
        if (!file.exists() || !file.isFile || !file.canRead() || file.length() < 64L) {
            verifiedFilePaths.remove(path)
            return false
        }
        verifiedFilePaths[path]?.let { return it }
        val ok = runCatching {
            Typeface.createFromFile(file) != null
        }.getOrDefault(false)
        verifiedFilePaths[path] = ok
        return ok
    }

    @FontRes
    private fun resolveBuiltInResId(fontId: String, resName: String?): Int? {
        return when (resName ?: fontId) {
            "roboto_flex", FontIds.ROBOTO_FLEX -> R.font.roboto_flex
            "plus_jakarta_sans", FontIds.PLUS_JAKARTA_SANS -> R.font.plus_jakarta_sans
            "space_grotesk", FontIds.SPACE_GROTESK -> R.font.space_grotesk
            "playfair_display", FontIds.PLAYFAIR_DISPLAY -> R.font.playfair_display
            "jetbrains_mono", FontIds.JETBRAINS_MONO -> R.font.jetbrains_mono
            "inter", FontIds.INTER -> R.font.inter
            "poppins", FontIds.POPPINS -> R.font.poppins
            "nunito", FontIds.NUNITO -> R.font.nunito
            "lora", FontIds.LORA -> R.font.lora
            "fira_code", FontIds.FIRA_CODE -> R.font.fira_code
            else -> null
        }
    }

    fun applyTransform(text: String, transform: ZoneTextTransform): String = when (transform) {
        ZoneTextTransform.NONE -> text
        ZoneTextTransform.UPPERCASE -> text.uppercase(Locale.getDefault())
        ZoneTextTransform.LOWERCASE -> text.lowercase(Locale.getDefault())
    }

    fun resolveZoneColor(
        style: ZoneTypographyStyle,
        accentColor: Color,
        fallbackColor: Color
    ): Color = when (style.colorMode) {
        ZoneColorMode.AUTO -> fallbackColor
        ZoneColorMode.ACCENT -> accentColor
        ZoneColorMode.CUSTOM -> parseHexColorOrDefault(style.customColorHex, accentColor)
    }

    fun resolveZoneTextStyle(
        baseStyle: TextStyle,
        zone: FontZone,
        settings: TypographySystemSettings,
        advancedZonesEnabled: Boolean = true,
        accentColor: Color? = null,
        fallbackColor: Color = Color.Unspecified
    ): TextStyle {
        val style = if (advancedZonesEnabled) {
            settings.styleForZone(zone)
        } else {
            settings.allStyle.sanitized()
        }
        val scale = if (advancedZonesEnabled) (style.sizeScalePercent / 100f).coerceIn(0.8f, 1.5f) else 1f
        val fontFamily = resolveFontFamily(
            fontId = style.fontId,
            targetWeight = style.weight,
            italic = style.italic,
            variableWght = style.variableWght,
            variableSlant = style.variableSlant
        )
        val nextFontSize = if (baseStyle.fontSize.isSp) {
            (baseStyle.fontSize.value * scale).sp
        } else {
            baseStyle.fontSize
        }
        val nextLineHeight = when {
            baseStyle.lineHeight.isSp -> (baseStyle.lineHeight.value * scale * style.lineHeightMultiplier).sp
            nextFontSize.isSp -> (nextFontSize.value * 1.32f * style.lineHeightMultiplier).sp
            else -> baseStyle.lineHeight
        }
        val resolvedColor = if (advancedZonesEnabled && accentColor != null) {
            resolveZoneColor(style, accentColor, fallbackColor)
        } else {
            fallbackColor
        }
        val featureSettings = if (zone == FontZone.NUMBERS) "tnum" else baseStyle.fontFeatureSettings

        return baseStyle.copy(
            fontFamily = fontFamily,
            fontWeight = FontWeight(style.weight.coerceIn(1, 1000)),
            fontStyle = if (style.italic) ComposeFontStyle.Italic else ComposeFontStyle.Normal,
            fontSize = nextFontSize,
            lineHeight = nextLineHeight,
            letterSpacing = if (style.letterSpacingEm != 0f) style.letterSpacingEm.em else baseStyle.letterSpacing,
            color = if (resolvedColor != Color.Unspecified) resolvedColor else baseStyle.color,
            fontFeatureSettings = featureSettings
        )
    }

    fun resolveLyricsFontFamily(
        lyricsFontOption: LyricsFontOption,
        legacyAppFontStyle: FontStyle,
        typography: TypographySystemSettings,
        advancedZonesEnabled: Boolean = true
    ): FontFamily {
        val lyricsZoneStyle = typography.styleForZone(FontZone.LYRICS)
        if (lyricsFontOption != LyricsFontOption.APP) {
            val legacyFontId = BuiltInFontCatalog.resolveLyricsFontId(
                lyricsFontOption,
                BuiltInFontCatalog.resolveLegacyFontId(legacyAppFontStyle)
            )
            return resolveFontFamily(
                fontId = legacyFontId,
                targetWeight = lyricsZoneStyle.weight,
                italic = lyricsZoneStyle.italic,
                variableWght = lyricsZoneStyle.variableWght,
                variableSlant = lyricsZoneStyle.variableSlant
            )
        }
        val targetStyle = if (advancedZonesEnabled) lyricsZoneStyle else typography.allStyle
        return resolveFontFamily(
            fontId = targetStyle.fontId,
            targetWeight = targetStyle.weight,
            italic = targetStyle.italic,
            variableWght = targetStyle.variableWght,
            variableSlant = targetStyle.variableSlant
        )
    }

    fun buildZephyrTypography(
        typography: TypographySystemSettings,
        legacyFontStyle: FontStyle,
        advancedZonesEnabled: Boolean = true
    ): Typography {
        val effectiveSettings = if (
            typography.allStyle.fontId == FontIds.SYSTEM_DEFAULT &&
            legacyFontStyle != FontStyle.DEFAULT &&
            typography.activePresetName == "Sistema"
        ) {
            TypographySystemSettings.fromLegacyFontStyle(legacyFontStyle)
        } else {
            typography
        }

        val titlesStyle = effectiveSettings.styleForZone(if (advancedZonesEnabled) FontZone.TITLES else FontZone.ALL)
        val bodyStyle = effectiveSettings.styleForZone(if (advancedZonesEnabled) FontZone.BODY else FontZone.ALL)
        val numbersStyle = effectiveSettings.styleForZone(if (advancedZonesEnabled) FontZone.NUMBERS else FontZone.ALL)

        val displayScale = if (advancedZonesEnabled) (titlesStyle.sizeScalePercent / 100f).coerceIn(0.8f, 1.5f) else 1f
        val bodyScale = if (advancedZonesEnabled) (bodyStyle.sizeScalePercent / 100f).coerceIn(0.8f, 1.5f) else 1f
        val numbersScale = if (advancedZonesEnabled) (numbersStyle.sizeScalePercent / 100f).coerceIn(0.8f, 1.5f) else 1f

        val displayFamily = resolveFontFamily(
            fontId = titlesStyle.fontId,
            targetWeight = titlesStyle.weight,
            italic = titlesStyle.italic,
            variableWght = titlesStyle.variableWght,
            variableSlant = titlesStyle.variableSlant
        )
        val bodyFamily = resolveFontFamily(
            fontId = bodyStyle.fontId,
            targetWeight = bodyStyle.weight,
            italic = bodyStyle.italic,
            variableWght = bodyStyle.variableWght,
            variableSlant = bodyStyle.variableSlant
        )
        val numbersFamily = resolveFontFamily(
            fontId = numbersStyle.fontId,
            targetWeight = numbersStyle.weight,
            italic = numbersStyle.italic,
            variableWght = numbersStyle.variableWght,
            variableSlant = numbersStyle.variableSlant
        )

        val titleSpacing = if (titlesStyle.letterSpacingEm != 0f) titlesStyle.letterSpacingEm.em else 0.sp
        val bodySpacing = if (bodyStyle.letterSpacingEm != 0f) bodyStyle.letterSpacingEm.em else 0.sp
        val titleItalic = if (titlesStyle.italic) ComposeFontStyle.Italic else ComposeFontStyle.Normal
        val bodyItalic = if (bodyStyle.italic) ComposeFontStyle.Italic else ComposeFontStyle.Normal

        fun titleWeight(base: Int) = FontWeight(((base + (titlesStyle.weight - 400) / 2)).coerceIn(100, 900))
        fun bodyWeight(base: Int) = FontWeight(((base + (bodyStyle.weight - 400) / 2)).coerceIn(100, 900))

        return Typography(
            displaySmall = TextStyle(
                fontFamily = displayFamily,
                fontWeight = titleWeight(700),
                fontStyle = titleItalic,
                fontSize = (32f * displayScale).sp,
                lineHeight = (38f * displayScale * titlesStyle.lineHeightMultiplier).sp,
                letterSpacing = titleSpacing
            ),
            headlineMedium = TextStyle(
                fontFamily = displayFamily,
                fontWeight = titleWeight(600),
                fontStyle = titleItalic,
                fontSize = (24f * displayScale).sp,
                lineHeight = (30f * displayScale * titlesStyle.lineHeightMultiplier).sp,
                letterSpacing = titleSpacing
            ),
            headlineSmall = TextStyle(
                fontFamily = displayFamily,
                fontWeight = titleWeight(600),
                fontStyle = titleItalic,
                fontSize = (20f * displayScale).sp,
                lineHeight = (26f * displayScale * titlesStyle.lineHeightMultiplier).sp,
                letterSpacing = titleSpacing
            ),
            titleLarge = TextStyle(
                fontFamily = displayFamily,
                fontWeight = titleWeight(600),
                fontStyle = titleItalic,
                fontSize = (19f * displayScale).sp,
                lineHeight = (25f * displayScale * titlesStyle.lineHeightMultiplier).sp,
                letterSpacing = titleSpacing
            ),
            titleMedium = TextStyle(
                fontFamily = displayFamily,
                fontWeight = titleWeight(500),
                fontStyle = titleItalic,
                fontSize = (16f * displayScale).sp,
                lineHeight = (22f * displayScale * titlesStyle.lineHeightMultiplier).sp,
                letterSpacing = titleSpacing
            ),
            titleSmall = TextStyle(
                fontFamily = bodyFamily,
                fontWeight = bodyWeight(500),
                fontStyle = bodyItalic,
                fontSize = (14f * bodyScale).sp,
                lineHeight = (20f * bodyScale * bodyStyle.lineHeightMultiplier).sp,
                letterSpacing = bodySpacing
            ),
            bodyLarge = TextStyle(
                fontFamily = bodyFamily,
                fontWeight = bodyWeight(400),
                fontStyle = bodyItalic,
                fontSize = (15f * bodyScale).sp,
                lineHeight = (22f * bodyScale * bodyStyle.lineHeightMultiplier).sp,
                letterSpacing = bodySpacing
            ),
            bodyMedium = TextStyle(
                fontFamily = bodyFamily,
                fontWeight = bodyWeight(400),
                fontStyle = bodyItalic,
                fontSize = (13f * bodyScale).sp,
                lineHeight = (19f * bodyScale * bodyStyle.lineHeightMultiplier).sp,
                letterSpacing = bodySpacing
            ),
            bodySmall = TextStyle(
                fontFamily = bodyFamily,
                fontWeight = bodyWeight(400),
                fontStyle = bodyItalic,
                fontSize = (12f * bodyScale).sp,
                lineHeight = (16f * bodyScale * bodyStyle.lineHeightMultiplier).sp,
                letterSpacing = bodySpacing
            ),
            labelLarge = TextStyle(
                fontFamily = bodyFamily,
                fontWeight = bodyWeight(600),
                fontStyle = bodyItalic,
                fontSize = (13f * bodyScale).sp,
                lineHeight = (18f * bodyScale * bodyStyle.lineHeightMultiplier).sp,
                letterSpacing = bodySpacing
            ),
            labelMedium = TextStyle(
                fontFamily = numbersFamily,
                fontWeight = FontWeight(numbersStyle.weight.coerceIn(100, 900)),
                fontSize = (11f * numbersScale).sp,
                lineHeight = (15f * numbersScale).sp,
                fontFeatureSettings = "tnum"
            ),
            labelSmall = TextStyle(
                fontFamily = numbersFamily,
                fontWeight = FontWeight(numbersStyle.weight.coerceIn(100, 900)),
                fontSize = (10f * numbersScale).sp,
                lineHeight = (14f * numbersScale).sp,
                fontFeatureSettings = "tnum"
            )
        )
    }
}

val LocalTypographyConfig = staticCompositionLocalOf { TypographySystemSettings() }
val LocalFontResolver = staticCompositionLocalOf { ZephyrFontResolver }
