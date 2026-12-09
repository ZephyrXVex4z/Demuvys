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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AppIcon
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.audio.DspLiveTelemetry
import com.example.model.AudioDiagnosticsReport
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.CrossfeedPreset
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.DeviceAudioProfile
import com.example.model.OutputEncodingPreference
import com.example.model.ReplayGainMode
import kotlin.math.roundToInt

/**
 * Hoja inferior de Diagnóstico completo de ruta de audio Hi-Res, remuestreo y DAC activo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioDiagnosticsSheet(
    report: AudioDiagnosticsReport,
    telemetry: DspLiveTelemetry,
    onRefresh: () -> Unit,
    onOpenDspSettings: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    ZephyrModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppVectorIcon(AppIcon.GRAPHIC_EQ, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Diagnóstico de Audio",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("diag_refresh_button")
                ) {
                    AppVectorIcon(AppIcon.REFRESH, contentDescription = "Actualizar diagnóstico")
                }
            }

            // Tarjeta origen -> salida solicitada
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text(
                        text = report.songTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val srcBits = when {
                        report.sourceFormat in setOf("DSD", "DSF", "DFF") -> "1-bit DSD"
                        report.sourceBitDepth > 0 -> "${report.sourceBitDepth}-bit"
                        else -> "Lossy"
                    }
                    val srcRate = if (report.sourceSampleRateHz > 0) formatHz(report.sourceSampleRateHz) else "-"
                    val outRate = if (report.pipelineSampleRateHz > 0) formatHz(report.pipelineSampleRateHz) else srcRate

                    DiagKeyValueRow("Archivo original", "${report.sourceFormat} • $srcBits • $srcRate • ${report.sourceChannels}ch")
                    DiagKeyValueRow("Contenedor / Códec", "${report.containerFormat} / ${report.codecName}")
                    DiagKeyValueRow("Bitrate origen", if (report.sourceBitrateKbps > 0) "${report.sourceBitrateKbps} kbps" else "-")
                    DiagKeyValueRow("Preferencia decod.", report.decoderPreferenceLabel)
                    DiagKeyValueRow("Decodificador activo", report.activeDecoderName)
                    DiagKeyValueRow("Salida solicitada", report.requestedOutputFormat)
                    DiagKeyValueRow("Cadena DSP interna", "PCM Float 32-bit @ $outRate")
                }
            }

            // Estado de remuestreo
            Surface(
                color = if (report.isResamplingLikely) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    AppVectorIcon(
                        icon = if (report.isResamplingLikely) AppIcon.WARNING else AppIcon.CHECK_CIRCLE,
                        contentDescription = null,
                        tint = if (report.isResamplingLikely) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (report.isResamplingLikely) "Posible remuestreo en ruta" else "Ruta directa sin remuestreo en DSP",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = report.resamplingReason,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Pasos de la ruta de audio
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text(
                        text = "Ruta de procesamiento en vivo",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    report.audioPathSteps.forEach { step ->
                        Text(text = step, style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Text(
                        text = "Telemetría DSP: RG ${String.format("%+.2f", telemetry.appliedReplayGainDb)} dB  •  Norm ${String.format("%+.2f", telemetry.normalizationGainDb)} dB  •  Comp GR -${String.format("%.2f", telemetry.compressorReductionDb)} dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Etiquetas RG: ${report.replayGainTagSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Indicador en vivo del procesador Ecualizador (Part 1)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("diag_eq_live_card")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Ecualizador Biquad (En Vivo)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            color = if (report.eqProcessorActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = if (report.eqProcessorActive) "ACTIVO" else "INACTIVO",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (report.eqProcessorActive) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .testTag("diag_eq_processor_status")
                            )
                        }
                    }
                    DiagKeyValueRow(
                        "EQ habilitado",
                        if (report.eqEnabled) "Sí (en cascada)" else "No (Bypass)"
                    )
                    DiagKeyValueRow(
                        "Sample rate EQ",
                        if (report.eqSampleRateHz > 0) formatHz(report.eqSampleRateHz) else "Sin configurar"
                    )
                    DiagKeyValueRow("Encoding entrada", report.eqInputEncodingLabel)
                    DiagKeyValueRow("Filtros activos", "${report.eqActiveFilterCount} Biquad IIR")
                    if (report.adaptiveEqActive) {
                        DiagKeyValueRow(
                            "EQ adaptativo",
                            "${report.adaptiveEqProfileLabel} • Comp. ${String.format("%+.2f", report.adaptiveEqCompensationDb)} dB"
                        )
                    }
                }
            }

            // Dispositivo de salida / DAC
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text(
                        text = "Hardware / DAC de Salida",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val dev = report.activeDevice
                    if (dev == null) {
                        Text("No se detectó endpoint activo.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppVectorIcon(deviceTypeIcon(dev.deviceType), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(dev.productName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text("${dev.deviceType.label} • ${dev.androidTypeLabel}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        val rates = if (dev.sampleRatesHz.isEmpty()) "Dinámico (AudioMixer)"
                        else dev.sampleRatesHz.sorted().joinToString(" / ") { formatHz(it) }
                        val encs = if (dev.encodingsLabels.isEmpty()) "PCM estándar" else dev.encodingsLabels.joinToString(", ")
                        DiagKeyValueRow("Frecuencias DAC", rates)
                        DiagKeyValueRow("Formatos DAC", encs)
                        DiagKeyValueRow("Canales", dev.channelCounts.joinToString("/").ifEmpty { "Estéreo (2)" })
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (onOpenDspSettings != null) {
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenDspSettings()
                        },
                        modifier = Modifier.weight(1f).testTag("diag_open_dsp_button")
                    ) {
                        AppVectorIcon(AppIcon.TUNE, contentDescription = null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("DSP & Dispositivos")
                    }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cerrar")
                }
            }
        }
    }
}

/**
 * Panel completo de los 6 AudioProcessors en 32-bit float + Formato solicitado del AudioSink.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DspEffectsPanel(
    dsp: AudioDspSettings,
    telemetry: DspLiveTelemetry,
    onUpdateDsp: ((AudioDspSettings) -> AudioDspSettings) -> Unit,
    modifier: Modifier = Modifier,
    dspBypassedActive: Boolean = false,
    onReactivateDsp: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.fillMaxWidth()) {
        if (dsp.audioSafeModeEnabled || dspBypassedActive) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
                ),
                shape = MaterialTheme.shapes.large
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = if (dspBypassedActive) {
                            "Se desactivó el procesamiento por un error de audio"
                        } else {
                            "Modo seguro de audio activo"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        text = "La reproducción está funcionando en ruta directa pura sin EQ, Lab ni filtros DSP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Button(
                        onClick = {
                            if (onReactivateDsp != null) {
                                onReactivateDsp()
                            } else {
                                onUpdateDsp { it.copy(audioSafeModeEnabled = false) }
                            }
                        },
                        modifier = Modifier.testTag("dsp_reactivate_button")
                    ) {
                        Text("Reactivar DSP")
                    }
                }
            }
        }

        // 0. Modo seguro de audio y formato de salida solicitado
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                DspHeaderSwitch(
                    title = "Modo seguro de audio",
                    subtitle = "Desactiva todos los AudioProcessors para compatibilidad máxima",
                    checked = dsp.audioSafeModeEnabled,
                    testTag = "dsp_switch_audio_safe_mode",
                    onCheckedChange = { enabled ->
                        if (!enabled && onReactivateDsp != null) {
                            onReactivateDsp()
                        } else {
                            onUpdateDsp { it.copy(audioSafeModeEnabled = enabled) }
                        }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = "Formato de Salida Solicitado (AudioSink)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutputEncodingPreference.entries.forEach { pref ->
                        FilterChip(
                            selected = dsp.outputEncodingPreference == pref,
                            onClick = { onUpdateDsp { it.copy(outputEncodingPreference = pref) } },
                            label = { Text(pref.label) },
                            modifier = Modifier.testTag("dsp_output_${pref.key}")
                        )
                    }
                }
            }
        }

        // 1. ReplayGain
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                DspHeaderSwitch(
                    title = "ReplayGain 32-bit",
                    subtitle = "Nivela el volumen según metadatos RG/R128 • Activo: ${String.format("%+.2f dB", telemetry.appliedReplayGainDb)}",
                    checked = dsp.replayGainEnabled,
                    testTag = "dsp_switch_replaygain",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(replayGainEnabled = on) } }
                )
                if (dsp.replayGainEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReplayGainMode.entries.forEach { mode ->
                            FilterChip(
                                selected = dsp.replayGainMode == mode,
                                onClick = { onUpdateDsp { it.copy(replayGainMode = mode) } },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    DspSliderRow(
                        label = "Preamp ReplayGain",
                        valueText = "${String.format("%+.1f", dsp.replayGainPreampDb)} dB",
                        value = dsp.replayGainPreampDb,
                        range = -12f..12f,
                        onValueChange = { v -> onUpdateDsp { it.copy(replayGainPreampDb = v) } }
                    )
                    DspSliderRow(
                        label = "Fallback sin etiquetas RG",
                        valueText = "${String.format("%+.1f", dsp.replayGainFallbackDb)} dB",
                        value = dsp.replayGainFallbackDb,
                        range = -12f..12f,
                        onValueChange = { v -> onUpdateDsp { it.copy(replayGainFallbackDb = v) } }
                    )
                    DspHeaderSwitch(
                        title = "Evitar clipping con Peak",
                        subtitle = "Limita la ganancia si Peak × Ganancia > 0.99",
                        checked = dsp.replayGainPreventClipping,
                        onCheckedChange = { on -> onUpdateDsp { it.copy(replayGainPreventClipping = on) } }
                    )
                }
            }
        }

        // 2. Normalización dinámica RMS
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                DspHeaderSwitch(
                    title = "Normalización Dinámica RMS",
                    subtitle = "Igualación adaptativa sin tags • Aplicado: ${String.format("%+.2f dB", telemetry.normalizationGainDb)}",
                    checked = dsp.normalizationEnabled,
                    testTag = "dsp_switch_normalization",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(normalizationEnabled = on) } }
                )
                if (dsp.normalizationEnabled) {
                    DspSliderRow(
                        label = "Nivel objetivo",
                        valueText = "${dsp.normalizationTargetDb.roundToInt()} dBFS",
                        value = dsp.normalizationTargetDb,
                        range = -24f..-6f,
                        onValueChange = { v -> onUpdateDsp { it.copy(normalizationTargetDb = v) } }
                    )
                }
            }
        }

        // 3. Mono / Estéreo / Swap / Inversión de fase
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Enrutado de Canales y Polaridad",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                DspHeaderSwitch(
                    title = "Downmix Mono",
                    subtitle = "Suma L+R en ambos canales",
                    checked = dsp.monoEnabled,
                    testTag = "dsp_switch_mono",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(monoEnabled = on) } }
                )
                DspHeaderSwitch(
                    title = "Intercambiar canales L ↔ R",
                    subtitle = "Invierte izquierda y derecha",
                    checked = dsp.swapChannels,
                    testTag = "dsp_switch_swap",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(swapChannels = on) } }
                )
                DspHeaderSwitch(
                    title = "Invertir polaridad Canal L (180°)",
                    subtitle = "Invierte fase de señal izquierda",
                    checked = dsp.invertPhaseLeft,
                    testTag = "dsp_switch_invert_l",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(invertPhaseLeft = on) } }
                )
                DspHeaderSwitch(
                    title = "Invertir polaridad Canal R (180°)",
                    subtitle = "Invierte fase de señal derecha",
                    checked = dsp.invertPhaseRight,
                    testTag = "dsp_switch_invert_r",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(invertPhaseRight = on) } }
                )
            }
        }

        // 4. Crossfeed acústico
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                DspHeaderSwitch(
                    title = "Crossfeed para Auriculares",
                    subtitle = "Escena acústica natural con filtro paso-bajo + retardo interaural",
                    checked = dsp.crossfeedEnabled,
                    testTag = "dsp_switch_crossfeed",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(crossfeedEnabled = on) } }
                )
                if (dsp.crossfeedEnabled) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CrossfeedPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = dsp.crossfeedPreset == preset,
                                onClick = { onUpdateDsp { it.copy(crossfeedPreset = preset) } },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                    DspSliderRow(
                        label = "Nivel de mezcla",
                        valueText = "${dsp.crossfeedLevelPercent}%",
                        value = dsp.crossfeedLevelPercent.toFloat(),
                        range = 0f..100f,
                        onValueChange = { v -> onUpdateDsp { it.copy(crossfeedLevelPercent = v.roundToInt()) } }
                    )
                }
            }
        }

        // 5. Compresor de Rango Dinámico
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                DspHeaderSwitch(
                    title = "Compresor de Rango Dinámico",
                    subtitle = "Útil en entornos ruidosos • Reducción actual: -${String.format("%.2f dB", telemetry.compressorReductionDb)}",
                    checked = dsp.compressorEnabled,
                    testTag = "dsp_switch_compressor",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(compressorEnabled = on) } }
                )
                if (dsp.compressorEnabled) {
                    DspSliderRow(
                        label = "Umbral (Threshold)",
                        valueText = "${dsp.compressorThresholdDb.roundToInt()} dB",
                        value = dsp.compressorThresholdDb,
                        range = -36f..0f,
                        onValueChange = { v -> onUpdateDsp { it.copy(compressorThresholdDb = v) } }
                    )
                    DspSliderRow(
                        label = "Ratio",
                        valueText = "${String.format("%.1f", dsp.compressorRatio)}:1",
                        value = dsp.compressorRatio,
                        range = 1.2f..12f,
                        onValueChange = { v -> onUpdateDsp { it.copy(compressorRatio = v) } }
                    )
                    DspSliderRow(
                        label = "Ataque / Liberación",
                        valueText = "${dsp.compressorAttackMs.roundToInt()}ms / ${dsp.compressorReleaseMs.roundToInt()}ms",
                        value = dsp.compressorAttackMs,
                        range = 1f..100f,
                        onValueChange = { v -> onUpdateDsp { it.copy(compressorAttackMs = v) } }
                    )
                    DspSliderRow(
                        label = "Ganancia Makeup",
                        valueText = "+${String.format("%.1f", dsp.compressorMakeupGainDb)} dB",
                        value = dsp.compressorMakeupGainDb,
                        range = 0f..18f,
                        onValueChange = { v -> onUpdateDsp { it.copy(compressorMakeupGainDb = v) } }
                    )
                }
            }
        }

        // 6. Dither TPDF + Noise Shaping
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                DspHeaderSwitch(
                    title = "Dither TPDF 32-bit",
                    subtitle = "Suaviza errores de cuantización para DACs de 16/20/24 bits",
                    checked = dsp.ditherEnabled,
                    testTag = "dsp_switch_dither",
                    onCheckedChange = { on -> onUpdateDsp { it.copy(ditherEnabled = on) } }
                )
                if (dsp.ditherEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(16, 20, 24).forEach { bits ->
                            FilterChip(
                                selected = dsp.ditherTargetBits == bits,
                                onClick = { onUpdateDsp { it.copy(ditherTargetBits = bits) } },
                                label = { Text("$bits bits") }
                            )
                        }
                    }
                    DspHeaderSwitch(
                        title = "Noise Shaping de 1er orden",
                        subtitle = "Desplaza ruido de cuantización hacia altas frecuencias menos audibles",
                        checked = dsp.ditherNoiseShaping,
                        onCheckedChange = { on -> onUpdateDsp { it.copy(ditherNoiseShaping = on) } }
                    )
                }
            }
        }
    }
}

/**
 * Panel de detección de dispositivos de salida y perfiles automáticos EQ+DSP.
 */
@Composable
fun DeviceProfilesPanel(
    activeDevice: DetectedAudioDeviceInfo?,
    connectedDevices: List<DetectedAudioDeviceInfo>,
    autoSwitchEnabled: Boolean,
    profiles: Map<AudioOutputDeviceType, DeviceAudioProfile>,
    onToggleAutoSwitch: (Boolean) -> Unit,
    onRefreshDevices: () -> Unit,
    onSaveProfile: (AudioOutputDeviceType) -> Unit,
    onApplyProfile: (AudioOutputDeviceType) -> Unit,
    onResetProfile: (AudioOutputDeviceType) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.fillMaxWidth()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Dispositivos de Salida Detectados",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onRefreshDevices, modifier = Modifier.testTag("device_refresh_button")) {
                        AppVectorIcon(AppIcon.REFRESH, contentDescription = "Actualizar dispositivos")
                    }
                }

                DspHeaderSwitch(
                    title = "Restauración automática por dispositivo",
                    subtitle = "Cambia preset EQ y DSP al conectar USB DAC, Bluetooth o Auriculares",
                    checked = autoSwitchEnabled,
                    testTag = "device_autoswitch_switch",
                    onCheckedChange = onToggleAutoSwitch
                )

                connectedDevices.forEach { dev ->
                    Surface(
                        color = if (dev.id == activeDevice?.id) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(10.dp)
                        ) {
                            AppVectorIcon(deviceTypeIcon(dev.deviceType), contentDescription = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (dev.id == activeDevice?.id) "${dev.productName} • ACTIVO" else dev.productName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = dev.summaryLine(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Perfiles EQ y DSP por Tipo de Salida",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                AudioOutputDeviceType.entries.forEach { type ->
                    val p = profiles[type]
                    val isCurrent = activeDevice?.deviceType == type
                    Surface(
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AppVectorIcon(deviceTypeIcon(type), contentDescription = null, size = 18.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isCurrent) "${type.label} (Actual)" else type.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "EQ: ${p?.eqPresetName ?: "Sin asignar"} • Crossfeed: ${flagLabel(p?.crossfeedEnabled)} • Dither: ${flagLabel(p?.ditherEnabled)} • RG: ${flagLabel(p?.replayGainEnabled)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { onSaveProfile(type) },
                                    modifier = Modifier.weight(1f).testTag("device_save_${type.key}")
                                ) {
                                    AppVectorIcon(AppIcon.SAVE, null, size = 15.dp)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Guardar")
                                }
                                OutlinedButton(
                                    onClick = { onApplyProfile(type) },
                                    modifier = Modifier.weight(1f).testTag("device_apply_${type.key}")
                                ) {
                                    Text("Aplicar")
                                }
                                TextButton(onClick = { onResetProfile(type) }) {
                                    Text("Reset")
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
private fun DiagKeyValueRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DspHeaderSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun DspSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

private fun deviceTypeIcon(type: AudioOutputDeviceType): AppIcon = when (type) {
    AudioOutputDeviceType.SPEAKER -> AppIcon.SPEAKER
    AudioOutputDeviceType.WIRED_HEADSET -> AppIcon.HEADPHONES
    AudioOutputDeviceType.BLUETOOTH -> AppIcon.BLUETOOTH_AUDIO
    AudioOutputDeviceType.USB_DAC -> AppIcon.USB
}

private fun flagLabel(v: Boolean?): String = when (v) {
    true -> "ON"
    false -> "OFF"
    null -> "-"
}

private fun formatHz(hz: Int): String = if (hz >= 1000) {
    val khz = hz / 1000.0
    if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
} else "$hz Hz"

@Composable
fun SupportedFormatsInfoDialog(
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            AppVectorIcon(
                icon = AppIcon.AUDIO_FILE,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Formatos y códecs soportados",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "Reproducción directa (MediaCodec + ALAC integrado)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "• MP3, FLAC, WAV (PCM y Float 32-bit), AAC (ADTS), M4A / MP4 / M4B / M4R (AAC y ALAC 16/20/24/32-bit hasta 384 kHz y 1–8 ch con decodificador ALAC integrado Apache 2.0 cuando falta en el sistema), OGG / OGA (Vorbis, Opus, FLAC), OPUS, MKA / MKV / WEBA / WEBM y streams AC-3 / E-AC-3 soportados por el dispositivo.\n• FFmpeg: No incluido.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "Bridge Hi-Res → Float 32-bit DSP",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "• DSD (.dsf LSB y .dff DSDIFF sin compresión DST): decimación 32:1 offline a PCM Float 32-bit.\n• AIFF / AIFC sin compresión (NONE, sowt, fl32, in24, in32): conversión directa a flujo WAV compatible con EQ y ReplayGain.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "Detectados y listados, pero no reproducibles",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "• Monkey's Audio (.ape), WavPack (.wv), True Audio (.tta) y WMA (.wma): el extractor estándar de Media3 no incluye demuxer nativo para estos contenedores.\n• DTS crudo independiente (.dts), AIFC comprimido, DSDIFF con DST (.dff) y MIDI (.mid/.midi): se muestran con aviso de incompatibilidad sin borrarse ni bloquear el escaneo.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Entendido")
            }
        }
    )
}
