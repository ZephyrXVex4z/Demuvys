package com.example.ui.components

import android.graphics.Typeface
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.LyricsResolutionResult
import com.example.experience.CapabilityIds
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.EffectsLevel
import com.example.model.FontStyle
import com.example.model.LrcDocument
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsFontWeight
import com.example.model.LyricsPanelSize
import com.example.model.LyricsQualityType
import com.example.model.LyricsSettings
import com.example.model.LyricsVersionChoice
import com.example.model.LyricsWordEffect
import com.example.model.PlaybackUiState
import com.example.model.RepeatMode
import com.example.model.Song
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalTypographyConfig
import com.example.ui.theme.ZephyrMotion
import com.example.ui.theme.resolveLyricsFontFamily
import kotlinx.coroutines.flow.StateFlow

fun formatLyricsSourceName(rawSource: String): String {
    val clean = rawSource.trim().lowercase()
    return when {
        clean == "local" -> "Local"
        clean == "lrclib" -> "LRCLIB"
        clean == "manual" -> "Editada"
        clean.startsWith("import:") -> {
            val fmt = when (clean.removePrefix("import:")) {
                "enhanced_lrc" -> "LRC+"
                "lrc" -> "LRC"
                "ttml" -> "TTML"
                "richsync_json" -> "RichSync"
                "qrc" -> "QRC"
                "yrc" -> "YRC"
                "krc" -> "KRC"
                "plain_text" -> "TXT"
                else -> clean.removePrefix("import:").uppercase()
            }
            "Importada ($fmt)"
        }
        clean.isEmpty() -> "Sin fuente"
        else -> rawSource.uppercase()
    }
}

@Composable
fun NowPlayingLyricsLayout(
    song: Song,
    playbackState: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    lyrics: LrcDocument,
    lyricsResolution: LyricsResolutionResult,
    albumAccentColor: Color?,
    lyricsSettings: LyricsSettings,
    appFontStyle: FontStyle,
    songOffsetMs: Long,
    outputLatencyMs: Long = 0L,
    showFpsMeter: Boolean,
    showDebugOverlay: Boolean = false,
    isLyricsFullscreen: Boolean,
    canCustomizeLyrics: Boolean,
    canEditMeta: Boolean,
    canTechInfo: Boolean,
    canSingles: Boolean,
    showMoreActionsMenu: Boolean,
    onToggleMoreActionsMenu: (Boolean) -> Unit,
    onSetLyricsFullscreen: (Boolean) -> Unit,
    onCloseLyrics: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onOpenOptions: () -> Unit,
    onOpenOnlineSearch: () -> Unit,
    onImportLyrics: () -> Unit = {},
    onSaveLrcBesideSong: () -> Unit,
    onSelectVersion: (LyricsVersionChoice) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenEqualizer: () -> Unit,
    waveformSection: @Composable (compact: Boolean) -> Unit,
    moreMenuItems: @Composable (onDismiss: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val hapticsEnabled = LocalHapticsEnabled.current
    val animLevel = LocalAnimationLevel.current
    val haptic = LocalHapticFeedback.current
    val playPauseCorner by animateDpAsState(
        targetValue = if (playbackState.isPlaying) 18.dp else 32.dp,
        animationSpec = ZephyrMotion.snappySpring(animLevel),
        label = "lyrics_play_pause_morph"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLandscapeOrWide = maxWidth >= 600.dp || maxWidth > maxHeight

        if (isLandscapeOrWide) {
            // Modo horizontal / tablet: portada + controles a la izquierda, panel de letras grande a la derecha
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("lyrics_landscape_layout")
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        tonalElevation = 6.dp,
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .widthIn(max = 220.dp)
                            .fillMaxWidth(0.84f)
                            .aspectRatio(1f)
                    ) {
                        SongArtwork(
                            audioUri = song.uri,
                            contentDescription = "Portada de ${song.title}",
                            fallbackIcon = AppIcon.ALBUM,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (canSingles && song.isSingle) "${song.artist} • Sencillo" else song.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onToggleFavorite) {
                            AppVectorIcon(
                                icon = if (song.isFavorite) AppIcon.FAVORITE else AppIcon.FAVORITE_BORDER,
                                contentDescription = "Favorito",
                                tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    waveformSection(true)

                    CompactTransportRow(
                        isPlaying = playbackState.isPlaying,
                        shuffleEnabled = playbackState.shuffleEnabled,
                        repeatMode = playbackState.repeatMode,
                        playPauseCorner = playPauseCorner,
                        compact = true,
                        onToggleShuffle = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleShuffle()
                        },
                        onPrevious = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPrevious()
                        },
                        onTogglePlayPause = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTogglePlayPause()
                        },
                        onNext = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        },
                        onCycleRepeat = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCycleRepeat()
                        }
                    )

                    LyricsQuickActionBar(
                        queueCount = playbackState.queue.size,
                        showMoreActionsMenu = showMoreActionsMenu,
                        onToggleMoreActionsMenu = onToggleMoreActionsMenu,
                        onOpenQueue = onOpenQueue,
                        onCloseLyrics = onCloseLyrics,
                        onOpenEqualizer = onOpenEqualizer,
                        moreMenuItems = moreMenuItems
                    )
                }

                SyncedLyricsPanel(
                    song = song,
                    lyrics = lyrics,
                    lyricsResolution = lyricsResolution,
                    positionMsFlow = positionMsFlow,
                    isPlaying = playbackState.isPlaying,
                    playbackSpeed = playbackState.playbackSpeed,
                    isBuffering = playbackState.isBuffering,
                    showFpsMeter = showFpsMeter,
                    showDebugOverlay = showDebugOverlay,
                    albumAccentColor = albumAccentColor,
                    lyricsSettings = lyricsSettings,
                    appFontStyle = appFontStyle,
                    songOffsetMs = songOffsetMs,
                    outputLatencyMs = outputLatencyMs,
                    isExpanded = isLyricsFullscreen,
                    canCustomizeLyrics = canCustomizeLyrics,
                    hasLyricsToSave = !lyrics.isEmpty,
                    onToggleExpand = { onSetLyricsFullscreen(!isLyricsFullscreen) },
                    onSetFullscreen = onSetLyricsFullscreen,
                    onOpenOptions = onOpenOptions,
                    onOpenOnlineSearch = onOpenOnlineSearch,
                    onImportLyrics = onImportLyrics,
                    onSaveLrcBesideSong = onSaveLrcBesideSong,
                    onSelectVersion = onSelectVersion,
                    onAdjustOffset = onAdjustOffset,
                    onSeekTo = onSeekTo,
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                )
            }
        } else if (isLyricsFullscreen) {
            // Modo pantalla completa de letras: casi 100% pantalla con controles mínimos abajo
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("lyrics_fullscreen_layout")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SongArtwork(
                        audioUri = song.uri,
                        contentDescription = null,
                        size = 36.dp,
                        fallbackIcon = AppIcon.ALBUM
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
                            text = song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onToggleFavorite, modifier = Modifier.size(40.dp)) {
                        AppVectorIcon(
                            icon = if (song.isFavorite) AppIcon.FAVORITE else AppIcon.FAVORITE_BORDER,
                            contentDescription = "Favorito",
                            tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            size = 18.dp
                        )
                    }
                    TextButton(onClick = onCloseLyrics) {
                        AppVectorIcon(AppIcon.ALBUM, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Portada")
                    }
                }

                SyncedLyricsPanel(
                    song = song,
                    lyrics = lyrics,
                    lyricsResolution = lyricsResolution,
                    positionMsFlow = positionMsFlow,
                    isPlaying = playbackState.isPlaying,
                    playbackSpeed = playbackState.playbackSpeed,
                    isBuffering = playbackState.isBuffering,
                    showFpsMeter = showFpsMeter,
                    showDebugOverlay = showDebugOverlay,
                    albumAccentColor = albumAccentColor,
                    lyricsSettings = lyricsSettings,
                    appFontStyle = appFontStyle,
                    songOffsetMs = songOffsetMs,
                    outputLatencyMs = outputLatencyMs,
                    isExpanded = true,
                    canCustomizeLyrics = canCustomizeLyrics,
                    hasLyricsToSave = !lyrics.isEmpty,
                    onToggleExpand = { onSetLyricsFullscreen(false) },
                    onSetFullscreen = onSetLyricsFullscreen,
                    onOpenOptions = onOpenOptions,
                    onOpenOnlineSearch = onOpenOnlineSearch,
                    onImportLyrics = onImportLyrics,
                    onSaveLrcBesideSong = onSaveLrcBesideSong,
                    onSelectVersion = onSelectVersion,
                    onAdjustOffset = onAdjustOffset,
                    onSeekTo = onSeekTo,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        waveformSection(true)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            IconButton(onClick = onOpenQueue, modifier = Modifier.size(44.dp)) {
                                AppVectorIcon(AppIcon.QUEUE, contentDescription = "Cola", size = 18.dp)
                            }
                            IconButton(
                                onClick = {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPrevious()
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                AppVectorIcon(AppIcon.SKIP_PREVIOUS, contentDescription = "Anterior", size = 26.dp)
                            }
                            FilledIconButton(
                                onClick = {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onTogglePlayPause()
                                },
                                shape = RoundedCornerShape(playPauseCorner),
                                modifier = Modifier.size(50.dp)
                            ) {
                                AppVectorIcon(
                                    icon = if (playbackState.isPlaying) AppIcon.PAUSE else AppIcon.PLAY,
                                    contentDescription = if (playbackState.isPlaying) "Pausar" else "Reproducir",
                                    size = 26.dp
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNext()
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                AppVectorIcon(AppIcon.SKIP_NEXT, contentDescription = "Siguiente", size = 26.dp)
                            }
                            IconButton(
                                onClick = { onSetLyricsFullscreen(false) },
                                modifier = Modifier.size(44.dp)
                            ) {
                                AppVectorIcon(AppIcon.CLOSE_FULLSCREEN, contentDescription = "Salir de pantalla completa", size = 18.dp)
                            }
                        }
                    }
                }
            }
        } else {
            // Retrato estilo Metrolist: encabezado compacto arriba + panel grande (50% / 64%) + controles siempre visibles abajo
            val isHalfPanel = lyricsSettings.panelSize == LyricsPanelSize.HALF
            val halfTargetHeight = (maxHeight * 0.50f).coerceIn(
                minimumValue = 220.dp,
                maximumValue = (maxHeight - 236.dp).coerceAtLeast(220.dp)
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("lyrics_metrolist_layout")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SongArtwork(
                        audioUri = song.uri,
                        contentDescription = "Portada de ${song.title}",
                        size = if (isHalfPanel) 54.dp else 46.dp,
                        fallbackIcon = AppIcon.ALBUM,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(song.artist)
                                if (canSingles && song.isSingle) append(" • Sencillo")
                                else if (song.album.isNotBlank()) append(" — ${song.album}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onToggleFavorite) {
                        AppVectorIcon(
                            icon = if (song.isFavorite) AppIcon.FAVORITE else AppIcon.FAVORITE_BORDER,
                            contentDescription = "Favorito",
                            tint = if (song.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val panelModifier = if (isHalfPanel) {
                    Modifier
                        .fillMaxWidth()
                        .height(halfTargetHeight)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                }

                SyncedLyricsPanel(
                    song = song,
                    lyrics = lyrics,
                    lyricsResolution = lyricsResolution,
                    positionMsFlow = positionMsFlow,
                    isPlaying = playbackState.isPlaying,
                    playbackSpeed = playbackState.playbackSpeed,
                    isBuffering = playbackState.isBuffering,
                    showFpsMeter = showFpsMeter,
                    showDebugOverlay = showDebugOverlay,
                    albumAccentColor = albumAccentColor,
                    lyricsSettings = lyricsSettings,
                    appFontStyle = appFontStyle,
                    songOffsetMs = songOffsetMs,
                    outputLatencyMs = outputLatencyMs,
                    isExpanded = false,
                    canCustomizeLyrics = canCustomizeLyrics,
                    hasLyricsToSave = !lyrics.isEmpty,
                    onToggleExpand = { onSetLyricsFullscreen(true) },
                    onSetFullscreen = onSetLyricsFullscreen,
                    onOpenOptions = onOpenOptions,
                    onOpenOnlineSearch = onOpenOnlineSearch,
                    onImportLyrics = onImportLyrics,
                    onSaveLrcBesideSong = onSaveLrcBesideSong,
                    onSelectVersion = onSelectVersion,
                    onAdjustOffset = onAdjustOffset,
                    onSeekTo = onSeekTo,
                    modifier = panelModifier
                )

                if (isHalfPanel) {
                    Spacer(modifier = Modifier.weight(1f, fill = true))
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    waveformSection(true)

                    CompactTransportRow(
                        isPlaying = playbackState.isPlaying,
                        shuffleEnabled = playbackState.shuffleEnabled,
                        repeatMode = playbackState.repeatMode,
                        playPauseCorner = playPauseCorner,
                        compact = false,
                        onToggleShuffle = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleShuffle()
                        },
                        onPrevious = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPrevious()
                        },
                        onTogglePlayPause = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTogglePlayPause()
                        },
                        onNext = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        },
                        onCycleRepeat = {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCycleRepeat()
                        }
                    )

                    LyricsQuickActionBar(
                        queueCount = playbackState.queue.size,
                        showMoreActionsMenu = showMoreActionsMenu,
                        onToggleMoreActionsMenu = onToggleMoreActionsMenu,
                        onOpenQueue = onOpenQueue,
                        onCloseLyrics = onCloseLyrics,
                        onOpenEqualizer = onOpenEqualizer,
                        moreMenuItems = moreMenuItems
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactTransportRow(
    isPlaying: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    playPauseCorner: androidx.compose.ui.unit.Dp,
    compact: Boolean,
    onToggleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        IconButton(onClick = onToggleShuffle, modifier = Modifier.size(48.dp)) {
            AppVectorIcon(
                icon = AppIcon.SHUFFLE,
                contentDescription = "Aleatorio",
                tint = if (shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
            AppVectorIcon(AppIcon.SKIP_PREVIOUS, contentDescription = "Anterior", size = if (compact) 28.dp else 32.dp)
        }
        FilledIconButton(
            onClick = onTogglePlayPause,
            shape = RoundedCornerShape(playPauseCorner),
            modifier = Modifier
                .size(if (compact) 54.dp else 60.dp)
                .testTag("now_playing_play_pause")
        ) {
            AppVectorIcon(
                icon = if (isPlaying) AppIcon.PAUSE else AppIcon.PLAY,
                contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                size = if (compact) 28.dp else 32.dp
            )
        }
        IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
            AppVectorIcon(AppIcon.SKIP_NEXT, contentDescription = "Siguiente", size = if (compact) 28.dp else 32.dp)
        }
        IconButton(onClick = onCycleRepeat, modifier = Modifier.size(48.dp)) {
            AppVectorIcon(
                icon = if (repeatMode == RepeatMode.ONE) AppIcon.REPEAT_ONE else AppIcon.REPEAT,
                contentDescription = "Repetir",
                tint = if (repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LyricsQuickActionBar(
    queueCount: Int,
    showMoreActionsMenu: Boolean,
    onToggleMoreActionsMenu: (Boolean) -> Unit,
    onOpenQueue: () -> Unit,
    onCloseLyrics: () -> Unit,
    onOpenEqualizer: () -> Unit,
    moreMenuItems: @Composable (onDismiss: () -> Unit) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp, horizontal = 4.dp)
        ) {
            TextButton(onClick = onOpenQueue) {
                AppVectorIcon(AppIcon.QUEUE, null, size = 18.dp)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Cola ($queueCount)", maxLines = 1)
            }
            TextButton(onClick = onCloseLyrics) {
                AppVectorIcon(AppIcon.LYRICS, null, tint = MaterialTheme.colorScheme.primary, size = 18.dp)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Portada", maxLines = 1)
            }
            TextButton(onClick = onOpenEqualizer) {
                AppVectorIcon(AppIcon.EQUALIZER, null, size = 18.dp)
                Spacer(modifier = Modifier.width(4.dp))
                Text("EQ", maxLines = 1)
            }
            Box {
                IconButton(onClick = { onToggleMoreActionsMenu(true) }) {
                    AppVectorIcon(AppIcon.MORE_HORIZ, contentDescription = "Más opciones")
                }
                DropdownMenu(
                    expanded = showMoreActionsMenu,
                    onDismissRequest = { onToggleMoreActionsMenu(false) }
                ) {
                    moreMenuItems { onToggleMoreActionsMenu(false) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SyncedLyricsPanel(
    song: Song,
    lyrics: LrcDocument,
    lyricsResolution: LyricsResolutionResult,
    positionMsFlow: StateFlow<Long>,
    isPlaying: Boolean,
    playbackSpeed: Float,
    isBuffering: Boolean,
    showFpsMeter: Boolean,
    showDebugOverlay: Boolean = false,
    albumAccentColor: Color?,
    lyricsSettings: LyricsSettings,
    appFontStyle: FontStyle,
    songOffsetMs: Long,
    isExpanded: Boolean,
    canCustomizeLyrics: Boolean,
    hasLyricsToSave: Boolean = false,
    outputLatencyMs: Long = 0L,
    onToggleExpand: () -> Unit,
    onSetFullscreen: (Boolean) -> Unit = {},
    onOpenOptions: () -> Unit,
    onOpenOnlineSearch: () -> Unit = {},
    onImportLyrics: () -> Unit = {},
    onSaveLrcBesideSong: () -> Unit = {},
    onSelectVersion: (LyricsVersionChoice) -> Unit = {},
    onAdjustOffset: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val lastPlayerSampleState = remember(song.uri) {
        mutableLongStateOf(positionMsFlow.value.coerceAtLeast(0L))
    }
    val smoothPositionState = rememberSmoothLyricsPosition(
        playerPositionFlow = positionMsFlow,
        isPlaying = isPlaying,
        playbackSpeed = playbackSpeed,
        isBuffering = isBuffering,
        smoothEnabled = lyricsSettings.smoothClockEnabled,
        trackKey = song.uri,
        lastPlayerSampleState = lastPlayerSampleState
    )
    val fxLevel = LocalEffectsLevel.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 44.dp.toPx() }
    var headerDragDelta by remember(isExpanded) { mutableFloatStateOf(0f) }

    val allowBlur = fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED
    val resolvedColors = resolveLyricsColors(
        lyricsSettings = lyricsSettings,
        primaryAccent = MaterialTheme.colorScheme.primary,
        albumAccentColor = albumAccentColor
    )
    val typographyConfig = LocalTypographyConfig.current
    val canAdvancedFonts = LocalCapabilities.current.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED)
    val fontFamily = resolveLyricsFontFamily(
        option = lyricsSettings.fontOption,
        appFontStyle = appFontStyle,
        typography = typographyConfig,
        advancedZonesEnabled = canAdvancedFonts
    )
    val baseWeight = if (lyricsSettings.fontWeight == LyricsFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val resolvedTypeface = remember(fontFamilyResolver, fontFamily, baseWeight) {
        runCatching {
            fontFamilyResolver.resolve(
                fontFamily = fontFamily,
                fontWeight = baseWeight
            ).value as? Typeface
        }.getOrNull()
    }
    val allowHaloBitmap = fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED
    val usesHaloEffect = lyricsSettings.wordEffect == LyricsWordEffect.GLOW ||
        lyricsSettings.wordEffect == LyricsWordEffect.SOFT_AURA
    val fontSizePx = with(density) { lyricsSettings.fontSizeSp.sp.toPx() }
    val haloMaxRadiusPx = with(density) { 10.dp.toPx() }
    val fixedHaloRadiusPx = GlobalGlowHaloCache.resolveMaxBlurRadiusPx(
        wordEffect = lyricsSettings.wordEffect,
        haloMaxRadiusPx = haloMaxRadiusPx,
        intensity = lyricsSettings.wordEffectIntensity
    )
    val textAlign = when (lyricsSettings.alignment) {
        LyricsAlignment.LEFT -> TextAlign.Start
        LyricsAlignment.CENTER -> TextAlign.Center
        LyricsAlignment.RIGHT -> TextAlign.End
    }
    val scaleOrigin = when (lyricsSettings.alignment) {
        LyricsAlignment.LEFT -> TransformOrigin(0f, 0.5f)
        LyricsAlignment.CENTER -> TransformOrigin(0.5f, 0.5f)
        LyricsAlignment.RIGHT -> TransformOrigin(1f, 0.5f)
    }

    val effectiveQuality = if (!lyrics.isEmpty) lyrics.qualityType() else lyricsResolution.qualityType
    val effectiveSource = lyricsResolution.sourceLabel.ifBlank { lyrics.sourceLabel }

    Surface(
        shape = MaterialTheme.shapes.large,
        tonalElevation = 4.dp,
        modifier = modifier.testTag("synced_lyrics_panel")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LyricsBackgroundBackdrop(
                songUri = song.uri,
                albumAccentColor = albumAccentColor,
                lyricsSettings = lyricsSettings
            )

            Column(modifier = Modifier.fillMaxSize()) {
                // Barra superior con gesto vertical para expandir/contraer a pantalla completa + acciones rápidas
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.28f))
                        .pointerInput(isExpanded) {
                            detectVerticalDragGestures(
                                onDragStart = { headerDragDelta = 0f },
                                onVerticalDrag = { _, dragAmount -> headerDragDelta += dragAmount },
                                onDragEnd = {
                                    if (headerDragDelta < -swipeThresholdPx && !isExpanded) {
                                        onSetFullscreen(true)
                                    } else if (headerDragDelta > swipeThresholdPx && isExpanded) {
                                        onSetFullscreen(false)
                                    }
                                    headerDragDelta = 0f
                                },
                                onDragCancel = { headerDragDelta = 0f }
                            )
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(32.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.35f))
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                color = Color.White.copy(alpha = 0.14f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.clickable { onAdjustOffset(-100L) }
                            ) {
                                Text(
                                    text = "-0.1s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                            Text(
                                text = if (songOffsetMs == 0L) lyricsSettings.presetName
                                else "${if (songOffsetMs > 0) "+" else ""}${songOffsetMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Surface(
                                color = Color.White.copy(alpha = 0.14f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.clickable { onAdjustOffset(100L) }
                            ) {
                                Text(
                                    text = "+0.1s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onOpenOnlineSearch,
                                modifier = Modifier
                                    .size(38.dp)
                                    .testTag("lyrics_search_online_button")
                            ) {
                                AppVectorIcon(
                                    icon = AppIcon.SEARCH,
                                    contentDescription = "Buscar letra",
                                    tint = Color.White,
                                    size = 18.dp
                                )
                            }
                            IconButton(
                                onClick = onImportLyrics,
                                modifier = Modifier
                                    .size(38.dp)
                                    .testTag("lyrics_import_button")
                            ) {
                                AppVectorIcon(
                                    icon = AppIcon.UPLOAD_FILE,
                                    contentDescription = "Importar letra",
                                    tint = Color.White,
                                    size = 18.dp
                                )
                            }
                            if (hasLyricsToSave) {
                                IconButton(
                                    onClick = onSaveLrcBesideSong,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .testTag("lyrics_save_lrc_button")
                                ) {
                                    AppVectorIcon(
                                        icon = AppIcon.SAVE,
                                        contentDescription = "Guardar .lrc junto a la canción",
                                        tint = Color.White,
                                        size = 18.dp
                                    )
                                }
                            }
                            IconButton(
                                onClick = onToggleExpand,
                                modifier = Modifier
                                    .size(38.dp)
                                    .testTag("lyrics_fullscreen_toggle_button")
                            ) {
                                AppVectorIcon(
                                    icon = if (isExpanded) AppIcon.CLOSE_FULLSCREEN else AppIcon.OPEN_IN_FULL,
                                    contentDescription = if (isExpanded) "Contraer letras" else "Pantalla completa",
                                    tint = Color.White,
                                    size = 18.dp
                                )
                            }
                            if (canCustomizeLyrics) {
                                IconButton(
                                    onClick = onOpenOptions,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .testTag("lyrics_options_button")
                                ) {
                                    AppVectorIcon(
                                        icon = AppIcon.TUNE,
                                        contentDescription = "Opciones de letras",
                                        tint = Color.White,
                                        size = 20.dp
                                    )
                                }
                            }
                        }
                    }

                    // Indicador claro de origen + tipo (ej. "Palabra • LRCLIB") y selector por canción (Local / Online / Original)
                    if (effectiveQuality != LyricsQualityType.NONE || lyricsResolution.availableVersions.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp, bottom = 2.dp)
                        ) {
                            if (effectiveQuality != LyricsQualityType.NONE) {
                                Surface(
                                    color = if (effectiveQuality == LyricsQualityType.WORD_BY_WORD) {
                                        resolvedColors.activeWord.copy(alpha = 0.28f)
                                    } else {
                                        Color.White.copy(alpha = 0.14f)
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.testTag("lyrics_source_quality_badge")
                                ) {
                                    Text(
                                        text = "${effectiveQuality.badgeLabel} • ${formatLyricsSourceName(effectiveSource)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            if (lyricsResolution.availableVersions.size > 1 ||
                                LyricsVersionChoice.ORIGINAL in lyricsResolution.availableVersions
                            ) {
                                LyricsVersionChoice.entries
                                    .filter { it in lyricsResolution.availableVersions }
                                    .forEach { choice ->
                                        val isActive = lyricsResolution.activeVersion == choice
                                        Surface(
                                            color = if (isActive) {
                                                resolvedColors.activeWord.copy(alpha = 0.85f)
                                            } else {
                                                Color.White.copy(alpha = 0.12f)
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { onSelectVersion(choice) }
                                                .testTag("lyrics_version_${choice.key}")
                                        ) {
                                            Text(
                                                text = choice.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isActive) Color.Black else Color.White.copy(alpha = 0.88f),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                            }
                        }
                    }
                }

                if (lyrics.isEmpty) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "Sin letras locales",
                            fontFamily = fontFamily,
                            fontWeight = baseWeight,
                            fontSize = lyricsSettings.fontSizeSp.sp,
                            color = resolvedColors.inactive,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onOpenOnlineSearch,
                                modifier = Modifier.testTag("lyrics_empty_search_button")
                            ) {
                                AppVectorIcon(AppIcon.SEARCH, null, size = 18.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buscar letra")
                            }
                            androidx.compose.material3.OutlinedButton(
                                onClick = onImportLyrics,
                                modifier = Modifier.testTag("lyrics_empty_import_button")
                            ) {
                                AppVectorIcon(AppIcon.UPLOAD_FILE, null, size = 18.dp, tint = Color.White)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Importar archivo", color = Color.White)
                            }
                        }
                    }
                } else {
                    val combinedOffsetMs = songOffsetMs + outputLatencyMs
                    val effectivePositionProvider = remember(lyrics, combinedOffsetMs) {
                        { lyrics.adjustedPositionMs(smoothPositionState.value, combinedOffsetMs) }
                    }
                    val activeIndex by remember(lyrics, combinedOffsetMs) {
                        derivedStateOf {
                            lyrics.activeLineIndex(smoothPositionState.value, combinedOffsetMs)
                        }
                    }
                    LaunchedEffect(
                        lyrics,
                        activeIndex,
                        fontSizePx,
                        fixedHaloRadiusPx,
                        resolvedTypeface,
                        baseWeight,
                        lyricsSettings.wordByWordHighlight,
                        usesHaloEffect,
                        allowHaloBitmap
                    ) {
                        if (!lyrics.isPlainOnly &&
                            lyricsSettings.wordByWordHighlight &&
                            allowHaloBitmap &&
                            usesHaloEffect
                        ) {
                            GlobalGlowHaloCache.preheatLines(
                                lines = lyrics.lines,
                                startIndex = activeIndex.coerceAtLeast(0),
                                lookaheadLines = 3,
                                fontSizePx = fontSizePx,
                                maxBlurRadiusPx = fixedHaloRadiusPx,
                                typeface = resolvedTypeface,
                                weightValue = baseWeight.weight,
                                isFakeBold = baseWeight >= FontWeight.Bold
                            )
                        } else {
                            GlobalGlowHaloCache.invalidate()
                        }
                    }
                    val activeGap by remember(lyrics, combinedOffsetMs) {
                        derivedStateOf {
                            if (lyrics.isPlainOnly) null
                            else findInstrumentalGap(
                                lines = lyrics.lines,
                                positionMs = lyrics.adjustedPositionMs(smoothPositionState.value, combinedOffsetMs)
                            )
                        }
                    }
                    val listState = rememberLazyListState()
                    val useMotion = fxLevel != EffectsLevel.OFF && lyricsSettings.animationType != LyricsAnimationType.NONE
                    val cascadeState = rememberSmoothLyricsScrollController(
                        listState = listState,
                        activeIndex = activeIndex,
                        autoScrollEnabled = lyricsSettings.autoScroll,
                        scrollSpeed = lyricsSettings.scrollSpeed,
                        useMotion = useMotion,
                        staggerEnabled = lyricsSettings.staggerEnabled,
                        lineCount = lyrics.lines.size
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 18.dp,
                                end = 18.dp,
                                top = 24.dp,
                                bottom = 104.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(lyricsSettings.lineSpacingDp.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("synced_lyrics_lazy_column")
                        ) {
                            itemsIndexed(
                                items = lyrics.lines,
                                key = { idx, line -> "${line.timestampMs}_$idx" },
                                contentType = { _, _ -> "lyric_line" }
                            ) { idx, line ->
                                val isHighlighted = if (lyrics.isPlainOnly) true else idx == activeIndex
                                val isPast = !lyrics.isPlainOnly && activeIndex >= 0 && idx < activeIndex
                                val nextLineTimestampMs = lyrics.lines.getOrNull(idx + 1)?.timestampMs

                                val clickMod = remember(
                                    lyricsSettings.tapToSeek,
                                    lyrics.isPlainOnly,
                                    hapticsEnabled,
                                    line.timestampMs,
                                    lyrics.offsetMs,
                                    combinedOffsetMs
                                ) {
                                    if (lyricsSettings.tapToSeek && !lyrics.isPlainOnly) {
                                        Modifier.clickable {
                                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val seekTarget = (line.timestampMs + lyrics.offsetMs + combinedOffsetMs).coerceAtLeast(0L)
                                            onSeekTo(seekTarget)
                                        }
                                    } else Modifier
                                }

                                Column(modifier = Modifier.fillMaxWidth()) {
                                    if (idx == 0 && activeGap?.afterLineIndex == -1) {
                                        InstrumentalPauseDots(
                                            gapState = activeGap,
                                            alignment = lyricsSettings.alignment,
                                            activeColor = resolvedColors.activeWord,
                                            secondaryColor = resolvedColors.secondaryGradient,
                                            effectivePositionProvider = effectivePositionProvider,
                                            modifier = Modifier.padding(bottom = 8.dp)
                                        )
                                    }

                                    SmoothLyricsLineContainer(
                                        lineIndex = idx,
                                        activeIndex = activeIndex,
                                        isHighlighted = isHighlighted,
                                        isPlainOnly = lyrics.isPlainOnly,
                                        lyricsSettings = lyricsSettings,
                                        useMotion = useMotion,
                                        allowBlur = allowBlur,
                                        scaleOrigin = scaleOrigin,
                                        cascadeState = cascadeState,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(clickMod)
                                            .padding(vertical = 4.dp)
                                    ) { focusProvider ->
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            LyricsCanvasText(
                                                line = line,
                                                nextLineTimestampMs = nextLineTimestampMs,
                                                isHighlighted = isHighlighted,
                                                isPast = isPast,
                                                isPlainOnly = lyrics.isPlainOnly,
                                                fontFamily = fontFamily,
                                                baseWeight = baseWeight,
                                                textAlign = textAlign,
                                                lyricsSettings = lyricsSettings,
                                                resolvedColors = resolvedColors,
                                                effectivePositionProvider = effectivePositionProvider,
                                                focusProvider = focusProvider
                                            )

                                            if (lyricsSettings.showTranslatedLyrics && !line.secondaryText.isNullOrBlank()) {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                val secondaryColor = when {
                                                    isHighlighted -> resolvedColors.active
                                                    isPast -> resolvedColors.past
                                                    else -> resolvedColors.inactive
                                                }.copy(alpha = 0.80f)
                                                Text(
                                                    text = line.secondaryText,
                                                    fontFamily = fontFamily,
                                                    fontWeight = FontWeight.Normal,
                                                    fontSize = (lyricsSettings.fontSizeSp * 0.72f).coerceAtLeast(12f).sp,
                                                    lineHeight = (lyricsSettings.fontSizeSp * 0.96f).sp,
                                                    color = secondaryColor,
                                                    textAlign = textAlign,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }

                                    if (activeGap?.afterLineIndex == idx) {
                                        InstrumentalPauseDots(
                                            gapState = activeGap,
                                            alignment = lyricsSettings.alignment,
                                            activeColor = resolvedColors.activeWord,
                                            secondaryColor = resolvedColors.secondaryGradient,
                                            effectivePositionProvider = effectivePositionProvider,
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (showFpsMeter) {
                            IsolatedLyricsFpsMeterOverlay(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                            )
                        }

                        if (showDebugOverlay) {
                            LyricsSyncDebugOverlay(
                                song = song,
                                lyrics = lyrics,
                                activeIndex = activeIndex,
                                smoothPositionProvider = { smoothPositionState.value },
                                lastPlayerSampleProvider = { lastPlayerSampleState.longValue },
                                songOffsetMs = songOffsetMs,
                                outputLatencyMs = outputLatencyMs,
                                wordOffsetMs = lyricsSettings.wordOffsetMs,
                                effectiveQuality = effectiveQuality,
                                effectiveSource = effectiveSource,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
