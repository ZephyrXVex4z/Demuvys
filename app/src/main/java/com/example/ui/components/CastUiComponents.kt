@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.ui.components

import android.view.ContextThemeWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.example.model.AppIcon
import com.example.model.CastConnectionStatus
import com.example.model.CastDiscoveredDevice
import com.example.model.CastQueueCompatibilityPrompt
import com.example.model.CastUiState
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.theme.ZephyrModalBottomSheet
import com.google.android.gms.cast.framework.CastButtonFactory
import kotlin.math.roundToInt

/**
 * Botón de Google Cast para NowPlaying y MiniPlayer.
 * Se oculta limpiamente sin errores si Play Services no está disponible o si Cast está desactivado.
 */
@Composable
fun CastRouteIconButton(
    castState: CastUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTagName: String = "cast_button"
) {
    if (!castState.isCastVisible) return

    val activeTint = when {
        castState.isCasting -> MaterialTheme.colorScheme.primary
        castState.connectionStatus == CastConnectionStatus.CONNECTING ||
            castState.connectionStatus == CastConnectionStatus.RECONNECTING -> MaterialTheme.colorScheme.tertiary
        castState.connectionStatus == CastConnectionStatus.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }

    IconButton(
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag(testTagName)
    ) {
        if (castState.connectionStatus == CastConnectionStatus.CONNECTING ||
            castState.connectionStatus == CastConnectionStatus.RECONNECTING
        ) {
            ThinkingOrb(
                state = OrbState.CONNECTING,
                size = 22.dp,
                tint = activeTint,
                active = true
            )
        } else {
            AppVectorIcon(
                icon = if (castState.isCasting) AppIcon.CAST_CONNECTED else AppIcon.CAST,
                contentDescription = if (castState.isCasting) {
                    "Transmitiendo en ${castState.connectedDeviceName}"
                } else {
                    "Enviar a dispositivo Cast"
                },
                tint = activeTint
            )
        }
    }
}

/**
 * Envuelve el MediaRouteButton oficial de MediaRouter/Cast dentro de ContextThemeWrapper AppCompat
 * para compatibilidad segura con ComponentActivity.
 */
@Composable
fun ZephyrCastSystemMediaRouteButton(
    castVisible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!castVisible) return
    AndroidView(
        modifier = modifier.size(48.dp),
        factory = { ctx ->
            val themed = ContextThemeWrapper(
                ctx,
                androidx.appcompat.R.style.Theme_AppCompat_DayNight_NoActionBar
            )
            MediaRouteButton(themed).apply {
                contentDescription = "Selector del sistema Google Cast"
                runCatching {
                    CastButtonFactory.setUpMediaRouteButton(themed, this)
                }
            }
        }
    )
}

/**
 * Aviso visible mientras se transmite a Chromecast o cuando existe error/transcodificación:
 * - "Reproduciendo en <dispositivo>"
 * - "Ecualizador, DSP, ReplayGain y crossfade no se aplican en Cast"
 */
@Composable
fun CastStatusAndDspNoticeBanner(
    castState: CastUiState,
    onOpenDevices: () -> Unit,
    onDisconnect: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!castState.isCastVisible) return
    val showBanner = castState.isCasting ||
        castState.isTranscoding ||
        castState.connectionStatus == CastConnectionStatus.CONNECTING ||
        castState.connectionStatus == CastConnectionStatus.RECONNECTING ||
        !castState.errorMessage.isNullOrBlank()
    if (!showBanner) return

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (!castState.errorMessage.isNullOrBlank()) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .testTag("cast_status_banner")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (!castState.errorMessage.isNullOrBlank()) {
                Text(
                    text = castState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (castState.canRetryConnection) {
                        TextButton(onClick = onRetry) {
                            Text("Reintentar")
                        }
                    }
                    TextButton(onClick = onDismissError) {
                        Text("Ocultar")
                    }
                }
            } else if (castState.isTranscoding) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThinkingOrb(
                        state = OrbState.WORKING,
                        size = 22.dp,
                        active = true
                    )
                    Text(
                        text = castState.transcodeProgressLabel ?: "Transcodificando audio para Cast (BETA)...",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AppVectorIcon(
                        icon = AppIcon.CAST_CONNECTED,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        size = 18.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val headline = when {
                            castState.isCasting -> "Reproduciendo en ${castState.connectedDeviceName}"
                            castState.connectionStatus == CastConnectionStatus.RECONNECTING ->
                                "Reconectando con ${castState.connectedDeviceName ?: "Chromecast"}..."
                            else -> "Conectando a ${castState.connectedDeviceName ?: "Chromecast"}..."
                        }
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = castState.dspDisclaimerText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                        )
                    }
                    TextButton(onClick = onOpenDevices) {
                        Text("Volumen")
                    }
                    TextButton(onClick = onDisconnect) {
                        Text("Salir")
                    }
                }
            }
        }
    }
}

/**
 * Hoja modal de selección de dispositivos Cast, estado Wi-Fi y control de volumen remoto.
 */
@Composable
fun CastDevicePickerSheet(
    castState: CastUiState,
    onRefreshDevices: () -> Unit,
    onSelectDevice: (CastDiscoveredDevice) -> Unit,
    onDisconnect: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onRetryConnection: () -> Unit,
    onDismiss: () -> Unit
) {
    LaunchedEffect(Unit) {
        onRefreshDevices()
    }

    ZephyrModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("cast_picker_sheet")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppVectorIcon(
                    icon = if (castState.isCasting) AppIcon.CAST_CONNECTED else AppIcon.CAST,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    size = 24.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Enviar a Chromecast / Google Cast",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (castState.isCasting) {
                            "Reproduciendo en ${castState.connectedDeviceName}"
                        } else if (!castState.isWifiConnected) {
                            "Wi-Fi desconectado"
                        } else {
                            "Red Wi-Fi lista"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ZephyrCastSystemMediaRouteButton(castVisible = castState.isCastVisible)
                TextButton(onClick = onRefreshDevices) {
                    Text("Buscar")
                }
            }

            if (castState.isCasting) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Volumen remoto (${(castState.castVolume * 100).roundToInt()}%)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onToggleMute) {
                                Text(if (castState.isMuted) "Activar sonido" else "Silenciar")
                            }
                        }
                        Slider(
                            value = if (castState.isMuted) 0f else castState.castVolume,
                            onValueChange = onVolumeChange,
                            valueRange = 0f..1f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cast_volume_slider")
                        )
                        Text(
                            text = castState.dspDisclaimerText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (castState.activeServerPort > 0) {
                            Text(
                                text = "Servidor local activo en ${castState.activeServerHost}:${castState.activeServerPort}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onDisconnect()
                                onDismiss()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cast_disconnect_button")
                        ) {
                            Text("Desconectar y volver al reproductor local")
                        }
                    }
                }
            }

            if (!castState.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(
                            text = castState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        if (castState.canRetryConnection) {
                            FilledTonalButton(onClick = onRetryConnection) {
                                Text("Reintentar conexión")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            if (castState.isScanningDevices) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    ThinkingOrb(
                        state = OrbState.SEARCHING,
                        size = 22.dp,
                        active = true
                    )
                    Text(
                        text = "Buscando dispositivos en la red Wi-Fi...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (castState.discoveredDevices.isEmpty() && !castState.isScanningDevices) {
                Text(
                    text = if (!castState.isWifiConnected) {
                        "Conecta tu dispositivo a la misma red Wi-Fi que tu Chromecast o altavoz Google Cast."
                    } else {
                        "No se detectaron receptores Cast. Pulsa Buscar o usa el icono superior del selector del sistema."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    items(castState.discoveredDevices, key = { it.id }, contentType = { "cast_device_row" }) { dev ->
                        val isSelected = dev.isConnected || dev.id == castState.connectedDeviceId
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectDevice(dev)
                                    onDismiss()
                                }
                                .testTag("cast_device_${dev.id}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                AppVectorIcon(
                                    icon = if (isSelected) AppIcon.CAST_CONNECTED else AppIcon.CAST,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dev.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildString {
                                        if (dev.isCastGroup) append("Grupo de altavoces")
                                        else if (dev.description.isNotBlank()) append(dev.description)
                                        else append("Receptor Google Cast")
                                        if (isSelected) append(" • Conectado")
                                        else if (dev.isConnecting) append(" • Conectando...")
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Diálogo previo cuando la cola contiene pistas incompatibles con Default Media Receiver
 * (p. ej. ALAC, DSD, APE, WMA o FLAC >96 kHz). Permite Transcodificar (BETA) o Omitir.
 */
@Composable
fun CastCompatibilityDialog(
    prompt: CastQueueCompatibilityPrompt,
    onTranscodeBeta: () -> Unit,
    onSkipIncompatible: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Compatibilidad de formatos en Cast") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${prompt.incompatibleEntries.size} pista(s) de la cola no son compatibles directamente con Chromecast:",
                    style = MaterialTheme.typography.bodyMedium
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    prompt.incompatibleEntries.take(5).forEach { entry ->
                        Text(
                            text = "• ${entry.song.title}: ${entry.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (prompt.incompatibleEntries.size > 5) {
                        Text(
                            text = "... y ${prompt.incompatibleEntries.size - 5} más.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Puedes transcodificarlas al vuelo en modo BETA o omitirlas de la cola de Cast.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onTranscodeBeta,
                modifier = Modifier.testTag("cast_compat_transcode_button")
            ) {
                Text("Transcodificar (BETA)")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = onSkipIncompatible,
                    modifier = Modifier.testTag("cast_compat_skip_button")
                ) {
                    Text("Omitir pistas")
                }
                TextButton(onClick = onCancel) {
                    Text("Cancelar")
                }
            }
        }
    )
}
