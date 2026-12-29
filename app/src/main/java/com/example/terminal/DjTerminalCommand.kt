package com.example.terminal

import com.example.data.db.MixProjectEntity
import com.example.dj.mix.DjMixRenderService
import com.example.dj.model.AutoDjSortMode
import com.example.dj.model.DeckId
import com.example.dj.model.DjBufferPreset
import com.example.dj.model.DjExportFormat
import com.example.experience.CapabilityIds
import java.util.Locale

/**
 * Comando de terminal `dj` (BETA / Experimental):
 * Controla la consola DJ independiente (decks A/B, SYNC, crossfader, loops, buffer, cue, REC)
 * y el constructor automático AutoDJ sobre playlists sin alterar el reproductor normal.
 */
object DjTerminalCommand {
    fun register(registry: CommandRegistry) {
        registry.register(DjCommand())
    }

    private class DjCommand : TerminalCommand {
        override val name = "dj"
        override val syntax =
            "dj <load <a|b> <canción> | play <a|b> | pause <a|b> | cue <a|b> [set] | sync [a|b] | crossfader <0..100> | loop <a|b> <1|2|4|8|16|off> | rec <start [wav24|wav32f|aac|flac]|stop> | auto <playlist> [harmonic|bpm|energy|preserve] | buffer <low|balanced|safe|max_safe> [44100|48000] | status>"
        override val description = "Controla el Modo DJ (BETA) y AutoDJ con su propio motor de audio separado."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("load", "play", "pause", "cue", "sync", "crossfader", "loop", "rec", "auto", "buffer", "status")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "load", "play", "pause", "cue", "loop", "sync" -> listOf("a", "b")
                "crossfader" -> listOf("0", "25", "50", "75", "100")
                "rec" -> listOf("start", "stop")
                "buffer" -> listOf("low", "balanced", "safe", "max_safe")
                else -> emptyList()
            }
            3 -> when (args[0].lowercase()) {
                "loop" -> listOf("1", "2", "4", "8", "16", "off")
                "rec" -> if (args[1].equals("start", ignoreCase = true)) {
                    listOf("wav24", "wav32f", "aac", "flac")
                } else emptyList()
                "buffer" -> listOf("48000", "44100")
                "cue" -> listOf("set")
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty()) return CommandResult("Uso: $syntax", isError = true)

            val snap = ctx.capabilityManager?.getCurrentSnapshot()
            if (snap != null && !snap.isEnabled(CapabilityIds.LAB_DJ_MODE)) {
                return CommandResult(
                    "Modo DJ (BETA) desactivado por defecto. Activa Experimental y luego habilita 'lab_dj_mode' en Ajustes → Demuvys Lab o con 'plugin enable lab_dj_mode'.",
                    isError = true
                )
            }

            val djEngine = ctx.djAudioEngine ?: return CommandResult(
                "Motor DJ no inicializado en este entorno.",
                isError = true
            )

            val sub = args[0].lowercase()
            return when (sub) {
                "status", "info" -> formatStatus(ctx)

                "load" -> {
                    val deck = DeckId.fromKey(args.getOrNull(1))
                        ?: return CommandResult("Indica deck A o B. Ej: dj load a \"Midnight\"", isError = true)
                    val query = args.drop(2).joinToString(" ").trim()
                    if (query.isBlank()) return CommandResult("Indica el nombre de la canción a buscar.", isError = true)
                    val songs = ctx.libraryRepository.searchSongs(query)
                        .ifEmpty {
                            ctx.libraryRepository.getAllSongsSnapshot().filter {
                                it.title.contains(query, ignoreCase = true) ||
                                    it.artist.contains(query, ignoreCase = true)
                            }
                        }
                    val match = songs.firstOrNull()
                        ?: return CommandResult("No se encontró ninguna canción coincidente con '$query'.", isError = true)
                    val res = djEngine.loadTrackToDeck(deck, match)
                    res.fold(
                        onSuccess = { analysis ->
                            CommandResult(
                                "${deck.label}: '${match.title}' cargada • ${String.format(Locale.US, "%.1f", analysis.bpm)} BPM • ${analysis.musicalKey}"
                            )
                        },
                        onFailure = { err ->
                            CommandResult(err.message ?: "Error cargando '${match.title}'", isError = true)
                        }
                    )
                }

                "play" -> {
                    val deck = DeckId.fromKey(args.getOrNull(1))
                        ?: return CommandResult("Usa: dj play a|b", isError = true)
                    val st = if (deck == DeckId.A) djEngine.deckA.value else djEngine.deckB.value
                    if (st.song == null) return CommandResult("${deck.label} no tiene ninguna canción cargada.", isError = true)
                    djEngine.setPlaying(deck, true)
                    CommandResult("${deck.label}: reproduciendo '${st.song.title}'.")
                }

                "pause", "stop" -> {
                    val deck = DeckId.fromKey(args.getOrNull(1))
                        ?: return CommandResult("Usa: dj pause a|b", isError = true)
                    djEngine.setPlaying(deck, false)
                    CommandResult("${deck.label} en pausa.")
                }

                "cue" -> {
                    val deck = DeckId.fromKey(args.getOrNull(1))
                        ?: return CommandResult("Usa: dj cue a|b [set]", isError = true)
                    val st = if (deck == DeckId.A) djEngine.deckA.value else djEngine.deckB.value
                    if (st.song == null) return CommandResult("${deck.label} no tiene ninguna canción cargada.", isError = true)
                    val isSet = args.getOrNull(2).equals("set", ignoreCase = true)
                    if (isSet) {
                        djEngine.setCuePointAtCurrent(deck)
                        CommandResult("${deck.label}: punto CUE fijado en posición actual.")
                    } else {
                        djEngine.cueDeck(deck, setCuePointIfPaused = false)
                        CommandResult("${deck.label}: vuelto al punto CUE.")
                    }
                }

                "sync" -> {
                    val deck = args.getOrNull(1)?.let { DeckId.fromKey(it) } ?: DeckId.B
                    val other = deck.other()
                    val stSrc = if (other == DeckId.A) djEngine.deckA.value else djEngine.deckB.value
                    val stDst = if (deck == DeckId.A) djEngine.deckA.value else djEngine.deckB.value
                    if (stSrc.song == null || stDst.song == null) {
                        return CommandResult("Carga canciones en ambos decks (A y B) antes de sincronizar.", isError = true)
                    }
                    djEngine.syncDeck(deck)
                    val updated = if (deck == DeckId.A) djEngine.deckA.value else djEngine.deckB.value
                    CommandResult(
                        "SYNC: ${deck.label} alineado a ${other.label} (${String.format(Locale.US, "%.1f", updated.effectiveBpm)} BPM)."
                    )
                }

                "crossfader", "cf" -> {
                    val rawPct = args.getOrNull(1)?.toFloatOrNull()
                        ?: return CommandResult("Indica un valor 0..100. Ej: dj crossfader 50", isError = true)
                    val pct = rawPct.coerceIn(0f, 100f)
                    djEngine.setCrossfader(pct / 100f)
                    CommandResult("Crossfader fijado al ${pct.toInt()}% (0=A, 50=Centro, 100=B).")
                }

                "loop" -> {
                    val deck = DeckId.fromKey(args.getOrNull(1))
                        ?: return CommandResult("Usa: dj loop a|b <1|2|4|8|16|off>", isError = true)
                    val arg = args.getOrNull(2)?.lowercase()
                        ?: return CommandResult("Indica duración en beats: 1, 2, 4, 8, 16 o 'off'.", isError = true)
                    if (arg == "off" || arg == "0" || arg == "exit") {
                        djEngine.clearLoop(deck)
                        return CommandResult("${deck.label}: bucle desactivado.")
                    }
                    val beats = arg.toFloatOrNull()
                    if (beats == null || beats !in listOf(1f, 2f, 4f, 8f, 16f)) {
                        return CommandResult("Beats válidos para loop: 1, 2, 4, 8, 16 u off.", isError = true)
                    }
                    val st = if (deck == DeckId.A) djEngine.deckA.value else djEngine.deckB.value
                    if (st.song == null) return CommandResult("${deck.label} sin pista cargada.", isError = true)
                    djEngine.toggleAutoLoop(deck, beats)
                    CommandResult("${deck.label}: loop de ${beats.toInt()} beats conmutado.")
                }

                "rec" -> {
                    val mode = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Usa: dj rec start [wav24|wav32f|aac|flac] | dj rec stop", isError = true)
                    when (mode) {
                        "start", "on" -> {
                            val fmt = args.getOrNull(2)?.let { DjExportFormat.fromKey(it) } ?: DjExportFormat.WAV_24
                            djEngine.startRecording(fmt).fold(
                                onSuccess = { msg -> CommandResult(msg) },
                                onFailure = { err -> CommandResult(err.message ?: "No se pudo iniciar grabación.", isError = true) }
                            )
                        }
                        "stop", "off" -> {
                            djEngine.stopRecording().fold(
                                onSuccess = { msg -> CommandResult(msg) },
                                onFailure = { err -> CommandResult(err.message ?: "No se pudo detener grabación.", isError = true) }
                            )
                        }
                        else -> CommandResult("Usa: dj rec start [wav24|wav32f|aac|flac] | dj rec stop", isError = true)
                    }
                }

                "buffer" -> {
                    val presetKey = args.getOrNull(1)
                        ?: return CommandResult("Perfiles: low, balanced, safe, max_safe", isError = true)
                    val preset = DjBufferPreset.fromKey(presetKey)
                        ?: return CommandResult("Perfil desconocido '$presetKey'. Usa: low, balanced, safe, max_safe.", isError = true)
                    val rate = args.getOrNull(2)?.toIntOrNull()?.let { if (it == 44100) 44_100 else 48_000 }
                        ?: djEngine.mixer.value.bufferProfile.sampleRateHz
                    djEngine.setBufferProfile(preset, rate)
                    CommandResult("Buffer DJ ajustado a '${preset.label}' @ $rate Hz.")
                }

                "auto", "autodj" -> {
                    if (snap != null && !snap.isEnabled(CapabilityIds.LAB_DJ_MIX_BUILDER)) {
                        return CommandResult(
                            "El Constructor de Mezclas + AutoDJ (INESTABLE) está desactivado. Habilita 'lab_dj_mix_builder' en Demuvys Lab o con 'plugin enable lab_dj_mix_builder'.",
                            isError = true
                        )
                    }
                    val playlistArg = args.getOrNull(1)?.trim()
                    if (playlistArg.isNullOrBlank()) {
                        return CommandResult("Uso: dj auto \"NombrePlaylist\" [harmonic|bpm|energy|preserve]", isError = true)
                    }
                    val sortMode = args.getOrNull(2)?.let { AutoDjSortMode.fromKey(it) } ?: AutoDjSortMode.HARMONIC_BPM
                    val planner = ctx.autoDjPlanner ?: return CommandResult("Planificador AutoDJ no disponible.", isError = true)
                    val coordinator = ctx.mixRenderCoordinator ?: return CommandResult("Coordinador de render no disponible.", isError = true)
                    val appCtx = ctx.appContext ?: return CommandResult("Contexto de aplicación no disponible.", isError = true)

                    val playlist = ctx.libraryRepository.getPlaylistByName(playlistArg)
                        ?: return CommandResult("No se encontró la playlist '$playlistArg'.", isError = true)
                    val songs = ctx.libraryRepository.getPlaylistSongsSnapshot(playlist.id)
                    if (songs.size < 2) {
                        return CommandResult("La playlist '${playlist.name}' necesita al menos 2 canciones para AutoDJ.", isError = true)
                    }
                    val project = planner.buildAutoMixProject(
                        projectName = "AutoDJ_${playlist.name}",
                        songs = songs,
                        sortMode = sortMode,
                        targetSampleRateHz = djEngine.mixer.value.bufferProfile.sampleRateHz,
                        exportFormat = DjExportFormat.WAV_24
                    )
                    ctx.djDao?.upsertMixProject(MixProjectEntity.fromDomain(project))
                    coordinator.prepareRender(project, djEngine.mixer.value.outputFolderUri)
                    DjMixRenderService.startRender(appCtx)
                    CommandResult(
                        "AutoDJ iniciado en servicio de fondo: '${project.name}' (${project.tracks.size} pistas, orden ${sortMode.label})."
                    )
                }

                else -> CommandResult("Subcomando 'dj $sub' desconocido. Escribe 'help dj'.", isError = true)
            }
        }

        private fun formatStatus(ctx: CommandExecutionContext): CommandResult {
            val djEngine = ctx.djAudioEngine ?: return CommandResult("Motor DJ no disponible.", isError = true)
            val a = djEngine.deckA.value
            val b = djEngine.deckB.value
            val m = djEngine.mixer.value
            val rec = djEngine.recordingState.value
            val render = ctx.mixRenderCoordinator?.renderState?.value

            fun deckSummary(label: String, d: com.example.dj.model.DeckUiState): String {
                val track = d.song?.title ?: "Vacío"
                val st = if (d.isPlaying) "PLAY" else "PAUSE"
                val loopStr = if (d.loop.enabled) "Loop:${d.loop.beats?.toInt() ?: "Manual"}" else "Loop:OFF"
                return "• $label: $track [$st] | ${String.format(Locale.US, "%.1f", d.effectiveBpm)} BPM (${d.musicalKey}) | Bar ${d.currentBar}.${d.currentBeatInBar} | $loopStr"
            }

            return CommandResult(
                buildString {
                    appendLine("=== Estado Consola DJ (BETA) ===")
                    appendLine(deckSummary("Deck A", a))
                    appendLine(deckSummary("Deck B", b))
                    appendLine("• Crossfader: ${(m.crossfader * 100).toInt()}% (${m.crossfaderCurve.label}) • Master Gain: ${String.format(Locale.US, "%+.1f", m.masterGainDb)} dB")
                    appendLine("• Buffer: ${m.bufferProfile.preset.label} @ ${m.bufferProfile.sampleRateHz} Hz • Underruns: ${m.underrunCount}")
                    appendLine("• Grabación en vivo: ${if (rec.isRecording) "REC (${rec.format.label}, ${rec.elapsedMs / 1000}s)" else "Detenida"}")
                    if (render != null && render.isRendering) {
                        append("• Render AutoDJ: ${(render.progress * 100).toInt()}% (${render.statusText})")
                    } else if (render?.completedPathOrUri != null) {
                        append("• Último Mix Render: ${render.statusText}")
                    }
                }.trimEnd()
            )
        }
    }
}
