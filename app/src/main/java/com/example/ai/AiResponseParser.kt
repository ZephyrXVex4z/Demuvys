// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import com.example.model.AiAction
import com.example.model.AiAssistantParsedResponse
import com.example.model.AiExternalRecommendation
import com.example.model.AiInLibraryRecommendation
import com.example.model.AiPlaylistItemSpec
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Parser tolerante con org.json para las respuestas del asistente.
 * - Extrae el primer objeto JSON válido incluso si viene envuelto en fences ```json o texto alrededor.
 * - Si el JSON viene cortado/truncado, intenta recuperar el campo "mensaje" sin ejecutar acciones.
 * - Nunca devuelve JSON crudo ni fragmentos ```json al chat del usuario.
 * - Aplica lista blanca estricta de acciones (AiAction.WHITELISTED_TYPES) y límite de 100 elementos.
 */
object AiResponseParser {

    fun isCompleteValidJson(rawText: String): Boolean {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return false
        return extractFirstJsonObject(trimmed) != null
    }

    fun parse(rawText: String): AiAssistantParsedResponse {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return AiAssistantParsedResponse(
                mensaje = "El proveedor devolvió una respuesta vacía; intenta de nuevo.",
                accion = null,
                wasValidJson = false,
                parseError = true
            )
        }

        val jsonCandidate = extractFirstJsonObject(trimmed)
        if (jsonCandidate == null) {
            return recoverFromInvalidOrTruncated(trimmed)
        }

        val obj = runCatching { JSONObject(jsonCandidate) }.getOrNull()
            ?: return recoverFromInvalidOrTruncated(trimmed)

        val rawMessage = when {
            obj.has("mensaje") && !obj.isNull("mensaje") -> obj.optString("mensaje", "")
            obj.has("message") && !obj.isNull("message") -> obj.optString("message", "")
            else -> ""
        }.trim()

        var rejectedReason: String? = null
        val actionObj = obj.optJSONObject("accion") ?: obj.optJSONObject("action")
        val action: AiAction? = if (actionObj != null) {
            val (parsedAction, reason) = parseWhitelistedAction(actionObj)
            rejectedReason = reason
            parsedAction
        } else {
            null
        }

        val recsObj = obj.optJSONObject("recomendaciones") ?: obj.optJSONObject("recommendations")
        val inLibrary = parseInLibraryRecs(recsObj?.optJSONArray("en_biblioteca"))
        val externals = parseExternalRecs(recsObj?.optJSONArray("externos"))

        val finalMessage = rawMessage.ifBlank {
            when {
                rejectedReason != null -> rejectedReason
                inLibrary.isNotEmpty() || externals.isNotEmpty() -> "Aquí tienes algunas recomendaciones:"
                action != null -> "Listo."
                else -> "Respuesta recibida."
            }
        }

        return AiAssistantParsedResponse(
            mensaje = finalMessage,
            accion = action,
            enBiblioteca = inLibrary,
            externos = externals,
            wasValidJson = true,
            rejectedActionReason = rejectedReason
        )
    }

    private fun recoverFromInvalidOrTruncated(trimmed: String): AiAssistantParsedResponse {
        val recoveredMessage = extractPartialJsonStringField(trimmed, "mensaje")
            ?: extractPartialJsonStringField(trimmed, "message")
        if (!recoveredMessage.isNullOrBlank()) {
            return AiAssistantParsedResponse(
                mensaje = recoveredMessage,
                accion = null,
                wasValidJson = false,
                recoveredFromTruncation = true,
                parseError = false
            )
        }

        if (looksLikeJsonFragment(trimmed)) {
            return AiAssistantParsedResponse(
                mensaje = "La respuesta llegó con formato incompleto; intenta de nuevo.",
                accion = null,
                wasValidJson = false,
                recoveredFromTruncation = false,
                parseError = true
            )
        }

        return AiAssistantParsedResponse(
            mensaje = trimmed,
            accion = null,
            wasValidJson = false,
            recoveredFromTruncation = false,
            parseError = false
        )
    }

    private fun looksLikeJsonFragment(text: String): Boolean {
        val t = text.trimStart()
        if (t.startsWith("{") || t.startsWith("[") || t.startsWith("```")) return true
        val lower = t.lowercase(Locale.ROOT)
        if (lower.contains("```json") || lower.contains("\"accion\"") || lower.contains("\"action\"") ||
            lower.contains("\"mensaje\"") || lower.contains("\"message\"") || lower.contains("\"recomendaciones\"")
        ) {
            return true
        }
        return t.contains('{') && t.contains("\":")
    }

    /**
     * Extractor incremental tolerante del campo `"mensaje"` (o `"message"`) sobre JSON parcial o completo
     * durante respuestas en streaming. Ignora claves anidadas y decodifica secuencias de escape.
     * Devuelve `null` si todavía no empieza el campo `"mensaje"` o si el buffer no parece JSON.
     */
    fun extractStreamingMensaje(rawPartialJson: String): String? {
        if (rawPartialJson.isBlank()) return null
        val startBrace = rawPartialJson.indexOf('{')
        if (startBrace < 0) return null

        var i = startBrace
        var depth = 0
        var inString = false
        var escaped = false
        var currentStringStart = -1
        var expectingValueForMensaje = false

        while (i < rawPartialJson.length) {
            val ch = rawPartialJson[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    val decoded = decodeJsonStringSlice(rawPartialJson, currentStringStart, i)
                    inString = false
                    if (depth == 1) {
                        if (expectingValueForMensaje) {
                            return decoded
                        }
                        if (decoded == "mensaje" || decoded == "message") {
                            var j = i + 1
                            while (j < rawPartialJson.length && rawPartialJson[j].isWhitespace()) j++
                            if (j < rawPartialJson.length && rawPartialJson[j] == ':') {
                                j++
                                while (j < rawPartialJson.length && rawPartialJson[j].isWhitespace()) j++
                                if (j < rawPartialJson.length && rawPartialJson[j] == '"') {
                                    // Leemos el valor parcial o completo desde j + 1
                                    return decodePartialJsonString(rawPartialJson, j + 1)
                                }
                                expectingValueForMensaje = true
                            }
                        }
                    }
                }
            } else {
                when (ch) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth <= 0) break
                    }
                    '"' -> {
                        inString = true
                        currentStringStart = i + 1
                        if (expectingValueForMensaje && depth == 1) {
                            return decodePartialJsonString(rawPartialJson, currentStringStart)
                        }
                    }
                    ',', ':' -> {
                        if (ch == ',') expectingValueForMensaje = false
                    }
                }
            }
            i++
        }
        return null
    }

    private fun decodeJsonStringSlice(raw: String, start: Int, endExclusive: Int): String {
        val sb = StringBuilder(endExclusive - start)
        var i = start
        while (i < endExclusive) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < endExclusive) {
                val next = raw[i + 1]
                when (next) {
                    '"', '\\', '/' -> {
                        sb.append(next); i += 2
                    }
                    'n' -> {
                        sb.append('\n'); i += 2
                    }
                    'r' -> i += 2
                    't' -> {
                        sb.append('\t'); i += 2
                    }
                    'b', 'f' -> i += 2
                    'u' -> {
                        if (i + 5 < endExclusive) {
                            val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                            } else {
                                sb.append(ch)
                                i++
                            }
                        } else {
                            break
                        }
                    }
                    else -> {
                        sb.append(next); i += 2
                    }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun decodePartialJsonString(raw: String, startIndex: Int): String? {
        var i = startIndex
        val out = StringBuilder()
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '"') {
                return out.toString()
            }
            if (ch == '\\') {
                if (i + 1 >= raw.length) break
                val next = raw[i + 1]
                when (next) {
                    '"', '\\', '/' -> {
                        out.append(next)
                        i += 2
                    }
                    'n' -> {
                        out.append('\n')
                        i += 2
                    }
                    'r' -> i += 2
                    't' -> {
                        out.append('\t')
                        i += 2
                    }
                    'b', 'f' -> i += 2
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                out.append(code.toChar())
                                i += 6
                            } else {
                                break
                            }
                        } else {
                            break
                        }
                    }
                    else -> {
                        out.append(next)
                        i += 2
                    }
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString().takeIf { it.isNotEmpty() }
    }

    /**
     * Extrae de forma tolerante el valor string de `"field": "..."` aunque la respuesta esté truncada antes de cerrar comillas.
     */
    internal fun extractPartialJsonStringField(raw: String, fieldName: String): String? {
        if (fieldName == "mensaje" || fieldName == "message") {
            val direct = extractStreamingMensaje(raw)?.trim()
            if (!direct.isNullOrEmpty()) return direct
        }
        val keyPattern = Regex("\"${Regex.escape(fieldName)}\"\\s*:\\s*\"")
        val match = keyPattern.find(raw) ?: return null
        val decoded = decodePartialJsonString(raw, match.range.last + 1)?.trim()
        return decoded?.takeIf { it.isNotEmpty() }
    }

    private fun parseWhitelistedAction(obj: JSONObject): Pair<AiAction?, String?> {
        val rawType = (optNonNullString(obj, "tipo").ifBlank { optNonNullString(obj, "type") })
            .trim()
            .lowercase(Locale.ROOT)
        if (rawType.isBlank() || rawType == "null" || rawType == "none") {
            return null to null
        }
        if (rawType !in AiAction.WHITELISTED_TYPES) {
            return null to "Acción rechazada por seguridad (fuera de lista blanca): $rawType"
        }

        val action: AiAction? = when (rawType) {
            AiAction.TYPE_PLAY_ALBUM -> AiAction.PlayAlbum(
                albumId = optNonNullString(obj, "album_id").takeIf { it.isNotBlank() },
                album = optNonNullString(obj, "album").trim(),
                artist = optNonNullString(obj, "artista").ifBlank { optNonNullString(obj, "artist") }.trim()
            )
            AiAction.TYPE_PLAY_ARTIST -> {
                val modo = optNonNullString(obj, "modo").ifBlank { optNonNullString(obj, "mode") }
                    .trim()
                    .lowercase(Locale.ROOT)
                AiAction.PlayArtist(
                    artistId = optNonNullString(obj, "artist_id").ifBlank { optNonNullString(obj, "artista_id") }
                        .takeIf { it.isNotBlank() },
                    artist = optNonNullString(obj, "artista").ifBlank { optNonNullString(obj, "artist") }.trim(),
                    shuffleMode = modo == "aleatorio" || modo == "shuffle" || obj.optBoolean("aleatorio", false)
                )
            }
            AiAction.TYPE_PLAY_SONG -> AiAction.PlaySong(
                songId = parseOptionalSongId(obj.opt("id") ?: obj.opt("song_id")),
                title = optNonNullString(obj, "titulo").ifBlank { optNonNullString(obj, "title") }.trim(),
                artist = optNonNullString(obj, "artista").ifBlank { optNonNullString(obj, "artist") }.trim()
            )
            AiAction.TYPE_CREATE_QUEUE -> AiAction.CreateQueue(
                name = optNonNullString(obj, "nombre").ifBlank { optNonNullString(obj, "name") }.trim(),
                items = parseItemsArray(obj.optJSONArray("items")),
                replace = obj.optBoolean("reemplazar", true)
            )
            AiAction.TYPE_ADD_TO_QUEUE -> AiAction.AddToQueue(
                items = parseItemsArray(obj.optJSONArray("items"))
            )
            AiAction.TYPE_PLAY_NEXT -> AiAction.PlayNext(
                items = parseItemsArray(obj.optJSONArray("items"))
            )
            AiAction.TYPE_TOGGLE_SHUFFLE -> {
                val rawVal = if (obj.has("valor") && !obj.isNull("valor")) {
                    obj.optBoolean("valor")
                } else if (obj.has("value") && !obj.isNull("value")) {
                    obj.optBoolean("value")
                } else {
                    null
                }
                AiAction.ToggleShuffle(value = rawVal)
            }
            AiAction.TYPE_PAUSE -> AiAction.Pause
            AiAction.TYPE_RESUME -> AiAction.Resume
            AiAction.TYPE_NEXT -> AiAction.Next
            AiAction.TYPE_PREVIOUS -> AiAction.Previous
            AiAction.TYPE_CREATE_PLAYLIST -> AiAction.CreatePlaylist(
                name = optNonNullString(obj, "nombre").ifBlank { optNonNullString(obj, "name") }.trim(),
                items = parseItemsArray(obj.optJSONArray("items"))
            )
            else -> null
        }
        return action to null
    }

    private fun parseItemsArray(arr: JSONArray?): List<AiPlaylistItemSpec> {
        if (arr == null) return emptyList()
        val limit = minOf(arr.length(), AiAction.MAX_ACTION_ITEMS)
        val out = ArrayList<AiPlaylistItemSpec>(limit)
        for (i in 0 until limit) {
            val raw = arr.opt(i) ?: continue
            when (raw) {
                is Number -> {
                    val id = raw.toLong()
                    if (id > 0L) out += AiPlaylistItemSpec(songId = id)
                }
                is String -> {
                    val clean = raw.trim()
                    if (clean.isNotEmpty()) {
                        val numericId = clean.toLongOrNull()
                        if (numericId != null && numericId > 0L) {
                            out += AiPlaylistItemSpec(songId = numericId)
                        } else {
                            out += AiPlaylistItemSpec(title = clean)
                        }
                    }
                }
                is JSONObject -> {
                    val id = parseOptionalSongId(raw.opt("id") ?: raw.opt("song_id"))
                    val title = optNonNullString(raw, "titulo").ifBlank { optNonNullString(raw, "title") }.trim()
                    val artist = optNonNullString(raw, "artista").ifBlank { optNonNullString(raw, "artist") }.trim()
                    val album = optNonNullString(raw, "album").trim()
                    if (id != null || title.isNotEmpty() || album.isNotEmpty()) {
                        out += AiPlaylistItemSpec(
                            songId = id,
                            title = title,
                            artist = artist,
                            album = album
                        )
                    }
                }
            }
        }
        return out
    }

    private fun parseInLibraryRecs(arr: JSONArray?): List<AiInLibraryRecommendation> {
        if (arr == null) return emptyList()
        val limit = minOf(arr.length(), 25)
        return buildList(limit) {
            for (i in 0 until limit) {
                val obj = arr.optJSONObject(i) ?: continue
                val titulo = optNonNullString(obj, "titulo").ifBlank { optNonNullString(obj, "title") }.trim()
                val artista = optNonNullString(obj, "artista").ifBlank { optNonNullString(obj, "artist") }.trim()
                val album = optNonNullString(obj, "album").trim()
                val id = if (obj.isNull("id")) "" else obj.opt("id")?.toString()?.trim()?.takeIf { it != "null" }.orEmpty()
                if (titulo.isNotEmpty() || album.isNotEmpty() || artista.isNotEmpty()) {
                    add(AiInLibraryRecommendation(titulo = titulo, artista = artista, album = album, id = id))
                }
            }
        }
    }

    private fun parseExternalRecs(arr: JSONArray?): List<AiExternalRecommendation> {
        if (arr == null) return emptyList()
        val limit = minOf(arr.length(), 20)
        return buildList(limit) {
            for (i in 0 until limit) {
                val obj = arr.optJSONObject(i) ?: continue
                val artista = optNonNullString(obj, "artista").ifBlank { optNonNullString(obj, "artist") }.trim()
                val motivo = optNonNullString(obj, "motivo").ifBlank { optNonNullString(obj, "reason") }.trim()
                if (artista.isNotEmpty()) {
                    add(AiExternalRecommendation(artista = artista, motivo = motivo))
                }
            }
        }
    }

    private fun optNonNullString(obj: JSONObject, key: String): String =
        if (!obj.has(key) || obj.isNull(key)) "" else obj.optString(key, "")

    private fun parseOptionalSongId(raw: Any?): Long? = when (raw) {
        is Number -> raw.toLong().takeIf { it > 0L }
        is String -> raw.trim().toLongOrNull()?.takeIf { it > 0L }
        else -> null
    }

    internal fun extractFirstJsonObject(text: String): String? {
        var idx = text.indexOf('{')
        while (idx >= 0) {
            var depth = 0
            var inString = false
            var escaped = false
            for (i in idx until text.length) {
                val ch = text[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                val candidate = text.substring(idx, i + 1)
                                if (runCatching { JSONObject(candidate) }.isSuccess) {
                                    return candidate
                                }
                                break
                            }
                        }
                    }
                }
            }
            idx = text.indexOf('{', idx + 1)
        }
        return null
    }
}
