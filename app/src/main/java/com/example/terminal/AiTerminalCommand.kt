// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.terminal

import com.example.experience.CapabilityIds
import com.example.experience.ExperienceMode
import com.example.model.AiCatalogDetailMode
import com.example.model.AiChatAppearance
import com.example.model.AiChatBackgroundType
import com.example.model.AiChatStyle
import com.example.model.AiChatThemePalette
import com.example.model.AiProcessDisplayMode
import com.example.model.AiProviderType
import com.example.model.AiTypingSpeed
import com.example.model.AiUsageStats
import com.example.model.AppThemeMode
import com.example.model.BuiltInAiChatPresets
import com.example.ui.theme.AiChatColorUtils
import java.util.Locale

/**
 * Comandos modulares de Terminal para el Asistente IA (BETA - BYOK):
 * - ai status
 * - ai on | off
 * - ai ask <texto>
 * - ai key set | clear
 * - ai test
 * - ai provider deepseek | gemini | custom [https_url]
 * - ai model <id>
 * - ai context [compact|songs]
 * - ai clear
 * - ai usage
 * - ai catalog rebuild | status | export
 * - ai orb on | off
 * - ai theme preset <nombre> | bg|user|ai|accent <#HEX> | style modern|bubbles|compact | reset
 * - ai typing fast|normal|slow|instant
 * - ai steps none|current|full
 * - ai name <texto>
 * - ai log [clear]
 */
object AiTerminalCommand {

    fun register(registry: CommandRegistry) {
        registry.register(AiCommand())
    }

    private class AiCommand : TerminalCommand {
        override val name = "ai"
        override val syntax =
            "ai <status|on|off|ask <texto>|key set|key clear|test|provider <deepseek|gemini|custom>|model <id>|context [compact|songs]|clear|usage|catalog <rebuild|status|export>|orb <on|off>|theme <preset|bg|user|ai|accent|style|reset>|typing <fast|normal|slow|instant>|steps <none|current|full>|name <texto>|log [clear]>"
        override val description =
            "Controla el Asistente IA conversacional (BETA), su apariencia del chat y su clave API sin guardar secretos en el historial."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf(
                "status", "on", "off", "ask", "key", "test", "provider",
                "model", "context", "clear", "usage", "catalog", "orb",
                "theme", "typing", "steps", "name", "log"
            ).filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "key" -> listOf("set", "clear").filter { it.startsWith(args[1].lowercase()) }
                "provider" -> listOf("deepseek", "gemini", "custom").filter { it.startsWith(args[1].lowercase()) }
                "context" -> listOf("compact", "songs").filter { it.startsWith(args[1].lowercase()) }
                "catalog" -> listOf("rebuild", "status", "export").filter { it.startsWith(args[1].lowercase()) }
                "orb" -> listOf("on", "off").filter { it.startsWith(args[1].lowercase()) }
                "theme" -> listOf("preset", "bg", "user", "ai", "accent", "style", "reset")
                    .filter { it.startsWith(args[1].lowercase()) }
                "typing" -> listOf("fast", "normal", "slow", "instant").filter { it.startsWith(args[1].lowercase()) }
                "steps" -> listOf("none", "current", "full").filter { it.startsWith(args[1].lowercase()) }
                "log" -> listOf("clear").filter { it.startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            3 -> when (args[0].lowercase()) {
                "theme" -> when (args[1].lowercase()) {
                    "preset" -> BuiltInAiChatPresets.all.map { it.name.lowercase(Locale.ROOT) }
                        .filter { it.startsWith(args[2].lowercase()) }
                    "style" -> listOf("modern", "bubbles", "compact").filter { it.startsWith(args[2].lowercase()) }
                    else -> emptyList()
                }
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val snap = ctx.capabilityManager?.getCurrentSnapshot()
            if (snap != null) {
                if (!snap.mode.includes(ExperienceMode.ADVANCED)) {
                    return CommandResult(
                        "Los comandos 'ai' requieren modo Avanzado o Experimental.",
                        isError = true
                    )
                }
                if (!snap.isEnabled(CapabilityIds.AI_ASSISTANT)) {
                    return CommandResult(
                        "La capacidad Asistente IA está desactivada en Plugins y capacidades.",
                        isError = true
                    )
                }
            }

            val repo = ctx.aiAssistantRepository
                ?: return CommandResult("Módulo AiAssistantRepository no disponible en este contexto.", isError = true)

            val sub = args.firstOrNull()?.lowercase() ?: "status"
            return when (sub) {
                "status" -> {
                    val s = repo.getCurrentSettings()
                    val cred = repo.credentialStatus.value
                    val cat = repo.catalogStatus.value
                    val usage = ctx.settingsRepository.getCurrentAiUsage().normalizedForNow()
                    CommandResult(
                        buildString {
                            appendLine("=== Asistente IA (BETA • BYOK) ===")
                            appendLine("Asistente: ${if (s.enabled) "ON" else "OFF"} | Red: ${if (s.networkEnabled) "ON" else "OFF"} | Consentimiento: ${if (s.consentAccepted) "Aceptado" else "Pendiente"}")
                            appendLine("Nombre chat: ${s.assistantName} | Estilo: ${s.chatStyle.label} | Procesos: ${s.processDisplayMode.label} | Escritura: ${s.typingSpeed.label}")
                            appendLine("Apariencia chat: ${s.appearance.activePresetName} (seguir tema: ${if (s.appearance.followAppTheme) "Sí" else "No"}) | Streaming BETA: ${if (s.streamingEnabled) "ON" else "OFF"}")
                            appendLine("Proveedor: ${s.providerType.displayName} | Modelo: ${s.activeModel().ifBlank { "(sin definir)" }}")
                            appendLine("Endpoint HTTPS: ${s.resolvedHttpsEndpoint() ?: "(sin definir)"}")
                            appendLine("Clave API: ${cred.maskedLabel} (${cred.encryptionMethod})")
                            appendLine("Contexto: ${s.catalogDetailMode.label} (límite ${s.maxContextTokensEstimate} tokens) | Estadísticas escucha: ${if (s.shareListeningStats) "Sí" else "No"}")
                            appendLine("Orbe ThinkingOrb: ${if (s.orbEnabled) "ON" else "OFF"}")
                            appendLine("Catálogo local: ${cat.counts.songs} canciones, ${cat.counts.albums} álbumes, ${cat.counts.artists} artistas (${if (cat.ready) "listo" else "sin construir"})")
                            val usdFormatted = String.format(Locale.US, "%.4f", usage.monthlyEstimatedUsd)
                            append("Uso: hoy ${usage.dailyMessages}/${s.dailyMessageLimit} msgs | mes ${usage.monthlyMessages} msgs • ~\$$usdFormatted / \$${String.format(Locale.US, "%.2f", s.monthlyBudgetUsd)} USD")
                        }
                    )
                }

                "on" -> {
                    repo.updateSettings { it.copy(enabled = true, networkEnabled = true, consentAccepted = true) }
                    CommandResult("Asistente IA activado (enabled=ON, networkEnabled=ON, consentimiento registrado).")
                }

                "off" -> {
                    repo.updateSettings { it.copy(enabled = false, networkEnabled = false) }
                    CommandResult("Asistente IA y su acceso de red desactivados (OFF).")
                }

                "ask" -> {
                    val prompt = args.drop(1).joinToString(" ").trim()
                    if (prompt.isBlank()) {
                        return CommandResult("Uso: ai ask <texto>", isError = true)
                    }
                    val reply = repo.askFromTerminal(prompt)
                    val extra = buildString {
                        appendLine(reply.text)
                        reply.executionReceipt?.let { appendLine("▶ ${it.summary}") }
                        if (reply.enBiblioteca.isNotEmpty()) {
                            appendLine("En biblioteca:")
                            reply.enBiblioteca.take(8).forEach {
                                val albumSuffix = if (it.album.isNotBlank()) " — ${it.album}" else ""
                                appendLine("  • ${it.titulo.ifBlank { it.album }} — ${it.artista}$albumSuffix")
                            }
                        }
                        if (reply.externos.isNotEmpty()) {
                            appendLine("Externos (no están en tu biblioteca):")
                            reply.externos.take(5).forEach {
                                appendLine("  • ${it.artista} (${it.motivo})")
                            }
                        }
                        reply.tokenSummary?.let { append(it) }
                    }.trimEnd()
                    CommandResult(extra, isError = reply.isError)
                }

                "key" -> {
                    val keyAction = args.getOrNull(1)?.lowercase()
                    when (keyAction) {
                        "set" -> {
                            if (args.size > 2) {
                                CommandResult(
                                    "Por seguridad NO escribas la clave en la línea de comandos. Usa 'ai key set' sin argumentos para abrir el diálogo oculto.",
                                    isError = true
                                )
                            } else {
                                repo.requestTerminalSecureKeyDialog()
                                CommandResult("Abriendo diálogo seguro (entrada oculta) para guardar tu clave API…")
                            }
                        }
                        "clear" -> {
                            repo.clearApiKey()
                            CommandResult("Clave API eliminada del almacén cifrado.")
                        }
                        else -> CommandResult("Uso: ai key <set|clear>", isError = true)
                    }
                }

                "test" -> {
                    val res = repo.testConnection()
                    val codeNote = if (res.httpCode > 0) " (HTTP ${res.httpCode})" else ""
                    CommandResult(
                        "${res.message}$codeNote",
                        isError = !res.success
                    )
                }

                "provider" -> {
                    val targetRaw = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Uso: ai provider <deepseek|gemini|custom> [https_url]", isError = true)
                    val target = when (targetRaw) {
                        "deepseek" -> AiProviderType.DEEPSEEK
                        "gemini" -> AiProviderType.GEMINI
                        "custom" -> AiProviderType.CUSTOM
                        else -> return CommandResult("Proveedor inválido '$targetRaw'. Usa deepseek, gemini o custom.", isError = true)
                    }
                    val customUrlArg = args.getOrNull(2)?.trim().orEmpty()
                    if (target == AiProviderType.CUSTOM && customUrlArg.isNotBlank() &&
                        !customUrlArg.startsWith("https://", ignoreCase = true)
                    ) {
                        return CommandResult("El endpoint personalizado debe usar HTTPS obligatorio.", isError = true)
                    }
                    repo.updateSettings { current ->
                        current.copy(
                            providerType = target,
                            customBaseUrl = if (target == AiProviderType.CUSTOM && customUrlArg.isNotBlank()) {
                                customUrlArg
                            } else {
                                current.customBaseUrl
                            }
                        )
                    }
                    CommandResult("Proveedor cambiado a ${target.displayName}.")
                }

                "model" -> {
                    val modelId = args.drop(1).joinToString(" ").trim()
                    if (modelId.isBlank()) {
                        return CommandResult("Uso: ai model <id>", isError = true)
                    }
                    repo.updateSettings { current ->
                        when (current.providerType) {
                            AiProviderType.DEEPSEEK -> current.copy(deepSeekModel = modelId)
                            AiProviderType.GEMINI -> current.copy(geminiModel = modelId)
                            AiProviderType.CUSTOM -> current.copy(customModel = modelId)
                        }
                    }
                    CommandResult("Modelo actualizado a '$modelId'.")
                }

                "context" -> {
                    val modeArg = args.getOrNull(1)?.lowercase()
                    if (modeArg != null) {
                        val mode = when (modeArg) {
                            "compact", "compacto" -> AiCatalogDetailMode.COMPACT
                            "songs", "canciones", "with_songs" -> AiCatalogDetailMode.WITH_SONGS
                            else -> return CommandResult("Modo inválido '$modeArg'. Usa compact o songs.", isError = true)
                        }
                        repo.updateSettings { it.copy(catalogDetailMode = mode) }
                    }
                    val preview = repo.buildPromptInspectionPreview()
                    CommandResult(preview.formatInspectionPreview())
                }

                "clear" -> {
                    repo.clearChatHistory()
                    CommandResult("Historial de chat del Asistente IA borrado.")
                }

                "usage" -> {
                    val s = repo.getCurrentSettings()
                    val u: AiUsageStats = ctx.settingsRepository.getCurrentAiUsage().normalizedForNow()
                    CommandResult(
                        buildString {
                            appendLine("=== Uso y presupuesto del Asistente IA ===")
                            appendLine("Día (${u.dayKey}): ${u.dailyMessages}/${s.dailyMessageLimit} mensajes")
                            appendLine("Mes (${u.monthKey}): ${u.monthlyMessages} mensajes | Total histórico: ${u.totalMessagesAllTime}")
                            appendLine("Tokens mes: in no-caché ${u.monthlyUncachedInputTokens} | in caché ${u.monthlyCachedInputTokens} | out ${u.monthlyOutputTokens}")
                            appendLine("Última llamada: ~\$${String.format(Locale.US, "%.5f", u.lastCallEstimatedUsd)} USD")
                            append("Gasto mensual estimado: ~\$${String.format(Locale.US, "%.4f", u.monthlyEstimatedUsd)} USD / Tope \$${String.format(Locale.US, "%.2f", s.monthlyBudgetUsd)} USD")
                        }
                    )
                }

                "catalog" -> {
                    when (args.getOrNull(1)?.lowercase() ?: "status") {
                        "rebuild" -> {
                            val st = repo.rebuildCatalogNow()
                            CommandResult(
                                "Catálogo reconstruido: ${st.counts.songs} canciones, ${st.counts.albums} álbumes, ${st.counts.artists} artistas."
                            )
                        }
                        "status" -> {
                            val st = repo.catalogStatus.value
                            CommandResult(
                                "Catálogo AI: ${if (st.ready) "Disponible" else "Sin construir"} | Canciones: ${st.counts.songs} | Álbumes: ${st.counts.albums} | Artistas: ${st.counts.artists} | Tamaño: ${st.fileSizeBytes} bytes"
                            )
                        }
                        "export" -> {
                            val res = repo.exportCatalogToInternalFile()
                            res.fold(
                                onSuccess = { f ->
                                    CommandResult("Catálogo exportado sin rutas ni URIs en: ${f.absolutePath}")
                                },
                                onFailure = { err ->
                                    CommandResult(err.message ?: "Error al exportar catálogo.", isError = true)
                                }
                            )
                        }
                        else -> CommandResult("Uso: ai catalog <rebuild|status|export>", isError = true)
                    }
                }

                "orb" -> {
                    when (args.getOrNull(1)?.lowercase()) {
                        "on" -> {
                            repo.updateSettings { it.copy(orbEnabled = true) }
                            CommandResult("Orbe animado del Asistente IA activado (ON).")
                        }
                        "off" -> {
                            repo.updateSettings { it.copy(orbEnabled = false) }
                            CommandResult("Orbe animado del Asistente IA desactivado (OFF).")
                        }
                        else -> CommandResult("Uso: ai orb <on|off>", isError = true)
                    }
                }

                "theme" -> {
                    val themeSub = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult(
                            "Uso: ai theme <preset <nombre>|bg <#HEX>|user <#HEX>|ai <#HEX>|accent <#HEX>|style <modern|bubbles|compact>|reset>",
                            isError = true
                        )
                    when (themeSub) {
                        "preset" -> {
                            val presetQuery = args.drop(2).joinToString(" ").trim()
                            if (presetQuery.isBlank()) {
                                val available = BuiltInAiChatPresets.all.joinToString(", ") { it.name }
                                return CommandResult("Uso: ai theme preset <nombre>. Disponibles: $available", isError = true)
                            }
                            val current = repo.getCurrentSettings()
                            val found = BuiltInAiChatPresets.findByName(presetQuery, current.appearance.customPresets)
                                ?: return CommandResult("Preset '$presetQuery' no encontrado.", isError = true)
                            repo.updateSettings { s ->
                                s.copy(appearance = BuiltInAiChatPresets.applyPreset(s.appearance, found))
                            }
                            CommandResult("Apariencia del chat cambiada al preset '${found.name}'.")
                        }
                        "style" -> {
                            val styleArg = args.getOrNull(2)?.lowercase()
                                ?: return CommandResult("Uso: ai theme style <modern|bubbles|compact>", isError = true)
                            val target = when (styleArg) {
                                "modern", "moderno" -> AiChatStyle.MODERN
                                "bubbles", "burbujas" -> AiChatStyle.BUBBLES
                                "compact", "compacto" -> AiChatStyle.COMPACT
                                else -> return CommandResult("Estilo inválido '$styleArg'. Usa modern, bubbles o compact.", isError = true)
                            }
                            repo.updateSettings { it.copy(chatStyle = target) }
                            CommandResult("Estilo del chat cambiado a ${target.label}.")
                        }
                        "reset" -> {
                            repo.updateSettings {
                                it.copy(
                                    chatStyle = AiChatStyle.MODERN,
                                    appearance = AiChatAppearance(customPresets = it.appearance.customPresets)
                                )
                            }
                            CommandResult("Apariencia del chat restablecida a 'Seguir tema' y estilo Moderno.")
                        }
                        "bg", "user", "ai", "accent" -> {
                            val rawHex = args.getOrNull(2)
                                ?: return CommandResult("Uso: ai theme $themeSub <#HEX>", isError = true)
                            val parsed = AiChatColorUtils.parseHexColorOrNull(rawHex)
                                ?: return CommandResult("Color HEX inválido '$rawHex'. Usa formato #RRGGBB.", isError = true)
                            val hex = AiChatColorUtils.colorToHex(parsed)
                            val appThemeMode = ctx.settingsRepository.getCurrentSettings().themeMode
                            val updatePalettes: (AiChatAppearance) -> AiChatAppearance = { app ->
                                val transform: (AiChatThemePalette) -> AiChatThemePalette = { pal ->
                                    when (themeSub) {
                                        "bg" -> pal.copy(backgroundType = AiChatBackgroundType.SOLID, bgHex = hex)
                                        "user" -> pal.copy(userBubbleHex = hex)
                                        "ai" -> pal.copy(aiTextHex = hex)
                                        else -> pal.copy(accentHex = hex)
                                    }
                                }
                                when (appThemeMode) {
                                    AppThemeMode.LIGHT -> app.withPalette(isDark = false, transform = transform)
                                    AppThemeMode.DARK, AppThemeMode.AMOLED -> app.withPalette(isDark = true, transform = transform)
                                    AppThemeMode.AUTO -> app.copy(
                                        followAppTheme = false,
                                        lightPalette = transform(app.lightPalette).normalized(false),
                                        darkPalette = transform(app.darkPalette).normalized(true),
                                        activePresetName = "Personalizado"
                                    )
                                }
                            }
                            repo.updateSettings { s -> s.copy(appearance = updatePalettes(s.appearance)) }
                            CommandResult("Color '$themeSub' del chat actualizado a $hex.")
                        }
                        else -> CommandResult(
                            "Subcomando 'ai theme' inválido '$themeSub'. Usa preset, bg, user, ai, accent, style o reset.",
                            isError = true
                        )
                    }
                }

                "typing" -> {
                    val speedArg = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Uso: ai typing <fast|normal|slow|instant>", isError = true)
                    val speed = when (speedArg) {
                        "fast", "rapida", "rápida" -> AiTypingSpeed.FAST
                        "normal" -> AiTypingSpeed.NORMAL
                        "slow", "lenta" -> AiTypingSpeed.SLOW
                        "instant", "instantanea", "instantánea", "off" -> AiTypingSpeed.INSTANT
                        else -> return CommandResult("Velocidad inválida '$speedArg'. Usa fast, normal, slow o instant.", isError = true)
                    }
                    repo.updateSettings { it.copy(typingSpeed = speed) }
                    CommandResult("Velocidad de escritura del chat: ${speed.label}.")
                }

                "steps" -> {
                    val modeArg = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Uso: ai steps <none|current|full>", isError = true)
                    val mode = when (modeArg) {
                        "none", "ninguno", "off" -> AiProcessDisplayMode.NONE
                        "current", "actual" -> AiProcessDisplayMode.CURRENT_ONLY
                        "full", "completa" -> AiProcessDisplayMode.FULL_LIST
                        else -> return CommandResult("Modo inválido '$modeArg'. Usa none, current o full.", isError = true)
                    }
                    repo.updateSettings { it.copy(processDisplayMode = mode) }
                    CommandResult("Visualización de procesos del chat: ${mode.label}.")
                }

                "name" -> {
                    val nextName = args.drop(1).joinToString(" ").trim()
                    if (nextName.isBlank()) {
                        return CommandResult("Uso: ai name <texto>", isError = true)
                    }
                    val safeName = nextName.take(32)
                    repo.updateSettings { it.copy(assistantName = safeName) }
                    CommandResult("Nombre del asistente actualizado a '$safeName'.")
                }

                "log" -> {
                    when (args.getOrNull(1)?.lowercase()) {
                        "clear" -> {
                            repo.clearDiagnosticLogs()
                            CommandResult("Log interno del Asistente IA limpiado.")
                        }
                        null -> {
                            val entries = repo.getDiagnosticLogs()
                            if (entries.isEmpty()) {
                                CommandResult("Log interno del Asistente IA vacío (sin incidencias recientes).")
                            } else {
                                CommandResult(
                                    buildString {
                                        appendLine("=== Log interno Asistente IA (${entries.size} entradas, sin claves) ===")
                                        entries.forEach { appendLine(it) }
                                    }.trimEnd()
                                )
                            }
                        }
                        else -> CommandResult("Uso: ai log [clear]", isError = true)
                    }
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }
    }
}
