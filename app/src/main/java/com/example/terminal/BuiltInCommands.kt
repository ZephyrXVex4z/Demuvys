package com.example.terminal

import com.example.model.AccentMode
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.DefaultEqPresets
import com.example.model.EqMode
import com.example.model.FontStyle
import com.example.model.LibraryTab
import com.example.model.PlayerStyle
import com.example.model.RepeatMode
import com.example.model.UiDensity
import com.example.model.ViewMode
import kotlinx.coroutines.flow.first

/**
 * Registra todos los comandos integrados de Zephyr sobre una arquitectura modular.
 * Todos modifican exactamente los mismos repositorios (DataStore / Room / ExoPlayer) que la UI.
 */
object BuiltInCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(HelpCommand())
        registry.register(ThemeCommand())
        registry.register(AccentCommand())
        registry.register(EqCommand())
        registry.register(UiCommand())
        registry.register(TabsCommand())
        registry.register(CrossfadeCommand())
        registry.register(GaplessCommand())
        registry.register(PlaybackCommand())
        registry.register(SimplePlayCommand("play", "Reanudar reproducción") { it.playbackController.play(); "Reproduciendo." })
        registry.register(SimplePlayCommand("pause", "Pausar reproducción") { it.playbackController.pause(); "Reproducción pausada." })
        registry.register(SimplePlayCommand("next", "Siguiente pista") { it.playbackController.next(); "Saltando a la siguiente pista." })
        registry.register(SimplePlayCommand("prev", "Pista anterior") { it.playbackController.previous(); "Volviendo a la pista anterior." })
        registry.register(ScanCommand())
        registry.register(StatsCommand())
        registry.register(ScriptCommand())
        registry.register(HistoryCommand())
        registry.register(ClearCommand())
    }

    private class HelpCommand : TerminalCommand {
        override val name = "help"
        override val syntax = "help [comando]"
        override val description = "Muestra la lista completa de comandos o la ayuda de uno."

        override fun autocomplete(args: List<String>): List<String> =
            listOf("theme", "accent", "eq", "ui", "tabs", "crossfade", "script", "scan")

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val target = args.firstOrNull()
            if (!target.isNullOrBlank()) {
                val cmd = ctx.registry.get(target)
                    ?: return CommandResult("No existe ayuda para '$target'.", isError = true)
                return CommandResult("${cmd.name}\n  Uso: ${cmd.syntax}\n  ${cmd.description}")
            }
            val text = buildString {
                appendLine("=== Comandos disponibles ===")
                ctx.registry.all().forEach { cmd ->
                    appendLine("• ${cmd.syntax}")
                    appendLine("  ${cmd.description}")
                }
            }.trimEnd()
            return CommandResult(text)
        }
    }

    private class ThemeCommand : TerminalCommand {
        override val name = "theme"
        override val syntax = "theme set <light|dark|amoled|auto>"
        override val description = "Cambia el tema visual de la aplicación."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("set")
            2 -> listOf("amoled", "dark", "light", "auto").filter { it.startsWith(args[1].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.size < 2 || !args[0].equals("set", ignoreCase = true)) {
                return CommandResult("Uso correcto: $syntax", isError = true)
            }
            val mode = when (args[1].lowercase()) {
                "light", "claro" -> AppThemeMode.LIGHT
                "dark", "oscuro" -> AppThemeMode.DARK
                "amoled", "black" -> AppThemeMode.AMOLED
                "auto", "system" -> AppThemeMode.AUTO
                else -> return CommandResult(
                    "Tema inválido '${args[1]}'. Opciones: light, dark, amoled, auto.",
                    isError = true
                )
            }
            ctx.settingsRepository.setThemeMode(mode)
            return CommandResult("Tema establecido en: ${mode.label}")
        }
    }

    private class AccentCommand : TerminalCommand {
        override val name = "accent"
        override val syntax = "accent set <#RRGGBB|dynamic|album>"
        override val description = "Configura el color de acento (HEX, Material You o portada)."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("set")
            2 -> listOf("#FF4081", "#00E5FF", "#7C4DFF", "dynamic", "album")
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.size < 2 || !args[0].equals("set", ignoreCase = true)) {
                return CommandResult("Uso correcto: $syntax", isError = true)
            }
            return when (val value = args[1].lowercase()) {
                "dynamic" -> {
                    ctx.settingsRepository.setAccentMode(AccentMode.DYNAMIC)
                    CommandResult("Color de acento: Material You dinámico.")
                }
                "album" -> {
                    ctx.settingsRepository.setAccentMode(AccentMode.ALBUM)
                    CommandResult("Color de acento: extraído de la portada del álbum.")
                }
                else -> {
                    val hexRegex = Regex("^#?[0-9a-fA-F]{6}$")
                    if (!hexRegex.matches(value)) {
                        return CommandResult(
                            "Color inválido '${args[1]}'. Usa formato #RRGGBB (ej. #FF4081), 'dynamic' o 'album'.",
                            isError = true
                        )
                    }
                    val formatted = if (value.startsWith("#")) value.uppercase() else "#${value.uppercase()}"
                    ctx.settingsRepository.setCustomAccentHex(formatted)
                    CommandResult("Color de acento actualizado a $formatted")
                }
            }
        }
    }

    private class EqCommand : TerminalCommand {
        override val name = "eq"
        override val syntax = "eq <preset \"Nombre\" | band <1..31> <dB> [freq] [q] | bands <10..31> | mode <basic|advanced> | preamp <dB> | bass <0..100> | virtualizer <0..100> | balance <-1..1> | limiter <on|off> | enable <on|off>>"
        override val description = "Controla el procesador DSP del ecualizador en 32-bit float."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("preset", "band", "bands", "mode", "preamp", "bass", "virtualizer", "balance", "limiter", "enable")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "preset" -> DefaultEqPresets.builtInPresets.map { "\"${it.name}\"" }
                "mode" -> listOf("basic", "advanced")
                "limiter", "enable" -> listOf("on", "off")
                "bands" -> listOf("10", "15", "20", "31")
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty()) return CommandResult("Uso: $syntax", isError = true)
            return when (args[0].lowercase()) {
                "preset" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    if (name.isEmpty()) return CommandResult("Indica el nombre del preset. Ej: eq preset \"Rock\"", isError = true)
                    val applied = ctx.eqRepository.applyPresetByName(name)
                        ?: return CommandResult("Preset '$name' no encontrado.", isError = true)
                    CommandResult("Preset EQ '${applied.name}' aplicado.")
                }
                "band" -> {
                    if (args.size < 3) return CommandResult("Uso: eq band <índice 1..N> <ganancia dB> [freqHz] [Q]", isError = true)
                    val bandNum = args[1].toIntOrNull()
                        ?: return CommandResult("Índice de banda inválido: '${args[1]}'", isError = true)
                    val idx = bandNum - 1
                    val currentCount = ctx.eqRepository.eqState.value.bandCount
                    if (idx !in 0 until currentCount) {
                        return CommandResult("La banda debe estar entre 1 y $currentCount.", isError = true)
                    }
                    val gain = args[2].toFloatOrNull()
                        ?: return CommandResult("Ganancia inválida: '${args[2]}'. Ej: +4.5 o -3.0", isError = true)
                    val freq = args.getOrNull(3)?.toFloatOrNull()
                    val q = args.getOrNull(4)?.toFloatOrNull()
                    ctx.eqRepository.updateBand(idx, gainDb = gain, freqHz = freq, qFactor = q)
                    CommandResult("Banda $bandNum ajustada a ${String.format("%.1f", gain.coerceIn(-15f, 15f))} dB.")
                }
                "bands" -> {
                    val count = args.getOrNull(1)?.toIntOrNull()
                    if (count == null || count !in 10..31) {
                        return CommandResult("El número de bandas debe estar entre 10 y 31.", isError = true)
                    }
                    ctx.eqRepository.setBandCount(count)
                    CommandResult("Ecualizador configurado a $count bandas paramétricas.")
                }
                "mode" -> {
                    val m = when (args.getOrNull(1)?.lowercase()) {
                        "basic", "basico" -> EqMode.BASIC
                        "advanced", "avanzado" -> EqMode.ADVANCED
                        else -> return CommandResult("Modo inválido. Usa 'basic' o 'advanced'.", isError = true)
                    }
                    ctx.eqRepository.setMode(m)
                    CommandResult("Modo del ecualizador: ${m.label}")
                }
                "preamp" -> {
                    val db = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica dB entre -15 y +12.", isError = true)
                    ctx.eqRepository.setPreampDb(db)
                    CommandResult("Preamp ajustado a ${String.format("%.1f", db.coerceIn(-15f, 12f))} dB.")
                }
                "bass" -> {
                    val pct = args.getOrNull(1)?.toIntOrNull()
                        ?: return CommandResult("Indica porcentaje 0..100.", isError = true)
                    ctx.eqRepository.setBasicControls(bassBoostPercent = pct)
                    CommandResult("Refuerzo de graves: ${pct.coerceIn(0, 100)}%.")
                }
                "virtualizer" -> {
                    val pct = args.getOrNull(1)?.toIntOrNull()
                        ?: return CommandResult("Indica porcentaje 0..100.", isError = true)
                    ctx.eqRepository.setBasicControls(virtualizerPercent = pct)
                    CommandResult("Virtualizer estéreo: ${pct.coerceIn(0, 100)}%.")
                }
                "balance" -> {
                    val bal = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica valor entre -1.0 (izq) y +1.0 (der).", isError = true)
                    ctx.eqRepository.setBalanceLr(bal)
                    CommandResult("Balance L/R: ${String.format("%.2f", bal.coerceIn(-1f, 1f))}.")
                }
                "limiter" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Usa: eq limiter on|off", isError = true)
                    ctx.eqRepository.setLimiterEnabled(on)
                    CommandResult("Limitador anti-clipping ${if (on) "activado" else "desactivado"}.")
                }
                "enable" -> {
                    val on = parseOnOff(args.getOrNull(1))
                        ?: return CommandResult("Usa: eq enable on|off", isError = true)
                    ctx.eqRepository.setEnabled(on)
                    CommandResult("Ecualizador ${if (on) "activado" else "desactivado"}.")
                }
                else -> CommandResult("Subcomando EQ desconocido '${args[0]}'.", isError = true)
            }
        }
    }

    private class UiCommand : TerminalCommand {
        override val name = "ui"
        override val syntax = "ui <grid <2..4> | view <grid|list> | cover <small|medium|large> | density <compact|comfortable|spacious> | font <default|geometric|editorial|mono> | corners <sharp|rounded|pill> | anim <on|off> | player <modern|vinyl|minimal> | visualizer <on|off>>"
        override val description = "Personaliza el diseño, tipografía, densidad y estilo del reproductor."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("grid", "view", "cover", "density", "font", "corners", "anim", "player", "visualizer")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "grid" -> listOf("2", "3", "4")
                "view" -> listOf("grid", "list")
                "cover" -> listOf("small", "medium", "large")
                "density" -> listOf("compact", "comfortable", "spacious")
                "font" -> listOf("default", "geometric", "editorial", "mono")
                "corners" -> listOf("sharp", "rounded", "pill")
                "anim", "visualizer" -> listOf("on", "off")
                "player" -> listOf("modern", "vinyl", "minimal")
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.size < 2) return CommandResult("Uso: $syntax", isError = true)
            val sub = args[0].lowercase()
            val valStr = args[1].lowercase()
            return when (sub) {
                "grid" -> {
                    val cols = valStr.toIntOrNull()
                    if (cols == null || cols !in 2..4) {
                        return CommandResult("Columnas válidas para grid: 2, 3 o 4.", isError = true)
                    }
                    ctx.settingsRepository.setGridColumns(cols)
                    CommandResult("Vista cuadrícula configurada a $cols columnas.")
                }
                "view" -> {
                    val mode = when (valStr) {
                        "grid" -> ViewMode.GRID
                        "list" -> ViewMode.LIST
                        else -> return CommandResult("Usa 'grid' o 'list'.", isError = true)
                    }
                    ctx.settingsRepository.setViewMode(mode)
                    CommandResult("Modo de vista: ${mode.label}.")
                }
                "cover" -> {
                    val size = CoverSize.entries.find { it.key == valStr }
                        ?: return CommandResult("Tamaños válidos: small, medium, large.", isError = true)
                    ctx.settingsRepository.setCoverSize(size)
                    CommandResult("Tamaño de portadas: ${size.label}.")
                }
                "density" -> {
                    val density = UiDensity.entries.find { it.key == valStr }
                        ?: return CommandResult("Densidades válidas: compact, comfortable, spacious.", isError = true)
                    ctx.settingsRepository.setUiDensity(density)
                    CommandResult("Densidad de interfaz: ${density.label}.")
                }
                "font" -> {
                    val font = FontStyle.entries.find { it.key == valStr }
                        ?: return CommandResult("Tipografías válidas: default, geometric, editorial, mono.", isError = true)
                    ctx.settingsRepository.setFontStyle(font)
                    CommandResult("Tipografía: ${font.label}.")
                }
                "corners" -> {
                    val corners = CornerStyle.entries.find { it.key == valStr }
                        ?: return CommandResult("Formas válidas: sharp, rounded, pill.", isError = true)
                    ctx.settingsRepository.setCornerStyle(corners)
                    CommandResult("Forma de esquinas: ${corners.label}.")
                }
                "anim" -> {
                    val on = parseOnOff(valStr) ?: return CommandResult("Usa 'on' o 'off'.", isError = true)
                    ctx.settingsRepository.setAnimationsEnabled(on)
                    CommandResult("Animaciones ${if (on) "activadas" else "desactivadas"}.")
                }
                "player" -> {
                    val style = PlayerStyle.entries.find { it.key == valStr }
                        ?: return CommandResult("Estilos válidos: modern, vinyl, minimal.", isError = true)
                    ctx.settingsRepository.setPlayerStyle(style)
                    CommandResult("Estilo de reproductor: ${style.label}.")
                }
                "visualizer" -> {
                    val on = parseOnOff(valStr) ?: return CommandResult("Usa 'on' o 'off'.", isError = true)
                    ctx.settingsRepository.setShowVisualizer(on)
                    CommandResult("Visualizador ${if (on) "activado" else "desactivado"}.")
                }
                else -> CommandResult("Opción UI desconocida '$sub'.", isError = true)
            }
        }
    }

    private class TabsCommand : TerminalCommand {
        override val name = "tabs"
        override val syntax = "tabs <order songs,albums,singles,... | show <tab> | hide <tab>>"
        override val description = "Configura qué pestañas mostrar y su orden (songs, albums, artists, singles, folders, playlists, favorites)."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("order", "show", "hide")
            2 -> if (args[0].equals("order", true)) {
                listOf("songs,albums,artists,singles,folders,playlists,favorites", "songs,albums,singles")
            } else {
                LibraryTab.entries.map { it.key }
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.size < 2) return CommandResult("Uso: $syntax", isError = true)
            val current = ctx.settingsRepository.getCurrentSettings().visibleTabs
            return when (args[0].lowercase()) {
                "order" -> {
                    val keys = args.drop(1).joinToString(",").split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val parsed = keys.mapNotNull { LibraryTab.fromKey(it) }.distinct()
                    if (parsed.isEmpty()) {
                        return CommandResult("Pestañas válidas: ${LibraryTab.entries.joinToString { it.key }}", isError = true)
                    }
                    ctx.settingsRepository.setVisibleTabs(parsed)
                    CommandResult("Orden de pestañas actualizado: ${parsed.joinToString { it.label }}")
                }
                "show" -> {
                    val tab = LibraryTab.fromKey(args[1])
                        ?: return CommandResult("Pestaña desconocida '${args[1]}'.", isError = true)
                    val updated = (current + tab).distinct()
                    ctx.settingsRepository.setVisibleTabs(updated)
                    CommandResult("Pestaña '${tab.label}' visible.")
                }
                "hide" -> {
                    val tab = LibraryTab.fromKey(args[1])
                        ?: return CommandResult("Pestaña desconocida '${args[1]}'.", isError = true)
                    val updated = current.filter { it != tab }
                    if (updated.isEmpty()) {
                        return CommandResult("Debe permanecer al menos una pestaña visible.", isError = true)
                    }
                    ctx.settingsRepository.setVisibleTabs(updated)
                    CommandResult("Pestaña '${tab.label}' oculta.")
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class CrossfadeCommand : TerminalCommand {
        override val name = "crossfade"
        override val syntax = "crossfade <0..12>"
        override val description = "Define la duración del crossfade entre pistas en segundos."

        override fun autocomplete(args: List<String>) = listOf("0", "3", "5", "8")

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sec = args.firstOrNull()?.toIntOrNull()
                ?: return CommandResult("Indica los segundos (0 a 12). Ej: crossfade 5", isError = true)
            val clamped = sec.coerceIn(0, 12)
            ctx.settingsRepository.setCrossfadeSeconds(clamped)
            return CommandResult(if (clamped == 0) "Crossfade desactivado." else "Crossfade fijado en $clamped s.")
        }
    }

    private class GaplessCommand : TerminalCommand {
        override val name = "gapless"
        override val syntax = "gapless <on|off>"
        override val description = "Activa o desactiva la reproducción continua sin pausas."

        override fun autocomplete(args: List<String>) = listOf("on", "off")

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val on = parseOnOff(args.firstOrNull()) ?: return CommandResult("Usa: gapless on|off", isError = true)
            ctx.settingsRepository.setGaplessEnabled(on)
            return CommandResult("Gapless playback ${if (on) "activado" else "desactivado"}.")
        }
    }

    private class PlaybackCommand : TerminalCommand {
        override val name = "playback"
        override val syntax = "playback <shuffle <on|off> | repeat <off|all|one>>"
        override val description = "Controla modo aleatorio y repetición."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("shuffle", "repeat")
            2 -> if (args[0].equals("shuffle", true)) listOf("on", "off") else listOf("off", "all", "one")
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.size < 2) return CommandResult("Uso: $syntax", isError = true)
            return when (args[0].lowercase()) {
                "shuffle" -> {
                    val on = parseOnOff(args[1]) ?: return CommandResult("Usa on|off", isError = true)
                    ctx.playbackController.setShuffle(on)
                    CommandResult("Aleatorio ${if (on) "activado" else "desactivado"}.")
                }
                "repeat" -> {
                    val mode = when (args[1].lowercase()) {
                        "off" -> RepeatMode.OFF
                        "all" -> RepeatMode.ALL
                        "one" -> RepeatMode.ONE
                        else -> return CommandResult("Opciones: off, all, one.", isError = true)
                    }
                    ctx.playbackController.setRepeatMode(mode)
                    CommandResult("Repetición: ${mode.name}")
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class SimplePlayCommand(
        override val name: String,
        override val description: String,
        private val action: (CommandExecutionContext) -> String
    ) : TerminalCommand {
        override val syntax = name
        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            return CommandResult(action(ctx))
        }
    }

    private class ScanCommand : TerminalCommand {
        override val name = "scan"
        override val syntax = "scan"
        override val description = "Reescanea recursivamente todas las carpetas autorizadas."
        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val count = ctx.libraryRepository.rescanAll()
            return CommandResult("Escaneo completado: $count pistas indexadas.")
        }
    }

    private class StatsCommand : TerminalCommand {
        override val name = "stats"
        override val syntax = "stats"
        override val description = "Muestra estadísticas actuales de biblioteca, audio y tema."
        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val totalSongs = ctx.libraryRepository.observeSongCount().first()
            val folders = ctx.libraryRepository.observeFolders().first().size
            val settings = ctx.settingsRepository.getCurrentSettings()
            val eq = ctx.eqRepository.eqState.value
            val playback = ctx.playbackController.uiState.value
            val summary = buildString {
                appendLine("=== Estado de Zephyr ===")
                appendLine("Pistas en Room: $totalSongs | Carpetas SAF: $folders")
                appendLine("Tema: ${settings.themeMode.key} | Fuente: ${settings.fontStyle.key} | Grid: ${settings.gridColumns}")
                appendLine("EQ: ${if (eq.enabled) "ON" else "OFF"} | Preset: ${eq.presetName} | Bandas: ${eq.bandCount}")
                appendLine("Crossfade: ${settings.crossfadeSeconds}s | Script inicio: ${settings.startupScriptName}")
                playback.currentSong?.let {
                    appendLine("Reproduciendo: ${it.title} — ${it.artist} [${it.formatInfo().toDisplayBadge()}]")
                }
            }.trimEnd()
            return CommandResult(summary)
        }
    }

    private class ScriptCommand : TerminalCommand {
        override val name = "script"
        override val syntax = "script <list | run <archivo.zx> | startup <archivo.zx|none> | delete <archivo.zx>>"
        override val description = "Gestiona y ejecuta scripts .zx guardados."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "run", "startup", "delete")
            2 -> listOf("startup.zx", "none")
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty()) return CommandResult("Uso: $syntax", isError = true)
            return when (args[0].lowercase()) {
                "list" -> {
                    val scripts = ctx.scriptRepository.listScripts()
                    val startup = ctx.settingsRepository.getCurrentSettings().startupScriptName
                    if (scripts.isEmpty()) CommandResult("No hay scripts guardados.")
                    else CommandResult(
                        "Scripts disponibles:\n" + scripts.joinToString("\n") {
                            if (it == startup) "• $it (inicio automático)" else "• $it"
                        }
                    )
                }
                "run" -> {
                    val file = args.getOrNull(1) ?: return CommandResult("Indica el archivo .zx", isError = true)
                    val results = ctx.scriptRunner(file)
                    val errs = results.count { it.isError }
                    CommandResult("Script '$file' finalizado (${results.size} líneas, $errs errores).", isError = errs > 0)
                }
                "startup" -> {
                    val file = args.getOrNull(1) ?: return CommandResult("Indica archivo.zx o 'none'", isError = true)
                    ctx.settingsRepository.setStartupScriptName(file)
                    CommandResult("Script de inicio automático: $file")
                }
                "delete" -> {
                    val file = args.getOrNull(1) ?: return CommandResult("Indica el archivo .zx", isError = true)
                    val ok = ctx.scriptRepository.deleteScript(file)
                    if (ok) CommandResult("Script '$file' eliminado.") else CommandResult("No se pudo eliminar '$file'.", isError = true)
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class HistoryCommand : TerminalCommand {
        override val name = "history"
        override val syntax = "history"
        override val description = "Muestra el historial de comandos ejecutados."
        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val h = ctx.historyProvider()
            return if (h.isEmpty()) CommandResult("Historial vacío.")
            else CommandResult(h.mapIndexed { idx, s -> "${idx + 1}. $s" }.joinToString("\n"))
        }
    }

    private class ClearCommand : TerminalCommand {
        override val name = "clear"
        override val syntax = "clear"
        override val description = "Limpia la consola de la terminal."
        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult =
            CommandResult("", clearConsole = true)
    }

    private fun parseOnOff(raw: String?): Boolean? = when (raw?.lowercase()) {
        "on", "true", "1", "si", "sí" -> true
        "off", "false", "0", "no" -> false
        else -> null
    }
}
