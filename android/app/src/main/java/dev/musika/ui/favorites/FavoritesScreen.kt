package dev.musika.ui.favorites

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.musika.AppContainer
import dev.musika.data.api.Track
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.plural
import dev.musika.ui.common.valueOrNull
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow

class FavoritesViewModel(private val app: AppContainer) : LoadViewModel<List<Track>>() {
    init {
        start()
    }

    override suspend fun load() = app.api.favorites()
}

@Composable
fun FavoritesScreen(vm: FavoritesViewModel, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    // Desfavoritar aqui some da lista na hora.
    val tracks = vm.state.valueOrNull?.filter { it.id in favorites }
    ListPage(
        "Favoritas",
        subtitle = tracks?.let { plural(it.size, "música", "músicas") },
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
    ) {
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> if (tracks.isNullOrEmpty()) {
                item {
                    Box(Modifier.fillParentMaxHeight(0.7f)) {
                        MessageState(Icons.Rounded.FavoriteBorder, "Nenhuma favorita", message = "Toque no coração de uma música para guardá-la aqui.")
                    }
                }
            } else {
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, { actions.play(tracks, i) }, playing = t.id == playingId, favorite = true)
                }
            }
        }
    }
}
