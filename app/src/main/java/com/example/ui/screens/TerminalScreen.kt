package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.CapabilityIds
import com.example.experience.FeatureStability
import com.example.terminal.TerminalOutputType
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.StabilityBadge
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TerminalBg
import com.example.ui.theme.TerminalBorder
import com.example.ui.theme.TerminalCyan
import com.example.ui.theme.TerminalGreen
import com.example.ui.theme.TerminalPrompt
import com.example.ui.theme.TerminalRed
import com.example.ui.viewmodel.TerminalViewModel

/**
 * Pantalla "Terminal" integrada en Zephyr.
 * Permite personalizar tema, acentos, EQ, rejilla, pestañas, crossfade, escaneo y scripts .zx
 * en tiempo real mediante comandos simples sincronizados con DataStore.
 */
@Composable
fun TerminalScreen(
    terminalViewModel: TerminalViewModel,
    onAcknowledgeBetaWarning: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val caps = LocalCapabilities.current
    val lines by terminalViewModel.lines.collectAsStateWithLifecycle()
    val history by terminalViewModel.history.collectAsStateWithLifecycle()
    val inputText by terminalViewModel.inputText.collectAsStateWithLifecycle()
    val suggestions by terminalViewModel.suggestions.collectAsStateWithLifecycle()
    val scripts by terminalViewModel.scripts.collectAsStateWithLifecycle()
    val startupScript by terminalViewModel.startupScriptName.collectAsStateWithLifecycle()
    val editingScriptName by terminalViewModel.editingScriptName.collectAsStateWithLifecycle()
    val editingScriptContent by terminalViewModel.editingScriptContent.collectAsStateWithLifecycle()

    var showScriptsModal by remember { mutableStateOf(false) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .padding(bottom = 96.dp)
    ) {
        // Cabecera de Terminal
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Filled.Terminal,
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
                        text = "Terminal Zephyr",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    StabilityBadge(FeatureStability.BETA)
                }
                Text(
                    text = "Inicio automático: $startupScript",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = { showHistorySheet = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Filled.History, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Historial")
            }
            Spacer(modifier = Modifier.width(6.dp))
            Button(
                onClick = {
                    terminalViewModel.refreshScripts()
                    showScriptsModal = true
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("terminal_scripts_button")
            ) {
                Icon(Icons.Filled.Code, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(".zx")
            }
        }

        if (caps.requiresWarning(CapabilityIds.TERMINAL_SHELL)) {
            Spacer(modifier = Modifier.height(6.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Función BETA: los comandos y scripts .zx modifican la app y el DSP en vivo.",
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

        Spacer(modifier = Modifier.height(8.dp))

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
                items(lines, key = { it.id }) { line ->
                    val color = when (line.type) {
                        TerminalOutputType.COMMAND -> TerminalPrompt
                        TerminalOutputType.SUCCESS -> TerminalGreen
                        TerminalOutputType.ERROR -> TerminalRed
                        TerminalOutputType.ACCENT -> TerminalCyan
                        TerminalOutputType.INFO -> Color(0xFFD1D5DB)
                    }
                    Text(
                        text = line.text,
                        color = color,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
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
                                fontFamily = JetBrainsMonoFamily,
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
                        "Ej: theme set amoled | eq preset \"Rock\"",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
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
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Ejecutar comando")
            }
        }
    }

    // Diálogo gestor de scripts (.zx)
    if (showScriptsModal) {
        var newScriptName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showScriptsModal = false },
            title = { Text("Scripts ejecutables (.zx)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Scripts .zx en sandbox estricto: admiten variables (set X 1), alias, condicionales (if/else/endif) y funciones (fn/endfn).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    scripts.forEach { scriptName ->
                        val isStartup = scriptName == startupScript
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        terminalViewModel.openScriptForEditing(scriptName)
                                        showScriptsModal = false
                                        showEditorDialog = true
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(scriptName, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                                    if (isStartup) {
                                        Text(
                                            "Inicio automático",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                IconButton(onClick = { terminalViewModel.submitCommand("script run $scriptName") }) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = "Ejecutar")
                                }
                                IconButton(onClick = { terminalViewModel.setAsStartupScript(scriptName) }) {
                                    Icon(
                                        Icons.Filled.Star,
                                        contentDescription = "Fijar como inicio",
                                        tint = if (isStartup) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (scriptName != "startup.zx") {
                                    IconButton(onClick = { terminalViewModel.deleteScript(scriptName) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Eliminar")
                                    }
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newScriptName,
                        onValueChange = { newScriptName = it },
                        label = { Text("Crear nuevo (ej. noche.zx)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val target = newScriptName.trim().ifBlank { "custom.zx" }
                    terminalViewModel.saveAndOptionallyRunScript(
                        target,
                        """
                        # Script $target (.zx sandbox)
                        set MODO amoled
                        fn aplicar_estilo(tema)
                          theme set ${'$'}tema
                          echo Tema aplicado: ${'$'}tema (dispositivo: ${'$'}ACTIVE_DEVICE)
                        endfn
                        if ${'$'}ACTIVE_DEVICE contains USB
                          lab lufs on
                        else
                          personalize waveform mirrored 56
                        endif
                        aplicar_estilo ${'$'}MODO
                        """.trimIndent() + "\n",
                        runNow = false
                    )
                    newScriptName = ""
                }) { Text("Crear") }
            },
            dismissButton = {
                TextButton(onClick = { showScriptsModal = false }) { Text("Cerrar") }
            }
        )
    }

    // Editor de script .zx
    if (showEditorDialog) {
        var editorText by remember(editingScriptContent) { mutableStateOf(editingScriptContent) }
        AlertDialog(
            onDismissRequest = { showEditorDialog = false },
            title = { Text("Editar $editingScriptName", fontFamily = JetBrainsMonoFamily) },
            text = {
                OutlinedTextField(
                    value = editorText,
                    onValueChange = { editorText = it },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    minLines = 7,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    terminalViewModel.saveAndOptionallyRunScript(editingScriptName, editorText, runNow = true)
                    showEditorDialog = false
                }) { Text("Guardar y ejecutar") }
            },
            dismissButton = {
                TextButton(onClick = {
                    terminalViewModel.saveAndOptionallyRunScript(editingScriptName, editorText, runNow = false)
                    showEditorDialog = false
                }) { Text("Solo guardar") }
            }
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
}
