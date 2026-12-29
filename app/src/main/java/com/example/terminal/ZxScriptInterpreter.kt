package com.example.terminal

import com.example.model.LufsTelemetry
import kotlinx.coroutines.delay

data class ZxFunctionDef(
    val name: String,
    val params: List<String>,
    val bodyLines: List<String>
)

enum class SensitiveOpRisk(val label: String) {
    MEDIUM("Media"),
    HIGH("Alta")
}

data class SensitiveOpNotice(
    val lineNumber: Int,
    val commandLine: String,
    val reason: String,
    val risk: SensitiveOpRisk
)

data class ZxSandboxReport(
    val totalLines: Int,
    val sandboxErrors: List<String>,
    val unknownCommands: List<String>,
    val sensitiveOperations: List<SensitiveOpNotice>,
    val isValid: Boolean
)

/**
 * Intérprete seguro (sandboxed) del lenguaje Demuvys Script (.zx).
 * Soporta variables locales y de entorno ($SONG_TITLE, $THEME, etc.), alias persistentes,
 * condicionales anidados (if / else / endif) y funciones definidas por el usuario (fn / endfn).
 * Restringido exclusivamente a comandos registrados de Demuvys y construcciones internas .zx.
 */
class ZxScriptInterpreter(
    private val dispatchRegisteredCommand: suspend (String, CommandExecutionContext) -> CommandResult
) {
    private val sessionVars = LinkedHashMap<String, String>()
    private val userFunctions = LinkedHashMap<String, ZxFunctionDef>()

    companion object {
        private const val MAX_CALL_DEPTH = 16
        private const val MAX_STEPS_PER_RUN = 500
        private val VALID_IDENT_REGEX = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")
        private val FORBIDDEN_SHELL_TOKENS = listOf("&&", "||", ";", "|", "`", "$(")
        private val FORBIDDEN_OS_PREFIXES = listOf(
            "/system/", "/bin/", "/sbin/", "/vendor/", "/proc/", "/etc/",
            "su ", "sh ", "bash ", "ash ", "chmod ", "chown ", "mount ", "dd ", "kill "
        )
        private val ZX_BUILTIN_KEYWORDS = setOf(
            "set", "let", "unset", "vars", "alias", "unalias",
            "echo", "sleep", "if", "else", "endif", "fn", "endfn", "return"
        )
    }

    fun getVariablesSnapshot(): Map<String, String> = sessionVars.toMap()

    fun getFunctionsSnapshot(): Map<String, ZxFunctionDef> = userFunctions.toMap()

    fun clearSessionState() {
        sessionVars.clear()
        userFunctions.clear()
    }

    suspend fun executeInteractiveLine(
        rawLine: String,
        ctx: CommandExecutionContext
    ): CommandResult {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return CommandResult("")
        val outputs = mutableListOf<CommandResult>()
        val stepCounter = intArrayOf(0)
        executeBlock(
            lines = listOf(trimmed),
            ctx = ctx,
            localScope = sessionVars,
            positionalArgs = emptyList(),
            depth = 0,
            stepCounter = stepCounter,
            outputs = outputs
        )
        if (outputs.isEmpty()) return CommandResult("")
        val hasError = outputs.any { it.isError }
        val clear = outputs.any { it.clearConsole }
        val merged = outputs.mapNotNull { it.message.takeIf { m -> m.isNotBlank() } }.joinToString("\n")
        return CommandResult(message = merged, isError = hasError, clearConsole = clear)
    }

    suspend fun executeScriptContent(
        content: String,
        ctx: CommandExecutionContext,
        args: List<String> = emptyList(),
        blockSensitiveOps: Boolean = false,
        onBlockedSensitive: ((SensitiveOpNotice) -> Unit)? = null
    ): List<CommandResult> {
        val rawLines = content.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        if (rawLines.isEmpty()) return emptyList()

        val outputs = mutableListOf<CommandResult>()
        val stepCounter = intArrayOf(0)
        executeBlock(
            lines = rawLines,
            ctx = ctx,
            localScope = sessionVars,
            positionalArgs = args,
            depth = 0,
            stepCounter = stepCounter,
            outputs = outputs,
            blockSensitiveOps = blockSensitiveOps,
            onBlockedSensitive = onBlockedSensitive
        )
        return outputs
    }

    fun inspectSensitiveOperations(
        content: String,
        aliases: Map<String, String> = emptyMap()
    ): List<SensitiveOpNotice> = inspectSensitiveOperations(content.lines(), aliases)

    fun inspectSensitiveOperations(
        lines: List<String>,
        aliases: Map<String, String> = emptyMap()
    ): List<SensitiveOpNotice> {
        val notices = mutableListOf<SensitiveOpNotice>()
        lines.forEachIndexed { idx, raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachIndexed
            val notice = inspectSingleSensitiveLine(trimmed, idx + 1, aliases)
            if (notice != null) notices += notice
        }
        return notices
    }

    fun analyzeScript(
        content: String,
        registry: CommandRegistry,
        aliases: Map<String, String> = emptyMap()
    ): ZxSandboxReport {
        val rawLines = content.lines()
        val sandboxErrors = mutableListOf<String>()
        val unknownCommands = mutableListOf<String>()
        val localFns = mutableSetOf<String>()
        val activeLines = mutableListOf<String>()

        var ifDepth = 0
        var fnDepth = 0

        rawLines.forEachIndexed { idx, raw ->
            val lineNum = idx + 1
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            activeLines += line

            val sandboxErr = validateSandboxLine(line)
            if (sandboxErr != null) {
                sandboxErrors += "Línea $lineNum: $sandboxErr"
                return@forEachIndexed
            }

            if (line.startsWith("fn ", ignoreCase = true) || line.equals("fn", ignoreCase = true)) {
                val parsed = parseFunctionHeader(line)
                if (parsed == null) {
                    sandboxErrors += "Línea $lineNum: Cabecera de función inválida ('$line')."
                } else {
                    localFns += parsed.first.lowercase()
                }
                fnDepth++
                return@forEachIndexed
            }
            if (line.equals("endfn", ignoreCase = true)) {
                if (fnDepth == 0) sandboxErrors += "Línea $lineNum: 'endfn' sin 'fn' previo."
                else fnDepth--
                return@forEachIndexed
            }
            if (line.startsWith("if ", ignoreCase = true)) {
                val isInlineThen = Regex("^if\\s+(.+?)\\s+then\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(line)
                if (isInlineThen != null) {
                    val inlineCmd = isInlineThen.groupValues[2].trim()
                    val inlineErr = validateSandboxLine(inlineCmd)
                    if (inlineErr != null) sandboxErrors += "Línea $lineNum: $inlineErr"
                    checkCommandKnown(inlineCmd, lineNum, registry, aliases, localFns, unknownCommands)
                } else {
                    ifDepth++
                }
                return@forEachIndexed
            }
            if (line.equals("else", ignoreCase = true)) {
                if (ifDepth == 0) sandboxErrors += "Línea $lineNum: 'else' fuera de bloque 'if'."
                return@forEachIndexed
            }
            if (line.equals("endif", ignoreCase = true)) {
                if (ifDepth == 0) sandboxErrors += "Línea $lineNum: 'endif' sin 'if' previo."
                else ifDepth--
                return@forEachIndexed
            }

            // Asignación directa VAR=valor
            if (Regex("^([a-zA-Z_][a-zA-Z0-9_]*)=(.*)$").matches(line)) return@forEachIndexed

            checkCommandKnown(line, lineNum, registry, aliases, localFns, unknownCommands)
        }

        if (ifDepth > 0) sandboxErrors += "Falta(n) $ifDepth cierre(s) 'endif'."
        if (fnDepth > 0) sandboxErrors += "Falta(n) $fnDepth cierre(s) 'endfn'."

        val sensitiveOps = inspectSensitiveOperations(rawLines, aliases)
        return ZxSandboxReport(
            totalLines = activeLines.size,
            sandboxErrors = sandboxErrors,
            unknownCommands = unknownCommands,
            sensitiveOperations = sensitiveOps,
            isValid = sandboxErrors.isEmpty() && unknownCommands.isEmpty()
        )
    }

    private fun checkCommandKnown(
        line: String,
        lineNum: Int,
        registry: CommandRegistry,
        aliases: Map<String, String>,
        localFns: Set<String>,
        unknownOut: MutableList<String>
    ) {
        val tokens = CommandTokenizer.tokenize(line)
        val head = tokens.firstOrNull()?.trim() ?: return
        val lower = head.lowercase()
        if (lower.startsWith("$")) return
        val known = lower in ZX_BUILTIN_KEYWORDS ||
            registry.get(lower) != null ||
            aliases.containsKey(head) ||
            aliases.containsKey(lower) ||
            lower in localFns ||
            userFunctions.containsKey(lower)
        if (!known) {
            unknownOut += "Línea $lineNum: Comando desconocido o bloqueado '$head'."
        }
    }

    private fun inspectSingleSensitiveLine(
        trimmedLine: String,
        lineNumber: Int,
        aliases: Map<String, String>,
        depth: Int = 0
    ): SensitiveOpNotice? {
        if (depth > 3) return null
        val effectiveLine = if (trimmedLine.startsWith("if ", ignoreCase = true)) {
            val inlineMatch = Regex("^if\\s+(.+?)\\s+then\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(trimmedLine)
            inlineMatch?.groupValues?.getOrNull(2)?.trim() ?: return null
        } else {
            trimmedLine
        }

        val tokens = CommandTokenizer.tokenize(effectiveLine)
        if (tokens.isEmpty()) return null
        val cmd = tokens[0].lowercase()
        val aliasBody = aliases[tokens[0]] ?: aliases[cmd]
        if (aliasBody != null) {
            return inspectSingleSensitiveLine(aliasBody, lineNumber, aliases, depth + 1)
                ?.copy(commandLine = trimmedLine)
        }

        val arg1 = tokens.getOrNull(1)?.lowercase().orEmpty()
        val arg2 = tokens.getOrNull(2)?.lowercase().orEmpty()
        val arg3 = tokens.getOrNull(3)?.lowercase().orEmpty()

        return when (cmd) {
            "library" -> if (arg1 == "prune") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Elimina entradas de canciones inaccesibles de la base de datos.",
                    risk = SensitiveOpRisk.HIGH
                )
            } else null

            "playlist" -> when {
                arg1 == "delete" || arg1 == "remove" -> SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Elimina permanentemente una playlist guardada.",
                    risk = SensitiveOpRisk.HIGH
                )
                arg1 == "smart" && (arg2 == "delete" || arg2 == "remove") -> SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Elimina una playlist inteligente personalizada.",
                    risk = SensitiveOpRisk.HIGH
                )
                else -> null
            }

            "script" -> when (arg1) {
                "delete" -> SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Borra el archivo de script .zx del almacenamiento local.",
                    risk = SensitiveOpRisk.HIGH
                )
                "startup" -> SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Modifica el script .zx que se ejecuta automáticamente al iniciar la app.",
                    risk = SensitiveOpRisk.MEDIUM
                )
                else -> null
            }

            "restore" -> SensitiveOpNotice(
                lineNumber = lineNumber,
                commandLine = trimmedLine,
                reason = "Sobrescribe ajustes, ecualizador y playlists desde un archivo de respaldo.",
                risk = SensitiveOpRisk.HIGH
            )

            "snapshot" -> if (arg1 == "restore") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Restaura toda la configuración y plugins a un punto anterior.",
                    risk = SensitiveOpRisk.HIGH
                )
            } else null

            "backup", "export" -> SensitiveOpNotice(
                lineNumber = lineNumber,
                commandLine = trimmedLine,
                reason = "Genera o sobrescribe archivos de copia/exportación JSON en el almacenamiento.",
                risk = SensitiveOpRisk.MEDIUM
            )

            "plugin" -> if (arg1 == "disable" || arg1 == "off") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Desactiva un módulo/plugin experimental o avanzado de la interfaz.",
                    risk = SensitiveOpRisk.MEDIUM
                )
            } else null

            "macro" -> if (arg1 == "delete" || arg1 == "remove") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Elimina una macro guardada por el usuario.",
                    risk = SensitiveOpRisk.HIGH
                )
            } else null

            "cmd" -> if (arg1 == "delete" || arg1 == "remove" || arg1 == "disable") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Desactiva o elimina un comando personalizado de la terminal.",
                    risk = SensitiveOpRisk.MEDIUM
                )
            } else null

            "logs" -> if (arg1 == "clear-errors" || arg1 == "clear_errors") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Borra el archivo histórico persistente de errores.",
                    risk = SensitiveOpRisk.HIGH
                )
            } else null

            "eq" -> if (arg1 == "enable" && arg2 == "off") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Desactiva el ecualizador paramétrico activo.",
                    risk = SensitiveOpRisk.MEDIUM
                )
            } else null

            "lab" -> if (arg1 == "convolver" && arg2 == "clear") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Limpia el impulso IR cargado en el Convolver.",
                    risk = SensitiveOpRisk.MEDIUM
                )
            } else null

            "lyrics" -> if (arg1 == "reset" || (arg1 == "preset" && arg2 == "delete")) {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Restablece o elimina presets personalizados de letras.",
                    risk = SensitiveOpRisk.MEDIUM
                )
            } else null

            "audio" -> if (arg1 == "reset" || (arg1 == "profile" && arg2 == "reset" && arg3.isNotBlank())) {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Restablece perfiles DSP o ajustes de audio por dispositivo.",
                    risk = SensitiveOpRisk.MEDIUM
                )
            } else null

            "song" -> if (arg1 == "delete") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Elimina físicamente archivos de audio del almacenamiento del dispositivo.",
                    risk = SensitiveOpRisk.HIGH
                )
            } else null

            "hidden" -> if (arg1 == "clear") {
                SensitiveOpNotice(
                    lineNumber = lineNumber,
                    commandLine = trimmedLine,
                    reason = "Vacía la lista de canciones ocultas restaurándolas a la biblioteca.",
                    risk = SensitiveOpRisk.MEDIUM
                )
            } else null

            else -> null
        }
    }

    /**
     * Valida que la línea no contenga inyección de shell ni rutas del sistema operativo.
     */
    fun validateSandboxLine(line: String): String? {
        val unquoted = stripQuotedContent(line)
        for (tok in FORBIDDEN_SHELL_TOKENS) {
            if (unquoted.contains(tok)) {
                return "Operador bloqueado por sandbox Demuvys: '$tok'. Solo se permiten comandos de Demuvys."
            }
        }
        val lower = unquoted.lowercase()
        for (prefix in FORBIDDEN_OS_PREFIXES) {
            if (lower.startsWith(prefix) || lower.contains(" $prefix")) {
                return "Acceso a binarios o rutas del sistema bloqueado por sandbox: '$prefix'."
            }
        }
        return null
    }

    private suspend fun executeBlock(
        lines: List<String>,
        ctx: CommandExecutionContext,
        localScope: MutableMap<String, String>,
        positionalArgs: List<String>,
        depth: Int,
        stepCounter: IntArray,
        outputs: MutableList<CommandResult>,
        blockSensitiveOps: Boolean = false,
        onBlockedSensitive: ((SensitiveOpNotice) -> Unit)? = null
    ): Boolean {
        if (depth > MAX_CALL_DEPTH) {
            outputs += CommandResult("Límite de recursión alcanzado ($MAX_CALL_DEPTH niveles).", isError = true)
            return true
        }

        var idx = 0
        while (idx < lines.size) {
            if (++stepCounter[0] > MAX_STEPS_PER_RUN) {
                outputs += CommandResult(
                    "Ejecución detenida por límite de seguridad ($MAX_STEPS_PER_RUN pasos).",
                    isError = true
                )
                return true
            }

            val line = lines[idx]
            val sandboxErr = validateSandboxLine(line)
            if (sandboxErr != null) {
                outputs += CommandResult(sandboxErr, isError = true)
                idx++
                continue
            }

            // 1. Definición de función: fn nombre(a, b) ... endfn
            if (line.startsWith("fn ", ignoreCase = true) || line.equals("fn", ignoreCase = true)) {
                val endIdx = findMatchingEndFn(lines, idx)
                if (endIdx < 0) {
                    outputs += CommandResult("Error de sintaxis: falta 'endfn' para '$line'.", isError = true)
                    return true
                }
                val parsed = parseFunctionHeader(line)
                if (parsed == null) {
                    outputs += CommandResult("Cabecera de función inválida: '$line'. Usa: fn nombre(p1, p2)", isError = true)
                } else {
                    val body = lines.subList(idx + 1, endIdx)
                    userFunctions[parsed.first.lowercase()] = ZxFunctionDef(
                        name = parsed.first,
                        params = parsed.second,
                        bodyLines = body
                    )
                    outputs += CommandResult("Función '${parsed.first}' definida (${parsed.second.size} parámetros).")
                }
                idx = endIdx + 1
                continue
            }

            // 2. Condicional en bloque: if <cond> ... [else ...] endif
            if (line.startsWith("if ", ignoreCase = true)) {
                // Soporta también "if <cond> then <cmd>" en una sola línea
                val thenSplit = Regex("^if\\s+(.+?)\\s+then\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(line)
                if (thenSplit != null) {
                    val condExpr = thenSplit.groupValues[1]
                    val inlineCmd = thenSplit.groupValues[2]
                    if (evaluateCondition(condExpr, ctx, localScope, positionalArgs)) {
                        val returned = executeBlock(
                            lines = listOf(inlineCmd),
                            ctx = ctx,
                            localScope = localScope,
                            positionalArgs = positionalArgs,
                            depth = depth,
                            stepCounter = stepCounter,
                            outputs = outputs,
                            blockSensitiveOps = blockSensitiveOps,
                            onBlockedSensitive = onBlockedSensitive
                        )
                        if (returned) return true
                    }
                    idx++
                    continue
                }

                val structure = parseIfBlock(lines, idx)
                if (structure == null) {
                    outputs += CommandResult("Error de sintaxis: falta 'endif' para '$line'.", isError = true)
                    return true
                }
                val condPassed = evaluateCondition(
                    line.substring(3).trim(),
                    ctx,
                    localScope,
                    positionalArgs
                )
                val branch = if (condPassed) structure.thenLines else structure.elseLines
                if (branch.isNotEmpty()) {
                    val returned = executeBlock(
                        lines = branch,
                        ctx = ctx,
                        localScope = localScope,
                        positionalArgs = positionalArgs,
                        depth = depth,
                        stepCounter = stepCounter,
                        outputs = outputs,
                        blockSensitiveOps = blockSensitiveOps,
                        onBlockedSensitive = onBlockedSensitive
                    )
                    if (returned) return true
                }
                idx = structure.endIndex + 1
                continue
            }

            if (line.equals("else", ignoreCase = true) || line.equals("endif", ignoreCase = true) ||
                line.equals("endfn", ignoreCase = true)
            ) {
                outputs += CommandResult("Palabra clave '$line' fuera de bloque.", isError = true)
                idx++
                continue
            }

            // 3. Control de retorno en función o script
            if (line.equals("return", ignoreCase = true) || line.startsWith("return ", ignoreCase = true)) {
                val rawRet = line.removePrefix("return").removePrefix("RETURN").trim()
                if (rawRet.isNotEmpty()) {
                    val resolvedRet = interpolate(rawRet, ctx, localScope, positionalArgs)
                    sessionVars["_"] = resolvedRet
                    outputs += CommandResult(resolvedRet)
                }
                return true
            }

            if (blockSensitiveOps) {
                val aliases = ctx.settingsRepository.getCurrentSettings().terminalAliases
                val sensitive = inspectSingleSensitiveLine(line, idx + 1, aliases)
                if (sensitive != null) {
                    onBlockedSensitive?.invoke(sensitive)
                    outputs += CommandResult(
                        "Operación sensible omitida en ejecución automática '${line}': ${sensitive.reason}",
                        isError = true
                    )
                    idx++
                    continue
                }
            }

            // 4. Sentencia única (asignación, builtins .zx, alias, función o comando registrado)
            val res = executeSingleStatement(
                rawStatement = line,
                ctx = ctx,
                localScope = localScope,
                positionalArgs = positionalArgs,
                depth = depth,
                stepCounter = stepCounter,
                aliasDepth = 0
            )
            if (res.message.isNotBlank() || res.clearConsole || res.isError) {
                outputs += res
            }
            idx++
        }
        return false
    }

    private suspend fun executeSingleStatement(
        rawStatement: String,
        ctx: CommandExecutionContext,
        localScope: MutableMap<String, String>,
        positionalArgs: List<String>,
        depth: Int,
        stepCounter: IntArray,
        aliasDepth: Int
    ): CommandResult {
        if (aliasDepth > 4) {
            return CommandResult("Bucle de alias detectado.", isError = true)
        }

        // Asignación abreviada sin espacios alrededor de '=': NOMBRE=valor
        val directAssign = Regex("^([a-zA-Z_][a-zA-Z0-9_]*)=(.*)$").matchEntire(rawStatement)
        if (directAssign != null) {
            val varName = directAssign.groupValues[1]
            val rawVal = unquote(directAssign.groupValues[2].trim())
            val resolved = interpolate(rawVal, ctx, localScope, positionalArgs)
            assignVar(varName, resolved, localScope)
            return CommandResult("$varName = $resolved")
        }

        val tokens = CommandTokenizer.tokenize(rawStatement)
        if (tokens.isEmpty()) return CommandResult("")
        val head = tokens[0].lowercase()

        // Interpolamos argumentos para built-ins .zx y comandos (excepto alias, que guarda plantilla sin expandir)
        if (head == "alias") {
            return handleAliasCommand(rawStatement, ctx)
        }
        if (head == "unalias") {
            val key = tokens.getOrNull(1)?.trim()
                ?: return CommandResult("Uso: unalias <nombre>", isError = true)
            val existed = ctx.settingsRepository.getCurrentSettings().terminalAliases.containsKey(key)
            if (!existed) return CommandResult("Alias '$key' no existe.", isError = true)
            ctx.settingsRepository.removeTerminalAlias(key)
            return CommandResult("Alias '$key' eliminado.")
        }

        // Expandir variables dentro del statement antes de resolver alias/funciones/comandos
        val expandedLine = interpolate(rawStatement, ctx, localScope, positionalArgs)
        val expandedTokens = CommandTokenizer.tokenize(expandedLine)
        if (expandedTokens.isEmpty()) return CommandResult("")
        val cmdName = expandedTokens[0]
        val cmdLower = cmdName.lowercase()
        val args = expandedTokens.drop(1)

        when (cmdLower) {
            "set", "let" -> {
                if (args.isEmpty()) {
                    return CommandResult("Uso: set <NOMBRE> <valor> (o let NOMBRE = valor)", isError = true)
                }
                val (varName, valStartIdx) = if (args[0].contains('=')) {
                    val name = args[0].substringBefore('=').trim()
                    val firstPiece = args[0].substringAfter('=')
                    name to if (firstPiece.isEmpty()) 1 else -1
                } else if (args.getOrNull(1) == "=") {
                    args[0] to 2
                } else {
                    args[0] to 1
                }
                if (!VALID_IDENT_REGEX.matches(varName)) {
                    return CommandResult("Nombre de variable inválido: '$varName'.", isError = true)
                }
                val valueStr = if (valStartIdx == -1) {
                    val firstPart = args[0].substringAfter('=')
                    (listOf(firstPart) + args.drop(1)).joinToString(" ")
                } else {
                    args.drop(valStartIdx).joinToString(" ")
                }
                assignVar(varName, valueStr, localScope)
                return CommandResult("$varName = $valueStr")
            }

            "unset" -> {
                val varName = args.firstOrNull()
                    ?: return CommandResult("Uso: unset <NOMBRE>", isError = true)
                localScope.remove(varName)
                sessionVars.remove(varName)
                return CommandResult("Variable '$varName' eliminada.")
            }

            "vars" -> {
                val runtime = runtimeVariablesMap(ctx)
                val text = buildString {
                    appendLine("=== Variables de sesión ===")
                    if (sessionVars.isEmpty()) {
                        appendLine("(Sin variables definidas; usa: set MI_EQ Rock)")
                    } else {
                        sessionVars.forEach { (k, v) -> appendLine("$$k = $v") }
                    }
                    appendLine("=== Variables de entorno (solo lectura) ===")
                    runtime.forEach { (k, v) -> appendLine("$$k = $v") }
                }.trimEnd()
                return CommandResult(text)
            }

            "echo" -> {
                return CommandResult(args.joinToString(" "))
            }

            "sleep" -> {
                val ms = args.firstOrNull()?.toLongOrNull()?.coerceIn(0L, 3000L)
                    ?: return CommandResult("Uso: sleep <milisegundos 0..3000>", isError = true)
                delay(ms)
                return CommandResult("")
            }
        }

        // Comprobar Alias persistidos en SettingsRepository
        val persistedAliases = ctx.settingsRepository.getCurrentSettings().terminalAliases
        val aliasBody = persistedAliases[cmdName] ?: persistedAliases[cmdLower]
        if (aliasBody != null) {
            val resolvedAliasCmd = expandAliasTemplate(aliasBody, args)
            val sandboxErr = validateSandboxLine(resolvedAliasCmd)
            if (sandboxErr != null) return CommandResult(sandboxErr, isError = true)
            return executeSingleStatement(
                rawStatement = resolvedAliasCmd,
                ctx = ctx,
                localScope = localScope,
                positionalArgs = positionalArgs,
                depth = depth,
                stepCounter = stepCounter,
                aliasDepth = aliasDepth + 1
            )
        }

        // Comprobar Función de usuario (.zx fn)
        val fnDef = userFunctions[cmdLower]
        if (fnDef != null) {
            val fnScope = LinkedHashMap<String, String>(localScope)
            fnDef.params.forEachIndexed { i, paramName ->
                fnScope[paramName] = args.getOrNull(i).orEmpty()
            }
            val fnOutputs = mutableListOf<CommandResult>()
            executeBlock(
                lines = fnDef.bodyLines,
                ctx = ctx,
                localScope = fnScope,
                positionalArgs = args,
                depth = depth + 1,
                stepCounter = stepCounter,
                outputs = fnOutputs
            )
            val hasErr = fnOutputs.any { it.isError }
            val msg = fnOutputs.mapNotNull { it.message.takeIf { m -> m.isNotBlank() } }.joinToString("\n")
            return CommandResult(msg, isError = hasErr)
        }

        // Finalmente: solo comandos registrados en CommandRegistry (sandbox estricto)
        val registered = ctx.registry.get(cmdName)
            ?: return CommandResult(
                "Comando bloqueado o desconocido: '$cmdName'. Escribe 'help' para comandos válidos.",
                isError = true
            )
        return dispatchRegisteredCommand(expandedLine, ctx)
    }

    private suspend fun handleAliasCommand(rawStatement: String, ctx: CommandExecutionContext): CommandResult {
        val rest = rawStatement.substringAfter("alias", "").trim()
        val aliases = ctx.settingsRepository.getCurrentSettings().terminalAliases
        if (rest.isEmpty()) {
            if (aliases.isEmpty()) {
                return CommandResult("No hay alias definidos. Crea uno: alias bass=\"eq bass 75\"")
            }
            val text = buildString {
                appendLine("=== Alias persistentes (${aliases.size}) ===")
                aliases.forEach { (k, v) -> appendLine("• $k = \"$v\"") }
            }.trimEnd()
            return CommandResult(text)
        }

        val eqIdx = rest.indexOf('=')
        if (eqIdx <= 0) {
            val lookup = aliases[rest]
            return if (lookup != null) {
                CommandResult("alias $rest=\"$lookup\"")
            } else {
                CommandResult("Uso: alias nombre=\"comando ...\"", isError = true)
            }
        }

        val name = rest.substring(0, eqIdx).trim()
        if (!VALID_IDENT_REGEX.matches(name)) {
            return CommandResult("Nombre de alias inválido: '$name'.", isError = true)
        }
        val body = unquote(rest.substring(eqIdx + 1).trim())
        if (body.isBlank()) {
            return CommandResult("El comando del alias no puede estar vacío.", isError = true)
        }
        val sandboxErr = validateSandboxLine(body)
        if (sandboxErr != null) return CommandResult(sandboxErr, isError = true)

        val targetCmd = CommandTokenizer.tokenize(body).firstOrNull().orEmpty()
        val allowedBuiltins = setOf("set", "let", "unset", "vars", "echo", "sleep")
        if (ctx.registry.get(targetCmd) == null && targetCmd.lowercase() !in allowedBuiltins) {
            return CommandResult(
                "Solo se permiten alias hacia comandos de Demuvys ('$targetCmd' no es válido).",
                isError = true
            )
        }

        ctx.settingsRepository.setTerminalAlias(name, body)
        return CommandResult("Alias guardado: $name -> \"$body\"")
    }

    private fun expandAliasTemplate(template: String, args: List<String>): String {
        var out = template
        val usedPositional = out.contains("$1") || out.contains("$*")
        out = out.replace("$*", args.joinToString(" "))
        for (i in 1..9) {
            val valStr = args.getOrNull(i - 1).orEmpty()
            out = out.replace("$$i", quoteIfHasSpace(valStr))
        }
        if (!usedPositional && args.isNotEmpty()) {
            out = "$out ${args.joinToString(" ") { quoteIfHasSpace(it) }}"
        }
        return out.trim()
    }

    private fun quoteIfHasSpace(s: String): String =
        if (s.contains(' ') && !s.startsWith("\"")) "\"$s\"" else s

    private fun assignVar(name: String, value: String, localScope: MutableMap<String, String>) {
        if (localScope !== sessionVars && localScope.containsKey(name)) {
            localScope[name] = value
        } else {
            sessionVars[name] = value
        }
    }

    suspend fun interpolate(
        input: String,
        ctx: CommandExecutionContext,
        localScope: Map<String, String> = sessionVars,
        positionalArgs: List<String> = emptyList()
    ): String {
        if (!input.contains('$')) return input
        val runtime = runtimeVariablesMap(ctx)
        val merged = LinkedHashMap<String, String>(runtime.size + sessionVars.size + localScope.size)
        merged.putAll(runtime)
        merged.putAll(sessionVars)
        merged.putAll(localScope)
        merged["#"] = positionalArgs.size.toString()
        merged["*"] = positionalArgs.joinToString(" ")
        positionalArgs.forEachIndexed { idx, arg -> merged[(idx + 1).toString()] = arg }

        // ${VAR}
        var result = Regex("\\$\\{([a-zA-Z0-9_#*]+)}").replace(input) { m ->
            merged[m.groupValues[1]].orEmpty()
        }
        // $VAR (no sustituye $1..$9 si estamos definiendo alias, esto nunca corre en alias)
        result = Regex("\\$([a-zA-Z_][a-zA-Z0-9_]*|[0-9]+|#|\\*)").replace(result) { m ->
            merged[m.groupValues[1]].orEmpty()
        }
        return result
    }

    private suspend fun runtimeVariablesMap(ctx: CommandExecutionContext): Map<String, String> {
        val state = ctx.playbackController.uiState.value
        val song = state.currentSong
        val settings = ctx.settingsRepository.getCurrentSettings()
        val lufs: LufsTelemetry = ctx.dspCoordinator.lufsTelemetry.value
        val device = ctx.audioDeviceMonitor.activeDevice.value?.deviceType?.label ?: "Estándar"
        return mapOf(
            "SONG_TITLE" to (song?.title ?: ""),
            "SONG_ARTIST" to (song?.artist ?: ""),
            "SONG_ALBUM" to (song?.album ?: ""),
            "SONG_FORMAT" to (song?.format ?: ""),
            "SONG_SAMPLE_RATE" to (song?.sampleRate?.toString() ?: "0"),
            "IS_PLAYING" to state.isPlaying.toString(),
            "ACTIVE_DEVICE" to device,
            "THEME" to settings.themeMode.key,
            "LUFS_INTEGRATED" to String.format("%.1f", lufs.integratedLufs)
        )
    }

    private suspend fun evaluateCondition(
        rawCond: String,
        ctx: CommandExecutionContext,
        localScope: Map<String, String>,
        positionalArgs: List<String>
    ): Boolean {
        var expr = interpolate(rawCond.trim(), ctx, localScope, positionalArgs).trim()
        var negate = false
        while (expr.startsWith("!") || expr.startsWith("not ", ignoreCase = true)) {
            negate = !negate
            expr = if (expr.startsWith("!")) expr.drop(1).trim() else expr.drop(4).trim()
        }

        val binaryResult: Boolean = run {
            val ops = listOf("==", "!=", ">=", "<=", ">", "<", " contains ", " startswith ")
            var matched: Boolean? = null
            for (op in ops) {
                val opIdx = expr.indexOf(op, ignoreCase = true)
                if (opIdx > 0) {
                    val left = unquote(expr.substring(0, opIdx).trim())
                    val right = unquote(expr.substring(opIdx + op.length).trim())
                    matched = when (op.trim().lowercase()) {
                        "==" -> left.equals(right, ignoreCase = true)
                        "!=" -> !left.equals(right, ignoreCase = true)
                        "contains" -> left.contains(right, ignoreCase = true)
                        "startswith" -> left.startsWith(right, ignoreCase = true)
                        ">" -> compareNumeric(left, right) > 0
                        "<" -> compareNumeric(left, right) < 0
                        ">=" -> compareNumeric(left, right) >= 0
                        "<=" -> compareNumeric(left, right) <= 0
                        else -> false
                    }
                    break
                }
            }
            matched ?: run {
                val atom = unquote(expr)
                atom.isNotBlank() &&
                    !atom.equals("false", ignoreCase = true) &&
                    !atom.equals("off", ignoreCase = true) &&
                    atom != "0"
            }
        }
        return if (negate) !binaryResult else binaryResult
    }

    private fun compareNumeric(left: String, right: String): Int {
        val lNum = left.toDoubleOrNull()
        val rNum = right.toDoubleOrNull()
        return if (lNum != null && rNum != null) lNum.compareTo(rNum) else left.compareTo(right, ignoreCase = true)
    }

    private data class IfBlockStructure(
        val thenLines: List<String>,
        val elseLines: List<String>,
        val endIndex: Int
    )

    private fun parseIfBlock(lines: List<String>, startIdx: Int): IfBlockStructure? {
        var depth = 0
        var elseIdx = -1
        for (i in startIdx until lines.size) {
            val l = lines[i]
            val isInlineThen = l.startsWith("if ", ignoreCase = true) &&
                Regex("^if\\s+.+?\\s+then\\s+.+$", RegexOption.IGNORE_CASE).matches(l)
            if (l.startsWith("if ", ignoreCase = true) && !isInlineThen) {
                depth++
            } else if (l.equals("else", ignoreCase = true) && depth == 1 && elseIdx < 0) {
                elseIdx = i
            } else if (l.equals("endif", ignoreCase = true)) {
                depth--
                if (depth == 0) {
                    val thenLines = if (elseIdx > 0) {
                        lines.subList(startIdx + 1, elseIdx)
                    } else {
                        lines.subList(startIdx + 1, i)
                    }
                    val elseLines = if (elseIdx > 0) {
                        lines.subList(elseIdx + 1, i)
                    } else emptyList()
                    return IfBlockStructure(thenLines, elseLines, i)
                }
            }
        }
        return null
    }

    private fun findMatchingEndFn(lines: List<String>, startIdx: Int): Int {
        var depth = 0
        for (i in startIdx until lines.size) {
            val l = lines[i]
            if (l.startsWith("fn ", ignoreCase = true)) {
                depth++
            } else if (l.equals("endfn", ignoreCase = true)) {
                depth--
                if (depth == 0) return i
            }
        }
        return -1
    }

    private fun parseFunctionHeader(line: String): Pair<String, List<String>>? {
        val body = line.drop(3).trim()
        if (body.isBlank()) return null
        val parenMatch = Regex("^([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\(([^)]*)\\)$").matchEntire(body)
        if (parenMatch != null) {
            val name = parenMatch.groupValues[1]
            val params = parenMatch.groupValues[2]
                .split(',', ' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() && VALID_IDENT_REGEX.matches(it) }
            return name to params
        }
        val parts = body.split(Regex("\\s+")).filter { it.isNotBlank() }
        val name = parts.firstOrNull() ?: return null
        if (!VALID_IDENT_REGEX.matches(name)) return null
        val params = parts.drop(1).filter { VALID_IDENT_REGEX.matches(it) }
        return name to params
    }

    private fun unquote(s: String): String {
        val t = s.trim()
        return if ((t.startsWith("\"") && t.endsWith("\"") && t.length >= 2) ||
            (t.startsWith("'") && t.endsWith("'") && t.length >= 2)
        ) {
            t.substring(1, t.length - 1)
        } else t
    }

    private fun stripQuotedContent(line: String): String {
        val sb = StringBuilder()
        var inQ = false
        var qChar = '"'
        for (c in line) {
            if (inQ) {
                if (c == qChar) inQ = false
            } else {
                if (c == '"' || c == '\'') {
                    inQ = true
                    qChar = c
                } else {
                    sb.append(c)
                }
            }
        }
        return sb.toString()
    }
}
