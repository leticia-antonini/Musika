package dev.musika.ui.discover

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dev.musika.AppContainer
import dev.musika.data.api.DiscoverState
import dev.musika.data.api.Discovery
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.plural
import dev.musika.ui.common.valueOrNull
import dev.musika.ui.components.Cover
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class DiscoverViewModel(private val app: AppContainer) : LoadViewModel<DiscoverState>() {
    init {
        start()
        // Os downloads do Descobrir passam pela fila de downloads: quando ela muda, o estado também.
        viewModelScope.launch {
            app.jobs.state.filterNotNull()
                .map { jobs -> jobs.downloads.map { it.id to it.status } }
                .distinctUntilChanged()
                .drop(1)
                .collect { refresh() }
        }
        viewModelScope.launch { app.discover.state.filterNotNull().drop(1).collect { fresh -> update { fresh } } }
    }

    override suspend fun load() = app.discover.refresh()

    /** Roda uma ação do servidor; devolve a mensagem de erro, se houver. */
    suspend fun act(block: suspend () -> DiscoverState): String? =
        attempt { block() }.fold({ null }, { it.userMessage() })
}

@Composable
fun DiscoverScreen(vm: DiscoverViewModel, app: AppContainer, playingId: Long?, actions: TrackActions) {
    val state = vm.state.valueOrNull
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun run(block: suspend () -> DiscoverState) = scope.launch {
        vm.act(block)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }
    val ready = state?.items.orEmpty().filter { it.status == "ready" }.mapNotNull { it.track }
    ListPage(
        "Descobrir",
        subtitle = state?.let { s ->
            val waiting = s.items.count { it.status == "ready" }
            if (waiting == 0) "Músicas novas parecidas com o que você ouve" else plural(waiting, "música esperando", "músicas esperando")
        },
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
        actions = {
            if (state?.generating == true) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 3.dp)
            } else if (state != null) {
                TextButton(onClick = { run { app.discover.generate() } }) { Text("Gerar agora") }
            }
        },
    ) {
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> {
                s.value.error?.let { error -> item { Notice(error) } }
                if (s.value.items.isEmpty()) {
                    item {
                        Box(Modifier.fillParentMaxHeight(0.6f)) {
                            MessageState(
                                Icons.Rounded.Explore,
                                if (s.value.generating) "Procurando músicas…" else "Nada para descobrir ainda",
                                message = "Toda segunda o Musika baixa músicas novas parecidas com o que você ouve. " +
                                    "Gostou? O álbum vai para a biblioteca. Sem resposta, elas somem em 30 dias.",
                            )
                        }
                    }
                } else {
                    if (ready.isNotEmpty()) item { PlayButtons(ready) }
                    items(s.value.items, key = { it.id }) { d ->
                        DiscoveryRow(
                            d,
                            playing = d.track != null && d.track.id == playingId,
                            onPlay = {
                                val i = ready.indexOfFirst { it.id == d.track?.id }
                                if (i >= 0) actions.play(ready, i)
                            },
                            onKeep = { run { app.discover.keep(d.id) } },
                            onReject = { run { app.discover.reject(d.id) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Notice(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
    ) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DiscoveryRow(d: Discovery, playing: Boolean, onPlay: () -> Unit, onKeep: () -> Unit, onReject: () -> Unit) {
    val ready = d.status == "ready"
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = ready, onClick = onPlay)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val shape = RoundedCornerShape(12.dp)
        if (d.track?.coverId != null) {
            Cover(d.track.coverId, Modifier.size(56.dp), shape)
        } else {
            Box(Modifier.size(56.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                if (d.coverUrl != null) AsyncImage(d.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                d.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                d.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                statusText(d),
                style = MaterialTheme.typography.labelSmall,
                color = if (d.status == "failed" || d.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when (d.status) {
            "ready" -> {
                IconButton(onClick = onReject) { Icon(Icons.Rounded.ThumbDown, "Não gostei") }
                IconButton(onClick = onKeep) { Icon(Icons.Rounded.ThumbUp, "Gostei: baixar o álbum") }
            }
            "pending", "keeping" -> CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 3.dp)
            "kept" -> Icon(Icons.Rounded.AutoAwesome, "Na biblioteca", Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
            else -> {}
        }
    }
}

private fun statusText(d: Discovery): String = when (d.status) {
    "pending" -> "Baixando…"
    "keeping" -> "Baixando o álbum…"
    "kept" -> "Álbum na biblioteca"
    "failed" -> d.error ?: "Não deu para baixar"
    else -> {
        val days = d.expiresAt?.let { ((it - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) }
        listOfNotNull(d.error, d.reason, days?.let { if (it == 0L) "sai hoje" else "sai em ${plural(it.toInt(), "dia", "dias")}" })
            .joinToString(" · ")
    }
}
