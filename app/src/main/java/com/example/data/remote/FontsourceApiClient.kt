package com.example.data.remote

import com.example.data.fonts.FontFileParser
import com.example.model.FontCatalogSort
import com.example.model.FontsourceCatalogEntry
import com.example.model.FontsourceDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class FontsourceHttpResponse(
    val code: Int,
    val bodyBytes: ByteArray = ByteArray(0),
    val errorMessage: String = ""
) {
    val isSuccessful: Boolean get() = code in 200..299
    fun bodyText(): String = String(bodyBytes, Charsets.UTF_8)
}

fun interface FontsourceHttpTransport {
    fun fetch(url: String): FontsourceHttpResponse
}

data class FontsourceCatalogSnapshot(
    val entries: List<FontsourceCatalogEntry>,
    val fetchedAtEpochMs: Long,
    val fromCache: Boolean
)

/**
 * Cliente HTTP ligero basado en HttpURLConnection para el catálogo público de Fontsource y CDN jsDelivr.
 * Respeta estrictamente el opt-in del usuario (`allowNetwork`) y solo descarga archivos TTF válidos.
 */
class FontsourceApiClient(
    private val cacheFile: File,
    private val transport: FontsourceHttpTransport = defaultHttpTransport()
) {
    fun readCachedCatalog(): FontsourceCatalogSnapshot? {
        if (!cacheFile.exists() || !cacheFile.isFile) return null
        return runCatching {
            val raw = cacheFile.readText(Charsets.UTF_8).trim()
            if (raw.isEmpty()) return null
            if (raw.startsWith("{")) {
                val obj = JSONObject(raw)
                val ts = obj.optLong("fetchedAtEpochMs", cacheFile.lastModified())
                val arr = obj.optJSONArray("fonts") ?: JSONArray()
                FontsourceCatalogSnapshot(
                    entries = parseCatalogArray(arr),
                    fetchedAtEpochMs = ts,
                    fromCache = true
                )
            } else {
                val arr = JSONArray(raw)
                FontsourceCatalogSnapshot(
                    entries = parseCatalogArray(arr),
                    fetchedAtEpochMs = cacheFile.lastModified(),
                    fromCache = true
                )
            }
        }.getOrNull()
    }

    suspend fun fetchCatalog(
        forceRefresh: Boolean,
        allowNetwork: Boolean
    ): Result<FontsourceCatalogSnapshot> = withContext(Dispatchers.IO) {
        val cached = readCachedCatalog()
        if (!forceRefresh && cached != null && cached.entries.isNotEmpty()) {
            return@withContext Result.success(cached)
        }
        if (!allowNetwork) {
            return@withContext if (cached != null) {
                Result.success(cached)
            } else {
                Result.failure(
                    IllegalStateException("Activa \"Buscar en internet (Fontsource)\" para consultar el catálogo online.")
                )
            }
        }

        val response = executeWithRetries(FONTSOURCE_LIST_URL)
        response.fold(
            onSuccess = { http ->
                runCatching {
                    val arr = JSONArray(http.bodyText())
                    val entries = parseCatalogArray(arr)
                    val now = System.currentTimeMillis()
                    cacheFile.parentFile?.mkdirs()
                    val wrapped = JSONObject().apply {
                        put("fetchedAtEpochMs", now)
                        put("fonts", arr)
                    }
                    cacheFile.writeText(wrapped.toString(), Charsets.UTF_8)
                    FontsourceCatalogSnapshot(
                        entries = entries,
                        fetchedAtEpochMs = now,
                        fromCache = false
                    )
                }.recoverCatching { err ->
                    cached ?: throw IllegalStateException("Catálogo remoto inválido: ${err.message}")
                }
            },
            onFailure = { err ->
                if (cached != null) Result.success(cached) else Result.failure(err)
            }
        )
    }

    suspend fun fetchFontDetail(
        fontId: String,
        allowNetwork: Boolean
    ): Result<FontsourceDetail> = withContext(Dispatchers.IO) {
        if (!allowNetwork) {
            return@withContext Result.failure(
                IllegalStateException("La búsqueda en internet está desactivada.")
            )
        }
        val cleanId = fontId.trim().lowercase()
        val url = "$FONTSOURCE_DETAIL_BASE_URL/$cleanId"
        executeWithRetries(url).mapCatching { http ->
            val obj = JSONObject(http.bodyText())
            parseFontDetailObject(cleanId, obj)
        }
    }

    suspend fun downloadTtfFile(
        fontId: String,
        subset: String,
        weight: Int,
        style: String,
        isVariable: Boolean,
        destFile: File,
        allowNetwork: Boolean
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!allowNetwork) {
            return@withContext Result.failure(
                IllegalStateException("Activa \"Buscar en internet (Fontsource)\" antes de descargar fuentes.")
            )
        }
        val candidates = buildDownloadCandidateUrls(
            fontId = fontId,
            subset = subset,
            weight = weight,
            style = style,
            isVariable = isVariable
        )
        var lastError: Throwable? = null
        for (url in candidates) {
            val res = executeWithRetries(url)
            val http = res.getOrNull()
            if (http != null && http.isSuccessful) {
                val bytes = http.bodyBytes
                if (bytes.size.toLong() in 64L..FontFileParser.MAX_FONT_FILE_BYTES &&
                    FontFileParser.hasValidFontSignature(bytes)
                ) {
                    destFile.parentFile?.mkdirs()
                    val tmp = File(destFile.parentFile, "${destFile.name}.tmp")
                    tmp.writeBytes(bytes)
                    if (destFile.exists()) destFile.delete()
                    if (!tmp.renameTo(destFile)) {
                        tmp.copyTo(destFile, overwrite = true)
                        tmp.delete()
                    }
                    return@withContext Result.success(destFile)
                } else {
                    lastError = IllegalStateException("El servidor devolvió un archivo que no es TTF válido ($url).")
                }
            } else {
                lastError = res.exceptionOrNull()
            }
        }
        Result.failure(
            lastError ?: IllegalStateException("No se encontró un archivo TTF descargable para '$fontId'.")
        )
    }

    private suspend fun executeWithRetries(url: String): Result<FontsourceHttpResponse> {
        var attempt = 0
        var lastException: Throwable? = null
        while (attempt <= MAX_RETRIES) {
            val attemptResult = runCatching { transport.fetch(url) }
            if (attemptResult.isSuccess) {
                val res = attemptResult.getOrThrow()
                if (res.isSuccessful) {
                    return Result.success(res)
                }
                val message = when (res.code) {
                    404 -> "Recurso no disponible en Fontsource/jsDelivr (HTTP 404)."
                    429 -> "Límite temporal de peticiones alcanzado (HTTP 429)."
                    in 500..599 -> "Servidor de fuentes temporalmente no disponible (HTTP ${res.code})."
                    else -> res.errorMessage.ifBlank { "Error de red HTTP ${res.code}." }
                }
                lastException = IllegalStateException(message)
                if (res.code != 429 && res.code !in 500..599) {
                    return Result.failure(lastException)
                }
            } else {
                lastException = attemptResult.exceptionOrNull() ?: IOException("Error de conexión.")
            }
            attempt++
            if (attempt <= MAX_RETRIES) {
                delay(280L * attempt)
            }
        }
        return Result.failure(lastException ?: IOException("No se pudo conectar con Fontsource."))
    }

    companion object {
        const val FONTSOURCE_LIST_URL = "https://api.fontsource.org/v1/fonts"
        const val FONTSOURCE_DETAIL_BASE_URL = "https://api.fontsource.org/v1/fonts"
        const val JSDELIVR_CDN_BASE = "https://cdn.jsdelivr.net/fontsource/fonts"
        private const val MAX_RETRIES = 2

        fun defaultHttpTransport(): FontsourceHttpTransport = FontsourceHttpTransport { url ->
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "Demuvys/${com.example.BuildConfig.VERSION_NAME} (https://musicfile.site/Demuvys/)")
                setRequestProperty("Accept", "application/json, font/ttf, application/octet-stream, */*")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val bytes = if (stream != null) {
                    stream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > FontFileParser.MAX_FONT_FILE_BYTES) {
                                throw IOException("La descarga superó el límite de 25 MB.")
                            }
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    }
                } else {
                    ByteArray(0)
                }
                FontsourceHttpResponse(
                    code = code,
                    bodyBytes = bytes,
                    errorMessage = conn.responseMessage.orEmpty()
                )
            } finally {
                conn.disconnect()
            }
        }

        fun buildDownloadCandidateUrls(
            fontId: String,
            subset: String,
            weight: Int,
            style: String,
            isVariable: Boolean
        ): List<String> {
            val cleanId = fontId.trim().lowercase()
            val cleanSubset = subset.trim().lowercase().ifBlank { "latin" }
            val cleanStyle = if (style.equals("italic", ignoreCase = true)) "italic" else "normal"
            val w = weight.coerceIn(100, 900)
            val urls = LinkedHashSet<String>()
            if (isVariable) {
                urls += "$JSDELIVR_CDN_BASE/$cleanId:vf@latest/$cleanSubset-wght-$cleanStyle.ttf"
                urls += "$JSDELIVR_CDN_BASE/$cleanId:vf@latest/$cleanSubset-wght-normal.ttf"
                urls += "$JSDELIVR_CDN_BASE/$cleanId:vf@latest/latin-wght-normal.ttf"
            }
            urls += "$JSDELIVR_CDN_BASE/$cleanId@latest/$cleanSubset-$w-$cleanStyle.ttf"
            urls += "$JSDELIVR_CDN_BASE/$cleanId@latest/$cleanSubset-$w-normal.ttf"
            urls += "$JSDELIVR_CDN_BASE/$cleanId@latest/latin-$w-normal.ttf"
            urls += "$JSDELIVR_CDN_BASE/$cleanId@latest/latin-400-normal.ttf"
            return urls.toList()
        }

        fun filterCatalog(
            entries: List<FontsourceCatalogEntry>,
            query: String,
            category: String? = null,
            subset: String? = null,
            variableOnly: Boolean = false,
            sort: FontCatalogSort = FontCatalogSort.ALPHABETICAL
        ): List<FontsourceCatalogEntry> {
            val cleanQuery = query.trim().lowercase()
            val cleanCategory = category?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "todas" }
            val cleanSubset = subset?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "todos" }
            val filtered = entries.filter { item ->
                val matchesQuery = cleanQuery.isEmpty() ||
                    item.family.lowercase().contains(cleanQuery) ||
                    item.id.lowercase().contains(cleanQuery) ||
                    item.category.lowercase().contains(cleanQuery)
                val matchesCategory = cleanCategory == null || item.category.lowercase() == cleanCategory
                val matchesSubset = cleanSubset == null || item.subsets.any { it.equals(cleanSubset, ignoreCase = true) }
                val matchesVar = !variableOnly || item.isVariable
                matchesQuery && matchesCategory && matchesSubset && matchesVar
            }
            return when (sort) {
                FontCatalogSort.ALPHABETICAL -> filtered.sortedBy { it.family.lowercase() }
                FontCatalogSort.RECENT -> filtered.sortedWith(
                    compareByDescending<FontsourceCatalogEntry> { it.lastModified }
                        .thenBy { it.family.lowercase() }
                )
            }
        }

        fun parseCatalogArray(arr: JSONArray): List<FontsourceCatalogEntry> {
            val result = ArrayList<FontsourceCatalogEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val family = obj.optString("family").trim()
                if (id.isEmpty() || family.isEmpty()) continue
                val category = obj.optString("category", "sans-serif").ifBlank { "sans-serif" }
                val subsets = parseStringArray(obj.optJSONArray("subsets")).ifEmpty { listOf("latin") }
                val weights = parseIntArray(obj.optJSONArray("weights")).ifEmpty { listOf(400) }.sorted()
                val styles = parseStringArray(obj.optJSONArray("styles")).ifEmpty { listOf("normal") }
                val isVariable = obj.optBoolean("variable", false) || obj.optJSONObject("variable") != null
                val license = obj.optString("license", "OFL-1.1").ifBlank { "OFL-1.1" }
                val lastModified = obj.optString("lastModified", "")
                result += FontsourceCatalogEntry(
                    id = id,
                    family = family,
                    category = category,
                    subsets = subsets,
                    weights = weights,
                    styles = styles,
                    isVariable = isVariable,
                    lastModified = lastModified,
                    license = license
                )
            }
            return result
        }

        fun parseFontDetailObject(fallbackId: String, obj: JSONObject): FontsourceDetail {
            val id = obj.optString("id", fallbackId).ifBlank { fallbackId }
            val family = obj.optString("family", id).ifBlank { id }
            val category = obj.optString("category", "sans-serif").ifBlank { "sans-serif" }
            val subsets = parseStringArray(obj.optJSONArray("subsets")).ifEmpty { listOf("latin") }
            val weights = parseIntArray(obj.optJSONArray("weights")).ifEmpty { listOf(400) }.sorted()
            val styles = parseStringArray(obj.optJSONArray("styles")).ifEmpty { listOf("normal") }
            val isVariable = obj.optBoolean("variable", false) || obj.optJSONObject("variable") != null
            val licenseObj = obj.optJSONObject("license")
            val licenseName = when {
                licenseObj != null -> licenseObj.optString("type", "OFL-1.1").ifBlank { "OFL-1.1" }
                else -> obj.optString("license", "OFL-1.1").ifBlank { "OFL-1.1" }
            }
            val licenseUrl = licenseObj?.optString("url", "")?.ifBlank {
                if (licenseName.contains("Apache", ignoreCase = true)) {
                    "https://www.apache.org/licenses/LICENSE-2.0"
                } else {
                    "https://openfontlicense.org/"
                }
            } ?: "https://openfontlicense.org/"

            return FontsourceDetail(
                id = id,
                family = family,
                category = category,
                subsets = subsets,
                weights = weights,
                styles = styles,
                isVariable = isVariable,
                licenseName = licenseName,
                licenseUrl = licenseUrl,
                lastModified = obj.optString("lastModified", "")
            )
        }

        private fun parseStringArray(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
        }

        private fun parseIntArray(arr: JSONArray?): List<Int> {
            if (arr == null) return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optInt(i, -1)
                    if (v in 100..900) add(v)
                }
            }.distinct()
        }
    }
}
