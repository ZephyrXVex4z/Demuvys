package com.example.terminal

import com.example.experience.CapabilityIds
import com.example.model.AccentMode
import com.example.model.AdaptiveEqMode
import com.example.model.AdaptiveEqSpeed
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.DefaultEqPresets
import com.example.model.DefaultLyricsPresets
import com.example.model.EffectsLevel
import com.example.model.EqMode
import com.example.model.FontStyle
import com.example.model.GlassStyle
import com.example.model.LibraryTab
import com.example.model.LibraryToolbarAction
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsLineTransition
import com.example.model.LyricsPanelSize
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsWordEffect
import com.example.model.OnlineLyricsMode
import com.example.model.PlayerStyle
import com.example.model.RepeatMode
import com.example.model.SectionTransitionMode
import com.example.model.ThinkingOrbsMode
import com.example.model.UiDensity
import com.example.model.ViewMode
import com.example.ui.orbs.OrbState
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
        registry.register(LyricsCommand())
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
        LibraryTerminalCommands.registerAll(registry)
        AudioDeviceTerminalCommands.registerAll(registry)
        LabAndPersonalizationTerminalCommands.registerAll(registry)
        ExperimentalTerminalCommands.registerAll(registry)
        CavaAndScrobbleTerminalCommands.registerAll(registry)
        LastFmTerminalCommand.register(registry)
        IconsTerminalCommand.register(registry)
        FontTerminalCommand.register(registry)
        DjTerminalCommand.register(registry)
        RatingsTerminalCommand.register(registry)
        HiddenAndSongTerminalCommands.registerAll(registry)
        LicenseAndAboutCommands.registerAll(registry)
        registry.register(CastTerminalCommand())
        registry.register(SafeVolumeTerminalCommand())
        registry.register(UpdateTerminalCommand())
        registry.register(OrbCommand())
        TransitionTerminalCommands.registerAll(registry)
        AiTerminalCommand.register(registry)
        registry.register(MemoryTerminalCommand())
        registry.register(NavCommand())
        registry.register(ArtCacheTerminalCommand())
        registry.register(TextEncodingTerminalCommand())
        ArtistAndEpTerminalCommands.registerAll(registry)
    }

    private class HelpCommand : TerminalCommand {
        override val name = "help"
        override val syntax = "help [comando]"
        override val description = "Muestra la lista completa de comandos, lenguaje .zx o ayuda individual."

        override fun autocomplete(args: List<String>): List<String> =
            listOf(
                "ai", "about", "license", "update", "transition", "mix", "cast", "safevolume", "font", "dj", "icons", "lastfm", "rate", "rating", "ratings", "cava", "scrobble", "macro", "cmd", "logs", "plugin", "snapshot",
                "lab", "perf", "personalize", "audio", "device", "library", "song", "hidden", "find", "album",
                "artist", "playlist", "export", "backup", "restore", "theme", "accent",
                "eq", "lyrics", "ui", "orb", "memory", "tabs", "crossfade", "script", "scan", "text", "artists", "ep"
            )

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
                appendLine()
                appendLine("=== Terminal avanzada & Scripts .zx (Sandbox estricto) ===")
                appendLine("• Variables: set NOMBRE valor | NOMBRE=valor | vars | unset NOMBRE")
                appendLine("  Entorno: \$SONG_TITLE, \$SONG_ARTIST, \$SONG_FORMAT, \$ACTIVE_DEVICE, \$THEME, \$LUFS_INTEGRATED")
                appendLine("• Alias persistentes: alias corto=\"eq preset \\\"Rock\\\"\" | unalias corto | alias")
                appendLine("• Condicionales: if \$ACTIVE_DEVICE contains USB ... else ... endif")
                appendLine("• Funciones: fn modo_noche(brillo) ... endfn")
                append("• Utilidades .zx: echo <texto> | sleep <ms 0..3000> | return [valor]")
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
        override val syntax = "eq <preset \"Nombre\" | band <1..31> <dB> [freq] [q] | bands <10..31> | mode <basic|advanced> | preamp <dB> | bass <0..100> | virtualizer <0..100> | balance <-1..1> | limiter <on|off> | enable <on|off> | adaptive <on|off|intensity <0-100>|speed <slow|medium|fast>|mode <genre|analysis|both>|freeze <on|off>|status>>"
        override val description = "Controla el procesador DSP del ecualizador en 32-bit float y la capa adaptativa dinámica."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("preset", "band", "bands", "mode", "preamp", "bass", "virtualizer", "balance", "limiter", "enable", "adaptive")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "preset" -> DefaultEqPresets.builtInPresets.map { "\"${it.name}\"" }
                "mode" -> listOf("basic", "advanced")
                "limiter", "enable" -> listOf("on", "off")
                "bands" -> listOf("10", "15", "20", "31")
                "adaptive" -> listOf("on", "off", "intensity", "speed", "mode", "freeze", "status")
                else -> emptyList()
            }
            3 -> if (args[0].equals("adaptive", ignoreCase = true)) {
                when (args[1].lowercase()) {
                    "intensity" -> listOf("30", "60", "80", "100")
                    "speed" -> listOf("slow", "medium", "fast")
                    "mode" -> listOf("genre", "analysis", "both")
                    "freeze" -> listOf("on", "off")
                    else -> emptyList()
                }
            } else emptyList()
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
                "adaptive" -> handleAdaptive(args.drop(1), ctx)
                else -> CommandResult("Subcomando EQ desconocido '${args[0]}'.", isError = true)
            }
        }

        private suspend fun handleAdaptive(subArgs: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = subArgs.firstOrNull()?.lowercase() ?: "status"
            val valArg = subArgs.getOrNull(1)
            val toggle = parseOnOff(sub)
            if (toggle != null) {
                ctx.eqRepository.setAdaptiveEnabled(toggle)
                return CommandResult("EQ adaptativo ${if (toggle) "activado" else "desactivado"}.")
            }
            return when (sub) {
                "intensity", "intensidad" -> {
                    val pct = valArg?.toIntOrNull()
                        ?: return CommandResult("Indica intensidad 0..100. Ej: eq adaptive intensity 60", isError = true)
                    val clamped = pct.coerceIn(0, 100)
                    ctx.eqRepository.setAdaptiveIntensity(clamped)
                    CommandResult("Intensidad del EQ adaptativo: $clamped%.")
                }
                "speed", "velocidad" -> {
                    val spd = AdaptiveEqSpeed.fromKey(valArg)
                        ?: return CommandResult("Velocidad inválida. Usa: slow, medium o fast.", isError = true)
                    ctx.eqRepository.setAdaptiveSpeed(spd)
                    CommandResult("Velocidad del EQ adaptativo: ${spd.label} (${spd.key}).")
                }
                "mode", "modo" -> {
                    val mode = AdaptiveEqMode.fromKey(valArg)
                        ?: return CommandResult("Modo inválido. Usa: genre, analysis o both.", isError = true)
                    ctx.eqRepository.setAdaptiveMode(mode)
                    CommandResult("Modo del EQ adaptativo: ${mode.label} (${mode.key}).")
                }
                "freeze", "congelar" -> {
                    val on = parseOnOff(valArg)
                        ?: return CommandResult("Usa: eq adaptive freeze on|off", isError = true)
                    ctx.eqRepository.setAdaptiveFrozen(on)
                    CommandResult("Corrección adaptativa ${if (on) "congelada" else "liberada"}.")
                }
                "status", "info" -> {
                    val a = ctx.eqRepository.eqState.value.adaptive
                    val diag = ctx.eqRepository.liveDiagnostics.value
                    val bandsStr = diag.adaptiveBandOffsetsDb.joinToString(", ") { String.format("%+.1f dB", it) }
                    CommandResult(
                        "EQ Adaptativo: ${if (a.enabled) "ON" else "OFF"} | Modo=${a.mode.label} | Intensidad=${a.intensityPercent}% | Velocidad=${a.speed.label} | Congelado=${if (a.frozen) "Sí" else "No"} | Perfil=${diag.adaptiveProfileName} | Bandas=[$bandsStr] | Comp=${String.format("%+.2f", diag.adaptiveCompensationDb)} dB"
                    )
                }
                else -> CommandResult(
                    "Uso: eq adaptive <on|off | intensity <0-100> | speed <slow|medium|fast> | mode <genre|analysis|both> | freeze <on|off> | status>",
                    isError = true
                )
            }
        }
    }

    private class LyricsCommand : TerminalCommand {
        override val name = "lyrics"
        override val syntax =
            "lyrics <panel <half|large|full> | size <14..40> | font <app|default|geometric|editorial|mono> | weight <normal|bold> | align <left|center|right> | spacing <2..28> | color <#RRGGBB|accent|album> | wordcolor <#RRGGBB|auto> | sungcolor <#RRGGBB|auto> | gradient <on|off|#RRGGBB> | inactive <#RRGGBB|auto> | past <#RRGGBB|auto> | opacity <0.15..1.0> | blur <0..12> | scale <1.0..1.4> | anim <none|smooth|spring> | transition <fade|blur|slide|zoom|apple> | karaoke <on|off> | wordeffect <fill|glow|aura|lift|scale|vibration|wave> | wordintensity <0.0..1.0> | wordduration <120..800> | wordoffset <-300..300|reset> | translated <on|off> | online <on|off|manual|auto-search|auto-upgrade|prefer-local|wifi <on|off>|upgrade|status> | providers <list|enable <id>|disable <id>|priority <id> <num|up|down>> | bg <blur|gradient|solid|amoled> | bgcolor <#RRGGBB> | offset <ms|add <ms>|reset> | latency [bt|speaker|wired|usb] <ms|reset> | autoscroll <on|off> | smooth <on|off> | scroll <slow|normal|fast> | stagger <on|off> | tap <on|off> | keepon <on|off> | preset <\"Nombre\"|save \"Nombre\"|delete \"Nombre\"|list> | reset>"
        override val description = "Personaliza en vivo letras palabra por palabra, compensación de latencia por salida, adelanto de palabras, tamaño del panel, modos online, proveedores, reloj 60fps, colores y presets."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf(
                "panel", "size", "align", "color", "wordcolor", "sungcolor", "gradient", "blur",
                "offset", "wordoffset", "latency", "preset", "autoscroll", "smooth", "scroll", "stagger", "font", "weight",
                "spacing", "inactive", "past", "opacity", "scale", "anim", "transition", "karaoke",
                "wordeffect", "wordintensity", "wordduration", "translated", "online", "providers", "bg",
                "bgcolor", "tap", "keepon", "reset"
            ).filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "panel" -> listOf("half", "large", "full")
                "size" -> listOf("18", "22", "25", "28")
                "font" -> LyricsFontOption.entries.map { it.key }
                "weight" -> listOf("normal", "bold")
                "align" -> listOf("left", "center", "right")
                "spacing" -> listOf("8", "12", "16", "20")
                "color" -> listOf("#FF4081", "#00E5FF", "accent", "album")
                "wordcolor", "sungcolor", "inactive", "past" -> listOf("auto", "#FFFFFF", "#FF4081", "#00E5FF")
                "gradient" -> listOf("on", "off", "#7C4DFF", "#FF4081")
                "opacity" -> listOf("0.35", "0.50", "0.80")
                "blur" -> listOf("0", "2", "4", "8")
                "scale" -> listOf("1.0", "1.1", "1.2", "1.3")
                "anim" -> listOf("none", "smooth", "spring")
                "transition" -> LyricsLineTransition.entries.map { it.key }
                "wordeffect" -> LyricsWordEffect.entries.map { it.key }
                "wordintensity" -> listOf("0.4", "0.7", "1.0")
                "wordduration" -> listOf("180", "260", "400")
                "online" -> listOf("on", "off", "manual", "auto-search", "auto-upgrade", "prefer-local", "wifi", "upgrade", "status")
                "providers" -> listOf("list", "enable", "disable", "priority")
                "karaoke", "wordhighlight", "translated", "autoscroll", "smooth", "stagger", "tap", "keepon" ->
                    listOf("on", "off")
                "scroll" -> LyricsScrollSpeed.entries.map { it.key }
                "bg" -> listOf("blur", "gradient", "solid", "amoled")
                "bgcolor" -> listOf("#111622", "#0F172A", "#1E1B4B")
                "offset" -> listOf("+300", "-300", "0", "add", "reset")
                "wordoffset" -> listOf("-150", "-50", "0", "+50", "+150", "reset")
                "latency" -> listOf("bt", "speaker", "wired", "usb", "0", "120", "200", "reset")
                "preset" -> DefaultLyricsPresets.builtInPresets.map { "\"${it.name}\"" } + listOf("save", "delete", "list")
                else -> emptyList()
            }
            3 -> when {
                args[0].equals("online", ignoreCase = true) && args[1].equals("wifi", ignoreCase = true) ->
                    listOf("on", "off")
                args[0].equals("providers", ignoreCase = true) &&
                    args[1].lowercase() in setOf("enable", "disable", "priority") ->
                    listOf("lrclib")
                args[0].equals("latency", ignoreCase = true) &&
                    com.example.model.AudioOutputDeviceType.fromKey(args[1]) != null ->
                    listOf("0", "120", "180", "220", "reset")
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty()) return CommandResult("Uso: $syntax", isError = true)
            val sub = args[0].lowercase()
            val arg1 = args.getOrNull(1)

            return when (sub) {
                "panel" -> {
                    val panel = arg1?.let { LyricsPanelSize.fromKey(it) }
                        ?: return CommandResult("Tamaños válidos de panel: half, large, full.", isError = true)
                    ctx.settingsRepository.setLyricsPanelSize(panel)
                    CommandResult("Tamaño del panel de letras: ${panel.label}.")
                }
                "size" -> {
                    val sz = arg1?.toFloatOrNull()
                        ?: return CommandResult("Indica tamaño de fuente entre 14 y 40. Ej: lyrics size 24", isError = true)
                    val clamped = sz.coerceIn(14f, 40f)
                    ctx.settingsRepository.setLyricsFontSize(clamped)
                    CommandResult("Tamaño de letras fijado en ${clamped.toInt()} sp.")
                }
                "font" -> {
                    val key = arg1?.lowercase() ?: return CommandResult("Opciones: app, default, geometric, editorial, mono.", isError = true)
                    val option = LyricsFontOption.entries.find { it.key == key }
                        ?: return CommandResult("Tipografía inválida '$arg1'. Opciones: app, default, geometric, editorial, mono.", isError = true)
                    ctx.settingsRepository.setLyricsFontOption(option)
                    CommandResult("Tipografía de letras: ${option.label}.")
                }
                "weight" -> {
                    val w = when (arg1?.lowercase()) {
                        "normal" -> LyricsFontWeight.NORMAL
                        "bold", "negrita" -> LyricsFontWeight.BOLD
                        else -> return CommandResult("Peso inválido. Usa 'normal' o 'bold'.", isError = true)
                    }
                    ctx.settingsRepository.setLyricsFontWeight(w)
                    CommandResult("Peso de fuente en letras: ${w.label}.")
                }
                "align" -> {
                    val align = arg1?.let { LyricsAlignment.fromKey(it) }
                        ?: return CommandResult("Alineación inválida. Usa: left, center o right.", isError = true)
                    ctx.settingsRepository.setLyricsAlignment(align)
                    CommandResult("Alineación de letras: ${align.label}.")
                }
                "spacing" -> {
                    val sp = arg1?.toIntOrNull()
                        ?: return CommandResult("Indica espaciado en dp (2..28). Ej: lyrics spacing 12", isError = true)
                    val clamped = sp.coerceIn(2, 28)
                    ctx.settingsRepository.setLyricsLineSpacing(clamped)
                    CommandResult("Espaciado entre líneas fijado en $clamped dp.")
                }
                "color" -> {
                    val valStr = arg1?.lowercase()
                        ?: return CommandResult("Usa: lyrics color <#RRGGBB|accent|album>", isError = true)
                    when (valStr) {
                        "accent", "acento" -> {
                            ctx.settingsRepository.setLyricsColorSource(LyricsColorSource.ACCENT)
                            CommandResult("Color de línea actual: Color de acento.")
                        }
                        "album", "portada" -> {
                            ctx.settingsRepository.setLyricsColorSource(LyricsColorSource.ALBUM)
                            CommandResult("Color de línea actual: Extraído de la portada.")
                        }
                        else -> {
                            if (!isValidHexColor(valStr)) {
                                return CommandResult("Color HEX inválido '$arg1'. Ej: lyrics color #FF4081", isError = true)
                            }
                            val formatted = normalizeHex(valStr)
                            ctx.settingsRepository.setLyricsActiveColorHex(formatted)
                            CommandResult("Color de línea actual actualizado a $formatted.")
                        }
                    }
                }
                "inactive" -> {
                    val valStr = arg1?.lowercase()
                        ?: return CommandResult("Usa: lyrics inactive <#RRGGBB|auto>", isError = true)
                    if (valStr == "auto") {
                        ctx.settingsRepository.setLyricsInactiveColorHex("auto")
                        CommandResult("Color de líneas inactivas: Automático.")
                    } else if (isValidHexColor(valStr)) {
                        val formatted = normalizeHex(valStr)
                        ctx.settingsRepository.setLyricsInactiveColorHex(formatted)
                        CommandResult("Color de líneas inactivas actualizado a $formatted.")
                    } else {
                        CommandResult("Usa formato #RRGGBB o 'auto'.", isError = true)
                    }
                }
                "past" -> {
                    val valStr = arg1?.lowercase()
                        ?: return CommandResult("Usa: lyrics past <#RRGGBB|auto>", isError = true)
                    if (valStr == "auto") {
                        ctx.settingsRepository.setLyricsPastColorHex("auto")
                        CommandResult("Color de líneas pasadas: Automático.")
                    } else if (isValidHexColor(valStr)) {
                        val formatted = normalizeHex(valStr)
                        ctx.settingsRepository.setLyricsPastColorHex(formatted)
                        CommandResult("Color de líneas pasadas actualizado a $formatted.")
                    } else {
                        CommandResult("Usa formato #RRGGBB o 'auto'.", isError = true)
                    }
                }
                "opacity" -> {
                    val raw = arg1?.toFloatOrNull()
                        ?: return CommandResult("Indica opacidad entre 0.15 y 1.0 (o 15..100).", isError = true)
                    val normalized = if (raw > 1f) (raw / 100f) else raw
                    val clamped = normalized.coerceIn(0.15f, 1.0f)
                    ctx.settingsRepository.setLyricsInactiveOpacity(clamped)
                    CommandResult("Opacidad de líneas inactivas: ${(clamped * 100).toInt()}%.")
                }
                "blur" -> {
                    val blur = arg1?.toFloatOrNull()
                        ?: return CommandResult("Indica desenfoque en dp (0..12). Ej: lyrics blur 4", isError = true)
                    val clamped = blur.coerceIn(0f, 12f)
                    ctx.settingsRepository.setLyricsInactiveBlur(clamped)
                    CommandResult("Desenfoque de líneas no activas fijado en ${clamped.toInt()} dp.")
                }
                "scale" -> {
                    val sc = arg1?.toFloatOrNull()
                        ?: return CommandResult("Indica escala entre 1.0 y 1.4. Ej: lyrics scale 1.15", isError = true)
                    val clamped = sc.coerceIn(1.0f, 1.4f)
                    ctx.settingsRepository.setLyricsActiveScale(clamped)
                    CommandResult("Escala de línea activa: ${String.format("%.2f", clamped)}x.")
                }
                "anim" -> {
                    val anim = arg1?.let { LyricsAnimationType.fromKey(it) }
                        ?: return CommandResult("Animaciones válidas: none, smooth, spring.", isError = true)
                    ctx.settingsRepository.setLyricsAnimationType(anim)
                    CommandResult("Animación de transición: ${anim.label}.")
                }
                "transition" -> {
                    val tr = arg1?.let { LyricsLineTransition.fromKey(it) }
                        ?: return CommandResult("Transiciones válidas: fade, blur, slide, zoom, apple.", isError = true)
                    ctx.settingsRepository.setLyricsLineTransition(tr)
                    CommandResult("Transición de línea: ${tr.label}.")
                }
                "wordcolor" -> {
                    val valStr = arg1?.lowercase()
                        ?: return CommandResult("Usa: lyrics wordcolor <#RRGGBB|auto>", isError = true)
                    if (valStr == "auto") {
                        ctx.settingsRepository.setLyricsActiveWordColorHex("auto")
                        CommandResult("Color de palabra activa: Automático.")
                    } else if (isValidHexColor(valStr)) {
                        val formatted = normalizeHex(valStr)
                        ctx.settingsRepository.setLyricsActiveWordColorHex(formatted)
                        CommandResult("Color de palabra activa actualizado a $formatted.")
                    } else {
                        CommandResult("Usa formato #RRGGBB o 'auto'.", isError = true)
                    }
                }
                "sungcolor" -> {
                    val valStr = arg1?.lowercase()
                        ?: return CommandResult("Usa: lyrics sungcolor <#RRGGBB|auto>", isError = true)
                    if (valStr == "auto") {
                        ctx.settingsRepository.setLyricsSungWordColorHex("auto")
                        CommandResult("Color de palabras ya cantadas: Automático.")
                    } else if (isValidHexColor(valStr)) {
                        val formatted = normalizeHex(valStr)
                        ctx.settingsRepository.setLyricsSungWordColorHex(formatted)
                        CommandResult("Color de palabras ya cantadas actualizado a $formatted.")
                    } else {
                        CommandResult("Usa formato #RRGGBB o 'auto'.", isError = true)
                    }
                }
                "gradient" -> {
                    val valStr = arg1?.lowercase()
                        ?: return CommandResult("Usa: lyrics gradient <on|off|#RRGGBB>", isError = true)
                    val toggle = parseOnOff(valStr)
                    if (toggle != null) {
                        ctx.settingsRepository.setLyricsGradientEnabled(toggle)
                        CommandResult("Degradado de letras ${if (toggle) "activado" else "desactivado"}.")
                    } else if (isValidHexColor(valStr)) {
                        val formatted = normalizeHex(valStr)
                        ctx.settingsRepository.setLyricsGradientEnabled(true)
                        ctx.settingsRepository.setLyricsSecondaryGradientHex(formatted)
                        CommandResult("Color secundario de degradado fijado en $formatted.")
                    } else {
                        CommandResult("Usa 'on', 'off' o un color HEX #RRGGBB.", isError = true)
                    }
                }
                "wordeffect" -> {
                    val fx = arg1?.let { LyricsWordEffect.fromKey(it) }
                        ?: return CommandResult("Efectos válidos: fill, glow, aura, lift, scale, vibration, wave.", isError = true)
                    ctx.settingsRepository.setLyricsWordEffect(fx)
                    CommandResult("Efecto de palabra activa: ${fx.label}.")
                }
                "wordintensity" -> {
                    val raw = arg1?.toFloatOrNull()
                        ?: return CommandResult("Indica intensidad entre 0.0 y 1.0 (o 0..100).", isError = true)
                    val normalized = if (raw > 1f) (raw / 100f) else raw
                    val clamped = normalized.coerceIn(0f, 1f)
                    ctx.settingsRepository.setLyricsWordEffectIntensity(clamped)
                    CommandResult("Intensidad del efecto de palabra: ${(clamped * 100).toInt()}%.")
                }
                "wordduration" -> {
                    val ms = arg1?.toIntOrNull()
                        ?: return CommandResult("Indica duración en ms (120..800).", isError = true)
                    val clamped = ms.coerceIn(120, 800)
                    ctx.settingsRepository.setLyricsWordEffectDurationMs(clamped)
                    CommandResult("Duración de efecto por palabra: $clamped ms.")
                }
                "wordoffset" -> {
                    if (arg1.isNullOrBlank()) {
                        val current = ctx.settingsRepository.getCurrentSettings().lyrics.wordOffsetMs
                        return CommandResult("Adelanto de palabras actual: ${formatSignedMs(current.toLong())} (-300..+300 ms).")
                    }
                    if (arg1.equals("reset", ignoreCase = true)) {
                        ctx.settingsRepository.setLyricsWordOffsetMs(0)
                        return CommandResult("Adelanto de palabras restablecido a 0 ms.")
                    }
                    val ms = arg1.toIntOrNull()
                        ?: return CommandResult(
                            "Indica milisegundos (-300..+300) o 'reset'. Ej: lyrics wordoffset +80",
                            isError = true
                        )
                    val clamped = ms.coerceIn(-300, 300)
                    ctx.settingsRepository.setLyricsWordOffsetMs(clamped)
                    CommandResult("Adelanto de palabras fijado en ${formatSignedMs(clamped.toLong())}.")
                }
                "translated" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Usa: lyrics translated on|off", isError = true)
                    ctx.settingsRepository.setLyricsShowTranslated(on)
                    CommandResult("Línea traducida/romanizada ${if (on) "activada" else "desactivada"}.")
                }
                "online" -> {
                    if (arg1.isNullOrBlank() || arg1.equals("status", ignoreCase = true)) {
                        val s = ctx.settingsRepository.getCurrentSettings()
                        val autoCap = ctx.capabilityManager?.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO) ?: true
                        return CommandResult(
                            "Letras online: ${if (s.onlineLyricsSearchEnabled) "ON" else "OFF"} | " +
                                "Modo=${s.onlineLyricsMode.label} (${s.onlineLyricsMode.key}) | " +
                                "Solo Wi-Fi=${if (s.onlineLyricsWifiOnly) "Sí" else "No"} | " +
                                "Auto/Mejora=${if (autoCap) "Disponible" else "Requiere modo Avanzado"}"
                        )
                    }
                    when (arg1.lowercase()) {
                        "wifi" -> {
                            val on = parseOnOff(args.getOrNull(2))
                                ?: return CommandResult("Usa: lyrics online wifi on|off", isError = true)
                            ctx.settingsRepository.setOnlineLyricsWifiOnly(on)
                            CommandResult("Letras online solo por Wi-Fi: ${if (on) "ACTIVADO" else "DESACTIVADO"}.")
                        }
                        "upgrade" -> {
                            val repo = ctx.onlineLyricsRepository
                                ?: return CommandResult("Servicio de letras online no disponible.", isError = true)
                            val capOk = ctx.capabilityManager?.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO) ?: true
                            if (!capOk) {
                                return CommandResult("La auto-mejora masiva requiere el modo Avanzado o Experimental.", isError = true)
                            }
                            if (!ctx.settingsRepository.getCurrentSettings().onlineLyricsSearchEnabled) {
                                return CommandResult("Activa primero letras online ('lyrics online on').", isError = true)
                            }
                            val allSongs = ctx.libraryRepository.getAllSongsSnapshot()
                            repo.startBulkUpgrade(allSongs)
                            CommandResult("Mejora masiva de letras iniciada sobre ${allSongs.size} canciones.")
                        }
                        else -> {
                            val toggle = parseOnOff(arg1)
                            if (toggle != null) {
                                ctx.settingsRepository.setOnlineLyricsSearchEnabled(toggle)
                                CommandResult("Búsqueda opcional de letras en internet (LRCLIB): ${if (toggle) "ACTIVADA" else "DESACTIVADA"}.")
                            } else {
                                val mode = OnlineLyricsMode.fromKey(arg1)
                                    ?: return CommandResult(
                                        "Usa: lyrics online <on|off|manual|auto-search|auto-upgrade|prefer-local|wifi on|off|upgrade|status>",
                                        isError = true
                                    )
                                if (mode.allowsBackgroundAuto) {
                                    val capOk = ctx.capabilityManager?.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO) ?: true
                                    if (!capOk) {
                                        return CommandResult(
                                            "El modo '${mode.label}' requiere activar el modo Avanzado o Experimental.",
                                            isError = true
                                        )
                                    }
                                    ctx.settingsRepository.setOnlineLyricsSearchEnabled(true)
                                }
                                ctx.settingsRepository.setOnlineLyricsMode(mode)
                                CommandResult("Modo de letras online fijado en ${mode.label} (${mode.key}).")
                            }
                        }
                    }
                }
                "providers" -> {
                    val repo = ctx.onlineLyricsRepository
                    val s = ctx.settingsRepository.getCurrentSettings()
                    val configured = repo?.getConfiguredProvidersUiState(s.lyricsProviderPrefs)
                        ?: s.lyricsProviderPrefs.map {
                            com.example.data.repository.LyricsProviderConfigUiState(
                                id = it.id,
                                displayName = it.id.uppercase(),
                                description = "",
                                supportedFormatsLabel = "LRC / Texto",
                                enabled = it.enabled,
                                priority = it.priority,
                                isBuiltInOfficial = true
                            )
                        }
                    val action = arg1?.lowercase() ?: "list"
                    when (action) {
                        "list" -> {
                            if (configured.isEmpty()) {
                                return CommandResult("No hay proveedores de letras registrados.")
                            }
                            val lines = configured.mapIndexed { idx, p ->
                                val status = if (p.enabled) "ON" else "OFF"
                                "${idx + 1}. [${p.id}] ${p.displayName} • $status • Prioridad=${p.priority} (${p.supportedFormatsLabel})"
                            }
                            CommandResult("Proveedores de letras (ranking estricto Palabra > Línea > Texto):\n" + lines.joinToString("\n"))
                        }
                        "enable", "disable" -> {
                            val targetId = args.getOrNull(2)?.trim()?.lowercase()
                                ?: return CommandResult("Usa: lyrics providers $action <id>", isError = true)
                            val target = configured.find { it.id.equals(targetId, ignoreCase = true) }
                                ?: return CommandResult("Proveedor '$targetId' no encontrado. Usa 'lyrics providers list'.", isError = true)
                            val enable = (action == "enable")
                            ctx.settingsRepository.setLyricsProviderEnabled(target.id, enable, defaultPriority = target.priority)
                            CommandResult("Proveedor '${target.displayName}' (${target.id}) ${if (enable) "ACTIVADO" else "DESACTIVADO"}.")
                        }
                        "priority" -> {
                            val targetId = args.getOrNull(2)?.trim()?.lowercase()
                                ?: return CommandResult("Usa: lyrics providers priority <id> <número|up|down>", isError = true)
                            val target = configured.find { it.id.equals(targetId, ignoreCase = true) }
                                ?: return CommandResult("Proveedor '$targetId' no encontrado. Usa 'lyrics providers list'.", isError = true)
                            val valueArg = args.getOrNull(3)?.trim()?.lowercase()
                                ?: return CommandResult("Indica prioridad numérica, 'up' o 'down'. Ej: lyrics providers priority ${target.id} 120", isError = true)
                            val nextPriority = when (valueArg) {
                                "up", "+" -> (target.priority + 10).coerceAtMost(9999)
                                "down", "-" -> (target.priority - 10).coerceAtLeast(-999)
                                else -> valueArg.toIntOrNull()?.coerceIn(-999, 9999)
                                    ?: return CommandResult("Prioridad inválida '$valueArg'. Usa un entero, 'up' o 'down'.", isError = true)
                            }
                            ctx.settingsRepository.setLyricsProviderPriority(target.id, nextPriority, defaultEnabled = target.enabled)
                            CommandResult("Prioridad de '${target.displayName}' (${target.id}) fijada en $nextPriority.")
                        }
                        else -> CommandResult(
                            "Usa: lyrics providers <list|enable <id>|disable <id>|priority <id> <número|up|down>>",
                            isError = true
                        )
                    }
                }
                "karaoke", "wordhighlight" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Usa: lyrics karaoke on|off", isError = true)
                    ctx.settingsRepository.setLyricsWordByWordHighlight(on)
                    CommandResult("Resaltado palabra por palabra ${if (on) "activado" else "desactivado"}.")
                }
                "bg" -> {
                    val bg = arg1?.let { LyricsBackgroundMode.fromKey(it) }
                        ?: return CommandResult("Fondos válidos: blur, gradient, solid, amoled.", isError = true)
                    ctx.settingsRepository.setLyricsBackgroundMode(bg)
                    CommandResult("Fondo de letras: ${bg.label}.")
                }
                "bgcolor" -> {
                    val valStr = arg1?.lowercase() ?: return CommandResult("Usa: lyrics bgcolor #RRGGBB", isError = true)
                    if (!isValidHexColor(valStr)) {
                        return CommandResult("Color HEX inválido '$arg1'. Ej: lyrics bgcolor #111622", isError = true)
                    }
                    val formatted = normalizeHex(valStr)
                    ctx.settingsRepository.setLyricsSolidBackgroundHex(formatted)
                    CommandResult("Fondo sólido de letras actualizado a $formatted.")
                }
                "offset" -> {
                    val song = ctx.playbackController.uiState.value.currentSong
                        ?: return CommandResult("No hay ninguna canción en reproducción para guardar el offset.", isError = true)
                    if (arg1.isNullOrBlank()) {
                        val current = ctx.settingsRepository.getCurrentSettings().lyricsSongOffsets[song.uri] ?: 0L
                        return CommandResult("Offset actual de '${song.title}': ${formatSignedMs(current)}.")
                    }
                    when (arg1.lowercase()) {
                        "reset" -> {
                            ctx.settingsRepository.setSongLyricsOffset(song.uri, 0L)
                            CommandResult("Sincronización de '${song.title}' restablecida a 0 ms.")
                        }
                        "add" -> {
                            val delta = args.getOrNull(2)?.toLongOrNull()
                                ?: return CommandResult("Indica delta en ms. Ej: lyrics offset add +100", isError = true)
                            val updated = ctx.settingsRepository.adjustSongLyricsOffset(song.uri, delta)
                            CommandResult("Sincronización de '${song.title}': ${formatSignedMs(updated)}.")
                        }
                        else -> {
                            val ms = arg1.toLongOrNull()
                                ?: return CommandResult("Offset inválido '$arg1'. Ej: lyrics offset +300 o lyrics offset -250", isError = true)
                            val clamped = ms.coerceIn(-30_000L, 30_000L)
                            ctx.settingsRepository.setSongLyricsOffset(song.uri, clamped)
                            CommandResult("Sincronización de '${song.title}' fijada en ${formatSignedMs(clamped)}.")
                        }
                    }
                }
                "latency" -> {
                    val activeType = ctx.audioDeviceMonitor.activeDevice.value?.deviceType
                        ?: com.example.model.AudioOutputDeviceType.SPEAKER
                    val currentSettings = ctx.settingsRepository.getCurrentSettings()
                    if (arg1.isNullOrBlank() || arg1.equals("status", ignoreCase = true)) {
                        val lines = com.example.model.AudioOutputDeviceType.entries.joinToString("\n") { dt ->
                            val activeTag = if (dt == activeType) " [Activo]" else ""
                            "• ${dt.label} (${dt.key})$activeTag: ${formatSignedMs(currentSettings.lyricsLatencyFor(dt))}"
                        }
                        return CommandResult("Compensación de latencia de letras (-300..+500 ms):\n$lines")
                    }
                    if (arg1.equals("reset", ignoreCase = true)) {
                        ctx.settingsRepository.resetLyricsOutputLatency(null)
                        return CommandResult("Latencia de letras restablecida a 0 ms en todas las salidas.")
                    }
                    val targetDevice = com.example.model.AudioOutputDeviceType.fromKey(arg1)
                    if (targetDevice != null) {
                        val valueArg = args.getOrNull(2)
                        if (valueArg.isNullOrBlank()) {
                            return CommandResult(
                                "Latencia para ${targetDevice.label}: ${formatSignedMs(currentSettings.lyricsLatencyFor(targetDevice))}."
                            )
                        }
                        if (valueArg.equals("reset", ignoreCase = true)) {
                            ctx.settingsRepository.resetLyricsOutputLatency(targetDevice)
                            return CommandResult("Latencia para ${targetDevice.label} restablecida a 0 ms.")
                        }
                        val ms = valueArg.toLongOrNull()
                            ?: return CommandResult(
                                "Indica milisegundos (-300..+500) o 'reset'. Ej: lyrics latency bt +180",
                                isError = true
                            )
                        val clamped = com.example.model.LyricsOutputLatencyCodec.clamp(ms)
                        ctx.settingsRepository.setLyricsOutputLatency(targetDevice, clamped)
                        CommandResult("Latencia para ${targetDevice.label} fijada en ${formatSignedMs(clamped)}.")
                    } else {
                        val ms = arg1.toLongOrNull()
                            ?: return CommandResult(
                                "Uso: lyrics latency [bt|speaker|wired|usb] <ms|reset>",
                                isError = true
                            )
                        val clamped = com.example.model.LyricsOutputLatencyCodec.clamp(ms)
                        ctx.settingsRepository.setLyricsOutputLatency(activeType, clamped)
                        CommandResult("Latencia de salida activa (${activeType.label}) fijada en ${formatSignedMs(clamped)}.")
                    }
                }
                "autoscroll" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Usa: lyrics autoscroll on|off", isError = true)
                    ctx.settingsRepository.setLyricsAutoScroll(on)
                    CommandResult("Desplazamiento automático de letras ${if (on) "activado" else "desactivado"}.")
                }
                "smooth" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Usa: lyrics smooth on|off", isError = true)
                    ctx.settingsRepository.setLyricsSmoothClockEnabled(on)
                    CommandResult("Reloj suave 60 FPS para letras ${if (on) "activado" else "desactivado"}.")
                }
                "scroll" -> {
                    val speed = arg1?.let { LyricsScrollSpeed.fromKey(it) }
                        ?: return CommandResult("Velocidades válidas: slow, normal, fast.", isError = true)
                    ctx.settingsRepository.setLyricsScrollSpeed(speed)
                    CommandResult("Velocidad de desplazamiento de letras: ${speed.label} (${speed.durationMs} ms).")
                }
                "stagger" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Usa: lyrics stagger on|off", isError = true)
                    ctx.settingsRepository.setLyricsStaggerEnabled(on)
                    CommandResult("Cascada escalonada en líneas ${if (on) "activada" else "desactivada"}.")
                }
                "tap" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Usa: lyrics tap on|off", isError = true)
                    ctx.settingsRepository.setLyricsTapToSeek(on)
                    CommandResult("Tocar línea para saltar ${if (on) "activado" else "desactivado"}.")
                }
                "keepon" -> {
                    val on = parseOnOff(arg1) ?: return CommandResult("Usa: lyrics keepon on|off", isError = true)
                    ctx.settingsRepository.setLyricsKeepScreenOn(on)
                    CommandResult("Mantener pantalla encendida en letras ${if (on) "activado" else "desactivado"}.")
                }
                "preset" -> {
                    if (arg1.isNullOrBlank()) {
                        return CommandResult("Uso: lyrics preset <\"Nombre\" | save \"Nombre\" | delete \"Nombre\" | list>", isError = true)
                    }
                    when (arg1.lowercase()) {
                        "list" -> {
                            val custom = ctx.settingsRepository.getCurrentSettings().customLyricsPresets
                            val names = buildList {
                                DefaultLyricsPresets.builtInPresets.forEach { add("• ${it.name} (integrado)") }
                                custom.forEach { add("• ${it.name} (propio)") }
                            }
                            CommandResult("Presets de letras disponibles:\n" + names.joinToString("\n"))
                        }
                        "save" -> {
                            val name = args.drop(2).joinToString(" ").trim()
                            if (name.isEmpty()) return CommandResult("Indica el nombre del nuevo preset.", isError = true)
                            val saved = ctx.settingsRepository.saveCustomLyricsPreset(name)
                                ?: return CommandResult("No se pudo guardar '$name' (no uses nombres integrados).", isError = true)
                            CommandResult("Preset de letras '${saved.name}' guardado.")
                        }
                        "delete" -> {
                            val name = args.drop(2).joinToString(" ").trim()
                            if (name.isEmpty()) return CommandResult("Indica el nombre del preset a eliminar.", isError = true)
                            val ok = ctx.settingsRepository.deleteCustomLyricsPreset(name)
                            if (ok) CommandResult("Preset '$name' eliminado.")
                            else CommandResult("No se encontró el preset personalizado '$name'.", isError = true)
                        }
                        else -> {
                            val name = args.drop(1).joinToString(" ").trim()
                            val applied = ctx.settingsRepository.applyLyricsPresetByName(name)
                                ?: return CommandResult("Preset de letras '$name' no encontrado.", isError = true)
                            CommandResult("Preset de letras '${applied.name}' aplicado.")
                        }
                    }
                }
                "reset" -> {
                    ctx.settingsRepository.resetLyricsSettings()
                    CommandResult("Personalización de letras restablecida a los valores predeterminados.")
                }
                else -> CommandResult("Subcomando lyrics desconocido '$sub'. Escribe 'help lyrics'.", isError = true)
            }
        }
    }

    private class UiCommand : TerminalCommand {
        override val name = "ui"
        override val syntax = "ui <grid <2..4> | view <grid|list> | cover <small|medium|large> | detail <cover <large|compact>|badges <on|off>> | density <compact|comfortable|spacious> | font <default|geometric|editorial|mono> | corners <sharp|rounded|pill> | glass <off|subtle|normal|strong> | anim <normal|reduced|off> | effects <max|balanced|min|off> | haptics <on|off> | player <modern|vinyl|minimal|skeuomorphic> | azindex <never|auto|always> | visualizer <on|off> | bottombar <on|off> | transition <fade|slide|none> | toolbar <pin <acciones>|reset>>"
        override val description = "Personaliza el diseño, transición entre secciones, barra inferior, botones fijos de Biblioteca, índice alfabético A–Z, estilo de vidrio, tipografía, densidad, portadas de detalle, nivel de efectos, háptica y estilo del reproductor."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("grid", "view", "cover", "detail", "density", "font", "corners", "glass", "anim", "effects", "haptics", "player", "azindex", "visualizer", "bottombar", "transition", "toolbar")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "grid" -> listOf("2", "3", "4")
                "view" -> listOf("grid", "list")
                "cover" -> listOf("small", "medium", "large")
                "detail" -> listOf("cover", "badges")
                "density" -> listOf("compact", "comfortable", "spacious")
                "font" -> listOf("default", "geometric", "editorial", "mono")
                "corners" -> listOf("sharp", "rounded", "pill")
                "glass" -> listOf("off", "subtle", "normal", "strong")
                "anim" -> listOf("normal", "reduced", "off")
                "effects" -> listOf("max", "balanced", "min", "off")
                "azindex" -> listOf("never", "auto", "always")
                "transition" -> listOf("fade", "slide", "none")
                "haptics", "visualizer", "bottombar" -> listOf("on", "off")
                "player" -> listOf("modern", "vinyl", "minimal", "skeuomorphic")
                "toolbar" -> listOf("pin", "reset")
                else -> emptyList()
            }
            3 -> when {
                args[0].equals("detail", ignoreCase = true) -> when (args[1].lowercase()) {
                    "cover" -> listOf("large", "compact")
                    "badges" -> listOf("on", "off")
                    else -> emptyList()
                }
                args[0].equals("toolbar", ignoreCase = true) && args[1].equals("pin", ignoreCase = true) -> {
                    val keys = LibraryToolbarAction.entries.map { it.key }
                    keys.filter { it.startsWith(args[2].lowercase()) }
                }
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
                "detail" -> {
                    val target = args.getOrNull(2)?.lowercase()
                    when (valStr) {
                        "cover" -> {
                            val style = when (target) {
                                "large", "grande" -> com.example.model.DetailCoverStyle.LARGE
                                "compact", "compacta" -> com.example.model.DetailCoverStyle.COMPACT
                                else -> return CommandResult("Uso: ui detail cover <large|compact>", isError = true)
                            }
                            ctx.settingsRepository.setDetailCoverStyle(style)
                            CommandResult("Portada del detalle configurada en '${style.label}'.")
                        }
                        "badges" -> {
                            val on = target?.let { parseOnOff(it) }
                                ?: return CommandResult("Uso: ui detail badges <on|off>", isError = true)
                            ctx.settingsRepository.setShowQualityBadges(on)
                            CommandResult("Badges de calidad ${if (on) "visibles" else "ocultos"}.")
                        }
                        else -> CommandResult("Subcomando detail inválido. Usa: ui detail cover <large|compact> | ui detail badges <on|off>", isError = true)
                    }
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
                "glass" -> {
                    val style = GlassStyle.fromKey(valStr)
                        ?: return CommandResult("Estilos válidos para glass: off, subtle, normal, strong.", isError = true)
                    ctx.settingsRepository.setGlassStyle(style)
                    CommandResult("Estilo de vidrio: ${style.label}.")
                }
                "anim" -> {
                    val level = com.example.model.AnimationLevel.fromKey(valStr)
                        ?: parseOnOff(valStr)?.let {
                            if (it) com.example.model.AnimationLevel.NORMAL else com.example.model.AnimationLevel.OFF
                        }
                        ?: return CommandResult("Niveles válidos: normal, reduced, off (o on/off).", isError = true)
                    ctx.settingsRepository.setAnimationLevel(level)
                    CommandResult("Nivel de animaciones: ${level.label}.")
                }
                "effects" -> {
                    val fx = EffectsLevel.fromKey(valStr)
                        ?: return CommandResult("Niveles válidos: max, balanced, min, off.", isError = true)
                    ctx.settingsRepository.setEffectsLevel(fx)
                    CommandResult("Nivel de efectos: ${fx.label}.")
                }
                "haptics" -> {
                    val on = parseOnOff(valStr) ?: return CommandResult("Usa 'on' o 'off'.", isError = true)
                    ctx.settingsRepository.setHapticsEnabled(on)
                    CommandResult("Vibración háptica ${if (on) "activada" else "desactivada"}.")
                }
                "player" -> {
                    val style = PlayerStyle.entries.find { it.key == valStr }
                        ?: return CommandResult("Estilos válidos: modern, vinyl, minimal, skeuomorphic.", isError = true)
                    ctx.settingsRepository.setPlayerStyle(style)
                    CommandResult("Estilo de reproductor: ${style.label}.")
                }
                "azindex" -> {
                    val mode = com.example.model.AlphaIndexMode.fromKey(valStr)
                        ?: return CommandResult("Usa: ui azindex <never|auto|always>", isError = true)
                    ctx.settingsRepository.setAlphaIndexMode(mode)
                    CommandResult("Índice alfabético A–Z: ${mode.label} (${mode.key}).")
                }
                "visualizer" -> {
                    val on = parseOnOff(valStr) ?: return CommandResult("Usa 'on' o 'off'.", isError = true)
                    ctx.settingsRepository.setVisualizerMasterEnabled(on)
                    CommandResult("Visualizador de audio ${if (on) "activado" else "desactivado"}.")
                }
                "bottombar" -> {
                    val on = parseOnOff(valStr) ?: return CommandResult("Usa 'on' o 'off'.", isError = true)
                    ctx.settingsRepository.setShowBottomNavBar(on)
                    CommandResult("Barra de navegación inferior ${if (on) "visible" else "oculta (por defecto)"}.")
                }
                "transition" -> {
                    val mode = SectionTransitionMode.fromKey(valStr)
                        ?: return CommandResult("Usa: ui transition <fade|slide|none>", isError = true)
                    ctx.settingsRepository.setSectionTransitionMode(mode)
                    CommandResult("Transición entre secciones: ${mode.label} (${mode.key}).")
                }
                "toolbar" -> {
                    when (valStr) {
                        "reset", "clear", "none" -> {
                            ctx.settingsRepository.resetPinnedLibraryToolbarActions()
                            CommandResult("Barra superior de Biblioteca restablecida (todos los botones en el menú «⋯»).")
                        }
                        "pin" -> {
                            val rawTokens = args.drop(2)
                                .flatMap { it.split(",") }
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                            if (rawTokens.isEmpty()) {
                                val keys = LibraryToolbarAction.entries.joinToString(", ") { it.key }
                                return CommandResult("Indica hasta 2 acciones: $keys. Ej: ui toolbar pin search,sort", isError = true)
                            }
                            val invalid = rawTokens.filter { LibraryToolbarAction.fromKey(it) == null }
                            if (invalid.isNotEmpty()) {
                                val keys = LibraryToolbarAction.entries.joinToString(", ") { it.key }
                                return CommandResult("Acción desconocida (${invalid.joinToString(", ")}). Válidas: $keys", isError = true)
                            }
                            val parsed = rawTokens.mapNotNull { LibraryToolbarAction.fromKey(it) }
                                .distinct()
                                .take(LibraryToolbarAction.MAX_PINNED)
                            ctx.settingsRepository.setPinnedLibraryToolbarActions(parsed)
                            val summary = parsed.joinToString(", ") { "${it.label} (${it.key})" }
                            CommandResult("Botones fijos de Biblioteca (máx. 2): $summary.")
                        }
                        else -> CommandResult("Uso: ui toolbar <pin <search|view|sort|stats|tools|folder> | reset>", isError = true)
                    }
                }
                else -> CommandResult("Opción UI desconocida '$sub'.", isError = true)
            }
        }
    }

    private class NavCommand : TerminalCommand {
        override val name = "nav"
        override val syntax = "nav <back|home|history|clear>"
        override val description = "Controla el historial de secciones raíz: atrás, ir a Biblioteca, ver pila o limpiar."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("back", "home", "history", "clear")
                .filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val bridge = ctx.rootNavBridge
                ?: return CommandResult("Navegación raíz no conectada aún.", isError = true)
            val sub = args.firstOrNull()?.lowercase() ?: "history"
            return when (sub) {
                "back", "atras", "atrás" -> CommandResult(bridge.goBack())
                "home", "library", "biblioteca" -> CommandResult(bridge.goHome())
                "history", "stack", "pila" -> CommandResult(bridge.historyReport())
                "clear", "limpiar" -> CommandResult(bridge.clearHistory())
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class OrbCommand : TerminalCommand {
        override val name = "orb"
        override val syntax = "orb <mode <normal|reduced|off> | preview <estado|clear> | status>"
        override val description = "Configura el modo de Thinking Orbs o previsualiza cualquier estado animado en pantalla."

        private val previewKeys = listOf(
            "working",
            "searching",
            "solving",
            "listening",
            "connecting",
            "weaving",
            "composing",
            "breathing",
            "shaping",
            "responding"
        )

        private fun parsePreviewState(raw: String): Pair<OrbState, String>? = when (raw.lowercase()) {
            "working" -> OrbState.WORKING to "working"
            "searching" -> OrbState.SEARCHING to "searching"
            "solving" -> OrbState.SOLVING to "solving"
            "listening" -> OrbState.LISTENING to "listening"
            "connecting" -> OrbState.CONNECTING to "connecting"
            "weaving" -> OrbState.WEAVING to "weaving"
            "composing" -> OrbState.COMPOSING to "composing"
            "breathing" -> OrbState.BREATHING to "breathing"
            "shaping" -> OrbState.SHAPING to "shaping"
            "responding" -> OrbState.RESPONDING to "responding"
            else -> null
        }

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("mode", "preview", "status").filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "mode" -> listOf("normal", "reduced", "off").filter { it.startsWith(args[1].lowercase()) }
                "preview" -> (previewKeys + "clear")
                    .filter { it.startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "status"
            return when (sub) {
                "status" -> {
                    val mode = ctx.settingsRepository.getCurrentSettings().thinkingOrbsMode
                    val states = previewKeys.joinToString(", ")
                    CommandResult("Orbes animados: ${mode.label} (${mode.key}). Estados: $states")
                }
                "mode" -> {
                    val raw = args.getOrNull(1)
                        ?: return CommandResult("Uso: orb mode <normal|reduced|off>", isError = true)
                    val mode = ThinkingOrbsMode.fromKey(raw)
                        ?: return CommandResult("Modo inválido '$raw'. Usa: normal, reduced u off.", isError = true)
                    ctx.settingsRepository.setThinkingOrbsMode(mode)
                    CommandResult("Orbes animados cambiados a: ${mode.label} (${mode.key}).")
                }
                "preview" -> {
                    val raw = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult(
                            "Uso: orb preview <${previewKeys.joinToString("|")}|clear>",
                            isError = true
                        )
                    if (raw == "clear" || raw == "off" || raw == "none" || raw == "limpiar") {
                        ctx.orbPreviewSetter?.invoke(null, null)
                        return CommandResult("Vista previa de Thinking Orb cerrada.")
                    }
                    val (state, canonicalKey) = parsePreviewState(raw)
                        ?: return CommandResult(
                            "Estado desconocido '$raw'. Válidos: ${previewKeys.joinToString(", ")}.",
                            isError = true
                        )
                    ctx.orbPreviewSetter?.invoke(state, canonicalKey)
                    val displayLabel = if (canonicalKey == "responding") "Respondiendo…" else state.labelEs
                    CommandResult("Mostrando Thinking Orb '$displayLabel' ($canonicalKey).")
                }
                else -> CommandResult("Uso: $syntax", isError = true)
            }
        }
    }

    private class TabsCommand : TerminalCommand {
        override val name = "tabs"
        override val syntax = "tabs <order songs,albums,singles,... | show <tab> | hide <tab>>"
        override val description = "Configura qué pestañas mostrar y su orden (songs, albums, artists, singles, folders, playlists, favorites, now_playing)."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("order", "show", "hide")
            2 -> if (args[0].equals("order", true)) {
                listOf("songs,albums,artists,singles,folders,playlists,favorites,now_playing", "now_playing,songs,albums")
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
        override val description = "Muestra estadísticas actuales de biblioteca, reproducción, audio, letras y tema."
        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val totalSongs = ctx.libraryRepository.observeSongCount().first()
            val folders = ctx.libraryRepository.observeFolders().first().size
            val listening = ctx.libraryRepository.observeListeningStats().first()
            val smartCount = ctx.libraryRepository.observeSmartPlaylists().first().size
            val settings = ctx.settingsRepository.getCurrentSettings()
            val eq = ctx.eqRepository.eqState.value
            val playback = ctx.playbackController.uiState.value
            val mins = listening.totalListenedMs / 60_000L
            val summary = buildString {
                appendLine("=== Estado de MuZicBit ===")
                appendLine("Pistas en Room: $totalSongs | Carpetas SAF: $folders | Playlists Inteligentes: $smartCount")
                appendLine("Reproducciones: ${listening.totalPlays} | Tiempo escuchado: ${mins / 60}h ${mins % 60}m")
                appendLine("Tema: ${settings.themeMode.key} | Fuente: ${settings.fontStyle.key} | Efectos: ${settings.effectsLevel.key} | Grid: ${settings.gridColumns}")
                appendLine("EQ: ${if (eq.enabled) "ON" else "OFF"} | Preset: ${eq.presetName} | Bandas: ${eq.bandCount}")
                appendLine("Letras: ${settings.lyrics.presetName} | ${settings.lyrics.fontSizeSp.toInt()}sp | ${settings.lyrics.wordEffect.key} | ${settings.lyrics.lineTransition.key} | LRCLIB: ${if (settings.onlineLyricsSearchEnabled) "ON" else "OFF"}")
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
                    val fullCall = args.drop(1).joinToString(" ") {
                        if (it.contains(' ')) "\"$it\"" else it
                    }
                    val results = ctx.scriptRunner(fullCall)
                    val errs = results.count { it.isError }
                    CommandResult("Script '$file' finalizado (${results.size} salidas, $errs errores).", isError = errs > 0)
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
        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            ctx.orbPreviewSetter?.invoke(null, null)
            return CommandResult("", clearConsole = true)
        }
    }

    private fun parseOnOff(raw: String?): Boolean? = when (raw?.lowercase()) {
        "on", "true", "1", "si", "sí" -> true
        "off", "false", "0", "no" -> false
        else -> null
    }

    private fun isValidHexColor(raw: String): Boolean =
        Regex("^#?[0-9a-fA-F]{6}$").matches(raw.trim())

    private fun normalizeHex(raw: String): String {
        val clean = raw.trim()
        return if (clean.startsWith("#")) clean.uppercase() else "#${clean.uppercase()}"
    }

    private fun formatSignedMs(ms: Long): String =
        if (ms > 0) "+${ms} ms" else "$ms ms"
}
