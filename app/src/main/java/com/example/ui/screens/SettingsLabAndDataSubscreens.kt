package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.audio.OfflineLufsReport
import com.example.experience.CapabilityIds
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceMode
import com.example.experience.FeatureStability
import com.example.dj.model.MixTransitionCurve
import com.example.model.ALLOWED_UPDATE_INTERVAL_HOURS
import com.example.model.AlphaIndexMode
import com.example.model.ArtworkMemoryCacheMode
import com.example.model.AppIcon
import com.example.model.AppUpdateUiState
import com.example.model.AutoMixIntensity
import com.example.model.BuiltInFontCatalog
import com.example.model.ConfigSnapshotSummary
import com.example.model.DEFAULT_UPDATE_VERSION_URL
import com.example.model.DecoderPreference
import com.example.model.DetailCoverStyle
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.LASTFM_PRIVACY_DISCLOSURE
import com.example.model.LufsTelemetry
import com.example.model.ManualTransitionMode
import com.example.model.NaturalTransitionMode
import com.example.model.OFFLINE_OPTIONAL_DISCLOSURE
import com.example.model.PerformanceMode
import com.example.model.RatingDisplayMode
import com.example.model.Song
import com.example.model.UserSettings
import androidx.compose.ui.text.style.TextOverflow
import com.example.ui.components.CapabilityDeveloperInspectorCard
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.StabilityBadge
import com.example.ui.components.SupportedFormatsInfoDialog
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.orbs.ThinkingOrbsGallery
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.viewmodel.SettingsViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun AudioEqSettingsSubscreen(
    settings: UserSettings,
    canTechInfo: Boolean,
    canDspPro: Boolean,
    canFullCustom: Boolean,
    activeDevice: DetectedAudioDeviceInfo?,
    connectedDeviceCount: Int,
    settingsViewModel: SettingsViewModel,
    onOpenDiagnostics: () -> Unit,
    onOpenDsp: () -> Unit,
    onOpenDevices: () -> Unit,
    hearingProtectionSummary: String = "",
    hearingProtectionEnabled: Boolean = true,
    onOpenHearingProtection: () -> Unit = {}
) {
    SettingsSectionCard(title = "Protección auditiva") {
        Text(
            text = if (hearingProtectionSummary.isNotBlank()) {
                hearingProtectionSummary
            } else {
                "Límite máximo por tipo de salida, techo digital, nivelación de saltos, exposición estimada y bloqueo con PIN."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (hearingProtectionEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        FilledTonalButton(
            onClick = onOpenHearingProtection,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_open_hearing_protection")
        ) {
            AppVectorIcon(
                icon = if (hearingProtectionEnabled) AppIcon.SECURITY else AppIcon.SHIELD_OFF,
                contentDescription = null,
                size = 18.dp
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Configurar Protección auditiva")
        }
    }

    val caps = LocalCapabilities.current
    val transition = settings.transition
    val canManualTransition = caps.isEnabled(CapabilityIds.TRANSITION_MANUAL_BASIC)
    val canRealCrossfade = caps.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE)

    if (canManualTransition) {
        SettingsSectionCard(title = "Transición al cambiar de canción") {
            Text(
                text = "Aplica al pulsar Siguiente, Anterior, elegir pista o saltar en la cola (no al terminar la canción).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ManualTransitionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = transition.manualMode == mode,
                        onClick = { settingsViewModel.setManualTransitionMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("settings_manual_transition_${mode.key}")
                    )
                }
            }
            if (transition.manualMode == ManualTransitionMode.CUSTOM) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Fade out al salir", style = MaterialTheme.typography.bodySmall)
                    Text("${transition.manualFadeOutMs} ms", color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = transition.manualFadeOutMs.toFloat(),
                    onValueChange = { outMs ->
                        settingsViewModel.setManualFadeDurations(
                            fadeOutMs = (outMs / 50f).roundToInt() * 50,
                            fadeInMs = transition.manualFadeInMs
                        )
                    },
                    valueRange = 50f..1500f,
                    steps = 28
                )
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Fade in al entrar", style = MaterialTheme.typography.bodySmall)
                    Text("${transition.manualFadeInMs} ms", color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = transition.manualFadeInMs.toFloat(),
                    onValueChange = { inMs ->
                        settingsViewModel.setManualFadeDurations(
                            fadeOutMs = transition.manualFadeOutMs,
                            fadeInMs = (inMs / 50f).roundToInt() * 50
                        )
                    },
                    valueRange = 50f..1500f,
                    steps = 28
                )
            }
            if (transition.manualMode != ManualTransitionMode.NONE) {
                Text("Curva del fundido", style = MaterialTheme.typography.labelMedium)
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MixTransitionCurve.entries.forEach { curve ->
                        FilterChip(
                            selected = transition.manualCurve == curve,
                            onClick = { settingsViewModel.setManualTransitionCurve(curve) },
                            label = { Text(curve.label) }
                        )
                    }
                }
            }
            SettingSwitchRow(
                title = "Transición visual de carátula y título",
                subtitle = "Anima suavemente portada y textos al cambiar de canción",
                checked = transition.visualCoverTransitionEnabled,
                onCheckedChange = { settingsViewModel.setVisualCoverTransitionEnabled(it) },
                modifier = Modifier.testTag("settings_visual_cover_transition_switch")
            )
        }
    }

    SettingsSectionCard(title = "Fin de pista y Crossfade") {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            NaturalTransitionMode.entries.forEach { mode ->
                val allowed = mode != NaturalTransitionMode.REAL_CROSSFADE || canRealCrossfade
                FilterChip(
                    selected = transition.naturalMode == mode,
                    enabled = allowed,
                    onClick = {
                        if (allowed) settingsViewModel.setNaturalTransitionMode(mode)
                    },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("settings_natural_transition_${mode.key}")
                )
            }
        }
        if (!canRealCrossfade) {
            Text(
                text = "El Crossfade real superpuesto (BETA) se activa desde Experiencia / Funciones en pruebas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (transition.naturalMode != NaturalTransitionMode.OFF) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Duración de crossfade", style = MaterialTheme.typography.bodyMedium)
                Text("${transition.realCrossfadeSeconds} s", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = transition.realCrossfadeSeconds.toFloat(),
                onValueChange = { settingsViewModel.setRealCrossfadeSeconds(it.roundToInt()) },
                valueRange = 1f..12f,
                steps = 10,
                modifier = Modifier.testTag("settings_crossfade_duration_slider")
            )
        }
        if (transition.naturalMode == NaturalTransitionMode.REAL_CROSSFADE && canRealCrossfade) {
            SettingSwitchRow(
                title = "Usar también al cambiar manualmente",
                subtitle = "Superpone la siguiente canción también en saltos manuales si no hay Cast ni modo seguro",
                checked = transition.realCrossfadeOnManualSkip,
                onCheckedChange = { settingsViewModel.setRealCrossfadeOnManualSkip(it) }
            )
            SettingSwitchRow(
                title = "Saltar silencio inicial si hay análisis",
                subtitle = "Arranca la pista entrante cerca del primer beat cuando ya fue analizada",
                checked = transition.realCrossfadeSkipIntroSilence,
                onCheckedChange = { settingsViewModel.setRealCrossfadeSkipIntroSilence(it) }
            )
        }
    }

    SettingsSectionCard(title = if (canTechInfo) "Motor de Audio Hi-Res" else "Reproducción de Audio") {
        SettingSwitchRow(
            title = "Gapless playback",
            subtitle = "Reproducción continua sin silencios entre pistas",
            checked = settings.gaplessEnabled,
            onCheckedChange = { settingsViewModel.setGaplessEnabled(it) }
        )
        SettingSwitchRow(
            title = "Modo seguro de audio",
            subtitle = "Desactiva EQ, Lab y procesadores DSP para reproducción directa pura",
            checked = settings.audioDsp.audioSafeModeEnabled,
            onCheckedChange = { settingsViewModel.setAudioSafeModeEnabled(it) },
            modifier = Modifier.testTag("settings_audio_safe_mode_switch")
        )

        if (canTechInfo || canDspPro) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Salida activa: ${activeDevice?.productName ?: "Altavoz"} (${activeDevice?.deviceType?.label ?: "Altavoz"})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (canTechInfo) {
                    OutlinedButton(
                        onClick = onOpenDiagnostics,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_open_diagnostics")
                    ) {
                        AppVectorIcon(AppIcon.GRAPHIC_EQ, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Diagnóstico")
                    }
                }
                if (canDspPro) {
                    OutlinedButton(
                        onClick = onOpenDsp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_open_dsp")
                    ) {
                        AppVectorIcon(AppIcon.TUNE, null, size = 16.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("DSP 32-bit")
                    }
                }
            }
            if (canDspPro) {
                OutlinedButton(
                    onClick = onOpenDevices,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_open_devices")
                ) {
                    AppVectorIcon(AppIcon.HEADPHONES, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Dispositivos y Perfiles EQ/DSP ($connectedDeviceCount)")
                }
            }
        }
    }

    var showSupportedFormatsDialog by remember { mutableStateOf(false) }
    val hasNativeAlac = remember { com.example.audio.DeviceAudioCodecInspector.hasNativeAlacDecoder() }
    val effectiveDecoderPref = if (settings.audioDsp.decoderPreference == DecoderPreference.PREFER_FFMPEG) {
        DecoderPreference.AUTO
    } else {
        settings.audioDsp.decoderPreference
    }
    SettingsSectionCard(title = "Decodificador de audio") {
        Text(
            text = "Prioridad entre el decodificador nativo Android MediaCodec y el decodificador ALAC integrado de MuZicBit (Apache 2.0).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            DecoderPreference.entries
                .filter { it != DecoderPreference.PREFER_FFMPEG }
                .forEach { pref ->
                    FilterChip(
                        selected = effectiveDecoderPref == pref,
                        onClick = { settingsViewModel.setDecoderPreference(pref) },
                        label = { Text(pref.label) },
                        modifier = Modifier.testTag("decoder_pref_${pref.key}")
                    )
                }
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(10.dp)
            ) {
                Text(
                    text = "FFmpeg: No incluido (sin dependencias GPL)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("decoder_ffmpeg_status")
                )
                Text(
                    text = if (hasNativeAlac) {
                        "ALAC: Decodificador nativo detectado en este dispositivo • Decodificador ALAC integrado en reserva."
                    } else {
                        "ALAC integrado (Apple Reference Apache 2.0): Activo (16/20/24/32-bit, hasta 384 kHz, 1–8 ch → Float 32-bit)."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Motores locales: Android MediaCodec + ALAC integrado + puentes internos de MuZicBit para DSD (.dsf/.dff) y AIFF en 32-bit Float.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        OutlinedButton(
            onClick = { showSupportedFormatsDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_supported_formats_button")
        ) {
            AppVectorIcon(AppIcon.INFO, null, size = 16.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Formatos y códecs soportados")
        }
    }

    if (showSupportedFormatsDialog) {
        SupportedFormatsInfoDialog(
            onDismiss = { showSupportedFormatsDialog = false }
        )
    }

    if (canFullCustom) {
        SettingsSectionCard(title = "Notificación Multimedia") {
            val notif = settings.notificationSettings
            SettingSwitchRow(
                title = "Botones Anterior / Siguiente",
                subtitle = "Muestra los controles de cambio de pista en la notificación",
                checked = notif.showSeekButtons,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showSeekButtons = on) } }
            )
            SettingSwitchRow(
                title = "Botón de Favorito",
                subtitle = "Marca o desmarca favoritos directamente desde la notificación",
                checked = notif.showFavoriteButton,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showFavoriteButton = on) } }
            )
            SettingSwitchRow(
                title = "Botón de Aleatorio",
                subtitle = "Alterna el modo aleatorio desde la barra de estado",
                checked = notif.showShuffleButton,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showShuffleButton = on) } }
            )
            SettingSwitchRow(
                title = "Mostrar formato Hi-Res en subtítulo",
                subtitle = "Incluye códec, bits y frecuencia junto al artista",
                checked = notif.showFormatInSubtitle,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showFormatInSubtitle = on) } }
            )
            SettingSwitchRow(
                title = "Colorización desde portada",
                subtitle = "Aplica el tono dominante de la carátula en la notificación",
                checked = notif.colorized,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(colorized = on) } }
            )
        }

        SettingsSectionCard(title = "Widgets, Atajos y Android Auto") {
            Text(
                text = "Añade widgets de control offline al escritorio, usa atajos manteniendo pulsado el icono de MuZicBit o navega tu biblioteca desde Android Auto.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { settingsViewModel.requestPinWidget(isExpanded = false) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pin_compact_widget_button")
                ) {
                    AppVectorIcon(AppIcon.WIDGETS, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Widget 4×1")
                }
                OutlinedButton(
                    onClick = { settingsViewModel.requestPinWidget(isExpanded = true) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pin_expanded_widget_button")
                ) {
                    AppVectorIcon(AppIcon.WIDGETS, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Widget 4×2")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppVectorIcon(AppIcon.DIRECTIONS_CAR, null, size = 18.dp, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Android Auto activo vía MediaLibraryService (Recientes, Favoritos, Álbumes, Artistas, Playlists y Búsqueda offline).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibrarySettingsSubscreen(
    settings: UserSettings,
    artworkCacheBytes: Long,
    settingsViewModel: SettingsViewModel,
    hiddenSongsCount: Int = 0,
    onOpenHiddenSongs: () -> Unit = {},
    isResettingPlayability: Boolean = false,
    playabilityResetStatus: String? = null
) {
    SettingsSectionCard(title = "Escaneo y Carpetas") {
        SettingSwitchRow(
            title = "Reescaneo automático al iniciar",
            subtitle = "Detecta nuevos archivos en tus carpetas SAF al abrir MuZicBit (diferido tras el primer frame)",
            checked = settings.autoScanOnLaunch,
            onCheckedChange = { settingsViewModel.setAutoScanOnLaunch(it) }
        )
        Text(
            text = "Para agregar o eliminar carpetas musicales y usar herramientas de diagnóstico (duplicados por hash, metadatos faltantes o archivos dañados), abre Biblioteca → Carpetas o Herramientas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Reproducción y compatibilidad",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "Re-evalúa canciones marcadas como no reproducibles usando la cabecera real del archivo (sin borrar favoritos, playlists ni historial).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = { settingsViewModel.resetNonPlayableSongs() },
            enabled = !isResettingPlayability,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_reset_non_playable_button")
        ) {
            if (isResettingPlayability) {
                ThinkingOrb(
                    state = OrbState.SHAPING,
                    size = 18.dp,
                    active = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Re-evaluando canciones...")
            } else {
                AppVectorIcon(AppIcon.REFRESH, contentDescription = null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Restablecer canciones no reproducibles")
            }
        }
        if (!playabilityResetStatus.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = playabilityResetStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }

    SettingsSectionCard(title = "Canciones ocultas") {
        Text(
            text = "Pistas quitadas de la biblioteca sin borrar sus archivos del almacenamiento.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (hiddenSongsCount == 1) "1 canción oculta" else "$hiddenSongsCount canciones ocultas",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            FilledTonalButton(
                onClick = onOpenHiddenSongs,
                modifier = Modifier.testTag("open_hidden_songs_button")
            ) {
                AppVectorIcon(AppIcon.VISIBILITY_OFF, contentDescription = null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Canciones ocultas")
            }
        }
    }

    SettingsSectionCard(title = "Vista de Detalle y Etiquetas") {
        Text(
            text = "Portada del detalle (Álbumes, Playlists, Artistas)",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "Elige entre portada hero grande estilo Metrolist o cabecera compacta.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailCoverStyle.entries.forEach { style ->
                FilterChip(
                    selected = settings.detailCoverStyle == style,
                    onClick = { settingsViewModel.setDetailCoverStyle(style) },
                    label = { Text(style.label) },
                    modifier = Modifier.testTag("detail_cover_${style.key}_chip")
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        SettingSwitchRow(
            title = "Mostrar badge de calidad",
            subtitle = "Muestra etiquetas como FLAC 24/96 en filas de biblioteca y pantallas de detalle",
            checked = settings.showQualityBadges,
            onCheckedChange = { settingsViewModel.setShowQualityBadges(it) },
            modifier = Modifier.testTag("show_quality_badges_switch")
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Índice alfabético (A–Z)",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "Superpuesto en el borde derecho sin restar espacio en listas largas (≥ 60 elementos).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AlphaIndexMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.alphaIndexMode == mode,
                    onClick = { settingsViewModel.setAlphaIndexMode(mode) },
                    label = { Text(mode.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("alpha_index_mode_${mode.key}_chip")
                )
            }
        }
    }

    SettingsSectionCard(title = "Calificaciones con estrellas") {
        SettingSwitchRow(
            title = "Permitir medias estrellas",
            subtitle = "Habilita pasos de 0.5 ★ (ej. 3.5, 4.5) al tocar la mitad izquierda de cada estrella",
            checked = settings.ratingSettings.allowHalfStars,
            onCheckedChange = { settingsViewModel.setAllowHalfStars(it) },
            modifier = Modifier.testTag("rating_half_stars_switch")
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Mostrar en filas de canciones",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "Elige si las estrellas se ocultan, se ven de forma discreta o completas en las listas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RatingDisplayMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.ratingSettings.rowDisplayMode == mode,
                    onClick = { settingsViewModel.setRatingDisplayMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("rating_display_${mode.key}_chip")
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        SettingSwitchRow(
            title = "Escribir calificación en etiquetas",
            subtitle = "Desactivado por defecto. Si se activa, guarda POPM (MP3) o RATING (FLAC) en el archivo sin alterar el resto de etiquetas",
            checked = settings.ratingSettings.writeRatingToFileTags,
            onCheckedChange = { settingsViewModel.setWriteRatingToFileTags(it) },
            modifier = Modifier.testTag("rating_write_tags_switch")
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        SettingSwitchRow(
            title = "Valoraciones y popularidad online (Opcional)",
            subtitle = "MusicBrainz, Discogs y Last.fm. Apagado por defecto; configura fuentes y caché en Ajustes → Servicios",
            checked = settings.onlineRatingSettings.enabled,
            onCheckedChange = { settingsViewModel.setOnlineRatingsEnabled(it) },
            modifier = Modifier.testTag("library_online_ratings_switch")
        )
    }

    SettingsSectionCard(title = "Memoria y Caché de Portadas") {
        val cacheMb = String.format(Locale.US, "%.1f MB", artworkCacheBytes / (1024.0 * 1024.0))
        Text(
            text = "Memoria de portadas",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "RAM asignada para portadas decodificadas en caché (RGB_565, buckets 128–900 px). Al deslizar sobre portadas ya vistas no se vuelve a abrir el audio.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ArtworkMemoryCacheMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.artworkMemoryCacheMode == mode,
                    onClick = { settingsViewModel.setArtworkMemoryCacheMode(mode) },
                    label = { Text(mode.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("artwork_memory_cache_${mode.key}_chip")
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Caché en disco: $cacheMb / ${settings.artworkDiskCacheMb} MB",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { settingsViewModel.clearArtworkCache() },
                modifier = Modifier.testTag("clear_artwork_cache_button")
            ) {
                AppVectorIcon(AppIcon.CLEANING_SERVICES, null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Limpiar caché")
            }
        }
    }

    SettingsSectionCard(title = "Codificación de etiquetas y letras") {
        Text(
            text = "Codificación de respaldo para etiquetas y letras antiguas",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "Se usa cuando un archivo ID3, Vorbis, WAV, AIFF o .lrc no es UTF-8 válido ni tiene BOM.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            com.example.text.TextFallbackEncoding.entries.forEach { enc ->
                FilterChip(
                    selected = settings.textFallbackEncoding == enc,
                    onClick = { settingsViewModel.setTextFallbackEncoding(enc) },
                    label = { Text(enc.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("text_fallback_${enc.key}_chip")
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Versión ID3 al reescribir MP3",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "ID3v2.3 (UTF-16) ofrece máxima compatibilidad; ID3v2.4 (UTF-8) es más moderno.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            com.example.text.Id3WriteVersion.entries.forEach { ver ->
                FilterChip(
                    selected = settings.id3WriteVersion == ver,
                    onClick = { settingsViewModel.setId3WriteVersion(ver) },
                    label = { Text(ver.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("id3_write_version_${ver.key}_chip")
                )
            }
        }
    }

    com.example.ui.components.MultiArtistSettingsCard(
        artistSettings = settings.artistSettings,
        onUpdateArtistSettings = { transform -> settingsViewModel.updateArtistSettings(transform) },
        onResetExceptions = { settingsViewModel.resetArtistExceptions() },
        onReanalyzeArtists = { settingsViewModel.reanalyzeMultiArtists() }
    )

    com.example.ui.components.EpSettingsCard(
        epSettings = settings.epSettings,
        onUpdateEpSettings = { transform -> settingsViewModel.updateEpSettings(transform) }
    )
}

@Composable
internal fun TerminalSettingsSubscreen(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel
) {
    var scriptInput by remember(settings.startupScriptName) { mutableStateOf(settings.startupScriptName) }

    SettingsSectionCard(title = "Script de inicio (.zx)") {
        Text(
            text = "Se ejecuta en segundo plano tras arrancar la interfaz (solo comandos seguros de MuZicBit).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = scriptInput,
                onValueChange = { scriptInput = it },
                label = { Text("Archivo .zx (o 'none')") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                val target = scriptInput.trim().ifBlank { "none" }
                settingsViewModel.setStartupScriptName(target)
            }) {
                Text("Guardar")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.startupScriptName.equals("startup.zx", ignoreCase = true),
                onClick = { settingsViewModel.setStartupScriptName("startup.zx") },
                label = { Text("startup.zx") }
            )
            FilterChip(
                selected = settings.startupScriptName.equals("none", ignoreCase = true) ||
                    settings.startupScriptName.isBlank(),
                onClick = { settingsViewModel.setStartupScriptName("none") },
                label = { Text("Desactivado (none)") }
            )
        }
    }

    SettingsSectionCard(title = "Estado de la Terminal") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppVectorIcon(AppIcon.TERMINAL, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = "Alias: ${settings.terminalAliases.size} • Macros: ${settings.macros.size} • Comandos personalizados: ${settings.customCommands.size}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            text = "Comandos rápidos útiles:\n" +
                "• ui effects <max|balanced|min|off> / ui haptics <on|off>\n" +
                "• icons style <minimal|modern|bold|sharp|custom> / icons color|stroke|fill|pack\n" +
                "• lyrics panel <half|large|full> / lyrics smooth <on|off> / lyrics scroll <slow|normal|fast>\n" +
                "• lyrics online <on|off|manual|auto-search|auto-upgrade|prefer-local|wifi on|off|upgrade|status>\n" +
                "• lyrics wordeffect <fill|glow|aura|lift|scale|vibration|wave>\n" +
                "• audio / device — diagnóstico de salida y perfiles DSP\n" +
                "• lab lufs / lab fps <on|off> — telemetría LUFS BS.1770 y FPS • scrobble export\n" +
                "• perf <on|off|status|mode <auto|max|balanced|low>|reset> — monitor JankStats y rendimiento\n" +
                "• lyrics latency [bt|speaker|wired|usb] <ms|reset> — compensación audio-visual de letras\n" +
                "• dj status|load|play|sync|rec|auto ... — consola y mezclas DJ BETA\n" +
                "• lastfm status|login|logout|sync|queue — estado, sesión y cola Last.fm\n" +
                "• safevolume status|on|off|cap <salida> <30-100>|preset <nombre>|stats — protección auditiva\n" +
                "• rate <1-5|0.5..5|clear|status> / ratings top|stats|export — estrellas offline",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BetaLabSettingsSubscreen(
    settings: UserSettings,
    capabilities: CapabilitySnapshot,
    currentSong: Song?,
    lufsTelemetry: LufsTelemetry,
    offlineLufsReport: OfflineLufsReport?,
    isAnalyzingLufs: Boolean,
    configSnapshots: List<ConfigSnapshotSummary>,
    persistedErrorCount: Int,
    settingsViewModel: SettingsViewModel,
    runWithBetaWarning: (String, () -> Unit) -> Unit,
    onPickConvolverIr: () -> Unit,
    onOpenLogsSheet: () -> Unit,
    onOpenDjConsole: (() -> Unit)? = null,
    onOpenThinkingOrbsGallery: () -> Unit = {}
) {
    val canLabLufs = capabilities.isEnabled(CapabilityIds.LAB_LUFS)
    val canLabConvolver = capabilities.isEnabled(CapabilityIds.LAB_CONVOLVER_IR)
    val canLabVis = capabilities.isEnabled(CapabilityIds.LAB_VISUALIZERS)
    val canLab = canLabLufs || canLabConvolver || canLabVis
    val canLogs = capabilities.isEnabled(CapabilityIds.LOGS_VIEWER)
    val canDevTools = capabilities.isEnabled(CapabilityIds.DEVELOPER_TOOLS)
    val isExperimentalMode = capabilities.mode.includes(ExperienceMode.EXPERIMENTAL)
    val isDjEnabled = capabilities.isEnabled(CapabilityIds.LAB_DJ_MODE)
    val isMixBuilderEnabled = capabilities.isEnabled(CapabilityIds.LAB_DJ_MIX_BUILDER)

    if (isExperimentalMode) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f)),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_dj_lab_section")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppVectorIcon(AppIcon.DJ, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Modo DJ & Constructor de Mezclas",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StabilityBadge(FeatureStability.BETA)
                        }
                        Text(
                            text = "Motor de audio 32-bit float propio separado del reproductor normal (no altera el EQ actual). Desactivado por defecto.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                SettingSwitchRow(
                    title = "Activar Consola DJ (BETA)",
                    subtitle = "Habilita doble deck, tempo/key-lock, beatgrid, SYNC, EQ/Kill, FX, loops y grabación en vivo",
                    checked = isDjEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            runWithBetaWarning(CapabilityIds.LAB_DJ_MODE) {
                                settingsViewModel.togglePluginCapability(CapabilityIds.LAB_DJ_MODE, true)
                            }
                        } else {
                            settingsViewModel.togglePluginCapability(CapabilityIds.LAB_DJ_MODE, false)
                        }
                    },
                    modifier = Modifier.testTag("lab_dj_mode_switch")
                )

                SettingSwitchRow(
                    title = "Constructor de Mezclas y AutoDJ (INESTABLE)",
                    subtitle = "Editor de línea temporal, mezclas armónicas automáticas y renderizado offline en servicio",
                    checked = isMixBuilderEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            runWithBetaWarning(CapabilityIds.LAB_DJ_MIX_BUILDER) {
                                settingsViewModel.togglePluginCapability(CapabilityIds.LAB_DJ_MIX_BUILDER, true)
                            }
                        } else {
                            settingsViewModel.togglePluginCapability(CapabilityIds.LAB_DJ_MIX_BUILDER, false)
                        }
                    },
                    modifier = Modifier.testTag("lab_dj_mix_builder_switch")
                )

                if (onOpenDjConsole != null) {
                    Button(
                        onClick = {
                            if (isDjEnabled) {
                                onOpenDjConsole()
                            } else {
                                runWithBetaWarning(CapabilityIds.LAB_DJ_MODE) {
                                    settingsViewModel.togglePluginCapability(CapabilityIds.LAB_DJ_MODE, true)
                                    onOpenDjConsole()
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lab_open_dj_console_button")
                    ) {
                        AppVectorIcon(AppIcon.DJ, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isDjEnabled) "Abrir Consola DJ" else "Activar y abrir Consola DJ (BETA)")
                    }
                }
            }
        }

        val isRealCrossfadeBeta = capabilities.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE)
        val isAutoMixBeta = capabilities.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS)
        val transition = settings.transition
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.40f)),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_transitions_beta_section")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppVectorIcon(AppIcon.AUTO_AWESOME, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Transiciones Avanzadas y AutoMix",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        StabilityBadge(FeatureStability.BETA)
                    }
                }
                SettingSwitchRow(
                    title = "Crossfade real superpuesto (BETA)",
                    subtitle = "Reproduce simultáneamente la pista saliente y la entrante con doble ExoPlayer y mezcla de igual potencia",
                    checked = isRealCrossfadeBeta,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            runWithBetaWarning(CapabilityIds.TRANSITION_REAL_CROSSFADE) {
                                settingsViewModel.togglePluginCapability(CapabilityIds.TRANSITION_REAL_CROSSFADE, true)
                            }
                        } else {
                            settingsViewModel.togglePluginCapability(CapabilityIds.TRANSITION_REAL_CROSSFADE, false)
                            if (transition.naturalMode == NaturalTransitionMode.REAL_CROSSFADE) {
                                settingsViewModel.setNaturalTransitionMode(NaturalTransitionMode.SIMPLE_FADE)
                            }
                        }
                    },
                    modifier = Modifier.testTag("lab_real_crossfade_switch")
                )
                SettingSwitchRow(
                    title = "Mezcla automática en playlists y cola (BETA)",
                    subtitle = "Analiza BPM, Camelot y energía para crear transiciones coherentes automáticamente",
                    checked = isAutoMixBeta,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            runWithBetaWarning(CapabilityIds.AUTO_MIX_PLAYLISTS) {
                                settingsViewModel.togglePluginCapability(CapabilityIds.AUTO_MIX_PLAYLISTS, true)
                            }
                        } else {
                            settingsViewModel.togglePluginCapability(CapabilityIds.AUTO_MIX_PLAYLISTS, false)
                        }
                    },
                    modifier = Modifier.testTag("lab_auto_mix_switch")
                )
                if (isAutoMixBeta) {
                    Text("Intensidad por defecto de Mezcla automática", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AutoMixIntensity.entries.forEach { level ->
                            FilterChip(
                                selected = transition.autoMixDefaultIntensity == level,
                                onClick = {
                                    settingsViewModel.setAutoMixDefaults(level, transition.autoMixMaxSeconds)
                                },
                                label = { Text(level.label) }
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Duración máxima AutoMix", style = MaterialTheme.typography.bodySmall)
                        Text("${transition.autoMixMaxSeconds} s", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = transition.autoMixMaxSeconds.toFloat(),
                        onValueChange = {
                            settingsViewModel.setAutoMixDefaults(
                                transition.autoMixDefaultIntensity,
                                it.roundToInt()
                            )
                        },
                        valueRange = 2f..16f,
                        steps = 13
                    )
                }
            }
        }
    }

    if (canLab) {
        val lab = settings.zephyrLab
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_zephyr_lab_section")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppVectorIcon(AppIcon.SCIENCE, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Zephyr Lab",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            StabilityBadge(FeatureStability.EXPERIMENTAL)
                        }
                        Text(
                            text = "Procesamiento experimental en coma flotante 32-bit offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (canLabLufs) {
                    SettingSwitchRow(
                        title = "Análisis LUFS en tiempo real (BS.1770)",
                        subtitle = "Calcula Momentáneo, Corto Plazo, Integrado y True Peak dBTP",
                        checked = lab.lufsAnalysisEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                runWithBetaWarning(CapabilityIds.LAB_LUFS) {
                                    settingsViewModel.updateZephyrLab { it.copy(lufsAnalysisEnabled = true) }
                                }
                            } else {
                                settingsViewModel.updateZephyrLab { it.copy(lufsAnalysisEnabled = false) }
                            }
                        }
                    )

                    if (lab.lufsAnalysisEnabled) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "M: %.1f LUFS  •  S: %.1f LUFS  •  I: %.1f LUFS  •  TP: %.1f dBTP",
                                        lufsTelemetry.momentaryLufs,
                                        lufsTelemetry.shortTermLufs,
                                        lufsTelemetry.integratedLufs,
                                        lufsTelemetry.truePeakDbTp
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "También visible en vivo en Reproduciendo ahora y con el comando 'lab lufs'.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            runWithBetaWarning(CapabilityIds.LAB_LUFS) {
                                settingsViewModel.analyzeCurrentTrackLufs()
                            }
                        },
                        enabled = !isAnalyzingLufs && currentSong != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lab_analyze_track_lufs_button")
                    ) {
                        Text(
                            if (isAnalyzingLufs) "Analizando pista completa..."
                            else "Analizar pista actual (LUFS completo offline)"
                        )
                    }
                    if (isAnalyzingLufs) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ThinkingOrb(
                                state = OrbState.SOLVING,
                                size = 24.dp,
                                active = true
                            )
                            LinearProgressIndicator(modifier = Modifier.weight(1f))
                        }
                    }
                    offlineLufsReport?.let { rep ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Reporte completo • Integrado: %.1f LUFS | Corto máx: %.1f LUFS | True Peak: %.2f dBTP | Rango dinámico: %.1f LU (%d Hz, %d ch)",
                                    rep.integratedLufs,
                                    rep.shortTermMaxLufs,
                                    rep.truePeakDbTp,
                                    rep.dynamicRangeLu,
                                    rep.sampleRateHz,
                                    rep.channelCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (canLabConvolver || canLabVis) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    }
                }

                if (canLabConvolver) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Convolver IR", style = MaterialTheme.typography.labelLarge)
                        StabilityBadge(FeatureStability.EXPERIMENTAL)
                    }
                    SettingSwitchRow(
                        title = "Convolver acústico con respuestas IR",
                        subtitle = "Carga archivos .wav reales o presets acústicos por FFT particionada",
                        checked = lab.convolverEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                    settingsViewModel.updateZephyrLab { it.copy(convolverEnabled = true) }
                                }
                            } else {
                                settingsViewModel.updateZephyrLab { it.copy(convolverEnabled = false) }
                            }
                        }
                    )
                    Text(
                        text = "Impulso activo: ${lab.convolverIrName}" +
                            if (lufsTelemetry.irSampleCount > 0) " (${lufsTelemetry.irSampleCount} muestras @ ${lufsTelemetry.irSampleRateHz} Hz)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                    onPickConvolverIr()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lab_load_ir_wav_button")
                        ) {
                            AppVectorIcon(AppIcon.UPLOAD_FILE, null, size = 16.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cargar .wav IR")
                        }
                        if (lab.convolverIrUri.isNotBlank()) {
                            OutlinedButton(onClick = { settingsViewModel.clearConvolverIr() }) {
                                Text("Quitar IR")
                            }
                        }
                    }
                    Text("Presets IR integrados:", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = lab.convolverIrUri == "builtin://room",
                            onClick = {
                                runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                    settingsViewModel.loadSyntheticConvolverIr("room")
                                }
                            },
                            label = { Text("Estudio cercano") }
                        )
                        FilterChip(
                            selected = lab.convolverIrUri == "builtin://hall",
                            onClick = {
                                runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                    settingsViewModel.loadSyntheticConvolverIr("hall")
                                }
                            },
                            label = { Text("Sala sinfónica") }
                        )
                        FilterChip(
                            selected = lab.convolverIrUri == "builtin://warm",
                            onClick = {
                                runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                    settingsViewModel.loadSyntheticConvolverIr("warm")
                                }
                            },
                            label = { Text("Calidez analógica") }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Mezcla Dry / Wet", style = MaterialTheme.typography.bodyMedium)
                        Text("${lab.convolverMixPercent}%", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = lab.convolverMixPercent.toFloat(),
                        onValueChange = { m ->
                            settingsViewModel.updateZephyrLab { it.copy(convolverMixPercent = m.roundToInt().coerceIn(0, 100)) }
                        },
                        valueRange = 0f..100f
                    )
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Preamp del Convolver", style = MaterialTheme.typography.bodyMedium)
                        Text(String.format(Locale.US, "%+.1f dB", lab.convolverPreampDb), color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = lab.convolverPreampDb,
                        onValueChange = { pDb ->
                            settingsViewModel.updateZephyrLab { it.copy(convolverPreampDb = pDb.coerceIn(-12f, 12f)) }
                        },
                        valueRange = -12f..12f
                    )

                    if (canLabVis) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    }
                }

                if (canLabVis) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Visualizador en Reproduciendo ahora", style = MaterialTheme.typography.labelLarge)
                        StabilityBadge(FeatureStability.BETA)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExperimentalVisualizerStyle.entries.forEach { vis ->
                            FilterChip(
                                selected = lab.experimentalVisualizerStyle == vis,
                                onClick = {
                                    if (vis == ExperimentalVisualizerStyle.SPECTRUM) {
                                        settingsViewModel.updateZephyrLab { it.copy(experimentalVisualizerStyle = vis) }
                                    } else {
                                        runWithBetaWarning(CapabilityIds.LAB_VISUALIZERS) {
                                            settingsViewModel.updateZephyrLab { it.copy(experimentalVisualizerStyle = vis) }
                                        }
                                    }
                                },
                                label = { Text(vis.label) }
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SettingSwitchRow(
                    title = "Medidor FPS en panel de letras",
                    subtitle = "Muestra cuadros por segundo (FPS) y ms de cuadro en vivo sobre las letras",
                    checked = lab.lyricsFpsMeterEnabled,
                    onCheckedChange = { enabled ->
                        settingsViewModel.updateZephyrLab { it.copy(lyricsFpsMeterEnabled = enabled) }
                    },
                    modifier = Modifier.testTag("lab_lyrics_fps_meter_switch")
                )
                SettingSwitchRow(
                    title = "Depurar letras",
                    subtitle = "Superpone reloj suave, índice de línea/palabra, rango ms, diferencia de muestreo y botón para copiar diagnóstico",
                    checked = lab.lyricsDebugOverlayEnabled,
                    onCheckedChange = { enabled ->
                        settingsViewModel.updateZephyrLab { it.copy(lyricsDebugOverlayEnabled = enabled) }
                    },
                    modifier = Modifier.testTag("lab_lyrics_debug_overlay_switch")
                )
                val labWordOffset = settings.lyrics.wordOffsetMs.coerceIn(-300, 300)
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Adelanto de palabras", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = "Ajuste fino (-300 a +300 ms) solo para resaltado por palabra, independiente de línea y latencia",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (labWordOffset > 0) "+${labWordOffset} ms" else "$labWordOffset ms",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Slider(
                    value = labWordOffset.toFloat(),
                    onValueChange = { v ->
                        settingsViewModel.setLyricsWordOffsetMs(v.roundToInt().coerceIn(-300, 300))
                    },
                    valueRange = -300f..300f,
                    modifier = Modifier.testTag("lab_word_offset_slider")
                )
                if (labWordOffset != 0) {
                    OutlinedButton(
                        onClick = { settingsViewModel.setLyricsWordOffsetMs(0) },
                        modifier = Modifier.testTag("lab_word_offset_reset_button")
                    ) {
                        Text("Restablecer adelanto de palabras (0 ms)")
                    }
                }
            }
        }
    }

    PerformanceDiagnosticsSectionCard(
        settings = settings,
        settingsViewModel = settingsViewModel
    )

    ArtworkCacheDiagnosticsLabCard(
        settings = settings,
        settingsViewModel = settingsViewModel
    )

    ThinkingOrbsLabEntryCard(
        onOpenGallery = onOpenThinkingOrbsGallery
    )

    if (canDevTools) {
        CapabilityDeveloperInspectorCard(
            capabilities = capabilities,
            snapshots = configSnapshots,
            persistedErrorCount = persistedErrorCount,
            onToggleCapability = { desc, enabled ->
                if (enabled && capabilities.requiresWarning(desc.id)) {
                    runWithBetaWarning(desc.id) {
                        settingsViewModel.togglePluginCapability(desc.id, true)
                    }
                } else {
                    settingsViewModel.togglePluginCapability(desc.id, enabled)
                }
            },
            onSaveSnapshot = { settingsViewModel.saveManualConfigSnapshot() },
            onRestoreSnapshot = { id -> settingsViewModel.restoreConfigSnapshot(id) },
            onOpenLogsViewer = if (canLogs) onOpenLogsSheet else null
        )
    } else if (canLogs) {
        SettingsSectionCard(title = "Visor de registros (Logs)") {
            OutlinedButton(onClick = onOpenLogsSheet, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir visor de logs en tiempo real")
            }
        }
    }
}

@Composable
private fun ArtworkCacheDiagnosticsLabCard(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel
) {
    val metrics by settingsViewModel.artworkCacheMetrics.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        settingsViewModel.refreshArtworkCacheMetrics()
    }
    val diskMb = String.format(Locale.US, "%.2f", metrics.diskBytes / (1024.0 * 1024.0))
    val maxMb = String.format(Locale.US, "%.0f", metrics.maxDiskBytes / (1024.0 * 1024.0))

    SettingsSectionCard(
        title = "Caché de portadas",
        modifier = Modifier.testTag("lab_artwork_cache_card")
    ) {
        Text(
            text = "Métricas en vivo de memoria RAM (${settings.artworkMemoryCacheMode.percent}%), miniaturas en disco LRU y extracciones.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(10.dp)
            ) {
                Text(
                    text = String.format(
                        Locale.US,
                        "RAM: %d aciertos • %d fallos (%.1f%%)",
                        metrics.memoryHits,
                        metrics.memoryMisses,
                        metrics.memoryHitRatePercent
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Disco: %d aciertos (%d sin portada) • %d fallos (%.1f%%)",
                        metrics.diskHits,
                        metrics.negativeHits,
                        metrics.diskMisses,
                        metrics.diskHitRatePercent
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Extracción: %.1f ms prom • %.0f / min • %d total",
                        metrics.avgExtractionMs,
                        metrics.extractionsPerMinute,
                        metrics.totalExtractions
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Tamaño en disco: $diskMb / $maxMb MB (${metrics.thumbnailFileCount} miniaturas, ${metrics.negativeEntryCount} negativas)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = { settingsViewModel.refreshArtworkCacheMetrics() },
                modifier = Modifier
                    .weight(1f)
                    .testTag("lab_artwork_cache_refresh_button")
            ) {
                Text("Actualizar")
            }
            FilledTonalButton(
                onClick = { settingsViewModel.clearArtworkCache() },
                modifier = Modifier
                    .weight(1f)
                    .testTag("lab_artwork_cache_clear_button")
            ) {
                Text("Vaciar caché")
            }
        }
    }
}

@Composable
private fun ThinkingOrbsLabEntryCard(
    onOpenGallery: () -> Unit
) {
    SettingsSectionCard(
        title = "Thinking Orbs (Zephyr Lab)",
        modifier = Modifier.testTag("lab_thinking_orbs_entry_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ThinkingOrb(
                state = OrbState.WORKING,
                size = 32.dp,
                active = true
            )
            Text(
                text = "Explora los 9 orbes 3D en tamaño grande (64 dp) y pequeño (20 dp), velocidad, acento y movimiento.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedButton(
            onClick = onOpenGallery,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lab_open_thinking_orbs_gallery_button")
        ) {
            Text("Abrir galería Thinking Orbs")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThinkingOrbsLabScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bottomOverlayPadding = LocalBottomOverlayPadding.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("lab_thinking_orbs_screen")
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "Thinking Orbs",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("thinking_orbs_gallery_back_button")
                ) {
                    AppVectorIcon(
                        icon = AppIcon.ARROW_BACK,
                        contentDescription = "Volver a Zephyr Lab"
                    )
                }
            },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        )
        ThinkingOrbsGallery(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = bottomOverlayPadding)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformanceDiagnosticsSectionCard(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel
) {
    val lab = settings.zephyrLab
    val perfSnap by settingsViewModel.performanceSnapshot.collectAsStateWithLifecycle()

    SettingsSectionCard(title = "Rendimiento y Fluidez (JankStats)") {
        Text(
            text = "Modo rendimiento",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = lab.performanceMode.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PerformanceMode.entries.forEach { mode ->
                FilterChip(
                    selected = lab.performanceMode == mode,
                    onClick = { settingsViewModel.setPerformanceMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("lab_perf_mode_${mode.key}")
                )
            }
        }
        SettingSwitchRow(
            title = "Superposición FPS / JankStats",
            subtitle = "Muestra un indicador compacto de FPS, ms por fotograma y cuadros con jank",
            checked = lab.perfMonitorEnabled,
            onCheckedChange = { settingsViewModel.setPerfMonitorEnabled(it) },
            modifier = Modifier.testTag("lab_perf_hud_switch")
        )
        val caps = LocalCapabilities.current
        if (caps.mode.includes(ExperienceMode.EXPERIMENTAL)) {
            SettingSwitchRow(
                title = "Depurar insets",
                subtitle = "Superposición con valores en vivo de teclado, barras y margen del compositor del Asistente (solo Experimental)",
                checked = lab.debugInsetsOverlayEnabled,
                onCheckedChange = { settingsViewModel.setDebugInsetsOverlayEnabled(it) },
                modifier = Modifier.testTag("lab_debug_insets_switch")
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(10.dp)
            ) {
                Text(
                    text = String.format(
                        Locale.US,
                        "%d FPS • Promedio %.1f ms • p95 %.1f ms • Jank: %d/%d cuadros",
                        perfSnap.fps,
                        perfSnap.avgFrameMs,
                        perfSnap.p95FrameMs,
                        perfSnap.jankFrames,
                        perfSnap.totalFrames
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                perfSnap.autoDowngradedEffectsLevel?.let { level ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Degradado automático: ${level.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { settingsViewModel.resetAutoPerformanceDowngrade() },
                            modifier = Modifier.testTag("lab_perf_reset_downgrade_button")
                        ) {
                            Text("Restablecer")
                        }
                    }
                }
            }
        }
        var showPerfReport by remember { mutableStateOf(false) }
        OutlinedButton(
            onClick = { showPerfReport = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lab_perf_report_button")
        ) {
            AppVectorIcon(AppIcon.SPEED, contentDescription = null, size = 18.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Informe de rendimiento (Top 10 rutas)", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showPerfReport) {
            val report = remember(perfSnap.totalFrames) { settingsViewModel.topSlowestRoutes(10) }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showPerfReport = false },
                title = { Text("Informe de rendimiento") },
                text = {
                    if (report.isEmpty()) {
                        Text("Aún no hay muestras suficientes por pantalla. Navega por la app y vuelve a abrir el informe.")
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            report.forEachIndexed { idx, stat ->
                                val jankPct = if (stat.totalFrames > 0L) {
                                    stat.jankFrames * 100f / stat.totalFrames.toFloat()
                                } else 0f
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = "${idx + 1}. ${stat.route}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "Promedio %.1f ms • p95 %.1f ms • Jank %d/%d (%.1f%%)",
                                                stat.avgFrameMs,
                                                stat.p95FrameMs,
                                                stat.jankFrames,
                                                stat.totalFrames,
                                                jankPct
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showPerfReport = false }) { Text("Cerrar") }
                }
            )
        }
    }
}

@Composable
internal fun BackupAndDataSettingsSubscreen(
    canBackup: Boolean,
    backupStatus: String?,
    localBackups: List<String>,
    scrobbleCount: Int,
    artworkCacheBytes: Long,
    settingsViewModel: SettingsViewModel,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onExportScrobblerLog: () -> Unit
) {
    if (canBackup) {
        SettingsSectionCard(title = "Respaldo y Restauración JSON") {
            Text(
                text = "Exporta e importa tus ajustes, nivel de animaciones, presets de letras, ecualizador, playlists manuales, playlists inteligentes, favoritos y sencillos en JSON offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!backupStatus.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = backupStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onExportJson,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_backup_button")
                ) {
                    AppVectorIcon(AppIcon.DOWNLOAD, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Exportar JSON")
                }
                OutlinedButton(
                    onClick = onImportJson,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_backup_button")
                ) {
                    AppVectorIcon(AppIcon.UPLOAD_FILE, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Importar JSON")
                }
            }

            OutlinedButton(
                onClick = { settingsViewModel.createLocalBackup() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_local_backup_button")
            ) {
                AppVectorIcon(AppIcon.BACKUP, null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Crear copia rápida interna")
            }

            if (localBackups.isNotEmpty()) {
                Text("Copias internas recientes:", style = MaterialTheme.typography.labelMedium)
                localBackups.take(3).forEach { fileName ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = fileName,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { settingsViewModel.restoreLocalBackup(fileName) }) {
                            AppVectorIcon(AppIcon.RESTORE, null, size = 16.dp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Restaurar")
                        }
                    }
                }
            }
        }

        SettingsSectionCard(title = "Memoria y Caché de Portadas") {
            val cacheMb = String.format(Locale.US, "%.1f MB", artworkCacheBytes / (1024.0 * 1024.0))
            Text(
                text = "Portadas reducidas automáticamente (RGB_565 ≤900px) con caché LRU en RAM y disco.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Caché en disco: $cacheMb", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                OutlinedButton(
                    onClick = { settingsViewModel.clearArtworkCache() },
                    modifier = Modifier.testTag("clear_artwork_cache_button")
                ) {
                    AppVectorIcon(AppIcon.CLEANING_SERVICES, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Limpiar caché")
                }
            }
        }
    }

    SettingsSectionCard(title = "Scrobbles Offline (.scrobbler.log)") {
        Text(
            text = "Guarda cada reproducción válida localmente sin conexión y expórtala en formato estándar .scrobbler.log (Last.fm / Libre.fm).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Scrobbles registrados: $scrobbleCount",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onExportScrobblerLog,
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_export_scrobble_button")
            ) {
                AppVectorIcon(AppIcon.DOWNLOAD, null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Exportar .scrobbler.log")
            }
            OutlinedButton(
                onClick = { settingsViewModel.exportScrobblerLogInternal() },
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_export_scrobble_internal_button")
            ) {
                AppVectorIcon(AppIcon.BACKUP, null, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copia interna")
            }
        }
    }
}

@Composable
internal fun AboutSettingsSubscreen(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    appUpdateUiState: AppUpdateUiState = AppUpdateUiState(),
    updateConfigFeedback: String? = null,
    canAdvancedUpdates: Boolean = false,
    onOpenProprietaryLicense: () -> Unit,
    onOpenThirdPartyLicenses: () -> Unit
) {
    AboutSettingsSubscreenContent(
        settings = settings,
        appUpdateUiState = appUpdateUiState,
        updateConfigFeedback = updateConfigFeedback,
        canAdvancedUpdates = canAdvancedUpdates,
        onOpenProprietaryLicense = onOpenProprietaryLicense,
        onOpenThirdPartyLicenses = onOpenThirdPartyLicenses,
        onClearUpdateFeedback = { settingsViewModel.clearUpdateConfigFeedback() },
        onCheckUpdatesNow = { settingsViewModel.checkForUpdatesNow() },
        onOpenUpdateDialog = { settingsViewModel.openUpdatePromptDialog() },
        onSetUpdateEnabled = { settingsViewModel.setUpdateCheckEnabled(it) },
        onSetUpdateIntervalHours = { settingsViewModel.setUpdateIntervalHours(it) },
        onSetUpdateWifiOnly = { settingsViewModel.setUpdateWifiOnly(it) },
        onSetWeeklyNotifications = { settingsViewModel.setUpdateWeeklyNotificationsEnabled(it) },
        onNotificationPermissionDenied = { settingsViewModel.notifyNotificationPermissionDeniedForUpdates() },
        onSetCustomUrl = { settingsViewModel.setUpdateCustomUrl(it) },
        onSetShowLicenseOnFirstLaunch = { settingsViewModel.setShowLicenseOnFirstLaunch(it) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AboutSettingsSubscreenContent(
    settings: UserSettings,
    appUpdateUiState: AppUpdateUiState = AppUpdateUiState(),
    updateConfigFeedback: String? = null,
    canAdvancedUpdates: Boolean = false,
    onOpenProprietaryLicense: () -> Unit,
    onOpenThirdPartyLicenses: () -> Unit,
    onClearUpdateFeedback: () -> Unit = {},
    onCheckUpdatesNow: () -> Unit = {},
    onOpenUpdateDialog: () -> Unit = {},
    onSetUpdateEnabled: (Boolean) -> Unit = {},
    onSetUpdateIntervalHours: (Int) -> Unit = {},
    onSetUpdateWifiOnly: (Boolean) -> Unit = {},
    onSetWeeklyNotifications: (Boolean) -> Unit = {},
    onNotificationPermissionDenied: () -> Unit = {},
    onSetCustomUrl: (String) -> Unit = {},
    onSetShowLicenseOnFirstLaunch: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val updateCfg = settings.appUpdate
    var customUrlInput by rememberSaveable(updateCfg.customVersionUrl) {
        mutableStateOf(updateCfg.effectiveVersionUrl)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onSetWeeklyNotifications(true)
        } else {
            onSetWeeklyNotifications(false)
            onNotificationPermissionDenied()
        }
    }

    SettingsSectionCard(title = "Acerca de / Créditos") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppVectorIcon(AppIcon.INFO, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = "Maked by: Zephyr",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("credits_text")
                )
                Text(
                    text = "© 2026 Zephyr. Todos los derechos reservados.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("credits_copyright_text")
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "MuZicBit v${BuildConfig.VERSION_NAME} (código ${appUpdateUiState.installedVersionCode}) • Motor Media3 32-bit Float • Software propietario (distribución oficial desde el sitio web)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("about_version_text")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = OFFLINE_OPTIONAL_DISCLOSURE,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("about_offline_disclosure")
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = LASTFM_PRIVACY_DISCLOSURE,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("about_lastfm_privacy_notice")
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Protección auditiva: " + com.example.model.HEARING_PROTECTION_DISCLAIMER,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("about_hearing_protection_notice")
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Asistente IA (BETA): " + com.example.model.AI_BETA_WARNING_MESSAGE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("about_ai_privacy_notice")
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedButton(
            onClick = onOpenProprietaryLicense,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("about_license_button")
        ) {
            AppVectorIcon(AppIcon.GAVEL, contentDescription = null, size = 18.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Licencia de MuZicBit")
        }
        OutlinedButton(
            onClick = onOpenThirdPartyLicenses,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("about_third_party_licenses_button")
        ) {
            AppVectorIcon(AppIcon.DESCRIPTION, contentDescription = null, size = 18.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Licencias de terceros (${com.example.model.LicenseCatalog.allThirdPartyNotices.size})")
        }
    }

    SettingsSectionCard(title = "Actualizaciones") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Versión instalada: v${appUpdateUiState.installedVersionName} (código ${appUpdateUiState.installedVersionCode})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("about_installed_version")
                )
                val cached = appUpdateUiState.availableManifest ?: appUpdateUiState.cachedManifest
                val availableLabel = if (cached != null) {
                    val datePart = if (cached.releasedAt.isNotBlank()) " • ${cached.releasedAt}" else ""
                    "Versión disponible: v${cached.versionName} (código ${cached.versionCode}) • ${cached.formattedSize()}$datePart"
                } else {
                    "Versión disponible: sin consultar aún"
                }
                Text(
                    text = availableLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("about_available_version")
                )
            }
            if (appUpdateUiState.hasDiscreteBadge && appUpdateUiState.availableManifest != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("about_update_badge")
                ) {
                    Text(
                        text = "Nueva v${appUpdateUiState.availableManifest.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        val combinedFeedback = updateConfigFeedback
            ?: appUpdateUiState.errorMessage
            ?: appUpdateUiState.statusMessage
        val isFeedbackError = appUpdateUiState.errorMessage != null && updateConfigFeedback == null

        combinedFeedback?.let { msg ->
            Surface(
                color = if (isFeedbackError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_update_feedback")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isFeedbackError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearUpdateFeedback) {
                        Text("OK")
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = onCheckUpdatesNow,
                enabled = !appUpdateUiState.isChecking,
                modifier = Modifier
                    .weight(1f)
                    .testTag("about_check_updates_now_button")
            ) {
                if (appUpdateUiState.isChecking) {
                    ThinkingOrb(
                        state = OrbState.CONNECTING,
                        size = 18.dp,
                        active = true
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Buscando...")
                } else {
                    AppVectorIcon(AppIcon.REFRESH, contentDescription = null, size = 18.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Buscar actualizaciones ahora")
                }
            }
        }

        if (appUpdateUiState.availableManifest != null) {
            OutlinedButton(
                onClick = onOpenUpdateDialog,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_open_update_dialog_button")
            ) {
                AppVectorIcon(AppIcon.CLOUD_DOWNLOAD, contentDescription = null, size = 18.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Ver detalles y descargar v${appUpdateUiState.availableManifest.versionName}")
            }
        }

        HorizontalDivider()

        SettingSwitchRow(
            title = "Comprobar al abrir la app",
            subtitle = "Consulta simple HTTPS sin cookies ni datos personales.",
            checked = updateCfg.enabled,
            onCheckedChange = onSetUpdateEnabled,
            modifier = Modifier.testTag("about_update_enabled_switch")
        )

        if (updateCfg.enabled) {
            Text(
                text = "Frecuencia de comprobación",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ALLOWED_UPDATE_INTERVAL_HOURS.forEach { hours ->
                    val label = if (hours >= 24 && hours % 24 == 0) {
                        val days = hours / 24
                        if (days == 1) "24 h" else "$days días"
                    } else {
                        "$hours h"
                    }
                    FilterChip(
                        selected = updateCfg.checkIntervalHours == hours,
                        onClick = { onSetUpdateIntervalHours(hours) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("about_update_interval_$hours")
                    )
                }
            }
        }

        SettingSwitchRow(
            title = "Solo Wi-Fi",
            subtitle = "Evita consultar o descargar actualizaciones usando datos móviles.",
            checked = updateCfg.wifiOnly,
            onCheckedChange = onSetUpdateWifiOnly,
            modifier = Modifier.testTag("about_update_wifi_only_switch")
        )

        SettingSwitchRow(
            title = "Notificación semanal en segundo plano",
            subtitle = "Desactivada por defecto. Solo solicita permiso de notificaciones si la activas.",
            checked = updateCfg.weeklyNotificationsEnabled,
            onCheckedChange = { enable ->
                if (!enable) {
                    onSetWeeklyNotifications(false)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val hasPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasPermission) {
                        onSetWeeklyNotifications(true)
                    } else {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                } else {
                    onSetWeeklyNotifications(true)
                }
            },
            modifier = Modifier.testTag("about_update_weekly_notif_switch")
        )

        if (canAdvancedUpdates) {
            HorizontalDivider()
            Text(
                text = "Origen de versión HTTPS (Modo Avanzado)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedTextField(
                value = customUrlInput,
                onValueChange = { customUrlInput = it },
                singleLine = true,
                label = { Text("URL de version.json (HTTPS)") },
                placeholder = { Text(DEFAULT_UPDATE_VERSION_URL) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_update_custom_url_input")
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { onSetCustomUrl(customUrlInput) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("about_update_save_url_button")
                ) {
                    Text("Guardar URL")
                }
                OutlinedButton(
                    onClick = {
                        customUrlInput = DEFAULT_UPDATE_VERSION_URL
                        onSetCustomUrl(DEFAULT_UPDATE_VERSION_URL)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("about_update_reset_url_button")
                ) {
                    Text("Restablecer")
                }
            }
        }
    }

    SettingsSectionCard(title = "Opciones de licencia") {
        SettingSwitchRow(
            title = "Mostrar licencia al primer inicio",
            subtitle = "Solicita aceptar la licencia propietaria al iniciar por primera vez (desactivado por defecto).",
            checked = settings.showLicenseOnFirstLaunch,
            onCheckedChange = onSetShowLicenseOnFirstLaunch,
            modifier = Modifier.testTag("about_first_launch_license_switch")
        )
    }

    SettingsSectionCard(title = "Licencias de fuentes incluidas") {
        BuiltInFontCatalog.licenseNotices.forEach { notice ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${notice.familyName} — ${notice.licenseName}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = notice.notes,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
