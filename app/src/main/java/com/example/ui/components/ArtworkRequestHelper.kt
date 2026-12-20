package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil.Coil
import coil.ImageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.AudioArtRequest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/**
 * Resultado de preparar una [ImageRequest] para una portada embebida con clave estable y bucket normalizado.
 */
data class PreparedAudioArtRequest(
    val request: ImageRequest,
    val cacheKey: String,
    val bucketPx: Int,
    val inMemoryCache: Boolean
)

/**
 * Construye una [ImageRequest] con bucket estándar (128..900 px), claves explícitas de RAM/disco
 * y crossfade desactivado cuando la portada ya está en memoria para eliminar parpadeos.
 */
fun prepareAudioArtRequest(
    context: Context,
    audioUri: String,
    requestedPx: Int,
    allowCrossfadeOnMiss: Boolean,
    imageLoader: ImageLoader = Coil.imageLoader(context)
): PreparedAudioArtRequest {
    val bucketPx = ArtworkCacheEngine.normalizeBucketPx(requestedPx)
    val signature = ArtworkCacheEngine.resolveSignatureFastForUi(audioUri)
    val cacheKey = ArtworkCacheEngine.buildCacheKey(audioUri, bucketPx, signature)
    val inMemory = imageLoader.memoryCache?.get(MemoryCache.Key(cacheKey)) != null
    val request = ImageRequest.Builder(context)
        .data(AudioArtRequest(audioUri))
        .size(bucketPx)
        .memoryCacheKey(cacheKey)
        .diskCacheKey(cacheKey)
        .crossfade(if (allowCrossfadeOnMiss && !inMemory) 140 else 0)
        .build()
    return PreparedAudioArtRequest(
        request = request,
        cacheKey = cacheKey,
        bucketPx = bucketPx,
        inMemoryCache = inMemory
    )
}

/**
 * Precarga portadas cercanas (arriba y abajo del área visible) cuando el scroll de una lista se detiene.
 */
@Composable
fun ArtworkListIdlePreloader(
    listState: LazyListState,
    itemCount: Int,
    decodePx: Int,
    headerOffset: Int = 0,
    windowMargin: Int = 12,
    uriProvider: (Int) -> String?
) {
    val context = LocalContext.current
    val bucketPx = ArtworkCacheEngine.normalizeBucketPx(decodePx)
    LaunchedEffect(listState, itemCount, bucketPx, headerOffset) {
        if (itemCount <= 0) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                val info = listState.layoutInfo
                val visible = info.visibleItemsInfo
                if (visible.isEmpty()) return@collect
                val loader = Coil.imageLoader(context)
                val firstData = (visible.first().index - headerOffset - windowMargin).coerceAtLeast(0)
                val lastData = (visible.last().index - headerOffset + windowMargin).coerceAtMost(itemCount - 1)
                for (i in firstData..lastData) {
                    val uri = uriProvider(i) ?: continue
                    if (uri.isBlank()) continue
                    val sig = ArtworkCacheEngine.resolveSignatureFastForUi(uri)
                    val key = ArtworkCacheEngine.buildCacheKey(uri, bucketPx, sig)
                    if (loader.memoryCache?.get(MemoryCache.Key(key)) != null) continue
                    val req = ImageRequest.Builder(context)
                        .data(AudioArtRequest(uri))
                        .size(bucketPx)
                        .memoryCacheKey(key)
                        .diskCacheKey(key)
                        .crossfade(false)
                        .build()
                    loader.enqueue(req)
                }
            }
    }
}

/**
 * Precarga portadas cercanas (arriba y abajo del área visible) cuando el scroll de una cuadrícula se detiene.
 */
@Composable
fun ArtworkGridIdlePreloader(
    gridState: LazyGridState,
    itemCount: Int,
    decodePx: Int,
    windowMargin: Int = 12,
    uriProvider: (Int) -> String?
) {
    val context = LocalContext.current
    val bucketPx = ArtworkCacheEngine.normalizeBucketPx(decodePx)
    LaunchedEffect(gridState, itemCount, bucketPx) {
        if (itemCount <= 0) return@LaunchedEffect
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                val info = gridState.layoutInfo
                val visible = info.visibleItemsInfo
                if (visible.isEmpty()) return@collect
                val loader = Coil.imageLoader(context)
                val firstIdx = (visible.first().index - windowMargin).coerceAtLeast(0)
                val lastIdx = (visible.last().index + windowMargin).coerceAtMost(itemCount - 1)
                for (i in firstIdx..lastIdx) {
                    val uri = uriProvider(i) ?: continue
                    if (uri.isBlank()) continue
                    val sig = ArtworkCacheEngine.resolveSignatureFastForUi(uri)
                    val key = ArtworkCacheEngine.buildCacheKey(uri, bucketPx, sig)
                    if (loader.memoryCache?.get(MemoryCache.Key(key)) != null) continue
                    val req = ImageRequest.Builder(context)
                        .data(AudioArtRequest(uri))
                        .size(bucketPx)
                        .memoryCacheKey(key)
                        .diskCacheKey(key)
                        .crossfade(false)
                        .build()
                    loader.enqueue(req)
                }
            }
    }
}
