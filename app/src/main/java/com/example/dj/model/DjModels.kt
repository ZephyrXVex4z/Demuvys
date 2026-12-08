package com.example.dj.model

import com.example.model.Song
import org.json.JSONArray
import org.json.JSONObject

enum class DeckId(val key: String, val label: String) {
    A("a", "Deck A"),
    B("b", "Deck B");

    fun other(): DeckId = if (this == A) B else A

    companion object {
        fun fromKey(raw: String?): DeckId? = when (raw?.trim()?.lowercase()) {
            "a", "1", "left", "izq" -> A
            "b", "2", "right", "der" -> B
            else -> null
        }
    }
}

enum class CrossfaderCurve(val key: String, val label: String) {
    SMOOTH("smooth", "Suave"),
    EQUAL_POWER("equal_power", "Equal-Power"),
    CUT("cut", "Corte / Scratch");

    companion object {
        fun fromKey(raw: String?): CrossfaderCurve? = when (raw?.trim()?.lowercase()) {
            "smooth", "suave", "linear" -> SMOOTH
            "equal", "equal_power", "power" -> EQUAL_POWER
            "cut", "corte", "scratch", "sharp" -> CUT
            else -> null
        }
    }
}

enum class DjTempoRange(val maxFraction: Float, val label: String) {
    PERCENT_8(0.08f, "±8%"),
    PERCENT_16(0.16f, "±16%")
}

enum class DjEffectType(val key: String, val label: String) {
    ECHO_DELAY("echo", "Eco / Delay"),
    REVERB("reverb", "Reverb"),
    FLANGER("flanger", "Flanger"),
    FILTER("filter", "Filtro FX");

    companion object {
        fun fromKey(raw: String?): DjEffectType? = when (raw?.trim()?.lowercase()) {
            "echo", "delay", "eco" -> ECHO_DELAY
            "reverb", "sala" -> REVERB
            "flanger" -> FLANGER
            "filter", "filtro" -> FILTER
            else -> null
        }
    }
}

data class DjEffectSettings(
    val echoEnabled: Boolean = false,
    val echoWet: Float = 0.35f,
    val echoTimeMs: Float = 375f,
    val echoFeedback: Float = 0.42f,
    val reverbEnabled: Boolean = false,
    val reverbWet: Float = 0.28f,
    val reverbRoomSize: Float = 0.62f,
    val reverbDamping: Float = 0.45f,
    val flangerEnabled: Boolean = false,
    val flangerWet: Float = 0.32f,
    val flangerRateHz: Float = 0.55f,
    val flangerDepth: Float = 0.65f,
    val fxFilterEnabled: Boolean = false,
    val fxFilterWet: Float = 0.5f,
    val fxFilterPosition: Float = 0.0f // -1.0 LPF .. 0 bypass .. +1.0 HPF
)

data class HotCuePoint(
    val index: Int, // 0..7
    val positionMs: Long,
    val label: String = "Cue ${index + 1}",
    val colorHex: String = DEFAULT_PAD_COLORS[index.coerceIn(0, DEFAULT_PAD_COLORS.lastIndex)]
) {
    companion object {
        val DEFAULT_PAD_COLORS = listOf(
            "#00E5FF", "#FF4081", "#7C4DFF", "#00E676",
            "#FFB300", "#FF5252", "#40C4FF", "#EA80FC"
        )
    }
}

data class LoopState(
    val enabled: Boolean = false,
    val beats: Float? = null, // 1f, 2f, 4f, 8f, 16f o null para loop manual
    val startMs: Long = 0L,
    val endMs: Long = 0L
)

enum class DjBufferPreset(
    val key: String,
    val label: String,
    val framesPerBuffer: Int,
    val trackBufferMultiplier: Int
) {
    ULTRA_LOW("low", "Baja latencia (512f)", 512, 3),
    BALANCED("balanced", "Equilibrado (1024f)", 1024, 4),
    SAFE("safe", "Anticortes (2048f)", 2048, 4),
    HIGH_SAFE("max_safe", "Máxima estabilidad (4096f)", 4096, 4);

    companion object {
        fun fromKey(raw: String?): DjBufferPreset? = when (raw?.trim()?.lowercase()) {
            "low", "ultra_low", "baja" -> ULTRA_LOW
            "balanced", "equilibrado", "normal" -> BALANCED
            "safe", "anticortes", "alta" -> SAFE
            "max_safe", "max", "seguro" -> HIGH_SAFE
            else -> null
        }
    }
}

data class DjBufferProfile(
    val preset: DjBufferPreset = DjBufferPreset.BALANCED,
    val sampleRateHz: Int = 48_000,
    val customFramesPerBuffer: Int = 1024
) {
    val effectiveFramesPerBuffer: Int
        get() = if (preset == DjBufferPreset.BALANCED) customFramesPerBuffer.coerceIn(256, 8192)
        else preset.framesPerBuffer
}

enum class DjExportFormat(
    val key: String,
    val label: String,
    val extension: String,
    val mimeType: String
) {
    WAV_24("wav24", "WAV 24-bit PCM", "wav", "audio/wav"),
    WAV_32_FLOAT("wav32f", "WAV 32-bit Float", "wav", "audio/wav"),
    AAC_M4A("aac", "AAC / M4A", "m4a", "audio/mp4"),
    FLAC("flac", "FLAC Lossless", "flac", "audio/flac");

    companion object {
        fun fromKey(raw: String?): DjExportFormat? = when (raw?.trim()?.lowercase()) {
            "wav", "wav24", "pcm24" -> WAV_24
            "wav32", "wav32f", "float" -> WAV_32_FLOAT
            "aac", "m4a" -> AAC_M4A
            "flac" -> FLAC
            else -> null
        }
    }
}

data class DjTrackAnalysis(
    val songUri: String,
    val bpm: Float,
    val firstBeatMs: Long,
    val beatGridMs: List<Long>,
    val musicalKey: String,
    val energyScore: Float,
    val waveformPeaks: FloatArray,
    val analyzedSampleRate: Int,
    val durationMs: Long,
    val hotCues: List<HotCuePoint> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DjTrackAnalysis) return false
        return songUri == other.songUri &&
            bpm == other.bpm &&
            firstBeatMs == other.firstBeatMs &&
            beatGridMs == other.beatGridMs &&
            musicalKey == other.musicalKey &&
            energyScore == other.energyScore &&
            waveformPeaks.contentEquals(other.waveformPeaks) &&
            analyzedSampleRate == other.analyzedSampleRate &&
            durationMs == other.durationMs &&
            hotCues == other.hotCues
    }

    override fun hashCode(): Int {
        var result = songUri.hashCode()
        result = 31 * result + bpm.hashCode()
        result = 31 * result + firstBeatMs.hashCode()
        result = 31 * result + beatGridMs.hashCode()
        result = 31 * result + musicalKey.hashCode()
        result = 31 * result + energyScore.hashCode()
        result = 31 * result + waveformPeaks.contentHashCode()
        result = 31 * result + hotCues.hashCode()
        return result
    }
}

data class DeckUiState(
    val deckId: DeckId,
    val song: Song? = null,
    val isLoading: Boolean = false,
    val loadMessage: String? = null,
    val errorMessage: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val nativeBpm: Float = 120f,
    val effectiveBpm: Float = 120f,
    val tempoPercent: Float = 0f, // -0.16f .. +0.16f
    val tempoRange: DjTempoRange = DjTempoRange.PERCENT_8,
    val keyLockEnabled: Boolean = true,
    val pitchSemitones: Float = 0f, // -6f .. +6f
    val musicalKey: String = "—",
    val energyScore: Float = 0.5f,
    val gainDb: Float = 0f, // -12 .. +12
    val volumeFader: Float = 0.85f, // 0 .. 1
    val eqLow: Float = 0f, // -1 .. +1
    val eqMid: Float = 0f, // -1 .. +1
    val eqHigh: Float = 0f, // -1 .. +1
    val killLow: Boolean = false,
    val killMid: Boolean = false,
    val killHigh: Boolean = false,
    val filterSweep: Float = 0f, // -1 LPF .. 0 .. +1 HPF
    val effects: DjEffectSettings = DjEffectSettings(),
    val cuePointMs: Long = 0L,
    val hotCues: List<HotCuePoint> = emptyList(),
    val loop: LoopState = LoopState(),
    val pendingManualLoopInMs: Long? = null,
    val waveformPeaks: FloatArray = FloatArray(0),
    val beatGridMs: List<Long> = emptyList(),
    val firstBeatMs: Long = 0L,
    val currentBar: Int = 1,
    val currentBeatInBar: Int = 1,
    val meterLevelL: Float = 0f,
    val meterLevelR: Float = 0f,
    val turntableAngleDeg: Float = 0f,
    val resampleNote: String = ""
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DeckUiState) return false
        return deckId == other.deckId &&
            song == other.song &&
            isLoading == other.isLoading &&
            loadMessage == other.loadMessage &&
            errorMessage == other.errorMessage &&
            isPlaying == other.isPlaying &&
            positionMs == other.positionMs &&
            durationMs == other.durationMs &&
            nativeBpm == other.nativeBpm &&
            effectiveBpm == other.effectiveBpm &&
            tempoPercent == other.tempoPercent &&
            tempoRange == other.tempoRange &&
            keyLockEnabled == other.keyLockEnabled &&
            pitchSemitones == other.pitchSemitones &&
            musicalKey == other.musicalKey &&
            energyScore == other.energyScore &&
            gainDb == other.gainDb &&
            volumeFader == other.volumeFader &&
            eqLow == other.eqLow &&
            eqMid == other.eqMid &&
            eqHigh == other.eqHigh &&
            killLow == other.killLow &&
            killMid == other.killMid &&
            killHigh == other.killHigh &&
            filterSweep == other.filterSweep &&
            effects == other.effects &&
            cuePointMs == other.cuePointMs &&
            hotCues == other.hotCues &&
            loop == other.loop &&
            pendingManualLoopInMs == other.pendingManualLoopInMs &&
            waveformPeaks.contentEquals(other.waveformPeaks) &&
            beatGridMs == other.beatGridMs &&
            firstBeatMs == other.firstBeatMs &&
            currentBar == other.currentBar &&
            currentBeatInBar == other.currentBeatInBar &&
            meterLevelL == other.meterLevelL &&
            meterLevelR == other.meterLevelR &&
            turntableAngleDeg == other.turntableAngleDeg &&
            resampleNote == other.resampleNote
    }

    override fun hashCode(): Int {
        var r = deckId.hashCode()
        r = 31 * r + (song?.id?.hashCode() ?: 0)
        r = 31 * r + positionMs.hashCode()
        r = 31 * r + isPlaying.hashCode()
        r = 31 * r + tempoPercent.hashCode()
        r = 31 * r + waveformPeaks.contentHashCode()
        return r
    }
}

data class DjMixerState(
    val crossfader: Float = 0.5f, // 0 = A, 0.5 = Centro, 1 = B
    val crossfaderCurve: CrossfaderCurve = CrossfaderCurve.EQUAL_POWER,
    val masterGainDb: Float = 0f,
    val masterMeterL: Float = 0f,
    val masterMeterR: Float = 0f,
    val masterPeakHold: Float = 0f,
    val limiterActive: Boolean = false,
    val syncMaster: DeckId? = null,
    val bufferProfile: DjBufferProfile = DjBufferProfile(),
    val underrunCount: Int = 0,
    val waveformZoom: Float = 2.0f, // 1x..8x
    val showTurntables: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val lowLoadMode: Boolean = false,
    val flacEncodingSupported: Boolean = false,
    val outputFolderUri: String = ""
)

data class DjRecordingState(
    val isRecording: Boolean = false,
    val format: DjExportFormat = DjExportFormat.WAV_24,
    val elapsedMs: Long = 0L,
    val peakLevel: Float = 0f,
    val fileName: String = "",
    val savedLocationLabel: String = "",
    val lastCompletedMessage: String? = null,
    val errorMessage: String? = null
)

// ==================================================
// Constructor de Mezclas Pregrabadas + AutoDJ
// ==================================================

enum class MixTransitionType(val key: String, val label: String) {
    SIMPLE_FADE("simple_fade", "Fundido simple"),
    CROSSFADE("crossfade", "Crossfade"),
    FILTER("filter", "Filtro Sweep"),
    ECHO("echo", "Eco Out"),
    CUT("cut", "Corte Rítmico");

    companion object {
        fun fromKey(raw: String?): MixTransitionType =
            entries.find { it.key.equals(raw?.trim(), ignoreCase = true) } ?: CROSSFADE
    }
}

enum class MixTransitionCurve(val key: String, val label: String) {
    LINEAR("linear", "Lineal"),
    EQUAL_POWER("equal_power", "Equal-Power"),
    S_CURVE("s_curve", "Curva S");

    companion object {
        fun fromKey(raw: String?): MixTransitionCurve =
            entries.find { it.key.equals(raw?.trim(), ignoreCase = true) } ?: EQUAL_POWER
    }
}

enum class AutoDjSortMode(val key: String, val label: String) {
    PRESERVE("preserve", "Orden de playlist"),
    BPM_ASC("bpm_asc", "BPM creciente"),
    ENERGY_ASC("energy_asc", "Energía creciente"),
    HARMONIC_BPM("harmonic", "Tonalidad + BPM");

    companion object {
        fun fromKey(raw: String?): AutoDjSortMode =
            entries.find { it.key.equals(raw?.trim(), ignoreCase = true) } ?: HARMONIC_BPM
    }
}

data class MixTimelineTrack(
    val id: String,
    val songUri: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val bpm: Float = 120f,
    val musicalKey: String = "—",
    val energyScore: Float = 0.5f,
    val cueInMs: Long = 0L,
    val cueOutMs: Long = durationMs,
    val transitionDurationMs: Long = 8000L,
    val transitionBeats: Float = 16f,
    val useBeatsForTransition: Boolean = true,
    val transitionType: MixTransitionType = MixTransitionType.CROSSFADE,
    val transitionCurve: MixTransitionCurve = MixTransitionCurve.EQUAL_POWER,
    val transitionEffectParam: Float = 0.55f,
    val transitionEffectKey: String = "none",
    val matchBpm: Boolean = true
) {
    fun effectivePlayableMs(): Long = (cueOutMs - cueInMs).coerceAtLeast(1000L)

    fun resolvedTransitionMs(nextBpm: Float): Long {
        val raw = if (useBeatsForTransition && bpm > 20f) {
            val nextSafe = nextBpm.takeIf { it > 20f } ?: bpm
            val avgBpm = ((bpm + nextSafe) / 2f).coerceIn(50f, 200f)
            ((60_000f / avgBpm) * transitionBeats).toLong()
        } else {
            transitionDurationMs
        }
        val maxAllowed = (effectivePlayableMs() * 0.45f).toLong().coerceAtLeast(500L)
        return raw.coerceIn(500L, maxAllowed.coerceAtMost(32_000L))
    }
}

data class MixProject(
    val id: Long = 0L,
    val name: String,
    val description: String = "",
    val tracks: List<MixTimelineTrack> = emptyList(),
    val targetSampleRateHz: Int = 48_000,
    val exportFormat: DjExportFormat = DjExportFormat.WAV_24,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun estimatedTotalDurationMs(): Long {
        if (tracks.isEmpty()) return 0L
        var total = 0L
        for (i in tracks.indices) {
            val t = tracks[i]
            total += t.effectivePlayableMs()
            if (i < tracks.lastIndex) {
                val overlap = t.resolvedTransitionMs(tracks[i + 1].bpm)
                total = (total - overlap).coerceAtLeast(0L)
            }
        }
        return total
    }
}

data class MixRenderState(
    val isRendering: Boolean = false,
    val isPreviewingTransition: Boolean = false,
    val projectName: String = "",
    val progress: Float = 0f,
    val statusText: String = "",
    val completedPathOrUri: String? = null,
    val errorMessage: String? = null
)

object MixProjectCodec {
    fun encodeTracks(tracks: List<MixTimelineTrack>): String {
        val arr = JSONArray()
        tracks.forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("songUri", t.songUri)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("durationMs", t.durationMs)
                    put("bpm", t.bpm.toDouble())
                    put("musicalKey", t.musicalKey)
                    put("energyScore", t.energyScore.toDouble())
                    put("cueInMs", t.cueInMs)
                    put("cueOutMs", t.cueOutMs)
                    put("transitionDurationMs", t.transitionDurationMs)
                    put("transitionBeats", t.transitionBeats.toDouble())
                    put("useBeatsForTransition", t.useBeatsForTransition)
                    put("transitionType", t.transitionType.key)
                    put("transitionCurve", t.transitionCurve.key)
                    put("transitionEffectParam", t.transitionEffectParam.toDouble())
                    put("transitionEffectKey", t.transitionEffectKey)
                    put("matchBpm", t.matchBpm)
                }
            )
        }
        return arr.toString()
    }

    fun decodeTracks(rawJson: String): List<MixTimelineTrack> {
        val out = mutableListOf<MixTimelineTrack>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val duration = obj.optLong("durationMs", 180_000L).coerceAtLeast(1000L)
                out += MixTimelineTrack(
                    id = obj.optString("id", "tr_${i}_${System.nanoTime()}"),
                    songUri = obj.optString("songUri", ""),
                    title = obj.optString("title", "Pista"),
                    artist = obj.optString("artist", ""),
                    durationMs = duration,
                    bpm = obj.optDouble("bpm", 120.0).toFloat(),
                    musicalKey = obj.optString("musicalKey", "—"),
                    energyScore = obj.optDouble("energyScore", 0.5).toFloat(),
                    cueInMs = obj.optLong("cueInMs", 0L).coerceIn(0L, duration),
                    cueOutMs = obj.optLong("cueOutMs", duration).coerceIn(1000L, duration),
                    transitionDurationMs = obj.optLong("transitionDurationMs", 8000L).coerceIn(500L, 32_000L),
                    transitionBeats = obj.optDouble("transitionBeats", 16.0).toFloat().coerceIn(1f, 64f),
                    useBeatsForTransition = obj.optBoolean("useBeatsForTransition", true),
                    transitionType = MixTransitionType.fromKey(obj.optString("transitionType", "crossfade")),
                    transitionCurve = MixTransitionCurve.fromKey(obj.optString("transitionCurve", "equal_power")),
                    transitionEffectParam = obj.optDouble("transitionEffectParam", 0.55).toFloat().coerceIn(0f, 1f),
                    transitionEffectKey = obj.optString("transitionEffectKey", "none"),
                    matchBpm = obj.optBoolean("matchBpm", true)
                )
            }
        }
        return out
    }

    fun exportProjectJson(project: MixProject): String = JSONObject().apply {
        put("format", "muzicbit-mix-project-v1")
        put("name", project.name)
        put("description", project.description)
        put("targetSampleRateHz", project.targetSampleRateHz)
        put("exportFormat", project.exportFormat.key)
        put("createdAtMs", project.createdAtMs)
        put("updatedAtMs", project.updatedAtMs)
        put("tracks", JSONArray(encodeTracks(project.tracks)))
    }.toString(2)

    fun importProjectJson(rawJson: String): MixProject? = runCatching {
        val obj = JSONObject(rawJson)
        val name = obj.optString("name", "Mezcla importada").trim().ifBlank { "Mezcla importada" }
        val tracksArr = obj.optJSONArray("tracks")?.toString() ?: return null
        val tracks = decodeTracks(tracksArr).filter { it.songUri.isNotBlank() }
        MixProject(
            id = 0L,
            name = name,
            description = obj.optString("description", ""),
            tracks = tracks,
            targetSampleRateHz = obj.optInt("targetSampleRateHz", 48_000).let { if (it == 44_100) 44_100 else 48_000 },
            exportFormat = DjExportFormat.fromKey(obj.optString("exportFormat", "wav24")) ?: DjExportFormat.WAV_24,
            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
            updatedAtMs = System.currentTimeMillis()
        )
    }.getOrNull()

    fun encodeHotCues(cues: List<HotCuePoint>): String {
        val arr = JSONArray()
        cues.sortedBy { it.index }.forEach { cue ->
            arr.put(
                JSONObject().apply {
                    put("index", cue.index)
                    put("positionMs", cue.positionMs)
                    put("label", cue.label)
                    put("colorHex", cue.colorHex)
                }
            )
        }
        return arr.toString()
    }

    fun decodeHotCues(rawJson: String): List<HotCuePoint> {
        val out = mutableListOf<HotCuePoint>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val idx = obj.optInt("index", i).coerceIn(0, 7)
                out += HotCuePoint(
                    index = idx,
                    positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L),
                    label = obj.optString("label", "Cue ${idx + 1}"),
                    colorHex = obj.optString("colorHex", HotCuePoint.DEFAULT_PAD_COLORS[idx])
                )
            }
        }
        return out.distinctBy { it.index }.sortedBy { it.index }
    }

    fun encodeFloatArray(arr: FloatArray): String {
        val j = JSONArray()
        arr.forEach { j.put(it.toDouble()) }
        return j.toString()
    }

    fun decodeFloatArray(raw: String): FloatArray = runCatching {
        val j = JSONArray(raw)
        FloatArray(j.length()) { idx -> j.optDouble(idx, 0.0).toFloat() }
    }.getOrDefault(FloatArray(0))

    fun encodeLongList(list: List<Long>): String {
        val j = JSONArray()
        list.forEach { j.put(it) }
        return j.toString()
    }

    fun decodeLongList(raw: String): List<Long> = runCatching {
        val j = JSONArray(raw)
        List(j.length()) { idx -> j.optLong(idx, 0L) }
    }.getOrDefault(emptyList())
}
