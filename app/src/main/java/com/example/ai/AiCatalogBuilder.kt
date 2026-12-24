// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import android.util.JsonWriter
import com.example.data.db.AlbumReleaseTypeDao
import com.example.data.db.SongDao
import com.example.model.AiCatalogAlbum
import com.example.model.AiCatalogArtist
import com.example.model.AiCatalogCounts
import com.example.model.AiCatalogGenre
import com.example.model.AiCatalogIndex
import com.example.model.AiCatalogSong
import com.example.model.RatingLookup
import com.example.model.ReleaseType
import com.example.model.ReleaseTypeDetector
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.Locale

/**
 * Construye `files/ai/catalog.json` en Dispatchers.IO sin URIs, rutas ni nombres de archivo.
 * Utiliza JsonWriter en streaming + archivo temporal y renameTo atómico para bibliotecas grandes.
 */
class AiCatalogBuilder(
    private val songDao: SongDao,
    private val albumReleaseTypeDao: AlbumReleaseTypeDao? = null
) {
    data class BuildOutput(
        val index: AiCatalogIndex,
        val fileSizeBytes: Long
    )

    suspend fun buildAndWriteCatalog(
        targetFile: File,
        ratingLookup: RatingLookup,
        onProgress: ((processed: Int, total: Int) -> Unit)? = null
    ): BuildOutput = withContext(Dispatchers.IO) {
        val entities = songDao.getAllSongsSnapshot()
        val releaseTypeMap = albumReleaseTypeDao?.getAllSnapshot()
            ?.associate { it.albumKey to it.type }
            .orEmpty()
        val songs = entities.map { it.toDomain() }
        buildFromSongsAndWrite(
            songs = songs,
            targetFile = targetFile,
            ratingLookup = ratingLookup,
            onProgress = onProgress,
            releaseTypeMap = releaseTypeMap
        )
    }

    fun buildIndexInMemory(
        songs: List<Song>,
        ratingLookup: RatingLookup = RatingLookup(),
        generatedAtMs: Long = System.currentTimeMillis(),
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
        releaseTypeMap: Map<String, String> = emptyMap()
    ): AiCatalogIndex {
        val total = songs.size
        onProgress?.invoke(0, total)

        val genreCounts = LinkedHashMap<String, Int>()
        val artistAgg = LinkedHashMap<String, MutableArtistAgg>()
        val albumAgg = LinkedHashMap<String, MutableAlbumAgg>()

        // Orden determinista previo para IDs y hash estables
        val sortedSongs = songs.sortedWith(
            compareBy<Song>(
                { LibraryFuzzyMatcher.normalizeForSearch(effectiveArtistName(it)) },
                { LibraryFuzzyMatcher.normalizeForSearch(effectiveAlbumName(it)) },
                { it.discNumber.coerceAtLeast(1) },
                { it.trackNumber.coerceAtLeast(0) },
                { LibraryFuzzyMatcher.normalizeForSearch(it.title) },
                { it.id }
            )
        )

        sortedSongs.forEachIndexed { idx, song ->
            val artistDisplay = effectiveArtistName(song)
            val artistNorm = LibraryFuzzyMatcher.normalizeForSearch(artistDisplay).ifBlank { "artista desconocido" }
            val aAgg = artistAgg.getOrPut(artistNorm) {
                MutableArtistAgg(displayName = artistDisplay, normName = artistNorm)
            }
            aAgg.songCount += 1

            val genreClean = song.genre.trim()
            if (genreClean.isNotEmpty()) {
                genreCounts[genreClean] = (genreCounts[genreClean] ?: 0) + 1
                aAgg.genres.add(genreClean)
            }

            if (!song.isSingle) {
                val albumDisplay = effectiveAlbumName(song)
                val albumNorm = LibraryFuzzyMatcher.normalizeForSearch(albumDisplay).ifBlank { "album desconocido" }
                val albumCompositeKey = "$artistNorm|$albumNorm"
                val bAgg = albumAgg.getOrPut(albumCompositeKey) {
                    MutableAlbumAgg(
                        artistNorm = artistNorm,
                        displayName = albumDisplay,
                        normName = albumNorm,
                        albumArtist = song.albumArtist.trim().ifBlank { artistDisplay },
                        year = song.year.coerceAtLeast(0)
                    )
                }
                if (song.year > bAgg.year) {
                    bAgg.year = song.year
                }
                bAgg.songs += song
                aAgg.albumCompositeKeys.add(albumCompositeKey)
            }

            if (total > 0 && ((idx + 1) % 250 == 0 || idx + 1 == total)) {
                onProgress?.invoke(idx + 1, total)
            }
        }

        val sortedArtists = artistAgg.entries.sortedBy { it.key }
        val artistIdByNorm = HashMap<String, String>(sortedArtists.size)
        sortedArtists.forEachIndexed { index, entry ->
            artistIdByNorm[entry.key] = "a${index + 1}"
        }

        val sortedAlbums = albumAgg.entries.sortedWith(
            compareBy<Map.Entry<String, MutableAlbumAgg>>(
                { artistIdByNorm[it.value.artistNorm] ?: "" },
                { it.value.year },
                { it.value.normName }
            )
        )
        val albumIdByComposite = HashMap<String, String>(sortedAlbums.size)
        sortedAlbums.forEachIndexed { index, entry ->
            albumIdByComposite[entry.key] = "b${index + 1}"
        }

        val genresList = genreCounts.entries
            .map { AiCatalogGenre(name = it.key, songs = it.value) }
            .sortedWith(compareByDescending<AiCatalogGenre> { it.songs }.thenBy { it.name.lowercase(Locale.ROOT) })

        val artistsList = sortedArtists.map { (norm, agg) ->
            val aId = artistIdByNorm[norm]!!
            AiCatalogArtist(
                id = aId,
                name = agg.displayName,
                nameNorm = agg.normName,
                songs = agg.songCount,
                albumIds = agg.albumCompositeKeys.mapNotNull { albumIdByComposite[it] }.distinct(),
                genres = agg.genres.sortedBy { it.lowercase(Locale.ROOT) }
            )
        }

        val albumsList = sortedAlbums.map { (compKey, agg) ->
            val bId = albumIdByComposite[compKey]!!
            val aId = artistIdByNorm[agg.artistNorm]!!
            val orderedAlbumSongs = agg.songs.sortedWith(
                compareBy<Song>({ it.discNumber.coerceAtLeast(1) }, { it.trackNumber.coerceAtLeast(0) }, { it.id })
            )
            val rKey = ReleaseTypeDetector.buildAlbumKey(agg.albumArtist, agg.displayName)
            val rType = releaseTypeMap[rKey]
                ?: if (ReleaseTypeDetector.hasEpNameSuffix(agg.displayName)) ReleaseType.EP.id else ReleaseType.ALBUM.id
            AiCatalogAlbum(
                id = bId,
                name = agg.displayName,
                nameNorm = agg.normName,
                artistId = aId,
                albumArtist = agg.albumArtist,
                year = agg.year,
                tracks = orderedAlbumSongs.size,
                songIds = orderedAlbumSongs.map { it.id },
                releaseType = rType
            )
        }

        val songsList = sortedSongs.map { song ->
            val artistNorm = LibraryFuzzyMatcher.normalizeForSearch(effectiveArtistName(song)).ifBlank { "artista desconocido" }
            val aId = artistIdByNorm[artistNorm].orEmpty()
            val bId = if (song.isSingle) {
                ""
            } else {
                val albumNorm = LibraryFuzzyMatcher.normalizeForSearch(effectiveAlbumName(song)).ifBlank { "album desconocido" }
                albumIdByComposite["$artistNorm|$albumNorm"].orEmpty()
            }
            val rating = ratingLookup.ratingFor(song).toDouble()
            AiCatalogSong(
                id = song.id,
                title = song.title.trim().ifBlank { "Sin título" },
                titleNorm = LibraryFuzzyMatcher.normalizeForSearch(song.title),
                artistId = aId,
                albumId = bId,
                track = song.trackNumber.coerceAtLeast(0),
                disc = song.discNumber.coerceAtLeast(1),
                durationMs = song.durationMs.coerceAtLeast(0L),
                genre = song.genre.trim(),
                rating = rating,
                playCount = song.playCount.coerceAtLeast(0),
                isSingle = song.isSingle,
                isFavorite = song.isFavorite
            )
        }

        val libraryHash = computeLibraryHash(artistsList, albumsList, songsList)
        return AiCatalogIndex(
            schema = 1,
            generatedAtMs = generatedAtMs,
            libraryHash = libraryHash,
            counts = AiCatalogCounts(
                songs = songsList.size,
                albums = albumsList.size,
                artists = artistsList.size
            ),
            genres = genresList,
            artists = artistsList,
            albums = albumsList,
            songs = songsList
        )
    }

    fun buildFromSongsAndWrite(
        songs: List<Song>,
        targetFile: File,
        ratingLookup: RatingLookup = RatingLookup(),
        generatedAtMs: Long = System.currentTimeMillis(),
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
        releaseTypeMap: Map<String, String> = emptyMap()
    ): BuildOutput {
        val index = buildIndexInMemory(songs, ratingLookup, generatedAtMs, onProgress, releaseTypeMap)
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()

        FileOutputStream(tmpFile).use { fos ->
            BufferedOutputStream(fos, 16 * 1024).use { bos ->
                OutputStreamWriter(bos, Charsets.UTF_8).use { writer ->
                    JsonWriter(writer).use { jw ->
                        writeCatalogJson(jw, index)
                        jw.flush()
                    }
                }
            }
        }

        if (targetFile.exists()) {
            targetFile.delete()
        }
        val renamed = tmpFile.renameTo(targetFile)
        if (!renamed) {
            tmpFile.copyTo(targetFile, overwrite = true)
            tmpFile.delete()
        }
        return BuildOutput(index = index, fileSizeBytes = targetFile.length())
    }

    private fun writeCatalogJson(jw: JsonWriter, index: AiCatalogIndex) {
        jw.beginObject()
        jw.name("schema").value(index.schema)
        jw.name("generatedAt").value(index.generatedAtMs)
        jw.name("libraryHash").value(index.libraryHash)

        jw.name("counts")
        jw.beginObject()
        jw.name("songs").value(index.counts.songs)
        jw.name("albums").value(index.counts.albums)
        jw.name("artists").value(index.counts.artists)
        jw.endObject()

        jw.name("genres")
        jw.beginArray()
        index.genres.forEach { g ->
            jw.beginObject()
            jw.name("name").value(g.name)
            jw.name("songs").value(g.songs)
            jw.endObject()
        }
        jw.endArray()

        jw.name("artists")
        jw.beginArray()
        index.artists.forEach { a ->
            jw.beginObject()
            jw.name("id").value(a.id)
            jw.name("name").value(a.name)
            jw.name("nameNorm").value(a.nameNorm)
            jw.name("songs").value(a.songs)
            jw.name("albumIds")
            jw.beginArray()
            a.albumIds.forEach { jw.value(it) }
            jw.endArray()
            jw.name("genres")
            jw.beginArray()
            a.genres.forEach { jw.value(it) }
            jw.endArray()
            jw.endObject()
        }
        jw.endArray()

        jw.name("albums")
        jw.beginArray()
        index.albums.forEach { b ->
            jw.beginObject()
            jw.name("id").value(b.id)
            jw.name("name").value(b.name)
            jw.name("nameNorm").value(b.nameNorm)
            jw.name("artistId").value(b.artistId)
            jw.name("albumArtist").value(b.albumArtist)
            jw.name("year").value(b.year)
            jw.name("tracks").value(b.tracks)
            jw.name("releaseType").value(b.releaseType)
            jw.name("songIds")
            jw.beginArray()
            b.songIds.forEach { jw.value(it) }
            jw.endArray()
            jw.endObject()
        }
        jw.endArray()

        jw.name("songs")
        jw.beginArray()
        index.songs.forEach { s ->
            jw.beginObject()
            jw.name("id").value(s.id)
            jw.name("title").value(s.title)
            jw.name("titleNorm").value(s.titleNorm)
            jw.name("artistId").value(s.artistId)
            jw.name("albumId").value(s.albumId)
            jw.name("track").value(s.track)
            jw.name("disc").value(s.disc)
            jw.name("durationMs").value(s.durationMs)
            jw.name("genre").value(s.genre)
            jw.name("rating").value(s.rating)
            jw.name("playCount").value(s.playCount)
            jw.name("isSingle").value(s.isSingle)
            jw.name("isFavorite").value(s.isFavorite)
            jw.endObject()
        }
        jw.endArray()

        jw.endObject()
    }

    private fun computeLibraryHash(
        artists: List<AiCatalogArtist>,
        albums: List<AiCatalogAlbum>,
        songs: List<AiCatalogSong>
    ): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("${artists.size}|${albums.size}|${songs.size}\n".toByteArray(Charsets.UTF_8))
        artists.forEach { a ->
            md.update("${a.id}|${a.nameNorm}|${a.songs}\n".toByteArray(Charsets.UTF_8))
        }
        albums.forEach { b ->
            md.update("${b.id}|${b.nameNorm}|${b.tracks}\n".toByteArray(Charsets.UTF_8))
        }
        songs.forEach { s ->
            md.update("${s.id}|${s.titleNorm}|${s.rating}|${s.playCount}|${s.isFavorite}\n".toByteArray(Charsets.UTF_8))
        }
        return md.digest().take(12).joinToString("") { "%02x".format(it) }
    }

    private fun effectiveArtistName(song: Song): String =
        song.displayArtist(preferAlbumArtist = true)

    private fun effectiveAlbumName(song: Song): String =
        song.album.trim().ifBlank { "Álbum desconocido" }

    private class MutableArtistAgg(
        val displayName: String,
        val normName: String,
        var songCount: Int = 0,
        val albumCompositeKeys: LinkedHashSet<String> = LinkedHashSet(),
        val genres: LinkedHashSet<String> = LinkedHashSet()
    )

    private class MutableAlbumAgg(
        val artistNorm: String,
        val displayName: String,
        val normName: String,
        val albumArtist: String,
        var year: Int,
        val songs: MutableList<Song> = mutableListOf()
    )
}
