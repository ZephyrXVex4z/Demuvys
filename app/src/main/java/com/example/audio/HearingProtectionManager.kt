// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.AudioOutputDeviceType
import com.example.model.CapLimitPrompt
import com.example.model.DailyExposureRecord
import com.example.model.EqMode
import com.example.model.ExposureAlertPrompt
import com.example.model.ExposureStatsState
import com.example.model.HearingActionResult
import com.example.model.HearingProtectionCodec
import com.example.model.HearingProtectionSettings
import com.example.model.HearingProtectionUiState
import com.example.model.NightModeCompressorSnapshot
import com.example.model.PinHashHelper
import com.example.model.SafeVolumePreset
import com.example.model.VolumeBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow

/**
 * Gestor central de Protección Auditiva para MuZicBit:
 * - Vigila STREAM_MUSIC únicamente mientras la app reproduce localmente y aplica topes por salida.
 * - Techo digital complementario aplicado vía ExoPlayer.volume sin modificar ZephyrEqualizerAudioProcessor.kt.
 * - Limitador de picos, normalización LUFS, Modo noche, Arranque suave y Volumen seguro al conectar auriculares.
 * - Estimación local de exposición diaria/semanal por dispositivo y banda de volumen + avisos de descanso.
 * - Bloqueo opcional con PIN numérico (hash SHA-256 con salt).
 */
class HearingProtectionManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val eqRepository: EqRepository,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val dspCoordinator: ZephyrDspCoordinator,
    private val equalizerProcessor: ZephyrEqualizerAudioProcessor,
    private val logManager: ZephyrLogManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _uiState = MutableStateFlow(HearingProtectionUiState())
    val uiState: StateFlow<HearingProtectionUiState> = _uiState.asStateFlow()

    private val _digitalGainFactor = MutableStateFlow(1.0f)
    val digitalGainFactor: StateFlow<Float> = _digitalGainFactor.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var overrideCountdownJob: Job? = null
    private var exposureTickerJob: Job? = null
    private var softStartFadeJob: Job? = null
    private var lastFadeTriggerAtMs: Long = 0L

    private var lastObservedDeviceType: AudioOutputDeviceType? = null
    private var lastObservedVolumeIndex: Int = -1
    private var lastInternalClampAtMs: Long = 0L
    private var lastInternalClampedIndex: Int = -1
    private var lastExposureFlushAtMs: Long = 0L
    private var unsavedExposureTicks: Int = 0
    private var lastAlertShownForDateKey: String = ""
    private var currentExposureStats: ExposureStatsState = ExposureStatsState()

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val streamType = intent?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", AudioManager.STREAM_MUSIC)
                ?: AudioManager.STREAM_MUSIC
            if (streamType == AudioManager.STREAM_MUSIC) {
                handleSystemVolumeChanged()
            }
        }
    }

    private val volumeContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            super.onChange(selfChange, uri)
            handleSystemVolumeChanged()
        }
    }

    init {
        refreshSystemVolumeSnapshot()
        registerVolumeMonitors()
        observeSettingsAndAudioState()
        observeActiveDeviceTransitions()
    }

    private fun registerVolumeMonitors() {
        runCatching {
            ContextCompat.registerReceiver(
                context,
                volumeReceiver,
                IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                volumeContentObserver
            )
        }
    }

    private fun observeSettingsAndAudioState() {
        scope.launch {
            settingsRepository.exposureStatsFlow.collect { stats ->
                currentExposureStats = stats
                _uiState.update { it.copy(exposureStats = stats) }
            }
        }

        scope.launch {
            combine(
                settingsRepository.settingsFlow.map { it.hearingProtection }.distinctUntilChanged(),
                eqRepository.eqState,
                dspCoordinator.dspSettings,
                dspCoordinator.telemetry
            ) { hp, eq, dsp, telemetry ->
                val state = _uiState.value
                val ceilingActive = hp.enabled &&
                    hp.activePreset != SafeVolumePreset.UNLIMITED &&
                    state.overrideRemainingMs <= 0L

                val eqPreamp = if (eq.enabled) eq.preampDb else 0f
                val eqPeakBand = if (eq.enabled) {
                    if (eq.mode == EqMode.BASIC) {
                        maxOf(0f, eq.basicBassDb, eq.basicMidDb, eq.basicTrebleDb)
                    } else {
                        (eq.bands.maxOfOrNull { it.gainDb } ?: 0f).coerceAtLeast(0f)
                    }
                } else {
                    0f
                }
                val rgBoost = if (dsp.replayGainEnabled) {
                    maxOf(dsp.replayGainPreampDb.coerceAtLeast(0f), telemetry.appliedReplayGainDb.coerceAtLeast(0f))
                } else {
                    0f
                }
                val normBoost = if (dsp.normalizationEnabled) {
                    telemetry.normalizationGainDb.coerceAtLeast(0f)
                } else {
                    0f
                }
                val estimatedPeakDb = eqPreamp + eqPeakBand + rgBoost + normBoost
                val ceilingDb = hp.digitalCeilingDb.coerceIn(-6f, 0f)
                val excessDb = if (ceilingActive) (estimatedPeakDb - ceilingDb).coerceAtLeast(0f) else 0f
                val attenuationDb = if (excessDb > 0.05f) -excessDb else 0f
                val linear = if (excessDb > 0.05f) {
                    10.0.pow((attenuationDb / 20.0)).toFloat().coerceIn(0.10f, 1.0f)
                } else {
                    1.0f
                }
                Triple(hp, linear, attenuationDb)
            }.collectLatest { (hp, linear, attenuationDb) ->
                _digitalGainFactor.value = linear
                _uiState.update { cur ->
                    val cap = hp.capFor(cur.activeDeviceType)
                    val unlocked = if (!hp.isPinConfigured) false else cur.isPinUnlockedInSession
                    cur.copy(
                        settings = hp,
                        activeCapPercent = cap,
                        digitalCeilingLinearGain = linear,
                        digitalAttenuationDb = attenuationDb,
                        isPinUnlockedInSession = unlocked
                    )
                }
                if (_uiState.value.isEnforcementActiveNow) {
                    enforceVolumeCapIfNeeded(triggerPromptIfAbove = false)
                }
            }
        }
    }

    private fun observeActiveDeviceTransitions() {
        scope.launch {
            audioDeviceMonitor.activeDevice.collect { device ->
                val devType = device?.deviceType ?: AudioOutputDeviceType.SPEAKER
                val devName = device?.productName ?: devType.label
                val previous = lastObservedDeviceType
                lastObservedDeviceType = devType

                _uiState.update { cur ->
                    cur.copy(
                        activeDeviceType = devType,
                        activeDeviceName = devName,
                        activeCapPercent = cur.settings.capFor(devType),
                        pendingCapPrompt = null
                    )
                }

                if (previous != null && previous != devType) {
                    handleOutputDeviceChanged(previous, devType)
                } else if (_uiState.value.isEnforcementActiveNow) {
                    enforceVolumeCapIfNeeded(triggerPromptIfAbove = false)
                }
            }
        }
    }

    private fun handleOutputDeviceChanged(previous: AudioOutputDeviceType, newType: AudioOutputDeviceType) {
        val state = _uiState.value
        val s = state.settings
        if (state.isPlayingLocally && !state.isCasting && s.enabled && s.activePreset != SafeVolumePreset.UNLIMITED) {
            triggerSoftStartIfNeeded(reason = "device_change:$previous->$newType")
        }

        if (s.enabled &&
            s.activePreset != SafeVolumePreset.UNLIMITED &&
            s.safeOnConnectEnabled &&
            (newType == AudioOutputDeviceType.WIRED_HEADSET || newType == AudioOutputDeviceType.BLUETOOTH)
        ) {
            val maxIdx = getStreamMaxVolumeSafe()
            val curIdx = getStreamVolumeSafe(maxIdx)
            val curPct = HearingProtectionCodec.volumeIndexToPercent(curIdx, maxIdx)
            val targetPct = minOf(s.safeOnConnectPercent.coerceIn(30, 85), s.capFor(newType))
            val targetIdx = HearingProtectionCodec.maxAllowedVolumeIndex(targetPct, maxIdx)
            if (curIdx > targetIdx) {
                applySystemVolumeIndex(targetIdx)
                refreshSystemVolumeSnapshot()
                val msg = "Volumen seguro al conectar ${newType.label}: reducido de $curPct% a $targetPct%."
                _events.tryEmit(msg)
                logManager?.i(LogCategory.AUDIO, "HearingProtection", msg)
            }
        } else if (state.isEnforcementActiveNow) {
            enforceVolumeCapIfNeeded(triggerPromptIfAbove = false)
        }
    }

    fun onPlaybackStateChanged(isPlaying: Boolean, isCasting: Boolean) {
        val prevPlayingLocally = _uiState.value.isPlayingLocally
        val nowPlayingLocally = isPlaying && !isCasting
        _uiState.update {
            it.copy(
                isPlayingLocally = nowPlayingLocally,
                isCasting = isCasting
            )
        }

        if (nowPlayingLocally && !prevPlayingLocally) {
            refreshSystemVolumeSnapshot()
            enforceVolumeCapIfNeeded(triggerPromptIfAbove = false, notifyIfLowered = true)
            startExposureTicker()
        } else if (!nowPlayingLocally && prevPlayingLocally) {
            stopExposureTickerAndFlush()
        }
    }

    fun onPlaybackStartedOrSeeked(reason: String, crossfadeMinSeconds: Int = 0) {
        val state = _uiState.value
        if (state.isCasting) {
            softStartFadeJob?.cancel()
            equalizerProcessor.setFadeGain(1.0f)
            return
        }
        triggerSoftStartIfNeeded(reason = reason, overrideMinSeconds = crossfadeMinSeconds)
    }

    fun triggerSoftStartIfNeeded(reason: String, overrideMinSeconds: Int = 0) {
        val state = _uiState.value
        if (state.isCasting) {
            softStartFadeJob?.cancel()
            equalizerProcessor.setFadeGain(1.0f)
            return
        }
        val hpSeconds = if (state.settings.enabled && state.settings.activePreset != SafeVolumePreset.UNLIMITED) {
            state.settings.softStartSeconds.coerceIn(0, 3)
        } else {
            0
        }
        val now = System.currentTimeMillis()
        if (reason == "play_state" && softStartFadeJob?.isActive == true && (now - lastFadeTriggerAtMs) < 250L) {
            return
        }
        val durationSec = maxOf(hpSeconds, overrideMinSeconds.coerceAtLeast(0))
        softStartFadeJob?.cancel()
        if (durationSec <= 0) {
            equalizerProcessor.setFadeGain(1.0f)
            return
        }
        lastFadeTriggerAtMs = now
        softStartFadeJob = scope.launch {
            val steps = (durationSec * 25).coerceIn(10, 80)
            val stepDelayMs = ((durationSec * 1000L) / steps).coerceAtLeast(16L)
            equalizerProcessor.setFadeGain(0.06f)
            for (i in 1..steps) {
                val progress = i.toFloat() / steps.toFloat()
                val curved = 0.06f + 0.94f * (progress * progress)
                equalizerProcessor.setFadeGain(curved.coerceIn(0.06f, 1.0f))
                delay(stepDelayMs)
            }
            equalizerProcessor.setFadeGain(1.0f)
        }
    }

    fun refreshSystemVolumeSnapshot() {
        val maxIdx = getStreamMaxVolumeSafe()
        val curIdx = getStreamVolumeSafe(maxIdx)
        val pct = HearingProtectionCodec.volumeIndexToPercent(curIdx, maxIdx)
        if (lastObservedVolumeIndex < 0) {
            lastObservedVolumeIndex = curIdx
        }
        _uiState.update {
            it.copy(
                currentSystemVolumeIndex = curIdx,
                maxSystemVolumeIndex = maxIdx,
                currentVolumePercent = pct
            )
        }
    }

    private fun handleSystemVolumeChanged() {
        val now = System.currentTimeMillis()
        val maxIdx = getStreamMaxVolumeSafe()
        val newIdx = getStreamVolumeSafe(maxIdx)
        val newPct = HearingProtectionCodec.volumeIndexToPercent(newIdx, maxIdx)

        if (now - lastInternalClampAtMs < 400L && newIdx <= lastInternalClampedIndex) {
            lastObservedVolumeIndex = newIdx
            _uiState.update {
                it.copy(
                    currentSystemVolumeIndex = newIdx,
                    maxSystemVolumeIndex = maxIdx,
                    currentVolumePercent = newPct
                )
            }
            return
        }

        val state = _uiState.value
        val capPct = state.settings.capFor(state.activeDeviceType)
        val maxAllowedIdx = HearingProtectionCodec.maxAllowedVolumeIndex(capPct, maxIdx)

        if (state.isEnforcementActiveNow && capPct < 100 && newIdx > maxAllowedIdx) {
            val userTriedRaising = newIdx > lastObservedVolumeIndex || lastObservedVolumeIndex >= maxAllowedIdx
            applySystemVolumeIndex(maxAllowedIdx)
            val clampedPct = HearingProtectionCodec.volumeIndexToPercent(maxAllowedIdx, maxIdx)
            lastObservedVolumeIndex = maxAllowedIdx
            _uiState.update {
                it.copy(
                    currentSystemVolumeIndex = maxAllowedIdx,
                    maxSystemVolumeIndex = maxIdx,
                    currentVolumePercent = clampedPct,
                    pendingCapPrompt = if (userTriedRaising) {
                        CapLimitPrompt(
                            deviceType = state.activeDeviceType,
                            capPercent = capPct,
                            attemptedPercent = newPct,
                            timestampMs = now
                        )
                    } else {
                        it.pendingCapPrompt
                    }
                )
            }
            if (userTriedRaising) {
                _events.tryEmit("Límite de protección activo ($capPct% en ${state.activeDeviceType.label})")
            }
            return
        }

        lastObservedVolumeIndex = newIdx
        _uiState.update {
            it.copy(
                currentSystemVolumeIndex = newIdx,
                maxSystemVolumeIndex = maxIdx,
                currentVolumePercent = newPct
            )
        }
    }

    fun enforceVolumeCapIfNeeded(
        triggerPromptIfAbove: Boolean = false,
        notifyIfLowered: Boolean = false
    ): Boolean {
        val state = _uiState.value
        if (!state.isEnforcementActiveNow) {
            refreshSystemVolumeSnapshot()
            return false
        }
        val maxIdx = getStreamMaxVolumeSafe()
        val curIdx = getStreamVolumeSafe(maxIdx)
        val capPct = state.settings.capFor(state.activeDeviceType)
        if (capPct >= 100) {
            refreshSystemVolumeSnapshot()
            return false
        }
        val maxAllowedIdx = HearingProtectionCodec.maxAllowedVolumeIndex(capPct, maxIdx)
        if (curIdx <= maxAllowedIdx) {
            refreshSystemVolumeSnapshot()
            return false
        }
        val attemptedPct = HearingProtectionCodec.volumeIndexToPercent(curIdx, maxIdx)
        applySystemVolumeIndex(maxAllowedIdx)
        val clampedPct = HearingProtectionCodec.volumeIndexToPercent(maxAllowedIdx, maxIdx)
        lastObservedVolumeIndex = maxAllowedIdx
        _uiState.update {
            it.copy(
                currentSystemVolumeIndex = maxAllowedIdx,
                maxSystemVolumeIndex = maxIdx,
                currentVolumePercent = clampedPct,
                pendingCapPrompt = if (triggerPromptIfAbove) {
                    CapLimitPrompt(
                        deviceType = state.activeDeviceType,
                        capPercent = capPct,
                        attemptedPercent = attemptedPct,
                        timestampMs = System.currentTimeMillis()
                    )
                } else {
                    it.pendingCapPrompt
                }
            )
        }
        if (notifyIfLowered) {
            _events.tryEmit("Límite de protección activo: volumen ajustado al $capPct% (${state.activeDeviceType.label}).")
        }
        return true
    }

    /**
     * Ajusta el volumen STREAM_MUSIC desde la barra integrada del reproductor.
     * Si el usuario intenta subir por encima del límite activo, bloquea en el tope y muestra
     * el aviso "Límite de protección activo" con la opción "Permitir 10 minutos más".
     */
    fun setStreamVolumePercentFromPlayer(targetPercent: Int) {
        val state = _uiState.value
        val clampedReq = targetPercent.coerceIn(0, 100)
        val maxIdx = getStreamMaxVolumeSafe()
        val capPct = state.settings.capFor(state.activeDeviceType)

        if (state.isLimitArmed && capPct < 100 && clampedReq > capPct) {
            val maxAllowedIdx = HearingProtectionCodec.maxAllowedVolumeIndex(capPct, maxIdx)
            applySystemVolumeIndex(maxAllowedIdx)
            val clampedPct = HearingProtectionCodec.volumeIndexToPercent(maxAllowedIdx, maxIdx)
            lastObservedVolumeIndex = maxAllowedIdx
            _uiState.update {
                it.copy(
                    currentSystemVolumeIndex = maxAllowedIdx,
                    maxSystemVolumeIndex = maxIdx,
                    currentVolumePercent = clampedPct,
                    pendingCapPrompt = CapLimitPrompt(
                        deviceType = state.activeDeviceType,
                        capPercent = capPct,
                        attemptedPercent = clampedReq,
                        timestampMs = System.currentTimeMillis()
                    )
                )
            }
            _events.tryEmit("Límite de protección activo ($capPct%)")
            return
        }

        val targetIdx = HearingProtectionCodec.percentToVolumeIndex(clampedReq, maxIdx)
        applySystemVolumeIndex(targetIdx)
        val actualPct = HearingProtectionCodec.volumeIndexToPercent(targetIdx, maxIdx)
        lastObservedVolumeIndex = targetIdx
        _uiState.update {
            it.copy(
                currentSystemVolumeIndex = targetIdx,
                maxSystemVolumeIndex = maxIdx,
                currentVolumePercent = actualPct,
                pendingCapPrompt = null
            )
        }
    }

    fun dismissCapPrompt() {
        _uiState.update { it.copy(pendingCapPrompt = null) }
    }

    fun dismissExposureAlert() {
        _uiState.update { it.copy(pendingExposureAlert = null) }
    }

    suspend fun muteExposureAlertsToday(): HearingActionResult {
        val todayKey = currentDateKey()
        settingsRepository.updateHearingProtectionSettings {
            it.copy(mutedAlertsDateKey = todayKey)
        }
        _uiState.update {
            it.copy(
                settings = it.settings.copy(mutedAlertsDateKey = todayKey),
                pendingExposureAlert = null
            )
        }
        _events.tryEmit("Avisos de exposición silenciados por hoy.")
        return HearingActionResult(true, message = "Avisos silenciados para hoy ($todayKey).")
    }

    fun verifyPin(pinAttempt: String?): Boolean {
        val s = _uiState.value.settings
        if (!s.isPinConfigured) return true
        if (pinAttempt.isNullOrBlank()) return false
        return PinHashHelper.verifyPin(pinAttempt.trim(), s.pinSalt, s.pinHash)
    }

    fun unlockPinForSession(pinAttempt: String): HearingActionResult {
        if (!_uiState.value.settings.isPinConfigured) {
            return HearingActionResult(true, message = "No hay PIN configurado.")
        }
        return if (verifyPin(pinAttempt)) {
            _uiState.update { it.copy(isPinUnlockedInSession = true) }
            HearingActionResult(true, message = "Protección auditiva desbloqueada para esta sesión.")
        } else {
            HearingActionResult(false, requiresPin = true, message = "PIN incorrecto.")
        }
    }

    fun lockPinSession() {
        _uiState.update { it.copy(isPinUnlockedInSession = false) }
    }

    private fun checkPinForSettingsMutation(pinAttempt: String?): HearingActionResult? {
        val state = _uiState.value
        if (!state.settings.isPinConfigured) return null
        if (state.isPinUnlockedInSession) return null
        if (verifyPin(pinAttempt)) {
            _uiState.update { it.copy(isPinUnlockedInSession = true) }
            return null
        }
        return HearingActionResult(
            success = false,
            requiresPin = true,
            message = "Bloqueado con PIN. Desbloquea primero la protección auditiva."
        )
    }

    /**
     * Activa una extensión temporal de 10 minutos tras confirmación explícita del usuario
     * (y verificación del PIN si el bloqueo está activo).
     */
    fun grantTenMinuteOverride(confirmed: Boolean, pinAttempt: String? = null): HearingActionResult {
        if (!confirmed) {
            return HearingActionResult(false, message = "Se requiere confirmación explícita para permitir 10 minutos más.")
        }
        val settings = _uiState.value.settings
        if (settings.isPinConfigured && !verifyPin(pinAttempt)) {
            return HearingActionResult(
                success = false,
                requiresPin = true,
                message = if (pinAttempt.isNullOrBlank()) "Introduce el PIN para permitir 10 minutos más." else "PIN incorrecto."
            )
        }

        overrideCountdownJob?.cancel()
        val durationMs = 10 * 60_000L
        _uiState.update {
            it.copy(
                overrideRemainingMs = durationMs,
                pendingCapPrompt = null
            )
        }
        overrideCountdownJob = scope.launch {
            var remaining = durationMs
            while (remaining > 0L) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _uiState.update { it.copy(overrideRemainingMs = remaining) }
            }
            _uiState.update { it.copy(overrideRemainingMs = 0L) }
            enforceVolumeCapIfNeeded(triggerPromptIfAbove = false, notifyIfLowered = true)
            _events.tryEmit("Extensión de 10 minutos finalizada: límite de protección reactivado.")
        }
        _events.tryEmit("Límite omitido temporalmente durante 10 minutos.")
        logManager?.i(LogCategory.AUDIO, "HearingProtection", "Extensión de 10 minutos activada por el usuario.")
        return HearingActionResult(true, message = "Extensión de 10 minutos activa.")
    }

    fun cancelTenMinuteOverride() {
        overrideCountdownJob?.cancel()
        overrideCountdownJob = null
        _uiState.update { it.copy(overrideRemainingMs = 0L) }
        enforceVolumeCapIfNeeded(triggerPromptIfAbove = false, notifyIfLowered = true)
    }

    suspend fun setProtectionEnabled(enabled: Boolean, pinAttempt: String? = null): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val nextPreset = if (!enabled) {
            SafeVolumePreset.UNLIMITED
        } else if (_uiState.value.settings.activePreset == SafeVolumePreset.UNLIMITED) {
            SafeVolumePreset.BALANCED
        } else {
            _uiState.value.settings.activePreset
        }
        settingsRepository.updateHearingProtectionSettings {
            it.copy(enabled = enabled, activePreset = nextPreset)
        }
        if (!enabled) {
            overrideCountdownJob?.cancel()
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(enabled = false, activePreset = nextPreset),
                    overrideRemainingMs = 0L,
                    pendingCapPrompt = null
                )
            }
        } else {
            _uiState.update {
                it.copy(settings = it.settings.copy(enabled = true, activePreset = nextPreset))
            }
        }
        return HearingActionResult(
            true,
            message = if (enabled) "Protección auditiva activada." else "Protección auditiva desactivada."
        )
    }

    suspend fun setDeviceCapPercent(
        deviceType: AudioOutputDeviceType,
        percent: Int,
        pinAttempt: String? = null
    ): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val clamped = percent.coerceIn(30, 100)
        settingsRepository.updateHearingProtectionSettings { cur ->
            cur.withCapFor(deviceType, clamped).copy(enabled = true)
        }
        _uiState.update { cur ->
            val updated = cur.settings.withCapFor(deviceType, clamped).copy(enabled = true)
            cur.copy(settings = updated, activeCapPercent = updated.capFor(cur.activeDeviceType))
        }
        return HearingActionResult(true, message = "Límite de ${deviceType.label}: $clamped%.")
    }

    suspend fun setDigitalCeilingDb(ceilingDb: Float, pinAttempt: String? = null): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val clamped = ceilingDb.coerceIn(-6.0f, 0.0f)
        settingsRepository.updateHearingProtectionSettings {
            it.copy(digitalCeilingDb = clamped)
        }
        _uiState.update {
            it.copy(settings = it.settings.copy(digitalCeilingDb = clamped))
        }
        return HearingActionResult(
            true,
            message = "Techo digital fijado en ${String.format(Locale.US, "%.1f", clamped)} dBFS."
        )
    }

    suspend fun setPeakLimiter(
        enabled: Boolean,
        thresholdDb: Float? = null,
        pinAttempt: String? = null
    ): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val cur = _uiState.value.settings
        val nextThreshold = (thresholdDb ?: cur.peakLimiterThresholdDb).coerceIn(-6.0f, 0.0f)
        settingsRepository.updateHearingProtectionSettings {
            it.copy(peakLimiterEnabled = enabled, peakLimiterThresholdDb = nextThreshold)
        }
        _uiState.update {
            it.copy(settings = it.settings.copy(peakLimiterEnabled = enabled, peakLimiterThresholdDb = nextThreshold))
        }
        eqRepository.setLimiterEnabled(enabled)
        eqRepository.setLimiterThresholdDb(nextThreshold)
        return HearingActionResult(
            true,
            message = if (enabled) "Limitador de picos activo (${String.format(Locale.US, "%.1f", nextThreshold)} dBFS)."
            else "Limitador de picos desactivado."
        )
    }

    suspend fun setLoudnessNormalization(
        enabled: Boolean,
        targetLufs: Float? = null,
        pinAttempt: String? = null
    ): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val cur = _uiState.value.settings
        val nextTarget = (targetLufs ?: cur.loudnessTargetLufs).coerceIn(-24.0f, -6.0f)
        settingsRepository.updateHearingProtectionSettings {
            it.copy(loudnessNormalizationEnabled = enabled, loudnessTargetLufs = nextTarget)
        }
        _uiState.update {
            it.copy(settings = it.settings.copy(loudnessNormalizationEnabled = enabled, loudnessTargetLufs = nextTarget))
        }
        settingsRepository.updateAudioDsp { dsp ->
            dsp.copy(normalizationEnabled = enabled, normalizationTargetDb = nextTarget)
        }
        return HearingActionResult(
            true,
            message = if (enabled) "Normalización activa (${nextTarget.toInt()} LUFS / dBFS)."
            else "Normalización de volumen desactivada."
        )
    }

    suspend fun setNightModeEnabled(enabled: Boolean, pinAttempt: String? = null): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val curHp = _uiState.value.settings
        val curDsp = dspCoordinator.dspSettings.value
        if (enabled && !curHp.nightModeEnabled) {
            val snapshot = NightModeCompressorSnapshot(
                hadPreviousSnapshot = true,
                previousEnabled = curDsp.compressorEnabled,
                previousThresholdDb = curDsp.compressorThresholdDb,
                previousRatio = curDsp.compressorRatio,
                previousAttackMs = curDsp.compressorAttackMs,
                previousReleaseMs = curDsp.compressorReleaseMs,
                previousMakeupDb = curDsp.compressorMakeupGainDb
            )
            settingsRepository.updateHearingProtectionSettings {
                it.copy(nightModeEnabled = true, nightModePriorCompressor = snapshot)
            }
            _uiState.update {
                it.copy(settings = it.settings.copy(nightModeEnabled = true, nightModePriorCompressor = snapshot))
            }
            settingsRepository.updateAudioDsp { dsp ->
                dsp.copy(
                    compressorEnabled = true,
                    compressorThresholdDb = -24f,
                    compressorRatio = 2.5f,
                    compressorAttackMs = 15f,
                    compressorReleaseMs = 250f,
                    compressorMakeupGainDb = 2.0f
                )
            }
        } else if (!enabled && curHp.nightModeEnabled) {
            val snap = curHp.nightModePriorCompressor
            settingsRepository.updateHearingProtectionSettings {
                it.copy(nightModeEnabled = false)
            }
            _uiState.update {
                it.copy(settings = it.settings.copy(nightModeEnabled = false))
            }
            if (snap.hadPreviousSnapshot) {
                settingsRepository.updateAudioDsp { dsp ->
                    dsp.copy(
                        compressorEnabled = snap.previousEnabled,
                        compressorThresholdDb = snap.previousThresholdDb,
                        compressorRatio = snap.previousRatio,
                        compressorAttackMs = snap.previousAttackMs,
                        compressorReleaseMs = snap.previousReleaseMs,
                        compressorMakeupGainDb = snap.previousMakeupDb
                    )
                }
            } else {
                settingsRepository.updateAudioDsp { dsp -> dsp.copy(compressorEnabled = false) }
            }
        }
        return HearingActionResult(
            true,
            message = if (enabled) "Modo noche activado (compresión suave)." else "Modo noche desactivado."
        )
    }

    suspend fun setSoftStartSeconds(seconds: Int, pinAttempt: String? = null): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val clamped = seconds.coerceIn(0, 3)
        settingsRepository.updateHearingProtectionSettings {
            it.copy(softStartSeconds = clamped)
        }
        _uiState.update {
            it.copy(settings = it.settings.copy(softStartSeconds = clamped))
        }
        return HearingActionResult(
            true,
            message = if (clamped == 0) "Arranque suave desactivado." else "Arranque suave: ${clamped} s."
        )
    }

    suspend fun setSafeOnConnect(
        enabled: Boolean,
        percent: Int? = null,
        pinAttempt: String? = null
    ): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val cur = _uiState.value.settings
        val clamped = (percent ?: cur.safeOnConnectPercent).coerceIn(30, 85)
        settingsRepository.updateHearingProtectionSettings {
            it.copy(safeOnConnectEnabled = enabled, safeOnConnectPercent = clamped)
        }
        _uiState.update {
            it.copy(settings = it.settings.copy(safeOnConnectEnabled = enabled, safeOnConnectPercent = clamped))
        }
        return HearingActionResult(
            true,
            message = if (enabled) "Volumen seguro al conectar auriculares: máx. $clamped%."
            else "Ajuste automático al conectar auriculares desactivado."
        )
    }

    suspend fun setExposureAlertConfig(
        enabled: Boolean,
        minutes: Int? = null,
        volumeThresholdPercent: Int? = null,
        pinAttempt: String? = null
    ): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        val cur = _uiState.value.settings
        val nextMin = (minutes ?: cur.exposureAlertMinutes).coerceIn(15, 180)
        val nextVol = (volumeThresholdPercent ?: cur.exposureVolumeThresholdPercent).coerceIn(50, 95)
        settingsRepository.updateHearingProtectionSettings {
            it.copy(
                exposureAlertEnabled = enabled,
                exposureAlertMinutes = nextMin,
                exposureVolumeThresholdPercent = nextVol
            )
        }
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    exposureAlertEnabled = enabled,
                    exposureAlertMinutes = nextMin,
                    exposureVolumeThresholdPercent = nextVol
                )
            )
        }
        return HearingActionResult(
            true,
            message = if (enabled) "Aviso activo tras $nextMin min por encima del $nextVol%."
            else "Avisos de exposición desactivados."
        )
    }

    suspend fun applyPreset(
        preset: SafeVolumePreset,
        confirmedUnlimited: Boolean = false,
        pinAttempt: String? = null
    ): HearingActionResult {
        if (preset == SafeVolumePreset.UNLIMITED && !confirmedUnlimited) {
            return HearingActionResult(false, message = "Confirma explícitamente para activar 'Sin límite'.")
        }
        if (preset == SafeVolumePreset.UNLIMITED) {
            if (_uiState.value.settings.isPinConfigured && !verifyPin(pinAttempt)) {
                return HearingActionResult(
                    success = false,
                    requiresPin = true,
                    message = if (pinAttempt.isNullOrBlank()) "Introduce el PIN para desactivar el límite." else "PIN incorrecto."
                )
            }
        } else {
            checkPinForSettingsMutation(pinAttempt)?.let { return it }
        }

        val transform: (HearingProtectionSettings) -> HearingProtectionSettings = when (preset) {
            SafeVolumePreset.SAFE -> { s ->
                s.copy(
                    enabled = true,
                    activePreset = SafeVolumePreset.SAFE,
                    speakerCapPercent = 80,
                    wiredCapPercent = 75,
                    bluetoothCapPercent = 75,
                    usbCapPercent = 70,
                    digitalCeilingDb = -1.5f,
                    peakLimiterEnabled = true,
                    peakLimiterThresholdDb = -1.0f,
                    loudnessNormalizationEnabled = true,
                    loudnessTargetLufs = -14.0f,
                    softStartSeconds = 2,
                    safeOnConnectEnabled = true,
                    safeOnConnectPercent = 55
                )
            }
            SafeVolumePreset.BALANCED -> { s ->
                s.copy(
                    enabled = true,
                    activePreset = SafeVolumePreset.BALANCED,
                    speakerCapPercent = 90,
                    wiredCapPercent = 80,
                    bluetoothCapPercent = 80,
                    usbCapPercent = 75,
                    digitalCeilingDb = -1.0f,
                    peakLimiterEnabled = true,
                    peakLimiterThresholdDb = -1.0f,
                    softStartSeconds = 1,
                    safeOnConnectEnabled = true,
                    safeOnConnectPercent = 65
                )
            }
            SafeVolumePreset.UNLIMITED -> { s ->
                s.copy(enabled = false, activePreset = SafeVolumePreset.UNLIMITED)
            }
            SafeVolumePreset.CUSTOM -> { s ->
                s.copy(enabled = true, activePreset = SafeVolumePreset.CUSTOM)
            }
        }
        settingsRepository.updateHearingProtectionSettings(transform)
        when (preset) {
            SafeVolumePreset.SAFE -> {
                eqRepository.setLimiterEnabled(true)
                eqRepository.setLimiterThresholdDb(-1.0f)
                settingsRepository.updateAudioDsp {
                    it.copy(normalizationEnabled = true, normalizationTargetDb = -14.0f)
                }
            }
            SafeVolumePreset.BALANCED -> {
                eqRepository.setLimiterEnabled(true)
                eqRepository.setLimiterThresholdDb(-1.0f)
            }
            SafeVolumePreset.UNLIMITED -> {
                overrideCountdownJob?.cancel()
            }
            SafeVolumePreset.CUSTOM -> Unit
        }
        _uiState.update { cur ->
            val updated = transform(cur.settings)
            cur.copy(
                settings = updated,
                activeCapPercent = updated.capFor(cur.activeDeviceType),
                overrideRemainingMs = if (preset == SafeVolumePreset.UNLIMITED) 0L else cur.overrideRemainingMs,
                pendingCapPrompt = if (preset == SafeVolumePreset.UNLIMITED) null else cur.pendingCapPrompt
            )
        }
        _events.tryEmit("Preset aplicado: ${preset.label}")
        return HearingActionResult(true, message = "Preset de volumen seguro aplicado: ${preset.label}.")
    }

    suspend fun setPin(newPin: String, currentPinAttempt: String? = null): HearingActionResult {
        val clean = newPin.trim()
        if (!PinHashHelper.isValidPinFormat(clean)) {
            return HearingActionResult(false, message = "El PIN debe tener entre 4 y 8 dígitos numéricos.")
        }
        val cur = _uiState.value.settings
        if (cur.isPinConfigured && !verifyPin(currentPinAttempt)) {
            return HearingActionResult(false, requiresPin = true, message = "El PIN actual no coincide.")
        }
        val salt = PinHashHelper.generateSaltHex()
        val hash = PinHashHelper.hashPin(clean, salt)
        settingsRepository.updateHearingProtectionSettings {
            it.copy(pinEnabled = true, pinSalt = salt, pinHash = hash)
        }
        _uiState.update {
            it.copy(
                settings = it.settings.copy(pinEnabled = true, pinSalt = salt, pinHash = hash),
                isPinUnlockedInSession = true
            )
        }
        return HearingActionResult(true, message = "Bloqueo con PIN activado.")
    }

    suspend fun removePin(currentPinAttempt: String): HearingActionResult {
        if (!_uiState.value.settings.isPinConfigured) {
            return HearingActionResult(true, message = "El bloqueo con PIN ya estaba desactivado.")
        }
        if (!verifyPin(currentPinAttempt)) {
            return HearingActionResult(false, requiresPin = true, message = "PIN incorrecto.")
        }
        settingsRepository.updateHearingProtectionSettings {
            it.copy(pinEnabled = false, pinSalt = "", pinHash = "")
        }
        _uiState.update {
            it.copy(
                settings = it.settings.copy(pinEnabled = false, pinSalt = "", pinHash = ""),
                isPinUnlockedInSession = false
            )
        }
        return HearingActionResult(true, message = "Bloqueo con PIN eliminado.")
    }

    suspend fun clearExposureStats(pinAttempt: String? = null): HearingActionResult {
        checkPinForSettingsMutation(pinAttempt)?.let { return it }
        currentExposureStats = ExposureStatsState()
        settingsRepository.saveExposureStats(currentExposureStats)
        _uiState.update { it.copy(exposureStats = currentExposureStats, pendingExposureAlert = null) }
        return HearingActionResult(true, message = "Historial de estimación de exposición limpiado.")
    }

    private fun startExposureTicker() {
        exposureTickerJob?.cancel()
        exposureTickerJob = scope.launch {
            while (_uiState.value.isPlayingLocally && !_uiState.value.isCasting) {
                delay(1000L)
                if (_uiState.value.isPlayingLocally && !_uiState.value.isCasting) {
                    recordExposureStep(deltaMs = 1000L)
                }
            }
        }
    }

    private fun stopExposureTickerAndFlush() {
        exposureTickerJob?.cancel()
        exposureTickerJob = null
        if (unsavedExposureTicks > 0) {
            unsavedExposureTicks = 0
            val snapshot = currentExposureStats
            scope.launch(Dispatchers.IO) {
                settingsRepository.saveExposureStats(snapshot)
            }
        }
    }

    internal fun recordExposureStep(
        deltaMs: Long,
        dateKeyOverride: String? = null,
        deviceOverride: AudioOutputDeviceType? = null,
        volumePercentOverride: Int? = null
    ) {
        if (deltaMs <= 0L) return
        val state = _uiState.value
        val todayKey = dateKeyOverride ?: currentDateKey()
        val dev = deviceOverride ?: state.activeDeviceType
        val volPct = volumePercentOverride ?: state.currentVolumePercent
        val band = VolumeBand.fromPercent(volPct)
        val settings = state.settings
        val isHighForAlert = volPct > settings.exposureVolumeThresholdPercent

        val existingDays = currentExposureStats.days.toMutableList()
        val idx = existingDays.indexOfFirst { it.dateKey == todayKey }
        val prev = if (idx >= 0) existingDays[idx] else DailyExposureRecord(dateKey = todayKey)

        val nextByDev = prev.byDeviceMillis.toMutableMap().apply {
            put(dev, (get(dev) ?: 0L) + deltaMs)
        }
        val nextByBand = prev.byBandMillis.toMutableMap().apply {
            put(band, (get(band) ?: 0L) + deltaMs)
        }
        val updatedDay = prev.copy(
            totalMillis = prev.totalMillis + deltaMs,
            highVolumeMillis = prev.highVolumeMillis + if (isHighForAlert) deltaMs else 0L,
            byDeviceMillis = nextByDev,
            byBandMillis = nextByBand
        )
        if (idx >= 0) existingDays[idx] = updatedDay else existingDays += updatedDay
        val pruned = ExposureStatsState(days = existingDays.sortedBy { it.dateKey }.takeLast(7))
        currentExposureStats = pruned

        var nextAlert = state.pendingExposureAlert
        if (settings.exposureAlertEnabled &&
            settings.mutedAlertsDateKey != todayKey &&
            lastAlertShownForDateKey != todayKey &&
            updatedDay.highVolumeMillis >= settings.exposureAlertMinutes * 60_000L
        ) {
            lastAlertShownForDateKey = todayKey
            nextAlert = ExposureAlertPrompt(
                dateKey = todayKey,
                highVolumeMinutesToday = updatedDay.highVolumeMinutes,
                thresholdMinutes = settings.exposureAlertMinutes,
                volumeThresholdPercent = settings.exposureVolumeThresholdPercent
            )
        }

        _uiState.update {
            it.copy(
                exposureStats = pruned,
                pendingExposureAlert = nextAlert
            )
        }

        unsavedExposureTicks++
        val now = System.currentTimeMillis()
        if (unsavedExposureTicks >= 15 || now - lastExposureFlushAtMs >= 15_000L) {
            unsavedExposureTicks = 0
            lastExposureFlushAtMs = now
            scope.launch(Dispatchers.IO) {
                settingsRepository.saveExposureStats(pruned)
            }
        }
    }

    private fun getStreamMaxVolumeSafe(): Int =
        runCatching { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15).coerceAtLeast(1)

    private fun getStreamVolumeSafe(maxIndex: Int): Int =
        runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0).coerceIn(0, maxIndex)

    private fun applySystemVolumeIndex(targetIndex: Int) {
        val maxIdx = getStreamMaxVolumeSafe()
        val clamped = targetIndex.coerceIn(0, maxIdx)
        lastInternalClampAtMs = System.currentTimeMillis()
        lastInternalClampedIndex = clamped
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
        }
    }

    fun currentDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun release() {
        overrideCountdownJob?.cancel()
        exposureTickerJob?.cancel()
        softStartFadeJob?.cancel()
        scope.cancel()
        runCatching { context.unregisterReceiver(volumeReceiver) }
        runCatching { context.contentResolver.unregisterContentObserver(volumeContentObserver) }
    }
}
