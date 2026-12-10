package dev.musika.ui.player

import dev.musika.data.api.LyricLine
import dev.musika.data.api.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsLineTest {
    private val synced = Lyrics(true, listOf(LyricLine(0, "a"), LyricLine(5_000, "b"), LyricLine(9_000, "c")))

    @Test fun picksLastLineAlreadyReached() {
        assertEquals(0, currentLyricLine(synced, 0))
        assertEquals(0, currentLyricLine(synced, 4_999))
        assertEquals(1, currentLyricLine(synced, 5_000))
        assertEquals(2, currentLyricLine(synced, 60_000))
    }

    @Test fun beforeFirstLineAndUnsynced() {
        val late = Lyrics(true, listOf(LyricLine(3_000, "x")))
        assertEquals(-1, currentLyricLine(late, 1_000))
        assertEquals(-1, currentLyricLine(Lyrics(false, listOf(LyricLine(0, "y"))), 10_000))
    }
}
