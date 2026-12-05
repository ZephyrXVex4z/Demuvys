package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.model.AudioDiagnosticsReport
import com.example.model.AudioOutputDeviceType
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.DeviceAudioProfile
import com.example.model.EqualizerLiveDiagnostics
import com.example.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Monitor en tiempo real de dispositivos de salida (Altavoz, Auriculares cable, Bluetooth, USB DAC),
 * perfiles automáticos de EQ/DSP por tipo de dispositivo y motor de Diagnóstico de Audio.
 */
@OptIn(UnstableApi::class)
class AudioDeviceMonitor(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val eqRepository: EqRepository,
    private val dspCoordinator: ZephyrDspCoordinator
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _connectedDevices = MutableStateFlow<List<DetectedAudioDeviceInfo>>(emptyList())
    val connectedDevices: StateFlow<List<DetectedAudioDeviceInfo>> = _connectedDevices.asStateFlow()

    private val _activeDevice = MutableStateFlow<DetectedAudioDeviceInfo?>(null)
    val activeDevice: StateFlow<DetectedAudioDeviceInfo?> = _activeDevice.asStateFlow()

    private val _deviceEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val deviceEvents: SharedFlow<String> = _deviceEvents.asSharedFlow()

    private var lastAppliedDeviceType: AudioOutputDeviceType? = null
    private var initialized = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices(applyProfileOnChange = true)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices(applyProfileOnChange = true)
        }
    }

    init {
        runCatching {
            audioManager.registerAudioDeviceCallback(
                deviceCallback,
                Handler(Looper.getMainLooper())
            )
        }
        refreshDevices(applyProfileOnChange = false)
    }

    fun refreshDevices(applyProfileOnChange: Boolean = false) {
        val rawOutputs = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())

        val routedIds: Set<Int> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                audioManager.getAudioDevicesForAttributes(attrs).map { it.id }.toSet()
            }.getOrDefault(emptySet())
        } else {
            emptySet()
        }

        val mapped = rawOutputs
            .filter { classifyDeviceType(it.type) != null }
            .map { info ->
                val dtype = classifyDeviceType(info.type) ?: AudioOutputDeviceType.SPEAKER
                DetectedAudioDeviceInfo(
                    id = info.id,
                    productName = info.productName?.toString()?.takeIf { it.isNotBlank() } ?: dtype.label,
                    deviceType = dtype,
                    androidTypeCode = info.type,
                    androidTypeLabel = mapAndroidTypeLabel(info.type),
                    sampleRatesHz = info.sampleRates?.toList()?.filter { it > 0 } ?: emptyList(),
                    encodingsLabels = info.encodings?.toList()?.map { mapAudioFormatEncoding(it) }?.distinct()
                        ?: emptyList(),
                    channelCounts = info.channelCounts?.toList() ?: emptyList(),
                    isActive = info.id in routedIds
                )
            }

        val active = mapped.firstOrNull { it.isActive }
            ?: mapped.firstOrNull { it.deviceType == AudioOutputDeviceType.USB_DAC }
            ?: mapped.firstOrNull { it.deviceType == AudioOutputDeviceType.WIRED_HEADSET }
            ?: mapped.firstOrNull { it.deviceType == AudioOutputDeviceType.BLUETOOTH }
            ?: mapped.firstOrNull { it.deviceType == AudioOutputDeviceType.SPEAKER }
            ?: DetectedAudioDeviceInfo(
                id = 0,
                productName = "Altavoz integrado",
                deviceType = AudioOutputDeviceType.SPEAKER,
                androidTypeCode = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                androidTypeLabel = "Altavoz interno",
                sampleRatesHz = listOf(48000),
                encodingsLabels = listOf("PCM 16-bit", "PCM Float 32-bit"),
                channelCounts = listOf(2),
                isActive = true
            )

        val finalList = if (mapped.isEmpty()) listOf(active) else mapped.map {
            if (it.id == active.id) it.copy(isActive = true) else it
        }

        _connectedDevices.value = finalList
        _activeDevice.value = active

        val previousType = lastAppliedDeviceType
        if (!initialized) {
            initialized = true
            lastAppliedDeviceType = active.deviceType
        } else if (applyProfileOnChange && previousType != null && previousType != active.deviceType) {
            lastAppliedDeviceType = active.deviceType
            scope.launch {
                val settings = settingsRepository.getCurrentSettings()
                if (settings.deviceProfilesAutoSwitch) {
                    val profile = settings.deviceProfiles[active.deviceType]
                    if (profile != null) {
                        applyProfileInternal(profile, notify = true)
                    }
                }
            }
        }
    }

    suspend fun saveCurrentAsProfile(type: AudioOutputDeviceType): DeviceAudioProfile {
        val eq = eqRepository.eqState.value
        val dsp = dspCoordinator.dspSettings.value
        val profile = DeviceAudioProfile(
            deviceType = type,
            eqEnabled = eq.enabled,
            eqPresetName = eq.presetName,
            replayGainEnabled = dsp.replayGainEnabled,
            normalizationEnabled = dsp.normalizationEnabled,
            monoEnabled = dsp.monoEnabled,
            swapChannels = dsp.swapChannels,
            invertPhase = dsp.invertPhaseLeft || dsp.invertPhaseRight,
            crossfeedEnabled = dsp.crossfeedEnabled,
            crossfeedLevelPercent = dsp.crossfeedLevelPercent,
            compressorEnabled = dsp.compressorEnabled,
            ditherEnabled = dsp.ditherEnabled,
            ditherTargetBits = dsp.ditherTargetBits,
            updatedAt = System.currentTimeMillis()
        )
        settingsRepository.saveDeviceProfile(profile)
        _deviceEvents.tryEmit("Perfil guardado para ${type.label} (EQ: ${eq.presetName})")
        return profile
    }

    suspend fun applyProfileForDevice(type: AudioOutputDeviceType): Boolean {
        val profile = settingsRepository.getCurrentSettings().deviceProfiles[type] ?: return false
        return applyProfileInternal(profile, notify = true)
    }

    private suspend fun applyProfileInternal(profile: DeviceAudioProfile, notify: Boolean): Boolean {
        profile.eqPresetName?.let { presetName ->
            eqRepository.applyPresetByName(presetName)
        }
        profile.eqEnabled?.let { enabled ->
            eqRepository.setEnabled(enabled)
        }
        settingsRepository.updateAudioDsp { cur ->
            cur.copy(
                replayGainEnabled = profile.replayGainEnabled ?: cur.replayGainEnabled,
                normalizationEnabled = profile.normalizationEnabled ?: cur.normalizationEnabled,
                monoEnabled = profile.monoEnabled ?: cur.monoEnabled,
                swapChannels = profile.swapChannels ?: cur.swapChannels,
                invertPhaseLeft = profile.invertPhase ?: cur.invertPhaseLeft,
                invertPhaseRight = profile.invertPhase ?: cur.invertPhaseRight,
                crossfeedEnabled = profile.crossfeedEnabled ?: cur.crossfeedEnabled,
                crossfeedLevelPercent = profile.crossfeedLevelPercent ?: cur.crossfeedLevelPercent,
                compressorEnabled = profile.compressorEnabled ?: cur.compressorEnabled,
                ditherEnabled = profile.ditherEnabled ?: cur.ditherEnabled,
                ditherTargetBits = profile.ditherTargetBits ?: cur.ditherTargetBits
            )
        }
        if (notify) {
            val eqLabel = profile.eqPresetName ?: "actual"
            _deviceEvents.tryEmit("Perfil restaurado: ${profile.deviceType.label} (EQ: $eqLabel)")
        }
        return true
    }

    fun buildDiagnosticsReport(
        song: Song?,
        sinkSampleRateHz: Int,
        eqDiagnostics: EqualizerLiveDiagnostics = EqualizerLiveDiagnostics()
    ): AudioDiagnosticsReport {
        val dsp = dspCoordinator.dspSettings.value
        val telemetry = dspCoordinator.refreshLiveTelemetry()
        val eqState = eqRepository.eqState.value
        val rgMeta = dspCoordinator.replayGainMetadata.value
        val device = _activeDevice.value
        val all = _connectedDevices.value

        val sourceSr = song?.sampleRate ?: 0
        val sourceBits = song?.bitDepth ?: 0
        val activeModules = dspCoordinator.activeModulesList(eqState.enabled)

        val effectivePipelineSr = when {
            telemetry.pipelineSampleRateHz > 0 -> telemetry.pipelineSampleRateHz
            sinkSampleRateHz > 0 -> sinkSampleRateHz
            telemetry.decoderSampleRateHz > 0 -> telemetry.decoderSampleRateHz
            else -> sourceSr
        }

        val (resamplingLikely, resamplingReason) = evaluateResampling(
            song = song,
            sourceSr = sourceSr,
            decoderSr = telemetry.decoderSampleRateHz,
            pipelineSr = effectivePipelineSr,
            device = device,
            dsp = dsp
        )

        val rgSummary = buildString {
            val parts = mutableListOf<String>()
            rgMeta.trackGainDb?.let { parts += "Track: ${String.format("%+.2f dB", it)}" }
            rgMeta.albumGainDb?.let { parts += "Album: ${String.format("%+.2f dB", it)}" }
            rgMeta.trackPeak?.let { parts += "Peak: ${String.format("%.3f", it)}" }
            if (parts.isEmpty()) append("Sin etiquetas ReplayGain en archivo") else append(parts.joinToString(" • "))
        }

        val containerLabel = song?.containerFormat?.ifBlank { song.format }?.uppercase() ?: "-"
        val codecLabel = song?.codecName?.ifBlank { song.format }?.uppercase() ?: "-"
        val fmtUpper = song?.format?.uppercase().orEmpty()
        val isBridgedTrack = fmtUpper in setOf("DSD", "DSF", "DFF", "AIFF", "AIF", "AIFC")

        val resolvedDecoderLabel = when {
            telemetry.activeDecoderName.isNotBlank() && isBridgedTrack ->
                "Bridge $fmtUpper → WAV + ${telemetry.activeDecoderName}"
            telemetry.activeDecoderName.isNotBlank() -> telemetry.activeDecoderName
            isBridgedTrack -> "Bridge Hi-Res → WAV Float 32-bit"
            else -> "Media3 (${dsp.decoderPreference.label})"
        }

        val pathSteps = buildList {
            if (song != null) {
                val srcBitsText = when {
                    fmtUpper in setOf("DSD", "DSF", "DFF") -> "1-bit DSD"
                    sourceBits > 0 -> "$sourceBits-bit"
                    else -> "Lossy"
                }
                add("1. Origen: $containerLabel ($codecLabel) • $srcBitsText • ${formatRate(sourceSr)} • ${song.channels} ch")
            } else {
                add("1. Origen: Sin pista seleccionada")
            }
            val decSr = telemetry.decoderSampleRateHz.takeIf { it > 0 } ?: sourceSr
            val decEnc = if (telemetry.decoderEncoding != 0) PcmFloatIo.encodingLabel(telemetry.decoderEncoding) else "PCM"
            add("2. Decodificador: $resolvedDecoderLabel • $decEnc @ ${formatRate(decSr)}")
            val dspDesc = when {
                dsp.audioSafeModeEnabled -> "Modo seguro de audio (Bypass puro)"
                activeModules.isEmpty() -> "Bypass (Float 32-bit limpio)"
                else -> activeModules.joinToString(" → ")
            }
            add("3. DSP Zephyr (32-bit Float): $dspDesc")
            add("4. AudioSink (${if (dsp.audioSafeModeEnabled) "PCM Estándar Seguro" else dsp.outputEncodingPreference.label}): ${formatRate(effectivePipelineSr)}")
            if (device != null) {
                add("5. Salida activa: ${device.productName} (${device.deviceType.label})")
            }
        }

        return AudioDiagnosticsReport(
            songTitle = song?.title ?: "Sin pista activa",
            sourceFormat = fmtUpper.ifBlank { "-" },
            containerFormat = containerLabel,
            codecName = codecLabel,
            activeDecoderName = resolvedDecoderLabel,
            decoderPreferenceLabel = dsp.decoderPreference.label,
            isUsingFfmpegDecoder = telemetry.activeDecoderIsFfmpeg,
            sourceSampleRateHz = sourceSr,
            sourceBitDepth = sourceBits,
            sourceBitrateKbps = song?.bitrateKbps ?: 0,
            sourceChannels = song?.channels ?: 2,
            requestedOutputFormat = if (dsp.audioSafeModeEnabled) "Modo seguro (PCM estándar)" else dsp.outputEncodingPreference.label,
            pipelineSampleRateHz = effectivePipelineSr,
            pipelineEncodingLabel = if (dsp.audioSafeModeEnabled) {
                "Modo seguro de audio (Procesadores desactivados)"
            } else {
                "PCM Float 32-bit (${dsp.outputEncodingPreference.label})"
            },
            activeDspModules = activeModules,
            appliedReplayGainDb = telemetry.appliedReplayGainDb,
            normalizationGainDb = telemetry.normalizationGainDb,
            compressorGainReductionDb = telemetry.compressorReductionDb,
            replayGainTagSummary = rgSummary,
            activeDevice = device,
            allDevices = all,
            isResamplingLikely = resamplingLikely,
            resamplingReason = resamplingReason,
            audioPathSteps = pathSteps,
            eqProcessorActive = eqDiagnostics.processorActive,
            eqEnabled = eqDiagnostics.eqEnabled,
            eqSampleRateHz = eqDiagnostics.sampleRateHz,
            eqInputEncodingLabel = eqDiagnostics.inputEncodingLabel,
            eqActiveFilterCount = eqDiagnostics.activeFilterCount,
            adaptiveEqActive = eqDiagnostics.adaptiveEnabled,
            adaptiveEqProfileLabel = eqDiagnostics.adaptiveProfileName,
            adaptiveEqCompensationDb = eqDiagnostics.adaptiveCompensationDb
        )
    }

    companion object {
        fun evaluateResampling(
            song: Song?,
            sourceSr: Int,
            decoderSr: Int,
            pipelineSr: Int,
            device: DetectedAudioDeviceInfo?,
            dsp: com.example.model.AudioDspSettings
        ): Pair<Boolean, String> {
            if (song == null || sourceSr <= 0) {
                return false to "Esperando reproducción para analizar ruta."
            }
            if (song.format.uppercase() in setOf("DSD", "DSF", "DFF")) {
                return true to "Conversión DSD 1-bit (${formatRate(sourceSr)}) → PCM 32-bit Float (${formatRate(pipelineSr)}) para DSP/AudioTrack."
            }
            if (decoderSr > 0 && decoderSr != sourceSr) {
                return true to "El decodificador cambió la frecuencia de ${formatRate(sourceSr)} a ${formatRate(decoderSr)}."
            }
            if (pipelineSr > 0 && pipelineSr != sourceSr) {
                return true to "El AudioSink remuestrea de ${formatRate(sourceSr)} a ${formatRate(pipelineSr)}."
            }
            if (device != null) {
                if (device.deviceType == AudioOutputDeviceType.BLUETOOTH) {
                    val btHint = if (sourceSr !in setOf(44100, 48000, 88200, 96000)) {
                        "Bluetooth A2DP suele limitar/remuestrear fuera de 44.1/48/96 kHz."
                    } else if (sourceSr > 48000) {
                        "Posible remuestreo a 48 kHz salvo códec Hi-Res (LDAC/aptX HD) activo."
                    } else {
                        "Ruta Bluetooth estable (${formatRate(sourceSr)}); el códec A2DP puede recodificar."
                    }
                    return (sourceSr > 48000) to btHint
                }
                val rates = device.sampleRatesHz
                if (rates.isNotEmpty() && sourceSr !in rates) {
                    return true to "El dispositivo '${device.productName}' declara soporte nativo para ${rates.joinToString("/") { formatRate(it) }}; Android Mixer puede remuestrear desde ${formatRate(sourceSr)}."
                }
                if (device.deviceType == AudioOutputDeviceType.SPEAKER && sourceSr != 48000) {
                    return true to "El altavoz interno suele mezclar audio a 48 kHz mediante Android AudioMixer."
                }
            }
            val depthNote = if (dsp.ditherEnabled) {
                " • Con Dither TPDF ${dsp.ditherTargetBits}-bit"
            } else ""
            return false to "Sin remuestreo detectado en DSP (${formatRate(sourceSr)} directo al AudioSink)$depthNote."
        }

        private fun formatRate(hz: Int): String = if (hz >= 1000) {
            val khz = hz / 1000.0
            if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
        } else {
            "$hz Hz"
        }

        fun classifyDeviceType(androidType: Int): AudioOutputDeviceType? {
            if (androidType == AudioDeviceInfo.TYPE_USB_DEVICE ||
                androidType == AudioDeviceInfo.TYPE_USB_ACCESSORY
            ) {
                return AudioOutputDeviceType.USB_DAC
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                androidType == AudioDeviceInfo.TYPE_USB_HEADSET
            ) {
                return AudioOutputDeviceType.USB_DAC
            }
            if (androidType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                androidType == AudioDeviceInfo.TYPE_HEARING_AID
            ) {
                return AudioOutputDeviceType.BLUETOOTH
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (androidType == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    androidType == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            ) {
                return AudioOutputDeviceType.BLUETOOTH
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                androidType == AudioDeviceInfo.TYPE_BLE_BROADCAST
            ) {
                return AudioOutputDeviceType.BLUETOOTH
            }
            if (androidType == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                androidType == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                androidType == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                androidType == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
                androidType == AudioDeviceInfo.TYPE_AUX_LINE
            ) {
                return AudioOutputDeviceType.WIRED_HEADSET
            }
            if (androidType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                androidType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE
            ) {
                return AudioOutputDeviceType.SPEAKER
            }
            return null
        }

        private fun mapAndroidTypeLabel(type: Int): String = when {
            type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Altavoz integrado"
            type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "Altavoz seguro"
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Auriculares con micrófono"
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Auriculares estéreo"
            type == AudioDeviceInfo.TYPE_LINE_ANALOG -> "Salida de línea analógica"
            type == AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Salida digital S/PDIF"
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
            type == AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio / DAC"
            type == AudioDeviceInfo.TYPE_USB_ACCESSORY -> "Accesorio USB Audio"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && type == AudioDeviceInfo.TYPE_USB_HEADSET -> "USB DAC / Headset"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE Audio"
            else -> "Dispositivo #$type"
        }

        private fun mapAudioFormatEncoding(encoding: Int): String = when {
            encoding == AudioFormat.ENCODING_PCM_FLOAT -> "PCM Float 32-bit"
            encoding == AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
            encoding == AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
            else -> "Enc #$encoding"
        }
    }
}
