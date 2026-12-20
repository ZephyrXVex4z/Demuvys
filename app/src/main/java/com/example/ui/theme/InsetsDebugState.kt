package com.example.ui.theme

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * Estado ligero en memoria para la herramienta opcional "Depurar insets" (Zephyr Lab, modo Experimental).
 * Solo se instancia y provee cuando la superposición está activada.
 */
@Stable
class InsetsDebugState {
    var isImeVisible by mutableStateOf(false)
    var imeBottomDp by mutableFloatStateOf(0f)
    var navBarBottomDp by mutableFloatStateOf(0f)
    var bottomOverlayPaddingDp by mutableFloatStateOf(0f)
    var scaffoldInnerBottomDp by mutableFloatStateOf(0f)
    var miniPlayerHeightDp by mutableFloatStateOf(0f)
    var assistantInputBottomMarginDp by mutableFloatStateOf(0f)

    fun toReportString(): String = String.format(
        Locale.US,
        "MuZicBit Insets Debug\n" +
            "isImeVisible: %s\n" +
            "ime.bottom: %.1f dp\n" +
            "navigationBars.bottom: %.1f dp\n" +
            "LocalBottomOverlayPadding: %.1f dp\n" +
            "Scaffold innerPadding.bottom: %.1f dp\n" +
            "MiniPlayer height: %.1f dp\n" +
            "Assistant input bottom margin: %.1f dp",
        isImeVisible,
        imeBottomDp,
        navBarBottomDp,
        bottomOverlayPaddingDp,
        scaffoldInnerBottomDp,
        miniPlayerHeightDp,
        assistantInputBottomMarginDp
    )
}

val LocalInsetsDebugState = staticCompositionLocalOf<InsetsDebugState?> { null }

@Composable
fun InsetsDebugOverlay(
    state: InsetsDebugState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.90f),
        shape = MaterialTheme.shapes.small,
        tonalElevation = 4.dp,
        modifier = modifier
            .widthIn(max = 260.dp)
            .testTag("insets_debug_overlay")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Insets (${if (state.isImeVisible) "IME ON" else "IME OFF"})",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("MuZicBit Insets", state.toReportString()))
                        Toast.makeText(context, "Valores de insets copiados", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("insets_debug_copy_button")
                ) {
                    Text(
                        text = "Copiar valores",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            InsetsMetricLine("ime.bottom", state.imeBottomDp)
            InsetsMetricLine("navBars.bottom", state.navBarBottomDp)
            InsetsMetricLine("overlayPadding", state.bottomOverlayPaddingDp)
            InsetsMetricLine("innerPadding.b", state.scaffoldInnerBottomDp)
            InsetsMetricLine("miniPlayer.h", state.miniPlayerHeightDp)
            InsetsMetricLine("inputMargin.b", state.assistantInputBottomMarginDp)
        }
    }
}

@Composable
private fun InsetsMetricLine(label: String, valueDp: Float) {
    Text(
        text = String.format(Locale.US, "%-15s %5.1f dp", "$label:", valueDp),
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.onSurface
    )
}
