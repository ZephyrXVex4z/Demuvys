package com.example.ui.screens

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import com.example.navigation.BackPriority
import com.example.navigation.RegisterBackConsumer
import com.example.ui.components.SectionBackButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.explorer.ExplorerItem
import com.example.data.explorer.ExplorerRootKind
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.ExplorerRecentEntry
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.OrbStatus
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.FileExplorerViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.launch

/**
 * Pantalla "Explorador de archivos" 100% offline:
 * - Navega almacenamiento interno, SD/USB y carpetas autorizadas SAF.
 * - Reproduce archivos externos directamente fuera de Room.
 * - Selección múltiple, crear carpeta, renombrar, copiar, mover, eliminar e historial de recientes.
 */
@Composable
fun FileExplorerScreen(
    viewModel: FileExplorerViewModel,
    onOpenDrawer: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val recents by viewModel.recents.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ExplorerItem?>(null) }
    var deleteConfirmTargets by remember { mutableStateOf<List<ExplorerItem>>(emptyList()) }

    val openAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.openExternalUris(uris)
        }
    }

    val openTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            viewModel.authorizeSafFolder(treeUri)
        }
    }

    val explorerConsumesBack = uiState.isMultiSelectActive || uiState.showRecents || uiState.canGoUp
    RegisterBackConsumer(
        key = "explorer_internal",
        priority = BackPriority.SCREEN_INTERNAL,
        enabled = explorerConsumesBack
    ) {
        when {
            uiState.isMultiSelectActive -> viewModel.clearSelection()
            uiState.showRecents -> viewModel.setShowRecents(false)
            else -> viewModel.navigateUp()
        }
    }
    BackHandler(enabled = explorerConsumesBack) {
        when {
            uiState.isMultiSelectActive -> viewModel.clearSelection()
            uiState.showRecents -> viewModel.setShowRecents(false)
            else -> viewModel.navigateUp()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val memoryStore = LocalUiMemoryStore.current
    val animLevel = LocalAnimationLevel.current
    val coroutineScope = rememberCoroutineScope()
    val explorerHazeState = rememberHazeState()
    val dirMemoryKey = "files/${uiState.currentDirectoryUri ?: "root"}"
    val filesListState = rememberRestorableLazyListState(
        screenKey = dirMemoryKey,
        itemCount = uiState.filteredItems.size,
        findIndexByKey = { key ->
            uiState.filteredItems.indexOfFirst { it.uri == key }.takeIf { it >= 0 }
        }
    )
    val recentsListState = rememberRestorableLazyListState(
        screenKey = "files/recents",
        itemCount = recents.size,
        findIndexByKey = { key ->
            recents.indexOfFirst { it.uri == key }.takeIf { it >= 0 }
        }
    )
    val isFilesScrolled by remember {
        derivedStateOf {
            if (uiState.showRecents) {
                recentsListState.firstVisibleItemIndex > 0 || recentsListState.firstVisibleItemScrollOffset > 8
            } else {
                filesListState.firstVisibleItemIndex > 0 || filesListState.firstVisibleItemScrollOffset > 8
            }
        }
    }
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = bottomOverlayPadding)
            )
        },
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Cabecera y acciones rápidas con vidrio sutil al hacer scroll
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .zephyrGlassSurface(
                        hazeState = explorerHazeState,
                        surfaceType = ZephyrGlassSurfaceType.BAR,
                        isActive = isFilesScrolled,
                        tintColor = MaterialTheme.colorScheme.surfaceContainer,
                        fallbackColor = MaterialTheme.colorScheme.surface,
                        borderWidth = if (isFilesScrolled) 0.5.dp else 0.dp,
                        progressive = HazeProgressive.verticalGradient(
                            startIntensity = 1f,
                            endIntensity = 0.72f
                        )
                    )
                    .padding(
                        start = if (onOpenDrawer != null) 4.dp else 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = 6.dp
                    )
            ) {
                SectionBackButton(testTag = "explorer_back_button")
                if (onOpenDrawer != null) {
                    IconButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("explorer_open_drawer_button")
                    ) {
                        AppVectorIcon(AppIcon.MENU, contentDescription = "Abrir menú lateral")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            coroutineScope.launch {
                                if (uiState.showRecents) {
                                    scrollToTopAndClearMemory(
                                        recentsListState,
                                        memoryStore,
                                        "files/recents",
                                        animLevel != AnimationLevel.OFF
                                    )
                                } else {
                                    scrollToTopAndClearMemory(
                                        filesListState,
                                        memoryStore,
                                        dirMemoryKey,
                                        animLevel != AnimationLevel.OFF
                                    )
                                }
                            }
                        }
                ) {
                    Text(
                        text = "Explorador",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Interno, SD/USB y carpetas externas",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { viewModel.refreshRoots(); viewModel.refreshCurrentDirectory() },
                    modifier = Modifier.testTag("explorer_refresh_button")
                ) {
                    AppVectorIcon(AppIcon.REFRESH, contentDescription = "Actualizar")
                }
                IconButton(
                    onClick = { showCreateFolderDialog = true },
                    enabled = uiState.currentDirectoryUri != null && !uiState.showRecents,
                    modifier = Modifier.testTag("explorer_new_folder_button")
                ) {
                    AppVectorIcon(AppIcon.CREATE_NEW_FOLDER, contentDescription = "Nueva carpeta")
                }
                IconButton(
                    onClick = { openAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
                    modifier = Modifier.testTag("explorer_open_external_button")
                ) {
                    AppVectorIcon(AppIcon.AUDIO_FILE, contentDescription = "Abrir audio externo")
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .hazeSource(state = explorerHazeState, zIndex = 0f)
                    .padding(horizontal = 12.dp)
            ) {

            // Chips de raíces de almacenamiento + Carpeta SAF + Recientes
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                FilterChip(
                    selected = uiState.showRecents,
                    onClick = { viewModel.setShowRecents(!uiState.showRecents) },
                    label = { Text("Recientes (${recents.size})") },
                    leadingIcon = { AppVectorIcon(AppIcon.HISTORY, null, size = 16.dp) },
                    modifier = Modifier.testTag("explorer_recents_chip")
                )

                uiState.roots.forEach { root ->
                    val isSelected = !uiState.showRecents && uiState.activeRoot?.uri == root.uri
                    val icon = when (root.kind) {
                        ExplorerRootKind.INTERNAL, ExplorerRootKind.APP_SANDBOX -> AppIcon.STORAGE
                        ExplorerRootKind.EXTERNAL_SD -> AppIcon.SD_STORAGE
                        ExplorerRootKind.SAF_FOLDER -> AppIcon.FOLDER_OPEN
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.selectRoot(root) },
                        label = { Text(root.label) },
                        leadingIcon = { AppVectorIcon(icon, null, size = 16.dp) }
                    )
                }

                AssistChip(
                    onClick = { openTreeLauncher.launch(null) },
                    label = { Text("+ Carpeta SAF") },
                    leadingIcon = { AppVectorIcon(AppIcon.FOLDER, null, size = 16.dp) },
                    modifier = Modifier.testTag("explorer_add_saf_chip")
                )
            }

            // Barra de ruta y filtros (cuando no está en Recientes)
            if (!uiState.showRecents) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    if (uiState.canGoUp) {
                        IconButton(
                            onClick = { viewModel.navigateUp() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            AppVectorIcon(AppIcon.ARROW_BACK, contentDescription = "Subir carpeta")
                        }
                    }
                    uiState.breadcrumbs.forEachIndexed { idx, (_, label) ->
                        val isLast = idx == uiState.breadcrumbs.lastIndex
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                            color = if (isLast) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clickable { viewModel.navigateToBreadcrumb(idx) }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        if (!isLast) {
                            AppVectorIcon(
                                AppIcon.CHEVRON_RIGHT,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                size = 16.dp
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = { viewModel.updateSearchQuery(it) },
                        placeholder = { Text("Filtrar archivos...") },
                        leadingIcon = { AppVectorIcon(AppIcon.SEARCH, null) },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                    AppVectorIcon(AppIcon.CLOSE, contentDescription = "Limpiar filtro")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = uiState.audioOnly,
                        onClick = { viewModel.toggleAudioOnlyFilter() },
                        label = { Text("Solo audio") }
                    )
                }

                // Importar carpeta SAF actual a la biblioteca Room si aún no está indexada
                val activeRoot = uiState.activeRoot
                if (activeRoot != null &&
                    activeRoot.kind == ExplorerRootKind.SAF_FOLDER &&
                    !activeRoot.isLibraryFolder
                ) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { viewModel.importRootToLibrary(activeRoot) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AppVectorIcon(AppIcon.LIBRARY_ADD, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Indexar '${activeRoot.label}' en Biblioteca MuZicBit")
                    }
                }
            }

            // Banner de transferencia pendiente (Copiar / Mover)
            uiState.pendingTransfer?.let { transfer ->
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${if (transfer.move) "Mover" else "Copiar"} ${transfer.items.size} elemento(s)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.cancelPendingTransfer() }) { Text("Cancelar") }
                        Button(
                            onClick = { viewModel.executeTransferToCurrentDirectory() },
                            enabled = !uiState.showRecents && uiState.currentDirectoryUri != null
                        ) {
                            AppVectorIcon(AppIcon.PASTE, null, size = 16.dp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pegar aquí")
                        }
                    }
                }
            }

            // Barra contextual de selección múltiple
            if (uiState.isMultiSelectActive && !uiState.showRecents) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${uiState.selectedUris.size} sel.",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        IconButton(onClick = { viewModel.selectAllAudioInFolder() }) {
                            AppVectorIcon(AppIcon.SELECT_ALL, contentDescription = "Seleccionar todo el audio")
                        }
                        IconButton(onClick = { viewModel.playSelectedItems() }) {
                            AppVectorIcon(AppIcon.PLAY, contentDescription = "Reproducir selección")
                        }
                        IconButton(onClick = { viewModel.addSelectedToQueue() }) {
                            AppVectorIcon(AppIcon.QUEUE, contentDescription = "Añadir selección a cola")
                        }
                        IconButton(onClick = { viewModel.stageTransfer(uiState.selectedItems, move = false) }) {
                            AppVectorIcon(AppIcon.COPY, contentDescription = "Copiar")
                        }
                        IconButton(onClick = { viewModel.stageTransfer(uiState.selectedItems, move = true) }) {
                            AppVectorIcon(AppIcon.MOVE_FILE, contentDescription = "Mover")
                        }
                        IconButton(onClick = { deleteConfirmTargets = uiState.selectedItems }) {
                            AppVectorIcon(
                                AppIcon.DELETE,
                                contentDescription = "Eliminar selección",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        TextButton(onClick = { viewModel.clearSelection() }) { Text("Cancelar") }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Contenido principal: Recientes o Listado de archivos
            if (uiState.showRecents) {
                ExplorerRecentsContent(
                    recents = recents,
                    listState = recentsListState,
                    onPlayRecent = { viewModel.playRecentEntry(it) },
                    onRemoveRecent = { viewModel.removeRecent(it.uri) },
                    onClearAll = { viewModel.clearRecents() },
                    modifier = Modifier.weight(1f)
                )
            } else if (uiState.isLoading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    var loadTimedOut by remember { mutableStateOf(false) }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        OrbStatus(
                            state = OrbState.SHAPING,
                            orbSize = 36.dp,
                            label = "Cargando archivos…",
                            active = true,
                            timeoutMs = 15_000L,
                            onTimeout = { loadTimedOut = true }
                        )
                        if (loadTimedOut) {
                            OutlinedButton(
                                onClick = {
                                    loadTimedOut = false
                                    viewModel.refreshCurrentDirectory()
                                }
                            ) {
                                Text("Reintentar")
                            }
                        }
                    }
                }
            } else if (uiState.errorMessage != null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = uiState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { openTreeLauncher.launch(null) }) {
                            AppVectorIcon(AppIcon.FOLDER_OPEN, null, size = 18.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Autorizar carpeta con SAF")
                        }
                    }
                }
            } else {
                val displayed = uiState.filteredItems
                if (displayed.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Carpeta vacía o sin archivos coincidentes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        state = filesListState,
                        contentPadding = PaddingValues(bottom = bottomOverlayPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        items(displayed, key = { it.uri }, contentType = { if (it.isDirectory) "explorer_dir_row" else "explorer_file_row" }) { item ->
                            ExplorerItemRow(
                                item = item,
                                selectionMode = uiState.isMultiSelectActive,
                                isSelected = item.uri in uiState.selectedUris,
                                sizeText = if (item.isDirectory) "Carpeta" else Formatter.formatShortFileSize(context, item.sizeBytes),
                                onClick = {
                                    if (uiState.isMultiSelectActive) {
                                        viewModel.toggleSelection(item.uri)
                                    } else if (item.isDirectory) {
                                        viewModel.openDirectory(item)
                                    } else if (item.isAudio) {
                                        viewModel.playAudioItem(item)
                                    } else {
                                        viewModel.toggleSelection(item.uri)
                                    }
                                },
                                onLongClick = { viewModel.toggleSelection(item.uri) },
                                onPlay = { viewModel.playAudioItem(item) },
                                onAddToQueue = { viewModel.addItemToQueue(item) },
                                onRename = { renameTarget = item },
                                onCopy = { viewModel.stageTransfer(listOf(item), move = false) },
                                onMove = { viewModel.stageTransfer(listOf(item), move = true) },
                                onDelete = { deleteConfirmTargets = listOf(item) }
                            )
                        }
                    }
                }
            }
            }
        }
    }

    // Diálogo: Crear nueva carpeta
    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("Nueva carpeta") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre de la carpeta") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createFolder(name)
                        showCreateFolderDialog = false
                    },
                    enabled = name.isNotBlank()
                ) { Text("Crear") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("Cancelar") }
            }
        )
    }

    // Diálogo: Renombrar archivo o carpeta
    renameTarget?.let { target ->
        var newName by remember(target.uri) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renombrar") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Nuevo nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameItem(target, newName)
                        renameTarget = null
                    },
                    enabled = newName.isNotBlank() && newName != target.name
                ) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancelar") }
            }
        )
    }

    // Diálogo: Confirmación de eliminación
    if (deleteConfirmTargets.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { deleteConfirmTargets = emptyList() },
            title = { Text("Confirmar eliminación") },
            text = {
                val desc = if (deleteConfirmTargets.size == 1) {
                    "¿Eliminar permanentemente '${deleteConfirmTargets.first().name}' del almacenamiento?"
                } else {
                    "¿Eliminar permanentemente ${deleteConfirmTargets.size} elementos seleccionados?"
                }
                Text(desc)
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        val targets = deleteConfirmTargets
                        deleteConfirmTargets = emptyList()
                        viewModel.deleteItems(targets)
                    }
                ) { Text("Eliminar") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTargets = emptyList() }) { Text("Cancelar") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerItemRow(
    item: ExplorerItem,
    selectionMode: Boolean,
    isSelected: Boolean,
    sizeText: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPlay: () -> Unit,
    onAddToQueue: () -> Unit,
    onRename: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val bgColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        color = bgColor,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 22.dp,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }

            AppVectorIcon(
                icon = when {
                    item.isDirectory -> AppIcon.FOLDER
                    item.isAudio -> AppIcon.AUDIO_FILE
                    else -> AppIcon.DESCRIPTION
                },
                contentDescription = null,
                tint = when {
                    item.isDirectory -> MaterialTheme.colorScheme.primary
                    item.isAudio -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                size = 30.dp
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (item.isDirectory || item.isAudio) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (item.extension.isNotBlank()) {
                        AudioQualityBadge(text = item.extension.uppercase(), isHiRes = item.isAudio)
                    }
                    if (item.isInLibrary) {
                        AudioQualityBadge(text = "En biblioteca", isHiRes = true)
                    }
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!selectionMode) {
                if (item.isAudio) {
                    IconButton(onClick = onPlay, modifier = Modifier.size(44.dp)) {
                        AppVectorIcon(AppIcon.PLAY, contentDescription = "Reproducir", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(44.dp)) {
                        AppVectorIcon(AppIcon.MORE_VERT, contentDescription = "Acciones de archivo")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (item.isAudio) {
                            DropdownMenuItem(
                                text = { Text("Reproducir") },
                                leadingIcon = { AppVectorIcon(AppIcon.PLAY, null, size = 20.dp) },
                                onClick = { menuExpanded = false; onPlay() }
                            )
                            DropdownMenuItem(
                                text = { Text("Añadir a la cola") },
                                leadingIcon = { AppVectorIcon(AppIcon.QUEUE, null, size = 20.dp) },
                                onClick = { menuExpanded = false; onAddToQueue() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Renombrar") },
                            leadingIcon = { AppVectorIcon(AppIcon.RENAME, null, size = 20.dp) },
                            onClick = { menuExpanded = false; onRename() }
                        )
                        DropdownMenuItem(
                            text = { Text("Copiar a...") },
                            leadingIcon = { AppVectorIcon(AppIcon.COPY, null, size = 20.dp) },
                            onClick = { menuExpanded = false; onCopy() }
                        )
                        DropdownMenuItem(
                            text = { Text("Mover a...") },
                            leadingIcon = { AppVectorIcon(AppIcon.MOVE_FILE, null, size = 20.dp) },
                            onClick = { menuExpanded = false; onMove() }
                        )
                        DropdownMenuItem(
                            text = { Text("Eliminar", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { AppVectorIcon(AppIcon.DELETE, null, tint = MaterialTheme.colorScheme.error, size = 20.dp) },
                            onClick = { menuExpanded = false; onDelete() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplorerRecentsContent(
    recents: List<ExplorerRecentEntry>,
    listState: LazyListState,
    onPlayRecent: (ExplorerRecentEntry) -> Unit,
    onRemoveRecent: (ExplorerRecentEntry) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Archivos abiertos recientemente",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (recents.isNotEmpty()) {
                TextButton(onClick = onClearAll) { Text("Limpiar") }
            }
        }
        if (recents.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Aún no has abierto archivos desde el explorador.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val bottomClearance = LocalBottomOverlayPadding.current + 16.dp
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = bottomClearance),
                modifier = Modifier.fillMaxSize()
            ) {
                items(recents, key = { it.uri }, contentType = { "explorer_recent_row" }) { entry ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayRecent(entry) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            AppVectorIcon(
                                AppIcon.AUDIO_FILE,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.folderLabel} • ${entry.extension.uppercase()} • ${Formatter.formatShortFileSize(context, entry.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onRemoveRecent(entry) }) {
                                AppVectorIcon(AppIcon.CLOSE, contentDescription = "Quitar de recientes")
                            }
                        }
                    }
                }
            }
        }
    }
}
