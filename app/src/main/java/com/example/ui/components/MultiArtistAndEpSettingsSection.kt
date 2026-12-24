package com.example.ui.components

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ArtistGroupingMode
import com.example.model.ArtistJoinerOption
import com.example.model.ArtistParser
import com.example.model.ArtistSettings
import com.example.model.EpAutoDetectMode
import com.example.model.EpSettings
import com.example.model.EpSuggestion
import com.example.model.AppIcon
import com.example.model.ScrobbleArtistMode
import com.example.ui.icons.AppVectorIcon

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiArtistSettingsCard(
    artistSettings: ArtistSettings,
    onUpdateArtistSettings: ((ArtistSettings) -> ArtistSettings) -> Unit,
    onResetExceptions: () -> Unit,
    onReanalyzeArtists: () -> Unit
) {
    var showAddExceptionDialog by remember { mutableStateOf(false) }
    var newExceptionText by remember { mutableStateOf("") }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Artistas múltiples",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Siempre se separan valores nativos múltiples, ';' y null (0x00), además de feat., ft., featuring y con.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text(
                text = "Separadores adicionales",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            ArtistSwitchRow(
                title = "Separar por \"/\"",
                checked = artistSettings.splitSlash,
                testTag = "artist_sep_slash_switch",
                onCheckedChange = { checked -> onUpdateArtistSettings { it.copy(splitSlash = checked) } }
            )
            ArtistSwitchRow(
                title = "Separar por \" & \"",
                checked = artistSettings.splitAmpersand,
                testTag = "artist_sep_amp_switch",
                onCheckedChange = { checked -> onUpdateArtistSettings { it.copy(splitAmpersand = checked) } }
            )
            ArtistSwitchRow(
                title = "Separar por \" x \"",
                checked = artistSettings.splitTimesX,
                testTag = "artist_sep_timesx_switch",
                onCheckedChange = { checked -> onUpdateArtistSettings { it.copy(splitTimesX = checked) } }
            )
            ArtistSwitchRow(
                title = "Separar por \",\"",
                checked = artistSettings.splitComma,
                testTag = "artist_sep_comma_switch",
                onCheckedChange = { checked -> onUpdateArtistSettings { it.copy(splitComma = checked) } }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text(
                text = "Conector visible entre artistas",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ArtistJoinerOption.entries.forEach { option ->
                    FilterChip(
                        selected = artistSettings.joiner == option.token,
                        onClick = { onUpdateArtistSettings { it.copy(joiner = option.token) } },
                        label = { Text(option.label) },
                        modifier = Modifier.testTag("artist_joiner_${option.name.lowercase()}_chip")
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text(
                text = "Artistas múltiples en la pestaña Artistas",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ArtistGroupingMode.entries.forEach { mode ->
                    FilterChip(
                        selected = artistSettings.groupingMode == mode,
                        onClick = { onUpdateArtistSettings { it.copy(groupingMode = mode) } },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("artist_grouping_${mode.id}_chip")
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text(
                text = "Artista a enviar en scrobbles (Last.fm)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ScrobbleArtistMode.entries.forEach { mode ->
                    FilterChip(
                        selected = artistSettings.scrobbleArtistMode == mode,
                        onClick = { onUpdateArtistSettings { it.copy(scrobbleArtistMode = mode) } },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("artist_scrobble_${mode.id}_chip")
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text(
                text = "Separador al escribir ID3v2.3",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(";" to "Punto y coma (;)", "/" to "Barra (/)").forEach { (sep, label) ->
                    FilterChip(
                        selected = artistSettings.normalizedId3v23Separator() == sep,
                        onClick = { onUpdateArtistSettings { it.copy(id3v23Separator = sep) } },
                        label = { Text(label) },
                        modifier = Modifier.testTag("artist_id3v23_sep_${if (sep == "/") "slash" else "semi"}_chip")
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Excepciones (no separar)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            newExceptionText = ""
                            showAddExceptionDialog = true
                        },
                        modifier = Modifier.testTag("artist_exception_add_button")
                    ) {
                        Text("Añadir")
                    }
                    TextButton(
                        onClick = onResetExceptions,
                        modifier = Modifier.testTag("artist_exception_reset_button")
                    ) {
                        Text("Restablecer")
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                artistSettings.exceptions.take(18).forEach { name ->
                    InputChip(
                        selected = false,
                        onClick = {
                            onUpdateArtistSettings { s ->
                                s.copy(exceptions = s.exceptions.filterNot { it.equals(name, ignoreCase = true) })
                            }
                        },
                        label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = {
                            AppVectorIcon(AppIcon.CLOSE, contentDescription = "Quitar $name", size = 14.dp)
                        },
                        modifier = Modifier.testTag("artist_exception_chip")
                    )
                }
                if (artistSettings.exceptions.size > 18) {
                    Text(
                        text = "+${artistSettings.exceptions.size - 18} más (editable desde terminal con artists keep)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = onReanalyzeArtists,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("artist_reanalyze_button")
            ) {
                AppVectorIcon(AppIcon.REFRESH, contentDescription = null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reanalizar artistas en la biblioteca")
            }
        }
    }

    if (showAddExceptionDialog) {
        AlertDialog(
            onDismissRequest = { showAddExceptionDialog = false },
            title = { Text("Añadir excepción de artista") },
            text = {
                OutlinedTextField(
                    value = newExceptionText,
                    onValueChange = { newExceptionText = it },
                    label = { Text("Nombre exacto (ej. AC/DC)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("artist_exception_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newExceptionText.trim()
                        if (trimmed.isNotEmpty()) {
                            onUpdateArtistSettings { s ->
                                val exists = s.exceptions.any { it.equals(trimmed, ignoreCase = true) }
                                if (exists) s else s.copy(exceptions = s.exceptions + trimmed)
                            }
                        }
                        showAddExceptionDialog = false
                    },
                    modifier = Modifier.testTag("artist_exception_confirm_button")
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddExceptionDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EpSettingsCard(
    epSettings: EpSettings,
    onUpdateEpSettings: ((EpSettings) -> EpSettings) -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "EP y lanzamientos",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            ArtistSwitchRow(
                title = "Mostrar también los EP en Álbumes",
                subtitle = "Por defecto los EP aparecen solo en su propia pestaña",
                checked = epSettings.showEpsInAlbums,
                testTag = "ep_show_in_albums_switch",
                onCheckedChange = { checked -> onUpdateEpSettings { it.copy(showEpsInAlbums = checked) } }
            )
            ArtistSwitchRow(
                title = "Quitar '- EP' del título",
                subtitle = "Oculta sufijos como ' - EP', ' (EP)' o ' [EP]' al mostrar el nombre",
                checked = epSettings.stripEpSuffixFromTitle,
                testTag = "ep_strip_suffix_switch",
                onCheckedChange = { checked -> onUpdateEpSettings { it.copy(stripEpSuffixFromTitle = checked) } }
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text(
                text = "Detectar EP automáticamente",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "En modo duración (3–6 canciones y < 30 min) solo se generan sugerencias; nunca se aplica sin tu confirmación.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                EpAutoDetectMode.entries.forEach { mode ->
                    FilterChip(
                        selected = epSettings.autoDetectMode == mode,
                        onClick = { onUpdateEpSettings { it.copy(autoDetectMode = mode) } },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("ep_auto_mode_${mode.id}_chip")
                    )
                }
            }
        }
    }
}

@Composable
fun EpSuggestionsSection(
    suggestions: List<EpSuggestion>,
    autoDetectMode: EpAutoDetectMode,
    onEnableDurationMode: () -> Unit,
    onApplySuggestion: (EpSuggestion) -> Unit,
    onDismissSuggestion: (EpSuggestion) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Sugerencias de EP",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        if (autoDetectMode != EpAutoDetectMode.DURATION) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Activa \"También por duración\" para detectar lanzamientos de 3 a 6 pistas con menos de 30 minutos como sugerencias de EP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onEnableDurationMode,
                        modifier = Modifier.testTag("ep_enable_duration_suggestions_button")
                    ) {
                        Text("Activar detección por duración")
                    }
                }
            }
        } else if (suggestions.isEmpty()) {
            Text(
                text = "No hay sugerencias pendientes de EP por duración.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            suggestions.forEach { suggestion ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ep_suggestion_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SongArtwork(
                            audioUri = suggestion.artworkUri,
                            contentDescription = suggestion.albumName,
                            size = 48.dp,
                            fallbackIcon = AppIcon.ALBUM,
                            modifier = Modifier.clip(MaterialTheme.shapes.small)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = suggestion.albumName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${suggestion.albumArtist} · ${suggestion.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { onApplySuggestion(suggestion) },
                                    modifier = Modifier.testTag("ep_suggestion_apply_button")
                                ) {
                                    Text("Aplicar")
                                }
                                TextButton(
                                    onClick = { onDismissSuggestion(suggestion) },
                                    modifier = Modifier.testTag("ep_suggestion_dismiss_button")
                                ) {
                                    Text("Descartar")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
