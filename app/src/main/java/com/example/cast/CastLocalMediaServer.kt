package com.example.cast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.data.coil.AudioArtworkFetcher
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.Song
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class CastServedTrack(
    val song: Song,
    val mimeType: String,
    val overrideFile: File? = null
)

data class CastServerStartResult(
    val success: Boolean,
    val hostIp: String = "",
    val port: Int = 0,
    val sessionToken: String = "",
    val errorMessage: String? = null
)

/**
 * Servidor HTTP local embebido (NanoHTTPD) para servir archivos de audio y carátulas a Chromecast:
 * - Se inicia únicamente durante una sesión Cast activa y se detiene al desconectar.
 * - Sirve exclusivamente canciones de la cola activa y sus portadas.
 * - Exige un token aleatorio por sesión en la URL.
 * - Valida la IP de origen contra el dispositivo Cast conectado / subred Wi-Fi local.
 * - Soporta HTTP Range (206 Partial Content), HEAD y tipos MIME precisos.
 */
class CastLocalMediaServer(
    private val context: Context,
    private val logManager: ZephyrLogManager? = null
) {
    private val secureRandom = SecureRandom()
    private val activeQueueTracks = ConcurrentHashMap<Long, CastServedTrack>()
    private val artworkCache = Collections.synchronizedMap(
        object : LinkedHashMap<Long, Pair<ByteArray, String>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Pair<ByteArray, String>>?): Boolean {
                return size > 24
            }
        }
    )

    @Volatile
    private var serverInstance: InternalHttpServer? = null

    @Volatile
    var sessionToken: String = ""
        private set

    @Volatile
    var boundHostIp: String = ""
        private set

    @Volatile
    var boundPort: Int = 0
        private set

    @Volatile
    var pinnedCastPeerIp: String? = null
        private set

    @Volatile
    var allowLoopbackPeers: Boolean = true

    val isRunning: Boolean
        get() = serverInstance?.isAlive == true && boundPort > 0 && sessionToken.isNotBlank()

    @Synchronized
    fun startSession(
        requestedPort: Int = 0,
        tracks: List<CastServedTrack> = emptyList(),
        peerIp: String? = null,
        bindLoopbackForTests: Boolean = false
    ): CastServerStartResult {
        stopSession()

        val hostIp = if (bindLoopbackForTests) {
            "127.0.0.1"
        } else {
            resolveLocalWifiIpAddress(context)
                ?: return CastServerStartResult(
                    success = false,
                    errorMessage = "Sin conexión Wi-Fi activa para iniciar el servidor local de Cast."
                )
        }

        val token = generateSessionToken()
        val bindPort = if (requestedPort in 1024..65535) requestedPort else 0
        val hostname = if (bindLoopbackForTests) "127.0.0.1" else null

        val instance = InternalHttpServer(hostname, bindPort)
        return try {
            instance.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            val actualPort = instance.listeningPort
            if (actualPort <= 0) {
                runCatching { instance.stop() }
                CastServerStartResult(
                    success = false,
                    errorMessage = "El puerto local ($requestedPort) no pudo enlazarse en este dispositivo."
                )
            } else {
                serverInstance = instance
                sessionToken = token
                boundHostIp = hostIp
                boundPort = actualPort
                pinnedCastPeerIp = normalizeIp(peerIp)
                replaceQueue(tracks)
                logManager?.i(LogCategory.SYSTEM, "CastServer", "Servidor HTTP local iniciado en $hostIp:$actualPort")
                CastServerStartResult(
                    success = true,
                    hostIp = hostIp,
                    port = actualPort,
                    sessionToken = token
                )
            }
        } catch (t: Throwable) {
            runCatching { instance.stop() }
            val msg = if (requestedPort > 0) {
                "El puerto $requestedPort está bloqueado o en uso (${t.message ?: "error de socket"})."
            } else {
                "No se pudo iniciar el servidor HTTP local de Cast (${t.message ?: "puerto bloqueado"})."
            }
            logManager?.e(LogCategory.SYSTEM, "CastServer", msg, t)
            CastServerStartResult(success = false, errorMessage = msg)
        }
    }

    @Synchronized
    fun stopSession() {
        runCatching { serverInstance?.stop() }
        serverInstance = null
        sessionToken = ""
        boundPort = 0
        boundHostIp = ""
        pinnedCastPeerIp = null
        activeQueueTracks.clear()
        artworkCache.clear()
        logManager?.i(LogCategory.SYSTEM, "CastServer", "Servidor HTTP local de Cast detenido.")
    }

    fun setPinnedCastPeerIp(ip: String?) {
        pinnedCastPeerIp = normalizeIp(ip)
    }

    fun replaceQueue(tracks: List<CastServedTrack>) {
        activeQueueTracks.clear()
        tracks.forEach { track ->
            activeQueueTracks[track.song.id] = track
        }
        val activeIds = activeQueueTracks.keys.toSet()
        synchronized(artworkCache) {
            val toRemove = artworkCache.keys.filter { it !in activeIds }
            toRemove.forEach { artworkCache.remove(it) }
        }
    }

    fun registerOrUpdateTrack(track: CastServedTrack) {
        activeQueueTracks[track.song.id] = track
    }

    fun buildMediaUrl(songId: Long): String? {
        if (!isRunning || !activeQueueTracks.containsKey(songId)) return null
        return "http://$boundHostIp:$boundPort/media/$sessionToken/$songId"
    }

    fun buildArtworkUrl(songId: Long): String? {
        if (!isRunning || !activeQueueTracks.containsKey(songId)) return null
        return "http://$boundHostIp:$boundPort/art/$sessionToken/$songId"
    }

    internal fun isPeerIpAuthorized(remoteIp: String?): Boolean {
        val cleanRemote = normalizeIp(remoteIp) ?: return false
        if (allowLoopbackPeers && (cleanRemote == "127.0.0.1" || cleanRemote == "::1")) {
            return true
        }
        val pinned = pinnedCastPeerIp
        if (!pinned.isNullOrBlank()) {
            return cleanRemote == pinned
        }
        // Durante el apretón de manos inicial (antes de fijar la IP exacta del Chromecast), permitir solo LAN privada en la misma subred
        if (!isPrivateIpv4(cleanRemote)) return false
        val host = boundHostIp
        if (isPrivateIpv4(host)) {
            return host.substringBeforeLast('.') == cleanRemote.substringBeforeLast('.')
        }
        return true
    }

    private fun generateSessionToken(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private inner class InternalHttpServer(
        hostname: String?,
        port: Int
    ) : NanoHTTPD(hostname, port) {

        override fun serve(session: IHTTPSession): Response {
            val remoteIp = runCatching { session.remoteIpAddress }.getOrNull()
            if (!isPeerIpAuthorized(remoteIp)) {
                return newFixedLengthResponse(
                    Response.Status.FORBIDDEN,
                    MIME_PLAINTEXT,
                    "Forbidden: peer not authorized"
                )
            }

            val method = session.method
            if (method != Method.GET && method != Method.HEAD) {
                return newFixedLengthResponse(
                    Response.Status.METHOD_NOT_ALLOWED,
                    MIME_PLAINTEXT,
                    "Method Not Allowed"
                )
            }

            val segments = session.uri.trim('/').split('/').filter { it.isNotEmpty() }
            if (segments.size != 3) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not Found")
            }

            val kind = segments[0]
            val token = segments[1]
            val songId = segments[2].toLongOrNull()

            if (sessionToken.isBlank() || token != sessionToken || songId == null) {
                return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Invalid session token")
            }

            val servedTrack = activeQueueTracks[songId]
                ?: return newFixedLengthResponse(
                    Response.Status.NOT_FOUND,
                    MIME_PLAINTEXT,
                    "Track not in active queue"
                )

            return when (kind) {
                "media" -> serveAudioTrack(session, servedTrack, isHeadOnly = (method == Method.HEAD))
                "art" -> serveArtwork(servedTrack.song, isHeadOnly = (method == Method.HEAD))
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not Found")
            }
        }
    }

    private fun serveAudioTrack(
        session: NanoHTTPD.IHTTPSession,
        track: CastServedTrack,
        isHeadOnly: Boolean
    ): NanoHTTPD.Response {
        val resolved = openTrackData(track)
            ?: return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.NOT_FOUND,
                NanoHTTPD.MIME_PLAINTEXT,
                "Audio stream unavailable"
            )

        val totalLength = resolved.totalLength
        val rangeHeader = session.headers["range"] ?: session.headers["Range"]

        if (isHeadOnly) {
            runCatching { resolved.close() }
            val resp = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, track.mimeType, "")
            resp.addHeader("Accept-Ranges", "bytes")
            if (totalLength >= 0L) {
                resp.addHeader("Content-Length", totalLength.toString())
            }
            return resp
        }

        if (!rangeHeader.isNullOrBlank() && totalLength > 0L && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
            val rangeSpec = rangeHeader.substringAfter("=", "").substringBefore(",").trim()
            val dashIdx = rangeSpec.indexOf('-')
            if (dashIdx < 0) {
                runCatching { resolved.close() }
                return NanoHTTPD.newFixedLengthResponse(
                    NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE,
                    NanoHTTPD.MIME_PLAINTEXT,
                    "Invalid Range"
                )
            }
            val startPart = rangeSpec.substring(0, dashIdx).trim()
            val endPart = rangeSpec.substring(dashIdx + 1).trim()

            val startByte: Long
            val endByte: Long
            if (startPart.isEmpty()) {
                val suffixLen = endPart.toLongOrNull() ?: run {
                    runCatching { resolved.close() }
                    return NanoHTTPD.newFixedLengthResponse(
                        NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE,
                        NanoHTTPD.MIME_PLAINTEXT,
                        "Invalid Suffix Range"
                    )
                }
                startByte = (totalLength - suffixLen).coerceAtLeast(0L)
                endByte = totalLength - 1L
            } else {
                startByte = startPart.toLongOrNull() ?: run {
                    runCatching { resolved.close() }
                    return NanoHTTPD.newFixedLengthResponse(
                        NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE,
                        NanoHTTPD.MIME_PLAINTEXT,
                        "Invalid Start Range"
                    )
                }
                endByte = endPart.toLongOrNull()?.coerceAtMost(totalLength - 1L) ?: (totalLength - 1L)
            }

            if (startByte < 0L || startByte >= totalLength || endByte < startByte) {
                runCatching { resolved.close() }
                return NanoHTTPD.newFixedLengthResponse(
                    NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE,
                    NanoHTTPD.MIME_PLAINTEXT,
                    "Range Not Satisfiable"
                ).apply {
                    addHeader("Content-Range", "bytes */$totalLength")
                }
            }

            val rangeLength = endByte - startByte + 1L
            val boundedStream = resolved.boundedSliceStream(startByte, rangeLength)
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.PARTIAL_CONTENT,
                track.mimeType,
                boundedStream,
                rangeLength
            ).apply {
                addHeader("Accept-Ranges", "bytes")
                addHeader("Content-Range", "bytes $startByte-$endByte/$totalLength")
                addHeader("Content-Length", rangeLength.toString())
            }
        }

        return if (totalLength > 0L) {
            NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.OK,
                track.mimeType,
                resolved.stream,
                totalLength
            ).apply {
                addHeader("Accept-Ranges", "bytes")
                addHeader("Content-Length", totalLength.toString())
            }
        } else {
            NanoHTTPD.newChunkedResponse(
                NanoHTTPD.Response.Status.OK,
                track.mimeType,
                resolved.stream
            ).apply {
                addHeader("Accept-Ranges", "none")
            }
        }
    }

    private fun serveArtwork(song: Song, isHeadOnly: Boolean): NanoHTTPD.Response {
        val (bytes, mime) = artworkCache[song.id] ?: run {
            val extracted = runCatching {
                AudioArtworkFetcher.extractEmbeddedPicture(context, song.uri)
            }.getOrNull()
            val resolved = if (extracted != null && extracted.isNotEmpty()) {
                val imgMime = if (extracted.size >= 4 &&
                    extracted[0] == 0x89.toByte() &&
                    extracted[1] == 0x50.toByte()
                ) "image/png" else "image/jpeg"
                extracted to imgMime
            } else {
                generateFallbackArtworkPng("${song.album}|${song.artist}|${song.title}") to "image/png"
            }
            artworkCache[song.id] = resolved
            resolved
        }

        return if (isHeadOnly) {
            NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime, "").apply {
                addHeader("Content-Length", bytes.size.toString())
            }
        } else {
            NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.OK,
                mime,
                ByteArrayInputStream(bytes),
                bytes.size.toLong()
            ).apply {
                addHeader("Content-Length", bytes.size.toString())
                addHeader("Cache-Control", "private, max-age=300")
            }
        }
    }

    private fun generateFallbackArtworkPng(seed: String): ByteArray {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val hash = abs(seed.hashCode())
        val hue = (hash % 360).toFloat()
        val bgColor = Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.25f))
        val accentColor = Color.HSVToColor(floatArrayOf((hue + 45f) % 360f, 0.75f, 0.85f))
        canvas.drawColor(bgColor)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = 10f
        }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.30f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(size / 2f, size / 2f, size * 0.10f, paint)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private class TrackDataHandle(
        val stream: InputStream,
        val totalLength: Long,
        private val pfd: ParcelFileDescriptor? = null
    ) {
        fun boundedSliceStream(offset: Long, length: Long): InputStream {
            skipFully(stream, offset)
            return object : InputStream() {
                private var remaining = length

                override fun read(): Int {
                    if (remaining <= 0L) return -1
                    val b = stream.read()
                    if (b >= 0) remaining--
                    return b
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (remaining <= 0L) return -1
                    val toRead = minOf(len.toLong(), remaining).toInt()
                    val count = stream.read(b, off, toRead)
                    if (count > 0) remaining -= count.toLong()
                    return count
                }

                override fun close() {
                    runCatching { stream.close() }
                    runCatching { pfd?.close() }
                }
            }
        }

        fun close() {
            runCatching { stream.close() }
            runCatching { pfd?.close() }
        }

        private fun skipFully(input: InputStream, bytesToSkip: Long) {
            var remaining = bytesToSkip
            val skipBuf = ByteArray(8192)
            while (remaining > 0L) {
                val skipped = input.skip(remaining)
                if (skipped > 0L) {
                    remaining -= skipped
                } else {
                    val read = input.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                    if (read < 0) break
                    remaining -= read.toLong()
                }
            }
        }
    }

    private fun openTrackData(track: CastServedTrack): TrackDataHandle? {
        val overrideFile = track.overrideFile
        if (overrideFile != null && overrideFile.exists() && overrideFile.isFile) {
            return TrackDataHandle(
                stream = FileInputStream(overrideFile),
                totalLength = overrideFile.length()
            )
        }

        val uri = Uri.parse(track.song.uri)
        if (uri.scheme.equals("file", ignoreCase = true) || uri.scheme.isNullOrBlank()) {
            val file = uri.path?.let { File(it) }
            if (file != null && file.exists() && file.isFile) {
                return TrackDataHandle(
                    stream = FileInputStream(file),
                    totalLength = file.length()
                )
            }
        }

        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
        if (afd != null) {
            val len = afd.length.takeIf { it > 0L } ?: track.song.sizeBytes.takeIf { it > 0L } ?: -1L
            val fis = afd.createInputStream()
            return TrackDataHandle(fis, len, afd.parcelFileDescriptor)
        }

        val input = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: return null
        val fallbackLen = track.song.sizeBytes.takeIf { it > 0L } ?: -1L
        return TrackDataHandle(input, fallbackLen, null)
    }

    companion object {
        fun isWifiConnected(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val active = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(active) ?: return false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }.getOrDefault(false)
        }

        fun resolveLocalWifiIpAddress(context: Context): String? {
            // 1. Preferir interfaz Wi-Fi activa en ConnectivityManager
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val active = cm?.activeNetwork
                if (active != null) {
                    val caps = cm.getNetworkCapabilities(active)
                    if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                        val lp = cm.getLinkProperties(active)
                        val addr = lp?.linkAddresses
                            ?.map { it.address }
                            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                        if (addr != null) return addr.hostAddress
                    }
                }
            }
            // 2. Fallback por NetworkInterface (útil en algunas ROMs o pruebas)
            runCatching {
                val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
                for (iface in interfaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    val addrs = Collections.list(iface.inetAddresses)
                    for (addr in addrs) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            return addr.hostAddress
                        }
                    }
                }
            }
            return null
        }

        private fun normalizeIp(raw: String?): String? {
            val clean = raw?.trim()?.lowercase()?.substringBefore('%') ?: return null
            if (clean.isEmpty()) return null
            return if (clean.startsWith("::ffff:")) clean.removePrefix("::ffff:") else clean
        }

        private fun isPrivateIpv4(ip: String): Boolean {
            val parts = ip.split('.').mapNotNull { it.toIntOrNull() }
            if (parts.size != 4) return false
            val a = parts[0]
            val b = parts[1]
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168)
        }
    }
}
