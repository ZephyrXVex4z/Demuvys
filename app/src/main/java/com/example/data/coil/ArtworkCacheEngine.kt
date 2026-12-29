package com.example.data.coil

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import coil.key.Keyer
import coil.request.Options
import coil.size.Dimension
import coil.size.Size
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Snapshot inmutable de métricas de rendimiento de la caché de portadas para Demuvys Lab y terminal.
 */
data class ArtworkCacheMetricsSnapshot(
    val memoryHits: Long = 0L,
    val memoryMisses: Long = 0L,
    val diskHits: Long = 0L,
    val diskMisses: Long = 0L,
    val negativeHits: Long = 0L,
    val totalExtractions: Long = 0L,
    val avgExtractionMs: Double = 0.0,
    val extractionsPerMinute: Double = 0.0,
    val diskBytes: Long = 0L,
    val maxDiskBytes: Long = ArtworkCacheEngine.DEFAULT_MAX_DISK_BYTES,
    val memoryPercent: Int = ArtworkCacheEngine.DEFAULT_MEMORY_PERCENT,
    val thumbnailFileCount: Int = 0,
    val negativeEntryCount: Int = 0
) {
    val memoryHitRatePercent: Double
        get() {
            val total = memoryHits + memoryMisses
            return if (total > 0L) (memoryHits * 100.0) / total else 0.0
        }

    val diskHitRatePercent: Double
        get() {
            val total = diskHits + diskMisses
            return if (total > 0L) (diskHits * 100.0) / total else 0.0
        }
}

/**
 * Registro lock-free/ligero de aciertos, fallos y tiempos de extracción de carátulas.
 */
object ArtworkCacheMetrics {
    private val memoryHits = AtomicLong(0L)
    private val memoryMisses = AtomicLong(0L)
    private val diskHits = AtomicLong(0L)
    private val diskMisses = AtomicLong(0L)
    private val negativeHits = AtomicLong(0L)
    private val totalExtractions = AtomicLong(0L)
    private val totalExtractionNanos = AtomicLong(0L)

    @Volatile
    private var configuredMemoryPercent: Int = ArtworkCacheEngine.DEFAULT_MEMORY_PERCENT

    @Volatile
    private var configuredMaxDiskBytes: Long = ArtworkCacheEngine.DEFAULT_MAX_DISK_BYTES

    private val recentExtractionTimestampsMs = ArrayDeque<Long>(64)
    private val lock = Any()

    private val _snapshotFlow = MutableStateFlow(ArtworkCacheMetricsSnapshot())
    val snapshotFlow: StateFlow<ArtworkCacheMetricsSnapshot> = _snapshotFlow.asStateFlow()

    fun setConfiguredLimits(memoryPercent: Int, maxDiskBytes: Long) {
        configuredMemoryPercent = memoryPercent
        configuredMaxDiskBytes = maxDiskBytes
    }

    fun recordMemoryHit() {
        memoryHits.incrementAndGet()
    }

    fun recordMemoryMiss() {
        memoryMisses.incrementAndGet()
    }

    fun recordDiskHit(isNegative: Boolean = false) {
        diskHits.incrementAndGet()
        if (isNegative) {
            negativeHits.incrementAndGet()
        }
    }

    fun recordDiskMiss() {
        diskMisses.incrementAndGet()
    }

    fun recordExtraction(durationNanos: Long, nowMs: Long = System.currentTimeMillis()) {
        totalExtractions.incrementAndGet()
        totalExtractionNanos.addAndGet(durationNanos.coerceAtLeast(0L))
        synchronized(lock) {
            recentExtractionTimestampsMs.addLast(nowMs)
            pruneOldTimestampsLocked(nowMs)
        }
    }

    private fun pruneOldTimestampsLocked(nowMs: Long) {
        val cutoff = nowMs - 60_000L
        while (recentExtractionTimestampsMs.isNotEmpty() && recentExtractionTimestampsMs.first() < cutoff) {
            recentExtractionTimestampsMs.removeFirst()
        }
    }

    fun snapshot(context: Context? = null, nowMs: Long = System.currentTimeMillis()): ArtworkCacheMetricsSnapshot {
        val extractions = totalExtractions.get()
        val avgMs = if (extractions > 0L) {
            (totalExtractionNanos.get() / 1_000_000.0) / extractions
        } else {
            0.0
        }
        val perMin = synchronized(lock) {
            pruneOldTimestampsLocked(nowMs)
            recentExtractionTimestampsMs.size.toDouble()
        }
        val diskStats = if (context != null) {
            ArtworkCacheEngine.computeDiskStats(context)
        } else {
            ArtworkDiskStats(0L, 0, 0)
        }
        val snap = ArtworkCacheMetricsSnapshot(
            memoryHits = memoryHits.get(),
            memoryMisses = memoryMisses.get(),
            diskHits = diskHits.get(),
            diskMisses = diskMisses.get(),
            negativeHits = negativeHits.get(),
            totalExtractions = extractions,
            avgExtractionMs = avgMs,
            extractionsPerMinute = perMin,
            diskBytes = diskStats.totalBytes,
            maxDiskBytes = configuredMaxDiskBytes,
            memoryPercent = configuredMemoryPercent,
            thumbnailFileCount = diskStats.thumbnailCount,
            negativeEntryCount = diskStats.negativeCount
        )
        _snapshotFlow.value = snap
        return snap
    }

    fun reset(context: Context? = null) {
        memoryHits.set(0L)
        memoryMisses.set(0L)
        diskHits.set(0L)
        diskMisses.set(0L)
        negativeHits.set(0L)
        totalExtractions.set(0L)
        totalExtractionNanos.set(0L)
        synchronized(lock) {
            recentExtractionTimestampsMs.clear()
        }
        snapshot(context)
    }
}

data class ArtworkDiskStats(
    val totalBytes: Long,
    val thumbnailCount: Int,
    val negativeCount: Int
)

/**
 * Resultado de consulta en la caché de miniaturas en disco.
 */
sealed class ThumbnailCacheLookup {
    data class Hit(val file: File) : ThumbnailCacheLookup()
    data object Negative : ThumbnailCacheLookup()
    data object Miss : ThumbnailCacheLookup()
}

/**
 * Caché persistente de portadas ya reducidas y marcadores negativos (".none") con expulsión LRU.
 */
class ArtworkDiskThumbnailCache(
    val thumbsDir: File,
    maxBytesInitial: Long = ArtworkCacheEngine.DEFAULT_MAX_DISK_BYTES
) {
    private val maxBytes = AtomicLong(maxBytesInitial.coerceAtLeast(MIN_DISK_BYTES))
    private val writeCounter = AtomicInteger(0)
    private val trimLock = Any()

    fun getMaxBytes(): Long = maxBytes.get()

    fun setMaxBytes(newMaxBytes: Long) {
        maxBytes.set(newMaxBytes.coerceAtLeast(MIN_DISK_BYTES))
        trimIfNeeded(force = true)
    }

    fun lookup(uriHash: String, bucketPx: Int, signatureHash: String): ThumbnailCacheLookup {
        val baseName = "${uriHash}_b${bucketPx}_s${signatureHash}"
        val imageFile = File(thumbsDir, "$baseName.jpg")
        if (imageFile.exists() && imageFile.length() > 0L) {
            imageFile.setLastModified(System.currentTimeMillis())
            return ThumbnailCacheLookup.Hit(imageFile)
        }
        val negFile = File(thumbsDir, "$baseName.none")
        if (negFile.exists()) {
            negFile.setLastModified(System.currentTimeMillis())
            return ThumbnailCacheLookup.Negative
        }
        return ThumbnailCacheLookup.Miss
    }

    fun putImage(uriHash: String, bucketPx: Int, signatureHash: String, bytes: ByteArray): File? {
        if (bytes.isEmpty()) return null
        ensureDir()
        val baseName = "${uriHash}_b${bucketPx}_s${signatureHash}"
        val target = File(thumbsDir, "$baseName.jpg")
        val tmp = File(thumbsDir, "$baseName.${System.nanoTime()}.tmp")
        return runCatching {
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            File(thumbsDir, "$baseName.none").takeIf { it.exists() }?.delete()
            target.setLastModified(System.currentTimeMillis())
            if (writeCounter.incrementAndGet() % TRIM_CHECK_INTERVAL == 0) {
                trimIfNeeded(force = false)
            }
            target
        }.onFailure {
            tmp.delete()
        }.getOrNull()
    }

    fun putNegative(uriHash: String, bucketPx: Int, signatureHash: String) {
        ensureDir()
        val baseName = "${uriHash}_b${bucketPx}_s${signatureHash}"
        val negFile = File(thumbsDir, "$baseName.none")
        runCatching {
            if (!negFile.exists()) {
                negFile.writeBytes(byteArrayOf(0))
            }
            negFile.setLastModified(System.currentTimeMillis())
            File(thumbsDir, "$baseName.jpg").takeIf { it.exists() }?.delete()
        }
    }

    fun invalidateUri(uriHash: String): Int {
        if (!thumbsDir.exists()) return 0
        val prefix = "${uriHash}_"
        var deleted = 0
        thumbsDir.listFiles()?.forEach { f ->
            if (f.name.startsWith(prefix) && f.delete()) {
                deleted++
            }
        }
        return deleted
    }

    fun clearAll() {
        synchronized(trimLock) {
            if (thumbsDir.exists()) {
                thumbsDir.listFiles()?.forEach { f -> f.delete() }
            }
        }
    }

    fun trimIfNeeded(force: Boolean = false) {
        synchronized(trimLock) {
            if (!thumbsDir.exists()) return
            val limit = maxBytes.get()
            val files = thumbsDir.listFiles()?.filter { it.isFile } ?: return
            var total = files.sumOf { it.length() }
            if (total <= limit && !force) return
            if (total <= limit) return

            // LRU por lastModified (más antiguo primero)
            val sorted = files.sortedBy { it.lastModified() }
            for (f in sorted) {
                if (total <= limit) break
                val len = f.length()
                if (f.delete()) {
                    total -= len
                }
            }
        }
    }

    fun stats(): ArtworkDiskStats {
        if (!thumbsDir.exists()) return ArtworkDiskStats(0L, 0, 0)
        var bytes = 0L
        var thumbs = 0
        var negs = 0
        thumbsDir.listFiles()?.forEach { f ->
            if (f.isFile) {
                bytes += f.length()
                when {
                    f.name.endsWith(".jpg") -> thumbs++
                    f.name.endsWith(".none") -> negs++
                }
            }
        }
        return ArtworkDiskStats(bytes, thumbs, negs)
    }

    private fun ensureDir() {
        if (!thumbsDir.exists()) {
            thumbsDir.mkdirs()
        }
    }

    companion object {
        const val MIN_DISK_BYTES = 10L * 1024L * 1024L
        private const val TRIM_CHECK_INTERVAL = 24
    }
}

/**
 * Utilidades centrales de buckets, firmas de archivo, claves de caché Coil y singleton de caché en disco.
 */
object ArtworkCacheEngine {
    const val DEFAULT_MEMORY_PERCENT = 20
    const val DEFAULT_DISK_CACHE_MB = 100
    const val DEFAULT_MAX_DISK_BYTES = DEFAULT_DISK_CACHE_MB * 1024L * 1024L
    const val ROOT_CACHE_DIR = "zephyr_art_cache"
    const val THUMBS_SUBDIR = "thumbs"
    const val PREFS_NAME = "zephyr_art_cache_prefs"
    const val PREF_MEMORY_PERCENT = "memory_percent"
    const val PREF_DISK_MAX_MB = "disk_max_mb"
    private const val SIGNATURE_TTL_MS = 60_000L

    /** Buckets estándar para compartir entradas de caché entre rejillas, listas y detalles. */
    val BUCKETS = intArrayOf(128, 192, 256, 384, 512, 768, 900)

    private data class CachedSignature(val signature: String, val capturedAtMs: Long)

    private val signatureCache = LruCache<String, CachedSignature>(4096)
    private val _cacheGeneration = MutableStateFlow(0)
    val cacheGeneration: StateFlow<Int> = _cacheGeneration.asStateFlow()

    @Volatile
    private var diskCacheInstance: ArtworkDiskThumbnailCache? = null

    fun bumpCacheGeneration() {
        _cacheGeneration.value = _cacheGeneration.value + 1
    }

    fun normalizeBucketPx(requestedPx: Int): Int {
        if (requestedPx <= 0) return 900
        for (bucket in BUCKETS) {
            if (requestedPx <= bucket) return bucket
        }
        return 900
    }

    fun resolveBucketFromSize(size: Size): Int {
        val w = (size.width as? Dimension.Pixels)?.px
        val h = (size.height as? Dimension.Pixels)?.px
        val requested = maxOf(w ?: 0, h ?: 0)
        return normalizeBucketPx(if (requested > 0) requested else 900)
    }

    fun buildCacheKey(audioUri: String, bucketPx: Int, signature: String): String {
        val normalized = normalizeBucketPx(bucketPx)
        val sig = signature.ifBlank { "nosig" }
        return "audioart:$audioUri|b=$normalized|s=$sig"
    }

    fun memoryKeyPrefixForUri(audioUri: String): String = "audioart:$audioUri|"

    fun hashUri(audioUri: String): String = sha256Hex(audioUri).take(24)

    fun hashSignature(signature: String): String = sha256Hex(signature.ifBlank { "nosig" }).take(10)

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }

    fun getDiskCache(context: Context): ArtworkDiskThumbnailCache {
        val existing = diskCacheInstance
        if (existing != null) return existing
        return synchronized(this) {
            diskCacheInstance ?: ArtworkDiskThumbnailCache(
                thumbsDir = context.applicationContext.cacheDir.resolve(ROOT_CACHE_DIR).resolve(THUMBS_SUBDIR),
                maxBytesInitial = readSavedDiskMaxMb(context.applicationContext) * 1024L * 1024L
            ).also { diskCacheInstance = it }
        }
    }

    fun readSavedMemoryPercent(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return when (val v = prefs.getInt(PREF_MEMORY_PERCENT, DEFAULT_MEMORY_PERCENT)) {
            10, 20, 30 -> v
            else -> DEFAULT_MEMORY_PERCENT
        }
    }

    fun readSavedDiskMaxMb(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(PREF_DISK_MAX_MB, DEFAULT_DISK_CACHE_MB).coerceIn(20, 1024)
    }

    fun saveLimitsToPrefs(context: Context, memoryPercent: Int, diskMaxMb: Int) {
        val safeMem = when (memoryPercent) {
            10, 20, 30 -> memoryPercent
            else -> DEFAULT_MEMORY_PERCENT
        }
        val safeDiskMb = diskMaxMb.coerceIn(20, 1024)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(PREF_MEMORY_PERCENT, safeMem)
            .putInt(PREF_DISK_MAX_MB, safeDiskMb)
            .apply()
        ArtworkCacheMetrics.setConfiguredLimits(safeMem, safeDiskMb * 1024L * 1024L)
        diskCacheInstance?.setMaxBytes(safeDiskMb * 1024L * 1024L)
    }

    fun computeDiskStats(context: Context): ArtworkDiskStats {
        val root = context.cacheDir.resolve(ROOT_CACHE_DIR)
        if (!root.exists()) return ArtworkDiskStats(0L, 0, 0)
        val thumbStats = getDiskCache(context).stats()
        val coilExtra = root.listFiles()
            ?.filter { it.isFile }
            ?.sumOf { it.length() } ?: 0L
        return ArtworkDiskStats(
            totalBytes = thumbStats.totalBytes + coilExtra,
            thumbnailCount = thumbStats.thumbnailCount,
            negativeCount = thumbStats.negativeCount
        )
    }

    /**
     * Obtiene la firma de archivo en caché en RAM (sin E/S si sigue fresca),
     * usada para generar claves estables en composición sin bloquear el hilo principal.
     */
    fun peekSignature(audioUri: String): String? {
        if (audioUri.isBlank()) return null
        val cached = signatureCache.get(audioUri) ?: return null
        val age = System.currentTimeMillis() - cached.capturedAtMs
        return if (age <= SIGNATURE_TTL_MS) cached.signature else null
    }

    /**
     * Resuelve la firma (lastModified_size) del archivo local o content:// con caché LRU de 60 s.
     */
    fun resolveSignature(context: Context, audioUri: String): String {
        if (audioUri.isBlank()) return "nosig"
        val now = System.currentTimeMillis()
        signatureCache.get(audioUri)?.let { cached ->
            if (now - cached.capturedAtMs <= SIGNATURE_TTL_MS) {
                return cached.signature
            }
        }
        val sig = computeSignatureUncached(context, audioUri)
        signatureCache.put(audioUri, CachedSignature(sig, now))
        return sig
    }

    /**
     * Para rutas file:// o directas puede resolverse de forma síncrona rápida y segura;
     * para content:// evita consultar ContentResolver en el hilo principal.
     */
    fun resolveSignatureFastForUi(audioUri: String): String {
        peekSignature(audioUri)?.let { return it }
        val file = tryDirectFile(audioUri)
        if (file != null && file.exists()) {
            val sig = "${file.lastModified()}_${file.length()}"
            signatureCache.put(audioUri, CachedSignature(sig, System.currentTimeMillis()))
            return sig
        }
        return "nosig"
    }

    fun invalidateSignature(audioUri: String) {
        signatureCache.remove(audioUri)
    }

    fun clearSignatures() {
        signatureCache.evictAll()
    }

    internal fun computeFileSignature(file: File): String =
        if (file.exists()) "${file.lastModified()}_${file.length()}" else "nosig"

    private fun tryDirectFile(audioUri: String): File? {
        if (audioUri.startsWith("file:")) {
            return runCatching { Uri.parse(audioUri).path?.let(::File) }.getOrNull()
        }
        if (audioUri.startsWith("/")) {
            return File(audioUri)
        }
        return null
    }

    private fun computeSignatureUncached(context: Context, audioUri: String): String {
        val direct = tryDirectFile(audioUri)
        if (direct != null) {
            return computeFileSignature(direct)
        }
        val parsed = runCatching { Uri.parse(audioUri) }.getOrNull() ?: return "nosig"
        if (parsed.scheme == "content") {
            return runCatching {
                var size = -1L
                var modified = -1L
                context.contentResolver.query(
                    parsed,
                    arrayOf("last_modified", "date_modified", OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val lmIdx = cursor.getColumnIndex("last_modified")
                        val dmIdx = cursor.getColumnIndex("date_modified")
                        val szIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (lmIdx >= 0 && !cursor.isNull(lmIdx)) modified = cursor.getLong(lmIdx)
                        else if (dmIdx >= 0 && !cursor.isNull(dmIdx)) modified = cursor.getLong(dmIdx)
                        if (szIdx >= 0 && !cursor.isNull(szIdx)) size = cursor.getLong(szIdx)
                    }
                }
                if (size >= 0L || modified >= 0L) "${modified}_${size}" else "nosig"
            }.getOrDefault("nosig")
        }
        return "nosig"
    }
}

/**
 * Keyer de Coil para [AudioArtRequest]: produce claves deterministas basadas en URI,
 * bucket de tamaño normalizado y firma del archivo (mtime/size) para invalidar ediciones.
 */
class AudioArtKeyer(
    private val context: Context,
    private val signatureProvider: (String) -> String = { uri ->
        ArtworkCacheEngine.resolveSignature(context, uri)
    }
) : Keyer<AudioArtRequest> {
    override fun key(data: AudioArtRequest, options: Options): String {
        val bucket = ArtworkCacheEngine.resolveBucketFromSize(options.size)
        val sig = signatureProvider(data.audioUri)
        return ArtworkCacheEngine.buildCacheKey(data.audioUri, bucket, sig)
    }
}
