package dev.musika.ui.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.AppContainer
import dev.musika.data.api.Playlist
import dev.musika.data.api.PlaylistDetail
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.formatLongDuration
import dev.musika.ui.common.plural
import dev.musika.ui.components.Cover
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow
import dev.musika.ui.nav.FavoritesRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.nav.PlaylistRoute

class PlaylistsViewModel(private val app: AppContainer) : LoadViewModel<List<Playlist>>() {
    init {
        start()
    }

    override suspend fun load() = app.api.playlists()
}

@Composable
fun PlaylistsScreen(vm: PlaylistsViewModel) {
    val nav = LocalNavigator.current
    ListPage("Playlists", showBack = false, refreshing = vm.refreshing, onRefresh = vm::refresh) {
        item {
            PlaylistRow("Favoritas", "Músicas com coração", null, Icons.Rounded.Favorite) { nav.open(FavoritesRoute) }
        }
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> if (s.value.isEmpty()) {
                item {
                    Box(Modifier.fillParentMaxHeight(0.6f)) {
                        MessageState(Icons.AutoMirrored.Rounded.PlaylistPlay, "Nenhuma playlist", message = "Crie uma pelo menu de qualquer música.")
                    }
                }
            } else {
                items(s.value, key = { it.id }) { p ->
                    PlaylistRow(p.name, "${plural(p.trackCount, "música", "músicas")} · ${formatLongDuration(p.duration)}", p.coverId) {
                        nav.open(PlaylistRoute(p.id))
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    name: String,
    subtitle: String,
    coverId: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverId, Modifier.size(64.dp), RoundedCornerShape(18.dp), placeholder = icon)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

class PlaylistViewModel(private val app: AppContainer, val id: Long) : LoadViewModel<PlaylistDetail>() {
    init {
        start()
    }

    override suspend fun load() = app.api.playlist(id)
}

@Composable
fun PlaylistScreen(vm: PlaylistViewModel, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    val p = (vm.state as? Load.Ready)?.value
    ListPage(
        p?.name ?: "Playlist",
        subtitle = p?.let { "${plural(it.trackCount, "música", "músicas")} · ${formatLongDuration(it.duration)}" },
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
    ) {
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> {
                val tracks = s.value.tracks
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                    TrackRow(t, { actions.play(tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                }
            }
        }
    }
}
