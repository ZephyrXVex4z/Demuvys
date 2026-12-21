package com.example.terminal

import android.net.Uri
import com.example.data.scanner.AudioHeaderParser
import com.example.text.TextEncodingFixer
import com.example.text.TextFallbackEncoding

/**
 * Comando de terminal `text` para configurar la codificación de respaldo, diagnosticar
 * etiquetas crudas de una pista y escanear/reparar acentos mal codificados (mojibake).
 *
 * Subcomandos:
 * - `text fallback auto|cp1252|latin1|latin9|utf8`
 * - `text diag [id|actual]`
 * - `text scan`
 * - `text fix apply|undo|status`
 */
class TextEncodingTerminalCommand : TerminalCommand {
    override val name = "text"
    override val syntax = "text <fallback <auto|cp1252|latin1|latin9|utf8> | diag [id|actual] | scan | fix <apply|undo|status>>"
    override val description = "Configura la codificación de etiquetas/letras, diagnostica bytes crudos y repara mojibake."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("fallback", "diag", "scan", "fix").filter { it.startsWith(args[0].lowercase()) }
        2 -> when (args[0].lowercase()) {
            "fallback" -> listOf("auto", "cp1252", "latin1", "latin9", "utf8").filter { it.startsWith(args[1].lowercase()) }
            "diag" -> listOf("actual").filter { it.startsWith(args[1].lowercase()) }
            "fix" -> listOf("apply", "undo", "status").filter { it.startsWith(args[1].lowercase()) }
            else -> emptyList()
        }
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val sub = args.getOrNull(0)?.lowercase()
            ?: return CommandResult("Uso: $syntax", isError = true)

        return when (sub) {
            "fallback" -> handleFallback(args.getOrNull(1), ctx)
            "diag" -> handleDiag(args.getOrNull(1), ctx)
            "scan" -> handleScan(ctx)
            "fix" -> handleFix(args.getOrNull(1), ctx)
            else -> CommandResult("Subcomando desconocido '$sub'. Usa: $syntax", isError = true)
        }
    }

    private suspend fun handleFallback(rawMode: String?, ctx: CommandExecutionContext): CommandResult {
        if (rawMode.isNullOrBlank()) {
            val current = TextEncodingFixer.activeFallbackEncoding
            return CommandResult(
                "Codificación de respaldo actual: ${current.label} (${current.key}).\n" +
                    "Opciones: auto, cp1252, latin1, latin9, utf8"
            )
        }
        val parsed = TextFallbackEncoding.fromKey(rawMode)
            ?: return CommandResult(
                "Codificación no válida '$rawMode'. Usa: auto | cp1252 | latin1 | latin9 | utf8",
                isError = true
            )
        ctx.settingsRepository.setTextFallbackEncoding(parsed)
        return CommandResult("Codificación de respaldo establecida en: ${parsed.label} (${parsed.key}).")
    }

    private suspend fun handleDiag(target: String?, ctx: CommandExecutionContext): CommandResult {
        val appCtx = ctx.appContext?.applicationContext
            ?: return CommandResult("Contexto de aplicación no disponible para leer bytes del archivo.", isError = true)

        val song = if (target.isNullOrBlank() || target.equals("actual", true) || target.equals("current", true)) {
            ctx.playbackController.uiState.value.currentSong
                ?: return CommandResult("No hay ninguna canción reproduciéndose. Pasa un ID: text diag <id>", isError = true)
        } else {
            val id = target.toLongOrNull()
                ?: return CommandResult("ID inválido '$target'. Usa: text diag [id|actual]", isError = true)
            ctx.libraryRepository.getSongById(id)
                ?: return CommandResult("No se encontró ninguna canción con ID $id.", isError = true)
        }

        val diagnostics = AudioHeaderParser.inspectTagDiagnostics(appCtx, Uri.parse(song.uri), song.fileName)
        if (diagnostics.isEmpty()) {
            return CommandResult("Diagnóstico de texto (${song.fileName}): no se encontraron etiquetas legibles.")
        }
        val text = buildString {
            appendLine("Diagnóstico de texto • ${song.title} (#${song.id})")
            appendLine("Archivo: ${song.fileName}")
            diagnostics.forEach { d ->
                val warn = if (d.hasWarning) " [!]" else ""
                appendLine("• [${d.sourceTag}] ${d.fieldLabel}$warn")
                appendLine("  Declarada: ${d.declaredEncoding} | Detectada: ${d.detectedEncoding}")
                if (d.rawHex.isNotBlank()) appendLine("  Hex: ${d.rawHex}")
                appendLine("  Valor: ${d.decodedValue}")
            }
        }.trimEnd()
        return CommandResult(text)
    }

    private suspend fun handleScan(ctx: CommandExecutionContext): CommandResult {
        val reports = ctx.libraryToolsAnalyzer.findEncodingIssuesFromDb()
        if (reports.isEmpty()) {
            return CommandResult("Escaneo completado: sin acentos mal codificados ni mojibake detectado.")
        }
        val recoverable = reports.count { it.hasRecoverable }
        val text = buildString {
            appendLine("Etiquetas sospechosas: ${reports.size} canciones ($recoverable recuperables automáticamente).")
            reports.take(15).forEach { r ->
                appendLine("• #${r.song.id} ${r.song.fileName}")
                r.issues.forEach { issue ->
                    if (issue.isRecoverable) {
                        appendLine("  ${issue.fieldLabel}: ${issue.before} -> ${issue.after}")
                    } else {
                        appendLine("  ${issue.fieldLabel}: ${issue.before} (no recuperable)")
                    }
                }
            }
            if (reports.size > 15) {
                appendLine("… y ${reports.size - 15} canciones más. Usa Herramientas offline -> Acentos para ver todas.")
            }
            append("Ejecuta 'text fix apply' para corregir solo en la app (reversible con 'text fix undo').")
        }
        return CommandResult(text)
    }

    private suspend fun handleFix(action: String?, ctx: CommandExecutionContext): CommandResult {
        return when (action?.lowercase()) {
            null, "status" -> {
                val applied = ctx.libraryRepository.getAppliedTagFixesSnapshot()
                val pending = ctx.settingsRepository.getCurrentSettings().tagTextReviewPending
                val fallback = TextEncodingFixer.activeFallbackEncoding
                CommandResult(
                    "Estado de reparación de texto:\n" +
                        "  Codificación de respaldo: ${fallback.label} (${fallback.key})\n" +
                        "  Arreglos solo en app activos: ${applied.size}\n" +
                        "  Reanálisis tras actualización pendiente: ${if (pending) "sí" else "no"}"
                )
            }
            "apply" -> {
                val reports = ctx.libraryToolsAnalyzer.findEncodingIssuesFromDb()
                    .filter { it.hasRecoverable }
                if (reports.isEmpty()) {
                    return CommandResult("No hay etiquetas recuperables pendientes de reparar.")
                }
                val summary = ctx.libraryRepository.applyAppOnlyTagFixes(reports)
                CommandResult(
                    "Reparación solo en app completada: ${summary.repairedCount} reparadas, " +
                        "${summary.unchangedCount} sin cambios, ${summary.failedCount} fallidas. " +
                        "Usa 'text fix undo' para revertir."
                )
            }
            "undo" -> {
                val restored = ctx.libraryRepository.undoAppOnlyTagFixes()
                if (restored == 0) {
                    CommandResult("No hay arreglos 'solo en la app' guardados para deshacer.")
                } else {
                    CommandResult("Se revirtieron los arreglos de texto en $restored canciones.")
                }
            }
            else -> CommandResult("Subcomando inválido '$action'. Usa: text fix apply|undo|status", isError = true)
        }
    }
}
