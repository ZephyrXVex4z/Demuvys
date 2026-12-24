package com.example.terminal

import com.example.model.ArtistParser
import com.example.model.EpAutoDetectMode
import com.example.model.ReleaseType
import kotlinx.coroutines.flow.first

/**
 * Comandos de terminal `artists` y `ep`:
 * - `artists sep show|add|remove <separador>`
 * - `artists keep show|add|remove <nombre>`
 * - `ep list|add <álbum>|remove <álbum>|auto never|tag|duration|suggest`
 */
object ArtistAndEpTerminalCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(ArtistsMultiCommand())
        registry.register(EpCommand())
    }

    private class ArtistsMultiCommand : TerminalCommand {
        override val name = "artists"
        override val syntax = "artists <sep <show|add|remove <sep>> | keep <show|add|remove <nombre>> | reanalyze>"
        override val description = "Configura separadores y excepciones de artistas múltiples."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("sep", "keep", "reanalyze").filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "sep", "keep" -> listOf("show", "add", "remove").filter { it.startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            3 -> if (args[0].equals("sep", true)) {
                listOf("/", "&", "x", ",").filter { it.startsWith(args[2].lowercase()) }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.getOrNull(0)?.lowercase()
                ?: return CommandResult("Uso: $syntax", isError = true)
            return when (sub) {
                "sep" -> handleSep(args.drop(1), ctx)
                "keep" -> handleKeep(args.drop(1), ctx)
                "reanalyze" -> {
                    val count = ctx.libraryRepository.reanalyzeMultiArtistsAndEps(recomputeEpTags = false)
                    CommandResult("Reanálisis de artistas completado: $count pista(s) actualizada(s).")
                }
                else -> CommandResult("Subcomando desconocido '$sub'. Usa: $syntax", isError = true)
            }
        }

        private suspend fun handleSep(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val action = args.getOrNull(0)?.lowercase() ?: "show"
            if (action == "show") {
                val s = ctx.settingsRepository.getCurrentSettings().artistSettings
                val enabled = buildList {
                    add("nativo")
                    add(";")
                    add("0x00")
                    add("feat./ft./featuring/con")
                    if (s.splitSlash) add("/")
                    if (s.splitAmpersand) add("&")
                    if (s.splitTimesX) add("x")
                    if (s.splitComma) add(",")
                }
                return CommandResult("Separadores activos: ${enabled.joinToString(", ")}")
            }
            val token = args.getOrNull(1)?.trim()
                ?: return CommandResult("Indica un separador: / | & | x | ,", isError = true)
            val enable = when (action) {
                "add" -> true
                "remove" -> false
                else -> return CommandResult("Acción inválida '$action'. Usa: show | add | remove", isError = true)
            }
            val normalized = when (token.lowercase()) {
                "/", "slash" -> "slash"
                "&", "amp", "ampersand" -> "amp"
                "x", "times" -> "x"
                ",", "comma", "coma" -> "comma"
                else -> return CommandResult(
                    "Separador '$token' no configurable. Opciones: / | & | x | ,",
                    isError = true
                )
            }
            ctx.settingsRepository.updateArtistSettings { s ->
                when (normalized) {
                    "slash" -> s.copy(splitSlash = enable)
                    "amp" -> s.copy(splitAmpersand = enable)
                    "x" -> s.copy(splitTimesX = enable)
                    else -> s.copy(splitComma = enable)
                }
            }
            val label = if (enable) "activado" else "desactivado"
            return CommandResult("Separador '$token' $label. Usa 'artists reanalyze' para actualizar la biblioteca.")
        }

        private suspend fun handleKeep(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val action = args.getOrNull(0)?.lowercase() ?: "show"
            if (action == "show") {
                val list = ctx.settingsRepository.getCurrentSettings().artistSettings.exceptions
                return CommandResult(
                    "Excepciones (${list.size}): ${list.joinToString(" · ")}"
                )
            }
            val name = args.drop(1).joinToString(" ").trim()
            if (name.isEmpty()) {
                return CommandResult("Indica el nombre del artista. Ej: artists keep add AC/DC", isError = true)
            }
            return when (action) {
                "add" -> {
                    ctx.settingsRepository.updateArtistSettings { s ->
                        if (s.exceptions.any { it.equals(name, ignoreCase = true) }) s
                        else s.copy(exceptions = s.exceptions + name)
                    }
                    CommandResult("Excepción añadida: '$name'.")
                }
                "remove" -> {
                    var removed = false
                    ctx.settingsRepository.updateArtistSettings { s ->
                        val next = s.exceptions.filterNot {
                            val match = it.equals(name, ignoreCase = true)
                            if (match) removed = true
                            match
                        }
                        s.copy(exceptions = next)
                    }
                    if (removed) CommandResult("Excepción quitada: '$name'.")
                    else CommandResult("No se encontró la excepción '$name'.", isError = true)
                }
                "reset" -> {
                    ctx.settingsRepository.updateArtistSettings {
                        it.copy(exceptions = ArtistParser.DEFAULT_EXCEPTIONS)
                    }
                    CommandResult("Lista de excepciones restablecida.")
                }
                else -> CommandResult("Acción inválida '$action'. Usa: show | add | remove | reset", isError = true)
            }
        }
    }

    private class EpCommand : TerminalCommand {
        override val name = "ep"
        override val syntax = "ep <list | add <álbum> | remove <álbum> | auto <never|tag|duration> | suggest>"
        override val description = "Gestiona lanzamientos EP, detección automática y sugerencias."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "add", "remove", "auto", "suggest").filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("auto", true)) {
                listOf("never", "tag", "duration").filter { it.startsWith(args[1].lowercase()) }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.getOrNull(0)?.lowercase()
                ?: return CommandResult("Uso: $syntax", isError = true)
            return when (sub) {
                "list" -> {
                    val eps = ctx.libraryRepository.observeEps("").first()
                    if (eps.isEmpty()) {
                        CommandResult("No hay EP en la biblioteca.")
                    } else {
                        val lines = eps.joinToString("\n") { ep ->
                            "• ${ep.albumName} — ${ep.displayArtist()} (${ep.trackCount} pistas, ${ep.releaseTypeSource.name})"
                        }
                        CommandResult("EP (${eps.size}):\n$lines")
                    }
                }
                "add" -> {
                    val query = args.drop(1).joinToString(" ").trim()
                    if (query.isEmpty()) {
                        return CommandResult("Indica el nombre del álbum. Ej: ep add Mi Álbum", isError = true)
                    }
                    val all = ctx.libraryRepository.observeAlbums("").first() +
                        ctx.libraryRepository.observeEps("").first()
                    val match = all.firstOrNull { it.albumName.equals(query, ignoreCase = true) }
                        ?: all.firstOrNull { it.albumName.contains(query, ignoreCase = true) }
                    val targetName = match?.albumName ?: query
                    val targetArtist = match?.albumArtist.orEmpty()
                    ctx.libraryRepository.moveAlbumToEp(targetName, targetArtist)
                    CommandResult("'$targetName' movido a EP (MANUAL).")
                }
                "remove" -> {
                    val query = args.drop(1).joinToString(" ").trim()
                    if (query.isEmpty()) {
                        return CommandResult("Indica el nombre del EP. Ej: ep remove Mi EP", isError = true)
                    }
                    val eps = ctx.libraryRepository.observeEps("").first()
                    val match = eps.firstOrNull { it.albumName.equals(query, ignoreCase = true) }
                        ?: eps.firstOrNull { it.albumName.contains(query, ignoreCase = true) }
                    if (match == null) {
                        CommandResult("No se encontró el EP '$query'.", isError = true)
                    } else {
                        ctx.libraryRepository.removeAlbumFromEp(match.albumName, match.albumArtist)
                        CommandResult("'${match.albumName}' quitado de EP (marcado como ALBUM manual).")
                    }
                }
                "auto" -> {
                    val rawMode = args.getOrNull(1)?.lowercase()
                    if (rawMode.isNullOrBlank()) {
                        val cur = ctx.settingsRepository.getCurrentSettings().epSettings.autoDetectMode
                        return CommandResult("Detección automática de EP: ${cur.id} (${cur.label}).")
                    }
                    val mode = EpAutoDetectMode.fromId(rawMode)
                    val recognized = rawMode in setOf("never", "tag", "duration")
                    if (!recognized) {
                        return CommandResult("Modo inválido '$rawMode'. Usa: never | tag | duration", isError = true)
                    }
                    ctx.settingsRepository.updateEpSettings { it.copy(autoDetectMode = mode) }
                    CommandResult("Detección automática de EP establecida en: ${mode.label} (${mode.id}).")
                }
                "suggest" -> {
                    val curMode = ctx.settingsRepository.getCurrentSettings().epSettings.autoDetectMode
                    if (curMode != EpAutoDetectMode.DURATION) {
                        return CommandResult(
                            "El modo duración está desactivado (actual: ${curMode.id}). Usa 'ep auto duration' para generar sugerencias."
                        )
                    }
                    val suggestions = ctx.libraryRepository.observeEpSuggestions().first()
                    if (suggestions.isEmpty()) {
                        CommandResult("No hay sugerencias pendientes de EP por duración.")
                    } else {
                        val lines = suggestions.joinToString("\n") { s ->
                            "• ${s.albumName} — ${s.albumArtist} (${s.reason})"
                        }
                        CommandResult(
                            "Sugerencias de EP (${suggestions.size}):\n$lines\nUsa 'ep add <álbum>' para aplicar."
                        )
                    }
                }
                else -> CommandResult("Subcomando desconocido '$sub'. Usa: $syntax", isError = true)
            }
        }
    }
}
