package com.example.terminal

import com.example.data.remote.FontsourceApiClient
import com.example.model.DefaultTypographyPresets
import com.example.model.FontOrigin
import com.example.model.FontZone
import com.example.model.ZoneColorMode
import com.example.model.ZoneTypographyStyle

/**
 * Comando de terminal `font` para controlar el sistema completo de fuentes tipográficas:
 * - font list
 * - font set <zona> <nombre>
 * - font import
 * - font search <texto>
 * - font download <nombre>
 * - font delete <nombre>
 * - font size <zona|global|system> <valor>
 * - font color <zona> <#RRGGBB|auto|accent>
 * - font weight <zona> <100..900>
 * - font preset <nombre|list|save <nombre>|delete <nombre>>
 * - font reset
 */
class FontTerminalCommand : TerminalCommand {
    override val name: String = "font"
    override val syntax: String =
        "font <list | set <zona> <nombre> | import | search <texto> | download <nombre> | delete <nombre> | size <zona|global> <80..150> | color <zona> <#hex|auto|accent> | weight <zona> <100..900> | preset <nombre|list|save <nombre>> | reset>"
    override val description: String =
        "Gestiona fuentes locales y Fontsource, zonas tipográficas, tamaños, colores, pesos y presets."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("list", "set", "import", "search", "download", "delete", "size", "color", "weight", "preset", "reset")
            .filter { it.startsWith(args[0].lowercase()) }
        2 -> when (args[0].lowercase()) {
            "set", "color", "weight" -> FontZone.entries.map { it.key }
                .filter { it.startsWith(args[1].lowercase()) }
            "size" -> (FontZone.entries.map { it.key } + listOf("global", "system"))
                .filter { it.startsWith(args[1].lowercase()) }
            "preset" -> (DefaultTypographyPresets.builtInPresets.map { it.name.lowercase() } + listOf("list", "save", "delete"))
                .filter { it.startsWith(args[1].lowercase()) }
            else -> emptyList()
        }
        3 -> when (args[0].lowercase()) {
            "color" -> listOf("auto", "accent", "#00E5FF", "#FF4081", "#FFFFFF")
            "weight" -> listOf("300", "400", "500", "600", "700", "800")
            "size" -> listOf("90", "100", "110", "125", "140")
            else -> emptyList()
        }
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val repo = ctx.fontRepository
            ?: return CommandResult("Repositorio de fuentes no disponible.", isError = true)
        val sub = args.firstOrNull()?.lowercase() ?: "list"

        return when (sub) {
            "list", "ls" -> {
                val fonts = repo.getAllFontsSnapshot()
                val typ = ctx.settingsRepository.getCurrentSettings().typography
                CommandResult(
                    buildString {
                        appendLine("Fuentes disponibles (${fonts.size}) — Activa global: ${typ.allStyle.fontName} (${typ.globalScalePercent}%):")
                        fonts.forEach { f ->
                            val star = if (f.isFavorite) "★ " else ""
                            appendLine("• $star${f.displayName} [${f.id}] (${f.origin.label} • ${f.supportsWeightRange()})")
                        }
                        appendLine("Zonas (${if (typ.useSameForAll) "misma fuente" else "por zona"}):")
                        FontZone.entries.forEach { z ->
                            val st = typ.styleForZone(z)
                            append("  ${z.key}: ${st.fontName} (${st.sizeScalePercent}%, w=${st.weight}, ${st.colorMode.key})")
                            if (z != FontZone.entries.last()) appendLine()
                        }
                    }
                )
            }

            "set" -> {
                val zoneRaw = args.getOrNull(1)
                    ?: return CommandResult("Uso: font set <zona> <nombre>", isError = true)
                val zone = FontZone.fromKey(zoneRaw)
                    ?: return CommandResult("Zona inválida '$zoneRaw'. Usa: ${FontZone.entries.joinToString { it.key }}.", isError = true)
                val fontQuery = args.drop(2).joinToString(" ").trim()
                if (fontQuery.isEmpty()) {
                    return CommandResult("Indica el nombre o ID de la fuente.", isError = true)
                }
                val found = repo.findFontByNameOrId(fontQuery)
                    ?: return CommandResult("No se encontró la fuente '$fontQuery'. Usa 'font list' para ver las instaladas.", isError = true)
                repo.applyFontToZone(zone, found)
                CommandResult("Fuente '${found.displayName}' aplicada en zona '${zone.label}'.")
            }

            "import" -> {
                repo.requestSafFontPickerFromTerminal()
                CommandResult("Abriendo selector del sistema (SAF) para importar .ttf / .otf / .ttc...")
            }

            "search" -> {
                val typ = ctx.settingsRepository.getCurrentSettings().typography
                if (!typ.internetSearchEnabled) {
                    return CommandResult(
                        "La búsqueda en internet (Fontsource) está desactivada (modo 100% offline). Actívala en Ajustes → Temas y apariencia → Tipografía → Fontsource.",
                        isError = true
                    )
                }
                val query = args.drop(1).joinToString(" ").trim()
                if (query.isEmpty()) return CommandResult("Uso: font search <texto>", isError = true)
                val catalog = repo.loadInternetCatalog(forceRefresh = false).getOrElse { err ->
                    return CommandResult(err.message ?: "Error al consultar Fontsource.", isError = true)
                }
                val hits = FontsourceApiClient.filterCatalog(catalog.entries, query = query).take(12)
                if (hits.isEmpty()) {
                    CommandResult("Sin coincidencias en Fontsource para '$query'.")
                } else {
                    CommandResult(
                        buildString {
                            appendLine("Resultados Fontsource (${hits.size}):")
                            hits.forEach { e ->
                                appendLine("• ${e.family} [id: ${e.id}] • ${e.category} • ${e.weights.size} pesos${if (e.isVariable) " • Variable" else ""}")
                            }
                            append("Usa: font download <nombre_o_id>")
                        }
                    )
                }
            }

            "download" -> {
                val typ = ctx.settingsRepository.getCurrentSettings().typography
                if (!typ.internetSearchEnabled) {
                    return CommandResult(
                        "La búsqueda en internet (Fontsource) está desactivada. Actívala antes de descargar fuentes.",
                        isError = true
                    )
                }
                val target = args.drop(1).joinToString(" ").trim().removeSurrounding("\"").removeSurrounding("'")
                if (target.isEmpty()) return CommandResult("Uso: font download <nombre_o_id>", isError = true)
                val catalog = repo.loadInternetCatalog(forceRefresh = false).getOrNull()
                val matched = catalog?.entries?.let { entries ->
                    entries.find { it.id.equals(target, ignoreCase = true) }
                        ?: entries.find { it.family.equals(target, ignoreCase = true) }
                        ?: entries.find { it.family.contains(target, ignoreCase = true) }
                }
                val fontId = matched?.id ?: target.lowercase().replace(' ', '-')
                val weights = matched?.weights?.let { ws ->
                    listOf(400, 700).filter { it in ws }.ifEmpty { listOf(ws.first()) }
                } ?: listOf(400, 700)
                val result = repo.downloadInternetFont(
                    fontId = fontId,
                    familyDisplayName = matched?.family,
                    weights = weights,
                    includeItalic = false
                )
                result.fold(
                    onSuccess = { rec ->
                        CommandResult("Descargada offline: '${rec.displayName}' [${rec.id}] (${rec.supportsWeightRange()}).")
                    },
                    onFailure = { err ->
                        CommandResult(err.message ?: "No se pudo descargar '$target'.", isError = true)
                    }
                )
            }

            "delete", "rm" -> {
                val query = args.drop(1).joinToString(" ").trim()
                if (query.isEmpty()) return CommandResult("Uso: font delete <nombre_o_id>", isError = true)
                val found = repo.findFontByNameOrId(query)
                    ?: return CommandResult("No se encontró '$query'.", isError = true)
                if (!found.origin.isMutableByUser) {
                    return CommandResult(
                        "'${found.displayName}' es del sistema o incluida y no se puede eliminar (${found.origin.label}).",
                        isError = true
                    )
                }
                repo.deleteFont(found.id).fold(
                    onSuccess = { CommandResult(it) },
                    onFailure = { CommandResult(it.message ?: "Error al eliminar fuente.", isError = true) }
                )
            }

            "size" -> {
                val targetRaw = args.getOrNull(1)?.lowercase()
                    ?: return CommandResult("Uso: font size <zona|global|system> <valor>", isError = true)
                val valRaw = args.getOrNull(2)?.lowercase()
                    ?: return CommandResult("Indica el valor. Ej: font size titles 115 o font size global 105", isError = true)
                if (targetRaw == "system" || targetRaw == "sistema") {
                    val on = valRaw in setOf("on", "true", "1", "si", "sí")
                    repo.setFollowSystemFontScale(on)
                    return CommandResult("Seguir tamaño del sistema: ${if (on) "activado" else "desactivado"}.")
                }
                val parsedPercent = parseScalePercent(valRaw)
                    ?: return CommandResult("Valor inválido '$valRaw'. Usa porcentaje 80..150 o multiplicador 0.8..1.5.", isError = true)
                if (targetRaw == "global") {
                    repo.setGlobalScalePercent(parsedPercent)
                    return CommandResult("Escala global de texto: $parsedPercent%.")
                }
                val zone = FontZone.fromKey(targetRaw)
                    ?: return CommandResult("Zona inválida '$targetRaw'.", isError = true)
                repo.updateZoneStyle(zone) { it.copy(sizeScalePercent = parsedPercent) }
                CommandResult("Tamaño en '${zone.label}': $parsedPercent%.")
            }

            "color" -> {
                val zoneRaw = args.getOrNull(1)
                    ?: return CommandResult("Uso: font color <zona> <#RRGGBB|auto|accent>", isError = true)
                val zone = FontZone.fromKey(zoneRaw)
                    ?: return CommandResult("Zona inválida '$zoneRaw'.", isError = true)
                val colorRaw = args.getOrNull(2)?.trim()
                    ?: return CommandResult("Indica #RRGGBB, auto o accent.", isError = true)
                when (colorRaw.lowercase()) {
                    "auto", "theme", "tema" -> {
                        repo.updateZoneStyle(zone) { it.copy(colorMode = ZoneColorMode.AUTO) }
                        CommandResult("Color en '${zone.label}': Automático (Tema).")
                    }
                    "accent", "acento" -> {
                        repo.updateZoneStyle(zone) { it.copy(colorMode = ZoneColorMode.ACCENT) }
                        CommandResult("Color en '${zone.label}': Acento del tema.")
                    }
                    else -> {
                        if (!Regex("^#?[0-9a-fA-F]{6}$").matches(colorRaw)) {
                            return CommandResult("Color HEX inválido '$colorRaw'. Usa #RRGGBB, auto o accent.", isError = true)
                        }
                        val hex = ZoneTypographyStyle.normalizeHexOrDefault(colorRaw, "#00E5FF")
                        repo.updateZoneStyle(zone) {
                            it.copy(colorMode = ZoneColorMode.CUSTOM, customColorHex = hex)
                        }
                        CommandResult("Color personalizado en '${zone.label}': $hex.")
                    }
                }
            }

            "weight", "peso" -> {
                val zoneRaw = args.getOrNull(1)
                    ?: return CommandResult("Uso: font weight <zona> <100..900>", isError = true)
                val zone = FontZone.fromKey(zoneRaw)
                    ?: return CommandResult("Zona inválida '$zoneRaw'.", isError = true)
                val w = args.getOrNull(2)?.toIntOrNull()
                    ?: return CommandResult("Indica un peso numérico entre 100 y 900.", isError = true)
                val clamped = w.coerceIn(100, 900)
                repo.updateZoneStyle(zone) {
                    it.copy(
                        weight = clamped,
                        variableWght = if (it.variableWght != null) clamped.toFloat() else null
                    )
                }
                CommandResult("Peso en '${zone.label}': $clamped.")
            }

            "preset" -> handlePreset(args.drop(1), ctx)

            "reset" -> {
                repo.resetTypography()
                CommandResult("Tipografía restablecida a la fuente predeterminada del sistema.")
            }

            else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
        }
    }

    private suspend fun handlePreset(subArgs: List<String>, ctx: CommandExecutionContext): CommandResult {
        val repo = ctx.fontRepository!!
        val first = subArgs.firstOrNull()?.lowercase() ?: "list"
        val customPresets = ctx.settingsRepository.getCurrentSettings().typography.customPresets
        return when (first) {
            "list", "ls" -> {
                val active = ctx.settingsRepository.getCurrentSettings().typography.activePresetName
                buildString {
                    appendLine("Preset activo: $active")
                    appendLine("• Incluidos: ${DefaultTypographyPresets.builtInPresets.joinToString { it.name }}")
                    append(
                        if (customPresets.isEmpty()) "• Guardados: (ninguno)"
                        else "• Guardados: ${customPresets.joinToString { it.name }}"
                    )
                }.let { CommandResult(it) }
            }
            "save", "guardar" -> {
                val name = subArgs.drop(1).joinToString(" ").trim().removeSurrounding("\"").removeSurrounding("'")
                if (name.isEmpty()) return CommandResult("Uso: font preset save \"Nombre\"", isError = true)
                repo.saveCustomPreset(name).fold(
                    onSuccess = { CommandResult("Preset tipográfico '${it.name}' guardado.") },
                    onFailure = { CommandResult(it.message ?: "No se pudo guardar el preset.", isError = true) }
                )
            }
            "delete", "rm" -> {
                val name = subArgs.drop(1).joinToString(" ").trim().removeSurrounding("\"").removeSurrounding("'")
                if (name.isEmpty()) return CommandResult("Uso: font preset delete \"Nombre\"", isError = true)
                repo.deleteCustomPreset(name)
                CommandResult("Preset '$name' eliminado.")
            }
            else -> {
                val rawName = subArgs.joinToString(" ").trim().removeSurrounding("\"").removeSurrounding("'")
                val preset = DefaultTypographyPresets.findByName(rawName, customPresets)
                    ?: return CommandResult(
                        "Preset '$rawName' no encontrado. Disponibles: ${(DefaultTypographyPresets.builtInPresets + customPresets).joinToString { it.name }}.",
                        isError = true
                    )
                repo.applyPreset(preset)
                CommandResult("Preset tipográfico '${preset.name}' aplicado.")
            }
        }
    }

    private fun parseScalePercent(raw: String): Int? {
        val clean = raw.removeSuffix("%").trim()
        val f = clean.toFloatOrNull() ?: return null
        return if (f in 0.5f..2.0f) {
            (f * 100f).toInt().coerceIn(80, 150)
        } else {
            f.toInt().coerceIn(80, 150)
        }
    }

    companion object {
        fun register(registry: CommandRegistry) {
            registry.register(FontTerminalCommand())
        }
    }
}
