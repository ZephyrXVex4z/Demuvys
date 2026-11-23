package com.example.data.preferences

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Repositorio para scripts ejecutables de la terminal (ej. startup.zx).
 * Cada línea del archivo representa un comando del lenguaje Zephyr.
 */
class ScriptRepository(private val context: Context) {

    private val scriptsDir: File
        get() = File(context.filesDir, "scripts").apply {
            if (!exists()) mkdirs()
        }

    init {
        ensureDefaultStartupScript()
    }

    private fun ensureDefaultStartupScript() {
        val defaultFile = File(scriptsDir, "startup.zx")
        if (!defaultFile.exists()) {
            defaultFile.writeText(
                """
                # Script de inicio de Zephyr (.zx)
                # Las líneas que comienzan con # son comentarios.
                # Quita el # de cualquier línea para aplicarla automáticamente al abrir la app:
                # theme set amoled
                # accent set #00E5FF
                # eq preset "Plano"
                # crossfade 0
                """.trimIndent() + "\n"
            )
        }
    }

    suspend fun listScripts(): List<String> = withContext(Dispatchers.IO) {
        scriptsDir.listFiles()
            ?.filter { it.isFile }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()
    }

    suspend fun readScript(name: String): String? = withContext(Dispatchers.IO) {
        val safeName = sanitizeName(name)
        val file = File(scriptsDir, safeName)
        if (file.exists() && file.isFile) file.readText() else null
    }

    suspend fun saveScript(name: String, content: String): String = withContext(Dispatchers.IO) {
        val safeName = sanitizeName(name)
        val file = File(scriptsDir, safeName)
        file.writeText(content)
        safeName
    }

    suspend fun deleteScript(name: String): Boolean = withContext(Dispatchers.IO) {
        val safeName = sanitizeName(name)
        val file = File(scriptsDir, safeName)
        file.exists() && file.delete()
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (cleaned.endsWith(".zx")) cleaned else "$cleaned.zx"
    }
}
