package com.example.terminal

import com.example.data.db.HiddenSongEntity
import com.example.data.repository.AudioDeleteTarget
import com.example.model.Song

/**
 * Comandos de terminal para gestión de canciones ocultas y eliminación física segura:
 * - `hidden list | restore <id|uri|all> | clear`
 * - `song hide <id|uri|query> [--all] | song delete <id|uri|query> [--all] [--confirm] [--keep-lrc]`
 */
object HiddenAndSongTerminalCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(HiddenCommand())
        registry.register(SongCommand())
    }

    private class HiddenCommand : TerminalCommand {
        override val name = "hidden"
        override val syntax = "hidden list | restore <id|uri|all> | clear"
        override val description = "Lista o restaura canciones ocultadas ('Quitar de la app') sin reescanear."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "restore", "clear").filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("restore", ignoreCase = true)) {
                listOf("all").filter { it.startsWith(args[1].lowercase()) }
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "list"
            return when (sub) {
                "list" -> {
                    val filter = args.drop(1).joinToString(" ").trim().lowercase()
                    val all = ctx.libraryRepository.getHiddenSongsSnapshot()
                    val items = if (filter.isBlank()) {
                        all
                    } else {
                        all.filter { h ->
                            h.title.lowercase().contains(filter) ||
                                h.artist.lowercase().contains(filter) ||
                                h.fileName.lowercase().contains(filter) ||
                                h.uri.lowercase().contains(filter)
                        }
                    }
                    if (items.isEmpty()) {
                        return CommandResult(
                            if (all.isEmpty()) "No hay canciones ocultas."
                            else "No hay canciones ocultas que coincidan con '$filter'."
                        )
                    }
                    val text = buildString {
                        appendLine("Canciones ocultas (${items.size}):")
                        items.forEach { h ->
                            appendLine("• [${h.id}] ${h.title} — ${h.artist} (${h.fileName})")
                            appendLine("  URI: ${h.uri}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "restore" -> {
                    val target = args.drop(1).joinToString(" ").trim()
                    if (target.isBlank()) {
                        return CommandResult("Uso: hidden restore <id|uri|all>", isError = true)
                    }
                    if (target.equals("all", ignoreCase = true)) {
                        val restored = ctx.libraryRepository.restoreAllHiddenSongs()
                        return if (restored.isEmpty()) {
                            CommandResult("No había canciones ocultas para restaurar.")
                        } else {
                            CommandResult("${restored.size} canciones restauradas a la biblioteca sin reescanear.")
                        }
                    }
                    val all = ctx.libraryRepository.getHiddenSongsSnapshot()
                    val parsedId = target.toLongOrNull()
                    val matches = all.filter { h ->
                        (parsedId != null && (h.id == parsedId || h.originalSongId == parsedId)) ||
                            h.uri.equals(target, ignoreCase = false)
                    }.ifEmpty {
                        all.filter { h ->
                            h.title.equals(target, ignoreCase = true) ||
                                h.fileName.equals(target, ignoreCase = true)
                        }
                    }
                    if (matches.isEmpty()) {
                        return CommandResult("No se encontró ninguna canción oculta para '$target'.", isError = true)
                    }
                    val restored = ctx.libraryRepository.restoreHiddenSongs(matches.map { it.id })
                    val summary = restored.joinToString(", ") { "${it.title} (${it.artist})" }
                    CommandResult("Restaurada(s) ${restored.size}: $summary")
                }

                "clear" -> {
                    val restored = ctx.libraryRepository.restoreAllHiddenSongs()
                    if (restored.isEmpty()) {
                        CommandResult("La lista de canciones ocultas ya estaba vacía.")
                    } else {
                        CommandResult("Lista de ocultas vaciada: ${restored.size} canciones restauradas a la biblioteca.")
                    }
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }
    }

    private class SongCommand : TerminalCommand {
        override val name = "song"
        override val syntax = "song hide <id|uri|query> [--all] | song delete <id|uri|query> [--all] [--confirm] [--keep-lrc]"
        override val description = "Quita canciones de la app (oculta) o elimina físicamente el archivo de audio del dispositivo."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("hide", "delete").filter { it.startsWith(args[0].lowercase()) }
            else -> {
                val sub = args[0].lowercase()
                val last = args.last().lowercase()
                val flags = when (sub) {
                    "delete" -> listOf("--confirm", "--keep-lrc", "--all")
                    "hide" -> listOf("--all")
                    else -> emptyList()
                }
                flags.filter { it.startsWith(last) }
            }
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase()
                ?: return CommandResult("Uso: $syntax", isError = true)

            val rawRest = args.drop(1)
            val flags = rawRest.filter { it.startsWith("--") }.map { it.lowercase() }.toSet()
            val queryTokens = rawRest.filterNot { it.startsWith("--") }
            val targetQuery = queryTokens.joinToString(" ").trim()
            val allowAll = "--all" in flags

            when (sub) {
                "hide" -> {
                    if (targetQuery.isBlank()) {
                        return CommandResult("Uso: song hide <id|uri|query> [--all]", isError = true)
                    }
                    val activeSongs = ctx.libraryRepository.getAllSongsSnapshot()
                    val matched = resolveActiveSongs(activeSongs, targetQuery)
                    if (matched.isEmpty()) {
                        return CommandResult("No se encontró ninguna canción activa para '$targetQuery'.", isError = true)
                    }
                    if (matched.size > 1 && !allowAll) {
                        return CommandResult(buildDisambiguationMessage("ocultar", matched), isError = true)
                    }
                    val hidden = ctx.libraryRepository.hideSongs(matched)
                    ctx.playbackController.removeSongsByUris(matched.map { it.uri }.toSet())
                    return CommandResult(
                        if (hidden.size == 1) {
                            "Canción ocultada (archivo intacto): ${matched.first().title} — ${matched.first().artist}"
                        } else {
                            "${hidden.size} canciones ocultadas (archivos intactos)."
                        }
                    )
                }

                "delete" -> {
                    if (targetQuery.isBlank()) {
                        return CommandResult(
                            "Uso: song delete <id|uri|query> [--all] [--confirm] [--keep-lrc]",
                            isError = true
                        )
                    }
                    val confirm = "--confirm" in flags
                    val deleteCompanionLrc = "--keep-lrc" !in flags

                    val activeSongs = ctx.libraryRepository.getAllSongsSnapshot()
                    val hiddenSongs = ctx.libraryRepository.getHiddenSongsSnapshot()
                    val resolvedTargets = resolveDeleteTargets(activeSongs, hiddenSongs, targetQuery)
                    if (resolvedTargets.isEmpty()) {
                        return CommandResult("No se encontró ninguna canción activa ni oculta para '$targetQuery'.", isError = true)
                    }
                    if (resolvedTargets.size > 1 && !allowAll) {
                        return CommandResult(
                            buildDisambiguationMessage("eliminar", resolvedTargets.map { it.song }),
                            isError = true
                        )
                    }

                    if (!confirm) {
                        val preview = buildString {
                            appendLine("ADVERTENCIA: Esta acción no se puede deshacer.")
                            appendLine("Se eliminarán físicamente ${resolvedTargets.size} archivo(s) de audio" +
                                if (deleteCompanionLrc) " (y su .lrc asociado si existe):" else " (conservando .lrc):")
                            resolvedTargets.forEach { t ->
                                val path = t.song.folderPath.ifBlank { t.song.folderUri }.ifBlank { t.song.uri }
                                appendLine("• ${t.song.title} | Archivo: ${t.song.fileName} | Ruta: $path")
                            }
                            append("Ejecuta nuevamente añadiendo --confirm para proceder.")
                        }.trimEnd()
                        return CommandResult(preview)
                    }

                    val batch = ctx.libraryRepository.deleteSongFiles(
                        targets = resolvedTargets,
                        deleteCompanionLrc = deleteCompanionLrc
                    )
                    if (batch.deletedUris.isNotEmpty()) {
                        ctx.playbackController.removeSongsByUris(batch.deletedUris)
                    }
                    val report = buildString {
                        appendLine("Resultado de eliminación (${batch.deletedCount}/${batch.totalCount}):")
                        batch.results.forEach { res ->
                            val path = res.folderPath.ifBlank { res.uri }
                            if (res.deleted) {
                                val lrcNote = if (res.lrcDeleted) " + .lrc" else ""
                                appendLine("✓ ELIMINADO$lrcNote: ${res.fileName} ($path)")
                            } else {
                                val hint = if (res.canOfferHideFallback) " [Puedes usar: song hide ${res.song.id}]" else ""
                                appendLine("✗ ERROR: ${res.fileName} — ${res.errorReason ?: "Error desconocido"}$hint")
                            }
                        }
                    }.trimEnd()
                    return CommandResult(report, isError = batch.deletedCount == 0 && batch.failedCount > 0)
                }

                else -> return CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }

        private fun resolveActiveSongs(songs: List<Song>, query: String): List<Song> {
            val numericId = query.toLongOrNull()
            if (numericId != null) {
                val byId = songs.filter { it.id == numericId }
                if (byId.isNotEmpty()) return byId
            }
            val byExactUri = songs.filter { it.uri == query }
            if (byExactUri.isNotEmpty()) return byExactUri

            val q = query.lowercase()
            val exactTitle = songs.filter {
                it.title.equals(query, ignoreCase = true) || it.fileName.equals(query, ignoreCase = true)
            }
            if (exactTitle.isNotEmpty()) return exactTitle

            return songs.filter { s ->
                s.title.lowercase().contains(q) ||
                    s.artist.lowercase().contains(q) ||
                    s.fileName.lowercase().contains(q) ||
                    s.uri.lowercase().contains(q)
            }
        }

        private fun resolveDeleteTargets(
            activeSongs: List<Song>,
            hiddenSongs: List<HiddenSongEntity>,
            query: String
        ): List<AudioDeleteTarget> {
            val activeMatches = resolveActiveSongs(activeSongs, query)
            if (activeMatches.isNotEmpty()) {
                return activeMatches.map { AudioDeleteTarget(song = it, hiddenEntityId = null) }
            }

            val numericId = query.toLongOrNull()
            val hiddenMatches = if (numericId != null) {
                hiddenSongs.filter { it.id == numericId || it.originalSongId == numericId }
            } else {
                emptyList()
            }.ifEmpty {
                hiddenSongs.filter { it.uri == query }
            }.ifEmpty {
                hiddenSongs.filter {
                    it.title.equals(query, ignoreCase = true) || it.fileName.equals(query, ignoreCase = true)
                }
            }.ifEmpty {
                val q = query.lowercase()
                hiddenSongs.filter { h ->
                    h.title.lowercase().contains(q) ||
                        h.artist.lowercase().contains(q) ||
                        h.fileName.lowercase().contains(q) ||
                        h.uri.lowercase().contains(q)
                }
            }

            return hiddenMatches.map { h ->
                AudioDeleteTarget(song = h.toDomainSong(), hiddenEntityId = h.id)
            }
        }

        private fun buildDisambiguationMessage(actionLabel: String, matches: List<Song>): String = buildString {
            appendLine("Hay ${matches.size} coincidencias para $actionLabel. Especifica ID, URI o añade --all:")
            matches.take(8).forEach { s ->
                appendLine("• [${s.id}] ${s.title} — ${s.artist} (${s.fileName})")
            }
            if (matches.size > 8) {
                append("... y ${matches.size - 8} más.")
            }
        }.trimEnd()
    }
}
