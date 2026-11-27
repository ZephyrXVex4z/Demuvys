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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.icons.IconPackData
import com.example.model.AppIcon
import com.example.model.AppIconColorMode
import com.example.model.AppIconFillMode
import com.example.model.AppIconStyle
import com.example.model.IconCustomizationSettings
import com.example.model.IconSettingsCodec
import com.example.ui.icons.AppIcons
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.parseHexColorOrDefault
import java.util.Locale
import kotlin.math.roundToInt

private val PREVIEW_ICONS = listOf(
    AppIcon.PLAY,
    AppIcon.PAUSE,
    AppIcon.SHUFFLE,
    AppIcon.REPEAT,
    AppIcon.LYRICS,
    AppIcon.EQUALIZER,
    AppIcon.DJ,
    AppIcon.ALBUM,
    AppIcon.FAVORITE,
    AppIcon.FOLDER,
    AppIcon.TERMINAL,
    AppIcon.SETTINGS
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IconCustomizationSection(
    iconSettings: IconCustomizationSettings,
    activePack: IconPackData?,
    installedPacks: List<String>,
    canAdvancedCustomization: Boolean,
    onSelectStyle: (AppIconStyle) -> Unit,
    onUpdateSettings: ((IconCustomizationSettings) -> IconCustomizationSettings) -> Unit,
    onActivatePack: (String) -> Unit,
    onDeletePack: (String) -> Unit,
    onImportSvgFolder: () -> Unit,
    onImportJsonPack: () -> Unit,
    onExportJsonPack: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    var hexInput by remember(iconSettings.customColorHex) { mutableStateOf(iconSettings.customColorHex) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_icons_section")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppVectorIcon(
                        icon = AppIcon.AUTO_AWESOME,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Iconos Vectoriales (AppIcons)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${AppIcons.catalog().size} glifos SVG puros • Sin imágenes raster",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Vista previa en vivo del estilo de iconos + carátula procedural + controles
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("icons_live_preview_card")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            ProceduralCover(
                                seed = "MuZicBit-${iconSettings.style.key}",
                                categoryIcon = AppIcon.ALBUM,
                                contentDescription = null,
                                cornerRadius = 10.dp,
                                showInitial = false,
                                modifier = Modifier.size(42.dp)
                            )
                            Column {
                                Text(
                                    text = "Vista previa: ${iconSettings.style.label}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${String.format(Locale.US, "%.1f", iconSettings.effectiveStrokeWidthDp())}dp • ${iconSettings.effectiveFillMode().label} • ${activePack?.name ?: "Integrado"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppVectorIcon(AppIcon.SKIP_PREVIOUS, contentDescription = null, size = 20.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    AppVectorIcon(
                                        icon = AppIcon.PLAY,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        size = 18.dp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            AppVectorIcon(AppIcon.SKIP_NEXT, contentDescription = null, size = 20.dp)
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PREVIEW_ICONS.forEach { sampleIcon ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    AppVectorIcon(
                                        icon = sampleIcon,
                                        contentDescription = sampleIcon.label,
                                        size = 21.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!canAdvancedCustomization) {
                Text(
                    text = "Activa el modo Avanzado o el plugin 'Iconos Personalizados y Paquetes SVG' en BETA para editar trazo, duotono e importar paquetes SVG.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text("Estilo predefinido", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIconStyle.entries.forEach { style ->
                        FilterChip(
                            selected = iconSettings.style == style,
                            onClick = { onSelectStyle(style) },
                            label = { Text(style.label) },
                            modifier = Modifier.testTag("icon_style_${style.key}")
                        )
                    }
                }
                Text(
                    text = iconSettings.style.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (iconSettings.style == AppIconStyle.CUSTOM) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Grosor de trazo", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = String.format(Locale.US, "%.2f dp", iconSettings.strokeWidthDp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = iconSettings.strokeWidthDp,
                        onValueChange = { w ->
                            onUpdateSettings { it.copy(style = AppIconStyle.CUSTOM, strokeWidthDp = w.coerceIn(0.8f, 3.2f)) }
                        },
                        valueRange = 0.8f..3.2f,
                        modifier = Modifier.testTag("icon_stroke_slider")
                    )

                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Redondez de esquinas", style = MaterialTheme.typography.bodyMedium)
                        Text("${iconSettings.cornerRoundnessPercent}%", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = iconSettings.cornerRoundnessPercent.toFloat(),
                        onValueChange = { r ->
                            onUpdateSettings {
                                it.copy(style = AppIconStyle.CUSTOM, cornerRoundnessPercent = r.roundToInt().coerceIn(0, 100))
                            }
                        },
                        valueRange = 0f..100f
                    )

                    Text("Modo de relleno", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppIconFillMode.entries.forEach { mode ->
                            FilterChip(
                                selected = iconSettings.fillMode == mode,
                                onClick = {
                                    onUpdateSettings { it.copy(style = AppIconStyle.CUSTOM, fillMode = mode) }
                                },
                                label = { Text(mode.label) },
                                modifier = Modifier.testTag("icon_fill_${mode.key}")
                            )
                        }
                    }

                    if (iconSettings.fillMode == AppIconFillMode.DUOTONE) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Opacidad duotono", style = MaterialTheme.typography.bodyMedium)
                            Text("${iconSettings.fillOpacityPercent}%", color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = iconSettings.fillOpacityPercent.toFloat(),
                            onValueChange = { o ->
                                onUpdateSettings {
                                    it.copy(style = AppIconStyle.CUSTOM, fillOpacityPercent = o.roundToInt().coerceIn(0, 100))
                                }
                            },
                            valueRange = 0f..100f
                        )
                    }

                    Text("Color de los iconos", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppIconColorMode.entries.forEach { cm ->
                            FilterChip(
                                selected = iconSettings.colorMode == cm,
                                onClick = {
                                    onUpdateSettings { it.copy(style = AppIconStyle.CUSTOM, colorMode = cm) }
                                },
                                label = { Text(cm.label) },
                                modifier = Modifier.testTag("icon_color_mode_${cm.key}")
                            )
                        }
                    }

                    if (iconSettings.colorMode == AppIconColorMode.CUSTOM) {
                        val swatches = listOf("#00E5FF", "#7C4DFF", "#FF4081", "#00E676", "#FFAB40", "#F8FAFC")
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            swatches.forEach { hex ->
                                val swatchColor = parseHexColorOrDefault(hex)
                                val selected = iconSettings.customColorHex.equals(hex, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(swatchColor)
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Gray.copy(alpha = 0.4f),
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            hexInput = hex
                                            onUpdateSettings {
                                                it.copy(
                                                    style = AppIconStyle.CUSTOM,
                                                    colorMode = AppIconColorMode.CUSTOM,
                                                    customColorHex = hex
                                                )
                                            }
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
                                label = { Text("Color iconos HEX") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = {
                                if (Regex("^#?[0-9a-fA-F]{6}$").matches(hexInput.trim())) {
                                    val normalized = IconSettingsCodec.normalizeHexColor(hexInput)
                                    hexInput = normalized
                                    onUpdateSettings {
                                        it.copy(
                                            style = AppIconStyle.CUSTOM,
                                            colorMode = AppIconColorMode.CUSTOM,
                                            customColorHex = normalized
                                        )
                                    }
                                }
                            }) {
                                Text("Aplicar")
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("Paquetes SVG / JSON instalados", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = iconSettings.activePackName == IconCustomizationSettings.PACK_BUILTIN,
                        onClick = { onActivatePack(IconCustomizationSettings.PACK_BUILTIN) },
                        label = { Text("Integrado (${AppIcons.catalog().size})") },
                        modifier = Modifier.testTag("icon_pack_builtin")
                    )
                    installedPacks.forEach { packName ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = iconSettings.activePackName == packName,
                                onClick = { onActivatePack(packName) },
                                label = { Text(packName) }
                            )
                            IconButton(
                                onClick = { onDeletePack(packName) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                AppVectorIcon(
                                    icon = AppIcon.DELETE,
                                    contentDescription = "Eliminar paquete $packName",
                                    size = 16.dp,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onImportSvgFolder,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_svg_folder_button")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.FOLDER_OPEN,
                            contentDescription = null,
                            size = 16.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Carpeta .svg", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onImportJsonPack,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_icon_pack_json_button")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.UPLOAD_FILE,
                            contentDescription = null,
                            size = 16.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Paquete .json", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onExportJsonPack,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_icon_pack_button")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.DOWNLOAD,
                            contentDescription = null,
                            size = 16.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Exportar .json", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onReset,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reset_icons_button")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.RESTORE,
                            contentDescription = null,
                            size = 16.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restablecer", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
