package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.repository.LyricsProviderConfigUiState
import com.example.lyrics.BatchLyricsImportReport
import com.example.lyrics.BatchLyricsImportStatus
import com.example.lyrics.LyricsImportPreview
import com.example.model.AppIcon
import com.example.model.LyricsQualityType
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.ZephyrModalBottomSheet

/**
 * Diálogo de vista previa antes de asociar un archivo de letras importado mediante SAF
 * (TTML, RichSync JSON, QRC/YRC/KRC en texto plano, LRC o TXT) a la canción actual.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsImportPreviewDialog(
    preview: LyricsImportPreview,
    songTitle: String,
    onConfirm: (alsoSaveLrcBesideSong: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var alsoSaveLrcBesideSong by remember(preview.uriString) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppVectorIcon(AppIcon.UPLOAD_FILE, contentDescription = null, size = 26.dp) },
        title = {
            Text(
                text = "Importar letra",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Archivo: ${preview.fileName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AudioQualityBadge(
                        text = preview.format.displayLabel,
                        isHiRes = false
                    )
                    AudioQualityBadge(
                        text = preview.qualityType.badgeLabel,
                        isHiRes = preview.qualityType == LyricsQualityType.WORD_BY_WORD
                    )
                    AudioQualityBadge(
                        text = "${preview.lineCount} líneas",
                        isHiRes = false
                    )
                    if (preview.hasBilingualLines) {
                        AudioQualityBadge(text = "Bilingüe", isHiRes = true)
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 80.dp, max = 180.dp)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp)
                    ) {
                        if (preview.previewLines.isEmpty()) {
                            Text(
                                text = "Documento listo para aplicar (${preview.lineCount} línea(s)).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            preview.previewLines.forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = alsoSaveLrcBesideSong,
                        onCheckedChange = { alsoSaveLrcBesideSong = it },
                        modifier = Modifier.testTag("lyrics_import_also_save_lrc_checkbox")
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Exportar también como .lrc junto a la canción",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Por defecto se guarda solo en la biblioteca interna sin tocar tus carpetas.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(alsoSaveLrcBesideSong) },
                modifier = Modifier.testTag("lyrics_import_confirm_button")
            ) {
                Text("Aplicar a '$songTitle'", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("lyrics_import_cancel_button")
            ) {
                Text("Cancelar")
            }
        }
    )
}

/**
 * Aviso claro cuando un archivo de letra importado está cifrado, es binario protegido o es inválido.
 */
@Composable
fun LyricsImportErrorDialog(
    message: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = AppIcon.LOCK,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                size = 28.dp
            )
        },
        title = {
            Text(
                text = "No se pudo cargar la letra",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("lyrics_import_error_ok_button")
            ) {
                Text("Entendido")
            }
        }
    )
}

/**
 * Reporte detallado tras importar múltiples archivos de letras mediante SAF.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchLyricsImportReportDialog(
    report: BatchLyricsImportReport,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppVectorIcon(AppIcon.UPLOAD_FILE, contentDescription = null, size = 26.dp) },
        title = {
            Text(
                text = "Importación por lotes (${report.totalFiles})",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AudioQualityBadge(text = "Importadas: ${report.importedCount}", isHiRes = report.importedCount > 0)
                    if (report.encryptedCount > 0) {
                        AudioQualityBadge(text = "Cifradas: ${report.encryptedCount}", isHiRes = false)
                    }
                    if (report.noMatchCount > 0) {
                        AudioQualityBadge(text = "Sin coincidencia: ${report.noMatchCount}", isHiRes = false)
                    }
                    if (report.errorCount > 0) {
                        AudioQualityBadge(text = "Errores: ${report.errorCount}", isHiRes = false)
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 300.dp)
                ) {
                    items(report.items, key = { "${it.uriString}_${it.fileName}" }, contentType = { "batch_lyrics_import_item" }) { item ->
                        val statusColor = when (item.status) {
                            BatchLyricsImportStatus.IMPORTED -> MaterialTheme.colorScheme.primary
                            BatchLyricsImportStatus.ENCRYPTED,
                            BatchLyricsImportStatus.ERROR -> MaterialTheme.colorScheme.error
                            BatchLyricsImportStatus.NO_MATCH -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = item.fileName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = item.status.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = statusColor
                                    )
                                }
                                Text(
                                    text = item.message,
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
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("batch_lyrics_report_ok_button")
            ) {
                Text("Cerrar")
            }
        }
    )
}

/**
 * Contenido de gestión y priorización de proveedores de letras (LRCLIB y futuros proveedores oficiales).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsProvidersContent(
    providers: List<LyricsProviderConfigUiState>,
    onlineSearchEnabled: Boolean,
    onToggleOnlineSearch: (Boolean) -> Unit,
    onToggleProviderEnabled: (providerId: String, enabled: Boolean) -> Unit,
    onMovePriority: (providerId: String, delta: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Consultas online bajo demanda",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Desactivado por defecto. Solo consulta proveedores habilitados cuando lo autorices.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Switch(
                        checked = onlineSearchEnabled,
                        onCheckedChange = onToggleOnlineSearch,
                        modifier = Modifier.testTag("providers_master_online_switch")
                    )
                }
                Text(
                    text = "Ranking automático: Palabra por palabra > Por línea > Texto plano, desempatando por duración (±3 s), metadatos y prioridad del proveedor.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        if (providers.isEmpty()) {
            Text(
                text = "No hay proveedores de letras registrados.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            providers.forEachIndexed { index, provider ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lyrics_provider_card_${provider.id}")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "#${index + 1} ${provider.displayName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    AudioQualityBadge(
                                        text = provider.id.uppercase(),
                                        isHiRes = provider.enabled
                                    )
                                }
                                if (provider.description.isNotBlank()) {
                                    Text(
                                        text = provider.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = provider.enabled,
                                onCheckedChange = { checked ->
                                    onToggleProviderEnabled(provider.id, checked)
                                },
                                modifier = Modifier.testTag("lyrics_provider_switch_${provider.id}")
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AudioQualityBadge(
                                text = provider.supportedFormatsLabel,
                                isHiRes = false
                            )
                            AudioQualityBadge(
                                text = "Prioridad: ${provider.priority}",
                                isHiRes = false
                            )
                            if (provider.isBuiltInOfficial) {
                                AudioQualityBadge(text = "API abierta/oficial", isHiRes = true)
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Ajustar orden de prioridad",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onMovePriority(provider.id, 10) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_provider_up_${provider.id}")
                                ) {
                                    AppVectorIcon(
                                        icon = AppIcon.ARROW_UP,
                                        contentDescription = "Subir prioridad de ${provider.displayName}"
                                    )
                                }
                                IconButton(
                                    onClick = { onMovePriority(provider.id, -10) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_provider_down_${provider.id}")
                                ) {
                                    AppVectorIcon(
                                        icon = AppIcon.ARROW_DOWN,
                                        contentDescription = "Bajar prioridad de ${provider.displayName}"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppVectorIcon(AppIcon.INFO, contentDescription = null, size = 18.dp)
                    Text(
                        text = "Arquitectura extensible y segura",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "MuZicBit incluye LRCLIB por defecto y expone la interfaz LyricsProvider para añadir otros proveedores abiertos u oficiales sin cambiar la interfaz ni el ranking. Consulta el README para ver cómo registrar un nuevo proveedor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsProvidersSheet(
    providers: List<LyricsProviderConfigUiState>,
    onlineSearchEnabled: Boolean,
    onToggleOnlineSearch: (Boolean) -> Unit,
    onToggleProviderEnabled: (providerId: String, enabled: Boolean) -> Unit,
    onMovePriority: (providerId: String, delta: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ZephyrModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Proveedores de letras",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Activa, desactiva o prioriza fuentes online",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cerrar proveedores")
                }
            }

            LyricsProvidersContent(
                providers = providers,
                onlineSearchEnabled = onlineSearchEnabled,
                onToggleOnlineSearch = onToggleOnlineSearch,
                onToggleProviderEnabled = onToggleProviderEnabled,
                onMovePriority = onMovePriority
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
