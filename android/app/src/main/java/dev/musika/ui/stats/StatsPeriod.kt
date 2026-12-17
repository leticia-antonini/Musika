package dev.musika.ui.stats

import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val PtBr: Locale = Locale.forLanguageTag("pt-BR")

/** Período das estatísticas, sempre no fuso do aparelho. A semana começa na segunda. */
sealed interface StatsPeriod {
    val label: String

    data object Week : StatsPeriod { override val label = "Semana" }
    data object Month : StatsPeriod { override val label = "Mês" }
    data object Year : StatsPeriod { override val label = "Ano" }
    data object All : StatsPeriod { override val label = "Sempre" }

    /** De [start] até [end], os dois inclusive. */
    data class Custom(val start: LocalDate, val end: LocalDate) : StatsPeriod {
        override val label: String get() = "${start.format(SHORT)} – ${end.format(SHORT)}"
    }

    companion object {
        val presets = listOf(Week, Month, Year, All)
        private val SHORT = DateTimeFormatter.ofPattern("d MMM", PtBr)
    }
}

/** Intervalo [from, to) em ms; from/to nulos em "sempre" (o servidor usa tudo até agora). */
data class StatsRange(val from: Long?, val to: Long?) {
    val bounded: Boolean get() = from != null
}

fun StatsPeriod.range(today: LocalDate, zone: ZoneId): StatsRange {
    fun ms(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
    return when (this) {
        StatsPeriod.Week -> today.with(DayOfWeek.MONDAY).let { StatsRange(ms(it), ms(it.plusWeeks(1))) }
        StatsPeriod.Month -> today.withDayOfMonth(1).let { StatsRange(ms(it), ms(it.plusMonths(1))) }
        StatsPeriod.Year -> today.withDayOfYear(1).let { StatsRange(ms(it), ms(it.plusYears(1))) }
        StatsPeriod.All -> StatsRange(null, null)
        is StatsPeriod.Custom -> StatsRange(ms(start), ms(end.plusDays(1)))
    }
}

/** Como o período anterior aparece na comparação ("vs. semana passada"). */
val StatsPeriod.previousLabel: String
    get() = when (this) {
        StatsPeriod.Week -> "semana passada"
        StatsPeriod.Month -> "mês passado"
        StatsPeriod.Year -> "ano passado"
        StatsPeriod.All -> ""
        is StatsPeriod.Custom -> "período anterior"
    }

/** Minutos a somar ao UTC agora (ex.: −180 em Brasília). */
fun utcOffsetMinutes(zone: ZoneId = ZoneId.systemDefault()): Int =
    zone.rules.getOffset(Instant.now()).totalSeconds / 60

/** 12345 → "12.345". */
fun formatCount(n: Number): String = NumberFormat.getIntegerInstance(PtBr).format(n)

/** Tempo ouvido: "42 min", "12 h", "1.234 h". */
fun formatListenTime(seconds: Long): String {
    val minutes = seconds / 60
    return if (minutes < 120) "$minutes min" else "${formatCount(minutes / 60)} h"
}

/** "+12%", "−30%", ou null quando não dá para comparar. */
fun percentChange(current: Int, previous: Int?): String? {
    if (previous == null || previous == 0) return null
    val pct = Math.round((current - previous) * 100.0 / previous)
    return when {
        pct > 0 -> "+$pct%"
        pct < 0 -> "−${-pct}%"
        else -> "igual"
    }
}
