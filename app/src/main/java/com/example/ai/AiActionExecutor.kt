// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import com.example.audio.PlaybackController
import com.example.data.repository.LibraryRepository
import com.example.model.AiAction
import com.example.model.AiCatalogAlbum
import com.example.model.AiCatalogIndex
import com.example.model.AiCatalogSong
import com.example.model.AiDisambiguationCandidate
import com.example.model.AiDisambiguationPrompt
import com.example.model.AiExecutionReceipt
import com.example.model.AiPendingPlaylistConfirmation
import com.example.model.AiPlaylistItemSpec
import com.example.model.AiQueueSnapshot
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface AiActionExecutionResult {
    data class Executed(
        val receipt: AiExecutionReceipt,
        val snapshotBefore: AiQueueSnapshot? = null
    ) : AiActionExecutionResult

    data class NeedsDisambiguation(
        val prompt: AiDisambiguationPrompt
    ) : AiActionExecutionResult

    data class NeedsPlaylistConfirmation(
        val confirmation: AiPendingPlaylistConfirmation
    ) : AiActionExecutionResult

    data class Failed(
        val message: String
    ) : AiActionExecutionResult
}

/**
 * Ejecuta acciones validadas por lista blanca sobre Room (`LibraryRepository`) y `PlaybackController`:
 * - Room y búsqueda difusa corren en Dispatchers.IO / Default.
 * - TODAS las llamadas a `PlaybackController` / `MediaController` se ejecutan en `Dispatchers.Main.immediate`.
 * - Nunca adivina en empates (`Ambiguous` -> botones para elegir) ni inventa pistas (`NotFound`).
 * - Nunca crea playlists automáticamente sin confirmación previa.
 */
class AiActionExecutor(
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController
) {
    suspend fun execute(
        action: AiAction,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        return when (action) {
            is AiAction.PlayAlbum -> executePlayAlbum(action, catalog)
            is AiAction.PlayArtist -> executePlayArtist(action, catalog)
            is AiAction.PlaySong -> executePlaySong(action, catalog)
            is AiAction.CreateQueue -> executeCreateQueue(action, catalog)
            is AiAction.AddToQueue -> executeAddToQueue(action, catalog)
            is AiAction.PlayNext -> executePlayNext(action, catalog)
            is AiAction.ToggleShuffle -> executeToggleShuffle(action)
            AiAction.Pause -> {
                onMain { playbackController.pause() }
                AiActionExecutionResult.Executed(
                    receipt = AiExecutionReceipt(
                        summary = "Reproducción pausada.",
                        actionType = AiAction.TYPE_PAUSE
                    )
                )
            }
            AiAction.Resume -> {
                onMain { playbackController.play() }
                AiActionExecutionResult.Executed(
                    receipt = AiExecutionReceipt(
                        summary = "Reproducción reanudada.",
                        actionType = AiAction.TYPE_RESUME,
                        canStop = true
                    )
                )
            }
            AiAction.Next -> {
                onMain { playbackController.next() }
                AiActionExecutionResult.Executed(
                    receipt = AiExecutionReceipt(
                        summary = "Saltando a la siguiente canción.",
                        actionType = AiAction.TYPE_NEXT,
                        canStop = true
                    )
                )
            }
            AiAction.Previous -> {
                onMain { playbackController.previous() }
                AiActionExecutionResult.Executed(
                    receipt = AiExecutionReceipt(
                        summary = "Volviendo a la canción anterior.",
                        actionType = AiAction.TYPE_PREVIOUS,
                        canStop = true
                    )
                )
            }
            is AiAction.CreatePlaylist -> preparePlaylistConfirmation(action, catalog)
        }
    }

    suspend fun confirmCreatePlaylist(confirmation: AiPendingPlaylistConfirmation): Result<String> =
        withContext(Dispatchers.IO) {
            if (confirmation.songIds.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("No hay canciones válidas para crear la playlist.")
                )
            }
            val cleanName = confirmation.playlistName.trim().ifBlank { "Playlist Asistente" }
            val playlistId = libraryRepository.createPlaylist(
                name = cleanName,
                description = "Creada con Asistente IA de MuZicBit"
            )
            val limitedIds = confirmation.songIds.distinct().take(AiAction.MAX_ACTION_ITEMS)
            libraryRepository.reorderPlaylistSongs(playlistId, limitedIds)
            Result.success("Playlist \"$cleanName\" creada con ${limitedIds.size} canciones.")
        }

    suspend fun undoQueueChange(snapshot: AiQueueSnapshot) {
        onMain {
            if (snapshot.songs.isEmpty()) {
                playbackController.pause()
                playbackController.clearQueue()
                return@onMain
            }
            val safeIdx = snapshot.currentIndex.coerceIn(0, snapshot.songs.lastIndex)
            playbackController.playQueue(snapshot.songs, safeIdx)
            playbackController.setShuffle(snapshot.shuffleEnabled)
            if (!snapshot.wasPlaying) {
                playbackController.pause()
            }
        }
    }

    suspend fun stopPlayback() {
        onMain { playbackController.pause() }
    }

    private suspend inline fun <T> onMain(crossinline block: () -> T): T =
        withContext(Dispatchers.Main.immediate) { block() }

    private suspend fun executePlayAlbum(
        action: AiAction.PlayAlbum,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        val verifiedAlbumId = action.albumId?.takeIf { id ->
            val alb = catalog.albumsById[id] ?: return@takeIf false
            action.album.isBlank() || LibraryFuzzyMatcher.similarityScore(action.album, alb.name) >= 0.45
        }
        val match = withContext(Dispatchers.Default) {
            LibraryFuzzyMatcher.matchAlbum(
                catalog = catalog,
                albumQuery = action.album,
                artistQuery = action.artist,
                albumId = verifiedAlbumId
            )
        }
        return when (match) {
            is FuzzyMatchResult.Found -> {
                val album = match.item
                val songs = loadOrderedAlbumSongs(album)
                if (songs.isEmpty()) {
                    AiActionExecutionResult.Failed("No encontré pistas accesibles para el álbum \"${album.name}\".")
                } else {
                    val before = captureSnapshot()
                    onMain {
                        playbackController.setShuffle(false)
                        playbackController.playQueue(songs, 0)
                    }
                    AiActionExecutionResult.Executed(
                        receipt = AiExecutionReceipt(
                            summary = "Reproduciendo álbum \"${album.name}\" (${songs.size} pistas).",
                            actionType = action.typeKey,
                            canUndo = true,
                            canStop = true
                        ),
                        snapshotBefore = before
                    )
                }
            }
            is FuzzyMatchResult.Ambiguous -> {
                val candidates = match.candidates.map { alb ->
                    val artistName = catalog.artistsById[alb.artistId]?.name ?: alb.albumArtist
                    AiDisambiguationCandidate(
                        id = alb.id,
                        title = alb.name,
                        subtitle = "$artistName • ${alb.tracks} pistas" + if (alb.year > 0) " (${alb.year})" else "",
                        targetAction = AiAction.PlayAlbum(
                            albumId = alb.id,
                            album = alb.name,
                            artist = artistName
                        )
                    )
                }
                AiActionExecutionResult.NeedsDisambiguation(
                    AiDisambiguationPrompt(
                        promptText = "Encontré varios álbumes parecidos a \"${action.album.ifBlank { action.albumId.orEmpty() }}\". ¿Cuál quieres reproducir?",
                        candidates = candidates
                    )
                )
            }
            is FuzzyMatchResult.NotFound -> {
                val label = action.album.ifBlank { action.albumId.orEmpty() }.ifBlank { "ese álbum" }
                AiActionExecutionResult.Failed("No encontré \"$label\" en tu biblioteca.")
            }
        }
    }

    private suspend fun executePlayArtist(
        action: AiAction.PlayArtist,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        val verifiedArtistId = action.artistId?.takeIf { id ->
            val art = catalog.artistsById[id] ?: return@takeIf false
            action.artist.isBlank() || LibraryFuzzyMatcher.similarityScore(action.artist, art.name) >= 0.45
        }
        val match = withContext(Dispatchers.Default) {
            LibraryFuzzyMatcher.matchArtist(
                catalog = catalog,
                artistQuery = action.artist,
                artistId = verifiedArtistId
            )
        }
        return when (match) {
            is FuzzyMatchResult.Found -> {
                val artist = match.item
                val songIds = withContext(Dispatchers.Default) {
                    catalog.songs
                        .filter { it.artistId == artist.id }
                        .sortedWith(compareBy<AiCatalogSong>({ it.albumId }, { it.disc }, { it.track }, { it.id }))
                        .map { it.id }
                }
                val songs = withContext(Dispatchers.IO) {
                    libraryRepository.getSongsByIds(songIds)
                }
                if (songs.isEmpty()) {
                    AiActionExecutionResult.Failed("No encontré canciones reproducibles de \"${artist.name}\".")
                } else {
                    val before = captureSnapshot()
                    val startIdx = if (action.shuffleMode && songs.size > 1) songs.indices.random() else 0
                    onMain {
                        playbackController.setShuffle(action.shuffleMode)
                        playbackController.playQueue(songs, startIdx)
                    }
                    val modeLabel = if (action.shuffleMode) "en aleatorio" else "en orden"
                    AiActionExecutionResult.Executed(
                        receipt = AiExecutionReceipt(
                            summary = "Reproduciendo ${songs.size} canciones de ${artist.name} ($modeLabel).",
                            actionType = action.typeKey,
                            canUndo = true,
                            canStop = true
                        ),
                        snapshotBefore = before
                    )
                }
            }
            is FuzzyMatchResult.Ambiguous -> {
                val candidates = match.candidates.map { art ->
                    AiDisambiguationCandidate(
                        id = art.id,
                        title = art.name,
                        subtitle = "${art.songs} canciones • ${art.albumIds.size} álbumes",
                        targetAction = AiAction.PlayArtist(
                            artistId = art.id,
                            artist = art.name,
                            shuffleMode = action.shuffleMode
                        )
                    )
                }
                AiActionExecutionResult.NeedsDisambiguation(
                    AiDisambiguationPrompt(
                        promptText = "Encontré varios artistas parecidos a \"${action.artist}\". ¿Cuál eliges?",
                        candidates = candidates
                    )
                )
            }
            is FuzzyMatchResult.NotFound -> {
                val label = action.artist.ifBlank { action.artistId.orEmpty() }.ifBlank { "ese artista" }
                AiActionExecutionResult.Failed("No encontré \"$label\" en tu biblioteca.")
            }
        }
    }

    private suspend fun executePlaySong(
        action: AiAction.PlaySong,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        val verifiedSongId = action.songId?.takeIf { id ->
            val s = catalog.songsById[id] ?: return@takeIf false
            action.title.isBlank() || LibraryFuzzyMatcher.similarityScore(action.title, s.title) >= 0.45
        }
        val match = withContext(Dispatchers.Default) {
            LibraryFuzzyMatcher.matchSong(
                catalog = catalog,
                titleQuery = action.title,
                artistQuery = action.artist,
                songId = verifiedSongId
            )
        }
        return when (match) {
            is FuzzyMatchResult.Found -> {
                val song = withContext(Dispatchers.IO) {
                    libraryRepository.getSongsByIds(listOf(match.item.id)).firstOrNull()
                } ?: return AiActionExecutionResult.Failed(
                    "La canción \"${match.item.title}\" ya no está disponible en la base de datos."
                )
                val before = captureSnapshot()
                onMain { playbackController.playQueue(listOf(song), 0) }
                AiActionExecutionResult.Executed(
                    receipt = AiExecutionReceipt(
                        summary = "Reproduciendo \"${song.title}\" — ${song.artist}.",
                        actionType = action.typeKey,
                        canUndo = true,
                        canStop = true
                    ),
                    snapshotBefore = before
                )
            }
            is FuzzyMatchResult.Ambiguous -> {
                val candidates = match.candidates.map { s ->
                    val artistName = catalog.artistsById[s.artistId]?.name.orEmpty()
                    val albumName = catalog.albumsById[s.albumId]?.name.orEmpty()
                    AiDisambiguationCandidate(
                        id = s.id.toString(),
                        title = s.title,
                        subtitle = listOf(artistName, albumName).filter { it.isNotBlank() }.joinToString(" • "),
                        targetAction = AiAction.PlaySong(
                            songId = s.id,
                            title = s.title,
                            artist = artistName
                        )
                    )
                }
                AiActionExecutionResult.NeedsDisambiguation(
                    AiDisambiguationPrompt(
                        promptText = "Hay varias canciones parecidas a \"${action.title}\". ¿Cuál quieres escuchar?",
                        candidates = candidates
                    )
                )
            }
            is FuzzyMatchResult.NotFound -> {
                val label = action.title.ifBlank { action.songId?.toString().orEmpty() }.ifBlank { "esa canción" }
                AiActionExecutionResult.Failed("No encontré \"$label\" en tu biblioteca.")
            }
        }
    }

    private suspend fun executeCreateQueue(
        action: AiAction.CreateQueue,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        val resolution = resolveItemSpecs(action.items, catalog)
        if (resolution.ambiguousPrompt != null) {
            return AiActionExecutionResult.NeedsDisambiguation(resolution.ambiguousPrompt)
        }
        if (resolution.songs.isEmpty()) {
            val missingTxt = resolution.missingLabels.firstOrNull() ?: "elementos solicitados"
            return AiActionExecutionResult.Failed("No encontré $missingTxt en tu biblioteca.")
        }
        val before = captureSnapshot()
        onMain {
            if (action.replace || before.songs.isEmpty()) {
                playbackController.playQueue(resolution.songs, 0)
            } else {
                resolution.songs.forEach { playbackController.addToQueue(it) }
            }
        }
        val queueTitle = action.name.ifBlank { "cola generada" }
        val partialNote = if (resolution.missingLabels.isNotEmpty()) {
            " (${resolution.missingLabels.size} no encontradas)"
        } else ""
        return AiActionExecutionResult.Executed(
            receipt = AiExecutionReceipt(
                summary = "Cola \"$queueTitle\" lista con ${resolution.songs.size} canciones$partialNote.",
                actionType = action.typeKey,
                canUndo = true,
                canStop = true
            ),
            snapshotBefore = before
        )
    }

    private suspend fun executeAddToQueue(
        action: AiAction.AddToQueue,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        val resolution = resolveItemSpecs(action.items, catalog)
        if (resolution.ambiguousPrompt != null) {
            return AiActionExecutionResult.NeedsDisambiguation(resolution.ambiguousPrompt)
        }
        if (resolution.songs.isEmpty()) {
            return AiActionExecutionResult.Failed("No encontré esas canciones en tu biblioteca para añadirlas a la cola.")
        }
        val before = captureSnapshot()
        onMain {
            if (before.songs.isEmpty()) {
                playbackController.playQueue(resolution.songs, 0)
            } else {
                resolution.songs.forEach { playbackController.addToQueue(it) }
            }
        }
        return AiActionExecutionResult.Executed(
            receipt = AiExecutionReceipt(
                summary = "Añadidas ${resolution.songs.size} canciones al final de la cola.",
                actionType = action.typeKey,
                canUndo = true,
                canStop = false
            ),
            snapshotBefore = before
        )
    }

    private suspend fun executePlayNext(
        action: AiAction.PlayNext,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        val resolution = resolveItemSpecs(action.items, catalog)
        if (resolution.ambiguousPrompt != null) {
            return AiActionExecutionResult.NeedsDisambiguation(resolution.ambiguousPrompt)
        }
        if (resolution.songs.isEmpty()) {
            return AiActionExecutionResult.Failed("No encontré esas canciones en tu biblioteca.")
        }
        val before = captureSnapshot()
        onMain {
            if (before.songs.isEmpty()) {
                playbackController.playQueue(resolution.songs, 0)
            } else {
                resolution.songs.asReversed().forEach { playbackController.playNextInQueue(it) }
            }
        }
        return AiActionExecutionResult.Executed(
            receipt = AiExecutionReceipt(
                summary = "Programadas ${resolution.songs.size} canciones para sonar a continuación.",
                actionType = action.typeKey,
                canUndo = true,
                canStop = false
            ),
            snapshotBefore = before
        )
    }

    private suspend fun executeToggleShuffle(action: AiAction.ToggleShuffle): AiActionExecutionResult {
        val before = captureSnapshot()
        val nextValue = action.value ?: !before.shuffleEnabled
        onMain { playbackController.setShuffle(nextValue) }
        return AiActionExecutionResult.Executed(
            receipt = AiExecutionReceipt(
                summary = if (nextValue) "Modo aleatorio activado." else "Modo aleatorio desactivado.",
                actionType = action.typeKey,
                canUndo = false,
                canStop = false
            ),
            snapshotBefore = before
        )
    }

    private suspend fun preparePlaylistConfirmation(
        action: AiAction.CreatePlaylist,
        catalog: AiCatalogIndex
    ): AiActionExecutionResult {
        val resolution = resolveItemSpecs(action.items, catalog)
        if (resolution.songs.isEmpty()) {
            return AiActionExecutionResult.Failed("No encontré ninguna de las canciones solicitadas en tu biblioteca para crear la playlist.")
        }
        val cleanName = action.name.trim().ifBlank { "Playlist Asistente" }
        return AiActionExecutionResult.NeedsPlaylistConfirmation(
            AiPendingPlaylistConfirmation(
                playlistName = cleanName,
                songIds = resolution.songs.map { it.id }.distinct().take(AiAction.MAX_ACTION_ITEMS),
                previewLabels = resolution.songs.take(8).map { "${it.title} — ${it.artist}" },
                missingLabels = resolution.missingLabels
            )
        )
    }

    private suspend fun loadOrderedAlbumSongs(album: AiCatalogAlbum): List<Song> =
        withContext(Dispatchers.IO) {
            libraryRepository.getSongsByIds(album.songIds)
                .sortedWith(
                    compareBy<Song>({ it.discNumber.coerceAtLeast(1) }, { it.trackNumber.coerceAtLeast(0) }, { it.title })
                )
        }

    private data class ItemResolution(
        val songs: List<Song>,
        val missingLabels: List<String>,
        val ambiguousPrompt: AiDisambiguationPrompt? = null
    )

    private suspend fun resolveItemSpecs(
        items: List<AiPlaylistItemSpec>,
        catalog: AiCatalogIndex
    ): ItemResolution {
        val capped = items.take(AiAction.MAX_ACTION_ITEMS)
        if (capped.isEmpty()) return ItemResolution(emptyList(), emptyList())

        val (resolvedIds, missing, ambiguous) = withContext(Dispatchers.Default) {
            val ids = LinkedHashSet<Long>()
            val missed = mutableListOf<String>()
            var ambPrompt: AiDisambiguationPrompt? = null

            for (spec in capped) {
                if (ids.size >= AiAction.MAX_ACTION_ITEMS) break
                // 1. Coincidencia directa por songId verificada
                val validDirectId = spec.songId?.takeIf { id ->
                    val s = catalog.songsById[id] ?: return@takeIf false
                    spec.title.isBlank() || LibraryFuzzyMatcher.similarityScore(spec.title, s.title) >= 0.45
                }
                if (validDirectId != null) {
                    ids.add(validDirectId)
                    continue
                }
                // 2. Si solo especificó álbum (sin título de canción), expande el álbum completo
                if (spec.title.isBlank() && spec.album.isNotBlank()) {
                    when (val albMatch = LibraryFuzzyMatcher.matchAlbum(catalog, spec.album, spec.artist)) {
                        is FuzzyMatchResult.Found -> albMatch.item.songIds.forEach { id ->
                            if (ids.size < AiAction.MAX_ACTION_ITEMS) ids.add(id)
                        }
                        is FuzzyMatchResult.Ambiguous -> {
                            if (capped.size == 1) {
                                ambPrompt = AiDisambiguationPrompt(
                                    promptText = "Varios álbumes coinciden con \"${spec.album}\". ¿Cuál eliges?",
                                    candidates = albMatch.candidates.map { alb ->
                                        val artName = catalog.artistsById[alb.artistId]?.name ?: alb.albumArtist
                                        AiDisambiguationCandidate(
                                            id = alb.id,
                                            title = alb.name,
                                            subtitle = "$artName • ${alb.tracks} pistas",
                                            targetAction = AiAction.CreateQueue(
                                                name = alb.name,
                                                items = alb.songIds.map { AiPlaylistItemSpec(songId = it) },
                                                replace = true
                                            )
                                        )
                                    }
                                )
                                break
                            }
                            albMatch.candidates.firstOrNull()?.songIds?.forEach { id ->
                                if (ids.size < AiAction.MAX_ACTION_ITEMS) ids.add(id)
                            }
                        }
                        is FuzzyMatchResult.NotFound -> missed += spec.label()
                    }
                    continue
                }

                // 3. Coincidencia por canción (+ artista/álbum opcionales)
                if (spec.title.isNotBlank()) {
                    when (val songMatch = LibraryFuzzyMatcher.matchSong(catalog, spec.title, spec.artist, spec.album, validDirectId)) {
                        is FuzzyMatchResult.Found -> ids.add(songMatch.item.id)
                        is FuzzyMatchResult.Ambiguous -> {
                            if (capped.size == 1) {
                                ambPrompt = AiDisambiguationPrompt(
                                    promptText = "Varias canciones coinciden con \"${spec.title}\". ¿Cuál quieres?",
                                    candidates = songMatch.candidates.map { s ->
                                        val artName = catalog.artistsById[s.artistId]?.name.orEmpty()
                                        AiDisambiguationCandidate(
                                            id = s.id.toString(),
                                            title = s.title,
                                            subtitle = artName,
                                            targetAction = AiAction.PlaySong(songId = s.id, title = s.title, artist = artName)
                                        )
                                    }
                                )
                                break
                            }
                            songMatch.candidates.firstOrNull()?.let { ids.add(it.id) }
                        }
                        is FuzzyMatchResult.NotFound -> missed += spec.label()
                    }
                    continue
                }

                // 4. Si solo especificó artista
                if (spec.artist.isNotBlank()) {
                    when (val artMatch = LibraryFuzzyMatcher.matchArtist(catalog, spec.artist)) {
                        is FuzzyMatchResult.Found -> {
                            catalog.songs
                                .filter { it.artistId == artMatch.item.id }
                                .take(25)
                                .forEach { s ->
                                    if (ids.size < AiAction.MAX_ACTION_ITEMS) ids.add(s.id)
                                }
                        }
                        else -> missed += spec.label()
                    }
                }
            }
            Triple(ids, missed, ambPrompt)
        }

        if (ambiguous != null) {
            return ItemResolution(emptyList(), emptyList(), ambiguous)
        }

        val songs = if (resolvedIds.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { libraryRepository.getSongsByIds(resolvedIds) }
        }
        return ItemResolution(songs = songs, missingLabels = missing)
    }

    private fun captureSnapshot(): AiQueueSnapshot {
        val state = playbackController.uiState.value
        return AiQueueSnapshot(
            songs = state.queue,
            currentIndex = state.currentIndex,
            shuffleEnabled = state.shuffleEnabled,
            wasPlaying = state.isPlaying
        )
    }
}
