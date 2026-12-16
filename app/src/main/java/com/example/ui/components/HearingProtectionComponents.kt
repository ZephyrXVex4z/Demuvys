// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppIcon
import com.example.model.AudioOutputDeviceType
import com.example.model.CapLimitPrompt
import com.example.model.DailyExposureRecord
import com.example.model.ExposureAlertPrompt
import com.example.model.ExposureStatsState
import com.example.model.HEARING_PROTECTION_DISCLAIMER
import com.example.model.HearingProtectionCodec
import com.example.model.HearingProtectionUiState
import com.example.model.PinHashHelper
import com.example.model.SafeVolumePreset
import com.example.model.VolumeBand
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HearingProtectionDisclaimerBanner(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .testTag("hearing_protection_disclaimer")
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            AppVectorIcon(
                icon = AppIcon.INFO,
                contentDescription = "Aviso de estimación",
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                size = 18.dp
            )
            Text(
                text = HEARING_PROTECTION_DISCLAIMER,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

/**
 * Control de volumen integrado en el reproductor con marcador del límite activo
 * y zona superior sombreada/bloqueada cuando la protección está armada.
 */
@Composable
fun PlayerVolumeLimitBar(
    hpState: HearingProtectionUiState,
    hapticsEnabled: Boolean,
    onSetVolumePercent: (Int) -> Unit,
    onRequestOverride: () -> Unit,
    onCancelOverride: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val cap = hpState.activeCapPercent.coerceIn(30, 100)
    val isArmed = hpState.isLimitArmed
    val currentPct = hpState.currentVolumePercent.coerceIn(0, 100)
    var barWidthPx by remember { mutableFloatStateOf(1f) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val blockedFill = MaterialTheme.colorScheme.error.copy(alpha = 0.22f)
    val blockedLine = MaterialTheme.colorScheme.error

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("player_volume_limit_bar")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val volIcon = when {
                        currentPct <= 0 -> AppIcon.VOLUME_OFF
                        currentPct < 45 -> AppIcon.VOLUME_DOWN
                        else -> AppIcon.VOLUME_UP
                    }
                    AppVectorIcon(
                        icon = volIcon,
                        contentDescription = "Volumen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 18.dp
                    )
                    Text(
                        text = "Volumen: $currentPct%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("player_volume_percent_text")
                    )
                    Text(
                        text = "• ${hpState.activeDeviceType.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when {
                    hpState.isOverrideActive -> {
                        val remSec = (hpState.overrideRemainingMs / 1000L).toInt().coerceAtLeast(1)
                        val m = remSec / 60
                        val s = remSec % 60
                        TextButton(
                            onClick = onCancelOverride,
                            modifier = Modifier.testTag("player_cancel_override_button")
                        ) {
                            Text(
                                text = String.format(Locale.US, "+10m (%d:%02d) • Reactivar", m, s),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    isArmed -> {
                        Text(
                            text = "Tope $cap%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("player_volume_cap_label")
                        )
                    }
                    else -> {
                        Text(
                            text = if (hpState.settings.enabled) "100%" else "Sin límite",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(isArmed, cap) {
                        detectTapGestures { offset ->
                            val pct = ((offset.x / barWidthPx) * 100f).roundToInt().coerceIn(0, 100)
                            if (hapticsEnabled && isArmed && pct > cap) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            onSetVolumePercent(pct)
                        }
                    }
                    .pointerInput(isArmed, cap) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val pct = ((change.position.x / barWidthPx) * 100f).roundToInt().coerceIn(0, 100)
                            onSetVolumePercent(pct)
                        }
                    }
                    .testTag("player_volume_slider_canvas")
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val trackHeight = 10.dp.toPx()
                    val cy = size.height / 2f
                    val topY = cy - trackHeight / 2f
                    val radius = trackHeight / 2f

                    // Fondo completo
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(0f, topY),
                        size = Size(size.width, trackHeight),
                        cornerRadius = CornerRadius(radius, radius)
                    )

                    // Zona superior bloqueada
                    if (isArmed && cap < 100) {
                        val capX = (cap / 100f) * size.width
                        val blockedWidth = (size.width - capX).coerceAtLeast(0f)
                        drawRoundRect(
                            color = blockedFill,
                            topLeft = Offset(capX, topY),
                            size = Size(blockedWidth, trackHeight),
                            cornerRadius = CornerRadius(radius, radius)
                        )
                        // Rayado diagonal dentro de la zona bloqueada
                        var sx = capX + 4.dp.toPx()
                        val step = 8.dp.toPx()
                        while (sx < size.width - 2.dp.toPx()) {
                            drawLine(
                                color = blockedLine.copy(alpha = 0.35f),
                                start = Offset(sx, topY + trackHeight),
                                end = Offset((sx + 5.dp.toPx()).coerceAtMost(size.width), topY),
                                strokeWidth = 1.5.dp.toPx()
                            )
                            sx += step
                        }
                    }

                    // Nivel activo
                    val activeFraction = (currentPct / 100f).coerceIn(0f, 1f)
                    val activeWidth = (activeFraction * size.width).coerceAtLeast(0f)
                    val activeFill = if (hpState.isOverrideActive) tertiaryColor else primaryColor
                    if (activeWidth > 0f) {
                        drawRoundRect(
                            color = activeFill,
                            topLeft = Offset(0f, topY),
                            size = Size(activeWidth, trackHeight),
                            cornerRadius = CornerRadius(radius, radius)
                        )
                    }

                    // Línea marcadora del límite
                    if (isArmed && cap < 100) {
                        val capX = (cap / 100f) * size.width
                        drawLine(
                            color = blockedLine,
                            start = Offset(capX, cy - 11.dp.toPx()),
                            end = Offset(capX, cy + 11.dp.toPx()),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Indicador circular del volumen actual
                    val thumbX = activeWidth.coerceIn(7.dp.toPx(), size.width - 7.dp.toPx())
                    drawCircle(
                        color = activeFill,
                        radius = 7.dp.toPx(),
                        center = Offset(thumbX, cy)
                    )
                }
            }

            if (hpState.pendingCapPrompt != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("player_cap_active_notice")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Límite de protección activo",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Tope ${hpState.pendingCapPrompt.capPercent}% en ${hpState.pendingCapPrompt.deviceType.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        FilledTonalButton(
                            onClick = onRequestOverride,
                            modifier = Modifier.testTag("player_allow_10min_button")
                        ) {
                            Text("Permitir 10 minutos más", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafeVolumePresetSheet(
    hpState: HearingProtectionUiState,
    onSelectPreset: (SafeVolumePreset) -> Unit,
    onRequestTenMinOverride: () -> Unit,
    onCancelOverride: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = hpState.settings
    ZephyrModalBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppVectorIcon(
                    icon = if (s.enabled) AppIcon.SECURITY else AppIcon.SHIELD_OFF,
                    contentDescription = "Volumen seguro",
                    tint = if (s.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 24.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Volumen seguro",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${hpState.activeDeviceName} • Volumen ${hpState.currentVolumePercent}% • Tope ${hpState.activeCapPercent}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (s.enabled && hpState.digitalAttenuationDb < -0.05f) {
                Text(
                    text = "Techo digital (${String.format(Locale.US, "%.1f", s.digitalCeilingDb)} dBFS): atenuando ${String.format(Locale.US, "%.1f", hpState.digitalAttenuationDb)} dB en ExoPlayer.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            listOf(SafeVolumePreset.SAFE, SafeVolumePreset.BALANCED, SafeVolumePreset.UNLIMITED).forEach { preset ->
                val selected = (s.activePreset == preset) && (preset != SafeVolumePreset.UNLIMITED || !s.enabled)
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    onClick = { onSelectPreset(preset) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("safe_volume_preset_${preset.key}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = preset.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) {
                            Spacer(modifier = Modifier.width(8.dp))
                            AppVectorIcon(
                                icon = AppIcon.CHECK_CIRCLE,
                                contentDescription = "Preset activo",
                                tint = MaterialTheme.colorScheme.primary,
                                size = 18.dp
                            )
                        }
                    }
                }
            }

            if (hpState.isOverrideActive) {
                OutlinedButton(
                    onClick = onCancelOverride,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Reactivar límite ahora (cancelar extensión de 10 min)")
                }
            } else if (hpState.isLimitArmed) {
                OutlinedButton(
                    onClick = onRequestTenMinOverride,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sheet_allow_10min_button")
                ) {
                    Text("Permitir 10 minutos más por encima del límite")
                }
            }

            HearingProtectionDisclaimerBanner()
        }
    }
}

@Composable
fun CapLimitConfirmationDialog(
    prompt: CapLimitPrompt,
    isPinProtected: Boolean,
    errorMessage: String?,
    onConfirmTenMinutes: (pinAttempt: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = AppIcon.SECURITY,
                contentDescription = "Límite de protección activo",
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text("Límite de protección activo", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "El volumen intentó alcanzar ${prompt.attemptedPercent}%, superando el tope del ${prompt.capPercent}% configurado para ${prompt.deviceType.label}.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "¿Quieres permitir superar el límite durante 10 minutos?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isPinProtected) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(8) },
                        label = { Text("PIN de protección") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("override_pin_input")
                    )
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmTenMinutes(pinInput.takeIf { isPinProtected }) },
                modifier = Modifier.testTag("confirm_10min_override_button")
            ) {
                Text("Permitir 10 minutos más")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_cap_prompt_button")
            ) {
                Text("Mantener límite")
            }
        }
    )
}

@Composable
fun UnlimitedPresetWarningDialog(
    isPinProtected: Boolean,
    errorMessage: String?,
    onConfirm: (pinAttempt: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = AppIcon.SHIELD_OFF,
                contentDescription = "Desactivar límites",
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text("¿Activar modo 'Sin límite'?", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Esto desactivará los topes de volumen del sistema y el techo digital protector hasta que vuelvas a activar un perfil seguro.",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (isPinProtected) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(8) },
                        label = { Text("PIN de protección") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unlimited_pin_input")
                    )
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pinInput.takeIf { isPinProtected }) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("confirm_unlimited_preset_button")
            ) {
                Text("Confirmar sin límite")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun ExposureAlertDialog(
    alert: ExposureAlertPrompt,
    onMuteToday: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = AppIcon.SECURITY,
                contentDescription = "Recordatorio de descanso",
                tint = MaterialTheme.colorScheme.tertiary
            )
        },
        title = {
            Text("Recordatorio de descanso", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Llevas aproximadamente ${alert.highVolumeMinutesToday} min escuchando por encima del ${alert.volumeThresholdPercent}% de volumen hoy (umbral configurado: ${alert.thresholdMinutes} min). Considera bajar el volumen o hacer una pausa.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = HEARING_PROTECTION_DISCLAIMER,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_exposure_alert_button")
            ) {
                Text("Entendido")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onMuteToday,
                modifier = Modifier.testTag("mute_exposure_today_button")
            ) {
                Text("Silenciar avisos hoy")
            }
        }
    )
}

@Composable
fun HearingExposureChartCard(
    stats: ExposureStatsState,
    todayDateKey: String,
    modifier: Modifier = Modifier
) {
    var showWeekly by remember { mutableStateOf(false) }
    val todayRecord = remember(stats, todayDateKey) { stats.recordForDate(todayDateKey) }
    val weeklyAgg = remember(stats) { stats.weeklyAggregate() }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val errorColor = MaterialTheme.colorScheme.error
    val trackBg = MaterialTheme.colorScheme.surfaceContainerHighest

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = !showWeekly,
                onClick = { showWeekly = false },
                label = { Text("Hoy") },
                modifier = Modifier.testTag("exposure_tab_today")
            )
            FilterChip(
                selected = showWeekly,
                onClick = { showWeekly = true },
                label = { Text("Semana (7 días)") },
                modifier = Modifier.testTag("exposure_tab_week")
            )
        }

        if (!showWeekly) {
            Text(
                text = "Tiempo estimado hoy: ${HearingProtectionCodec.formatDurationHm(todayRecord.totalMillis)} " +
                    "(${HearingProtectionCodec.formatDurationHm(todayRecord.highVolumeMillis)} en nivel alto)",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
            BandBarsCanvas(
                byBandMillis = todayRecord.byBandMillis,
                lowColor = primaryColor,
                midColor = secondaryColor,
                highColor = errorColor,
                trackColor = trackBg
            )
            DeviceBreakdownRow(byDeviceMillis = todayRecord.byDeviceMillis)
        } else {
            Text(
                text = "Total semanal (${stats.days.size.coerceAtLeast(1)} d): ${HearingProtectionCodec.formatDurationHm(weeklyAgg.totalMillis)} " +
                    "(${HearingProtectionCodec.formatDurationHm(weeklyAgg.highVolumeMillis)} en nivel alto)",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
            WeeklyDaysBarCanvas(
                days = stats.days,
                normalColor = primaryColor,
                highColor = errorColor,
                trackColor = trackBg
            )
            BandBarsCanvas(
                byBandMillis = weeklyAgg.byBandMillis,
                lowColor = primaryColor,
                midColor = secondaryColor,
                highColor = errorColor,
                trackColor = trackBg
            )
            DeviceBreakdownRow(byDeviceMillis = weeklyAgg.byDeviceMillis)
        }
    }
}

@Composable
private fun BandBarsCanvas(
    byBandMillis: Map<VolumeBand, Long>,
    lowColor: androidx.compose.ui.graphics.Color,
    midColor: androidx.compose.ui.graphics.Color,
    highColor: androidx.compose.ui.graphics.Color,
    trackColor: androidx.compose.ui.graphics.Color
) {
    val lowMs = byBandMillis[VolumeBand.LOW] ?: 0L
    val midMs = byBandMillis[VolumeBand.MODERATE] ?: 0L
    val highMs = byBandMillis[VolumeBand.HIGH] ?: 0L
    val maxMs = maxOf(lowMs, midMs, highMs, 60_000L).toFloat()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        listOf(
            Triple(VolumeBand.LOW.label, lowMs, lowColor),
            Triple(VolumeBand.MODERATE.label, midMs, midColor),
            Triple(VolumeBand.HIGH.label, highMs, highColor)
        ).forEach { (label, ms, color) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(56.dp)
                )
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                ) {
                    val r = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                    drawRoundRect(color = trackColor, size = size, cornerRadius = r)
                    val fillW = ((ms / maxMs).coerceIn(0f, 1f)) * size.width
                    if (fillW > 0f) {
                        drawRoundRect(color = color, size = Size(fillW, size.height), cornerRadius = r)
                    }
                }
                Text(
                    text = HearingProtectionCodec.formatDurationHm(ms),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(46.dp)
                )
            }
        }
    }
}

@Composable
private fun WeeklyDaysBarCanvas(
    days: List<DailyExposureRecord>,
    normalColor: androidx.compose.ui.graphics.Color,
    highColor: androidx.compose.ui.graphics.Color,
    trackColor: androidx.compose.ui.graphics.Color
) {
    val displayDays = days.takeLast(7)
    val maxDayMs = (displayDays.maxOfOrNull { it.totalMillis } ?: 60_000L).coerceAtLeast(60_000L).toFloat()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .testTag("exposure_weekly_canvas")
        ) {
            val slotCount = 7
            val spacing = 8.dp.toPx()
            val barWidth = ((size.width - spacing * (slotCount - 1)) / slotCount).coerceAtLeast(6.dp.toPx())
            val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())

            for (i in 0 until slotCount) {
                val x = i * (barWidth + spacing)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = radius
                )
                val record = displayDays.getOrNull(i)
                if (record != null && record.totalMillis > 0L) {
                    val totalH = ((record.totalMillis / maxDayMs).coerceIn(0.05f, 1f)) * size.height
                    val highRatio = (record.highVolumeMillis.toFloat() / record.totalMillis.toFloat()).coerceIn(0f, 1f)
                    val highH = totalH * highRatio
                    val normH = (totalH - highH).coerceAtLeast(0f)

                    if (normH > 0f) {
                        drawRoundRect(
                            color = normalColor,
                            topLeft = Offset(x, size.height - normH),
                            size = Size(barWidth, normH),
                            cornerRadius = radius
                        )
                    }
                    if (highH > 0f) {
                        drawRoundRect(
                            color = highColor,
                            topLeft = Offset(x, size.height - totalH),
                            size = Size(barWidth, highH),
                            cornerRadius = radius
                        )
                    }
                }
            }
        }
        if (displayDays.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                displayDays.forEach { d ->
                    Text(
                        text = d.dateKey.takeLast(5),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceBreakdownRow(byDeviceMillis: Map<AudioOutputDeviceType, Long>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        AudioOutputDeviceType.entries.forEach { dev ->
            val ms = byDeviceMillis[dev] ?: 0L
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                shape = MaterialTheme.shapes.small
            ) {
                Text(
                    text = "${dev.label}: ${HearingProtectionCodec.formatDurationHm(ms)}",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HearingProtectionSubscreen(
    hpState: HearingProtectionUiState,
    feedback: String?,
    canAdvanced: Boolean,
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = hpState.settings
    var showUnlimitedWarning by remember { mutableStateOf(false) }
    var showPinDialogMode by remember { mutableStateOf<String?>(null) } // "unlock", "set", "remove"
    var pinDialogError by remember { mutableStateOf<String?>(null) }

    val scrollState = rememberRestorableScrollState("settings/hearing-protection")
    val hazeState = rememberHazeState()
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val isScrolled = scrollState.value > 8
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState, zIndex = 0f)
                .verticalScroll(scrollState)
                .padding(
                    top = topBarHeightDp + 8.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomOverlayPadding + 16.dp
                )
        ) {
            HearingProtectionDisclaimerBanner()

            if (!feedback.isNullOrBlank()) {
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
                            text = feedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { settingsViewModel.clearHearingFeedback() }) {
                            Text("OK")
                        }
                    }
                }
            }

            if (hpState.requiresPinEntryForEdits) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hearing_pin_locked_banner")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.LOCK,
                                contentDescription = "Bloqueado con PIN",
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                size = 18.dp
                            )
                            Text(
                                text = "Cambios bloqueados con PIN",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                pinDialogError = null
                                showPinDialogMode = "unlock"
                            },
                            modifier = Modifier.testTag("hearing_unlock_pin_button")
                        ) {
                            Text("Desbloquear")
                        }
                    }
                }
            }

            // Sección principal
            HpSectionCard(title = "Estado y presets rápidos") {
                HpSwitchRow(
                    title = "Activar protección auditiva",
                    subtitle = if (hpState.isEnforcementActiveNow) {
                        "Protegiendo reproducción local (${hpState.activeDeviceType.label}: máx. ${hpState.activeCapPercent}%)"
                    } else {
                        "Se aplica únicamente mientras MuZicBit reproduce localmente"
                    },
                    checked = s.enabled,
                    enabled = !hpState.requiresPinEntryForEdits,
                    onCheckedChange = { settingsViewModel.setHearingProtectionEnabled(it) },
                    testTagName = "hearing_protection_master_switch"
                )

                Text(
                    text = "Salida activa: ${hpState.activeDeviceName} (${hpState.activeDeviceType.label}) • Volumen actual: ${hpState.currentVolumePercent}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(SafeVolumePreset.SAFE, SafeVolumePreset.BALANCED, SafeVolumePreset.UNLIMITED).forEach { preset ->
                        val isSelected = s.activePreset == preset
                        FilterChip(
                            selected = isSelected,
                            enabled = !hpState.requiresPinEntryForEdits || preset == SafeVolumePreset.UNLIMITED,
                            onClick = {
                                if (preset == SafeVolumePreset.UNLIMITED) {
                                    pinDialogError = null
                                    showUnlimitedWarning = true
                                } else {
                                    settingsViewModel.applyHearingPreset(preset)
                                }
                            },
                            label = { Text(preset.label) },
                            modifier = Modifier.testTag("hp_preset_chip_${preset.key}")
                        )
                    }
                }
            }

            if (canAdvanced) {
                // Límites por tipo de salida
                HpSectionCard(title = "Límite máximo por salida (30%–100%)") {
                    Text(
                        text = "Si el volumen de STREAM_MUSIC supera el tope mientras reproduce, MuZicBit lo reduce automáticamente al límite.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AudioOutputDeviceType.entries.forEach { dev ->
                        val cap = s.capFor(dev)
                        val isActive = dev == hpState.activeDeviceType
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isActive) "${dev.label} (Activa)" else dev.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "$cap%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = cap.toFloat(),
                                enabled = !hpState.requiresPinEntryForEdits,
                                onValueChange = {
                                    settingsViewModel.setHearingDeviceCap(dev, it.roundToInt().coerceIn(30, 100))
                                },
                                valueRange = 30f..100f,
                                steps = 13,
                                modifier = Modifier.testTag("hp_cap_slider_${dev.key}")
                            )
                        }
                    }
                }

                // Techo digital complementario
                HpSectionCard(title = "Techo digital complementario") {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Ganancia máxima total", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${String.format(Locale.US, "%.1f", s.digitalCeilingDb)} dBFS",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Slider(
                        value = s.digitalCeilingDb,
                        enabled = !hpState.requiresPinEntryForEdits,
                        onValueChange = { raw ->
                            val snapped = (raw * 2f).roundToInt() / 2f
                            settingsViewModel.setHearingDigitalCeilingDb(snapped.coerceIn(-6f, 0f))
                        },
                        valueRange = -6f..0f,
                        steps = 11,
                        modifier = Modifier.testTag("hp_digital_ceiling_slider")
                    )
                    Text(
                        text = if (hpState.digitalAttenuationDb < -0.05f) {
                            "Compensando EQ/Preamp/ReplayGain vía ExoPlayer.volume: ${String.format(Locale.US, "%.1f", hpState.digitalAttenuationDb)} dB"
                        } else {
                            "Atenuación digital actual: 0.0 dB (dentro del techo configurado)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Protección de nivel y saltos
                HpSectionCard(title = "Protección de nivel y saltos") {
                    HpSwitchRow(
                        title = "Limitador de picos",
                        subtitle = "Techo anti-clipping en el ecualizador (${String.format(Locale.US, "%.1f", s.peakLimiterThresholdDb)} dBFS)",
                        checked = s.peakLimiterEnabled,
                        enabled = !hpState.requiresPinEntryForEdits,
                        onCheckedChange = { settingsViewModel.setHearingPeakLimiter(it) },
                        testTagName = "hp_peak_limiter_switch"
                    )
                    if (s.peakLimiterEnabled) {
                        Slider(
                            value = s.peakLimiterThresholdDb,
                            enabled = !hpState.requiresPinEntryForEdits,
                            onValueChange = { raw ->
                                val snapped = (raw * 2f).roundToInt() / 2f
                                settingsViewModel.setHearingPeakLimiter(true, snapped)
                            },
                            valueRange = -6f..0f,
                            steps = 11
                        )
                    }

                    HorizontalDivider()

                    HpSwitchRow(
                        title = "Normalización de volumen",
                        subtitle = "Evita saltos bruscos de sonoridad entre pistas (${s.loudnessTargetLufs.toInt()} LUFS)",
                        checked = s.loudnessNormalizationEnabled,
                        enabled = !hpState.requiresPinEntryForEdits,
                        onCheckedChange = { settingsViewModel.setHearingLoudnessNormalization(it) },
                        testTagName = "hp_normalization_switch"
                    )
                    if (s.loudnessNormalizationEnabled) {
                        Slider(
                            value = s.loudnessTargetLufs,
                            enabled = !hpState.requiresPinEntryForEdits,
                            onValueChange = { raw ->
                                settingsViewModel.setHearingLoudnessNormalization(true, raw.roundToInt().toFloat())
                            },
                            valueRange = -24f..-6f,
                            steps = 17
                        )
                    }

                    HorizontalDivider()

                    HpSwitchRow(
                        title = "Modo noche",
                        subtitle = "Aplica compresión dinámica suave para escuchar cómodo a volumen bajo",
                        checked = s.nightModeEnabled,
                        enabled = !hpState.requiresPinEntryForEdits,
                        onCheckedChange = { settingsViewModel.setHearingNightMode(it) },
                        testTagName = "hp_night_mode_switch"
                    )

                    HorizontalDivider()

                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Arranque suave", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "Sube el volumen suavemente al iniciar, reanudar, buscar o cambiar de salida",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 1, 2, 3).forEach { sec ->
                            FilterChip(
                                selected = s.softStartSeconds == sec,
                                enabled = !hpState.requiresPinEntryForEdits,
                                onClick = { settingsViewModel.setHearingSoftStartSeconds(sec) },
                                label = { Text(if (sec == 0) "Off" else "${sec} s") },
                                modifier = Modifier.testTag("hp_softstart_$sec")
                            )
                        }
                    }

                    HorizontalDivider()

                    HpSwitchRow(
                        title = "Volumen seguro al conectar auriculares",
                        subtitle = "Al conectar cable o Bluetooth, baja automáticamente si supera ${s.safeOnConnectPercent}%",
                        checked = s.safeOnConnectEnabled,
                        enabled = !hpState.requiresPinEntryForEdits,
                        onCheckedChange = { settingsViewModel.setHearingSafeOnConnect(it) },
                        testTagName = "hp_safe_on_connect_switch"
                    )
                    if (s.safeOnConnectEnabled) {
                        Slider(
                            value = s.safeOnConnectPercent.toFloat(),
                            enabled = !hpState.requiresPinEntryForEdits,
                            onValueChange = { raw ->
                                settingsViewModel.setHearingSafeOnConnect(true, raw.roundToInt().coerceIn(30, 85))
                            },
                            valueRange = 30f..85f,
                            steps = 10
                        )
                    }
                }

                // Exposición estimada y avisos
                HpSectionCard(title = "Exposición estimada y avisos") {
                    val todayKey = remember {
                        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
                    }
                    HearingExposureChartCard(
                        stats = hpState.exposureStats,
                        todayDateKey = todayKey
                    )

                    HorizontalDivider()

                    HpSwitchRow(
                        title = "Aviso por tiempo a volumen alto",
                        subtitle = "Recordatorio tras ${s.exposureAlertMinutes} min por encima del ${s.exposureVolumeThresholdPercent}%",
                        checked = s.exposureAlertEnabled,
                        enabled = !hpState.requiresPinEntryForEdits,
                        onCheckedChange = { settingsViewModel.setHearingExposureAlert(it) },
                        testTagName = "hp_exposure_alert_switch"
                    )
                    if (s.exposureAlertEnabled) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Umbral diario", style = MaterialTheme.typography.bodySmall)
                            Text("${s.exposureAlertMinutes} min", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = s.exposureAlertMinutes.toFloat(),
                            enabled = !hpState.requiresPinEntryForEdits,
                            onValueChange = {
                                val snapped = ((it / 15f).roundToInt() * 15).coerceIn(15, 180)
                                settingsViewModel.setHearingExposureAlert(true, minutes = snapped)
                            },
                            valueRange = 15f..180f,
                            steps = 10
                        )
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Volumen considerado alto", style = MaterialTheme.typography.bodySmall)
                            Text("> ${s.exposureVolumeThresholdPercent}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = s.exposureVolumeThresholdPercent.toFloat(),
                            enabled = !hpState.requiresPinEntryForEdits,
                            onValueChange = {
                                val snapped = ((it / 5f).roundToInt() * 5).coerceIn(50, 95)
                                settingsViewModel.setHearingExposureAlert(true, volumeThresholdPercent = snapped)
                            },
                            valueRange = 50f..95f,
                            steps = 8
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { settingsViewModel.muteHearingAlertsToday() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Silenciar hoy", maxLines = 1)
                        }
                        OutlinedButton(
                            enabled = !hpState.requiresPinEntryForEdits,
                            onClick = { settingsViewModel.clearHearingExposureStats() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Limpiar datos", maxLines = 1)
                        }
                    }
                }

                // Bloqueo con PIN
                HpSectionCard(title = "Bloqueo con PIN") {
                    Text(
                        text = if (s.isPinConfigured) {
                            "PIN activo (almacenado con hash SHA-256 + salt). Protege cambios de configuración y extensiones temporales."
                        } else {
                            "Desactivado por defecto. Configura un PIN numérico para impedir que se cambien los límites sin permiso."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                pinDialogError = null
                                showPinDialogMode = "set"
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hearing_pin_action_button")
                        ) {
                            AppVectorIcon(AppIcon.KEY, contentDescription = null, size = 16.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (s.isPinConfigured) "Cambiar PIN" else "Configurar PIN")
                        }
                        if (s.isPinConfigured) {
                            OutlinedButton(
                                onClick = {
                                    pinDialogError = null
                                    showPinDialogMode = "remove"
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hearing_remove_pin_button")
                            ) {
                                Text("Quitar PIN")
                            }
                        }
                    }
                    if (s.isPinConfigured && hpState.isPinUnlockedInSession) {
                        OutlinedButton(
                            onClick = { settingsViewModel.lockHearingPinSession() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AppVectorIcon(AppIcon.LOCK, contentDescription = null, size = 16.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Bloquear sesión ahora")
                        }
                    }
                }
            }
        }

        val topBarGlassActive = isScrolled && barPolicy.isGlassVisualEnabled
        TopAppBar(
            title = {
                Text(
                    text = "Protección auditiva",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("hearing_protection_back_button")
                ) {
                    AppVectorIcon(
                        icon = AppIcon.ARROW_BACK,
                        contentDescription = "Volver a Audio"
                    )
                }
            },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (topBarGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { topBarHeightPx = it.height }
                .zephyrGlassSurface(
                    hazeState = hazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = topBarGlassActive,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.surface,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
        )
    }

    if (showUnlimitedWarning) {
        var unlimitedErr by remember { mutableStateOf<String?>(null) }
        UnlimitedPresetWarningDialog(
            isPinProtected = s.isPinConfigured,
            errorMessage = unlimitedErr,
            onConfirm = { pinAttempt ->
                settingsViewModel.applyHearingPreset(
                    preset = SafeVolumePreset.UNLIMITED,
                    confirmedUnlimited = true,
                    pinAttempt = pinAttempt
                ) { res ->
                    if (res.success) {
                        showUnlimitedWarning = false
                    } else {
                        unlimitedErr = res.message
                    }
                }
            },
            onDismiss = { showUnlimitedWarning = false }
        )
    }

    showPinDialogMode?.let { mode ->
        var currentPinInput by remember { mutableStateOf("") }
        var newPinInput by remember { mutableStateOf("") }
        var confirmPinInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialogMode = null },
            title = {
                Text(
                    text = when (mode) {
                        "unlock" -> "Desbloquear protección"
                        "remove" -> "Eliminar bloqueo con PIN"
                        else -> if (s.isPinConfigured) "Cambiar PIN" else "Configurar PIN numérico"
                    },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mode == "unlock" || mode == "remove" || (mode == "set" && s.isPinConfigured)) {
                        OutlinedTextField(
                            value = currentPinInput,
                            onValueChange = { currentPinInput = it.filter { c -> c.isDigit() }.take(8) },
                            label = { Text("PIN actual") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hp_current_pin_field")
                        )
                    }
                    if (mode == "set") {
                        OutlinedTextField(
                            value = newPinInput,
                            onValueChange = { newPinInput = it.filter { c -> c.isDigit() }.take(8) },
                            label = { Text("Nuevo PIN (4–8 dígitos)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hp_new_pin_field")
                        )
                        OutlinedTextField(
                            value = confirmPinInput,
                            onValueChange = { confirmPinInput = it.filter { c -> c.isDigit() }.take(8) },
                            label = { Text("Confirmar PIN") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hp_confirm_pin_field")
                        )
                    }
                    if (!pinDialogError.isNullOrBlank()) {
                        Text(
                            text = pinDialogError!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (mode) {
                            "unlock" -> {
                                settingsViewModel.unlockHearingPinForSession(currentPinInput) { res ->
                                    if (res.success) showPinDialogMode = null
                                    else pinDialogError = res.message
                                }
                            }
                            "remove" -> {
                                settingsViewModel.removeHearingPin(currentPinInput) { res ->
                                    if (res.success) showPinDialogMode = null
                                    else pinDialogError = res.message
                                }
                            }
                            "set" -> {
                                if (!PinHashHelper.isValidPinFormat(newPinInput)) {
                                    pinDialogError = "Introduce entre 4 y 8 dígitos numéricos."
                                } else if (newPinInput != confirmPinInput) {
                                    pinDialogError = "Los PIN ingresados no coinciden."
                                } else {
                                    settingsViewModel.setHearingPin(
                                        newPin = newPinInput,
                                        currentPin = currentPinInput.takeIf { s.isPinConfigured }
                                    ) { res ->
                                        if (res.success) showPinDialogMode = null
                                        else pinDialogError = res.message
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("hp_pin_dialog_confirm")
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialogMode = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun HpSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun HpSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    testTagName: String? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = if (testTagName != null) Modifier.testTag(testTagName) else Modifier
        )
    }
}
