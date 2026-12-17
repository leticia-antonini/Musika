package dev.musika.ui.stats

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.TopAlbum
import dev.musika.data.api.TopArtist
import dev.musika.data.api.TopTrack
import dev.musika.ui.common.Paged
import dev.musika.ui.components.ListPage

class StatsTopViewModel(app: AppContainer, val kind: String, from: Long?, to: Long?) : ViewModel() {
    val paged = Paged<Any>(viewModelScope, pageSize = 50) { limit, offset ->
        when (kind) {
            "artists" -> app.api.topArtists(from, to, offset, limit)
            "albums" -> app.api.topAlbums(from, to, offset, limit)
            else -> app.api.topTracks(from, to, offset, limit)
        }
    }

    init {
        paged.loadMore()
    }
}

private fun titleOf(kind: String) = when (kind) {
    "artists" -> "Artistas"
    "albums" -> "Álbuns"
    else -> "Músicas"
}

@Composable
fun StatsTopScreen(vm: StatsTopViewModel, period: String, favorites: Set<Long>, playingId: Long?) {
    val list = rememberLazyListState()
    val paged = vm.paged
    // Carrega a próxima página perto do fim da lista.
    val nearEnd by remember {
        derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 10 } == true }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) paged.loadMore() }
    val tracks = remember(paged.items) { paged.items.filterIsInstance<TopTrack>() }
    ListPage(titleOf(vm.kind), subtitle = period, listState = list) {
        itemsIndexed(paged.items) { i, item ->
            when (item) {
                is TopArtist -> TopArtistRow(i + 1, item)
                is TopAlbum -> TopAlbumRow(i + 1, item)
                is TopTrack -> TopTrackRow(i + 1, item, tracks, playingId, favorites)
            }
        }
        if (paged.loading) {
            item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
        }
        paged.error?.let { error ->
            item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = paged::loadMore) { Text("$error Tentar de novo") }
                }
            }
        }
    }
}
