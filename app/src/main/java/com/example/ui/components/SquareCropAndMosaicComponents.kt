package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.coil.AlbumThemePalette
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.AudioArtRequest
import com.example.data.coil.AudioArtworkFetcher
import com.example.model.AnimationLevel
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.model.AppIcon
import com.example.model.Song
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Portada adaptable para Álbumes, Playlists (imagen propia o mosaico 2×2 automático), Artistas, Géneros y Carpetas.
 * Si no existe portada embebida ni personalizada, muestra un placeholder con degradado e ícono.
 */
@Composable
fun DetailArtworkHero(
    artworkUris: List<String>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    customCoverFilePath: String? = null,
    cornerRadius: Dp = 24.dp,
    targetDecodePx: Int = 640,
    fallbackIcon: AppIcon = AppIcon.ALBUM,
    seed: String = contentDescription.orEmpty()
) {
    val context = LocalContext.current
    val animLevel = LocalAnimationLevel.current
    val useCrossfade = animLevel != AnimationLevel.OFF
    val shape = RoundedCornerShape(cornerRadius)

    val customFile = remember(customCoverFilePath) {
        customCoverFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
    }
    val distinctUris = remember(artworkUris) {
        artworkUris.filter { it.isNotBlank() }.distinct().take(4)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            customFile != null -> {
                var loadFailed by remember(customFile.absolutePath) { mutableStateOf(false) }
                if (!loadFailed) {
                    val req = remember(context, customFile.absolutePath, targetDecodePx, useCrossfade) {
                        ImageRequest.Builder(context)
                            .data(customFile)
                            .size(targetDecodePx)
                            .crossfade(useCrossfade)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = contentDescription,
                        onError = { loadFailed = true },
                        onSuccess = { loadFailed = false },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    GradientArtworkPlaceholder(
                        icon = fallbackIcon,
                        contentDescription = contentDescription,
                        seed = seed,
                        cornerRadius = cornerRadius
                    )
                }
            }

            distinctUris.size >= 4 -> {
                val cellPx = (targetDecodePx / 2).coerceIn(160, 420)
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        MosaicCell(
                            audioUri = distinctUris[0],
                            decodePx = cellPx,
                            useCrossfade = useCrossfade,
                            fallbackIcon = fallbackIcon,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        MosaicCell(
                            audioUri = distinctUris[1],
                            decodePx = cellPx,
                            useCrossfade = useCrossfade,
                            fallbackIcon = fallbackIcon,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        MosaicCell(
                            audioUri = distinctUris[2],
                            decodePx = cellPx,
                            useCrossfade = useCrossfade,
                            fallbackIcon = fallbackIcon,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        MosaicCell(
                            audioUri = distinctUris[3],
                            decodePx = cellPx,
                            useCrossfade = useCrossfade,
                            fallbackIcon = fallbackIcon,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }

            distinctUris.isNotEmpty() -> {
                val singleUri = distinctUris.first()
                val cacheGen by ArtworkCacheEngine.cacheGeneration.collectAsStateWithLifecycle()
                var loadFailed by remember(singleUri, cacheGen) { mutableStateOf(false) }
                if (!loadFailed) {
                    val loader = remember(context, cacheGen) { Coil.imageLoader(context) }
                    val prepared = remember(context, singleUri, targetDecodePx, useCrossfade, cacheGen, loader) {
                        prepareAudioArtRequest(
                            context = context,
                            audioUri = singleUri,
                            requestedPx = targetDecodePx,
                            allowCrossfadeOnMiss = useCrossfade,
                            imageLoader = loader
                        )
                    }
                    AsyncImage(
                        model = prepared.request,
                        imageLoader = loader,
                        contentDescription = contentDescription,
                        onError = { loadFailed = true },
                        onSuccess = { loadFailed = false },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    GradientArtworkPlaceholder(
                        icon = fallbackIcon,
                        contentDescription = contentDescription,
                        seed = seed.ifBlank { singleUri },
                        cornerRadius = cornerRadius
                    )
                }
            }

            else -> {
                GradientArtworkPlaceholder(
                    icon = fallbackIcon,
                    contentDescription = contentDescription,
                    seed = seed,
                    cornerRadius = cornerRadius
                )
            }
        }
    }
}

@Composable
private fun MosaicCell(
    audioUri: String,
    decodePx: Int,
    useCrossfade: Boolean,
    fallbackIcon: AppIcon,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cacheGen by ArtworkCacheEngine.cacheGeneration.collectAsStateWithLifecycle()
    var loadFailed by remember(audioUri, cacheGen) { mutableStateOf(false) }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        if (!loadFailed) {
            val loader = remember(context, cacheGen) { Coil.imageLoader(context) }
            val prepared = remember(context, audioUri, decodePx, useCrossfade, cacheGen, loader) {
                prepareAudioArtRequest(
                    context = context,
                    audioUri = audioUri,
                    requestedPx = decodePx,
                    allowCrossfadeOnMiss = useCrossfade,
                    imageLoader = loader
                )
            }
            AsyncImage(
                model = prepared.request,
                imageLoader = loader,
                contentDescription = null,
                onError = { loadFailed = true },
                onSuccess = { loadFailed = false },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            ProceduralCover(
                seed = audioUri,
                categoryIcon = fallbackIcon,
                contentDescription = null,
                cornerRadius = 0.dp,
                showInitial = false,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun GradientArtworkPlaceholder(
    icon: AppIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    seed: String = contentDescription.orEmpty(),
    cornerRadius: Dp = 18.dp
) {
    ProceduralCover(
        seed = seed,
        categoryIcon = icon,
        contentDescription = contentDescription,
        cornerRadius = cornerRadius,
        modifier = modifier.fillMaxSize()
    )
}

/**
 * Miniatura compacta para tarjetas de Playlists (imagen personalizada, mosaico 2×2 o placeholder procedural).
 */
@Composable
fun PlaylistCardThumbnail(
    customCoverFilePath: String?,
    artworkUris: List<String>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    fallbackIcon: AppIcon = AppIcon.ALBUM,
    seed: String = contentDescription.orEmpty()
) {
    DetailArtworkHero(
        artworkUris = artworkUris,
        contentDescription = contentDescription,
        customCoverFilePath = customCoverFilePath,
        cornerRadius = 12.dp,
        targetDecodePx = 220,
        fallbackIcon = fallbackIcon,
        seed = seed,
        modifier = modifier.size(size)
    )
}

/**
 * Extrae paleta de color para degradado de fondo desde archivo local personalizado o URI de audio.
 */
suspend fun extractDetailPalette(
    context: Context,
    customCoverPath: String?,
    fallbackAudioUri: String?
): AlbumThemePalette? = withContext(Dispatchers.IO) {
    if (!customCoverPath.isNullOrBlank()) {
        val file = File(customCoverPath)
        if (file.exists() && file.length() > 0L) {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 4
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
            if (bmp != null) {
                val palette = androidx.palette.graphics.Palette.from(bmp).generate()
                bmp.recycle()
                val primaryArgb = palette.getVibrantColor(
                    palette.getLightVibrantColor(palette.getDominantColor(0))
                )
                if (primaryArgb != 0) {
                    val secondaryArgb = palette.getLightVibrantColor(palette.getMutedColor(primaryArgb))
                    val tertiaryArgb = palette.getDarkVibrantColor(palette.getLightMutedColor(secondaryArgb))
                    val darkMutedArgb = palette.getDarkMutedColor(palette.getDominantColor(0xFF101524.toInt()))
                    val lightMutedArgb = palette.getLightMutedColor(0xFFF0F4FA.toInt())
                    return@withContext AlbumThemePalette(
                        primary = Color(primaryArgb),
                        secondary = Color(secondaryArgb),
                        tertiary = Color(tertiaryArgb),
                        darkMuted = Color(darkMutedArgb),
                        lightMuted = Color(lightMutedArgb)
                    )
                }
            }
        }
    }
    AudioArtworkFetcher.extractAlbumPalette(context, fallbackAudioUri)
}

/**
 * Recortador cuadrado interactivo (pan + zoom 1:1) sin requerir permisos de almacenamiento
 * sobre la imagen seleccionada desde Android Photo Picker.
 */
@Composable
fun SquareImageCropDialog(
    imageUri: Uri,
    onDismiss: () -> Unit,
    onCropped: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    var loadedBitmap by remember(imageUri) { mutableStateOf<Bitmap?>(null) }
    var loadError by remember(imageUri) { mutableStateOf(false) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var cropBoxSidePx by remember { mutableFloatStateOf(600f) }

    LaunchedEffect(imageUri) {
        val decoded = withContext(Dispatchers.IO) {
            decodeSampledBitmapWithExif(context, imageUri, maxDimensionPx = 1440)
        }
        if (decoded != null) {
            loadedBitmap = decoded
            loadError = false
        } else {
            loadError = true
        }
    }

    fun clampPan(rawX: Float, rawY: Float, currentZoom: Float, bmp: Bitmap): Pair<Float, Float> {
        val side = cropBoxSidePx.coerceAtLeast(1f)
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val baseScale = max(side / bw, side / bh)
        val effectiveScale = baseScale * currentZoom
        val maxX = ((bw * effectiveScale - side) / 2f).coerceAtLeast(0f)
        val maxY = ((bh * effectiveScale - side) / 2f).coerceAtLeast(0f)
        return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppVectorIcon(AppIcon.CROP, contentDescription = null) },
        title = { Text("Recortar portada (1:1)") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                when {
                    loadError -> {
                        Text(
                            text = "No se pudo cargar la imagen seleccionada.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    loadedBitmap == null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            ThinkingOrb(
                                state = OrbState.SHAPING,
                                size = 40.dp,
                                label = "Cargando imagen...",
                                active = true
                            )
                        }
                    }
                    else -> {
                        val bmp = loadedBitmap!!
                        val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
                        val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)

                        Text(
                            text = "Arrastra o pellizca para ajustar el encuadre cuadrado.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                                .onSizeChanged { sz ->
                                    if (sz.width > 0) cropBoxSidePx = sz.width.toFloat()
                                }
                                .pointerInput(bmp) {
                                    detectTransformGestures { _, pan, gestureZoom, _ ->
                                        val nextZoom = (zoom * gestureZoom).coerceIn(1f, 3.5f)
                                        val (clampedX, clampedY) = clampPan(
                                            panX + pan.x,
                                            panY + pan.y,
                                            nextZoom,
                                            bmp
                                        )
                                        zoom = nextZoom
                                        panX = clampedX
                                        panY = clampedY
                                    }
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val side = size.minDimension
                                val bw = imageBitmap.width.toFloat().coerceAtLeast(1f)
                                val bh = imageBitmap.height.toFloat().coerceAtLeast(1f)
                                val baseScale = max(side / bw, side / bh)
                                val effectiveScale = baseScale * zoom
                                val tx = side / 2f + panX - (bw * effectiveScale) / 2f
                                val ty = side / 2f + panY - (bh * effectiveScale) / 2f

                                drawIntoCanvas { canvas ->
                                    val m = Matrix().apply {
                                        postScale(effectiveScale, effectiveScale)
                                        postTranslate(tx, ty)
                                    }
                                    canvas.nativeCanvas.drawBitmap(bmp, m, paint)
                                }

                                // Cuadrícula regla de tercios
                                val third = side / 3f
                                val twoThird = third * 2f
                                drawLine(gridColor, Offset(third, 0f), Offset(third, side), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(twoThird, 0f), Offset(twoThird, side), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(0f, third), Offset(side, third), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(0f, twoThird), Offset(side, twoThird), strokeWidth = 1.5f)
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Zoom", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = zoom,
                                onValueChange = { z ->
                                    val nextZ = z.coerceIn(1f, 3.5f)
                                    val (cx, cy) = clampPan(panX, panY, nextZ, bmp)
                                    zoom = nextZ
                                    panX = cx
                                    panY = cy
                                },
                                valueRange = 1f..3.5f,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = String.format(Locale.US, "%.1fx", zoom),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = loadedBitmap != null,
                onClick = {
                    val bmp = loadedBitmap ?: return@Button
                    val cropped = renderSquareCropBitmap(
                        source = bmp,
                        cropBoxSidePx = cropBoxSidePx,
                        zoom = zoom,
                        panX = panX,
                        panY = panY,
                        outputSidePx = 720
                    )
                    onCropped(cropped)
                },
                modifier = Modifier.testTag("crop_confirm_button")
            ) {
                Text("Guardar portada")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

private fun renderSquareCropBitmap(
    source: Bitmap,
    cropBoxSidePx: Float,
    zoom: Float,
    panX: Float,
    panY: Float,
    outputSidePx: Int = 720
): Bitmap {
    val safeBoxSide = cropBoxSidePx.coerceAtLeast(1f)
    val bw = source.width.toFloat().coerceAtLeast(1f)
    val bh = source.height.toFloat().coerceAtLeast(1f)
    val baseScale = max(safeBoxSide / bw, safeBoxSide / bh)
    val ratio = outputSidePx.toFloat() / safeBoxSide
    val s = baseScale * zoom * ratio
    val tx = outputSidePx / 2f + panX * ratio - (bw * s) / 2f
    val ty = outputSidePx / 2f + panY * ratio - (bh * s) / 2f

    val out = Bitmap.createBitmap(outputSidePx, outputSidePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val matrix = Matrix().apply {
        postScale(s, s)
        postTranslate(tx, ty)
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(source, matrix, paint)
    return out
}

private fun decodeSampledBitmapWithExif(
    context: Context,
    uri: Uri,
    maxDimensionPx: Int
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    val maxSide = max(bounds.outWidth, bounds.outHeight)
    var sample = 1
    if (maxSide > maxDimensionPx) {
        while (maxSide / (sample * 2) >= maxDimensionPx) {
            sample *= 2
        }
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, opts)
    } ?: return null

    val rotationDeg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
    } else 0f

    if (rotationDeg == 0f) return rawBitmap
    val rotated = runCatching {
        val m = Matrix().apply { postRotate(rotationDeg) }
        Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, m, true)
    }.getOrNull() ?: return rawBitmap
    if (rotated !== rawBitmap) rawBitmap.recycle()
    return rotated
}

/**
 * Diálogo para editar el nombre y descripción de una playlist local.
 */
@Composable
fun PlaylistEditDialog(
    initialName: String,
    initialDescription: String,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppVectorIcon(AppIcon.EDIT, contentDescription = null) },
        title = { Text("Editar playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre de la playlist") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_edit_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descripción (opcional)") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_edit_description_input")
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = { onSave(name.trim(), description.trim()) },
                modifier = Modifier.testTag("playlist_edit_save_button")
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

/**
 * Diálogo informativo con estadísticas técnicas locales de un álbum, playlist, artista, género o carpeta.
 */
@Composable
fun MediaCollectionInfoDialog(
    title: String,
    subtitle: String,
    songs: List<Song>,
    extraNotes: String? = null,
    onDismiss: () -> Unit
) {
    val totalSizeMb = remember(songs) {
        val bytes = songs.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
    val formatsSummary = remember(songs) {
        songs.groupBy { it.format.uppercase().ifBlank { "AUDIO" } }
            .entries
            .sortedByDescending { it.value.size }
            .joinToString(" • ") { "${it.key} (${it.value.size})" }
            .ifBlank { "Sin pistas" }
    }
    val sampleRates = remember(songs) {
        songs.map { it.sampleRate }.filter { it > 0 }.distinct().sortedDescending()
            .joinToString(", ") { sr ->
                val khz = sr / 1000.0
                if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
            }.ifBlank { "N/D" }
    }
    val bitDepths = remember(songs) {
        songs.map { it.bitDepth }.filter { it > 0 }.distinct().sortedDescending()
            .joinToString(", ") { "$it-bit" }
            .ifBlank { "N/D" }
    }
    val genres = remember(songs) {
        songs.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct()
            .joinToString(", ")
            .ifBlank { "Sin género" }
    }
    val folders = remember(songs) {
        songs.map { it.folderPath }.filter { it.isNotBlank() }.distinct()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppVectorIcon(AppIcon.INFO, contentDescription = null) },
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                if (!extraNotes.isNullOrBlank()) {
                    Text(extraNotes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                InfoDetailLine("Pistas", "${songs.size}")
                InfoDetailLine("Tamaño total", totalSizeMb)
                InfoDetailLine("Formatos", formatsSummary)
                InfoDetailLine("Frecuencias", sampleRates)
                InfoDetailLine("Profundidad", bitDepths)
                InfoDetailLine("Géneros", genres)
                if (folders.isNotEmpty()) {
                    InfoDetailLine(
                        "Ubicación",
                        folders.take(3).joinToString("\n") +
                            if (folders.size > 3) "\n(+${folders.size - 3} carpetas más)" else ""
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}

@Composable
private fun InfoDetailLine(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}
