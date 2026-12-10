package dev.musika.ui.artist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Box
import dev.musika.AppContainer
import dev.musika.data.api.ArtistDetail
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.plural
import dev.musika.ui.components.AlbumCard
import dev.musika.ui.components.ArtistShape
import dev.musika.ui.components.BackButton
import dev.musika.ui.components.Cover
import dev.musika.ui.components.LoadContent
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.components.TrackRow
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.LocalNavigator

class ArtistViewModel(private val app: AppContainer, private val id: Long) : LoadViewModel<ArtistDetail>() {
    init {
        start()
    }

    override suspend fun load() = app.api.artist(id)
}

@Composable
fun ArtistScreen(vm: ArtistViewModel, app: AppContainer) {
    val favorites by app.favorites.ids.collectAsStateWithLifecycle()
    val playingId by app.nowPlayingId.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    val nav = LocalNavigator.current
    Box(Modifier.fillMaxSize()) {
        LoadContent(vm.state, vm::retry) { artist ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Column(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(top = 48.dp, start = 24.dp, end = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Cover(artist.coverId, Modifier.size(220.dp), ArtistShape, placeholder = Icons.Rounded.Person)
                        Text(
                            artist.name,
                            style = MaterialTheme.typography.displaySmallEmphasized,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 20.dp),
                        )
                        Text(
                            "${plural(artist.albumCount, "álbum", "álbuns")} · ${plural(artist.trackCount, "música", "músicas")}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item { PlayButtons(artist.tracks, Modifier.padding(top = 8.dp)) }
                if (artist.albums.isNotEmpty()) {
                    item { SectionTitle("Álbuns") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(artist.albums, key = { it.id }) { a ->
                                AlbumCard(a, { nav.open(AlbumRoute(a.id)) }, Modifier.width(160.dp))
                            }
                        }
                    }
                }
                item { SectionTitle("Músicas") }
                itemsIndexed(artist.tracks, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, { actions.play(artist.tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                }
            }
        }
        Box(Modifier.statusBarsPadding().padding(8.dp)) { BackButton(tonal = true) }
    }
}
