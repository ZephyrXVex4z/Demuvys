package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.CollectionRatingSummary
import com.example.model.RatingDisplayMode
import com.example.model.RatingKeyHelper
import com.example.model.Song
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalHapticsEnabled
import kotlinx.coroutines.delay

/**
 * Barra interactiva de 5 estrellas con animación spring, háptica opcional y soporte de medias estrellas.
 * Tocar la misma calificación activa la elimina (0f).
 */
@Composable
fun StarRatingBar(
    rating: Float,
    allowHalfStars: Boolean,
    onRatingChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    starSize: Dp = 26.dp,
    touchTargetSize: Dp = 48.dp,
    minTouchHeight: Dp = 48.dp,
    showNumericLabel: Boolean = true,
    testTagPrefix: String = "star_rating"
) {
    val animLevel = LocalAnimationLevel.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    var pulsedStar by remember { mutableIntStateOf(0) }

    LaunchedEffect(pulsedStar) {
        if (pulsedStar > 0) {
            delay(170L)
            pulsedStar = 0
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        modifier = modifier
    ) {
        for (starIndex in 1..5) {
            val starIcon = when {
                rating >= starIndex - 0.1f -> AppIcon.STAR
                allowHalfStars && rating >= starIndex - 0.6f -> AppIcon.STAR_HALF
                else -> AppIcon.STAR_BORDER
            }
            val isLit = starIcon != AppIcon.STAR_BORDER
            val scale by animateFloatAsState(
                targetValue = if (pulsedStar == starIndex) 1.24f else 1f,
                animationSpec = if (animLevel == AnimationLevel.OFF) {
                    snap()
                } else {
                    spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
                },
                label = "star_scale_$starIndex"
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(touchTargetSize)
                    .height(minTouchHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .pointerInput(starIndex, rating, allowHalfStars) {
                        detectTapGestures { offset ->
                            val rawValue = if (allowHalfStars && offset.x < size.width / 2f) {
                                starIndex - 0.5f
                            } else {
                                starIndex.toFloat()
                            }
                            val nextValue = if (RatingKeyHelper.isSameRating(rating, rawValue)) 0f else rawValue
                            pulsedStar = starIndex
                            if (hapticsEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onRatingChange(nextValue)
                        }
                    }
                    .semantics {
                        contentDescription = "Calificar con $starIndex estrellas"
                    }
                    .testTag("${testTagPrefix}_star_$starIndex")
            ) {
                AppVectorIcon(
                    icon = starIcon,
                    contentDescription = null,
                    tint = if (isLit) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.52f)
                    },
                    size = starSize,
                    modifier = Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                )
            }
        }

        if (showNumericLabel) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (rating > 0f) "${RatingKeyHelper.formatStars(rating)} ★" else "Sin calificar",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (rating > 0f) FontWeight.SemiBold else FontWeight.Normal,
                color = if (rating > 0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Insignia o fila compacta de estrellas para filas de biblioteca y pantallas de detalle.
 */
@Composable
fun SongRatingBadge(
    rating: Float,
    displayMode: RatingDisplayMode,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    if (displayMode == RatingDisplayMode.HIDDEN) return

    val clickMod = if (onClick != null) {
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    } else {
        modifier
    }

    when (displayMode) {
        RatingDisplayMode.HIDDEN -> Unit
        RatingDisplayMode.DISCREET -> {
            if (rating <= 0f) return
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.extraSmall,
                modifier = clickMod
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    AppVectorIcon(
                        icon = AppIcon.STAR,
                        contentDescription = "Calificación ${RatingKeyHelper.formatStars(rating)} estrellas",
                        tint = MaterialTheme.colorScheme.primary,
                        size = 11.dp
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = RatingKeyHelper.formatStars(rating),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        RatingDisplayMode.VISIBLE -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                modifier = clickMod.padding(vertical = 1.dp)
            ) {
                for (i in 1..5) {
                    val icon = when {
                        rating >= i - 0.1f -> AppIcon.STAR
                        rating >= i - 0.6f -> AppIcon.STAR_HALF
                        else -> AppIcon.STAR_BORDER
                    }
                    val lit = icon != AppIcon.STAR_BORDER
                    AppVectorIcon(
                        icon = icon,
                        contentDescription = null,
                        tint = if (lit) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                        size = 12.dp
                    )
                }
            }
        }
    }
}

/**
 * Pill con la calificación media de las canciones calificadas en Álbum, Artista o Playlist.
 */
@Composable
fun CollectionRatingHeaderPill(
    summary: CollectionRatingSummary,
    modifier: Modifier = Modifier
) {
    if (!summary.hasRatings) return
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.testTag("collection_rating_header_pill")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            AppVectorIcon(
                icon = AppIcon.STAR,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                size = 14.dp
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = summary.formattedSummary(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Diálogo reutilizable para calificar una canción (desde menú ⋮) o un lote (selección múltiple).
 */
@Composable
fun SongRatingPickerDialog(
    title: String,
    subtitle: String,
    initialRating: Float,
    allowHalfStars: Boolean,
    onSelectRating: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                StarRatingBar(
                    rating = initialRating,
                    allowHalfStars = allowHalfStars,
                    onRatingChange = { newRating ->
                        onSelectRating(newRating)
                        onDismiss()
                    },
                    starSize = 30.dp,
                    touchTargetSize = 48.dp,
                    showNumericLabel = false,
                    testTagPrefix = "rating_dialog"
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (initialRating > 0f) {
                        "Actual: ${RatingKeyHelper.formatStars(initialRating)} ★ (toca la misma para quitar)"
                    } else if (allowHalfStars) {
                        "Toca la mitad izquierda o derecha de cada estrella"
                    } else {
                        "Toca una estrella del 1 al 5"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("rating_dialog_close_button")
            ) {
                Text("Cerrar")
            }
        },
        dismissButton = {
            if (initialRating > 0f) {
                TextButton(
                    onClick = {
                        onSelectRating(0f)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("rating_dialog_clear_button")
                ) {
                    Text("Quitar calificación")
                }
            }
        }
    )
}

@Composable
fun SongRatingPickerForSongDialog(
    song: Song,
    currentRating: Float,
    allowHalfStars: Boolean,
    onSelectRating: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    SongRatingPickerDialog(
        title = "Calificar canción",
        subtitle = "${song.title} — ${song.artist}",
        initialRating = currentRating,
        allowHalfStars = allowHalfStars,
        onSelectRating = onSelectRating,
        onDismiss = onDismiss
    )
}
