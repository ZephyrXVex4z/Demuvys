// Copyright © 2026 Zephyr. Todos los derechos reservados.
@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.ui.screens.nowplaying

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.coil.AlbumThemePalette
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.AudioArtRequest
import com.example.ui.components.prepareAudioArtRequest
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.EffectsLevel
import com.example.model.PersonalizationSettings
import com.example.model.PlayerBackgroundMode
import com.example.model.PlayerGesturesConfig
import com.example.model.PlayerStyle
import com.example.model.Song
import com.example.ui.components.SongArtwork
import com.example.ui.theme.LocalEffectsLevel
import com.example.vendor.haze.HazeInput
import com.example.vendor.haze.HazePerformanceMode
import com.example.vendor.haze.HazeSourceSelection
import com.example.vendor.haze.HazeState
import com.example.vendor.haze.blur.HazeBlurStyle
import com.example.vendor.haze.blur.hazeBlur
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun NowPlayingBackdrop(
    personalization: PersonalizationSettings,
    songUri: String?,
    albumPalette: AlbumThemePalette?,
    albumAccentColor: Color?,
    animLevel: AnimationLevel,
    backdropHazeState: HazeState? = null
) {
    val context = LocalContext.current
    val baseBg = MaterialTheme.colorScheme.background
    val primary = albumPalette?.primary ?: albumAccentColor ?: MaterialTheme.colorScheme.primary
    val secondary = albumPalette?.secondary ?: MaterialTheme.colorScheme.secondary
    val tertiary = albumPalette?.tertiary ?: MaterialTheme.colorScheme.tertiary
    val opacity = personalization.playerBackgroundOpacity.coerceIn(0.15f, 1.0f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (backdropHazeState != null) {
                    Modifier.hazeSource(state = backdropHazeState, zIndex = 0f)
                } else Modifier
            )
    ) {
    when (personalization.playerBackgroundMode) {
        PlayerBackgroundMode.THEME_DEFAULT -> {
            val themePrimary = MaterialTheme.colorScheme.primary
            val defaultBrush = remember(themePrimary, baseBg, opacity) {
                Brush.verticalGradient(
                    colors = listOf(
                        themePrimary.copy(alpha = 0.16f * opacity),
                        baseBg,
                        baseBg
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(defaultBrush)
            )
        }

        PlayerBackgroundMode.COVER_GRADIENT -> {
            val gradientBrush = remember(primary, secondary, baseBg, opacity) {
                Brush.verticalGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.42f * opacity),
                        secondary.copy(alpha = 0.22f * opacity),
                        baseBg
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(gradientBrush)
            )
        }

        PlayerBackgroundMode.COVER_BLUR -> {
            val fxLevel = LocalEffectsLevel.current
            val useHardwareBlur = (fxLevel == EffectsLevel.MAX || fxLevel == EffectsLevel.BALANCED) &&
                animLevel == AnimationLevel.NORMAL &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            if (useHardwareBlur && !songUri.isNullOrBlank()) {
                val cacheGen by ArtworkCacheEngine.cacheGeneration.collectAsStateWithLifecycle()
                val loader = remember(context, cacheGen) { Coil.imageLoader(context) }
                val prepared = remember(context, songUri, cacheGen, loader) {
                    prepareAudioArtRequest(
                        context = context,
                        audioUri = songUri,
                        requestedPx = 256,
                        allowCrossfadeOnMiss = true,
                        imageLoader = loader
                    )
                }
                val coverHazeState = rememberHazeState()
                val coverBlurStyle = remember {
                    HazeBlurStyle {
                        blurEnabled(true)
                        blurRadius(20.dp)
                        noiseFactor(0.04f)
                    }
                }
                AsyncImage(
                    model = prepared.request,
                    imageLoader = loader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(opacity * 0.72f)
                        .hazeSource(state = coverHazeState, zIndex = 0f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeBlur(
                            input = HazeInput.Sources(
                                state = coverHazeState,
                                selection = HazeSourceSelection.Behind
                            ),
                            style = coverBlurStyle,
                            performanceMode = HazePerformanceMode.Fixed(0.45f),
                            expandLayerBounds = true
                        )
                )
            }
            val overlayBrush = remember(useHardwareBlur, primary, secondary, baseBg, opacity) {
                Brush.verticalGradient(
                    colors = if (useHardwareBlur) {
                        listOf(
                            baseBg.copy(alpha = 0.35f),
                            baseBg.copy(alpha = 0.75f),
                            baseBg.copy(alpha = 0.94f)
                        )
                    } else {
                        listOf(
                            primary.copy(alpha = 0.38f * opacity),
                            secondary.copy(alpha = 0.20f * opacity),
                            baseBg
                        )
                    }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(overlayBrush)
            )
        }

        PlayerBackgroundMode.CUSTOM_SOLID -> {
            val solidColor = remember(personalization.playerBackgroundHex) {
                runCatching { Color(AndroidColor.parseColor(personalization.playerBackgroundHex)) }
                    .getOrElse { Color(0xFF0E1322) }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(solidColor.copy(alpha = opacity))
            )
        }

        PlayerBackgroundMode.CUSTOM_IMAGE -> {
            val imgFile = remember(personalization.playerBackgroundImagePath) {
                personalization.playerBackgroundImagePath.takeIf { it.isNotBlank() }?.let { File(it) }
            }
            if (imgFile != null && imgFile.exists()) {
                val imageRequest = remember(context, imgFile) {
                    ImageRequest.Builder(context)
                        .data(imgFile)
                        .size(720)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(opacity)
                )
            }
            val scrimBrush = remember(baseBg) {
                Brush.verticalGradient(
                    colors = listOf(
                        baseBg.copy(alpha = 0.30f),
                        baseBg.copy(alpha = 0.65f),
                        baseBg.copy(alpha = 0.90f)
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimBrush)
            )
        }

        PlayerBackgroundMode.AURORA_MESH -> {
            val fxLevel = LocalEffectsLevel.current
            val phaseState = if (animLevel == AnimationLevel.NORMAL && fxLevel != EffectsLevel.MIN) {
                rememberInfiniteTransition(label = "aurora").animateFloat(
                    initialValue = 0f,
                    targetValue = (2f * PI).toFloat(),
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 14000, easing = LinearEasing),
                        repeatMode = AnimRepeatMode.Restart
                    ),
                    label = "aurora_phase"
                )
            } else {
                remember { mutableFloatStateOf(0.8f) }
            }
            val c1 = remember(primary, opacity) { primary.copy(alpha = 0.48f * opacity) }
            val c2 = remember(tertiary, opacity) { tertiary.copy(alpha = 0.36f * opacity) }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val phase = phaseState.value
                val cx1 = size.width * (0.28f + 0.14f * cos(phase))
                val cy1 = size.height * (0.22f + 0.08f * sin(phase))
                val cx2 = size.width * (0.76f + 0.12f * sin(phase * 0.7f))
                val cy2 = size.height * (0.46f + 0.10f * cos(phase * 0.7f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(c1, Color.Transparent),
                        center = Offset(cx1, cy1),
                        radius = size.maxDimension * 0.52f
                    ),
                    center = Offset(cx1, cy1),
                    radius = size.maxDimension * 0.52f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(c2, Color.Transparent),
                        center = Offset(cx2, cy2),
                        radius = size.maxDimension * 0.48f
                    ),
                    center = Offset(cx2, cy2),
                    radius = size.maxDimension * 0.48f
                )
            }
        }
    }
    }
}

/**
 * Envuelve el hero de carátula aislando la recolección de `visualizerBarsFlow` (sólo cuando
 * `isPlaying && animLevel == AnimationLevel.NORMAL`), evitando recomponer `NowPlayingScreen`.
 */
@Composable
internal fun ArtworkBassPulseHero(
    song: Song,
    isPlaying: Boolean,
    playerStyle: PlayerStyle,
    animLevel: AnimationLevel,
    fxLevel: EffectsLevel,
    slideDirection: Int,
    visualizerBarsFlow: StateFlow<FloatArray>,
    artworkSharedModifier: Modifier,
    gestures: PlayerGesturesConfig,
    onSeekDeltaMs: (Long) -> Unit,
    onNextTrack: () -> Unit,
    onPrevTrack: () -> Unit,
    onMinimize: () -> Unit,
    onOpenLyrics: () -> Unit,
    visualCoverTransitionEnabled: Boolean = true,
    visualizerEnabled: Boolean = true
) {
    val bassEnergy = if (visualizerEnabled && isPlaying && animLevel == AnimationLevel.NORMAL) {
        val visualizerBars by visualizerBarsFlow.collectAsStateWithLifecycle()
        remember(visualizerBars) {
            if (visualizerBars.isEmpty()) {
                0f
            } else {
                val bands = minOf(6, visualizerBars.size)
                var sum = 0f
                for (i in 0 until bands) sum += visualizerBars[i]
                (sum / bands.toFloat()).coerceIn(0f, 1f)
            }
        }
    } else {
        0f
    }

    val pulseScale by animateFloatAsState(
        targetValue = 1f + bassEnergy * 0.030f,
        animationSpec = if (animLevel == AnimationLevel.NORMAL) {
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
        } else {
            snap()
        },
        label = "artwork_bass_pulse"
    )

    PlayerArtworkHero(
        song = song,
        isPlaying = isPlaying,
        playerStyle = playerStyle,
        animLevel = animLevel,
        fxLevel = fxLevel,
        slideDirection = slideDirection,
        pulseScale = pulseScale,
        artworkSharedModifier = artworkSharedModifier,
        gestures = gestures,
        onSeekDeltaMs = onSeekDeltaMs,
        onNextTrack = onNextTrack,
        onPrevTrack = onPrevTrack,
        onMinimize = onMinimize,
        onOpenLyrics = onOpenLyrics,
        visualCoverTransitionEnabled = visualCoverTransitionEnabled,
        visualizerEnabled = visualizerEnabled
    )
}

@Composable
private fun PlayerArtworkHero(
    song: Song,
    isPlaying: Boolean,
    playerStyle: PlayerStyle,
    animLevel: AnimationLevel,
    fxLevel: EffectsLevel,
    slideDirection: Int,
    pulseScale: Float,
    artworkSharedModifier: Modifier,
    gestures: PlayerGesturesConfig,
    onSeekDeltaMs: (Long) -> Unit,
    onNextTrack: () -> Unit,
    onPrevTrack: () -> Unit,
    onMinimize: () -> Unit,
    onOpenLyrics: () -> Unit,
    visualCoverTransitionEnabled: Boolean = true,
    visualizerEnabled: Boolean = true
) {
    val spinActive = visualizerEnabled && playerStyle == PlayerStyle.VINYL && isPlaying && animLevel != AnimationLevel.OFF
    val angle = if (spinActive) {
        val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
        val a by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "vinyl_angle"
        )
        a
    } else 0f

    val parallaxActive = visualizerEnabled && fxLevel == EffectsLevel.MAX && isPlaying &&
        playerStyle == PlayerStyle.MODERN && animLevel == AnimationLevel.NORMAL
    val parallaxPhase = if (parallaxActive) {
        val parallaxTransition = rememberInfiniteTransition(label = "cover_parallax")
        val p by parallaxTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 9000, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "cover_parallax_phase"
        )
        p
    } else 0f
    val parallaxX = if (parallaxActive) sin(parallaxPhase) * 6f else 0f
    val parallaxY = if (parallaxActive) cos(parallaxPhase * 0.8f) * 5f else 0f

    var feedbackOverlayText by remember { mutableStateOf<String?>(null) }
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(feedbackOverlayText) {
        if (feedbackOverlayText != null) {
            delay(850L)
            feedbackOverlayText = null
        }
    }

    val gestureMod = Modifier
        .pointerInput(gestures, song.id) {
            detectTapGestures(
                onDoubleTap = { offset ->
                    if (!gestures.doubleTapSeekEnabled) return@detectTapGestures
                    val isRight = offset.x >= size.width / 2f
                    val deltaSec = gestures.doubleTapSeekSeconds
                    if (isRight) {
                        onSeekDeltaMs(deltaSec * 1000L)
                        feedbackOverlayText = "+${deltaSec}s >>"
                    } else {
                        onSeekDeltaMs(-deltaSec * 1000L)
                        feedbackOverlayText = "<< -${deltaSec}s"
                    }
                }
            )
        }
        .pointerInput(gestures) {
            if (!gestures.horizontalSwipeChangeTrack && !gestures.verticalSwipeCloseOrLyrics) return@pointerInput
            detectDragGestures(
                onDragStart = {
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onDragEnd = {
                    val absX = abs(dragAccumX)
                    val absY = abs(dragAccumY)
                    val thresholdPx = 110f
                    if (absX > absY && gestures.horizontalSwipeChangeTrack && absX >= thresholdPx) {
                        if (dragAccumX < 0f) onNextTrack() else onPrevTrack()
                    } else if (absY > absX && gestures.verticalSwipeCloseOrLyrics && absY >= thresholdPx) {
                        if (dragAccumY > 0f) onMinimize() else onOpenLyrics()
                    }
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onDragCancel = {
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onDrag = { change, dragAmount ->
                    dragAccumX += dragAmount.x
                    dragAccumY += dragAmount.y
                    if (abs(dragAccumX) > 24f || abs(dragAccumY) > 24f) {
                        change.consume()
                    }
                }
            )
        }

    Box(
        contentAlignment = Alignment.Center,
        modifier = gestureMod
    ) {
        AnimatedContent(
            targetState = song.id to song.uri,
            transitionSpec = {
                val effectiveLevel = if (!visualCoverTransitionEnabled) AnimationLevel.OFF else animLevel
                when (effectiveLevel) {
                    AnimationLevel.OFF -> fadeIn(snap()) togetherWith fadeOut(snap())
                    AnimationLevel.REDUCED -> fadeIn(tween(140)) togetherWith fadeOut(tween(140))
                    AnimationLevel.NORMAL -> {
                        val offsetSign = if (slideDirection >= 0) 1 else -1
                        (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium)) { it / 3 * offsetSign } + fadeIn(tween(180)))
                            .togetherWith(
                                slideOutHorizontally(tween(160)) { -it / 3 * offsetSign } + fadeOut(tween(140))
                            )
                    }
                }
            },
            label = "now_playing_artwork_slide"
        ) { (_, targetUri) ->
            when (playerStyle) {
                PlayerStyle.VINYL -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                            }
                    ) {
                        Surface(
                            shape = CircleShape,
                            tonalElevation = 8.dp,
                            color = Color(0xFF0E111A),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    rotationZ = angle
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                SongArtwork(
                                    audioUri = targetUri,
                                    contentDescription = song.title,
                                    targetDecodePx = 760,
                                    seed = song.album.ifBlank { song.title },
                                    fallbackIcon = AppIcon.ALBUM,
                                    modifier = artworkSharedModifier
                                        .fillMaxSize(0.68f)
                                        .clip(CircleShape)
                                )
                            }
                        }
                    }
                }

                PlayerStyle.MINIMAL -> {
                    SongArtwork(
                        audioUri = targetUri,
                        contentDescription = song.title,
                        targetDecodePx = 720,
                        seed = song.album.ifBlank { song.title },
                        fallbackIcon = AppIcon.ALBUM,
                        modifier = artworkSharedModifier
                            .fillMaxWidth(0.58f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                            }
                    )
                }

                PlayerStyle.MODERN, PlayerStyle.SKEUOMORPHIC -> {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        shadowElevation = 14.dp,
                        modifier = artworkSharedModifier
                            .fillMaxWidth(0.84f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                                translationX = parallaxX
                                translationY = parallaxY
                            }
                    ) {
                        SongArtwork(
                            audioUri = targetUri,
                            contentDescription = song.title,
                            targetDecodePx = 880,
                            seed = song.album.ifBlank { song.title },
                            fallbackIcon = AppIcon.ALBUM,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = feedbackOverlayText != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.84f),
                shape = CircleShape
            ) {
                Text(
                    text = feedbackOverlayText.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }
    }
}
