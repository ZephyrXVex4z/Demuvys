// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiAssistantRepository
import com.example.audio.PlaybackController
import com.example.data.preferences.SettingsRepository
import com.example.model.AiAssistantSettings
import com.example.model.AiCatalogDetailMode
import com.example.model.AiCatalogStatus
import com.example.model.AiChatMessage
import com.example.model.AiCredentialStatus
import com.example.model.AiDisambiguationCandidate
import com.example.model.AiInLibraryRecommendation
import com.example.model.AiPricingConfig
import com.example.model.AiProcessStep
import com.example.model.AiProviderTestResult
import com.example.model.AiProviderType
import com.example.model.AiUsageStats
import com.example.model.PlaybackUiState
import com.example.model.UserSettings
import com.example.ui.orbs.OrbState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel dedicado a la pantalla conversacional del Asistente IA (BETA • BYOK).
 */
class AiAssistantViewModel(
    private val aiAssistantRepository: AiAssistantRepository,
    private val settingsRepository: SettingsRepository,
    private val playbackController: PlaybackController
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val playbackUiState: StateFlow<PlaybackUiState> = playbackController.uiState

    val messages: StateFlow<List<AiChatMessage>> = aiAssistantRepository.messages
    val isBusy: StateFlow<Boolean> = aiAssistantRepository.isBusy
    val orbState: StateFlow<OrbState?> = aiAssistantRepository.orbState
    val orbLabel: StateFlow<String?> = aiAssistantRepository.orbLabel
    val processSteps: StateFlow<List<AiProcessStep>> = aiAssistantRepository.processSteps
    val streamingPreviewText: StateFlow<String?> = aiAssistantRepository.streamingPreviewText
    val credentialStatus: StateFlow<AiCredentialStatus> = aiAssistantRepository.credentialStatus
    val catalogStatus: StateFlow<AiCatalogStatus> = aiAssistantRepository.catalogStatus
    val usageStats: StateFlow<AiUsageStats> = aiAssistantRepository.usageStats
    val isTestingConnection: StateFlow<Boolean> = aiAssistantRepository.isTestingConnection
    val lastTestResult: StateFlow<AiProviderTestResult?> = aiAssistantRepository.lastTestResult

    private val _promptPreview = MutableStateFlow<String?>(null)
    val promptPreview: StateFlow<String?> = _promptPreview.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    init {
        viewModelScope.launch {
            aiAssistantRepository.statusFeedback.collect { msg ->
                _feedback.value = msg
            }
        }
    }

    fun sendMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        aiAssistantRepository.sendUserMessage(clean)
    }

    fun retryMessage(errorMessageId: String) {
        aiAssistantRepository.retryMessage(errorMessageId)
    }

    fun dismissErrorMessage(errorMessageId: String) {
        aiAssistantRepository.dismissErrorMessage(errorMessageId)
    }

    fun regenerateLastResponse() {
        aiAssistantRepository.regenerateLastResponse()
    }

    fun cancelActiveRequest() {
        aiAssistantRepository.cancelActiveRequest()
    }

    fun onQueryOrbTimeout() {
        aiAssistantRepository.handleQueryTimeout()
    }

    fun clearChatHistory() {
        aiAssistantRepository.clearChatHistory()
        _feedback.value = "Historial de chat eliminado."
    }

    fun acceptConsent() {
        viewModelScope.launch {
            aiAssistantRepository.updateSettings { it.copy(consentAccepted = true) }
        }
    }

    fun enableAssistantAndNetwork() {
        viewModelScope.launch {
            aiAssistantRepository.updateSettings {
                it.copy(enabled = true, networkEnabled = true, consentAccepted = true)
            }
        }
    }

    fun updateAiSettings(transform: (AiAssistantSettings) -> AiAssistantSettings) {
        viewModelScope.launch {
            aiAssistantRepository.updateSettings(transform)
        }
    }

    fun selectProvider(provider: AiProviderType) {
        updateAiSettings { it.copy(providerType = provider) }
    }

    fun updateProviderEndpointAndModel(
        provider: AiProviderType,
        model: String,
        customHttpsUrl: String
    ) {
        updateAiSettings { current ->
            when (provider) {
                AiProviderType.DEEPSEEK -> current.copy(providerType = provider, deepSeekModel = model)
                AiProviderType.GEMINI -> current.copy(providerType = provider, geminiModel = model)
                AiProviderType.CUSTOM -> current.copy(
                    providerType = provider,
                    customModel = model,
                    customBaseUrl = customHttpsUrl
                )
            }
        }
    }

    fun setCatalogDetailMode(mode: AiCatalogDetailMode) {
        updateAiSettings { it.copy(catalogDetailMode = mode) }
    }

    fun updateActivePricing(pricing: AiPricingConfig) {
        updateAiSettings { current ->
            when (current.providerType) {
                AiProviderType.DEEPSEEK -> current.copy(deepSeekPricing = pricing)
                AiProviderType.GEMINI -> current.copy(geminiPricing = pricing)
                AiProviderType.CUSTOM -> current.copy(customPricing = pricing)
            }
        }
    }

    fun saveApiKey(rawKey: String): Boolean {
        val ok = aiAssistantRepository.saveApiKey(rawKey)
        _feedback.value = if (ok) {
            "Clave API guardada de forma cifrada en este dispositivo."
        } else {
            "Introduce una clave API válida."
        }
        return ok
    }

    fun clearApiKey() {
        aiAssistantRepository.clearApiKey()
        _feedback.value = "Clave API eliminada del almacén cifrado."
    }

    fun testConnection() {
        viewModelScope.launch {
            val res = aiAssistantRepository.testConnection()
            _feedback.value = res.message
        }
    }

    fun onTestConnectionOrbTimeout() {
        aiAssistantRepository.cancelTestConnectionForTimeout()
        _feedback.value = "La prueba de conexión tardó demasiado (30 s). Intenta de nuevo."
    }

    fun rebuildCatalog() {
        viewModelScope.launch {
            val st = aiAssistantRepository.rebuildCatalogNow()
            _feedback.value = if (st.errorMessage != null) {
                st.errorMessage
            } else {
                "Catálogo actualizado: ${st.counts.songs} canciones, ${st.counts.albums} álbumes, ${st.counts.artists} artistas."
            }
        }
    }

    fun exportCatalogToUri(uri: Uri) {
        viewModelScope.launch {
            aiAssistantRepository.exportCatalogToUri(uri)
                .onSuccess { bytes ->
                    _feedback.value = "Catálogo exportado sin rutas ni URIs ($bytes bytes)."
                }
                .onFailure { err ->
                    _feedback.value = err.message ?: "No se pudo exportar el catálogo."
                }
        }
    }

    fun loadPromptPreview(sampleQuestion: String = "¿Qué música me recomiendas ahora?") {
        viewModelScope.launch {
            val payload = aiAssistantRepository.buildPromptInspectionPreview(
                sampleQuestion.ifBlank { "¿Qué música me recomiendas ahora?" }
            )
            _promptPreview.value = payload.formatInspectionPreview()
        }
    }

    fun dismissPromptPreview() {
        _promptPreview.value = null
    }

    fun selectDisambiguation(messageId: String, candidate: AiDisambiguationCandidate) {
        aiAssistantRepository.selectDisambiguation(messageId, candidate)
    }

    fun confirmPendingPlaylist(messageId: String) {
        aiAssistantRepository.confirmPendingPlaylist(messageId)
    }

    fun dismissPendingPlaylist(messageId: String) {
        aiAssistantRepository.dismissPendingPlaylist(messageId)
    }

    fun undoLastAction(messageId: String) {
        aiAssistantRepository.undoLastAction(messageId)
    }

    fun stopPlaybackNow() {
        aiAssistantRepository.stopPlaybackNow()
    }

    fun playRecommendation(rec: AiInLibraryRecommendation) {
        aiAssistantRepository.playRecommendation(rec)
    }

    fun clearFeedback() {
        _feedback.value = null
    }
}
