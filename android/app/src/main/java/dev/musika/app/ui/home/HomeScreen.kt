package dev.musika.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.Album
import dev.musika.app.data.api.Track
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverCard
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.SectionTitle
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.rememberTrackListState
import dev.musika.app.ui.components.rememberLoadable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class HomeData(val recentAlbums: List<Album>, val recent: List<Track>, val top: List<Track>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    username: String,
    onAlbum: (Long) -> Unit,
    onFavorites: () -> Unit,
    contentPadding: PaddingValues,
) {
    val actions = LocalAppActions.current
    val repo = actions.repository
    val scope = rememberCoroutineScope()
    val trackList = rememberTrackListState()
    val data = rememberLoadable {
        coroutineScope {
            val albums = async { repo.recentAlbums() }
            val recent = async { repo.recentlyPlayed() }
            val top = async { repo.mostPlayed() }
            HomeData(albums.await(), recent.await(), top.await())
        }
    }

    LazyColumn(contentPadding = contentPadding) {
        item {
            TopAppBar(
                title = { Text("Olá, $username") },
                actions = {
                    IconButton(onClick = { scope.launch { repo.logout() } }) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sair")
                    }
                },
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            runCatching { repo.randomTracks() }
                                .onSuccess { actions.player.play(it) }
                                .onFailure { actions.showMessage("Não foi possível montar o mix.") }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Shuffle, null)
                    Text("  Mix aleatório")
                }
                FilledTonalButton(onClick = onFavorites, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Favorite, null)
                    Text("  Favoritas")
                }
            }
        }
        item {
            LoadableContent(data) { home ->
                androidx.compose.foundation.layout.Column {
                    if (home.recentAlbums.isNotEmpty()) {
                        SectionTitle("Adicionados recentemente")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(home.recentAlbums, key = { it.id }) { album ->
                                CoverCard(album.title, album.artistName, album.coverId, onClick = { onAlbum(album.id) })
                            }
                        }
                    }
                    if (home.recent.isNotEmpty()) {
                        SectionTitle("Tocadas recentemente")
                        home.recent.take(8).forEachIndexed { i, track ->
                            TrackRow(track, trackList, onClick = { actions.player.play(home.recent, i) })
                        }
                    }
                    if (home.top.isNotEmpty()) {
                        SectionTitle("Mais tocadas")
                        home.top.take(8).forEachIndexed { i, track ->
                            TrackRow(track, trackList, onClick = { actions.player.play(home.top, i) })
                        }
                    }
                    if (home.recentAlbums.isEmpty()) {
                        SectionTitle("Sua biblioteca está vazia")
                        Text(
                            "Adicione músicas pelo painel admin do servidor.",
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }
    }
}
