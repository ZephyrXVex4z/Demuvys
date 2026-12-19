package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppIcon
import com.example.model.ONLINE_RATINGS_ATTRIBUTION_NOTICE
import com.example.model.OnlineMatchCandidate
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingRecord
import com.example.model.OnlineRatingSettings
import com.example.model.OnlineRatingSource
import com.example.model.RatingKeyHelper
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sección dedicada "Valoraciones" para Álbum, Artista y Canción.
 * Muestra comparación lado a lado ("Tu calificación" vs "Comunidad"), fuentes individuales
 * (MusicBrainz, Discogs, Last.fm Popularidad), tags/géneros, marca de actualización en caché,
 * resolución de coincidencia ambigua y atribución obligatoria.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlineRatingsSectionCard(
    title: String = "Valoraciones",
    userRating: Float,
    userRatingSubtitle: String? = null,
    allowHalfStars: Boolean = false,
    onUserRatingChange: ((Float) -> Unit)? = null,
    record: OnlineRatingRecord?,
    onlineSettings: OnlineRatingSettings,
    isLoading: Boolean,
    showArtistDiscogsHint: Boolean = false,
    onRefresh: () -> Unit,
    onOpenManualMatch: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("online_ratings_section_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppVectorIcon(
                    icon = AppIcon.PUBLIC,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    size = 18.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (onlineSettings.enabled) {
                            "Tu calificación y comunidad online"
                        } else {
                            "Online desactivado (solo caché local)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isLoading) {
                    ThinkingOrb(
                        state = OrbState.CONNECTING,
                        size = 22.dp,
                        active = true
                    )
                } else {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("online_ratings_refresh_button")
                    ) {
                        AppVectorIcon(
                            icon = AppIcon.REFRESH,
                            contentDescription = "Actualizar valoraciones online",
                            tint = MaterialTheme.colorScheme.primary,
                            size = 18.dp
                        )
                    }
                }
            }

            // Comparativa: Tu calificación vs Comunidad
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "Tu calificación",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (onUserRatingChange != null) {
                            StarRatingBar(
                                rating = userRating,
                                allowHalfStars = allowHalfStars,
                                onRatingChange = onUserRatingChange,
                                starSize = 16.dp,
                                touchTargetSize = 26.dp,
                                minTouchHeight = 40.dp,
                                showNumericLabel = false,
                                testTagPrefix = "online_compare_user"
                            )
                            Text(
                                text = if (userRating > 0f) {
                                    "${RatingKeyHelper.formatStars(userRating)} ★"
                                } else {
                                    "Sin calificar"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (userRating > 0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = if (userRating > 0f) {
                                    "${RatingKeyHelper.formatStars(userRating)} ★"
                                } else {
                                    "Sin calificar"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (userRating > 0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!userRatingSubtitle.isNullOrBlank()) {
                            Text(
                                text = userRatingSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f)
                ) {
                    val bestCommunity = record?.bestCommunityRating()
                    val totalVotes = record?.totalVoteCount() ?: 0
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "Comunidad",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (bestCommunity != null) {
                                "${String.format(Locale.US, "%.1f", bestCommunity)} ★"
                            } else {
                                "Sin datos"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (bestCommunity != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("online_community_summary_value")
                        )
                        Text(
                            text = if (totalVotes > 0) {
                                "$totalVotes votos combinados"
                            } else {
                                "Sin votos comunitarios"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider()

            // Desglose por fuente (MusicBrainz, Discogs, Last.fm Popularidad)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OnlineSourceRow(
                    sourceLabel = "MusicBrainz",
                    valueText = if (record?.hasMusicBrainzRating == true) {
                        "${String.format(Locale.US, "%.1f", record.mbRating)} ★ (${record.mbVoteCount} votos)"
                    } else {
                        "Sin datos"
                    },
                    subLabel = record?.mbMatchedLabel?.takeIf { it.isNotBlank() }
                )

                val discogsValue = when {
                    record?.hasDiscogsRating == true ->
                        "${String.format(Locale.US, "%.1f", record.discogsRating)} ★ (${record.discogsVoteCount} votos)"
                    showArtistDiscogsHint && record?.discogsReleaseId.isNullOrBlank() ->
                        "Sin datos (por lanzamiento)"
                    else -> "Sin datos"
                }
                OnlineSourceRow(
                    sourceLabel = "Discogs",
                    valueText = discogsValue,
                    subLabel = record?.discogsMatchedLabel?.takeIf { it.isNotBlank() }
                )

                OnlineSourceRow(
                    sourceLabel = "Last.fm (Popularidad)",
                    valueText = if (record?.hasLastFmPopularity == true) {
                        val listeners = OnlineRatingKeyHelper.formatCompactCount(record.lastFmListeners)
                        val plays = OnlineRatingKeyHelper.formatCompactCount(record.lastFmPlayCount)
                        "$listeners oyentes • $plays reprod."
                    } else {
                        "Sin datos"
                    }
                )
            }

            // Géneros y etiquetas
            val tags = record?.combinedGenresAndTags().orEmpty()
            if (tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    tags.take(8).forEach { tag ->
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }

            // Coincidencia ambigua o botón "Corregir coincidencia"
            if (onOpenManualMatch != null && (onlineSettings.enabled || (record?.candidates?.isNotEmpty() == true))) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (record?.isAmbiguous == true) {
                        Text(
                            text = "Coincidencia ambigua o parcial",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    TextButton(
                        onClick = onOpenManualMatch,
                        modifier = Modifier.testTag("online_fix_match_button")
                    ) {
                        AppVectorIcon(AppIcon.EDIT, contentDescription = null, size = 14.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Corregir coincidencia",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Estado / fecha de caché / aviso de error
            if (!record?.lastError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = record?.lastError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            val updatedText = if (record != null && record.fetchedAtMs > 0L) {
                val fmt = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault())
                "Actualizado ${fmt.format(Date(record.fetchedAtMs))} • caché local (${onlineSettings.cacheTtlDays}d)"
            } else if (!onlineSettings.enabled) {
                "Activa \"Valoraciones y popularidad online\" en Ajustes → Servicios para consultar."
            } else {
                "Sin consulta reciente; pulsa Actualizar para consultar."
            }
            Text(
                text = updatedText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Atribución obligatoria
            Text(
                text = ONLINE_RATINGS_ATTRIBUTION_NOTICE,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier.testTag("online_ratings_attribution_notice")
            )
        }
    }
}

@Composable
private fun OnlineSourceRow(
    sourceLabel: String,
    valueText: String,
    subLabel: String? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = sourceLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (valueText.startsWith("Sin datos")) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun OnlineCommunityBadge(
    rating: Float?,
    modifier: Modifier = Modifier
) {
    if (rating == null || rating <= 0f) return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        shape = MaterialTheme.shapes.extraSmall,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        ) {
            AppVectorIcon(
                icon = AppIcon.PUBLIC,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                size = 10.dp
            )
            Text(
                text = String.format(Locale.US, "%.1f★", rating),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ManualOnlineMatchDialog(
    initialQuery: String,
    initialArtist: String,
    cachedCandidates: List<OnlineMatchCandidate>,
    onSearch: suspend (String) -> Result<List<OnlineMatchCandidate>>,
    onSelectCandidate: (OnlineMatchCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var candidates by remember(cachedCandidates) { mutableStateOf(cachedCandidates) }
    var isSearching by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (candidates.isEmpty() && query.isNotBlank()) {
            isSearching = true
            val res = onSearch(query)
            res.onSuccess { candidates = it }
                .onFailure { errorText = it.message }
            isSearching = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppVectorIcon(AppIcon.SEARCH, contentDescription = null) },
        title = {
            Text(
                text = "Corregir coincidencia",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Elige el registro exacto en MusicBrainz o Discogs para \"$initialQuery\" ($initialArtist).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Título / Álbum / Consulta") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        enabled = !isSearching && query.isNotBlank(),
                        onClick = {
                            scope.launch {
                                isSearching = true
                                errorText = null
                                onSearch(query)
                                    .onSuccess { candidates = it }
                                    .onFailure { errorText = it.message }
                                isSearching = false
                            }
                        }
                    ) {
                        Text("Buscar")
                    }
                }

                if (isSearching) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThinkingOrb(
                            state = OrbState.SEARCHING,
                            size = 20.dp,
                            active = true
                        )
                        Text("Buscando coincidencias...", style = MaterialTheme.typography.bodySmall)
                    }
                }
                errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (candidates.isEmpty() && !isSearching) {
                    Text(
                        text = "Sin candidatos encontrados. Prueba ajustando el término de búsqueda.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                    ) {
                        items(candidates, key = { "${it.source.key}_${it.externalId}" }, contentType = { "online_rating_candidate" }) { item ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectCandidate(item)
                                        onDismiss()
                                    }
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = item.source.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (item.exactDurationMatch) {
                                            Text(
                                                text = "Duración ±3s",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val details = listOfNotNull(
                                        item.subtitle.takeIf { it.isNotBlank() },
                                        item.releaseDate.takeIf { it.isNotBlank() },
                                        item.extraInfo.takeIf { it.isNotBlank() }
                                    ).joinToString(" • ")
                                    if (details.isNotBlank()) {
                                        Text(
                                            text = details,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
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
