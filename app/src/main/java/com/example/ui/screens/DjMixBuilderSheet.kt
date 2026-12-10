package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dj.model.AutoDjSortMode
import com.example.dj.model.DjExportFormat
import com.example.dj.model.MixProject
import com.example.dj.model.MixTimelineTrack
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.experience.FeatureStability
import com.example.model.AppIcon
import com.example.model.MixTransitionEffect
import com.example.model.Song
import com.example.ui.components.DjBadgePill
import com.example.ui.components.OrbState
import com.example.ui.components.ThinkingOrb
import com.example.ui.components.StabilityBadge
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.DjViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Constructor de Mezclas Pregrabadas + AutoDJ con línea temporal editable,
 * orden armónico/BPM, preescucha de transiciones, exportación/importación JSON
 * y renderizado offline en servicio dataSync.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DjMixBuilderSheet(
    djViewModel: DjViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeProject by djViewModel.activeMixProject.collectAsStateWithLifecycle()
    val savedProjects by djViewModel.savedMixProjects.collectAsStateWithLifecycle()
    val songs by djViewModel.songs.collectAsStateWithLifecycle()
    val playlists by djViewModel.playlists.collectAsStateWithLifecycle()
    val analyses by djViewModel.trackAnalyses.collectAsStateWithLifecycle()
    val renderState by djViewModel.renderState.collectAsStateWithLifecycle()
    val autoDjStatus by djViewModel.autoDjBuildingStatus.collectAsStateWithLifecycle()
    val mixer by djViewModel.mixer.collectAsStateWithLifecycle()

    var showAddTrackDialog by remember { mutableStateOf(false) }
    var showAutoDjDialog by remember { mutableStateOf(false) }
    var expandedTrackId by remember { mutableStateOf<String?>(null) }
    var previewingIndex by remember { mutableStateOf<Int?>(null) }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) djViewModel.exportProjectJsonToUri(uri)
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) djViewModel.importProjectJsonFromUri(uri)
    }

    val mixHazeState = rememberHazeState()
    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8 }
    }
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val topBarGlassActive = isScrolled && barPolicy.isGlassVisualEnabled
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Mezclas & AutoDJ",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        StabilityBadge(FeatureStability.UNSTABLE)
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            djViewModel.stopTransitionPreview()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("mix_builder_close_button")
                    ) {
                        AppVectorIcon(AppIcon.ARROW_BACK, contentDescription = "Volver a consola")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { djViewModel.newEmptyMixProject() },
                        modifier = Modifier.testTag("mix_builder_new_button")
                    ) {
                        AppVectorIcon(AppIcon.ADD, contentDescription = "Nuevo proyecto")
                    }
                    IconButton(
                        onClick = { djViewModel.saveActiveMixProject() },
                        modifier = Modifier.testTag("mix_builder_save_button")
                    ) {
                        AppVectorIcon(AppIcon.SAVE, contentDescription = "Guardar proyecto")
                    }
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (topBarGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier
                    .onSizeChanged { topBarHeightPx = it.height }
                    .zephyrGlassSurface(
                        hazeState = mixHazeState,
                        surfaceType = ZephyrGlassSurfaceType.BAR,
                        isActive = isScrolled,
                        tintColor = MaterialTheme.colorScheme.surfaceContainer,
                        fallbackColor = MaterialTheme.colorScheme.surface,
                        progressive = HazeProgressive.verticalGradient(
                            startIntensity = 1f,
                            endIntensity = 0.72f
                        )
                    )
            )
        },
        modifier = modifier.fillMaxSize()
    ) { _ ->
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = topBarHeightDp + 8.dp,
                bottom = maxOf(32.dp, bottomOverlayPadding + 24.dp)
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = mixHazeState, zIndex = 0f)
        ) {
            // Cabecera de proyecto + JSON export/import
            item(key = "project_meta") {
                ProjectMetaCard(
                    project = activeProject,
                    savedProjects = savedProjects,
                    flacSupported = mixer.flacEncodingSupported,
                    onRename = { newName -> djViewModel.updateActiveMixProject { it.copy(name = newName) } },
                    onChangeSampleRate = { sr -> djViewModel.updateActiveMixProject { it.copy(targetSampleRateHz = sr) } },
                    onChangeFormat = { fmt -> djViewModel.updateActiveMixProject { it.copy(exportFormat = fmt) } },
                    onSelectSavedProject = { djViewModel.loadMixProject(it) },
                    onDeleteSavedProject = { djViewModel.deleteSavedMixProject(it) },
                    onExportJson = {
                        val safeName = activeProject.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "mix" }
                        exportJsonLauncher.launch("${safeName}.muzicmix.json")
                    },
                    onImportJson = {
                        importJsonLauncher.launch(arrayOf("application/json", "text/plain"))
                    }
                )
            }

            // Barra de acciones rápidas: AutoDJ + Añadir pista
            item(key = "timeline_actions") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = { showAutoDjDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mix_builder_autodj_button")
                            ) {
                                AppVectorIcon(AppIcon.PLAYLIST_PLAY, null, size = 18.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AutoDJ Playlist")
                            }
                            OutlinedButton(
                                onClick = { showAddTrackDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mix_builder_add_track_button")
                            ) {
                                AppVectorIcon(AppIcon.ADD, null, size = 18.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Añadir canción")
                            }
                        }

                        if (!autoDjStatus.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ThinkingOrb(
                                    state = OrbState.COMPOSING,
                                    size = 22.dp,
                                    active = true
                                )
                                LinearProgressIndicator(modifier = Modifier.weight(1f))
                            }
                            Text(
                                text = autoDjStatus.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        val estMs = activeProject.estimatedTotalDurationMs()
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Pistas: ${activeProject.tracks.size} • Duración estimada: ${formatMixDuration(estMs)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${activeProject.targetSampleRateHz / 1000.0}kHz • ${activeProject.exportFormat.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Estado / Progreso de renderizado en servicio foreground
            item(key = "render_controls") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    ),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Renderizado Offline en Servicio",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = renderState.statusText.ifBlank {
                                        "Mezcla offline de alta precisión y la añade a tu biblioteca (género Mix)."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (renderState.isRendering) {
                                OutlinedButton(
                                    onClick = { djViewModel.cancelMixRender() },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier.testTag("mix_builder_cancel_render_button")
                                ) {
                                    AppVectorIcon(AppIcon.STOP, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Cancelar")
                                }
                            } else {
                                Button(
                                    onClick = { djViewModel.startOfflineMixRenderService() },
                                    enabled = activeProject.tracks.isNotEmpty(),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("mix_builder_render_button")
                                ) {
                                    AppVectorIcon(AppIcon.DOWNLOAD, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Renderizar")
                                }
                            }
                        }

                        if (renderState.isRendering || renderState.progress > 0f) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ThinkingOrb(
                                    state = OrbState.WORKING,
                                    size = 24.dp,
                                    progress = renderState.progress.coerceIn(0f, 1f),
                                    active = renderState.isRendering
                                )
                                LinearProgressIndicator(
                                    progress = { renderState.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        renderState.completedPathOrUri?.let { path ->
                            Text(
                                text = "Guardado: $path",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        renderState.errorMessage?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Lista editable de pistas de la línea temporal
            if (activeProject.tracks.isEmpty()) {
                item(key = "empty_tracks") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            AppVectorIcon(AppIcon.DJ, null, size = 34.dp, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Tu línea temporal está vacía",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Pulsa 'Añadir canción' o genera un set automático con 'AutoDJ Playlist'.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = activeProject.tracks,
                    key = { _, track -> track.id },
                    contentType = { _, _ -> "mix_timeline_track" }
                ) { index, track ->
                    val nextTrack = activeProject.tracks.getOrNull(index + 1)
                    val isExpanded = expandedTrackId == track.id
                    val isPreviewingThis = renderState.isPreviewingTransition && previewingIndex == index

                    TimelineTrackCard(
                        index = index,
                        totalCount = activeProject.tracks.size,
                        track = track,
                        nextTrack = nextTrack,
                        expanded = isExpanded,
                        isPreviewing = isPreviewingThis,
                        onToggleExpand = {
                            expandedTrackId = if (isExpanded) null else track.id
                        },
                        onMoveUp = {
                            if (index > 0) djViewModel.moveMixTrack(index, index - 1)
                        },
                        onMoveDown = {
                            if (index < activeProject.tracks.lastIndex) djViewModel.moveMixTrack(index, index + 1)
                        },
                        onRemove = { djViewModel.removeMixTrack(track.id) },
                        onPreviewTransition = {
                            previewingIndex = index
                            djViewModel.previewTransition(index)
                        },
                        onUpdateTrack = { type, curve, beats, durMs, useBeats, cueIn, cueOut, effectKey, effectParam, matchBpm ->
                            djViewModel.updateMixTrackTransition(
                                trackId = track.id,
                                type = type,
                                curve = curve,
                                beats = beats,
                                durationMs = durMs,
                                useBeats = useBeats,
                                cueInMs = cueIn,
                                cueOutMs = cueOut,
                                effectKey = effectKey,
                                effectParam = effectParam,
                                matchBpm = matchBpm
                            )
                        },
                        onApplyToAll = { djViewModel.applyTransitionToAllTracks(track) }
                    )
                }
            }
        }
    }

    if (showAddTrackDialog) {
        AddTrackToMixDialog(
            songs = songs,
            analyses = analyses,
            onPickSong = { song ->
                djViewModel.addSongToActiveMix(song)
                showAddTrackDialog = false
            },
            onDismiss = { showAddTrackDialog = false }
        )
    }

    if (showAutoDjDialog) {
        AutoDjPlaylistDialog(
            playlists = playlists,
            songs = songs,
            onGenerateFromPlaylist = { pl, sortMode ->
                showAutoDjDialog = false
                djViewModel.generateAutoDjFromPlaylist(pl, sortMode)
            },
            onGenerateFromAllLibrary = { sortMode ->
                showAutoDjDialog = false
                djViewModel.generateAutoDjFromSelection(
                    projectTitle = "AutoDJ_Biblioteca",
                    selectedSongs = songs.take(12),
                    sortMode = sortMode
                )
            },
            onDismiss = { showAutoDjDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProjectMetaCard(
    project: MixProject,
    savedProjects: List<MixProject>,
    flacSupported: Boolean,
    onRename: (String) -> Unit,
    onChangeSampleRate: (Int) -> Unit,
    onChangeFormat: (DjExportFormat) -> Unit,
    onSelectSavedProject: (MixProject) -> Unit,
    onDeleteSavedProject: (Long) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            OutlinedTextField(
                value = project.name,
                onValueChange = onRename,
                label = { Text("Nombre del proyecto") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mix_builder_project_name_input")
            )

            Text("Frecuencia y formato de exportación", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(44_100, 48_000).forEach { sr ->
                    FilterChip(
                        selected = project.targetSampleRateHz == sr,
                        onClick = { onChangeSampleRate(sr) },
                        label = { Text("${sr / 1000.0} kHz") }
                    )
                }
                DjExportFormat.entries.forEach { fmt ->
                    val enabled = fmt != DjExportFormat.FLAC || flacSupported
                    FilterChip(
                        selected = project.exportFormat == fmt,
                        enabled = enabled,
                        onClick = { onChangeFormat(fmt) },
                        label = {
                            Text(
                                if (fmt == DjExportFormat.FLAC && !flacSupported) "FLAC (N/D)" else fmt.label
                            )
                        }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onExportJson,
                    modifier = Modifier.weight(1f)
                ) {
                    AppVectorIcon(AppIcon.DOWNLOAD, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Exportar JSON")
                }
                OutlinedButton(
                    onClick = onImportJson,
                    modifier = Modifier.weight(1f)
                ) {
                    AppVectorIcon(AppIcon.UPLOAD_FILE, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Importar JSON")
                }
            }

            if (savedProjects.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text(
                    text = "Proyectos guardados (${savedProjects.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    savedProjects.take(8).forEach { saved ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = saved.id == project.id,
                                onClick = { onSelectSavedProject(saved) },
                                label = { Text("${saved.name} (${saved.tracks.size})") }
                            )
                            IconButton(
                                onClick = { onDeleteSavedProject(saved.id) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                AppVectorIcon(AppIcon.DELETE, contentDescription = "Borrar proyecto", size = 16.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimelineTrackCard(
    index: Int,
    totalCount: Int,
    track: MixTimelineTrack,
    nextTrack: MixTimelineTrack?,
    expanded: Boolean,
    isPreviewing: Boolean,
    onToggleExpand: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onPreviewTransition: () -> Unit,
    onUpdateTrack: (
        type: MixTransitionType?,
        curve: MixTransitionCurve?,
        beats: Float?,
        durationMs: Long?,
        useBeats: Boolean?,
        cueInMs: Long?,
        cueOutMs: Long?,
        effectKey: String?,
        effectParam: Float?,
        matchBpm: Boolean?
    ) -> Unit,
    onApplyToAll: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        onClick = onToggleExpand,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mix_timeline_track_$index")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.size(32.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.artist.ifBlank { "Artista desconocido" }} • ${formatMixDuration(track.effectivePlayableMs())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                DjBadgePill(text = String.format(Locale.US, "%.1f BPM", track.bpm))
                if (track.musicalKey != "—") {
                    DjBadgePill(
                        text = track.musicalKey,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (nextTrack != null) {
                    val transSec = track.resolvedTransitionMs(nextTrack.bpm) / 1000.0
                    Text(
                        text = String.format(
                            Locale.US,
                            "→ %s (%s • %.1fs)",
                            track.transitionType.label,
                            track.transitionCurve.label,
                            transSec
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        text = "Cierre final del set",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (nextTrack != null) {
                        TextButton(onClick = onPreviewTransition) {
                            AppVectorIcon(
                                icon = if (isPreviewing) AppIcon.STOP else AppIcon.PLAY,
                                contentDescription = "Preescuchar transición",
                                size = 16.dp
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isPreviewing) "Parar" else "Preescuchar")
                        }
                    }
                    IconButton(onClick = onMoveUp, enabled = index > 0) {
                        AppVectorIcon(AppIcon.ARROW_UP, contentDescription = "Subir pista", size = 18.dp)
                    }
                    IconButton(onClick = onMoveDown, enabled = index < totalCount - 1) {
                        AppVectorIcon(AppIcon.ARROW_DOWN, contentDescription = "Bajar pista", size = 18.dp)
                    }
                    IconButton(onClick = onRemove) {
                        AppVectorIcon(AppIcon.DELETE, contentDescription = "Quitar pista", size = 18.dp)
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    HorizontalDivider()
                    val durF = track.durationMs.toFloat().coerceAtLeast(2000f)
                    Text(
                        text = "Recorte Cue In: ${formatMixDuration(track.cueInMs)}  —  Cue Out: ${formatMixDuration(track.cueOutMs)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                        Slider(
                        value = track.cueInMs.toFloat(),
                        onValueChange = { newIn ->
                            val clamped = newIn.toLong().coerceIn(0L, track.cueOutMs - 2_000L)
                            onUpdateTrack(null, null, null, null, null, clamped, null, null, null, null)
                        },
                        valueRange = 0f..(track.cueOutMs - 2_000L).coerceAtLeast(1000L).toFloat()
                    )
                    Slider(
                        value = track.cueOutMs.toFloat(),
                        onValueChange = { newOut ->
                            val clamped = newOut.toLong().coerceIn(track.cueInMs + 2_000L, track.durationMs)
                            onUpdateTrack(null, null, null, null, null, null, clamped, null, null, null)
                        },
                        valueRange = (track.cueInMs + 2_000L).coerceAtMost(track.durationMs).toFloat()..durF
                    )

                    if (nextTrack != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Medir transición en beats", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = track.useBeatsForTransition,
                                onCheckedChange = { onUpdateTrack(null, null, null, null, it, null, null, null, null, null) }
                            )
                        }

                        if (track.useBeatsForTransition) {
                            Text(
                                text = "Duración de mezcla: ${track.transitionBeats.roundToInt()} beats",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = track.transitionBeats,
                                onValueChange = { b -> onUpdateTrack(null, null, b.roundToInt().toFloat(), null, null, null, null, null, null, null) },
                                valueRange = 2f..32f,
                                steps = 14
                            )
                        } else {
                            Text(
                                text = "Duración de mezcla: ${(track.transitionDurationMs / 1000.0).roundToInt()} s",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = (track.transitionDurationMs / 1000f),
                                onValueChange = { s -> onUpdateTrack(null, null, null, (s * 1000f).toLong(), null, null, null, null, null, null) },
                                valueRange = 1f..24f
                            )
                        }

                        Text("Estilo de transición:", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MixTransitionType.entries.forEach { tType ->
                                FilterChip(
                                    selected = track.transitionType == tType,
                                    onClick = { onUpdateTrack(tType, null, null, null, null, null, null, null, null, null) },
                                    label = { Text(tType.label) }
                                )
                            }
                        }

                        Text("Curva de volumen:", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MixTransitionCurve.entries.forEach { curve ->
                                FilterChip(
                                    selected = track.transitionCurve == curve,
                                    onClick = { onUpdateTrack(null, curve, null, null, null, null, null, null, null, null) },
                                    label = { Text(curve.label) }
                                )
                            }
                        }

                        val activeEffect = MixTransitionEffect.fromKey(track.transitionEffectKey)
                        Text("Efecto adicional:", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MixTransitionEffect.entries.forEach { fx ->
                                FilterChip(
                                    selected = activeEffect == fx,
                                    onClick = { onUpdateTrack(null, null, null, null, null, null, null, fx.key, null, null) },
                                    label = { Text(fx.label) }
                                )
                            }
                        }
                        if (activeEffect != MixTransitionEffect.NONE) {
                            Text(
                                text = "Intensidad efecto: ${(track.transitionEffectParam * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = track.transitionEffectParam.coerceIn(0f, 1f),
                                onValueChange = { p -> onUpdateTrack(null, null, null, null, null, null, null, null, p, null) },
                                valueRange = 0f..1f
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Emparejar BPM (±8% máx.)", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = track.matchBpm,
                                onCheckedChange = { onUpdateTrack(null, null, null, null, null, null, null, null, null, it) }
                            )
                        }

                        OutlinedButton(
                            onClick = onApplyToAll,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Aplicar esta transición a todas las pistas")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddTrackToMixDialog(
    songs: List<Song>,
    analyses: Map<String, com.example.dj.model.DjTrackAnalysis>,
    onPickSong: (Song) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(songs, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) songs else songs.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir canción a la mezcla") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Buscar título o artista...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                ) {
                    items(filtered, key = { it.id }, contentType = { "mix_picker_song" }) { song ->
                        val analysis = analyses[song.uri]
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.small,
                            onClick = { onPickSong(song) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = song.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                if (analysis != null) {
                                    DjBadgePill(text = String.format(Locale.US, "%.0f BPM", analysis.bpm))
                                    if (analysis.musicalKey != "—") {
                                        DjBadgePill(text = analysis.musicalKey)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoDjPlaylistDialog(
    playlists: List<com.example.model.PlaylistSummary>,
    songs: List<Song>,
    onGenerateFromPlaylist: (com.example.model.PlaylistSummary, AutoDjSortMode) -> Unit,
    onGenerateFromAllLibrary: (AutoDjSortMode) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedSort by remember { mutableStateOf(AutoDjSortMode.HARMONIC_BPM) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AutoDJ inteligente") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Orden y criterio armónico:",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutoDjSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedSort == mode,
                            onClick = { selectedSort = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }
                HorizontalDivider()
                Text(
                    text = "Elige una playlist o usa tu biblioteca:",
                    style = MaterialTheme.typography.labelLarge
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                ) {
                    if (songs.size >= 2) {
                        item(key = "all_songs_auto") {
                            OutlinedButton(
                                onClick = { onGenerateFromAllLibrary(selectedSort) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Mezcla rápida (${minOf(12, songs.size)} canciones)")
                            }
                        }
                    }
                    items(playlists, key = { it.id }, contentType = { "autodj_playlist_button" }) { pl ->
                        Button(
                            onClick = { onGenerateFromPlaylist(pl, selectedSort) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${pl.name} (${pl.songCount} canciones)")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

private fun formatMixDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}
