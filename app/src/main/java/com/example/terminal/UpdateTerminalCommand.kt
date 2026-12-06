// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.terminal

import com.example.experience.ExperienceMode
import com.example.model.AppUpdateValidator
import com.example.model.AppUpdateVersionComparator
import com.example.model.DEFAULT_UPDATE_VERSION_URL
import com.example.model.OFFLINE_OPTIONAL_DISCLOSURE
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Comando modular para consultar y configurar avisos de nueva versión:
 * `update check on|off|now|status|url <dirección>`
 * La modificación de URL (`update check url <dirección>`) requiere modo Avanzado o Experimental.
 */
class UpdateTerminalCommand : TerminalCommand {
    override val name: String = "update"
    override val syntax: String = "update check <on|off|now|status|url <dirección>>"
    override val description: String =
        "Consulta actualizaciones opcionales por HTTPS, muestra el estado o cambia la URL en modo Avanzado."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("check", "status").filter { it.startsWith(args[0].lowercase()) }
        2 -> if (args[0].equals("check", ignoreCase = true)) {
            listOf("on", "off", "now", "status", "url")
                .filter { it.startsWith(args[1].lowercase()) }
        } else {
            emptyList()
        }
        3 -> if (args[0].equals("check", ignoreCase = true) && args[1].equals("url", ignoreCase = true)) {
            listOf(DEFAULT_UPDATE_VERSION_URL, "default")
                .filter { it.startsWith(args[2], ignoreCase = true) }
        } else {
            emptyList()
        }
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val repo = ctx.appUpdateRepository
            ?: return CommandResult("Módulo de actualizaciones no inicializado.", isError = true)

        if (args.isEmpty()) {
            return CommandResult("Uso correcto: $syntax", isError = true)
        }

        val normalizedArgs = if (args[0].equals("check", ignoreCase = true)) {
            args.drop(1)
        } else if (args[0].equals("status", ignoreCase = true)) {
            args
        } else {
            return CommandResult("Uso correcto: $syntax", isError = true)
        }

        val action = normalizedArgs.firstOrNull()?.lowercase()?.trim() ?: "status"
        return when (action) {
            "on", "enable", "si", "sí" -> {
                repo.setUpdateCheckEnabled(true)
                CommandResult("Avisos de nueva versión activados (consulta periódica por HTTPS sin telemetría).")
            }

            "off", "disable", "no" -> {
                repo.setUpdateCheckEnabled(false)
                CommandResult("Avisos de nueva versión desactivados.")
            }

            "now", "ahora" -> {
                val outcome = repo.checkForUpdates(isManual = true, forceNetwork = true)
                when {
                    outcome.errorMessage != null -> CommandResult(outcome.errorMessage, isError = true)
                    outcome.manifest != null && outcome.isUpdateAvailable -> {
                        val m = outcome.manifest
                        val mandatoryNote = if (
                            AppUpdateVersionComparator.isMandatoryUpdate(
                                repo.getInstalledVersionCode(),
                                m.minSupportedVersionCode
                            )
                        ) {
                            " [ACTUALIZACIÓN OBLIGATORIA]"
                        } else {
                            ""
                        }
                        CommandResult(
                            buildString {
                                appendLine("Nueva versión disponible: v${m.versionName} (código ${m.versionCode})$mandatoryNote")
                                appendLine("Tamaño: ${m.formattedSize()} | Publicada: ${m.releasedAt.ifBlank { "—" }}")
                                appendLine("Página oficial: ${m.pageUrl}")
                                if (m.releaseNotes.isNotBlank()) {
                                    append("Notas: ${m.releaseNotes}")
                                }
                            }.trimEnd()
                        )
                    }
                    else -> {
                        CommandResult("Tienes la versión más reciente instalada (v${repo.getInstalledVersionName()} / código ${repo.getInstalledVersionCode()}).")
                    }
                }
            }

            "status", "info" -> {
                val s = ctx.settingsRepository.getCurrentSettings().appUpdate
                val ui = repo.uiState.value
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                val lastCheckStr = if (s.lastCheckedAtMs > 0L) fmt.format(Date(s.lastCheckedAtMs)) else "Nunca"
                val cached = ui.cachedManifest
                val availableStr = if (cached != null && AppUpdateVersionComparator.isNewerVersion(ui.installedVersionCode, cached.versionCode)) {
                    "v${cached.versionName} (código ${cached.versionCode})"
                } else if (cached != null) {
                    "Al día (remota v${cached.versionName})"
                } else {
                    "Sin datos en caché"
                }
                val skippedStr = if (s.skippedVersionCode > 0L) s.skippedVersionCode.toString() else "Ninguna"
                CommandResult(
                    buildString {
                        appendLine("Estado de actualizaciones:")
                        appendLine("• Aviso automático: ${if (s.enabled) "ACTIVADO" else "DESACTIVADO"} (consentimiento: ${if (s.consentAnswered) "respondido" else "pendiente"})")
                        appendLine("• Versión instalada: v${ui.installedVersionName} (código ${ui.installedVersionCode})")
                        appendLine("• Última versión conocida: $availableStr")
                        appendLine("• Intervalo: cada ${s.checkIntervalHours} h | Solo Wi-Fi: ${if (s.wifiOnly) "Sí" else "No"}")
                        appendLine("• Notificación semanal: ${if (s.weeklyNotificationsEnabled) "ON" else "OFF"}")
                        appendLine("• Última comprobación: $lastCheckStr | Omitida: $skippedStr")
                        appendLine("• URL version.json: ${s.effectiveVersionUrl}")
                        append("• Privacidad: $OFFLINE_OPTIONAL_DISCLOSURE")
                    }
                )
            }

            "url" -> {
                val mode = ctx.capabilityManager?.getCurrentMode()
                if (mode != null && !mode.includes(ExperienceMode.ADVANCED)) {
                    return CommandResult(
                        "El subcomando 'update check url' solo está disponible en modo Avanzado o Experimental (modo actual: ${mode.shortLabel}).",
                        isError = true
                    )
                }
                val rawUrl = normalizedArgs.drop(1).joinToString(" ").trim()
                if (rawUrl.isEmpty()) {
                    return CommandResult("Uso: update check url <https://...|default>", isError = true)
                }
                val target = if (rawUrl.equals("default", ignoreCase = true) || rawUrl.equals("reset", ignoreCase = true)) {
                    DEFAULT_UPDATE_VERSION_URL
                } else {
                    AppUpdateValidator.normalizeHttpsUrl(rawUrl)
                        ?: return CommandResult(
                            "URL inválida '$rawUrl'. Debe comenzar por https:// y no contener espacios ni credenciales.",
                            isError = true
                        )
                }
                val res = repo.setCustomVersionUrl(target)
                res.fold(
                    onSuccess = { saved ->
                        CommandResult("URL de actualización configurada a: $saved")
                    },
                    onFailure = { err ->
                        CommandResult(err.message ?: "No se pudo actualizar la URL.", isError = true)
                    }
                )
            }

            else -> CommandResult("Subcomando desconocido '$action'. Uso correcto: $syntax", isError = true)
        }
    }
}
