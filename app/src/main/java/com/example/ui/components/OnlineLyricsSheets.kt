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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.example.data.db.SavedLyricsEntity
import com.example.data.repository.BulkLyricsProgress
import com.example.data.repository.LrclibLyricsCandidate
import com.example.model.AppIcon
import com.example.model.LyricsQualityType
import com.example.model.OnlineLyricsMode
import com.example.model.Song
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.theme.ZephyrModalBottomSheet
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Hoja modal para buscar letras manualmente en LRCLIB (`https://lrclib.net/api`),
 * con respeto estricto al consentimiento offline por defecto.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnlineLyricsSearchSheet(
    song: Song,
    onlineSearchEnabled: Boolean,
    results: List<LrclibLyricsCandidate>,
    isSearching: Boolean,
    errorMessage: String?,
    onSearch: (title: String, artist: String, album: String) -> Unit,
    onEnableAndSearch: (title: String, artist: String, album: String) -> Unit,
    onApplyCandidate: (candidate: LrclibLyricsCandidate, saveLrcBesideSong: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var titleQuery by remember(song.id) { mutableStateOf(song.title) }
    var artistQuery by remember(song.id) { mutableStateOf(song.artist) }
    var albumQuery by remember(song.id) {
        mutableStateOf(
            if (song.album.equals("Álbum desconocido", ignoreCase = true)) "" else song.album
        )
    }

    ZephyrModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        text = "Buscar letra en LRCLIB",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Base comunitaria abierta • Guarda localmente en Room o como .lrc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cerrar búsqueda de letras")
                }
            }

            if (!onlineSearchEnabled) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lrclib_consent_banner")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.CLOUD_OFF,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Modo 100% offline activo",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Text(
                            text = "La búsqueda en internet está desactivada por defecto. Actívala para consultar LRCLIB bajo demanda sin enviar telemetría.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Button(
                            onClick = { onEnableAndSearch(titleQuery, artistQuery, albumQuery) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lrclib_enable_and_search_button")
                        ) {
                            AppVectorIcon(AppIcon.CLOUD_DOWNLOAD, null, size = 18.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Activar búsqueda y buscar ahora")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = titleQuery,
                onValueChange = { titleQuery = it },
                label = { Text("Título de la canción") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = artistQuery,
                    onValueChange = { artistQuery = it },
                    label = { Text("Artista") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = albumQuery,
                    onValueChange = { albumQuery = it },
                    label = { Text("Álbum (opcional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (onlineSearchEnabled) {
                Button(
                    onClick = { onSearch(titleQuery, artistQuery, albumQuery) },
                    enabled = !isSearching && (titleQuery.isNotBlank() || artistQuery.isNotBlank()),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lrclib_search_submit_button")
                ) {
                    AppVectorIcon(AppIcon.SEARCH, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isSearching) "Buscando en LRCLIB..." else "Buscar en LRCLIB")
                }
            }

            if (isSearching) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThinkingOrb(
                        state = OrbState.SEARCHING,
                        size = 24.dp,
                        active = true
                    )
                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 340.dp)
            ) {
                items(
                    items = results,
                    key = { "${it.providerId}_${it.id}_${it.trackName}_${it.durationSeconds}" },
                    contentType = { "online_lyrics_candidate" }
                ) { candidate ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = candidate.trackName.ifBlank { song.title },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                AudioQualityBadge(
                                    text = candidate.qualityType.badgeLabel,
                                    isHiRes = candidate.qualityType == LyricsQualityType.WORD_BY_WORD
                                )
                            }
                            Text(
                                text = buildString {
                                    append(candidate.artistName.ifBlank { song.artist })
                                    if (candidate.albumName.isNotBlank()) append(" • ${candidate.albumName}")
                                    if (candidate.durationSeconds > 0) {
                                        append(" • ${formatDurationMs(candidate.durationSeconds * 1000L)}")
                                        if (song.durationMs > 0L) {
                                            val songSec = (song.durationMs / 1000.0).roundToInt()
                                            val diff = abs(candidate.durationSeconds - songSec)
                                            if (diff <= 3) append(" (±${diff}s)")
                                        }
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                AudioQualityBadge(
                                    text = candidate.providerName,
                                    isHiRes = false
                                )
                                AudioQualityBadge(
                                    text = candidate.qualityType.description,
                                    isHiRes = candidate.isSynced
                                )
                                if (candidate.hasTranslation) {
                                    AudioQualityBadge(text = "Bilingüe", isHiRes = true)
                                }
                            }
                            val snippet = candidate.previewSnippet.ifBlank {
                                candidate.bestRawText
                                    .lineSequence()
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .take(2)
                                    .joinToString(" / ")
                            }
                            if (snippet.isNotEmpty()) {
                                Text(
                                    text = snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        onApplyCandidate(candidate, false)
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Aplicar")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onApplyCandidate(candidate, true)
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    AppVectorIcon(AppIcon.SAVE, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Guardar .lrc")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Administrador de letras guardadas en Room + descarga masiva para biblioteca desde LRCLIB.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SavedLyricsManagerSheet(
    savedLyrics: List<SavedLyricsEntity>,
    bulkProgress: BulkLyricsProgress,
    onlineSearchEnabled: Boolean,
    onToggleOnlineSearch: (Boolean) -> Unit,
    onStartBulkDownload: () -> Unit,
    onCancelBulkDownload: () -> Unit,
    onUpdateLyrics: (SavedLyricsEntity, String) -> Unit,
    onExportBesideSong: (SavedLyricsEntity) -> Unit,
    onDeleteLyrics: (String) -> Unit,
    onDismiss: () -> Unit,
    onlineLyricsMode: OnlineLyricsMode = OnlineLyricsMode.MANUAL,
    wifiOnly: Boolean = false,
    autoLyricsAllowed: Boolean = true,
    pendingJobsCount: Int = 0,
    onChangeOnlineMode: ((OnlineLyricsMode) -> Unit)? = null,
    onToggleWifiOnly: ((Boolean) -> Unit)? = null,
    onStartBulkUpgrade: (() -> Unit)? = null,
    onRevertToOriginal: ((SavedLyricsEntity) -> Unit)? = null,
    isBatchImportingLyrics: Boolean = false,
    onImportBatchLyrics: (() -> Unit)? = null,
    onOpenProviders: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filterQuery by remember { mutableStateOf("") }
    var editingEntry by remember { mutableStateOf<SavedLyricsEntity?>(null) }

    val filtered = remember(savedLyrics, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) savedLyrics
        else savedLyrics.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q)
        }
    }

    ZephyrModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        text = "Letras guardadas (${savedLyrics.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Caché offline en Room y exportación a archivos .lrc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cerrar administrador de letras")
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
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
                            Text(
                                text = "Buscar letras en internet (LRCLIB)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (pendingJobsCount > 0) {
                                    "$pendingJobsCount pendiente(s) esperando conexión"
                                } else {
                                    "Opcional y desactivado por defecto"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = onlineSearchEnabled,
                            onCheckedChange = onToggleOnlineSearch
                        )
                    }

                    if (onChangeOnlineMode != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OnlineLyricsMode.entries.forEach { mode ->
                                val enabled = !mode.allowsBackgroundAuto || autoLyricsAllowed
                                FilterChip(
                                    selected = onlineLyricsMode == mode,
                                    enabled = enabled,
                                    onClick = { onChangeOnlineMode(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }

                    if (onToggleWifiOnly != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Solo usar Wi-Fi para letras online",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = wifiOnly,
                                onCheckedChange = onToggleWifiOnly
                            )
                        }
                    }

                    if (bulkProgress.isRunning) {
                        OutlinedButton(
                            onClick = onCancelBulkDownload,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cancelar proceso (${bulkProgress.processed}/${bulkProgress.total})")
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onStartBulkDownload,
                                enabled = onlineSearchEnabled,
                                modifier = Modifier.weight(1f)
                            ) {
                                AppVectorIcon(AppIcon.CLOUD_DOWNLOAD, null, size = 18.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Descargar faltantes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (onStartBulkUpgrade != null) {
                                FilledTonalButton(
                                    onClick = onStartBulkUpgrade,
                                    enabled = onlineSearchEnabled && autoLyricsAllowed,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sheet_bulk_upgrade_lyrics_button")
                                ) {
                                    AppVectorIcon(AppIcon.AUTO_AWESOME, null, size = 18.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Mejorar todas", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    if (onImportBatchLyrics != null || onOpenProviders != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (onImportBatchLyrics != null) {
                                OutlinedButton(
                                    onClick = onImportBatchLyrics,
                                    enabled = !isBatchImportingLyrics,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sheet_import_batch_lyrics_button")
                                ) {
                                    AppVectorIcon(AppIcon.UPLOAD_FILE, null, size = 18.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isBatchImportingLyrics) "Importando..." else "Importar varias",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (onOpenProviders != null) {
                                OutlinedButton(
                                    onClick = onOpenProviders,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sheet_open_lyrics_providers_button")
                                ) {
                                    AppVectorIcon(AppIcon.PUBLIC, null, size = 18.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Proveedores", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    if (isBatchImportingLyrics) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ThinkingOrb(
                                state = OrbState.SHAPING,
                                size = 24.dp,
                                active = true
                            )
                            LinearProgressIndicator(modifier = Modifier.weight(1f))
                        }
                    }

                    if (bulkProgress.isRunning || bulkProgress.finished) {
                        val frac = if (bulkProgress.total > 0) {
                            (bulkProgress.processed.toFloat() / bulkProgress.total.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        if (bulkProgress.isRunning) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ThinkingOrb(
                                    state = OrbState.SHAPING,
                                    size = 24.dp,
                                    progress = frac,
                                    active = true
                                )
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (bulkProgress.statusMessage.isNotBlank()) {
                            Text(
                                text = bulkProgress.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("Filtrar letras guardadas...") },
                leadingIcon = { AppVectorIcon(AppIcon.SEARCH, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (filtered.isEmpty()) {
                Text(
                    text = "No hay letras guardadas en Room todavía.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 320.dp)
                ) {
                    items(filtered, key = { it.songUri }, contentType = { "saved_lyrics_card" }) { entry ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            ),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.title.ifBlank { "Sin título" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = entry.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (entry.previousRawLrc.isNotBlank() && onRevertToOriginal != null) {
                                        IconButton(onClick = { onRevertToOriginal(entry) }) {
                                            AppVectorIcon(AppIcon.RESTORE, contentDescription = "Volver a versión original")
                                        }
                                    }
                                    IconButton(onClick = { editingEntry = entry }) {
                                        AppVectorIcon(AppIcon.EDIT, contentDescription = "Editar letra")
                                    }
                                    IconButton(onClick = { onExportBesideSong(entry) }) {
                                        AppVectorIcon(AppIcon.SAVE, contentDescription = "Guardar .lrc junto a canción")
                                    }
                                    IconButton(onClick = { onDeleteLyrics(entry.songUri) }) {
                                        AppVectorIcon(AppIcon.DELETE, contentDescription = "Eliminar letra")
                                    }
                                }
                                val entryQuality = LyricsQualityType.fromRank(entry.qualityRank)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AudioQualityBadge(
                                        text = entryQuality.badgeLabel,
                                        isHiRes = entryQuality == LyricsQualityType.WORD_BY_WORD
                                    )
                                    AudioQualityBadge(
                                        text = formatLyricsSourceName(entry.source),
                                        isHiRes = entry.isSynced
                                    )
                                    if (entry.hasTranslation) AudioQualityBadge(text = "Bilingüe", isHiRes = true)
                                    if (entry.previousRawLrc.isNotBlank()) {
                                        AudioQualityBadge(text = "Original guardada", isHiRes = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingEntry?.let { entry ->
        var rawText by remember(entry.songUri) { mutableStateOf(entry.rawLrc) }
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = { Text("Editar letra: ${entry.title}") },
            text = {
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (rawText.isNotBlank()) {
                        onUpdateLyrics(entry, rawText)
                    }
                    editingEntry = null
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { editingEntry = null }) { Text("Cancelar") }
            }
        )
    }
}
