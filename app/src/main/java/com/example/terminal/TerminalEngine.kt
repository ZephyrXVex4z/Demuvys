package com.example.terminal

import com.example.audio.AudioDeviceMonitor
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.LibraryToolsAnalyzer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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
    val scriptRunner: suspend (String) -> List<CommandResult>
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
 * Registro centralizado de comandos. Añadir un comando nuevo solo requiere llamar a register().
 */
class CommandRegistry {
    private val commands = LinkedHashMap<String, TerminalCommand>()

    fun register(command: TerminalCommand) {
        commands[command.name.lowercase()] = command
    }

    fun get(name: String): TerminalCommand? = commands[name.lowercase()]

    fun all(): List<TerminalCommand> = commands.values.toList()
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
 * Motor principal de la terminal integrada con historial, autocompletado y ejecución de scripts .zx.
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
    private val audioDeviceMonitor: AudioDeviceMonitor
) {
    private var lineCounter = 0L

    private val _lines = MutableStateFlow(
        listOf(
            TerminalLine(++lineCounter, "Zephyr Shell v1.2 • Modo offline", TerminalOutputType.ACCENT),
            TerminalLine(++lineCounter, "Escribe 'help' para ver comandos o 'audio diag' / 'device list'.", TerminalOutputType.INFO)
        )
    )
    val lines: StateFlow<List<TerminalLine>> = _lines.asStateFlow()

    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history: StateFlow<List<String>> = _history.asStateFlow()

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
            scriptRunner = { scriptName -> runScriptFile(scriptName) }
        )
    }

    val zxInterpreter = ZxScriptInterpreter { expandedLine, execCtx ->
        dispatchRegisteredCommand(expandedLine, execCtx)
    }

    suspend fun getAutocompleteSuggestions(currentInput: String): List<String> {
        val trimmed = currentInput.trimStart()
        if (trimmed.isEmpty()) {
            return listOf(
                "help",
                "lab status",
                "personalize status",
                "audio diag",
                "device list",
                "alias",
                "vars",
                "set ",
                "library stats",
                "theme set amoled",
                "eq preset \"Rock\""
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

    suspend fun executeCommand(rawInput: String): CommandResult {
        val clean = rawInput.trim()
        if (clean.isEmpty() || clean.startsWith("#")) {
            return CommandResult("")
        }

        appendLine("> $clean", TerminalOutputType.COMMAND)
        _history.update { (it + clean).takeLast(50) }

        val result = zxInterpreter.executeInteractiveLine(clean, context)
        if (result.clearConsole) {
            _lines.value = emptyList()
        } else if (result.message.isNotBlank()) {
            appendLine(
                result.message,
                if (result.isError) TerminalOutputType.ERROR else TerminalOutputType.SUCCESS
            )
        }
        return result
    }

    suspend fun runStartupScriptIfConfigured() {
        val settings = settingsRepository.getCurrentSettings()
        val scriptName = settings.startupScriptName.trim()
        if (scriptName.isBlank() || scriptName.equals("none", ignoreCase = true)) return
        val content = scriptRepository.readScript(scriptName) ?: return
        val executableLines = content.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        if (executableLines.isEmpty()) return

        appendLine("Ejecutando script de inicio '$scriptName'...", TerminalOutputType.ACCENT)
        val results = zxInterpreter.executeScriptContent(content, context)
        var errCount = 0
        results.forEach { res ->
            if (res.isError) {
                errCount++
                appendLine("[$scriptName] Error: ${res.message}", TerminalOutputType.ERROR)
            } else if (res.message.isNotBlank()) {
                appendLine("[$scriptName] ${res.message}", TerminalOutputType.INFO)
            }
        }
        appendLine(
            "Script '$scriptName' aplicado (${results.size} salidas, $errCount errores).",
            if (errCount > 0) TerminalOutputType.ERROR else TerminalOutputType.SUCCESS
        )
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
            CommandResult("Error ejecutando '$cmdName': ${e.message ?: "fallo inesperado"}", isError = true)
        }
    }

    private fun appendLine(text: String, type: TerminalOutputType) {
        _lines.update { (it + TerminalLine(++lineCounter, text, type)).takeLast(250) }
    }
}
