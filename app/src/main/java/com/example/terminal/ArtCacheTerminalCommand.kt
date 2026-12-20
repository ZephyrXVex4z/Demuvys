package com.example.terminal

import com.example.ZephyrApp
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.ArtworkCacheMetrics
import com.example.data.coil.AudioArtworkFetcher
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * Comando de terminal `art cache <stats|clear|size <MB>>` para inspeccionar y ajustar
 * la caché de portadas (RAM + disco LRU + caché negativa).
 */
class ArtCacheTerminalCommand : TerminalCommand {
    override val name = "art"
    override val syntax = "art cache <stats|clear|size <MB>>"
    override val description = "Muestra estadísticas, vacía o ajusta el límite en disco de la caché de portadas."

    override fun autocomplete(args: List<String>): List<String> = when (args.size) {
        1 -> listOf("cache").filter { it.startsWith(args[0].lowercase()) }
        2 -> if (args[0].equals("cache", ignoreCase = true)) {
            listOf("stats", "clear", "size").filter { it.startsWith(args[1].lowercase()) }
        } else emptyList()
        3 -> if (args[0].equals("cache", ignoreCase = true) && args[1].equals("size", ignoreCase = true)) {
            listOf("50", "100", "200", "300", "500").filter { it.startsWith(args[2]) }
        } else emptyList()
        else -> emptyList()
    }

    override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
        val sub = args.getOrNull(0)?.lowercase()
        val action = args.getOrNull(1)?.lowercase()
        if (sub != "cache" || action == null) {
            return CommandResult("Uso: $syntax", isError = true)
        }
        val appCtx = ctx.appContext?.applicationContext
            ?: return CommandResult("Contexto de aplicación no disponible para la caché de portadas.", isError = true)
        return when (action) {
            "stats", "status", "info" -> {
                val snap = ArtworkCacheMetrics.snapshot(appCtx)
                val diskMb = snap.diskBytes / (1024.0 * 1024.0)
                val maxMb = snap.maxDiskBytes / (1024.0 * 1024.0)
                val text = buildString {
                    appendLine("Caché de portadas:")
                    appendLine(
                        String.format(
                            Locale.US,
                            "  RAM: %d%% | Aciertos: %d | Fallos: %d (%.1f%% acierto)",
                            snap.memoryPercent,
                            snap.memoryHits,
                            snap.memoryMisses,
                            snap.memoryHitRatePercent
                        )
                    )
                    appendLine(
                        String.format(
                            Locale.US,
                            "  Disco: %.2f / %.0f MB | Miniaturas: %d | Negativas (.none): %d",
                            diskMb,
                            maxMb,
                            snap.thumbnailFileCount,
                            snap.negativeEntryCount
                        )
                    )
                    appendLine(
                        String.format(
                            Locale.US,
                            "  Lecturas disco: %d aciertos (%d negativas) | %d fallos (%.1f%% acierto)",
                            snap.diskHits,
                            snap.negativeHits,
                            snap.diskMisses,
                            snap.diskHitRatePercent
                        )
                    )
                    append(
                        String.format(
                            Locale.US,
                            "  Extracciones: %d total | %.1f ms prom | %.0f / min",
                            snap.totalExtractions,
                            snap.avgExtractionMs,
                            snap.extractionsPerMinute
                        )
                    )
                }
                CommandResult(text)
            }

            "clear", "vaciar", "clean" -> {
                AudioArtworkFetcher.clearAllArtworkCache(appCtx)
                CommandResult("Caché de portadas (RAM, disco y métricas) vaciada.")
            }

            "size" -> {
                val mbRaw = args.getOrNull(2)?.toIntOrNull()
                    ?: return CommandResult("Uso: art cache size <20..1024>", isError = true)
                val safeMb = mbRaw.coerceIn(20, 1024)
                val current = ctx.settingsRepository.settingsFlow.first()
                ctx.settingsRepository.setArtworkDiskCacheMb(safeMb)
                ZephyrApp.rebuildImageLoader(
                    context = appCtx,
                    memoryPercent = current.artworkMemoryCacheMode.percent,
                    diskMaxMb = safeMb
                )
                AudioArtworkFetcher.setDiskCacheMaxBytes(appCtx, safeMb * 1024L * 1024L)
                val afterMb = ArtworkCacheEngine.computeDiskStats(appCtx).totalBytes / (1024.0 * 1024.0)
                CommandResult(
                    String.format(
                        Locale.US,
                        "Límite de caché en disco ajustado a %d MB (uso actual: %.2f MB).",
                        safeMb,
                        afterMb
                    )
                )
            }

            else -> CommandResult("Subcomando inválido '$action'. Usa: $syntax", isError = true)
        }
    }
}
