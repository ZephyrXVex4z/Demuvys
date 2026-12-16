package com.example.terminal

import com.example.model.UiMemoryMode
import com.example.model.UiMemoryTtl

/**
 * Comando de terminal para consultar y controlar la memoria de interfaz:
 * memory status|on|off|session|always|clear|ttl <horas>
 */
class MemoryTerminalCommand : TerminalCommand {
    override val name = "memory"
    override val syntax = "memory <status|on|off|session|always|clear|ttl <1|6|24|0|never>>"
    override val description = "Consulta, configura o limpia la memoria de posición y navegación de la interfaz."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("status", "on", "off", "session", "always", "clear", "ttl")
            .filter { it.startsWith(args[0].lowercase()) }
        2 -> when (args[0].lowercase()) {
            "ttl" -> listOf("1", "6", "24", "0", "never")
                .filter { it.startsWith(args[1].lowercase()) }
            else -> emptyList()
        }
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val store = ctx.uiMemoryStore
        val sub = args.firstOrNull()?.trim()?.lowercase() ?: "status"
        return when (sub) {
            "status", "info" -> {
                val settings = ctx.settingsRepository.getCurrentSettings()
                val summary = store?.statusSummary()
                    ?: "Memoria UI: ${settings.uiMemoryMode.label} (${settings.uiMemoryMode.key}) | " +
                        "Caducidad=${UiMemoryTtl.fromHours(settings.uiMemoryTtlHours).label} | " +
                        "Inicio=${settings.appStartDestination.label}"
                CommandResult(summary)
            }
            "on", "always", "siempre" -> {
                ctx.settingsRepository.setUiMemoryMode(UiMemoryMode.ALWAYS)
                val cur = ctx.settingsRepository.getCurrentSettings()
                store?.configure(UiMemoryMode.ALWAYS, cur.uiMemoryTtlHours, cur.appStartDestination)
                CommandResult("Memoria de interfaz activada en modo: Siempre (persiste al cerrar la app).")
            }
            "session", "sesion", "sesión" -> {
                ctx.settingsRepository.setUiMemoryMode(UiMemoryMode.SESSION)
                val cur = ctx.settingsRepository.getCurrentSettings()
                store?.configure(UiMemoryMode.SESSION, cur.uiMemoryTtlHours, cur.appStartDestination)
                CommandResult("Memoria de interfaz configurada en modo: Mientras la app esté abierta.")
            }
            "off", "desactivado" -> {
                ctx.settingsRepository.setUiMemoryMode(UiMemoryMode.OFF)
                val cur = ctx.settingsRepository.getCurrentSettings()
                store?.configure(UiMemoryMode.OFF, cur.uiMemoryTtlHours, cur.appStartDestination)
                CommandResult("Memoria de interfaz desactivada y limpiada.")
            }
            "clear", "limpiar", "reset" -> {
                store?.clearAll()
                CommandResult("Memoria de posición de interfaz borrada.")
            }
            "ttl" -> {
                val rawHours = args.getOrNull(1)
                    ?: return CommandResult("Uso: memory ttl <1|6|24|0|never>", isError = true)
                val hours = UiMemoryTtl.parseHours(rawHours)
                    ?: return CommandResult(
                        "Valor TTL inválido '$rawHours'. Usa 1, 6, 24 o 0 (never).",
                        isError = true
                    )
                ctx.settingsRepository.setUiMemoryTtlHours(hours)
                val cur = ctx.settingsRepository.getCurrentSettings()
                store?.configure(cur.uiMemoryMode, hours, cur.appStartDestination)
                val label = UiMemoryTtl.fromHours(hours).let {
                    if (it.hours == hours) it.label else "$hours h"
                }
                CommandResult("Caducidad de memoria de interfaz ajustada a: $label.")
            }
            else -> CommandResult("Uso: $syntax", isError = true)
        }
    }
}
