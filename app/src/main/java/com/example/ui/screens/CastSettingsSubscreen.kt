package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.model.CastStreamingQuality
import com.example.model.CastTranscodeFormat
import com.example.model.CastUiState
import com.example.model.UserSettings
import com.example.ui.viewmodel.SettingsViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CastSettingsSubscreen(
    settings: UserSettings,
    castUiState: CastUiState,
    settingsViewModel: SettingsViewModel
) {
    val cast = settings.castSettings
    var portInput by remember(cast.serverPort) {
        mutableStateOf(if (cast.serverPort == 0) "" else cast.serverPort.toString())
    }
    var portValidationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cast.serverPort) {
        portInput = if (cast.serverPort == 0) "" else cast.serverPort.toString()
        portValidationError = null
    }

    SettingsSectionCard(title = "Google Cast / Chromecast") {
        if (!castUiState.isPlayServicesAvailable) {
            Text(
                text = "Google Play Services no está disponible en este dispositivo. El botón de Cast permanece oculto automáticamente sin afectar al reproductor local.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("cast_unavailable_notice")
            )
        } else {
            SettingSwitchRow(
                title = "Activar Google Cast",
                subtitle = "Muestra el botón Cast en el reproductor y el mini reproductor para enviar la cola a Chromecast y altavoces.",
                checked = cast.enabled,
                onCheckedChange = { settingsViewModel.setCastEnabled(it) },
                modifier = Modifier.testTag("cast_enable_switch")
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val statusLabel = when {
                        castUiState.isCasting -> "Conectado a ${castUiState.connectedDeviceName}"
                        !cast.enabled -> "Desactivado"
                        castUiState.isWifiConnected -> "Listo • ${castUiState.discoveredDevices.size} dispositivo(s) detectado(s)"
                        else -> "Sin conexión Wi-Fi"
                    }
                    Text(
                        text = "Estado: $statusLabel",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (castUiState.activeServerPort > 0) {
                        Text(
                            text = "Servidor HTTP temporal: ${castUiState.activeServerHost}:${castUiState.activeServerPort}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (castUiState.isCasting) {
                    OutlinedButton(onClick = { settingsViewModel.disconnectCast() }) {
                        Text("Desconectar")
                    }
                } else if (cast.enabled) {
                    TextButton(onClick = { settingsViewModel.refreshCastDevices() }) {
                        Text("Buscar")
                    }
                }
            }
        }
    }

    SettingsSectionCard(title = "Calidad y transcodificación") {
        SettingSwitchRow(
            title = "Transcodificar formatos no compatibles (BETA)",
            subtitle = "Convierte ALAC, DSD, APE, WMA o Hi-Res >96 kHz al vuelo antes de enviarlos a Chromecast.",
            checked = cast.transcodeIncompatibleBeta,
            onCheckedChange = { settingsViewModel.setCastTranscodeBeta(it) },
            modifier = Modifier.testTag("cast_transcode_switch")
        )

        if (cast.transcodeIncompatibleBeta) {
            Text(
                text = "Formato de destino (BETA)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CastTranscodeFormat.entries.forEach { fmt ->
                    FilterChip(
                        selected = cast.transcodeFormat == fmt,
                        onClick = { settingsViewModel.setCastTranscodeFormat(fmt) },
                        label = { Text(fmt.label) }
                    )
                }
            }
        }

        Text(
            text = "Calidad de transmisión",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CastStreamingQuality.entries.forEach { q ->
                FilterChip(
                    selected = cast.quality == q,
                    onClick = { settingsViewModel.setCastStreamingQuality(q) },
                    label = { Text(q.label) }
                )
            }
        }

        Text(
            text = "Ecualizador, DSP 32-bit, ReplayGain y crossfade no se aplican durante Cast; el audio se envía directo al receptor.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    SettingsSectionCard(title = "Servidor HTTP local y dispositivos") {
        OutlinedTextField(
            value = portInput,
            onValueChange = { raw ->
                portInput = raw.filter { it.isDigit() }.take(5)
                portValidationError = null
            },
            label = { Text("Puerto del servidor HTTP local") },
            placeholder = { Text("0 o vacío = aleatorio (recomendado)") },
            supportingText = {
                Text(
                    portValidationError
                        ?: "Solo se inicia mientras transmites. Vacío o 0 elige un puerto libre aleatorio; usa 1024–65535 si prefieres uno fijo."
                )
            },
            isError = portValidationError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cast_port_input")
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    val trimmed = portInput.trim()
                    if (trimmed.isEmpty() || trimmed == "0") {
                        settingsViewModel.setCastServerPort(0)
                    } else {
                        val parsed = trimmed.toIntOrNull()
                        if (parsed == null || parsed !in 1024..65535) {
                            portValidationError = "Introduce 0 o un puerto entre 1024 y 65535."
                        } else {
                            settingsViewModel.setCastServerPort(parsed)
                        }
                    }
                },
                modifier = Modifier.testTag("cast_save_port_button")
            ) {
                Text("Guardar puerto")
            }
            OutlinedButton(
                onClick = {
                    portInput = ""
                    portValidationError = null
                    settingsViewModel.setCastServerPort(0)
                }
            ) {
                Text("Usar aleatorio")
            }
        }

        SettingSwitchRow(
            title = "Recordar último dispositivo Cast",
            subtitle = if (cast.lastDeviceName.isNotBlank()) {
                "Último receptor usado: ${cast.lastDeviceName}"
            } else {
                "Guarda el último Chromecast conectado para acceso rápido."
            },
            checked = cast.rememberLastDevice,
            onCheckedChange = { settingsViewModel.setCastRememberLastDevice(it) }
        )

        if (cast.lastDeviceName.isNotBlank()) {
            TextButton(onClick = { settingsViewModel.clearCastLastDevice() }) {
                Text("Olvidar '${cast.lastDeviceName}'")
            }
        }

        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "Seguridad activa: cada sesión genera un token aleatorio en la URL, expone únicamente las pistas de la cola activa (y sus carátulas) y bloquea IPs externas a tu dispositivo Cast / red local.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
