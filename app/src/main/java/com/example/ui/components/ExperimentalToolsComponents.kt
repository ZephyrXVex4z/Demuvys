package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.logging.LogCategory
import com.example.logging.LogLevel
import com.example.logging.ZephyrLogEntry
import com.example.model.ConfigSnapshotSummary
import com.example.model.CustomTerminalCommandDef
import com.example.model.ZephyrMacro
import com.example.terminal.CommandResult
import com.example.terminal.SensitiveOpRisk
import com.example.terminal.ZxSandboxReport
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TerminalBg
import com.example.ui.theme.TerminalBorder
import com.example.ui.theme.TerminalCyan
import com.example.ui.theme.TerminalGreen
import com.example.ui.theme.TerminalRed
import com.example.ui.viewmodel.PendingSensitiveAction

/**
 * Diálogo explícito de permiso antes de ejecutar operaciones sensibles en Terminal, scripts .zx o macros.
 */
@Composable
fun SensitiveOperationPermissionDialog(
    action: PendingSensitiveAction,
    onAllow: () -> Unit,
    onDeny: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDeny,
        icon = {
            Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = action.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Se detectaron acciones sensibles dentro del entorno restringido. Antes de continuar se guardará automáticamente un punto de restauración de tu configuración.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                action.notices.forEach { notice ->
                    val isHigh = notice.risk == SensitiveOpRisk.HIGH
                    Surface(
                        color = if (isHigh) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Línea ${notice.lineNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Surface(
                                    color = if (isHigh) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = "Riesgo ${notice.risk.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = notice.commandLine,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = notice.reason,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onAllow,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("sensitive_op_allow_button")
            ) {
                Text("Permitir una vez")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDeny,
                modifier = Modifier.testTag("sensitive_op_deny_button")
            ) {
                Text("Cancelar")
            }
        }
    )
}

/**
 * Visor de logs en tiempo real + archivo histórico persistente de errores.
 */
@Composable
fun RealTimeLogViewerPanel(
    liveLogs: List<ZephyrLogEntry>,
    persistedErrors: List<ZephyrLogEntry>,
    onClearLive: () -> Unit,
    onClearPersistedErrors: () -> Unit,
    onExportOffline: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedLevel by remember { mutableStateOf<LogLevel?>(null) }
    var selectedCategory by remember { mutableStateOf<LogCategory?>(null) }
    var onlyPersistedErrors by remember { mutableStateOf(false) }
    var autoScroll by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var expandedEntryId by remember { mutableStateOf<Long?>(null) }

    val sourceList = if (onlyPersistedErrors) persistedErrors else liveLogs
    val filtered = remember(sourceList, selectedLevel, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        sourceList.filter { entry ->
            (selectedLevel == null || entry.level == selectedLevel) &&
                (selectedCategory == null || entry.category == selectedCategory) &&
                (q.isEmpty() ||
                    entry.message.lowercase().contains(q) ||
                    entry.tag.lowercase().contains(q) ||
                    entry.category.label.lowercase().contains(q))
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(filtered.size, autoScroll, onlyPersistedErrors) {
        if (autoScroll && filtered.isNotEmpty()) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        // Controles superiores
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                selected = !onlyPersistedErrors,
                onClick = { onlyPersistedErrors = false },
                label = { Text("En vivo (${liveLogs.size})") },
                modifier = Modifier.testTag("logs_mode_live")
            )
            FilterChip(
                selected = onlyPersistedErrors,
                onClick = { onlyPersistedErrors = true },
                label = { Text("Errores guardados (${persistedErrors.size})") },
                modifier = Modifier.testTag("logs_mode_errors")
            )
            FilterChip(
                selected = autoScroll,
                onClick = { autoScroll = !autoScroll },
                leadingIcon = {
                    Icon(
                        if (autoScroll) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(if (autoScroll) "Auto" else "Pausa") }
            )
        }

        // Filtros de nivel
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                selected = selectedLevel == null,
                onClick = { selectedLevel = null },
                label = { Text("Todos") }
            )
            listOf(LogLevel.INFO, LogLevel.WARN, LogLevel.ERROR, LogLevel.DEBUG).forEach { lvl ->
                FilterChip(
                    selected = selectedLevel == lvl,
                    onClick = { selectedLevel = if (selectedLevel == lvl) null else lvl },
                    label = { Text(lvl.label) }
                )
            }
        }

        // Filtros de categoría
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("Todas categorías") }
            )
            LogCategory.entries.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                    label = { Text(cat.label) }
                )
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Filtrar logs por mensaje o etiqueta...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("logs_search_input")
        )

        // Consola de logs
        Surface(
            color = TerminalBg,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(min = 200.dp, max = 420.dp)
                .border(1.dp, TerminalBorder, MaterialTheme.shapes.medium)
        ) {
            if (filtered.isEmpty()) {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                ) {
                    Text(
                        text = if (onlyPersistedErrors) {
                            "No hay errores ni advertencias guardadas."
                        } else {
                            "Sin eventos que coincidan con el filtro."
                        },
                        color = Color(0xFF9CA3AF),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { "${onlyPersistedErrors}_${it.id}" }) { entry ->
                        val levelColor = when (entry.level) {
                            LogLevel.ERROR -> TerminalRed
                            LogLevel.WARN -> Color(0xFFFBBF24)
                            LogLevel.INFO -> TerminalGreen
                            LogLevel.DEBUG -> TerminalCyan
                        }
                        val expanded = expandedEntryId == entry.id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !entry.stackTraceSummary.isNullOrBlank()) {
                                    expandedEntryId = if (expanded) null else entry.id
                                }
                        ) {
                            Text(
                                text = "[${if (onlyPersistedErrors) entry.formattedDateTimestamp() else entry.formattedTimestamp()}] [${entry.level.label}] [${entry.category.label}/${entry.tag}]",
                                color = levelColor,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = entry.message,
                                color = Color(0xFFE5E7EB),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            if (!entry.stackTraceSummary.isNullOrBlank()) {
                                Text(
                                    text = if (expanded) entry.stackTraceSummary else "Toca para ver traza del error...",
                                    color = if (expanded) Color(0xFFFCA5A5) else Color(0xFF9CA3AF),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Acciones
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onExportOffline,
                modifier = Modifier
                    .weight(1f)
                    .testTag("logs_export_button")
            ) {
                Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Exportar")
            }
            OutlinedButton(
                onClick = if (onlyPersistedErrors) onClearPersistedErrors else onClearLive,
                modifier = Modifier
                    .weight(1f)
                    .testTag("logs_clear_button")
            ) {
                Icon(Icons.Filled.Delete, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (onlyPersistedErrors) "Borrar errores" else "Limpiar vista")
            }
        }
    }
}

/**
 * Editor dedicado de scripts .zx con verificación en vivo de sandbox y permiso previo para ops sensibles.
 */
@Composable
fun ZxScriptEditorPanel(
    scripts: List<String>,
    startupScriptName: String,
    editingScriptName: String,
    editingScriptContent: String,
    sandboxReport: ZxSandboxReport?,
    lastRunResults: List<CommandResult>,
    hasRestorePoint: Boolean,
    onSelectScript: (String) -> Unit,
    onCreateScript: (String) -> Unit,
    onContentChanged: (String) -> Unit,
    onSaveScript: () -> Unit,
    onRunScript: () -> Unit,
    onSetStartup: (String) -> Unit,
    onDeleteScript: (String) -> Unit,
    onRestorePreviousConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showNewDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    val isStartup = editingScriptName == startupScriptName

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.verticalScroll(rememberScrollState())
    ) {
        // Selector de archivos .zx
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            scripts.forEach { scriptName ->
                FilterChip(
                    selected = scriptName == editingScriptName,
                    onClick = { onSelectScript(scriptName) },
                    leadingIcon = if (scriptName == startupScriptName) {
                        { Icon(Icons.Filled.Star, contentDescription = "Inicio", modifier = Modifier.size(14.dp)) }
                    } else null,
                    label = { Text(scriptName, fontFamily = JetBrainsMonoFamily, fontSize = 12.sp) }
                )
            }
            AssistChip(
                onClick = { showNewDialog = true },
                leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Nuevo .zx") },
                modifier = Modifier.testTag("zx_editor_new_button")
            )
        }

        // Barra superior del archivo activo
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = editingScriptName,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = isStartup,
                onClick = { onSetStartup(if (isStartup) "none" else editingScriptName) },
                leadingIcon = { Icon(Icons.Filled.Star, null, modifier = Modifier.size(14.dp)) },
                label = { Text(if (isStartup) "Auto-inicio ON" else "Fijar inicio") }
            )
            if (editingScriptName != "startup.zx") {
                IconButton(onClick = { onDeleteScript(editingScriptName) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Eliminar script")
                }
            }
        }

        // Chips de inserción rápida .zx
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            listOf(
                "set VAR valor" to "set MODO \"amoled\"\n",
                "if/endif" to "if \$ACTIVE_DEVICE contains USB\n  lab lufs on\nendif\n",
                "fn/endfn" to "fn mi_perfil(tema)\n  theme set \$tema\nendfn\n",
                "eq preset" to "eq preset \"Rock\"\n",
                "echo" to "echo \"Pista: \$SONG_TITLE\"\n"
            ).forEach { (label, snippet) ->
                AssistChip(
                    onClick = {
                        val sep = if (editingScriptContent.isEmpty() || editingScriptContent.endsWith("\n")) "" else "\n"
                        onContentChanged(editingScriptContent + sep + snippet)
                    },
                    label = { Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) }
                )
            }
        }

        // Editor monoespaciado
        OutlinedTextField(
            value = editingScriptContent,
            onValueChange = onContentChanged,
            label = { Text("Código Zephyr Script (.zx • Sandbox restringido)") },
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontFamily = JetBrainsMonoFamily,
                lineHeight = 18.sp
            ),
            minLines = 8,
            maxLines = 15,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("zx_script_editor_input")
        )

        // Banner de estado del Sandbox
        sandboxReport?.let { rep ->
            val hasBlockErrors = !rep.isValid
            val hasSensitive = rep.sensitiveOperations.isNotEmpty()
            val containerColor = when {
                hasBlockErrors -> MaterialTheme.colorScheme.errorContainer
                hasSensitive -> MaterialTheme.colorScheme.tertiaryContainer
                else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            }
            val contentColor = when {
                hasBlockErrors -> MaterialTheme.colorScheme.onErrorContainer
                hasSensitive -> MaterialTheme.colorScheme.onTertiaryContainer
                else -> MaterialTheme.colorScheme.onPrimaryContainer
            }
            Surface(
                color = containerColor,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("zx_sandbox_status_banner")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (hasBlockErrors || hasSensitive) Icons.Filled.WarningAmber else Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = when {
                                hasBlockErrors -> "Bloqueado por sandbox (${rep.sandboxErrors.size + rep.unknownCommands.size} incidencias)"
                                hasSensitive -> "Sandbox válido • ${rep.sensitiveOperations.size} operación(es) sensible(s) requerirán permiso"
                                else -> "Sandbox válido (${rep.totalLines} líneas restringidas a comandos Zephyr)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = contentColor
                        )
                    }
                    (rep.sandboxErrors + rep.unknownCommands).take(4).forEach { err ->
                        Text(
                            text = "• $err",
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor,
                            fontFamily = JetBrainsMonoFamily
                        )
                    }
                    if (!hasBlockErrors && hasSensitive) {
                        rep.sensitiveOperations.take(3).forEach { op ->
                            Text(
                                text = "• L${op.lineNumber}: ${op.commandLine} (${op.risk.label})",
                                style = MaterialTheme.typography.bodySmall,
                                color = contentColor,
                                fontFamily = JetBrainsMonoFamily
                            )
                        }
                    }
                }
            }
        }

        // Botones de acción
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onSaveScript,
                modifier = Modifier
                    .weight(1f)
                    .testTag("zx_editor_save_button")
            ) {
                Icon(Icons.Filled.Save, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Guardar")
            }
            Button(
                onClick = onRunScript,
                enabled = sandboxReport?.isValid != false,
                modifier = Modifier
                    .weight(1f)
                    .testTag("zx_editor_run_button")
            ) {
                Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Ejecutar .zx")
            }
        }

        if (hasRestorePoint) {
            OutlinedButton(
                onClick = onRestorePreviousConfig,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("zx_editor_restore_snapshot_button")
            ) {
                Icon(Icons.Filled.Restore, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Restaurar configuración anterior")
            }
        }

        if (lastRunResults.isNotEmpty()) {
            Surface(
                color = TerminalBg,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TerminalBorder, MaterialTheme.shapes.small)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Text(
                        text = "Salida reciente de $editingScriptName:",
                        color = TerminalCyan,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    lastRunResults.forEach { r ->
                        if (r.message.isNotBlank()) {
                            Text(
                                text = r.message,
                                color = if (r.isError) TerminalRed else TerminalGreen,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            title = { Text("Nuevo script .zx") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Nombre (ej. noche.zx)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onCreateScript(newName)
                    newName = ""
                    showNewDialog = false
                }) { Text("Crear") }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

/**
 * Panel de Macros reutilizables y Comandos Personalizados de la Terminal.
 */
@Composable
fun MacrosAndCustomCommandsPanel(
    macros: List<ZephyrMacro>,
    customCommands: List<CustomTerminalCommandDef>,
    configSnapshots: List<ConfigSnapshotSummary>,
    onRunMacro: (ZephyrMacro) -> Unit,
    onSaveMacro: (existingId: String?, name: String, desc: String, rawSteps: String) -> Boolean,
    onDeleteMacro: (ZephyrMacro) -> Unit,
    onSaveCustomCommand: (name: String, desc: String, rawBody: String) -> Boolean,
    onToggleCustomCommand: (String, Boolean) -> Unit,
    onDeleteCustomCommand: (String) -> Unit,
    onRestoreSnapshot: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingMacro by remember { mutableStateOf<ZephyrMacro?>(null) }
    var showMacroDialog by remember { mutableStateOf(false) }
    var showCmdDialog by remember { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.verticalScroll(rememberScrollState())
    ) {
        // Sección 1: Macros
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Macros rápidas (${macros.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Secuencias multipaso ejecutables en 1 toque o con 'macro run'.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    editingMacro = null
                    showMacroDialog = true
                },
                modifier = Modifier.testTag("create_macro_button")
            ) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Macro")
            }
        }

        if (macros.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Text(
                    text = "Aún no tienes macros. Crea una secuencia como cambiar EQ + tema AMOLED + crossfade en un toque.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            macros.forEach { macro ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(macro.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (macro.description.isNotBlank()) {
                                Text(macro.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                text = macro.steps.joinToString(" ;; "),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2
                            )
                        }
                        IconButton(onClick = { onRunMacro(macro) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Ejecutar macro")
                        }
                        IconButton(onClick = {
                            editingMacro = macro
                            showMacroDialog = true
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Editar macro")
                        }
                        IconButton(onClick = { onDeleteMacro(macro) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Eliminar macro")
                        }
                    }
                }
            }
        }

        HorizontalDivider()

        // Sección 2: Comandos Personalizados
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Comandos personalizados (${customCommands.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Comandos propios disponibles en la Terminal y en scripts .zx (con sandbox).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = { showCmdDialog = true },
                modifier = Modifier.testTag("create_custom_cmd_button")
            ) {
                Icon(Icons.Filled.Code, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Comando")
            }
        }

        if (customCommands.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Text(
                    text = "Sin comandos propios aún. Por ejemplo: crea 'modo_estudio' para activar EQ Plano + LUFS + onda.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            customCommands.forEach { cmd ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "> ${cmd.name}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(cmd.description, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = cmd.bodyLines.joinToString(" ;; "),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        Switch(
                            checked = cmd.enabled,
                            onCheckedChange = { onToggleCustomCommand(cmd.name, it) }
                        )
                        IconButton(onClick = { onDeleteCustomCommand(cmd.name) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Eliminar comando")
                        }
                    }
                }
            }
        }

        if (configSnapshots.isNotEmpty()) {
            HorizontalDivider()
            OutlinedButton(
                onClick = { onRestoreSnapshot("latest") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Restore, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Restaurar configuración anterior (${configSnapshots.first().formattedTime()})")
            }
        }
    }

    if (showMacroDialog) {
        var name by remember(editingMacro) { mutableStateOf(editingMacro?.name.orEmpty()) }
        var desc by remember(editingMacro) { mutableStateOf(editingMacro?.description.orEmpty()) }
        var steps by remember(editingMacro) {
            mutableStateOf(editingMacro?.steps?.joinToString("\n").orEmpty())
        }
        AlertDialog(
            onDismissRequest = { showMacroDialog = false },
            title = { Text(if (editingMacro == null) "Nueva macro" else "Editar macro") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nombre (ej. Modo Noche)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Descripción opcional") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = steps,
                        onValueChange = { steps = it },
                        label = { Text("Comandos Zephyr (uno por línea)") },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        minLines = 4,
                        maxLines = 8
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (onSaveMacro(editingMacro?.id, name, desc, steps)) {
                        showMacroDialog = false
                    }
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showMacroDialog = false }) { Text("Cancelar") }
            }
        )
    }

    if (showCmdDialog) {
        var cmdName by remember { mutableStateOf("") }
        var cmdDesc by remember { mutableStateOf("") }
        var cmdBody by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCmdDialog = false },
            title = { Text("Nuevo comando personalizado") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Se registrará como comando nativo dentro del sandbox. No puede sobrescribir comandos integrados.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = cmdName,
                        onValueChange = { cmdName = it },
                        label = { Text("Nombre (ej. modo_usb)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cmdDesc,
                        onValueChange = { cmdDesc = it },
                        label = { Text("Descripción") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cmdBody,
                        onValueChange = { cmdBody = it },
                        label = { Text("Comandos a ejecutar (uno por línea)") },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        minLines = 4,
                        maxLines = 8
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (onSaveCustomCommand(cmdName, cmdDesc, cmdBody)) {
                        showCmdDialog = false
                    }
                }) { Text("Crear comando") }
            },
            dismissButton = {
                TextButton(onClick = { showCmdDialog = false }) { Text("Cancelar") }
            }
        )
    }
}
