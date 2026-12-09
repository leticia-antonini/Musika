package dev.musika.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class StableKeysTest {
    @Test
    fun `repetidos ganham contagem e as chaves são únicas`() {
        val keys = stableKeys(listOf(1L, 2L, 1L, 3L, 1L)) { it }
        assertEquals(listOf("1#1", "2#1", "1#2", "3#1", "1#3"), keys)
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `mover um item preserva a chave dos outros`() {
        val before = stableKeys(listOf(10L, 20L, 30L)) { it }
        val after = stableKeys(listOf(30L, 10L, 20L)) { it }
        assertEquals(before.toSet(), after.toSet())
        assertEquals("30#1", after[0])
    }
}
