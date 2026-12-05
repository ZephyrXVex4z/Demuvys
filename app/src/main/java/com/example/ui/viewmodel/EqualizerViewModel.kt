package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioDeviceMonitor
import com.example.audio.DspLiveTelemetry
import com.example.audio.PlaybackController
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.model.AdaptiveEqMode
import com.example.model.AdaptiveEqSpeed
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.DeviceAudioProfile
import com.example.model.EqMode
import com.example.model.EqPreset
import com.example.model.EqState
import com.example.model.EqualizerLiveDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel del Ecualizador paramétrico de 32-bit float (Modo Básico y Avanzado 10-31 bandas),
 * procesadores DSP avanzados (ReplayGain, Normalización, Crossfeed, Compresor, Dither)
 * y perfiles automáticos por dispositivo de salida.
 */
class EqualizerViewModel(
    private val context: Context,
    private val eqRepository: EqRepository,
    private val playbackController: PlaybackController,
    private val settingsRepository: SettingsRepository,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val capabilityManager: CapabilityManager? = null
) : ViewModel() {

    val eqState: StateFlow<EqState> = eqRepository.eqState
    val eqLiveDiagnostics: StateFlow<EqualizerLiveDiagnostics> = eqRepository.liveDiagnostics
    val dspSettings: StateFlow<AudioDspSettings> = playbackController.dspSettings
    val dspTelemetry: StateFlow<DspLiveTelemetry> = playbackController.dspTelemetry
    val dspBypassedActive: StateFlow<Boolean> = playbackController.dspBypassedActive
    val activeDevice: StateFlow<DetectedAudioDeviceInfo?> = playbackController.activeOutputDevice
    val connectedDevices: StateFlow<List<DetectedAudioDeviceInfo>> = playbackController.connectedOutputDevices

    val deviceProfilesAutoSwitch: StateFlow<Boolean> = settingsRepository.settingsFlow
        .map { it.deviceProfilesAutoSwitch }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val deviceProfiles: StateFlow<Map<AudioOutputDeviceType, DeviceAudioProfile>> = settingsRepository.settingsFlow
        .map { it.deviceProfiles }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val presets: StateFlow<List<EqPreset>> = eqRepository.presetsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // Frecuencias logarítmicas muestreadas para dibujar la curva de respuesta en tiempo real
    val curveSampleFrequencies = FloatArray(72) { idx ->
        val ratio = idx / 71.0
        (20.0 * Math.pow(1000.0, ratio)).toFloat()
    }

    fun computeResponseDb(state: EqState): FloatArray =
        ZephyrEqualizerAudioProcessor.computeFrequencyResponseDb(state, curveSampleFrequencies)

    fun computeAdaptiveResponseDb(state: EqState, liveDiag: EqualizerLiveDiagnostics): FloatArray {
        if (!state.enabled || !state.adaptive.enabled) {
            return FloatArray(curveSampleFrequencies.size) { 0f }
        }
        val offsets = if (state.adaptive.frozen) {
            state.adaptive.frozenOffsetsDb
        } else {
            liveDiag.adaptiveBandOffsetsDb
        }
        return ZephyrEqualizerAudioProcessor.computeAdaptiveResponseDb(
            bandOffsetsDb = offsets,
            compensationDb = liveDiag.adaptiveCompensationDb,
            frequenciesHz = curveSampleFrequencies
        )
    }

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch { eqRepository.setEnabled(enabled) }
    }

    fun setMode(mode: EqMode) {
        viewModelScope.launch { eqRepository.setMode(mode) }
    }

    fun setBandCount(count: Int) {
        viewModelScope.launch { eqRepository.setBandCount(count) }
    }

    fun updateBand(index: Int, gainDb: Float? = null, freqHz: Float? = null, qFactor: Float? = null) {
        viewModelScope.launch { eqRepository.updateBand(index, gainDb, freqHz, qFactor) }
    }

    fun setBasicControls(
        bassDb: Float? = null,
        midDb: Float? = null,
        trebleDb: Float? = null,
        bassBoostPercent: Int? = null,
        virtualizerPercent: Int? = null
    ) {
        viewModelScope.launch {
            eqRepository.setBasicControls(bassDb, midDb, trebleDb, bassBoostPercent, virtualizerPercent)
        }
    }

    fun setPreampDb(db: Float) {
        viewModelScope.launch { eqRepository.setPreampDb(db) }
    }

    fun setLimiterEnabled(enabled: Boolean) {
        viewModelScope.launch { eqRepository.setLimiterEnabled(enabled) }
    }

    fun setBalanceLr(balance: Float) {
        viewModelScope.launch { eqRepository.setBalanceLr(balance) }
    }

    fun setAutoEqPerTrack(enabled: Boolean) {
        viewModelScope.launch { eqRepository.setAutoEqPerTrack(enabled) }
    }

    fun setAdaptiveEnabled(enabled: Boolean) {
        viewModelScope.launch { eqRepository.setAdaptiveEnabled(enabled) }
    }

    fun setAdaptiveIntensity(percent: Int) {
        viewModelScope.launch { eqRepository.setAdaptiveIntensity(percent) }
    }

    fun setAdaptiveSpeed(speed: AdaptiveEqSpeed) {
        viewModelScope.launch { eqRepository.setAdaptiveSpeed(speed) }
    }

    fun setAdaptiveMode(mode: AdaptiveEqMode) {
        viewModelScope.launch { eqRepository.setAdaptiveMode(mode) }
    }

    fun setAdaptiveFrozen(frozen: Boolean) {
        viewModelScope.launch { eqRepository.setAdaptiveFrozen(frozen) }
    }

    fun acknowledgeAdaptiveBetaWarning() {
        viewModelScope.launch {
            capabilityManager?.acknowledgeWarning(CapabilityIds.EQ_ADAPTIVE)
        }
    }

    fun applyPreset(preset: EqPreset) {
        viewModelScope.launch { eqRepository.applyPreset(preset) }
    }

    fun savePreset(name: String) {
        viewModelScope.launch {
            val saved = eqRepository.saveCurrentAsPreset(name)
            _statusMessage.value = "Preset '${saved.name}' guardado."
        }
    }

    fun renamePreset(id: Long, newName: String) {
        viewModelScope.launch {
            eqRepository.renamePreset(id, newName)
            _statusMessage.value = "Preset renombrado a '$newName'."
        }
    }

    fun deletePreset(id: Long) {
        viewModelScope.launch {
            eqRepository.deletePreset(id)
            _statusMessage.value = "Preset eliminado."
        }
    }

    fun assignCurrentPresetToCurrentSong() {
        val song = playbackController.uiState.value.currentSong ?: return
        val presetName = eqState.value.presetName
        viewModelScope.launch {
            eqRepository.assignPresetToSong(song.uri, presetName)
            eqRepository.setAutoEqPerTrack(true)
            _statusMessage.value = "Preset '$presetName' asignado a '${song.title}'."
        }
    }

    fun assignCurrentPresetToCurrentAlbum() {
        val song = playbackController.uiState.value.currentSong ?: return
        val presetName = eqState.value.presetName
        viewModelScope.launch {
            eqRepository.assignPresetToAlbum(song.album, presetName)
            eqRepository.setAutoEqPerTrack(true)
            _statusMessage.value = "Preset '$presetName' asignado al álbum '${song.album}'."
        }
    }

    fun exportPresetToUri(uri: Uri) {
        viewModelScope.launch {
            val json = eqRepository.exportCurrentPresetJson()
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                    true
                }.getOrDefault(false)
            }
            _statusMessage.value = if (ok) "Preset exportado correctamente." else "No se pudo exportar el preset."
        }
    }

    fun importPresetFromUri(uri: Uri) {
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                }.getOrNull()
            }
            val imported = if (raw != null) eqRepository.importPresetJson(raw) else null
            _statusMessage.value = if (imported != null) {
                "Preset '${imported.name}' importado y aplicado."
            } else {
                "Archivo JSON de preset inválido."
            }
        }
    }

    fun updateAudioDsp(transform: (AudioDspSettings) -> AudioDspSettings) {
        viewModelScope.launch {
            settingsRepository.updateAudioDsp(transform)
        }
    }

    fun reactivateDspAfterError() {
        playbackController.reactivateDspAfterError()
    }

    fun setDeviceProfilesAutoSwitch(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDeviceProfilesAutoSwitch(enabled)
        }
    }

    fun saveProfileForDevice(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            audioDeviceMonitor.saveCurrentAsProfile(type)
            _statusMessage.value = "Perfil EQ+DSP guardado para ${type.label}."
        }
    }

    fun applyProfileForDevice(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            val ok = audioDeviceMonitor.applyProfileForDevice(type)
            _statusMessage.value = if (ok) {
                "Perfil de ${type.label} aplicado."
            } else {
                "Sin perfil guardado para ${type.label}."
            }
        }
    }

    fun resetProfileForDevice(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            settingsRepository.resetDeviceProfile(type)
            _statusMessage.value = "Perfil de ${type.label} restablecido."
        }
    }

    fun refreshDevices() {
        audioDeviceMonitor.refreshDevices(applyProfileOnChange = false)
    }

    fun clearMessage() {
        _statusMessage.value = null
    }
}
