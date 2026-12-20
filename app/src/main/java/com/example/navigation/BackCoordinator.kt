package com.example.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Prioridad estricta de consumo del botón/gesto Atrás (de más específico a más general).
 */
enum class BackPriority(val level: Int) {
    ROOT_STACK(0),
    LIBRARY_TAB(1),
    SCREEN_INTERNAL(2),
    LASTFM_OVERLAY(3),
    NOW_PLAYING(4),
    DRAWER(5),
    SHEET_DIALOG_MENU(6)
}

/**
 * Registro centralizado para evitar depender del orden de composición de los `BackHandler`.
 * Cada pantalla, hoja o menú reporta si actualmente consume el atrás.
 */
@Stable
class BackCoordinator {
    private data class Entry(
        val priority: BackPriority,
        val handler: () -> Unit
    )

    private val activeEntries = mutableStateMapOf<String, Entry>()

    fun register(key: String, priority: BackPriority, handler: () -> Unit) {
        activeEntries[key] = Entry(priority = priority, handler = handler)
    }

    fun unregister(key: String) {
        activeEntries.remove(key)
    }

    fun hasActiveConsumerAbove(priority: BackPriority): Boolean =
        activeEntries.values.any { it.priority.level > priority.level }

    fun highestActivePriority(): BackPriority? =
        activeEntries.values.maxByOrNull { it.priority.level }?.priority

    fun consumeHighest(): Boolean {
        val target = activeEntries.values.maxByOrNull { it.priority.level } ?: return false
        target.handler()
        return true
    }
}

val LocalBackCoordinator = staticCompositionLocalOf<BackCoordinator?> { null }

/**
 * Registra un consumidor activo mientras [enabled] sea true y lo libera automáticamente al salir.
 */
@Composable
fun RegisterBackConsumer(
    key: String,
    priority: BackPriority,
    enabled: Boolean,
    onBack: () -> Unit
) {
    val coordinator = LocalBackCoordinator.current ?: return
    val currentOnBack by rememberUpdatedState(onBack)
    DisposableEffect(coordinator, key, priority, enabled) {
        if (enabled) {
            coordinator.register(key = key, priority = priority) { currentOnBack() }
        } else {
            coordinator.unregister(key)
        }
        onDispose {
            coordinator.unregister(key)
        }
    }
}

/**
 * Información de navegación raíz para mostrar el botón "Volver" en todas las barras superiores
 * de secciones distintas de la Biblioteca.
 */
@Stable
data class SectionNavigationState(
    val showBackButton: Boolean = false,
    val previousSectionLabel: String = "Biblioteca",
    val onBack: () -> Unit = {},
    val onGoHome: () -> Unit = {}
)

val LocalSectionNavigation = staticCompositionLocalOf { SectionNavigationState() }
