/*
 * Copyright (c) 2011 Apple Inc. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Kotlin port of the Apple Lossless Audio Codec (ALAC) reference decoder for MuZicBit.
 */
package com.example.audio.alac

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Parámetros específicos de flujo ALAC (ALACSpecificConfig, 24 bytes).
 */
data class AlacConfig(
    val frameLength: Int = DEFAULT_FRAME_LENGTH,
    val compatibleVersion: Int = 0,
    val bitDepth: Int = 16,
    val pb: Int = 40,
    val mb: Int = 10,
    val kb: Int = 14,
    val numChannels: Int = 2,
    val maxRun: Int = 255,
    val maxFrameBytes: Int = 0,
    val avgBitRate: Int = 0,
    val sampleRate: Int = 44100
) {
    init {
        require(bitDepth in SUPPORTED_BIT_DEPTHS) {
            "Profundidad ALAC no soportada: $bitDepth bits (soportado: 16, 20, 24, 32)"
        }
        require(numChannels in 1..MAX_CHANNELS) {
            "Canales ALAC no soportados: $numChannels (máximo $MAX_CHANNELS)"
        }
        require(sampleRate in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE) {
            "Frecuencia ALAC fuera de rango: $sampleRate Hz (máximo $MAX_SAMPLE_RATE Hz)"
        }
        require(frameLength in 1..65536) {
            "Longitud de frame ALAC inválida: $frameLength"
        }
    }

    companion object {
        const val DEFAULT_FRAME_LENGTH = 4096
        const val MAX_CHANNELS = 8
        const val MIN_SAMPLE_RATE = 4000
        const val MAX_SAMPLE_RATE = 384_000
        val SUPPORTED_BIT_DEPTHS = setOf(16, 20, 24, 32)

        /**
         * Parsea `ALACSpecificConfig` desde:
         * - 24 bytes directos (payload ALACSpecificConfig)
         * - 28 bytes (4 bytes version/flags + 24 bytes config)
         * - 36+ bytes (box completo 'alac' MP4 con size + 'alac' + version/flags + 24 bytes config)
         */
        fun parseMagicCookie(cookie: ByteArray): AlacConfig {
            val offset = when {
                cookie.size >= 36 &&
                    cookie[4] == 'a'.code.toByte() &&
                    cookie[5] == 'l'.code.toByte() &&
                    cookie[6] == 'a'.code.toByte() &&
                    cookie[7] == 'c'.code.toByte() -> 12
                cookie.size == 28 -> 4
                cookie.size >= 24 -> 0
                else -> throw IllegalArgumentException("Cookie ALAC demasiado corta: ${cookie.size} bytes")
            }
            if (offset + 24 > cookie.size) {
                throw IllegalArgumentException("Cookie ALAC truncada (${cookie.size} bytes)")
            }
            val bb = ByteBuffer.wrap(cookie, offset, 24).slice().order(ByteOrder.BIG_ENDIAN)
            val frameLength = bb.getInt(0).takeIf { it > 0 } ?: DEFAULT_FRAME_LENGTH
            val compatibleVersion = bb.get(4).toInt() and 0xFF
            val bitDepth = bb.get(5).toInt() and 0xFF
            val pb = bb.get(6).toInt() and 0xFF
            val mb = bb.get(7).toInt() and 0xFF
            val kb = bb.get(8).toInt() and 0xFF
            val numChannels = bb.get(9).toInt() and 0xFF
            val maxRun = bb.getShort(10).toInt() and 0xFFFF
            val maxFrameBytes = bb.getInt(12)
            val avgBitRate = bb.getInt(16)
            val sampleRate = bb.getInt(20)
            return AlacConfig(
                frameLength = frameLength,
                compatibleVersion = compatibleVersion,
                bitDepth = bitDepth,
                pb = pb,
                mb = mb,
                kb = kb,
                numChannels = numChannels,
                maxRun = maxRun,
                maxFrameBytes = maxFrameBytes,
                avgBitRate = avgBitRate,
                sampleRate = sampleRate
            )
        }
    }
}

/**
 * Decodificador ALAC en Kotlin puro basado en el decodificador de referencia de Apple (Apache 2.0).
 * Soporta 16, 20, 24 y 32 bits, hasta 384 kHz y 1 a 8 canales, entregando PCM Float de 32 bits
 * intercalado normalizado en [-1.0, 1.0].
 */
class AlacDecoder(val config: AlacConfig) {

    constructor(magicCookie: ByteArray) : this(AlacConfig.parseMagicCookie(magicCookie))

    private var mixBufferU = IntArray(config.frameLength)
    private var mixBufferV = IntArray(config.frameLength)
    private var predictor = IntArray(config.frameLength)
    private var shiftBufferU = IntArray(config.frameLength)
    private var shiftBufferV = IntArray(config.frameLength)
    private var channelOut = Array(config.numChannels) { IntArray(config.frameLength) }
    private val coefsU = IntArray(32)
    private val coefsV = IntArray(32)

    private fun ensureScratchCapacity(numSamples: Int) {
        if (mixBufferU.size < numSamples) {
            mixBufferU = IntArray(numSamples)
            mixBufferV = IntArray(numSamples)
            predictor = IntArray(numSamples)
            shiftBufferU = IntArray(numSamples)
            shiftBufferV = IntArray(numSamples)
            channelOut = Array(config.numChannels) { IntArray(numSamples) }
        }
    }

    /**
     * Decodifica un paquete ALAC completo a PCM Float de 32 bits intercalado.
     * Devuelve el número de muestras por canal decodificadas en [outFloatInterleaved] o lanza [IllegalArgumentException].
     */
    fun decodeFrameToFloat(
        packet: ByteArray,
        packetOffset: Int = 0,
        packetLength: Int = packet.size - packetOffset,
        outFloatInterleaved: FloatArray
    ): Int {
        if (packetLength <= 0) return 0
        val bits = BitReader(packet, packetOffset, packetLength)
        var channelIndex = 0
        var outNumSamples = config.frameLength
        var decodedAnyChannel = false

        while (bits.bitsRemaining() >= 3) {
            val tag = bits.readInt(3)
            if (tag == ID_END) break

            when (tag) {
                ID_SCE, ID_LFE -> {
                    if (channelIndex >= config.numChannels) {
                        throw IllegalArgumentException("Elemento ALAC excede los ${config.numChannels} canales configurados")
                    }
                    bits.readInt(4) // elementInstanceTag
                    bits.readInt(12) // unused header bits

                    val partialFrame = bits.readInt(1)
                    val bytesShifted = bits.readInt(2)
                    val escapeFlag = bits.readInt(1)
                    val numSamples = if (partialFrame != 0) bits.readInt(32) else config.frameLength
                    if (numSamples <= 0 || numSamples > 65536) {
                        throw IllegalArgumentException("Número de muestras ALAC inválido: $numSamples")
                    }
                    ensureScratchCapacity(numSamples)
                    outNumSamples = numSamples

                    val shiftBits = bytesShifted * 8
                    val chanBits = config.bitDepth - shiftBits
                    if (escapeFlag == 0 && (chanBits < 1 || chanBits > 32)) {
                        throw IllegalArgumentException("chanBits ALAC inválido: $chanBits")
                    }

                    if (escapeFlag == 0) {
                        bits.readInt(8) // mixBits (unused for SCE)
                        bits.readInt(8) // mixRes (unused for SCE)

                        val modeU = bits.readInt(4)
                        val denShiftU = bits.readInt(4)
                        val pbFactorU = bits.readInt(3)
                        val numU = bits.readInt(5)
                        for (i in 0 until numU) {
                            coefsU[i] = bits.readSignedInt(16)
                        }

                        if (bytesShifted != 0) {
                            for (i in 0 until numSamples) {
                                shiftBufferU[i] = bits.readInt(shiftBits)
                            }
                        }

                        dynDecomp(
                            bits = bits,
                            out = predictor,
                            numSamples = numSamples,
                            maxBits = chanBits,
                            pb = (config.pb * pbFactorU) ushr 2,
                            mb0 = config.mb,
                            kb0 = config.kb
                        )

                        if (modeU == 0) {
                            unpcBlock(
                                pc1 = predictor,
                                out = mixBufferU,
                                numSamples = numSamples,
                                coefs = coefsU,
                                numActive = numU,
                                chanBits = chanBits,
                                denShift = denShiftU
                            )
                        } else {
                            unpcBlock(
                                pc1 = predictor,
                                out = predictor,
                                numSamples = numSamples,
                                coefs = null,
                                numActive = 31,
                                chanBits = chanBits,
                                denShift = 0
                            )
                            unpcBlock(
                                pc1 = predictor,
                                out = mixBufferU,
                                numSamples = numSamples,
                                coefs = coefsU,
                                numActive = numU,
                                chanBits = chanBits,
                                denShift = denShiftU
                            )
                        }
                    } else {
                        for (i in 0 until numSamples) {
                            mixBufferU[i] = bits.readSignedInt(config.bitDepth)
                        }
                    }

                    val target = channelOut[channelIndex]
                    if (escapeFlag == 0 && bytesShifted != 0) {
                        val mask = (1 shl shiftBits) - 1
                        for (i in 0 until numSamples) {
                            target[i] = (mixBufferU[i] shl shiftBits) or (shiftBufferU[i] and mask)
                        }
                    } else {
                        System.arraycopy(mixBufferU, 0, target, 0, numSamples)
                    }

                    channelIndex += 1
                    decodedAnyChannel = true
                }

                ID_CPE -> {
                    if (channelIndex + 2 > config.numChannels) {
                        throw IllegalArgumentException("Elemento CPE ALAC excede los ${config.numChannels} canales configurados")
                    }
                    bits.readInt(4) // elementInstanceTag
                    bits.readInt(12) // unused

                    val partialFrame = bits.readInt(1)
                    val bytesShifted = bits.readInt(2)
                    val escapeFlag = bits.readInt(1)
                    val numSamples = if (partialFrame != 0) bits.readInt(32) else config.frameLength
                    if (numSamples <= 0 || numSamples > 65536) {
                        throw IllegalArgumentException("Número de muestras ALAC inválido: $numSamples")
                    }
                    ensureScratchCapacity(numSamples)
                    outNumSamples = numSamples

                    val shiftBits = bytesShifted * 8
                    val chanBits = (config.bitDepth - shiftBits) + 1
                    if (escapeFlag == 0 && (chanBits < 1 || chanBits > 32)) {
                        throw IllegalArgumentException("chanBits CPE ALAC inválido: $chanBits")
                    }

                    val mixBits: Int
                    val mixRes: Int

                    if (escapeFlag == 0) {
                        mixBits = bits.readInt(8)
                        mixRes = bits.readSignedInt(8)

                        val modeU = bits.readInt(4)
                        val denShiftU = bits.readInt(4)
                        val pbFactorU = bits.readInt(3)
                        val numU = bits.readInt(5)
                        for (i in 0 until numU) {
                            coefsU[i] = bits.readSignedInt(16)
                        }

                        val modeV = bits.readInt(4)
                        val denShiftV = bits.readInt(4)
                        val pbFactorV = bits.readInt(3)
                        val numV = bits.readInt(5)
                        for (i in 0 until numV) {
                            coefsV[i] = bits.readSignedInt(16)
                        }

                        if (bytesShifted != 0) {
                            for (i in 0 until numSamples) {
                                shiftBufferU[i] = bits.readInt(shiftBits)
                                shiftBufferV[i] = bits.readInt(shiftBits)
                            }
                        }

                        dynDecomp(
                            bits = bits,
                            out = predictor,
                            numSamples = numSamples,
                            maxBits = chanBits,
                            pb = (config.pb * pbFactorU) ushr 2,
                            mb0 = config.mb,
                            kb0 = config.kb
                        )
                        if (modeU == 0) {
                            unpcBlock(predictor, mixBufferU, numSamples, coefsU, numU, chanBits, denShiftU)
                        } else {
                            unpcBlock(predictor, predictor, numSamples, null, 31, chanBits, 0)
                            unpcBlock(predictor, mixBufferU, numSamples, coefsU, numU, chanBits, denShiftU)
                        }

                        dynDecomp(
                            bits = bits,
                            out = predictor,
                            numSamples = numSamples,
                            maxBits = chanBits,
                            pb = (config.pb * pbFactorV) ushr 2,
                            mb0 = config.mb,
                            kb0 = config.kb
                        )
                        if (modeV == 0) {
                            unpcBlock(predictor, mixBufferV, numSamples, coefsV, numV, chanBits, denShiftV)
                        } else {
                            unpcBlock(predictor, predictor, numSamples, null, 31, chanBits, 0)
                            unpcBlock(predictor, mixBufferV, numSamples, coefsV, numV, chanBits, denShiftV)
                        }
                    } else {
                        mixBits = 0
                        mixRes = 0
                        for (i in 0 until numSamples) {
                            mixBufferU[i] = bits.readSignedInt(config.bitDepth)
                            mixBufferV[i] = bits.readSignedInt(config.bitDepth)
                        }
                    }

                    val outL = channelOut[channelIndex]
                    val outR = channelOut[channelIndex + 1]
                    unmixPair(
                        u = mixBufferU,
                        v = mixBufferV,
                        shiftU = shiftBufferU,
                        shiftV = shiftBufferV,
                        outL = outL,
                        outR = outR,
                        numSamples = numSamples,
                        mixBits = mixBits,
                        mixRes = mixRes,
                        bytesShifted = if (escapeFlag == 0) bytesShifted else 0
                    )

                    channelIndex += 2
                    decodedAnyChannel = true
                }

                ID_DSE -> {
                    bits.readInt(4) // tag
                    val align = bits.readInt(1)
                    var count = bits.readInt(8)
                    if (count == 255) count += bits.readInt(8)
                    if (align != 0) bits.byteAlign()
                    bits.skipBits(count * 8)
                }

                ID_FIL -> {
                    var count = bits.readInt(4)
                    if (count == 15) count += bits.readInt(8) - 1
                    bits.skipBits(count * 8)
                }

                ID_PCE -> {
                    throw IllegalArgumentException("Elemento PCE ALAC no soportado")
                }

                ID_CCE -> {
                    throw IllegalArgumentException("Elemento CCE ALAC no soportado")
                }
            }
        }

        if (!decodedAnyChannel) return 0

        val totalChannels = config.numChannels
        val requiredFloats = outNumSamples * totalChannels
        require(outFloatInterleaved.size >= requiredFloats) {
            "Buffer de salida insuficiente: ${outFloatInterleaved.size} < $requiredFloats"
        }

        val scale = 1.0 / (1L shl (config.bitDepth - 1)).toDouble()
        // Remapear canales ALAC (orden MPEG/AAC: C, L, R, Ls, Rs, Lrs, Rrs, LFE)
        // a orden estándar Android / PCM (L, R, C, LFE, Ls, Rs, Lrs, Rrs) cuando hay >= 3 canales.
        val channelMap = alacToPcmChannelMap(totalChannels)
        var dst = 0
        for (s in 0 until outNumSamples) {
            for (pcmCh in 0 until totalChannels) {
                val alacCh = channelMap[pcmCh]
                val raw = channelOut[alacCh][s]
                outFloatInterleaved[dst++] = (raw.toDouble() * scale).toFloat().coerceIn(-1.0f, 1.0f)
            }
        }
        return outNumSamples
    }

    /**
     * Decodifica un frame completo y lo escribe en un ByteBuffer PCM Float 32-bit little-endian.
     */
    fun decodeFrameToPcmFloatBytes(
        packet: ByteArray,
        packetOffset: Int,
        packetLength: Int,
        output: ByteBuffer
    ): Int {
        val scratch = FloatArray(config.frameLength * config.numChannels)
        val decodedSamples = decodeFrameToFloat(packet, packetOffset, packetLength, scratch)
        val totalFloats = decodedSamples * config.numChannels
        output.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until totalFloats) {
            output.putFloat(scratch[i])
        }
        return decodedSamples
    }

    private fun dynDecomp(
        bits: BitReader,
        out: IntArray,
        numSamples: Int,
        maxBits: Int,
        pb: Int,
        mb0: Int,
        kb0: Int
    ) {
        var mb = mb0.toLong()
        var zmode = 0
        var c = 0

        while (c < numSamples) {
            val mShift = (mb ushr QBSHIFT).toInt()
            var k = lg3a(mShift)
            if (k > kb0) k = kb0
            val m = (1 shl k) - 1

            var n = dynGet(bits, m, k, maxBits)
            if (zmode != 0) {
                n += 1L
            }
            zmode = 0

            val del = ((n + 1L) ushr 1).toInt()
            val signedVal = if ((n and 1L) != 0L) -del else del
            out[c++] = signedVal

            mb = pb.toLong() * n + mb - ((pb.toLong() * mb) ushr QBSHIFT)
            if (n > N_MAX_MEAN_CLAMP) {
                mb = N_MEAN_CLAMP_VAL
            }

            if (((mb shl MMULSHIFT) < QB) && (c < numSamples)) {
                zmode = 1
                var kz = lead(mb.toInt()) - BITOFF + ((mb.toInt() + MOFF) ushr MDENSHIFT)
                if (kz < 0) kz = 0
                if (kz > 8) kz = 8
                val mz = (1 shl kz) - 1
                val zeroes = dynGet(bits, mz, kz, 16).toInt()
                val fillCount = min(zeroes, numSamples - c)
                for (zi in 0 until fillCount) {
                    out[c++] = 0
                }
                if (zeroes >= 0xFFFF) {
                    zmode = 0
                }
                mb = 0L
            }
        }
    }

    private fun dynGet(bits: BitReader, m: Int, k: Int, maxBits: Int): Long {
        var prefix = 0
        while (prefix < MAX_PREFIX && bits.readBit() == 1) {
            prefix++
        }
        if (prefix >= MAX_PREFIX) {
            return bits.readUnsignedLong(maxBits)
        }
        if (k <= 1) {
            return prefix.toLong()
        }
        val preview = bits.peekInt(k)
        return if (preview > 1) {
            bits.advance(k)
            prefix.toLong() * m.toLong() + (preview - 1).toLong()
        } else {
            bits.advance(k - 1)
            prefix.toLong() * m.toLong()
        }
    }

    private fun unpcBlock(
        pc1: IntArray,
        out: IntArray,
        numSamples: Int,
        coefs: IntArray?,
        numActive: Int,
        chanBits: Int,
        denShift: Int
    ) {
        val chanShift = 32 - chanBits
        if (numActive == 0) {
            for (i in 0 until numSamples) {
                out[i] = signExtend(pc1[i], chanShift)
            }
            return
        }

        if (numActive == 31) {
            var prev = signExtend(pc1[0], chanShift)
            out[0] = prev
            for (i in 1 until numSamples) {
                prev = signExtend(prev + pc1[i], chanShift)
                out[i] = prev
            }
            return
        }

        val activeCoefs = coefs ?: return
        out[0] = signExtend(pc1[0], chanShift)
        val warmupEnd = min(numActive, numSamples - 1)
        for (i in 1..warmupEnd) {
            out[i] = signExtend(out[i - 1] + pc1[i], chanShift)
        }

        val denHalf = if (denShift > 0) 1 shl (denShift - 1) else 0
        for (j in (numActive + 1) until numSamples) {
            val base = out[j - numActive - 1]
            var sum = denHalf.toLong()
            for (k in 0 until numActive) {
                val d = out[j - 1 - k] - base
                sum += d.toLong() * activeCoefs[k].toLong()
            }
            val pred = base + (sum shr denShift).toInt()
            var del = pc1[j]
            out[j] = signExtend(pred + del, chanShift)

            if (del > 0) {
                for (k in 0 until numActive) {
                    val d = out[j - 1 - k] - base
                    val sg = signOfInt(d)
                    activeCoefs[k] = (activeCoefs[k] + sg).toShort().toInt()
                    del -= ((d * sg) shr denShift) * (k + 1)
                    if (del <= 0) break
                }
            } else if (del < 0) {
                for (k in 0 until numActive) {
                    val d = out[j - 1 - k] - base
                    val sg = -signOfInt(d)
                    activeCoefs[k] = (activeCoefs[k] + sg).toShort().toInt()
                    del -= ((d * sg) shr denShift) * (k + 1)
                    if (del >= 0) break
                }
            }
        }
    }

    private fun unmixPair(
        u: IntArray,
        v: IntArray,
        shiftU: IntArray,
        shiftV: IntArray,
        outL: IntArray,
        outR: IntArray,
        numSamples: Int,
        mixBits: Int,
        mixRes: Int,
        bytesShifted: Int
    ) {
        val shiftBits = bytesShifted * 8
        val shiftMask = if (shiftBits > 0) (1 shl shiftBits) - 1 else 0

        if (mixRes != 0) {
            for (i in 0 until numSamples) {
                val uv = u[i].toLong()
                val vv = v[i].toLong()
                val l = (uv + vv - ((mixRes.toLong() * vv) shr mixBits)).toInt()
                val r = l - v[i]
                if (shiftBits > 0) {
                    outL[i] = (l shl shiftBits) or (shiftU[i] and shiftMask)
                    outR[i] = (r shl shiftBits) or (shiftV[i] and shiftMask)
                } else {
                    outL[i] = l
                    outR[i] = r
                }
            }
        } else {
            for (i in 0 until numSamples) {
                if (shiftBits > 0) {
                    outL[i] = (u[i] shl shiftBits) or (shiftU[i] and shiftMask)
                    outR[i] = (v[i] shl shiftBits) or (shiftV[i] and shiftMask)
                } else {
                    outL[i] = u[i]
                    outR[i] = v[i]
                }
            }
        }
    }

    private class BitReader(
        private val data: ByteArray,
        private val baseOffset: Int,
        length: Int
    ) {
        private val totalBits = length * 8
        private var bitPos = 0

        fun bitsRemaining(): Int = (totalBits - bitPos).coerceAtLeast(0)

        fun byteAlign() {
            val rem = bitPos and 7
            if (rem != 0) bitPos += (8 - rem)
        }

        fun skipBits(count: Int) {
            bitPos = (bitPos + count).coerceAtMost(totalBits)
        }

        fun readBit(): Int {
            if (bitPos >= totalBits) return 0
            val byteIdx = baseOffset + (bitPos ushr 3)
            val shift = 7 - (bitPos and 7)
            bitPos++
            return (data[byteIdx].toInt() ushr shift) and 1
        }

        fun peekInt(bitCount: Int): Int {
            if (bitCount <= 0) return 0
            var acc = 0
            var p = bitPos
            for (i in 0 until bitCount) {
                val b = if (p < totalBits) {
                    val byteIdx = baseOffset + (p ushr 3)
                    val shift = 7 - (p and 7)
                    (data[byteIdx].toInt() ushr shift) and 1
                } else 0
                acc = (acc shl 1) or b
                p++
            }
            return acc
        }

        fun advance(bitCount: Int) {
            bitPos = (bitPos + bitCount).coerceAtMost(totalBits)
        }

        fun readInt(bitCount: Int): Int = readUnsignedLong(bitCount).toInt()

        fun readUnsignedLong(bitCount: Int): Long {
            if (bitCount <= 0) return 0L
            var acc = 0L
            for (i in 0 until bitCount) {
                acc = (acc shl 1) or readBit().toLong()
            }
            return acc
        }

        fun readSignedInt(bitCount: Int): Int {
            val raw = readInt(bitCount)
            val shift = 32 - bitCount
            return if (shift > 0) (raw shl shift) shr shift else raw
        }
    }

    companion object {
        private const val ID_SCE = 0
        private const val ID_CPE = 1
        private const val ID_CCE = 2
        private const val ID_LFE = 3
        private const val ID_DSE = 4
        private const val ID_PCE = 5
        private const val ID_FIL = 6
        private const val ID_END = 7

        private const val MAX_PREFIX = 9
        private const val QBSHIFT = 9
        private const val QB = 1L shl QBSHIFT
        private const val MMULSHIFT = 2
        private const val MDENSHIFT = QBSHIFT - MMULSHIFT - 1
        private const val MOFF = 1 shl (MDENSHIFT - 2)
        private const val BITOFF = 24
        private const val N_MAX_MEAN_CLAMP = 0xFFFFL
        private const val N_MEAN_CLAMP_VAL = 0xFFFFL

        private fun lead(m: Int): Int = if (m == 0) 32 else Integer.numberOfLeadingZeros(m)

        private fun lg3a(x: Int): Int = 31 - lead(x + 3)

        private fun signExtend(value: Int, chanShift: Int): Int =
            if (chanShift > 0) (value shl chanShift) shr chanShift else value

        private fun signOfInt(value: Int): Int = when {
            value > 0 -> 1
            value < 0 -> -1
            else -> 0
        }

        /**
         * Mapeo del orden de canales ALAC al orden lineal PCM de Android/WAVE:
         * - 1ch: [M] -> [0]
         * - 2ch: [L, R] -> [0, 1]
         * - 3ch: [C, L, R] -> [L, R, C] -> [1, 2, 0]
         * - 4ch: [C, L, R, Cs] -> [L, R, C, Cs] -> [1, 2, 0, 3]
         * - 5ch: [C, L, R, Ls, Rs] -> [L, R, C, Ls, Rs] -> [1, 2, 0, 3, 4]
         * - 6ch (5.1): [C, L, R, Ls, Rs, LFE] -> [L, R, C, LFE, Ls, Rs] -> [1, 2, 0, 5, 3, 4]
         * - 7ch (6.1): [C, L, R, Ls, Rs, Cs, LFE] -> [L, R, C, LFE, Cs, Ls, Rs] -> [1, 2, 0, 6, 5, 3, 4]
         * - 8ch (7.1): [C, Lc, Rc, L, R, Ls, Rs, LFE] -> [L, R, C, LFE, Ls, Rs, Lc, Rc] -> [3, 4, 0, 7, 5, 6, 1, 2]
         */
        fun alacToPcmChannelMap(channels: Int): IntArray = when (channels) {
            1 -> intArrayOf(0)
            2 -> intArrayOf(0, 1)
            3 -> intArrayOf(1, 2, 0)
            4 -> intArrayOf(1, 2, 0, 3)
            5 -> intArrayOf(1, 2, 0, 3, 4)
            6 -> intArrayOf(1, 2, 0, 5, 3, 4)
            7 -> intArrayOf(1, 2, 0, 6, 5, 3, 4)
            8 -> intArrayOf(3, 4, 0, 7, 5, 6, 1, 2)
            else -> IntArray(channels) { it }
        }
    }
}
