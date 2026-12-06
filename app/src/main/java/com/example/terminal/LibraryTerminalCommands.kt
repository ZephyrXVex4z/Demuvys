package com.example.terminal

import com.example.data.db.EqPresetCodec
import com.example.model.LyricsPresetCodec
import com.example.model.SmartPlaylist
import com.example.model.SmartPlaylistEvaluator
import com.example.model.SmartRule
import com.example.model.SmartSortBy
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Comandos modulares de biblioteca, diagnóstico offline, playlists inteligentes,
 * exportación y respaldo/restauración JSON.
 */
object LibraryTerminalCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(LibraryCommand())
        registry.register(FindCommand())
        registry.register(AlbumCommand())
        registry.register(ArtistCommand())
        registry.register(PlaylistCommand())
        registry.register(ExportCommand())
        registry.register(BackupCommand())
        registry.register(RestoreCommand())
    }

    private class LibraryCommand : TerminalCommand {
        override val name = "library"
        override val syntax = "library <stats|quality|duplicates|incomplete|missing|broken|prune|resetplayable|recent|top>"
        override val description = "Estadísticas de escucha, diagnóstico offline y salud de la biblioteca."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("stats", "quality", "duplicates", "incomplete", "missing", "broken", "prune", "resetplayable", "recent", "top")
                .filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "stats"
            return when (sub) {
                "stats" -> {
                    val summary = ctx.libraryRepository.observeListeningStats().first()
                    val folders = ctx.libraryRepository.observeFolders().first().size
                    val allSongs = ctx.libraryRepository.getAllSongsSnapshot()
                    val totalSizeMb = allSongs.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
                    val topArtists = ctx.libraryRepository.observeTopArtists(3).first()
                    val topAlbums = ctx.libraryRepository.observeTopAlbums(3).first()
                    val text = buildString {
                        appendLine("=== Estadísticas de Biblioteca ===")
                        appendLine("Pistas: ${summary.totalSongs} | Carpetas SAF: $folders | Peso: ${String.format("%.1f MB", totalSizeMb)}")
                        appendLine("Reproducciones acumuladas: ${summary.totalPlays}")
                        appendLine("Tiempo total escuchado: ${formatListeningDuration(summary.totalListenedMs)}")
                        appendLine("Pistas reproducidas al menos 1 vez: ${summary.playedUniqueSongs}/${summary.totalSongs}")
                        if (topArtists.isNotEmpty()) {
                            appendLine("Top Artistas: ${topArtists.joinToString { "${it.artistName} (${it.totalPlays})" }}")
                        }
                        if (topAlbums.isNotEmpty()) {
                            appendLine("Top Álbumes: ${topAlbums.joinToString { "${it.albumName} (${it.totalPlays})" }}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "quality" -> {
                    val songs = ctx.libraryRepository.getAllSongsSnapshot()
                    val report = ctx.libraryToolsAnalyzer.analyzeQualityDistribution(songs)
                    if (report.totalSongs == 0) {
                        return CommandResult("La biblioteca está vacía.")
                    }
                    val text = buildString {
                        appendLine("=== Distribución de Calidad (${report.totalSongs} pistas, ${formatBytes(report.totalSizeBytes)}) ===")
                        report.tiers.forEach { t ->
                            appendLine("• ${t.label}: ${t.count} (${String.format("%.1f%%", t.percentage)})")
                        }
                        appendLine("Formatos:")
                        report.formats.forEach { f ->
                            appendLine("  - ${f.format}: ${f.count} pistas (${formatBytes(f.totalSizeBytes)}, ${String.format("%.1f%%", f.percentage)})")
                        }
                        appendLine("Frecuencias: ${report.sampleRates.entries.joinToString { "${it.key}=${it.value}" }}")
                    }.trimEnd()
                    CommandResult(text)
                }

                "duplicates" -> {
                    val groups = ctx.libraryToolsAnalyzer.findDuplicatesByHash()
                    if (groups.isEmpty()) {
                        return CommandResult("Sin duplicados exactos por hash SHA-256.")
                    }
                    val totalWaste = groups.sumOf { it.wastedBytes }
                    val text = buildString {
                        appendLine("Grupos duplicados por SHA-256: ${groups.size} (espacio recuperable: ${formatBytes(totalWaste)})")
                        groups.take(10).forEachIndexed { idx, grp ->
                            appendLine("${idx + 1}. Hash ${grp.hash.take(12)}... (${formatBytes(grp.sizeBytes)} c/u)")
                            grp.songs.forEach { s ->
                                appendLine("   - [${s.id}] ${s.title} — ${s.artist} (${s.fileName})")
                            }
                        }
                        if (groups.size > 10) appendLine("... y ${groups.size - 10} grupos más.")
                    }.trimEnd()
                    CommandResult(text)
                }

                "incomplete" -> {
                    val songs = ctx.libraryRepository.getAllSongsSnapshot()
                    val incomplete = ctx.libraryToolsAnalyzer.findIncompleteAlbums(songs)
                    if (incomplete.isEmpty()) {
                        return CommandResult("Todos los álbumes tienen secuencia completa.")
                    }
                    val text = buildString {
                        appendLine("Álbumes incompletos detectados: ${incomplete.size}")
                        incomplete.take(15).forEach { alb ->
                            val miss = if (alb.missingTrackNumbers.isNotEmpty()) {
                                "faltan pistas ${alb.missingTrackNumbers.joinToString(",")}"
                            } else {
                                "${alb.unnumberedTracks} sin número"
                            }
                            appendLine("• ${alb.albumName} (${alb.albumArtist}): ${alb.presentTracks} pistas — $miss")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "missing" -> {
                    val songs = ctx.libraryRepository.getAllSongsSnapshot()
                    val missing = ctx.libraryToolsAnalyzer.findMissingMetadata(songs, checkEmbeddedCover = false)
                    if (missing.isEmpty()) {
                        return CommandResult("Sin metadatos faltantes detectados.")
                    }
                    val text = buildString {
                        appendLine("Pistas con metadatos incompletos: ${missing.size}")
                        missing.take(15).forEach { m ->
                            appendLine("• [${m.song.id}] ${m.song.title}: falta ${m.missingFields.joinToString(", ")}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "broken" -> {
                    val broken = ctx.libraryToolsAnalyzer.findBrokenFiles()
                    if (broken.isEmpty()) {
                        return CommandResult("Todos los archivos indexados son accesibles y válidos.")
                    }
                    val text = buildString {
                        appendLine("Archivos dañados o inaccesibles: ${broken.size}")
                        broken.take(20).forEach { b ->
                            appendLine("• [${b.song.id}] ${b.song.fileName}: ${b.reason}")
                        }
                        appendLine("Usa 'library prune' para limpiar registros rotos de Room.")
                    }.trimEnd()
                    CommandResult(text)
                }

                "prune" -> {
                    val broken = ctx.libraryToolsAnalyzer.findBrokenFiles()
                    if (broken.isEmpty()) {
                        return CommandResult("No hay archivos rotos que limpiar.")
                    }
                    val ids = broken.map { it.song.id }
                    ctx.libraryRepository.removeSongsByIds(ids)
                    CommandResult("Limpieza completada: ${ids.size} registros inaccesibles/dañados eliminados de Room.")
                }

                "resetplayable" -> {
                    val report = ctx.libraryRepository.resetNonPlayableSongs()
                    ctx.playbackController.refreshQueuePlayabilityFromLibrary()
                    if (report.evaluatedCount == 0) {
                        return CommandResult("No había canciones marcadas como no reproducibles.")
                    }
                    val text = buildString {
                        appendLine("=== Restablecer canciones no reproducibles ===")
                        appendLine("Evaluadas: ${report.evaluatedCount}")
                        appendLine("Restablecidas como reproducibles: ${report.restoredCount}")
                        appendLine("Siguen incompatibles (cabecera/códec): ${report.stillUnsupportedCount}")
                        if (report.inaccessibleCount > 0) {
                            appendLine("Inaccesibles en almacenamiento: ${report.inaccessibleCount}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "recent" -> {
                    val recent = ctx.libraryRepository.observeRecentlyPlayed(15).first()
                    if (recent.isEmpty()) {
                        return CommandResult("Aún no hay pistas reproducidas recientemente.")
                    }
                    val text = buildString {
                        appendLine("=== Reproducidas recientemente ===")
                        recent.forEachIndexed { idx, s ->
                            appendLine("${idx + 1}. ${s.title} — ${s.artist} (${s.playCount} rep.)")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "top" -> {
                    val topSongs = ctx.libraryRepository.observeTopSongs(15).first()
                    if (topSongs.isEmpty()) {
                        return CommandResult("Aún no hay estadísticas de reproducción.")
                    }
                    val text = buildString {
                        appendLine("=== Más escuchadas ===")
                        topSongs.forEachIndexed { idx, s ->
                            appendLine("${idx + 1}. ${s.title} — ${s.artist} • ${s.playCount} rep. (${formatListeningDuration(s.totalPlayedMs)})")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }
    }

    private class FindCommand : TerminalCommand {
        override val name = "find"
        override val syntax = "find [--play] <consulta>"
        override val description = "Busca canciones por título, artista, álbum, género o compositor y permite reproducirlas."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("--play", "FLAC", "rock")
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty()) return CommandResult("Uso: $syntax", isError = true)
            val playNow = args.first().equals("--play", ignoreCase = true)
            val queryTokens = if (playNow) args.drop(1) else args
            val query = queryTokens.joinToString(" ").trim()
            if (query.isEmpty()) return CommandResult("Indica texto de búsqueda. Ej: find \"Pink Floyd\"", isError = true)

            val results = ctx.libraryRepository.searchSongs(query, limit = 50)
            if (results.isEmpty()) {
                return CommandResult("Sin resultados para '$query'.")
            }

            if (playNow) {
                ctx.playbackController.playQueue(results, 0)
                return CommandResult("Reproduciendo ${results.size} coincidencias para '$query' (iniciando en '${results.first().title}').")
            }

            val text = buildString {
                appendLine("Resultados para '$query' (${results.size}):")
                results.take(20).forEach { s ->
                    appendLine("• [${s.id}] ${s.title} — ${s.artist} (${s.album}) [${s.format}]")
                }
                if (results.size > 20) appendLine("... usa 'find --play \"$query\"' para reproducir la lista.")
            }.trimEnd()
            return CommandResult(text)
        }
    }

    private class AlbumCommand : TerminalCommand {
        override val name = "album"
        override val syntax = "album <list | \"Nombre\" | play \"Nombre\">"
        override val description = "Lista álbumes locales, muestra sus pistas o inicia su reproducción."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "play")
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty() || args[0].equals("list", ignoreCase = true)) {
                val albums = ctx.libraryRepository.observeAlbums("").first()
                if (albums.isEmpty()) return CommandResult("No hay álbumes indexados.")
                val text = buildString {
                    appendLine("Álbumes en biblioteca (${albums.size}):")
                    albums.take(25).forEach { a ->
                        appendLine("• ${a.albumName} — ${a.albumArtist} (${a.trackCount} pistas)")
                    }
                    if (albums.size > 25) appendLine("... y ${albums.size - 25} más.")
                }.trimEnd()
                return CommandResult(text)
            }

            val isPlay = args[0].equals("play", ignoreCase = true)
            val targetName = (if (isPlay) args.drop(1) else args).joinToString(" ").trim()
            if (targetName.isEmpty()) return CommandResult("Uso: $syntax", isError = true)

            val allAlbums = ctx.libraryRepository.observeAlbums("").first()
            val matched = allAlbums.find { it.albumName.equals(targetName, ignoreCase = true) }
                ?: allAlbums.firstOrNull { it.albumName.contains(targetName, ignoreCase = true) }
                ?: return CommandResult("Álbum '$targetName' no encontrado.", isError = true)

            val tracks = ctx.libraryRepository.observeAlbumSongs(matched.albumName).first()
            if (tracks.isEmpty()) return CommandResult("El álbum '${matched.albumName}' no tiene pistas disponibles.")

            if (isPlay) {
                ctx.playbackController.playQueue(tracks, 0)
                return CommandResult("Reproduciendo álbum '${matched.albumName}' (${tracks.size} pistas).")
            }

            val text = buildString {
                appendLine("Álbum: ${matched.albumName} — ${matched.albumArtist} (${tracks.size} pistas)")
                tracks.forEach { s ->
                    val trk = if (s.trackNumber > 0) "${s.trackNumber}." else "•"
                    appendLine("  $trk ${s.title} [${s.formatInfo().toDisplayBadge()}]")
                }
            }.trimEnd()
            return CommandResult(text)
        }
    }

    private class ArtistCommand : TerminalCommand {
        override val name = "artist"
        override val syntax = "artist <list | \"Nombre\" | play \"Nombre\">"
        override val description = "Lista artistas, muestra su discografía local o reproduce sus pistas."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "play")
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty() || args[0].equals("list", ignoreCase = true)) {
                val artists = ctx.libraryRepository.observeArtists("").first()
                if (artists.isEmpty()) return CommandResult("No hay artistas indexados.")
                val text = buildString {
                    appendLine("Artistas en biblioteca (${artists.size}):")
                    artists.take(25).forEach { a ->
                        appendLine("• ${a.artistName} (${a.albumCount} álbumes, ${a.trackCount} canciones)")
                    }
                    if (artists.size > 25) appendLine("... y ${artists.size - 25} más.")
                }.trimEnd()
                return CommandResult(text)
            }

            val isPlay = args[0].equals("play", ignoreCase = true)
            val targetName = (if (isPlay) args.drop(1) else args).joinToString(" ").trim()
            if (targetName.isEmpty()) return CommandResult("Uso: $syntax", isError = true)

            val allArtists = ctx.libraryRepository.observeArtists("").first()
            val matched = allArtists.find { it.artistName.equals(targetName, ignoreCase = true) }
                ?: allArtists.firstOrNull { it.artistName.contains(targetName, ignoreCase = true) }
                ?: return CommandResult("Artista '$targetName' no encontrado.", isError = true)

            val tracks = ctx.libraryRepository.observeArtistSongs(matched.artistName).first()
            if (tracks.isEmpty()) return CommandResult("El artista '${matched.artistName}' no tiene pistas disponibles.")

            if (isPlay) {
                ctx.playbackController.playQueue(tracks, 0)
                return CommandResult("Reproduciendo '${matched.artistName}' (${tracks.size} canciones).")
            }

            val text = buildString {
                appendLine("Artista: ${matched.artistName} (${matched.albumCount} álbumes, ${tracks.size} canciones)")
                tracks.take(25).forEachIndexed { idx, s ->
                    appendLine("  ${idx + 1}. ${s.title} — ${s.album} [${s.format}]")
                }
            }.trimEnd()
            return CommandResult(text)
        }
    }

    private class PlaylistCommand : TerminalCommand {
        override val name = "playlist"
        override val syntax =
            "playlist <list | create \"Nombre\" | delete \"Nombre\" | show \"Nombre\" | play \"Nombre\" | add \"Nombre\" <id|consulta> | smart list | smart create \"Nombre\" [--or] [--sort plays_desc|quality_desc|date_added_desc|title_asc] [--limit N] <campo=valor ...> | smart show \"Nombre\" | smart play \"Nombre\" | smart delete \"Nombre\">"
        override val description = "Gestiona playlists manuales y playlists inteligentes basadas en reglas."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("list", "create", "play", "show", "add", "delete", "smart")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("smart", true)) {
                listOf("list", "create", "show", "play", "delete")
            } else emptyList()
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty() || args[0].equals("list", ignoreCase = true)) {
                val manual = ctx.libraryRepository.observePlaylists().first()
                val smart = ctx.libraryRepository.observeSmartPlaylists().first()
                val allSongs = ctx.libraryRepository.getAllSongsSnapshot()
                val text = buildString {
                    appendLine("=== Playlists Manuales (${manual.size}) ===")
                    if (manual.isEmpty()) appendLine("  (ninguna)")
                    manual.forEach { appendLine("• ${it.name} (${it.songCount} canciones)") }
                    appendLine("=== Playlists Inteligentes (${smart.size}) ===")
                    smart.forEach { sp ->
                        val count = SmartPlaylistEvaluator.evaluate(sp, allSongs).size
                        val tag = if (sp.isBuiltIn) "integrada" else "propia"
                        appendLine("• ${sp.name} ($count pistas, $tag) — ${sp.rulesSummary()}")
                    }
                }.trimEnd()
                return CommandResult(text)
            }

            return when (args[0].lowercase()) {
                "create" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    if (name.isEmpty()) return CommandResult("Indica el nombre de la playlist.", isError = true)
                    ctx.libraryRepository.createPlaylist(name)
                    CommandResult("Playlist '$name' creada.")
                }

                "delete" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    val pl = ctx.libraryRepository.getPlaylistByName(name)
                        ?: return CommandResult("Playlist '$name' no encontrada.", isError = true)
                    ctx.libraryRepository.deletePlaylist(pl.id)
                    CommandResult("Playlist '${pl.name}' eliminada.")
                }

                "show" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    val pl = ctx.libraryRepository.getPlaylistByName(name)
                        ?: return CommandResult("Playlist '$name' no encontrada.", isError = true)
                    val songs = ctx.libraryRepository.getPlaylistSongsSnapshot(pl.id)
                    if (songs.isEmpty()) return CommandResult("La playlist '${pl.name}' está vacía.")
                    val text = buildString {
                        appendLine("Playlist '${pl.name}' (${songs.size} canciones):")
                        songs.forEachIndexed { i, s -> appendLine("  ${i + 1}. ${s.title} — ${s.artist}") }
                    }.trimEnd()
                    CommandResult(text)
                }

                "play" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    val pl = ctx.libraryRepository.getPlaylistByName(name)
                    if (pl != null) {
                        val songs = ctx.libraryRepository.getPlaylistSongsSnapshot(pl.id)
                        if (songs.isEmpty()) return CommandResult("La playlist '${pl.name}' está vacía.", isError = true)
                        ctx.playbackController.playQueue(songs, 0)
                        return CommandResult("Reproduciendo playlist '${pl.name}' (${songs.size} pistas).")
                    }
                    val smart = ctx.libraryRepository.getSmartPlaylistByName(name)
                        ?: return CommandResult("Playlist '$name' no encontrada.", isError = true)
                    val songs = ctx.libraryRepository.evaluateSmartPlaylistNow(smart)
                    if (songs.isEmpty()) return CommandResult("La playlist inteligente '${smart.name}' no tiene coincidencias.", isError = true)
                    ctx.playbackController.playQueue(songs, 0)
                    CommandResult("Reproduciendo playlist inteligente '${smart.name}' (${songs.size} pistas).")
                }

                "add" -> {
                    if (args.size < 3) return CommandResult("Uso: playlist add \"Nombre\" <songId|consulta>", isError = true)
                    val plName = args[1]
                    val pl = ctx.libraryRepository.getPlaylistByName(plName)
                        ?: return CommandResult("Playlist '$plName' no encontrada.", isError = true)
                    val target = args.drop(2).joinToString(" ").trim()
                    val byId = target.toLongOrNull()?.let { ctx.libraryRepository.getSongById(it) }
                    val song = byId ?: ctx.libraryRepository.searchSongs(target, limit = 1).firstOrNull()
                        ?: return CommandResult("No se encontró ninguna canción para '$target'.", isError = true)
                    ctx.libraryRepository.addSongToPlaylist(pl.id, song.id)
                    CommandResult("Añadida '${song.title}' a '${pl.name}'.")
                }

                "smart" -> executeSmartSubcommand(args.drop(1), ctx)
                else -> CommandResult("Subcomando desconocido. Uso: $syntax", isError = true)
            }
        }

        private suspend fun executeSmartSubcommand(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "list"
            return when (sub) {
                "list" -> {
                    val smart = ctx.libraryRepository.observeSmartPlaylists().first()
                    val songs = ctx.libraryRepository.getAllSongsSnapshot()
                    val text = buildString {
                        appendLine("=== Playlists Inteligentes ===")
                        smart.forEach { sp ->
                            val count = SmartPlaylistEvaluator.evaluate(sp, songs).size
                            appendLine("• ${sp.name} ($count pistas) — ${sp.rulesSummary()}")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "create" -> {
                    val name = args.getOrNull(1)?.trim()
                        ?: return CommandResult("Uso: playlist smart create \"Nombre\" [--or] [--sort ...] [--limit N] <reglas...>", isError = true)
                    var matchAll = true
                    var sortBy = SmartSortBy.QUALITY_DESC
                    var limit = 100
                    val rules = mutableListOf<SmartRule>()

                    var i = 2
                    while (i < args.size) {
                        val tok = args[i]
                        when {
                            tok.equals("--or", true) -> matchAll = false
                            tok.equals("--and", true) -> matchAll = true
                            tok.equals("--sort", true) && i + 1 < args.size -> {
                                sortBy = SmartSortBy.fromKey(args[++i])
                            }
                            tok.equals("--limit", true) && i + 1 < args.size -> {
                                limit = (args[++i].toIntOrNull() ?: 100).coerceIn(1, 1000)
                            }
                            else -> {
                                val parsed = SmartPlaylistEvaluator.parseRuleExpression(tok)
                                    ?: return CommandResult(
                                        "Regla inválida '$tok'. Ejemplos: format=FLAC samplerate>=96000 artist~\"Pink\" favorite=true",
                                        isError = true
                                    )
                                rules += parsed
                            }
                        }
                        i++
                    }

                    if (rules.isEmpty()) {
                        return CommandResult("Debes especificar al menos una regla. Ej: format=FLAC", isError = true)
                    }
                    val sp = SmartPlaylist(
                        name = name,
                        matchAll = matchAll,
                        rules = rules,
                        sortBy = sortBy,
                        limitCount = limit,
                        isBuiltIn = false
                    )
                    ctx.libraryRepository.saveSmartPlaylist(sp)
                    val matched = ctx.libraryRepository.evaluateSmartPlaylistNow(sp)
                    CommandResult("Playlist inteligente '$name' guardada (${matched.size} pistas coinciden ahora).")
                }

                "show" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    val sp = ctx.libraryRepository.getSmartPlaylistByName(name)
                        ?: return CommandResult("Playlist inteligente '$name' no encontrada.", isError = true)
                    val songs = ctx.libraryRepository.evaluateSmartPlaylistNow(sp)
                    val text = buildString {
                        appendLine("Playlist inteligente '${sp.name}' (${songs.size} pistas)")
                        appendLine("Reglas: ${sp.rulesSummary()}")
                        songs.take(25).forEachIndexed { idx, s ->
                            appendLine("  ${idx + 1}. ${s.title} — ${s.artist} [${s.formatInfo().toDisplayBadge()}]")
                        }
                    }.trimEnd()
                    CommandResult(text)
                }

                "play" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    val sp = ctx.libraryRepository.getSmartPlaylistByName(name)
                        ?: return CommandResult("Playlist inteligente '$name' no encontrada.", isError = true)
                    val songs = ctx.libraryRepository.evaluateSmartPlaylistNow(sp)
                    if (songs.isEmpty()) return CommandResult("Sin coincidencias para '${sp.name}'.", isError = true)
                    ctx.playbackController.playQueue(songs, 0)
                    CommandResult("Reproduciendo '${sp.name}' (${songs.size} pistas).")
                }

                "delete" -> {
                    val name = args.drop(1).joinToString(" ").trim()
                    val deleted = ctx.libraryRepository.deleteSmartPlaylistByName(name)
                    if (deleted) CommandResult("Playlist inteligente '$name' eliminada.")
                    else CommandResult("No se encontró playlist inteligente propia con nombre '$name'.", isError = true)
                }

                else -> CommandResult("Subcomando smart desconocido '$sub'.", isError = true)
            }
        }
    }

    private class ExportCommand : TerminalCommand {
        override val name = "export"
        override val syntax = "export <eq|lyrics|library|stats|playlist \"Nombre\"> [archivo]"
        override val description = "Exporta configuraciones, catálogo, estadísticas o playlists a archivos locales en JSON/TXT."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("eq", "lyrics", "library", "stats", "playlist")
                .filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (args.isEmpty()) return CommandResult("Uso: $syntax", isError = true)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val type = args[0].lowercase()
            return when (type) {
                "eq" -> {
                    val eq = ctx.eqRepository.eqState.value
                    val preset = com.example.model.EqPreset(
                        name = eq.presetName,
                        bandCount = eq.bandCount,
                        bands = eq.bands,
                        preampDb = eq.preampDb,
                        bassBoostPercent = eq.bassBoostPercent,
                        virtualizerPercent = eq.virtualizerPercent
                    )
                    val fileName = args.getOrNull(1) ?: "zephyr_eq_$stamp.json"
                    val file = ctx.backupManager.exportTextToLocalFile(fileName, EqPresetCodec.exportPresetJson(preset))
                    CommandResult("EQ exportado a: ${file.absolutePath}")
                }

                "lyrics" -> {
                    val settings = ctx.settingsRepository.getCurrentSettings()
                    val obj = JSONObject().apply {
                        put("activePreset", settings.lyrics.presetName)
                        put("customPresets", JSONArray(LyricsPresetCodec.encodePresets(settings.customLyricsPresets)))
                        put("offsets", JSONObject(LyricsPresetCodec.encodeOffsets(settings.lyricsSongOffsets)))
                    }
                    val fileName = args.getOrNull(1) ?: "zephyr_lyrics_$stamp.json"
                    val file = ctx.backupManager.exportTextToLocalFile(fileName, obj.toString(2))
                    CommandResult("Configuración de letras exportada a: ${file.absolutePath}")
                }

                "library" -> {
                    val songs = ctx.libraryRepository.getAllSongsSnapshot()
                    val arr = JSONArray()
                    songs.forEach { s ->
                        arr.put(
                            JSONObject()
                                .put("id", s.id)
                                .put("title", s.title)
                                .put("artist", s.artist)
                                .put("album", s.album)
                                .put("albumArtist", s.albumArtist)
                                .put("genre", s.genre)
                                .put("composer", s.composer)
                                .put("trackNumber", s.trackNumber)
                                .put("discNumber", s.discNumber)
                                .put("year", s.year)
                                .put("format", s.format)
                                .put("sampleRate", s.sampleRate)
                                .put("bitDepth", s.bitDepth)
                                .put("bitrateKbps", s.bitrateKbps)
                                .put("durationMs", s.durationMs)
                                .put("playCount", s.playCount)
                                .put("uri", s.uri)
                        )
                    }
                    val fileName = args.getOrNull(1) ?: "zephyr_library_$stamp.json"
                    val file = ctx.backupManager.exportTextToLocalFile(fileName, arr.toString(2))
                    CommandResult("Catálogo (${songs.size} pistas) exportado a: ${file.absolutePath}")
                }

                "stats" -> {
                    val summary = ctx.libraryRepository.observeListeningStats().first()
                    val topSongs = ctx.libraryRepository.observeTopSongs(25).first()
                    val topArtists = ctx.libraryRepository.observeTopArtists(15).first()
                    val obj = JSONObject().apply {
                        put("totalSongs", summary.totalSongs)
                        put("totalPlays", summary.totalPlays)
                        put("totalListenedMs", summary.totalListenedMs)
                        put("playedSongsCount", summary.playedUniqueSongs)
                        put("topSongs", JSONArray().apply {
                            topSongs.forEach {
                                put(JSONObject().put("title", it.title).put("artist", it.artist).put("plays", it.playCount))
                            }
                        })
                        put("topArtists", JSONArray().apply {
                            topArtists.forEach {
                                put(JSONObject().put("artist", it.artistName).put("plays", it.totalPlays))
                            }
                        })
                    }
                    val fileName = args.getOrNull(1) ?: "zephyr_stats_$stamp.json"
                    val file = ctx.backupManager.exportTextToLocalFile(fileName, obj.toString(2))
                    CommandResult("Estadísticas exportadas a: ${file.absolutePath}")
                }

                "playlist" -> {
                    val name = args.getOrNull(1) ?: return CommandResult("Indica el nombre de la playlist.", isError = true)
                    val manual = ctx.libraryRepository.getPlaylistByName(name)
                    val songs = if (manual != null) {
                        ctx.libraryRepository.getPlaylistSongsSnapshot(manual.id)
                    } else {
                        val smart = ctx.libraryRepository.getSmartPlaylistByName(name)
                            ?: return CommandResult("Playlist '$name' no encontrada.", isError = true)
                        ctx.libraryRepository.evaluateSmartPlaylistNow(smart)
                    }
                    val m3u = buildString {
                        appendLine("#EXTM3U")
                        appendLine("#PLAYLIST:$name")
                        songs.forEach { s ->
                            appendLine("#EXTINF:${s.durationMs / 1000},${s.artist} - ${s.title}")
                            appendLine(s.uri)
                        }
                    }
                    val safeFile = args.getOrNull(2) ?: "${name.replace(" ", "_")}.m3u"
                    val file = ctx.backupManager.exportTextToLocalFile(safeFile, m3u)
                    CommandResult("Playlist '$name' (${songs.size} pistas) exportada a: ${file.absolutePath}")
                }

                else -> CommandResult("Tipo de exportación desconocido '$type'. Uso: $syntax", isError = true)
            }
        }
    }

    private class BackupCommand : TerminalCommand {
        override val name = "backup"
        override val syntax = "backup [nombre_archivo.json]"
        override val description = "Crea una copia de seguridad completa en JSON (ajustes, letras, EQ y playlists)."

        override fun autocomplete(args: List<String>): List<String> =
            if (args.size == 1) listOf("zephyr_backup.json") else emptyList()

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val file = ctx.backupManager.saveBackupToLocalFile(args.firstOrNull())
            return CommandResult("Respaldo JSON guardado: ${file.name} (${formatBytes(file.length())})\nRuta: ${file.absolutePath}")
        }
    }

    private class RestoreCommand : TerminalCommand {
        override val name = "restore"
        override val syntax = "restore <archivo.json | latest | list>"
        override val description = "Restaura ajustes, playlists y preferencias desde un respaldo JSON local."

        override fun autocomplete(args: List<String>): List<String> =
            if (args.size == 1) listOf("latest", "list") else emptyList()

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val target = args.firstOrNull() ?: "latest"
            if (target.equals("list", ignoreCase = true)) {
                val files = ctx.backupManager.listLocalBackups()
                if (files.isEmpty()) return CommandResult("No hay respaldos locales guardados todavía.")
                val text = buildString {
                    appendLine("Respaldos locales disponibles (${files.size}):")
                    files.forEach { f -> appendLine("• ${f.name} (${formatBytes(f.length())})") }
                }.trimEnd()
                return CommandResult(text)
            }
            val report = ctx.backupManager.restoreBackupFromLocalFile(target)
            return CommandResult(report.message, isError = !report.success)
        }
    }

    private fun formatListeningDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        return if (hours > 0) "${hours}h ${mins}m" else "${mins}m ${totalSec % 60L}s"
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824L -> String.format("%.2f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format("%.1f MB", bytes / 1_048_576.0)
            bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}
