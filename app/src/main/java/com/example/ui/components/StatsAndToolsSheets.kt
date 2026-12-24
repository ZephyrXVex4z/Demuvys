package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.experience.CapabilityIds
import com.example.model.AppIcon
import com.example.model.RatingKeyHelper
import com.example.model.SmartField
import com.example.model.SmartOperator
import com.example.model.SmartPlaylist
import com.example.model.SmartRule
import com.example.model.SmartSortBy
import com.example.model.Song
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.ui.viewmodel.LibraryViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hoja de Estadísticas e Historial de reproducción:
 * - Tiempo total escuchado, conteo de pistas reproducidas
 * - Reproducidas recientemente
 * - Más escuchados (Canciones, Artistas, Álbumes)
 * - Historial cronológico completo
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StatsAndHistorySheet(
    libraryViewModel: LibraryViewModel,
    onDismiss: () -> Unit
) {
    val stats by libraryViewModel.listeningStats.collectAsStateWithLifecycle()
    val recentSongs by libraryViewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val topSongs by libraryViewModel.topSongs.collectAsStateWithLifecycle()
    val topArtists by libraryViewModel.topArtists.collectAsStateWithLifecycle()
    val topAlbums by libraryViewModel.topAlbums.collectAsStateWithLifecycle()
    val history by libraryViewModel.recentHistory.collectAsStateWithLifecycle()
    val scrobbleCount by libraryViewModel.scrobbleCount.collectAsStateWithLifecycle()
    val recentScrobbles by libraryViewModel.recentScrobbles.collectAsStateWithLifecycle()
    val ratingStats by libraryViewModel.ratingStats.collectAsStateWithLifecycle()
    val canRatingsAdvanced = LocalCapabilities.current.isEnabled(CapabilityIds.RATINGS_ADVANCED)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportScrobbleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val content = libraryViewModel.exportScrobblerLogContent()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(content.toByteArray(Charsets.UTF_8))
                            out.flush()
                        } ?: false
                    }.isSuccess
                }
                libraryViewModel.emitStatus(
                    if (ok) "Exportado .scrobbler.log ($scrobbleCount scrobbles)."
                    else "No se pudo exportar .scrobbler.log."
                )
            }
        }
    }

    var selectedSection by remember { mutableIntStateOf(0) }
    val dateFmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    ZephyrModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                AppVectorIcon(AppIcon.QUERY_STATS, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Historial y Estadísticas",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            // Tarjetas resumen de tiempo y reproducciones
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                StatHighlightCard(
                    label = "Tiempo total",
                    value = formatStatsDuration(stats.totalListenedMs),
                    modifier = Modifier.weight(1f)
                )
                StatHighlightCard(
                    label = "Reproducciones",
                    value = "${stats.totalPlays}",
                    modifier = Modifier.weight(1f)
                )
                StatHighlightCard(
                    label = "Escuchadas",
                    value = "${stats.playedUniqueSongs}/${stats.totalSongs}",
                    modifier = Modifier.weight(1f)
                )
            }

            val sectionTabs = buildList {
                add(0 to "Resumen y Top")
                add(1 to "Top Canciones")
                if (canRatingsAdvanced) {
                    add(4 to "Calificaciones (${ratingStats.ratedCount})")
                }
                add(2 to "Historial (${history.size})")
                add(3 to "Scrobbles ($scrobbleCount)")
            }
            if (!canRatingsAdvanced && selectedSection == 4) {
                selectedSection = 0
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sectionTabs.forEach { (sectionId, label) ->
                    FilterChip(
                        selected = selectedSection == sectionId,
                        onClick = { selectedSection = sectionId },
                        label = { Text(label) }
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 430.dp)
            ) {
                when (selectedSection) {
                    0 -> {
                        if (recentSongs.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Reproducidas recientemente",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            itemsIndexed(
                                items = recentSongs.take(8),
                                key = { _, s -> "rec_${s.id}" },
                                contentType = { _, _ -> "compact_song_row" }
                            ) { idx, song ->
                                CompactPlayableRow(
                                    title = song.title,
                                    subtitle = "${song.displayArtist()} • ${song.playCount} rep.",
                                    uri = song.uri,
                                    onClick = { libraryViewModel.playSongFromList(recentSongs, idx) }
                                )
                            }
                        }

                        if (topArtists.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Artistas más escuchados",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(topArtists.take(8), key = { "art_${it.artistName}" }, contentType = { "top_artist_card" }) { artist ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    ) {
                                        AppVectorIcon(AppIcon.ARTIST, null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(artist.artistName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${artist.trackCount} pistas • ${formatStatsDuration(artist.totalListenedMs)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        AudioQualityBadge(text = "${artist.totalPlays} rep.", isHiRes = true)
                                    }
                                }
                            }
                        }

                        if (topAlbums.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Álbumes más escuchados",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(topAlbums.take(8), key = { "alb_${it.albumName}" }, contentType = { "top_album_card" }) { album ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    ) {
                                        AppVectorIcon(AppIcon.ALBUM, null, tint = MaterialTheme.colorScheme.secondary)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(album.albumName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${album.albumArtist} • ${formatStatsDuration(album.totalListenedMs)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        AudioQualityBadge(text = "${album.totalPlays} rep.", isHiRes = false)
                                    }
                                }
                            }
                        }

                        if (recentSongs.isEmpty() && topArtists.isEmpty()) {
                            item {
                                Text(
                                    text = "Reproduce tus canciones para generar historial y estadísticas en tiempo real.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        }
                    }

                    1 -> {
                        if (topSongs.isEmpty()) {
                            item {
                                Text(
                                    text = "Aún no hay canciones reproducidas.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = topSongs,
                                key = { _, s -> "top_${s.id}" },
                                contentType = { _, _ -> "compact_song_row" }
                            ) { idx, song ->
                                CompactPlayableRow(
                                    title = "${idx + 1}. ${song.title}",
                                    subtitle = "${song.displayArtist()} • ${song.playCount} rep. (${formatStatsDuration(song.totalPlayedMs)})",
                                    uri = song.uri,
                                    onClick = { libraryViewModel.playSongFromList(topSongs, idx) }
                                )
                            }
                        }
                    }

                    2 -> {
                        if (history.isNotEmpty()) {
                            item {
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    TextButton(onClick = { libraryViewModel.clearHistory() }) {
                                        AppVectorIcon(AppIcon.DELETE, null, size = 18.dp)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Limpiar historial")
                                    }
                                }
                            }
                            items(history, key = { it.historyId }, contentType = { "history_row" }) { entry ->
                                val stamp = dateFmt.format(Date(entry.playedAt))
                                val extra = if (entry.listenedMs > 1000L) " • ${formatStatsDuration(entry.listenedMs)}" else ""
                                CompactPlayableRow(
                                    title = entry.song.title,
                                    subtitle = "${entry.song.displayArtist()} • $stamp$extra",
                                    uri = entry.song.uri,
                                    onClick = { libraryViewModel.playSongSoloOrWithLibrary(entry.song) }
                                )
                            }
                        } else {
                            item {
                                Text(
                                    text = "El historial cronológico está vacío.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        }
                    }

                    3 -> {
                        item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = { exportScrobbleLauncher.launch(".scrobbler.log") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("stats_export_scrobble_button")
                                ) {
                                    AppVectorIcon(AppIcon.DOWNLOAD, null, size = 18.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Exportar .scrobbler.log")
                                }
                                if (recentScrobbles.isNotEmpty()) {
                                    TextButton(onClick = { libraryViewModel.clearScrobbles() }) {
                                        AppVectorIcon(AppIcon.DELETE, null, size = 18.dp)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Limpiar")
                                    }
                                }
                            }
                        }
                        if (recentScrobbles.isEmpty()) {
                            item {
                                Text(
                                    text = "Aún no hay scrobbles válidos guardados (≥30s y 50% de reproducción).",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 20.dp)
                                )
                            }
                        } else {
                            items(recentScrobbles, key = { "scr_${it.id}" }, contentType = { "scrobble_card" }) { sc ->
                                val stamp = dateFmt.format(Date(sc.playedAtEpochSec * 1000L))
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp)
                                    ) {
                                        Text(
                                            text = sc.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${sc.artist}${if (sc.album.isNotBlank()) " — ${sc.album}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$stamp • ${sc.durationSeconds}s • ${sc.rating}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    4 -> {
                        item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                StatHighlightCard(
                                    label = "Calificadas",
                                    value = "${ratingStats.ratedCount}",
                                    modifier = Modifier.weight(1f)
                                )
                                StatHighlightCard(
                                    label = "Sin calificar",
                                    value = "${ratingStats.unratedCount}",
                                    modifier = Modifier.weight(1f)
                                )
                                StatHighlightCard(
                                    label = "Media global",
                                    value = if (ratingStats.ratedCount > 0) {
                                        "${String.format(Locale.US, "%.1f", ratingStats.averageRating)} ★"
                                    } else "—",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        item {
                            Text(
                                text = "Distribución por estrellas",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        item {
                            val totalRated = ratingStats.ratedCount.coerceAtLeast(1)
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                                ) {
                                    for (star in 5 downTo 1) {
                                        val bucketCount = ratingStats.starBuckets[star] ?: 0
                                        val frac = (bucketCount.toFloat() / totalRated.toFloat()).coerceIn(0f, 1f)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "$star ★",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.width(34.dp)
                                            )
                                            LinearProgressIndicator(
                                                progress = { if (ratingStats.ratedCount > 0) frac else 0f },
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "$bucketCount",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.width(28.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Mejor calificadas",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (ratingStats.topRatedSongs.isEmpty()) {
                            item {
                                Text(
                                    text = "Toca las estrellas en cualquier canción para ver tu ranking y distribución local.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                )
                            }
                        } else {
                            val topSongsList = ratingStats.topRatedSongs.map { it.first }
                            itemsIndexed(
                                items = ratingStats.topRatedSongs,
                                key = { _, pair -> "rated_${pair.first.id}_${pair.second.stableKey}" },
                                contentType = { _, _ -> "rated_song_row" }
                            ) { idx, (song, ratingEntry) ->
                                CompactPlayableRow(
                                    title = "${idx + 1}. ${song.title}",
                                    subtitle = "${song.artist} • ${RatingKeyHelper.formatStars(ratingEntry.rating)} ★",
                                    uri = song.uri,
                                    onClick = { libraryViewModel.playSongFromList(topSongsList, idx) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hoja de Herramientas Offline:
 * - Distribución de calidad y formatos
 * - Duplicados exactos por hash SHA-256
 * - Álbumes incompletos
 * - Metadatos faltantes (con acceso directo al editor)
 * - Archivos dañados o inaccesibles (con limpieza en Room)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryToolsSheet(
    libraryViewModel: LibraryViewModel,
    onEditSongMetadata: (Song) -> Unit,
    onDismiss: () -> Unit
) {
    val summary by libraryViewModel.healthSummary.collectAsStateWithLifecycle()
    val isAnalyzing by libraryViewModel.isAnalyzingHealth.collectAsStateWithLifecycle()
    val epSuggestions by libraryViewModel.epSuggestions.collectAsStateWithLifecycle()
    val epSettings by libraryViewModel.epSettings.collectAsStateWithLifecycle()
    val accentState = rememberAccentRepairState(libraryViewModel)
    var selectedToolTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        if (summary.lastAnalyzedAt == 0L && !isAnalyzing) {
            libraryViewModel.runHealthCheck()
        }
    }

    ZephyrModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Herramientas Offline",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { libraryViewModel.runHealthCheck() },
                    enabled = !isAnalyzing
                ) {
                    if (isAnalyzing) {
                        ThinkingOrb(
                            state = OrbState.SOLVING,
                            size = 18.dp,
                            active = true
                        )
                    } else {
                        AppVectorIcon(AppIcon.REFRESH, null, size = 18.dp)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Analizar")
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val tabs = listOf(
                    "Calidad (${summary.quality.totalSongs})",
                    "Duplicados (${summary.duplicateGroups.size})",
                    "Álbumes (${summary.incompleteAlbums.size})",
                    "Metadatos (${summary.missingMetadata.size})",
                    "Dañados (${summary.brokenFiles.size})",
                    "Acentos (${accentState.reports.size})",
                    "Sugerencias EP (${epSuggestions.size})"
                )
                tabs.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = selectedToolTab == idx,
                        onClick = { selectedToolTab = idx },
                        label = { Text(label) },
                        modifier = when (idx) {
                            5 -> Modifier.testTag("tools_tab_accents")
                            6 -> Modifier.testTag("tools_tab_ep_suggestions")
                            else -> Modifier
                        }
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 440.dp)
            ) {
                when (selectedToolTab) {
                    0 -> {
                        val q = summary.quality
                        item {
                            Text(
                                text = "Total indexado: ${q.totalSongs} pistas (${formatFileBytes(q.totalSizeBytes)})",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (q.tiers.isNotEmpty()) {
                            item {
                                Text("Niveles de fidelidad", style = MaterialTheme.typography.titleSmall)
                            }
                            items(q.tiers, key = { "tier_${it.label}" }, contentType = { "quality_tier_card" }) { tier ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            Text(tier.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                            Text("${tier.count} (${String.format("%.1f%%", tier.percentage)})", style = MaterialTheme.typography.labelMedium)
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            progress = { (tier.percentage / 100f).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                        if (q.formats.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Formatos", style = MaterialTheme.typography.titleSmall)
                            }
                            items(q.formats, key = { "fmt_${it.format}" }, contentType = { "quality_format_card" }) { fmt ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    ) {
                                        AppVectorIcon(AppIcon.EQUALIZER, null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(fmt.format, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${fmt.count} pistas • ${formatFileBytes(fmt.totalSizeBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text("${String.format("%.1f%%", fmt.percentage)}", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        if (summary.duplicateGroups.isEmpty()) {
                            item {
                                ToolEmptyMessage("No se encontraron archivos idénticos por hash SHA-256.")
                            }
                        } else {
                            items(summary.duplicateGroups, key = { it.hash }, contentType = { "duplicate_group_card" }) { grp ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            AppVectorIcon(AppIcon.COPY, null, tint = MaterialTheme.colorScheme.tertiary, size = 18.dp)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "${grp.songs.size} copias exactas (${formatFileBytes(grp.sizeBytes)} c/u)",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                        }
                                        Text(
                                            text = "SHA-256: ${grp.hash.take(18)}... • Desperdicio: ${formatFileBytes(grp.wastedBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        grp.songs.forEach { s ->
                                            Text(
                                                text = "• ${s.title} — ${s.artist} (${s.folderPath.substringAfterLast('/')}/${s.fileName})",
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        if (summary.incompleteAlbums.isEmpty()) {
                            item {
                                ToolEmptyMessage("Todos los álbumes tienen numeración completa.")
                            }
                        } else {
                            items(summary.incompleteAlbums, key = { it.albumName }, contentType = { "incomplete_album_card" }) { alb ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    ) {
                                        SongArtwork(audioUri = alb.representativeUri, contentDescription = null, size = 46.dp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(alb.albumName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(alb.albumArtist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            val detail = buildString {
                                                append("Presentes: ${alb.presentTracks}")
                                                if (alb.missingTrackNumbers.isNotEmpty()) {
                                                    append(" • Faltan: ${alb.missingTrackNumbers.joinToString(", ")}")
                                                }
                                                if (alb.unnumberedTracks > 0) {
                                                    append(" • ${alb.unnumberedTracks} sin nº pista")
                                                }
                                            }
                                            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    3 -> {
                        if (summary.missingMetadata.isEmpty()) {
                            item {
                                ToolEmptyMessage("Todas las pistas tienen sus metadatos principales completos.")
                            }
                        } else {
                            items(summary.missingMetadata, key = { it.song.id }, contentType = { "missing_metadata_card" }) { rep ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    ) {
                                        AppVectorIcon(AppIcon.WARNING, null, tint = MaterialTheme.colorScheme.tertiary, size = 20.dp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(rep.song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "Falta: ${rep.missingFields.joinToString(", ")}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { onEditSongMetadata(rep.song) }) {
                                            AppVectorIcon(AppIcon.EDIT, contentDescription = "Editar metadatos")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    4 -> {
                        if (summary.brokenFiles.isEmpty()) {
                            item {
                                ToolEmptyMessage("Sin archivos dañados o inaccesibles detectados.")
                            }
                        } else {
                            item {
                                Button(
                                    onClick = { libraryViewModel.pruneBrokenSongs(summary.brokenFiles.map { it.song.id }) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    AppVectorIcon(AppIcon.CLEANING_SERVICES, null, size = 18.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Eliminar ${summary.brokenFiles.size} registros rotos de Room")
                                }
                            }
                            items(summary.brokenFiles, key = { it.song.id }, contentType = { "broken_file_card" }) { broken ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    ) {
                                        AppVectorIcon(AppIcon.BROKEN_IMAGE, null, tint = MaterialTheme.colorScheme.error)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(broken.song.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(broken.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    5 -> {
                        accentRepairItems(accentState)
                    }
                    6 -> {
                        item(key = "ep_suggestions_section") {
                            EpSuggestionsSection(
                                suggestions = epSuggestions,
                                autoDetectMode = epSettings.autoDetectMode,
                                onEnableDurationMode = { libraryViewModel.enableEpDurationDetection() },
                                onApplySuggestion = { s ->
                                    libraryViewModel.moveAlbumToEp(s.albumName, s.albumArtist)
                                },
                                onDismissSuggestion = { s ->
                                    libraryViewModel.dismissEpSuggestion(s.albumKey)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    AccentRewriteConfirmDialog(accentState)
}

/**
 * Creador/Editor de Playlists Inteligentes basadas en reglas personalizadas.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartPlaylistBuilderDialog(
    initial: SmartPlaylist? = null,
    onDismiss: () -> Unit,
    onSave: (SmartPlaylist) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var matchAll by remember { mutableStateOf(initial?.matchAll ?: true) }
    var sortBy by remember { mutableStateOf(initial?.sortBy ?: SmartSortBy.QUALITY_DESC) }
    var limitText by remember { mutableStateOf((initial?.limitCount ?: 100).toString()) }
    val rules = remember {
        mutableStateListOf<SmartRule>().apply {
            if (initial != null && initial.rules.isNotEmpty()) {
                addAll(initial.rules)
            } else {
                add(SmartRule(SmartField.FORMAT, SmartOperator.EQUALS, "FLAC"))
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nueva playlist inteligente" else "Editar playlist inteligente") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre de la playlist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("smart_playlist_name_input")
                )

                Text("Plantillas rápidas", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = {
                            if (name.isBlank()) name = "FLAC 24-bit+"
                            rules.clear()
                            rules += SmartRule(SmartField.FORMAT, SmartOperator.EQUALS, "FLAC")
                            rules += SmartRule(SmartField.BIT_DEPTH, SmartOperator.GREATER_OR_EQUAL, "24")
                        },
                        label = { Text("FLAC 24-bit") }
                    )
                    AssistChip(
                        onClick = {
                            if (name.isBlank()) name = "Favoritas Hi-Res"
                            rules.clear()
                            rules += SmartRule(SmartField.IS_FAVORITE, SmartOperator.IS_TRUE, "true")
                            rules += SmartRule(SmartField.IS_HIRES, SmartOperator.IS_TRUE, "true")
                        },
                        label = { Text("Favoritas Hi-Res") }
                    )
                    AssistChip(
                        onClick = {
                            if (name.isBlank()) name = "Nunca escuchadas"
                            rules.clear()
                            rules += SmartRule(SmartField.PLAY_COUNT, SmartOperator.EQUALS, "0")
                        },
                        label = { Text("Sin reproducir") }
                    )
                    AssistChip(
                        onClick = {
                            if (name.isBlank()) name = "Mejor calificadas (4+ ★)"
                            rules.clear()
                            rules += SmartRule(SmartField.RATING, SmartOperator.GREATER_OR_EQUAL, "4")
                            sortBy = SmartSortBy.RATING_DESC
                        },
                        label = { Text("4+ estrellas") }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (matchAll) "Cumplir TODAS las reglas (Y)" else "Cumplir CUALQUIER regla (O)",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = matchAll, onCheckedChange = { matchAll = it })
                }

                Text("Ordenar resultados", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        SmartSortBy.PLAY_COUNT_DESC,
                        SmartSortBy.RATING_DESC,
                        SmartSortBy.QUALITY_DESC,
                        SmartSortBy.LAST_PLAYED_DESC,
                        SmartSortBy.DATE_ADDED_DESC,
                        SmartSortBy.TITLE_ASC
                    ).forEach { s ->
                        FilterChip(
                            selected = sortBy == s,
                            onClick = { sortBy = s },
                            label = { Text(s.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Límite de canciones") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Reglas (${rules.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                rules.forEachIndexed { idx, rule ->
                    SmartRuleRowEditor(
                        rule = rule,
                        canDelete = rules.size > 1,
                        onUpdate = { rules[idx] = it },
                        onDelete = { rules.removeAt(idx) }
                    )
                }

                OutlinedButton(
                    onClick = { rules += SmartRule(SmartField.ARTIST, SmartOperator.CONTAINS, "") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AppVectorIcon(AppIcon.ADD, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Añadir regla")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim().ifBlank { "Playlist inteligente" }
                    onSave(
                        SmartPlaylist(
                            id = initial?.id ?: 0L,
                            name = cleanName,
                            matchAll = matchAll,
                            rules = rules.toList(),
                            sortBy = sortBy,
                            limitCount = (limitText.toIntOrNull() ?: 100).coerceIn(1, 1000),
                            isBuiltIn = false
                        )
                    )
                },
                modifier = Modifier.testTag("save_smart_playlist_button")
            ) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun SmartRuleRowEditor(
    rule: SmartRule,
    canDelete: Boolean,
    onUpdate: (SmartRule) -> Unit,
    onDelete: () -> Unit
) {
    var fieldExpanded by remember { mutableStateOf(false) }
    var opExpanded by remember { mutableStateOf(false) }

    val availableOps = remember(rule.field) {
        when {
            rule.field.isBoolean -> listOf(SmartOperator.IS_TRUE, SmartOperator.IS_FALSE)
            rule.field.isNumeric -> listOf(
                SmartOperator.GREATER_OR_EQUAL,
                SmartOperator.GREATER_THAN,
                SmartOperator.EQUALS,
                SmartOperator.LESS_OR_EQUAL,
                SmartOperator.LESS_THAN,
                SmartOperator.NOT_EQUALS
            )
            else -> listOf(
                SmartOperator.CONTAINS,
                SmartOperator.NOT_CONTAINS,
                SmartOperator.EQUALS,
                SmartOperator.NOT_EQUALS,
                SmartOperator.STARTS_WITH
            )
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(onClick = { fieldExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(rule.field.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = fieldExpanded, onDismissRequest = { fieldExpanded = false }) {
                        SmartField.entries.forEach { f ->
                            DropdownMenuItem(
                                text = { Text(f.label) },
                                onClick = {
                                    fieldExpanded = false
                                    val defaultOp = when {
                                        f.isBoolean -> SmartOperator.IS_TRUE
                                        f.isNumeric -> SmartOperator.GREATER_OR_EQUAL
                                        else -> SmartOperator.CONTAINS
                                    }
                                    onUpdate(rule.copy(field = f, operator = defaultOp, value = if (f.isBoolean) "true" else rule.value))
                                }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(onClick = { opExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(rule.operator.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = opExpanded, onDismissRequest = { opExpanded = false }) {
                        availableOps.forEach { op ->
                            DropdownMenuItem(
                                text = { Text(op.label) },
                                onClick = {
                                    opExpanded = false
                                    onUpdate(
                                        rule.copy(
                                            operator = op,
                                            value = if (rule.field.isBoolean) {
                                                if (op == SmartOperator.IS_FALSE) "false" else "true"
                                            } else rule.value
                                        )
                                    )
                                }
                            )
                        }
                    }
                }

                if (canDelete) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        AppVectorIcon(AppIcon.DELETE, contentDescription = "Quitar regla", size = 18.dp)
                    }
                }
            }

            if (!rule.field.isBoolean) {
                OutlinedTextField(
                    value = rule.value,
                    onValueChange = { onUpdate(rule.copy(value = it)) },
                    label = { Text(if (rule.field == SmartField.RATING) "Valor (ej. 4 o 4.5)" else "Valor") },
                    singleLine = true,
                    keyboardOptions = when {
                        rule.field == SmartField.RATING -> KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        rule.field.isNumeric -> KeyboardOptions(keyboardType = KeyboardType.Number)
                        else -> KeyboardOptions.Default
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun StatHighlightCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CompactPlayableRow(
    title: String,
    subtitle: String,
    uri: String,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp)
        ) {
            SongArtwork(audioUri = uri, contentDescription = null, size = 42.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AppVectorIcon(AppIcon.PLAY, contentDescription = "Reproducir", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ToolEmptyMessage(text: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatStatsDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m"
        else -> "${totalSec}s"
    }
}

private fun formatFileBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format("%.2f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format("%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
