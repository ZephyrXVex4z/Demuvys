package com.example.ui.components

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.BulkLyricsProgress
import com.example.experience.CapabilityIds
import com.example.model.AppIcon
import com.example.model.AudioOutputDeviceType
import com.example.model.DefaultLyricsPresets
import com.example.model.EffectsLevel
import com.example.model.FontZone
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsLineTransition
import com.example.model.LyricsOutputLatencyCodec
import com.example.model.LyricsPanelSize
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsSettings
import com.example.model.LyricsWordEffect
import com.example.model.OnlineLyricsMode
import com.example.model.Song
import com.example.model.UserSettings
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.AmoledBackground
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalTypographyConfig
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.ui.theme.parseHexColorOrDefault
import com.example.ui.theme.resolveLyricsFontFamily
import com.example.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class LyricsCustomizeTab(val label: String) {
    PRESETS("Presets"),
    TEXT("Texto"),
    COLORS("Colores"),
    EFFECTS("Efectos"),
    BACKGROUND("Fondo"),
    BEHAVIOR("Comport.")
}

@Immutable
data class ResolvedLyricsColors(
    val active: Color,
    val activeWord: Color,
    val sungWord: Color,
    val inactive: Color,
    val past: Color,
    val secondaryGradient: Color
)

@Composable
fun resolveLyricsColors(
    lyricsSettings: LyricsSettings,
    primaryAccent: Color,
    albumAccentColor: Color?
): ResolvedLyricsColors {
    val isLightSolidBg = lyricsSettings.backgroundMode == LyricsBackgroundMode.SOLID_COLOR &&
        parseHexColorOrDefault(lyricsSettings.solidBackgroundHex, Color(0xFF111622)).luminance() > 0.5f

    val active = when (lyricsSettings.colorSource) {
        LyricsColorSource.ACCENT -> primaryAccent
        LyricsColorSource.ALBUM -> albumAccentColor ?: primaryAccent
        LyricsColorSource.CUSTOM -> parseHexColorOrDefault(lyricsSettings.activeColorHex, primaryAccent)
    }

    val activeWord = if (lyricsSettings.activeWordColorHex.isNotBlank()) {
        parseHexColorOrDefault(lyricsSettings.activeWordColorHex, active)
    } else {
        active
    }

    val sungWord = if (lyricsSettings.sungWordColorHex.isNotBlank()) {
        parseHexColorOrDefault(lyricsSettings.sungWordColorHex, active)
    } else {
        active.copy(alpha = 0.86f)
    }

    val defaultInactive = if (isLightSolidBg) Color(0xFF1E293B) else Color(0xFFF1F5F9)
    val defaultPast = if (isLightSolidBg) Color(0xFF475569) else Color(0xFF94A3B8)

    val inactive = if (lyricsSettings.inactiveColorHex.isNotBlank()) {
        parseHexColorOrDefault(lyricsSettings.inactiveColorHex, defaultInactive)
    } else {
        defaultInactive
    }
    val past = if (lyricsSettings.pastColorHex.isNotBlank()) {
        parseHexColorOrDefault(lyricsSettings.pastColorHex, defaultPast)
    } else {
        defaultPast
    }
    val secondaryGradient = parseHexColorOrDefault(
        lyricsSettings.secondaryGradientHex,
        albumAccentColor ?: primaryAccent
    )
    return ResolvedLyricsColors(
        active = active,
        activeWord = activeWord,
        sungWord = sungWord,
        inactive = inactive,
        past = past,
        secondaryGradient = secondaryGradient
    )
}

@Composable
fun LyricsBackgroundBackdrop(
    songUri: String?,
    albumAccentColor: Color?,
    lyricsSettings: LyricsSettings,
    modifier: Modifier = Modifier
) {
    val fxLevel = LocalEffectsLevel.current
    val allowBlur = fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED
    val accent = albumAccentColor ?: MaterialTheme.colorScheme.primary
    val secondaryGrad = if (lyricsSettings.gradientEnabled) {
        parseHexColorOrDefault(lyricsSettings.secondaryGradientHex, accent)
    } else {
        accent
    }

    when (lyricsSettings.backgroundMode) {
        LyricsBackgroundMode.BLURRED_COVER -> {
            Box(modifier = modifier.fillMaxSize()) {
                SongArtwork(
                    audioUri = songUri,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (allowBlur) Modifier.blur(26.dp) else Modifier)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = if (allowBlur) 0.56f else 0.70f),
                                    Color.Black.copy(alpha = 0.68f)
                                )
                            )
                        )
                )
            }
        }
        LyricsBackgroundMode.COVER_GRADIENT -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.56f),
                                secondaryGrad.copy(alpha = 0.28f),
                                Color(0xFF0A0D16)
                            )
                        )
                    )
            )
        }
        LyricsBackgroundMode.SOLID_COLOR -> {
            val solidColor = parseHexColorOrDefault(lyricsSettings.solidBackgroundHex, Color(0xFF111622))
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(
                        if (lyricsSettings.gradientEnabled) {
                            Brush.verticalGradient(
                                listOf(
                                    solidColor,
                                    secondaryGrad.copy(alpha = 0.24f),
                                    solidColor
                                )
                            )
                        } else {
                            Brush.verticalGradient(listOf(solidColor, solidColor))
                        }
                    )
            )
        }
        LyricsBackgroundMode.AMOLED_BLACK -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(AmoledBackground)
            )
        }
    }
}

@Composable
fun LyricsLivePreviewCard(
    settings: UserSettings,
    currentSong: Song?,
    albumAccentColor: Color?,
    modifier: Modifier = Modifier
) {
    val lyrics = settings.lyrics
    val fxLevel = LocalEffectsLevel.current
    val allowBlur = (fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED) && lyrics.inactiveBlurDp > 0.1f
    val canAdvancedFonts = LocalCapabilities.current.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED)
    val colors = resolveLyricsColors(lyrics, MaterialTheme.colorScheme.primary, albumAccentColor)
    val fontFamily = resolveLyricsFontFamily(
        option = lyrics.fontOption,
        appFontStyle = settings.fontStyle,
        typography = settings.typography,
        advancedZonesEnabled = canAdvancedFonts
    )
    val weight = if (lyrics.fontWeight == LyricsFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val textAlign = when (lyrics.alignment) {
        LyricsAlignment.LEFT -> TextAlign.Start
        LyricsAlignment.CENTER -> TextAlign.Center
        LyricsAlignment.RIGHT -> TextAlign.End
    }
    val origin = when (lyrics.alignment) {
        LyricsAlignment.LEFT -> TransformOrigin(0f, 0.5f)
        LyricsAlignment.CENTER -> TransformOrigin(0.5f, 0.5f)
        LyricsAlignment.RIGHT -> TransformOrigin(1f, 0.5f)
    }

    val pulseProvider: () -> Float = if (fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED) {
        val inf = rememberInfiniteTransition(label = "lyrics_preview_pulse")
        val animState = inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = lyrics.wordEffectDurationMs.coerceIn(180, 900) * 3, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "lyrics_preview_v"
        )
        remember(animState) { { animState.value } }
    } else {
        remember { { 0.75f } }
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LyricsBackgroundBackdrop(
                songUri = currentSong?.uri,
                albumAccentColor = albumAccentColor,
                lyricsSettings = lyrics
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(lyrics.lineSpacingDp.coerceAtMost(12).dp, Alignment.CenterVertically),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val inactiveBlur = if (allowBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.blur(lyrics.inactiveBlurDp.coerceAtMost(6f).dp)
                } else Modifier
                Text(
                    text = "Cuando cae la tarde en silencio",
                    fontFamily = fontFamily,
                    fontWeight = weight,
                    fontSize = (lyrics.fontSizeSp * 0.78f).sp,
                    color = colors.past,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(lyrics.inactiveOpacity)
                        .then(inactiveBlur)
                )

                val activeBaseSp = lyrics.fontSizeSp.coerceAtMost(24f)
                LyricsLivePreviewActiveCanvas(
                    fontFamily = fontFamily,
                    fontWeight = weight,
                    fontSizeSp = activeBaseSp,
                    textAlign = textAlign,
                    alignment = lyrics.alignment,
                    wordByWord = lyrics.wordByWordHighlight,
                    wordEffect = lyrics.wordEffect,
                    intensity = lyrics.wordEffectIntensity.coerceIn(0f, 1f),
                    colors = colors,
                    pulseProvider = pulseProvider,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = lyrics.activeScale
                            scaleY = lyrics.activeScale
                            transformOrigin = origin
                        }
                )

                if (lyrics.showTranslatedLyrics) {
                    Text(
                        text = "Feeling every note come alive",
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = (activeBaseSp * 0.68f).sp,
                        color = colors.active.copy(alpha = 0.80f),
                        textAlign = textAlign,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "Y la música envuelve el lugar",
                    fontFamily = fontFamily,
                    fontWeight = weight,
                    fontSize = (lyrics.fontSizeSp * 0.78f).sp,
                    color = colors.inactive,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(lyrics.inactiveOpacity)
                        .then(inactiveBlur)
                )
            }
        }
    }
}

@Composable
private fun LyricsLivePreviewActiveCanvas(
    fontFamily: FontFamily,
    fontWeight: FontWeight,
    fontSizeSp: Float,
    textAlign: TextAlign,
    alignment: LyricsAlignment,
    wordByWord: Boolean,
    wordEffect: LyricsWordEffect,
    intensity: Float,
    colors: ResolvedLyricsColors,
    pulseProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseStyle = remember(fontFamily, fontWeight, fontSizeSp, textAlign) {
        TextStyle(
            fontFamily = fontFamily,
            fontWeight = fontWeight,
            fontSize = fontSizeSp.sp,
            textAlign = textAlign
        )
    }
    val measured = remember(baseStyle) {
        val sung = textMeasurer.measure("Siento ", baseStyle)
        val active = textMeasurer.measure("cada", baseStyle)
        val rest = textMeasurer.measure(" nota vibrar", baseStyle)
        val full = textMeasurer.measure("Siento cada nota vibrar", baseStyle)
        listOf(sung, active, rest, full)
    }
    val sungLayout = measured[0]
    val activeLayout = measured[1]
    val restLayout = measured[2]
    val fullLayout = measured[3]
    val totalW = (sungLayout.size.width + activeLayout.size.width + restLayout.size.width).toFloat()
    val heightDp = with(density) { fullLayout.size.height.coerceAtLeast(24).toDp() }
    val fontSizePx = with(density) { fontSizeSp.sp.toPx() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp)
    ) {
        if (!wordByWord) {
            drawText(
                textLayoutResult = fullLayout,
                color = colors.active,
                topLeft = Offset(
                    x = when (alignment) {
                        LyricsAlignment.LEFT -> 0f
                        LyricsAlignment.CENTER -> ((size.width - fullLayout.size.width) * 0.5f).coerceAtLeast(0f)
                        LyricsAlignment.RIGHT -> (size.width - fullLayout.size.width).coerceAtLeast(0f)
                    },
                    y = 0f
                )
            )
            return@Canvas
        }

        val startX = when (alignment) {
            LyricsAlignment.LEFT -> 0f
            LyricsAlignment.CENTER -> ((size.width - totalW) * 0.5f).coerceAtLeast(0f)
            LyricsAlignment.RIGHT -> (size.width - totalW).coerceAtLeast(0f)
        }
        val activeX = startX + sungLayout.size.width
        val restX = activeX + activeLayout.size.width
        val p = pulseProvider().coerceIn(0f, 1f)

        drawText(textLayoutResult = sungLayout, color = colors.sungWord, topLeft = Offset(startX, 0f))
        drawText(textLayoutResult = restLayout, color = colors.active.copy(alpha = 0.42f), topLeft = Offset(restX, 0f))

        val activeTopLeft = Offset(activeX, 0f)
        val pivot = Offset(activeX + activeLayout.size.width * 0.5f, activeLayout.size.height * 0.5f)
        when (wordEffect) {
            LyricsWordEffect.PROGRESSIVE_FILL -> {
                val revealW = activeLayout.size.width * (0.25f + 0.75f * p)
                drawText(textLayoutResult = activeLayout, color = colors.active.copy(alpha = 0.42f), topLeft = activeTopLeft)
                clipRect(left = activeX, top = 0f, right = activeX + revealW, bottom = size.height) {
                    drawText(textLayoutResult = activeLayout, color = colors.activeWord, topLeft = activeTopLeft)
                }
            }
            LyricsWordEffect.GLOW, LyricsWordEffect.SOFT_AURA -> {
                drawRoundRect(
                    color = colors.activeWord.copy(alpha = (0.18f + 0.16f * p) * intensity),
                    topLeft = Offset(activeX - 4f, 1f),
                    size = Size(activeLayout.size.width + 8f, (size.height - 2f).coerceAtLeast(4f)),
                    cornerRadius = CornerRadius(10f, 10f)
                )
                drawText(textLayoutResult = activeLayout, color = colors.activeWord, topLeft = activeTopLeft)
            }
            LyricsWordEffect.LIFT -> {
                val dy = -fontSizePx * 0.16f * intensity * p
                withTransform({ translate(top = dy) }) {
                    drawText(textLayoutResult = activeLayout, color = colors.activeWord, topLeft = activeTopLeft)
                }
            }
            LyricsWordEffect.SCALE -> {
                val s = 1f + 0.14f * intensity * p
                withTransform({ scale(scaleX = s, scaleY = s, pivot = pivot) }) {
                    drawText(textLayoutResult = activeLayout, color = colors.activeWord, topLeft = activeTopLeft)
                }
            }
            LyricsWordEffect.SUBTLE_VIBRATION -> {
                val dy = fontSizePx * 0.05f * intensity * sin(p * 18f)
                withTransform({ translate(top = dy) }) {
                    drawText(textLayoutResult = activeLayout, color = colors.activeWord, topLeft = activeTopLeft)
                }
            }
            LyricsWordEffect.WAVE -> {
                val dy = -fontSizePx * 0.14f * intensity * sin(p * 6.28f)
                withTransform({ translate(top = dy) }) {
                    drawText(textLayoutResult = activeLayout, color = colors.activeWord, topLeft = activeTopLeft)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsCustomizationSheet(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    currentSong: Song?,
    albumAccentColor: Color?,
    onDismiss: () -> Unit,
    savedLyricsCount: Int = 0,
    bulkProgress: BulkLyricsProgress = BulkLyricsProgress(),
    pendingJobsCount: Int = 0,
    activeOutputDeviceType: AudioOutputDeviceType = AudioOutputDeviceType.SPEAKER,
    onOpenSavedLyricsManager: (() -> Unit)? = null,
    onOpenOnlineSearch: (() -> Unit)? = null,
    onOpenLyricsProviders: (() -> Unit)? = null,
    onImportBatchLyrics: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ZephyrModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        scrimColor = Color.Black.copy(alpha = 0.24f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Personalizar letras (.lrc)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Preset: ${settings.lyrics.presetName} • ${settings.lyrics.wordEffect.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (onOpenOnlineSearch != null) {
                    IconButton(onClick = {
                        onDismiss()
                        onOpenOnlineSearch()
                    }) {
                        AppVectorIcon(AppIcon.SEARCH, contentDescription = "Buscar letra en LRCLIB")
                    }
                }
                IconButton(onClick = onDismiss) {
                    AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cerrar opciones de letras")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(430.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                LyricsCustomizationContent(
                    settings = settings,
                    settingsViewModel = settingsViewModel,
                    currentSong = currentSong,
                    albumAccentColor = albumAccentColor,
                    showPreview = false,
                    savedLyricsCount = savedLyricsCount,
                    bulkProgress = bulkProgress,
                    pendingJobsCount = pendingJobsCount,
                    activeOutputDeviceType = activeOutputDeviceType,
                    onOpenSavedLyricsManager = onOpenSavedLyricsManager ?: {},
                    onOpenLyricsProviders = onOpenLyricsProviders,
                    onImportBatchLyrics = onImportBatchLyrics
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsCustomizationContent(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    currentSong: Song?,
    albumAccentColor: Color?,
    showPreview: Boolean,
    modifier: Modifier = Modifier,
    savedLyricsCount: Int = 0,
    bulkProgress: BulkLyricsProgress = BulkLyricsProgress(),
    pendingJobsCount: Int = 0,
    activeOutputDeviceType: AudioOutputDeviceType = AudioOutputDeviceType.SPEAKER,
    onOpenSavedLyricsManager: () -> Unit = {},
    onOpenLyricsProviders: (() -> Unit)? = null,
    onImportBatchLyrics: (() -> Unit)? = null
) {
    val lyrics = settings.lyrics
    val autoLyricsAllowed = LocalCapabilities.current.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO)
    var selectedTab by remember { mutableStateOf(LyricsCustomizeTab.PRESETS) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showLatencyCalibratorDialog by remember { mutableStateOf(false) }
    var selectedLatencyDevice by remember(activeOutputDeviceType) { mutableStateOf(activeOutputDeviceType) }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        if (showPreview) {
            LyricsLivePreviewCard(
                settings = settings,
                currentSong = currentSong,
                albumAccentColor = albumAccentColor
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LyricsCustomizeTab.entries.forEach { tab ->
                FilterChip(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    label = { Text(tab.label) },
                    modifier = Modifier.testTag("lyrics_tab_${tab.name.lowercase()}")
                )
            }
        }

        HorizontalDivider()

        when (selectedTab) {
            LyricsCustomizeTab.PRESETS -> {
                Text("Estilos integrados", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DefaultLyricsPresets.builtInPresets.forEach { preset ->
                        FilterChip(
                            selected = lyrics.presetName.equals(preset.name, ignoreCase = true),
                            onClick = { settingsViewModel.applyLyricsPreset(preset) },
                            label = { Text(preset.name) },
                            modifier = Modifier.testTag("lyrics_preset_${preset.name.lowercase()}")
                        )
                    }
                }

                if (settings.customLyricsPresets.isNotEmpty()) {
                    Text("Tus presets guardados", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        settings.customLyricsPresets.forEach { preset ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilterChip(
                                    selected = lyrics.presetName.equals(preset.name, ignoreCase = true),
                                    onClick = { settingsViewModel.applyLyricsPreset(preset) },
                                    label = { Text(preset.name) },
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { settingsViewModel.deleteCustomLyricsPreset(preset.name) }) {
                                    AppVectorIcon(AppIcon.DELETE, contentDescription = "Eliminar preset ${preset.name}")
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = { showSavePresetDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        AppVectorIcon(AppIcon.ADD, contentDescription = null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Guardar estilo")
                    }
                    OutlinedButton(
                        onClick = { settingsViewModel.resetLyricsSettings() }
                    ) {
                        AppVectorIcon(AppIcon.RESTART, contentDescription = null, size = 18.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Restablecer")
                    }
                }
            }

            LyricsCustomizeTab.TEXT -> {
                LabeledSliderRow(
                    title = "Tamaño de fuente",
                    valueLabel = "${lyrics.fontSizeSp.roundToInt()} sp",
                    value = lyrics.fontSizeSp,
                    onValueChange = { settingsViewModel.setLyricsFontSize(it) },
                    valueRange = 14f..40f
                )

                Text("Tipografía", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsFontOption.entries.forEach { option ->
                        FilterChip(
                            selected = lyrics.fontOption == option,
                            onClick = { settingsViewModel.setLyricsFontOption(option) },
                            label = { Text(option.label) }
                        )
                    }
                }
                if (lyrics.fontOption == LyricsFontOption.APP) {
                    val activeLyricsFont = LocalTypographyConfig.current.styleForZone(FontZone.LYRICS).fontName
                    Text(
                        text = "Usando fuente de la zona Letras: $activeLyricsFont (ajustable en Temas y apariencia).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text("Peso de fuente", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsFontWeight.entries.forEach { w ->
                        FilterChip(
                            selected = lyrics.fontWeight == w,
                            onClick = { settingsViewModel.setLyricsFontWeight(w) },
                            label = { Text(w.label) }
                        )
                    }
                }

                Text("Alineación", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsAlignment.entries.forEach { align ->
                        FilterChip(
                            selected = lyrics.alignment == align,
                            onClick = { settingsViewModel.setLyricsAlignment(align) },
                            label = { Text(align.label) }
                        )
                    }
                }

                LabeledSliderRow(
                    title = "Espaciado entre líneas",
                    valueLabel = "${lyrics.lineSpacingDp} dp",
                    value = lyrics.lineSpacingDp.toFloat(),
                    onValueChange = { settingsViewModel.setLyricsLineSpacing(it.roundToInt()) },
                    valueRange = 2f..28f
                )
            }

            LyricsCustomizeTab.COLORS -> {
                Text("Color de línea actual", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsColorSource.entries.forEach { src ->
                        FilterChip(
                            selected = lyrics.colorSource == src,
                            onClick = { settingsViewModel.setLyricsColorSource(src) },
                            label = { Text(src.label) }
                        )
                    }
                }
                ColorSwatchPickerRow(
                    currentHex = lyrics.activeColorHex,
                    includeAuto = false,
                    onPickHex = { settingsViewModel.setLyricsActiveColorHex(it) }
                )

                Text("Color de palabra activa", style = MaterialTheme.typography.labelLarge)
                ColorSwatchPickerRow(
                    currentHex = lyrics.activeWordColorHex,
                    includeAuto = true,
                    onPickHex = { settingsViewModel.setLyricsActiveWordColorHex(it) }
                )

                Text("Color de palabras ya cantadas", style = MaterialTheme.typography.labelLarge)
                ColorSwatchPickerRow(
                    currentHex = lyrics.sungWordColorHex,
                    includeAuto = true,
                    onPickHex = { settingsViewModel.setLyricsSungWordColorHex(it) }
                )

                Text("Color de líneas inactivas", style = MaterialTheme.typography.labelLarge)
                ColorSwatchPickerRow(
                    currentHex = lyrics.inactiveColorHex,
                    includeAuto = true,
                    onPickHex = { settingsViewModel.setLyricsInactiveColorHex(it) }
                )

                Text("Color de líneas ya pasadas", style = MaterialTheme.typography.labelLarge)
                ColorSwatchPickerRow(
                    currentHex = lyrics.pastColorHex,
                    includeAuto = true,
                    onPickHex = { settingsViewModel.setLyricsPastColorHex(it) }
                )

                LyricsSwitchRow(
                    title = "Degradado de colores y portada",
                    subtitle = "Mezcla un segundo tono en fondo y resaltado progresivo",
                    checked = lyrics.gradientEnabled,
                    onCheckedChange = { settingsViewModel.setLyricsGradientEnabled(it) }
                )
                if (lyrics.gradientEnabled) {
                    Text("Color secundario del degradado", style = MaterialTheme.typography.labelLarge)
                    ColorSwatchPickerRow(
                        currentHex = lyrics.secondaryGradientHex,
                        includeAuto = false,
                        onPickHex = { settingsViewModel.setLyricsSecondaryGradientHex(it) }
                    )
                }
            }

            LyricsCustomizeTab.EFFECTS -> {
                LabeledSliderRow(
                    title = "Opacidad de líneas no activas",
                    valueLabel = "${(lyrics.inactiveOpacity * 100).roundToInt()}%",
                    value = lyrics.inactiveOpacity,
                    onValueChange = { settingsViewModel.setLyricsInactiveOpacity(it) },
                    valueRange = 0.15f..1.0f
                )

                LabeledSliderRow(
                    title = "Desenfoque (blur) no activas",
                    valueLabel = "${lyrics.inactiveBlurDp.roundToInt()} dp",
                    value = lyrics.inactiveBlurDp,
                    onValueChange = { settingsViewModel.setLyricsInactiveBlur(it) },
                    valueRange = 0f..12f
                )

                LabeledSliderRow(
                    title = "Escala (zoom) línea actual",
                    valueLabel = String.format("%.2fx", lyrics.activeScale),
                    value = lyrics.activeScale,
                    onValueChange = { settingsViewModel.setLyricsActiveScale(it) },
                    valueRange = 1.0f..1.4f
                )

                Text("Transición entre líneas", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsLineTransition.entries.forEach { trans ->
                        FilterChip(
                            selected = lyrics.lineTransition == trans,
                            onClick = { settingsViewModel.setLyricsLineTransition(trans) },
                            label = { Text(trans.label) }
                        )
                    }
                }

                Text("Animación base", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsAnimationType.entries.forEach { anim ->
                        FilterChip(
                            selected = lyrics.animationType == anim,
                            onClick = { settingsViewModel.setLyricsAnimationType(anim) },
                            label = { Text(anim.label) }
                        )
                    }
                }

                LyricsSwitchRow(
                    title = "Resaltado palabra por palabra",
                    subtitle = "Compatible con LRC mejorado, Metrolist y Apple Music",
                    checked = lyrics.wordByWordHighlight,
                    onCheckedChange = { settingsViewModel.setLyricsWordByWordHighlight(it) }
                )

                if (lyrics.wordByWordHighlight) {
                    Text("Efecto de la palabra activa", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LyricsWordEffect.entries.forEach { effect ->
                            FilterChip(
                                selected = lyrics.wordEffect == effect,
                                onClick = { settingsViewModel.setLyricsWordEffect(effect) },
                                label = { Text(effect.label) },
                                modifier = Modifier.testTag("lyrics_word_effect_${effect.key}")
                            )
                        }
                    }

                    LabeledSliderRow(
                        title = "Intensidad del efecto",
                        valueLabel = "${(lyrics.wordEffectIntensity * 100).roundToInt()}%",
                        value = lyrics.wordEffectIntensity,
                        onValueChange = { settingsViewModel.setLyricsWordEffectIntensity(it) },
                        valueRange = 0f..1f
                    )

                    LabeledSliderRow(
                        title = "Velocidad de animación",
                        valueLabel = "${lyrics.wordEffectDurationMs} ms",
                        value = lyrics.wordEffectDurationMs.toFloat(),
                        onValueChange = { settingsViewModel.setLyricsWordEffectDurationMs(it.roundToInt()) },
                        valueRange = 120f..800f
                    )
                }

                LyricsSwitchRow(
                    title = "Mostrar línea traducida / romanizada",
                    subtitle = "Muestra una segunda línea cuando el archivo .lrc la incluye",
                    checked = lyrics.showTranslatedLyrics,
                    onCheckedChange = { settingsViewModel.setLyricsShowTranslated(it) }
                )
            }

            LyricsCustomizeTab.BACKGROUND -> {
                Text("Fondo de la pantalla de letras", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsBackgroundMode.entries.forEach { bg ->
                        FilterChip(
                            selected = lyrics.backgroundMode == bg,
                            onClick = { settingsViewModel.setLyricsBackgroundMode(bg) },
                            label = { Text(bg.label) }
                        )
                    }
                }

                if (lyrics.backgroundMode == LyricsBackgroundMode.SOLID_COLOR) {
                    Text("Color sólido de fondo", style = MaterialTheme.typography.labelLarge)
                    ColorSwatchPickerRow(
                        currentHex = lyrics.solidBackgroundHex,
                        includeAuto = false,
                        swatches = listOf("#111622", "#0F172A", "#1F1228", "#10211B", "#261B12", "#F1F5F9"),
                        onPickHex = { settingsViewModel.setLyricsSolidBackgroundHex(it) }
                    )
                }
            }

            LyricsCustomizeTab.BEHAVIOR -> {
                Text("Sincronización manual (offset por canción)", style = MaterialTheme.typography.labelLarge)
                if (currentSong != null) {
                    val songOffset = settings.lyricsSongOffsets[currentSong.uri] ?: 0L
                    val offsetText = if (songOffset > 0) "+${songOffset} ms" else "$songOffset ms"
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AppVectorIcon(AppIcon.SYNC, contentDescription = null, size = 18.dp, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = currentSong.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = offsetText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = { settingsViewModel.adjustSongLyricsOffset(currentSong.uri, -500L) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("-500") }
                                OutlinedButton(
                                    onClick = { settingsViewModel.adjustSongLyricsOffset(currentSong.uri, -100L) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("-100") }
                                FilledTonalButton(
                                    onClick = { settingsViewModel.setSongLyricsOffset(currentSong.uri, 0L) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("0") }
                                OutlinedButton(
                                    onClick = { settingsViewModel.adjustSongLyricsOffset(currentSong.uri, 100L) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("+100") }
                                OutlinedButton(
                                    onClick = { settingsViewModel.adjustSongLyricsOffset(currentSong.uri, 500L) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("+500") }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Reproduce una canción para ajustar y guardar su offset en milisegundos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text("Compensar latencia por salida de audio", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = "Corrige el retraso acústico de Bluetooth, altavoz, cable o DAC USB (-300 a +500 ms).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AudioOutputDeviceType.entries.forEach { deviceType ->
                        val isCurrentActive = deviceType == activeOutputDeviceType
                        FilterChip(
                            selected = selectedLatencyDevice == deviceType,
                            onClick = { selectedLatencyDevice = deviceType },
                            label = {
                                Text(
                                    if (isCurrentActive) "${deviceType.label} (Activo)" else deviceType.label
                                )
                            },
                            modifier = Modifier.testTag("lyrics_latency_device_${deviceType.key}")
                        )
                    }
                }
                val deviceLatencyMs = settings.lyricsLatencyFor(selectedLatencyDevice)
                val deviceLatencyLabel = if (deviceLatencyMs > 0) "+${deviceLatencyMs} ms" else "$deviceLatencyMs ms"
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Latencia ${selectedLatencyDevice.label}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = deviceLatencyLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = deviceLatencyMs.toFloat(),
                            onValueChange = {
                                settingsViewModel.setLyricsOutputLatency(selectedLatencyDevice, it.roundToInt().toLong())
                            },
                            valueRange = LyricsOutputLatencyCodec.MIN_LATENCY_MS.toFloat()..LyricsOutputLatencyCodec.MAX_LATENCY_MS.toFloat(),
                            modifier = Modifier.testTag("lyrics_output_latency_slider")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf(0L, 120L, 200L).forEach { quickMs ->
                                FilterChip(
                                    selected = deviceLatencyMs == quickMs,
                                    onClick = { settingsViewModel.setLyricsOutputLatency(selectedLatencyDevice, quickMs) },
                                    label = { Text(if (quickMs == 0L) "0 ms" else "+${quickMs} ms") }
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            FilledTonalButton(
                                onClick = { showLatencyCalibratorDialog = true },
                                modifier = Modifier.testTag("lyrics_calibrate_latency_button")
                            ) {
                                Text("Calibrar latencia")
                            }
                        }
                    }
                }

                val wordOffsetMs = lyrics.wordOffsetMs.coerceIn(-300, 300)
                val wordOffsetLabel = if (wordOffsetMs > 0) "+${wordOffsetMs} ms" else "$wordOffsetMs ms"
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Adelanto de palabras",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Desplaza solo el resaltado palabra por palabra (independiente de la línea y la latencia).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = wordOffsetLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = wordOffsetMs.toFloat(),
                            onValueChange = {
                                settingsViewModel.setLyricsWordOffsetMs(it.roundToInt().coerceIn(-300, 300))
                            },
                            valueRange = -300f..300f,
                            modifier = Modifier.testTag("lyrics_word_offset_slider")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf(-50, 0, 50).forEach { quickMs ->
                                FilterChip(
                                    selected = wordOffsetMs == quickMs,
                                    onClick = { settingsViewModel.setLyricsWordOffsetMs(quickMs) },
                                    label = { Text(if (quickMs > 0) "+${quickMs} ms" else "${quickMs} ms") }
                                )
                            }
                        }
                    }
                }

                LyricsSwitchRow(
                    title = "Desplazamiento automático",
                    subtitle = "Sigue automáticamente la línea activa durante la reproducción",
                    checked = lyrics.autoScroll,
                    onCheckedChange = { settingsViewModel.setLyricsAutoScroll(it) }
                )
                LyricsSwitchRow(
                    title = "Reloj suave a 60 FPS",
                    subtitle = "Interpola cada fotograma entre actualizaciones del reproductor",
                    checked = lyrics.smoothClockEnabled,
                    onCheckedChange = { settingsViewModel.setLyricsSmoothClockEnabled(it) },
                    modifier = Modifier.testTag("lyrics_smooth_clock_switch")
                )
                Text("Velocidad de desplazamiento", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsScrollSpeed.entries.forEach { speed ->
                        FilterChip(
                            selected = lyrics.scrollSpeed == speed,
                            onClick = { settingsViewModel.setLyricsScrollSpeed(speed) },
                            label = { Text(speed.label) },
                            modifier = Modifier.testTag("lyrics_scroll_speed_${speed.key}")
                        )
                    }
                }
                LyricsSwitchRow(
                    title = "Cascada escalonada de líneas",
                    subtitle = "Efecto elástico escalonado al cambiar de verso",
                    checked = lyrics.staggerEnabled,
                    onCheckedChange = { settingsViewModel.setLyricsStaggerEnabled(it) },
                    modifier = Modifier.testTag("lyrics_stagger_switch")
                )
                LyricsSwitchRow(
                    title = "Tocar línea para saltar",
                    subtitle = "Permite pulsar cualquier línea de letra para ir a ese instante",
                    checked = lyrics.tapToSeek,
                    onCheckedChange = { settingsViewModel.setLyricsTapToSeek(it) }
                )
                LyricsSwitchRow(
                    title = "Mantener pantalla encendida",
                    subtitle = "Evita que la pantalla se apague mientras ves las letras",
                    checked = lyrics.keepScreenOn,
                    onCheckedChange = { settingsViewModel.setLyricsKeepScreenOn(it) }
                )

                Text("Tamaño del panel de letras", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsPanelSize.entries.forEach { sizeOption ->
                        FilterChip(
                            selected = lyrics.panelSize == sizeOption,
                            onClick = { settingsViewModel.setLyricsPanelSize(sizeOption) },
                            label = { Text(sizeOption.label) },
                            modifier = Modifier.testTag("lyrics_panel_size_${sizeOption.key}")
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text("Letras online y Proveedores (LRCLIB)", style = MaterialTheme.typography.labelLarge)
                LyricsSwitchRow(
                    title = "Buscar letras en internet (LRCLIB)",
                    subtitle = "Opcional y apagado por defecto. Solo realiza peticiones si lo activas.",
                    checked = settings.onlineLyricsSearchEnabled,
                    onCheckedChange = { settingsViewModel.setOnlineLyricsSearchEnabled(it) }
                )

                Text("Modo de letras online", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OnlineLyricsMode.entries.forEach { mode ->
                        val allowed = !mode.allowsBackgroundAuto || autoLyricsAllowed
                        FilterChip(
                            selected = settings.onlineLyricsMode == mode,
                            enabled = allowed,
                            onClick = { settingsViewModel.setOnlineLyricsMode(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("lyrics_online_mode_${mode.key}")
                        )
                    }
                }
                Text(
                    text = if (!autoLyricsAllowed) {
                        "${settings.onlineLyricsMode.description}. Nota: Auto-buscar y Auto-mejorar requieren el modo Avanzado."
                    } else {
                        settings.onlineLyricsMode.description
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LyricsSwitchRow(
                    title = "Solo descargar letras por Wi-Fi",
                    subtitle = "Pone en cola las búsquedas automáticas hasta conectarse a Wi-Fi",
                    checked = settings.onlineLyricsWifiOnly,
                    onCheckedChange = { settingsViewModel.setOnlineLyricsWifiOnly(it) },
                    modifier = Modifier.testTag("lyrics_wifi_only_switch")
                )

                if (pendingJobsCount > 0) {
                    Text(
                        text = "$pendingJobsCount canción(es) en cola esperando conexión compatible.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (bulkProgress.isRunning) {
                    val frac = if (bulkProgress.total > 0) {
                        (bulkProgress.processed.toFloat() / bulkProgress.total.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = bulkProgress.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedButton(
                        onClick = { settingsViewModel.cancelBulkLyricsDownload() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cancelar proceso (${bulkProgress.processed}/${bulkProgress.total})")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { settingsViewModel.startBulkLyricsDownload() },
                            enabled = settings.onlineLyricsSearchEnabled,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("bulk_lyrics_download_button")
                        ) {
                            AppVectorIcon(AppIcon.CLOUD_DOWNLOAD, null, size = 16.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Descarga masiva", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = { settingsViewModel.startBulkLyricsUpgrade() },
                            enabled = settings.onlineLyricsSearchEnabled && autoLyricsAllowed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("bulk_lyrics_upgrade_button")
                        ) {
                            AppVectorIcon(AppIcon.AUTO_AWESOME, null, size = 16.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mejorar todas las letras", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenSavedLyricsManager,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_saved_lyrics_manager_button")
                    ) {
                        AppVectorIcon(AppIcon.FOLDER_SPECIAL, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gestionar letras guardadas ($savedLyricsCount)")
                    }
                    if (onOpenLyricsProviders != null || onImportBatchLyrics != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (onOpenLyricsProviders != null) {
                                OutlinedButton(
                                    onClick = onOpenLyricsProviders,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("open_lyrics_providers_button")
                                ) {
                                    AppVectorIcon(AppIcon.PUBLIC, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Proveedores de letras", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (onImportBatchLyrics != null) {
                                OutlinedButton(
                                    onClick = onImportBatchLyrics,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("lyrics_batch_import_button")
                                ) {
                                    AppVectorIcon(AppIcon.UPLOAD_FILE, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Importar letras (lote)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (bulkProgress.finished && bulkProgress.statusMessage.isNotBlank()) {
                        Text(
                            text = bulkProgress.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text("Guardar preset de letras") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Nombre del preset") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = presetName.trim()
                        if (trimmed.isNotEmpty()) {
                            settingsViewModel.saveCustomLyricsPreset(trimmed)
                            showSavePresetDialog = false
                        }
                    }
                ) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) { Text("Cancelar") }
            }
        )
    }

    if (showLatencyCalibratorDialog) {
        LyricsLatencyCalibrationDialog(
            deviceType = selectedLatencyDevice,
            initialLatencyMs = settings.lyricsLatencyFor(selectedLatencyDevice),
            onSave = { newLatencyMs ->
                settingsViewModel.setLyricsOutputLatency(selectedLatencyDevice, newLatencyMs)
                showLatencyCalibratorDialog = false
            },
            onDismiss = { showLatencyCalibratorDialog = false }
        )
    }
}

@Composable
private fun LyricsLatencyCalibrationDialog(
    deviceType: AudioOutputDeviceType,
    initialLatencyMs: Long,
    onSave: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var candidateLatencyMs by remember(initialLatencyMs) { mutableLongStateOf(initialLatencyMs) }
    var beatClockMs by remember { mutableLongStateOf(0L) }
    val beatPeriodMs = 700L
    val textMeasurer = rememberTextMeasurer()
    val wordStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
    val sampleWordLayout = remember(wordStyle) { textMeasurer.measure("PULSO", wordStyle) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    // Pulso de audio real por AudioTrack en USAGE_MEDIA para medir la latencia hardware de Bluetooth / DAC / altavoz
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val sampleRate = 44100
            val clickSamples = 640
            val pcm = ShortArray(clickSamples)
            for (i in 0 until clickSamples) {
                val env = (1f - i.toFloat() / clickSamples.toFloat())
                val s = sin(2.0 * PI * 1000.0 * i / sampleRate)
                pcm[i] = (s * env * 14000.0).toInt().toShort()
            }
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(pcm.size * 2)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()
            try {
                track?.play()
                val startNs = System.nanoTime()
                var nextBeatIndex = 0L
                while (isActive) {
                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                    if (elapsedMs >= nextBeatIndex * beatPeriodMs) {
                        track?.write(pcm, 0, pcm.size)
                        nextBeatIndex++
                    }
                    delay(12L)
                }
            } finally {
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.release()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val startNs = System.nanoTime()
        while (isActive) {
            withFrameNanos { frameNs ->
                beatClockMs = (frameNs - startNs) / 1_000_000L
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Calibrar latencia (${deviceType.label})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Ajusta la barra hasta que la palabra PULSO se ilumine exactamente cuando oigas el clic.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    val shiftedMs = (beatClockMs - candidateLatencyMs).coerceAtLeast(0L)
                    val phaseMs = shiftedMs % beatPeriodMs
                    val flash = if (phaseMs < 180L) 1f - (phaseMs / 180f) else 0f
                    val col = lerp(inactiveColor, primaryColor, flash)
                    val cx = (size.width - sampleWordLayout.size.width) * 0.5f
                    val cy = (size.height - sampleWordLayout.size.height) * 0.5f
                    if (flash > 0.05f) {
                        drawRoundRect(
                            color = primaryColor.copy(alpha = 0.25f * flash),
                            topLeft = Offset(cx - 12f, cy - 6f),
                            size = Size(sampleWordLayout.size.width + 24f, sampleWordLayout.size.height + 12f),
                            cornerRadius = CornerRadius(14f, 14f)
                        )
                    }
                    drawText(
                        textLayoutResult = sampleWordLayout,
                        color = col,
                        topLeft = Offset(cx, cy)
                    )
                }
                val label = if (candidateLatencyMs > 0) "+${candidateLatencyMs} ms" else "$candidateLatencyMs ms"
                Text(
                    text = "Compensación: $label",
                    style = MaterialTheme.typography.labelLarge,
                    color = primaryColor
                )
                Slider(
                    value = candidateLatencyMs.toFloat(),
                    onValueChange = { candidateLatencyMs = it.roundToInt().toLong() },
                    valueRange = LyricsOutputLatencyCodec.MIN_LATENCY_MS.toFloat()..LyricsOutputLatencyCodec.MAX_LATENCY_MS.toFloat()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { candidateLatencyMs = (candidateLatencyMs - 25L).coerceIn(-300L, 500L) }) {
                        Text("-25 ms")
                    }
                    OutlinedButton(onClick = { candidateLatencyMs = 0L }) {
                        Text("0 ms")
                    }
                    OutlinedButton(onClick = { candidateLatencyMs = (candidateLatencyMs + 25L).coerceIn(-300L, 500L) }) {
                        Text("+25 ms")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(candidateLatencyMs) }) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun LabeledSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}

@Composable
private fun LyricsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSwatchPickerRow(
    currentHex: String,
    includeAuto: Boolean,
    swatches: List<String> = listOf("#00E5FF", "#FF4081", "#7C4DFF", "#00E676", "#FFAB40", "#FFFFFF", "#94A3B8"),
    onPickHex: (String) -> Unit
) {
    var hexInput by remember(currentHex) { mutableStateOf(currentHex.ifBlank { "#" }) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (includeAuto) {
                FilterChip(
                    selected = currentHex.isBlank(),
                    onClick = { onPickHex("auto") },
                    label = { Text("Auto") }
                )
            }
            swatches.forEach { hex ->
                val color = parseHexColorOrDefault(hex)
                val selected = currentHex.equals(hex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { onPickHex(hex) }
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = hexInput,
                onValueChange = { hexInput = it },
                label = { Text("HEX (#RRGGBB)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val trimmed = hexInput.trim()
                    if (Regex("^#?[0-9a-fA-F]{6}$").matches(trimmed)) {
                        onPickHex(trimmed)
                    }
                }
            ) { Text("Aplicar") }
        }
    }
}
