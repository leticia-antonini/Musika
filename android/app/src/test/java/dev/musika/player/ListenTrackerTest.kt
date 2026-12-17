package dev.musika.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListenTrackerTest {
    private var clock = 0L
    private var wall = 1_000_000L
    private val listens = mutableListOf<Pair<Long, Long>>()
    private val tracker = ListenTracker({ clock }, { wall }) { id, at -> listens += id to at }

    private fun advance(ms: Long) {
        clock += ms
        wall += ms
        tracker.check()
    }

    @Test fun contaNaMetadeComAHoraDoInicio() {
        tracker.start(7, 200_000, playing = true)
        advance(99_000)
        assertEquals(emptyList<Pair<Long, Long>>(), listens)
        assertEquals(1_000L, tracker.remainingMs())
        advance(1_000)
        assertEquals(listOf(7L to 1_000_000L), listens)
        advance(100_000)
        assertEquals(1, listens.size)
        assertNull(tracker.remainingMs())
    }

    @Test fun faixaLongaContaAosQuatroMinutos() {
        tracker.start(1, 20 * 60_000, playing = true)
        advance(240_000)
        assertEquals(1, listens.size)
    }

    @Test fun pausaNaoConta() {
        tracker.start(1, 100_000, playing = true)
        advance(30_000)
        tracker.setPlaying(false)
        advance(60_000)
        assertEquals(0, listens.size)
        tracker.setPlaying(true)
        advance(20_000)
        assertEquals(1, listens.size)
    }

    @Test fun pularAntesNaoConta() {
        tracker.start(1, 100_000, playing = true)
        advance(10_000)
        tracker.start(2, 100_000, playing = true)
        advance(49_000)
        assertEquals(0, listens.size)
        advance(1_000)
        assertEquals(listOf(2L to 1_010_000L), listens)
    }

    @Test fun faixaCurtaNaoConta() {
        tracker.start(1, 20_000, playing = true)
        advance(20_000)
        assertEquals(0, listens.size)
        assertNull(tracker.remainingMs())
    }

    @Test fun duracaoChegaDepois() {
        tracker.start(1, 0, playing = true)
        advance(60_000)
        tracker.setDuration(100_000)
        assertEquals(1, listens.size)
    }
}
