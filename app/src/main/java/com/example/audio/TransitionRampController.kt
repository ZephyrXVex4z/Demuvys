package com.example.audio

import com.example.dj.model.MixTransitionCurve
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Controlador de rampas de ganancia muestra a muestra sin bloqueos para `ZephyrEqualizerAudioProcessor`.
 *
 * Características:
 * - Cero asignaciones en el hilo de audio (`nextFrameGain`).
 * - Compatible con cualquier frecuencia de muestreo (8 kHz .. 384 kHz) y formato PCM 16/24/32/Float.
 * - Encadena saltos rápidos desde la ganancia instantánea actual sin saltos abruptos ni chasquidos.
 * - Implementa curvas LINEAL, EQUAL_POWER y S_CURVE tanto en fade-out como en fade-in / arranque suave.
 */
class TransitionRampController {

    private data class RampCommand(
        val targetGain: Float,
        val durationMs: Int,
        val curve: MixTransitionCurve,
        val explicitFromGain: Float?,
        val sequence: Long
    )

    private val pendingCommand = AtomicReference<RampCommand?>(null)
    private var nextSeq: Long = 1L

    @Volatile
    private var currentGainSnapshot: Float = 1.0f

    // Estado exclusivo del hilo de audio
    private var lastAppliedSequence: Long = 0L
    private var audioActiveGain: Double = 1.0
    private var rampStartGain: Double = 1.0
    private var rampTargetGain: Double = 1.0
    private var rampTotalFrames: Long = 0L
    private var rampElapsedFrames: Long = 0L
    private var rampCurve: MixTransitionCurve = MixTransitionCurve.EQUAL_POWER
    private var rampSampleRateHz: Int = 44100

    val activeGain: Float
        get() = currentGainSnapshot

    fun setImmediateGain(gain: Float) {
        val safe = gain.coerceIn(0f, 1f)
        currentGainSnapshot = safe
        val seq = nextSeq++
        pendingCommand.set(
            RampCommand(
                targetGain = safe,
                durationMs = 0,
                curve = MixTransitionCurve.LINEAR,
                explicitFromGain = safe,
                sequence = seq
            )
        )
    }

    fun scheduleRamp(
        targetGain: Float,
        durationMs: Int,
        curve: MixTransitionCurve = MixTransitionCurve.EQUAL_POWER,
        fromImmediateGain: Float? = null
    ) {
        val safeTarget = targetGain.coerceIn(0f, 1f)
        val safeMs = durationMs.coerceIn(0, 30_000)
        val safeFrom = fromImmediateGain?.coerceIn(0f, 1f)
        if (safeFrom != null) {
            currentGainSnapshot = safeFrom
        }
        val seq = nextSeq++
        pendingCommand.set(
            RampCommand(
                targetGain = safeTarget,
                durationMs = safeMs,
                curve = curve,
                explicitFromGain = safeFrom,
                sequence = seq
            )
        )
    }

    fun scheduleSoftStart(durationMs: Int) {
        val safeMs = durationMs.coerceIn(0, 10_000)
        if (safeMs <= 0) {
            scheduleRamp(targetGain = 1.0f, durationMs = 0, curve = MixTransitionCurve.LINEAR)
            return
        }
        val start = currentGainSnapshot.coerceAtMost(0.05f)
        scheduleRamp(
            targetGain = 1.0f,
            durationMs = safeMs,
            curve = MixTransitionCurve.S_CURVE,
            fromImmediateGain = start
        )
    }

    /**
     * Avanza un frame de audio en [sampleRateHz] y devuelve el multiplicador lineal [0.0 .. 1.0].
     * Diseñado para ejecutarse muestra a muestra dentro de `AudioProcessor.queueInput()`.
     */
    fun nextFrameGain(sampleRateHz: Int): Double {
        val safeSr = sampleRateHz.coerceIn(8000, 384_000)
        val cmd = pendingCommand.get()
        if (cmd != null && cmd.sequence != lastAppliedSequence) {
            applyCommandOnAudioThread(cmd, safeSr)
        } else if (safeSr != rampSampleRateHz && rampTotalFrames > 0L && rampElapsedFrames < rampTotalFrames) {
            // Reescalar frames restantes si cambió el sampleRate en mitad de una rampa
            val remainingRatio = 1.0 - (rampElapsedFrames.toDouble() / rampTotalFrames.toDouble()).coerceIn(0.0, 1.0)
            val oldDurationMs = ((rampTotalFrames * 1000.0) / rampSampleRateHz.toDouble()).coerceAtLeast(1.0)
            val newTotal = ((oldDurationMs * safeSr) / 1000.0).roundToLong().coerceAtLeast(1L)
            rampSampleRateHz = safeSr
            rampTotalFrames = newTotal
            rampElapsedFrames = ((1.0 - remainingRatio) * newTotal).roundToLong().coerceIn(0L, newTotal)
        }

        if (rampTotalFrames <= 0L || rampElapsedFrames >= rampTotalFrames) {
            audioActiveGain = rampTargetGain
            return audioActiveGain
        }

        rampElapsedFrames++
        val progress = (rampElapsedFrames.toDouble() / rampTotalFrames.toDouble()).coerceIn(0.0, 1.0)
        audioActiveGain = evaluateRampValue(
            start = rampStartGain,
            target = rampTargetGain,
            progress = progress,
            curve = rampCurve
        ).coerceIn(0.0, 1.0)
        if (rampElapsedFrames >= rampTotalFrames) {
            audioActiveGain = rampTargetGain
            currentGainSnapshot = rampTargetGain.toFloat()
        } else if ((rampElapsedFrames and 63L) == 0L) {
            currentGainSnapshot = audioActiveGain.toFloat()
        }
        return audioActiveGain
    }

    /**
     * Llamado opcionalmente al final de un bloque en el hilo de audio para publicar la ganancia más reciente.
     */
    fun publishSnapshotAfterBlock() {
        currentGainSnapshot = audioActiveGain.toFloat().coerceIn(0f, 1f)
    }

    private fun applyCommandOnAudioThread(cmd: RampCommand, sampleRateHz: Int) {
        lastAppliedSequence = cmd.sequence
        rampSampleRateHz = sampleRateHz
        val start = cmd.explicitFromGain?.toDouble() ?: audioActiveGain
        rampStartGain = start.coerceIn(0.0, 1.0)
        rampTargetGain = cmd.targetGain.toDouble().coerceIn(0.0, 1.0)
        rampCurve = cmd.curve
        if (cmd.durationMs <= 0) {
            rampTotalFrames = 0L
            rampElapsedFrames = 0L
            audioActiveGain = rampTargetGain
            currentGainSnapshot = rampTargetGain.toFloat()
        } else {
            val frames = ((cmd.durationMs.toDouble() * sampleRateHz.toDouble()) / 1000.0)
                .roundToLong()
                .coerceAtLeast(1L)
            rampTotalFrames = frames
            rampElapsedFrames = 0L
            audioActiveGain = rampStartGain
            currentGainSnapshot = rampStartGain.toFloat()
        }
    }

    companion object {
        fun evaluateRampValue(
            start: Double,
            target: Double,
            progress: Double,
            curve: MixTransitionCurve
        ): Double {
            val p = progress.coerceIn(0.0, 1.0)
            return when (curve) {
                MixTransitionCurve.LINEAR -> start + (target - start) * p
                MixTransitionCurve.EQUAL_POWER -> {
                    val delta = target - start
                    if (delta >= 0.0) {
                        // Subida: sin(p * pi/2) para conservar energía con salida cos(p * pi/2)
                        start + delta * sin(p * (PI / 2.0))
                    } else {
                        // Bajada: cos(p * pi/2) cuando start=1, target=0
                        start + delta * (1.0 - cos(p * (PI / 2.0)))
                    }
                }
                MixTransitionCurve.S_CURVE -> {
                    val s = p * p * (3.0 - 2.0 * p)
                    start + (target - start) * s
                }
            }
        }
    }
}
