package com.example.dj.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Fuente de PCM estéreo entrelazado en 32-bit float (L, R, L, R...).
 * Permite trabajar tanto con buffers en RAM como con almacenamiento temporal en disco para pistas largas.
 */
interface DjStereoAudioSource {
    val sampleRateHz: Int
    val frameCount: Long
    val channelCountNative: Int
    val resampleNote: String

    fun readStereoFrame(frameIndex: Long): Pair<Float, Float>
    fun readStereoBlock(startFrame: Long, destInterleaved: FloatArray, framesToRead: Int): Int
    fun close() {}
}

class InMemoryStereoPcmSource(
    override val sampleRateHz: Int,
    private val interleavedStereo: FloatArray,
    override val channelCountNative: Int = 2,
    override val resampleNote: String = ""
) : DjStereoAudioSource {
    override val frameCount: Long = (interleavedStereo.size / 2).toLong()

    override fun readStereoFrame(frameIndex: Long): Pair<Float, Float> {
        if (frameCount <= 0L) return 0f to 0f
        val clamped = frameIndex.coerceIn(0L, frameCount - 1L).toInt()
        val i = clamped * 2
        return interleavedStereo[i] to interleavedStereo[i + 1]
    }

    override fun readStereoBlock(startFrame: Long, destInterleaved: FloatArray, framesToRead: Int): Int {
        if (frameCount <= 0L || startFrame >= frameCount || framesToRead <= 0) return 0
        val start = startFrame.coerceAtLeast(0L).toInt()
        val avail = (frameCount - start).toInt().coerceAtMost(framesToRead)
        System.arraycopy(interleavedStereo, start * 2, destInterleaved, 0, avail * 2)
        return avail
    }

    fun rawInterleaved(): FloatArray = interleavedStereo
}

/**
 * Remuestreador cúbico Hermite de 4 puntos para audio estéreo entrelazado.
 * Mantiene fase lineal local sin aliasing severo al convertir 44.1 <-> 48 kHz o velocidades variables.
 */
object DjStereoResampler {

    fun resampleInterleaved(
        input: FloatArray,
        sourceRateHz: Int,
        targetRateHz: Int
    ): FloatArray {
        if (input.isEmpty() || sourceRateHz <= 0 || targetRateHz <= 0 || sourceRateHz == targetRateHz) {
            return input
        }
        val srcFrames = input.size / 2
        if (srcFrames < 2) return input
        val ratio = sourceRateHz.toDouble() / targetRateHz.toDouble()
        val outFrames = ((srcFrames.toDouble() / ratio).roundToInt()).coerceAtLeast(1)
        val out = FloatArray(outFrames * 2)

        for (i in 0 until outFrames) {
            val pos = i * ratio
            val idx = floor(pos).toInt()
            val frac = (pos - idx).toFloat()

            val i0 = (idx - 1).coerceIn(0, srcFrames - 1)
            val i1 = idx.coerceIn(0, srcFrames - 1)
            val i2 = (idx + 1).coerceIn(0, srcFrames - 1)
            val i3 = (idx + 2).coerceIn(0, srcFrames - 1)

            out[i * 2] = hermite(
                input[i0 * 2], input[i1 * 2], input[i2 * 2], input[i3 * 2], frac
            )
            out[i * 2 + 1] = hermite(
                input[i0 * 2 + 1], input[i1 * 2 + 1], input[i2 * 2 + 1], input[i3 * 2 + 1], frac
            )
        }
        return out
    }

    fun hermite(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
        val c0 = y1
        val c1 = 0.5f * (y2 - y0)
        val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
        val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
        return ((c3 * t + c2) * t + c1) * t + c0
    }
}

/**
 * Lector en tiempo real para cada deck con soporte de:
 * - Bucle automático o manual sin chasquidos
 * - Key-Lock (WSOLA real-time time-stretch sin alterar el tono)
 * - Cambio de tono independiente en semitonos (-6..+6)
 * - Modo vinilo / varispeed cuando Key-Lock está desactivado
 */
class DjPitchAndTempoDeckReader(
    private val sampleRateHz: Int
) {
    // Parámetros WSOLA (ventana ~46ms @ 48kHz, hop ~23ms)
    private val windowFrames = ((sampleRateHz * 0.044).roundToInt().coerceIn(1024, 2400) / 2) * 2
    private val synthesisHop = windowFrames / 2
    private val searchRadius = (sampleRateHz * 0.012).roundToInt().coerceIn(256, 768)

    private val hann = FloatArray(windowFrames) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (windowFrames - 1)))).toFloat()
    }

    private var overlapTailL = FloatArray(synthesisHop)
    private var overlapTailR = FloatArray(synthesisHop)
    private var readyInterleaved = FloatArray(0)
    private var readyFrames = 0
    private var readyReadIndex = 0
    private var streamCursorFrame: Double = 0.0

    fun resetAt(framePos: Double) {
        streamCursorFrame = framePos.coerceAtLeast(0.0)
        overlapTailL.fill(0f)
        overlapTailR.fill(0f)
        readyInterleaved = FloatArray(0)
        readyFrames = 0
        readyReadIndex = 0
    }

    /**
     * Genera exactamente [outFrames] frames estéreo en [destInterleaved].
     * Devuelve el nuevo frame de posición aproximado tras avanzar.
     */
    fun renderFrames(
        source: DjStereoAudioSource,
        destInterleaved: FloatArray,
        outFrames: Int,
        tempoRatio: Float,
        keyLock: Boolean,
        pitchSemitones: Float,
        loopEnabled: Boolean,
        loopStartFrame: Long,
        loopEndFrame: Long
    ): Double {
        val totalFrames = source.frameCount
        if (totalFrames <= 1L) {
            destInterleaved.fill(0f, 0, outFrames * 2)
            return 0.0
        }

        val safeTempo = tempoRatio.coerceIn(0.75f, 1.25f)
        val pitchFactor = 2.0.pow(pitchSemitones.coerceIn(-12f, 12f) / 12.0).toFloat()

        // Ruta directa varispeed cuando Key-Lock está apagado y el tono sigue la velocidad clásica + offset opcional
        val useDirectVarispeed = !keyLock || (abs(safeTempo - 1f) < 0.0025f && abs(pitchSemitones) < 0.05f)
        if (useDirectVarispeed) {
            readyFrames = 0
            readyReadIndex = 0
            val rate = safeTempo * pitchFactor
            for (i in 0 until outFrames) {
                val pos = wrapPositionIfLooping(streamCursorFrame, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
                streamCursorFrame = pos
                val (l, r) = sampleHermiteWrapped(source, pos, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
                destInterleaved[i * 2] = l
                destInterleaved[i * 2 + 1] = r
                streamCursorFrame += rate
            }
            return wrapPositionIfLooping(streamCursorFrame, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
        }

        // Ruta WSOLA con preservación de tono (y cambio independiente por semitonos si se solicita)
        var written = 0
        while (written < outFrames) {
            if (readyReadIndex >= readyFrames) {
                synthesizeNextWsolaHop(
                    source = source,
                    tempoRatio = safeTempo,
                    pitchFactor = pitchFactor,
                    loopEnabled = loopEnabled,
                    loopStartFrame = loopStartFrame,
                    loopEndFrame = loopEndFrame
                )
            }
            val avail = readyFrames - readyReadIndex
            val take = min(avail, outFrames - written)
            System.arraycopy(readyInterleaved, readyReadIndex * 2, destInterleaved, written * 2, take * 2)
            readyReadIndex += take
            written += take
        }
        return wrapPositionIfLooping(streamCursorFrame, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
    }

    private fun synthesizeNextWsolaHop(
        source: DjStereoAudioSource,
        tempoRatio: Float,
        pitchFactor: Float,
        loopEnabled: Boolean,
        loopStartFrame: Long,
        loopEndFrame: Long
    ) {
        val totalFrames = source.frameCount
        // Para cambiar pitch sin cambiar velocidad, estiramos internamente más entrada por frame de salida
        // y luego remuestreamos el bloque WSOLA al paso deseado, o ajustamos la lectura por pitchFactor.
        val analysisWindowL = FloatArray(windowFrames)
        val analysisWindowR = FloatArray(windowFrames)

        // Buscar mejor desplazamiento dentro de ±searchRadius para máxima similitud con overlapTail
        val basePos = wrapPositionIfLooping(streamCursorFrame, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
        val stepSize = (searchRadius / 8).coerceAtLeast(16)
        var bestOffset = 0.0
        var bestScore = Float.NEGATIVE_INFINITY

        if (overlapTailL.any { abs(it) > 1e-5f }) {
            var delta = -searchRadius
            while (delta <= searchRadius) {
                val candStart = wrapPositionIfLooping(basePos + delta, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
                var corr = 0f
                var energy = 1e-6f
                var k = 0
                while (k < synthesisHop) {
                    val (l, _) = sampleHermiteWrapped(
                        source,
                        candStart + k * pitchFactor,
                        totalFrames,
                        loopEnabled,
                        loopStartFrame,
                        loopEndFrame
                    )
                    corr += overlapTailL[k] * l
                    energy += l * l
                    k += 4
                }
                val score = corr / kotlin.math.sqrt(energy)
                if (score > bestScore) {
                    bestScore = score
                    bestOffset = delta.toDouble()
                }
                delta += stepSize
            }
        }

        val alignedStart = wrapPositionIfLooping(basePos + bestOffset, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
        for (i in 0 until windowFrames) {
            val samplePos = alignedStart + i * pitchFactor
            val (l, r) = sampleHermiteWrapped(source, samplePos, totalFrames, loopEnabled, loopStartFrame, loopEndFrame)
            val w = hann[i]
            analysisWindowL[i] = l * w
            analysisWindowR[i] = r * w
        }

        if (readyInterleaved.size < synthesisHop * 2) {
            readyInterleaved = FloatArray(synthesisHop * 2)
        }
        for (i in 0 until synthesisHop) {
            readyInterleaved[i * 2] = overlapTailL[i] + analysisWindowL[i]
            readyInterleaved[i * 2 + 1] = overlapTailR[i] + analysisWindowR[i]
            overlapTailL[i] = analysisWindowL[i + synthesisHop]
            overlapTailR[i] = analysisWindowR[i + synthesisHop]
        }
        readyFrames = synthesisHop
        readyReadIndex = 0

        streamCursorFrame = wrapPositionIfLooping(
            streamCursorFrame + synthesisHop * tempoRatio.toDouble() * pitchFactor.toDouble(),
            totalFrames,
            loopEnabled,
            loopStartFrame,
            loopEndFrame
        )
    }

    private fun wrapPositionIfLooping(
        pos: Double,
        totalFrames: Long,
        loopEnabled: Boolean,
        loopStartFrame: Long,
        loopEndFrame: Long
    ): Double {
        if (loopEnabled && loopEndFrame > loopStartFrame + 64L) {
            val span = (loopEndFrame - loopStartFrame).toDouble()
            var wrapped = pos
            if (wrapped >= loopEndFrame) {
                val excess = wrapped - loopStartFrame
                wrapped = loopStartFrame + (excess % span)
            } else if (wrapped < loopStartFrame) {
                wrapped = loopStartFrame.toDouble()
            }
            return wrapped
        }
        return pos.coerceIn(0.0, (totalFrames - 1L).coerceAtLeast(0L).toDouble())
    }

    private fun sampleHermiteWrapped(
        source: DjStereoAudioSource,
        pos: Double,
        totalFrames: Long,
        loopEnabled: Boolean,
        loopStartFrame: Long,
        loopEndFrame: Long
    ): Pair<Float, Float> {
        val minBound = if (loopEnabled && loopEndFrame > loopStartFrame + 64L) loopStartFrame else 0L
        val maxBound = if (loopEnabled && loopEndFrame > loopStartFrame + 64L) loopEndFrame - 1L else (totalFrames - 1L).coerceAtLeast(0L)
        val span = (maxBound - minBound + 1L).coerceAtLeast(1L)

        fun resolveIdx(raw: Long): Long {
            if (loopEnabled && loopEndFrame > loopStartFrame + 64L) {
                val rel = ((raw - minBound) % span + span) % span
                return minBound + rel
            }
            return raw.coerceIn(0L, (totalFrames - 1L).coerceAtLeast(0L))
        }

        val idx = floor(pos).toLong()
        val frac = (pos - idx).toFloat()
        val (l0, r0) = source.readStereoFrame(resolveIdx(idx - 1L))
        val (l1, r1) = source.readStereoFrame(resolveIdx(idx))
        val (l2, r2) = source.readStereoFrame(resolveIdx(idx + 1L))
        val (l3, r3) = source.readStereoFrame(resolveIdx(idx + 2L))
        return DjStereoResampler.hermite(l0, l1, l2, l3, frac) to DjStereoResampler.hermite(r0, r1, r2, r3, frac)
    }
}
