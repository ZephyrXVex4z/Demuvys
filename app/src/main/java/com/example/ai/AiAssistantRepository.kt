// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import android.content.Context
import android.net.Uri
import com.example.audio.PlaybackController
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.AiAssistantClient
import com.example.data.remote.AiClientResult
import com.example.data.repository.LibraryRepository
import com.example.data.security.AiCredentialStore
import com.example.model.AiAction
import com.example.model.AiAssistantSettings
import com.example.model.AiCatalogDetailMode
import com.example.model.AiCatalogStatus
import com.example.model.AiChatHistoryCodec
import com.example.model.AiChatMessage
import com.example.model.AiChatRole
import com.example.model.AiCredentialStatus
import com.example.model.AiDisambiguationCandidate
import com.example.model.AiExecutionReceipt
import com.example.model.AiInLibraryRecommendation
import com.example.model.AiPendingPlaylistConfirmation
import com.example.model.AiProviderTestResult
import com.example.model.AiProviderType
import com.example.model.AiQueueSnapshot
import com.example.model.AiUsageStats
import com.example.ui.components.OrbState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Orquestador central del Asistente IA (BETA):
 * - Compuerta doble: requiere `enabled && networkEnabled && consentAccepted` + clave BYOK cifrada.
 * - Controla ThinkingOrb compartido (`CONNECTING`, `COMPOSING`, `SEARCHING`, `SHAPING`, `RESPONDING`, `SOLVING`).
 * - Controla límites diarios, presupuesto mensual USD, caché del catálogo local y deshacer acciones.
 */
class AiAssistantRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val credentialStore: AiCredentialStore,
    private val catalogStore: AiCatalogStore,
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val client: AiAssistantClient = AiAssistantClient()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val actionExecutor = AiActionExecutor(libraryRepository, playbackController)

    val credentialStatus: StateFlow<AiCredentialStatus> = credentialStore.status
    val catalogStatus: StateFlow<AiCatalogStatus> = catalogStore.status
    val usageStats: StateFlow<AiUsageStats> = settingsRepository.aiUsageFlow
        .stateIn(scope, SharingStarted.Eagerly, AiUsageStats())

    private val _messages = MutableStateFlow<List<AiChatMessage>>(emptyList())
    val messages: StateFlow<List<AiChatMessage>> = _messages.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _orbState = MutableStateFlow<OrbState?>(null)
    val orbState: StateFlow<OrbState?> = _orbState.asStateFlow()

    private val _orbLabel = MutableStateFlow<String?>(null)
    val orbLabel: StateFlow<String?> = _orbLabel.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _lastTestResult = MutableStateFlow<AiProviderTestResult?>(null)
    val lastTestResult: StateFlow<AiProviderTestResult?> = _lastTestResult.asStateFlow()

    private val _terminalKeyDialogRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val terminalKeyDialogRequests: SharedFlow<Unit> = _terminalKeyDialogRequests.asSharedFlow()

    private val _statusFeedback = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val statusFeedback: SharedFlow<String> = _statusFeedback.asSharedFlow()

    private var activeQueryJob: Job? = null
    private var lastUndoSnapshot: AiQueueSnapshot? = null
    private var settleOrbJob: Job? = null

    private val chatHistoryFile: File
        get() = File(File(context.filesDir, "ai"), "chat_history.json")

    init {
        scope.launch {
            loadChatHistory()
        }
    }

    fun requestTerminalSecureKeyDialog() {
        _terminalKeyDialogRequests.tryEmit(Unit)
    }

    suspend fun getCurrentSettings(): AiAssistantSettings =
        settingsRepository.getCurrentSettings().aiAssistant

    suspend fun updateSettings(transform: (AiAssistantSettings) -> AiAssistantSettings) {
        settingsRepository.updateAiAssistantSettings(transform)
    }

    fun saveApiKey(rawKey: String): Boolean {
        val ok = credentialStore.saveApiKey(rawKey)
        if (ok) {
            _lastTestResult.value = null
        }
        return ok
    }

    fun clearApiKey() {
        credentialStore.clearApiKey()
        _lastTestResult.value = null
    }

    suspend fun testConnection(): AiProviderTestResult {
        _isTestingConnection.value = true
        return try {
            val settings = getCurrentSettings()
            val host = settings.resolvedHost()
                ?: return AiProviderTestResult(false, 0, "Configura un endpoint HTTPS y modelo válidos.")
                    .also { _lastTestResult.value = it }
            val key = credentialStore.getApiKeyForProviderHost(host)
                ?: return AiProviderTestResult(false, 0, "Guarda tu clave API antes de probar la conexión.")
                    .also { _lastTestResult.value = it }
            val res = client.testConnection(settings, key)
            _lastTestResult.value = res
            if (res.success) {
                updateSettings { it.copy(wizardCompleted = true) }
            }
            res
        } finally {
            _isTestingConnection.value = false
        }
    }

    suspend fun rebuildCatalogNow(): AiCatalogStatus {
        catalogStore.rebuildNow()
        return catalogStore.status.value
    }

    suspend fun exportCatalogToUri(uri: Uri): Result<Long> = catalogStore.exportCatalogToUri(uri)

    suspend fun exportCatalogToInternalFile(): Result<File> = catalogStore.exportCatalogToInternalFile()

    suspend fun buildPromptInspectionPreview(sampleQuestion: String = "¿Qué música me recomiendas ahora?"): AiPromptPayload {
        val settings = getCurrentSettings()
        val catalog = catalogStore.ensureLoadedOrBuild()
        val statsCtx = if (settings.shareListeningStats) loadListeningStatsContext() else null
        return AiPromptContextBuilder.buildPayload(
            catalog = catalog,
            settings = settings,
            userMessage = sampleQuestion,
            history = _messages.value,
            listeningStats = statsCtx
        )
    }

    fun sendUserMessage(rawText: String, showUserBubble: Boolean = true) {
        val cleanText = rawText.trim()
        if (cleanText.isEmpty()) return

        activeQueryJob?.cancel()
        settleOrbJob?.cancel()

        activeQueryJob = scope.launch {
            val userMsg = AiChatMessage(
                id = UUID.randomUUID().toString(),
                role = AiChatRole.USER,
                text = cleanText
            )
            if (showUserBubble) {
                appendAndPersistMessage(userMsg)
            }

            val result = executeQueryInternal(cleanText)
            appendAndPersistMessage(result)
        }
    }

    suspend fun askFromTerminal(rawText: String): AiChatMessage {
        val cleanText = rawText.trim()
        val userMsg = AiChatMessage(
            id = UUID.randomUUID().toString(),
            role = AiChatRole.USER,
            text = cleanText
        )
        appendAndPersistMessage(userMsg)
        val reply = executeQueryInternal(cleanText)
        appendAndPersistMessage(reply)
        return reply
    }

    fun cancelActiveRequest() {
        activeQueryJob?.cancel()
        activeQueryJob = null
        _isBusy.value = false
        _orbState.value = null
        _orbLabel.value = null
    }

    fun clearChatHistory() {
        _messages.value = emptyList()
        lastUndoSnapshot = null
        scope.launch {
            runCatching {
                if (chatHistoryFile.exists()) chatHistoryFile.delete()
            }
        }
    }

    fun selectDisambiguation(messageId: String, candidate: AiDisambiguationCandidate) {
        scope.launch {
            val catalog = catalogStore.ensureLoadedOrBuild()
            _orbState.value = OrbState.SHAPING
            _orbLabel.value = "Aplicando selección..."
            when (val res = actionExecutor.execute(candidate.targetAction, catalog)) {
                is AiActionExecutionResult.Executed -> {
                    lastUndoSnapshot = res.snapshotBefore
                    _messages.update { list ->
                        list.map { msg ->
                            if (msg.id == messageId) {
                                msg.copy(
                                    disambiguation = null,
                                    executionReceipt = res.receipt
                                )
                            } else msg
                        }
                    }
                    persistChatHistory()
                    triggerRespondingSettle()
                }
                is AiActionExecutionResult.Failed -> {
                    _statusFeedback.tryEmit(res.message)
                    _orbState.value = null
                    _orbLabel.value = null
                }
                else -> {
                    _orbState.value = null
                    _orbLabel.value = null
                }
            }
        }
    }

    fun confirmPendingPlaylist(messageId: String) {
        val targetMsg = _messages.value.find { it.id == messageId } ?: return
        val pending = targetMsg.pendingPlaylist ?: return
        scope.launch {
            actionExecutor.confirmCreatePlaylist(pending)
                .onSuccess { msg ->
                    _messages.update { list ->
                        list.map { m ->
                            if (m.id == messageId) {
                                m.copy(
                                    pendingPlaylist = pending.copy(confirmed = true),
                                    executionReceipt = AiExecutionReceipt(
                                        summary = msg,
                                        actionType = AiAction.TYPE_CREATE_PLAYLIST
                                    )
                                )
                            } else m
                        }
                    }
                    persistChatHistory()
                    _statusFeedback.tryEmit(msg)
                }
                .onFailure { err ->
                    _statusFeedback.tryEmit(err.message ?: "No se pudo crear la playlist.")
                }
        }
    }

    fun dismissPendingPlaylist(messageId: String) {
        _messages.update { list ->
            list.map { m ->
                if (m.id == messageId && m.pendingPlaylist != null) {
                    m.copy(pendingPlaylist = m.pendingPlaylist.copy(dismissed = true))
                } else m
            }
        }
        scope.launch { persistChatHistory() }
    }

    fun undoLastAction(messageId: String) {
        val snap = lastUndoSnapshot ?: return
        lastUndoSnapshot = null
        actionExecutor.undoQueueChange(snap)
        _messages.update { list ->
            list.map { m ->
                if (m.id == messageId && m.executionReceipt != null) {
                    m.copy(executionReceipt = m.executionReceipt.copy(undone = true, canUndo = false))
                } else m
            }
        }
        _statusFeedback.tryEmit("Cola anterior restaurada.")
        scope.launch { persistChatHistory() }
    }

    fun stopPlaybackNow() {
        actionExecutor.stopPlayback()
        _statusFeedback.tryEmit("Reproducción detenida.")
    }

    fun playRecommendation(rec: AiInLibraryRecommendation) {
        scope.launch {
            val catalog = catalogStore.ensureLoadedOrBuild()
            val songId = rec.id.toLongOrNull()
            val action: AiAction = when {
                songId != null || rec.titulo.isNotBlank() ->
                    AiAction.PlaySong(songId = songId, title = rec.titulo, artist = rec.artista)
                rec.album.isNotBlank() ->
                    AiAction.PlayAlbum(
                        albumId = rec.id.takeIf { it.startsWith("b") },
                        album = rec.album,
                        artist = rec.artista
                    )
                else ->
                    AiAction.PlayArtist(
                        artistId = rec.id.takeIf { it.startsWith("a") },
                        artist = rec.artista,
                        shuffleMode = true
                    )
            }
            when (val res = actionExecutor.execute(action, catalog)) {
                is AiActionExecutionResult.Executed -> {
                    lastUndoSnapshot = res.snapshotBefore
                    _statusFeedback.tryEmit(res.receipt.summary)
                }
                is AiActionExecutionResult.Failed -> _statusFeedback.tryEmit(res.message)
                is AiActionExecutionResult.NeedsDisambiguation -> {
                    appendAndPersistMessage(
                        AiChatMessage(
                            id = UUID.randomUUID().toString(),
                            role = AiChatRole.ASSISTANT,
                            text = res.prompt.promptText,
                            disambiguation = res.prompt
                        )
                    )
                }
                else -> Unit
            }
        }
    }

    private suspend fun executeQueryInternal(query: String): AiChatMessage {
        val settings = getCurrentSettings()
        if (!settings.enabled || !settings.networkEnabled) {
            return errorReply(
                text = "El Asistente IA está desactivado o el permiso de red está apagado. Activa ambos interruptores en Ajustes → Servicios.",
                retryText = query
            )
        }
        if (!settings.consentAccepted) {
            return errorReply(
                text = "Acepta primero el aviso de privacidad y clave propia para usar el Asistente IA.",
                retryText = query
            )
        }

        val host = settings.resolvedHost()
            ?: return errorReply("Configura una URL HTTPS válida y un modelo en Ajustes.", retryText = query)
        val apiKey = credentialStore.getApiKeyForProviderHost(host)
            ?: return errorReply("Falta tu clave API. Configúrala antes de enviar mensajes.", retryText = query)

        val currentUsage = settingsRepository.getCurrentAiUsage().normalizedForNow()
        if (currentUsage.dailyMessages >= settings.dailyMessageLimit) {
            return errorReply(
                "Alcanzaste tu límite diario de ${settings.dailyMessageLimit} mensajes para controlar el consumo.",
                retryText = query
            )
        }
        if (settings.monthlyBudgetUsd > 0.0 && currentUsage.monthlyEstimatedUsd >= settings.monthlyBudgetUsd) {
            val formatted = String.format(Locale.US, "%.2f", settings.monthlyBudgetUsd)
            return errorReply(
                "Alcanzaste tu presupuesto mensual configurado (\$$formatted USD estimados).",
                retryText = query
            )
        }

        _isBusy.value = true
        return try {
            _orbState.value = OrbState.CONNECTING
            _orbLabel.value = "Preparando catálogo y conexión..."

            val catalog = catalogStore.ensureLoadedOrBuild()
            val statsCtx = if (settings.shareListeningStats) loadListeningStatsContext() else null
            val payload = AiPromptContextBuilder.buildPayload(
                catalog = catalog,
                settings = settings,
                userMessage = query,
                history = _messages.value.dropLast(1),
                listeningStats = statsCtx
            )

            _orbState.value = OrbState.COMPOSING
            _orbLabel.value = "Consultando a ${settings.providerType.displayName}..."

            when (val clientResult = client.completeWithProvider(settings, apiKey, payload)) {
                is AiClientResult.Failure -> {
                    _orbState.value = null
                    _orbLabel.value = null
                    errorReply(clientResult.userMessage, retryText = if (clientResult.retryable) query else null)
                }
                is AiClientResult.Success -> {
                    val completion = clientResult.completion
                    val updatedUsage = currentUsage.recordCall(
                        nowMs = System.currentTimeMillis(),
                        uncachedInputTokens = completion.uncachedInputTokens,
                        cachedInputTokens = completion.cachedInputTokens,
                        outputTokens = completion.outputTokens,
                        pricing = settings.activePricing()
                    )
                    settingsRepository.saveAiUsage(updatedUsage)

                    val parsed = AiResponseParser.parse(completion.rawText)
                    val totalInput = completion.uncachedInputTokens + completion.cachedInputTokens
                    val costFormatted = String.format(Locale.US, "%.5f", updatedUsage.lastCallEstimatedUsd)
                    val tokenInfo = buildString {
                        if (totalInput > 0 || completion.outputTokens > 0) {
                            append("Tokens: in $totalInput (caché ${completion.cachedInputTokens}) • out ${completion.outputTokens} • ~\$$costFormatted")
                        }
                        if (payload.downgradedFromSongsToCompact) {
                            if (isNotEmpty()) append(" • ")
                            append("Contexto reducido a Compacto por límite de tokens")
                        }
                    }.takeIf { it.isNotBlank() }

                    val action = parsed.accion
                    var receipt: AiExecutionReceipt? = null
                    var disambiguation: com.example.model.AiDisambiguationPrompt? = null
                    var pendingPlaylist: AiPendingPlaylistConfirmation? = null
                    var extraNote = ""

                    if (action != null) {
                        _orbState.value = when (action) {
                            is AiAction.CreateQueue, is AiAction.CreatePlaylist, is AiAction.AddToQueue, is AiAction.PlayNext ->
                                OrbState.SHAPING
                            else -> OrbState.SEARCHING
                        }
                        _orbLabel.value = when (_orbState.value) {
                            OrbState.SHAPING -> "Organizando selección..."
                            else -> "Buscando en tu biblioteca..."
                        }

                        when (val execRes = actionExecutor.execute(action, catalog)) {
                            is AiActionExecutionResult.Executed -> {
                                receipt = execRes.receipt
                                lastUndoSnapshot = execRes.snapshotBefore
                            }
                            is AiActionExecutionResult.NeedsDisambiguation -> {
                                disambiguation = execRes.prompt
                            }
                            is AiActionExecutionResult.NeedsPlaylistConfirmation -> {
                                pendingPlaylist = execRes.confirmation
                            }
                            is AiActionExecutionResult.Failed -> {
                                extraNote = "\n\n${execRes.message}"
                            }
                        }
                    } else if (!parsed.rejectedActionReason.isNullOrBlank()) {
                        extraNote = "\n\n${parsed.rejectedActionReason}"
                    }

                    triggerRespondingSettle()
                    AiChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = AiChatRole.ASSISTANT,
                        text = (parsed.mensaje + extraNote).trim(),
                        enBiblioteca = parsed.enBiblioteca,
                        externos = parsed.externos,
                        executionReceipt = receipt,
                        disambiguation = disambiguation,
                        pendingPlaylist = pendingPlaylist,
                        tokenSummary = tokenInfo
                    )
                }
            }
        } catch (ce: CancellationException) {
            _orbState.value = null
            _orbLabel.value = null
            throw ce
        } catch (e: Exception) {
            _orbState.value = null
            _orbLabel.value = null
            errorReply(e.message ?: "Error al procesar la consulta.", retryText = query)
        } finally {
            _isBusy.value = false
        }
    }

    private fun triggerRespondingSettle() {
        settleOrbJob?.cancel()
        _orbState.value = OrbState.RESPONDING
        _orbLabel.value = "Listo"
        settleOrbJob = scope.launch {
            delay(1800L)
            if (!_isBusy.value && !catalogStatus.value.building) {
                _orbState.value = null
                _orbLabel.value = null
            }
        }
    }

    private fun errorReply(text: String, retryText: String? = null): AiChatMessage =
        AiChatMessage(
            id = UUID.randomUUID().toString(),
            role = AiChatRole.ASSISTANT,
            text = text,
            isError = true,
            retryPromptText = retryText
        )

    private suspend fun loadListeningStatsContext(): AiListeningStatsContext = withContext(Dispatchers.IO) {
        val topArtists = runCatching { libraryRepository.observeTopArtists(10).first() }.getOrDefault(emptyList())
        val topAlbums = runCatching { libraryRepository.observeTopAlbums(10).first() }.getOrDefault(emptyList())
        val recent = runCatching { libraryRepository.observeRecentlyPlayed(10).first() }.getOrDefault(emptyList())
        AiListeningStatsContext(
            topArtists = topArtists,
            topAlbums = topAlbums,
            recentlyPlayed = recent
        )
    }

    private suspend fun appendAndPersistMessage(msg: AiChatMessage) {
        _messages.update { (it + msg).takeLast(80) }
        persistChatHistory()
    }

    private suspend fun loadChatHistory() = withContext(Dispatchers.IO) {
        val file = chatHistoryFile
        if (!file.exists()) return@withContext
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        val decoded = AiChatHistoryCodec.decode(raw)
        if (decoded.isNotEmpty()) {
            _messages.value = decoded
        }
    }

    private suspend fun persistChatHistory() = withContext(Dispatchers.IO) {
        runCatching {
            val file = chatHistoryFile
            file.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(AiChatHistoryCodec.encode(_messages.value), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }
}
