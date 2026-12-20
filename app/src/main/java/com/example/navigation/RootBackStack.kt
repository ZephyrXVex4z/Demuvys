package com.example.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver

/**
 * Historial acotado de secciones raíz visitadas (`RootDestination.route`).
 *
 * Reglas:
 * - Máximo [MAX_ENTRIES] entradas (descarta las más antiguas).
 * - Sin duplicados consecutivos.
 * - Al volver a una sección que ya está en el historial, recorta hasta ahí para evitar ciclos
 *   (ej. `library -> assistant -> library` deja la pila vacía).
 * - Serializa a cadena separada por comas para sobrevivir a rotación y restauración con `rememberSaveable`.
 */
@Stable
class RootBackStack(
    initialEntries: List<String> = emptyList(),
    val maxEntries: Int = MAX_ENTRIES
) {
    private val _entries = mutableStateListOf<String>().apply {
        addAll(sanitize(initialEntries, maxEntries))
    }

    val size: Int get() = _entries.size

    val isEmpty: Boolean get() = _entries.isEmpty()

    fun entries(): List<String> = _entries.toList()

    fun peek(): String? = _entries.lastOrNull()

    /**
     * Registra la navegación de [previousRoute] hacia [targetRoute].
     * Si [targetRoute] ya existía en el historial, recorta hasta esa entrada (sin dejarla en la pila).
     */
    fun push(previousRoute: String, targetRoute: String) {
        if (previousRoute.isBlank() || targetRoute.isBlank() || previousRoute == targetRoute) return

        val existingIdx = _entries.indexOf(targetRoute)
        if (existingIdx >= 0) {
            while (_entries.size > existingIdx) {
                _entries.removeAt(_entries.lastIndex)
            }
            return
        }

        if (_entries.lastOrNull() != previousRoute) {
            _entries.add(previousRoute)
        }
        while (_entries.size > maxEntries) {
            _entries.removeAt(0)
        }
    }

    fun pop(): String? {
        if (_entries.isEmpty()) return null
        return _entries.removeAt(_entries.lastIndex)
    }

    fun clear() {
        _entries.clear()
    }

    fun encode(): String = _entries.joinToString(DELIMITER)

    companion object {
        const val MAX_ENTRIES = 10
        private const val DELIMITER = ","

        fun decode(raw: String?, maxEntries: Int = MAX_ENTRIES): RootBackStack {
            if (raw.isNullOrBlank()) return RootBackStack(emptyList(), maxEntries)
            val parsed = raw.split(DELIMITER)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            return RootBackStack(parsed, maxEntries)
        }

        private fun sanitize(source: List<String>, maxEntries: Int): List<String> {
            val cleaned = ArrayList<String>(source.size)
            for (route in source) {
                val trimmed = route.trim()
                if (trimmed.isEmpty()) continue
                if (cleaned.lastOrNull() != trimmed) {
                    cleaned.add(trimmed)
                }
            }
            return if (cleaned.size > maxEntries) {
                cleaned.takeLast(maxEntries)
            } else {
                cleaned
            }
        }

        val Saver: Saver<RootBackStack, String> = Saver(
            save = { it.encode() },
            restore = { decode(it) }
        )
    }
}

/**
 * Puente opcional para que los comandos de terminal (`nav back|home|history|clear`)
 * actúen directamente sobre la navegación raíz viva de `MainActivity`.
 */
interface RootNavBridge {
    fun goBack(): String
    fun goHome(): String
    fun historyReport(): String
    fun clearHistory(): String
}
