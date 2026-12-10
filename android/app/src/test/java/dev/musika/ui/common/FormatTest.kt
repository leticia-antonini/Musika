package dev.musika.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    @Test fun durations() {
        assertEquals("0:00", formatDuration(0.0))
        assertEquals("2:05", formatDuration(125.9))
        assertEquals("1:02:05", formatDuration(3725.0))
        assertEquals("42 min", formatLongDuration(42 * 60.0 + 10))
        assertEquals("1 h 05 min", formatLongDuration(65 * 60.0))
    }

    @Test fun filterIgnoresAccentsAndCase() {
        assertTrue(matchesFilter("musica", "Música Boa"))
        assertTrue(matchesFilter("  MARÉS ", null, "Marés Distantes"))
        assertTrue(matchesFilter("", "qualquer"))
        assertFalse(matchesFilter("xyz", "Música", null))
    }

    @Test fun pluralAndGreeting() {
        assertEquals("1 música", plural(1, "música", "músicas"))
        assertEquals("3 músicas", plural(3, "música", "músicas"))
        assertEquals("Bom dia,", greeting(8))
        assertEquals("Boa tarde,", greeting(15))
        assertEquals("Boa noite,", greeting(23))
        assertEquals("Boa noite,", greeting(2))
    }
}
