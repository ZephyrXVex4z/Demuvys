// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.terminal

import com.example.model.AudioOutputDeviceType
import com.example.model.HEARING_PROTECTION_DISCLAIMER
import com.example.model.HearingProtectionCodec
import com.example.model.SafeVolumePreset
import com.example.model.VolumeBand
import java.util.Locale

/**
 * Comando de terminal `safevolume` para consultar y configurar la Protección Auditiva
 * en sincronía con DataStore, AudioManager y PlaybackService.
 */
class SafeVolumeTerminalCommand : TerminalCommand {
    override val name = "safevolume"
    override val syntax =
        "safevolume <status | on | off | cap <speaker|wired|bt|usb> <30-100> | preset <seguro|equilibrado|sin_limite [confirm]> | stats | night <on|off> | softstart <0-3> | override confirm | unlock <pin>> [--pin <pin>]"
    override val description =
        "Gestiona la Protección Auditiva, límites por salida, presets de volumen seguro, estadísticas de exposición y desbloqueo PIN."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("status", "on", "off", "cap", "preset", "stats", "night", "softstart", "override", "unlock")
            .filter { it.startsWith(args[0].lowercase()) }
        2 -> when (args[0].lowercase()) {
            "cap" -> listOf("speaker", "wired", "bt", "usb")
            "preset" -> listOf("seguro", "equilibrado", "sin_limite")
            "night" -> listOf("on", "off")
            "softstart" -> listOf("0", "1", "2", "3")
            "override" -> listOf("confirm")
            else -> emptyList()
        }
        3 -> when (args[0].lowercase()) {
            "cap" -> listOf("70", "75", "80", "85", "90", "100")
            "preset" -> if (args[1].equals("sin_limite", ignoreCase = true)) listOf("confirm") else emptyList()
            else -> emptyList()
        }
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val manager = ctx.hearingProtectionManager
            ?: return CommandResult("HearingProtectionManager no disponible en este contexto.", isError = true)

        val (cleanArgs, pinArg) = extractPinFlag(args)
        val sub = cleanArgs.firstOrNull()?.lowercase() ?: "status"

        return when (sub) {
            "status" -> {
                manager.refreshSystemVolumeSnapshot()
                val st = manager.uiState.value
                val s = st.settings
                val text = buildString {
                    appendLine("=== Protección Auditiva (MuZicBit) ===")
                    appendLine("Estado: ${if (s.enabled) "ACTIVA" else "DESACTIVADA"} | Preset: ${s.activePreset.label}")
                    appendLine("Salida actual: ${st.activeDeviceName} (${st.activeDeviceType.label})")
                    appendLine("Volumen actual: ${st.currentVolumePercent}% (${st.currentSystemVolumeIndex}/${st.maxSystemVolumeIndex}) | Límite activo: ${st.activeCapPercent}%")
                    appendLine("Aplicación en vivo: ${if (st.isEnforcementActiveNow) "SÍ (reproduciendo localmente)" else "EN ESPERA (solo al reproducir localmente)"}")
                    if (st.isOverrideActive) {
                        val minLeft = ((st.overrideRemainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                        appendLine("Extensión temporal activa: ~${minLeft} min restantes")
                    }
                    appendLine("Topes por salida: Altavoz=${s.speakerCapPercent}% • Cable=${s.wiredCapPercent}% • Bluetooth=${s.bluetoothCapPercent}% • USB=${s.usbCapPercent}%")
                    appendLine(
                        "Techo digital: ${String.format(Locale.US, "%.1f", s.digitalCeilingDb)} dBFS " +
                            "(atenuación actual ${String.format(Locale.US, "%.1f", st.digitalAttenuationDb)} dB)"
                    )
                    appendLine(
                        "Nivel: Limitador=${if (s.peakLimiterEnabled) "ON (${s.peakLimiterThresholdDb} dBFS)" else "OFF"} • " +
                            "Norm=${if (s.loudnessNormalizationEnabled) "ON (${s.loudnessTargetLufs.toInt()} LUFS)" else "OFF"} • " +
                            "Modo noche=${if (s.nightModeEnabled) "ON" else "OFF"} • " +
                            "Arranque suave=${s.softStartSeconds}s • " +
                            "Al conectar=${if (s.safeOnConnectEnabled) "${s.safeOnConnectPercent}%" else "OFF"}"
                    )
                    appendLine("PIN: ${if (s.isPinConfigured) (if (st.isPinUnlockedInSession) "Configurado (desbloqueado)" else "Bloqueado") else "Desactivado"}")
                    append(HEARING_PROTECTION_DISCLAIMER)
                }
                CommandResult(text)
            }

            "unlock" -> {
                val pin = cleanArgs.getOrNull(1) ?: pinArg
                    ?: return CommandResult("Uso: safevolume unlock <pin>", isError = true)
                val res = manager.unlockPinForSession(pin)
                CommandResult(res.message, isError = !res.success)
            }

            "on" -> {
                val res = manager.setProtectionEnabled(true, pinAttempt = pinArg)
                CommandResult(res.message, isError = !res.success)
            }

            "off" -> {
                val res = manager.setProtectionEnabled(false, pinAttempt = pinArg)
                CommandResult(res.message, isError = !res.success)
            }

            "cap" -> {
                val devToken = cleanArgs.getOrNull(1)?.lowercase()
                    ?: return CommandResult("Uso: safevolume cap <speaker|wired|bt|usb> <30-100>", isError = true)
                val pctRaw = cleanArgs.getOrNull(2)?.toIntOrNull()
                    ?: return CommandResult("Indica un porcentaje numérico válido (30–100).", isError = true)
                val devType = parseDeviceToken(devToken)
                    ?: return CommandResult("Salida no reconocida '$devToken'. Usa: speaker, wired, bt o usb.", isError = true)
                if (pctRaw !in 0..100) {
                    return CommandResult("El porcentaje debe estar entre 0 y 100 (mínimo de protección: 30%).", isError = true)
                }
                val clamped = pctRaw.coerceIn(30, 100)
                val res = manager.setDeviceCapPercent(devType, clamped, pinAttempt = pinArg)
                val suffix = if (pctRaw < 30) " (ajustado al mínimo seguro del 30%)" else ""
                CommandResult(res.message + suffix, isError = !res.success)
            }

            "preset" -> {
                val name = cleanArgs.getOrNull(1)
                    ?: return CommandResult("Uso: safevolume preset <seguro|equilibrado|sin_limite>", isError = true)
                val preset = SafeVolumePreset.fromKey(name)
                    ?: return CommandResult("Preset desconocido '$name'. Usa: seguro, equilibrado o sin_limite.", isError = true)
                val confirmedUnlimited = cleanArgs.getOrNull(2).equals("confirm", ignoreCase = true) ||
                    cleanArgs.getOrNull(2).equals("confirmar", ignoreCase = true)
                if (preset == SafeVolumePreset.UNLIMITED && !confirmedUnlimited) {
                    return CommandResult(
                        "Activar 'Sin límite' desactiva los topes de protección. Confirma con: safevolume preset sin_limite confirm",
                        isError = true
                    )
                }
                val res = manager.applyPreset(
                    preset = preset,
                    confirmedUnlimited = confirmedUnlimited,
                    pinAttempt = pinArg
                )
                CommandResult(res.message, isError = !res.success)
            }

            "night" -> {
                val flag = parseToggle(cleanArgs.getOrNull(1))
                    ?: return CommandResult("Uso: safevolume night <on|off>", isError = true)
                val res = manager.setNightModeEnabled(flag, pinAttempt = pinArg)
                CommandResult(res.message, isError = !res.success)
            }

            "softstart" -> {
                val sec = cleanArgs.getOrNull(1)?.toIntOrNull()
                    ?: return CommandResult("Uso: safevolume softstart <0-3>", isError = true)
                val res = manager.setSoftStartSeconds(sec, pinAttempt = pinArg)
                CommandResult(res.message, isError = !res.success)
            }

            "override" -> {
                val confirmed = cleanArgs.getOrNull(1).equals("confirm", ignoreCase = true) ||
                    cleanArgs.getOrNull(1).equals("confirmar", ignoreCase = true)
                if (!confirmed) {
                    return CommandResult(
                        "La extensión de 10 minutos requiere confirmación: safevolume override confirm",
                        isError = true
                    )
                }
                val res = manager.grantTenMinuteOverride(confirmed = true, pinAttempt = pinArg)
                CommandResult(res.message, isError = !res.success)
            }

            "stats" -> {
                val stats = manager.uiState.value.exposureStats
                val todayKey = manager.currentDateKey()
                val today = stats.recordForDate(todayKey)
                val week = stats.weeklyAggregate()
                val text = buildString {
                    appendLine("=== Exposición estimada (solo reproducción local) ===")
                    appendLine("Hoy ($todayKey): ${HearingProtectionCodec.formatDurationHm(today.totalMillis)} • > umbral: ${HearingProtectionCodec.formatDurationHm(today.highVolumeMillis)}")
                    appendLine(
                        "  Por banda (Hoy): <50%=${HearingProtectionCodec.formatDurationHm(today.byBandMillis[VolumeBand.LOW] ?: 0L)}, " +
                            "50–70%=${HearingProtectionCodec.formatDurationHm(today.byBandMillis[VolumeBand.MODERATE] ?: 0L)}, " +
                            ">70%=${HearingProtectionCodec.formatDurationHm(today.byBandMillis[VolumeBand.HIGH] ?: 0L)}"
                    )
                    appendLine("Semana (últimos ${stats.days.size.coerceAtLeast(1)} días): ${HearingProtectionCodec.formatDurationHm(week.totalMillis)} • > umbral: ${HearingProtectionCodec.formatDurationHm(week.highVolumeMillis)}")
                    val devLine = AudioOutputDeviceType.entries.joinToString(", ") { dev ->
                        "${dev.label}=${HearingProtectionCodec.formatDurationHm(week.byDeviceMillis[dev] ?: 0L)}"
                    }
                    appendLine("  Por salida (Semana): $devLine")
                    append(HEARING_PROTECTION_DISCLAIMER)
                }
                CommandResult(text)
            }

            else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
        }
    }

    private fun extractPinFlag(args: List<String>): Pair<List<String>, String?> {
        val cleaned = mutableListOf<String>()
        var pin: String? = null
        var i = 0
        while (i < args.size) {
            val token = args[i]
            if (token == "--pin" && i + 1 < args.size) {
                pin = args[i + 1]
                i += 2
            } else {
                cleaned += token
                i++
            }
        }
        return cleaned to pin
    }

    private fun parseDeviceToken(token: String): AudioOutputDeviceType? = when (token) {
        "speaker", "altavoz" -> AudioOutputDeviceType.SPEAKER
        "wired", "cable", "headphones", "auriculares" -> AudioOutputDeviceType.WIRED_HEADSET
        "bt", "bluetooth" -> AudioOutputDeviceType.BLUETOOTH
        "usb", "dac" -> AudioOutputDeviceType.USB_DAC
        else -> null
    }

    private fun parseToggle(raw: String?): Boolean? = when (raw?.lowercase()) {
        "on", "true", "1", "si", "sí" -> true
        "off", "false", "0", "no" -> false
        else -> null
    }
}
