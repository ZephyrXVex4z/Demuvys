package com.example.terminal

import com.example.experience.CapabilityIds
import com.example.model.RatingKeyHelper
import java.util.Locale

/**
 * Comandos de terminal para calificaciones locales con estrellas:
 * - `rate <1-5|0.5..5|clear|status>`
 * - `ratings <top|stats|export [archivo]>`
 */
object RatingsTerminalCommand {

    fun register(registry: CommandRegistry) {
        registry.register(RateCommand())
        registry.register(RatingsCommand())
    }

    private class RateCommand : TerminalCommand {
        override val name = "rate"
        override val syntax = "rate <1-5|0.5..5|clear|status>"
        override val description = "Califica o quita las estrellas de la canción actual en reproducción."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("1", "2", "3", "4", "5", "4.5", "clear", "status")
                .filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            if (!(ctx.capabilityManager?.isEnabled(CapabilityIds.RATINGS_CORE) ?: true)) {
                return CommandResult("Las calificaciones con estrellas no están habilitadas en este perfil.", isError = true)
            }
            val current = ctx.playbackController.uiState.value.currentSong
                ?: return CommandResult("No hay ninguna canción en reproducción.", isError = true)
            val arg = args.firstOrNull()?.trim()?.lowercase() ?: "status"
            val lookup = ctx.libraryRepository.getRatingLookupSnapshot()
            val currentRating = lookup.ratingFor(current)

            if (arg == "status") {
                val label = if (currentRating > 0f) {
                    "${RatingKeyHelper.formatStars(currentRating)} ★"
                } else {
                    "Sin calificar"
                }
                return CommandResult("${current.title} — ${current.artist}: $label")
            }

            if (arg == "clear" || arg == "off" || arg == "none" || arg == "0" || arg == "quitar") {
                val res = ctx.libraryRepository.rateSong(current, 0f)
                return CommandResult(res.message, isError = !res.success)
            }

            val parsed = arg.replace(',', '.').toFloatOrNull()
                ?: return CommandResult("Valor inválido '$arg'. Uso: $syntax", isError = true)
            if (parsed < 0f || parsed > 5f) {
                return CommandResult("La calificación debe estar entre 0.5 y 5 (o 'clear').", isError = true)
            }

            val settings = ctx.settingsRepository.getCurrentSettings().ratingSettings
            val normalized = RatingKeyHelper.normalizeRatingValue(parsed, settings.allowHalfStars)
            val targetRating = if (RatingKeyHelper.isSameRating(currentRating, normalized)) 0f else normalized
            val res = ctx.libraryRepository.rateSong(current, targetRating)
            return CommandResult(res.message, isError = !res.success)
        }
    }

    private class RatingsCommand : TerminalCommand {
        override val name = "ratings"
        override val syntax = "ratings <top|stats|export [archivo]>"
        override val description = "Muestra estadísticas/ranking de estrellas o exporta las calificaciones offline a JSON."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("stats", "top", "export").filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val sub = args.firstOrNull()?.lowercase() ?: "stats"
            val advancedEnabled = ctx.capabilityManager?.isEnabled(CapabilityIds.RATINGS_ADVANCED) ?: true
            return when (sub) {
                "stats" -> {
                    if (!advancedEnabled) {
                        return CommandResult(
                            "Las estadísticas avanzadas de calificación requieren el modo Avanzado.",
                            isError = true
                        )
                    }
                    val stats = ctx.libraryRepository.getRatingStatsSnapshot()
                    val avgText = if (stats.ratedCount > 0) {
                        String.format(Locale.US, "%.2f ★", stats.averageRating)
                    } else {
                        "—"
                    }
                    val maxBucket = (stats.starBuckets.values.maxOrNull() ?: 1).coerceAtLeast(1)
                    val out = buildString {
                        appendLine("=== Estadísticas de calificaciones ===")
                        appendLine("• Calificadas: ${stats.ratedCount} / ${stats.totalSongs} (${stats.unratedCount} sin calificar)")
                        appendLine("• Media global: $avgText")
                        for (star in 5 downTo 1) {
                            val count = stats.starBuckets[star] ?: 0
                            val bars = ((count.toFloat() / maxBucket) * 12f).toInt().coerceIn(0, 12)
                            appendLine("  $star★ [${"█".repeat(bars)}${"░".repeat(12 - bars)}] $count")
                        }
                    }.trimEnd()
                    CommandResult(out)
                }

                "top" -> {
                    if (!advancedEnabled) {
                        return CommandResult(
                            "El ranking de mejor calificadas requiere el modo Avanzado.",
                            isError = true
                        )
                    }
                    val stats = ctx.libraryRepository.getRatingStatsSnapshot()
                    if (stats.topRatedSongs.isEmpty()) {
                        return CommandResult("Aún no tienes canciones calificadas.")
                    }
                    val out = buildString {
                        appendLine("=== Mejor calificadas (${stats.topRatedSongs.size}) ===")
                        stats.topRatedSongs.take(15).forEachIndexed { idx, (song, rating) ->
                            appendLine("${idx + 1}. [${RatingKeyHelper.formatStars(rating.rating)} ★] ${song.title} — ${song.artist}")
                        }
                    }.trimEnd()
                    CommandResult(out)
                }

                "export" -> {
                    val fileName = args.drop(1).firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                        ?: "ratings_export.json"
                    val json = ctx.libraryRepository.exportRatingsJson()
                    val file = ctx.backupManager.exportTextToLocalFile(fileName, json)
                    val count = ctx.libraryRepository.getRatingStatsSnapshot().ratedCount
                    CommandResult("Exportadas $count calificaciones en: ${file.absolutePath}")
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }
    }
}
