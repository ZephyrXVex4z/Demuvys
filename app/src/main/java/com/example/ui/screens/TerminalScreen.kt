package com.example.ui.screens

import androidx.compose.foundation.border
import com.example.ui.components.SectionBackButton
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.CapabilityIds
import com.example.experience.FeatureStability
import com.example.model.AppIcon
import com.example.model.FontZone
import com.example.terminal.TerminalOutputType
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.MacrosAndCustomCommandsPanel
import com.example.ui.components.RealTimeLogViewerPanel
import com.example.ui.components.SensitiveOperationPermissionDialog
import com.example.ui.components.StabilityBadge
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.components.ZxScriptEditorPanel
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.LocalFontResolver
import com.example.ui.theme.LocalTypographyConfig
import com.example.ui.theme.TerminalBg
import com.example.ui.theme.TerminalBorder
import com.example.ui.theme.TerminalCyan
import com.example.ui.theme.TerminalGreen
import com.example.ui.theme.TerminalPrompt
import com.example.ui.theme.TerminalRed
import com.example.ui.viewmodel.TerminalViewModel

private enum class ExperimentalWorkspaceTab(val label: String) {
    CONSOLE("Consola"),
    EDITOR("Editor .zx"),
    MACROS("Macros y Comandos"),
    LOGS("Logs")
}

/**
 * Espacio de trabajo Experimental y BETA de Zephyr:
 * Consola restringida, Editor .zx con sandbox y permisos sensibles, Macros/Comandos propios,
 * Visor de logs en tiempo real con registro de errores y restauración de configuración.
 */
@Composable
fun TerminalScreen(
    terminalViewModel: TerminalViewModel,
    onAcknowledgeBetaWarning: () -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val caps = LocalCapabilities.current
    val canScripts = caps.isEnabled(CapabilityIds.ZX_SCRIPTING)
    val canMacros = caps.isEnabled(CapabilityIds.MACROS_CUSTOM_COMMANDS)
    val canLogs = caps.isEnabled(CapabilityIds.LOGS_VIEWER)
    val canAdvancedFonts = caps.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED)
    val typographyConfig = LocalTypographyConfig.current
    val fontResolver = LocalFontResolver.current
    val terminalLineStyle = remember(typographyConfig, canAdvancedFonts) {
        fontResolver.resolveZoneTextStyle(
            baseStyle = androidx.compose.ui.text.TextStyle(
                fontFamily = JetBrainsMonoFamily,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            ),
            zone = FontZone.TERMINAL,
            settings = typographyConfig,
            advancedZonesEnabled = canAdvancedFonts
        )
    }
    val terminalFamily = terminalLineStyle.fontFamily ?: JetBrainsMonoFamily

    val lines by terminalViewModel.lines.collectAsStateWithLifecycle()
    val history by terminalViewModel.history.collectAsStateWithLifecycle()
    val inputText by terminalViewModel.inputText.collectAsStateWithLifecycle()
    val suggestions by terminalViewModel.suggestions.collectAsStateWithLifecycle()
    val scripts by terminalViewModel.scripts.collectAsStateWithLifecycle()
    val startupScript by terminalViewModel.startupScriptName.collectAsStateWithLifecycle()
    val editingScriptName by terminalViewModel.editingScriptName.collectAsStateWithLifecycle()
    val editingScriptContent by terminalViewModel.editingScriptContent.collectAsStateWithLifecycle()
    val sandboxReport by terminalViewModel.sandboxReport.collectAsStateWithLifecycle()
    val scriptLastRunResults by terminalViewModel.scriptLastRunResults.collectAsStateWithLifecycle()
    val liveLogs by terminalViewModel.liveLogs.collectAsStateWithLifecycle()
    val persistedErrors by terminalViewModel.persistedErrorLogs.collectAsStateWithLifecycle()
    val macros by terminalViewModel.macros.collectAsStateWithLifecycle()
    val customCommands by terminalViewModel.customCommands.collectAsStateWithLifecycle()
    val configSnapshots by terminalViewModel.configSnapshots.collectAsStateWithLifecycle()
    val pendingSensitiveAction by terminalViewModel.pendingSensitiveAction.collectAsStateWithLifecycle()
    val statusFeedback by terminalViewModel.statusFeedback.collectAsStateWithLifecycle()
    val orbPreview by terminalViewModel.orbPreview.collectAsStateWithLifecycle()

    val availableTabs = remember(canScripts, canMacros, canLogs) {
        buildList {
            add(ExperimentalWorkspaceTab.CONSOLE)
            if (canScripts) add(ExperimentalWorkspaceTab.EDITOR)
            if (canMacros) add(ExperimentalWorkspaceTab.MACROS)
            if (canLogs) add(ExperimentalWorkspaceTab.LOGS)
        }
    }

    var activeTab by rememberSaveable { mutableStateOf(ExperimentalWorkspaceTab.CONSOLE) }
    LaunchedEffect(availableTabs) {
        if (activeTab !in availableTabs) {
            activeTab = availableTabs.firstOrNull() ?: ExperimentalWorkspaceTab.CONSOLE
        }
    }

    var showHistorySheet by remember { mutableStateOf(false) }
    var showAiKeyDialog by remember { mutableStateOf(false) }
    var aiKeyInput by remember { mutableStateOf("") }

    LaunchedEffect(terminalViewModel.aiKeyDialogRequests) {
        terminalViewModel.aiKeyDialogRequests?.collect {
            aiKeyInput = ""
            showAiKeyDialog = true
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(lines.size, activeTab) {
        if (activeTab == ExperimentalWorkspaceTab.CONSOLE && lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    val bottomOverlayPadding = LocalBottomOverlayPadding.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(
                start = 12.dp,
                top = 10.dp,
                end = 12.dp,
                bottom = bottomOverlayPadding + 8.dp
            )
    ) {
        // Cabecera
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            SectionBackButton(testTag = "terminal_back_button")
            if (onOpenDrawer != null) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("terminal_open_drawer_button")
                ) {
                    AppVectorIcon(AppIcon.MENU, contentDescription = "Abrir menú lateral")
                }
                Spacer(modifier = Modifier.width(2.dp))
            }
            AppVectorIcon(
                AppIcon.TERMINAL,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Terminal y Lab .zx",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    StabilityBadge(FeatureStability.BETA)
                }
                Text(
                    text = "Inicio seguro: $startupScript • Errores: ${persistedErrors.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (configSnapshots.isNotEmpty()) {
                OutlinedButton(
                    onClick = { terminalViewModel.restorePreviousSnapshot("latest") },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("terminal_quick_restore_button")
                ) {
                    AppVectorIcon(AppIcon.RESTORE, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Restaurar")
                }
                Spacer(modifier = Modifier.width(6.dp))
            }
            OutlinedButton(
                onClick = { showHistorySheet = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AppVectorIcon(AppIcon.HISTORY, null, size = 16.dp)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Historial")
            }
        }

        // Selector de pestañas del modo Experimental
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            availableTabs.forEach { tab ->
                val badgeText = if (tab == ExperimentalWorkspaceTab.LOGS && persistedErrors.isNotEmpty()) {
                    "${tab.label} (${persistedErrors.size})"
                } else {
                    tab.label
                }
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    leadingIcon = when (tab) {
                        ExperimentalWorkspaceTab.CONSOLE -> ({ AppVectorIcon(AppIcon.TERMINAL, null, size = 15.dp) })
                        ExperimentalWorkspaceTab.EDITOR -> ({ AppVectorIcon(AppIcon.CODE, null, size = 15.dp) })
                        ExperimentalWorkspaceTab.MACROS -> ({ AppVectorIcon(AppIcon.BOLT, null, size = 15.dp) })
                        ExperimentalWorkspaceTab.LOGS -> ({ AppVectorIcon(AppIcon.BUG_REPORT, null, size = 15.dp) })
                    },
                    label = { Text(badgeText) },
                    modifier = Modifier.testTag("terminal_tab_${tab.name.lowercase()}")
                )
            }
        }

        if (caps.requiresWarning(CapabilityIds.TERMINAL_SHELL)) {
            Spacer(modifier = Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Función BETA: operaciones sensibles pedirán permiso antes de aplicarse y guardarán punto de restauración.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onAcknowledgeBetaWarning) {
                        Text("Entendido")
                    }
                }
            }
        }

        if (!statusFeedback.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = statusFeedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { terminalViewModel.clearStatusFeedback() }) {
                        Text("OK")
                    }
                }
            }
        }

        orbPreview?.let { preview ->
            Spacer(modifier = Modifier.height(6.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("terminal_orb_preview_card")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    ThinkingOrb(
                        state = preview.state,
                        size = 34.dp,
                        label = preview.label,
                        active = true,
                        modifier = Modifier.testTag("terminal_orb_preview_indicator")
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preview.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        val stateDesc = if (preview.stateKey == "responding") {
                            "Respondiendo…"
                        } else {
                            preview.state.labelEs
                        }
                        Text(
                            text = "$stateDesc • ${preview.stateKey} (orb preview clear para cerrar)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    IconButton(
                        onClick = { terminalViewModel.dismissOrbPreview() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("terminal_orb_preview_close")
                    ) {
                        AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cerrar vista previa del orbe")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when (activeTab) {
            ExperimentalWorkspaceTab.CONSOLE -> {
                if (canMacros && macros.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        macros.forEach { macro ->
                            AssistChip(
                                onClick = { terminalViewModel.requestRunMacro(macro) },
                                leadingIcon = {
                                    AppVectorIcon(AppIcon.BOLT, contentDescription = null, size = 14.dp)
                                },
                                label = { Text(macro.name, fontSize = 11.5.sp) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                // Consola oscura monoespaciada
                Surface(
                    color = TerminalBg,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .border(1.dp, TerminalBorder, MaterialTheme.shapes.medium)
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(lines, key = { it.id }, contentType = { "terminal_output_line" }) { line ->
                            val color = when (line.type) {
                                TerminalOutputType.COMMAND -> TerminalPrompt
                                TerminalOutputType.SUCCESS -> TerminalGreen
                                TerminalOutputType.ERROR -> TerminalRed
                                TerminalOutputType.ACCENT -> TerminalCyan
                                TerminalOutputType.INFO -> Color(0xFFD1D5DB)
                            }
                            Text(
                                text = line.text,
                                style = terminalLineStyle.copy(color = color)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Barra de autocompletado interactivo
                if (suggestions.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        suggestions.forEach { hint ->
                            AssistChip(
                                onClick = { terminalViewModel.applySuggestion(hint) },
                                label = {
                                    Text(
                                        text = hint,
                                        fontFamily = terminalFamily,
                                        fontSize = 11.sp
                                    )
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Campo de entrada de comandos
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { terminalViewModel.onInputChanged(it) },
                        placeholder = {
                            Text(
                                "Ej: font list | macro list | logs tail | plugin list",
                                fontFamily = terminalFamily,
                                fontSize = 12.sp
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = terminalFamily),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { terminalViewModel.submitCommand() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("terminal_command_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = { terminalViewModel.submitCommand() },
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("terminal_send_button")
                    ) {
                        AppVectorIcon(AppIcon.SEND, contentDescription = "Ejecutar comando")
                    }
                }
            }

            ExperimentalWorkspaceTab.EDITOR -> {
                ZxScriptEditorPanel(
                    scripts = scripts,
                    startupScriptName = startupScript,
                    editingScriptName = editingScriptName,
                    editingScriptContent = editingScriptContent,
                    sandboxReport = sandboxReport,
                    lastRunResults = scriptLastRunResults,
                    hasRestorePoint = configSnapshots.isNotEmpty(),
                    onSelectScript = { terminalViewModel.openScriptForEditing(it) },
                    onCreateScript = { terminalViewModel.createNewScriptTemplate(it) },
                    onContentChanged = { terminalViewModel.onEditingScriptContentChanged(it) },
                    onSaveScript = { terminalViewModel.saveEditingScript() },
                    onRunScript = { terminalViewModel.requestRunEditingScript(saveBeforeRun = true) },
                    onSetStartup = { terminalViewModel.setAsStartupScript(it) },
                    onDeleteScript = { terminalViewModel.deleteScript(it) },
                    onRestorePreviousConfig = { terminalViewModel.restorePreviousSnapshot("latest") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }

            ExperimentalWorkspaceTab.MACROS -> {
                MacrosAndCustomCommandsPanel(
                    macros = macros,
                    customCommands = customCommands,
                    configSnapshots = configSnapshots,
                    onRunMacro = { terminalViewModel.requestRunMacro(it) },
                    onSaveMacro = { existingId, name, desc, steps ->
                        terminalViewModel.saveMacro(existingId, name, desc, steps)
                    },
                    onDeleteMacro = { terminalViewModel.deleteMacro(it) },
                    onSaveCustomCommand = { name, desc, body ->
                        terminalViewModel.saveCustomCommand(name, desc, body)
                    },
                    onToggleCustomCommand = { name, enabled ->
                        terminalViewModel.toggleCustomCommand(name, enabled)
                    },
                    onDeleteCustomCommand = { terminalViewModel.deleteCustomCommand(it) },
                    onRestoreSnapshot = { terminalViewModel.restorePreviousSnapshot(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }

            ExperimentalWorkspaceTab.LOGS -> {
                RealTimeLogViewerPanel(
                    liveLogs = liveLogs,
                    persistedErrors = persistedErrors,
                    onClearLive = { terminalViewModel.clearLiveLogs() },
                    onClearPersistedErrors = { terminalViewModel.clearPersistedErrors() },
                    onExportOffline = { terminalViewModel.exportLogsOffline() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }

    pendingSensitiveAction?.let { action ->
        SensitiveOperationPermissionDialog(
            action = action,
            onAllow = { terminalViewModel.confirmPendingSensitiveAction() },
            onDeny = { terminalViewModel.dismissPendingSensitiveAction() }
        )
    }

    // Historial de comandos
    if (showHistorySheet) {
        AlertDialog(
            onDismissRequest = { showHistorySheet = false },
            title = { Text("Historial de comandos") },
            text = {
                if (history.isEmpty()) {
                    Text("Aún no has ejecutado comandos.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        history.reversed().take(12).forEach { cmd ->
                            Text(
                                text = cmd,
                                fontFamily = JetBrainsMonoFamily,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        terminalViewModel.onInputChanged(cmd)
                                        activeTab = ExperimentalWorkspaceTab.CONSOLE
                                        showHistorySheet = false
                                    }
                                    .padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistorySheet = false }) { Text("Cerrar") }
            }
        )
    }

    if (showAiKeyDialog) {
        AlertDialog(
            onDismissRequest = {
                aiKeyInput = ""
                showAiKeyDialog = false
            },
            title = { Text("Clave API del Asistente IA") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Tu clave se cifra con AndroidKeyStore AES-256-GCM y nunca se guarda en el historial de la terminal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = aiKeyInput,
                        onValueChange = { aiKeyInput = it },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("terminal_ai_key_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        terminalViewModel.saveAiApiKeyFromDialog(aiKeyInput)
                        aiKeyInput = ""
                        showAiKeyDialog = false
                    },
                    modifier = Modifier.testTag("terminal_ai_key_save")
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        aiKeyInput = ""
                        showAiKeyDialog = false
                    }
                ) {
                    Text("Cancelar")
                }
            }
        )
    }
}
