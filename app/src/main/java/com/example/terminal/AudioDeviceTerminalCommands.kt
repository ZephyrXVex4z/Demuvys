package com.example.terminal

import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.CrossfeedPreset
import com.example.model.DecoderPreference
import com.example.model.OutputEncodingPreference
import com.example.model.ReplayGainMode

/**
 * Comandos modulares de terminal `audio` y `device` para diagnóstico de ruta,
 * procesamiento DSP 32-bit float, notificación multimedia y perfiles por dispositivo de salida.
 */
object AudioDeviceTerminalCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(AudioCommand())
        registry.register(DeviceCommand())
    }

    private class AudioCommand : TerminalCommand {
        override val name = "audio"
        override val syntax =
            "audio <diag | status | decoder <auto|native|ffmpeg> | output <float32|pcm24|pcm16|auto> | safe <on|off|status> | replaygain <on|off|mode|preamp|fallback|clip> | normalize <on|off|target> | mono <on|off> | swap <on|off> | invert <left|right|both|off> | crossfeed <on|off|preset|level> | compressor <on|off|threshold|ratio|attack|release|makeup> | dither <on|off|bits|shaping> | notif <seek|fav|shuffle|format|colorized> <on|off> | bypass>"
        override val description = "Diagnóstico de ruta Hi-Res, decodificador, remuestreo, modo seguro y configuración en vivo de los AudioProcessors 32-bit float."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf(
                "diag", "status", "decoder", "output", "safe", "replaygain", "normalize", "mono",
                "swap", "invert", "crossfeed", "compressor", "dither", "notif", "bypass"
            ).filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "decoder" -> DecoderPreference.entries.map { it.key }
                "output" -> OutputEncodingPreference.entries.map { it.key }
                "safe" -> listOf("on", "off", "status")
                "replaygain", "rg" -> listOf("on", "off", "mode", "preamp", "fallback", "clip")
                "normalize", "norm" -> listOf("on", "off", "target")
                "mono", "swap" -> listOf("on", "off")
                "invert" -> listOf("left", "right", "both", "off")
                "crossfeed" -> listOf("on", "off", "preset", "level")
                "compressor", "comp" -> listOf("on", "off", "threshold", "ratio", "attack", "release", "makeup")
                "dither" -> listOf("on", "off", "bits", "shaping")
                "notif" -> listOf("seek", "fav", "shuffle", "format", "colorized")
                else -> emptyList()
            }
            3 -> when (args[0].lowercase()) {
                "replaygain", "rg" -> when (args[1].lowercase()) {
                    "mode" -> listOf("track", "album")
                    "preamp", "fallback" -> listOf("-3", "0", "+3")
                    "clip" -> listOf("on", "off")
                    else -> emptyList()
                }
                "normalize", "norm" -> if (args[1].equals("target", true)) listOf("-18", "-14", "-11") else emptyList()
                "crossfeed" -> when (args[1].lowercase()) {
                    "preset" -> CrossfeedPreset.entries.map { it.key }
                    "level" -> listOf("25", "35", "50", "70")
                    else -> emptyList()
                }
                "dither" -> when (args[1].lowercase()) {
                    "bits" -> listOf("16", "20", "24")
                    "shaping" -> listOf("on", "off")
                    else -> emptyList()
                }
                "notif" -> listOf("on", "off")
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "diag"
            val arg1 = args.getOrNull(1)
            val arg2 = args.getOrNull(2)

            return when (sub) {
                "diag", "info", "status" -> {
                    val report = ctx.playbackController.getDiagnosticsReport()
                    val text = buildString {
                        appendLine("=== Diagnóstico de Audio Zephyr ===")
                        appendLine("Pista: ${report.songTitle}")
                        val bitsStr = if (report.sourceBitDepth > 0) "${report.sourceBitDepth}-bit" else "Lossy"
                        appendLine("Contenedor / Códec: ${report.containerFormat} / ${report.codecName}")
                        appendLine("Origen: ${report.sourceFormat} • $bitsStr • ${report.sourceSampleRateHz} Hz • ${report.sourceBitrateKbps} kbps • ${report.sourceChannels} ch")
                        appendLine("Decodificador activo: ${report.activeDecoderName} (Pref: ${report.decoderPreferenceLabel})")
                        appendLine("Motor ALAC: Decodificador ALAC integrado (Apple Reference Apache 2.0) | FFmpeg: No incluido")
                        appendLine("Salida solicitada: ${report.requestedOutputFormat} (${report.pipelineSampleRateHz} Hz)")
                        appendLine("Remuestreo: ${if (report.isResamplingLikely) "POSIBLE" else "NO DETECTADO"} -> ${report.resamplingReason}")
                        appendLine("Ruta:")
                        report.audioPathSteps.forEach { appendLine("  $it") }
                        appendLine("Telemetría DSP: RG=${String.format("%+.2f", report.appliedReplayGainDb)} dB | Norm=${String.format("%+.2f", report.normalizationGainDb)} dB | Comp GR=-${String.format("%.2f", report.compressorGainReductionDb)} dB")
                        appendLine("Procesador EQ: ${if (report.eqProcessorActive) "ACTIVO" else "INACTIVO"} | EQ=${if (report.eqEnabled) "ON" else "OFF"} | ${report.eqSampleRateHz} Hz | ${report.eqInputEncodingLabel} | Filtros activos=${report.eqActiveFilterCount}")
                        if (report.adaptiveEqActive) {
                            appendLine("EQ Adaptativo: ACTIVO (Perfil=${report.adaptiveEqProfileLabel}, Comp=${String.format("%+.2f", report.adaptiveEqCompensationDb)} dB)")
                        }
                        appendLine("Etiquetas ReplayGain: ${report.replayGainTagSummary}")
                        report.activeDevice?.let { dev ->
                            appendLine("DAC / Salida activa: ${dev.summaryLine()}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "decoder" -> {
                    val raw = arg1?.lowercase()
                        ?: return CommandResult("Uso: audio decoder <auto|native|ffmpeg>", isError = true)
                    val pref = DecoderPreference.entries.find { it.key == raw }
                        ?: return CommandResult("Modo inválido '$arg1'. Opciones: auto, native, ffmpeg.", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(decoderPreference = pref) }
                    val extra = if (pref == DecoderPreference.PREFER_FFMPEG) {
                        " (Nota: FFmpeg no está incluido; se usará Nativo + ALAC integrado)."
                    } else ""
                    CommandResult("Decodificador configurado en: ${pref.label}.$extra")
                }

                "output" -> {
                    val raw = arg1?.lowercase()
                        ?: return CommandResult("Uso: audio output <float32|pcm24|pcm16|auto>", isError = true)
                    val pref = OutputEncodingPreference.entries.find { it.key == raw }
                        ?: return CommandResult("Formato inválido '$arg1'. Opciones: float32, pcm24, pcm16, auto.", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(outputEncodingPreference = pref) }
                    CommandResult("Salida solicitada configurada en: ${pref.label} (se aplica completamente al reiniciar pista/AudioSink).")
                }

                "safe" -> {
                    when (arg1?.lowercase()) {
                        null, "status", "info" -> {
                            val safe = ctx.playbackController.dspSettings.value.audioSafeModeEnabled
                            val bypassed = ctx.playbackController.dspBypassedActive.value
                            val statusLabel = when {
                                safe -> "ACTIVO (permanente)"
                                bypassed -> "BYPASS TEMPORAL POR ERROR DE AUDIO"
                                else -> "DESACTIVADO (cadena DSP 32-bit float activa)"
                            }
                            CommandResult("Modo seguro de audio: $statusLabel")
                        }
                        else -> {
                            val on = parseOnOff(arg1)
                                ?: return CommandResult("Uso: audio safe <on|off|status>", isError = true)
                            if (on) {
                                ctx.settingsRepository.setAudioSafeModeEnabled(true)
                                CommandResult("Modo seguro de audio ACTIVADO (EQ, Lab y DSP 32-bit en bypass; reproducción directa pura).")
                            } else {
                                ctx.settingsRepository.setAudioSafeModeEnabled(false)
                                ctx.playbackController.reactivateDspAfterError()
                                CommandResult("Modo seguro de audio DESACTIVADO (cadena DSP 32-bit float reactivada).")
                            }
                        }
                    }
                }

                "replaygain", "rg" -> handleReplayGain(arg1, arg2, ctx)
                "normalize", "norm" -> handleNormalize(arg1, arg2, ctx)

                "mono" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Uso: audio mono on|off", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(monoEnabled = on) }
                    CommandResult("Mezcla Mono ${if (on) "activada" else "desactivada"}.")
                }

                "swap" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Uso: audio swap on|off", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(swapChannels = on) }
                    CommandResult("Intercambio de canales L↔R ${if (on) "activado" else "desactivado"}.")
                }

                "invert" -> {
                    when (arg1?.lowercase()) {
                        "left", "l", "izq" -> {
                            val next = arg2?.let { parseOnOff(it) } ?: true
                            ctx.settingsRepository.updateAudioDsp { it.copy(invertPhaseLeft = next) }
                            CommandResult("Inversión de fase canal L: ${if (next) "ON" else "OFF"}.")
                        }
                        "right", "r", "der" -> {
                            val next = arg2?.let { parseOnOff(it) } ?: true
                            ctx.settingsRepository.updateAudioDsp { it.copy(invertPhaseRight = next) }
                            CommandResult("Inversión de fase canal R: ${if (next) "ON" else "OFF"}.")
                        }
                        "both", "on", "all" -> {
                            ctx.settingsRepository.updateAudioDsp {
                                it.copy(invertPhaseLeft = true, invertPhaseRight = true)
                            }
                            CommandResult("Inversión de fase activada en L y R.")
                        }
                        "off", "none" -> {
                            ctx.settingsRepository.updateAudioDsp {
                                it.copy(invertPhaseLeft = false, invertPhaseRight = false)
                            }
                            CommandResult("Inversión de fase desactivada en ambos canales.")
                        }
                        else -> CommandResult("Uso: audio invert <left|right|both|off> [on|off]", isError = true)
                    }
                }

                "crossfeed" -> handleCrossfeed(arg1, arg2, ctx)
                "compressor", "comp" -> handleCompressor(arg1, arg2, ctx)
                "dither" -> handleDither(arg1, arg2, ctx)
                "notif" -> handleNotification(arg1, arg2, ctx)

                "bypass" -> {
                    ctx.settingsRepository.updateAudioDsp {
                        AudioDspSettings(
                            outputEncodingPreference = it.outputEncodingPreference,
                            decoderPreference = it.decoderPreference
                        )
                    }
                    CommandResult("Todos los módulos DSP 32-bit puestos en bypass limpio.")
                }

                else -> CommandResult("Subcomando audio desconocido '$sub'. Escribe 'help audio'.", isError = true)
            }
        }

        private suspend fun handleReplayGain(
            arg1: String?,
            arg2: String?,
            ctx: CommandExecutionContext
        ): CommandResult {
            val toggle = parseOnOff(arg1)
            if (toggle != null) {
                ctx.settingsRepository.updateAudioDsp { it.copy(replayGainEnabled = toggle) }
                return CommandResult("ReplayGain ${if (toggle) "activado" else "desactivado"}.")
            }
            return when (arg1?.lowercase()) {
                "mode" -> {
                    val m = when (arg2?.lowercase()) {
                        "track", "pista" -> ReplayGainMode.TRACK
                        "album" -> ReplayGainMode.ALBUM
                        else -> return CommandResult("Modos válidos: track o album.", isError = true)
                    }
                    ctx.settingsRepository.updateAudioDsp { it.copy(replayGainMode = m, replayGainEnabled = true) }
                    CommandResult("Modo ReplayGain: ${m.label}.")
                }
                "preamp" -> {
                    val db = arg2?.toFloatOrNull() ?: return CommandResult("Indica dB entre -12 y +12.", isError = true)
                    val clamped = db.coerceIn(-12f, 12f)
                    ctx.settingsRepository.updateAudioDsp { it.copy(replayGainPreampDb = clamped) }
                    CommandResult("Preamp ReplayGain: ${String.format("%+.1f", clamped)} dB.")
                }
                "fallback" -> {
                    val db = arg2?.toFloatOrNull() ?: return CommandResult("Indica dB entre -12 y +12.", isError = true)
                    val clamped = db.coerceIn(-12f, 12f)
                    ctx.settingsRepository.updateAudioDsp { it.copy(replayGainFallbackDb = clamped) }
                    CommandResult("Ganancia fallback sin tags RG: ${String.format("%+.1f", clamped)} dB.")
                }
                "clip" -> {
                    val on = parseOnOff(arg2) ?: return CommandResult("Usa: audio replaygain clip on|off", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(replayGainPreventClipping = on) }
                    CommandResult("Protección anti-clipping por Peak ${if (on) "activada" else "desactivada"}.")
                }
                else -> CommandResult("Uso: audio replaygain <on|off | mode <track|album> | preamp <dB> | fallback <dB> | clip <on|off>>", isError = true)
            }
        }

        private suspend fun handleNormalize(
            arg1: String?,
            arg2: String?,
            ctx: CommandExecutionContext
        ): CommandResult {
            val toggle = parseOnOff(arg1)
            if (toggle != null) {
                ctx.settingsRepository.updateAudioDsp { it.copy(normalizationEnabled = toggle) }
                return CommandResult("Normalización dinámica RMS ${if (toggle) "activada" else "desactivada"}.")
            }
            return if (arg1.equals("target", true)) {
                val db = arg2?.toFloatOrNull() ?: return CommandResult("Indica nivel objetivo (-24 a -6 dBFS).", isError = true)
                val clamped = db.coerceIn(-24f, -6f)
                ctx.settingsRepository.updateAudioDsp { it.copy(normalizationTargetDb = clamped, normalizationEnabled = true) }
                CommandResult("Normalización RMS activada hacia ${String.format("%.1f", clamped)} dBFS.")
            } else {
                CommandResult("Uso: audio normalize <on|off | target <-24..-6>>", isError = true)
            }
        }

        private suspend fun handleCrossfeed(
            arg1: String?,
            arg2: String?,
            ctx: CommandExecutionContext
        ): CommandResult {
            val toggle = parseOnOff(arg1)
            if (toggle != null) {
                ctx.settingsRepository.updateAudioDsp { it.copy(crossfeedEnabled = toggle) }
                return CommandResult("Crossfeed estéreo ${if (toggle) "activado" else "desactivado"}.")
            }
            return when (arg1?.lowercase()) {
                "preset" -> {
                    val p = arg2?.let { CrossfeedPreset.fromKey(it) }
                        ?: return CommandResult("Presets válidos: suave, bauer, meier, intenso.", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(crossfeedPreset = p, crossfeedEnabled = true) }
                    CommandResult("Crossfeed activado con curva ${p.label}.")
                }
                "level" -> {
                    val lvl = arg2?.toIntOrNull()?.coerceIn(0, 100)
                        ?: return CommandResult("Indica nivel 0..100.", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(crossfeedLevelPercent = lvl, crossfeedEnabled = lvl > 0) }
                    CommandResult("Nivel de Crossfeed: $lvl%.")
                }
                else -> CommandResult("Uso: audio crossfeed <on|off | preset <suave|bauer|meier|intenso> | level <0..100>>", isError = true)
            }
        }

        private suspend fun handleCompressor(
            arg1: String?,
            arg2: String?,
            ctx: CommandExecutionContext
        ): CommandResult {
            val toggle = parseOnOff(arg1)
            if (toggle != null) {
                ctx.settingsRepository.updateAudioDsp { it.copy(compressorEnabled = toggle) }
                return CommandResult("Compresor de rango dinámico ${if (toggle) "activado" else "desactivado"}.")
            }
            return when (arg1?.lowercase()) {
                "threshold" -> {
                    val v = arg2?.toFloatOrNull()?.coerceIn(-36f, 0f)
                        ?: return CommandResult("Indica umbral (-36..0 dB).", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(compressorThresholdDb = v, compressorEnabled = true) }
                    CommandResult("Umbral del compresor: ${v.toInt()} dB.")
                }
                "ratio" -> {
                    val v = arg2?.toFloatOrNull()?.coerceIn(1.2f, 12f)
                        ?: return CommandResult("Indica ratio (1.2..12).", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(compressorRatio = v, compressorEnabled = true) }
                    CommandResult("Ratio del compresor: ${String.format("%.1f", v)}:1.")
                }
                "attack" -> {
                    val v = arg2?.toFloatOrNull()?.coerceIn(1f, 100f)
                        ?: return CommandResult("Indica ataque (1..100 ms).", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(compressorAttackMs = v) }
                    CommandResult("Ataque del compresor: ${v.toInt()} ms.")
                }
                "release" -> {
                    val v = arg2?.toFloatOrNull()?.coerceIn(30f, 1000f)
                        ?: return CommandResult("Indica liberación (30..1000 ms).", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(compressorReleaseMs = v) }
                    CommandResult("Liberación del compresor: ${v.toInt()} ms.")
                }
                "makeup" -> {
                    val v = arg2?.toFloatOrNull()?.coerceIn(0f, 18f)
                        ?: return CommandResult("Indica ganancia makeup (0..18 dB).", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(compressorMakeupGainDb = v, compressorEnabled = true) }
                    CommandResult("Makeup gain del compresor: +${String.format("%.1f", v)} dB.")
                }
                else -> CommandResult("Uso: audio compressor <on|off | threshold|ratio|attack|release|makeup <valor>>", isError = true)
            }
        }

        private suspend fun handleDither(
            arg1: String?,
            arg2: String?,
            ctx: CommandExecutionContext
        ): CommandResult {
            val toggle = parseOnOff(arg1)
            if (toggle != null) {
                ctx.settingsRepository.updateAudioDsp { it.copy(ditherEnabled = toggle) }
                return CommandResult("Dither TPDF ${if (toggle) "activado" else "desactivado"}.")
            }
            return when (arg1?.lowercase()) {
                "bits" -> {
                    val b = arg2?.toIntOrNull()?.takeIf { it in setOf(16, 20, 24) }
                        ?: return CommandResult("Profundidad válida para Dither: 16, 20 o 24 bits.", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(ditherTargetBits = b, ditherEnabled = true) }
                    CommandResult("Dither TPDF configurado a $b bits.")
                }
                "shaping" -> {
                    val on = parseOnOff(arg2) ?: return CommandResult("Usa: audio dither shaping on|off", isError = true)
                    ctx.settingsRepository.updateAudioDsp { it.copy(ditherNoiseShaping = on) }
                    CommandResult("Noise shaping del Dither ${if (on) "activado" else "desactivado"}.")
                }
                else -> CommandResult("Uso: audio dither <on|off | bits <16|20|24> | shaping <on|off>>", isError = true)
            }
        }

        private suspend fun handleNotification(
            arg1: String?,
            arg2: String?,
            ctx: CommandExecutionContext
        ): CommandResult {
            val key = arg1?.lowercase()
            val on = parseOnOff(arg2)
            if (key == null || on == null) {
                return CommandResult("Uso: audio notif <seek|fav|shuffle|format|colorized> <on|off>", isError = true)
            }
            when (key) {
                "seek" -> ctx.settingsRepository.updateNotificationSettings { it.copy(showSeekButtons = on) }
                "fav", "favorite" -> ctx.settingsRepository.updateNotificationSettings { it.copy(showFavoriteButton = on) }
                "shuffle" -> ctx.settingsRepository.updateNotificationSettings { it.copy(showShuffleButton = on) }
                "format" -> ctx.settingsRepository.updateNotificationSettings { it.copy(showFormatInSubtitle = on) }
                "colorized", "color" -> ctx.settingsRepository.updateNotificationSettings { it.copy(colorized = on) }
                else -> return CommandResult("Opción de notificación inválida '$arg1'.", isError = true)
            }
            return CommandResult("Notificación multimedia '$key' ${if (on) "activado" else "desactivado"}.")
        }
    }

    private class DeviceCommand : TerminalCommand {
        override val name = "device"
        override val syntax = "device <list | info | refresh | autoswitch <on|off> | profile <save|apply|reset|show> [speaker|wired|bluetooth|usb_dac]>"
        override val description = "Detecta dispositivos de salida (Altavoz, Auriculares, Bluetooth, USB DAC) y gestiona sus perfiles automáticos de EQ/DSP."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "info", "refresh", "autoswitch", "profile")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "autoswitch" -> listOf("on", "off")
                "profile" -> listOf("save", "apply", "reset", "show")
                else -> emptyList()
            }
            3 -> if (args[0].equals("profile", true)) {
                AudioOutputDeviceType.entries.map { it.key }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "list"
            val arg1 = args.getOrNull(1)
            val arg2 = args.getOrNull(2)

            return when (sub) {
                "list", "refresh" -> {
                    ctx.audioDeviceMonitor.refreshDevices(applyProfileOnChange = false)
                    val devices = ctx.audioDeviceMonitor.connectedDevices.value
                    val auto = ctx.settingsRepository.getCurrentSettings().deviceProfilesAutoSwitch
                    val text = buildString {
                        appendLine("=== Dispositivos de Salida (${devices.size}) • Auto-cambio: ${if (auto) "ON" else "OFF"} ===")
                        devices.forEach { d ->
                            val marker = if (d.isActive) "★ ACTIVO" else "•"
                            appendLine("$marker ${d.summaryLine()} | Canal: ${d.channelCounts.joinToString("/").ifEmpty { "2" }}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "info" -> {
                    ctx.audioDeviceMonitor.refreshDevices(applyProfileOnChange = false)
                    val active = ctx.audioDeviceMonitor.activeDevice.value
                        ?: return CommandResult("No se detectó dispositivo de salida activo.", isError = true)
                    val profile = ctx.settingsRepository.getCurrentSettings().deviceProfiles[active.deviceType]
                    val text = buildString {
                        appendLine("Dispositivo activo: ${active.productName} [${active.deviceType.label}]")
                        appendLine("Tipo Android: ${active.androidTypeLabel} (ID ${active.id})")
                        appendLine("Tasas soportadas: ${if (active.sampleRatesHz.isEmpty()) "Dinámico" else active.sampleRatesHz.joinToString { "$it Hz" }}")
                        appendLine("Codificaciones hardware: ${active.encodingsLabels.joinToString().ifEmpty { "Estándar" }}")
                        if (profile != null) {
                            appendLine("Perfil asignado: EQ=${profile.eqPresetName ?: "actual"} | RG=${profile.replayGainEnabled ?: "-"} | Crossfeed=${profile.crossfeedEnabled ?: "-"} | Dither=${profile.ditherEnabled ?: "-"}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "autoswitch" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Uso: device autoswitch on|off", isError = true)
                    ctx.settingsRepository.setDeviceProfilesAutoSwitch(on)
                    CommandResult("Cambio automático de perfil por dispositivo ${if (on) "activado" else "desactivado"}.")
                }

                "profile" -> {
                    val action = arg1?.lowercase()
                        ?: return CommandResult("Uso: device profile <save|apply|reset|show> [speaker|wired|bluetooth|usb_dac]", isError = true)
                    val targetType = if (!arg2.isNullOrBlank()) {
                        AudioOutputDeviceType.fromKey(arg2)
                            ?: return CommandResult("Tipo inválido '$arg2'. Opciones: speaker, wired, bluetooth, usb_dac.", isError = true)
                    } else {
                        ctx.audioDeviceMonitor.activeDevice.value?.deviceType ?: AudioOutputDeviceType.SPEAKER
                    }

                    when (action) {
                        "save" -> {
                            val saved = ctx.audioDeviceMonitor.saveCurrentAsProfile(targetType)
                            CommandResult("Perfil guardado para ${targetType.label} (EQ: ${saved.eqPresetName}, RG: ${saved.replayGainEnabled}, Crossfeed: ${saved.crossfeedEnabled}).")
                        }
                        "apply" -> {
                            val ok = ctx.audioDeviceMonitor.applyProfileForDevice(targetType)
                            if (ok) CommandResult("Perfil de ${targetType.label} aplicado en vivo.")
                            else CommandResult("Sin perfil guardado para ${targetType.label}.", isError = true)
                        }
                        "reset" -> {
                            ctx.settingsRepository.resetDeviceProfile(targetType)
                            CommandResult("Perfil de ${targetType.label} restablecido.")
                        }
                        "show" -> {
                            val profiles = ctx.settingsRepository.getCurrentSettings().deviceProfiles
                            if (!arg2.isNullOrBlank()) {
                                val p = profiles[targetType]
                                    ?: return CommandResult("Sin perfil para ${targetType.label}.")
                                CommandResult("${targetType.label}: EQ=${p.eqPresetName ?: "-"} | Enabled=${p.eqEnabled ?: "-"} | RG=${p.replayGainEnabled ?: "-"} | Norm=${p.normalizationEnabled ?: "-"} | Crossfeed=${p.crossfeedEnabled ?: "-"} | Comp=${p.compressorEnabled ?: "-"} | Dither=${p.ditherEnabled ?: "-"}")
                            } else {
                                val lines = AudioOutputDeviceType.entries.joinToString("\n") { t ->
                                    val p = profiles[t]
                                    "• ${t.label} (${t.key}): EQ=${p?.eqPresetName ?: "-"}, Crossfeed=${p?.crossfeedEnabled ?: "-"}, Dither=${p?.ditherEnabled ?: "-"}"
                                }
                                CommandResult("=== Perfiles por Dispositivo ===\n$lines")
                            }
                        }
                        else -> CommandResult("Acción de perfil inválida '$action'. Usa save, apply, reset o show.", isError = true)
                    }
                }

                else -> CommandResult("Subcomando device desconocido '$sub'. Escribe 'help device'.", isError = true)
            }
        }
    }

    private fun parseOnOff(raw: String?): Boolean? = when (raw?.lowercase()) {
        "on", "true", "1", "si", "sí" -> true
        "off", "false", "0", "no" -> false
        else -> null
    }
}
