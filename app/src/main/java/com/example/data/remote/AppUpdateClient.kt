// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.data.remote

import com.example.model.AppUpdateManifest
import com.example.model.AppUpdateValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

sealed interface AppUpdateFetchResult {
    data class Success(val manifest: AppUpdateManifest) : AppUpdateFetchResult
    data class InvalidManifest(val reason: String) : AppUpdateFetchResult
    data class NetworkError(val reason: String) : AppUpdateFetchResult
}

/**
 * Cliente HTTPS mínimo sin cookies, identificadores ni analíticas para consultar
 * `version.json` y descargar/verificar APKs firmados por SHA-256 + tamaño exacto.
 */
class AppUpdateClient(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val jsonFetcher: (suspend (requestUrl: String) -> String)? = null
) {

    suspend fun fetchVersionManifest(versionJsonUrl: String): AppUpdateFetchResult = withContext(Dispatchers.IO) {
        val safeBaseUrl = AppUpdateValidator.normalizeHttpsUrl(versionJsonUrl)
            ?: return@withContext AppUpdateFetchResult.InvalidManifest("La URL de versión debe usar HTTPS válido.")
        val requestUrl = AppUpdateValidator.appendCacheBusterTimestamp(safeBaseUrl, clockMs())
            ?: return@withContext AppUpdateFetchResult.InvalidManifest("No se pudo construir la URL de consulta.")

        val rawJson = try {
            if (jsonFetcher != null) {
                jsonFetcher.invoke(requestUrl)
            } else {
                performMinimalHttpsGet(requestUrl)
            }
        } catch (t: Throwable) {
            return@withContext AppUpdateFetchResult.NetworkError(t.message ?: "Error de red al consultar actualizaciones.")
        }

        val parsed = AppUpdateValidator.parseAndValidateManifest(
            rawJson = rawJson,
            referenceVersionJsonUrl = safeBaseUrl
        )
        if (parsed == null) {
            AppUpdateFetchResult.InvalidManifest("Manifiesto inválido o dominio de descarga distinto al de version.json.")
        } else {
            AppUpdateFetchResult.Success(parsed)
        }
    }

    /**
     * Descarga el APK por HTTPS verificando que el host coincida con `versionJsonUrl`,
     * sin redirects a otros dominios ni HTTP, y valida `sizeBytes` + `sha256` antes de entregarlo.
     * Si la verificación falla o se cancela, borra cualquier archivo temporal de inmediato.
     */
    suspend fun downloadAndVerifyApk(
        manifest: AppUpdateManifest,
        referenceVersionJsonUrl: String,
        destinationFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!manifest.hasValidInAppApkPackage) {
            return@withContext Result.failure(IllegalArgumentException("El manifiesto no incluye apkUrl, sha256 y sizeBytes válidos."))
        }
        val safeApkUrl = AppUpdateValidator.normalizeHttpsUrl(manifest.apkUrl)
        if (safeApkUrl == null || !AppUpdateValidator.hasMatchingHttpsHost(safeApkUrl, referenceVersionJsonUrl)) {
            return@withContext Result.failure(SecurityException("El host de descarga no coincide con version.json."))
        }

        val parent = destinationFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
        deleteQuietly(tempFile)
        deleteQuietly(destinationFile)

        var conn: HttpsURLConnection? = null
        try {
            conn = openStrictHttpsConnection(safeApkUrl, referenceVersionJsonUrl)
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.connect()

            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Error HTTP $code al descargar APK."))
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            val expectedSize = manifest.sizeBytes
            val buffer = ByteArray(16 * 1024)

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (downloaded + read > expectedSize + 1024L * 1024L && expectedSize > 0L) {
                            throw SecurityException("La descarga excede el tamaño declarado en el manifiesto.")
                        }
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, expectedSize)
                    }
                    output.flush()
                }
            }

            val computedSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (downloaded != expectedSize) {
                deleteQuietly(tempFile)
                return@withContext Result.failure(
                    SecurityException("Tamaño incorrecto del APK ($downloaded bytes vs $expectedSize esperados).")
                )
            }
            if (!computedSha.equals(manifest.sha256, ignoreCase = true)) {
                deleteQuietly(tempFile)
                return@withContext Result.failure(
                    SecurityException("La firma SHA-256 del APK descargado no coincide. Archivo eliminado.")
                )
            }

            if (!tempFile.renameTo(destinationFile)) {
                tempFile.copyTo(destinationFile, overwrite = true)
                deleteQuietly(tempFile)
            }
            verifyFileIntegrity(destinationFile, expectedSize, manifest.sha256).getOrElse { err ->
                deleteQuietly(destinationFile)
                return@withContext Result.failure(err)
            }
            Result.success(destinationFile)
        } catch (t: Throwable) {
            deleteQuietly(tempFile)
            deleteQuietly(destinationFile)
            Result.failure(t)
        } finally {
            conn?.disconnect()
        }
    }

    private fun performMinimalHttpsGet(requestUrl: String): String {
        val conn = openStrictHttpsConnection(requestUrl, requestUrl)
        return try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Accept", "application/json")
            conn.connect()
            val status = conn.responseCode
            if (status !in 200..299) {
                throw IllegalStateException("HTTP $status")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val text = reader.readText()
                if (text.length > MAX_MANIFEST_CHARS) {
                    throw IllegalStateException("Manifiesto demasiado grande")
                }
                text
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Abre conexión HTTPS sin cookies, sin caché HTTP y rechazando redirects hacia HTTP u otro host.
     */
    private fun openStrictHttpsConnection(
        targetUrl: String,
        referenceUrl: String,
        hopsRemaining: Int = 2
    ): HttpsURLConnection {
        val safeUrl = AppUpdateValidator.normalizeHttpsUrl(targetUrl)
            ?: throw SecurityException("Solo se permiten URLs HTTPS.")
        val conn = (URL(safeUrl).openConnection() as? HttpsURLConnection)
            ?: throw SecurityException("Conexión no HTTPS rechazada.")
        conn.requestMethod = "GET"
        conn.useCaches = false
        conn.defaultUseCaches = false
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("Cache-Control", "no-cache")
        conn.setRequestProperty("Pragma", "no-cache")

        val status = conn.responseCode
        if (status in listOf(
                HttpURLConnection.HTTP_MOVED_PERM,
                HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_SEE_OTHER,
                307,
                308
            )
        ) {
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (hopsRemaining <= 0) {
                throw SecurityException("Demasiadas redirecciones.")
            }
            val nextUrl = AppUpdateValidator.normalizeHttpsUrl(location)
                ?: throw SecurityException("Redirección no HTTPS rechazada.")
            if (!AppUpdateValidator.hasMatchingHttpsHost(nextUrl, referenceUrl)) {
                throw SecurityException("Redirección hacia un dominio distinto rechazada.")
            }
            return openStrictHttpsConnection(nextUrl, referenceUrl, hopsRemaining - 1)
        }
        return conn
    }

    companion object {
        private const val MAX_MANIFEST_CHARS = 128 * 1024

        fun verifyFileIntegrity(
            file: File,
            expectedSizeBytes: Long,
            expectedSha256: String
        ): Result<Unit> {
            if (!file.exists() || !file.isFile) {
                return Result.failure(IllegalStateException("Archivo APK no encontrado."))
            }
            if (!AppUpdateValidator.isValidSha256Hex(expectedSha256)) {
                return Result.failure(IllegalArgumentException("SHA-256 esperado inválido."))
            }
            if (expectedSizeBytes <= 0L || file.length() != expectedSizeBytes) {
                return Result.failure(
                    SecurityException("Tamaño de archivo inválido (${file.length()} bytes vs $expectedSizeBytes).")
                )
            }
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    digest.update(buf, 0, r)
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            return if (actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
                Result.success(Unit)
            } else {
                Result.failure(SecurityException("SHA-256 no coincide ($actualSha)."))
            }
        }

        fun deleteQuietly(file: File?) {
            if (file == null) return
            runCatching { if (file.exists()) file.delete() }
        }
    }
}
