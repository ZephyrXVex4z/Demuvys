package com.example.data.repository

import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.db.EqAssignmentEntity
import com.example.data.db.EqPresetCodec
import com.example.data.db.EqPresetDao
import com.example.data.db.EqPresetEntity
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.SettingsRepository
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.model.AdaptiveEqMode
import com.example.model.AdaptiveEqSpeed
import com.example.model.EqBandGenerator
import com.example.model.EqMode
import com.example.model.EqPreset
import com.example.model.EqState
import com.example.model.EqualizerLiveDiagnostics
import com.example.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Repositorio del ecualizador paramétrico de 32-bit float.
 * Sincroniza el procesador DSP de Media3, DataStore y Room (presets + asignaciones por pista/álbum).
 */
class EqRepository(
    private val eqPresetDao: EqPresetDao,
    private val settingsRepository: SettingsRepository,
    private val processor: ZephyrEqualizerAudioProcessor,
    private val capabilityManager: CapabilityManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _eqState = MutableStateFlow(EqState())
    val eqState: StateFlow<EqState> = _eqState.asStateFlow()

    val liveDiagnostics: StateFlow<EqualizerLiveDiagnostics> = processor.liveDiagnostics

    val presetsFlow: Flow<List<EqPreset>> = eqPresetDao.observePresets()
        .map { list -> list.map { it.toDomain() } }

    init {
        scope.launch {
            ZephyrDatabase.ensureDefaultPresetsSeeded(eqPresetDao)
            val saved = settingsRepository.getCurrentEqState()
            _eqState.value = saved
            processor.updateEqState(saved)
        }
        if (capabilityManager != null) {
            scope.launch {
                processor.setAdaptiveCapabilityEnabled(
                    capabilityManager.getCurrentSnapshot().isEnabled(CapabilityIds.EQ_ADAPTIVE)
                )
                capabilityManager.capabilitiesFlow.collect { caps ->
                    processor.setAdaptiveCapabilityEnabled(caps.isEnabled(CapabilityIds.EQ_ADAPTIVE))
                }
            }
        }
    }

    private suspend fun commitState(newState: EqState) {
        _eqState.value = newState
        if (capabilityManager != null) {
            processor.setAdaptiveCapabilityEnabled(
                capabilityManager.getCurrentSnapshot().isEnabled(CapabilityIds.EQ_ADAPTIVE)
            )
        }
        processor.updateEqState(newState)
        settingsRepository.saveEqState(newState)
    }

    suspend fun setEnabled(enabled: Boolean) {
        commitState(_eqState.value.copy(enabled = enabled))
    }

    suspend fun setMode(mode: EqMode) {
        commitState(_eqState.value.copy(mode = mode))
    }

    suspend fun setBandCount(count: Int) {
        val clamped = count.coerceIn(10, 31)
        val cur = _eqState.value
        val resampled = EqBandGenerator.resampleBands(cur.bands, clamped)
        commitState(cur.copy(bandCount = clamped, bands = resampled, presetName = "Personalizado"))
    }

    suspend fun updateBand(index: Int, gainDb: Float? = null, freqHz: Float? = null, qFactor: Float? = null) {
        val cur = _eqState.value
        if (index !in cur.bands.indices) return
        val updatedBands = cur.bands.mapIndexed { idx, band ->
            if (idx == index) {
                band.copy(
                    gainDb = (gainDb ?: band.gainDb).coerceIn(-15f, 15f),
                    frequencyHz = (freqHz ?: band.frequencyHz).coerceIn(20f, 20000f),
                    qFactor = (qFactor ?: band.qFactor).coerceIn(0.3f, 10f)
                )
            } else {
                band
            }
        }
        commitState(cur.copy(bands = updatedBands, presetName = "Personalizado"))
    }

    suspend fun setBasicControls(
        bassDb: Float? = null,
        midDb: Float? = null,
        trebleDb: Float? = null,
        bassBoostPercent: Int? = null,
        virtualizerPercent: Int? = null
    ) {
        val cur = _eqState.value
        commitState(
            cur.copy(
                basicBassDb = (bassDb ?: cur.basicBassDb).coerceIn(-12f, 12f),
                basicMidDb = (midDb ?: cur.basicMidDb).coerceIn(-12f, 12f),
                basicTrebleDb = (trebleDb ?: cur.basicTrebleDb).coerceIn(-12f, 12f),
                bassBoostPercent = (bassBoostPercent ?: cur.bassBoostPercent).coerceIn(0, 100),
                virtualizerPercent = (virtualizerPercent ?: cur.virtualizerPercent).coerceIn(0, 100),
                presetName = "Personalizado"
            )
        )
    }

    suspend fun setPreampDb(preampDb: Float) {
        commitState(_eqState.value.copy(preampDb = preampDb.coerceIn(-15f, 12f)))
    }

    suspend fun setLimiterEnabled(enabled: Boolean) {
        commitState(_eqState.value.copy(limiterEnabled = enabled))
    }

    suspend fun setLimiterThresholdDb(db: Float) {
        commitState(_eqState.value.copy(limiterThresholdDb = db.coerceIn(-6f, 0f)))
    }

    suspend fun setBalanceLr(balance: Float) {
        commitState(_eqState.value.copy(balanceLr = balance.coerceIn(-1f, 1f)))
    }

    suspend fun setAutoEqPerTrack(enabled: Boolean) {
        commitState(_eqState.value.copy(autoEqPerTrack = enabled))
    }

    suspend fun setAdaptiveEnabled(enabled: Boolean) {
        val cur = _eqState.value
        commitState(cur.copy(adaptive = cur.adaptive.copy(enabled = enabled)))
    }

    suspend fun setAdaptiveIntensity(percent: Int) {
        val cur = _eqState.value
        commitState(cur.copy(adaptive = cur.adaptive.copy(intensityPercent = percent.coerceIn(0, 100))))
    }

    suspend fun setAdaptiveSpeed(speed: AdaptiveEqSpeed) {
        val cur = _eqState.value
        commitState(cur.copy(adaptive = cur.adaptive.copy(speed = speed)))
    }

    suspend fun setAdaptiveMode(mode: AdaptiveEqMode) {
        val cur = _eqState.value
        commitState(cur.copy(adaptive = cur.adaptive.copy(mode = mode)))
    }

    suspend fun setAdaptiveFrozen(frozen: Boolean) {
        val cur = _eqState.value
        val frozenOffsets = if (frozen) {
            processor.getCurrentAdaptiveOffsetsList()
        } else {
            cur.adaptive.frozenOffsetsDb
        }
        commitState(
            cur.copy(
                adaptive = cur.adaptive.copy(
                    frozen = frozen,
                    frozenOffsetsDb = frozenOffsets
                )
            )
        )
    }

    suspend fun applyRestoredState(restored: EqState) {
        commitState(restored)
    }

    suspend fun applyPreset(preset: EqPreset) {
        val cur = _eqState.value
        val adaptedBands = if (preset.bands.size == cur.bandCount) {
            preset.bands
        } else {
            EqBandGenerator.resampleBands(preset.bands, cur.bandCount)
        }
        commitState(
            cur.copy(
                enabled = true,
                presetName = preset.name,
                bands = adaptedBands,
                basicBassDb = preset.basicBassDb,
                basicMidDb = preset.basicMidDb,
                basicTrebleDb = preset.basicTrebleDb,
                bassBoostPercent = preset.bassBoostPercent,
                virtualizerPercent = preset.virtualizerPercent,
                preampDb = preset.preampDb,
                limiterEnabled = preset.limiterEnabled,
                balanceLr = preset.balanceLr
            )
        )
    }

    suspend fun applyPresetByName(name: String): EqPreset? {
        ZephyrDatabase.ensureDefaultPresetsSeeded(eqPresetDao)
        val found = eqPresetDao.getPresetByName(name.trim())?.toDomain()
            ?: presetsFlow.first().find { it.name.equals(name.trim(), ignoreCase = true) }
            ?: return null
        applyPreset(found)
        return found
    }

    suspend fun saveCurrentAsPreset(name: String): EqPreset {
        val cleanName = name.trim().ifBlank { "Mi Preset" }
        val cur = _eqState.value
        val existing = eqPresetDao.getPresetByName(cleanName)
        val preset = EqPreset(
            id = if (existing != null && !existing.isBuiltIn) existing.id else 0L,
            name = cleanName,
            isBuiltIn = false,
            mode = cur.mode,
            bandCount = cur.bandCount,
            bands = cur.bands,
            basicBassDb = cur.basicBassDb,
            basicMidDb = cur.basicMidDb,
            basicTrebleDb = cur.basicTrebleDb,
            bassBoostPercent = cur.bassBoostPercent,
            virtualizerPercent = cur.virtualizerPercent,
            preampDb = cur.preampDb,
            limiterEnabled = cur.limiterEnabled,
            balanceLr = cur.balanceLr
        )
        val newId = eqPresetDao.upsertPreset(EqPresetEntity.fromDomain(preset))
        val saved = preset.copy(id = newId)
        commitState(cur.copy(presetName = saved.name))
        return saved
    }

    suspend fun renamePreset(id: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            eqPresetDao.renamePreset(id, clean)
        }
    }

    suspend fun deletePreset(id: Long) {
        eqPresetDao.deletePreset(id)
    }

    fun exportCurrentPresetJson(name: String = _eqState.value.presetName): String {
        val cur = _eqState.value
        return EqPresetCodec.exportPresetJson(
            EqPreset(
                name = name,
                isBuiltIn = false,
                mode = cur.mode,
                bandCount = cur.bandCount,
                bands = cur.bands,
                basicBassDb = cur.basicBassDb,
                basicMidDb = cur.basicMidDb,
                basicTrebleDb = cur.basicTrebleDb,
                bassBoostPercent = cur.bassBoostPercent,
                virtualizerPercent = cur.virtualizerPercent,
                preampDb = cur.preampDb,
                limiterEnabled = cur.limiterEnabled,
                balanceLr = cur.balanceLr
            )
        )
    }

    suspend fun importPresetJson(rawJson: String): EqPreset? {
        val parsed = EqPresetCodec.importPresetJson(rawJson) ?: return null
        val savedId = eqPresetDao.upsertPreset(EqPresetEntity.fromDomain(parsed))
        val saved = parsed.copy(id = savedId)
        applyPreset(saved)
        return saved
    }

    suspend fun assignPresetToSong(songUri: String, presetName: String?) {
        val key = "song:$songUri"
        if (presetName.isNullOrBlank()) {
            eqPresetDao.clearAssignment(key)
        } else {
            eqPresetDao.setAssignment(EqAssignmentEntity(key, presetName))
        }
    }

    suspend fun assignPresetToAlbum(albumName: String, presetName: String?) {
        val key = "album:$albumName"
        if (presetName.isNullOrBlank()) {
            eqPresetDao.clearAssignment(key)
        } else {
            eqPresetDao.setAssignment(EqAssignmentEntity(key, presetName))
        }
    }

    suspend fun getAssignedPresetForSong(song: Song): String? {
        return eqPresetDao.getAssignedPresetName("song:${song.uri}")
            ?: eqPresetDao.getAssignedPresetName("album:${song.album}")
    }

    suspend fun applyAutoEqForSong(song: Song) {
        if (!_eqState.value.autoEqPerTrack) return
        val assigned = getAssignedPresetForSong(song) ?: return
        applyPresetByName(assigned)
    }
}
