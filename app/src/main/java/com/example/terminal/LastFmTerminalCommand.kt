package com.example.terminal

import com.example.experience.CapabilityIds
import com.example.experience.ExperienceMode
import com.example.model.ScrobbleSyncStatus
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Comandos modulares de Terminal para integración opcional con Last.fm:
 * - lastfm status
 * - lastfm login [confirm | restart]
 * - lastfm logout
 * - lastfm sync
 * - lastfm queue
 */
object LastFmTerminalCommand {

    fun register(registry: CommandRegistry) {
        registry.register(LastFmCommand())
    }

    private class LastFmCommand : TerminalCommand {
        override val name = "lastfm"
        override val syntax = "lastfm <status | login [confirm|restart] | logout | sync | queue>"
        override val description =
            "Consulta estado, inicia/cierra sesión web, inspecciona cola offline y sincroniza scrobbles con Last.fm."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("status", "login", "logout", "sync", "queue")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("login", ignoreCase = true)) {
                listOf("confirm", "restart").filter { it.startsWith(args[1].lowercase()) }
            } else {
                emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val snap = ctx.capabilityManager?.getCurrentSnapshot()
            if (snap != null) {
                if (!snap.mode.includes(ExperienceMode.ADVANCED)) {
                    return CommandResult(
                        "Los comandos 'lastfm' requieren modo Avanzado o Experimental.",
                        isError = true
                    )
                }
                if (!snap.isEnabled(CapabilityIds.LASTFM_SERVICES)) {
                    return CommandResult(
                        "La capacidad Last.fm fue desactivada en Plugins y capacidades.",
                        isError = true
                    )
                }
            }

            val repo = ctx.lastFmRepository
                ?: return CommandResult("Módulo LastFmRepository no disponible en este contexto.", isError = true)

            val sub = args.firstOrNull()?.lowercase() ?: "status"
            return when (sub) {
                "status" -> {
                    val settings = ctx.settingsRepository.getCurrentSettings().lastFm
                    val cred = repo.credentialStatus.value
                    val queue = repo.queueSummary.first()
                    val online = repo.isDeviceOnline()
                    CommandResult(
                        buildString {
                            appendLine("=== Estado Last.fm ===")
                            appendLine("Integración: ${if (settings.enabled) "ON" else "OFF"} | Interruptor de red: ${if (settings.networkEnabled) "ON" else "OFF"} | Internet: ${if (online) "Disponible" else "Sin conexión"}")
                            appendLine("Scrobbling: ${if (settings.paused) "Pausado" else "Activo"} | Likes: ${if (settings.syncLikesEnabled) "Síncronos" else "Solo local"} | Fuente: ${settings.sourceFilter.label}")
                            appendLine("Cuenta: ${if (cred.isConnected) cred.connectedUsername else "Desconectado"} | Cifrado: ${cred.encryptionMethod}")
                            appendLine("Credenciales: ${if (cred.hasEffectiveCredentials) if (cred.usingUserOverride) "API usuario" else "BuildConfig (.env)" else "Sin configurar"}")
                            appendLine("Servidor API: ${settings.apiBaseUrl}")
                            append("Cola: ${queue.pendingScrobbles} pendientes, ${queue.failedScrobbles} reintentar, ${queue.pendingActions} likes, ${queue.syncedScrobbles} sincronizados")
                        }
                    )
                }

                "login" -> {
                    val action = args.getOrNull(1)?.lowercase()
                    val cred = repo.credentialStatus.value
                    if (cred.isConnected && action != "restart") {
                        return CommandResult("Ya estás conectado a Last.fm como '${cred.connectedUsername}'. Usa 'lastfm logout' para cambiar de cuenta.")
                    }
                    if ((cred.hasPendingToken && action != "restart") || action == "confirm") {
                        val confirmRes = repo.completePendingWebAuth()
                        if (confirmRes.isSuccess) {
                            return CommandResult("Sesión completada correctamente. Conectado como '${confirmRes.getOrNull()}'.")
                        }
                        if (action == "confirm") {
                            return CommandResult(
                                confirmRes.exceptionOrNull()?.message ?: "No se pudo confirmar la sesión web.",
                                isError = true
                            )
                        }
                    }

                    val launchRes = repo.startWebAuth()
                    launchRes.fold(
                        onSuccess = { auth ->
                            ctx.urlOpener?.invoke(auth.authUrl)
                            CommandResult(
                                "Autoriza MuZicBit en el navegador:\n${auth.authUrl}\n" +
                                    "Al terminar en la web, ejecuta 'lastfm login confirm' (o vuelve a Ajustes -> Servicios -> Last.fm)."
                            )
                        },
                        onFailure = { err ->
                            CommandResult(err.message ?: "No se pudo iniciar sesión en Last.fm.", isError = true)
                        }
                    )
                }

                "logout" -> {
                    repo.logout()
                    CommandResult("Sesión de Last.fm cerrada localmente (sessionKey eliminada del almacén cifrado).")
                }

                "sync" -> {
                    val result = repo.syncPendingQueue()
                    CommandResult(result.message, isError = !result.success)
                }

                "queue" -> {
                    val summary = repo.queueSummary.first()
                    val allScrobbles = ctx.libraryRepository.getScrobbleEntriesSnapshot()
                    val queued = allScrobbles.filter {
                        it.syncStatus == ScrobbleSyncStatus.PENDING || it.syncStatus == ScrobbleSyncStatus.FAILED
                    }
                    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    CommandResult(
                        buildString {
                            appendLine("=== Cola Offline Last.fm ===")
                            appendLine("Pendientes: ${summary.pendingScrobbles} | Con error: ${summary.failedScrobbles} | Likes/Unlikes pendientes: ${summary.pendingActions} | Sincronizados: ${summary.syncedScrobbles}")
                            if (queued.isEmpty()) {
                                append("No hay scrobbles pendientes en cola.")
                            } else {
                                appendLine("Próximos en cola (máx. 10):")
                                queued.take(10).forEachIndexed { idx, s ->
                                    val errSuffix = if (s.lastError.isNotBlank()) " • Error: ${s.lastError}" else ""
                                    appendLine("${idx + 1}. ${s.artist} — ${s.title} [${s.syncStatus} • ${fmt.format(Date(s.playedAtEpochSec * 1000L))}]$errSuffix")
                                }
                            }
                        }.trimEnd()
                    )
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }
    }
}
