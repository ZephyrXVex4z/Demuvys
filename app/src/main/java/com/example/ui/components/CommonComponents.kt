package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.Coil
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.ArtworkCacheMetrics
import com.example.data.coil.AudioArtRequest
import com.example.experience.CapabilityIds
import com.example.model.AlphaIndexMode
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.EffectsLevel
import com.example.model.OnlineRatingRecord
import com.example.model.OnlineRatingSettings
import com.example.model.PlaybackUiState
import com.example.model.Song
import com.example.model.SongSwipeAction
import kotlinx.coroutines.delay
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalRootHazeState
import com.example.ui.theme.LocalUserSettings
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.ZephyrMotion
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.shimmerBrush
import com.example.ui.theme.zephyrGlassSurface
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Formatea milisegundos a mm:ss o h:mm:ss.
 */
fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format("%d:%02d", mins, secs)
    }
}

/**
 * Carátula cacheada vía Coil con fallback procedural vectorial (sin imágenes raster predeterminadas).
 */
@Composable
fun SongArtwork(
    audioUri: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp? = null,
    targetDecodePx: Int? = null,
    seed: String = audioUri.orEmpty(),
    fallbackIcon: AppIcon = AppIcon.MUSIC_NOTE,
    isScrolling: Boolean = false
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val animLevel = LocalAnimationLevel.current
    val fxLevel = LocalEffectsLevel.current
    val cacheGen by ArtworkCacheEngine.cacheGeneration.collectAsStateWithLifecycle()
    val shape = MaterialTheme.shapes.medium
    val sizedMod = if (size != null) modifier.size(size) else modifier
    val decodePx = remember(size, targetDecodePx, density.density) {
        val raw = targetDecodePx ?: size?.let { with(density) { it.toPx().roundToInt() } } ?: 640
        ArtworkCacheEngine.normalizeBucketPx(raw)
    }
    val allowCrossfade = animLevel != AnimationLevel.OFF && fxLevel != EffectsLevel.OFF && !isScrolling

    Box(
        modifier = sizedMod
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (!audioUri.isNullOrBlank()) {
            val imageLoader = remember(context, cacheGen) { Coil.imageLoader(context) }
            val prepared = remember(context, audioUri, decodePx, cacheGen, imageLoader) {
                prepareAudioArtRequest(
                    context = context,
                    audioUri = audioUri,
                    requestedPx = decodePx,
                    allowCrossfadeOnMiss = allowCrossfade,
                    imageLoader = imageLoader
                )
            }
            LaunchedEffect(prepared.cacheKey) {
                if (prepared.inMemoryCache) {
                    ArtworkCacheMetrics.recordMemoryHit()
                } else {
                    ArtworkCacheMetrics.recordMemoryMiss()
                }
            }
            val painter = rememberAsyncImagePainter(
                model = prepared.request,
                imageLoader = imageLoader,
                contentScale = ContentScale.Crop
            )
            val painterState = painter.state
            val isError = painterState is AsyncImagePainter.State.Error
            val isLoadingState = painterState is AsyncImagePainter.State.Loading && !prepared.inMemoryCache

            var showDelayedPlaceholder by remember(prepared.cacheKey, prepared.inMemoryCache) {
                mutableStateOf(false)
            }
            LaunchedEffect(isLoadingState, prepared.cacheKey) {
                if (isLoadingState) {
                    delay(100L)
                    showDelayedPlaceholder = true
                } else {
                    showDelayedPlaceholder = false
                }
            }

            if (isError) {
                ProceduralCover(
                    seed = seed,
                    categoryIcon = fallbackIcon,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                androidx.compose.foundation.Image(
                    painter = painter,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (showDelayedPlaceholder && isLoadingState && fxLevel != EffectsLevel.OFF) {
                    ProceduralCover(
                        seed = seed,
                        categoryIcon = fallbackIcon,
                        contentDescription = null,
                        showInitial = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(shimmerBrush(enabled = fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED))
                    )
                }
            }
        } else {
            ProceduralCover(
                seed = seed,
                categoryIcon = fallbackIcon,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Insignia compacta con formato de audio y calidad Hi-Res.
 */
@Composable
fun AudioQualityBadge(
    text: String,
    isHiRes: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (isHiRes) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = if (isHiRes) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = bg,
        shape = MaterialTheme.shapes.extraSmall,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Fila reutilizable de canción con soporte de densidad configurable, Sencillos, Favoritos,
 * edición de metadatos, selección múltiple y menú contextual.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongListRow(
    song: Song,
    isPlayingNow: Boolean,
    onClick: () -> Unit,
    onToggleSingle: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onEditMetadata: (() -> Unit)? = null,
    onHideFromApp: (() -> Unit)? = null,
    onDeleteFile: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    songRating: Float = 0f,
    onRateSong: (() -> Unit)? = null,
    communityRating: Float? = null
) {
    val settings = LocalUserSettings.current
    val caps = LocalCapabilities.current
    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canSingles = caps.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
    val canEditMeta = caps.isEnabled(CapabilityIds.METADATA_EDITOR)
    val canRatings = caps.isEnabled(CapabilityIds.RATINGS_CORE)
    var menuExpanded by remember { mutableStateOf(false) }
    var showFallbackTechInfo by remember { mutableStateOf(false) }

    val rowPaddingV = if (canFullCustom) settings.uiDensity.verticalPaddingDp.dp else 10.dp
    val coverDp = if (canFullCustom) settings.coverSize.listDp.dp else 54.dp

    val swipeLeftAction = if (selectionMode || !canFullCustom) SongSwipeAction.NONE else settings.personalization.songSwipeLeftAction
    val swipeRightAction = if (selectionMode || !canFullCustom) SongSwipeAction.NONE else settings.personalization.songSwipeRightAction
    val density = LocalDensity.current
    val animLevel = LocalAnimationLevel.current
    val maxSwipePx = with(density) { 128.dp.toPx() }
    val triggerThresholdPx = with(density) { 78.dp.toPx() }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = dragOffsetX,
        animationSpec = if (animLevel == AnimationLevel.OFF) {
            snap()
        } else {
            spring(stiffness = 550f, dampingRatio = 0.85f)
        },
        label = "song_row_swipe"
    )

    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        isPlayingNow -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surface
    }

    val swipeGestureMod = if (swipeLeftAction == SongSwipeAction.NONE && swipeRightAction == SongSwipeAction.NONE) {
        Modifier
    } else {
        Modifier.pointerInput(swipeLeftAction, swipeRightAction, song.id) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    val triggered = when {
                        dragOffsetX >= triggerThresholdPx && swipeRightAction != SongSwipeAction.NONE -> swipeRightAction
                        dragOffsetX <= -triggerThresholdPx && swipeLeftAction != SongSwipeAction.NONE -> swipeLeftAction
                        else -> null
                    }
                    dragOffsetX = 0f
                    when (triggered) {
                        SongSwipeAction.FAVORITE -> onToggleFavorite()
                        SongSwipeAction.PLAY_NEXT -> onPlayNext()
                        SongSwipeAction.ADD_TO_QUEUE -> onAddToQueue()
                        SongSwipeAction.ADD_TO_PLAYLIST -> onAddToPlaylist()
                        SongSwipeAction.TOGGLE_SINGLE -> onToggleSingle()
                        SongSwipeAction.NONE, null -> Unit
                    }
                },
                onDragCancel = { dragOffsetX = 0f },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    val minBound = if (swipeLeftAction != SongSwipeAction.NONE) -maxSwipePx else 0f
                    val maxBound = if (swipeRightAction != SongSwipeAction.NONE) maxSwipePx else 0f
                    dragOffsetX = (dragOffsetX + dragAmount).coerceIn(minBound, maxBound)
                }
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
    ) {
        if (abs(animatedOffsetX) > 6f) {
            val activeAction = if (animatedOffsetX > 0f) swipeRightAction else swipeLeftAction
            val alignRight = animatedOffsetX < 0f
            val bgTint = if (animatedOffsetX > 0f) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            }
            val fgTint = if (animatedOffsetX > 0f) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(bgTint)
                    .padding(horizontal = 18.dp),
                contentAlignment = if (alignRight) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppVectorIcon(
                        icon = swipeActionIcon(activeAction, song),
                        contentDescription = activeAction.label,
                        tint = fgTint,
                        size = 20.dp
                    )
                    Text(
                        text = activeAction.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = fgTint
                    )
                }
            }
        }

        Surface(
            color = containerColor,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
                .then(swipeGestureMod)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
                .padding(horizontal = 12.dp, vertical = rowPaddingV)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
            if (selectionMode) {
                AppVectorIcon(
                    icon = if (isSelected) AppIcon.CHECK_CIRCLE else AppIcon.RADIO_UNCHECKED,
                    contentDescription = if (isSelected) "Seleccionada" else "Sin seleccionar",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 22.dp,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }

            SongArtwork(
                audioUri = song.uri,
                contentDescription = "Portada de ${song.title}",
                size = coverDp,
                seed = "${song.album}|${song.artist}|${song.title}"
            )

            Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isPlayingNow) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                !song.isPlayable -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
                                isPlayingNow -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (canSingles && song.isSingle) {
                            Spacer(modifier = Modifier.width(6.dp))
                            AudioQualityBadge(text = "SENCILLO", isHiRes = true)
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (canSingles && song.isSingle) song.displayArtist() else "${song.displayArtist()} • ${song.album}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (song.isPlayable) 1f else 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!song.isPlayable) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "No soportado",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        } else if (canTechInfo && settings.showQualityBadges) {
                            val info = song.formatInfo()
                            val badgeRate = if (info.sampleRateHz > 0) " ${info.sampleRateHz / 1000}kHz" else ""
                            AudioQualityBadge(
                                text = "${info.format}$badgeRate",
                                isHiRes = info.isHiRes
                            )
                        }
                        Text(
                            text = formatDurationMs(song.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (song.playCount > 0) {
                            Text(
                                text = "• ${song.playCount} rep.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (canRatings) {
                            SongRatingBadge(
                                rating = songRating,
                                displayMode = settings.ratingSettings.rowDisplayMode
                            )
                        }
                        if (caps.isEnabled(CapabilityIds.RATINGS_ONLINE) && communityRating != null && communityRating > 0f) {
                            OnlineCommunityBadge(rating = communityRating)
                        }
                    }
                }

            if (!selectionMode) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(48.dp)
                ) {
                    AppVectorIcon(
                        icon = if (song.isFavorite) AppIcon.FAVORITE else AppIcon.FAVORITE_BORDER,
                        contentDescription = "Favorito",
                        tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 20.dp
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.MORE_VERT,
                            contentDescription = "Opciones de ${song.title}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Reproducir siguiente") },
                            leadingIcon = { AppVectorIcon(AppIcon.QUEUE, null, size = 20.dp) },
                            onClick = {
                                menuExpanded = false
                                onPlayNext()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Añadir a la cola") },
                            leadingIcon = { AppVectorIcon(AppIcon.MUSIC_NOTE, null, size = 20.dp) },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Añadir a playlist") },
                            leadingIcon = { AppVectorIcon(AppIcon.PLAYLIST_ADD, null, size = 20.dp) },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                        if (canRatings && onRateSong != null) {
                            DropdownMenuItem(
                                text = { Text("Calificar...") },
                                leadingIcon = { AppVectorIcon(AppIcon.STAR, null, size = 20.dp) },
                                onClick = {
                                    menuExpanded = false
                                    onRateSong()
                                }
                            )
                        }
                        if (canSingles) {
                            DropdownMenuItem(
                                text = {
                                    Text(if (song.isSingle) "Quitar marca de Sencillo" else "Marcar como Sencillo")
                                },
                                leadingIcon = { AppVectorIcon(AppIcon.ALBUM, null, size = 20.dp) },
                                onClick = {
                                    menuExpanded = false
                                    onToggleSingle()
                                }
                            )
                        }
                        if (canEditMeta && onEditMetadata != null) {
                            DropdownMenuItem(
                                text = { Text("Editar metadatos") },
                                leadingIcon = { AppVectorIcon(AppIcon.EDIT, null, size = 20.dp) },
                                onClick = {
                                    menuExpanded = false
                                    onEditMetadata()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Información") },
                            leadingIcon = { AppVectorIcon(AppIcon.INFO, null, size = 20.dp) },
                            onClick = {
                                menuExpanded = false
                                if (onShowInfo != null) {
                                    onShowInfo()
                                } else {
                                    showFallbackTechInfo = true
                                }
                            }
                        )
                        if (onHideFromApp != null || onDeleteFile != null) {
                            HorizontalDivider()
                            if (onHideFromApp != null) {
                                DropdownMenuItem(
                                    text = { Text("Quitar de la app") },
                                    leadingIcon = { AppVectorIcon(AppIcon.VISIBILITY_OFF, null, size = 20.dp) },
                                    onClick = {
                                        menuExpanded = false
                                        onHideFromApp()
                                    }
                                )
                            }
                            if (onDeleteFile != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "Eliminar archivo",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        AppVectorIcon(
                                            AppIcon.DELETE,
                                            null,
                                            tint = MaterialTheme.colorScheme.error,
                                            size = 20.dp
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onDeleteFile()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showFallbackTechInfo) {
        SongTechnicalInfoDialog(
            song = song,
            onDismiss = { showFallbackTechInfo = false }
        )
    }
}

/**
 * Diálogo de información técnica detallada del archivo de audio (contenedor, códec,
 * frecuencia, bits, bitrate y compatibilidad de reproducción).
 */
@Composable
fun SongTechnicalInfoDialog(
    song: Song,
    activeDecoderName: String? = null,
    userRating: Float = 0f,
    allowHalfStars: Boolean = false,
    onlineRating: OnlineRatingRecord? = null,
    onlineSettings: OnlineRatingSettings = OnlineRatingSettings(),
    isOnlineLoading: Boolean = false,
    onRateSong: ((Float) -> Unit)? = null,
    onRefreshOnlineRating: (() -> Unit)? = null,
    onOpenManualMatch: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val containerLabel = song.containerFormat.ifBlank { song.format.uppercase() }
    val codecLabel = song.codecName.ifBlank { song.format.uppercase() }
    val srLabel = when {
        song.sampleRate >= 1000 -> {
            val khz = song.sampleRate / 1000.0
            if (khz % 1.0 == 0.0) "${khz.toInt()} kHz (${song.sampleRate} Hz)"
            else "${String.format("%.1f", khz)} kHz (${song.sampleRate} Hz)"
        }
        song.sampleRate > 0 -> "${song.sampleRate} Hz"
        else -> "No especificado"
    }
    val bitsLabel = when {
        song.format.uppercase() in setOf("DSD", "DSF", "DFF") -> "1-bit DSD"
        song.bitDepth == 32 -> "32-bit Float / Int"
        song.bitDepth > 0 -> "${song.bitDepth}-bit"
        else -> "Con pérdida (variable)"
    }
    val sizeMb = song.sizeBytes / (1024.0 * 1024.0)
    val sizeLabel = if (song.sizeBytes > 0L) String.format("%.2f MB", sizeMb) else "Desconocido"
    val showRatingsBlock = onRefreshOnlineRating != null || onlineRating != null || userRating > 0f || onRateSong != null
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showTextDiagDialog by remember { mutableStateOf(false) }
    var diagItems by remember(song.uri) { mutableStateOf<List<com.example.model.TagFieldDiagnostic>?>(null) }

    LaunchedEffect(showTextDiagDialog, song.uri) {
        if (showTextDiagDialog && diagItems == null) {
            diagItems = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.example.data.scanner.AudioHeaderParser.inspectTagDiagnostics(
                    context = context,
                    uri = android.net.Uri.parse(song.uri),
                    fileName = song.fileName
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = if (song.isPlayable) AppIcon.AUDIO_FILE else AppIcon.WARNING,
                contentDescription = null,
                tint = if (song.isPlayable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = "Información de pista",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${song.displayArtist()} • ${song.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                TechInfoLine("Archivo", song.fileName)
                TechInfoLine("Contenedor", containerLabel)
                TechInfoLine("Códec", codecLabel)
                TechInfoLine("Profundidad", bitsLabel)
                TechInfoLine("Frecuencia", srLabel)
                TechInfoLine("Bitrate", if (song.bitrateKbps > 0) "${song.bitrateKbps} kbps" else "No disponible")
                TechInfoLine("Canales", "${song.channels} ch")
                TechInfoLine("Duración", formatDurationMs(song.durationMs))
                TechInfoLine("Tamaño", sizeLabel)
                if (!activeDecoderName.isNullOrBlank()) {
                    TechInfoLine("Decodificador activo", activeDecoderName)
                }
                if (song.folderPath.isNotBlank()) {
                    TechInfoLine("Carpeta", song.folderPath)
                }
                if (!song.isPlayable) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = song.unsupportedReason ?: "Códec o contenedor no soportado para reproducción.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                if (!song.lastPlaybackError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Último fallo de ejecución registrado: ${song.lastPlaybackError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                if (showRatingsBlock) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OnlineRatingsSectionCard(
                        title = "Valoraciones de la canción",
                        userRating = userRating,
                        allowHalfStars = allowHalfStars,
                        onUserRatingChange = onRateSong,
                        record = onlineRating,
                        onlineSettings = onlineSettings,
                        isLoading = isOnlineLoading,
                        onRefresh = { onRefreshOnlineRating?.invoke() },
                        onOpenManualMatch = onOpenManualMatch
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { showTextDiagDialog = true },
                modifier = Modifier.testTag("song_text_diag_button")
            ) {
                Text("Diagnóstico de texto")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )

    if (showTextDiagDialog) {
        val loaded = diagItems
        val copyPayload = remember(loaded, song.fileName) {
            buildString {
                appendLine("Diagnóstico de texto • ${song.fileName}")
                loaded?.forEach { d ->
                    appendLine("[${d.sourceTag}] ${d.fieldLabel}")
                    appendLine("  Declarada: ${d.declaredEncoding} | Detectada: ${d.detectedEncoding}")
                    if (d.rawHex.isNotBlank()) appendLine("  Hex: ${d.rawHex}")
                    appendLine("  Valor: ${d.decodedValue}")
                }
            }.trim()
        }
        AlertDialog(
            onDismissRequest = { showTextDiagDialog = false },
            title = {
                Text(
                    text = "Diagnóstico de texto",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    when {
                        loaded == null -> {
                            Text(
                                text = "Leyendo bytes de etiquetas…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        loaded.isEmpty() -> {
                            Text(
                                text = "No se detectaron etiquetas de texto crudas en la cabecera o cola del archivo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> {
                            loaded.forEach { d ->
                                Surface(
                                    color = if (d.hasWarning) {
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.padding(8.dp)
                                    ) {
                                        Text(
                                            text = "[${d.sourceTag}] ${d.fieldLabel}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Declarada: ${d.declaredEncoding} • Detectada: ${d.detectedEncoding}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (d.rawHex.isNotBlank()) {
                                            Text(
                                                text = d.rawHex,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Text(
                                            text = d.decodedValue,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (copyPayload.isNotBlank()) {
                            clipboard.setText(AnnotatedString(copyPayload))
                        }
                    },
                    enabled = !loaded.isNullOrEmpty(),
                    modifier = Modifier.testTag("song_text_diag_copy_button")
                ) {
                    Text("Copiar")
                }
            },
            confirmButton = {
                TextButton(onClick = { showTextDiagDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }
}

@Composable
private fun TechInfoLine(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 10.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun swipeActionIcon(action: SongSwipeAction, song: Song): AppIcon = when (action) {
    SongSwipeAction.FAVORITE -> if (song.isFavorite) AppIcon.FAVORITE_BORDER else AppIcon.FAVORITE
    SongSwipeAction.PLAY_NEXT -> AppIcon.QUEUE
    SongSwipeAction.ADD_TO_QUEUE -> AppIcon.MUSIC_NOTE
    SongSwipeAction.ADD_TO_PLAYLIST -> AppIcon.PLAYLIST_ADD
    SongSwipeAction.TOGGLE_SINGLE -> AppIcon.ALBUM
    SongSwipeAction.NONE -> AppIcon.MUSIC_NOTE
}

/**
 * Mini reproductor persistente estilo Poweramp encima de la barra de navegación.
 * Aísla las actualizaciones de progreso en [MiniPlayerProgressLine] para mantener 60 fps.
 */
@Composable
fun PersistentMiniPlayer(
    playbackState: PlaybackUiState,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
    positionMsFlow: StateFlow<Long>? = null,
    artworkModifier: Modifier = Modifier,
    castButton: (@Composable () -> Unit)? = null
) {
    val song = playbackState.currentSong ?: return
    val canTechInfo = LocalCapabilities.current.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val animLevel = LocalAnimationLevel.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    val playCorner by animateDpAsState(
        targetValue = if (playbackState.isPlaying) 14.dp else 22.dp,
        animationSpec = ZephyrMotion.snappySpring(animLevel),
        label = "mini_play_morph"
    )

    val rootHazeState = LocalRootHazeState.current
    val glassPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val useGlass = glassPolicy.isGlassVisualEnabled && rootHazeState != null
    val miniShape = MaterialTheme.shapes.extraLarge
    val fallbackContainer = MaterialTheme.colorScheme.surfaceContainerHigh

    Surface(
        tonalElevation = if (useGlass) 0.dp else 8.dp,
        shadowElevation = if (useGlass) 0.dp else 8.dp,
        shape = miniShape,
        color = if (useGlass) Color.Transparent else fallbackContainer,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .then(
                if (useGlass) {
                    Modifier.zephyrGlassSurface(
                        hazeState = rootHazeState,
                        shape = miniShape,
                        surfaceType = ZephyrGlassSurfaceType.BAR,
                        tintColor = fallbackContainer,
                        fallbackColor = fallbackContainer,
                        borderWidth = 0.8.dp
                    )
                } else {
                    Modifier.border(
                        width = 0.8.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                        shape = miniShape
                    )
                }
            )
            .testTag("mini_player")
            .clickable(onClick = onOpenNowPlaying)
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                SongArtwork(
                    audioUri = song.uri,
                    contentDescription = "Portada actual",
                    size = 48.dp,
                    seed = "${song.album}|${song.artist}|${song.title}",
                    modifier = artworkModifier
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            playbackState.isCasting && !playbackState.castDeviceName.isNullOrBlank() ->
                                "${song.displayArtist()} • Cast: ${playbackState.castDeviceName}"
                            canTechInfo -> "${song.displayArtist()} • ${song.formatInfo().format}"
                            else -> song.displayArtist()
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (playbackState.isCasting) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                castButton?.invoke()
                IconButton(
                    onClick = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPrevious()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    AppVectorIcon(AppIcon.SKIP_PREVIOUS, contentDescription = "Anterior")
                }
                Surface(
                    shape = RoundedCornerShape(playCorner),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                ) {
                    IconButton(
                        onClick = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTogglePlayPause()
                        },
                        modifier = Modifier.testTag("mini_play_pause")
                    ) {
                        AppVectorIcon(
                            icon = if (playbackState.isPlaying) AppIcon.PAUSE else AppIcon.PLAY,
                            contentDescription = if (playbackState.isPlaying) "Pausar" else "Reproducir",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
                IconButton(
                    onClick = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNext()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    AppVectorIcon(AppIcon.SKIP_NEXT, contentDescription = "Siguiente")
                }
            }
            MiniPlayerProgressLine(
                durationMs = playbackState.durationMs,
                fallbackPositionMs = 0L,
                positionMsFlow = positionMsFlow
            )
        }
    }
}

@Composable
private fun MiniPlayerProgressLine(
    durationMs: Long,
    fallbackPositionMs: Long,
    positionMsFlow: StateFlow<Long>?
) {
    val livePos = if (positionMsFlow != null) {
        val collected by positionMsFlow.collectAsStateWithLifecycle()
        collected
    } else {
        fallbackPositionMs
    }
    val progress = if (durationMs > 0L) {
        (livePos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    )
}

/**
 * Scroll rápido alfabético vertical (A-Z / #) superpuesto en el borde derecho sin reservar espacio.
 * Aparece suavemente al desplazar rápido, lejos del inicio o al tocar/arrastrar el borde derecho,
 * y se oculta solo tras ~1.5 s de inactividad. No se muestra en listas cortas (< 60 elementos).
 */
@Composable
fun AlphabetFastScroller(
    letters: List<String>,
    itemCount: Int,
    mode: AlphaIndexMode,
    isScrollInProgress: Boolean,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    onLetterSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewportItemsEstimate: Int = 8,
    minItemsToShow: Int = 60,
    onRequestIndex: () -> Unit = {}
) {
    if (mode == AlphaIndexMode.NEVER || itemCount < minItemsToShow) return

    val animLevel = LocalAnimationLevel.current
    var activeLetter by remember { mutableStateOf<String?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var isRevealed by remember(mode) { mutableStateOf(mode == AlphaIndexMode.ALWAYS) }
    var railHeightPx by remember { mutableFloatStateOf(1f) }
    var lastActivityMs by remember { mutableLongStateOf(0L) }
    var prevIndex by remember { mutableIntStateOf(firstVisibleItemIndex) }
    var prevOffset by remember { mutableIntStateOf(firstVisibleItemScrollOffset) }
    var prevSampleMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(mode, itemCount) {
        if (mode == AlphaIndexMode.ALWAYS && itemCount >= minItemsToShow) {
            isRevealed = true
            onRequestIndex()
        }
    }

    LaunchedEffect(isRevealed, letters.isEmpty()) {
        if (isRevealed && letters.isEmpty()) {
            onRequestIndex()
        }
    }

    // Detección de velocidad (> ~2.5 pantallas/seg) y profundidad (> ~4 pantallas desde inicio)
    LaunchedEffect(mode, viewportItemsEstimate, minItemsToShow) {
        if (mode != AlphaIndexMode.AUTO) return@LaunchedEffect
        val safeViewport = viewportItemsEstimate.coerceAtLeast(4)
        val velocityThresholdItemsPerSec = safeViewport * 2.5f
        val depthThresholdItems = safeViewport * 4
        snapshotFlow {
            Triple(firstVisibleItemIndex, firstVisibleItemScrollOffset, isScrollInProgress)
        }.collect { (idx, off, scrolling) ->
            val nowMs = System.currentTimeMillis()
            val dtSec = if (prevSampleMs > 0L) ((nowMs - prevSampleMs) / 1000f).coerceAtLeast(0.016f) else 0.05f
            val deltaItems = abs((idx - prevIndex) + (off - prevOffset) / 220f)
            val velocityItemsPerSec = deltaItems / dtSec
            prevIndex = idx
            prevOffset = off
            prevSampleMs = nowMs

            if (scrolling && (velocityItemsPerSec >= velocityThresholdItemsPerSec || idx >= depthThresholdItems)) {
                isRevealed = true
                lastActivityMs = nowMs
                onRequestIndex()
            } else if (isRevealed && scrolling) {
                lastActivityMs = nowMs
            }
        }
    }

    // Auto-ocultado tras ~1.5 s sin movimiento ni toque
    LaunchedEffect(mode, isRevealed, isDragging, isScrollInProgress, lastActivityMs) {
        if (mode != AlphaIndexMode.AUTO || !isRevealed || isDragging || isScrollInProgress) return@LaunchedEffect
        delay(1500L)
        if (!isDragging && !isScrollInProgress) {
            isRevealed = false
            activeLetter = null
        }
    }

    fun resolveLetterAtY(y: Float): String? {
        if (letters.isEmpty()) return null
        val frac = (y / railHeightPx.coerceAtLeast(1f)).coerceIn(0f, 0.9999f)
        val idx = (frac * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[idx]
    }

    Box(
        contentAlignment = Alignment.CenterEnd,
        modifier = modifier
            .fillMaxHeight(0.76f)
            .onSizeChanged { railHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .testTag("alphabet_fast_scroller_container")
    ) {
        // Zona táctil invisible de ~24 dp en el borde derecho para invocar el índice sin bloquear el resto
        Box(
            modifier = Modifier
                .width(24.dp)
                .fillMaxHeight()
                .pointerInput(letters, mode) {
                    detectTapGestures { offset ->
                        onRequestIndex()
                        isRevealed = true
                        lastActivityMs = System.currentTimeMillis()
                        val letter = resolveLetterAtY(offset.y)
                        if (letter != null) {
                            activeLetter = letter
                            onLetterSelected(letter)
                            activeLetter = null
                        }
                    }
                }
                .pointerInput(letters, mode) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            onRequestIndex()
                            isDragging = true
                            isRevealed = true
                            lastActivityMs = System.currentTimeMillis()
                            activeLetter = resolveLetterAtY(offset.y)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            lastActivityMs = System.currentTimeMillis()
                            val letter = resolveLetterAtY(change.position.y)
                            if (letter != null && letter != activeLetter) {
                                activeLetter = letter
                            }
                        },
                        onDragEnd = {
                            val jumpTarget = activeLetter
                            isDragging = false
                            lastActivityMs = System.currentTimeMillis()
                            if (jumpTarget != null) {
                                onLetterSelected(jumpTarget)
                            }
                            activeLetter = null
                        },
                        onDragCancel = {
                            isDragging = false
                            lastActivityMs = System.currentTimeMillis()
                            activeLetter = null
                        }
                    )
                }
                .testTag("alphabet_fast_scroller_touch_zone")
        )

        AnimatedVisibility(
            visible = isRevealed && letters.size >= 2,
            enter = if (animLevel == AnimationLevel.OFF) fadeIn(snap()) else fadeIn(tween(160)),
            exit = if (animLevel == AnimationLevel.OFF) fadeOut(snap()) else fadeOut(tween(240))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedVisibility(
                    visible = activeLetter != null,
                    enter = if (animLevel == AnimationLevel.OFF) fadeIn(snap()) else fadeIn(tween(120)),
                    exit = if (animLevel == AnimationLevel.OFF) fadeOut(snap()) else fadeOut(tween(180))
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .size(48.dp)
                            .testTag("alphabet_fast_scroller_bubble")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = activeLetter.orEmpty(),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.84f),
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .width(22.dp)
                        .fillMaxHeight()
                        .testTag("alphabet_fast_scroller_rail")
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 4.dp)
                    ) {
                        letters.forEach { letter ->
                            val isCurrent = letter == activeLetter
                            Text(
                                text = letter,
                                fontSize = 9.sp,
                                fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}
