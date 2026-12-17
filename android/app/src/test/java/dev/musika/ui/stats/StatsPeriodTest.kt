package dev.musika.ui.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class StatsPeriodTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 12, 17) // quinta

    private fun iso(ms: Long?) = ms?.let { Instant.ofEpochMilli(it).toString() }

    @Test fun semanaComecaNaSegundaNoFusoDoAparelho() {
        val r = StatsPeriod.Week.range(today, zone)
        assertEquals("2026-12-14T03:00:00Z", iso(r.from))
        assertEquals("2026-12-21T03:00:00Z", iso(r.to))
    }

    @Test fun mesAnoESempre() {
        assertEquals("2026-12-01T03:00:00Z", iso(StatsPeriod.Month.range(today, zone).from))
        assertEquals("2027-01-01T03:00:00Z", iso(StatsPeriod.Month.range(today, zone).to))
        assertEquals("2026-01-01T03:00:00Z", iso(StatsPeriod.Year.range(today, zone).from))
        assertEquals(StatsRange(null, null), StatsPeriod.All.range(today, zone))
    }

    @Test fun personalizadoIncluiOUltimoDia() {
        val r = StatsPeriod.Custom(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1)).range(today, zone)
        assertEquals(24 * 3600_000L, r.to!! - r.from!!)
    }

    @Test fun comparacaoEFormatos() {
        assertEquals("+50%", percentChange(150, 100))
        assertEquals("−25%", percentChange(75, 100))
        assertNull(percentChange(10, 0))
        assertEquals("1.234", formatCount(1234))
        assertEquals("45 min", formatListenTime(45 * 60))
        assertEquals("1.500 h", formatListenTime(1500L * 3600))
    }
}
