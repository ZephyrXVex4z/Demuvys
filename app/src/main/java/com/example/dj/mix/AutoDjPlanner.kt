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
import com.example.model.AutoMixIntensity
import com.example.model.MixTransitionEffect
import com.example.model.PlaylistTransitionPair
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class AutoMixPlanResult(
    val orderedSongs: List<Song>,
    val pairs: List<PlaylistTransitionPair>,
    val timelineTracks: List<MixTimelineTrack>,
    val analyses: Map<String, DjTrackAnalysis>
)

/**
 * Planificador inteligente de mezclas AutoDJ y Transiciones Automáticas (BETA):
 * - Analiza (o recupera de Room) BPM, beatgrid, tonalidad Camelot y energía de cada pista
 * - Reordena según AutoDjSortMode (armónico Camelot + cercanía BPM, energía creciente, BPM creciente o orden original)
 * - Genera pares de transición para playlists mixeadas o cola activa respetando ritmo claro,
 *   compatibilidad Camelot, saltos de BPM (máx ±8% tempo match) e intensidad elegida.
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

    suspend fun generatePlaylistAutoMix(
        playlistId: Long,
        songs: List<Song>,
        sortMode: AutoDjSortMode = AutoDjSortMode.HARMONIC_BPM,
        intensity: AutoMixIntensity = AutoMixIntensity.NORMAL,
        maxTransitionSec: Int = intensity.defaultMaxSeconds,
        forceReanalyze: Boolean = false,
        targetSampleRateHz: Int = 48_000,
        onProgress: ((Int, Int, String) -> Unit)? = null
    ): AutoMixPlanResult = withContext(Dispatchers.Default) {
        if (songs.isEmpty()) {
            return@withContext AutoMixPlanResult(emptyList(), emptyList(), emptyList(), emptyMap())
        }
        val analyses = LinkedHashMap<String, DjTrackAnalysis>(songs.size)
        songs.forEachIndexed { idx, song ->
            onProgress?.invoke(idx + 1, songs.size, "Analizando ${song.title}...")
            analyses[song.uri] = ensureAnalysis(song, targetSampleRateHz, forceReanalyze = forceReanalyze)
        }
        val ordered = sortSongsForAutoDj(songs, analyses, sortMode)
        val pairs = buildPlaylistTransitionPairs(
            playlistId = playlistId,
            orderedSongs = ordered,
            analyses = analyses,
            intensity = intensity,
            maxTransitionSec = maxTransitionSec.coerceIn(2, 16)
        )
        val timelineTracks = buildTimelineTracks(ordered, analyses, intensity, maxTransitionSec.coerceIn(2, 16))
        AutoMixPlanResult(
            orderedSongs = ordered,
            pairs = pairs,
            timelineTracks = timelineTracks,
            analyses = analyses
        )
    }

    suspend fun ensureAnalysis(
        song: Song,
        sampleRateHz: Int = 48_000,
        forceReanalyze: Boolean = false
    ): DjTrackAnalysis {
        val cached = if (!forceReanalyze) {
            withContext(Dispatchers.IO) {
                djDao.getTrackAnalysis(song.uri)?.toDomain()
            }
        } else null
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
                beatGridMs = emptyList(),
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

        private fun hasClearRhythm(analysis: DjTrackAnalysis?): Boolean {
            if (analysis == null) return false
            if (analysis.bpm <= 20f || analysis.beatGridMs.size < 4) return false
            val avgPeak = if (analysis.waveformPeaks.isNotEmpty()) {
                analysis.waveformPeaks.average().toFloat()
            } else 0f
            return avgPeak >= 0.04f
        }

        fun planPairDecision(
            playlistId: Long,
            pairIndex: Int,
            fromSong: Song,
            toSong: Song,
            fromAn: DjTrackAnalysis?,
            toAn: DjTrackAnalysis?,
            intensity: AutoMixIntensity,
            maxTransitionSec: Int
        ): PlaylistTransitionPair {
            val fromDur = (fromAn?.durationMs ?: fromSong.durationMs).coerceAtLeast(4_000L)
            val toDur = (toAn?.durationMs ?: toSong.durationMs).coerceAtLeast(4_000L)
            val maxAllowedMs = (maxTransitionSec.coerceIn(2, 16) * 1000L)
                .coerceAtMost((fromDur * 0.42f).toLong().coerceAtLeast(1_200L))
            val rhythmClear = hasClearRhythm(fromAn) && hasClearRhythm(toAn)
            val fromBpm = fromAn?.bpm ?: 120f
            val toBpm = toAn?.bpm ?: 120f
            val bpmRatio = if (fromBpm > 20f && toBpm > 20f) fromBpm / toBpm else 1f
            val canBeatmatch = rhythmClear && bpmRatio in 0.92f..1.08f
            val bpmDiff = abs(fromBpm - toBpm)
            val keyDist = if (fromAn != null && toAn != null) {
                DjTrackAnalyzer.camelotDistance(fromAn.musicalKey, toAn.musicalKey)
            } else 3

            val cueOutMs = estimateOutroTrimMs(fromAn, fromDur)
            val cueInMs = (toAn?.firstBeatMs ?: 0L).coerceIn(0L, (toDur * 0.15f).toLong())

            if (!rhythmClear) {
                val safeMs = maxAllowedMs.coerceAtMost(
                    when (intensity) {
                        AutoMixIntensity.SUBTLE -> 2_800L
                        AutoMixIntensity.NORMAL -> 3_500L
                        AutoMixIntensity.PRONOUNCED -> 4_500L
                    }
                )
                return PlaylistTransitionPair(
                    playlistId = playlistId,
                    pairIndex = pairIndex,
                    fromSongId = fromSong.id,
                    toSongId = toSong.id,
                    transitionType = MixTransitionType.SIMPLE_FADE,
                    transitionCurve = MixTransitionCurve.S_CURVE,
                    effectType = MixTransitionEffect.NONE,
                    effectParam = 0.25f,
                    useBeats = false,
                    durationMs = safeMs,
                    beats = 4f,
                    cueOutMs = cueOutMs,
                    cueInMs = cueInMs,
                    matchBpm = false
                )
            }

            val largeBpmJump = !canBeatmatch && bpmDiff > 16f
            val chosenType = when {
                largeBpmJump -> if (intensity == AutoMixIntensity.SUBTLE) MixTransitionType.CUT else MixTransitionType.ECHO
                keyDist >= 4 && intensity != AutoMixIntensity.SUBTLE -> MixTransitionType.FILTER
                else -> MixTransitionType.CROSSFADE
            }
            val chosenEffect = when {
                intensity == AutoMixIntensity.SUBTLE -> MixTransitionEffect.NONE
                chosenType == MixTransitionType.ECHO -> MixTransitionEffect.ECHO
                chosenType == MixTransitionType.FILTER -> MixTransitionEffect.FILTER
                keyDist <= 1 && intensity == AutoMixIntensity.PRONOUNCED -> MixTransitionEffect.REVERB
                else -> MixTransitionEffect.NONE
            }
            val chosenCurve = when (chosenType) {
                MixTransitionType.CUT -> MixTransitionCurve.LINEAR
                MixTransitionType.FILTER -> MixTransitionCurve.S_CURVE
                else -> MixTransitionCurve.EQUAL_POWER
            }
            val baseBeats = when {
                chosenType == MixTransitionType.CUT -> 2f
                largeBpmJump -> 6f
                keyDist <= 1 && canBeatmatch -> when (intensity) {
                    AutoMixIntensity.SUBTLE -> 8f
                    AutoMixIntensity.NORMAL -> 16f
                    AutoMixIntensity.PRONOUNCED -> 24f
                }
                else -> when (intensity) {
                    AutoMixIntensity.SUBTLE -> 6f
                    AutoMixIntensity.NORMAL -> 12f
                    AutoMixIntensity.PRONOUNCED -> 16f
                }
            }
            val beatDurMs = ((60_000f / fromBpm.coerceIn(55f, 190f)) * baseBeats).toLong()
            val clampedMs = beatDurMs.coerceIn(800L, maxAllowedMs)
            val fittedBeats = (clampedMs.toFloat() / (60_000f / fromBpm.coerceIn(55f, 190f))).coerceIn(1f, 32f)

            return PlaylistTransitionPair(
                playlistId = playlistId,
                pairIndex = pairIndex,
                fromSongId = fromSong.id,
                toSongId = toSong.id,
                transitionType = chosenType,
                transitionCurve = chosenCurve,
                effectType = chosenEffect,
                effectParam = when (intensity) {
                    AutoMixIntensity.SUBTLE -> 0.30f
                    AutoMixIntensity.NORMAL -> 0.55f
                    AutoMixIntensity.PRONOUNCED -> 0.78f
                },
                useBeats = true,
                durationMs = clampedMs,
                beats = fittedBeats,
                cueOutMs = cueOutMs,
                cueInMs = cueInMs,
                matchBpm = canBeatmatch
            )
        }

        fun buildPlaylistTransitionPairs(
            playlistId: Long,
            orderedSongs: List<Song>,
            analyses: Map<String, DjTrackAnalysis>,
            intensity: AutoMixIntensity = AutoMixIntensity.NORMAL,
            maxTransitionSec: Int = 10
        ): List<PlaylistTransitionPair> {
            if (orderedSongs.size < 2) return emptyList()
            return (0 until orderedSongs.lastIndex).map { idx ->
                val fromSong = orderedSongs[idx]
                val toSong = orderedSongs[idx + 1]
                planPairDecision(
                    playlistId = playlistId,
                    pairIndex = idx,
                    fromSong = fromSong,
                    toSong = toSong,
                    fromAn = analyses[fromSong.uri],
                    toAn = analyses[toSong.uri],
                    intensity = intensity,
                    maxTransitionSec = maxTransitionSec
                )
            }
        }

        private fun estimateOutroTrimMs(an: DjTrackAnalysis?, dur: Long): Long {
            val peaks = an?.waveformPeaks
            return if (peaks != null && peaks.size > 16) {
                var lastActiveBin = peaks.lastIndex
                while (lastActiveBin > peaks.size / 2 && peaks[lastActiveBin] < 0.08f) {
                    lastActiveBin--
                }
                (((lastActiveBin + 1).toFloat() / peaks.size.toFloat()) * dur).toLong()
                    .coerceIn((dur * 0.65f).toLong(), dur)
            } else dur
        }

        fun buildTimelineTracks(
            orderedSongs: List<Song>,
            analyses: Map<String, DjTrackAnalysis>,
            intensity: AutoMixIntensity = AutoMixIntensity.NORMAL,
            maxTransitionSec: Int = 12
        ): List<MixTimelineTrack> {
            val pairs = buildPlaylistTransitionPairs(
                playlistId = 0L,
                orderedSongs = orderedSongs,
                analyses = analyses,
                intensity = intensity,
                maxTransitionSec = maxTransitionSec
            )
            return orderedSongs.mapIndexed { idx, song ->
                val an = analyses[song.uri]
                val dur = (an?.durationMs ?: song.durationMs).coerceAtLeast(10_000L)
                val bpm = an?.bpm ?: 120f
                val cueIn = (an?.firstBeatMs ?: 0L).coerceIn(0L, (dur * 0.15f).toLong())
                val pair = pairs.getOrNull(idx)
                val outro = pair?.cueOutMs ?: estimateOutroTrimMs(an, dur)

                MixTimelineTrack(
                    id = "mix_${song.id}_$idx",
                    songUri = song.uri,
                    title = song.title,
                    artist = song.artist,
                    durationMs = dur,
                    bpm = bpm,
                    musicalKey = an?.musicalKey ?: "—",
                    energyScore = an?.energyScore ?: 0.5f,
                    cueInMs = cueIn,
                    cueOutMs = outro.coerceAtLeast(cueIn + 4_000L).coerceAtMost(dur),
                    transitionDurationMs = pair?.durationMs ?: 6000L,
                    transitionBeats = pair?.beats ?: 16f,
                    useBeatsForTransition = pair?.useBeats ?: true,
                    transitionType = pair?.transitionType ?: MixTransitionType.CROSSFADE,
                    transitionCurve = pair?.transitionCurve ?: MixTransitionCurve.EQUAL_POWER,
                    transitionEffectParam = pair?.effectParam ?: 0.55f,
                    transitionEffectKey = pair?.effectType?.key ?: MixTransitionEffect.NONE.key,
                    matchBpm = pair?.matchBpm ?: true
                )
            }
        }
    }
}
