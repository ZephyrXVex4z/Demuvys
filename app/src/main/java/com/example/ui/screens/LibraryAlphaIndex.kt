package com.example.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Índice alfabético (A–Z / #) calculado fuera del hilo principal.
 */
data class AlphaIndexData(
    val letters: List<String> = emptyList(),
    val offsets: Map<String, Int> = emptyMap()
)

fun initialLetterFor(text: String): String {
    val ch = text.trim().firstOrNull()?.uppercaseChar() ?: return "#"
    if (ch == 'Ñ') return "Ñ"
    val normalized = com.example.text.TextEncodingFixer.normalizeForSearch(ch.toString())
        .firstOrNull()?.uppercaseChar() ?: ch
    return if (normalized in 'A'..'Z') normalized.toString() else "#"
}

fun buildAlphaIndexData(names: List<String>): AlphaIndexData {
    if (names.isEmpty()) return AlphaIndexData()
    val map = LinkedHashMap<String, Int>(29)
    for (i in names.indices) {
        val letter = initialLetterFor(names[i])
        if (!map.containsKey(letter)) {
            map[letter] = i
        }
    }
    val orderedLetters = map.keys.sortedWith { a, b ->
        when {
            a == b -> 0
            a == "#" -> 1
            b == "#" -> -1
            a == "Ñ" && b == "N" -> 1
            a == "N" && b == "Ñ" -> -1
            a == "Ñ" -> if (b <= "N") 1 else -1
            b == "Ñ" -> if (a <= "N") -1 else 1
            else -> com.example.text.TextEncodingFixer.spanishCollator().compare(a, b)
        }
    }
    return AlphaIndexData(letters = orderedLetters, offsets = map)
}

/**
 * Calcula [AlphaIndexData] de forma perezosa y en [Dispatchers.Default].
 * Solo se ejecuta cuando [requested] pasa a true (p. ej. al activar el índice rápido o en modo Siempre).
 */
@Composable
fun <T> rememberLazyAlphaIndex(
    items: List<T>,
    requested: Boolean,
    nameSelector: (T) -> String
): AlphaIndexData {
    var data by remember(items) { mutableStateOf(AlphaIndexData()) }
    LaunchedEffect(items, requested) {
        if (!requested || items.size < 60) {
            if (items.size < 60 && data.letters.isNotEmpty()) {
                data = AlphaIndexData()
            }
            return@LaunchedEffect
        }
        val computed = withContext(Dispatchers.Default) {
            val names = ArrayList<String>(items.size)
            for (i in items.indices) {
                names.add(nameSelector(items[i]))
            }
            buildAlphaIndexData(names)
        }
        data = computed
    }
    return data
}
