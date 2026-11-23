package com.example.audio

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * DataSource personalizado de Media3 que delega archivos convencionales (FLAC, WAV, ALAC, MP3,
 * AAC, OGG, OPUS) a DefaultDataSource y decodifica archivos DSD (.dsf) a flujo WAV PCM Float 32-bit
 * al vuelo para permitir reproducción DSD 100% offline.
 */
@OptIn(UnstableApi::class)
class DsdAwareDataSource(
    private val context: Context,
    private val delegate: DataSource
) : BaseDataSource(/* isNetwork = */ false) {

    private var activeUri: Uri? = null
    private var dsdWavBytes: ByteArray? = null
    private var dsdReadPos: Int = 0
    private var usingDsdMode = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        activeUri = dataSpec.uri
        val pathHint = dataSpec.uri.toString().lowercase()

        if (pathHint.endsWith(".dsf") || pathHint.contains(".dsf")) {
            val wavData = convertDsfToFloatWav(context, dataSpec.uri)
            if (wavData != null) {
                usingDsdMode = true
                dsdWavBytes = wavData
                dsdReadPos = dataSpec.position.toInt().coerceIn(0, wavData.size)
                transferStarted(dataSpec)
                return (wavData.size - dsdReadPos).toLong()
            }
        }

        usingDsdMode = false
        val length = delegate.open(dataSpec)
        transferStarted(dataSpec)
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!usingDsdMode) {
            val read = delegate.read(buffer, offset, length)
            if (read > 0) bytesTransferred(read)
            return read
        }

        val data = dsdWavBytes ?: return C.RESULT_END_OF_INPUT
        if (dsdReadPos >= data.size) return C.RESULT_END_OF_INPUT
        val toCopy = min(length, data.size - dsdReadPos)
        System.arraycopy(data, dsdReadPos, buffer, offset, toCopy)
        dsdReadPos += toCopy
        bytesTransferred(toCopy)
        return toCopy
    }

    override fun getUri(): Uri? = activeUri

    override fun close() {
        dsdWavBytes = null
        dsdReadPos = 0
        if (!usingDsdMode) {
            delegate.close()
        }
        usingDsdMode = false
        transferEnded()
    }

    class Factory(private val context: Context) : DataSource.Factory {
        private val defaultFactory = DefaultDataSource.Factory(context)
        override fun createDataSource(): DataSource =
            DsdAwareDataSource(context, defaultFactory.createDataSource())
    }

    companion object {
        /**
         * Decimador simple 32:1 DSD (1-bit LSB-first) -> PCM Float 32-bit (88.2 kHz para DSD64).
         */
        private fun convertDsfToFloatWav(context: Context, uri: Uri): ByteArray? {
            return runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    decodeDsfStream(input)
                }
            }.getOrNull()
        }

        private fun decodeDsfStream(input: InputStream): ByteArray? {
            val all = input.readBytes()
            if (all.size < 92) return null
            if (String(all, 0, 4) != "DSD ") return null

            val bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN)
            val fmtOffset = 28
            if (String(all, fmtOffset, 4) != "fmt ") return null
            val channels = bb.getInt(fmtOffset + 24).coerceIn(1, 2)
            val dsdSampleRate = bb.getInt(fmtOffset + 28)
            val sampleCountPerChannel = bb.getLong(fmtOffset + 36)
            val blockSizePerChannel = bb.getInt(fmtOffset + 40).coerceAtLeast(4096)

            // Buscar chunk "data"
            val fmtChunkSize = bb.getLong(fmtOffset + 4).toInt()
            val dataOffset = fmtOffset + fmtChunkSize
            if (dataOffset + 12 > all.size || String(all, dataOffset, 4) != "data") return null
            val pcmSampleRate = (dsdSampleRate / 32).coerceIn(44100, 352800)

            val payloadStart = dataOffset + 12
            val pcmOut = ByteArrayOutputStream()
            // Reservamos 44 bytes para cabecera WAV IEEE Float (format tag 3)
            val header = ByteArray(44)
            pcmOut.write(header)

            var pos = payloadStart
            var remainingSamples = sampleCountPerChannel
            val floatBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)

            while (pos + blockSizePerChannel * channels <= all.size && remainingSamples > 0) {
                val blockBytes = min(blockSizePerChannel, ((remainingSamples + 7) / 8).toInt())
                // Cada 4 bytes = 32 bits DSD = 1 muestra PCM decimada por canal
                var bIdx = 0
                while (bIdx + 3 < blockBytes) {
                    for (ch in 0 until channels) {
                        val chOffset = pos + ch * blockSizePerChannel + bIdx
                        var ones = 0
                        for (byteStep in 0 until 4) {
                            ones += Integer.bitCount(all[chOffset + byteStep].toInt() and 0xFF)
                        }
                        // Normalizar 0..32 bits a -1.0f..+1.0f
                        val sample = ((ones - 16) / 16.0f).coerceIn(-1f, 1f)
                        floatBuf.clear()
                        floatBuf.putFloat(sample)
                        pcmOut.write(floatBuf.array())
                    }
                    bIdx += 4
                }
                pos += blockSizePerChannel * channels
                remainingSamples -= blockSizePerChannel * 8L
            }

            val wavBytes = pcmOut.toByteArray()
            val dataSize = wavBytes.size - 44
            val hdr = ByteBuffer.wrap(wavBytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray())
            hdr.putInt(36 + dataSize)
            hdr.put("WAVE".toByteArray())
            hdr.put("fmt ".toByteArray())
            hdr.putInt(16)
            hdr.putShort(3) // IEEE Float 32-bit
            hdr.putShort(channels.toShort())
            hdr.putInt(pcmSampleRate)
            hdr.putInt(pcmSampleRate * channels * 4)
            hdr.putShort((channels * 4).toShort())
            hdr.putShort(32)
            hdr.put("data".toByteArray())
            hdr.putInt(dataSize)
            return wavBytes
        }
    }
}
