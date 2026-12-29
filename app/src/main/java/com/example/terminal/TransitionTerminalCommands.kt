package com.example.terminal

import com.example.dj.mix.DjMixRenderService
import com.example.dj.mix.MixOfflineRenderer
import com.example.dj.model.AutoDjSortMode
import com.example.dj.model.DjExportFormat
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.experience.CapabilityIds
import com.example.model.AutoMixIntensity
import com.example.model.ManualTransitionMode
import com.example.model.MixTransitionEffect
import com.example.model.NaturalTransitionMode
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * Comandos de terminal `transition` y `mix` para gestionar:
 * - Fundido al cambiar de canción a mano (estable)
 * - Crossfade real BETA y curvas de transición
 * - Playlists mixeadas, edición de pares A->B, Mezcla automática (BETA),
 *   reproducción en modo mezcla y renderizado offline.
 */
object TransitionTerminalCommands {
    fun registerAll(registry: CommandRegistry) {
        registry.register(TransitionCommand())
        registry.register(MixPlaylistCommand())
    }

    private class TransitionCommand : TerminalCommand {
        override val name = "transition"
        override val syntax =
            "transition <status | manual <none|fade|fast|custom> | manual out <50..1500> in <50..1500> | natural <off|fade|real> [1..12] | curve <linear|equalpower|s> | cover <on|off>>"
        override val description = "Configura las transiciones manuales y el crossfade natural entre pistas."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("status", "manual", "natural", "curve", "cover")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "manual" -> listOf("none", "fade", "fast", "custom", "out", "in")
                    .filter { it.startsWith(args[1].lowercase()) }
                "natural" -> listOf("off", "fade", "real")
                    .filter { it.startsWith(args[1].lowercase()) }
                "curve" -> listOf("linear", "equalpower", "s")
                    .filter { it.startsWith(args[1].lowercase()) }
                "cover" -> listOf("on", "off")
                    .filter { it.startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            3 -> when (args[0].lowercase()) {
                "natural" -> listOf("3", "6", "8", "10", "12")
                "manual" -> if (args[1].equals("out", ignoreCase = true) || args[1].equals("in", ignoreCase = true)) {
                    listOf("150", "300", "500", "800", "1000")
                } else emptyList()
                else -> emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty() || args[0].equals("status", ignoreCase = true) || args[0].equals("info", ignoreCase = true)) {
                return formatStatus(ctx)
            }

            val snap = ctx.capabilityManager?.getCurrentSnapshot()
            val sub = args[0].lowercase()

            return when (sub) {
                "manual" -> {
                    if (snap != null && !snap.isEnabled(CapabilityIds.TRANSITION_MANUAL_BASIC)) {
                        return CommandResult("La transición manual está desactivada por el perfil actual.", isError = true)
                    }
                    handleManual(args.drop(1), ctx)
                }

                "curve" -> {
                    if (snap != null && !snap.isEnabled(CapabilityIds.TRANSITION_MANUAL_BASIC)) {
                        return CommandResult("La configuración de curva está desactivada.", isError = true)
                    }
                    val rawCurve = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Usa: transition curve <linear|equalpower|s>", isError = true)
                    val curve = parseCurve(rawCurve)
                        ?: return CommandResult("Curva inválida '$rawCurve'. Opciones: linear, equalpower, s.", isError = true)
                    ctx.settingsRepository.updateTransitionSettings { it.copy(manualCurve = curve) }
                    CommandResult("Curva de transición fijada en: ${curve.label}.")
                }

                "cover" -> {
                    if (snap != null && !snap.isEnabled(CapabilityIds.TRANSITION_MANUAL_BASIC)) {
                        return CommandResult("La transición visual está desactivada.", isError = true)
                    }
                    val arg = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Usa: transition cover <on|off>", isError = true)
                    val enabled = when (arg) {
                        "on", "1", "true", "si" -> true
                        "off", "0", "false", "no" -> false
                        else -> return CommandResult("Valor inválido '$arg'. Usa 'on' u 'off'.", isError = true)
                    }
                    ctx.settingsRepository.updateTransitionSettings { it.copy(visualCoverTransitionEnabled = enabled) }
                    CommandResult(
                        if (enabled) "Transición visual de carátula y título activada."
                        else "Transición visual de carátula desactivada."
                    )
                }

                "natural" -> {
                    val modeArg = args.getOrNull(1)?.lowercase()
                        ?: return CommandResult("Usa: transition natural <off|fade|real> [1..12]", isError = true)
                    val targetMode = when (modeArg) {
                        "off", "none", "ninguna" -> NaturalTransitionMode.OFF
                        "fade", "simple", "simple_fade" -> NaturalTransitionMode.SIMPLE_FADE
                        "real", "crossfade", "real_crossfade" -> NaturalTransitionMode.REAL_CROSSFADE
                        else -> return CommandResult("Modo natural inválido '$modeArg'. Usa: off, fade o real.", isError = true)
                    }

                    if (targetMode == NaturalTransitionMode.REAL_CROSSFADE &&
                        snap != null &&
                        !snap.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE)
                    ) {
                        return CommandResult(
                            "Crossfade real (BETA) desactivado. Activa el modo Experimental y habilita 'transition_real_crossfade' (Ajustes → Demuvys Lab o 'plugin enable transition_real_crossfade').",
                            isError = true
                        )
                    }

                    val secArg = args.getOrNull(2)?.toIntOrNull()
                    if (args.size >= 3 && secArg == null) {
                        return CommandResult("Duración inválida '${args[2]}'. Indica segundos entre 1 y 12.", isError = true)
                    }

                    ctx.settingsRepository.updateTransitionSettings { cur ->
                        val nextSec = (secArg ?: cur.realCrossfadeSeconds).coerceIn(1, 12)
                        cur.copy(
                            naturalMode = targetMode,
                            realCrossfadeEnabled = targetMode == NaturalTransitionMode.REAL_CROSSFADE,
                            realCrossfadeSeconds = nextSec
                        )
                    }
                    val updated = ctx.settingsRepository.getCurrentSettings().transition
                    CommandResult(
                        "Transición natural: ${updated.naturalMode.label}" +
                            if (updated.naturalMode != NaturalTransitionMode.OFF) " (${updated.realCrossfadeSeconds}s)." else "."
                    )
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }

        private suspend fun handleManual(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty()) {
                return CommandResult("Usa: transition manual <none|fade|fast|custom> o transition manual out <ms> in <ms>", isError = true)
            }
            val first = args[0].lowercase()
            if (args.size == 1 && first in setOf("none", "ninguna", "off", "fade", "fundido", "fast", "fast_fade", "rapido", "rápido", "custom", "personalizada")) {
                val mode = ManualTransitionMode.fromKey(first)
                ctx.settingsRepository.updateTransitionSettings { cur ->
                    cur.copy(manualMode = mode)
                }
                val s = ctx.settingsRepository.getCurrentSettings().transition
                return CommandResult(
                    "Transición manual: ${s.manualMode.label} (salida ${s.effectiveManualFadeOutMs()} ms, entrada ${s.effectiveManualFadeInMs()} ms)."
                )
            }

            // Parse out <ms> and/or in <ms>
            var parsedOut: Int? = null
            var parsedIn: Int? = null
            var idx = 0
            while (idx < args.size) {
                val key = args[idx].lowercase()
                val valRaw = args.getOrNull(idx + 1)?.toIntOrNull()
                    ?: return CommandResult("Se esperaba un valor numérico (50..1500 ms) después de '$key'.", isError = true)
                when (key) {
                    "out", "salida" -> parsedOut = valRaw.coerceIn(50, 1500)
                    "in", "entrada" -> parsedIn = valRaw.coerceIn(50, 1500)
                    else -> return CommandResult("Parámetro desconocido '$key'. Usa 'out <ms>' e 'in <ms>'.", isError = true)
                }
                idx += 2
            }

            ctx.settingsRepository.updateTransitionSettings { cur ->
                cur.copy(
                    manualMode = ManualTransitionMode.CUSTOM,
                    manualFadeOutMs = parsedOut ?: cur.manualFadeOutMs,
                    manualFadeInMs = parsedIn ?: cur.manualFadeInMs
                )
            }
            val updated = ctx.settingsRepository.getCurrentSettings().transition
            return CommandResult(
                "Transición manual personalizada: salida ${updated.manualFadeOutMs} ms, entrada ${updated.manualFadeInMs} ms (${updated.manualCurve.label})."
            )
        }

        private suspend fun formatStatus(ctx: CommandExecutionContext): CommandResult {
            val s = ctx.settingsRepository.getCurrentSettings().transition
            val snap = ctx.capabilityManager?.getCurrentSnapshot()
            val realCap = snap?.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE) ?: false
            val mixedCap = snap?.isEnabled(CapabilityIds.MIXED_PLAYLISTS_CUSTOM) ?: false
            val autoCap = snap?.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS) ?: false
            val mixState = ctx.mixedPlaylistPlaybackController?.uiState?.value

            val msg = buildString {
                appendLine("=== Estado de Transiciones ===")
                appendLine("• Cambio manual: ${s.manualMode.label} (out=${s.effectiveManualFadeOutMs()}ms, in=${s.effectiveManualFadeInMs()}ms)")
                appendLine("• Curva manual: ${s.manualCurve.label} • Transición carátula: ${if (s.visualCoverTransitionEnabled) "ON" else "OFF"}")
                appendLine("• Transición natural: ${s.naturalMode.label} (${s.realCrossfadeSeconds}s)")
                appendLine("• Crossfade real (BETA): ${if (realCap) "habilitado" else "bloqueado/inactivo"} • Saltar silencio intro: ${if (s.realCrossfadeSkipIntroSilence) "sí" else "no"}")
                appendLine("• Playlists mixeadas (Avanzado): ${if (mixedCap) "disponible" else "requiere modo Avanzado"}")
                appendLine("• Mezcla automática (BETA): ${if (autoCap) "habilitada" else "bloqueada"} • Intensidad: ${s.autoMixDefaultIntensity.label} (máx ${s.autoMixMaxSeconds}s)")
                if (mixState != null && mixState.isActive) {
                    appendLine("• Reproductor de mezcla activo: '${mixState.playlistName}' (${mixState.currentSongIndex + 1}/${mixState.songs.size}) ${if (mixState.isPlaying) "[PLAY]" else "[PAUSA]"}")
                }
            }.trimEnd()
            return CommandResult(msg)
        }
    }

    private class MixPlaylistCommand : TerminalCommand {
        override val name = "mix"
        override val syntax =
            "mix <status | on <playlist> | off <playlist> | edit <playlist> <n> [type=...] [curve=...] [effect=...] [sec=...] [beats=...] [matchbpm=on|off] | auto <playlist> [subtle|normal|pronounced] | play <playlist> | stop | render <playlist> [wav24|wav32f|aac|flac]>"
        override val description = "Gestiona playlists mixeadas, mezcla automática BETA, reproducción continua y exportación."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("status", "on", "off", "edit", "auto", "play", "stop", "render")
                .filter { it.startsWith(args[0].lowercase()) }
            else -> {
                val sub = args[0].lowercase()
                when {
                    sub == "auto" && args.size == 3 -> listOf("subtle", "normal", "pronounced")
                        .filter { it.startsWith(args[2].lowercase()) }
                    sub == "render" && args.size == 3 -> listOf("wav24", "wav32f", "aac", "flac")
                        .filter { it.startsWith(args[2].lowercase()) }
                    sub == "edit" && args.size >= 4 -> listOf(
                        "type=crossfade", "type=filter", "type=echo", "type=cut", "type=simple_fade",
                        "curve=equalpower", "curve=s", "curve=linear",
                        "effect=none", "effect=filter", "effect=echo", "effect=reverb",
                        "sec=6", "beats=16", "matchbpm=on", "matchbpm=off"
                    ).filter { it.startsWith(args.last().lowercase()) }
                    else -> emptyList()
                }
            }
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty() || args[0].equals("status", ignoreCase = true)) {
                return formatMixStatus(ctx)
            }

            val snap = ctx.capabilityManager?.getCurrentSnapshot()
            val sub = args[0].lowercase()

            if (sub == "stop") {
                val controller = ctx.mixedPlaylistPlaybackController
                    ?: return CommandResult("Reproductor de mezcla no disponible.", isError = true)
                controller.stop(detachSession = true)
                return CommandResult("Reproducción en modo mezcla detenida.")
            }

            val isAuto = sub == "auto"
            if (isAuto) {
                if (snap != null && !snap.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS)) {
                    return CommandResult(
                        "Mezcla automática (BETA) desactivada. Activa Experimental y habilita 'auto_mix_playlists' en Demuvys Lab o con 'plugin enable auto_mix_playlists'.",
                        isError = true
                    )
                }
            } else {
                if (snap != null && !snap.isEnabled(CapabilityIds.MIXED_PLAYLISTS_CUSTOM)) {
                    return CommandResult(
                        "Playlists mixeadas requiere el modo de experiencia Avanzado o Experimental.",
                        isError = true
                    )
                }
            }

            return when (sub) {
                "on", "off" -> {
                    val query = args.drop(1).joinToString(" ").trim()
                    if (query.isBlank()) return CommandResult("Indica el nombre o ID de la playlist.", isError = true)
                    val pl = resolvePlaylist(ctx, query)
                        ?: return CommandResult("No se encontró ninguna playlist '$query'.", isError = true)
                    val enable = sub == "on"
                    ctx.libraryRepository.setPlaylistMixed(pl.id, enable)
                    if (!enable) {
                        ctx.libraryRepository.setPlaylistAutoMix(pl.id, false, pl.autoMixSortModeKey)
                    }
                    CommandResult(
                        if (enable) "Playlist '${pl.name}' marcada como Playlist mixeada."
                        else "Playlist '${pl.name}' restaurada a reproducción estándar."
                    )
                }

                "edit" -> handleEdit(args.drop(1), ctx)

                "auto" -> {
                    val planner = ctx.autoDjPlanner
                        ?: return CommandResult("Planificador AutoDJ no inicializado.", isError = true)
                    if (args.size < 2) {
                        return CommandResult("Usa: mix auto <playlist> [subtle|normal|pronounced]", isError = true)
                    }
                    val lastArg = args.last().lowercase()
                    val hasExplicitIntensity = args.size >= 3 && lastArg in setOf("subtle", "sutil", "normal", "pronounced", "marcada", "club")
                    val playlistQuery = if (hasExplicitIntensity) {
                        args.drop(1).dropLast(1).joinToString(" ").trim()
                    } else {
                        args.drop(1).joinToString(" ").trim()
                    }
                    if (playlistQuery.isBlank()) return CommandResult("Indica el nombre o ID de la playlist.", isError = true)
                    val pl = resolvePlaylist(ctx, playlistQuery)
                        ?: return CommandResult("No se encontró la playlist '$playlistQuery'.", isError = true)
                    val songs = ctx.libraryRepository.getPlaylistSongsSnapshot(pl.id)
                    if (songs.size < 2) {
                        return CommandResult("La playlist '${pl.name}' necesita al menos 2 canciones para AutoMix.", isError = true)
                    }
                    val curSettings = ctx.settingsRepository.getCurrentSettings().transition
                    val intensity = if (hasExplicitIntensity) {
                        AutoMixIntensity.fromKey(lastArg)
                    } else {
                        curSettings.autoMixDefaultIntensity
                    }
                    val maxSec = if (hasExplicitIntensity) intensity.defaultMaxSeconds else curSettings.autoMixMaxSeconds
                    val sortMode = AutoDjSortMode.fromKey(pl.autoMixSortModeKey)

                    val plan = planner.generatePlaylistAutoMix(
                        playlistId = pl.id,
                        songs = songs,
                        sortMode = sortMode,
                        intensity = intensity,
                        maxTransitionSec = maxSec
                    )
                    ctx.libraryRepository.reorderPlaylistSongs(pl.id, plan.orderedSongs.map { it.id })
                    ctx.libraryRepository.setPlaylistMixed(pl.id, true)
                    ctx.libraryRepository.setPlaylistAutoMix(pl.id, true, sortMode.key)
                    ctx.libraryRepository.savePlaylistTransitions(pl.id, plan.pairs)

                    CommandResult(
                        "Mezcla automática (${intensity.label}) aplicada a '${pl.name}': ${plan.pairs.size} transiciones calculadas."
                    )
                }

                "play" -> {
                    val controller = ctx.mixedPlaylistPlaybackController
                        ?: return CommandResult("Motor de playlists mixeadas no inicializado.", isError = true)
                    val query = args.drop(1).joinToString(" ").trim()
                    if (query.isBlank()) return CommandResult("Usa: mix play <playlist>", isError = true)
                    val pl = resolvePlaylist(ctx, query)
                        ?: return CommandResult("No se encontró la playlist '$query'.", isError = true)
                    val songs = ctx.libraryRepository.getPlaylistSongsSnapshot(pl.id)
                    if (songs.isEmpty()) {
                        return CommandResult("La playlist '${pl.name}' no tiene canciones.", isError = true)
                    }
                    val pairs = ctx.libraryRepository.getPlaylistTransitionsSnapshot(pl.id)
                    controller.playPlaylistMix(
                        playlist = pl,
                        songs = songs,
                        transitions = pairs,
                        startIndex = 0
                    )
                    CommandResult("Iniciando mezcla de '${pl.name}' (${songs.size} pistas).")
                }

                "render" -> {
                    val appCtx = ctx.appContext
                    val coord = ctx.mixRenderCoordinator
                    if (appCtx == null || coord == null) {
                        return CommandResult("Servicio de renderizado no disponible.", isError = true)
                    }
                    if (args.size < 2) {
                        return CommandResult("Usa: mix render <playlist> [wav24|wav32f|aac|flac]", isError = true)
                    }
                    val lastToken = args.last()
                    val parsedFormat = if (args.size >= 3) DjExportFormat.fromKey(lastToken) else null
                    val plQuery = if (parsedFormat != null) {
                        args.drop(1).dropLast(1).joinToString(" ").trim()
                    } else {
                        args.drop(1).joinToString(" ").trim()
                    }
                    if (plQuery.isBlank()) return CommandResult("Indica el nombre o ID de la playlist.", isError = true)
                    val pl = resolvePlaylist(ctx, plQuery)
                        ?: return CommandResult("No se encontró la playlist '$plQuery'.", isError = true)
                    val songs = ctx.libraryRepository.getPlaylistSongsSnapshot(pl.id)
                    if (songs.isEmpty()) {
                        return CommandResult("La playlist '${pl.name}' está vacía.", isError = true)
                    }
                    val pairs = ctx.libraryRepository.getPlaylistTransitionsSnapshot(pl.id)
                    val djDao = ctx.djDao
                    val analyses = if (djDao != null) {
                        songs.mapNotNull { s ->
                            djDao.getTrackAnalysis(s.uri)?.toDomain()?.let { s.uri to it }
                        }.toMap()
                    } else emptyMap()

                    val exportFormat = parsedFormat ?: DjExportFormat.WAV_24
                    val djMixer = ctx.djAudioEngine?.mixer?.value
                    val sampleRateHz = djMixer?.bufferProfile?.sampleRateHz ?: 48_000
                    val safOutputUri = djMixer?.outputFolderUri.orEmpty()
                    val project = MixOfflineRenderer.buildMixProjectFromPlaylist(
                        playlist = pl,
                        songs = songs,
                        transitions = pairs,
                        analyses = analyses,
                        targetSampleRateHz = sampleRateHz,
                        exportFormat = exportFormat
                    )
                    coord.prepareRender(project, safOutputUri)
                    DjMixRenderService.startRender(appCtx)
                    CommandResult("Renderizando mezcla '${project.name}' en formato ${exportFormat.label}...")
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }

        private suspend fun handleEdit(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val pairIdxPos = args.indexOfFirst { it.toIntOrNull() != null && it.toInt() >= 1 }
            if (pairIdxPos <= 0) {
                return CommandResult(
                    "Usa: mix edit <playlist> <n> [type=crossfade|filter|echo|cut|simple_fade] [curve=equalpower|linear|s] [effect=none|filter|echo|reverb] [sec=N] [beats=N] [matchbpm=on|off]",
                    isError = true
                )
            }
            val playlistQuery = args.take(pairIdxPos).joinToString(" ").trim()
            val oneBasedIndex = args[pairIdxPos].toInt()
            val pairIndex = oneBasedIndex - 1

            val pl = resolvePlaylist(ctx, playlistQuery)
                ?: return CommandResult("No se encontró la playlist '$playlistQuery'.", isError = true)
            val songs = ctx.libraryRepository.getPlaylistSongsSnapshot(pl.id)
            if (songs.size < 2) {
                return CommandResult("La playlist '${pl.name}' necesita al menos 2 canciones.", isError = true)
            }
            if (pairIndex !in 0 until songs.lastIndex) {
                return CommandResult(
                    "Índice de transición inválido ($oneBasedIndex). Rango válido: 1..${songs.lastIndex}.",
                    isError = true
                )
            }

            val existingPairs = ctx.libraryRepository.getPlaylistTransitionsSnapshot(pl.id)
            val basePair = existingPairs.find { it.pairIndex == pairIndex } ?: PlaylistTransitionPair(
                playlistId = pl.id,
                pairIndex = pairIndex,
                fromSongId = songs[pairIndex].id,
                toSongId = songs[pairIndex + 1].id
            )

            var edited = basePair.copy(
                playlistId = pl.id,
                pairIndex = pairIndex,
                fromSongId = songs[pairIndex].id,
                toSongId = songs[pairIndex + 1].id
            )
            val params = args.drop(pairIdxPos + 1)
            if (params.isEmpty()) {
                return CommandResult(
                    "Transición #$oneBasedIndex (${songs[pairIndex].title} → ${songs[pairIndex + 1].title}): " +
                        "tipo=${edited.transitionType.key}, curva=${edited.transitionCurve.key}, efecto=${edited.effectType.key}, " +
                        "dur=${edited.durationMs}ms, beats=${edited.beats}, matchBpm=${edited.matchBpm}"
                )
            }

            for (token in params) {
                val eqIdx = token.indexOf('=')
                if (eqIdx <= 0) {
                    return CommandResult("Parámetro inválido '$token'. Usa formato clave=valor (ej. type=filter).", isError = true)
                }
                val k = token.substring(0, eqIdx).trim().lowercase()
                val v = token.substring(eqIdx + 1).trim().lowercase()
                when (k) {
                    "type", "tipo" -> {
                        val t = when (v) {
                            "simple", "simple_fade", "fade" -> MixTransitionType.SIMPLE_FADE
                            "crossfade", "cf" -> MixTransitionType.CROSSFADE
                            "filter", "filtro" -> MixTransitionType.FILTER
                            "echo", "eco" -> MixTransitionType.ECHO
                            "cut", "corte" -> MixTransitionType.CUT
                            else -> return CommandResult("Tipo inválido '$v'. Usa: simple_fade, crossfade, filter, echo, cut.", isError = true)
                        }
                        edited = edited.copy(transitionType = t)
                    }
                    "curve", "curva" -> {
                        val c = parseCurve(v)
                            ?: return CommandResult("Curva inválida '$v'. Usa: linear, equalpower, s.", isError = true)
                        edited = edited.copy(transitionCurve = c)
                    }
                    "effect", "efecto" -> {
                        val e = when (v) {
                            "none", "off", "ninguno" -> MixTransitionEffect.NONE
                            "filter", "filtro" -> MixTransitionEffect.FILTER
                            "echo", "eco" -> MixTransitionEffect.ECHO
                            "reverb", "rev" -> MixTransitionEffect.REVERB
                            else -> return CommandResult("Efecto inválido '$v'. Usa: none, filter, echo, reverb.", isError = true)
                        }
                        edited = edited.copy(effectType = e)
                    }
                    "sec", "s", "seconds", "segundos" -> {
                        val sec = v.toFloatOrNull()
                            ?: return CommandResult("Segundos inválidos '$v'.", isError = true)
                        val ms = (sec.coerceIn(0.3f, 24f) * 1000f).toLong()
                        edited = edited.copy(useBeats = false, durationMs = ms)
                    }
                    "beats", "compas", "compases" -> {
                        val b = v.toFloatOrNull()
                            ?: return CommandResult("Beats inválidos '$v'.", isError = true)
                        edited = edited.copy(useBeats = true, beats = b.coerceIn(1f, 32f))
                    }
                    "matchbpm", "bpm", "sync" -> {
                        val b = when (v) {
                            "on", "true", "1", "si" -> true
                            "off", "false", "0", "no" -> false
                            else -> return CommandResult("Valor inválido para matchbpm '$v'. Usa on/off.", isError = true)
                        }
                        edited = edited.copy(matchBpm = b)
                    }
                    else -> return CommandResult("Clave desconocida '$k'.", isError = true)
                }
            }

            ctx.libraryRepository.setPlaylistMixed(pl.id, true)
            ctx.libraryRepository.upsertPlaylistTransitionPair(edited)
            return CommandResult(
                "Transición #$oneBasedIndex de '${pl.name}' actualizada (${songs[pairIndex].title} → ${songs[pairIndex + 1].title}): " +
                    "${edited.transitionType.label} • ${edited.transitionCurve.label} • ${edited.effectType.label} • " +
                    if (edited.useBeats) "${String.format(Locale.US, "%.0f", edited.beats)} beats" else "${edited.durationMs / 1000.0}s"
            )
        }

        private suspend fun formatMixStatus(ctx: CommandExecutionContext): CommandResult {
            val playlists = ctx.libraryRepository.observePlaylists().first()
            val mixed = playlists.filter { it.isMixed }
            val active = ctx.mixedPlaylistPlaybackController?.uiState?.value
            val msg = buildString {
                appendLine("=== Playlists Mixeadas ===")
                if (mixed.isEmpty()) {
                    appendLine("• No hay playlists marcadas como mixeadas aún.")
                } else {
                    mixed.forEach { pl ->
                        val tag = if (pl.autoMixEnabled) "MIX • AUTO" else "MIX"
                        appendLine("• [${pl.id}] ${pl.name} (${pl.songCount} pistas) [$tag]")
                    }
                }
                if (active != null && active.isActive) {
                    appendLine("• Reproduciendo mezcla: '${active.playlistName}' (${active.currentSongIndex + 1}/${active.songs.size}) • pos ${active.mixPositionMs / 1000}s/${active.mixTotalDurationMs / 1000}s")
                } else {
                    appendLine("• Sin sesión de mezcla en reproducción activa.")
                }
            }.trimEnd()
            return CommandResult(msg)
        }
    }

    private fun parseCurve(raw: String): MixTransitionCurve? = when (raw.trim().lowercase()) {
        "linear", "lineal" -> MixTransitionCurve.LINEAR
        "equalpower", "equal_power", "equal", "potencia" -> MixTransitionCurve.EQUAL_POWER
        "s", "s_curve", "scurve", "curva_s" -> MixTransitionCurve.S_CURVE
        else -> null
    }

    private suspend fun resolvePlaylist(ctx: CommandExecutionContext, query: String): PlaylistSummary? {
        val all = ctx.libraryRepository.observePlaylists().first()
        if (all.isEmpty()) return null
        val id = query.toLongOrNull()
        if (id != null) {
            all.find { it.id == id }?.let { return it }
        }
        return all.find { it.name.equals(query, ignoreCase = true) }
            ?: all.find { it.name.contains(query, ignoreCase = true) }
    }
}
