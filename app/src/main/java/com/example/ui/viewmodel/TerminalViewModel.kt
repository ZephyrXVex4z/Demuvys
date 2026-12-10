package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.experience.CapabilityManager
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogEntry
import com.example.logging.ZephyrLogManager
import com.example.model.ConfigSnapshotSummary
import com.example.model.CustomTerminalCommandDef
import com.example.model.ZephyrMacro
import com.example.terminal.CommandResult
import com.example.terminal.ExperimentalTerminalCommands
import com.example.terminal.OrbPreviewRequest
import com.example.terminal.SensitiveOpNotice
import com.example.terminal.TerminalEngine
import com.example.terminal.TerminalLine
import com.example.terminal.ZxSandboxReport
import com.example.ai.AiAssistantRepository
import com.example.terminal.ZxScriptInterpreter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PendingSensitiveAction {
    val title: String
    val notices: List<SensitiveOpNotice>

    data class RunCommand(
        val rawCommand: String,
        override val notices: List<SensitiveOpNotice>
    ) : PendingSensitiveAction {
        override val title: String get() = "Permiso requerido para ejecutar comando"
    }

    data class RunScript(
        val scriptName: String,
        val content: String,
        val saveBeforeRun: Boolean,
        override val notices: List<SensitiveOpNotice>
    ) : PendingSensitiveAction {
        override val title: String get() = "Permiso requerido para script '$scriptName'"
    }

    data class RunMacro(
        val macro: ZephyrMacro,
        override val notices: List<SensitiveOpNotice>
    ) : PendingSensitiveAction {
        override val title: String get() = "Permiso requerido para macro '${macro.name}'"
    }
}

/**
 * ViewModel de la Terminal integrada, Editor .zx restringido con permisos,
 * Macros, Comandos personalizados, Logs en tiempo real y Snapshots.
 */
class TerminalViewModel(
    private val terminalEngine: TerminalEngine,
    private val scriptRepository: ScriptRepository,
    private val settingsRepository: SettingsRepository,
    private val capabilityManager: CapabilityManager,
    private val logManager: ZephyrLogManager,
    private val backupManager: ZephyrBackupManager,
    private val aiAssistantRepository: AiAssistantRepository? = null
) : ViewModel() {

    val lines: StateFlow<List<TerminalLine>> = terminalEngine.lines
    val history: StateFlow<List<String>> = terminalEngine.history
    val orbPreview: StateFlow<OrbPreviewRequest?> = terminalEngine.orbPreview
    val aiKeyDialogRequests: SharedFlow<Unit>? = terminalEngine.aiKeyDialogRequests
    val liveLogs: StateFlow<List<ZephyrLogEntry>> = logManager.liveLogs
    val persistedErrorLogs: StateFlow<List<ZephyrLogEntry>> = logManager.persistedErrorLogs

    val startupScriptName: StateFlow<String> = settingsRepository.settingsFlow
        .map { it.startupScriptName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "startup.zx")

    val macros: StateFlow<List<ZephyrMacro>> = settingsRepository.settingsFlow
        .map { it.macros }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customCommands: StateFlow<List<CustomTerminalCommandDef>> = settingsRepository.settingsFlow
        .map { it.customCommands }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _scripts = MutableStateFlow<List<String>>(emptyList())
    val scripts: StateFlow<List<String>> = _scripts.asStateFlow()

    private val _editingScriptName = MutableStateFlow("startup.zx")
    val editingScriptName: StateFlow<String> = _editingScriptName.asStateFlow()

    private val _editingScriptContent = MutableStateFlow("")
    val editingScriptContent: StateFlow<String> = _editingScriptContent.asStateFlow()

    private val _sandboxReport = MutableStateFlow<ZxSandboxReport?>(null)
    val sandboxReport: StateFlow<ZxSandboxReport?> = _sandboxReport.asStateFlow()

    private val _scriptLastRunResults = MutableStateFlow<List<CommandResult>>(emptyList())
    val scriptLastRunResults: StateFlow<List<CommandResult>> = _scriptLastRunResults.asStateFlow()

    private val _pendingSensitiveAction = MutableStateFlow<PendingSensitiveAction?>(null)
    val pendingSensitiveAction: StateFlow<PendingSensitiveAction?> = _pendingSensitiveAction.asStateFlow()

    private val _configSnapshots = MutableStateFlow<List<ConfigSnapshotSummary>>(emptyList())
    val configSnapshots: StateFlow<List<ConfigSnapshotSummary>> = _configSnapshots.asStateFlow()

    private val _statusFeedback = MutableStateFlow<String?>(null)
    val statusFeedback: StateFlow<String?> = _statusFeedback.asStateFlow()

    init {
        refreshSuggestions("")
        refreshScripts()
        openScriptForEditing("startup.zx")
        refreshSnapshots()
    }

    fun onInputChanged(text: String) {
        _inputText.value = text
        refreshSuggestions(text)
    }

    private fun refreshSuggestions(text: String) {
        viewModelScope.launch {
            _suggestions.value = terminalEngine.getAutocompleteSuggestions(text)
        }
    }

    fun applySuggestion(suggestion: String) {
        val current = _inputText.value
        val lastSpace = current.lastIndexOf(' ')
        val updated = if (lastSpace == -1) {
            "$suggestion "
        } else {
            current.substring(0, lastSpace + 1) + "$suggestion "
        }
        onInputChanged(updated)
    }

    fun submitCommand(commandOverride: String? = null) {
        val cmd = (commandOverride ?: _inputText.value).trim()
        if (cmd.isEmpty()) return
        if (commandOverride == null) {
            onInputChanged("")
        }
        viewModelScope.launch {
            val sensitive = terminalEngine.inspectSensitiveForCommand(cmd)
            if (sensitive.isNotEmpty()) {
                _pendingSensitiveAction.value = PendingSensitiveAction.RunCommand(cmd, sensitive)
            } else {
                terminalEngine.executeCommand(cmd)
                refreshScripts()
                refreshSnapshots()
            }
        }
    }

    fun confirmPendingSensitiveAction() {
        val action = _pendingSensitiveAction.value ?: return
        _pendingSensitiveAction.value = null
        viewModelScope.launch {
            logManager.i(LogCategory.TERMINAL, "Permisos", "Usuario aprobó operación sensible: ${action.title}")
            when (action) {
                is PendingSensitiveAction.RunCommand -> {
                    terminalEngine.executeCommand(action.rawCommand, saveSnapshotIfSensitive = true)
                    refreshScripts()
                }
                is PendingSensitiveAction.RunScript -> {
                    val name = if (action.saveBeforeRun) {
                        scriptRepository.saveScript(action.scriptName, action.content)
                    } else {
                        action.scriptName
                    }
                    _editingScriptName.value = name
                    val res = terminalEngine.runScriptContentDirect(name, action.content, saveSnapshotFirst = true)
                    _scriptLastRunResults.value = res
                    refreshScripts()
                }
                is PendingSensitiveAction.RunMacro -> {
                    terminalEngine.runMacro(action.macro.id, saveSnapshotFirst = true)
                }
            }
            refreshSnapshots()
        }
    }

    fun dismissPendingSensitiveAction() {
        val action = _pendingSensitiveAction.value ?: return
        _pendingSensitiveAction.value = null
        terminalEngine.recordSensitiveActionDenied(action.title)
        _statusFeedback.value = "Operación sensible cancelada."
    }

    fun refreshScripts() {
        viewModelScope.launch {
            _scripts.value = scriptRepository.listScripts()
        }
    }

    fun openScriptForEditing(name: String) {
        viewModelScope.launch {
            _editingScriptName.value = name
            val content = scriptRepository.readScript(name).orEmpty()
            _editingScriptContent.value = content
            _scriptLastRunResults.value = emptyList()
            _sandboxReport.value = terminalEngine.analyzeScriptContent(content)
        }
    }

    fun onEditingScriptContentChanged(content: String) {
        _editingScriptContent.value = content
        viewModelScope.launch {
            _sandboxReport.value = terminalEngine.analyzeScriptContent(content)
        }
    }

    fun createNewScriptTemplate(rawName: String) {
        viewModelScope.launch {
            val target = rawName.trim().ifBlank { "custom.zx" }
            val template = """
                # Script $target (.zx sandbox estricto)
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
            """.trimIndent() + "\n"
            val savedName = scriptRepository.saveScript(target, template)
            refreshScripts()
            openScriptForEditing(savedName)
            _statusFeedback.value = "Script '$savedName' creado."
        }
    }

    fun saveEditingScript() {
        viewModelScope.launch {
            val name = _editingScriptName.value.ifBlank { "custom.zx" }
            val content = _editingScriptContent.value
            val report = terminalEngine.analyzeScriptContent(content)
            _sandboxReport.value = report
            val savedName = scriptRepository.saveScript(name, content)
            _editingScriptName.value = savedName
            refreshScripts()
            _statusFeedback.value = if (report.isValid) {
                "Script '$savedName' guardado y verificado."
            } else {
                "Script '$savedName' guardado con advertencias de sandbox."
            }
        }
    }

    fun requestRunEditingScript(saveBeforeRun: Boolean = true) {
        viewModelScope.launch {
            val name = _editingScriptName.value.ifBlank { "custom.zx" }
            val content = _editingScriptContent.value
            val report = terminalEngine.analyzeScriptContent(content)
            _sandboxReport.value = report

            if (!report.isValid) {
                val allErrors = report.sandboxErrors + report.unknownCommands
                _scriptLastRunResults.value = allErrors.map { CommandResult(it, isError = true) }
                allErrors.forEach { err ->
                    logManager.w(LogCategory.SCRIPT, name, "Bloqueado por sandbox: $err")
                }
                _statusFeedback.value = "Ejecución bloqueada: corrige los errores de sandbox antes de ejecutar."
                return@launch
            }

            if (report.sensitiveOperations.isNotEmpty()) {
                _pendingSensitiveAction.value = PendingSensitiveAction.RunScript(
                    scriptName = name,
                    content = content,
                    saveBeforeRun = saveBeforeRun,
                    notices = report.sensitiveOperations
                )
            } else {
                val finalName = if (saveBeforeRun) scriptRepository.saveScript(name, content) else name
                _editingScriptName.value = finalName
                val res = terminalEngine.runScriptContentDirect(finalName, content, saveSnapshotFirst = true)
                _scriptLastRunResults.value = res
                refreshScripts()
                refreshSnapshots()
            }
        }
    }

    fun requestRunSavedScript(name: String) {
        viewModelScope.launch {
            val content = scriptRepository.readScript(name).orEmpty()
            val report = terminalEngine.analyzeScriptContent(content)
            if (!report.isValid) {
                _scriptLastRunResults.value = (report.sandboxErrors + report.unknownCommands).map {
                    CommandResult(it, isError = true)
                }
                _statusFeedback.value = "El script '$name' contiene comandos bloqueados por el sandbox."
                return@launch
            }
            if (report.sensitiveOperations.isNotEmpty()) {
                _pendingSensitiveAction.value = PendingSensitiveAction.RunScript(
                    scriptName = name,
                    content = content,
                    saveBeforeRun = false,
                    notices = report.sensitiveOperations
                )
            } else {
                _scriptLastRunResults.value = terminalEngine.runScriptContentDirect(name, content, saveSnapshotFirst = true)
                refreshSnapshots()
            }
        }
    }

    fun setAsStartupScript(name: String) {
        submitCommand("script startup $name")
    }

    fun deleteScript(name: String) {
        submitCommand("script delete $name")
    }

    // === Macros ===
    fun saveMacro(existingId: String?, name: String, description: String, rawSteps: String): Boolean {
        val cleanName = name.trim()
        val steps = rawSteps.lines().flatMap { it.split(";;") }.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanName.isEmpty() || steps.isEmpty()) {
            _statusFeedback.value = "Indica un nombre y al menos un comando válido para la macro."
            return false
        }
        val validator = ZxScriptInterpreter { _, _ -> CommandResult("") }
        for ((idx, step) in steps.withIndex()) {
            val err = validator.validateSandboxLine(step)
            if (err != null) {
                _statusFeedback.value = "Paso ${idx + 1} bloqueado por sandbox: $err"
                logManager.w(LogCategory.SCRIPT, "MacroSandbox", err)
                return false
            }
        }
        viewModelScope.launch {
            val macro = ZephyrMacro(
                id = existingId?.takeIf { it.isNotBlank() } ?: "macro_${System.currentTimeMillis()}",
                name = cleanName,
                description = description.trim(),
                steps = steps
            )
            settingsRepository.saveMacro(macro)
            logManager.i(LogCategory.SCRIPT, "Macro", "Macro '${macro.name}' guardada (${steps.size} pasos).")
            _statusFeedback.value = "Macro '${macro.name}' guardada."
        }
        return true
    }

    fun requestRunMacro(macro: ZephyrMacro) {
        viewModelScope.launch {
            val sensitive = terminalEngine.inspectSensitiveForMacro(macro)
            if (sensitive.isNotEmpty()) {
                _pendingSensitiveAction.value = PendingSensitiveAction.RunMacro(macro, sensitive)
            } else {
                terminalEngine.runMacro(macro.id, saveSnapshotFirst = true)
                refreshSnapshots()
                _statusFeedback.value = "Macro '${macro.name}' ejecutada."
            }
        }
    }

    fun deleteMacro(macro: ZephyrMacro) {
        submitCommand("macro delete \"${macro.name}\"")
    }

    // === Comandos Personalizados ===
    fun saveCustomCommand(name: String, description: String, rawBody: String): Boolean {
        val cleanName = name.trim().lowercase()
        if (!Regex("^[a-zA-Z_][a-zA-Z0-9_-]{1,31}$").matches(cleanName)) {
            _statusFeedback.value = "Nombre de comando inválido (usa 2-32 caracteres alfanuméricos o '_'/'-')."
            return false
        }
        if (terminalEngine.registry.isBuiltIn(cleanName) || cleanName in ExperimentalTerminalCommands.ZX_RESERVED_NAMES) {
            _statusFeedback.value = "'$cleanName' es un comando integrado de Zephyr y no puede sobrescribirse."
            return false
        }
        val body = rawBody.lines().flatMap { it.split(";;") }.map { it.trim() }.filter { it.isNotEmpty() }
        if (body.isEmpty()) {
            _statusFeedback.value = "El comando personalizado debe incluir al menos una línea de comandos."
            return false
        }
        val validator = ZxScriptInterpreter { _, _ -> CommandResult("") }
        for ((idx, line) in body.withIndex()) {
            val err = validator.validateSandboxLine(line)
            if (err != null) {
                _statusFeedback.value = "Línea ${idx + 1} bloqueada por sandbox: $err"
                return false
            }
        }
        viewModelScope.launch {
            val def = CustomTerminalCommandDef(
                name = cleanName,
                syntax = "$cleanName [args...]",
                description = description.trim().ifBlank { "Comando personalizado" },
                bodyLines = body,
                enabled = true
            )
            settingsRepository.saveCustomCommand(def)
            terminalEngine.syncCustomCommandsNow()
            logManager.i(LogCategory.TERMINAL, "CustomCmd", "Comando '$cleanName' guardado.")
            _statusFeedback.value = "Comando '$cleanName' guardado y listo en Terminal."
        }
        return true
    }

    fun toggleCustomCommand(name: String, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setCustomCommandEnabled(name, enabled)
            terminalEngine.syncCustomCommandsNow()
            logManager.i(LogCategory.TERMINAL, "CustomCmd", "Comando '$name' ${if (enabled) "activado" else "desactivado"}.")
        }
    }

    fun deleteCustomCommand(name: String) {
        submitCommand("cmd delete $name")
    }

    // === Logs & Snapshots ===
    fun clearLiveLogs() {
        logManager.clearLiveLogs()
    }

    fun clearPersistedErrors() {
        submitCommand("logs clear-errors")
    }

    fun exportLogsOffline() {
        viewModelScope.launch {
            val fileName = "zephyr_logs_${System.currentTimeMillis()}.txt"
            val file = backupManager.exportTextToLocalFile(fileName, logManager.formatForExport())
            _statusFeedback.value = "Logs exportados en ${file.name}"
        }
    }

    fun refreshSnapshots() {
        viewModelScope.launch {
            _configSnapshots.value = backupManager.listConfigSnapshots()
        }
    }

    fun saveConfigSnapshot(reason: String = "Manual desde Experimental") {
        viewModelScope.launch {
            val snap = backupManager.saveConfigSnapshot(reason, capabilityManager)
            refreshSnapshots()
            _statusFeedback.value = "Configuración guardada (${snap.reason})."
        }
    }

    fun restorePreviousSnapshot(snapshotIdOrLatest: String = "latest") {
        viewModelScope.launch {
            val report = backupManager.restoreConfigSnapshot(snapshotIdOrLatest, capabilityManager)
            refreshSnapshots()
            _statusFeedback.value = report.message
        }
    }

    fun clearStatusFeedback() {
        _statusFeedback.value = null
    }

    fun dismissOrbPreview() {
        terminalEngine.setOrbPreview(null)
    }

    fun saveAiApiKeyFromDialog(rawKey: String): Boolean {
        val repo = aiAssistantRepository ?: return false
        val saved = repo.saveApiKey(rawKey)
        _statusFeedback.value = if (saved) {
            "Clave API guardada de forma cifrada."
        } else {
            "Introduce una clave API válida."
        }
        return saved
    }
}
