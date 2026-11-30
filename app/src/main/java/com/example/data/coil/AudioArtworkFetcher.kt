package com.example.data.coil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import coil.decode.DataSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.memory.MemoryCache
import coil.request.Options
import coil.size.Dimension
import coil.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Solicitud tipada para que Coil extraiga y cachee portadas embebidas en archivos de audio.
 */
data class AudioArtRequest(val audioUri: String)

/**
 * Paleta completa extraída de la portada para generar temas dinámicos basados en carátula.
 */
data class AlbumThemePalette(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val darkMuted: Color,
    val lightMuted: Color
)

/**
 * Fetcher optimizado de Coil para carátulas embebidas:
 * - Reduce automáticamente portadas gigantes (>900px) para ahorrar RAM y caché en disco.
 * - Mantiene caché LRU en memoria para colores extraídos con Palette.
 */
class AudioArtworkFetcher(
    private val context: Context,
    private val data: AudioArtRequest,
    private val options: Options
) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val rawBytes = extractEmbeddedPicture(context, data.audioUri) ?: return@withContext null
        val targetMaxPx = resolveMaxDimensionPx(options.size)
        val optimizedBytes = downsampleArtworkIfNeeded(rawBytes, maxDimensionPx = targetMaxPx)
        val buffer = Buffer().write(optimizedBytes)
        SourceResult(
            source = coil.decode.ImageSource(source = buffer, context = context),
            mimeType = "image/jpeg",
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<AudioArtRequest> {
        override fun create(
            data: AudioArtRequest,
            options: Options,
            imageLoader: coil.ImageLoader
        ): Fetcher = AudioArtworkFetcher(context, data, options)
    }

    companion object {
        private val accentCache = LruCache<String, Int>(128)
        private val paletteCache = LruCache<String, AlbumThemePalette>(64)

        fun extractEmbeddedPicture(context: Context, audioUri: String): ByteArray? {
            if (audioUri.isBlank()) return null
            val retriever = MediaMetadataRetriever()
            val mmrPicture = try {
                retriever.setDataSource(context, Uri.parse(audioUri))
                retriever.embeddedPicture
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
            if (mmrPicture != null && mmrPicture.isNotEmpty()) return mmrPicture

            return runCatching {
                context.contentResolver.openInputStream(Uri.parse(audioUri))?.use { stream ->
                    val maxProbe = 1024 * 1024
                    val buf = ByteArray(maxProbe)
                    var readTotal = 0
                    while (readTotal < maxProbe) {
                        val r = stream.read(buf, readTotal, maxProbe - readTotal)
                        if (r <= 0) break
                        readTotal += r
                    }
                    extractEmbeddedPictureFromBytes(if (readTotal == buf.size) buf else buf.copyOf(readTotal))
                }
            }.getOrNull()
        }

        fun extractEmbeddedPictureFromBytes(bytes: ByteArray): ByteArray? {
            if (bytes.size < 16) return null

            // 1. ID3v2 directo o embebido en WAV / AIFF / DSF (frame APIC)
            val id3Offset = findAsciiSequence(bytes, "ID3")
            if (id3Offset >= 0 && id3Offset + 10 < bytes.size) {
                extractApicFromId3(bytes, id3Offset)?.let { return it }
            }

            // 2. FLAC metadata block type 6 (PICTURE)
            if (bytes.size >= 8 && bytes[0] == 'f'.code.toByte() && bytes[1] == 'L'.code.toByte() &&
                bytes[2] == 'a'.code.toByte() && bytes[3] == 'C'.code.toByte()
            ) {
                extractFlacPicture(bytes, 4)?.let { return it }
            }

            // 3. OGG / Opus METADATA_BLOCK_PICTURE Base64
            val oggMarker = "METADATA_BLOCK_PICTURE="
            val markerIdx = findAsciiSequence(bytes, oggMarker)
            if (markerIdx >= 0) {
                val valStart = markerIdx + oggMarker.length
                var valEnd = valStart
                while (valEnd < bytes.size) {
                    val c = bytes[valEnd].toInt() and 0xFF
                    if (c < 33 || c > 126) break
                    valEnd++
                }
                if (valEnd > valStart + 32) {
                    val b64 = String(bytes, valStart, valEnd - valStart, Charsets.ISO_8859_1)
                    runCatching {
                        val rawBlock = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                        parseFlacPicturePayload(rawBlock, 0, rawBlock.size)
                    }.getOrNull()?.let { return it }
                }
            }

            // 4. MP4 / M4A átomo covr -> data
            val covrIdx = findAsciiSequence(bytes, "covr")
            if (covrIdx >= 4 && covrIdx + 20 < bytes.size) {
                val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.BIG_ENDIAN)
                val dataOff = covrIdx + 4
                if (dataOff + 16 < bytes.size &&
                    bytes[dataOff + 4] == 'd'.code.toByte() &&
                    bytes[dataOff + 5] == 'a'.code.toByte() &&
                    bytes[dataOff + 6] == 't'.code.toByte() &&
                    bytes[dataOff + 7] == 'a'.code.toByte()
                ) {
                    val dataSize = bb.getInt(dataOff)
                    val imgStart = dataOff + 16
                    val imgLen = (dataSize - 16).coerceIn(0, bytes.size - imgStart)
                    if (imgLen > 16) return bytes.copyOfRange(imgStart, imgStart + imgLen)
                }
            }
            return null
        }

        private fun extractApicFromId3(bytes: ByteArray, start: Int): ByteArray? {
            if (start + 10 > bytes.size) return null
            val version = bytes[start + 3].toInt() and 0xFF
            if (version < 3) return null
            val size = ((bytes[start + 6].toInt() and 0x7F) shl 21) or
                ((bytes[start + 7].toInt() and 0x7F) shl 14) or
                ((bytes[start + 8].toInt() and 0x7F) shl 7) or
                (bytes[start + 9].toInt() and 0x7F)
            var pos = start + 10
            val end = minOf(bytes.size, pos + size)
            while (pos + 10 <= end) {
                if (bytes[pos] == 0.toByte()) break
                val id = String(bytes, pos, 4, Charsets.ISO_8859_1)
                val frameSz = if (version >= 4) {
                    ((bytes[pos + 4].toInt() and 0x7F) shl 21) or
                        ((bytes[pos + 5].toInt() and 0x7F) shl 14) or
                        ((bytes[pos + 6].toInt() and 0x7F) shl 7) or
                        (bytes[pos + 7].toInt() and 0x7F)
                } else {
                    java.nio.ByteBuffer.wrap(bytes, pos + 4, 4).order(java.nio.ByteOrder.BIG_ENDIAN).int
                }
                val pay = pos + 10
                if (frameSz <= 0 || pay + frameSz > end) break
                if (id == "APIC" && frameSz > 6) {
                    val enc = bytes[pay].toInt() and 0xFF
                    var p = pay + 1
                    while (p < pay + frameSz && bytes[p] != 0.toByte()) p++ // MIME
                    p++ // null
                    p++ // picture type
                    if (enc == 1 || enc == 2) {
                        while (p + 1 < pay + frameSz && !(bytes[p] == 0.toByte() && bytes[p + 1] == 0.toByte())) p += 2
                        p += 2
                    } else {
                        while (p < pay + frameSz && bytes[p] != 0.toByte()) p++
                        p++
                    }
                    if (p < pay + frameSz) {
                        return bytes.copyOfRange(p, pay + frameSz)
                    }
                }
                pos = pay + frameSz
            }
            return null
        }

        private fun extractFlacPicture(bytes: ByteArray, start: Int): ByteArray? {
            var pos = start
            while (pos + 4 <= bytes.size) {
                val hdr = bytes[pos].toInt() and 0xFF
                val isLast = (hdr and 0x80) != 0
                val type = hdr and 0x7F
                val sz = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                    (bytes[pos + 3].toInt() and 0xFF)
                val pay = pos + 4
                if (sz < 0 || pay + sz > bytes.size) break
                if (type == 6) {
                    parseFlacPicturePayload(bytes, pay, pay + sz)?.let { return it }
                }
                if (isLast) break
                pos = pay + sz
            }
            return null
        }

        private fun parseFlacPicturePayload(bytes: ByteArray, start: Int, end: Int): ByteArray? {
            if (start + 32 > end) return null
            val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.BIG_ENDIAN)
            var p = start + 4 // picture type
            val mimeLen = bb.getInt(p)
            p += 4 + mimeLen.coerceAtLeast(0)
            if (p + 4 > end) return null
            val descLen = bb.getInt(p)
            p += 4 + descLen.coerceAtLeast(0) + 16 // width, height, depth, colors
            if (p + 4 > end) return null
            val imgLen = bb.getInt(p)
            p += 4
            if (imgLen <= 0 || p + imgLen > end) return null
            return bytes.copyOfRange(p, p + imgLen)
        }

        private fun findAsciiSequence(bytes: ByteArray, needle: String): Int {
            val first = needle[0].code.toByte()
            val limit = bytes.size - needle.length
            for (i in 0..limit) {
                if (bytes[i] == first) {
                    var ok = true
                    for (j in 1 until needle.length) {
                        if (bytes[i + j] != needle[j].code.toByte()) {
                            ok = false
                            break
                        }
                    }
                    if (ok) return i
                }
            }
            return -1
        }

        fun resolveMaxDimensionPx(size: Size): Int {
            val w = (size.width as? Dimension.Pixels)?.px
            val h = (size.height as? Dimension.Pixels)?.px
            val requested = maxOf(w ?: 0, h ?: 0)
            return if (requested > 0) requested.coerceIn(128, 900) else 900
        }

        /**
         * Reduce imágenes embebidas de muy alta resolución (ej. 3000x3000 en FLAC)
         * a un máximo de [maxDimensionPx] para evitar picos de RAM y acelerar el scroll.
         */
        fun downsampleArtworkIfNeeded(rawBytes: ByteArray, maxDimensionPx: Int = 900): ByteArray {
            val minSizeThreshold = if (maxDimensionPx <= 320) 48 * 1024 else 160 * 1024
            if (rawBytes.size <= minSizeThreshold) return rawBytes
            return runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                val maxSide = max(bounds.outWidth, bounds.outHeight)
                if (maxSide <= 0 || maxSide <= maxDimensionPx) {
                    return rawBytes
                }
                var sample = 1
                while (maxSide / (sample * 2) >= maxDimensionPx) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                    ?: return rawBytes
                val out = ByteArrayOutputStream(minOf(rawBytes.size, 256 * 1024))
                decoded.compress(Bitmap.CompressFormat.JPEG, 88, out)
                decoded.recycle()
                out.toByteArray()
            }.getOrDefault(rawBytes)
        }

        /**
         * Extrae un color de acento vibrante/dominante con Palette usando caché LRU en RAM.
         */
        suspend fun extractAccentColor(context: Context, audioUri: String?): Color? =
            withContext(Dispatchers.IO) {
                if (audioUri.isNullOrBlank()) return@withContext null
                accentCache.get(audioUri)?.let { cachedArgb ->
                    return@withContext if (cachedArgb != 0) Color(cachedArgb) else null
                }
                val bytes = extractEmbeddedPicture(context, audioUri)
                if (bytes == null) {
                    accentCache.put(audioUri, 0)
                    return@withContext null
                }
                val options = BitmapFactory.Options().apply {
                    inSampleSize = 4
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val bitmap: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    ?: return@withContext null
                val palette = Palette.from(bitmap).generate()
                bitmap.recycle()
                val argb = palette.getVibrantColor(
                    palette.getLightVibrantColor(
                        palette.getDominantColor(0)
                    )
                )
                accentCache.put(audioUri, argb)
                if (argb != 0) Color(argb) else null
            }

        suspend fun extractAlbumPalette(context: Context, audioUri: String?): AlbumThemePalette? =
            withContext(Dispatchers.IO) {
                if (audioUri.isNullOrBlank()) return@withContext null
                paletteCache.get(audioUri)?.let { return@withContext it }
                val bytes = extractEmbeddedPicture(context, audioUri) ?: return@withContext null
                val options = BitmapFactory.Options().apply {
                    inSampleSize = 4
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val bitmap: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    ?: return@withContext null
                val palette = Palette.from(bitmap).generate()
                bitmap.recycle()

                val primaryArgb = palette.getVibrantColor(
                    palette.getLightVibrantColor(palette.getDominantColor(0))
                )
                if (primaryArgb == 0) return@withContext null

                val secondaryArgb = palette.getLightVibrantColor(
                    palette.getMutedColor(primaryArgb)
                )
                val tertiaryArgb = palette.getDarkVibrantColor(
                    palette.getLightMutedColor(secondaryArgb)
                )
                val darkMutedArgb = palette.getDarkMutedColor(
                    palette.getDominantColor(0xFF101524.toInt())
                )
                val lightMutedArgb = palette.getLightMutedColor(0xFFF0F4FA.toInt())

                val result = AlbumThemePalette(
                    primary = Color(primaryArgb),
                    secondary = Color(secondaryArgb),
                    tertiary = Color(tertiaryArgb),
                    darkMuted = Color(darkMutedArgb),
                    lightMuted = Color(lightMutedArgb)
                )
                paletteCache.put(audioUri, result)
                accentCache.put(audioUri, primaryArgb)
                result
            }

        fun clearAccentCache() {
            accentCache.evictAll()
            paletteCache.evictAll()
        }

        /**
         * Invalida la caché de portada en RAM y disco para una pista editada.
         */
        @OptIn(ExperimentalCoilApi::class)
        fun invalidateSongCache(context: Context, audioUri: String) {
            accentCache.remove(audioUri)
            paletteCache.remove(audioUri)
            val loader = Coil.imageLoader(context)
            val req = AudioArtRequest(audioUri)
            val keyStr = req.toString()
            loader.memoryCache?.remove(MemoryCache.Key(keyStr))
            loader.memoryCache?.clear()
            loader.diskCache?.remove(keyStr)
        }

        @OptIn(ExperimentalCoilApi::class)
        fun clearAllArtworkCache(context: Context) {
            accentCache.evictAll()
            paletteCache.evictAll()
            val loader = Coil.imageLoader(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }

        fun getDiskCacheSizeBytes(context: Context): Long {
            val dir = context.cacheDir.resolve("zephyr_art_cache")
            if (!dir.exists()) return 0L
            return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }
}
