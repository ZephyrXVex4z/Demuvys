package com.example.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.data.memory.UiMemoryStore
import com.example.model.UiMemoryMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

val LocalUiMemoryStore = staticCompositionLocalOf<UiMemoryStore?> { null }

/**
 * Crea y sincroniza un LazyListState con [UiMemoryStore] usando clave estable de elemento visible
 * primero y fallback por índice con clamp. Nunca sobrescribe la posición guardada mientras la lista está vacía.
 */
@Composable
fun rememberRestorableLazyListState(
    screenKey: String,
    itemCount: Int,
    findIndexByKey: (String) -> Int? = { null },
    storeOverride: UiMemoryStore? = null
): LazyListState {
    val store = storeOverride ?: LocalUiMemoryStore.current
    val memoryEnabled = store != null && store.mode != UiMemoryMode.OFF
    val initialAnchor = remember(screenKey, store, memoryEnabled) {
        if (memoryEnabled) store?.getScrollAnchor(screenKey) else null
    }
    val currentItemCount by rememberUpdatedState(itemCount)
    val currentFindIndex by rememberUpdatedState(findIndexByKey)

    val syncTarget = remember(screenKey, initialAnchor) {
        if (initialAnchor != null && itemCount > 0) {
            val resolved = initialAnchor.itemKey
                ?.let { findIndexByKey(it) }
                ?.takeIf { it in 0 until itemCount }
                ?: initialAnchor.index.coerceIn(0, itemCount - 1)
            resolved to initialAnchor.offsetPx.coerceAtLeast(0)
        } else {
            null
        }
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = syncTarget?.first ?: 0,
        initialFirstVisibleItemScrollOffset = syncTarget?.second ?: 0
    )

    var restoreHandled by remember(screenKey, initialAnchor) {
        mutableStateOf(initialAnchor == null || syncTarget != null)
    }
    var userTouchedBeforeRestore by remember(screenKey, initialAnchor) {
        mutableStateOf(false)
    }
    var suppressNextDisposeSave by remember(screenKey) { mutableStateOf(false) }

    LaunchedEffect(listState, screenKey, initialAnchor) {
        if (restoreHandled) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .first { it }
        if (!restoreHandled) {
            userTouchedBeforeRestore = true
            restoreHandled = true
        }
    }

    LaunchedEffect(screenKey, initialAnchor, listState) {
        if (restoreHandled) return@LaunchedEffect
        val anchor = initialAnchor ?: run {
            restoreHandled = true
            return@LaunchedEffect
        }
        val count = snapshotFlow { currentItemCount }.first { it > 0 }
        if (!userTouchedBeforeRestore && !listState.isScrollInProgress) {
            val resolved = anchor.itemKey
                ?.let { currentFindIndex(it) }
                ?.takeIf { it in 0 until count }
                ?: anchor.index.coerceIn(0, count - 1)
            listState.scrollToItem(resolved, anchor.offsetPx.coerceAtLeast(0))
        }
        restoreHandled = true
    }

    LaunchedEffect(listState, screenKey, store, memoryEnabled) {
        if (!memoryEnabled || store == null) return@LaunchedEffect
        snapshotFlow {
            val firstKey = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key?.toString()
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                firstKey
            )
        }
            .distinctUntilChanged()
            .collectLatest { (idx, offset, itemKey) ->
                if (!restoreHandled && currentItemCount == 0) return@collectLatest
                delay(350L)
                if (currentItemCount > 0 || idx > 0 || offset > 0) {
                    store.saveScrollAnchor(
                        screenKey = screenKey,
                        itemKey = itemKey,
                        index = idx,
                        offsetPx = offset
                    )
                }
            }
    }

    DisposableEffect(listState, screenKey, store, memoryEnabled) {
        onDispose {
            if (memoryEnabled && store != null && !suppressNextDisposeSave) {
                if (restoreHandled || currentItemCount > 0) {
                    val firstKey = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key?.toString()
                    store.saveScrollAnchor(
                        screenKey = screenKey,
                        itemKey = firstKey,
                        index = listState.firstVisibleItemIndex,
                        offsetPx = listState.firstVisibleItemScrollOffset
                    )
                }
            }
            suppressNextDisposeSave = false
        }
    }

    return listState
}

/**
 * Versión de [rememberRestorableLazyListState] para cuadrículas [LazyGridState].
 */
@Composable
fun rememberRestorableLazyGridState(
    screenKey: String,
    itemCount: Int,
    findIndexByKey: (String) -> Int? = { null },
    storeOverride: UiMemoryStore? = null
): LazyGridState {
    val store = storeOverride ?: LocalUiMemoryStore.current
    val memoryEnabled = store != null && store.mode != UiMemoryMode.OFF
    val initialAnchor = remember(screenKey, store, memoryEnabled) {
        if (memoryEnabled) store?.getScrollAnchor(screenKey) else null
    }
    val currentItemCount by rememberUpdatedState(itemCount)
    val currentFindIndex by rememberUpdatedState(findIndexByKey)

    val syncTarget = remember(screenKey, initialAnchor) {
        if (initialAnchor != null && itemCount > 0) {
            val resolved = initialAnchor.itemKey
                ?.let { findIndexByKey(it) }
                ?.takeIf { it in 0 until itemCount }
                ?: initialAnchor.index.coerceIn(0, itemCount - 1)
            resolved to initialAnchor.offsetPx.coerceAtLeast(0)
        } else {
            null
        }
    }

    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = syncTarget?.first ?: 0,
        initialFirstVisibleItemScrollOffset = syncTarget?.second ?: 0
    )

    var restoreHandled by remember(screenKey, initialAnchor) {
        mutableStateOf(initialAnchor == null || syncTarget != null)
    }
    var userTouchedBeforeRestore by remember(screenKey, initialAnchor) {
        mutableStateOf(false)
    }

    LaunchedEffect(gridState, screenKey, initialAnchor) {
        if (restoreHandled) return@LaunchedEffect
        snapshotFlow { gridState.isScrollInProgress }
            .first { it }
        if (!restoreHandled) {
            userTouchedBeforeRestore = true
            restoreHandled = true
        }
    }

    LaunchedEffect(screenKey, initialAnchor, gridState) {
        if (restoreHandled) return@LaunchedEffect
        val anchor = initialAnchor ?: run {
            restoreHandled = true
            return@LaunchedEffect
        }
        val count = snapshotFlow { currentItemCount }.first { it > 0 }
        if (!userTouchedBeforeRestore && !gridState.isScrollInProgress) {
            val resolved = anchor.itemKey
                ?.let { currentFindIndex(it) }
                ?.takeIf { it in 0 until count }
                ?: anchor.index.coerceIn(0, count - 1)
            gridState.scrollToItem(resolved, anchor.offsetPx.coerceAtLeast(0))
        }
        restoreHandled = true
    }

    LaunchedEffect(gridState, screenKey, store, memoryEnabled) {
        if (!memoryEnabled || store == null) return@LaunchedEffect
        snapshotFlow {
            val firstKey = gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.key?.toString()
            Triple(
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset,
                firstKey
            )
        }
            .distinctUntilChanged()
            .collectLatest { (idx, offset, itemKey) ->
                if (!restoreHandled && currentItemCount == 0) return@collectLatest
                delay(350L)
                if (currentItemCount > 0 || idx > 0 || offset > 0) {
                    store.saveScrollAnchor(
                        screenKey = screenKey,
                        itemKey = itemKey,
                        index = idx,
                        offsetPx = offset
                    )
                }
            }
    }

    DisposableEffect(gridState, screenKey, store, memoryEnabled) {
        onDispose {
            if (memoryEnabled && store != null && (restoreHandled || currentItemCount > 0)) {
                val firstKey = gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.key?.toString()
                store.saveScrollAnchor(
                    screenKey = screenKey,
                    itemKey = firstKey,
                    index = gridState.firstVisibleItemIndex,
                    offsetPx = gridState.firstVisibleItemScrollOffset
                )
            }
        }
    }

    return gridState
}

/**
 * Crea y sincroniza un [ScrollState] lineal (Column/verticalScroll) con [UiMemoryStore].
 */
@Composable
fun rememberRestorableScrollState(
    screenKey: String,
    storeOverride: UiMemoryStore? = null
): ScrollState {
    val store = storeOverride ?: LocalUiMemoryStore.current
    val memoryEnabled = store != null && store.mode != UiMemoryMode.OFF
    val initialOffset = remember(screenKey, store, memoryEnabled) {
        if (memoryEnabled) store?.getScrollAnchor(screenKey)?.offsetPx?.coerceAtLeast(0) ?: 0 else 0
    }
    val scrollState = rememberScrollState(initial = initialOffset)

    LaunchedEffect(scrollState, screenKey, store, memoryEnabled) {
        if (!memoryEnabled || store == null) return@LaunchedEffect
        snapshotFlow { scrollState.value }
            .distinctUntilChanged()
            .collectLatest { offset ->
                delay(350L)
                store.saveScrollAnchor(
                    screenKey = screenKey,
                    itemKey = null,
                    index = 0,
                    offsetPx = offset
                )
            }
    }

    DisposableEffect(scrollState, screenKey, store, memoryEnabled) {
        onDispose {
            if (memoryEnabled && store != null) {
                store.saveScrollAnchor(
                    screenKey = screenKey,
                    itemKey = null,
                    index = 0,
                    offsetPx = scrollState.value
                )
            }
        }
    }

    return scrollState
}

suspend fun scrollToTopAndClearMemory(
    listState: LazyListState,
    store: UiMemoryStore?,
    screenKey: String,
    animate: Boolean = true
) {
    store?.clearScrollAnchor(screenKey)
    if (animate) {
        runCatching { listState.animateScrollToItem(0, 0) }
            .onFailure { listState.scrollToItem(0, 0) }
    } else {
        listState.scrollToItem(0, 0)
    }
    store?.clearScrollAnchor(screenKey)
}

suspend fun scrollToTopAndClearMemory(
    gridState: LazyGridState,
    store: UiMemoryStore?,
    screenKey: String,
    animate: Boolean = true
) {
    store?.clearScrollAnchor(screenKey)
    if (animate) {
        runCatching { gridState.animateScrollToItem(0, 0) }
            .onFailure { gridState.scrollToItem(0, 0) }
    } else {
        gridState.scrollToItem(0, 0)
    }
    store?.clearScrollAnchor(screenKey)
}

suspend fun scrollToTopAndClearMemory(
    scrollState: ScrollState,
    store: UiMemoryStore?,
    screenKey: String,
    animate: Boolean = true
) {
    store?.clearScrollAnchor(screenKey)
    if (animate) {
        runCatching { scrollState.animateScrollTo(0) }
            .onFailure { scrollState.scrollTo(0) }
    } else {
        scrollState.scrollTo(0)
    }
    store?.clearScrollAnchor(screenKey)
}
