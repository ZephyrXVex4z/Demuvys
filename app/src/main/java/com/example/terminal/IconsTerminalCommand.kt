package com.example.terminal

import com.example.model.AppIconColorMode
import com.example.model.AppIconFillMode
import com.example.model.AppIconStyle
import com.example.model.IconCustomizationSettings
import com.example.model.IconSettingsCodec
import com.example.ui.icons.AppIcons
import java.util.Locale

/**
 * Comando de terminal para controlar en vivo el sistema de iconos vectoriales (AppIcons):
 * - icons status
 * - icons style <minimal|modern|bold|sharp|custom>
 * - icons stroke <0.8..3.2>
 * - icons roundness <0..100>
 * - icons fill <outline|filled|duotone>
 * - icons opacity <0..100>
 * - icons color <auto|accent|#RRGGBB>
 * - icons pack <list|use <nombre>|builtin|export>
 * - icons reset
 */
class IconsTerminalCommand : TerminalCommand {
    override val name: String = "icons"
    override val syntax: String =
        "icons <status | style <minimal|modern|bold|sharp|custom> | stroke <0.8..3.2> | roundness <0..100> | fill <outline|filled|duotone> | opacity <0..100> | color <auto|accent|#RRGGBB> | pack <list|use <nombre>|builtin|export> | reset>"
    override val description: String =
        "Configura estilos, trazo, redondez, relleno duotono, color y paquetes SVG/JSON del sistema de iconos AppIcons."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("status", "style", "stroke", "roundness", "fill", "opacity", "color", "pack", "reset")
            .filter { it.startsWith(args[0].lowercase()) }
        2 -> when (args[0].lowercase()) {
            "style" -> AppIconStyle.entries.map { it.key }
            "fill" -> AppIconFillMode.entries.map { it.key }
            "color" -> listOf("auto", "accent", "#00E5FF", "#FF4081")
            "stroke" -> listOf("1.4", "1.9", "2.4", "3.0")
            "roundness" -> listOf("0", "50", "85", "100")
            "opacity" -> listOf("0", "24", "45", "100")
            "pack" -> listOf("list", "use", "builtin", "export")
            else -> emptyList()
        }
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val sub = args.firstOrNull()?.lowercase() ?: "status"
        val arg1 = args.getOrNull(1)

        return when (sub) {
            "status", "info" -> {
                val ic = ctx.settingsRepository.getCurrentSettings().icons
                val activePack = ctx.iconPackManager?.activePack?.value
                val packSummary = activePack?.let { "${it.name} (${it.glyphs.size} iconos)" } ?: ic.activePackName
                CommandResult(
                    buildString {
                        appendLine("AppIcons (${AppIcons.catalog().size} iconos SVG nativos):")
                        appendLine("• Estilo: ${ic.style.label} (${ic.style.key})")
                        appendLine("• Trazo efectivo: ${String.format(Locale.US, "%.2f", ic.effectiveStrokeWidthDp())} dp")
                        appendLine("• Redondez efectiva: ${ic.effectiveRoundnessPercent()}%")
                        appendLine("• Relleno: ${ic.effectiveFillMode().label} (${(ic.effectiveFillAlpha() * 100).toInt()}%)")
                        appendLine("• Color: ${ic.effectiveColorMode().label} (${ic.customColorHex})")
                        append("• Paquete activo: $packSummary")
                    }
                )
            }
            "style", "estilo" -> {
                val style = AppIconStyle.fromKey(arg1)
                    ?: return CommandResult(
                        "Estilo inválido '$arg1'. Opciones: minimal, modern, bold, sharp, custom.",
                        isError = true
                    )
                ctx.settingsRepository.updateIconSettings { it.copy(style = style) }
                CommandResult("Estilo de iconos cambiado a: ${style.label}.")
            }
            "stroke", "trazo", "grosor" -> {
                val width = arg1?.toFloatOrNull()
                    ?: return CommandResult("Indica grosor entre 0.8 y 3.2. Ej: icons stroke 2.1", isError = true)
                val clamped = width.coerceIn(0.8f, 3.2f)
                ctx.settingsRepository.updateIconSettings {
                    it.copy(style = AppIconStyle.CUSTOM, strokeWidthDp = clamped)
                }
                CommandResult("Grosor de trazo de iconos: ${String.format(Locale.US, "%.2f", clamped)} dp (Personalizado).")
            }
            "roundness", "esquinas", "redondez" -> {
                val pct = arg1?.toIntOrNull()
                    ?: return CommandResult("Indica redondez entre 0 y 100. Ej: icons roundness 90", isError = true)
                val clamped = pct.coerceIn(0, 100)
                ctx.settingsRepository.updateIconSettings {
                    it.copy(style = AppIconStyle.CUSTOM, cornerRoundnessPercent = clamped)
                }
                CommandResult("Redondez de esquinas en iconos: $clamped% (Personalizado).")
            }
            "fill", "relleno" -> {
                val mode = AppIconFillMode.fromKey(arg1)
                    ?: return CommandResult("Modo inválido '$arg1'. Opciones: outline, filled, duotone.", isError = true)
                ctx.settingsRepository.updateIconSettings {
                    it.copy(style = AppIconStyle.CUSTOM, fillMode = mode)
                }
                CommandResult("Relleno de iconos: ${mode.label} (Personalizado).")
            }
            "opacity", "opacidad" -> {
                val pct = arg1?.toIntOrNull()
                    ?: return CommandResult("Indica opacidad entre 0 y 100. Ej: icons opacity 28", isError = true)
                val clamped = pct.coerceIn(0, 100)
                ctx.settingsRepository.updateIconSettings {
                    it.copy(style = AppIconStyle.CUSTOM, fillOpacityPercent = clamped)
                }
                CommandResult("Opacidad de relleno/duotono: $clamped% (Personalizado).")
            }
            "color" -> {
                val raw = arg1?.trim()
                    ?: return CommandResult("Usa: icons color <auto|accent|#RRGGBB>", isError = true)
                when (raw.lowercase()) {
                    "auto", "mono", "monocromo" -> {
                        ctx.settingsRepository.updateIconSettings {
                            it.copy(style = AppIconStyle.CUSTOM, colorMode = AppIconColorMode.AUTO)
                        }
                        CommandResult("Color de iconos: Monocromo según tema.")
                    }
                    "accent", "acento" -> {
                        ctx.settingsRepository.updateIconSettings {
                            it.copy(style = AppIconStyle.CUSTOM, colorMode = AppIconColorMode.ACCENT)
                        }
                        CommandResult("Color de iconos: Acento del tema.")
                    }
                    else -> {
                        if (!Regex("^#?[0-9a-fA-F]{6}$").matches(raw)) {
                            return CommandResult("Color inválido '$raw'. Usa auto, accent o #RRGGBB.", isError = true)
                        }
                        val hex = IconSettingsCodec.normalizeHexColor(raw)
                        ctx.settingsRepository.updateIconSettings {
                            it.copy(
                                style = AppIconStyle.CUSTOM,
                                colorMode = AppIconColorMode.CUSTOM,
                                customColorHex = hex
                            )
                        }
                        CommandResult("Color de iconos personalizado: $hex.")
                    }
                }
            }
            "pack", "paquete" -> handlePack(args.drop(1), ctx)
            "reset" -> {
                ctx.settingsRepository.resetIconSettings()
                ctx.iconPackManager?.activatePack(IconCustomizationSettings.PACK_BUILTIN)
                CommandResult("Iconos restablecidos a Moderno (paquete integrado).")
            }
            else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
        }
    }

    private suspend fun handlePack(subArgs: List<String>, ctx: CommandExecutionContext): CommandResult {
        val mgr = ctx.iconPackManager
            ?: return CommandResult("Gestor de paquetes de iconos no disponible.", isError = true)
        val action = subArgs.firstOrNull()?.lowercase() ?: "list"
        return when (action) {
            "list", "ls" -> {
                mgr.refreshInstalledListSync()
                val installed = mgr.installedPacks.value
                val active = ctx.settingsRepository.getCurrentSettings().icons.activePackName
                buildString {
                    appendLine("Paquete activo: $active")
                    appendLine("• builtin (Integrado MuZicBit — ${AppIcons.catalog().size} iconos)")
                    if (installed.isEmpty()) {
                        append("No hay paquetes externos instalados. Impórtalos desde Ajustes → Temas → Iconos.")
                    } else {
                        installed.forEach { appendLine("• $it") }
                    }
                }.trimEnd().let { CommandResult(it) }
            }
            "builtin", "default" -> {
                val res = mgr.activatePack(IconCustomizationSettings.PACK_BUILTIN)
                res.fold(
                    onSuccess = { CommandResult(it) },
                    onFailure = { CommandResult(it.message ?: "Error al restablecer.", isError = true) }
                )
            }
            "use", "activar" -> {
                val name = subArgs.drop(1).joinToString(" ").trim()
                if (name.isBlank()) return CommandResult("Indica el nombre del paquete. Ej: icons pack use mi_pack", isError = true)
                mgr.activatePack(name).fold(
                    onSuccess = { CommandResult(it) },
                    onFailure = { CommandResult(it.message ?: "Error al activar '$name'.", isError = true) }
                )
            }
            "export" -> {
                val json = mgr.exportActivePackJson()
                val stamp = System.currentTimeMillis()
                val file = ctx.backupManager.exportTextToLocalFile("muzicbit_icons_$stamp.json", json)
                CommandResult("Paquete de iconos exportado: exports/${file.name}")
            }
            else -> CommandResult("Uso: icons pack <list | use <nombre> | builtin | export>", isError = true)
        }
    }

    companion object {
        fun register(registry: CommandRegistry) {
            registry.register(IconsTerminalCommand())
        }
    }
}
