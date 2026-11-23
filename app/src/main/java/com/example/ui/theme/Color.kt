package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Paleta base Audiophile de Zephyr
val ZephyrCyan = Color(0xFF00E5FF)
val ZephyrViolet = Color(0xFF7C4DFF)
val ZephyrCoral = Color(0xFFFF4081)
val ZephyrAmber = Color(0xFFFFAB40)
val ZephyrEmerald = Color(0xFF00E676)

// Superficies Oscuro
val DarkBackground = Color(0xFF0C0F18)
val DarkSurface = Color(0xFF121624)
val DarkSurfaceVariant = Color(0xFF1B2135)
val DarkOutline = Color(0xFF2B334D)

// Superficies Negro AMOLED (#000000 real)
val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF000000)
val AmoledSurfaceContainer = Color(0xFF0A0C12)
val AmoledSurfaceVariant = Color(0xFF12151E)
val AmoledOutline = Color(0xFF1F2433)

// Superficies Claro
val LightBackground = Color(0xFFF6F8FC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEAEFF8)
val LightOutline = Color(0xFFD0D8E8)

// Colores de consola Terminal
val TerminalBg = Color(0xFF07090E)
val TerminalBorder = Color(0xFF1C2333)
val TerminalGreen = Color(0xFF4ADE80)
val TerminalRed = Color(0xFFFF5370)
val TerminalCyan = Color(0xFF38BDF8)
val TerminalPrompt = Color(0xFFC084FC)

/**
 * Convierte un texto hexadecimal (#RRGGBB) a Color de Compose con respaldo seguro.
 */
fun parseHexColorOrDefault(hex: String, fallback: Color = ZephyrCyan): Color {
    return runCatching {
        val clean = hex.trim().removePrefix("#")
        if (clean.length == 6) {
            Color(("FF$clean").toLong(16))
        } else if (clean.length == 8) {
            Color(clean.toLong(16))
        } else {
            fallback
        }
    }.getOrDefault(fallback)
}
