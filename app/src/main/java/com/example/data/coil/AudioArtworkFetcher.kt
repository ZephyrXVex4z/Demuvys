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
            return try {
                retriever.setDataSource(context, Uri.parse(audioUri))
                retriever.embeddedPicture
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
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
