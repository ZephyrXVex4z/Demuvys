package com.example.ui.screens

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.HiddenSongEntity
import com.example.model.AppIcon
import com.example.ui.components.BatchDeleteResultDialog
import com.example.ui.components.DeleteAudioFilesConfirmationDialog
import com.example.ui.components.SongArtwork
import com.example.ui.components.formatDurationMs
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.CancellationException

/**
 * Pantalla de administración de Canciones ocultas (Ajustes → Biblioteca → Canciones ocultas).
 * Soporta búsqueda instantánea, selección múltiple, restauración directa ("Mostrar de nuevo")
 * sin reescaneo y eliminación física definitiva del dispositivo ("Eliminar archivo").
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HiddenSongsSubscreen(
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hiddenSongs by settingsViewModel.hiddenSongs.collectAsStateWithLifecycle()
    val totalHiddenCount by settingsViewModel.hiddenSongsCount.collectAsStateWithLifecycle()
    val searchQuery by settingsViewModel.hiddenSearchQuery.collectAsStateWithLifecycle()
    val selectedIds by settingsViewModel.selectedHiddenIds.collectAsStateWithLifecycle()
    val deleteResult by settingsViewModel.hiddenDeleteResult.collectAsStateWithLifecycle()
    val feedback by settingsViewModel.hiddenFeedback.collectAsStateWithLifecycle()

    var pendingDeleteItems by remember { mutableStateOf<List<HiddenSongEntity>?>(null) }

    val selectionMode = selectedIds.isNotEmpty()

    PredictiveBackHandler(enabled = true) { progress ->
        try {
            progress.collect { }
            if (selectionMode) {
                settingsViewModel.clearHiddenSelection()
            } else {
                onBack()
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    LaunchedEffect(feedback) {
        if (feedback != null) {
            kotlinx.coroutines.delay(3500L)
            settingsViewModel.clearHiddenFeedback()
        }
    }

    val listState = rememberRestorableLazyListState(
        screenKey = "settings/hidden-songs",
        itemCount = hiddenSongs.size,
        findIndexByKey = { key ->
            key.toLongOrNull()?.let { id ->
                hiddenSongs.indexOfFirst { it.id == id }.takeIf { it >= 0 }
            }
        }
    )
    val hazeState = rememberHazeState()
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
        }
    }
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState, zIndex = 0f)
                .padding(top = topBarHeightDp)
        ) {
            AnimatedVisibility(visible = feedback != null) {
                feedback?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = selectionMode) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${selectedIds.size} seleccionada(s)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = { settingsViewModel.restoreHiddenSongs(selectedIds.toList()) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hidden_batch_restore_button")
                            ) {
                                AppVectorIcon(AppIcon.VISIBILITY, null, size = 18.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Mostrar de nuevo", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = {
                                    val targets = hiddenSongs.filter { it.id in selectedIds }
                                    if (targets.isNotEmpty()) pendingDeleteItems = targets
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hidden_batch_delete_button")
                            ) {
                                AppVectorIcon(
                                    AppIcon.DELETE,
                                    null,
                                    tint = MaterialTheme.colorScheme.error,
                                    size = 18.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Eliminar",
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { settingsViewModel.setHiddenSearchQuery(it) },
                placeholder = { Text("Buscar por título, artista, álbum o carpeta...") },
                leadingIcon = { AppVectorIcon(AppIcon.SEARCH, null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { settingsViewModel.setHiddenSearchQuery("") }) {
                            AppVectorIcon(AppIcon.CLOSE, contentDescription = "Limpiar búsqueda")
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("hidden_songs_search_input")
            )

            if (hiddenSongs.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppVectorIcon(
                            icon = if (totalHiddenCount == 0) AppIcon.VISIBILITY_OFF else AppIcon.SEARCH,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            size = 44.dp
                        )
                        Text(
                            text = if (totalHiddenCount == 0) {
                                "No hay canciones ocultas"
                            } else {
                                "Sin resultados para \"$searchQuery\""
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = if (totalHiddenCount == 0) {
                                "Las canciones que quites de la app desde su menú (⋮) o selección múltiple aparecerán aquí sin borrar sus archivos."
                            } else {
                                "Prueba con otro término de búsqueda."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = maxOf(96.dp, bottomOverlayPadding + 24.dp)
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    items(hiddenSongs, key = { it.id }, contentType = { "hidden_song_row" }) { item ->
                        val isSelected = item.id in selectedIds
                        HiddenSongRow(
                            item = item,
                            selectionMode = selectionMode,
                            isSelected = isSelected,
                            onClick = {
                                if (selectionMode) {
                                    settingsViewModel.toggleHiddenSelection(item.id)
                                } else {
                                    settingsViewModel.toggleHiddenSelection(item.id)
                                }
                            },
                            onLongClick = { settingsViewModel.toggleHiddenSelection(item.id) },
                            onRestore = { settingsViewModel.restoreHiddenSongs(listOf(item.id)) },
                            onDeleteFile = { pendingDeleteItems = listOf(item) }
                        )
                    }
                }
            }
        }

        val topBarGlassActive = isScrolled && barPolicy.isGlassVisualEnabled
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = "Canciones ocultas",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$totalHiddenCount pista(s) ocultada(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        if (selectionMode) settingsViewModel.clearHiddenSelection() else onBack()
                    },
                    modifier = Modifier.testTag("hidden_songs_back_button")
                ) {
                    AppVectorIcon(
                        icon = if (selectionMode) AppIcon.CLOSE else AppIcon.ARROW_BACK,
                        contentDescription = if (selectionMode) "Cancelar selección" else "Volver"
                    )
                }
            },
            actions = {
                if (hiddenSongs.isNotEmpty()) {
                    if (selectionMode) {
                        TextButton(
                            onClick = { settingsViewModel.selectAllVisibleHidden() },
                            modifier = Modifier.testTag("hidden_select_all_button")
                        ) {
                            Text("Todo")
                        }
                    } else if (totalHiddenCount > 0) {
                        TextButton(
                            onClick = { settingsViewModel.restoreAllHiddenSongs() },
                            modifier = Modifier.testTag("hidden_restore_all_button")
                        ) {
                            Text("Mostrar todas")
                        }
                    }
                }
            },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (topBarGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { topBarHeightPx = it.height }
                .zephyrGlassSurface(
                    hazeState = hazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = topBarGlassActive,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.surface,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
        )
    }

    pendingDeleteItems?.let { targets ->
        DeleteAudioFilesConfirmationDialog(
            songs = targets.map { it.toDomainSong() },
            onConfirm = { deleteLrc ->
                settingsViewModel.deleteHiddenSongFiles(targets, deleteCompanionLrc = deleteLrc)
                pendingDeleteItems = null
            },
            onDismiss = { pendingDeleteItems = null }
        )
    }

    deleteResult?.let { result ->
        BatchDeleteResultDialog(
            result = result,
            onHideFailed = null,
            onDismiss = { settingsViewModel.dismissHiddenDeleteResult() }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HiddenSongRow(
    item: HiddenSongEntity,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRestore: () -> Unit,
    onDeleteFile: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("hidden_song_row_${item.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (selectionMode) {
                AppVectorIcon(
                    icon = if (isSelected) AppIcon.CHECK_CIRCLE else AppIcon.RADIO_UNCHECKED,
                    contentDescription = if (isSelected) "Seleccionada" else "Sin seleccionar",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 22.dp,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }

            SongArtwork(
                audioUri = item.uri,
                contentDescription = item.title,
                size = 48.dp,
                seed = "${item.album}|${item.artist}|${item.title}"
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.artist} • ${item.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.folderPath.ifBlank { item.fileName }} • ${formatDurationMs(item.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!selectionMode) {
                IconButton(
                    onClick = onRestore,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("hidden_restore_button_${item.id}")
                ) {
                    AppVectorIcon(
                        icon = AppIcon.VISIBILITY,
                        contentDescription = "Mostrar de nuevo",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("hidden_menu_button_${item.id}")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.MORE_VERT,
                            contentDescription = "Opciones de ${item.title}"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Mostrar de nuevo") },
                            leadingIcon = { AppVectorIcon(AppIcon.VISIBILITY, null, size = 20.dp) },
                            onClick = {
                                menuExpanded = false
                                onRestore()
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Eliminar archivo", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                AppVectorIcon(
                                    AppIcon.DELETE,
                                    null,
                                    tint = MaterialTheme.colorScheme.error,
                                    size = 20.dp
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteFile()
                            }
                        )
                    }
                }
            }
        }
    }
}
