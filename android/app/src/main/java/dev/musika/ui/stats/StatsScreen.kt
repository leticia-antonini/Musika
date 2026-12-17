package dev.musika.ui.stats

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.ListenTotals
import dev.musika.data.api.StatsOverview
import dev.musika.data.api.Timeline
import dev.musika.data.api.Track
import dev.musika.data.api.attempt
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.nav.LastfmRoute
import dev.musika.ui.nav.ListenHistoryRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.nav.MissingRoute
import dev.musika.ui.nav.StatsTopRoute
import dev.musika.ui.nav.YearRecapRoute
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

class StatsViewModel(private val app: AppContainer) : LoadViewModel<StatsOverview>() {
    var period by mutableStateOf<StatsPeriod>(StatsPeriod.Month)
        private set

    val range: StatsRange get() = period.range(LocalDate.now(), ZoneId.systemDefault())

    init {
        start()
    }

    fun select(p: StatsPeriod) {
        if (p == period) return
        period = p
        retry()
    }

    override suspend fun load(): StatsOverview = range.let { app.api.stats(it.from, it.to, utcOffsetMinutes()) }

    /** Toca as faixas mais ouvidas do período que estão na biblioteca. */
    fun playTop(play: (List<Track>) -> Unit) {
        viewModelScope.launch {
            val r = range
            attempt { app.api.topTracks(r.from, r.to, offset = 0, limit = 100) }
                .onSuccess { top -> top.mapNotNull { it.track }.takeIf { it.isNotEmpty() }?.let(play) }
        }
    }
}

@Composable
fun StatsScreen(vm: StatsViewModel, favorites: Set<Long>, playingId: Long?) {
    val nav = LocalNavigator.current
    val actions = LocalTrackActions.current
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    ListPage(
        "Estatísticas",
        subtitle = vm.period.label,
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
        actions = {
            IconButton(onClick = { nav.open(ListenHistoryRoute) }) { Icon(Icons.Rounded.History, "Histórico") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mais opções") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    fun go(label: String, icon: ImageVector, action: () -> Unit) = @Composable {
                        DropdownMenuItem(
                            text = { Text(label) },
                            leadingIcon = { Icon(icon, null) },
                            onClick = {
                                menu = false
                                action()
                            },
                        )
                    }
                    go("Retrospectiva", Icons.Rounded.AutoAwesome) { nav.open(YearRecapRoute) }()
                    go("Faltando na biblioteca", Icons.Rounded.LibraryAdd) { nav.open(MissingRoute) }()
                    go("Importar do Last.fm", Icons.Rounded.CloudSync) { nav.open(LastfmRoute) }()
                }
            }
        },
    ) {
        item { PeriodChips(vm.period, vm::select, onCustom = { picking = true }) }
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> {
                val o = s.value
                if (o.totals.plays == 0) {
                    item {
                        Box(Modifier.fillParentMaxHeight(0.6f)) {
                            MessageState(
                                Icons.Rounded.Headphones,
                                "Nada ouvido",
                                message = "Nenhuma escuta neste período. Uma música conta depois de tocar metade (ou 4 minutos).",
                            )
                        }
                    }
                } else {
                    item { Summary(o, vm.period) }
                    item {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Button(onClick = { vm.playTop { actions.play(it) } }) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Text("Tocar as mais ouvidas", Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    item { ChartCard("Escutas", timelineBars(o.timeline), "${formatCount(o.totals.plays)} no total") }

                    if (o.topArtists.isNotEmpty()) {
                        item { SectionTitle("Artistas", action = seeAll { nav.open(StatsTopRoute("artists", vm.range.from, vm.range.to, vm.period.label)) }) }
                        itemsIndexed(o.topArtists, key = { _, a -> "a:${a.key}" }) { i, a -> TopArtistRow(i + 1, a) }
                    }
                    if (o.topAlbums.isNotEmpty()) {
                        item { SectionTitle("Álbuns", action = seeAll { nav.open(StatsTopRoute("albums", vm.range.from, vm.range.to, vm.period.label)) }) }
                        itemsIndexed(o.topAlbums, key = { _, a -> "al:${a.key}" }) { i, a -> TopAlbumRow(i + 1, a) }
                    }
                    if (o.topTracks.isNotEmpty()) {
                        item { SectionTitle("Músicas", action = seeAll { nav.open(StatsTopRoute("tracks", vm.range.from, vm.range.to, vm.period.label)) }) }
                        itemsIndexed(o.topTracks, key = { _, t -> "t:${t.key}" }) { i, t ->
                            TopTrackRow(i + 1, t, o.topTracks, playingId, favorites)
                        }
                    }
                    item { SectionTitle("Quando você ouve") }
                    item { ChartCard("Hora do dia", hourBars(o.hours), peakHour(o.hours)) }
                    item { ChartCard("Dia da semana", weekdayBars(o.weekdays), peakWeekday(o.weekdays)) }
                }
            }
        }
    }
    if (picking) {
        CustomRangeDialog(
            onDismiss = { picking = false },
            onPicked = {
                picking = false
                vm.select(it)
            },
        )
    }
}

private fun seeAll(onClick: () -> Unit): @Composable () -> Unit = { TextButton(onClick = onClick) { Text("Ver todos") } }

@Composable
private fun PeriodChips(current: StatsPeriod, onSelect: (StatsPeriod) -> Unit, onCustom: () -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatsPeriod.presets.forEach { p ->
            FilterChip(selected = current == p, onClick = { onSelect(p) }, label = { Text(p.label) })
        }
        val custom = current as? StatsPeriod.Custom
        FilterChip(
            selected = custom != null,
            onClick = onCustom,
            label = { Text(custom?.label ?: "Personalizado") },
            leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.padding(0.dp)) },
        )
    }
}

@Composable
private fun CustomRangeDialog(onDismiss: () -> Unit, onPicked: (StatsPeriod.Custom) -> Unit) {
    val state = rememberDateRangePickerState()
    // O DateRangePicker devolve meia-noite UTC do dia escolhido.
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val start = state.selectedStartDateMillis
            TextButton(
                enabled = start != null,
                onClick = {
                    val s = day(start ?: return@TextButton)
                    onPicked(StatsPeriod.Custom(s, state.selectedEndDateMillis?.let(::day) ?: s))
                },
            ) { Text("Ver") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    ) {
        DateRangePicker(state, Modifier.weight(1f), title = { Text("Período", Modifier.padding(start = 24.dp, top = 16.dp)) })
    }
}

@Composable
private fun Summary(o: StatsOverview, period: StatsPeriod) {
    val prev: ListenTotals? = o.previous
    val vs = period.previousLabel
    fun change(cur: Int, before: Int?) = percentChange(cur, before)?.let { "$it vs. $vs" }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Escutas", formatCount(o.totals.plays), change(o.totals.plays, prev?.plays), Modifier.weight(1f), highlight = true)
            StatCard(
                if (o.totals.estimated) "Tempo (aprox.)" else "Tempo",
                formatListenTime(o.totals.seconds),
                change((o.totals.seconds / 60).toInt(), prev?.let { (it.seconds / 60).toInt() }),
                Modifier.weight(1f),
                highlight = true,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Artistas", formatCount(o.totals.artists), o.newArtists.takeIf { it > 0 && period != StatsPeriod.All }?.let { if (it == 1) "1 novo" else "$it novos" }, Modifier.weight(1f))
            StatCard("Músicas", formatCount(o.totals.tracks), null, Modifier.weight(1f))
            StatCard("Dias", formatCount(o.totals.days), null, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, note: String?, modifier: Modifier = Modifier, highlight: Boolean = false) {
    Card(
        modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(
                value,
                style = if (highlight) MaterialTheme.typography.headlineMediumEmphasized else MaterialTheme.typography.titleLargeEmphasized,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ChartCard(title: String, bars: List<Bar>, summary: String) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            BarChart(bars, summary, Modifier.padding(top = 4.dp), height = 120.dp)
        }
    }
}

private val dayDetail = DateTimeFormatter.ofPattern("EEE, d 'de' MMM", PtBr)
private val monthDetail = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", PtBr)

private fun narrow(day: java.time.DayOfWeek) = day.getDisplayName(TextStyle.NARROW, PtBr).uppercase(PtBr)

fun timelineBars(t: Timeline): List<Bar> {
    val n = t.buckets.size
    var lastLabel = -10 // rótulos de dia a pelo menos 4 barras um do outro (ex.: "29" e "1")
    return t.buckets.mapIndexed { i, b ->
        val plays = playsLabel(b.plays)
        when (t.unit) {
            "day" -> {
                val d = LocalDate.parse(b.key)
                val label = when {
                    n <= 7 -> narrow(d.dayOfWeek)
                    (i == 0 || d.dayOfMonth % 7 == 1) && i - lastLabel >= 4 -> "${d.dayOfMonth}".also { lastLabel = i }
                    else -> null
                }
                Bar(b.plays, label, "${d.format(dayDetail)} · $plays")
            }
            "month" -> {
                val d = LocalDate.parse("${b.key}-01")
                val label = when {
                    n <= 12 -> d.month.getDisplayName(TextStyle.NARROW, PtBr).uppercase(PtBr)
                    d.monthValue == 1 || i == 0 -> "'${d.year % 100}"
                    else -> null
                }
                Bar(b.plays, label, "${d.format(monthDetail)} · $plays")
            }
            else -> Bar(b.plays, if (n <= 8 || i % 2 == 0) b.key else null, "${b.key} · $plays")
        }
    }
}

fun hourBars(hours: List<Int>) = hours.mapIndexed { h, n -> Bar(n, if (h % 6 == 0) "${h}h" else null, "${h}h–${h + 1}h · ${playsLabel(n)}") }

private val weekdays = java.time.DayOfWeek.entries

fun weekdayBars(counts: List<Int>) = counts.mapIndexed { i, n ->
    val day = weekdays[i]
    Bar(n, narrow(day), "${day.getDisplayName(TextStyle.FULL, PtBr)} · ${playsLabel(n)}")
}

private fun peakHour(hours: List<Int>): String {
    val h = hours.indices.maxByOrNull { hours[it] } ?: return ""
    return "Mais escutas entre ${h}h e ${h + 1}h"
}

private fun peakWeekday(counts: List<Int>): String {
    val i = counts.indices.maxByOrNull { counts[it] } ?: return ""
    return "Mais escutas: ${weekdays[i].getDisplayName(TextStyle.FULL, PtBr)}"
}
