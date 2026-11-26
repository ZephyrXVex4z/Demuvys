package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.example.R
import com.example.data.coil.AudioArtRequest
import com.example.experience.CapabilityIds
import com.example.model.AnimationLevel
import com.example.model.EffectsLevel
import com.example.model.PlaybackUiState
import com.example.model.Song
import com.example.model.SongSwipeAction
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalUserSettings
import com.example.ui.theme.ZephyrMotion
import com.example.ui.theme.shimmerBrush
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
 * Carátula cacheada vía Coil con fallback elegante al vinilo predeterminado de Zephyr.
 */
@Composable
fun SongArtwork(
    audioUri: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp? = null,
    targetDecodePx: Int? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val animLevel = LocalAnimationLevel.current
    val fxLevel = LocalEffectsLevel.current
    val shape = MaterialTheme.shapes.medium
    val sizedMod = if (size != null) modifier.size(size) else modifier
    val decodePx = remember(size, targetDecodePx, density.density) {
        targetDecodePx ?: size?.let { with(density) { it.toPx().roundToInt().coerceIn(128, 900) } } ?: 640
    }
    val useCrossfade = animLevel != AnimationLevel.OFF
    var isLoading by remember(audioUri) { mutableStateOf(!audioUri.isNullOrBlank()) }

    Box(
        modifier = sizedMod
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (!audioUri.isNullOrBlank()) {
            val request = remember(context, audioUri, decodePx, useCrossfade) {
                ImageRequest.Builder(context)
                    .data(AudioArtRequest(audioUri))
                    .size(decodePx)
                    .crossfade(useCrossfade)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                placeholder = painterResource(R.drawable.img_default_album_1795414585198),
                error = painterResource(R.drawable.img_default_album_1795414585198),
                onLoading = { isLoading = true },
                onSuccess = { isLoading = false },
                onError = { isLoading = false },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isLoading && fxLevel != EffectsLevel.OFF) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(shimmerBrush(enabled = fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED))
                )
            }
        } else {
            AsyncImage(
                model = R.drawable.img_default_album_1795414585198,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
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
    onEditMetadata: (() -> Unit)? = null
) {
    val settings = LocalUserSettings.current
    val caps = LocalCapabilities.current
    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canSingles = caps.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
    val canEditMeta = caps.isEnabled(CapabilityIds.METADATA_EDITOR)
    var menuExpanded by remember { mutableStateOf(false) }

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
                    Icon(
                        imageVector = swipeActionIcon(activeAction, song),
                        contentDescription = activeAction.label,
                        tint = fgTint,
                        modifier = Modifier.size(20.dp)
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
                Icon(
                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = if (isSelected) "Seleccionada" else "Sin seleccionar",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(22.dp)
                )
            }

            SongArtwork(
                audioUri = song.uri,
                contentDescription = "Portada de ${song.title}",
                size = coverDp
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isPlayingNow) FontWeight.Bold else FontWeight.Medium,
                        color = if (isPlayingNow) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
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
                    text = if (canSingles && song.isSingle) song.artist else "${song.artist} • ${song.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (canTechInfo && settings.showQualityBadges) {
                        val info = song.formatInfo()
                        AudioQualityBadge(
                            text = "${info.format} ${info.sampleRateHz / 1000}kHz",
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
                }
            }

            if (!selectionMode) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (song.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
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
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                            onClick = {
                                menuExpanded = false
                                onPlayNext()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Añadir a la cola") },
                            leadingIcon = { Icon(Icons.Filled.MusicNote, null) },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Añadir a playlist") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                        if (canSingles) {
                            DropdownMenuItem(
                                text = {
                                    Text(if (song.isSingle) "Quitar marca de Sencillo" else "Marcar como Sencillo")
                                },
                                leadingIcon = {
                                    Icon(
                                        if (song.isSingle) Icons.Outlined.Album else Icons.Filled.Album,
                                        null
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onToggleSingle()
                                }
                            )
                        }
                        if (canEditMeta && onEditMetadata != null) {
                            DropdownMenuItem(
                                text = { Text("Editar metadatos") },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = {
                                    menuExpanded = false
                                    onEditMetadata()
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

private fun swipeActionIcon(action: SongSwipeAction, song: Song) = when (action) {
    SongSwipeAction.FAVORITE -> if (song.isFavorite) Icons.Filled.FavoriteBorder else Icons.Filled.Favorite
    SongSwipeAction.PLAY_NEXT -> Icons.AutoMirrored.Filled.QueueMusic
    SongSwipeAction.ADD_TO_QUEUE -> Icons.Filled.MusicNote
    SongSwipeAction.ADD_TO_PLAYLIST -> Icons.AutoMirrored.Filled.PlaylistAdd
    SongSwipeAction.TOGGLE_SINGLE -> Icons.Filled.Album
    SongSwipeAction.NONE -> Icons.Filled.MusicNote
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
    artworkModifier: Modifier = Modifier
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

    Surface(
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .border(
                width = 0.8.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                shape = MaterialTheme.shapes.extraLarge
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
                        text = if (canTechInfo) "${song.artist} • ${song.formatInfo().format}" else song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPrevious()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Anterior")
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
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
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
                    Icon(Icons.Filled.SkipNext, contentDescription = "Siguiente")
                }
            }
            MiniPlayerProgressLine(
                durationMs = playbackState.durationMs,
                fallbackPositionMs = playbackState.positionMs,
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
 * Scroll rápido alfabético vertical (A-Z / #) estilo Poweramp con burbuja flotante de vista previa.
 */
@Composable
fun AlphabetFastScroller(
    letters: List<String>,
    onLetterSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (letters.size < 4) return
    var activeLetter by remember { mutableStateOf<String?>(null) }
    var railHeightPx by remember { mutableFloatStateOf(1f) }

    fun resolveLetterAtY(y: Float): String {
        val frac = (y / railHeightPx.coerceAtLeast(1f)).coerceIn(0f, 0.9999f)
        val idx = (frac * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[idx]
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        AnimatedVisibility(
            visible = activeLetter != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = activeLetter.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
            shape = RoundedCornerShape(14.dp),
            tonalElevation = 2.dp,
            modifier = Modifier
                .width(24.dp)
                .fillMaxHeight(0.76f)
                .onSizeChanged { railHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(letters) {
                    detectTapGestures { offset ->
                        val letter = resolveLetterAtY(offset.y)
                        activeLetter = letter
                        onLetterSelected(letter)
                        activeLetter = null
                    }
                }
                .pointerInput(letters) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val letter = resolveLetterAtY(offset.y)
                            activeLetter = letter
                            onLetterSelected(letter)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val letter = resolveLetterAtY(change.position.y)
                            if (letter != activeLetter) {
                                activeLetter = letter
                                onLetterSelected(letter)
                            }
                        },
                        onDragEnd = { activeLetter = null },
                        onDragCancel = { activeLetter = null }
                    )
                }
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
                        maxLines = 1
                    )
                }
            }
        }
    }
}

