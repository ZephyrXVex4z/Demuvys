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
    val autoEqPerTrack: Boolean = false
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
