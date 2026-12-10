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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import com.example.model.AppIcon
import com.example.model.DEFAULT_LASTFM_API_URL
import com.example.model.DEFAULT_LASTFM_AUTH_URL
import com.example.model.LASTFM_PRIVACY_DISCLOSURE
import com.example.model.LastFmScrobbleSource
import com.example.model.LastFmServerPreset
import com.example.model.ONLINE_RATINGS_ATTRIBUTION_NOTICE
import com.example.model.UserSettings
import com.example.ui.components.OrbState
import com.example.ui.components.ThinkingOrb
import com.example.ui.icons.AppVectorIcon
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

    val discogsStatus by settingsViewModel.discogsCredentialStatus.collectAsStateWithLifecycle()
    val onlineRefreshProgress by settingsViewModel.onlineLibraryRefreshProgress.collectAsStateWithLifecycle()
    val onlineCachedCount by settingsViewModel.onlineRatingsCachedCount.collectAsStateWithLifecycle()
    val onlineFeedback by settingsViewModel.onlineRatingsFeedback.collectAsStateWithLifecycle()

    val lfm = settings.lastFm
    val onlineRatings = settings.onlineRatingSettings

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
            AppVectorIcon(AppIcon.LOCK, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
            AppVectorIcon(
                icon = if (credStatus.isConnected) AppIcon.LINK else AppIcon.LINK_OFF,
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
                        AppVectorIcon(AppIcon.BAR_CHART, null, size = 16.dp)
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
                        AppVectorIcon(AppIcon.EXPLORE, null, size = 16.dp)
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
                AppVectorIcon(AppIcon.LINK_OFF, null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Cerrar sesión de Last.fm")
            }
        }
    }

    // 3. Credenciales propias de la app (prioridad sobre BuildConfig)
    SettingsSectionCard(title = "Credenciales API (cifradas con Keystore)") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppVectorIcon(AppIcon.KEY, contentDescription = null, tint = MaterialTheme.colorScheme.primary, size = 16.dp)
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
            AppVectorIcon(AppIcon.CLOUD_QUEUE, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ThinkingOrb(
                    state = OrbState.CONNECTING,
                    size = 22.dp,
                    active = true
                )
                LinearProgressIndicator(modifier = Modifier.weight(1f))
            }
        }
        Button(
            onClick = { settingsViewModel.syncLastFmQueueNow() },
            enabled = !isSyncing && lfm.enabled && lfm.networkEnabled && credStatus.isConnected,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lastfm_sync_now_button")
        ) {
            AppVectorIcon(AppIcon.CLOUD_SYNC, null, size = 18.dp)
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
                AppVectorIcon(AppIcon.ADD, contentDescription = "Añadir artista excluido")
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
                AppVectorIcon(AppIcon.ADD, contentDescription = "Añadir carpeta excluida")
            }
        }
    }

    // 6. Servidor compatible (Last.fm / Libre.fm / URLs configurables)
    SettingsSectionCard(title = "Servidor compatible (URL configurable)") {
        val detectedPreset = LastFmServerPreset.detect(lfm.apiBaseUrl, lfm.authBaseUrl)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppVectorIcon(AppIcon.PUBLIC, contentDescription = null, tint = MaterialTheme.colorScheme.primary, size = 16.dp)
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

    // 7. Valoraciones comunitarias y Popularidad online (opcional, apagado por defecto)
    var discogsTokenInput by rememberSaveable { mutableStateOf("") }
    SettingsSectionCard(title = "Valoraciones y Popularidad Online (Opcional)") {
        Text(
            text = "Consulta calificaciones comunitarias (MusicBrainz y Discogs) y popularidad (Last.fm) con caché local persistente. Apagado por defecto.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        onlineFeedback?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { settingsViewModel.clearOnlineRatingsFeedback() }) {
                        Text("OK")
                    }
                }
            }
        }

        SettingSwitchRow(
            title = "Activar valoraciones online",
            subtitle = "Si está desactivado, MuZicBit realiza cero peticiones de red para valoraciones",
            checked = onlineRatings.enabled,
            onCheckedChange = { settingsViewModel.setOnlineRatingsEnabled(it) },
            modifier = Modifier.testTag("online_ratings_master_switch")
        )
        SettingSwitchRow(
            title = "Solo por Wi-Fi",
            subtitle = "Evita consultar valoraciones online usando datos móviles",
            checked = onlineRatings.wifiOnly,
            onCheckedChange = { settingsViewModel.setOnlineRatingsWifiOnly(it) },
            modifier = Modifier.testTag("online_ratings_wifi_switch")
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Fuentes activas", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        SettingSwitchRow(
            title = "MusicBrainz (Ratings y géneros)",
            subtitle = "API pública JSON con límite estricto de 1 petición/segundo (sin API key)",
            checked = onlineRatings.musicBrainzEnabled,
            onCheckedChange = { settingsViewModel.setOnlineRatingsMusicBrainzEnabled(it) }
        )
        SettingSwitchRow(
            title = "Last.fm (Popularidad: oyentes y reproducciones)",
            subtitle = "Usa la API key ya configurada de Last.fm (track.getInfo / album.getInfo / artist.getInfo)",
            checked = onlineRatings.lastFmEnabled,
            onCheckedChange = { settingsViewModel.setOnlineRatingsLastFmEnabled(it) }
        )
        SettingSwitchRow(
            title = "Discogs (Calificación comunitaria)",
            subtitle = "Requiere tu token personal de Discogs guardado cifrado abajo",
            checked = onlineRatings.discogsEnabled,
            onCheckedChange = { settingsViewModel.setOnlineRatingsDiscogsEnabled(it) }
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Token personal de Discogs (opcional, cifrado)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = if (discogsStatus.hasToken) {
                "Token guardado de forma segura (${discogsStatus.encryptionMethod}). Nunca se exporta ni se muestra."
            } else {
                "Sin token guardado. Puedes pegarlo aquí si deseas consultar puntuaciones comunitarias en Discogs."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = discogsTokenInput,
            onValueChange = { discogsTokenInput = it },
            label = { Text("Token personal de Discogs") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("discogs_token_input")
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    settingsViewModel.saveDiscogsToken(discogsTokenInput)
                    discogsTokenInput = ""
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("save_discogs_token_button")
            ) {
                AppVectorIcon(AppIcon.KEY, contentDescription = null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Guardar cifrado")
            }
            if (discogsStatus.hasToken) {
                OutlinedButton(
                    onClick = {
                        discogsTokenInput = ""
                        settingsViewModel.clearDiscogsToken()
                    },
                    modifier = Modifier.testTag("clear_discogs_token_button")
                ) {
                    Text("Borrar")
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Vigencia de caché local (TTL): ${onlineRatings.cacheTtlDays} días • $onlineCachedCount entradas",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7, 30, 90).forEach { days ->
                FilterChip(
                    selected = onlineRatings.cacheTtlDays == days,
                    onClick = { settingsViewModel.setOnlineRatingsCacheTtlDays(days) },
                    label = { Text("$days días") }
                )
            }
        }

        if (onlineRefreshProgress.isRunning) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ThinkingOrb(
                    state = OrbState.CONNECTING,
                    size = 22.dp,
                    progress = onlineRefreshProgress.progressFraction,
                    active = true
                )
                LinearProgressIndicator(
                    progress = { onlineRefreshProgress.progressFraction },
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = onlineRefreshProgress.message.ifBlank {
                    "Actualizando ${onlineRefreshProgress.processed}/${onlineRefreshProgress.total}..."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            OutlinedButton(
                onClick = { settingsViewModel.cancelLibraryOnlineRatingsRefresh() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cancel_online_refresh_button")
            ) {
                Text("Cancelar actualización")
            }
        } else {
            if (onlineRefreshProgress.message.isNotBlank()) {
                Text(
                    text = onlineRefreshProgress.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { settingsViewModel.startLibraryOnlineRatingsRefresh(onlyMissingOrExpired = true) },
                enabled = onlineRatings.enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("refresh_library_online_ratings_button")
            ) {
                AppVectorIcon(AppIcon.SYNC, contentDescription = null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Actualizar valoraciones de toda la biblioteca")
            }
        }

        OutlinedButton(
            onClick = { settingsViewModel.clearOnlineRatingsCache() },
            enabled = onlineCachedCount > 0,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("clear_online_ratings_cache_button")
        ) {
            AppVectorIcon(AppIcon.CLEANING_SERVICES, contentDescription = null, size = 16.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Vaciar caché de valoraciones ($onlineCachedCount)")
        }

        Text(
            text = ONLINE_RATINGS_ATTRIBUTION_NOTICE,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
