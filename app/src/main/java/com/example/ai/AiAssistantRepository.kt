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
import com.example.model.AiCatalogStatus
import com.example.model.AiChatHistoryCodec
import com.example.model.AiChatMessage
import com.example.model.AiChatRole
import com.example.model.AiCredentialStatus
import com.example.model.AiDisambiguationCandidate
import com.example.model.AiErrorKind
import com.example.model.AiExecutionReceipt
import com.example.model.AiInLibraryRecommendation
import com.example.model.AiPendingPlaylistConfirmation
import com.example.model.AiProcessStep
import com.example.model.AiProviderTestResult
import com.example.model.AiQueueSnapshot
import com.example.model.AiUsageStats
import com.example.ui.orbs.OrbState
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Orquestador central del Asistente IA (BETA):
 * - Compuerta doble: requiere `enabled && networkEnabled && consentAccepted` + clave BYOK cifrada.
 * - Retrieval local previo (`AiLocalRetrieval`) antes de llamar al proveedor.
 * - Reintento limpio (`retryMessage`) + log técnico interno (`getDiagnosticLogs`, visible con `ai log`) sin claves ni prompts completos.
 * - Todas las llamadas al reproductor pasan a `Dispatchers.Main.immediate` vía `AiActionExecutor`.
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

    private val _processSteps = MutableStateFlow<List<AiProcessStep>>(emptyList())
    val processSteps: StateFlow<List<AiProcessStep>> = _processSteps.asStateFlow()

    private val _streamingPreviewText = MutableStateFlow<String?>(null)
    val streamingPreviewText: StateFlow<String?> = _streamingPreviewText.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _lastTestResult = MutableStateFlow<AiProviderTestResult?>(null)
    val lastTestResult: StateFlow<AiProviderTestResult?> = _lastTestResult.asStateFlow()

    private val _terminalKeyDialogRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val terminalKeyDialogRequests: SharedFlow<Unit> = _terminalKeyDialogRequests.asSharedFlow()

    private val _statusFeedback = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val statusFeedback: SharedFlow<String> = _statusFeedback.asSharedFlow()

    private val diagnosticLock = Any()
    private val diagnosticLogs = ArrayDeque<String>(MAX_DIAG_LOGS)
    private val stepLock = Any()
    private var turnStartedAtMs: Long = 0L

    private var activeQueryJob: Job? = null
    private var testConnectionJob: Job? = null
    private var lastActiveQueryText: String? = null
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

    fun getDiagnosticLogs(): List<String> = synchronized(diagnosticLock) {
        diagnosticLogs.toList()
    }

    fun clearDiagnosticLogs() {
        synchronized(diagnosticLock) {
            diagnosticLogs.clear()
        }
    }

    private fun logDiagnostic(category: String, summary: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val sanitized = summary.replace(Regex("[\r\n]+"), " ").trim().take(200)
        synchronized(diagnosticLock) {
            if (diagnosticLogs.size >= MAX_DIAG_LOGS) {
                diagnosticLogs.removeFirst()
            }
            diagnosticLogs.addLast("[$stamp] $category: $sanitized")
        }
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
            logDiagnostic("CREDENTIAL", "Clave actualizada (••••${credentialStore.getKeyLast4()}).")
        }
        return ok
    }

    fun clearApiKey() {
        credentialStore.clearApiKey()
        _lastTestResult.value = null
        logDiagnostic("CREDENTIAL", "Clave eliminada.")
    }

    suspend fun testConnection(): AiProviderTestResult {
        testConnectionJob?.cancel()
        testConnectionJob = kotlin.coroutines.coroutineContext[Job]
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
            logDiagnostic(
                "TEST_CONN",
                "provider=${settings.providerType.key} model=${settings.activeModel()} ok=${res.success} http=${res.httpCode}"
            )
            if (res.success) {
                updateSettings { it.copy(wizardCompleted = true) }
            }
            res
        } finally {
            _isTestingConnection.value = false
            if (testConnectionJob == kotlin.coroutines.coroutineContext[Job]) {
                testConnectionJob = null
            }
        }
    }

    fun cancelTestConnectionForTimeout() {
        if (!_isTestingConnection.value) return
        testConnectionJob?.cancel()
        testConnectionJob = null
        _isTestingConnection.value = false
        val msg = "La prueba de conexión tardó demasiado (30 s). Intenta de nuevo."
        _lastTestResult.value = AiProviderTestResult(success = false, httpCode = 0, message = msg)
        logDiagnostic("TEST_CONN_TIMEOUT", "timeout=30s")
        _statusFeedback.tryEmit(msg)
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
        val localMatches = AiLocalRetrieval.findLocalMatches(sampleQuestion, catalog, libraryRepository)
        val statsCtx = if (settings.shareListeningStats) loadListeningStatsContext() else null
        return AiPromptContextBuilder.buildPayload(
            catalog = catalog,
            settings = settings,
            userMessage = sampleQuestion,
            history = _messages.value,
            listeningStats = statsCtx,
            localMatches = localMatches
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

    fun retryMessage(errorMessageId: String) {
        val targetMsg = _messages.value.find { it.id == errorMessageId } ?: return
        val retryPrompt = targetMsg.retryPromptText?.trim()?.takeIf { it.isNotEmpty() } ?: return

        activeQueryJob?.cancel()
        settleOrbJob?.cancel()

        logDiagnostic("RETRY", "Reintento manual de consulta (${retryPrompt.split(' ').size} palabras)")

        activeQueryJob = scope.launch {
            _messages.update { list -> list.filterNot { it.id == errorMessageId } }
            persistChatHistory()

            val result = executeQueryInternal(retryPrompt)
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

    fun regenerateLastResponse() {
        if (_isBusy.value) return
        val currentMessages = _messages.value
        val lastAssistantIndex = currentMessages.indexOfLast { it.role == AiChatRole.ASSISTANT }
        if (lastAssistantIndex < 0) return
        val precedingUser = currentMessages.take(lastAssistantIndex).lastOrNull { it.role == AiChatRole.USER }
        val prompt = precedingUser?.text?.trim()
            ?: currentMessages[lastAssistantIndex].retryPromptText?.trim()
            ?: return
        if (prompt.isEmpty()) return

        activeQueryJob?.cancel()
        settleOrbJob?.cancel()

        logDiagnostic("REGENERATE", "Regenerando última respuesta (${prompt.split(' ').size} palabras)")

        activeQueryJob = scope.launch {
            val targetId = currentMessages[lastAssistantIndex].id
            _messages.update { list -> list.filterNot { it.id == targetId } }
            persistChatHistory()

            val result = executeQueryInternal(prompt)
            appendAndPersistMessage(result)
        }
    }

    fun cancelActiveRequest() {
        val wasActive = _isBusy.value || activeQueryJob?.isActive == true
        val pendingQuery = lastActiveQueryText?.takeIf { it.isNotBlank() }
        val (steps, totalMs) = completeProcessSteps()
        val partialPreview = _streamingPreviewText.value?.trim()?.takeIf { it.isNotEmpty() }

        activeQueryJob?.cancel()
        activeQueryJob = null
        settleOrbJob?.cancel()
        settleOrbJob = null
        lastActiveQueryText = null
        _isBusy.value = false
        _orbState.value = null
        _orbLabel.value = null
        _streamingPreviewText.value = null

        if (wasActive) {
            logDiagnostic("QUERY_CANCELLED", "Cancelada por el usuario")
            scope.launch {
                val cancelledText = if (partialPreview != null) {
                    "$partialPreview\n\nRespuesta detenida"
                } else {
                    "Respuesta detenida"
                }
                appendAndPersistMessage(
                    AiChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = AiChatRole.ASSISTANT,
                        text = cancelledText,
                        isError = false,
                        wasCancelled = true,
                        retryPromptText = pendingQuery,
                        processSteps = steps,
                        processTotalDurationMs = totalMs
                    )
                )
            }
        }
    }

    fun handleQueryTimeout() {
        if (!_isBusy.value) return
        val pendingQuery = lastActiveQueryText?.takeIf { it.isNotBlank() }
        val (steps, totalMs) = completeProcessSteps()
        activeQueryJob?.cancel()
        activeQueryJob = null
        lastActiveQueryText = null
        _isBusy.value = false
        _orbState.value = null
        _orbLabel.value = null
        _streamingPreviewText.value = null
        logDiagnostic("QUERY_TIMEOUT", "timeout=30s")
        scope.launch {
            appendAndPersistMessage(
                errorReply(
                    text = "Tiempo de espera agotado (30 s)",
                    retryText = pendingQuery,
                    processSteps = steps,
                    processTotalDurationMs = totalMs,
                    errorKind = AiErrorKind.TIMEOUT,
                    errorTitle = "Tiempo de espera agotado",
                    technicalDetail = "client_ui_timeout_30s"
                )
            )
        }
    }

    fun dismissErrorMessage(messageId: String) {
        _messages.update { list -> list.filterNot { it.id == messageId && it.isError } }
        scope.launch { persistChatHistory() }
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
            _orbState.value = OrbState.SOLVING
            _orbLabel.value = "Preparando resumen del catálogo…"
            val catalog = catalogStore.ensureLoadedOrBuild()
            _orbState.value = OrbState.SHAPING
            _orbLabel.value = "Armando la cola…"
            runCatching {
                actionExecutor.execute(candidate.targetAction, catalog)
            }.onSuccess { res ->
                when (res) {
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
                        logDiagnostic("DISAMBIG_FAIL", res.message)
                        _statusFeedback.tryEmit(sanitizeUserActionFailure(res.message))
                        _orbState.value = null
                        _orbLabel.value = null
                    }
                    else -> {
                        _orbState.value = null
                        _orbLabel.value = null
                    }
                }
            }.onFailure { err ->
                logDiagnostic("DISAMBIG_ERROR", "${err.javaClass.simpleName}: ${err.message.orEmpty()}")
                _statusFeedback.tryEmit("No pude ejecutar la acción, ¿lo intento de nuevo?")
                _orbState.value = null
                _orbLabel.value = null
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
                                    proposedActionSummary = null,
                                    executionReceipt = AiExecutionReceipt(
                                        summary = msg,
                                        actionType = AiAction.TYPE_CREATE_PLAYLIST
                                    )
                                )
                            } else m
                        }
                    }
                    persistChatHistory()
                    logDiagnostic("PLAYLIST_CREATED", "${pending.songIds.size} pistas")
                    _statusFeedback.tryEmit(msg)
                }
                .onFailure { err ->
                    logDiagnostic("PLAYLIST_FAIL", "${err.javaClass.simpleName}: ${err.message.orEmpty()}")
                    _statusFeedback.tryEmit("No pude ejecutar la acción, ¿lo intento de nuevo?")
                }
        }
    }

    fun dismissPendingPlaylist(messageId: String) {
        _messages.update { list ->
            list.map { m ->
                if (m.id == messageId && m.pendingPlaylist != null) {
                    m.copy(
                        pendingPlaylist = m.pendingPlaylist.copy(dismissed = true),
                        proposedActionSummary = null
                    )
                } else m
            }
        }
        scope.launch { persistChatHistory() }
    }

    fun undoLastAction(messageId: String) {
        val snap = lastUndoSnapshot ?: return
        lastUndoSnapshot = null
        scope.launch {
            runCatching { actionExecutor.undoQueueChange(snap) }
                .onFailure { err ->
                    logDiagnostic("UNDO_ERROR", "${err.javaClass.simpleName}: ${err.message.orEmpty()}")
                }
            _messages.update { list ->
                list.map { m ->
                    if (m.id == messageId && m.executionReceipt != null) {
                        m.copy(executionReceipt = m.executionReceipt.copy(undone = true, canUndo = false))
                    } else m
                }
            }
            _statusFeedback.tryEmit("Cola anterior restaurada.")
            persistChatHistory()
        }
    }

    fun stopPlaybackNow() {
        scope.launch {
            runCatching { actionExecutor.stopPlayback() }
                .onFailure { err ->
                    logDiagnostic("STOP_ERROR", "${err.javaClass.simpleName}: ${err.message.orEmpty()}")
                }
            _statusFeedback.tryEmit("Reproducción detenida.")
        }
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
            runCatching { actionExecutor.execute(action, catalog) }
                .onSuccess { res ->
                    when (res) {
                        is AiActionExecutionResult.Executed -> {
                            lastUndoSnapshot = res.snapshotBefore
                            _statusFeedback.tryEmit(res.receipt.summary)
                        }
                        is AiActionExecutionResult.Failed -> {
                            logDiagnostic("REC_FAIL", res.message)
                            _statusFeedback.tryEmit(sanitizeUserActionFailure(res.message))
                        }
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
                .onFailure { err ->
                    logDiagnostic("REC_ERROR", "${err.javaClass.simpleName}: ${err.message.orEmpty()}")
                    _statusFeedback.tryEmit("No pude ejecutar la acción, ¿lo intento de nuevo?")
                }
        }
    }

    internal suspend fun executeQueryInternal(query: String): AiChatMessage {
        // Si el usuario pide renombrar la playlist recién propuesta ("llama la playlist X"),
        // actualizamos la propuesta pendiente desde el historial sin gastar tokens ni perder las canciones.
        val renameMatch = tryApplyPendingPlaylistRename(query)
        if (renameMatch != null) {
            return renameMatch
        }

        val settings = getCurrentSettings()
        if (!settings.enabled || !settings.networkEnabled) {
            logDiagnostic("GATE_BLOCKED", "enabled=${settings.enabled} network=${settings.networkEnabled}")
            return errorReply(
                text = "Activa el Asistente y el permiso de red en Ajustes",
                retryText = query,
                errorKind = AiErrorKind.GENERIC,
                errorTitle = "Asistente desactivado",
                technicalDetail = "enabled=${settings.enabled}, networkEnabled=${settings.networkEnabled}"
            )
        }
        if (!settings.consentAccepted) {
            logDiagnostic("GATE_BLOCKED", "consentAccepted=false")
            return errorReply(
                text = "Acepta primero el aviso de privacidad para continuar",
                retryText = query,
                errorKind = AiErrorKind.GENERIC,
                errorTitle = "Consentimiento pendiente",
                technicalDetail = "consentAccepted=false"
            )
        }

        val host = settings.resolvedHost()
            ?: run {
                logDiagnostic("CONFIG_ERROR", "invalid_host provider=${settings.providerType.key}")
                return errorReply(
                    text = "Revisa la URL y el modelo en Ajustes",
                    retryText = query,
                    errorKind = AiErrorKind.GENERIC,
                    errorTitle = "Configuración inválida",
                    technicalDetail = "invalid_host provider=${settings.providerType.key}"
                )
            }
        val apiKey = credentialStore.getApiKeyForProviderHost(host)
            ?: run {
                logDiagnostic("CONFIG_ERROR", "missing_key host=$host")
                return errorReply(
                    text = "Revisa tu clave de API",
                    retryText = query,
                    errorKind = AiErrorKind.INVALID_KEY,
                    errorTitle = "Falta tu clave de API",
                    technicalDetail = "missing_key_for_host=$host"
                )
            }

        val currentUsage = settingsRepository.getCurrentAiUsage().normalizedForNow()
        if (currentUsage.dailyMessages >= settings.dailyMessageLimit) {
            logDiagnostic("LIMIT_REACHED", "daily=${currentUsage.dailyMessages}/${settings.dailyMessageLimit}")
            return errorReply(
                text = "Alcanzaste el límite diario de ${settings.dailyMessageLimit} mensajes",
                retryText = null,
                errorKind = AiErrorKind.RATE_LIMIT,
                errorTitle = "Límite diario alcanzado",
                technicalDetail = "dailyMessages=${currentUsage.dailyMessages}/${settings.dailyMessageLimit}"
            )
        }
        if (settings.monthlyBudgetUsd > 0.0 && currentUsage.monthlyEstimatedUsd >= settings.monthlyBudgetUsd) {
            logDiagnostic("BUDGET_REACHED", "monthlyUsd=${currentUsage.monthlyEstimatedUsd}/${settings.monthlyBudgetUsd}")
            val formatted = String.format(Locale.US, "%.2f", settings.monthlyBudgetUsd)
            return errorReply(
                text = "Alcanzaste tu presupuesto mensual (\$$formatted USD)",
                retryText = null,
                errorKind = AiErrorKind.NO_BALANCE,
                errorTitle = "Presupuesto mensual alcanzado",
                technicalDetail = "monthlyEstimatedUsd=${currentUsage.monthlyEstimatedUsd} budget=${settings.monthlyBudgetUsd}"
            )
        }

        lastActiveQueryText = query
        resetProcessSteps()
        _isBusy.value = true
        return try {
            beginStep(OrbState.SOLVING, "Analizando catálogo…")
            val catalog = catalogStore.ensureLoadedOrBuild()

            beginStep(OrbState.SEARCHING, "Buscando en tu biblioteca…")
            val localMatches = AiLocalRetrieval.findLocalMatches(query, catalog, libraryRepository)
            logDiagnostic("LOCAL_RETRIEVAL", "matches=${localMatches.size} catalogSongs=${catalog.counts.songs}")

            val statsCtx = if (settings.shareListeningStats) loadListeningStatsContext() else null
            val cleanHistory = _messages.value.filterNot { it.isError || it.wasCancelled }.dropLastWhile {
                it.role == AiChatRole.USER && it.text == query
            }
            val payload = AiPromptContextBuilder.buildPayload(
                catalog = catalog,
                settings = settings,
                userMessage = query,
                history = cleanHistory,
                listeningStats = statsCtx,
                localMatches = localMatches
            )

            beginStep(OrbState.CONNECTING, "Conectando con ${settings.providerType.displayName}…")

            when (
                val clientResult = client.completeWithProvider(
                    settings = settings,
                    apiKey = apiKey,
                    payload = payload,
                    onAwaitingResponse = {
                        beginStep(OrbState.COMPOSING, "Pensando…")
                    },
                    onStreamTextUpdate = { partial ->
                        _streamingPreviewText.value = partial
                    }
                )
            ) {
                is AiClientResult.Failure -> {
                    val (steps, totalMs) = completeProcessSteps()
                    _streamingPreviewText.value = null
                    _orbState.value = null
                    _orbLabel.value = null
                    val detail = buildString {
                        if (clientResult.httpCode > 0) append("HTTP ${clientResult.httpCode}")
                        if (clientResult.diagnosticDetail.isNotBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append(clientResult.diagnosticDetail)
                        }
                    }.ifBlank { clientResult.userMessage }
                    logDiagnostic(
                        "CLIENT_FAILURE",
                        detail
                    )
                    errorReply(
                        text = clientResult.userMessage,
                        retryText = query,
                        processSteps = steps,
                        processTotalDurationMs = totalMs,
                        errorKind = clientResult.errorKind,
                        errorTitle = clientResult.errorTitle.ifBlank { "No se pudo completar" },
                        technicalDetail = detail
                    )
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
                    if (parsed.parseError) {
                        val parseDiag = "finishReason=${completion.finishReason} outTokens=${completion.outputTokens} chars=${completion.rawText.length}"
                        logDiagnostic("JSON_PARSE_ERROR", parseDiag)
                        val (steps, totalMs) = completeProcessSteps()
                        _streamingPreviewText.value = null
                        _orbState.value = null
                        _orbLabel.value = null
                        val isEmpty = completion.rawText.isBlank()
                        return errorReply(
                            text = if (isEmpty) "Respuesta vacía o incompleta" else "No entendí el formato de respuesta",
                            retryText = query,
                            processSteps = steps,
                            processTotalDurationMs = totalMs,
                            errorKind = if (isEmpty) AiErrorKind.EMPTY_OR_TRUNCATED else AiErrorKind.INVALID_JSON,
                            errorTitle = if (isEmpty) "Respuesta incompleta" else "Formato inesperado",
                            technicalDetail = parseDiag
                        )
                    }
                    if (parsed.recoveredFromTruncation) {
                        logDiagnostic(
                            "JSON_TRUNCATED_RECOVERED",
                            "finishReason=${completion.finishReason} outTokens=${completion.outputTokens} retried=${completion.retriedForTruncationOrEmpty}"
                        )
                    }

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
                    var proposedActionSummary: String? = null
                    var extraNote = ""

                    if (action != null) {
                        val actionOrb = when (action) {
                            is AiAction.CreateQueue, is AiAction.CreatePlaylist, is AiAction.AddToQueue, is AiAction.PlayNext ->
                                OrbState.SHAPING
                            else -> OrbState.SEARCHING
                        }
                        val actionLabel = if (actionOrb == OrbState.SHAPING) {
                            "Armando la cola…"
                        } else {
                            "Ejecutando acción…"
                        }
                        beginStep(actionOrb, actionLabel)

                        when (val execRes = actionExecutor.execute(action, catalog)) {
                            is AiActionExecutionResult.Executed -> {
                                receipt = execRes.receipt
                                lastUndoSnapshot = execRes.snapshotBefore
                                logDiagnostic("ACTION_EXECUTED", "type=${action.typeKey}")
                            }
                            is AiActionExecutionResult.NeedsDisambiguation -> {
                                disambiguation = execRes.prompt
                                logDiagnostic("ACTION_AMBIGUOUS", "type=${action.typeKey} count=${execRes.prompt.candidates.size}")
                            }
                            is AiActionExecutionResult.NeedsPlaylistConfirmation -> {
                                pendingPlaylist = execRes.confirmation
                                proposedActionSummary = "Acción propuesta pendiente: crear playlist \"${execRes.confirmation.playlistName}\" (${execRes.confirmation.songIds.size} canciones)."
                                logDiagnostic("PLAYLIST_PROPOSED", "songs=${execRes.confirmation.songIds.size}")
                            }
                            is AiActionExecutionResult.Failed -> {
                                val safeMsg = sanitizeUserActionFailure(execRes.message)
                                extraNote = "\n\n$safeMsg"
                                logDiagnostic("ACTION_FAILED", "type=${action.typeKey} msg=${execRes.message}")
                            }
                        }
                    } else if (!parsed.rejectedActionReason.isNullOrBlank()) {
                        extraNote = "\n\n${parsed.rejectedActionReason}"
                        logDiagnostic("ACTION_REJECTED", parsed.rejectedActionReason)
                    }

                    val (steps, totalMs) = completeProcessSteps()
                    _streamingPreviewText.value = null
                    _orbState.value = null
                    _orbLabel.value = null

                    AiChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = AiChatRole.ASSISTANT,
                        text = (parsed.mensaje + extraNote).trim(),
                        enBiblioteca = parsed.enBiblioteca,
                        externos = parsed.externos,
                        executionReceipt = receipt,
                        disambiguation = disambiguation,
                        pendingPlaylist = pendingPlaylist,
                        proposedActionSummary = proposedActionSummary,
                        tokenSummary = tokenInfo,
                        retryPromptText = if (parsed.recoveredFromTruncation) query else null,
                        processSteps = steps,
                        processTotalDurationMs = totalMs
                    )
                }
            }
        } catch (ce: CancellationException) {
            completeProcessSteps()
            _streamingPreviewText.value = null
            _orbState.value = null
            _orbLabel.value = null
            throw ce
        } catch (e: Exception) {
            val (steps, totalMs) = completeProcessSteps()
            _streamingPreviewText.value = null
            _orbState.value = null
            _orbLabel.value = null
            val errSummary = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            val category = if (e.message?.contains("wrong thread", ignoreCase = true) == true) {
                "THREAD_ERROR"
            } else {
                "EXECUTION_ERROR"
            }
            logDiagnostic(category, errSummary)
            errorReply(
                text = "No pude ejecutar la acción, ¿lo intento de nuevo?",
                retryText = query,
                processSteps = steps,
                processTotalDurationMs = totalMs,
                errorKind = AiErrorKind.ACTION_FAILED,
                errorTitle = "No pude ejecutar la acción",
                technicalDetail = errSummary
            )
        } finally {
            lastActiveQueryText = null
            _streamingPreviewText.value = null
            _isBusy.value = false
        }
    }

    private fun resetProcessSteps() {
        synchronized(stepLock) {
            turnStartedAtMs = System.currentTimeMillis()
            _processSteps.value = emptyList()
        }
        _streamingPreviewText.value = null
    }

    private fun beginStep(orbState: OrbState, label: String) {
        synchronized(stepLock) {
            val now = System.currentTimeMillis()
            if (turnStartedAtMs == 0L) turnStartedAtMs = now
            val current = _processSteps.value
            val closed = current.mapIndexed { index, step ->
                if (index == current.lastIndex && step.endedAtMs == null) {
                    step.copy(endedAtMs = now)
                } else {
                    step
                }
            }
            _processSteps.value = closed + AiProcessStep(
                id = UUID.randomUUID().toString(),
                label = label,
                orbState = orbState,
                startedAtMs = now
            )
        }
        _orbState.value = orbState
        _orbLabel.value = label
    }

    private fun completeProcessSteps(): Pair<List<AiProcessStep>, Long> {
        return synchronized(stepLock) {
            val now = System.currentTimeMillis()
            val finalized = _processSteps.value.map { step ->
                if (step.endedAtMs == null) step.copy(endedAtMs = now) else step
            }
            val totalMs = if (turnStartedAtMs > 0L) {
                (now - turnStartedAtMs).coerceAtLeast(0L)
            } else {
                finalized.sumOf { it.durationMs(now) }
            }
            _processSteps.value = emptyList()
            turnStartedAtMs = 0L
            finalized to totalMs
        }
    }

    private suspend fun tryApplyPendingPlaylistRename(rawQuery: String): AiChatMessage? {
        val newName = extractPendingPlaylistRenameTarget(rawQuery) ?: return null
        val targetMsg = _messages.value.asReversed().firstOrNull { msg ->
            msg.pendingPlaylist != null && !msg.pendingPlaylist.confirmed && !msg.pendingPlaylist.dismissed
        } ?: return null

        val previousPending = targetMsg.pendingPlaylist ?: return null
        val updatedPending = previousPending.copy(playlistName = newName)

        _messages.update { list ->
            list.map { m ->
                if (m.id == targetMsg.id) {
                    m.copy(pendingPlaylist = previousPending.copy(dismissed = true), proposedActionSummary = null)
                } else m
            }
        }
        persistChatHistory()
        logDiagnostic("PLAYLIST_RENAMED", "songs=${updatedPending.songIds.size} newNameLen=${newName.length}")
        triggerRespondingSettle()

        return AiChatMessage(
            id = UUID.randomUUID().toString(),
            role = AiChatRole.ASSISTANT,
            text = "He puesto el nombre \"$newName\" a la playlist propuesta. Pulsa «Crear playlist» para guardarla.",
            pendingPlaylist = updatedPending,
            proposedActionSummary = "Acción propuesta pendiente: crear playlist \"$newName\" (${updatedPending.songIds.size} canciones)."
        )
    }

    private fun triggerRespondingSettle() {
        settleOrbJob?.cancel()
        _orbState.value = OrbState.RESPONDING
        _orbLabel.value = "Respondiendo…"
        settleOrbJob = scope.launch {
            delay(1800L)
            if (!_isBusy.value && !catalogStatus.value.building) {
                _orbState.value = null
                _orbLabel.value = null
            }
        }
    }

    private fun errorReply(
        text: String,
        retryText: String? = null,
        processSteps: List<AiProcessStep> = emptyList(),
        processTotalDurationMs: Long = 0L,
        errorKind: AiErrorKind = AiErrorKind.GENERIC,
        errorTitle: String = "No se pudo completar",
        technicalDetail: String? = null
    ): AiChatMessage =
        AiChatMessage(
            id = UUID.randomUUID().toString(),
            role = AiChatRole.ASSISTANT,
            text = text,
            isError = true,
            errorKind = errorKind,
            errorTitle = errorTitle,
            technicalDetail = technicalDetail?.takeIf { it.isNotBlank() },
            retryPromptText = retryText,
            processSteps = processSteps,
            processTotalDurationMs = processTotalDurationMs
        )

    private fun sanitizeUserActionFailure(rawMessage: String): String {
        val lower = rawMessage.lowercase(Locale.ROOT)
        val looksTechnical = "exception" in lower ||
            "wrong thread" in lower ||
            "mediacontroller" in lower ||
            "illegalstate" in lower ||
            "nullpointer" in lower ||
            "looper" in lower
        return if (looksTechnical || rawMessage.isBlank()) {
            "No pude ejecutar la acción, ¿lo intento de nuevo?"
        } else {
            rawMessage
        }
    }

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
        _messages.update { current ->
            val cleaned = if (msg.isError) {
                current.dropLastWhile { it.isError }
            } else {
                current
            }
            (cleaned + msg).takeLast(80)
        }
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

    companion object {
        private const val MAX_DIAG_LOGS = 60

        private val RENAME_PLAYLIST_PATTERNS = listOf(
            Regex("""^(?:ll[aá]ma(?:la|le)?|nombr[aá](?:la)?)\s+(?:a\s+)?(?:la\s+)?(?:playlist|lista)?\s*(?:como\s+)?["“]?(.+?)["”]?$""", RegexOption.IGNORE_CASE),
            Regex("""^(?:ponle|pon|cambia(?:\s+el\s+nombre)?|renombra(?:\s+la\s+(?:playlist|lista))?)\s+(?:de\s+nombre\s+)?(?:a\s+|como\s+)?(?:la\s+)?(?:playlist|lista)?\s*(?:a\s+)?["“]?(.+?)["”]?$""", RegexOption.IGNORE_CASE)
        )

        internal fun extractPendingPlaylistRenameTarget(rawQuery: String): String? {
            val clean = rawQuery.trim().trimEnd('.', '!', '?').trim()
            if (clean.isEmpty()) return null
            for (pattern in RENAME_PLAYLIST_PATTERNS) {
                val m = pattern.matchEntire(clean) ?: continue
                val candidate = m.groupValues.getOrNull(1)
                    ?.trim()
                    ?.trim('"', '\'', '“', '”', '«', '»')
                    ?.trim()
                if (!candidate.isNullOrBlank() && candidate.length <= 80) {
                    return candidate
                }
            }
            return null
        }
    }
}
