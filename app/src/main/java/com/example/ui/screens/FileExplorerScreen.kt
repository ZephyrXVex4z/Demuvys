package com.example.ui.screens

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Storage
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
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.explorer.ExplorerItem
import com.example.data.explorer.ExplorerRootKind
import com.example.model.ExplorerRecentEntry
import com.example.ui.components.AudioQualityBadge
import com.example.ui.viewmodel.FileExplorerViewModel

/**
 * Pantalla "Explorador de archivos" 100% offline:
 * - Navega almacenamiento interno, SD/USB y carpetas autorizadas SAF.
 * - Reproduce archivos externos directamente fuera de Room.
 * - Selección múltiple, crear carpeta, renombrar, copiar, mover, eliminar e historial de recientes.
 */
@Composable
fun FileExplorerScreen(
    viewModel: FileExplorerViewModel,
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

    BackHandler(enabled = uiState.isMultiSelectActive || uiState.showRecents || uiState.canGoUp) {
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp)
                .padding(bottom = 84.dp)
        ) {
            // Cabecera y acciones rápidas
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Explorador",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Interno, SD/USB y carpetas externas",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { viewModel.refreshRoots(); viewModel.refreshCurrentDirectory() },
                    modifier = Modifier.testTag("explorer_refresh_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Actualizar")
                }
                IconButton(
                    onClick = { showCreateFolderDialog = true },
                    enabled = uiState.currentDirectoryUri != null && !uiState.showRecents,
                    modifier = Modifier.testTag("explorer_new_folder_button")
                ) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = "Nueva carpeta")
                }
                IconButton(
                    onClick = { openAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
                    modifier = Modifier.testTag("explorer_open_external_button")
                ) {
                    Icon(Icons.Filled.AudioFile, contentDescription = "Abrir audio externo")
                }
            }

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
                    leadingIcon = { Icon(Icons.Filled.History, null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("explorer_recents_chip")
                )

                uiState.roots.forEach { root ->
                    val isSelected = !uiState.showRecents && uiState.activeRoot?.uri == root.uri
                    val icon = when (root.kind) {
                        ExplorerRootKind.INTERNAL, ExplorerRootKind.APP_SANDBOX -> Icons.Filled.Storage
                        ExplorerRootKind.EXTERNAL_SD -> Icons.Filled.SdStorage
                        ExplorerRootKind.SAF_FOLDER -> Icons.Filled.FolderOpen
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.selectRoot(root) },
                        label = { Text(root.label) },
                        leadingIcon = { Icon(icon, null, modifier = Modifier.size(16.dp)) }
                    )
                }

                AssistChip(
                    onClick = { openTreeLauncher.launch(null) },
                    label = { Text("+ Carpeta SAF") },
                    leadingIcon = { Icon(Icons.Filled.Folder, null, modifier = Modifier.size(16.dp)) },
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
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Subir carpeta")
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
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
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
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                    Icon(Icons.Filled.Clear, contentDescription = "Limpiar filtro")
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
                        Icon(Icons.Filled.LibraryAdd, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Indexar '${activeRoot.label}' en Biblioteca Zephyr")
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
                            Icon(Icons.Filled.ContentPaste, null, modifier = Modifier.size(16.dp))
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
                            Icon(Icons.Filled.SelectAll, contentDescription = "Seleccionar todo el audio")
                        }
                        IconButton(onClick = { viewModel.playSelectedItems() }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Reproducir selección")
                        }
                        IconButton(onClick = { viewModel.addSelectedToQueue() }) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Añadir selección a cola")
                        }
                        IconButton(onClick = { viewModel.stageTransfer(uiState.selectedItems, move = false) }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copiar")
                        }
                        IconButton(onClick = { viewModel.stageTransfer(uiState.selectedItems, move = true) }) {
                            Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Mover")
                        }
                        IconButton(onClick = { deleteConfirmTargets = uiState.selectedItems }) {
                            Icon(
                                Icons.Filled.Delete,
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
                    onPlayRecent = { viewModel.playRecentEntry(it) },
                    onRemoveRecent = { viewModel.removeRecent(it.uri) },
                    onClearAll = { viewModel.clearRecents() },
                    modifier = Modifier.weight(1f)
                )
            } else if (uiState.isLoading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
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
                            Icon(Icons.Filled.FolderOpen, null)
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
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        items(displayed, key = { it.uri }) { item ->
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
                Icon(
                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 10.dp).size(22.dp)
                )
            }

            Icon(
                imageVector = when {
                    item.isDirectory -> Icons.Filled.Folder
                    item.isAudio -> Icons.Filled.AudioFile
                    else -> Icons.Filled.Description
                },
                contentDescription = null,
                tint = when {
                    item.isDirectory -> MaterialTheme.colorScheme.primary
                    item.isAudio -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(30.dp)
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
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Reproducir", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Acciones de archivo")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (item.isAudio) {
                            DropdownMenuItem(
                                text = { Text("Reproducir") },
                                leadingIcon = { Icon(Icons.Filled.PlayArrow, null) },
                                onClick = { menuExpanded = false; onPlay() }
                            )
                            DropdownMenuItem(
                                text = { Text("Añadir a la cola") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                                onClick = { menuExpanded = false; onAddToQueue() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Renombrar") },
                            leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                            onClick = { menuExpanded = false; onRename() }
                        )
                        DropdownMenuItem(
                            text = { Text("Copiar a...") },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                            onClick = { menuExpanded = false; onCopy() }
                        )
                        DropdownMenuItem(
                            text = { Text("Mover a...") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                            onClick = { menuExpanded = false; onMove() }
                        )
                        DropdownMenuItem(
                            text = { Text("Eliminar", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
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
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(recents, key = { it.uri }) { entry ->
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
                            Icon(
                                Icons.Filled.AudioFile,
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
                                Icon(Icons.Filled.Clear, contentDescription = "Quitar de recientes")
                            }
                        }
                    }
                }
            }
        }
    }
}
