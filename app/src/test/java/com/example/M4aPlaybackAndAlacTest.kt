package com.example

import android.content.Context
import android.media.MediaCodecInfo
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.DeviceAudioCodecInspector
import com.example.audio.DsdAwareDataSource
import com.example.audio.alac.AlacAudioRenderer
import com.example.audio.alac.AlacConfig
import com.example.audio.alac.AlacDecoder
import com.example.audio.alac.AlacMedia3Decoder
import com.example.data.db.SongEntity
import com.example.data.db.ZephyrDatabase
import com.example.data.scanner.AudioHeaderParser
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.M4aDiagnostics
import com.example.data.scanner.M4aFailureCategory
import com.example.model.DecoderPreference
import com.example.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(UnstableApi::class)
class M4aPlaybackAndAlacTest {

    @Before
    fun setUp() {
        runCatching { stopKoin() }
    }

    @After
    fun tearDown() {
        DeviceAudioCodecInspector.testCodecProvider = null
        DsdAwareDataSource.clearProbeCacheForTesting()
        runCatching { stopKoin() }
    }

    // =========================================================================
    // 1. Decodificador ALAC en Kotlin (16/20/24/32 bits, hasta 384 kHz, 1..8 ch)
    // =========================================================================

    @Test
    fun `alac decoder handles 16 20 24 32 bit up to 384kHz and 1 to 8 channels`() {
        // 1) 16-bit mono @ 44.1 kHz
        val cfg16 = AlacConfig(frameLength = 4, bitDepth = 16, numChannels = 1, sampleRate = 44_100)
        val mono16Expected = intArrayOf(0, 16384, -16384, 32767)
        val pkt16 = AlacBitWriter().apply {
            writeSceUncompressed(numSamples = 4, bitDepth = 16, samples = mono16Expected)
            writeEnd()
        }.toByteArray()
        val out16 = FloatArray(4)
        assertEquals(4, AlacDecoder(cfg16).decodeFrameToFloat(pkt16, outFloatInterleaved = out16))
        assertEquals(0.0f, out16[0], 1e-4f)
        assertEquals(0.5f, out16[1], 1e-4f)
        assertEquals(-0.5f, out16[2], 1e-4f)
        assertEquals(32767f / 32768f, out16[3], 1e-4f)

        // 2) 20-bit stereo @ 96 kHz
        val cfg20 = AlacConfig(frameLength = 2, bitDepth = 20, numChannels = 2, sampleRate = 96_000)
        val l20 = intArrayOf(262_144, -262_144) // +0.5, -0.5 en 20-bit signed
        val r20 = intArrayOf(-131_072, 524_287)
        val pkt20 = AlacBitWriter().apply {
            writeCpeUncompressed(numSamples = 2, bitDepth = 20, left = l20, right = r20)
            writeEnd()
        }.toByteArray()
        val out20 = FloatArray(4)
        assertEquals(2, AlacDecoder(cfg20).decodeFrameToFloat(pkt20, outFloatInterleaved = out20))
        assertEquals(0.5f, out20[0], 1e-4f)
        assertEquals(-0.25f, out20[1], 1e-4f)
        assertEquals(-0.5f, out20[2], 1e-4f)
        assertEquals(1.0f, out20[3], 1e-4f)

        // 3) 24-bit stereo comprimido (escape=0, bytesShifted=1, unpc delta + shiftBits) @ 192 kHz
        val cfg24 = AlacConfig(frameLength = 3, bitDepth = 24, pb = 40, mb = 10, kb = 14, numChannels = 2, sampleRate = 192_000)
        // Tres muestras 24-bit estéreo con residuos cero en el primer sample y deltas pequeños
        val uSamples24 = intArrayOf(1024, 1025, 1025) // U = [1024, +1, 0] -> tras unpc(numActive=31): [1024, 1025, 1025]
        val vSamples24 = intArrayOf(-512, -512, -510)
        val shiftedU = intArrayOf(0x80, 0x00, 0x40)
        val shiftedV = intArrayOf(0x00, 0x20, 0x10)
        val pkt24Compressed = AlacBitWriter().apply {
            // CPE (tag=1)
            writeBits(1, 3)
            writeBits(0, 4) // tag
            writeBits(0, 12) // unused
            writeBits(1, 1) // partialFrame=1
            writeBits(1, 2) // bytesShifted=1 => shiftBits=8
            writeBits(0, 1) // escapeFlag=0
            writeBits(3, 32) // numSamples=3
            writeBits(0, 8) // mixBits=0
            writeBits(0, 8) // mixRes=0
            // U: mode=15, denShift=0, pbFactor=4, numU=0 (passthru tras etapa 1)
            writeBits(15, 4); writeBits(0, 4); writeBits(4, 3); writeBits(0, 5)
            // V: mode=15, denShift=0, pbFactor=4, numV=0
            writeBits(15, 4); writeBits(0, 4); writeBits(4, 3); writeBits(0, 5)
            // bytesShifted LSBs intercalados U, V
            for (i in 0 until 3) {
                writeBits(shiftedU[i], 8)
                writeBits(shiftedV[i], 8)
            }
            // Canal U residuos (maxBits=17, primer valor con prefix escape 9 unos para simplicidad, siguientes deltas pequeños)
            writeDynSamples(intArrayOf(uSamples24[0], 1, 0), maxBits = 17, pb = 40, mb0 = 10, kb0 = 14)
            writeDynSamples(intArrayOf(vSamples24[0], 0, 2), maxBits = 17, pb = 40, mb0 = 10, kb0 = 14)
            writeEnd()
        }.toByteArray()
        val out24 = FloatArray(6)
        assertEquals(3, AlacDecoder(cfg24).decodeFrameToFloat(pkt24Compressed, outFloatInterleaved = out24))
        val scale24 = 1.0 / (1L shl 23).toDouble()
        for (i in 0 until 3) {
            val expectedL = (((uSamples24[i] shl 8) or shiftedU[i]) * scale24).toFloat()
            val expectedR = (((vSamples24[i] shl 8) or shiftedV[i]) * scale24).toFloat()
            assertEquals("L sample $i", expectedL, out24[i * 2], 1e-6f)
            assertEquals("R sample $i", expectedR, out24[i * 2 + 1], 1e-6f)
        }

        // 4) 32-bit stereo @ 384 kHz (uncompressed escape)
        val cfg32 = AlacConfig(frameLength = 2, bitDepth = 32, numChannels = 2, sampleRate = 384_000)
        val pkt32 = AlacBitWriter().apply {
            writeCpeUncompressed(
                numSamples = 2,
                bitDepth = 32,
                left = intArrayOf(1_073_741_824, -1_073_741_824),
                right = intArrayOf(536_870_912, Int.MAX_VALUE)
            )
            writeEnd()
        }.toByteArray()
        val out32 = FloatArray(4)
        assertEquals(2, AlacDecoder(cfg32).decodeFrameToFloat(pkt32, outFloatInterleaved = out32))
        assertEquals(0.5f, out32[0], 1e-5f)
        assertEquals(0.25f, out32[1], 1e-5f)
        assertEquals(-0.5f, out32[2], 1e-5f)
        assertEquals(1.0f, out32[3], 1e-5f)

        // 5) 6 canales (5.1) y 8 canales (7.1) con remapeo MPEG -> PCM
        val cfg6 = AlacConfig(frameLength = 1, bitDepth = 16, numChannels = 6, sampleRate = 48_000)
        val pkt6 = AlacBitWriter().apply {
            writeSceUncompressed(1, 16, intArrayOf(3000)) // C (idx 0)
            writeCpeUncompressed(1, 16, intArrayOf(1000), intArrayOf(2000)) // L, R (idx 1, 2)
            writeCpeUncompressed(1, 16, intArrayOf(4000), intArrayOf(5000)) // Ls, Rs (idx 3, 4)
            writeLfeUncompressed(1, 16, intArrayOf(6000)) // LFE (idx 5)
            writeEnd()
        }.toByteArray()
        val out6 = FloatArray(6)
        assertEquals(1, AlacDecoder(cfg6).decodeFrameToFloat(pkt6, outFloatInterleaved = out6))
        // PCM 5.1 orden esperado: L, R, C, LFE, Ls, Rs
        assertEquals(1000f / 32768f, out6[0], 1e-5f)
        assertEquals(2000f / 32768f, out6[1], 1e-5f)
        assertEquals(3000f / 32768f, out6[2], 1e-5f)
        assertEquals(6000f / 32768f, out6[3], 1e-5f)
        assertEquals(4000f / 32768f, out6[4], 1e-5f)
        assertEquals(5000f / 32768f, out6[5], 1e-5f)

        val cfg8 = AlacConfig(frameLength = 1, bitDepth = 24, numChannels = 8, sampleRate = 96_000)
        val pkt8 = AlacBitWriter().apply {
            writeSceUncompressed(1, 24, intArrayOf(300_000)) // C (0)
            writeCpeUncompressed(1, 24, intArrayOf(700_000), intArrayOf(800_000)) // Lc, Rc (1, 2)
            writeCpeUncompressed(1, 24, intArrayOf(100_000), intArrayOf(200_000)) // L, R (3, 4)
            writeCpeUncompressed(1, 24, intArrayOf(500_000), intArrayOf(600_000)) // Ls, Rs (5, 6)
            writeLfeUncompressed(1, 24, intArrayOf(400_000)) // LFE (7)
            writeEnd()
        }.toByteArray()
        val out8 = FloatArray(8)
        assertEquals(1, AlacDecoder(cfg8).decodeFrameToFloat(pkt8, outFloatInterleaved = out8))
        // PCM 7.1 orden esperado: L, R, C, LFE, Ls, Rs, Lc, Rc
        val expectedOrder8 = intArrayOf(100_000, 200_000, 300_000, 400_000, 500_000, 600_000, 700_000, 800_000)
        expectedOrder8.forEachIndexed { ch, rawVal ->
            assertEquals("Ch $ch", (rawVal * scale24).toFloat(), out8[ch], 1e-5f)
        }
    }

    @Test
    fun `alac Media3 renderer yields to native ALAC decoder when present and handles ALAC when missing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cookie = buildAlacMagicCookieBox(bitDepth = 24, channels = 2, sampleRate = 96_000, frameLength = 4096)
        val parsedCookie = AlacConfig.parseMagicCookie(cookie)
        assertEquals(24, parsedCookie.bitDepth)
        assertEquals(96_000, parsedCookie.sampleRate)
        assertEquals(2, parsedCookie.numChannels)

        val alacFormat = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_ALAC)
            .setChannelCount(2)
            .setSampleRate(96_000)
            .setInitializationData(listOf(cookie))
            .build()

        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(true)
            .build()

        // 1. Dispositivo SIN decodificador nativo ALAC -> nuestro renderer integrado reclama FORMAT_HANDLED
        DeviceAudioCodecInspector.testCodecProvider = {
            listOf(
                DeviceAudioCodecInspector.CodecSnapshot(
                    name = "c2.android.aac.decoder",
                    isEncoder = false,
                    supportedTypes = listOf("audio/mp4a-latm"),
                    aacProfiles = setOf(MediaCodecInfo.CodecProfileLevel.AACObjectLC),
                    supportedSampleRates = 8000..96000
                )
            )
        }
        val rendererActive = AlacAudioRenderer(null, null, sink, allowWhenNativeMissing = true)
        assertFalse(DeviceAudioCodecInspector.hasNativeAlacDecoder())
        assertEquals(
            C.FORMAT_HANDLED,
            RendererCapabilities.getFormatSupport(rendererActive.supportsFormat(alacFormat))
        )

        // Verificar que AlacMedia3Decoder decodifica a PCM Float 32-bit
        val m3Decoder = AlacMedia3Decoder(alacFormat, outputPcmEncoding = C.ENCODING_PCM_FLOAT)
        assertEquals("ZephyrAlacDecoder", m3Decoder.name)
        assertEquals(C.ENCODING_PCM_FLOAT, m3Decoder.pcmEncoding)
        val inBuf = m3Decoder.dequeueInputBuffer()!!
        val framePkt = AlacBitWriter().apply {
            writeCpeUncompressed(2, 24, intArrayOf(4_194_304, -4_194_304), intArrayOf(2_097_152, 0))
            writeEnd()
        }.toByteArray()
        inBuf.ensureSpaceForWrite(framePkt.size)
        inBuf.data!!.put(framePkt)
        inBuf.data!!.flip()
        inBuf.timeUs = 1000L
        m3Decoder.queueInputBuffer(inBuf)
        var outBuf: androidx.media3.decoder.SimpleDecoderOutputBuffer? = null
        val deadline = System.currentTimeMillis() + 2_000L
        while (outBuf == null && System.currentTimeMillis() < deadline) {
            outBuf = m3Decoder.dequeueOutputBuffer()
            if (outBuf == null) Thread.sleep(5)
        }
        val readyOutBuf = requireNotNull(outBuf) { "AlacMedia3Decoder no entregó buffer de salida a tiempo" }
        val outFloatBuf = readyOutBuf.data!!.order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16, outFloatBuf.remaining()) // 2 samples * 2 ch * 4 bytes float
        assertEquals(0.5f, outFloatBuf.getFloat(), 1e-4f)
        readyOutBuf.release()
        m3Decoder.release()

        // 2. Dispositivo CON decodificador nativo ALAC -> nuestro renderer NO interfiere (FORMAT_UNSUPPORTED_TYPE)
        DeviceAudioCodecInspector.testCodecProvider = {
            listOf(
                DeviceAudioCodecInspector.CodecSnapshot(
                    name = "c2.android.alac.decoder",
                    isEncoder = false,
                    supportedTypes = listOf("audio/alac")
                )
            )
        }
        assertTrue(DeviceAudioCodecInspector.hasNativeAlacDecoder())
        assertEquals(
            C.FORMAT_UNSUPPORTED_TYPE,
            RendererCapabilities.getFormatSupport(rendererActive.supportsFormat(alacFormat))
        )
    }

    // =========================================================================
    // 2. DsdAwareDataSource: bypass en M4A, seeks con moov al final y close seguro
    // =========================================================================

    @Test
    fun `dsdAwareDataSource skips header probe on M4A reads moov at EOF and closes cleanly on error`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DsdAwareDataSource.clearProbeCacheForTesting()

        val tempDir = File(context.cacheDir, "dsd_ds_test").apply { mkdirs() }
        val m4aEndMoov = File(tempDir, "moov_at_end.m4a")
        val fixture = buildSyntheticM4a(
            codec = SyntheticCodec.AAC_LC,
            sampleRate = 44_100,
            durationMs = 5_000L,
            moovAtEnd = true,
            mdatPaddingBytes = 650_000, // > 512 KB antes de moov
            title = "Moov Al Final"
        )
        m4aEndMoov.writeBytes(fixture.bytes)

        val ds = DsdAwareDataSource(context, DefaultDataSource(context, false))
        val uri = Uri.fromFile(m4aEndMoov)

        // Open inicial + seeks por rango simulando Media3 leyendo ftyp y luego saltando al moov al final
        val len = ds.open(DataSpec.Builder().setUri(uri).setPosition(0).setLength(64).build())
        assertEquals(64L, len)
        val headBuf = ByteArray(16)
        assertTrue(ds.read(headBuf, 0, 16) > 0)
        assertEquals("ftyp", String(headBuf, 4, 4, Charsets.ISO_8859_1))
        ds.close()

        // Seek exacto hasta donde comienza el moov al final (> 650 KB)
        val moovOffset = fixture.moovStart
        val len2 = ds.open(DataSpec.Builder().setUri(uri).setPosition(moovOffset).setLength(64).build())
        assertEquals(64L, len2)
        val moovHdr = ByteArray(8)
        var readTotal = 0
        while (readTotal < 8) {
            val r = ds.read(moovHdr, readTotal, 8 - readTotal)
            if (r <= 0) break
            readTotal += r
        }
        assertEquals(8, readTotal)
        assertEquals("moov", String(moovHdr, 4, 4, Charsets.ISO_8859_1))
        ds.close()

        // Cero lecturas extra de cabecera de sondeo en M4A
        assertEquals(0, DsdAwareDataSource.headerProbeCount.get())

        // Si open() falla en archivo inexistente, close() posterior NO debe lanzar transferEnded() ilegal
        val missingUri = Uri.fromFile(File(tempDir, "no_existe.m4a"))
        var openThrew = false
        try {
            ds.open(DataSpec.Builder().setUri(missingUri).build())
        } catch (_: Throwable) {
            openThrew = true
        }
        assertTrue(openThrew)
        ds.close() // No lanza excepción

        tempDir.deleteRecursively()
    }

    // =========================================================================
    // 3. Diagnóstico M4A y marcado Room (AAC-LC, HE-AAC v2, E-AC-3, ALAC, moov EOF, DRM, corrupto)
    // =========================================================================

    @Test
    fun `m4a diagnostics and header parser accurately classify AAC HE-AAC EAC3 ALAC moovAtEnd DRM and corrupt moov`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "m4a_diag_test").apply { mkdirs() }

        // Simular dispositivo típico sin ALAC nativo, sin E-AC-3, y con AAC-LC + HE-AAC v1 (sin HE-AAC v2 / xHE-AAC)
        DeviceAudioCodecInspector.testCodecProvider = {
            listOf(
                DeviceAudioCodecInspector.CodecSnapshot(
                    name = "c2.android.aac.decoder",
                    isEncoder = false,
                    supportedTypes = listOf("audio/mp4a-latm"),
                    aacProfiles = setOf(
                        MediaCodecInfo.CodecProfileLevel.AACObjectLC,
                        MediaCodecInfo.CodecProfileLevel.AACObjectHE
                    ),
                    supportedSampleRates = 8000..48000
                )
            )
        }

        // 1) AAC-LC válido
        val aacLcFile = File(tempDir, "track_lc.m4a").apply {
            writeBytes(buildSyntheticM4a(SyntheticCodec.AAC_LC, 44_100, 12_000L, title = "AAC LC").bytes)
        }
        val aacLcParsed = AudioHeaderParser.parse(context, Uri.fromFile(aacLcFile), aacLcFile.name, aacLcFile.length())
        assertTrue(aacLcParsed.isPlayable)
        assertNull(aacLcParsed.unsupportedReason)
        assertEquals("AAC", aacLcParsed.codecName)
        assertEquals("AAC LC", aacLcParsed.title)

        // 2) HE-AAC v1 (soportado) y HE-AAC v2 / xHE-AAC (no soportados por el dispositivo mockeado)
        val heV1File = File(tempDir, "track_hev1.m4a").apply {
            writeBytes(buildSyntheticM4a(SyntheticCodec.HE_AAC_V1, 44_100, 10_000L).bytes)
        }
        val heV1Diag = M4aDiagnostics.inspectUri(context, Uri.fromFile(heV1File), heV1File.name, heV1File.length(), DecoderPreference.AUTO)!!
        assertTrue(heV1Diag.isPlayable)
        assertEquals("HE-AAC v1 (SBR)", heV1Diag.profileLabel)

        val heV2File = File(tempDir, "track_hev2.m4a").apply {
            writeBytes(buildSyntheticM4a(SyntheticCodec.HE_AAC_V2, 48_000, 10_000L).bytes)
        }
        val heV2Diag = M4aDiagnostics.inspectUri(context, Uri.fromFile(heV2File), heV2File.name, heV2File.length(), DecoderPreference.AUTO)!!
        assertFalse(heV2Diag.isPlayable)
        assertEquals(M4aFailureCategory.AAC_UNSUPPORTED_PROFILE, heV2Diag.failureCategory)
        assertTrue(heV2Diag.failureReason.orEmpty().contains("HE-AAC v2"))

        val xHeFile = File(tempDir, "track_xhe.m4a").apply {
            writeBytes(buildSyntheticM4a(SyntheticCodec.XHE_AAC, 48_000, 10_000L).bytes)
        }
        val xHeDiag = M4aDiagnostics.inspectUri(context, Uri.fromFile(xHeFile), xHeFile.name, xHeFile.length(), DecoderPreference.AUTO)!!
        assertFalse(xHeDiag.isPlayable)
        assertEquals(M4aFailureCategory.AAC_UNSUPPORTED_PROFILE, xHeDiag.failureCategory)
        assertTrue(xHeDiag.failureReason.orEmpty().contains("xHE-AAC"))

        // 3) Dolby E-AC-3
        val eac3File = File(tempDir, "track_eac3.m4a").apply {
            writeBytes(buildSyntheticM4a(SyntheticCodec.EAC3, 48_000, 10_000L).bytes)
        }
        val eac3Parsed = AudioHeaderParser.parse(context, Uri.fromFile(eac3File), eac3File.name, eac3File.length())
        assertFalse(eac3Parsed.isPlayable)
        assertTrue(eac3Parsed.unsupportedReason.orEmpty().contains("E-AC-3"))

        // 4) ALAC 16-bit y 24-bit: reproducible en AUTO, marcado si NATIVE_ONLY
        val alac24File = File(tempDir, "track_alac24.m4a").apply {
            writeBytes(buildSyntheticM4a(SyntheticCodec.ALAC_24, 96_000, 15_000L, title = "Hi-Res ALAC").bytes)
        }
        val alacAuto = M4aDiagnostics.inspectUri(context, Uri.fromFile(alac24File), alac24File.name, alac24File.length(), DecoderPreference.AUTO)!!
        assertTrue("alacAuto failed: $alacAuto", alacAuto.isPlayable)
        assertEquals("ALAC", alacAuto.codecName)
        assertEquals(24, alacAuto.bitDepth)
        assertEquals(96_000, alacAuto.sampleRate)

        val alacNativeOnly = M4aDiagnostics.inspectUri(context, Uri.fromFile(alac24File), alac24File.name, alac24File.length(), DecoderPreference.NATIVE_ONLY)!!
        assertFalse(alacNativeOnly.isPlayable)
        assertEquals(M4aFailureCategory.ALAC_NO_DECODER, alacNativeOnly.failureCategory)
        assertTrue(alacNativeOnly.failureReason.orEmpty().contains("ALAC sin decodificador nativo"))

        // 5) M4A con moov al final (> 650 KB mdat previo)
        val eofMoovFile = File(tempDir, "eof_moov.m4a").apply {
            writeBytes(
                buildSyntheticM4a(
                    codec = SyntheticCodec.ALAC_16,
                    sampleRate = 44_100,
                    durationMs = 20_000L,
                    moovAtEnd = true,
                    mdatPaddingBytes = 650_000,
                    title = "Moov Final Tag"
                ).bytes
            )
        }
        val eofParsed = AudioHeaderParser.parse(context, Uri.fromFile(eofMoovFile), eofMoovFile.name, eofMoovFile.length())
        assertTrue(eofParsed.isPlayable)
        assertEquals("ALAC", eofParsed.codecName)
        assertEquals("Moov Final Tag", eofParsed.title)
        assertEquals(20_000L, eofParsed.durationMs)

        // 6) M4A protegido con DRM (sinf / drms)
        val drmFile = File(tempDir, "protected.m4p").apply {
            writeBytes(buildSyntheticM4a(SyntheticCodec.DRM_SINf, 44_100, 10_000L).bytes)
        }
        val drmParsed = AudioHeaderParser.parse(context, Uri.fromFile(drmFile), drmFile.name, drmFile.length())
        assertFalse(drmParsed.isPlayable)
        assertTrue(drmParsed.unsupportedReason.orEmpty().contains("DRM"))

        // 7) M4A con moov incompleto/corrupto (sin stsz ni stco)
        val corruptFile = File(tempDir, "corrupt.m4a").apply {
            writeBytes(buildCorruptMoovM4a())
        }
        val corruptParsed = AudioHeaderParser.parse(context, Uri.fromFile(corruptFile), corruptFile.name, corruptFile.length())
        assertFalse(corruptParsed.isPlayable)
        assertTrue(corruptParsed.unsupportedReason.orEmpty().contains("dañado") || corruptParsed.unsupportedReason.orEmpty().contains("incompleto"))

        // 8) diagnosePlaybackFailure incluye códec, MIME, perfil y código Media3, y se refleja en Room
        val testSong = Song(
            id = 42L,
            uri = Uri.fromFile(heV2File).toString(),
            fileName = heV2File.name,
            folderPath = tempDir.absolutePath,
            folderUri = Uri.fromFile(tempDir).toString(),
            title = "Pista HE-AAC v2",
            artist = "Artista",
            album = "Álbum",
            albumArtist = "Artista",
            year = 2026,
            genre = "Pop",
            composer = "",
            trackNumber = 1,
            discNumber = 1,
            durationMs = 10_000L,
            sizeBytes = heV2File.length(),
            format = "M4A",
            containerFormat = "M4A",
            codecName = "AAC",
            bitDepth = 0,
            sampleRate = 48_000,
            bitrateKbps = 96,
            channels = 2,
            lrcUri = null,
            isSingle = false,
            isFavorite = false,
            dateAdded = 0L,
            dateModified = 0L,
            isPlayable = true
        )
        val failureNotice = M4aDiagnostics.diagnosePlaybackFailure(
            context = context,
            song = testSong,
            error = PlaybackException(
                "Decoder init failed",
                null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
            ),
            decoderPreference = DecoderPreference.AUTO
        )
        assertEquals("AAC", failureNotice.codec)
        assertEquals(MimeTypes.AUDIO_AAC, failureNotice.mimeType)
        assertEquals("HE-AAC v2 (PS)", failureNotice.profile)
        assertEquals(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, failureNotice.media3ErrorCode)
        assertTrue(failureNotice.diagnosticText.contains("HE-AAC v2 (PS)"))
        assertTrue(failureNotice.diagnosticText.contains("ERROR_CODE_DECODER_INIT_FAILED"))

        // Verificar persistencia Room isPlayable / unsupportedReason
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        runBlocking {
            db.songDao().upsertSong(SongEntity.fromDomain(testSong))
            db.songDao().updatePlayability(testSong.id, false, failureNotice.summaryMessage)
            val reloaded = db.songDao().getSongById(testSong.id)!!.toDomain()
            assertFalse(reloaded.isPlayable)
            assertEquals(failureNotice.summaryMessage, reloaded.unsupportedReason)
        }
        db.close()
        tempDir.deleteRecursively()
    }

    // =========================================================================
    // 4. Editor seguro M4A (validación, moov al final, .bak y aborto sin daño)
    // =========================================================================

    @Test
    fun `audioTagEditor validates M4A atoms stsz duration creates bak and aborts safely on corruption`() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val tempDir = File(context.cacheDir, "m4a_editor_test").apply { mkdirs() }
            val editor = AudioTagEditor(context)

            // 1) M4A válido con moov al principio + edición con backup .bak
            val m4aFront = File(tempDir, "song_front.m4a")
            m4aFront.writeBytes(buildSyntheticM4a(SyntheticCodec.ALAC_16, 44_100, 14_000L, moovAtEnd = false, title = "Antes").bytes)
            val edit = AudioMetadataEdit(
                title = "Después",
                artist = "Artista Seguro",
                album = "Álbum Validado",
                albumArtist = "Artista Seguro",
                genre = "Hi-Res",
                composer = "Compositor",
                trackNumber = 2,
                discNumber = 1,
                year = 2026,
                createBackup = true
            )
            val okOutcome = editor.writeTagsToUri(
                uri = Uri.fromFile(m4aFront),
                fileName = m4aFront.name,
                format = "M4A",
                edit = edit
            )
            assertTrue(okOutcome.fileUpdated)
            assertFalse(okOutcome.validationFailed)
            val bakFile = File(tempDir, "song_front.m4a.bak")
            assertTrue("Debe existir copia .bak", bakFile.exists())
            val parsedBak = M4aDiagnostics.inspectUri(context, Uri.fromFile(bakFile), bakFile.name, bakFile.length(), DecoderPreference.AUTO)!!
            assertEquals("Antes", parsedBak.title)
            val parsedEdited = M4aDiagnostics.inspectUri(context, Uri.fromFile(m4aFront), m4aFront.name, m4aFront.length(), DecoderPreference.AUTO)!!
            assertEquals("Después", parsedEdited.title)
            assertEquals(14_000L, parsedEdited.durationMs)
            assertTrue(parsedEdited.isPlayable)

            // 2) M4A válido con moov al FINAL (no faststart): conserva offsets intactos y actualiza tags
            val m4aEnd = File(tempDir, "song_end.m4a")
            m4aEnd.writeBytes(buildSyntheticM4a(SyntheticCodec.AAC_LC, 48_000, 18_000L, moovAtEnd = true, mdatPaddingBytes = 1024, title = "Viejo").bytes)
            val endOutcome = editor.writeTagsToUri(
                uri = Uri.fromFile(m4aEnd),
                fileName = m4aEnd.name,
                format = "M4A",
                edit = edit.copy(title = "Nuevo EOF", createBackup = false)
            )
            assertTrue(endOutcome.fileUpdated)
            val parsedEnd = M4aDiagnostics.inspectUri(context, Uri.fromFile(m4aEnd), m4aEnd.name, m4aEnd.length(), DecoderPreference.AUTO)!!
            assertEquals("Nuevo EOF", parsedEnd.title)
            assertTrue(parsedEnd.moovAtEnd)
            assertEquals(18_000L, parsedEnd.durationMs)

            // 3) Si MediaExtractor falla, writeTagsToUri aborta dejando el original bit-a-bit intacto
            val untouched = File(tempDir, "untouched.m4a")
            val originalBytes = buildSyntheticM4a(SyntheticCodec.ALAC_16, 44_100, 10_000L, title = "Intacto").bytes
            untouched.writeBytes(originalBytes)
            editor.mediaExtractorVerifier = { _, _ -> "Simulación fallo MediaExtractor sin pista de audio" }
            val abortedOutcome = editor.writeTagsToUri(
                uri = Uri.fromFile(untouched),
                fileName = untouched.name,
                format = "M4A",
                edit = edit.copy(title = "No Debe Aplicarse", createBackup = false)
            )
            assertFalse(abortedOutcome.fileUpdated)
            assertTrue(abortedOutcome.validationFailed)
            assertArrayEquals("El archivo original no debe modificarse al fallar validación", originalBytes, untouched.readBytes())
            editor.mediaExtractorVerifier = null

            // 4) validateMp4Output rechaza stsz alterado o stco fuera de mdat o duración alterada
            val badStszFile = File(tempDir, "bad_stsz.m4a")
            badStszFile.writeBytes(buildSyntheticM4a(SyntheticCodec.ALAC_16, 44_100, 10_000L, sampleCountOverride = 99).bytes)
            val stszCheck = editor.validateMp4Output(untouched, badStszFile, verifyWithMediaExtractor = false)
            assertFalse(stszCheck.isValid)
            assertTrue(stszCheck.error.orEmpty().contains("stsz"))

            val badDurFile = File(tempDir, "bad_dur.m4a")
            badDurFile.writeBytes(buildSyntheticM4a(SyntheticCodec.ALAC_16, 44_100, 25_000L).bytes)
            val durCheck = editor.validateMp4Output(untouched, badDurFile, verifyWithMediaExtractor = false)
            assertFalse(durCheck.isValid)
            assertTrue(durCheck.error.orEmpty().contains("duración"))

            tempDir.deleteRecursively()
        }
    }

    // =========================================================================
    // Helpers de construcción de bitstreams ALAC y contenedores MP4/M4A sintéticos
    // =========================================================================

    private enum class SyntheticCodec {
        AAC_LC, HE_AAC_V1, HE_AAC_V2, XHE_AAC, EAC3, ALAC_16, ALAC_24, DRM_SINf
    }

    private data class SyntheticM4a(val bytes: ByteArray, val moovStart: Long)

    private fun buildAlacMagicCookieBox(
        bitDepth: Int,
        channels: Int,
        sampleRate: Int,
        frameLength: Int = 4096
    ): ByteArray {
        val payload = ByteBuffer.allocate(28).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(frameLength)
            put(0) // compatibleVersion
            put(bitDepth.toByte())
            put(40) // pb
            put(10) // mb
            put(14) // kb
            put(channels.toByte())
            putShort(255) // maxRun
            putInt(0) // maxFrameBytes
            putInt(sampleRate * bitDepth * channels) // avgBitRate
            putInt(sampleRate)
        }.array()
        return mp4Box("alac", payload)
    }

    private fun buildEsdsBox(aot: Int, sampleRate: Int, channels: Int): ByteArray {
        val freqIdx = when (sampleRate) {
            96000 -> 0; 88200 -> 1; 64000 -> 2; 48000 -> 3; 44100 -> 4
            32000 -> 5; 24000 -> 6; 22050 -> 7; 16000 -> 8; else -> 4
        }
        val asc = if (aot > 31) {
            // 5 bits (31) + 6 bits (aot-32) + 4 bits freqIdx + 4 bits channels = 19 bits -> 3 bytes
            val bw = AlacBitWriter()
            bw.writeBits(31, 5)
            bw.writeBits(aot - 32, 6)
            bw.writeBits(freqIdx, 4)
            bw.writeBits(channels, 4)
            bw.toByteArray()
        } else {
            val bw = AlacBitWriter()
            bw.writeBits(aot, 5)
            bw.writeBits(freqIdx, 4)
            bw.writeBits(channels, 4)
            bw.toByteArray()
        }
        // FullBox header (4B) + ES_Descriptor (tag 0x03) + DecoderConfig (tag 0x04, objectTypeId=0x40) + DecoderSpecificInfo (tag 0x05)
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0, 0)) // version + flags
        val dsiSize = 2 + asc.size
        val decCfgSize = 15 + dsiSize
        out.write(0x03); out.write(3 + decCfgSize)
        out.write(0); out.write(1); out.write(0) // ES_ID + flags
        out.write(0x04); out.write(decCfgSize - 2)
        out.write(0x40) // MPEG-4 Audio
        out.write(0x15) // streamType
        out.write(byteArrayOf(0, 0, 0))
        out.write(byteArrayOf(0, 1, 0, 0)) // maxBitrate
        out.write(byteArrayOf(0, 1, 0xF4.toByte(), 0)) // avgBitrate ~128kbps
        out.write(0x05); out.write(asc.size)
        out.write(asc)
        return mp4Box("esds", out.toByteArray())
    }

    private fun buildSyntheticM4a(
        codec: SyntheticCodec,
        sampleRate: Int,
        durationMs: Long,
        moovAtEnd: Boolean = false,
        mdatPaddingBytes: Int = 64,
        title: String? = null,
        sampleCountOverride: Int = 4
    ): SyntheticM4a {
        val ftyp = mp4Box("ftyp", byteArrayOf('M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(), 0, 0, 0, 0))
        val mdatPayload = ByteArray(mdatPaddingBytes + 16) { (it and 0x7F).toByte() }
        val mdat = mp4Box("mdat", mdatPayload)

        val mvhd = mp4Box("mvhd", ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0); putInt(0); putInt(0)
            putInt(1000) // timescale
            putInt(durationMs.toInt())
            putInt(0x00010000)
        }.array())

        val mdhd = mp4Box("mdhd", ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0); putInt(0); putInt(0)
            putInt(sampleRate)
            putInt(((durationMs * sampleRate) / 1000L).toInt())
            putShort(0); putShort(0)
        }.array())

        val stsdEntry: ByteArray = when (codec) {
            SyntheticCodec.AAC_LC,
            SyntheticCodec.HE_AAC_V1,
            SyntheticCodec.HE_AAC_V2,
            SyntheticCodec.XHE_AAC -> {
                val aot = when (codec) {
                    SyntheticCodec.HE_AAC_V1 -> 5
                    SyntheticCodec.HE_AAC_V2 -> 29
                    SyntheticCodec.XHE_AAC -> 42
                    else -> 2
                }
                val esds = buildEsdsBox(aot, sampleRate, 2)
                val body = ByteBuffer.allocate(28 + esds.size).order(ByteOrder.BIG_ENDIAN).apply {
                    put(ByteArray(6)) // reserved
                    putShort(1) // data_reference_index
                    putInt(0); putInt(0)
                    putShort(2) // channels
                    putShort(16) // sampleSize
                    putInt(0)
                    putInt(sampleRate shl 16)
                    put(esds)
                }.array()
                mp4Box("mp4a", body)
            }
            SyntheticCodec.EAC3 -> {
                val dec3 = mp4Box("dec3", byteArrayOf(0, 0, 0, 0, 0))
                val body = ByteBuffer.allocate(28 + dec3.size).order(ByteOrder.BIG_ENDIAN).apply {
                    put(ByteArray(6)); putShort(1); putInt(0); putInt(0)
                    putShort(6); putShort(16); putInt(0); putInt(sampleRate shl 16)
                    put(dec3)
                }.array()
                mp4Box("ec-3", body)
            }
            SyntheticCodec.ALAC_16, SyntheticCodec.ALAC_24 -> {
                val bits = if (codec == SyntheticCodec.ALAC_24) 24 else 16
                val alacCookie = buildAlacMagicCookieBox(bits, 2, sampleRate)
                val body = ByteBuffer.allocate(28 + alacCookie.size).order(ByteOrder.BIG_ENDIAN).apply {
                    put(ByteArray(6)); putShort(1); putInt(0); putInt(0)
                    putShort(2); putShort(bits.toShort()); putInt(0); putInt(sampleRate shl 16)
                    put(alacCookie)
                }.array()
                mp4Box("alac", body)
            }
            SyntheticCodec.DRM_SINf -> {
                val schm = mp4Box("schm", ByteArray(8))
                val sinf = mp4Box("sinf", schm)
                val body = ByteBuffer.allocate(28 + sinf.size).order(ByteOrder.BIG_ENDIAN).apply {
                    put(ByteArray(6)); putShort(1); putInt(0); putInt(0)
                    putShort(2); putShort(16); putInt(0); putInt(sampleRate shl 16)
                    put(sinf)
                }.array()
                mp4Box("drms", body)
            }
        }

        val stsd = mp4Box("stsd", ByteBuffer.allocate(8 + stsdEntry.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0); putInt(1); put(stsdEntry)
        }.array())

        val stsz = mp4Box("stsz", ByteBuffer.allocate(12 + sampleCountOverride * 4).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version+flags
            putInt(0) // sample_size=0 (variable)
            putInt(sampleCountOverride)
            repeat(sampleCountOverride) { putInt(4) }
        }.array())

        fun buildMoovWithOffset(chunkOffset: Int): ByteArray {
            val stco = mp4Box("stco", ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0); putInt(1); putInt(chunkOffset)
            }.array())
            val stbl = mp4Box("stbl", stsd + stsz + stco)
            val minf = mp4Box("minf", stbl)
            val mdia = mp4Box("mdia", mdhd + minf)
            val trak = mp4Box("trak", mdia)
            val udta = if (!title.isNullOrBlank()) {
                val dataAtom = mp4Box("data", ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(1).putInt(0).array() + title.toByteArray(Charsets.UTF_8))
                val namAtom = mp4Box("\u00A9nam", dataAtom)
                val ilst = mp4Box("ilst", namAtom)
                val meta = mp4Box("meta", byteArrayOf(0, 0, 0, 0) + ilst)
                mp4Box("udta", meta)
            } else ByteArray(0)
            return mp4Box("moov", mvhd + trak + udta)
        }

        return if (moovAtEnd) {
            val mdatPayloadOffset = ftyp.size + 8
            val moov = buildMoovWithOffset(mdatPayloadOffset)
            SyntheticM4a(ftyp + mdat + moov, moovStart = (ftyp.size + mdat.size).toLong())
        } else {
            val dummyMoov = buildMoovWithOffset(0)
            val mdatPayloadOffset = ftyp.size + dummyMoov.size + 8
            val moov = buildMoovWithOffset(mdatPayloadOffset)
            SyntheticM4a(ftyp + moov + mdat, moovStart = ftyp.size.toLong())
        }
    }

    private fun buildCorruptMoovM4a(): ByteArray {
        val ftyp = mp4Box("ftyp", byteArrayOf('M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(), 0, 0, 0, 0))
        // moov sin stsd / stsz / stco
        val mvhd = mp4Box("mvhd", ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0); putInt(0); putInt(0); putInt(1000); putInt(5000); putInt(0x00010000)
        }.array())
        val moov = mp4Box("moov", mvhd)
        val mdat = mp4Box("mdat", ByteArray(32))
        return ftyp + moov + mdat
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        return ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(8 + payload.size)
            put(type.toByteArray(Charsets.ISO_8859_1), 0, 4)
            put(payload)
        }.array()
    }

    private class AlacBitWriter {
        private val bytes = ByteArrayOutputStream()
        private var currentByte = 0
        private var bitCount = 0

        fun writeBit(bit: Int) {
            currentByte = (currentByte shl 1) or (bit and 1)
            bitCount++
            if (bitCount == 8) {
                bytes.write(currentByte)
                currentByte = 0
                bitCount = 0
            }
        }

        fun writeBits(value: Int, numBits: Int) {
            for (i in (numBits - 1) downTo 0) {
                writeBit((value ushr i) and 1)
            }
        }

        fun writeSignedBits(value: Int, numBits: Int) {
            val mask = if (numBits >= 32) -1 else (1 shl numBits) - 1
            writeBits(value and mask, numBits)
        }

        fun writeEnd() {
            writeBits(7, 3)
            if (bitCount > 0) {
                currentByte = currentByte shl (8 - bitCount)
                bytes.write(currentByte)
                currentByte = 0
                bitCount = 0
            }
        }

        fun writeSceUncompressed(numSamples: Int, bitDepth: Int, samples: IntArray) {
            writeElementUncompressed(tag = 0, numSamples = numSamples, bitDepth = bitDepth, samples = samples)
        }

        fun writeLfeUncompressed(numSamples: Int, bitDepth: Int, samples: IntArray) {
            writeElementUncompressed(tag = 3, numSamples = numSamples, bitDepth = bitDepth, samples = samples)
        }

        private fun writeElementUncompressed(tag: Int, numSamples: Int, bitDepth: Int, samples: IntArray) {
            writeBits(tag, 3)
            writeBits(0, 4) // elementInstanceTag
            writeBits(0, 12) // unused
            writeBits(1, 1) // partialFrame=1
            writeBits(0, 2) // bytesShifted=0
            writeBits(1, 1) // escapeFlag=1 (uncompressed)
            writeBits(numSamples, 32)
            for (s in samples) {
                writeSignedBits(s, bitDepth)
            }
        }

        fun writeCpeUncompressed(numSamples: Int, bitDepth: Int, left: IntArray, right: IntArray) {
            writeBits(1, 3) // ID_CPE
            writeBits(0, 4) // elementInstanceTag
            writeBits(0, 12) // unused
            writeBits(1, 1) // partialFrame=1
            writeBits(0, 2) // bytesShifted=0
            writeBits(1, 1) // escapeFlag=1
            writeBits(numSamples, 32)
            for (i in 0 until numSamples) {
                writeSignedBits(left[i], bitDepth)
                writeSignedBits(right[i], bitDepth)
            }
        }

        fun writeDynSamples(values: IntArray, maxBits: Int, pb: Int, mb0: Int, kb0: Int) {
            var mb = mb0.toLong()
            var zmode = 0
            for (s in values) {
                val nSigned = if (s >= 0) (s.toLong() shl 1) else (((-s).toLong() shl 1) - 1L)
                val n = if (zmode != 0) nSigned - 1L else nSigned
                zmode = 0

                val mShift = (mb ushr 9).toInt()
                var k = 31 - if (mShift + 3 == 0) 32 else Integer.numberOfLeadingZeros(mShift + 3)
                if (k > kb0) k = kb0
                val m = (1 shl k) - 1
                val prefix = if (m > 0) (n / m).toInt() else n.toInt()
                if (prefix >= 9) {
                    repeat(9) { writeBit(1) }
                    writeBits(n.toInt(), maxBits)
                } else {
                    repeat(prefix) { writeBit(1) }
                    writeBit(0)
                    if (k > 1) {
                        val rem = (n % m).toInt()
                        if (rem == 0) {
                            writeBits(0, k - 1)
                        } else {
                            writeBits(rem + 1, k)
                        }
                    }
                }
                val nForMb = if (zmode != 0) n + 1L else n
                mb = pb.toLong() * nForMb + mb - ((pb.toLong() * mb) ushr 9)
                if (nForMb > 0xFFFFL) mb = 0xFFFFL
            }
        }

        fun toByteArray(): ByteArray {
            if (bitCount > 0) {
                val padded = currentByte shl (8 - bitCount)
                val copy = bytes.toByteArray()
                return copy + byteArrayOf(padded.toByte())
            }
            return bytes.toByteArray()
        }
    }
}
