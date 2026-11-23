package com.example.data.coil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer

/**
 * Solicitud tipada para que Coil extraiga y cachee portadas embebidas en archivos de audio.
 */
data class AudioArtRequest(val audioUri: String)

/**
 * Fetcher personalizado de Coil para leer carátulas embebidas sin bloquear la UI
 * aprovechando la caché en memoria y disco de Coil (clave para +10,000 canciones).
 */
class AudioArtworkFetcher(
    private val context: Context,
    private val data: AudioArtRequest
) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val bytes = extractEmbeddedPicture(context, data.audioUri) ?: return@withContext null
        val buffer = Buffer().write(bytes)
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
            imageLoader: ImageLoader
        ): Fetcher = AudioArtworkFetcher(context, data)
    }

    companion object {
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

        /**
         * Extrae un color de acento vibrante/dominante de la portada del álbum actual con Palette.
         */
        suspend fun extractAccentColor(context: Context, audioUri: String?): Color? =
            withContext(Dispatchers.IO) {
                if (audioUri.isNullOrBlank()) return@withContext null
                val bytes = extractEmbeddedPicture(context, audioUri) ?: return@withContext null
                val options = BitmapFactory.Options().apply { inSampleSize = 4 }
                val bitmap: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    ?: return@withContext null
                val palette = Palette.from(bitmap).generate()
                bitmap.recycle()
                val argb = palette.getVibrantColor(
                    palette.getLightVibrantColor(
                        palette.getDominantColor(0)
                    )
                )
                if (argb != 0) Color(argb) else null
            }
    }
}
