// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.terminal

import com.example.BuildConfig
import com.example.model.LicenseCatalog
import com.example.model.OFFLINE_OPTIONAL_DISCLOSURE

/**
 * Comandos `about` y `license` de Demuvys Shell para mostrar créditos propietarios
 * y textos legales offline sin acceder a la red.
 */
object LicenseAndAboutCommands {

    fun registerAll(registry: CommandRegistry) {
        registry.register(AboutCommand())
        registry.register(LicenseCommand())
    }

    private class AboutCommand : TerminalCommand {
        override val name = "about"
        override val syntax = "about"
        override val description = "Muestra la versión de Demuvys, créditos y aviso de software propietario."

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            val text = buildString {
                appendLine("=== Demuvys v${BuildConfig.VERSION_NAME} ===")
                appendLine(LicenseCatalog.CREDITS_MAKER)
                appendLine(LicenseCatalog.COPYRIGHT_LINE)
                appendLine("Modelo de licencia: Software propietario (distribución exclusiva desde el sitio web oficial).")
                appendLine("Privacidad de red: $OFFLINE_OPTIONAL_DISCLOSURE")
                appendLine("Motor de audio: Media3 AudioSink 32-bit Float + DSP paramétrico propio.")
                appendLine("Tipografías y bibliotecas de terceros: ${LicenseCatalog.allThirdPartyNotices.size} avisos registrados offline.")
                append("Usa `license` para leer la licencia de Demuvys o `license third-party` para listar componentes de terceros.")
            }
            return CommandResult(text)
        }
    }

    private class LicenseCommand : TerminalCommand {
        override val name = "license"
        override val syntax = "license [third-party | fonts]"
        override val description = "Muestra la licencia propietaria de Demuvys o los avisos legales de terceros."

        override fun autocomplete(args: List<String>): List<String> = when (args.size) {
            1 -> listOf("third-party", "fonts").filter { it.startsWith(args[0].lowercase()) }
            else -> emptyList()
        }

        override suspend fun execute(args: List<String>, ctx: CommandExecutionContext): CommandResult {
            return when (args.firstOrNull()?.lowercase()) {
                "third-party", "thirdparty", "libs", "terceros" -> {
                    val body = buildString {
                        appendLine("=== Licencias de terceros de Demuvys v${BuildConfig.VERSION_NAME} ===")
                        LicenseCatalog.libraryNotices.forEach { notice ->
                            appendLine("• ${notice.name} (${notice.version}) — ${notice.licenseName}")
                        }
                        appendLine()
                        appendLine("=== Tipografías incluidas ===")
                        LicenseCatalog.fontNotices.forEach { notice ->
                            appendLine("• ${notice.name} (${notice.version}) — ${notice.licenseName}")
                        }
                    }.trimEnd()
                    CommandResult(body)
                }

                "fonts", "fuentes" -> {
                    val body = buildString {
                        appendLine("=== Licencias tipográficas incluidas ===")
                        LicenseCatalog.fontNotices.forEach { notice ->
                            appendLine("• ${notice.name} (${notice.version}) — ${notice.licenseName}")
                        }
                    }.trimEnd()
                    CommandResult(body)
                }

                null, "demuvys", "muzicbit", "eula", "proprietary" -> {
                    val raw = LicenseCatalog.loadProprietaryLicenseText(ctx.appContext)
                    CommandResult(raw)
                }

                else -> CommandResult(
                    "Subopción no reconocida '${args.first()}'. Uso: $syntax",
                    isError = true
                )
            }
        }
    }
}
