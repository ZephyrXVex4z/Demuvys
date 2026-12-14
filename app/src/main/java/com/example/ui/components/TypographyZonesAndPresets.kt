package com.example.ui.components

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.model.DefaultTypographyPresets
import com.example.model.FontFamilyRecord
import com.example.model.FontIds
import com.example.model.FontZone
import com.example.model.TypographyPreset
import com.example.model.TypographySystemSettings
import com.example.model.ZoneColorMode
import com.example.model.ZoneTextTransform
import com.example.model.ZoneTypographyStyle
import com.example.ui.theme.ZephyrFontResolver
import com.example.ui.theme.parseHexColorOrDefault
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TypographyZonesTabContent(
    typography: TypographySystemSettings,
    installedFonts: List<FontFamilyRecord>,
    canAdvancedFonts: Boolean,
    onSetUseSameForAll: (Boolean) -> Unit,
    onApplyFontToZone: (FontZone, FontFamilyRecord) -> Unit,
    onUpdateZoneStyle: (FontZone, (ZoneTypographyStyle) -> ZoneTypographyStyle) -> Unit,
    onSetGlobalScalePercent: (Int) -> Unit,
    onSetFollowSystemFontScale: (Boolean) -> Unit
) {
    var selectedZone by remember(canAdvancedFonts) {
        mutableStateOf(if (canAdvancedFonts && !typography.useSameForAll) FontZone.TITLES else FontZone.ALL)
    }
    var showFontPickerDialog by remember { mutableStateOf(false) }

    val effectiveZone = if (!canAdvancedFonts || typography.useSameForAll) FontZone.ALL else selectedZone
    val activeStyle = typography.styleForZone(effectiveZone)
    val selectedRecord = remember(activeStyle.fontId, installedFonts) {
        installedFonts.find { it.id == activeStyle.fontId } ?: ZephyrFontResolver.getRecord(activeStyle.fontId)
    }
    var hexInput by remember(effectiveZone, activeStyle.customColorHex) {
        mutableStateOf(activeStyle.customColorHex)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Ajustes globales de tamaño
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Seguir tamaño de fuente del sistema",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Respeta el escalado de accesibilidad de Android",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = typography.followSystemFontScale,
                onCheckedChange = onSetFollowSystemFontScale,
                modifier = Modifier.testTag("font_follow_system_scale_switch")
            )
        }

        if (canAdvancedFonts) {
            Column {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Escala global de texto",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${typography.globalScalePercent}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = typography.globalScalePercent.toFloat(),
                    onValueChange = { onSetGlobalScalePercent(it.roundToInt()) },
                    valueRange = 80f..150f,
                    steps = 13,
                    modifier = Modifier.testTag("font_global_scale_slider")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Usar la misma fuente en todo",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (typography.useSameForAll) {
                            "Una sola fuente base aplicada en toda la app"
                        } else {
                            "Configuración independiente por zonas"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = typography.useSameForAll,
                    onCheckedChange = { same ->
                        onSetUseSameForAll(same)
                        selectedZone = if (same) FontZone.ALL else FontZone.TITLES
                    },
                    modifier = Modifier.testTag("font_use_same_switch")
                )
            }

            if (!typography.useSameForAll) {
                Text("Zona a personalizar", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FontZone.entries.forEach { zone ->
                        FilterChip(
                            selected = selectedZone == zone,
                            onClick = { selectedZone = zone },
                            label = { Text(zone.label) },
                            modifier = Modifier.testTag("font_zone_chip_${zone.key}")
                        )
                    }
                }
            }
        }

        // Vista previa animada de la zona seleccionada
        AnimatedContent(
            targetState = effectiveZone to activeStyle,
            label = "zone_font_preview"
        ) { (zone, st) ->
            val previewFamily = ZephyrFontResolver.resolveFontFamily(
                fontId = st.fontId,
                targetWeight = st.weight,
                italic = st.italic,
                variableWght = st.variableWght,
                variableSlant = st.variableSlant
            )
            val baseSp = when (zone) {
                FontZone.TITLES -> 20f
                FontZone.PLAYER -> 19f
                FontZone.LYRICS -> 18f
                FontZone.TERMINAL -> 13f
                FontZone.NUMBERS -> 15f
                else -> 15f
            }
            val effectiveSp = (baseSp * (st.sizeScalePercent / 100f) * (typography.globalScalePercent / 100f))
            val resolvedColor = ZephyrFontResolver.resolveZoneColor(
                style = st,
                accentColor = MaterialTheme.colorScheme.primary,
                fallbackColor = MaterialTheme.colorScheme.onSurface
            )
            val rawSample = when (zone) {
                FontZone.TERMINAL -> "$ font set terminal \"${st.fontName}\" --w=${st.weight}"
                FontZone.NUMBERS -> "01  •  03:42 / 05:18  •  24-bit / 96 kHz  •  -14.0 LUFS"
                FontZone.PLAYER -> "Bohemian Rhapsody — Queen"
                FontZone.LYRICS -> "Is this the real life? Is this just fantasy?"
                FontZone.AI_CHAT -> "Aquí tienes una cola suave de jazz para esta tarde."
                else -> "MuZicBit Tipografía • ${st.fontName} (${effectiveSp.roundToInt()} sp)"
            }
            val transformedSample = ZephyrFontResolver.applyTransform(rawSample, st.textTransform)

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("font_zone_preview_card")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text(
                        text = "${zone.label} • ${st.fontName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = transformedSample,
                        style = TextStyle(
                            fontFamily = previewFamily,
                            fontWeight = FontWeight(st.weight.coerceIn(100, 900)),
                            fontStyle = if (st.italic) ComposeFontStyle.Italic else ComposeFontStyle.Normal,
                            fontSize = effectiveSp.sp,
                            lineHeight = (effectiveSp * 1.32f * st.lineHeightMultiplier).sp,
                            letterSpacing = st.letterSpacingEm.em,
                            color = resolvedColor,
                            fontFeatureSettings = if (zone == FontZone.NUMBERS) "tnum" else null
                        )
                    )
                    Text(
                        text = zone.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Selector de familia para la zona actual
        OutlinedButton(
            onClick = { showFontPickerDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("font_zone_pick_family_button")
        ) {
            Text("Fuente: ${activeStyle.fontName} (Cambiar)")
        }

        if (canAdvancedFonts) {
            val baseSp = when (effectiveZone) {
                FontZone.TITLES -> 20f
                FontZone.PLAYER -> 19f
                FontZone.LYRICS -> 18f
                FontZone.TERMINAL -> 13f
                FontZone.NUMBERS -> 14f
                else -> 15f
            }
            val computedSp = baseSp * (activeStyle.sizeScalePercent / 100f)

            // Escala de tamaño en % + sp real
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Tamaño en zona", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = String.format(Locale.US, "%d%% (%.1f sp)", activeStyle.sizeScalePercent, computedSp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = activeStyle.sizeScalePercent.toFloat(),
                onValueChange = { pct ->
                    onUpdateZoneStyle(effectiveZone) { it.copy(sizeScalePercent = pct.roundToInt()) }
                },
                valueRange = 80f..150f,
                steps = 13
            )

            // Peso (100-900)
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Peso (Grosor)", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = "${activeStyle.weight}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = activeStyle.weight.toFloat(),
                onValueChange = { w ->
                    val rounded = ((w / 100f).roundToInt() * 100).coerceIn(100, 900)
                    onUpdateZoneStyle(effectiveZone) {
                        it.copy(
                            weight = rounded,
                            variableWght = if (selectedRecord?.isVariable == true) rounded.toFloat() else it.variableWght
                        )
                    }
                },
                valueRange = 100f..900f,
                steps = 7
            )

            // Ejes variables si la fuente lo soporta
            if (selectedRecord?.isVariable == true) {
                val wghtAxis = selectedRecord.axes.find { it.tag == "wght" }
                val minW = wghtAxis?.minValue ?: 100f
                val maxW = wghtAxis?.maxValue ?: 900f
                val curVarW = (activeStyle.variableWght ?: activeStyle.weight.toFloat()).coerceIn(minW, maxW)

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Eje variable wght", style = MaterialTheme.typography.labelMedium)
                    Text("${curVarW.roundToInt()}", style = MaterialTheme.typography.labelMedium)
                }
                Slider(
                    value = curVarW,
                    onValueChange = { v ->
                        onUpdateZoneStyle(effectiveZone) {
                            it.copy(variableWght = v, weight = v.roundToInt().coerceIn(100, 900))
                        }
                    },
                    valueRange = minW..maxW
                )

                val slntAxis = selectedRecord.axes.find { it.tag == "slnt" }
                if (slntAxis != null) {
                    val curSlnt = (activeStyle.variableSlant ?: slntAxis.defaultValue)
                        .coerceIn(slntAxis.minValue, slntAxis.maxValue)
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Eje variable slnt", style = MaterialTheme.typography.labelMedium)
                        Text(String.format(Locale.US, "%.1f°", curSlnt), style = MaterialTheme.typography.labelMedium)
                    }
                    Slider(
                        value = curSlnt,
                        onValueChange = { v ->
                            onUpdateZoneStyle(effectiveZone) { it.copy(variableSlant = v) }
                        },
                        valueRange = slntAxis.minValue..slntAxis.maxValue
                    )
                }
            }

            // Cursiva + Espaciado entre letras + Interlineado
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Cursiva / Itálica", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = activeStyle.italic,
                    onCheckedChange = { checked ->
                        onUpdateZoneStyle(effectiveZone) { it.copy(italic = checked) }
                    }
                )
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Espaciado entre letras", style = MaterialTheme.typography.labelLarge)
                Text(
                    String.format(Locale.US, "%.2f em", activeStyle.letterSpacingEm),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Slider(
                value = activeStyle.letterSpacingEm,
                onValueChange = { spc ->
                    onUpdateZoneStyle(effectiveZone) { it.copy(letterSpacingEm = spc) }
                },
                valueRange = -0.04f..0.20f
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Interlineado", style = MaterialTheme.typography.labelLarge)
                Text(
                    String.format(Locale.US, "%.2fx", activeStyle.lineHeightMultiplier),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Slider(
                value = activeStyle.lineHeightMultiplier,
                onValueChange = { lh ->
                    onUpdateZoneStyle(effectiveZone) { it.copy(lineHeightMultiplier = lh) }
                },
                valueRange = 0.90f..1.55f
            )

            // Transformación de mayúsculas/minúsculas
            Text("Transformación de texto", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZoneTextTransform.entries.forEach { t ->
                    FilterChip(
                        selected = activeStyle.textTransform == t,
                        onClick = { onUpdateZoneStyle(effectiveZone) { it.copy(textTransform = t) } },
                        label = { Text(t.label) }
                    )
                }
            }

            // Color por zona
            Text("Color de texto en zona", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZoneColorMode.entries.forEach { mode ->
                    FilterChip(
                        selected = activeStyle.colorMode == mode,
                        onClick = { onUpdateZoneStyle(effectiveZone) { it.copy(colorMode = mode) } },
                        label = { Text(mode.label) }
                    )
                }
            }
            if (activeStyle.colorMode == ZoneColorMode.CUSTOM) {
                val quickSwatches = listOf("#00E5FF", "#FFFFFF", "#FFD54F", "#FF80AB", "#69F0AE", "#B388FF")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    quickSwatches.forEach { hex ->
                        val c = parseHexColorOrDefault(hex)
                        val selected = activeStyle.customColorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable {
                                    hexInput = hex
                                    onUpdateZoneStyle(effectiveZone) { it.copy(customColorHex = hex) }
                                }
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
                    Button(onClick = {
                        val norm = ZoneTypographyStyle.normalizeHexOrDefault(hexInput, activeStyle.customColorHex)
                        hexInput = norm
                        onUpdateZoneStyle(effectiveZone) { it.copy(customColorHex = norm, colorMode = ZoneColorMode.CUSTOM) }
                    }) {
                        Text("Aplicar")
                    }
                }
            }
        }
    }

    if (showFontPickerDialog) {
        AlertDialog(
            onDismissRequest = { showFontPickerDialog = false },
            title = { Text("Elegir fuente para ${effectiveZone.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    installedFonts.take(24).forEach { rec ->
                        val ff = ZephyrFontResolver.resolveFontFamily(rec.id, effectiveZone.defaultWeight)
                        val isCurrent = activeStyle.fontId == rec.id
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onApplyFontToZone(effectiveZone, rec)
                                    showFontPickerDialog = false
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rec.displayName,
                                        fontFamily = ff,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${rec.origin.label} • ${rec.supportsWeightRange()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFontPickerDialog = false }) { Text("Cerrar") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TypographyPresetsTabContent(
    typography: TypographySystemSettings,
    onApplyPreset: (TypographyPreset) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onExportTypographyJson: () -> Unit,
    onImportTypographyJson: () -> Unit,
    onResetTypography: () -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Preset activo: ${typography.activePresetName}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )

        Text("Presets incluidos", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DefaultTypographyPresets.builtInPresets.forEach { preset ->
                FilterChip(
                    selected = typography.activePresetName.equals(preset.name, ignoreCase = true),
                    onClick = { onApplyPreset(preset) },
                    label = { Text(preset.name) },
                    modifier = Modifier.testTag("font_preset_${preset.name.lowercase()}")
                )
            }
        }

        if (typography.customPresets.isNotEmpty()) {
            HorizontalDivider()
            Text("Presets guardados", style = MaterialTheme.typography.labelLarge)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                typography.customPresets.forEach { preset ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onApplyPreset(preset) }
                            ) {
                                Text(preset.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = if (preset.useSameForAll) preset.allStyle.fontName else "Por zonas • ${preset.globalScalePercent}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onApplyPreset(preset) }) { Text("Aplicar") }
                            TextButton(onClick = { onDeleteCustomPreset(preset.name) }) { Text("Borrar") }
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    presetNameInput = ""
                    showSaveDialog = true
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("font_save_preset_button")
            ) {
                Text("Guardar preset")
            }
            OutlinedButton(
                onClick = onResetTypography,
                modifier = Modifier.weight(1f)
            ) {
                Text("Restablecer")
            }
        }

        HorizontalDivider()
        Text("Paquete portable JSON", style = MaterialTheme.typography.labelLarge)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onExportTypographyJson,
                modifier = Modifier
                    .weight(1f)
                    .testTag("font_export_json_button")
            ) {
                Text("Exportar JSON")
            }
            OutlinedButton(
                onClick = onImportTypographyJson,
                modifier = Modifier
                    .weight(1f)
                    .testTag("font_import_json_button")
            ) {
                Text("Importar JSON")
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Guardar preset tipográfico") },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    label = { Text("Nombre del preset") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (presetNameInput.isNotBlank()) {
                            onSaveCustomPreset(presetNameInput.trim())
                            showSaveDialog = false
                        }
                    }
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancelar") }
            }
        )
    }
}
