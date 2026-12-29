package com.example.model

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Macro reutilizable del usuario: secuencia de comandos/pasos Demuvys bajo sandbox.
 */
data class ZephyrMacro(
    val id: String,
    val name: String,
    val description: String = "",
    val steps: List<String>,
    val iconKey: String = "bolt",
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Comando personalizado definido por el usuario y registrado dinámicamente en TerminalEngine.
 */
data class CustomTerminalCommandDef(
    val name: String,
    val syntax: String = "",
    val description: String = "Comando personalizado",
    val bodyLines: List<String>,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Resumen de un punto de restauración guardado localmente antes de cambios riesgosos o de forma manual.
 */
data class ConfigSnapshotSummary(
    val id: String,
    val fileName: String,
    val createdAtMs: Long,
    val reason: String,
    val experienceModeKey: String,
    val disabledCapabilitiesCount: Int
) {
    fun formattedTime(): String =
        SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date(createdAtMs))
}

object MacroAndCommandCodec {

    fun encodeMacros(macros: List<ZephyrMacro>): String {
        val arr = JSONArray()
        macros.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("name", m.name)
                    put("description", m.description)
                    put("iconKey", m.iconKey)
                    put("createdAtMs", m.createdAtMs)
                    put("steps", JSONArray().apply { m.steps.forEach { put(it) } })
                }
            )
        }
        return arr.toString()
    }

    fun decodeMacros(rawJson: String?): List<ZephyrMacro> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val result = mutableListOf<ZephyrMacro>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
                val steps = mutableListOf<String>()
                for (s in 0 until stepsArr.length()) {
                    val line = stepsArr.optString(s).trim()
                    if (line.isNotEmpty()) steps += line
                }
                if (steps.isEmpty()) continue
                result += ZephyrMacro(
                    id = id.ifBlank { "macro_${i + 1}_${name.lowercase()}" },
                    name = name,
                    description = obj.optString("description", ""),
                    steps = steps,
                    iconKey = obj.optString("iconKey", "bolt"),
                    createdAtMs = obj.optLong("createdAtMs", 0L)
                )
            }
        }
        return result
    }

    fun encodeCustomCommands(commands: List<CustomTerminalCommandDef>): String {
        val arr = JSONArray()
        commands.forEach { cmd ->
            arr.put(
                JSONObject().apply {
                    put("name", cmd.name)
                    put("syntax", cmd.syntax)
                    put("description", cmd.description)
                    put("enabled", cmd.enabled)
                    put("createdAtMs", cmd.createdAtMs)
                    put("bodyLines", JSONArray().apply { cmd.bodyLines.forEach { put(it) } })
                }
            )
        }
        return arr.toString()
    }

    fun decodeCustomCommands(rawJson: String?): List<CustomTerminalCommandDef> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val result = mutableListOf<CustomTerminalCommandDef>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim().lowercase()
                if (name.isEmpty()) continue
                val bodyArr = obj.optJSONArray("bodyLines") ?: JSONArray()
                val body = mutableListOf<String>()
                for (b in 0 until bodyArr.length()) {
                    val line = bodyArr.optString(b).trim()
                    if (line.isNotEmpty()) body += line
                }
                if (body.isEmpty()) continue
                result += CustomTerminalCommandDef(
                    name = name,
                    syntax = obj.optString("syntax", name),
                    description = obj.optString("description", "Comando personalizado"),
                    bodyLines = body,
                    enabled = obj.optBoolean("enabled", true),
                    createdAtMs = obj.optLong("createdAtMs", 0L)
                )
            }
        }
        return result
    }
}
