package com.example.dj.audio

import com.example.dj.model.DjTrackAnalysis
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Analizador offline exclusivo del Modo DJ:
 * - Detección de BPM (65..185 BPM) con autocorrelación sobre curva de energía / onsets
 * - Fase de primer beat y generación completa de rejilla de beats (beatgrid)
 * - Estimación de tonalidad musical / Camelot (Krumhansl-Schmuckler) y energía
 * - Forma de onda resumida de alta resolución para la vista con zoom y visión general
 */
object DjTrackAnalyzer {

    private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val MAJOR_CAMELOT = listOf("8B", "3B", "10B", "5B", "12B", "7B", "2B", "9B", "4B", "11B", "6B", "1B")
    private val MINOR_CAMELOT = listOf("5A", "12A", "7A", "2A", "9A", "4A", "11A", "6A", "1A", "8A", "3A", "10A")

    private val MAJOR_PROFILE = floatArrayOf(
        6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f
    )
    private val MINOR_PROFILE = floatArrayOf(
        6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f
    )

    fun analyzeInterleavedPcm(
        songUri: String,
        interleavedStereo: FloatArray,
        sampleRateHz: Int,
        durationMsOverride: Long? = null,
        peakResolution: Int = 360
    ): DjTrackAnalysis {
        val totalFrames = (interleavedStereo.size / 2).coerceAtLeast(1)
        val durationMs = durationMsOverride?.takeIf { it > 0L }
            ?: ((totalFrames * 1000.0) / sampleRateHz.coerceAtLeast(8000)).toLong()

        val peaks = extractWaveformPeaks(interleavedStereo, peakResolution)
        val (bpm, firstBeatMs, beatGridMs) = detectBpmAndBeatGrid(
            interleavedStereo = interleavedStereo,
            sampleRateHz = sampleRateHz,
            durationMs = durationMs
        )
        val musicalKey = detectMusicalKey(interleavedStereo, sampleRateHz)
        val energy = computeEnergyScore(interleavedStereo)

        return DjTrackAnalysis(
            songUri = songUri,
            bpm = bpm,
            firstBeatMs = firstBeatMs,
            beatGridMs = beatGridMs,
            musicalKey = musicalKey,
            energyScore = energy,
            waveformPeaks = peaks,
            analyzedSampleRate = sampleRateHz,
            durationMs = durationMs
        )
    }

    fun extractWaveformPeaks(interleavedStereo: FloatArray, bins: Int = 360): FloatArray {
        val totalFrames = interleavedStereo.size / 2
        if (totalFrames <= 0 || bins <= 0) return FloatArray(bins)
        val out = FloatArray(bins)
        var maxPeak = 1e-4f
        for (b in 0 until bins) {
            val start = ((b.toLong() * totalFrames) / bins).toInt()
            val end = (((b + 1).toLong() * totalFrames) / bins).toInt().coerceAtLeast(start + 1).coerceAtMost(totalFrames)
            val stride = ((end - start) / 64).coerceAtLeast(1)
            var peak = 0f
            var i = start
            while (i < end) {
                val l = abs(interleavedStereo[i * 2])
                val r = abs(interleavedStereo[i * 2 + 1])
                val v = 0.5f * (l + r)
                if (v > peak) peak = v
                i += stride
            }
            out[b] = peak
            if (peak > maxPeak) maxPeak = peak
        }
        val norm = 1f / maxPeak
        for (b in out.indices) {
            out[b] = (out[b] * norm).coerceIn(0f, 1f)
        }
        return out
    }

    fun detectBpmAndBeatGrid(
        interleavedStereo: FloatArray,
        sampleRateHz: Int,
        durationMs: Long
    ): Triple<Float, Long, List<Long>> {
        val totalFrames = interleavedStereo.size / 2
        if (totalFrames < sampleRateHz * 2) {
            val fallbackGrid = buildBeatGrid(120f, 0L, durationMs)
            return Triple(120f, 0L, fallbackGrid)
        }

        // Filtro paso bajos simple (~180 Hz) sobre suma mono para aislar bombos/graves + transitorios
        val hopFrames = (sampleRateHz / 100).coerceAtLeast(256) // ~100 ventanas/s (10 ms)
        val onsetRateHz = sampleRateHz.toFloat() / hopFrames.toFloat()
        val windowCount = (totalFrames / hopFrames).coerceAtMost(9_000) // máx 90 s para análisis ágil

        val lowAlpha = (1f - kotlin.math.exp(-2.0 * PI * 180.0 / sampleRateHz)).toFloat()
        var lpState = 0f
        var prevEnergy = 0f
        val onset = FloatArray(windowCount)

        for (w in 0 until windowCount) {
            val start = w * hopFrames
            var bassEnergy = 0f
            var fullEnergy = 0f
            for (k in 0 until hopFrames) {
                val idx = (start + k) * 2
                val mono = 0.5f * (interleavedStereo[idx] + interleavedStereo[idx + 1])
                lpState += lowAlpha * (mono - lpState)
                bassEnergy += lpState * lpState
                fullEnergy += mono * mono
            }
            val combined = 0.72f * sqrt(bassEnergy / hopFrames) + 0.28f * sqrt(fullEnergy / hopFrames)
            val flux = (combined - prevEnergy).coerceAtLeast(0f)
            onset[w] = flux
            prevEnergy = combined * 0.85f + prevEnergy * 0.15f
        }

        // Normalizar curva de onset y restar media móvil local
        val meanSmooth = FloatArray(windowCount)
        val rad = 16
        for (i in 0 until windowCount) {
            var sum = 0f
            val a = (i - rad).coerceAtLeast(0)
            val b = (i + rad).coerceAtMost(windowCount - 1)
            for (j in a..b) sum += onset[j]
            meanSmooth[i] = (onset[i] - sum / (b - a + 1)).coerceAtLeast(0f)
        }

        // Autocorrelación entre 65 BPM y 185 BPM con ligero sesgo perceptual hacia 100..145 BPM
        val minLag = ((60f / 185f) * onsetRateHz).roundToInt().coerceAtLeast(15)
        val maxLag = ((60f / 65f) * onsetRateHz).roundToInt().coerceAtMost(windowCount / 2)

        var bestLag = ((60f / 120f) * onsetRateHz).roundToInt()
        var bestScore = -1f
        val scores = FloatArray(maxLag + 1)

        for (lag in minLag..maxLag) {
            var ac = 0f
            val limit = windowCount - lag
            for (i in 0 until limit) {
                ac += meanSmooth[i] * meanSmooth[i + lag]
            }
            val bpmCandidate = (60f * onsetRateHz) / lag
            // Sesgo suave centrado en ~122 BPM para desambiguar dobles/mitades
            val octavePrior = kotlin.math.exp(-0.5f * ((bpmCandidate - 122f) / 42f).let { it * it })
            val score = (ac / limit.coerceAtLeast(1)) * (0.75f + 0.25f * octavePrior)
            scores[lag] = score
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }

        // Refinamiento parabólico del mejor lag
        val refinedLag = if (bestLag in (minLag + 1) until maxLag) {
            val s0 = scores[bestLag - 1]
            val s1 = scores[bestLag]
            val s2 = scores[bestLag + 1]
            val denom = 2f * (s0 - 2f * s1 + s2)
            if (abs(denom) > 1e-7f) {
                bestLag + ((s0 - s2) / denom).coerceIn(-0.5f, 0.5f)
            } else bestLag.toFloat()
        } else bestLag.toFloat()

        var detectedBpm = ((60f * onsetRateHz) / refinedLag).coerceIn(60f, 195f)
        if (bestScore <= 1e-7f) detectedBpm = 120f
        detectedBpm = (detectedBpm * 10f).roundToInt() / 10f

        // Alinear fase del primer beat comparando trenes de pulsos en el periodo elegido
        val periodBins = ((60f / detectedBpm) * onsetRateHz).coerceAtLeast(4f)
        val phaseSteps = periodBins.roundToInt().coerceIn(8, 120)
        var bestPhaseOffsetBins = 0f
        var bestPhaseScore = -1f
        for (step in 0 until phaseSteps) {
            val phase = (step.toFloat() / phaseSteps) * periodBins
            var acc = 0f
            var p = phase
            while (p < windowCount) {
                val idx = p.roundToInt().coerceIn(0, windowCount - 1)
                val prev = (idx - 1).coerceAtLeast(0)
                val next = (idx + 1).coerceAtMost(windowCount - 1)
                acc += meanSmooth[idx] + 0.5f * (meanSmooth[prev] + meanSmooth[next])
                p += periodBins
            }
            if (acc > bestPhaseScore) {
                bestPhaseScore = acc
                bestPhaseOffsetBins = phase
            }
        }

        val firstBeatMs = ((bestPhaseOffsetBins / onsetRateHz) * 1000f).toLong().coerceIn(0L, durationMs)
        val beatGrid = buildBeatGrid(detectedBpm, firstBeatMs, durationMs)
        return Triple(detectedBpm, firstBeatMs, beatGrid)
    }

    fun buildBeatGrid(bpm: Float, firstBeatMs: Long, durationMs: Long): List<Long> {
        val safeBpm = bpm.coerceIn(50f, 220f)
        val beatPeriodMs = 60_000.0 / safeBpm
        if (durationMs <= 0L || beatPeriodMs <= 50.0) return emptyList()
        val beats = ArrayList<Long>((durationMs / beatPeriodMs).toInt() + 4)
        // Extender hacia atrás si el primer beat detectado quedó después del inicio
        var pos = firstBeatMs.toDouble()
        while (pos - beatPeriodMs >= 0.0) {
            pos -= beatPeriodMs
        }
        while (pos <= durationMs) {
            beats += pos.roundToInt().toLong().coerceAtLeast(0L)
            pos += beatPeriodMs
        }
        return beats
    }

    fun computeBarAndBeat(positionMs: Long, bpm: Float, firstBeatMs: Long): Pair<Int, Int> {
        val beatMs = 60_000.0 / bpm.coerceIn(50f, 220f)
        var anchor = firstBeatMs.toDouble()
        while (anchor - beatMs >= 0.0) anchor -= beatMs
        val relBeats = kotlin.math.floor((positionMs - anchor + 12.0) / beatMs).toInt().coerceAtLeast(0)
        val bar = (relBeats / 4) + 1
        val beatInBar = (relBeats % 4) + 1
        return bar to beatInBar
    }

    /**
     * Calcula la distancia de fase en milisegundos hacia el beat más cercano de un deck,
     * normalizada respecto a su periodo para sincronizar fase en vivo (`SYNC`).
     */
    fun nearestBeatErrorMs(positionMs: Long, bpm: Float, firstBeatMs: Long): Double {
        val beatMs = 60_000.0 / bpm.coerceIn(50f, 220f)
        val diff = positionMs - firstBeatMs
        val mod = ((diff % beatMs) + beatMs) % beatMs
        return if (mod > beatMs / 2.0) mod - beatMs else mod
    }

    fun detectMusicalKey(interleavedStereo: FloatArray, sampleRateHz: Int): String {
        val totalFrames = interleavedStereo.size / 2
        if (totalFrames < sampleRateHz) return "—"
        // Goertzel de cromas para octavas 3..5 (C3 = 130.81 Hz .. B5 = 987.77 Hz)
        val chroma = FloatArray(12)
        val stepFrames = (totalFrames / (sampleRateHz * 16)).coerceAtLeast(1)
        val sampleLimit = (totalFrames / stepFrames).coerceAtMost(sampleRateHz * 18)
        val mono = FloatArray(sampleLimit) { idx ->
            val src = idx * stepFrames * 2
            0.5f * (interleavedStereo[src] + interleavedStereo[src + 1])
        }
        val effRate = sampleRateHz.toDouble() / stepFrames
        val blockSize = min(mono.size, 4096)
        if (blockSize < 512) return "—"

        for (pc in 0 until 12) {
            var power = 0f
            for (octaveOffset in 0..2) {
                val midi = 48 + pc + octaveOffset * 12
                val freq = 440.0 * 2.0.let { Math.pow(it, (midi - 69) / 12.0) }
                if (freq >= effRate * 0.45) continue
                power += goertzelMagnitudeSq(mono, blockSize, freq, effRate)
            }
            chroma[pc] = power
        }

        var bestName = "8A Am"
        var bestCorr = Float.NEGATIVE_INFINITY
        for (root in 0 until 12) {
            val corrMaj = pearsonRotated(chroma, MAJOR_PROFILE, root)
            if (corrMaj > bestCorr) {
                bestCorr = corrMaj
                bestName = "${MAJOR_CAMELOT[root]} ${NOTE_NAMES[root]}"
            }
            val corrMin = pearsonRotated(chroma, MINOR_PROFILE, root)
            if (corrMin > bestCorr) {
                bestCorr = corrMin
                bestName = "${MINOR_CAMELOT[root]} ${NOTE_NAMES[root]}m"
            }
        }
        return bestName
    }

    fun camelotDistance(keyA: String, keyB: String): Int {
        val camA = keyA.substringBefore(' ').trim()
        val camB = keyB.substringBefore(' ').trim()
        if (camA.length < 2 || camB.length < 2) return 4
        val numA = camA.dropLast(1).toIntOrNull() ?: return 4
        val numB = camB.dropLast(1).toIntOrNull() ?: return 4
        val modeA = camA.last()
        val modeB = camB.last()
        val ringDist = min(abs(numA - numB), 12 - abs(numA - numB))
        return if (modeA == modeB) ringDist else ringDist + if (numA == numB) 1 else 2
    }

    fun computeEnergyScore(interleavedStereo: FloatArray): Float {
        if (interleavedStereo.isEmpty()) return 0.5f
        val stride = (interleavedStereo.size / 12_000).coerceAtLeast(2)
        var sumSq = 0.0
        var n = 0
        var i = 0
        while (i < interleavedStereo.size) {
            val s = interleavedStereo[i]
            sumSq += s * s
            n++
            i += stride
        }
        val rms = sqrt(sumSq / max(1, n)).toFloat()
        return (rms / 0.32f).coerceIn(0.05f, 1f)
    }

    private fun goertzelMagnitudeSq(samples: FloatArray, n: Int, freqHz: Double, sampleRateHz: Double): Float {
        val omega = 2.0 * PI * freqHz / sampleRateHz
        val coeff = 2.0 * cos(omega)
        var s0 = 0.0
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until n) {
            s0 = samples[i] + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val real = s1 - s2 * cos(omega)
        val imag = s2 * sin(omega)
        return ((real * real + imag * imag) / (n.toDouble() * n.toDouble())).toFloat()
    }

    private fun pearsonRotated(chroma: FloatArray, profile: FloatArray, shift: Int): Float {
        var meanC = 0f
        var meanP = 0f
        for (i in 0 until 12) {
            meanC += chroma[(i + shift) % 12]
            meanP += profile[i]
        }
        meanC /= 12f
        meanP /= 12f
        var num = 0f
        var denC = 0f
        var denP = 0f
        for (i in 0 until 12) {
            val dc = chroma[(i + shift) % 12] - meanC
            val dp = profile[i] - meanP
            num += dc * dp
            denC += dc * dc
            denP += dp * dp
        }
        val den = sqrt(denC * denP)
        return if (den > 1e-9f) num / den else 0f
    }
}
