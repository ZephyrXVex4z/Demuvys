package com.example.terminal

import android.content.Context
import com.example.ai.AiAssistantRepository
import com.example.audio.AudioDeviceMonitor
import com.example.audio.HearingProtectionManager
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.cast.ZephyrCastManager
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.DjDao
import com.example.data.icons.IconPackManager
import com.example.data.memory.UiMemoryStore
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.AppUpdateRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.FontRepository
import com.example.data.repository.LastFmRepository
import com.example.data.repository.LibraryRepository
import com.example.data.repository.OnlineLyricsRepository
import com.example.data.repository.OnlineRatingsRepository
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.dj.audio.DjAudioEngine
import com.example.dj.mix.AutoDjPlanner
import com.example.dj.mix.MixRenderCoordinator
import com.example.dj.mix.MixedPlaylistPlaybackController
import com.example.experience.CapabilityManager
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.CustomTerminalCommandDef
import com.example.model.ZephyrMacro
import com.example.performance.ZephyrPerformanceMonitor
import com.example.ui.orbs.OrbState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class TerminalOutputType {
    COMMAND,
    INFO,
    SUCCESS,
    ERROR,
    ACCENT
}

data class TerminalLine(
    val id: Long,
    val text: String,
    val type: TerminalOutputType
)

data class OrbPreviewRequest(
    val state: OrbState,
    val stateKey: String = state.name.lowercase(),
    val label: String = if (stateKey == "responding") {
        "Vista previa: Respondiendo…"
    } else {
        "Vista previa: ${state.labelEs}"
    },
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class CommandResult(
    val message: String,
    val isError: Boolean = false,
    val clearConsole: Boolean = false
)

/**
 * Contexto compartido inyectado en cada comando modular de la terminal.
 */
data class CommandExecutionContext(
    val settingsRepository: SettingsRepository,
    val eqRepository: EqRepository,
    val libraryRepository: LibraryRepository,
    val playbackController: PlaybackController,
    val scriptRepository: ScriptRepository,
    val registry: CommandRegistry,
    val libraryToolsAnalyzer: LibraryToolsAnalyzer,
    val backupManager: ZephyrBackupManager,
    val dspCoordinator: ZephyrDspCoordinator,
    val audioDeviceMonitor: AudioDeviceMonitor,
    val historyProvider: () -> List<String>,
    val scriptRunner: suspend (String) -> List<CommandResult>,
    val capabilityManager: CapabilityManager? = null,
    val logManager: ZephyrLogManager? = null,
    val macroRunner: (suspend (String) -> List<CommandResult>)? = null,
    val customCommandSync: (suspend () -> Unit)? = null,
    val lastFmRepository: LastFmRepository? = null,
    val urlOpener: ((String) -> Unit)? = null,
    val iconPackManager: IconPackManager? = null,
    val appContext: Context? = null,
    val djAudioEngine: DjAudioEngine? = null,
    val autoDjPlanner: AutoDjPlanner? = null,
    val djDao: DjDao? = null,
    val mixRenderCoordinator: MixRenderCoordinator? = null,
    val onlineLyricsRepository: OnlineLyricsRepository? = null,
    val fontRepository: FontRepository? = null,
    val onlineRatingsRepository: OnlineRatingsRepository? = null,
    val castManager: ZephyrCastManager? = null,
    val performanceMonitor: ZephyrPerformanceMonitor? = null,
    val hearingProtectionManager: HearingProtectionManager? = null,
    val appUpdateRepository: AppUpdateRepository? = null,
    val mixedPlaylistPlaybackController: MixedPlaylistPlaybackController? = null,
    val orbPreviewSetter: ((OrbState?, String?) -> Unit)? = null,
    val aiAssistantRepository: AiAssistantRepository? = null,
    val uiMemoryStore: UiMemoryStore? = null,
    val rootNavBridge: com.example.navigation.RootNavBridge? = null
)

/**
 * Interfaz modular para registrar nuevos comandos de terminal en pocas líneas.
 */
interface TerminalCommand {
    val name: String
    val syntax: String
    val description: String
    fun autocomplete(args: List<String>): List<String> = emptyList()
    suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult
}

/**
 * Registro centralizado de comandos con protección de nombres integrados frente a comandos personalizados.
 */
class CommandRegistry {
    private val builtInCommands = LinkedHashMap<String, TerminalCommand>()
    private val customCommands = LinkedHashMap<String, TerminalCommand>()

    @Synchronized
    fun register(command: TerminalCommand) {
        val key = command.name.lowercase()
        builtInCommands[key] = command
        customCommands.remove(key)
    }

    @Synchronized
    fun isBuiltIn(name: String): Boolean = builtInCommands.containsKey(name.lowercase())

    @Synchronized
    fun syncCustomCommands(
        definitions: List<CustomTerminalCommandDef>,
        runner: suspend (CustomTerminalCommandDef, List<String>, CommandExecutionContext) -> CommandResult
    ) {
        customCommands.clear()
        definitions.filter { it.enabled }.forEach { def ->
            val key = def.name.trim().lowercase()
            if (key.isNotEmpty() && !builtInCommands.containsKey(key) && key !in ExperimentalTerminalCommands.ZX_RESERVED_NAMES) {
                customCommands[key] = object : TerminalCommand {
                    override val name: String = key
                    override val syntax: String = def.syntax.ifBlank { "$key [args...]" }
                    override val description: String = "[Propio] ${def.description}"
                    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
                        return runner(def, args, ctx)
                    }
                }
            }
        }
    }

    @Synchronized
    fun get(name: String): TerminalCommand? {
        val key = name.lowercase()
        return builtInCommands[key] ?: customCommands[key]
    }

    @Synchronized
    fun all(): List<TerminalCommand> = builtInCommands.values.toList() + customCommands.values.toList()
}

/**
 * Tokenizador compatible con comillas dobles/simples (ej. eq preset "Bass Boost").
 */
object CommandTokenizer {
    fun tokenize(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var quoteChar = '"'

        for (ch in input.trim()) {
            when {
                inQuotes && ch == quoteChar -> {
                    inQuotes = false
                }
                !inQuotes && (ch == '"' || ch == '\'') -> {
                    inQuotes = true
                    quoteChar = ch
                }
                !inQuotes && ch.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        tokens += current.toString()
                        current.clear()
                    }
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) tokens += current.toString()
        return tokens
    }
}

/**
 * Motor principal de la terminal integrada con historial, autocompletado, ejecución restringida .zx,
 * macros, comandos propios, snapshots de configuración y logging en vivo.
 */
class TerminalEngine(
    private val settingsRepository: SettingsRepository,
    private val eqRepository: EqRepository,
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val scriptRepository: ScriptRepository,
    val registry: CommandRegistry,
    private val libraryToolsAnalyzer: LibraryToolsAnalyzer,
    private val backupManager: ZephyrBackupManager,
    private val dspCoordinator: ZephyrDspCoordinator,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val capabilityManager: CapabilityManager? = null,
    private val logManager: ZephyrLogManager? = null,
    private val lastFmRepository: LastFmRepository? = null,
    private val urlOpener: ((String) -> Unit)? = null,
    private val iconPackManager: IconPackManager? = null,
    private val appContext: Context? = null,
    private val djAudioEngine: DjAudioEngine? = null,
    private val autoDjPlanner: AutoDjPlanner? = null,
    val djDao: DjDao? = null,
    private val mixRenderCoordinator: MixRenderCoordinator? = null,
    private val onlineLyricsRepository: OnlineLyricsRepository? = null,
    private val fontRepository: FontRepository? = null,
    private val onlineRatingsRepository: OnlineRatingsRepository? = null,
    private val castManager: ZephyrCastManager? = null,
    private val performanceMonitor: ZephyrPerformanceMonitor? = null,
    private val hearingProtectionManager: HearingProtectionManager? = null,
    private val appUpdateRepository: AppUpdateRepository? = null,
    private val mixedPlaylistPlaybackController: MixedPlaylistPlaybackController? = null,
    private val aiAssistantRepository: AiAssistantRepository? = null,
    private val uiMemoryStore: UiMemoryStore? = null
) {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val customSyncMutex = Mutex()
    private var lineCounter = 0L

    private val _lines = MutableStateFlow(
        listOf(
            TerminalLine(++lineCounter, "MuZicBit Shell v1.4 • Sandbox + Macros + Logs", TerminalOutputType.ACCENT),
            TerminalLine(++lineCounter, "Escribe 'help', 'macro list', 'cmd list', 'logs tail' o 'snapshot list'.", TerminalOutputType.INFO)
        )
    )
    val lines: StateFlow<List<TerminalLine>> = _lines.asStateFlow()

    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    private val _orbPreview = MutableStateFlow<OrbPreviewRequest?>(null)
    val orbPreview: StateFlow<OrbPreviewRequest?> = _orbPreview.asStateFlow()

    val aiKeyDialogRequests: SharedFlow<Unit>? = aiAssistantRepository?.terminalKeyDialogRequests

    fun setOrbPreview(state: OrbState?, stateKey: String? = null) {
        _orbPreview.value = state?.let {
            val resolvedKey = stateKey?.takeIf { k -> k.isNotBlank() } ?: it.name.lowercase()
            OrbPreviewRequest(state = it, stateKey = resolvedKey)
        }
    }

    private val context: CommandExecutionContext by lazy {
        CommandExecutionContext(
            settingsRepository = settingsRepository,
            eqRepository = eqRepository,
            libraryRepository = libraryRepository,
            playbackController = playbackController,
            scriptRepository = scriptRepository,
            registry = registry,
            libraryToolsAnalyzer = libraryToolsAnalyzer,
            backupManager = backupManager,
            dspCoordinator = dspCoordinator,
            audioDeviceMonitor = audioDeviceMonitor,
            historyProvider = { _history.value },
            scriptRunner = { scriptName -> runScriptFile(scriptName) },
            capabilityManager = capabilityManager,
            logManager = logManager,
            macroRunner = { target -> runMacro(target, saveSnapshotFirst = false) },
            customCommandSync = { syncCustomCommandsNow() },
            lastFmRepository = lastFmRepository,
            urlOpener = urlOpener,
            iconPackManager = iconPackManager,
            appContext = appContext,
            djAudioEngine = djAudioEngine,
            autoDjPlanner = autoDjPlanner,
            djDao = djDao,
            mixRenderCoordinator = mixRenderCoordinator,
            onlineLyricsRepository = onlineLyricsRepository,
            fontRepository = fontRepository,
            onlineRatingsRepository = onlineRatingsRepository,
            castManager = castManager,
            performanceMonitor = performanceMonitor,
            hearingProtectionManager = hearingProtectionManager,
            appUpdateRepository = appUpdateRepository,
            mixedPlaylistPlaybackController = mixedPlaylistPlaybackController,
            orbPreviewSetter = { state, stateKey -> setOrbPreview(state, stateKey) },
            aiAssistantRepository = aiAssistantRepository,
            uiMemoryStore = uiMemoryStore,
            rootNavBridge = rootNavBridge
        )
    }

    @Volatile
    private var rootNavBridge: com.example.navigation.RootNavBridge? = null

    fun setRootNavBridge(bridge: com.example.navigation.RootNavBridge?) {
        rootNavBridge = bridge
    }

    val zxInterpreter = ZxScriptInterpreter { expandedLine, execCtx ->
        dispatchRegisteredCommand(expandedLine, execCtx)
    }

    init {
        engineScope.launch {
            settingsRepository.settingsFlow
                .map { it.customCommands }
                .distinctUntilChanged()
                .collect { defs ->
                    applyCustomCommands(defs)
                }
        }
    }

    suspend fun syncCustomCommandsNow() {
        val defs = settingsRepository.getCurrentSettings().customCommands
        applyCustomCommands(defs)
    }

    private suspend fun applyCustomCommands(defs: List<CustomTerminalCommandDef>) {
        customSyncMutex.withLock {
            registry.syncCustomCommands(defs) { def, args, execCtx ->
                val scriptContent = def.bodyLines.joinToString("\n")
                val results = zxInterpreter.executeScriptContent(scriptContent, execCtx, args)
                val hasErr = results.any { it.isError }
                val msg = results.mapNotNull { it.message.takeIf { m -> m.isNotBlank() } }.joinToString("\n")
                CommandResult(
                    message = msg.ifBlank { "Comando '${def.name}' ejecutado." },
                    isError = hasErr
                )
            }
        }
    }

    suspend fun getAutocompleteSuggestions(currentInput: String): List<String> {
        val trimmed = currentInput.trimStart()
        if (trimmed.isEmpty()) {
            return listOf(
                "help",
                "macro list",
                "cmd list",
                "logs tail",
                "plugin list",
                "snapshot list",
                "audio diag",
                "device list",
                "theme set amoled"
            )
        }
        val endsWithSpace = currentInput.endsWith(' ')
        val tokens = CommandTokenizer.tokenize(trimmed)
        if (tokens.isEmpty()) return emptyList()

        if (tokens.size == 1 && !endsWithSpace) {
            val prefix = tokens[0].lowercase()
            val registryMatches = registry.all().map { it.name }
            val scriptKeywords = listOf("set", "let", "unset", "vars", "alias", "unalias", "echo", "if", "fn")
            val aliasKeys = settingsRepository.getCurrentSettings().terminalAliases.keys
            val fnKeys = zxInterpreter.getFunctionsSnapshot().keys
            return (registryMatches + scriptKeywords + aliasKeys + fnKeys)
                .distinct()
                .filter { it.lowercase().startsWith(prefix) }
                .take(8)
        }

        val cmd = registry.get(tokens[0]) ?: return emptyList()
        val args = if (endsWithSpace) tokens.drop(1) + "" else tokens.drop(1)
        return cmd.autocomplete(args).take(8)
    }

    suspend fun inspectSensitiveForCommand(rawInput: String): List<SensitiveOpNotice> {
        val clean = rawInput.trim()
        if (clean.isEmpty() || clean.startsWith("#")) return emptyList()
        val settings = settingsRepository.getCurrentSettings()
        val aliases = settings.terminalAliases

        val direct = zxInterpreter.inspectSensitiveOperations(listOf(clean), aliases)
        val tokens = CommandTokenizer.tokenize(clean)
        if (tokens.isEmpty()) return direct

        val head = tokens[0].lowercase()
        val nested = when {
            head == "script" && tokens.getOrNull(1).equals("run", ignoreCase = true) -> {
                val file = tokens.getOrNull(2).orEmpty()
                val content = scriptRepository.readScript(file).orEmpty()
                if (content.isNotBlank()) zxInterpreter.inspectSensitiveOperations(content, aliases) else emptyList()
            }
            head == "macro" && tokens.getOrNull(1).equals("run", ignoreCase = true) -> {
                val name = tokens.drop(2).joinToString(" ").trim()
                val macro = settings.macros.find { it.name.equals(name, ignoreCase = true) || it.id == name }
                if (macro != null) zxInterpreter.inspectSensitiveOperations(macro.steps, aliases) else emptyList()
            }
            else -> {
                val custom = settings.customCommands.find { it.name.equals(head, ignoreCase = true) && it.enabled }
                if (custom != null) zxInterpreter.inspectSensitiveOperations(custom.bodyLines, aliases) else emptyList()
            }
        }
        return (direct + nested).distinctBy { "${it.lineNumber}:${it.commandLine}" }
    }

    suspend fun inspectSensitiveForScript(content: String): List<SensitiveOpNotice> {
        val aliases = settingsRepository.getCurrentSettings().terminalAliases
        return zxInterpreter.inspectSensitiveOperations(content, aliases)
    }

    suspend fun inspectSensitiveForMacro(macro: ZephyrMacro): List<SensitiveOpNotice> {
        val aliases = settingsRepository.getCurrentSettings().terminalAliases
        return zxInterpreter.inspectSensitiveOperations(macro.steps, aliases)
    }

    suspend fun analyzeScriptContent(content: String): ZxSandboxReport {
        syncCustomCommandsNow()
        val aliases = settingsRepository.getCurrentSettings().terminalAliases
        return zxInterpreter.analyzeScript(content, registry, aliases)
    }

    suspend fun executeCommand(
        rawInput: String,
        saveSnapshotIfSensitive: Boolean = false
    ): CommandResult {
        val clean = rawInput.trim()
        if (clean.isEmpty() || clean.startsWith("#")) {
            return CommandResult("")
        }

        syncCustomCommandsNow()
        val sanitizedForLog = sanitizeSensitiveCommandForDisplay(clean)
        appendLine("> $sanitizedForLog", TerminalOutputType.COMMAND)
        _history.update { (it + sanitizedForLog).takeLast(50) }
        logManager?.d(LogCategory.TERMINAL, "Shell", "Comando: $sanitizedForLog")

        if (isInlineSecretAiKeySet(clean)) {
            aiAssistantRepository?.requestTerminalSecureKeyDialog()
            val errMsg =
                "Por seguridad las claves API no se escriben ni guardan en la línea de comandos. Usa 'ai key set' o el diálogo seguro."
            appendLine(errMsg, TerminalOutputType.ERROR)
            return CommandResult(errMsg, isError = true)
        }

        if (saveSnapshotIfSensitive) {
            val sensitive = inspectSensitiveForCommand(clean)
            if (sensitive.isNotEmpty()) {
                backupManager.saveConfigSnapshot(
                    reason = "Antes de comando sensible: ${sanitizedForLog.take(40)}",
                    capabilityManager = capabilityManager
                )
            }
        }

        val result = zxInterpreter.executeInteractiveLine(clean, context)
        if (result.clearConsole) {
            _lines.value = emptyList()
        } else if (result.message.isNotBlank()) {
            appendLine(
                result.message,
                if (result.isError) TerminalOutputType.ERROR else TerminalOutputType.SUCCESS
            )
        }
        if (result.isError && result.message.isNotBlank()) {
            logManager?.e(LogCategory.TERMINAL, "ShellError", result.message)
        }
        return result
    }

    suspend fun runScriptContentDirect(
        scriptName: String,
        content: String,
        saveSnapshotFirst: Boolean = true
    ): List<CommandResult> {
        syncCustomCommandsNow()
        if (saveSnapshotFirst) {
            backupManager.saveConfigSnapshot(
                reason = "Antes de ejecutar script '$scriptName'",
                capabilityManager = capabilityManager
            )
        }
        appendLine("Ejecutando script '$scriptName'...", TerminalOutputType.ACCENT)
        logManager?.i(LogCategory.SCRIPT, "ZxRunner", "Ejecución iniciada: $scriptName")
        val results = zxInterpreter.executeScriptContent(content, context)
        results.forEach { res ->
            if (res.message.isNotBlank()) {
                appendLine(
                    "[$scriptName] ${res.message}",
                    if (res.isError) TerminalOutputType.ERROR else TerminalOutputType.INFO
                )
            }
            if (res.isError) {
                logManager?.e(LogCategory.SCRIPT, scriptName, res.message)
            }
        }
        val errCount = results.count { it.isError }
        appendLine(
            "Script '$scriptName' completado (${results.size} salidas, $errCount errores).",
            if (errCount > 0) TerminalOutputType.ERROR else TerminalOutputType.SUCCESS
        )
        return results
    }

    suspend fun runMacro(
        nameOrId: String,
        saveSnapshotFirst: Boolean = true
    ): List<CommandResult> {
        syncCustomCommandsNow()
        val macro = settingsRepository.getCurrentSettings().macros
            .find { it.name.equals(nameOrId, ignoreCase = true) || it.id == nameOrId }
            ?: return listOf(CommandResult("Macro '$nameOrId' no encontrada.", isError = true))

        if (saveSnapshotFirst) {
            backupManager.saveConfigSnapshot(
                reason = "Antes de ejecutar macro '${macro.name}'",
                capabilityManager = capabilityManager
            )
        }

        appendLine("Ejecutando macro '${macro.name}' (${macro.steps.size} pasos)...", TerminalOutputType.ACCENT)
        logManager?.i(LogCategory.SCRIPT, "Macro", "Ejecutando macro '${macro.name}'")
        val results = zxInterpreter.executeScriptContent(macro.steps.joinToString("\n"), context)
        results.forEach { r ->
            if (r.message.isNotBlank()) {
                appendLine(
                    "[Macro:${macro.name}] ${r.message}",
                    if (r.isError) TerminalOutputType.ERROR else TerminalOutputType.INFO
                )
            }
            if (r.isError) {
                logManager?.e(LogCategory.SCRIPT, "Macro:${macro.name}", r.message)
            }
        }
        return results
    }

    suspend fun runStartupScriptIfConfigured() {
        syncCustomCommandsNow()
        val settings = settingsRepository.getCurrentSettings()
        val scriptName = settings.startupScriptName.trim()
        if (scriptName.isBlank() || scriptName.equals("none", ignoreCase = true)) return
        val content = scriptRepository.readScript(scriptName) ?: return
        val executableLines = content.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        if (executableLines.isEmpty()) return

        appendLine("Ejecutando script de inicio '$scriptName' (modo seguro)...", TerminalOutputType.ACCENT)
        logManager?.i(LogCategory.SCRIPT, "Startup", "Ejecutando script de inicio '$scriptName'")
        val results = zxInterpreter.executeScriptContent(
            content = content,
            ctx = context,
            blockSensitiveOps = true,
            onBlockedSensitive = { notice ->
                logManager?.w(
                    LogCategory.SCRIPT,
                    "StartupGuard",
                    "Operación sensible omitida en $scriptName línea ${notice.lineNumber}: ${notice.commandLine}"
                )
            }
        )
        var errCount = 0
        results.forEach { res ->
            if (res.isError) {
                errCount++
                appendLine("[$scriptName] Error: ${res.message}", TerminalOutputType.ERROR)
                logManager?.w(LogCategory.SCRIPT, scriptName, res.message)
            } else if (res.message.isNotBlank()) {
                appendLine("[$scriptName] ${res.message}", TerminalOutputType.INFO)
            }
        }
        appendLine(
            "Script '$scriptName' aplicado (${results.size} salidas, $errCount errores).",
            if (errCount > 0) TerminalOutputType.ERROR else TerminalOutputType.SUCCESS
        )
    }

    fun recordSensitiveActionDenied(actionDescription: String) {
        appendLine("Operación sensible cancelada por el usuario: $actionDescription", TerminalOutputType.INFO)
        logManager?.w(LogCategory.TERMINAL, "Permisos", "Operación sensible rechazada por el usuario: $actionDescription")
    }

    private suspend fun runScriptFile(scriptName: String): List<CommandResult> {
        val rawTokens = CommandTokenizer.tokenize(scriptName)
        val fileName = rawTokens.firstOrNull() ?: scriptName
        val scriptArgs = rawTokens.drop(1)
        val content = scriptRepository.readScript(fileName)
            ?: return listOf(CommandResult("Script '$fileName' no encontrado.", isError = true))

        val results = zxInterpreter.executeScriptContent(content, context, scriptArgs)
        results.forEach { r ->
            if (r.message.isNotBlank()) {
                appendLine(
                    "[$fileName] ${r.message}",
                    if (r.isError) TerminalOutputType.ERROR else TerminalOutputType.INFO
                )
            }
            if (r.isError) {
                logManager?.e(LogCategory.SCRIPT, fileName, r.message)
            }
        }
        return results
    }

    private suspend fun dispatchRegisteredCommand(rawLine: String, execCtx: CommandExecutionContext): CommandResult {
        val tokens = CommandTokenizer.tokenize(rawLine)
        if (tokens.isEmpty()) return CommandResult("")
        val cmdName = tokens[0]
        val cmd = registry.get(cmdName)
            ?: return CommandResult(
                "Comando desconocido: '$cmdName'. Escribe 'help' para ver los comandos disponibles.",
                isError = true
            )
        return try {
            cmd.execute(tokens.drop(1), execCtx)
        } catch (e: Exception) {
            logManager?.e(LogCategory.TERMINAL, "Dispatch/$cmdName", "Excepción ejecutando '$cmdName'", e)
            CommandResult("Error ejecutando '$cmdName': ${e.message ?: "fallo inesperado"}", isError = true)
        }
    }

    private fun appendLine(text: String, type: TerminalOutputType) {
        _lines.update { (it + TerminalLine(++lineCounter, text, type)).takeLast(250) }
    }

    private fun isInlineSecretAiKeySet(cleanCommand: String): Boolean {
        val tokens = cleanCommand.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return tokens.size >= 4 &&
            tokens[0].equals("ai", ignoreCase = true) &&
            tokens[1].equals("key", ignoreCase = true) &&
            tokens[2].equals("set", ignoreCase = true)
    }

    private fun sanitizeSensitiveCommandForDisplay(cleanCommand: String): String {
        if (!isInlineSecretAiKeySet(cleanCommand)) return cleanCommand
        return "ai key set [PROTEGIDO: clave omitida]"
    }
}
