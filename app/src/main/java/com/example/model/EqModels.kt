package com.example.model

import kotlin.math.pow

/**
 * Modos del ecualizador propio en 32-bit float.
 */
enum class EqMode(val key: String, val label: String) {
    BASIC("basic", "Básico"),
    ADVANCED("advanced", "Avanzado")
}

/**
 * Tipo de filtro biquad aplicado por cada banda.
 */
enum class BiquadFilterType {
    PEAKING,
    LOW_SHELF,
    HIGH_SHELF
}

/**
 * Configuración individual de una banda paramétrica del ecualizador.
 */
data class EqBandConfig(
    val index: Int,
    val frequencyHz: Float,
    val gainDb: Float,
    val qFactor: Float = 1.41f,
    val filterType: BiquadFilterType = BiquadFilterType.PEAKING
)

/**
 * Modo de funcionamiento del ecualizador adaptativo dinámico.
 */
enum class AdaptiveEqMode(val key: String, val label: String) {
    GENRE("genre", "Por género"),
    ANALYSIS("analysis", "Por análisis"),
    BOTH("both", "Ambos");

    companion object {
        fun fromKey(raw: String?): AdaptiveEqMode? = when (raw?.trim()?.lowercase()) {
            "genre", "genero", "género" -> GENRE
            "analysis", "analisis", "análisis" -> ANALYSIS
            "both", "ambos" -> BOTH
            else -> null
        }
    }
}

/**
 * Velocidad de ataque/liberación e integración del ecualizador adaptativo.
 */
enum class AdaptiveEqSpeed(
    val key: String,
    val label: String,
    val integrationSec: Double,
    val attackSec: Double,
    val releaseSec: Double
) {
    SLOW("slow", "Lenta", 5.0, 3.8, 5.5),
    MEDIUM("medium", "Media", 3.5, 2.2, 3.5),
    FAST("fast", "Rápida", 2.0, 1.0, 1.8);

    companion object {
        fun fromKey(raw: String?): AdaptiveEqSpeed? = when (raw?.trim()?.lowercase()) {
            "slow", "lenta", "lento" -> SLOW
            "medium", "media", "medio" -> MEDIUM
            "fast", "rapida", "rápida", "rapido", "rápido" -> FAST
            else -> null
        }
    }
}

/**
 * Curvas espectrales objetivo de 5 bandas (80 Hz, 250 Hz, 1 kHz, 4 kHz, 12 kHz) por género.
 */
enum class AdaptiveGenreProfile(
    val key: String,
    val label: String,
    val targetCurveDb: FloatArray
) {
    ROCK("rock", "Rock", floatArrayOf(2.5f, 0.5f, -1.0f, 1.5f, 2.0f)),
    POP("pop", "Pop", floatArrayOf(1.5f, 0.5f, 0.5f, 1.5f, 1.5f)),
    ELECTRONIC("electronic", "Electrónica", floatArrayOf(3.5f, -0.5f, -1.5f, 1.5f, 2.5f)),
    HIP_HOP("hiphop", "Hip-Hop", floatArrayOf(4.0f, 1.0f, -1.0f, 0.5f, 1.0f)),
    JAZZ("jazz", "Jazz", floatArrayOf(1.0f, 1.0f, 0.0f, 0.5f, 1.5f)),
    CLASSICAL("classical", "Clásica", floatArrayOf(1.0f, 0.0f, 0.0f, 1.0f, 2.0f)),
    ACOUSTIC("acoustic", "Acústica", floatArrayOf(0.5f, 0.5f, 1.0f, 1.5f, 1.0f)),
    VOCAL("vocal", "Vocal", floatArrayOf(-1.5f, -0.5f, 2.5f, 2.0f, 0.5f)),
    NEUTRAL("neutral", "Neutral", floatArrayOf(0f, 0f, 0f, 0f, 0f));

    companion object {
        fun fromMetadataGenre(rawGenre: String?): AdaptiveGenreProfile {
            val g = rawGenre?.trim()?.lowercase().orEmpty()
            if (g.isEmpty()) return NEUTRAL
            return when {
                "rock" in g || "metal" in g || "punk" in g || "indie" in g || "grunge" in g || "alt" in g -> ROCK
                "electr" in g || "edm" in g || "house" in g || "techno" in g || "trance" in g ||
                    "dubstep" in g || "dnb" in g || "synth" in g || "ambient" in g -> ELECTRONIC
                "hip" in g || "rap" in g || "trap" in g || "r&b" in g || "urban" in g || "reggaeton" in g -> HIP_HOP
                "jazz" in g || "blues" in g || "swing" in g || "bossa" in g || "soul" in g || "funk" in g -> JAZZ
                "clas" in g || "classic" in g || "orchestr" in g || "symphon" in g || "opera" in g || "baroq" in g -> CLASSICAL
                "acúst" in g || "acoust" in g || "folk" in g || "country" in g || "unplugged" in g -> ACOUSTIC
                "vocal" in g || "capella" in g || "choral" in g || "ballad" in g || "cantautor" in g -> VOCAL
                "pop" in g || "dance" in g || "disco" in g || "latin" in g -> POP
                else -> NEUTRAL
            }
        }
    }
}

object AdaptiveEqBands {
    val BAND_FREQUENCIES_HZ = floatArrayOf(80f, 250f, 1000f, 4000f, 12000f)
    val BAND_Q_FACTORS = floatArrayOf(0.707f, 1.0f, 1.0f, 1.0f, 0.707f)
    val BAND_FILTER_TYPES = arrayOf(
        BiquadFilterType.LOW_SHELF,
        BiquadFilterType.PEAKING,
        BiquadFilterType.PEAKING,
        BiquadFilterType.PEAKING,
        BiquadFilterType.HIGH_SHELF
    )
    val BAND_LABELS = listOf("Graves", "Med-Graves", "Medios", "Agudos", "Brillo")
    const val MAX_CORRECTION_DB = 6.0f
}

/**
 * Configuración del modo "EQ adaptativo" que se aplica como capa adicional sobre el EQ del usuario.
 */
data class AdaptiveEqSettings(
    val enabled: Boolean = false,
    val intensityPercent: Int = 60,
    val speed: AdaptiveEqSpeed = AdaptiveEqSpeed.MEDIUM,
    val mode: AdaptiveEqMode = AdaptiveEqMode.BOTH,
    val frozen: Boolean = false,
    val frozenOffsetsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)
)

/**
 * Estado en vivo del procesador de ecualización para diagnóstico y visualización.
 */
data class EqualizerLiveDiagnostics(
    val processorActive: Boolean = false,
    val eqEnabled: Boolean = true,
    val sampleRateHz: Int = 0,
    val inputEncodingLabel: String = "Sin configurar",
    val activeFilterCount: Int = 0,
    val userFilterCount: Int = 0,
    val adaptiveFilterCount: Int = 0,
    val adaptiveEnabled: Boolean = false,
    val adaptiveFrozen: Boolean = false,
    val adaptiveProfileName: String = AdaptiveGenreProfile.NEUTRAL.label,
    val adaptiveBandOffsetsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val adaptiveCompensationDb: Float = 0f
)

/**
 * Estado completo del procesador DSP de ecualización en 32-bit float.
 */
data class EqState(
    val enabled: Boolean = true,
    val mode: EqMode = EqMode.BASIC,
    val presetName: String = "Plano",
    val bandCount: Int = 10,
    val bands: List<EqBandConfig> = EqBandGenerator.createBands(10),
    // Controles del modo básico (en dB o porcentaje 0..100)
    val basicBassDb: Float = 0f,
    val basicMidDb: Float = 0f,
    val basicTrebleDb: Float = 0f,
    val bassBoostPercent: Int = 0,
    val virtualizerPercent: Int = 0,
    // Controles maestros / avanzados
    val preampDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    val limiterThresholdDb: Float = -0.3f,
    val balanceLr: Float = 0f, // -1.0f izquierda .. 0.0f centro .. +1.0f derecha
    val autoEqPerTrack: Boolean = false,
    // Capa adicional adaptativa en tiempo real (no sobrescribe las bandas del usuario)
    val adaptive: AdaptiveEqSettings = AdaptiveEqSettings()
)

/**
 * Preset de ecualización guardado en Room o integrado por defecto.
 */
data class EqPreset(
    val id: Long = 0L,
    val name: String,
    val isBuiltIn: Boolean = false,
    val mode: EqMode = EqMode.ADVANCED,
    val bandCount: Int = 10,
    val bands: List<EqBandConfig>,
    val basicBassDb: Float = 0f,
    val basicMidDb: Float = 0f,
    val basicTrebleDb: Float = 0f,
    val bassBoostPercent: Int = 0,
    val virtualizerPercent: Int = 0,
    val preampDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    val balanceLr: Float = 0f
)

/**
 * Generador logarítmico de frecuencias entre 20 Hz y 20 kHz para 10 a 31 bandas.
 */
object EqBandGenerator {
    private val tenBandFreqs = listOf(
        31.25f, 62.5f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    )

    private val thirtyOneBandFreqs = listOf(
        20f, 25f, 31.5f, 40f, 50f, 63f, 80f, 100f, 125f, 160f,
        200f, 250f, 315f, 400f, 500f, 630f, 800f, 1000f, 1250f, 1600f,
        2000f, 2500f, 3150f, 4000f, 5000f, 6300f, 8000f, 10000f, 12500f, 16000f, 20000f
    )

    fun frequenciesForCount(count: Int): List<Float> {
        val clamped = count.coerceIn(10, 31)
        if (clamped == 10) return tenBandFreqs
        if (clamped == 31) return thirtyOneBandFreqs
        val minFreq = 25.0
        val maxFreq = 18000.0
        val defaultQ = if (clamped >= 24) 4.3f else if (clamped >= 15) 2.2f else 1.41f
        return (0 until clamped).map { idx ->
            val ratio = idx.toDouble() / (clamped - 1).toDouble()
            (minFreq * (maxFreq / minFreq).pow(ratio)).toFloat()
        }
    }

    fun createBands(count: Int, gains: List<Float> = emptyList()): List<EqBandConfig> {
        val freqs = frequenciesForCount(count)
        val defaultQ = when {
            freqs.size >= 25 -> 4.3f
            freqs.size >= 16 -> 2.4f
            else -> 1.41f
        }
        return freqs.mapIndexed { index, freq ->
            val type = when (index) {
                0 -> BiquadFilterType.LOW_SHELF
                freqs.lastIndex -> BiquadFilterType.HIGH_SHELF
                else -> BiquadFilterType.PEAKING
            }
            EqBandConfig(
                index = index,
                frequencyHz = freq,
                gainDb = gains.getOrElse(index) { 0f }.coerceIn(-15f, 15f),
                qFactor = defaultQ,
                filterType = type
            )
        }
    }

    /**
     * Remapea linealmente ganancias de un conteo de bandas a otro (ej. 10 -> 20 o 31) conservando la curva.
     */
    fun resampleBands(sourceBands: List<EqBandConfig>, targetCount: Int): List<EqBandConfig> {
        val clamped = targetCount.coerceIn(10, 31)
        if (sourceBands.isEmpty()) return createBands(clamped)
        val targetFreqs = frequenciesForCount(clamped)
        val defaultQ = when {
            clamped >= 25 -> 4.3f
            clamped >= 16 -> 2.4f
            else -> 1.41f
        }
        return targetFreqs.mapIndexed { index, freq ->
            val gain = interpolateGainAtFreq(sourceBands, freq)
            val type = when (index) {
                0 -> BiquadFilterType.LOW_SHELF
                targetFreqs.lastIndex -> BiquadFilterType.HIGH_SHELF
                else -> BiquadFilterType.PEAKING
            }
            EqBandConfig(
                index = index,
                frequencyHz = freq,
                gainDb = gain.coerceIn(-15f, 15f),
                qFactor = defaultQ,
                filterType = type
            )
        }
    }

    private fun interpolateGainAtFreq(bands: List<EqBandConfig>, freq: Float): Float {
        if (bands.size == 1) return bands.first().gainDb
        val sorted = bands.sortedBy { it.frequencyHz }
        if (freq <= sorted.first().frequencyHz) return sorted.first().gainDb
        if (freq >= sorted.last().frequencyHz) return sorted.last().gainDb
        for (i in 0 until sorted.lastIndex) {
            val left = sorted[i]
            val right = sorted[i + 1]
            if (freq in left.frequencyHz..right.frequencyHz) {
                val logLeft = kotlin.math.ln(left.frequencyHz)
                val logRight = kotlin.math.ln(right.frequencyHz)
                val t = (kotlin.math.ln(freq) - logLeft) / (logRight - logLeft).coerceAtLeast(0.0001f)
                return left.gainDb + (right.gainDb - left.gainDb) * t
            }
        }
        return 0f
    }
}

/**
 * Presets integrados solicitados: Plano, Rock, Pop, Jazz, Clásica, Electrónica,
 * Hip-Hop, Acústico, Vocal, Bass Boost, Treble Boost, Lo-Fi y Cine.
 */
object DefaultEqPresets {
    val builtInPresets: List<EqPreset> = listOf(
        preset("Plano", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), 0f, 0f, 0f, 0, 0),
        preset("Rock", listOf(4.5f, 3.2f, 1.5f, -1.0f, -1.5f, 0.5f, 2.5f, 4.0f, 4.5f, 3.8f), 4f, -1f, 4f, 20, 15),
        preset("Pop", listOf(-1.0f, 1.5f, 3.0f, 3.8f, 2.5f, 0.5f, -1.0f, 1.0f, 2.5f, 3.0f), 2f, 2.5f, 2f, 10, 10),
        preset("Jazz", listOf(2.5f, 1.8f, 0.5f, 1.5f, -1.2f, -1.2f, 1.0f, 2.2f, 3.0f, 2.5f), 2f, 0f, 2.5f, 10, 25),
        preset("Clásica", listOf(3.0f, 2.2f, 1.0f, 0.0f, -0.5f, 0.0f, 1.0f, 2.5f, 3.5f, 4.0f), 2.5f, 0f, 3.5f, 0, 30),
        preset("Electrónica", listOf(5.5f, 4.5f, 2.0f, 0.0f, -2.0f, 1.0f, 2.5f, 3.5f, 4.5f, 5.0f), 5f, -1f, 4.5f, 35, 25),
        preset("Hip-Hop", listOf(6.0f, 5.0f, 3.0f, 0.5f, -1.5f, -1.0f, 1.0f, 2.0f, 3.0f, 2.5f), 5.5f, -1f, 2.5f, 45, 10),
        preset("Acústico", listOf(2.0f, 1.5f, 1.0f, 0.5f, 1.5f, 2.0f, 2.5f, 3.0f, 2.0f, 1.5f), 1.5f, 1.5f, 2.5f, 0, 20),
        preset("Vocal", listOf(-2.5f, -2.0f, -1.0f, 1.5f, 4.0f, 4.5f, 3.5f, 1.5f, 0.0f, -1.0f), -2f, 4f, 1f, 0, 10),
        preset("Bass Boost", listOf(7.5f, 6.0f, 4.0f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f), 7f, 0f, 0f, 65, 0),
        preset("Treble Boost", listOf(0f, 0f, 0f, 0f, 0f, 1.5f, 3.5f, 5.5f, 7.0f, 7.5f), 0f, 0.5f, 6.5f, 0, 10),
        preset("Lo-Fi", listOf(3.0f, 2.5f, 1.5f, 0.5f, -1.5f, -2.5f, -4.0f, -5.5f, -7.0f, -8.5f), 2.5f, -1.5f, -6f, 25, 35),
        preset("Cine", listOf(5.0f, 4.0f, 2.0f, 0.0f, -1.0f, 1.5f, 2.5f, 3.5f, 4.0f, 3.5f), 4.5f, 1f, 3.5f, 35, 55)
    )

    private fun preset(
        name: String,
        gains: List<Float>,
        bass: Float,
        mid: Float,
        treble: Float,
        bassBoost: Int,
        virtualizer: Int
    ): EqPreset = EqPreset(
        name = name,
        isBuiltIn = true,
        mode = EqMode.ADVANCED,
        bandCount = 10,
        bands = EqBandGenerator.createBands(10, gains),
        basicBassDb = bass,
        basicMidDb = mid,
        basicTrebleDb = treble,
        bassBoostPercent = bassBoost,
        virtualizerPercent = virtualizer,
        preampDb = -1.5f,
        limiterEnabled = true,
        balanceLr = 0f
    )
}
