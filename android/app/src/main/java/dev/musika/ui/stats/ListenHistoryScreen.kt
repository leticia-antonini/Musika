package dev.musika.ui.stats

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.Play
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.components.Cover
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.MessageState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Histórico de escutas, carregado de 100 em 100 pelo cursor `before` (playedAt da última). */
class ListenHistoryViewModel(private val app: AppContainer) : ViewModel() {
    var plays by mutableStateOf<List<Play>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null

    init {
        loadMore()
    }

    fun loadMore() {
        if (loading || done) return
        loading = true
        error = null
        job = viewModelScope.launch {
            attempt { app.api.plays(before = plays.lastOrNull()?.playedAt, limit = PAGE) }
                .onSuccess {
                    plays = plays + it
                    done = it.size < PAGE
                }
                .onFailure { error = it.userMessage() }
            loading = false
        }
    }

    fun reload() {
        job?.cancel()
        plays = emptyList()
        loading = false
        done = false
        loadMore()
    }

    fun delete(play: Play, onError: (String) -> Unit) {
        viewModelScope.launch {
            attempt { app.api.deletePlay(play.id) }
                .onSuccess { plays = plays.filterNot { it.id == play.id } }
                .onFailure { onError(it.userMessage()) }
        }
    }

    private companion object {
        const val PAGE = 100
    }
}

private val dayHeader = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM 'de' yyyy", PtBr)
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", PtBr)

private fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Hoje"
    today.minusDays(1) -> "Ontem"
    else -> day.format(dayHeader).replaceFirstChar { it.uppercase(PtBr) }
}

@Composable
fun ListenHistoryScreen(vm: ListenHistoryViewModel) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val list = rememberLazyListState()
    var deleting by remember { mutableStateOf<Play?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val nearEnd by remember {
        derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 15 } == true }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) vm.loadMore() }
    // Agrupa por dia local, mantendo a ordem (mais recente primeiro).
    val groups = remember(vm.plays) {
        vm.plays.groupBy { Instant.ofEpochMilli(it.playedAt).atZone(zone).toLocalDate() }.toList()
    }
    ListPage("Histórico", subtitle = "Cada escuta, da mais recente", listState = list, onRefresh = vm::reload, refreshing = false) {
        if (vm.plays.isEmpty()) {
            when {
                vm.loading -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { LoadingState() } }
                vm.error != null -> item {
                    Box(Modifier.fillParentMaxHeight(0.7f)) {
                        dev.musika.ui.components.ErrorState(vm.error.orEmpty(), vm::reload)
                    }
                }
                else -> item {
                    Box(Modifier.fillParentMaxHeight(0.7f)) {
                        MessageState(Icons.Rounded.History, "Nenhuma escuta ainda", message = "As músicas que você ouvir aparecem aqui.")
                    }
                }
            }
        }
        groups.forEach { (day, plays) ->
            item(key = "d:$day") {
                Text(
                    dayLabel(day, today),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
                )
            }
            items(plays, key = { "p:${it.id}" }) { play ->
                PlayRow(play, Instant.ofEpochMilli(play.playedAt).atZone(zone).format(timeFormat), onDelete = { deleting = play })
            }
        }
        if (vm.plays.isNotEmpty() && vm.loading) {
            item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
        }
        if (vm.plays.isNotEmpty()) vm.error?.let { error ->
            item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = vm::loadMore) { Text("$error Tentar de novo") }
                }
            }
        }
    }
    deleting?.let { play ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Apagar escuta?") },
            text = { Text("\"${play.title}\" sai do histórico e das estatísticas. Não dá para desfazer.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.delete(play) { deleteError = it }
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } },
        )
    }
    deleteError?.let { message ->
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text("Não deu para apagar") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { deleteError = null }) { Text("OK") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayRow(play: Play, time: String, onDelete: () -> Unit) {
    val actions = LocalTrackActions.current
    var menu by remember { mutableStateOf(false) }
    val track = play.track
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { track?.let { actions.play(listOf(it)) } ?: run { menu = true } },
                    onLongClick = { menu = true },
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(track?.coverId, Modifier.size(48.dp), RoundedCornerShape(12.dp), placeholder = Icons.Rounded.MusicNote)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    play.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (track == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(play.artist, play.album).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (play.imported) {
                Icon(
                    Icons.Rounded.CloudSync,
                    "Importada do Last.fm",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp).padding(end = 4.dp),
                )
            }
            Text(time, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Apagar do histórico") },
                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                onClick = {
                    menu = false
                    onDelete()
                },
            )
        }
    }
}
