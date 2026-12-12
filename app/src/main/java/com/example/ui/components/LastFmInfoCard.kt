package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppIcon
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LastFmInfoCard(
    title: String,
    summary: String,
    fullText: String,
    listeners: Long,
    playCount: Long,
    tags: List<String>,
    fromCache: Boolean,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    val cleanSummary = summary.trim()
    val cleanFull = fullText.trim()
    val bodyText = when {
        cleanFull.isNotEmpty() -> cleanFull
        cleanSummary.isNotEmpty() -> cleanSummary
        else -> ""
    }

    if (!isLoading && bodyText.isEmpty() && listeners == 0L && tags.isEmpty()) return

    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    val numFmt = rememberNumberFormatter()

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("lastfm_info_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppVectorIcon(
                        icon = AppIcon.INFO,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        size = 18.dp
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (fromCache) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.CLOUD_OFF,
                                contentDescription = "Desde caché local",
                                size = 12.dp,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Caché offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            if (isLoading && bodyText.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ThinkingOrb(
                        state = OrbState.CONNECTING,
                        size = 20.dp,
                        active = true
                    )
                    Text(
                        text = "Cargando información de Last.fm...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                if (listeners > 0L || playCount > 0L) {
                    Text(
                        text = "${numFmt.format(listeners)} oyentes • ${numFmt.format(playCount)} reproducciones en Last.fm",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (bodyText.isNotEmpty()) {
                    Text(
                        text = if (expanded) bodyText else (cleanSummary.ifBlank { bodyText }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    val canExpand = bodyText.length > 180 || (cleanFull.isNotEmpty() && cleanFull.length > cleanSummary.length)
                    if (canExpand) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier.testTag("lastfm_info_expand_button")
                        ) {
                            AppVectorIcon(
                                icon = if (expanded) AppIcon.EXPAND_LESS else AppIcon.EXPAND_MORE,
                                contentDescription = null,
                                size = 18.dp
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (expanded) "Mostrar menos" else "Mostrar más")
                        }
                    }
                }

                if (tags.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tags.take(6).forEach { tag ->
                            AssistChip(
                                onClick = {},
                                label = { Text(tag, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun rememberNumberFormatter(): NumberFormat =
    androidx.compose.runtime.remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }
