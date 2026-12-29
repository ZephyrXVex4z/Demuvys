package com.example.logging

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class LogLevel(val key: String, val label: String) {
    DEBUG("debug", "DEBUG"),
    INFO("info", "INFO"),
    WARN("warn", "WARN"),
    ERROR("error", "ERROR");

    companion object {
        fun fromKey(key: String?): LogLevel =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: INFO
    }
}

enum class LogCategory(val key: String, val label: String) {
    AUDIO("audio", "Audio"),
    TERMINAL("terminal", "Terminal"),
    SCRIPT("script", "Script .zx"),
    CAPABILITY("capability", "Experiencia"),
    LAB("lab", "Demuvys Lab"),
    SYSTEM("system", "Sistema");

    companion object {
        fun fromKey(key: String?): LogCategory =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: SYSTEM
    }
}

data class ZephyrLogEntry(
    val id: Long,
    val timestampMs: Long,
    val level: LogLevel,
    val category: LogCategory,
    val tag: String,
    val message: String,
    val stackTraceSummary: String? = null
) {
    fun formattedTimestamp(): String =
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timestampMs))

    fun formattedDateTimestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(timestampMs))
}

/**
 * Gestor centralizado de logs en tiempo real y registro persistente de errores offline.
 * - Mantiene un flujo reactivo en vivo para el visor del modo Experimental.
 * - Persiste automáticamente WARN y ERROR en disco para diagnóstico tras reinicios.
 */
class ZephyrLogManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idGenerator = AtomicLong(0L)
    private val fileLock = Any()

    private val logsDir: File
        get() = File(context.filesDir, "logs").apply { if (!exists()) mkdirs() }

    private val persistedErrorFile: File
        get() = File(logsDir, "zephyr_errors.json")

    private val _liveLogs = MutableStateFlow<List<ZephyrLogEntry>>(emptyList())
    val liveLogs: StateFlow<List<ZephyrLogEntry>> = _liveLogs.asStateFlow()

    private val _persistedErrorLogs = MutableStateFlow<List<ZephyrLogEntry>>(emptyList())
    val persistedErrorLogs: StateFlow<List<ZephyrLogEntry>> = _persistedErrorLogs.asStateFlow()

    private var crashHookInstalled = false

    init {
        val loaded = readPersistedErrorsFromDisk()
        val maxId = loaded.maxOfOrNull { it.id } ?: 0L
        idGenerator.set(maxId)
        _persistedErrorLogs.value = loaded
        if (loaded.isNotEmpty()) {
            _liveLogs.value = loaded.takeLast(40)
        }
        i(LogCategory.SYSTEM, "ZephyrLog", "Sistema de registro en tiempo real inicializado (${loaded.size} errores guardados).")
    }

    fun installUncaughtExceptionHandler() {
        if (crashHookInstalled) return
        crashHookInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val entry = ZephyrLogEntry(
                    id = idGenerator.incrementAndGet(),
                    timestampMs = System.currentTimeMillis(),
                    level = LogLevel.ERROR,
                    category = LogCategory.SYSTEM,
                    tag = "Crash/${thread.name}",
                    message = throwable.message ?: throwable.javaClass.simpleName,
                    stackTraceSummary = throwable.stackTraceToString().lines().take(8).joinToString("\n")
                )
                synchronized(fileLock) {
                    val next = (_persistedErrorLogs.value + entry).takeLast(MAX_PERSISTED_ERRORS)
                    _persistedErrorLogs.value = next
                    writePersistedErrorsToDisk(next)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun d(category: LogCategory, tag: String, message: String) =
        log(LogLevel.DEBUG, category, tag, message)

    fun i(category: LogCategory, tag: String, message: String) =
        log(LogLevel.INFO, category, tag, message)

    fun w(category: LogCategory, tag: String, message: String, throwable: Throwable? = null) =
        log(LogLevel.WARN, category, tag, message, throwable)

    fun e(category: LogCategory, tag: String, message: String, throwable: Throwable? = null) =
        log(LogLevel.ERROR, category, tag, message, throwable)

    fun log(
        level: LogLevel,
        category: LogCategory,
        tag: String,
        message: String,
        throwable: Throwable? = null
    ) {
        val stack = throwable?.stackTraceToString()?.lines()?.take(6)?.joinToString("\n")
        val fullMsg = if (throwable != null && !throwable.message.isNullOrBlank() && !message.contains(throwable.message!!)) {
            "$message (${throwable.message})"
        } else {
            message
        }
        val entry = ZephyrLogEntry(
            id = idGenerator.incrementAndGet(),
            timestampMs = System.currentTimeMillis(),
            level = level,
            category = category,
            tag = tag,
            message = fullMsg,
            stackTraceSummary = stack
        )

        _liveLogs.update { (it + entry).takeLast(MAX_LIVE_ENTRIES) }

        if (level == LogLevel.ERROR || level == LogLevel.WARN) {
            _persistedErrorLogs.update { (it + entry).takeLast(MAX_PERSISTED_ERRORS) }
            scope.launch {
                synchronized(fileLock) {
                    writePersistedErrorsToDisk(_persistedErrorLogs.value)
                }
            }
        }
    }

    fun clearLiveLogs() {
        _liveLogs.value = emptyList()
        i(LogCategory.SYSTEM, "ZephyrLog", "Visor de logs en vivo limpiado (el archivo de errores guardados se conserva).")
    }

    fun clearPersistedErrors() {
        _persistedErrorLogs.value = emptyList()
        scope.launch {
            synchronized(fileLock) {
                if (persistedErrorFile.exists()) persistedErrorFile.delete()
            }
        }
    }

    fun formatForExport(includeLive: Boolean = true, includePersistedErrors: Boolean = true): String {
        val sb = StringBuilder()
        sb.appendLine("=== Zephyr / Demuvys — Registro de Diagnóstico Offline ===")
        sb.appendLine("Generado: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        sb.appendLine()
        if (includePersistedErrors) {
            val errs = _persistedErrorLogs.value
            sb.appendLine("--- Errores y advertencias persistentes (${errs.size}) ---")
            if (errs.isEmpty()) {
                sb.appendLine("(Sin errores persistentes registrados)")
            } else {
                errs.forEach { e ->
                    sb.appendLine("[${e.formattedDateTimestamp()}] [${e.level.label}] [${e.category.label}/${e.tag}] ${e.message}")
                    if (!e.stackTraceSummary.isNullOrBlank()) {
                        sb.appendLine(e.stackTraceSummary.prependIndent("    "))
                    }
                }
            }
            sb.appendLine()
        }
        if (includeLive) {
            val live = _liveLogs.value
            sb.appendLine("--- Stream en tiempo real (${live.size}) ---")
            live.forEach { l ->
                sb.appendLine("[${l.formattedTimestamp()}] [${l.level.label}] [${l.category.label}/${l.tag}] ${l.message}")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun readPersistedErrorsFromDisk(): List<ZephyrLogEntry> {
        val file = persistedErrorFile
        if (!file.exists() || !file.isFile) return emptyList()
        val result = mutableListOf<ZephyrLogEntry>()
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result += ZephyrLogEntry(
                    id = obj.optLong("id", (i + 1).toLong()),
                    timestampMs = obj.optLong("timestampMs", 0L),
                    level = LogLevel.fromKey(obj.optString("level")),
                    category = LogCategory.fromKey(obj.optString("category")),
                    tag = obj.optString("tag", "System"),
                    message = obj.optString("message", ""),
                    stackTraceSummary = obj.optString("stack").takeIf { it.isNotBlank() }
                )
            }
        }
        return result.takeLast(MAX_PERSISTED_ERRORS)
    }

    private fun writePersistedErrorsToDisk(entries: List<ZephyrLogEntry>) {
        runCatching {
            val arr = JSONArray()
            entries.takeLast(MAX_PERSISTED_ERRORS).forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("timestampMs", e.timestampMs)
                        put("level", e.level.key)
                        put("category", e.category.key)
                        put("tag", e.tag)
                        put("message", e.message)
                        put("stack", e.stackTraceSummary.orEmpty())
                    }
                )
            }
            persistedErrorFile.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        private const val MAX_LIVE_ENTRIES = 400
        private const val MAX_PERSISTED_ERRORS = 150
    }
}
