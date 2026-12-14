// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.data.remote

import com.example.ai.AiPromptPayload
import com.example.ai.AiResponseParser
import com.example.model.AiAssistantSettings
import com.example.model.AiEndpointValidator
import com.example.model.AiErrorKind
import com.example.model.AiProviderTestResult
import com.example.model.AiProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import kotlin.coroutines.coroutineContext

data class AiProviderCompletion(
    val rawText: String,
    val uncachedInputTokens: Int = 0,
    val cachedInputTokens: Int = 0,
    val outputTokens: Int = 0,
    val finishReason: String = "",
    val retriedForTruncationOrEmpty: Boolean = false
)

sealed interface AiClientResult {
    data class Success(val completion: AiProviderCompletion) : AiClientResult
    data class Failure(
        val userMessage: String,
        val httpCode: Int = 0,
        val retryable: Boolean = false,
        val diagnosticDetail: String = "",
        val errorKind: AiErrorKind = AiErrorKind.GENERIC,
        val errorTitle: String = "No se pudo completar"
    ) : AiClientResult
}

interface AiProvider {
    val type: AiProviderType
    suspend fun complete(
        settings: AiAssistantSettings,
        apiKey: String,
        payload: AiPromptPayload
    ): AiClientResult

    suspend fun testConnection(
        settings: AiAssistantSettings,
        apiKey: String
    ): AiProviderTestResult
}

/**
 * Cliente HTTP sin dependencias nuevas (HttpURLConnection + org.json) para DeepSeek, Gemini y endpoints OpenAI-compatibles.
 * - En DeepSeek envía `"thinking": {"type": "disabled"}` al nivel raíz junto con `"model"` y `"messages"`.
 * - En Gemini desactiva el presupuesto de thinking (`thinkingBudget = 0`) si el modelo lo permite (fallback automático si HTTP 400 lo rechaza).
 * - Lee `finish_reason` / `finishReason`; si es `"length"` / `"MAX_TOKENS"` o el contenido llega vacío, reintenta UNA vez
 *   con el doble de `max_tokens` e instrucción corta.
 * - Ignora siempre `reasoning_content` y partes `thought=true`.
 * - Nunca registra claves API ni prompts completos en logs.
 */
open class AiAssistantClient : AiProvider {

    override val type: AiProviderType = AiProviderType.DEEPSEEK

    override suspend fun complete(
        settings: AiAssistantSettings,
        apiKey: String,
        payload: AiPromptPayload
    ): AiClientResult = completeWithProvider(settings, apiKey, payload)

    override suspend fun testConnection(
        settings: AiAssistantSettings,
        apiKey: String
    ): AiProviderTestResult = withContext(Dispatchers.IO) {
        val endpoint = settings.resolvedHttpsEndpoint()
            ?: return@withContext AiProviderTestResult(
                success = false,
                message = "La URL del proveedor o el identificador del modelo no es válido (solo HTTPS)."
            )
        val model = settings.activeModel()
        if (model.isBlank()) {
            return@withContext AiProviderTestResult(
                success = false,
                message = "Especifica el nombre del modelo antes de probar la conexión."
            )
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext AiProviderTestResult(
                success = false,
                message = "No hay ninguna clave API guardada."
            )
        }

        val testBody = when (settings.providerType) {
            AiProviderType.GEMINI -> buildGeminiRequestBody(
                systemPrompt = "Devuelve JSON.",
                turns = emptyList(),
                userPrompt = "{\"ok\":true}",
                temperature = 0.0,
                maxTokens = 16,
                extraRequestJson = "",
                disableThinking = true
            )
            AiProviderType.DEEPSEEK, AiProviderType.CUSTOM -> buildOpenAiRequestBody(
                model = model,
                systemPrompt = "Devuelve JSON válido.",
                turns = emptyList(),
                userPrompt = "Responde OK en JSON.",
                temperature = 0.0,
                maxTokens = 16,
                extraRequestJson = "",
                disableThinking = settings.providerType == AiProviderType.DEEPSEEK
            )
        }

        when (val res = executeHttpOnce(settings.providerType, endpoint, cleanKey, testBody)) {
            is HttpCallOutcome.Success -> AiProviderTestResult(
                success = true,
                httpCode = res.code,
                message = "Conexión correcta con ${settings.providerType.displayName} (modelo $model)."
            )
            is HttpCallOutcome.HttpError -> {
                if (settings.providerType == AiProviderType.GEMINI &&
                    res.code == 400 &&
                    mentionsThinkingConfigError(res.body)
                ) {
                    val fallbackBody = buildGeminiRequestBody(
                        systemPrompt = "Devuelve JSON.",
                        turns = emptyList(),
                        userPrompt = "{\"ok\":true}",
                        temperature = 0.0,
                        maxTokens = 16,
                        extraRequestJson = "",
                        disableThinking = false
                    )
                    when (val retryRes = executeHttpOnce(settings.providerType, endpoint, cleanKey, fallbackBody)) {
                        is HttpCallOutcome.Success -> return@withContext AiProviderTestResult(
                            success = true,
                            httpCode = retryRes.code,
                            message = "Conexión correcta con ${settings.providerType.displayName} (modelo $model)."
                        )
                        is HttpCallOutcome.HttpError -> return@withContext AiProviderTestResult(
                            success = false,
                            httpCode = retryRes.code,
                            message = mapHttpErrorToSpanish(retryRes.code, retryRes.body, settings.providerType)
                        )
                        is HttpCallOutcome.NetworkError -> return@withContext AiProviderTestResult(
                            success = false,
                            httpCode = 0,
                            message = retryRes.message
                        )
                    }
                }
                AiProviderTestResult(
                    success = false,
                    httpCode = res.code,
                    message = mapHttpErrorToSpanish(res.code, res.body, settings.providerType)
                )
            }
            is HttpCallOutcome.NetworkError -> AiProviderTestResult(
                success = false,
                httpCode = 0,
                message = res.message
            )
        }
    }

    open suspend fun completeWithProvider(
        settings: AiAssistantSettings,
        apiKey: String,
        payload: AiPromptPayload,
        onAwaitingResponse: (() -> Unit)? = null,
        onStreamTextUpdate: ((String) -> Unit)? = null
    ): AiClientResult = withContext(Dispatchers.IO) {
        val endpoint = settings.resolvedHttpsEndpoint()
            ?: return@withContext AiClientResult.Failure(
                userMessage = "Revisa la URL y el modelo en Ajustes",
                diagnosticDetail = "invalid_endpoint_or_model",
                errorKind = AiErrorKind.GENERIC,
                errorTitle = "Configuración inválida"
            )
        val model = settings.activeModel()
        if (model.isBlank()) {
            return@withContext AiClientResult.Failure(
                userMessage = "Revisa el modelo en Ajustes",
                diagnosticDetail = "missing_model",
                errorKind = AiErrorKind.GENERIC,
                errorTitle = "Falta el modelo"
            )
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext AiClientResult.Failure(
                userMessage = "Revisa tu clave de API",
                diagnosticDetail = "missing_api_key",
                errorKind = AiErrorKind.INVALID_KEY,
                errorTitle = "Falta tu clave de API"
            )
        }

        val initialMaxTokens = settings.maxResponseTokens.coerceIn(150, 4096)
        val firstPrompt = payload.turns.lastOrNull()?.content.orEmpty()
        var geminiThinkingFlag = true

        // Streaming opcional (BETA): intenta SSE si está activado y hay callback; si falla, vuelve al modo normal sin mostrar JSON crudo
        if (settings.streamingEnabled && onStreamTextUpdate != null) {
            val streamOutcome = attemptStreamingPass(
                settings = settings,
                endpoint = endpoint,
                model = model,
                apiKey = cleanKey,
                payload = payload,
                userPromptText = firstPrompt,
                maxTokensLimit = initialMaxTokens,
                geminiDisableThinking = geminiThinkingFlag,
                onAwaitingResponse = onAwaitingResponse,
                onStreamTextUpdate = onStreamTextUpdate
            )
            when (streamOutcome) {
                is StreamAttemptResult.Completed -> return@withContext AiClientResult.Success(streamOutcome.completion)
                is StreamAttemptResult.FatalFailure -> return@withContext streamOutcome.failure
                StreamAttemptResult.FallbackToNormal -> {
                    // Continúa automáticamente al flujo estándar stream=false
                }
            }
        }

        suspend fun runSingleCompletionPass(
            userPromptText: String,
            maxTokensLimit: Int
        ): HttpPassOutcome {
            var transientAttempt = 0
            while (true) {
                val requestBody = buildProviderPayload(
                    settings = settings,
                    model = model,
                    payload = payload,
                    userPromptText = userPromptText,
                    maxTokensLimit = maxTokensLimit,
                    geminiDisableThinking = geminiThinkingFlag,
                    stream = false
                )
                when (val res = executeHttpOnce(settings.providerType, endpoint, cleanKey, requestBody, onAwaitingResponse)) {
                    is HttpCallOutcome.Success -> {
                        val completion = parseProviderResponse(settings.providerType, res.body)
                        return if (completion != null) {
                            HttpPassOutcome.Parsed(res.code, completion)
                        } else {
                            HttpPassOutcome.Failure(
                                AiClientResult.Failure(
                                    userMessage = "No entendí el formato de respuesta",
                                    httpCode = res.code,
                                    retryable = true,
                                    diagnosticDetail = "unexpected_response_envelope http=${res.code} bodyLen=${res.body.length}",
                                    errorKind = AiErrorKind.INVALID_JSON,
                                    errorTitle = "Formato inesperado"
                                )
                            )
                        }
                    }
                    is HttpCallOutcome.HttpError -> {
                        if (settings.providerType == AiProviderType.GEMINI &&
                            geminiThinkingFlag &&
                            res.code == 400 &&
                            mentionsThinkingConfigError(res.body)
                        ) {
                            geminiThinkingFlag = false
                            continue
                        }
                        val shouldRetry = transientAttempt == 0 && (res.code == 429 || res.code in 500..599)
                        if (shouldRetry) {
                            transientAttempt++
                            delay(900L)
                            continue
                        }
                        val mapped = classifyHttpError(res.code, res.body, settings.providerType)
                        return HttpPassOutcome.Failure(
                            AiClientResult.Failure(
                                userMessage = mapped.userMessage,
                                httpCode = res.code,
                                retryable = res.code == 429 || res.code >= 500,
                                diagnosticDetail = "http_error code=${res.code} provider=${settings.providerType.key} snippet=${res.body.replace(Regex("[\r\n]+"), " ").take(180)}",
                                errorKind = mapped.kind,
                                errorTitle = mapped.title
                            )
                        )
                    }
                    is HttpCallOutcome.NetworkError -> {
                        if (transientAttempt == 0 && res.isTimeout) {
                            transientAttempt++
                            delay(700L)
                            continue
                        }
                        val kind = when {
                            res.isTimeout -> AiErrorKind.TIMEOUT
                            res.isOffline -> AiErrorKind.OFFLINE
                            else -> AiErrorKind.GENERIC
                        }
                        val title = when (kind) {
                            AiErrorKind.TIMEOUT -> "Tiempo de espera agotado"
                            AiErrorKind.OFFLINE -> "Sin conexión"
                            else -> "Error de conexión"
                        }
                        return HttpPassOutcome.Failure(
                            AiClientResult.Failure(
                                userMessage = res.message,
                                httpCode = 0,
                                retryable = true,
                                diagnosticDetail = res.detail.ifBlank { "network_error timeout=${res.isTimeout}" },
                                errorKind = kind,
                                errorTitle = title
                            )
                        )
                    }
                }
            }
        }

        val firstPass = runSingleCompletionPass(firstPrompt, initialMaxTokens)
        val firstCompletion = when (firstPass) {
            is HttpPassOutcome.Failure -> return@withContext firstPass.failure
            is HttpPassOutcome.Parsed -> firstPass.completion
        }

        val firstEmpty = firstCompletion.rawText.isBlank()
        val firstTruncated = isTruncatedFinishReason(firstCompletion.finishReason)
        val firstValidCompleteJson = AiResponseParser.isCompleteValidJson(firstCompletion.rawText)

        if (!firstEmpty && (!firstTruncated || firstValidCompleteJson)) {
            return@withContext AiClientResult.Success(firstCompletion)
        }

        // Reintento ÚNICO con el doble de max_tokens e instrucción breve cuando content llega vacío o finish_reason = length
        val doubledTokens = (initialMaxTokens * 2).coerceIn(300, 8192)
        val shorterPrompt = "$firstPrompt\n\n[Nota: responde más corto. Devuelve un objeto JSON válido completo con máximo 2 frases en 'mensaje'.]"

        val retryPass = runSingleCompletionPass(shorterPrompt, doubledTokens)
        val secondCompletion = when (retryPass) {
            is HttpPassOutcome.Failure -> return@withContext retryPass.failure
            is HttpPassOutcome.Parsed -> retryPass.completion
        }

        val combinedCompletion = secondCompletion.copy(
            uncachedInputTokens = firstCompletion.uncachedInputTokens + secondCompletion.uncachedInputTokens,
            cachedInputTokens = firstCompletion.cachedInputTokens + secondCompletion.cachedInputTokens,
            outputTokens = firstCompletion.outputTokens + secondCompletion.outputTokens,
            retriedForTruncationOrEmpty = true
        )

        if (combinedCompletion.rawText.isBlank()) {
            return@withContext AiClientResult.Failure(
                userMessage = "Respuesta vacía o incompleta",
                httpCode = 200,
                retryable = true,
                diagnosticDetail = "empty_after_retry firstFinish=${firstCompletion.finishReason} secondFinish=${secondCompletion.finishReason} outTokens=${combinedCompletion.outputTokens}",
                errorKind = AiErrorKind.EMPTY_OR_TRUNCATED,
                errorTitle = "Respuesta incompleta"
            )
        }

        if (isTruncatedFinishReason(secondCompletion.finishReason) &&
            !AiResponseParser.isCompleteValidJson(secondCompletion.rawText)
        ) {
            return@withContext AiClientResult.Failure(
                userMessage = "Respuesta vacía o incompleta",
                httpCode = 200,
                retryable = true,
                diagnosticDetail = "truncated_after_retry finishReason=${secondCompletion.finishReason} outTokens=${secondCompletion.outputTokens}",
                errorKind = AiErrorKind.EMPTY_OR_TRUNCATED,
                errorTitle = "Respuesta incompleta"
            )
        }

        AiClientResult.Success(combinedCompletion)
    }

    private sealed interface StreamAttemptResult {
        data class Completed(val completion: AiProviderCompletion) : StreamAttemptResult
        data class FatalFailure(val failure: AiClientResult.Failure) : StreamAttemptResult
        data object FallbackToNormal : StreamAttemptResult
    }

    private suspend fun attemptStreamingPass(
        settings: AiAssistantSettings,
        endpoint: String,
        model: String,
        apiKey: String,
        payload: AiPromptPayload,
        userPromptText: String,
        maxTokensLimit: Int,
        geminiDisableThinking: Boolean,
        onAwaitingResponse: (() -> Unit)?,
        onStreamTextUpdate: (String) -> Unit
    ): StreamAttemptResult {
        val streamEndpoint = if (settings.providerType == AiProviderType.GEMINI) {
            val replaced = endpoint.replace(":generateContent", ":streamGenerateContent?alt=sse")
            AiEndpointValidator.normalizeHttpsEndpoint(replaced) ?: return StreamAttemptResult.FallbackToNormal
        } else {
            endpoint
        }

        val requestBody = buildProviderPayload(
            settings = settings,
            model = model,
            payload = payload,
            userPromptText = userPromptText,
            maxTokensLimit = maxTokensLimit,
            geminiDisableThinking = geminiDisableThinking,
            stream = true
        )

        val validatedUrl = AiEndpointValidator.normalizeHttpsEndpoint(streamEndpoint)
            ?: return StreamAttemptResult.FallbackToNormal

        val conn = (URL(validatedUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            instanceFollowRedirects = false
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream, application/json")
            setRequestProperty("Cache-Control", "no-cache")
            when (settings.providerType) {
                AiProviderType.GEMINI -> setRequestProperty("x-goog-api-key", apiKey)
                AiProviderType.DEEPSEEK, AiProviderType.CUSTOM ->
                    setRequestProperty("Authorization", "Bearer $apiKey")
            }
        }

        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion {
            runCatching { conn.disconnect() }
        }

        return try {
            val payloadBytes = requestBody.toString().toByteArray(Charsets.UTF_8)
            conn.outputStream.use { out ->
                out.write(payloadBytes)
                out.flush()
            }
            onAwaitingResponse?.invoke()
            val code = conn.responseCode
            if (code !in 200..299) {
                if (code == 401 || code == 402 || code == 403 || code == 429) {
                    val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    val mapped = classifyHttpError(code, errBody, settings.providerType)
                    return StreamAttemptResult.FatalFailure(
                        AiClientResult.Failure(
                            userMessage = mapped.userMessage,
                            httpCode = code,
                            retryable = code == 429,
                            diagnosticDetail = "stream_http_error code=$code provider=${settings.providerType.key}",
                            errorKind = mapped.kind,
                            errorTitle = mapped.title
                        )
                    )
                }
                return StreamAttemptResult.FallbackToNormal
            }

            val accumulatedRaw = StringBuilder()
            var uncachedIn = 0
            var cachedIn = 0
            var outputTokens = 0
            var finishReason = ""
            var lastShownMessage = ""

            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    if (coroutineContext[Job]?.isActive == false) {
                        throw kotlinx.coroutines.CancellationException("Streaming cancelled")
                    }
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || !trimmed.startsWith("data:")) continue
                    val dataJson = trimmed.removePrefix("data:").trim()
                    if (dataJson == "[DONE]") break

                    val chunkObj = runCatching { JSONObject(dataJson) }.getOrNull() ?: continue
                    val parsedDelta = extractStreamDelta(settings.providerType, chunkObj)
                    if (parsedDelta.deltaText.isNotEmpty()) {
                        accumulatedRaw.append(parsedDelta.deltaText)
                        val liveMessage = AiResponseParser.extractStreamingMensaje(accumulatedRaw.toString())
                        if (!liveMessage.isNullOrBlank() && liveMessage != lastShownMessage) {
                            lastShownMessage = liveMessage
                            onStreamTextUpdate(liveMessage)
                        }
                    }
                    if (parsedDelta.finishReason.isNotEmpty()) {
                        finishReason = parsedDelta.finishReason
                    }
                    if (parsedDelta.uncachedIn > 0 || parsedDelta.cachedIn > 0 || parsedDelta.output > 0) {
                        uncachedIn = parsedDelta.uncachedIn
                        cachedIn = parsedDelta.cachedIn
                        outputTokens = parsedDelta.output
                    }
                }
            }

            if (coroutineContext[Job]?.isActive == false) {
                throw kotlinx.coroutines.CancellationException("Streaming cancelled")
            }

            val rawText = accumulatedRaw.toString().trim()
            if (rawText.isBlank() ||
                !AiResponseParser.isCompleteValidJson(rawText) ||
                isTruncatedFinishReason(finishReason)
            ) {
                return StreamAttemptResult.FallbackToNormal
            }

            StreamAttemptResult.Completed(
                AiProviderCompletion(
                    rawText = rawText,
                    uncachedInputTokens = uncachedIn,
                    cachedInputTokens = cachedIn,
                    outputTokens = outputTokens,
                    finishReason = finishReason
                )
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            if (coroutineContext[Job]?.isActive == false) {
                throw kotlinx.coroutines.CancellationException("Streaming cancelled")
            }
            StreamAttemptResult.FallbackToNormal
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    private data class StreamChunkDelta(
        val deltaText: String = "",
        val finishReason: String = "",
        val uncachedIn: Int = 0,
        val cachedIn: Int = 0,
        val output: Int = 0
    )

    private fun extractStreamDelta(providerType: AiProviderType, root: JSONObject): StreamChunkDelta {
        return when (providerType) {
            AiProviderType.GEMINI -> {
                val candidates = root.optJSONArray("candidates")
                val first = candidates?.optJSONObject(0)
                val finishReason = if (first != null && !first.isNull("finishReason")) {
                    first.optString("finishReason", "")
                } else ""
                val parts = first?.optJSONObject("content")?.optJSONArray("parts")
                val text = buildString {
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val p = parts.optJSONObject(i) ?: continue
                            if (p.optBoolean("thought", false)) continue
                            val t = if (p.isNull("text")) "" else p.optString("text", "")
                            if (t.isNotEmpty()) append(t)
                        }
                    }
                }
                val usage = root.optJSONObject("usageMetadata")
                val totalPrompt = usage?.optInt("promptTokenCount", 0) ?: 0
                val cached = usage?.optInt("cachedContentTokenCount", 0) ?: 0
                val output = usage?.optInt("candidatesTokenCount", 0) ?: 0
                StreamChunkDelta(
                    deltaText = text,
                    finishReason = finishReason,
                    uncachedIn = (totalPrompt - cached).coerceAtLeast(0),
                    cachedIn = cached.coerceAtLeast(0),
                    output = output.coerceAtLeast(0)
                )
            }
            AiProviderType.DEEPSEEK, AiProviderType.CUSTOM -> {
                val choices = root.optJSONArray("choices")
                val first = choices?.optJSONObject(0)
                val finishReason = if (first != null && !first.isNull("finish_reason")) {
                    first.optString("finish_reason", "")
                } else ""
                val delta = first?.optJSONObject("delta")
                val text = if (delta != null && delta.has("content") && !delta.isNull("content")) {
                    delta.optString("content", "")
                } else ""
                val usage = root.optJSONObject("usage")
                val promptTokens = usage?.optInt("prompt_tokens", 0) ?: 0
                val cachedDetails = usage?.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0) ?: 0
                val deepSeekHit = usage?.optInt("prompt_cache_hit_tokens", 0) ?: 0
                val cached = maxOf(cachedDetails, deepSeekHit).coerceAtLeast(0)
                val deepSeekMiss = usage?.optInt("prompt_cache_miss_tokens", -1) ?: -1
                val uncached = if (deepSeekMiss >= 0) deepSeekMiss else (promptTokens - cached).coerceAtLeast(0)
                val completionTokens = usage?.optInt("completion_tokens", 0) ?: 0
                StreamChunkDelta(
                    deltaText = text,
                    finishReason = finishReason,
                    uncachedIn = uncached,
                    cachedIn = cached,
                    output = completionTokens.coerceAtLeast(0)
                )
            }
        }
    }

    private fun buildProviderPayload(
        settings: AiAssistantSettings,
        model: String,
        payload: AiPromptPayload,
        userPromptText: String,
        maxTokensLimit: Int,
        geminiDisableThinking: Boolean,
        stream: Boolean = false
    ): JSONObject = when (settings.providerType) {
        AiProviderType.GEMINI -> buildGeminiRequestBody(
            systemPrompt = payload.systemPrompt,
            turns = payload.turns.dropLast(1),
            userPrompt = userPromptText,
            temperature = 0.3,
            maxTokens = maxTokensLimit,
            extraRequestJson = settings.extraRequestJson,
            disableThinking = geminiDisableThinking
        )
        AiProviderType.DEEPSEEK, AiProviderType.CUSTOM -> buildOpenAiRequestBody(
            model = model,
            systemPrompt = payload.systemPrompt,
            turns = payload.turns.dropLast(1).map { it.isUser to it.content },
            userPrompt = userPromptText,
            temperature = 0.3,
            maxTokens = maxTokensLimit,
            extraRequestJson = settings.extraRequestJson,
            disableThinking = settings.providerType == AiProviderType.DEEPSEEK,
            stream = stream,
            includeStreamUsage = settings.providerType == AiProviderType.DEEPSEEK
        )
    }

    private sealed interface HttpPassOutcome {
        data class Parsed(val httpCode: Int, val completion: AiProviderCompletion) : HttpPassOutcome
        data class Failure(val failure: AiClientResult.Failure) : HttpPassOutcome
    }

    private sealed interface HttpCallOutcome {
        data class Success(val code: Int, val body: String) : HttpCallOutcome
        data class HttpError(val code: Int, val body: String) : HttpCallOutcome
        data class NetworkError(
            val message: String,
            val isTimeout: Boolean = false,
            val isOffline: Boolean = false,
            val detail: String = ""
        ) : HttpCallOutcome
    }

    private suspend fun executeHttpOnce(
        providerType: AiProviderType,
        endpointUrl: String,
        apiKey: String,
        jsonBody: JSONObject,
        onAwaitingResponse: (() -> Unit)? = null
    ): HttpCallOutcome {
        val validatedUrl = AiEndpointValidator.normalizeHttpsEndpoint(endpointUrl)
            ?: return HttpCallOutcome.NetworkError("URL no válida: solo se permite HTTPS.")

        val conn = (URL(validatedUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            instanceFollowRedirects = false
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
            when (providerType) {
                AiProviderType.GEMINI -> setRequestProperty("x-goog-api-key", apiKey)
                AiProviderType.DEEPSEEK, AiProviderType.CUSTOM ->
                    setRequestProperty("Authorization", "Bearer $apiKey")
            }
        }

        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion {
            runCatching { conn.disconnect() }
        }

        return try {
            val payloadBytes = jsonBody.toString().toByteArray(Charsets.UTF_8)
            conn.outputStream.use { out ->
                out.write(payloadBytes)
                out.flush()
            }
            onAwaitingResponse?.invoke()
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                HttpCallOutcome.Success(code, body)
            } else {
                HttpCallOutcome.HttpError(code, body)
            }
        } catch (_: kotlinx.coroutines.CancellationException) {
            throw kotlinx.coroutines.CancellationException("Request cancelled")
        } catch (e: SocketTimeoutException) {
            HttpCallOutcome.NetworkError(
                message = "Tiempo de espera agotado (30 s)",
                isTimeout = true,
                detail = "SocketTimeoutException: ${e.message.orEmpty()}"
            )
        } catch (e: UnknownHostException) {
            HttpCallOutcome.NetworkError(
                message = "Verifica tu conexión a internet",
                isOffline = true,
                detail = "UnknownHostException: ${e.message.orEmpty()}"
            )
        } catch (e: IOException) {
            if (coroutineContext[Job]?.isActive == false) {
                throw kotlinx.coroutines.CancellationException("Request cancelled during IO")
            }
            HttpCallOutcome.NetworkError(
                message = "Verifica tu conexión a internet",
                isOffline = true,
                detail = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            )
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    companion object {
        private const val TIMEOUT_MS = 30_000

        fun isTruncatedFinishReason(rawFinishReason: String): Boolean {
            val clean = rawFinishReason.trim().lowercase(Locale.ROOT)
            return clean == "length" || clean == "max_tokens" || clean == "max_output_tokens"
        }

        private fun mentionsThinkingConfigError(errorBody: String): Boolean {
            val lower = errorBody.lowercase(Locale.ROOT)
            return "thinking" in lower || "thinkingconfig" in lower || "thinking_budget" in lower
        }

        fun buildOpenAiRequestBody(
            model: String,
            systemPrompt: String,
            turns: List<Pair<Boolean, String>>,
            userPrompt: String,
            temperature: Double,
            maxTokens: Int,
            extraRequestJson: String,
            disableThinking: Boolean = false,
            stream: Boolean = false,
            includeStreamUsage: Boolean = false
        ): JSONObject {
            val messages = JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                turns.forEach { (isUser, content) ->
                    put(JSONObject().apply {
                        put("role", if (isUser) "user" else "assistant")
                        put("content", content)
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                })
            }

            return JSONObject().apply {
                put("model", model)
                put("messages", messages)
                if (disableThinking) {
                    put("thinking", JSONObject().put("type", "disabled"))
                }
                put("response_format", JSONObject().put("type", "json_object"))
                put("stream", stream)
                if (stream && includeStreamUsage) {
                    put("stream_options", JSONObject().put("include_usage", true))
                }
                put("temperature", temperature)
                put("max_tokens", maxTokens.coerceIn(1, 8192))
                mergeExtraJsonSafely(this, extraRequestJson, blockedKeys = setOf("stream", "stream_options", "messages", "model"))
            }
        }

        fun buildGeminiRequestBody(
            systemPrompt: String,
            turns: List<com.example.ai.AiConversationTurn>,
            userPrompt: String,
            temperature: Double,
            maxTokens: Int,
            extraRequestJson: String,
            disableThinking: Boolean = true
        ): JSONObject {
            val contents = JSONArray().apply {
                turns.forEach { t ->
                    put(JSONObject().apply {
                        put("role", if (t.isUser) "user" else "model")
                        put("parts", JSONArray().put(JSONObject().put("text", t.content)))
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                })
            }

            return JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                )
                put("contents", contents)
                put("generationConfig", JSONObject().apply {
                    put("responseMimeType", "application/json")
                    put("temperature", temperature)
                    put("maxOutputTokens", maxTokens.coerceIn(1, 8192))
                    if (disableThinking) {
                        put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                    }
                })
                mergeExtraJsonSafely(this, extraRequestJson, blockedKeys = setOf("contents", "systemInstruction"))
            }
        }

        private fun mergeExtraJsonSafely(
            target: JSONObject,
            rawExtra: String,
            blockedKeys: Set<String>
        ) {
            val trimmed = rawExtra.trim()
            if (trimmed.isEmpty()) return
            val extraObj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return
            val keys = extraObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k !in blockedKeys) {
                    target.put(k, extraObj.get(k))
                }
            }
        }

        fun parseProviderResponse(
            providerType: AiProviderType,
            rawResponseBody: String
        ): AiProviderCompletion? {
            val root = runCatching { JSONObject(rawResponseBody) }.getOrNull() ?: return null
            return when (providerType) {
                AiProviderType.GEMINI -> {
                    val candidates = root.optJSONArray("candidates") ?: return null
                    val first = candidates.optJSONObject(0) ?: return null
                    val finishReason = if (first.isNull("finishReason")) "" else first.optString("finishReason", "")
                    val content = first.optJSONObject("content") ?: return null
                    val parts = content.optJSONArray("parts") ?: return null
                    val text = buildString {
                        for (i in 0 until parts.length()) {
                            val partObj = parts.optJSONObject(i) ?: continue
                            if (partObj.optBoolean("thought", false)) continue
                            val partText = if (partObj.isNull("text")) "" else partObj.optString("text", "")
                            if (partText.isNotEmpty()) append(partText)
                        }
                    }
                    val usage = root.optJSONObject("usageMetadata")
                    val totalPrompt = usage?.optInt("promptTokenCount", 0) ?: 0
                    val cached = usage?.optInt("cachedContentTokenCount", 0) ?: 0
                    val output = usage?.optInt("candidatesTokenCount", 0) ?: 0
                    AiProviderCompletion(
                        rawText = text,
                        uncachedInputTokens = (totalPrompt - cached).coerceAtLeast(0),
                        cachedInputTokens = cached.coerceAtLeast(0),
                        outputTokens = output.coerceAtLeast(0),
                        finishReason = finishReason
                    )
                }
                AiProviderType.DEEPSEEK, AiProviderType.CUSTOM -> {
                    val choices = root.optJSONArray("choices") ?: return null
                    val first = choices.optJSONObject(0) ?: return null
                    val finishReason = if (first.isNull("finish_reason")) "" else first.optString("finish_reason", "")
                    val msg = first.optJSONObject("message") ?: return null
                    // Ignoramos reasoning_content por diseño y protegemos contra content == JSONObject.NULL
                    val text = if (!msg.has("content") || msg.isNull("content")) "" else msg.optString("content", "")
                    val usage = root.optJSONObject("usage")
                    val promptTokens = usage?.optInt("prompt_tokens", 0) ?: 0
                    val cachedDetails = usage?.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0) ?: 0
                    val deepSeekHit = usage?.optInt("prompt_cache_hit_tokens", 0) ?: 0
                    val cached = maxOf(cachedDetails, deepSeekHit).coerceAtLeast(0)
                    val deepSeekMiss = usage?.optInt("prompt_cache_miss_tokens", -1) ?: -1
                    val uncached = if (deepSeekMiss >= 0) {
                        deepSeekMiss
                    } else {
                        (promptTokens - cached).coerceAtLeast(0)
                    }
                    val completionTokens = usage?.optInt("completion_tokens", 0) ?: 0
                    AiProviderCompletion(
                        rawText = text,
                        uncachedInputTokens = uncached,
                        cachedInputTokens = cached,
                        outputTokens = completionTokens.coerceAtLeast(0),
                        finishReason = finishReason
                    )
                }
            }
        }

        data class ClassifiedHttpError(
            val kind: AiErrorKind,
            val title: String,
            val userMessage: String
        )

        fun classifyHttpError(
            code: Int,
            errorBody: String,
            providerType: AiProviderType
        ): ClassifiedHttpError {
            val lowerBody = errorBody.lowercase()
            return when (code) {
                401, 403 -> ClassifiedHttpError(
                    kind = AiErrorKind.INVALID_KEY,
                    title = "Clave de API inválida",
                    userMessage = "Revisa tu clave de API"
                )
                402 -> ClassifiedHttpError(
                    kind = AiErrorKind.NO_BALANCE,
                    title = "Saldo insuficiente",
                    userMessage = "Tu proveedor no tiene saldo"
                )
                429 -> ClassifiedHttpError(
                    kind = AiErrorKind.RATE_LIMIT,
                    title = "Límite de uso alcanzado",
                    userMessage = "Límite de uso alcanzado, intenta en unos 30 s"
                )
                400 -> when {
                    "balance" in lowerBody || "billing" in lowerBody || "credit" in lowerBody ->
                        ClassifiedHttpError(
                            kind = AiErrorKind.NO_BALANCE,
                            title = "Saldo insuficiente",
                            userMessage = "Tu proveedor no tiene saldo"
                        )
                    "api key" in lowerBody || "api_key" in lowerBody || "invalid" in lowerBody ->
                        ClassifiedHttpError(
                            kind = AiErrorKind.INVALID_KEY,
                            title = "Clave de API inválida",
                            userMessage = "Revisa tu clave de API"
                        )
                    else -> ClassifiedHttpError(
                        kind = AiErrorKind.GENERIC,
                        title = "Solicitud rechazada",
                        userMessage = "Revisa la configuración de ${providerType.displayName}"
                    )
                }
                404 -> ClassifiedHttpError(
                    kind = AiErrorKind.GENERIC,
                    title = "Modelo no encontrado",
                    userMessage = "Verifica el nombre del modelo en Ajustes"
                )
                in 500..599 -> ClassifiedHttpError(
                    kind = AiErrorKind.GENERIC,
                    title = "Servicio temporalmente ocupado",
                    userMessage = "${providerType.displayName} no respondió a tiempo; intenta de nuevo"
                )
                else -> ClassifiedHttpError(
                    kind = AiErrorKind.GENERIC,
                    title = "Error de conexión",
                    userMessage = "No se pudo completar con ${providerType.displayName} (HTTP $code)"
                )
            }
        }

        fun mapHttpErrorToSpanish(
            code: Int,
            errorBody: String,
            providerType: AiProviderType
        ): String = classifyHttpError(code, errorBody, providerType).userMessage
    }
}
