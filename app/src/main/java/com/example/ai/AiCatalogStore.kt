// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import com.example.data.repository.LibraryRepository
import com.example.model.AiCatalogAlbum
import com.example.model.AiCatalogArtist
import com.example.model.AiCatalogCounts
import com.example.model.AiCatalogGenre
import com.example.model.AiCatalogIndex
import com.example.model.AiCatalogSong
import com.example.model.AiCatalogStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader

/**
 * Almacén en disco y memoria del índice de catálogo IA (`filesDir/ai/catalog.json`).
 * Lee el JSON mediante `android.util.JsonReader` en streaming sin cargar cadenas gigantes.
 */
class AiCatalogStore(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val builder: AiCatalogBuilder,
    autoObserveLibrary: Boolean = true
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rebuildMutex = Mutex()

    private val _catalog = MutableStateFlow(AiCatalogIndex())
    val catalog: StateFlow<AiCatalogIndex> = _catalog.asStateFlow()

    private val _status = MutableStateFlow(AiCatalogStatus())
    val status: StateFlow<AiCatalogStatus> = _status.asStateFlow()

    val catalogFile: File
        get() = File(File(context.filesDir, "ai"), "catalog.json")

    init {
        if (autoObserveLibrary) {
            scope.launch {
                loadFromDiskIfExists()
                combine(
                    libraryRepository.observeSongCount().distinctUntilChanged(),
                    libraryRepository.observeAllRatings()
                ) { count, ratings ->
                    count to ratings.size
                }
                    .distinctUntilChanged()
                    .collectLatest {
                        delay(450L)
                        rebuildNow()
                    }
            }
        }
    }

    suspend fun loadFromDiskIfExists(): AiCatalogIndex? = withContext(Dispatchers.IO) {
        val file = catalogFile
        if (!file.exists() || file.length() <= 0L) return@withContext null
        val parsed = runCatching { readCatalogStreaming(file) }.getOrNull() ?: return@withContext null
        _catalog.value = parsed
        _status.value = AiCatalogStatus(
            ready = true,
            building = false,
            counts = parsed.counts,
            fileSizeBytes = file.length(),
            generatedAtMs = parsed.generatedAtMs,
            libraryHash = parsed.libraryHash,
            processedSongs = parsed.counts.songs,
            totalSongs = parsed.counts.songs
        )
        parsed
    }

    suspend fun ensureLoadedOrBuild(): AiCatalogIndex {
        val current = _catalog.value
        if (_status.value.ready && current.counts.songs >= 0 && catalogFile.exists()) {
            return current
        }
        loadFromDiskIfExists()?.let { return it }
        return rebuildNow()
    }

    suspend fun rebuildNow(): AiCatalogIndex = rebuildMutex.withLock {
        withContext(Dispatchers.IO) {
            _status.value = _status.value.copy(
                building = true,
                errorMessage = null
            )
            runCatching {
                val lookup = libraryRepository.getRatingLookupSnapshot()
                val out = builder.buildAndWriteCatalog(
                    targetFile = catalogFile,
                    ratingLookup = lookup
                ) { processed, total ->
                    _status.value = _status.value.copy(
                        building = true,
                        processedSongs = processed,
                        totalSongs = total
                    )
                }
                _catalog.value = out.index
                _status.value = AiCatalogStatus(
                    ready = true,
                    building = false,
                    counts = out.index.counts,
                    fileSizeBytes = out.fileSizeBytes,
                    generatedAtMs = out.index.generatedAtMs,
                    libraryHash = out.index.libraryHash,
                    processedSongs = out.index.counts.songs,
                    totalSongs = out.index.counts.songs
                )
                out.index
            }.getOrElse { err ->
                _status.value = _status.value.copy(
                    building = false,
                    errorMessage = err.message ?: "Error al reconstruir el catálogo local."
                )
                _catalog.value
            }
        }
    }

    suspend fun exportCatalogToUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val file = catalogFile
            if (!file.exists()) {
                rebuildNow()
            }
            val bytes = catalogFile.length()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(catalogFile).use { input ->
                    input.copyTo(out)
                }
            } ?: error("No se pudo abrir el destino para exportar el catálogo.")
            bytes
        }
    }

    suspend fun exportCatalogToInternalFile(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!catalogFile.exists()) {
                rebuildNow()
            }
            val exportsDir = File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }
            val dest = File(exportsDir, "muzicbit_ai_catalog.json")
            catalogFile.copyTo(dest, overwrite = true)
            dest
        }
    }

    companion object {
        fun readCatalogStreaming(file: File): AiCatalogIndex {
            var schema = 1
            var generatedAtMs = 0L
            var libraryHash = ""
            var counts = AiCatalogCounts()
            val genres = mutableListOf<AiCatalogGenre>()
            val artists = mutableListOf<AiCatalogArtist>()
            val albums = mutableListOf<AiCatalogAlbum>()
            val songs = mutableListOf<AiCatalogSong>()

            FileInputStream(file).use { fis ->
                BufferedInputStream(fis, 16 * 1024).use { bis ->
                    InputStreamReader(bis, Charsets.UTF_8).use { isr ->
                        JsonReader(isr).use { jr ->
                            jr.beginObject()
                            while (jr.hasNext()) {
                                when (jr.nextName()) {
                                    "schema" -> schema = jr.nextInt()
                                    "generatedAt" -> generatedAtMs = jr.nextLong()
                                    "libraryHash" -> libraryHash = jr.nextString()
                                    "counts" -> counts = readCounts(jr)
                                    "genres" -> {
                                        jr.beginArray()
                                        while (jr.hasNext()) genres += readGenre(jr)
                                        jr.endArray()
                                    }
                                    "artists" -> {
                                        jr.beginArray()
                                        while (jr.hasNext()) artists += readArtist(jr)
                                        jr.endArray()
                                    }
                                    "albums" -> {
                                        jr.beginArray()
                                        while (jr.hasNext()) albums += readAlbum(jr)
                                        jr.endArray()
                                    }
                                    "songs" -> {
                                        jr.beginArray()
                                        while (jr.hasNext()) songs += readSong(jr)
                                        jr.endArray()
                                    }
                                    else -> jr.skipValue()
                                }
                            }
                            jr.endObject()
                        }
                    }
                }
            }

            return AiCatalogIndex(
                schema = schema,
                generatedAtMs = generatedAtMs,
                libraryHash = libraryHash,
                counts = counts,
                genres = genres,
                artists = artists,
                albums = albums,
                songs = songs
            )
        }

        private fun readCounts(jr: JsonReader): AiCatalogCounts {
            var s = 0
            var b = 0
            var a = 0
            jr.beginObject()
            while (jr.hasNext()) {
                when (jr.nextName()) {
                    "songs" -> s = jr.nextInt()
                    "albums" -> b = jr.nextInt()
                    "artists" -> a = jr.nextInt()
                    else -> jr.skipValue()
                }
            }
            jr.endObject()
            return AiCatalogCounts(songs = s, albums = b, artists = a)
        }

        private fun readGenre(jr: JsonReader): AiCatalogGenre {
            var name = ""
            var songs = 0
            jr.beginObject()
            while (jr.hasNext()) {
                when (jr.nextName()) {
                    "name" -> name = jr.nextString()
                    "songs" -> songs = jr.nextInt()
                    else -> jr.skipValue()
                }
            }
            jr.endObject()
            return AiCatalogGenre(name = name, songs = songs)
        }

        private fun readArtist(jr: JsonReader): AiCatalogArtist {
            var id = ""
            var name = ""
            var nameNorm = ""
            var songs = 0
            val albumIds = mutableListOf<String>()
            val genres = mutableListOf<String>()
            jr.beginObject()
            while (jr.hasNext()) {
                when (jr.nextName()) {
                    "id" -> id = jr.nextString()
                    "name" -> name = jr.nextString()
                    "nameNorm" -> nameNorm = jr.nextString()
                    "songs" -> songs = jr.nextInt()
                    "albumIds" -> {
                        jr.beginArray()
                        while (jr.hasNext()) albumIds += jr.nextString()
                        jr.endArray()
                    }
                    "genres" -> {
                        jr.beginArray()
                        while (jr.hasNext()) genres += jr.nextString()
                        jr.endArray()
                    }
                    else -> jr.skipValue()
                }
            }
            jr.endObject()
            return AiCatalogArtist(
                id = id,
                name = name,
                nameNorm = nameNorm,
                songs = songs,
                albumIds = albumIds,
                genres = genres
            )
        }

        private fun readAlbum(jr: JsonReader): AiCatalogAlbum {
            var id = ""
            var name = ""
            var nameNorm = ""
            var artistId = ""
            var albumArtist = ""
            var year = 0
            var tracks = 0
            val songIds = mutableListOf<Long>()
            jr.beginObject()
            while (jr.hasNext()) {
                when (jr.nextName()) {
                    "id" -> id = jr.nextString()
                    "name" -> name = jr.nextString()
                    "nameNorm" -> nameNorm = jr.nextString()
                    "artistId" -> artistId = jr.nextString()
                    "albumArtist" -> albumArtist = jr.nextString()
                    "year" -> year = jr.nextInt()
                    "tracks" -> tracks = jr.nextInt()
                    "songIds" -> {
                        jr.beginArray()
                        while (jr.hasNext()) songIds += jr.nextLong()
                        jr.endArray()
                    }
                    else -> jr.skipValue()
                }
            }
            jr.endObject()
            return AiCatalogAlbum(
                id = id,
                name = name,
                nameNorm = nameNorm,
                artistId = artistId,
                albumArtist = albumArtist,
                year = year,
                tracks = tracks,
                songIds = songIds
            )
        }

        private fun readSong(jr: JsonReader): AiCatalogSong {
            var id = 0L
            var title = ""
            var titleNorm = ""
            var artistId = ""
            var albumId = ""
            var track = 0
            var disc = 1
            var durationMs = 0L
            var genre = ""
            var rating = 0.0
            var playCount = 0
            var isSingle = false
            var isFavorite = false
            jr.beginObject()
            while (jr.hasNext()) {
                when (jr.nextName()) {
                    "id" -> id = jr.nextLong()
                    "title" -> title = jr.nextString()
                    "titleNorm" -> titleNorm = jr.nextString()
                    "artistId" -> artistId = jr.nextString()
                    "albumId" -> albumId = jr.nextString()
                    "track" -> track = jr.nextInt()
                    "disc" -> disc = jr.nextInt()
                    "durationMs" -> durationMs = jr.nextLong()
                    "genre" -> genre = jr.nextString()
                    "rating" -> rating = jr.nextDouble()
                    "playCount" -> playCount = jr.nextInt()
                    "isSingle" -> isSingle = jr.nextBoolean()
                    "isFavorite" -> isFavorite = jr.nextBoolean()
                    else -> jr.skipValue()
                }
            }
            jr.endObject()
            return AiCatalogSong(
                id = id,
                title = title,
                titleNorm = titleNorm,
                artistId = artistId,
                albumId = albumId,
                track = track,
                disc = disc,
                durationMs = durationMs,
                genre = genre,
                rating = rating,
                playCount = playCount,
                isSingle = isSingle,
                isFavorite = isFavorite
            )
        }
    }
}
