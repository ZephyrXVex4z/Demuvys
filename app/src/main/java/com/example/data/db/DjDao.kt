package com.example.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixProject
import com.example.dj.model.MixProjectCodec
import kotlinx.coroutines.flow.Flow

/**
 * Análisis offline persistido de cada canción para el Modo DJ (BPM, beatgrid, tonalidad, energía, peaks y 8 hot cues).
 */
@Entity(
    tableName = "dj_track_analysis",
    indices = [
        Index(value = ["bpm"]),
        Index(value = ["updatedAtMs"])
    ]
)
data class DjTrackAnalysisEntity(
    @PrimaryKey val songUri: String,
    val bpm: Float,
    val firstBeatMs: Long,
    val beatGridJson: String,
    val musicalKey: String,
    val energyScore: Float,
    val waveformPeaksJson: String,
    val hotCuesJson: String,
    val analyzedSampleRate: Int,
    val durationMs: Long,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toDomain(): DjTrackAnalysis = DjTrackAnalysis(
        songUri = songUri,
        bpm = bpm,
        firstBeatMs = firstBeatMs,
        beatGridMs = MixProjectCodec.decodeLongList(beatGridJson),
        musicalKey = musicalKey,
        energyScore = energyScore,
        waveformPeaks = MixProjectCodec.decodeFloatArray(waveformPeaksJson),
        analyzedSampleRate = analyzedSampleRate,
        durationMs = durationMs,
        hotCues = MixProjectCodec.decodeHotCues(hotCuesJson),
        updatedAtMs = updatedAtMs
    )

    companion object {
        fun fromDomain(domain: DjTrackAnalysis): DjTrackAnalysisEntity = DjTrackAnalysisEntity(
            songUri = domain.songUri,
            bpm = domain.bpm,
            firstBeatMs = domain.firstBeatMs,
            beatGridJson = MixProjectCodec.encodeLongList(domain.beatGridMs),
            musicalKey = domain.musicalKey,
            energyScore = domain.energyScore,
            waveformPeaksJson = MixProjectCodec.encodeFloatArray(domain.waveformPeaks),
            hotCuesJson = MixProjectCodec.encodeHotCues(domain.hotCues),
            analyzedSampleRate = domain.analyzedSampleRate,
            durationMs = domain.durationMs,
            updatedAtMs = domain.updatedAtMs
        )
    }
}

/**
 * Proyectos de mezcla pregrabada / AutoDJ almacenados en Room.
 */
@Entity(
    tableName = "mix_projects",
    indices = [Index(value = ["updatedAtMs"])]
)
data class MixProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val tracksJson: String,
    val targetSampleRateHz: Int = 48_000,
    val exportFormatKey: String = DjExportFormat.WAV_24.key,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toDomain(): MixProject = MixProject(
        id = id,
        name = name,
        description = description,
        tracks = MixProjectCodec.decodeTracks(tracksJson),
        targetSampleRateHz = targetSampleRateHz,
        exportFormat = DjExportFormat.fromKey(exportFormatKey) ?: DjExportFormat.WAV_24,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    companion object {
        fun fromDomain(project: MixProject): MixProjectEntity = MixProjectEntity(
            id = project.id,
            name = project.name,
            description = project.description,
            tracksJson = MixProjectCodec.encodeTracks(project.tracks),
            targetSampleRateHz = project.targetSampleRateHz,
            exportFormatKey = project.exportFormat.key,
            createdAtMs = project.createdAtMs,
            updatedAtMs = System.currentTimeMillis()
        )
    }
}

@Dao
interface DjDao {
    @Query("SELECT * FROM dj_track_analysis WHERE songUri = :songUri LIMIT 1")
    suspend fun getTrackAnalysis(songUri: String): DjTrackAnalysisEntity?

    @Query("SELECT * FROM dj_track_analysis")
    suspend fun getAllTrackAnalyses(): List<DjTrackAnalysisEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrackAnalysis(entity: DjTrackAnalysisEntity)

    @Query("UPDATE dj_track_analysis SET hotCuesJson = :hotCuesJson, updatedAtMs = :updatedAtMs WHERE songUri = :songUri")
    suspend fun updateHotCues(songUri: String, hotCuesJson: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query("SELECT * FROM mix_projects ORDER BY updatedAtMs DESC")
    fun observeMixProjects(): Flow<List<MixProjectEntity>>

    @Query("SELECT * FROM mix_projects ORDER BY updatedAtMs DESC")
    suspend fun getAllMixProjectsSnapshot(): List<MixProjectEntity>

    @Query("SELECT * FROM mix_projects WHERE id = :id LIMIT 1")
    suspend fun getMixProjectById(id: Long): MixProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMixProject(entity: MixProjectEntity): Long

    @Query("DELETE FROM mix_projects WHERE id = :id")
    suspend fun deleteMixProject(id: Long)
}
