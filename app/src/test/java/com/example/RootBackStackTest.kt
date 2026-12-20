package com.example

import com.example.navigation.BackCoordinator
import com.example.navigation.BackPriority
import com.example.navigation.RootBackStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootBackStackTest {

    @Test
    fun `push agrega seccion anterior sin duplicados consecutivos`() {
        val stack = RootBackStack()
        stack.push(previousRoute = "library", targetRoute = "assistant")
        stack.push(previousRoute = "assistant", targetRoute = "assistant")
        stack.push(previousRoute = "assistant", targetRoute = "settings")

        assertEquals(listOf("library", "assistant"), stack.entries())
        assertEquals("assistant", stack.peek())
    }

    @Test
    fun `volver a una seccion ya visitada recorta el historial sin ciclos`() {
        val stack = RootBackStack()
        // Biblioteca -> Asistente -> Biblioteca
        stack.push("library", "assistant")
        stack.push("assistant", "library")
        assertTrue(stack.isEmpty)
        assertNull(stack.peek())

        // Biblioteca -> Ajustes -> Asistente -> Ajustes
        stack.push("library", "settings")
        stack.push("settings", "assistant")
        stack.push("assistant", "settings")
        assertEquals(listOf("library"), stack.entries())
    }

    @Test
    fun `limita la pila a 10 entradas descartando las mas antiguas`() {
        val stack = RootBackStack(maxEntries = 10)
        for (i in 0 until 15) {
            stack.push(previousRoute = "s$i", targetRoute = "s${i + 1}")
        }
        assertEquals(10, stack.size)
        assertEquals(listOf("s5", "s6", "s7", "s8", "s9", "s10", "s11", "s12", "s13", "s14"), stack.entries())
    }

    @Test
    fun `encode y decode restauran estado y filtran entradas vacias o repetidas`() {
        val original = RootBackStack()
        original.push("library", "assistant")
        original.push("assistant", "equalizer")
        original.push("equalizer", "settings")

        val encoded = original.encode()
        val restored = RootBackStack.decode(encoded)
        assertEquals(listOf("library", "assistant", "equalizer"), restored.entries())

        val cleaned = RootBackStack.decode("library, ,library,assistant,assistant,settings")
        assertEquals(listOf("library", "assistant", "settings"), cleaned.entries())

        assertTrue(RootBackStack.decode("").isEmpty)
        assertTrue(RootBackStack.decode(null).isEmpty)
    }

    @Test
    fun `pop y clear funcionan correctamente`() {
        val stack = RootBackStack()
        stack.push("library", "equalizer")
        stack.push("equalizer", "terminal")

        assertEquals("equalizer", stack.pop())
        assertEquals("library", stack.pop())
        assertNull(stack.pop())

        stack.push("library", "settings")
        stack.clear()
        assertTrue(stack.isEmpty)
    }

    @Test
    fun `BackCoordinator respeta prioridad estricta independiente del orden de registro`() {
        val coordinator = BackCoordinator()
        val called = mutableListOf<String>()

        coordinator.register("internal", BackPriority.SCREEN_INTERNAL) { called.add("internal") }
        coordinator.register("sheet", BackPriority.SHEET_DIALOG_MENU) { called.add("sheet") }
        coordinator.register("drawer", BackPriority.DRAWER) { called.add("drawer") }
        coordinator.register("tab", BackPriority.LIBRARY_TAB) { called.add("tab") }

        assertTrue(coordinator.hasActiveConsumerAbove(BackPriority.ROOT_STACK))
        assertEquals(BackPriority.SHEET_DIALOG_MENU, coordinator.highestActivePriority())

        coordinator.consumeHighest()
        assertEquals(listOf("sheet"), called)

        coordinator.unregister("sheet")
        coordinator.consumeHighest()
        assertEquals(listOf("sheet", "drawer"), called)

        coordinator.unregister("drawer")
        coordinator.unregister("internal")
        assertTrue(coordinator.hasActiveConsumerAbove(BackPriority.ROOT_STACK))
        coordinator.unregister("tab")
        assertFalse(coordinator.hasActiveConsumerAbove(BackPriority.ROOT_STACK))
    }
}
