package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.repository.BatchDeleteResult
import com.example.model.AppIcon
import com.example.model.Song
import com.example.ui.icons.AppVectorIcon

/**
 * Diálogo de confirmación explícita para eliminar físicamente archivos de audio del dispositivo.
 * Muestra nombre y ruta de cada archivo, advertencia clara ("Esta acción no se puede deshacer")
 * y la opción de eliminar también los archivos `.lrc` acompañantes cuando existan.
 */
@Composable
fun DeleteAudioFilesConfirmationDialog(
    songs: List<Song>,
    contextTitle: String? = null,
    onConfirm: (deleteCompanionLrc: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    if (songs.isEmpty()) return

    val distinctSongs = remember(songs) { songs.distinctBy { it.uri } }
    val lrcCount = remember(distinctSongs) { distinctSongs.count { !it.lrcUri.isNullOrBlank() } }
    var deleteCompanionLrc by remember(distinctSongs) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = AppIcon.WARNING,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                size = 28.dp
            )
        },
        title = {
            val heading = when {
                !contextTitle.isNullOrBlank() -> "Eliminar archivos: $contextTitle"
                distinctSongs.size == 1 -> "Eliminar archivo del dispositivo"
                else -> "Eliminar ${distinctSongs.size} archivos del dispositivo"
            }
            Text(
                text = heading,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Esta acción no se puede deshacer. Los archivos seleccionados se borrarán físicamente del almacenamiento y se quitarán de las playlists, historial y cola de reproducción.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                if (distinctSongs.size == 1) {
                    val song = distinctSongs.first()
                    FilePathTargetCard(song = song)
                } else {
                    Text(
                        text = "Archivos a eliminar (${distinctSongs.size}):",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                    ) {
                        items(distinctSongs, key = { it.uri }, contentType = { "delete_target_song" }) { song ->
                            FilePathTargetCard(song = song)
                        }
                    }
                }

                if (lrcCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { deleteCompanionLrc = !deleteCompanionLrc }
                            .padding(vertical = 4.dp)
                            .testTag("delete_lrc_option_row")
                    ) {
                        Checkbox(
                            checked = deleteCompanionLrc,
                            onCheckedChange = { deleteCompanionLrc = it },
                            modifier = Modifier.testTag("delete_lrc_checkbox")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Eliminar también letra (.lrc)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "$lrcCount archivo(s) .lrc vinculado(s) detectado(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(deleteCompanionLrc) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_delete_files_button")
            ) {
                AppVectorIcon(AppIcon.DELETE, null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (distinctSongs.size == 1) "Eliminar archivo" else "Eliminar (${distinctSongs.size})")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_delete_files_button")
            ) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
private fun FilePathTargetCard(song: Song) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = song.fileName.ifBlank { song.title },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val pathLabel = song.folderPath.ifBlank { song.uri }
            Text(
                text = "Ruta: $pathLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Reporte por canción al finalizar "Eliminar archivo", con manejo de errores SAF y opción
 * directa de "Quitar de la app" cuando el proveedor de almacenamiento no permite borrar.
 */
@Composable
fun BatchDeleteResultDialog(
    result: BatchDeleteResult,
    onHideFailed: ((List<Song>) -> Unit)?,
    onDismiss: () -> Unit
) {
    val failedForHide = result.failedSongsForHideFallback
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = if (result.failedCount > 0) AppIcon.WARNING else AppIcon.CHECK_CIRCLE,
                contentDescription = null,
                tint = if (result.failedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                size = 28.dp
            )
        },
        title = {
            Text(
                text = when {
                    result.failedCount == 0 && result.deletedCount == 1 -> "Archivo eliminado"
                    result.failedCount == 0 -> "${result.deletedCount} archivos eliminados"
                    result.deletedCount == 0 -> "No se pudo eliminar"
                    else -> "Resultado de eliminación"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Eliminados: ${result.deletedCount} • Con error: ${result.failedCount}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    items(result.results, key = { it.uri }, contentType = { "delete_result_row" }) { item ->
                        Surface(
                            color = if (item.deleted) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                AppVectorIcon(
                                    icon = if (item.deleted) AppIcon.CHECK_CIRCLE else AppIcon.WARNING,
                                    contentDescription = if (item.deleted) "Eliminado" else "Error",
                                    tint = if (item.deleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    size = 18.dp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.fileName.ifBlank { item.song.title },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.folderPath.ifBlank { item.uri },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.deleted) {
                                        val extra = if (item.lrcDeleted) " (y su .lrc)" else ""
                                        Text(
                                            text = "Borrado del dispositivo$extra",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Text(
                                            text = item.errorReason ?: "Error de permisos SAF",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (failedForHide.isNotEmpty() && onHideFailed != null) {
                    HorizontalDivider()
                    Text(
                        text = "Si Android o la carpeta SAF impiden borrar físicamente ${failedForHide.size} pista(s), puedes ocultarlas de la app sin tocar los archivos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = { onHideFailed(failedForHide) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fallback_hide_failed_button")
                    ) {
                        AppVectorIcon(AppIcon.VISIBILITY_OFF, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Quitar de la app (${failedForHide.size})")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_delete_result_button")
            ) {
                Text("Aceptar")
            }
        }
    )
}
