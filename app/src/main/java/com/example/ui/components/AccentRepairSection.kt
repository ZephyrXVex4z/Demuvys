package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppIcon
import com.example.model.TagTextIssueReport
import com.example.text.Id3WriteVersion
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.viewmodel.LibraryViewModel

/**
 * Estado y controles para la pestaña "Acentos" dentro de Herramientas Offline.
 * Permite revisar mojibake / caracteres sospechosos, aplicar arreglos solo en la app
 * (con Deshacer persistente) o reescribir las etiquetas del archivo previa confirmación.
 */
@Composable
fun rememberAccentRepairState(libraryViewModel: LibraryViewModel): AccentRepairUiState {
    val reports by libraryViewModel.encodingIssues.collectAsStateWithLifecycle()
    val appliedFixCount by libraryViewModel.appliedTagFixCount.collectAsStateWithLifecycle()
    val isScanning by libraryViewModel.isScanningEncoding.collectAsStateWithLifecycle()
    val isRewriting by libraryViewModel.isRewritingTags.collectAsStateWithLifecycle()
    val progress by libraryViewModel.tagRewriteProgress.collectAsStateWithLifecycle()
    val summary by libraryViewModel.tagRewriteSummary.collectAsStateWithLifecycle()
    val reviewPending by libraryViewModel.tagTextReviewPending.collectAsStateWithLifecycle()
    val id3Version by libraryViewModel.id3WriteVersion.collectAsStateWithLifecycle()

    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showRewriteConfirm by remember { mutableStateOf(false) }
    var createBackup by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        if (reports.isEmpty() && !isScanning) {
            libraryViewModel.scanEncodingIssues()
        }
    }

    LaunchedEffect(reports) {
        val validIds = reports.map { it.song.id }.toSet()
        selectedIds = selectedIds.intersect(validIds)
    }

    return AccentRepairUiState(
        reports = reports,
        appliedFixCount = appliedFixCount,
        isScanning = isScanning,
        isRewriting = isRewriting,
        progress = progress,
        summary = summary,
        reviewPending = reviewPending,
        id3Version = id3Version,
        selectedIds = selectedIds,
        onToggleSelect = { songId ->
            selectedIds = if (songId in selectedIds) selectedIds - songId else selectedIds + songId
        },
        onSelectAllToggle = {
            val recoverableIds = reports.filter { it.hasRecoverable }.map { it.song.id }.toSet()
            selectedIds = if (selectedIds.size == recoverableIds.size && recoverableIds.isNotEmpty()) {
                emptySet()
            } else {
                recoverableIds
            }
        },
        showRewriteConfirm = showRewriteConfirm,
        onOpenRewriteConfirm = { showRewriteConfirm = true },
        onDismissRewriteConfirm = { showRewriteConfirm = false },
        createBackup = createBackup,
        onCreateBackupChange = { createBackup = it },
        onScan = { libraryViewModel.scanEncodingIssues() },
        onReanalyze = { libraryViewModel.reanalyzeLibraryTagsForEncoding() },
        onApplyAppOnly = {
            val chosen = reports.filter { it.song.id in selectedIds }
            libraryViewModel.applyAppOnlyTagFixes(chosen)
        },
        onUndoAppOnly = { libraryViewModel.undoAppOnlyTagFixes() },
        onConfirmRewriteFiles = {
            showRewriteConfirm = false
            val chosen = reports.filter { it.song.id in selectedIds }
            libraryViewModel.rewriteSelectedTagFiles(chosen, createBackup = createBackup)
        }
    )
}

data class AccentRepairUiState(
    val reports: List<TagTextIssueReport>,
    val appliedFixCount: Int,
    val isScanning: Boolean,
    val isRewriting: Boolean,
    val progress: Pair<Int, Int>?,
    val summary: com.example.model.TagRewriteSummary?,
    val reviewPending: Boolean,
    val id3Version: Id3WriteVersion,
    val selectedIds: Set<Long>,
    val onToggleSelect: (Long) -> Unit,
    val onSelectAllToggle: () -> Unit,
    val showRewriteConfirm: Boolean,
    val onOpenRewriteConfirm: () -> Unit,
    val onDismissRewriteConfirm: () -> Unit,
    val createBackup: Boolean,
    val onCreateBackupChange: (Boolean) -> Unit,
    val onScan: () -> Unit,
    val onReanalyze: () -> Unit,
    val onApplyAppOnly: () -> Unit,
    val onUndoAppOnly: () -> Unit,
    val onConfirmRewriteFiles: () -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.accentRepairItems(state: AccentRepairUiState) {
    if (state.reviewPending) {
        item(key = "accent_review_banner") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Text(
                        text = "Revisión recomendada tras actualización",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "Puedes reanalizar las etiquetas en segundo plano con el nuevo decodificador respetando tus arreglos previos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Button(
                        onClick = state.onReanalyze,
                        enabled = !state.isRewriting && !state.isScanning,
                        modifier = Modifier.testTag("tag_fix_reanalyze_button")
                    ) {
                        AppVectorIcon(AppIcon.REFRESH, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reanalizar etiquetas")
                    }
                }
            }
        }
    }

    if (state.isScanning || state.isRewriting) {
        item(key = "accent_progress_card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    ThinkingOrb(
                        state = if (state.isRewriting) OrbState.SHAPING else OrbState.SOLVING,
                        size = 28.dp,
                        active = true
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.isRewriting) {
                                "Reescribiendo etiquetas con validación…"
                            } else {
                                "Buscando acentos mal codificados…"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        state.progress?.let { (cur, total) ->
                            Text(
                                text = "$cur / $total pistas procesadas",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    state.summary?.let { sum ->
        item(key = "accent_summary_card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Text(
                        text = "Resultado: ${sum.repairedCount} reparadas • ${sum.unchangedCount} sin cambios • ${sum.failedCount} fallidas",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sum.failedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    sum.details.take(3).forEach { msg ->
                        Text(
                            text = "• $msg",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    item(key = "accent_actions_bar") {
        val recoverableCount = state.reports.count { it.hasRecoverable }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = state.onScan,
                enabled = !state.isScanning && !state.isRewriting,
                modifier = Modifier.testTag("tag_fix_scan_button")
            ) {
                AppVectorIcon(AppIcon.REFRESH, null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Escanear")
            }

            if (recoverableCount > 0) {
                OutlinedButton(
                    onClick = state.onSelectAllToggle,
                    enabled = !state.isRewriting,
                    modifier = Modifier.testTag("tag_fix_select_all_button")
                ) {
                    Text(
                        if (state.selectedIds.size == recoverableCount) "Quitar selección"
                        else "Seleccionar todo ($recoverableCount)"
                    )
                }
            }

            if (state.appliedFixCount > 0) {
                OutlinedButton(
                    onClick = state.onUndoAppOnly,
                    enabled = !state.isRewriting,
                    modifier = Modifier.testTag("tag_fix_undo_button")
                ) {
                    Text("Deshacer (${state.appliedFixCount})")
                }
            }
        }
    }

    if (state.selectedIds.isNotEmpty()) {
        item(key = "accent_apply_buttons") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = state.onApplyAppOnly,
                    enabled = !state.isRewriting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tag_fix_apply_app_button")
                ) {
                    Text("Arreglar solo en la app (${state.selectedIds.size})")
                }
                OutlinedButton(
                    onClick = state.onOpenRewriteConfirm,
                    enabled = !state.isRewriting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tag_fix_rewrite_files_button")
                ) {
                    AppVectorIcon(AppIcon.WARNING, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reescribir etiquetas del archivo (${state.selectedIds.size})")
                }
            }
        }
    }

    if (state.reports.isEmpty() && !state.isScanning) {
        item(key = "accent_empty") {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Sin etiquetas sospechosas detectadas. Todos los acentos se ven correctos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    } else {
        items(state.reports, key = { "accent_${it.song.id}" }) { report ->
            val checked = report.song.id in state.selectedIds
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (checked) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                ) {
                    Checkbox(
                        checked = checked,
                        enabled = report.hasRecoverable && !state.isRewriting,
                        onCheckedChange = { state.onToggleSelect(report.song.id) }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = report.song.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = report.song.fileName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        report.issues.forEach { issue ->
                            Surface(
                                color = if (issue.isRecoverable) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                                    Text(
                                        text = if (issue.isRecoverable) {
                                            "${issue.fieldLabel}: ${issue.before}  →  ${issue.after}"
                                        } else {
                                            "${issue.fieldLabel}: ${issue.before} (no recuperable)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (issue.isRecoverable) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccentRewriteConfirmDialog(state: AccentRepairUiState) {
    if (!state.showRewriteConfirm) return
    AlertDialog(
        onDismissRequest = state.onDismissRewriteConfirm,
        icon = {
            AppVectorIcon(
                AppIcon.WARNING,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Reescribir etiquetas del archivo",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Se actualizarán ${state.selectedIds.size} archivos en almacenamiento. " +
                        "MP3 se escribirá en ${state.id3Version.label}; FLAC/M4A en UTF-8. " +
                        "Cada archivo se valida antes de reemplazar el original.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.createBackup,
                        onCheckedChange = state.onCreateBackupChange
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Crear copia de respaldo (.bak) antes de modificar",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = state.onConfirmRewriteFiles,
                modifier = Modifier.testTag("tag_fix_rewrite_confirm_button")
            ) {
                Text("Confirmar y reescribir")
            }
        },
        dismissButton = {
            TextButton(onClick = state.onDismissRewriteConfirm) {
                Text("Cancelar")
            }
        }
    )
}
