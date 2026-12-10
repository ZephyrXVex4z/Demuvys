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
 * - Aplica lista blanca estricta de acciones (AiAction.WHITELISTED_TYPES) y límite de 100 elementos.
 * - Si no hay JSON válido, devuelve texto plano como mensaje sin ejecutar ninguna acción.
 */
object AiResponseParser {

    fun parse(rawText: String): AiAssistantParsedResponse {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return AiAssistantParsedResponse(
                mensaje = "El proveedor devolvió una respuesta vacía.",
                accion = null,
                wasValidJson = false
            )
        }

        val jsonCandidate = extractFirstJsonObject(trimmed)
        if (jsonCandidate == null) {
            return AiAssistantParsedResponse(
                mensaje = trimmed,
                accion = null,
                wasValidJson = false
            )
        }

        val obj = runCatching { JSONObject(jsonCandidate) }.getOrNull()
            ?: return AiAssistantParsedResponse(
                mensaje = trimmed,
                accion = null,
                wasValidJson = false
            )

        val message = obj.optString("mensaje")
            .takeIf { it.isNotBlank() }
            ?: obj.optString("message").takeIf { it.isNotBlank() }
            ?: ""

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

        val finalMessage = message.ifBlank {
            when {
                rejectedReason != null -> rejectedReason
                inLibrary.isNotEmpty() || externals.isNotEmpty() -> "Aquí tienes algunas recomendaciones:"
                action != null -> "Listo."
                else -> trimmed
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

    private fun parseWhitelistedAction(obj: JSONObject): Pair<AiAction?, String?> {
        val rawType = (obj.optString("tipo").ifBlank { obj.optString("type") })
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
                albumId = obj.optString("album_id").takeIf { it.isNotBlank() },
                album = obj.optString("album").trim(),
                artist = obj.optString("artista").ifBlank { obj.optString("artist") }.trim()
            )
            AiAction.TYPE_PLAY_ARTIST -> {
                val modo = obj.optString("modo").ifBlank { obj.optString("mode") }.trim().lowercase(Locale.ROOT)
                AiAction.PlayArtist(
                    artistId = obj.optString("artist_id").ifBlank { obj.optString("artista_id") }.takeIf { it.isNotBlank() },
                    artist = obj.optString("artista").ifBlank { obj.optString("artist") }.trim(),
                    shuffleMode = modo == "aleatorio" || modo == "shuffle" || obj.optBoolean("aleatorio", false)
                )
            }
            AiAction.TYPE_PLAY_SONG -> AiAction.PlaySong(
                songId = parseOptionalSongId(obj.opt("id") ?: obj.opt("song_id")),
                title = obj.optString("titulo").ifBlank { obj.optString("title") }.trim(),
                artist = obj.optString("artista").ifBlank { obj.optString("artist") }.trim()
            )
            AiAction.TYPE_CREATE_QUEUE -> AiAction.CreateQueue(
                name = obj.optString("nombre").ifBlank { obj.optString("name") }.trim(),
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
                name = obj.optString("nombre").ifBlank { obj.optString("name") }.trim(),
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
                    val title = raw.optString("titulo").ifBlank { raw.optString("title") }.trim()
                    val artist = raw.optString("artista").ifBlank { raw.optString("artist") }.trim()
                    val album = raw.optString("album").trim()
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
                val titulo = obj.optString("titulo").ifBlank { obj.optString("title") }.trim()
                val artista = obj.optString("artista").ifBlank { obj.optString("artist") }.trim()
                val album = obj.optString("album").trim()
                val id = obj.opt("id")?.toString()?.trim()?.takeIf { it != "null" }.orEmpty()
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
                val artista = obj.optString("artista").ifBlank { obj.optString("artist") }.trim()
                val motivo = obj.optString("motivo").ifBlank { obj.optString("reason") }.trim()
                if (artista.isNotEmpty()) {
                    add(AiExternalRecommendation(artista = artista, motivo = motivo))
                }
            }
        }
    }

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
