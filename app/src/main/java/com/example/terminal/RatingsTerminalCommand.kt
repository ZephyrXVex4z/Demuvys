package com.example.terminal

import com.example.experience.CapabilityIds
import com.example.model.ONLINE_RATINGS_ATTRIBUTION_NOTICE
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingSource
import com.example.model.RatingKeyHelper
import java.util.Locale

/**
 * Comandos de terminal para calificaciones con estrellas y valoraciones online opcionales:
 * - `rate <1-5|0.5..5|clear|status>`
 * - `rating <online <on|off|status|musicbrainz|lastfm|discogs|ttl <días>|clear-cache|refresh>|1-5|clear|status>`
 * - `ratings <top|stats|export [archivo]|refresh [all|cancel|status]>`
 */
object RatingsTerminalCommand {

    fun register(registry: CommandRegistry) {
        registry.register(RateCommand())
        registry.register(RatingCommand())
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

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult =
            executeLocalRate(args, syntax, ctx)
    }

    private class RatingCommand : TerminalCommand {
        override val name = "rating"
        override val syntax = "rating <online <on|off|status|musicbrainz|lastfm|discogs|ttl <días>|clear-cache|refresh>|1-5|clear|status>"
        override val description = "Gestiona valoraciones online opcionales (MusicBrainz/Last.fm/Discogs) o califica la pista actual."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("online", "status", "1", "2", "3", "4", "5", "clear")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("online", ignoreCase = true)) {
                listOf("status", "on", "off", "musicbrainz", "lastfm", "discogs", "ttl", "clear-cache", "refresh")
                    .filter { it.startsWith(args[1].lowercase()) }
            } else {
                emptyList()
            }
            3 -> if (args[0].equals("online", ignoreCase = true)) {
                when (args[1].lowercase()) {
                    "musicbrainz", "lastfm", "discogs" -> listOf("on", "off", "fetch")
                        .filter { it.startsWith(args[2].lowercase()) }
                    "ttl" -> listOf("7", "30", "90").filter { it.startsWith(args[2]) }
                    else -> emptyList()
                }
            } else {
                emptyList()
            }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val first = args.firstOrNull()?.trim()?.lowercase() ?: "online"
            if (first != "online") {
                return executeLocalRate(args, syntax, ctx)
            }

            if (!(ctx.capabilityManager?.isEnabled(CapabilityIds.RATINGS_ONLINE) ?: true)) {
                return CommandResult(
                    "Las valoraciones online requieren el modo Avanzado (o reactivar el plugin 'ratings_online').",
                    isError = true
                )
            }
            val repo = ctx.onlineRatingsRepository
                ?: return CommandResult("Repositorio de valoraciones online no disponible.", isError = true)

            val sub = args.getOrNull(1)?.trim()?.lowercase() ?: "status"
            val subArg = args.getOrNull(2)?.trim()?.lowercase()

            return when (sub) {
                "on", "enable", "activar" -> {
                    ctx.settingsRepository.setOnlineRatingsEnabled(true)
                    CommandResult("Valoraciones online activadas. Se respeta caché local y límite 1 req/s.")
                }

                "off", "disable", "desactivar" -> {
                    ctx.settingsRepository.setOnlineRatingsEnabled(false)
                    repo.cancelLibraryRefresh()
                    CommandResult("Valoraciones online desactivadas (0 peticiones HTTP; caché previa conservada).")
                }

                "status" -> {
                    val settings = ctx.settingsRepository.getCurrentSettings().onlineRatingSettings
                    val cachedCount = repo.getCachedSnapshot().size
                    val current = ctx.playbackController.uiState.value.currentSong
                    val sb = StringBuilder()
                    sb.appendLine("=== Valoraciones y Popularidad Online ===")
                    sb.appendLine("• Estado: ${if (settings.enabled) "ACTIVADO" else "DESACTIVADO (por defecto)"}")
                    sb.appendLine("• Solo Wi-Fi: ${if (settings.wifiOnly) "Sí" else "No"} • TTL caché: ${settings.cacheTtlDays} días ($cachedCount entradas)")
                    sb.appendLine(
                        "• Fuentes: MusicBrainz=${if (settings.musicBrainzEnabled) "ON" else "OFF"}, " +
                            "Last.fm=${if (settings.lastFmEnabled) "ON" else "OFF"}, " +
                            "Discogs=${if (settings.discogsEnabled) "ON" else "OFF"} " +
                            "(token ${if (repo.discogsCredentialStatus.value.hasToken) "guardado" else "no configurado"})"
                    )
                    if (current != null) {
                        val userRating = ctx.libraryRepository.getRatingLookupSnapshot().ratingFor(current)
                        val userLabel = if (userRating > 0f) "${RatingKeyHelper.formatStars(userRating)} ★" else "Sin calificar"
                        val cached = repo.getCachedRecord(OnlineRatingKeyHelper.songCacheKey(current))
                        sb.appendLine("• Pista actual: ${current.title} — ${current.artist}")
                        sb.appendLine("  Tu calificación: $userLabel")
                        sb.appendLine("  MusicBrainz: ${cached?.mbRating?.let { String.format(Locale.US, "%.1f ★ (%d votos)", it, cached.mbVoteCount) } ?: "Sin datos"}")
                        sb.appendLine("  Discogs: ${cached?.discogsRating?.let { String.format(Locale.US, "%.1f ★ (%d votos)", it, cached.discogsVoteCount) } ?: "Sin datos"}")
                        val pop = if (cached?.hasLastFmPopularity == true) {
                            "${OnlineRatingKeyHelper.formatCompactCount(cached.lastFmListeners)} oyentes / ${OnlineRatingKeyHelper.formatCompactCount(cached.lastFmPlayCount)} reprod."
                        } else {
                            "Sin datos"
                        }
                        sb.appendLine("  Last.fm Popularidad: $pop")
                    }
                    sb.append("• $ONLINE_RATINGS_ATTRIBUTION_NOTICE")
                    CommandResult(sb.toString())
                }

                "musicbrainz", "mb" -> handleSourceAction(
                    source = OnlineRatingSource.MUSICBRAINZ,
                    subArg = subArg,
                    ctx = ctx,
                    repo = repo
                )

                "lastfm", "lfm" -> handleSourceAction(
                    source = OnlineRatingSource.LASTFM,
                    subArg = subArg,
                    ctx = ctx,
                    repo = repo
                )

                "discogs", "dc" -> handleSourceAction(
                    source = OnlineRatingSource.DISCOGS,
                    subArg = subArg,
                    ctx = ctx,
                    repo = repo
                )

                "ttl" -> {
                    val days = subArg?.toIntOrNull()
                        ?: return CommandResult("Uso: rating online ttl <días (1..365)>", isError = true)
                    if (days !in 1..365) {
                        return CommandResult("El TTL debe estar entre 1 y 365 días.", isError = true)
                    }
                    ctx.settingsRepository.updateOnlineRatingSettings { it.copy(cacheTtlDays = days) }
                    CommandResult("TTL de caché de valoraciones online ajustado a $days días.")
                }

                "wifi" -> {
                    val flag = when (subArg) {
                        "on", "true", "si", "sí" -> true
                        "off", "false", "no" -> false
                        else -> return CommandResult("Uso: rating online wifi <on|off>", isError = true)
                    }
                    ctx.settingsRepository.updateOnlineRatingSettings { it.copy(wifiOnly = flag) }
                    CommandResult("Solo Wi-Fi para valoraciones online: ${if (flag) "ACTIVADO" else "DESACTIVADO"}.")
                }

                "clear-cache", "clear" -> {
                    repo.clearCache()
                    CommandResult("Caché local de valoraciones online vaciada.")
                }

                "refresh" -> {
                    val current = ctx.playbackController.uiState.value.currentSong
                        ?: return CommandResult("No hay ninguna canción en reproducción para consultar.", isError = true)
                    val res = repo.getOrFetchSongRating(current, forceRefresh = true)
                    if (res.networkSkippedReason != null && res.record == null) {
                        return CommandResult(res.networkSkippedReason, isError = true)
                    }
                    val rec = res.record
                    val summary = if (rec != null) {
                        "MB=${rec.mbRating?.let { String.format(Locale.US, "%.1f★ (%d)", it, rec.mbVoteCount) } ?: "Sin datos"}, " +
                            "Discogs=${rec.discogsRating?.let { String.format(Locale.US, "%.1f★ (%d)", it, rec.discogsVoteCount) } ?: "Sin datos"}, " +
                            "Last.fm=${rec.lastFmListeners?.let { OnlineRatingKeyHelper.formatCompactCount(it) + " oyentes" } ?: "Sin datos"}"
                    } else {
                        "Sin datos"
                    }
                    CommandResult("${current.title}: $summary")
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }

        private suspend fun handleSourceAction(
            source: OnlineRatingSource,
            subArg: String?,
            ctx: CommandExecutionContext,
            repo: com.example.data.repository.OnlineRatingsRepository
        ): CommandResult {
            when (subArg) {
                "on", "enable" -> {
                    ctx.settingsRepository.updateOnlineRatingSettings { s ->
                        when (source) {
                            OnlineRatingSource.MUSICBRAINZ -> s.copy(musicBrainzEnabled = true)
                            OnlineRatingSource.LASTFM -> s.copy(lastFmEnabled = true)
                            OnlineRatingSource.DISCOGS -> s.copy(discogsEnabled = true)
                        }
                    }
                    return CommandResult("${source.label} habilitado como fuente de valoraciones online.")
                }
                "off", "disable" -> {
                    ctx.settingsRepository.updateOnlineRatingSettings { s ->
                        when (source) {
                            OnlineRatingSource.MUSICBRAINZ -> s.copy(musicBrainzEnabled = false)
                            OnlineRatingSource.LASTFM -> s.copy(lastFmEnabled = false)
                            OnlineRatingSource.DISCOGS -> s.copy(discogsEnabled = false)
                        }
                    }
                    return CommandResult("${source.label} deshabilitado como fuente de valoraciones online.")
                }
            }

            val current = ctx.playbackController.uiState.value.currentSong
                ?: return CommandResult(
                    "Indica 'on'/'off' o reproduce una canción para consultar ${source.label}.",
                    isError = true
                )
            val result = repo.getOrFetchSongRating(
                song = current,
                forceRefresh = true,
                onlySources = setOf(source)
            )
            if (result.networkSkippedReason != null && result.record == null) {
                return CommandResult(result.networkSkippedReason, isError = true)
            }
            val rec = result.record
            val detail = when (source) {
                OnlineRatingSource.MUSICBRAINZ ->
                    rec?.mbRating?.let { String.format(Locale.US, "%.1f ★ (%d votos)", it, rec.mbVoteCount) }
                        ?: "Sin datos"
                OnlineRatingSource.DISCOGS ->
                    rec?.discogsRating?.let { String.format(Locale.US, "%.1f ★ (%d votos)", it, rec.discogsVoteCount) }
                        ?: "Sin datos"
                OnlineRatingSource.LASTFM ->
                    if (rec?.hasLastFmPopularity == true) {
                        "${OnlineRatingKeyHelper.formatCompactCount(rec.lastFmListeners)} oyentes • ${OnlineRatingKeyHelper.formatCompactCount(rec.lastFmPlayCount)} reproducciones"
                    } else {
                        "Sin datos"
                    }
            }
            return CommandResult("${source.label} (${current.title}): $detail")
        }
    }

    private class RatingsCommand : TerminalCommand {
        override val name = "ratings"
        override val syntax = "ratings <top|stats|export [archivo]|refresh [all|cancel|status]>"
        override val description = "Estadísticas offline de estrellas, exportación JSON y actualización online en lote."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("stats", "top", "export", "refresh").filter { it.startsWith(args[0].lowercase()) }
            2 -> if (args[0].equals("refresh", ignoreCase = true)) {
                listOf("all", "cancel", "status").filter { it.startsWith(args[1].lowercase()) }
            } else {
                emptyList()
            }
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

                "refresh" -> {
                    if (!(ctx.capabilityManager?.isEnabled(CapabilityIds.RATINGS_ONLINE) ?: true)) {
                        return CommandResult(
                            "Las valoraciones online requieren el modo Avanzado.",
                            isError = true
                        )
                    }
                    val repo = ctx.onlineRatingsRepository
                        ?: return CommandResult("Repositorio de valoraciones online no disponible.", isError = true)
                    val modeArg = args.getOrNull(1)?.trim()?.lowercase()
                    when (modeArg) {
                        "cancel" -> {
                            repo.cancelLibraryRefresh()
                            CommandResult("Actualización de valoraciones online cancelada.")
                        }
                        "status" -> {
                            val p = repo.libraryRefreshProgress.value
                            val statusText = if (p.isRunning) {
                                "En progreso: ${p.processed}/${p.total} (${p.currentLabel})"
                            } else {
                                p.message.ifBlank { "Inactiva (${repo.getCachedSnapshot().size} entradas en caché)." }
                            }
                            CommandResult(statusText)
                        }
                        else -> {
                            val settings = ctx.settingsRepository.getCurrentSettings().onlineRatingSettings
                            if (!settings.enabled) {
                                return CommandResult(
                                    "Las valoraciones online están desactivadas. Actívalas primero en Ajustes → Servicios o con 'rating online on'.",
                                    isError = true
                                )
                            }
                            val onlyMissing = modeArg != "all" && modeArg != "force"
                            val progress = repo.refreshEntireLibrary(onlyMissingOrExpired = onlyMissing)
                            CommandResult(
                                message = progress.message,
                                isError = progress.processed == 0 && progress.total == 0 && progress.message.contains("Sin conexión", ignoreCase = true)
                            )
                        }
                    }
                }

                else -> CommandResult("Subcomando desconocido '$sub'. Uso: $syntax", isError = true)
            }
        }
    }

    private suspend fun executeLocalRate(
        args: List<String>,
        syntax: String,
        ctx: CommandExecutionContext
    ): CommandResult {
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
