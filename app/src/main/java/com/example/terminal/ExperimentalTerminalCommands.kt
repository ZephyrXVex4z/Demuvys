package com.example.terminal

import com.example.experience.CapabilityIds
import com.example.logging.LogCategory
import com.example.model.CustomTerminalCommandDef
import com.example.model.ZephyrMacro

/**
 * Comandos experimentales de Terminal:
 * - `macro`: crear, listar, ejecutar y borrar macros multipaso.
 * - `cmd`: crear, activar/desactivar y borrar comandos propios registrados en la consola.
 * - `logs`: consultar stream en tiempo real, ver errores persistentes y exportar offline.
 * - `plugin`: listar y activar/desactivar plugins o funciones beta por separado sin parar la música.
 * - `snapshot`: guardar y restaurar configuraciones anteriores completas.
 */
object ExperimentalTerminalCommands {

    val ZX_RESERVED_NAMES = setOf(
        "set", "let", "unset", "vars", "alias", "unalias",
        "echo", "sleep", "if", "else", "endif", "fn", "endfn", "return"
    )

    private val VALID_CMD_NAME_REGEX = Regex("^[a-zA-Z_][a-zA-Z0-9_-]{1,31}$")

    fun registerAll(registry: CommandRegistry) {
        registry.register(MacroCommand())
        registry.register(CustomCmdCommand())
        registry.register(LogsCommand())
        registry.register(PluginCommand())
        registry.register(SnapshotCommand())
    }

    private class MacroCommand : TerminalCommand {
        override val name = "macro"
        override val syntax = "macro <list | run \"Nombre\" | create \"Nombre\" \"paso1;;paso2\" | delete \"Nombre\">"
        override val description = "Crea, lista, ejecuta y elimina macros multipaso dentro del sandbox de Zephyr."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "run", "create", "delete").filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "list"
            val currentMacros = ctx.settingsRepository.getCurrentSettings().macros
            return when (sub) {
                "list" -> {
                    if (currentMacros.isEmpty()) {
                        CommandResult("No hay macros creadas. Ejemplo: macro create \"Noche\" \"theme set amoled;;crossfade 4\"")
                    } else {
                        val text = buildString {
                            appendLine("=== Macros guardadas (${currentMacros.size}) ===")
                            currentMacros.forEach { m ->
                                appendLine("• \"${m.name}\" (${m.steps.size} pasos)")
                                if (m.description.isNotBlank()) appendLine("  ${m.description}")
                                appendLine("  Pasos: ${m.steps.joinToString(" ;; ")}")
                            }
                        }.trimEnd()
                        CommandResult(text)
                    }
                }

                "run" -> {
                    val targetName = args.drop(1).joinToString(" ").trim()
                    if (targetName.isEmpty()) return CommandResult("Uso: macro run \"Nombre\"", isError = true)
                    val runner = ctx.macroRunner
                        ?: return CommandResult("El ejecutor de macros no está disponible en este contexto.", isError = true)
                    val results = runner(targetName)
                    val errCount = results.count { it.isError }
                    val summary = results.mapNotNull { it.message.takeIf { m -> m.isNotBlank() } }.joinToString("\n")
                    CommandResult(
                        message = summary.ifBlank { "Macro '$targetName' ejecutada ($errCount errores)." },
                        isError = errCount > 0
                    )
                }

                "create" -> {
                    if (args.size < 3) {
                        return CommandResult("Uso: macro create \"Nombre\" \"cmd1;;cmd2\" [descripción]", isError = true)
                    }
                    val macroName = args[1].trim()
                    val rawSteps = args[2].split(";;", "\n").map { it.trim() }.filter { it.isNotEmpty() }
                    if (macroName.isEmpty() || rawSteps.isEmpty()) {
                        return CommandResult("Debes indicar un nombre y al menos un paso válido.", isError = true)
                    }
                    val desc = args.drop(3).joinToString(" ").trim()
                    val validator = ZxScriptInterpreter { _, _ -> CommandResult("") }
                    rawSteps.forEachIndexed { idx, line ->
                        val sandboxErr = validator.validateSandboxLine(line)
                        if (sandboxErr != null) {
                            return CommandResult("Paso ${idx + 1} rechazado por sandbox: $sandboxErr", isError = true)
                        }
                    }
                    val existing = currentMacros.find { it.name.equals(macroName, ignoreCase = true) }
                    val macro = ZephyrMacro(
                        id = existing?.id ?: "macro_${System.currentTimeMillis()}",
                        name = macroName,
                        description = desc,
                        steps = rawSteps
                    )
                    ctx.settingsRepository.saveMacro(macro)
                    ctx.logManager?.i(LogCategory.SCRIPT, "Macro", "Macro '${macro.name}' guardada (${rawSteps.size} pasos).")
                    CommandResult("Macro '${macro.name}' guardada con ${rawSteps.size} pasos.")
                }

                "delete", "remove" -> {
                    val targetName = args.drop(1).joinToString(" ").trim()
                    if (targetName.isEmpty()) return CommandResult("Uso: macro delete \"Nombre\"", isError = true)
                    val target = currentMacros.find { it.name.equals(targetName, ignoreCase = true) || it.id == targetName }
                        ?: return CommandResult("Macro '$targetName' no encontrada.", isError = true)
                    ctx.backupManager.saveConfigSnapshot("Antes de eliminar macro '${target.name}'", ctx.capabilityManager)
                    ctx.settingsRepository.deleteMacro(target.id)
                    ctx.logManager?.w(LogCategory.SCRIPT, "Macro", "Macro '${target.name}' eliminada.")
                    CommandResult("Macro '${target.name}' eliminada.")
                }

                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class CustomCmdCommand : TerminalCommand {
        override val name = "cmd"
        override val syntax = "cmd <list | create <nombre> \"desc\" \"linea1;;linea2\" | enable <nombre> | disable <nombre> | delete <nombre>>"
        override val description = "Crea, activa o elimina comandos personalizados de la Terminal (sin sobrescribir integrados)."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "create", "enable", "disable", "delete").filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "list"
            val customList = ctx.settingsRepository.getCurrentSettings().customCommands
            return when (sub) {
                "list" -> {
                    if (customList.isEmpty()) {
                        CommandResult("No hay comandos personalizados. Ejemplo: cmd create mi_eq \"Activa Rock\" \"eq preset \\\"Rock\\\";;theme set amoled\"")
                    } else {
                        val text = buildString {
                            appendLine("=== Comandos personalizados (${customList.size}) ===")
                            customList.forEach { c ->
                                val status = if (c.enabled) "ACTIVO" else "DESACTIVADO"
                                appendLine("• ${c.name} [$status] — ${c.description}")
                                appendLine("  Cuerpo: ${c.bodyLines.joinToString(" ;; ")}")
                            }
                        }.trimEnd()
                        CommandResult(text)
                    }
                }

                "create" -> {
                    if (args.size < 4) {
                        return CommandResult("Uso: cmd create <nombre> \"descripción\" \"cmd1;;cmd2\"", isError = true)
                    }
                    val rawName = args[1].trim().lowercase()
                    if (!VALID_CMD_NAME_REGEX.matches(rawName)) {
                        return CommandResult("Nombre inválido '$rawName'. Usa 2–32 caracteres alfanuméricos o '_'/'-'.", isError = true)
                    }
                    if (ctx.registry.isBuiltIn(rawName) || rawName in ZX_RESERVED_NAMES) {
                        return CommandResult("El nombre '$rawName' está reservado para un comando integrado de Zephyr.", isError = true)
                    }
                    val desc = args[2].trim().ifBlank { "Comando personalizado" }
                    val bodyLines = args.drop(3).joinToString(" ").split(";;", "\n")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (bodyLines.isEmpty()) {
                        return CommandResult("El cuerpo del comando no puede estar vacío.", isError = true)
                    }
                    val validator = ZxScriptInterpreter { _, _ -> CommandResult("") }
                    bodyLines.forEachIndexed { idx, line ->
                        val err = validator.validateSandboxLine(line)
                        if (err != null) {
                            return CommandResult("Línea ${idx + 1} bloqueada por sandbox: $err", isError = true)
                        }
                    }

                    val def = CustomTerminalCommandDef(
                        name = rawName,
                        syntax = "$rawName [args...]",
                        description = desc,
                        bodyLines = bodyLines,
                        enabled = true
                    )
                    ctx.settingsRepository.saveCustomCommand(def)
                    ctx.customCommandSync?.invoke()
                    ctx.logManager?.i(LogCategory.TERMINAL, "CustomCmd", "Comando personalizado '$rawName' registrado.")
                    CommandResult("Comando personalizado '$rawName' creado y activado.")
                }

                "enable", "disable" -> {
                    val target = args.getOrNull(1)?.trim()?.lowercase()
                        ?: return CommandResult("Uso: cmd $sub <nombre>", isError = true)
                    val enable = sub == "enable"
                    val ok = ctx.settingsRepository.setCustomCommandEnabled(target, enable)
                    if (!ok) return CommandResult("No existe el comando personalizado '$target'.", isError = true)
                    ctx.customCommandSync?.invoke()
                    ctx.logManager?.i(LogCategory.TERMINAL, "CustomCmd", "Comando '$target' ${if (enable) "activado" else "desactivado"}.")
                    CommandResult("Comando personalizado '$target' ${if (enable) "activado" else "desactivado"}.")
                }

                "delete", "remove" -> {
                    val target = args.getOrNull(1)?.trim()?.lowercase()
                        ?: return CommandResult("Uso: cmd delete <nombre>", isError = true)
                    ctx.backupManager.saveConfigSnapshot("Antes de eliminar comando '$target'", ctx.capabilityManager)
                    val ok = ctx.settingsRepository.deleteCustomCommand(target)
                    if (!ok) return CommandResult("No existe el comando personalizado '$target'.", isError = true)
                    ctx.customCommandSync?.invoke()
                    ctx.logManager?.w(LogCategory.TERMINAL, "CustomCmd", "Comando personalizado '$target' eliminado.")
                    CommandResult("Comando personalizado '$target' eliminado.")
                }

                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class LogsCommand : TerminalCommand {
        override val name = "logs"
        override val syntax = "logs <tail [N] | errors [N] | clear | clear-errors | export [archivo.txt]>"
        override val description = "Consulta el registro en tiempo real, historial persistente de errores y exportación offline."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("tail", "errors", "clear", "clear-errors", "export").filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].lowercase() in setOf("tail", "errors")) listOf("15", "30", "50") else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val lm = ctx.logManager
                ?: return CommandResult("El gestor de logs no está inicializado.", isError = true)
            val sub = args.firstOrNull()?.lowercase() ?: "tail"
            return when (sub) {
                "tail", "live" -> {
                    val limit = args.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 100) ?: 20
                    val entries = lm.liveLogs.value.takeLast(limit)
                    if (entries.isEmpty()) return CommandResult("No hay logs recientes en vivo.")
                    val txt = buildString {
                        appendLine("=== Últimos ${entries.size} eventos en vivo ===")
                        entries.forEach { e ->
                            appendLine("[${e.formattedTimestamp()}] [${e.level.label}] [${e.category.label}/${e.tag}] ${e.message}")
                        }
                    }.trimEnd()
                    CommandResult(txt)
                }

                "errors" -> {
                    val limit = args.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 100) ?: 20
                    val errs = lm.persistedErrorLogs.value.takeLast(limit)
                    if (errs.isEmpty()) return CommandResult("Sin errores ni advertencias persistentes.")
                    val txt = buildString {
                        appendLine("=== Errores y advertencias persistentes (${errs.size}) ===")
                        errs.forEach { e ->
                            appendLine("[${e.formattedDateTimestamp()}] [${e.level.label}] [${e.category.label}/${e.tag}] ${e.message}")
                        }
                    }.trimEnd()
                    CommandResult(txt)
                }

                "clear" -> {
                    lm.clearLiveLogs()
                    CommandResult("Visor en vivo limpiado (archivo de errores guardado intacto).")
                }

                "clear-errors", "clear_errors" -> {
                    lm.clearPersistedErrors()
                    CommandResult("Historial persistente de errores borrado.")
                }

                "export" -> {
                    val fileName = args.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
                        ?: "zephyr_logs_${System.currentTimeMillis()}.txt"
                    val out = ctx.backupManager.exportTextToLocalFile(fileName, lm.formatForExport())
                    CommandResult("Logs exportados offline en: ${out.absolutePath}")
                }

                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class PluginCommand : TerminalCommand {
        override val name = "plugin"
        override val syntax = "plugin <list | enable <id> | disable <id>>"
        override val description = "Activa o desactiva módulos beta/experimentales por separado sin afectar la reproducción principal."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "enable", "disable").filter { it.startsWith(args[0].lowercase()) }
            2 -> listOf(
                CapabilityIds.LAB_LUFS,
                CapabilityIds.LAB_CONVOLVER_IR,
                CapabilityIds.LAB_VISUALIZERS,
                CapabilityIds.TERMINAL_SHELL,
                CapabilityIds.ZX_SCRIPTING,
                CapabilityIds.MACROS_CUSTOM_COMMANDS,
                CapabilityIds.LOGS_VIEWER
            ).filter { it.startsWith(args[1].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val capMgr = ctx.capabilityManager
                ?: return CommandResult("CapabilityManager no disponible.", isError = true)
            val sub = args.firstOrNull()?.lowercase() ?: "list"
            val snap = capMgr.getCurrentSnapshot()
            return when (sub) {
                "list" -> {
                    val toggleables = snap.toggleablePluginDescriptors()
                    if (toggleables.isEmpty()) {
                        return CommandResult("No hay plugins desactivables en modo ${snap.mode.title}.")
                    }
                    val text = buildString {
                        appendLine("=== Plugins y funciones desactivables (${snap.mode.shortLabel}) ===")
                        toggleables.forEach { d ->
                            val state = if (snap.isEnabled(d.id)) "ACTIVO" else "DESACTIVADO"
                            val badge = d.stability.badgeLabel?.let { " [$it]" } ?: ""
                            appendLine("• ${d.id} -> $state$badge (${d.title})")
                        }
                        append("Nota: la reproducción Hi-Res principal permanece siempre protegida e ininterrumpida.")
                    }
                    CommandResult(text)
                }

                "enable", "on", "disable", "off" -> {
                    val capId = args.getOrNull(1)?.trim()
                        ?: return CommandResult("Uso: plugin $sub <id>", isError = true)
                    val enable = sub == "enable" || sub == "on"
                    ctx.backupManager.saveConfigSnapshot(
                        reason = "Antes de ${if (enable) "activar" else "desactivar"} plugin $capId",
                        capabilityManager = capMgr
                    )
                    val result = capMgr.setCapabilityEnabled(capId, enable)
                    result.fold(
                        onSuccess = { msg -> CommandResult("$msg La reproducción principal sigue activa.") },
                        onFailure = { err -> CommandResult(err.message ?: "No se pudo cambiar '$capId'.", isError = true) }
                    )
                }

                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class SnapshotCommand : TerminalCommand {
        override val name = "snapshot"
        override val syntax = "snapshot <list | save [nota] | restore [latest|id]>"
        override val description = "Guarda puntos de restauración de configuración y permite volver al estado anterior."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "save", "restore").filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("restore", ignoreCase = true)) listOf("latest") else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "list"
            return when (sub) {
                "list" -> {
                    val list = ctx.backupManager.listConfigSnapshots()
                    if (list.isEmpty()) {
                        CommandResult("No hay puntos de restauración guardados. Usa 'snapshot save [nota]'.")
                    } else {
                        val txt = buildString {
                            appendLine("=== Configuraciones guardadas (${list.size}) ===")
                            list.forEach { s ->
                                appendLine("• ${s.id} (${s.formattedTime()}) — ${s.reason} [modo=${s.experienceModeKey}, off=${s.disabledCapabilitiesCount}]")
                            }
                        }.trimEnd()
                        CommandResult(txt)
                    }
                }

                "save" -> {
                    val note = args.drop(1).joinToString(" ").trim().ifBlank { "Manual desde Terminal" }
                    val snap = ctx.backupManager.saveConfigSnapshot(note, ctx.capabilityManager)
                    CommandResult("Configuración guardada: ${snap.id} (${snap.reason}).")
                }

                "restore" -> {
                    val target = args.getOrNull(1)?.trim().orEmpty().ifBlank { "latest" }
                    val report = ctx.backupManager.restoreConfigSnapshot(target, ctx.capabilityManager)
                    CommandResult(report.message, isError = !report.success)
                }

                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }
}
