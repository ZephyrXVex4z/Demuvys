package com.example.terminal

import com.example.model.ExperimentalVisualizerStyle
import com.example.model.PerformanceMode
import com.example.model.PlayerBackgroundMode
import com.example.model.SongSwipeAction
import com.example.model.WaveformStyle

/**
 * Comandos modulares de terminal para Demuvys Lab (LUFS, Convolver IR, Visualizadores),
 * rendimiento/JankStats (`perf`) y Personalización Avanzada.
 */
object LabAndPersonalizationTerminalCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(LabCommand())
        registry.register(PerfCommand())
        registry.register(DebugCommand())
        registry.register(PersonalizeCommand())
    }

    private class LabCommand : TerminalCommand {
        override val name = "lab"
        override val syntax = "lab <status | lufs <on|off> | convolver <on|off|preset <room|hall|warm>|mix <0..100>|preamp <-12..12>|clear> | visualizer <spectrum|cava|oscilloscope|radial|dual_mirror|vu_lufs> | fps <on|off> | debug <on|off>>"
        override val description = "Configura Demuvys Lab: análisis LUFS BS.1770, convolver IR, visualizadores, medidor FPS y depuración de letras."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("status", "lufs", "convolver", "visualizer", "fps", "debug")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "lufs", "fps", "debug" -> listOf("on", "off")
                "convolver" -> listOf("on", "off", "preset", "mix", "preamp", "clear")
                "visualizer" -> ExperimentalVisualizerStyle.entries.map { it.key }
                else -> emptyList()
            }
            3 -> if (args[0].equals("convolver", ignoreCase = true) &&
                args[1].equals("preset", ignoreCase = true)
            ) {
                listOf("room", "hall", "warm")
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val current = ctx.settingsRepository.getCurrentSettings().zephyrLab
            if (args.isEmpty() || args[0].equals("status", ignoreCase = true)) {
                val t = ctx.dspCoordinator.lufsTelemetry.value
                return CommandResult(
                    buildString {
                        appendLine("=== Demuvys Lab ===")
                        appendLine("Análisis LUFS BS.1770: ${if (current.lufsAnalysisEnabled) "ON" else "OFF"}")
                        appendLine("  Momentáneo: ${String.format("%.1f", t.momentaryLufs)} LUFS | Corto plazo: ${String.format("%.1f", t.shortTermLufs)} LUFS")
                        appendLine("  Integrado: ${String.format("%.1f", t.integratedLufs)} LUFS | True Peak: ${String.format("%.1f", t.truePeakDbTp)} dBTP")
                        appendLine("Convolver IR: ${if (current.convolverEnabled) "ON" else "OFF"} (${current.convolverIrName})")
                        appendLine("  Mix: ${current.convolverMixPercent}% | Preamp: ${String.format("%.1f", current.convolverPreampDb)} dB")
                        appendLine("Visualizador: ${current.experimentalVisualizerStyle.label} (${current.experimentalVisualizerStyle.key})")
                        appendLine("Medidor FPS letras: ${if (current.lyricsFpsMeterEnabled) "ON" else "OFF"}")
                        append("Depurar letras: ${if (current.lyricsDebugOverlayEnabled) "ON" else "OFF"}")
                    }
                )
            }

            return when (args[0].lowercase()) {
                "lufs" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Uso: lab lufs on|off", isError = true)
                    ctx.settingsRepository.updateZephyrLab { it.copy(lufsAnalysisEnabled = on) }
                    CommandResult("Análisis LUFS en tiempo real ${if (on) "activado" else "desactivado"}.")
                }

                "convolver" -> {
                    val sub = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Uso: lab convolver <on|off|preset|mix|preamp|clear>", isError = true)
                    when (sub) {
                        "on", "off" -> {
                            val on = parseOnOff(sub) == true
                            if (on && current.convolverIrUri.isBlank()) {
                                val loadedName = ctx.dspCoordinator.zephyrLabProcessor.loadSyntheticPresetIr("room")
                                ctx.settingsRepository.updateZephyrLab {
                                    it.copy(
                                        convolverEnabled = true,
                                        convolverIrUri = "builtin://room",
                                        convolverIrName = loadedName
                                    )
                                }
                                CommandResult("Convolver activado con $loadedName.")
                            } else {
                                ctx.settingsRepository.updateZephyrLab { it.copy(convolverEnabled = on) }
                                CommandResult("Convolver IR ${if (on) "activado" else "desactivado"}.")
                            }
                        }
                        "preset" -> {
                            val preset = args.getOrNull(2)?.lowercase() ?: "room"
                            if (preset !in setOf("room", "hall", "warm")) {
                                return CommandResult("Presets IR válidos: room, hall, warm.", isError = true)
                            }
                            val name = ctx.dspCoordinator.zephyrLabProcessor.loadSyntheticPresetIr(preset)
                            ctx.settingsRepository.updateZephyrLab {
                                it.copy(
                                    convolverEnabled = true,
                                    convolverIrUri = "builtin://$preset",
                                    convolverIrName = name
                                )
                            }
                            CommandResult("Impulso IR cargado y activado: $name")
                        }
                        "mix" -> {
                            val pct = args.getOrNull(2)?.toIntOrNull()?.coerceIn(0, 100)
                                ?: return CommandResult("Indica mezcla 0..100", isError = true)
                            ctx.settingsRepository.updateZephyrLab { it.copy(convolverMixPercent = pct) }
                            CommandResult("Mezcla Dry/Wet del convolver: $pct%.")
                        }
                        "preamp" -> {
                            val db = args.getOrNull(2)?.toFloatOrNull()?.coerceIn(-12f, 12f)
                                ?: return CommandResult("Indica ganancia en dB (-12..+12)", isError = true)
                            ctx.settingsRepository.updateZephyrLab { it.copy(convolverPreampDb = db) }
                            CommandResult("Preamp del convolver: ${String.format("%.1f", db)} dB.")
                        }
                        "clear" -> {
                            ctx.dspCoordinator.zephyrLabProcessor.clearImpulseResponse()
                            ctx.settingsRepository.updateZephyrLab {
                                it.copy(
                                    convolverEnabled = false,
                                    convolverIrUri = "",
                                    convolverIrName = "Sin archivo IR"
                                )
                            }
                            CommandResult("Archivo IR liberado del convolver.")
                        }
                        else -> CommandResult("Subcomando convolver desconocido: '$sub'", isError = true)
                    }
                }

                "visualizer", "viz" -> {
                    val key = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult(
                            "Estilos: ${ExperimentalVisualizerStyle.entries.joinToString { it.key }}",
                            isError = true
                        )
                    val matched = ExperimentalVisualizerStyle.entries.find { it.key.equals(key, ignoreCase = true) }
                        ?: return CommandResult(
                            "Estilo inválido '$key'. Opciones: ${ExperimentalVisualizerStyle.entries.joinToString { it.key }}",
                            isError = true
                        )
                    ctx.settingsRepository.updateZephyrLab { it.copy(experimentalVisualizerStyle = matched) }
                    CommandResult("Visualizador seleccionado: ${matched.label}")
                }

                "fps" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Uso: lab fps on|off", isError = true)
                    ctx.settingsRepository.updateZephyrLab { it.copy(lyricsFpsMeterEnabled = on) }
                    CommandResult("Medidor FPS del panel de letras ${if (on) "activado" else "desactivado"}.")
                }

                "debug" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Uso: lab debug on|off", isError = true)
                    ctx.settingsRepository.updateZephyrLab { it.copy(lyricsDebugOverlayEnabled = on) }
                    CommandResult("Superposición 'Depurar letras' ${if (on) "activada" else "desactivada"}.")
                }

                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class PersonalizeCommand : TerminalCommand {
        override val name = "personalize"
        override val syntax = "personalize <status | waveform <bars|mirrored|line|dots> [barras] [glow on|off] | swipe <left|right> <none|favorite|play_next|add_to_queue|add_to_playlist|toggle_single> | gestures <doubletap|swipe|vertical> <on|off> [seg] | background <theme|cover_gradient|cover_blur|solid|aurora> [#RRGGBB|opacidad] | covertheme <on|off>>"
        override val description = "Personaliza barra de onda, gestos, acciones swipe, fondo y tema por portada."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("status", "waveform", "swipe", "gestures", "background", "covertheme")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "waveform" -> WaveformStyle.entries.map { it.key }
                "swipe" -> listOf("left", "right")
                "gestures" -> listOf("doubletap", "swipe", "vertical")
                "background" -> listOf("theme", "cover_gradient", "cover_blur", "solid", "aurora")
                "covertheme" -> listOf("on", "off")
                else -> emptyList()
            }
            3 -> if (args[0].equals("swipe", ignoreCase = true)) {
                SongSwipeAction.entries.map { it.key }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val current = ctx.settingsRepository.getCurrentSettings().personalization
            if (args.isEmpty() || args[0].equals("status", ignoreCase = true)) {
                return CommandResult(
                    buildString {
                        appendLine("=== Personalización Zephyr ===")
                        appendLine("Barra de onda: ${current.waveform.style.label} | ${current.waveform.barCount} barras | Brillo: ${if (current.waveform.glowEnabled) "ON" else "OFF"}")
                        appendLine("Gestos reproductor: Swipe=${current.gestures.horizontalSwipeChangeTrack}, Doble toque=${current.gestures.doubleTapSeekEnabled} (${current.gestures.doubleTapSeekSeconds}s), Vertical=${current.gestures.verticalSwipeCloseOrLyrics}")
                        appendLine("Swipe canciones: Izquierda=${current.songSwipeLeftAction.label} | Derecha=${current.songSwipeRightAction.label}")
                        appendLine("Fondo reproductor: ${current.playerBackgroundMode.label} (${(current.playerBackgroundOpacity * 100).toInt()}%)")
                        append("Tema dinámico por portada: ${if (current.coverBasedThemeEnabled) "ON" else "OFF"}")
                    }
                )
            }

            return when (args[0].lowercase()) {
                "waveform" -> {
                    val styleArg = args.getOrNull(1)
                        ?: return CommandResult("Uso: personalize waveform <bars|mirrored|line|dots> [barras]", isError = true)
                    val style = WaveformStyle.entries.find { it.key.equals(styleArg, ignoreCase = true) }
                        ?: return CommandResult("Estilo inválido. Usa: bars, mirrored, line, dots.", isError = true)
                    val count = args.getOrNull(2)?.toIntOrNull()?.coerceIn(24, 88) ?: current.waveform.barCount
                    val glowArg = args.indexOfFirst { it.equals("glow", ignoreCase = true) }
                        .takeIf { it >= 0 }
                        ?.let { parseOnOff(args.getOrNull(it + 1)) }
                        ?: current.waveform.glowEnabled
                    ctx.settingsRepository.updatePersonalization { p ->
                        p.copy(waveform = p.waveform.copy(style = style, barCount = count, glowEnabled = glowArg))
                    }
                    CommandResult("Forma de onda: ${style.label} ($count barras, brillo ${if (glowArg) "ON" else "OFF"}). ")
                }

                "swipe" -> {
                    val dir = args.getOrNull(1)?.lowercase()
                    val actionKey = args.getOrNull(2)?.lowercase()
                    val action = SongSwipeAction.entries.find { it.key.equals(actionKey, ignoreCase = true) }
                        ?: return CommandResult(
                            "Acciones válidas: ${SongSwipeAction.entries.joinToString { it.key }}",
                            isError = true
                        )
                    when (dir) {
                        "left", "izq", "izquierda" -> {
                            ctx.settingsRepository.updatePersonalization { it.copy(songSwipeLeftAction = action) }
                            CommandResult("Swipe izquierda configurado a: ${action.label}")
                        }
                        "right", "der", "derecha" -> {
                            ctx.settingsRepository.updatePersonalization { it.copy(songSwipeRightAction = action) }
                            CommandResult("Swipe derecha configurado a: ${action.label}")
                        }
                        else -> CommandResult("Usa: personalize swipe <left|right> <acción>", isError = true)
                    }
                }

                "gestures" -> {
                    val kind = args.getOrNull(1)?.lowercase()
                    val on = parseOnOff(args.getOrNull(2))
                        ?: return CommandResult("Uso: personalize gestures <doubletap|swipe|vertical> <on|off> [segundos]", isError = true)
                    when (kind) {
                        "doubletap", "dobletoque" -> {
                            val sec = args.getOrNull(3)?.toIntOrNull()?.coerceIn(5, 30)
                                ?: current.gestures.doubleTapSeekSeconds
                            ctx.settingsRepository.updatePersonalization {
                                it.copy(gestures = it.gestures.copy(doubleTapSeekEnabled = on, doubleTapSeekSeconds = sec))
                            }
                            CommandResult("Doble toque (${sec}s) ${if (on) "activado" else "desactivado"}.")
                        }
                        "swipe", "horizontal" -> {
                            ctx.settingsRepository.updatePersonalization {
                                it.copy(gestures = it.gestures.copy(horizontalSwipeChangeTrack = on))
                            }
                            CommandResult("Deslizar portada para cambiar pista ${if (on) "activado" else "desactivado"}.")
                        }
                        "vertical" -> {
                            ctx.settingsRepository.updatePersonalization {
                                it.copy(gestures = it.gestures.copy(verticalSwipeCloseOrLyrics = on))
                            }
                            CommandResult("Gestos verticales en portada ${if (on) "activados" else "desactivados"}.")
                        }
                        else -> CommandResult("Gesto inválido: '$kind'", isError = true)
                    }
                }

                "background", "bg" -> {
                    val modeKey = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Modos: theme, cover_gradient, cover_blur, solid, aurora", isError = true)
                    val mode = PlayerBackgroundMode.entries.find { it.key.equals(modeKey, ignoreCase = true) }
                        ?: return CommandResult("Modo de fondo inválido: '$modeKey'", isError = true)
                    var hex = current.playerBackgroundHex
                    var opacity = current.playerBackgroundOpacity
                    args.drop(2).forEach { token ->
                        if (Regex("^#?[0-9a-fA-F]{6}$").matches(token)) {
                            hex = if (token.startsWith("#")) token.uppercase() else "#${token.uppercase()}"
                        } else {
                            token.toFloatOrNull()?.let { v ->
                                opacity = (if (v > 1f) v / 100f else v).coerceIn(0.15f, 1.0f)
                            }
                        }
                    }
                    ctx.settingsRepository.updatePersonalization {
                        it.copy(
                            playerBackgroundMode = mode,
                            playerBackgroundHex = hex,
                            playerBackgroundOpacity = opacity
                        )
                    }
                    CommandResult("Fondo del reproductor: ${mode.label} (${(opacity * 100).toInt()}%).")
                }

                "covertheme" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Uso: personalize covertheme on|off", isError = true)
                    ctx.settingsRepository.updatePersonalization { it.copy(coverBasedThemeEnabled = on) }
                    CommandResult("Tema completo basado en portada ${if (on) "activado" else "desactivado"}.")
                }

                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class PerfCommand : TerminalCommand {
        override val name = "perf"
        override val syntax = "perf <on|off|status|report|mode <auto|max|balanced|low>|reset>"
        override val description = "Activa el HUD FPS/JankStats, muestra informe por pantalla y configura el modo de rendimiento."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("on", "off", "status", "report", "mode", "reset")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("mode", ignoreCase = true)) {
                PerformanceMode.entries.map { it.key }.filter { it.startsWith(args[1].lowercase()) }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "status"
            val lab = ctx.settingsRepository.getCurrentSettings().zephyrLab
            return when (sub) {
                "on", "true", "1" -> {
                    ctx.settingsRepository.setPerfMonitorEnabled(true)
                    ctx.performanceMonitor?.setMonitoring(true, lab.performanceMode)
                    CommandResult("Superposición FPS / JankStats activada (${lab.performanceMode.label}).")
                }
                "off", "false", "0" -> {
                    ctx.settingsRepository.setPerfMonitorEnabled(false)
                    ctx.performanceMonitor?.setMonitoring(false, lab.performanceMode)
                    CommandResult("Superposición FPS / JankStats desactivada.")
                }
                "mode" -> {
                    val modeArg = args.getOrNull(1)
                        ?: return CommandResult("Usa: perf mode <auto|max|balanced|low>", isError = true)
                    val mode = PerformanceMode.fromKey(modeArg)
                        ?: return CommandResult(
                            "Modo inválido '$modeArg'. Opciones: auto, max, balanced, low.",
                            isError = true
                        )
                    ctx.settingsRepository.setPerformanceMode(mode)
                    ctx.performanceMonitor?.setMonitoring(lab.perfMonitorEnabled, mode)
                    CommandResult("Modo rendimiento fijado en: ${mode.label} (${mode.key}).")
                }
                "reset" -> {
                    ctx.performanceMonitor?.resetAutoDowngrade()
                    CommandResult("Reducción automática de efectos reiniciada.")
                }
                "report" -> {
                    val monitor = ctx.performanceMonitor
                        ?: return CommandResult("Monitor de rendimiento no inicializado.", isError = true)
                    val top = monitor.topSlowestRoutes(10)
                    if (top.isEmpty()) {
                        CommandResult("Aún no hay muestras suficientes por pantalla. Navega por la app e intenta de nuevo.")
                    } else {
                        CommandResult(
                            buildString {
                                appendLine("=== Informe de Rendimiento (Top ${top.size} rutas más lentas) ===")
                                top.forEachIndexed { idx, stat ->
                                    val jankPct = if (stat.totalFrames > 0L) {
                                        (stat.jankFrames * 100f / stat.totalFrames.toFloat())
                                    } else 0f
                                    appendLine(
                                        String.format(
                                            java.util.Locale.US,
                                            "%2d. %-22s avg %5.1f ms | p95 %5.1f ms | jank %d/%d (%.1f%%)",
                                            idx + 1,
                                            stat.route,
                                            stat.avgFrameMs,
                                            stat.p95FrameMs,
                                            stat.jankFrames,
                                            stat.totalFrames,
                                            jankPct
                                        )
                                    )
                                }
                            }.trimEnd()
                        )
                    }
                }
                "status", "info" -> {
                    val snap = ctx.performanceMonitor?.snapshot?.value
                    val downgradeText = snap?.autoDowngradedEffectsLevel?.let {
                        "Sí (${it.label}: ${snap.downgradeReason ?: ""})"
                    } ?: "No"
                    CommandResult(
                        buildString {
                            appendLine("=== Monitor de Fluidez (JankStats) ===")
                            appendLine("HUD en pantalla: ${if (lab.perfMonitorEnabled) "ON" else "OFF"}")
                            appendLine("Modo rendimiento: ${lab.performanceMode.label} (${lab.performanceMode.key})")
                            if (snap != null) {
                                appendLine(
                                    "Métricas: ${snap.fps} FPS | Promedio: ${String.format("%.1f", snap.avgFrameMs)} ms | p95: ${String.format("%.1f", snap.p95FrameMs)} ms"
                                )
                                appendLine("Cuadros totales: ${snap.totalFrames} | Jank acumulado: ${snap.jankFrames} (ventana ${snap.recentJankCount}/${snap.recentWindowSize})")
                                append("Degradado automático activo: $downgradeText")
                            } else {
                                append("Telemetría JankStats aún no adjunta.")
                            }
                        }
                    )
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class DebugCommand : TerminalCommand {
        override val name = "debug"
        override val syntax = "debug insets <on|off|status>"
        override val description = "Activa o consulta la superposición de diagnóstico de insets (solo visible en modo Experimental)."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("insets").filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("insets", ignoreCase = true)) {
                listOf("on", "off", "status").filter { it.startsWith(args[1].lowercase()) }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty() || !args[0].equals("insets", ignoreCase = true)) {
                return CommandResult("Uso: $syntax", isError = true)
            }
            val sub = args.getOrNull(1)?.lowercase() ?: "status"
            val isExperimental = ctx.capabilityManager?.getCurrentMode() ==
                com.example.experience.ExperienceMode.EXPERIMENTAL
            val current = ctx.settingsRepository.getCurrentSettings().zephyrLab.debugInsetsOverlayEnabled
            return when (sub) {
                "on", "true", "1" -> {
                    ctx.settingsRepository.setDebugInsetsOverlayEnabled(true)
                    if (isExperimental) {
                        CommandResult("Superposición \"Depurar insets\" activada.")
                    } else {
                        CommandResult("Superposición \"Depurar insets\" guardada en ON (solo se muestra al activar modo Experimental).")
                    }
                }
                "off", "false", "0" -> {
                    ctx.settingsRepository.setDebugInsetsOverlayEnabled(false)
                    CommandResult("Superposición \"Depurar insets\" desactivada.")
                }
                "status", "info" -> {
                    val modeNote = if (isExperimental) "visible en Experimental" else "oculta (requiere modo Experimental)"
                    CommandResult("Depurar insets: ${if (current) "ON" else "OFF"} ($modeNote).")
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private fun parseOnOff(raw: String?): Boolean? = when (raw?.lowercase()) {
        "on", "true", "1", "si", "sí" -> true
        "off", "false", "0", "no" -> false
        else -> null
    }
}
