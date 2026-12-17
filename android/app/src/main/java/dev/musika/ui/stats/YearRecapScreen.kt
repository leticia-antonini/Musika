package dev.musika.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.AppContainer
import dev.musika.data.api.YearRecap
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.components.Cover
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.theme.MusikaTheme
import dev.musika.ui.theme.rememberCoverColor
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

data class RecapState(val years: List<Int>, val recap: YearRecap?)

class YearRecapViewModel(private val app: AppContainer) : LoadViewModel<RecapState>() {
    var year by mutableStateOf<Int?>(null)
        private set

    init {
        start()
    }

    fun select(y: Int) {
        if (y == year) return
        year = y
        retry()
    }

    override suspend fun load(): RecapState {
        val offset = utcOffsetMinutes()
        val years = app.api.statsYears(offset)
        val y = year ?: years.firstOrNull() ?: return RecapState(years, null)
        year = y
        return RecapState(years, app.api.yearRecap(y, offset))
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("d MMM", PtBr)

private fun monthName(m: Int) = Month.of(m).getDisplayName(TextStyle.FULL_STANDALONE, PtBr).replaceFirstChar { it.uppercase(PtBr) }

@Composable
fun YearRecapScreen(vm: YearRecapViewModel, favorites: Set<Long>, playingId: Long?) {
    val recap = (vm.state as? Load.Ready)?.value?.recap
    // A tela inteira ganha as cores da capa do artista nº 1 do ano.
    val seed = rememberCoverColor(recap?.topArtists?.firstOrNull()?.coverId)
    MusikaTheme(seed = seed) {
        Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
            ListPage("Retrospectiva", subtitle = vm.year?.toString(), refreshing = vm.refreshing, onRefresh = vm::refresh) {
                when (val s = vm.state) {
                    Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { LoadingState() } }
                    is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { ErrorState(s.message, vm::retry) } }
                    is Load.Ready -> {
                        val (years, r) = s.value
                        if (years.size > 1) {
                            item {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    years.forEach { y -> FilterChip(selected = y == vm.year, onClick = { vm.select(y) }, label = { Text("$y") }) }
                                }
                            }
                        }
                        if (r == null || r.totals.plays == 0) {
                            item {
                                Box(Modifier.fillParentMaxHeight(0.7f)) {
                                    MessageState(Icons.Rounded.AutoAwesome, "Sem retrospectiva ainda", message = "Ouça algumas músicas (ou importe do Last.fm) e volte aqui.")
                                }
                            }
                        } else {
                            item { Hero(r) }
                            item { Highlights(r) }
                            item { SectionTitle("Seus artistas") }
                            itemsIndexed(r.topArtists, key = { _, a -> "a:${a.key}" }) { i, a -> TopArtistRow(i + 1, a) }
                            item { SectionTitle("Suas músicas") }
                            itemsIndexed(r.topTracks, key = { _, t -> "t:${t.key}" }) { i, t -> TopTrackRow(i + 1, t, r.topTracks, playingId, favorites) }
                            item { SectionTitle("Seus álbuns") }
                            itemsIndexed(r.topAlbums, key = { _, a -> "al:${a.key}" }) { i, a -> TopAlbumRow(i + 1, a) }
                            if (r.newArtists.top.isNotEmpty()) {
                                item { SectionTitle("Descobertas do ano") }
                                itemsIndexed(r.newArtists.top, key = { _, a -> "n:${a.key}" }) { i, a -> TopArtistRow(i + 1, a) }
                            }
                            item {
                                Card(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    shape = RoundedCornerShape(24.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                ) {
                                    Column(Modifier.padding(16.dp)) {
                                        Text("Mês a mês", style = MaterialTheme.typography.titleMedium)
                                        BarChart(
                                            r.months.mapIndexed { i, n ->
                                                Bar(n, Month.of(i + 1).getDisplayName(TextStyle.NARROW, PtBr).uppercase(PtBr), "${monthName(i + 1)} · ${playsLabel(n)}")
                                            },
                                            r.topMonth?.let { "${monthName(it)} foi o mês que você mais ouviu" } ?: "",
                                            Modifier.padding(top = 4.dp),
                                            height = 120.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** O número grande do ano: minutos ouvidos, com o artista nº 1 ao lado. */
@Composable
private fun Hero(r: YearRecap) {
    val top = r.topArtists.firstOrNull()
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(24.dp)) {
            Text("Em ${r.year} você ouviu", style = MaterialTheme.typography.titleMedium)
            Text(
                formatCount(r.totals.seconds / 60),
                style = MaterialTheme.typography.displayLargeEmphasized,
                fontWeight = FontWeight.Black,
            )
            Text(
                if (r.totals.estimated) "minutos (aprox.) em ${formatCount(r.totals.plays)} escutas" else "minutos em ${formatCount(r.totals.plays)} escutas",
                style = MaterialTheme.typography.titleMedium,
            )
            if (top != null) {
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val shape = MaterialShapes.Cookie9Sided.toShape()
                    // A capa tem a cor do próprio cartão (o tema vem dela): o contorno a destaca.
                    Cover(
                        top.coverId,
                        Modifier.size(72.dp).border(3.dp, MaterialTheme.colorScheme.onPrimaryContainer, shape),
                        shape,
                        placeholder = Icons.Rounded.Person,
                    )
                    Spacer(Modifier.size(16.dp))
                    Column {
                        Text("Artista do ano", style = MaterialTheme.typography.labelLarge)
                        Text(
                            top.name,
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("${playsLabel(top.plays)} · ${formatListenTime(top.seconds)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun Highlights(r: YearRecap) {
    val facts = buildList {
        add("Artistas" to formatCount(r.totals.artists))
        add("Novos" to formatCount(r.newArtists.count))
        add("Músicas" to formatCount(r.totals.tracks))
        r.longestStreak?.let { add("Dias seguidos" to formatCount(it.days)) }
        r.topDay?.let { add("Maior dia" to LocalDate.parse(it.date).format(dayFormat)) }
        add("Dias ouvindo" to formatCount(r.totals.days))
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        facts.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Card(
                        Modifier.weight(1f),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            Text(value, style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
