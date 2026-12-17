package dev.musika.ui.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class DeezerQueryTest {
    @Test fun usesFirstArtistAndDropsFeat() {
        assertEquals("LSD Thunderclouds", deezerQuery("LSD • Sia • Diplo • Labrinth", "Thunderclouds (feat. Sia, Diplo & Labrinth)"))
        assertEquals("Livingston Surprise!", deezerQuery("Livingston", "Surprise!"))
        assertEquals("Lorde The Louvre", deezerQuery("Lorde", "The Louvre"))
        assertEquals("Ghost Mary on a Cross (Live)", deezerQuery("Ghost", "Mary on a Cross (Live)"))
        assertEquals("Calvin Harris Feels", deezerQuery("Calvin Harris, Pharrell", "Feels [ft. Katy Perry]"))
    }
}
