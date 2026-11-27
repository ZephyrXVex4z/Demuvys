package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.DEFAULT_LASTFM_API_URL
import com.example.model.DEFAULT_LASTFM_AUTH_URL
import com.example.model.LASTFM_PRIVACY_DISCLOSURE
import com.example.model.LastFmScrobbleSource
import com.example.model.LastFmServerPreset
import com.example.model.UserSettings
import com.example.ui.viewmodel.SettingsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Subpantalla de Ajustes -> Servicios -> Last.fm (y servidores compatibles como Libre.fm).
 * Cumple regla estricta de compuerta de red, almacenamiento cifrado de credenciales
 * y aviso de privacidad requerido.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LastFmSettingsSubscreen(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    onOpenActivity: (() -> Unit)? = null,
    onOpenDiscover: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val credStatus by settingsViewModel.lastFmCredentialStatus.collectAsStateWithLifecycle()
    val queueSummary by settingsViewModel.lastFmQueueSummary.collectAsStateWithLifecycle()
    val isSyncing by settingsViewModel.lastFmIsSyncing.collectAsStateWithLifecycle()
    val feedback by settingsViewModel.lastFmFeedback.collectAsStateWithLifecycle()
    val authLaunchUrl by settingsViewModel.lastFmAuthLaunchUrl.collectAsStateWithLifecycle()

    val lfm = settings.lastFm

    var apiKeyInput by rememberSaveable { mutableStateOf(settingsViewModel.getLastFmUserApiKeyForDisplay()) }
    var apiSecretInput by rememberSaveable { mutableStateOf("") }
    var apiUrlInput by rememberSaveable(lfm.apiBaseUrl) { mutableStateOf(lfm.apiBaseUrl) }
    var authUrlInput by rememberSaveable(lfm.authBaseUrl) { mutableStateOf(lfm.authBaseUrl) }
    var newExcludedArtist by rememberSaveable { mutableStateOf("") }
    var newExcludedFolder by rememberSaveable { mutableStateOf("") }

    // Lanza navegador cuando startWebAuth obtiene el token
    LaunchedEffect(authLaunchUrl) {
        val url = authLaunchUrl ?: return@LaunchedEffect
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        }
        settingsViewModel.consumeLastFmAuthLaunchUrl()
    }

    // Al regresar del navegador, intenta completar auth.getSession automáticamente si había token pendiente
    DisposableEffect(lifecycleOwner, credStatus.hasPendingToken) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && credStatus.hasPendingToken) {
                settingsViewModel.completeLastFmWebAuth(silentIfNotPending = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Aviso de privacidad obligatorio + feedback activo
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = LASTFM_PRIVACY_DISCLOSURE,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.testTag("lastfm_privacy_notice")
            )
        }
    }

    feedback?.let { msg ->
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { settingsViewModel.clearLastFmFeedback() }) {
                    Text("OK")
                }
            }
        }
    }

    // 1. Interruptores principales (Integración + Compuerta de red)
    SettingsSectionCard(title = "Control general y red") {
        SettingSwitchRow(
            title = "Activar integración con Last.fm",
            subtitle = "Habilita cola de scrobbles, sincronización y metadatos de Last.fm",
            checked = lfm.enabled,
            onCheckedChange = { enabled ->
                settingsViewModel.updateLastFmSettings { it.copy(enabled = enabled) }
            }
        )
        SettingSwitchRow(
            title = "Permitir tráfico de red (Last.fm)",
            subtitle = "Si está apagado, no se envía ninguna petición HTTP y todo queda guardado en cola local",
            checked = lfm.networkEnabled,
            onCheckedChange = { net ->
                settingsViewModel.updateLastFmSettings { it.copy(networkEnabled = net) }
            }
        )
    }

    // 2. Cuenta y conexión web
    SettingsSectionCard(title = "Cuenta y sesión web") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = if (credStatus.isConnected) Icons.Filled.Link else Icons.Filled.LinkOff,
                contentDescription = null,
                tint = if (credStatus.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (credStatus.isConnected) "Conectado como ${credStatus.connectedUsername}" else "Sin cuenta conectada",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("lastfm_account_status")
                )
                Text(
                    text = "Almacenamiento: ${credStatus.encryptionMethod}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!credStatus.isConnected) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { settingsViewModel.startLastFmWebAuth() },
                    enabled = lfm.enabled && lfm.networkEnabled && credStatus.hasEffectiveCredentials,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("lastfm_login_button")
                ) {
                    Text("Conectar en navegador")
                }
                if (credStatus.hasPendingToken) {
                    OutlinedButton(
                        onClick = { settingsViewModel.completeLastFmWebAuth(silentIfNotPending = false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lastfm_confirm_login_button")
                    ) {
                        Text("Confirmar sesión")
                    }
                }
            }
            if (!credStatus.hasEffectiveCredentials) {
                Text(
                    text = "Primero configura API Key y Shared Secret abajo (o en Secrets / .env).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else if (!lfm.enabled || !lfm.networkEnabled) {
                Text(
                    text = "Activa Last.fm y el interruptor de red arriba para autorizar en el navegador.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (onOpenActivity != null) {
                    Button(
                        onClick = onOpenActivity,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lastfm_open_activity_button")
                    ) {
                        Icon(Icons.Filled.BarChart, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tu actividad")
                    }
                }
                if (onOpenDiscover != null) {
                    OutlinedButton(
                        onClick = onOpenDiscover,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lastfm_open_discover_button")
                    ) {
                        Icon(Icons.Filled.Explore, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Descubrir")
                    }
                }
            }
            OutlinedButton(
                onClick = { settingsViewModel.logoutLastFm() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lastfm_logout_button")
            ) {
                Icon(Icons.Filled.LinkOff, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Cerrar sesión de Last.fm")
            }
        }
    }

    // 3. Credenciales propias de la app (prioridad sobre BuildConfig)
    SettingsSectionCard(title = "Credenciales API (cifradas con Keystore)") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            val sourceLabel = when {
                credStatus.usingUserOverride -> "Usando credenciales propias guardadas por el usuario"
                credStatus.hasBuildConfigApiKey && credStatus.hasBuildConfigApiSecret ->
                    "Usando credenciales integradas de compilación (Secrets / .env)"
                else -> "Sin credenciales configuradas: escribe tu API Key y Shared Secret"
            }
            Text(
                text = sourceLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            label = { Text("Last.fm API Key") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lastfm_api_key_input")
        )
        OutlinedTextField(
            value = apiSecretInput,
            onValueChange = { apiSecretInput = it },
            label = {
                Text(
                    if (credStatus.hasUserApiSecret) "Shared Secret (ya cifrado — escribe para reemplazar)"
                    else "Shared Secret"
                )
            },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lastfm_api_secret_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    settingsViewModel.saveLastFmUserCredentials(apiKeyInput, apiSecretInput)
                    apiSecretInput = ""
                },
                enabled = apiKeyInput.isNotBlank() && apiSecretInput.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .testTag("lastfm_save_credentials_button")
            ) {
                Text("Guardar cifrado")
            }
            if (credStatus.usingUserOverride) {
                OutlinedButton(
                    onClick = {
                        settingsViewModel.clearLastFmUserCredentials()
                        apiKeyInput = ""
                        apiSecretInput = ""
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Borrar propias")
                }
            }
        }
    }

    // 4. Cola y sincronización offline
    SettingsSectionCard(title = "Cola de Scrobbles y Likes offline") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = "Pendientes: ${queueSummary.pendingScrobbles} • Reintentar: ${queueSummary.failedScrobbles} • Likes: ${queueSummary.pendingActions} • Sincronizados: ${queueSummary.syncedScrobbles}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.testTag("lastfm_queue_summary_text")
            )
        }
        if (queueSummary.lastSyncEpochSec > 0L && queueSummary.lastSyncMessage.isNotBlank()) {
            val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
            Text(
                text = "Última sync (${fmt.format(Date(queueSummary.lastSyncEpochSec * 1000L))}): ${queueSummary.lastSyncMessage}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isSyncing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Button(
            onClick = { settingsViewModel.syncLastFmQueueNow() },
            enabled = !isSyncing && lfm.enabled && lfm.networkEnabled && credStatus.isConnected,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lastfm_sync_now_button")
        ) {
            Icon(Icons.Filled.CloudSync, null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (isSyncing) "Sincronizando..." else "Sincronizar cola ahora")
        }
        SettingSwitchRow(
            title = "Sincronizar automáticamente al reconectar",
            subtitle = "Envía los lotes pendientes al recuperar red cuando Last.fm está activado",
            checked = lfm.autoSyncOnReconnect,
            onCheckedChange = { auto -> settingsViewModel.updateLastFmSettings { it.copy(autoSyncOnReconnect = auto) } }
        )
    }

    // 5. Opciones y filtros de scrobbling
    SettingsSectionCard(title = "Opciones y filtros de scrobbling") {
        SettingSwitchRow(
            title = "Pausar scrobbling temporalmente",
            subtitle = "Mantiene Now Playing y nuevos scrobbles en pausa sin cerrar sesión",
            checked = lfm.paused,
            onCheckedChange = { paused -> settingsViewModel.updateLastFmSettings { it.copy(paused = paused) } }
        )
        SettingSwitchRow(
            title = "Sincronizar Likes al marcar favorito",
            subtitle = "Envía track.love / track.unlove (o encola si no hay red)",
            checked = lfm.syncLikesEnabled,
            onCheckedChange = { sync -> settingsViewModel.updateLastFmSettings { it.copy(syncLikesEnabled = sync) } }
        )
        SettingSwitchRow(
            title = "Limpiar etiquetas (feat. ...) / ft.",
            subtitle = "Normaliza títulos y artistas antes de enviarlos a Last.fm",
            checked = lfm.cleanFeaturing,
            onCheckedChange = { clean -> settingsViewModel.updateLastFmSettings { it.copy(cleanFeaturing = clean) } }
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Fuente permitida", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LastFmScrobbleSource.entries.forEach { src ->
                FilterChip(
                    selected = lfm.sourceFilter == src,
                    onClick = { settingsViewModel.updateLastFmSettings { it.copy(sourceFilter = src) } },
                    label = { Text(src.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Duración mínima de pista", style = MaterialTheme.typography.bodyMedium)
            Text("${lfm.minTrackDurationSec} s", color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = lfm.minTrackDurationSec.toFloat(),
            onValueChange = { value ->
                val snapped = (value / 5f).roundToInt() * 5
                settingsViewModel.updateLastFmSettings { it.copy(minTrackDurationSec = snapped.coerceIn(30, 180)) }
            },
            valueRange = 30f..180f,
            steps = 29
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Artistas excluidos", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        if (lfm.excludedArtists.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                lfm.excludedArtists.forEach { artist ->
                    InputChip(
                        selected = true,
                        onClick = {
                            settingsViewModel.updateLastFmSettings {
                                it.copy(excludedArtists = it.excludedArtists - artist)
                            }
                        },
                        label = { Text("$artist ✕") }
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = newExcludedArtist,
                onValueChange = { newExcludedArtist = it },
                label = { Text("Excluir artista") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val clean = newExcludedArtist.trim()
                    if (clean.isNotEmpty()) {
                        settingsViewModel.updateLastFmSettings {
                            it.copy(excludedArtists = (it.excludedArtists + clean).distinct())
                        }
                        newExcludedArtist = ""
                    }
                }
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Añadir artista excluido")
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text("Carpetas excluidas", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        if (lfm.excludedFolders.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                lfm.excludedFolders.forEach { folder ->
                    InputChip(
                        selected = true,
                        onClick = {
                            settingsViewModel.updateLastFmSettings {
                                it.copy(excludedFolders = it.excludedFolders - folder)
                            }
                        },
                        label = { Text("$folder ✕") }
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = newExcludedFolder,
                onValueChange = { newExcludedFolder = it },
                label = { Text("Ruta o nombre de carpeta a excluir") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val clean = newExcludedFolder.trim()
                    if (clean.isNotEmpty()) {
                        settingsViewModel.updateLastFmSettings {
                            it.copy(excludedFolders = (it.excludedFolders + clean).distinct())
                        }
                        newExcludedFolder = ""
                    }
                }
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Añadir carpeta excluida")
            }
        }
    }

    // 6. Servidor compatible (Last.fm / Libre.fm / URLs configurables)
    SettingsSectionCard(title = "Servidor compatible (URL configurable)") {
        val detectedPreset = LastFmServerPreset.detect(lfm.apiBaseUrl, lfm.authBaseUrl)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Text("Preset de servidor", style = MaterialTheme.typography.labelLarge)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(LastFmServerPreset.LAST_FM, LastFmServerPreset.LIBRE_FM).forEach { preset ->
                FilterChip(
                    selected = detectedPreset == preset,
                    onClick = {
                        apiUrlInput = preset.apiBaseUrl
                        authUrlInput = preset.authBaseUrl
                        settingsViewModel.updateLastFmSettings {
                            it.copy(apiBaseUrl = preset.apiBaseUrl, authBaseUrl = preset.authBaseUrl)
                        }
                    },
                    label = { Text(preset.label) }
                )
            }
        }
        OutlinedTextField(
            value = apiUrlInput,
            onValueChange = { apiUrlInput = it },
            label = { Text("API Base URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = authUrlInput,
            onValueChange = { authUrlInput = it },
            label = { Text("Auth URL Web") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            onClick = {
                val api = apiUrlInput.trim().ifBlank { DEFAULT_LASTFM_API_URL }
                val auth = authUrlInput.trim().ifBlank { DEFAULT_LASTFM_AUTH_URL }
                settingsViewModel.updateLastFmSettings {
                    it.copy(apiBaseUrl = api, authBaseUrl = auth)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Aplicar URLs del servidor")
        }
    }
}
