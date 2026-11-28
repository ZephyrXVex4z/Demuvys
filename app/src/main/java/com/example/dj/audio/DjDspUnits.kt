package com.example.dj.audio

import com.example.dj.model.CrossfaderCurve
import com.example.dj.model.DjEffectSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Curvas de Crossfader del mezclador DJ:
 * - SMOOTH: cruce lineal suave
 * - EQUAL_POWER: potencia constante sin caída de volumen en el centro
 * - CUT: curva rápida para scratch y cortes inmediatos
 */
object CrossfaderMath {
    fun computeGains(crossfader: Float, curve: CrossfaderCurve): Pair<Float, Float> {
        val x = crossfader.coerceIn(0f, 1f)
        return when (curve) {
            CrossfaderCurve.SMOOTH -> (1f - x) to x
            CrossfaderCurve.EQUAL_POWER -> {
                val angle = x * (PI / 2.0)
                cos(angle).toFloat() to sin(angle).toFloat()
            }
            CrossfaderCurve.CUT -> {
                val gainA = if (x > 0.92f) ((1f - x) / 0.08f).coerceIn(0f, 1f) else 1f
                val gainB = if (x < 0.08f) (x / 0.08f).coerceIn(0f, 1f) else 1f
                gainA to gainB
            }
        }
    }
}

/**
 * Filtro biquad estéreo reutilizable para EQ de 3 bandas y filtro resonante LPF/HPF de DJ.
 */
class DjStereoBiquad {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f

    private var x1L = 0f
    private var x2L = 0f
    private var y1L = 0f
    private var y2L = 0f
    private var x1R = 0f
    private var x2R = 0f
    private var y1R = 0f
    private var y2R = 0f

    fun setLowShelf(sampleRate: Int, freqHz: Float, gainDb: Float) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / 2.0 * sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val rawB0 = a * ((a + 1) - (a - 1) * cosW + twoSqrtAAlpha)
        val rawB1 = 2.0 * a * ((a - 1) - (a + 1) * cosW)
        val rawB2 = a * ((a + 1) - (a - 1) * cosW - twoSqrtAAlpha)
        val rawA0 = (a + 1) + (a - 1) * cosW + twoSqrtAAlpha
        val rawA1 = -2.0 * ((a - 1) + (a + 1) * cosW)
        val rawA2 = (a + 1) + (a - 1) * cosW - twoSqrtAAlpha
        assignNormalized(rawB0, rawB1, rawB2, rawA0, rawA1, rawA2)
    }

    fun setPeaking(sampleRate: Int, freqHz: Float, q: Float, gainDb: Float) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / (2.0 * q.coerceIn(0.4f, 6f))

        val rawB0 = 1.0 + alpha * a
        val rawB1 = -2.0 * cosW
        val rawB2 = 1.0 - alpha * a
        val rawA0 = 1.0 + alpha / a
        val rawA1 = -2.0 * cosW
        val rawA2 = 1.0 - alpha / a
        assignNormalized(rawB0, rawB1, rawB2, rawA0, rawA1, rawA2)
    }

    fun setHighShelf(sampleRate: Int, freqHz: Float, gainDb: Float) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / 2.0 * sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val rawB0 = a * ((a + 1) + (a - 1) * cosW + twoSqrtAAlpha)
        val rawB1 = -2.0 * a * ((a - 1) + (a + 1) * cosW)
        val rawB2 = a * ((a + 1) + (a - 1) * cosW - twoSqrtAAlpha)
        val rawA0 = (a + 1) - (a - 1) * cosW + twoSqrtAAlpha
        val rawA1 = 2.0 * ((a - 1) - (a + 1) * cosW)
        val rawA2 = (a + 1) - (a - 1) * cosW - twoSqrtAAlpha
        assignNormalized(rawB0, rawB1, rawB2, rawA0, rawA1, rawA2)
    }

    fun setLowPass(sampleRate: Int, freqHz: Float, q: Float = 1.4f) {
        val w0 = 2.0 * PI * freqHz.coerceIn(40f, sampleRate * 0.45f) / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / (2.0 * q)
        val rawB0 = (1.0 - cosW) / 2.0
        val rawB1 = 1.0 - cosW
        val rawB2 = (1.0 - cosW) / 2.0
        val rawA0 = 1.0 + alpha
        val rawA1 = -2.0 * cosW
        val rawA2 = 1.0 - alpha
        assignNormalized(rawB0, rawB1, rawB2, rawA0, rawA1, rawA2)
    }

    fun setHighPass(sampleRate: Int, freqHz: Float, q: Float = 1.4f) {
        val w0 = 2.0 * PI * freqHz.coerceIn(30f, sampleRate * 0.45f) / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / (2.0 * q)
        val rawB0 = (1.0 + cosW) / 2.0
        val rawB1 = -(1.0 + cosW)
        val rawB2 = (1.0 + cosW) / 2.0
        val rawA0 = 1.0 + alpha
        val rawA1 = -2.0 * cosW
        val rawA2 = 1.0 - alpha
        assignNormalized(rawB0, rawB1, rawB2, rawA0, rawA1, rawA2)
    }

    fun setBypass() {
        b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
    }

    private fun assignNormalized(
        rawB0: Double,
        rawB1: Double,
        rawB2: Double,
        rawA0: Double,
        rawA1: Double,
        rawA2: Double
    ) {
        val invA0 = 1.0 / rawA0
        b0 = (rawB0 * invA0).toFloat()
        b1 = (rawB1 * invA0).toFloat()
        b2 = (rawB2 * invA0).toFloat()
        a1 = (rawA1 * invA0).toFloat()
        a2 = (rawA2 * invA0).toFloat()
    }

    fun processSample(l: Float, r: Float): Pair<Float, Float> {
        val outL = b0 * l + b1 * x1L + b2 * x2L - a1 * y1L - a2 * y2L
        x2L = x1L; x1L = l; y2L = y1L; y1L = outL

        val outR = b0 * r + b1 * x1R + b2 * x2R - a1 * y1R - a2 * y2R
        x2R = x1R; x1R = r; y2R = y1R; y1R = outR
        return outL to outR
    }

    fun resetState() {
        x1L = 0f; x2L = 0f; y1L = 0f; y2L = 0f
        x1R = 0f; x2R = 0f; y1R = 0f; y2R = 0f
    }
}

/**
 * Ecualizador DJ de 3 bandas (Low / Mid / High con Kill switches) + Filtro LPF/HPF bipolar.
 */
class DeckEqAndFilterUnit(private val sampleRateHz: Int) {
    private val lowShelf = DjStereoBiquad()
    private val midPeak = DjStereoBiquad()
    private val highShelf = DjStereoBiquad()
    private val sweepFilter = DjStereoBiquad()

    private var cachedLow = Float.NaN
    private var cachedMid = Float.NaN
    private var cachedHigh = Float.NaN
    private var cachedKillLow = false
    private var cachedKillMid = false
    private var cachedKillHigh = false
    private var cachedFilter = Float.NaN

    // Filtros divisorios auxiliares para Kill limpio (band-cut total sin dejar residuo)
    private val killLowHp = DjStereoBiquad().apply { setHighPass(sampleRateHz, 260f, 0.9f) }
    private val killHighLp = DjStereoBiquad().apply { setLowPass(sampleRateHz, 3400f, 0.9f) }

    fun updateParams(
        eqLow: Float,
        eqMid: Float,
        eqHigh: Float,
        killLow: Boolean,
        killMid: Boolean,
        killHigh: Boolean,
        filterSweep: Float
    ) {
        if (eqLow != cachedLow || killLow != cachedKillLow) {
            cachedLow = eqLow
            cachedKillLow = killLow
            val db = if (killLow) -48f else eqNormToDb(eqLow)
            lowShelf.setLowShelf(sampleRateHz, 240f, db)
        }
        if (eqMid != cachedMid || killMid != cachedKillMid) {
            cachedMid = eqMid
            cachedKillMid = killMid
            val db = if (killMid) -42f else eqNormToDb(eqMid)
            midPeak.setPeaking(sampleRateHz, 1050f, 0.95f, db)
        }
        if (eqHigh != cachedHigh || killHigh != cachedKillHigh) {
            cachedHigh = eqHigh
            cachedKillHigh = killHigh
            val db = if (killHigh) -48f else eqNormToDb(eqHigh)
            highShelf.setHighShelf(sampleRateHz, 3800f, db)
        }
        if (filterSweep != cachedFilter) {
            cachedFilter = filterSweep
            when {
                filterSweep < -0.025f -> {
                    val t = (-filterSweep).coerceIn(0f, 1f)
                    val freq = 18_000f * (120f / 18_000f).pow(t)
                    sweepFilter.setLowPass(sampleRateHz, freq, q = 1.65f)
                }
                filterSweep > 0.025f -> {
                    val t = filterSweep.coerceIn(0f, 1f)
                    val freq = 45f * (9_500f / 45f).pow(t)
                    sweepFilter.setHighPass(sampleRateHz, freq, q = 1.65f)
                }
                else -> sweepFilter.setBypass()
            }
        }
    }

    private fun eqNormToDb(norm: Float): Float {
        val v = norm.coerceIn(-1f, 1f)
        return if (v >= 0f) v * 12f else v * 26f
    }

    fun processBlock(interleaved: FloatArray, frameCount: Int, gainLinear: Float) {
        val applySweep = abs(cachedFilter) > 0.025f
        val fullMute = cachedKillLow && cachedKillMid && cachedKillHigh
        for (i in 0 until frameCount) {
            if (fullMute) {
                interleaved[i * 2] = 0f
                interleaved[i * 2 + 1] = 0f
                continue
            }
            var l = interleaved[i * 2] * gainLinear
            var r = interleaved[i * 2 + 1] * gainLinear

            if (cachedKillLow) {
                val p = killLowHp.processSample(l, r)
                l = p.first; r = p.second
            } else {
                val p = lowShelf.processSample(l, r)
                l = p.first; r = p.second
            }

            val mid = midPeak.processSample(l, r)
            l = mid.first; r = mid.second

            if (cachedKillHigh) {
                val p = killHighLp.processSample(l, r)
                l = p.first; r = p.second
            } else {
                val p = highShelf.processSample(l, r)
                l = p.first; r = p.second
            }

            if (applySweep) {
                val f = sweepFilter.processSample(l, r)
                l = f.first; r = f.second
            }

            interleaved[i * 2] = l
            interleaved[i * 2 + 1] = r
        }
    }

    fun reset() {
        lowShelf.resetState()
        midPeak.resetState()
        highShelf.resetState()
        sweepFilter.resetState()
        killLowHp.resetState()
        killHighLp.resetState()
    }
}

/**
 * Rack de efectos por deck: Echo/Delay, Reverb (Schroeder), Flanger estéreo y Filtro FX.
 */
class DeckFxRackUnit(private val sampleRateHz: Int) {
    private val maxDelaySamples = (sampleRateHz * 1.5f).toInt().coerceAtLeast(24_000)
    private val delayBufL = FloatArray(maxDelaySamples)
    private val delayBufR = FloatArray(maxDelaySamples)
    private var delayWritePos = 0

    // Flanger corto (hasta 18ms)
    private val maxFlangerSamples = (sampleRateHz * 0.02f).toInt().coerceAtLeast(512)
    private val flangerBufL = FloatArray(maxFlangerSamples)
    private val flangerBufR = FloatArray(maxFlangerSamples)
    private var flangerWritePos = 0
    private var flangerPhase = 0.0

    // Reverb Schroeder (4 peines + 2 pasatodo)
    private val combLengths = intArrayOf(
        (sampleRateHz * 0.0297).toInt(),
        (sampleRateHz * 0.0371).toInt(),
        (sampleRateHz * 0.0411).toInt(),
        (sampleRateHz * 0.0437).toInt()
    )
    private val combBufsL = Array(4) { FloatArray(combLengths[it].coerceAtLeast(64)) }
    private val combBufsR = Array(4) { FloatArray(combLengths[it].coerceAtLeast(64)) }
    private val combIdx = IntArray(4)
    private val combLpL = FloatArray(4)
    private val combLpR = FloatArray(4)

    private val fxBiquad = DjStereoBiquad()
    private var lastFxFilterPos = Float.NaN

    fun processBlock(interleaved: FloatArray, frameCount: Int, fx: DjEffectSettings) {
        val anyEnabled = fx.echoEnabled || fx.reverbEnabled || fx.flangerEnabled || fx.fxFilterEnabled
        if (!anyEnabled) return

        val echoSamples = ((fx.echoTimeMs / 1000f) * sampleRateHz).toInt().coerceIn(256, maxDelaySamples - 1)
        val echoFeedback = fx.echoFeedback.coerceIn(0f, 0.85f)
        val echoWet = if (fx.echoEnabled) fx.echoWet.coerceIn(0f, 1f) else 0f

        val reverbFeedback = (0.68f + fx.reverbRoomSize.coerceIn(0f, 1f) * 0.24f)
        val reverbDamp = fx.reverbDamping.coerceIn(0.05f, 0.85f)
        val reverbWet = if (fx.reverbEnabled) fx.reverbWet.coerceIn(0f, 1f) else 0f

        val flangerWet = if (fx.flangerEnabled) fx.flangerWet.coerceIn(0f, 1f) else 0f
        val flangerInc = 2.0 * PI * fx.flangerRateHz.coerceIn(0.08f, 5.0f) / sampleRateHz
        val flangerDepthSamples = (maxFlangerSamples * 0.45f * fx.flangerDepth.coerceIn(0.05f, 1f))

        if (fx.fxFilterEnabled && fx.fxFilterPosition != lastFxFilterPos) {
            lastFxFilterPos = fx.fxFilterPosition
            if (fx.fxFilterPosition <= 0f) {
                val t = (-fx.fxFilterPosition).coerceIn(0f, 1f)
                fxBiquad.setLowPass(sampleRateHz, 16_000f * (180f / 16_000f).pow(t), q = 2.1f)
            } else {
                val t = fx.fxFilterPosition.coerceIn(0f, 1f)
                fxBiquad.setHighPass(sampleRateHz, 80f * (7_000f / 80f).pow(t), q = 2.1f)
            }
        }

        for (i in 0 until frameCount) {
            var l = interleaved[i * 2]
            var r = interleaved[i * 2 + 1]

            if (fx.fxFilterEnabled) {
                val filtered = fxBiquad.processSample(l, r)
                val w = fx.fxFilterWet.coerceIn(0f, 1f)
                l = l * (1f - w) + filtered.first * w
                r = r * (1f - w) + filtered.second * w
            }

            if (flangerWet > 0.001f) {
                val modL = (0.5 + 0.5 * sin(flangerPhase)).toFloat() * flangerDepthSamples + 8f
                val modR = (0.5 + 0.5 * cos(flangerPhase)).toFloat() * flangerDepthSamples + 8f
                val tapIdxL = ((flangerWritePos - modL.toInt()) % maxFlangerSamples + maxFlangerSamples) % maxFlangerSamples
                val tapIdxR = ((flangerWritePos - modR.toInt()) % maxFlangerSamples + maxFlangerSamples) % maxFlangerSamples
                val flL = flangerBufL[tapIdxL]
                val flR = flangerBufR[tapIdxR]
                flangerBufL[flangerWritePos] = (l + flL * 0.42f).coerceIn(-1.5f, 1.5f)
                flangerBufR[flangerWritePos] = (r + flR * 0.42f).coerceIn(-1.5f, 1.5f)
                flangerWritePos = (flangerWritePos + 1) % maxFlangerSamples
                flangerPhase = (flangerPhase + flangerInc) % (2.0 * PI)
                l = l * (1f - flangerWet * 0.5f) + (l + flL) * 0.5f * flangerWet
                r = r * (1f - flangerWet * 0.5f) + (r + flR) * 0.5f * flangerWet
            }

            if (echoWet > 0.001f) {
                val readIdx = ((delayWritePos - echoSamples) % maxDelaySamples + maxDelaySamples) % maxDelaySamples
                val dl = delayBufL[readIdx]
                val dr = delayBufR[readIdx]
                delayBufL[delayWritePos] = (l + dr * echoFeedback).coerceIn(-1.5f, 1.5f)
                delayBufR[delayWritePos] = (r + dl * echoFeedback).coerceIn(-1.5f, 1.5f)
                delayWritePos = (delayWritePos + 1) % maxDelaySamples
                l += dl * echoWet
                r += dr * echoWet
            }

            if (reverbWet > 0.001f) {
                var sumL = 0f
                var sumR = 0f
                for (c in 0 until 4) {
                    val idx = combIdx[c]
                    val outL = combBufsL[c][idx]
                    val outR = combBufsR[c][idx]
                    combLpL[c] = outL * (1f - reverbDamp) + combLpL[c] * reverbDamp
                    combLpR[c] = outR * (1f - reverbDamp) + combLpR[c] * reverbDamp
                    combBufsL[c][idx] = (l * 0.25f + combLpL[c] * reverbFeedback).coerceIn(-1.5f, 1.5f)
                    combBufsR[c][idx] = (r * 0.25f + combLpR[c] * reverbFeedback).coerceIn(-1.5f, 1.5f)
                    combIdx[c] = (idx + 1) % combBufsL[c].size
                    sumL += outL
                    sumR += outR
                }
                l = l * (1f - reverbWet * 0.35f) + sumL * 0.45f * reverbWet
                r = r * (1f - reverbWet * 0.35f) + sumR * 0.45f * reverbWet
            }

            interleaved[i * 2] = l
            interleaved[i * 2 + 1] = r
        }
    }

    fun reset() {
        delayBufL.fill(0f)
        delayBufR.fill(0f)
        flangerBufL.fill(0f)
        flangerBufR.fill(0f)
        combBufsL.forEach { it.fill(0f) }
        combBufsR.forEach { it.fill(0f) }
        combLpL.fill(0f)
        combLpR.fill(0f)
        fxBiquad.resetState()
    }
}

/**
 * Limitador Master anti-clipping (techo ~ -0.3 dBFS ≈ 0.966) y medidor RMS/pico estéreo.
 */
class MasterLimiterUnit(sampleRateHz: Int) {
    private val ceiling = 0.966f
    private var env = 1f
    private val attackCoeff = kotlin.math.exp(-1.0 / (sampleRateHz * 0.0015)).toFloat()
    private val releaseCoeff = kotlin.math.exp(-1.0 / (sampleRateHz * 0.080)).toFloat()

    data class MeterReading(
        val peakL: Float,
        val peakR: Float,
        val limitingApplied: Boolean
    )

    fun processBlock(interleaved: FloatArray, frameCount: Int, masterGainDb: Float): MeterReading {
        val masterLin = 10.0.pow(masterGainDb.coerceIn(-24f, 6f) / 20.0).toFloat()
        var peakL = 0f
        var peakR = 0f
        var limited = false

        for (i in 0 until frameCount) {
            var l = interleaved[i * 2] * masterLin
            var r = interleaved[i * 2 + 1] * masterLin
            val absMax = max(abs(l), abs(r))
            val targetGain = if (absMax > ceiling) ceiling / absMax else 1f
            env = if (targetGain < env) {
                attackCoeff * env + (1f - attackCoeff) * targetGain
            } else {
                releaseCoeff * env + (1f - releaseCoeff) * targetGain
            }
            if (env < 0.992f) limited = true
            l = (l * env).coerceIn(-ceiling, ceiling)
            r = (r * env).coerceIn(-ceiling, ceiling)
            interleaved[i * 2] = l
            interleaved[i * 2 + 1] = r
            if (abs(l) > peakL) peakL = abs(l)
            if (abs(r) > peakR) peakR = abs(r)
        }
        return MeterReading(peakL = peakL, peakR = peakR, limitingApplied = limited)
    }

    fun reset() {
        env = 1f
    }
}
