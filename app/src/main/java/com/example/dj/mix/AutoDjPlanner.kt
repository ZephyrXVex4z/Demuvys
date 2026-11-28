package com.example.dj.mix

import android.content.Context
import android.net.Uri
import com.example.data.db.DjDao
import com.example.data.db.DjTrackAnalysisEntity
import com.example.dj.audio.DjPcmDecoder
import com.example.dj.audio.DjTrackAnalyzer
import com.example.dj.audio.InMemoryStereoPcmSource
import com.example.dj.model.AutoDjSortMode
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixProject
import com.example.dj.model.MixTimelineTrack
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Planificador inteligente de mezclas AutoDJ:
 * - Analiza (o recupera de Room) BPM, beatgrid, tonalidad Camelot y energía de cada pista
 * - Reordena según AutoDjSortMode (armónico Camelot + cercanía BPM, energía creciente, BPM creciente o orden original)
 * - Recorta silencios finales y calcula cues de entrada/salida, duración de transición en beats y tipo/curva
 */
class AutoDjPlanner(
    private val context: Context,
    private val djDao: DjDao
) {
    suspend fun buildAutoMixProject(
        projectName: String,
        songs: List<Song>,
        sortMode: AutoDjSortMode,
        targetSampleRateHz: Int = 48_000,
        exportFormat: DjExportFormat = DjExportFormat.WAV_24,
        onProgress: ((Float, String) -> Unit)? = null
    ): MixProject = withContext(Dispatchers.Default) {
        if (songs.isEmpty()) {
            return@withContext MixProject(
                name = projectName,
                description = "Sin canciones para AutoDJ",
                tracks = emptyList(),
                targetSampleRateHz = targetSampleRateHz,
                exportFormat = exportFormat
            )
        }

        val analysisByUri = LinkedHashMap<String, DjTrackAnalysis>(songs.size)
        songs.forEachIndexed { idx, song ->
            onProgress?.invoke(
                (idx.toFloat() / songs.size.toFloat()) * 0.85f,
                "Analizando pista ${idx + 1}/${songs.size}: ${song.title}"
            )
            analysisByUri[song.uri] = ensureAnalysis(song, targetSampleRateHz)
        }

        val ordered = sortSongsForAutoDj(songs, analysisByUri, sortMode)
        val tracks = buildTimelineTracks(ordered, analysisByUri)

        onProgress?.invoke(1f, "Secuencia AutoDJ lista (${tracks.size} pistas).")
        MixProject(
            id = 0L,
            name = projectName,
            description = "AutoDJ (${sortMode.label}) • ${tracks.size} pistas",
            tracks = tracks,
            targetSampleRateHz = targetSampleRateHz,
            exportFormat = exportFormat
        )
    }

    suspend fun ensureAnalysis(song: Song, sampleRateHz: Int = 48_000): DjTrackAnalysis {
        val cached = withContext(Dispatchers.IO) {
            djDao.getTrackAnalysis(song.uri)?.toDomain()
        }
        if (cached != null && cached.bpm > 20f && cached.waveformPeaks.isNotEmpty()) {
            return cached
        }

        // Decodificar ventana inicial de hasta 75s para análisis rápido sin disparar RAM
        val decoded = DjPcmDecoder.decodeUriToStereoFloat(
            context = context,
            uri = Uri.parse(song.uri),
            targetSampleRateHz = sampleRateHz,
            maxAnalysisDurationMs = 75_000L
        ).getOrNull()

        val analysis = if (decoded != null) {
            val raw = (decoded.source as InMemoryStereoPcmSource).rawInterleaved()
            DjTrackAnalyzer.analyzeInterleavedPcm(
                songUri = song.uri,
                interleavedStereo = raw,
                sampleRateHz = decoded.sampleRateHz,
                durationMsOverride = song.durationMs.coerceAtLeast(decoded.durationMs)
            )
        } else {
            val dur = song.durationMs.coerceAtLeast(30_000L)
            DjTrackAnalysis(
                songUri = song.uri,
                bpm = 120f,
                firstBeatMs = 0L,
                beatGridMs = DjTrackAnalyzer.buildBeatGrid(120f, 0L, dur),
                musicalKey = "8A Am",
                energyScore = 0.5f,
                waveformPeaks = FloatArray(120) { 0.45f },
                analyzedSampleRate = sampleRateHz,
                durationMs = dur
            )
        }

        withContext(Dispatchers.IO) {
            djDao.upsertTrackAnalysis(DjTrackAnalysisEntity.fromDomain(analysis))
        }
        return analysis
    }

    companion object {
        fun sortSongsForAutoDj(
            songs: List<Song>,
            analyses: Map<String, DjTrackAnalysis>,
            sortMode: AutoDjSortMode
        ): List<Song> {
            if (songs.size <= 1 || sortMode == AutoDjSortMode.PRESERVE) return songs

            return when (sortMode) {
                AutoDjSortMode.PRESERVE -> songs
                AutoDjSortMode.BPM_ASC -> songs.sortedBy { analyses[it.uri]?.bpm ?: 120f }
                AutoDjSortMode.ENERGY_ASC -> songs.sortedBy { analyses[it.uri]?.energyScore ?: 0.5f }
                AutoDjSortMode.HARMONIC_BPM -> greedyHarmonicOrder(songs, analyses)
            }
        }

        private fun greedyHarmonicOrder(
            songs: List<Song>,
            analyses: Map<String, DjTrackAnalysis>
        ): List<Song> {
            val remaining = songs.toMutableList()
            // Empezar con la pista de energía moderada-baja y BPM cercano al primer cuartil
            val start = remaining.minByOrNull { s ->
                val a = analyses[s.uri]
                val e = a?.energyScore ?: 0.5f
                val b = a?.bpm ?: 120f
                e * 100f + abs(b - 115f)
            } ?: return songs

            val ordered = ArrayList<Song>(songs.size)
            ordered += start
            remaining.remove(start)

            while (remaining.isNotEmpty()) {
                val cur = ordered.last()
                val curAn = analyses[cur.uri]
                val curBpm = curAn?.bpm ?: 120f
                val curKey = curAn?.musicalKey ?: "8A Am"
                val curEnergy = curAn?.energyScore ?: 0.5f

                val next = remaining.minByOrNull { cand ->
                    val ca = analyses[cand.uri]
                    val cBpm = ca?.bpm ?: 120f
                    val cKey = ca?.musicalKey ?: "8A Am"
                    val cEnergy = ca?.energyScore ?: 0.5f

                    val keyDist = DjTrackAnalyzer.camelotDistance(curKey, cKey) * 14f
                    // Permitir también coincidencia a doble/mitad de tiempo
                    val directBpmDiff = abs(cBpm - curBpm)
                    val halfDiff = abs(cBpm * 2f - curBpm)
                    val dblDiff = abs(cBpm * 0.5f - curBpm)
                    val bpmPenalty = minOf(directBpmDiff, halfDiff + 6f, dblDiff + 6f)
                    val energyJumpPenalty = abs(cEnergy - curEnergy) * 20f
                    keyDist + bpmPenalty + energyJumpPenalty
                } ?: break

                ordered += next
                remaining.remove(next)
            }
            return ordered
        }

        fun buildTimelineTracks(
            orderedSongs: List<Song>,
            analyses: Map<String, DjTrackAnalysis>
        ): List<MixTimelineTrack> {
            return orderedSongs.mapIndexed { idx, song ->
                val an = analyses[song.uri]
                val dur = (an?.durationMs ?: song.durationMs).coerceAtLeast(10_000L)
                val bpm = an?.bpm ?: 120f
                val cueIn = (an?.firstBeatMs ?: 0L).coerceIn(0L, (dur * 0.15f).toLong())
                // Evitar silencio final largo si la energía al final cae mucho
                val peaks = an?.waveformPeaks
                val estimatedOutroTrimMs = if (peaks != null && peaks.size > 16) {
                    var lastActiveBin = peaks.lastIndex
                    while (lastActiveBin > peaks.size / 2 && peaks[lastActiveBin] < 0.08f) {
                        lastActiveBin--
                    }
                    (((lastActiveBin + 1).toFloat() / peaks.size.toFloat()) * dur).toLong()
                        .coerceIn((dur * 0.65f).toLong(), dur)
                } else dur

                val nextSong = orderedSongs.getOrNull(idx + 1)
                val nextAn = nextSong?.let { analyses[it.uri] }
                val bpmDiff = if (nextAn != null) abs(bpm - nextAn.bpm) else 0f
                val keyDist = if (an != null && nextAn != null) {
                    DjTrackAnalyzer.camelotDistance(an.musicalKey, nextAn.musicalKey)
                } else 0

                val transitionType = when {
                    bpmDiff > 16f -> MixTransitionType.ECHO
                    keyDist >= 4 -> MixTransitionType.FILTER
                    else -> MixTransitionType.CROSSFADE
                }
                val transitionBeats = when {
                    dur < 45_000L -> 8f
                    bpmDiff > 14f -> 8f
                    else -> 16f
                }

                MixTimelineTrack(
                    id = "mix_${song.id}_${idx}",
                    songUri = song.uri,
                    title = song.title,
                    artist = song.artist,
                    durationMs = dur,
                    bpm = bpm,
                    musicalKey = an?.musicalKey ?: "—",
                    energyScore = an?.energyScore ?: 0.5f,
                    cueInMs = cueIn,
                    cueOutMs = estimatedOutroTrimMs.coerceAtLeast(cueIn + 4_000L).coerceAtMost(dur),
                    transitionDurationMs = ((60_000f / bpm.coerceIn(60f, 190f)) * transitionBeats).toLong(),
                    transitionBeats = transitionBeats,
                    useBeatsForTransition = true,
                    transitionType = transitionType,
                    transitionCurve = MixTransitionCurve.EQUAL_POWER,
                    transitionEffectParam = 0.55f
                )
            }
        }
    }
}
