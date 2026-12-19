package com.example.terminal

import com.example.model.CavaColorMode
import com.example.model.CavaVisualizerConfig
import com.example.model.ExperimentalVisualizerStyle
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Comandos modulares para configurar el visualizador CAVA y gestionar/exportar scrobbles offline.
 */
object CavaAndScrobbleTerminalCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(VizCommand())
        registry.register(CavaCommand())
        registry.register(ScrobbleCommand())
    }

    private class VizCommand : TerminalCommand {
        override val name = "viz"
        override val syntax = "viz <on | off | status | quality <low|medium|high>>"
        override val description =
            "Interruptor general del visualizador de audio (CAVA, espectro, osciloscopio, radial, espejo, VU y carátula animada) y selector de calidad."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("on", "off", "status", "quality").filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("quality", ignoreCase = true)) {
                com.example.model.VisualizerQuality.entries.map { it.key }
                    .filter { it.startsWith(args[1].lowercase()) }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val s = ctx.settingsRepository.getCurrentSettings()
            val sub = args.firstOrNull()?.lowercase() ?: "status"
            return when (sub) {
                "on", "true", "1" -> {
                    ctx.settingsRepository.setVisualizerMasterEnabled(true)
                    CommandResult("Visualizador de audio activado (calidad ${s.visualizerQuality.label}).")
                }
                "off", "false", "0" -> {
                    ctx.settingsRepository.setVisualizerMasterEnabled(false)
                    CommandResult("Visualizador de audio desactivado. El cálculo FFT se ha detenido por completo.")
                }
                "quality", "calidad" -> {
                    val qArg = args.getOrNull(1)
                        ?: return CommandResult("Usa: viz quality <low|medium|high>", isError = true)
                    val quality = com.example.model.VisualizerQuality.fromKey(qArg)
                        ?: return CommandResult("Calidad inválida '$qArg'. Opciones: low, medium, high.", isError = true)
                    ctx.settingsRepository.setVisualizerQuality(quality)
                    CommandResult("Calidad del visualizador: ${quality.label} (${quality.defaultBarCount} barras).")
                }
                "status", "info" -> {
                    val cava = s.personalization.cava
                    CommandResult(
                        buildString {
                            appendLine("=== Visualizador de audio ===")
                            appendLine("Interruptor general: ${if (s.visualizerMasterEnabled) "ON" else "OFF"}")
                            appendLine("Calidad: ${s.visualizerQuality.label} (${cava.barCount} barras máx. 30 fps)")
                            appendLine("CAVA reproductor: ${if (cava.enabledInPlayer) "ON" else "OFF"} | CAVA fondo: ${if (cava.useAsPlayerBackground) "ON" else "OFF"}")
                            append("Estilo experimental: ${s.zephyrLab.experimentalVisualizerStyle.label}")
                        }
                    )
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class CavaCommand : TerminalCommand {
        override val name = "cava"
        override val syntax =
            "cava <status | on | off | background <on|off> | bars <8..64> | thickness <2..18> | spacing <0..12> | radius <0..16> | mirror <on|off> | color <solid|gradient|album|custom> [#RRGGBB] [#RRGGBB] | sensitivity <0.3..3.0> | smoothing <0.0..0.95> | reset>"
        override val description =
            "Configura el visualizador estilo CAVA (barras, grosor, separación, esquinas, espejo, colores, sensibilidad, suavizado y fondo)."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf(
                "status", "on", "off", "background", "bars", "thickness",
                "spacing", "radius", "mirror", "color", "sensitivity", "smoothing", "reset"
            ).filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "background", "bg", "mirror" -> listOf("on", "off")
                "bars" -> listOf("16", "24", "28", "36", "48", "64")
                "thickness" -> listOf("4", "6", "8", "12")
                "spacing" -> listOf("1", "3", "5", "8")
                "radius" -> listOf("0", "4", "8", "12")
                "color" -> CavaColorMode.entries.map { it.key }
                "sensitivity" -> listOf("0.8", "1.25", "1.8", "2.4")
                "smoothing" -> listOf("0.35", "0.6", "0.72", "0.85")
                else -> emptyList()
            }
            3 -> if (args[0].equals("color", ignoreCase = true)) {
                listOf("#00E5FF", "#FF4081", "#7C4DFF", "#39FF14")
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val current = ctx.settingsRepository.getCurrentSettings().personalization.cava
            if (args.isEmpty() || args[0].equals("status", ignoreCase = true)) {
                return CommandResult(
                    buildString {
                        appendLine("=== Visualizador CAVA ===")
                        appendLine("En reproductor: ${if (current.enabledInPlayer) "ON" else "OFF"} | Como fondo: ${if (current.useAsPlayerBackground) "ON" else "OFF"}")
                        appendLine("Barras: ${current.barCount} | Grosor: ${current.barThicknessDp.toInt()} dp | Separación: ${current.barSpacingDp.toInt()} dp | Esquinas: ${current.cornerRadiusDp.toInt()} dp")
                        appendLine("Espejo vertical: ${if (current.mirrorMode) "ON" else "OFF"} | Color: ${current.colorMode.label}")
                        appendLine("HEX sólido: ${current.solidColorHex} | Degradado: ${current.gradientStartHex} -> ${current.gradientEndHex}")
                        append("Sensibilidad: ${String.format(Locale.US, "%.2f", current.sensitivity)}x | Suavizado: ${String.format(Locale.US, "%.2f", current.smoothing)}")
                    }
                )
            }

            return when (args[0].lowercase()) {
                "on" -> {
                    ctx.settingsRepository.setVisualizerMasterEnabled(true)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(enabledInPlayer = true)) }
                    ctx.settingsRepository.updateZephyrLab { it.copy(experimentalVisualizerStyle = ExperimentalVisualizerStyle.CAVA) }
                    CommandResult("Visualizador CAVA activado en el reproductor.")
                }
                "off" -> {
                    ctx.settingsRepository.updatePersonalization {
                        it.copy(cava = it.cava.copy(enabledInPlayer = false, useAsPlayerBackground = false))
                    }
                    CommandResult("Visualizador CAVA desactivado.")
                }
                "background", "bg" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Uso: cava background on|off", isError = true)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(useAsPlayerBackground = on)) }
                    CommandResult("Visualizador CAVA como fondo del reproductor ${if (on) "activado" else "desactivado"}.")
                }
                "bars" -> {
                    val count = args.getOrNull(1)?.toIntOrNull()
                        ?: return CommandResult("Indica cantidad de barras (8..64). Ej: cava bars 32", isError = true)
                    val clamped = count.coerceIn(8, 64)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(barCount = clamped)) }
                    CommandResult("CAVA configurado a $clamped barras.")
                }
                "thickness", "width" -> {
                    val w = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica grosor en dp (2..18). Ej: cava thickness 6", isError = true)
                    val clamped = w.coerceIn(2f, 18f)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(barThicknessDp = clamped)) }
                    CommandResult("Grosor de barras CAVA: ${String.format(Locale.US, "%.1f", clamped)} dp.")
                }
                "spacing", "gap" -> {
                    val gap = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica separación en dp (0..12). Ej: cava spacing 3", isError = true)
                    val clamped = gap.coerceIn(0f, 12f)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(barSpacingDp = clamped)) }
                    CommandResult("Separación entre barras CAVA: ${String.format(Locale.US, "%.1f", clamped)} dp.")
                }
                "radius", "corners" -> {
                    val r = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica radio de esquinas en dp (0..16). Ej: cava radius 6", isError = true)
                    val clamped = r.coerceIn(0f, 16f)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(cornerRadiusDp = clamped)) }
                    CommandResult("Esquinas de barras CAVA: ${String.format(Locale.US, "%.1f", clamped)} dp.")
                }
                "mirror" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Uso: cava mirror on|off", isError = true)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(mirrorMode = on)) }
                    CommandResult("Modo espejo CAVA ${if (on) "activado" else "desactivado"}.")
                }
                "color" -> {
                    val modeArg = args.getOrNull(1)
                        ?: return CommandResult("Modos: solid, gradient, album, custom (y opcional #RRGGBB)", isError = true)
                    val hexRegex = Regex("^#?[0-9a-fA-F]{6}$")
                    if (hexRegex.matches(modeArg)) {
                        val c1 = normalizeHex(modeArg)
                        val c2 = args.getOrNull(2)?.takeIf { hexRegex.matches(it) }?.let(::normalizeHex)
                        if (c2 != null) {
                            ctx.settingsRepository.updatePersonalization {
                                it.copy(
                                    cava = it.cava.copy(
                                        colorMode = CavaColorMode.GRADIENT,
                                        gradientStartHex = c1,
                                        gradientEndHex = c2
                                    )
                                )
                            }
                            CommandResult("Degradado CAVA: $c1 -> $c2.")
                        } else {
                            ctx.settingsRepository.updatePersonalization {
                                it.copy(cava = it.cava.copy(colorMode = CavaColorMode.SOLID, solidColorHex = c1))
                            }
                            CommandResult("Color sólido CAVA: $c1.")
                        }
                    } else {
                        val mode = CavaColorMode.entries.find { it.key.equals(modeArg, ignoreCase = true) }
                            ?: return CommandResult("Modo de color inválido '$modeArg'. Usa: solid, gradient, album, custom.", isError = true)
                        val c1 = args.getOrNull(2)?.takeIf { hexRegex.matches(it) }?.let(::normalizeHex)
                        val c2 = args.getOrNull(3)?.takeIf { hexRegex.matches(it) }?.let(::normalizeHex)
                        ctx.settingsRepository.updatePersonalization {
                            var cfg = it.cava.copy(colorMode = mode)
                            if (c1 != null) {
                                cfg = if (mode == CavaColorMode.GRADIENT) cfg.copy(gradientStartHex = c1)
                                else cfg.copy(solidColorHex = c1)
                            }
                            if (c2 != null && mode == CavaColorMode.GRADIENT) {
                                cfg = cfg.copy(gradientEndHex = c2)
                            }
                            it.copy(cava = cfg)
                        }
                        CommandResult("Modo de color CAVA: ${mode.label}.")
                    }
                }
                "sensitivity", "sens" -> {
                    val s = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica sensibilidad (0.3..3.0). Ej: cava sensitivity 1.5", isError = true)
                    val clamped = s.coerceIn(0.3f, 3.0f)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(sensitivity = clamped)) }
                    CommandResult("Sensibilidad CAVA: ${String.format(Locale.US, "%.2f", clamped)}x.")
                }
                "smoothing", "smooth" -> {
                    val sm = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica suavizado (0.0..0.95). Ej: cava smoothing 0.72", isError = true)
                    val clamped = sm.coerceIn(0.0f, 0.95f)
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = it.cava.copy(smoothing = clamped)) }
                    CommandResult("Suavizado CAVA: ${String.format(Locale.US, "%.2f", clamped)}.")
                }
                "reset" -> {
                    ctx.settingsRepository.updatePersonalization { it.copy(cava = CavaVisualizerConfig()) }
                    CommandResult("Configuración CAVA restablecida.")
                }
                else -> CommandResult("Subcomando cava desconocido '${args[0]}'. Escribe 'help cava'.", isError = true)
            }
        }

        private fun normalizeHex(raw: String): String {
            val clean = raw.trim()
            return if (clean.startsWith("#")) clean.uppercase() else "#${clean.uppercase()}"
        }

        private fun parseOnOff(raw: String?): Boolean? = when (raw?.lowercase()) {
            "on", "true", "1", "si", "sí" -> true
            "off", "false", "0", "no" -> false
            else -> null
        }
    }

    private class ScrobbleCommand : TerminalCommand {
        override val name = "scrobble"
        override val syntax = "scrobble <status | export [archivo.scrobbler.log] | list [N] | clear>"
        override val description =
            "Gestiona el registro local de scrobbles offline y exporta archivos .scrobbler.log compatibles con Last.fm / Libre.fm."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("status", "export", "list", "clear").filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "export" -> listOf(".scrobbler.log", "zephyr.scrobbler.log")
                "list" -> listOf("10", "25", "50")
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "status"
            return when (sub) {
                "status" -> {
                    val count = ctx.libraryRepository.observeScrobbleCount().first()
                    val latest = ctx.libraryRepository.observeRecentScrobbles(1).first().firstOrNull()
                    val latestStr = latest?.let {
                        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US)
                        "${it.artist} - ${it.title} (${fmt.format(Date(it.playedAtEpochSec * 1000L))})"
                    } ?: "Ninguno aún"
                    CommandResult(
                        "Scrobbles offline registrados: $count\n" +
                            "Último scrobble válido: $latestStr\n" +
                            "Usa 'scrobble export' para generar .scrobbler.log."
                    )
                }
                "export" -> {
                    val entries = ctx.libraryRepository.getScrobbleEntriesSnapshot()
                    if (entries.isEmpty()) {
                        return CommandResult(
                            "No hay scrobbles registrados todavía. Reproduce al menos el 50% (o 4 min) de una pista >=30s.",
                            isError = true
                        )
                    }
                    val requestedName = args.drop(1).joinToString(" ").trim()
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val targetName = when {
                        requestedName.isBlank() -> "zephyr_$stamp.scrobbler.log"
                        requestedName.endsWith(".log", ignoreCase = true) -> requestedName
                        else -> "$requestedName.scrobbler.log"
                    }
                    val content = ctx.libraryRepository.exportScrobblerLogContent()
                    val outFile = ctx.backupManager.exportTextToLocalFile(targetName, content)
                    CommandResult(
                        "Exportados ${entries.size} scrobbles en formato Audioscrobbler v1.1 (100% offline):\n${outFile.absolutePath}"
                    )
                }
                "list" -> {
                    val limit = args.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 100) ?: 15
                    val list = ctx.libraryRepository.observeRecentScrobbles(limit).first()
                    if (list.isEmpty()) {
                        return CommandResult("No hay scrobbles registrados.")
                    }
                    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    val body = list.mapIndexed { idx, s ->
                        "${idx + 1}. ${s.artist} — ${s.title} (${s.album.ifBlank { "Sencillo" }}) [${s.durationSeconds}s • ${fmt.format(Date(s.playedAtEpochSec * 1000L))}]"
                    }.joinToString("\n")
                    CommandResult("Últimos ${list.size} scrobbles:\n$body")
                }
                "clear" -> {
                    ctx.libraryRepository.clearScrobbles()
                    CommandResult("Registro local de scrobbles vaciado.")
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }
}
