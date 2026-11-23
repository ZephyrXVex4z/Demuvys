package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.BiquadFilterType
import com.example.model.EqBandConfig
import com.example.model.EqMode
import com.example.model.EqPreset
import com.example.model.MusicFolder
import com.example.model.PlaylistSummary
import com.example.model.Song
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tabla principal de pistas locales indexadas.
 * Incluye índices SQLite para mantener fluidez con bibliotecas de +10,000 canciones.
 */
@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["uri"], unique = true),
        Index(value = ["album"]),
        Index(value = ["artist"]),
        Index(value = ["isSingle"]),
        Index(value = ["isFavorite"]),
        Index(value = ["folderUri"]),
        Index(value = ["title"])
    ]
)
data class SongEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val uri: String,
    val fileName: String,
    val folderPath: String,
    val folderUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val year: Int,
    val genre: String,
    val trackNumber: Int,
    val discNumber: Int,
    val durationMs: Long,
    val sizeBytes: Long,
    val format: String,
    val bitDepth: Int,
    val sampleRate: Int,
    val bitrateKbps: Int,
    val channels: Int,
    val lrcUri: String? = null,
    val isSingle: Boolean = false,
    val isFavorite: Boolean = false,
    val dateAdded: Long = System.currentTimeMillis(),
    val dateModified: Long = System.currentTimeMillis()
) {
    fun toDomain(): Song = Song(
        id = id,
        uri = uri,
        fileName = fileName,
        folderPath = folderPath,
        folderUri = folderUri,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        year = year,
        genre = genre,
        trackNumber = trackNumber,
        discNumber = discNumber,
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        format = format,
        bitDepth = bitDepth,
        sampleRate = sampleRate,
        bitrateKbps = bitrateKbps,
        channels = channels,
        lrcUri = lrcUri,
        isSingle = isSingle,
        isFavorite = isFavorite,
        dateAdded = dateAdded,
        dateModified = dateModified
    )
}

/**
 * Carpetas autorizadas vía Storage Access Framework (ACTION_OPEN_DOCUMENT_TREE).
 */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val songCount: Int = 0,
    val lastScannedAt: Long = System.currentTimeMillis()
) {
    fun toDomain(): MusicFolder = MusicFolder(
        treeUri = treeUri,
        displayName = displayName,
        songCount = songCount,
        lastScannedAt = lastScannedAt
    )
}

/**
 * Listas de reproducción locales.
 */
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("songId")]
)
data class PlaylistSongCrossRef(
    val playlistId: Long,
    val songId: Long,
    val position: Int
)

/**
 * Presets de ecualizador guardados localmente.
 */
@Entity(
    tableName = "eq_presets",
    indices = [Index(value = ["name"], unique = true)]
)
data class EqPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val isBuiltIn: Boolean,
    val modeKey: String,
    val bandCount: Int,
    val bandsJson: String,
    val basicBassDb: Float,
    val basicMidDb: Float,
    val basicTrebleDb: Float,
    val bassBoostPercent: Int,
    val virtualizerPercent: Int,
    val preampDb: Float,
    val limiterEnabled: Boolean,
    val balanceLr: Float
) {
    fun toDomain(): EqPreset = EqPreset(
        id = id,
        name = name,
        isBuiltIn = isBuiltIn,
        mode = if (modeKey == EqMode.BASIC.key) EqMode.BASIC else EqMode.ADVANCED,
        bandCount = bandCount,
        bands = EqPresetCodec.decodeBands(bandsJson),
        basicBassDb = basicBassDb,
        basicMidDb = basicMidDb,
        basicTrebleDb = basicTrebleDb,
        bassBoostPercent = bassBoostPercent,
        virtualizerPercent = virtualizerPercent,
        preampDb = preampDb,
        limiterEnabled = limiterEnabled,
        balanceLr = balanceLr
    )

    companion object {
        fun fromDomain(preset: EqPreset): EqPresetEntity = EqPresetEntity(
            id = preset.id,
            name = preset.name,
            isBuiltIn = preset.isBuiltIn,
            modeKey = preset.mode.key,
            bandCount = preset.bandCount,
            bandsJson = EqPresetCodec.encodeBands(preset.bands),
            basicBassDb = preset.basicBassDb,
            basicMidDb = preset.basicMidDb,
            basicTrebleDb = preset.basicTrebleDb,
            bassBoostPercent = preset.bassBoostPercent,
            virtualizerPercent = preset.virtualizerPercent,
            preampDb = preset.preampDb,
            limiterEnabled = preset.limiterEnabled,
            balanceLr = preset.balanceLr
        )
    }
}

/**
 * Asignación automática de preset por canción o por álbum.
 */
@Entity(tableName = "eq_assignments")
data class EqAssignmentEntity(
    @PrimaryKey val targetKey: String, // "song:<uri>" o "album:<albumName>"
    val presetName: String
)

/**
 * Proyecciones de Room para Álbumes, Artistas y Playlists.
 */
data class AlbumProjection(
    val albumName: String,
    val albumArtist: String,
    val year: Int,
    val trackCount: Int,
    val representativeUri: String,
    val totalDurationMs: Long
) {
    fun toDomain(): AlbumSummary = AlbumSummary(
        albumName = albumName,
        albumArtist = albumArtist,
        year = year,
        trackCount = trackCount,
        representativeUri = representativeUri,
        totalDurationMs = totalDurationMs
    )
}

data class ArtistProjection(
    val artistName: String,
    val trackCount: Int,
    val albumCount: Int,
    val representativeUri: String
) {
    fun toDomain(): ArtistSummary = ArtistSummary(
        artistName = artistName,
        trackCount = trackCount,
        albumCount = albumCount,
        representativeUri = representativeUri
    )
}

data class PlaylistWithCountProjection(
    val id: Long,
    val name: String,
    val songCount: Int,
    val createdAt: Long
) {
    fun toDomain(): PlaylistSummary = PlaylistSummary(
        id = id,
        name = name,
        songCount = songCount,
        createdAt = createdAt
    )
}

/**
 * Serializador JSON sin dependencias externas para bandas del ecualizador y exportación de presets.
 */
object EqPresetCodec {
    fun encodeBands(bands: List<EqBandConfig>): String {
        val arr = JSONArray()
        bands.forEach { b ->
            val obj = JSONObject()
            obj.put("i", b.index)
            obj.put("f", b.frequencyHz.toDouble())
            obj.put("g", b.gainDb.toDouble())
            obj.put("q", b.qFactor.toDouble())
            obj.put("t", b.filterType.name)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decodeBands(json: String): List<EqBandConfig> {
        val result = mutableListOf<EqBandConfig>()
        runCatching {
            val arr = JSONArray(json)
            for (idx in 0 until arr.length()) {
                val obj = arr.getJSONObject(idx)
                val type = runCatching {
                    BiquadFilterType.valueOf(obj.optString("t", BiquadFilterType.PEAKING.name))
                }.getOrDefault(BiquadFilterType.PEAKING)
                result += EqBandConfig(
                    index = obj.optInt("i", idx),
                    frequencyHz = obj.optDouble("f", 1000.0).toFloat(),
                    gainDb = obj.optDouble("g", 0.0).toFloat(),
                    qFactor = obj.optDouble("q", 1.41).toFloat(),
                    filterType = type
                )
            }
        }
        return result
    }

    fun exportPresetJson(preset: EqPreset): String {
        val obj = JSONObject()
        obj.put("zephyrEqVersion", 1)
        obj.put("name", preset.name)
        obj.put("mode", preset.mode.key)
        obj.put("bandCount", preset.bandCount)
        obj.put("basicBassDb", preset.basicBassDb.toDouble())
        obj.put("basicMidDb", preset.basicMidDb.toDouble())
        obj.put("basicTrebleDb", preset.basicTrebleDb.toDouble())
        obj.put("bassBoostPercent", preset.bassBoostPercent)
        obj.put("virtualizerPercent", preset.virtualizerPercent)
        obj.put("preampDb", preset.preampDb.toDouble())
        obj.put("limiterEnabled", preset.limiterEnabled)
        obj.put("balanceLr", preset.balanceLr.toDouble())
        obj.put("bands", JSONArray(encodeBands(preset.bands)))
        return obj.toString(2)
    }

    fun importPresetJson(rawJson: String): EqPreset? = runCatching {
        val obj = JSONObject(rawJson)
        val name = obj.getString("name").trim().ifBlank { "Importado" }
        val modeKey = obj.optString("mode", EqMode.ADVANCED.key)
        val bandsJson = obj.getJSONArray("bands").toString()
        val bands = decodeBands(bandsJson)
        if (bands.isEmpty()) return null
        EqPreset(
            name = name,
            isBuiltIn = false,
            mode = if (modeKey == EqMode.BASIC.key) EqMode.BASIC else EqMode.ADVANCED,
            bandCount = obj.optInt("bandCount", bands.size).coerceIn(10, 31),
            bands = bands,
            basicBassDb = obj.optDouble("basicBassDb", 0.0).toFloat(),
            basicMidDb = obj.optDouble("basicMidDb", 0.0).toFloat(),
            basicTrebleDb = obj.optDouble("basicTrebleDb", 0.0).toFloat(),
            bassBoostPercent = obj.optInt("bassBoostPercent", 0),
            virtualizerPercent = obj.optInt("virtualizerPercent", 0),
            preampDb = obj.optDouble("preampDb", 0.0).toFloat(),
            limiterEnabled = obj.optBoolean("limiterEnabled", true),
            balanceLr = obj.optDouble("balanceLr", 0.0).toFloat()
        )
    }.getOrNull()
}
