package com.example.terminal

import com.example.experience.CapabilityIds
import com.example.experience.ExperienceMode

/**
 * Comando modular para Google Cast / Chromecast:
 * `cast devices|connect <nombre>|disconnect|status`
 * Restringido al modo Avanzado (Avanzado y Experimental).
 */
class CastTerminalCommand : TerminalCommand {
    override val name: String = "cast"
    override val syntax: String = "cast <devices|connect <nombre>|disconnect|status>"
    override val description: String =
        "Controla Google Cast desde la terminal (disponible desde el modo Avanzado)."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("devices", "connect", "disconnect", "status")
            .filter { it.startsWith(args[0].lowercase()) }
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val snapshot = ctx.capabilityManager?.getCurrentSnapshot()
        if (snapshot != null) {
            if (!snapshot.mode.includes(ExperienceMode.ADVANCED)) {
                return CommandResult(
                    "El comando 'cast' está disponible a partir del modo Avanzado (modo actual: ${snapshot.mode.shortLabel}).",
                    isError = true
                )
            }
            if (!snapshot.isEnabled(CapabilityIds.CAST_STREAMING)) {
                return CommandResult(
                    "La capacidad Google Cast está desactivada en Experiencia / Plugins.",
                    isError = true
                )
            }
        }

        val manager = ctx.castManager
            ?: return CommandResult("Módulo Google Cast no inicializado en este contexto.", isError = true)

        val state = manager.uiState.value
        if (!state.isPlayServicesAvailable) {
            return CommandResult(
                "Google Play Services no está disponible en este dispositivo; Cast permanece oculto.",
                isError = true
            )
        }

        val sub = args.firstOrNull()?.lowercase()?.trim().orEmpty()
        return when (sub) {
            "status" -> CommandResult(manager.statusSummary())
            "devices" -> {
                val devices = manager.refreshDevices()
                if (devices.isEmpty()) {
                    CommandResult(
                        manager.uiState.value.errorMessage
                            ?: "No se detectaron dispositivos Chromecast en la red Wi-Fi.",
                        isError = manager.uiState.value.errorMessage != null
                    )
                } else {
                    val formatted = buildString {
                        appendLine("Dispositivos Cast detectados (${devices.size}):")
                        devices.forEachIndexed { idx, d ->
                            val marker = if (d.isConnected || d.id == manager.uiState.value.connectedDeviceId) " [ACTIVO]" else ""
                            val type = if (d.isCastGroup) " (Grupo)" else ""
                            appendLine("${idx + 1}. ${d.name}$type$marker")
                        }
                    }.trimEnd()
                    CommandResult(formatted)
                }
            }
            "connect" -> {
                val target = args.drop(1).joinToString(" ").trim()
                if (target.isBlank()) {
                    return CommandResult("Uso: cast connect <nombre>", isError = true)
                }
                val pbState = ctx.playbackController.uiState.value
                val res = manager.connectByNameOrId(
                    query = target,
                    currentPositionMs = ctx.playbackController.playbackPositionMs.value,
                    currentIndex = pbState.currentIndex
                )
                res.fold(
                    onSuccess = { dev ->
                        val prompt = manager.uiState.value.compatibilityPrompt
                        if (prompt != null) {
                            CommandResult(
                                "Cola con ${prompt.incompatibleEntries.size} pista(s) incompatible(s) con Cast. Confirma en pantalla si deseas transcodificar (BETA) u omitirlas."
                            )
                        } else {
                            CommandResult("Conectando con '${dev.name}'...")
                        }
                    },
                    onFailure = { err ->
                        CommandResult(err.message ?: "No se pudo conectar a '$target'.", isError = true)
                    }
                )
            }
            "disconnect" -> {
                manager.disconnect()
                CommandResult("Sesión Cast desconectada. Reproducción devuelta al dispositivo local.")
            }
            else -> CommandResult("Uso correcto: $syntax", isError = true)
        }
    }
}
