package dev.musika.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun comparesVersionsNumerically() {
        assertTrue(Updater.isNewer("0.13.0", "0.12.3"))
        assertTrue(Updater.isNewer("0.12.10", "0.12.9"))
        assertTrue(Updater.isNewer("1.0", "0.99.99"))
        assertFalse(Updater.isNewer("0.12.3", "0.12.3"))
        assertFalse(Updater.isNewer("0.12.2", "0.12.3"))
        assertFalse(Updater.isNewer("0.12.3", "0.12.3-debug"))
    }
}
