package com.example.ui.components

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.DefaultLyricsPresets
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsSettings
import com.example.model.Song
import com.example.model.UserSettings
import com.example.ui.theme.AmoledBackground
import com.example.ui.theme.parseHexColorOrDefault
import com.example.ui.theme.resolveLyricsFontFamily
import com.example.ui.viewmodel.SettingsViewModel
import kotlin.math.roundToInt

private enum class LyricsCustomizeTab(val label: String) {
    PRESETS("Presets"),
    TEXT("Texto"),
    COLORS("Colores"),
    EFFECTS("Efectos"),
    BACKGROUND("Fondo"),
    BEHAVIOR("Comport.")
}

data class ResolvedLyricsColors(
    val active: Color,
    val inactive: Color,
    val past: Color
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
    return ResolvedLyricsColors(active = active, inactive = inactive, past = past)
}

@Composable
fun LyricsBackgroundBackdrop(
    songUri: String?,
    albumAccentColor: Color?,
    lyricsSettings: LyricsSettings,
    modifier: Modifier = Modifier
) {
    val accent = albumAccentColor ?: MaterialTheme.colorScheme.primary
    when (lyricsSettings.backgroundMode) {
        LyricsBackgroundMode.BLURRED_COVER -> {
            Box(modifier = modifier.fillMaxSize()) {
                SongArtwork(
                    audioUri = songUri,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(26.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.58f))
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
                                accent.copy(alpha = 0.22f),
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
                    .background(solidColor)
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
    val colors = resolveLyricsColors(lyrics, MaterialTheme.colorScheme.primary, albumAccentColor)
    val fontFamily = resolveLyricsFontFamily(lyrics.fontOption, settings.fontStyle)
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

    Surface(
        shape = MaterialTheme.shapes.large,
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(152.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LyricsBackgroundBackdrop(
                songUri = currentSong?.uri,
                albumAccentColor = albumAccentColor,
                lyricsSettings = lyrics
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(lyrics.lineSpacingDp.coerceAtMost(14).dp, Alignment.CenterVertically),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val inactiveBlur = if (lyrics.inactiveBlurDp > 0.1f) Modifier.blur(lyrics.inactiveBlurDp.dp) else Modifier
                Text(
                    text = "Cuando cae la tarde en silencio",
                    fontFamily = fontFamily,
                    fontWeight = weight,
                    fontSize = (lyrics.fontSizeSp * 0.8f).sp,
                    color = colors.past,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(lyrics.inactiveOpacity)
                        .then(inactiveBlur)
                )

                val activeLineText = if (lyrics.wordByWordHighlight) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.active)) {
                            append("Siento cada ")
                        }
                        withStyle(SpanStyle(color = colors.active.copy(alpha = 0.45f))) {
                            append("nota vibrar")
                        }
                    }
                } else {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.active)) {
                            append("Siento cada nota vibrar")
                        }
                    }
                }
                Text(
                    text = activeLineText,
                    fontFamily = fontFamily,
                    fontWeight = weight,
                    fontSize = lyrics.fontSizeSp.coerceAtMost(26f).sp,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = lyrics.activeScale
                            scaleY = lyrics.activeScale
                            transformOrigin = origin
                        }
                )

                Text(
                    text = "Y la música envuelve el lugar",
                    fontFamily = fontFamily,
                    fontWeight = weight,
                    fontSize = (lyrics.fontSizeSp * 0.8f).sp,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsCustomizationSheet(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    currentSong: Song?,
    albumAccentColor: Color?,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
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
                        text = "Preset activo: ${settings.lyrics.presetName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar opciones de letras")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(410.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                LyricsCustomizationContent(
                    settings = settings,
                    settingsViewModel = settingsViewModel,
                    currentSong = currentSong,
                    albumAccentColor = albumAccentColor,
                    showPreview = false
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
    modifier: Modifier = Modifier
) {
    val lyrics = settings.lyrics
    var selectedTab by remember { mutableStateOf(LyricsCustomizeTab.PRESETS) }
    var showSavePresetDialog by remember { mutableStateOf(false) }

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
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Eliminar preset ${preset.name}")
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
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Guardar estilo")
                    }
                    OutlinedButton(
                        onClick = { settingsViewModel.resetLyricsSettings() }
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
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

                Text("Animación de transición", style = MaterialTheme.typography.labelLarge)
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
                    subtitle = "Usa marcas mejoradas <mm:ss.xx> cuando el .lrc las incluye",
                    checked = lyrics.wordByWordHighlight,
                    onCheckedChange = { settingsViewModel.setLyricsWordByWordHighlight(it) }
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
                                Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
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

                LyricsSwitchRow(
                    title = "Desplazamiento automático",
                    subtitle = "Sigue automáticamente la línea activa durante la reproducción",
                    checked = lyrics.autoScroll,
                    onCheckedChange = { settingsViewModel.setLyricsAutoScroll(it) }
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
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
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
