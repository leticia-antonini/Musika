package dev.musika.ui.album

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.musika.AppContainer
import dev.musika.data.api.AlbumDetail
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.formatLongDuration
import dev.musika.ui.common.plural
import dev.musika.ui.components.BackButton
import dev.musika.ui.components.Cover
import dev.musika.ui.components.LoadContent
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.components.TrackRow
import dev.musika.ui.nav.ArtistRoute
import dev.musika.ui.nav.LocalNavigator

class AlbumViewModel(private val app: AppContainer, private val id: Long) : LoadViewModel<AlbumDetail>() {
    init {
        start()
        viewModelScope.launch { app.libraryVersion.drop(1).collect { refresh() } }
    }

    override suspend fun load() = app.api.album(id)
}

@Composable
fun AlbumScreen(vm: AlbumViewModel, app: AppContainer) {
    val favorites by app.favorites.ids.collectAsStateWithLifecycle()
    val playingId by app.nowPlayingId.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    val nav = LocalNavigator.current
    Box(Modifier.fillMaxSize()) {
        LoadContent(vm.state, vm::retry) { album ->
            val discs = album.tracks.mapNotNull { it.discNo }.distinct().sorted()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                        Cover(album.coverId, Modifier.fillMaxSize())
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(0.5f to Color.Transparent, 1f to MaterialTheme.colorScheme.surface),
                            ),
                        )
                        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                            Text(album.title, style = MaterialTheme.typography.displaySmallEmphasized, maxLines = 3)
                            Text(
                                album.artistName,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { nav.open(ArtistRoute(album.artistId)) },
                            )
                            Text(
                                listOfNotNull(
                                    album.year?.toString(),
                                    plural(album.trackCount, "música", "músicas"),
                                    formatLongDuration(album.duration),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    PlayButtons(album.tracks) {
                        FilledTonalIconButton(
                            onClick = { actions.download(album.tracks) },
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.size(ButtonDefaults.MediumContainerHeight),
                        ) { Icon(Icons.Rounded.Download, "Baixar álbum") }
                        AlbumMenu(album)
                    }
                }
                album.tracks.groupBy { it.discNo }.toSortedMap(nullsFirst()).forEach { (disc, tracks) ->
                    if (discs.size > 1 && disc != null) item { SectionTitle("Disco $disc") }
                    itemsIndexed(tracks, key = { _, t -> t.id }) { _, t ->
                        TrackRow(
                            t,
                            onClick = { actions.play(album.tracks, album.tracks.indexOf(t)) },
                            playing = t.id == playingId,
                            favorite = t.id in favorites,
                            number = t.trackNo ?: (album.tracks.indexOf(t) + 1),
                            showAlbumLink = false,
                        )
                    }
                }
            }
        }
        Box(Modifier.statusBarsPadding().padding(8.dp)) { BackButton(tonal = true) }
    }
}

@Composable
private fun AlbumMenu(album: AlbumDetail) {
    val actions = LocalTrackActions.current
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalIconButton(
            onClick = { open = true },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(ButtonDefaults.MediumContainerHeight),
        ) { Icon(Icons.Rounded.MoreVert, "Mais opções") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Adicionar à fila") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                onClick = { open = false; actions.enqueue(album.tracks) },
            )
            DropdownMenuItem(
                text = { Text("Adicionar à playlist") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                onClick = { open = false; actions.addToPlaylist(album.tracks) },
            )
        }
    }
}
