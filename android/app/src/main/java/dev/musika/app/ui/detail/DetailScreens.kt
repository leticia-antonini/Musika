package dev.musika.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.Track
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverCard
import dev.musika.app.ui.components.CoverImage
import dev.musika.app.ui.components.EmptyState
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.SectionTitle
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.rememberTrackListState
import dev.musika.app.ui.components.FastScrollbar
import dev.musika.app.ui.components.SearchableList
import dev.musika.app.ui.components.formatDuration
import dev.musika.app.ui.components.rememberLoadable
import dev.musika.app.ui.library.FolderContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1) },
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
        },
        actions = { actions() },
    )
}

/** Cabeçalho com capa grande e botões Tocar / Aleatório / Adicionar à playlist. */
@Composable
fun CollectionHeader(title: String, subtitle: String, coverId: String?, tracks: List<Track>) {
    val actions = LocalAppActions.current
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CoverImage(coverId, 220.dp, corner = 16.dp)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.wrapContentWidth()) {
            Button(onClick = { actions.player.play(tracks) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Default.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text("Tocar")
            }
            FilledTonalButton(onClick = { actions.player.play(tracks, shuffle = true) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Default.Shuffle, null)
                Spacer(Modifier.width(6.dp))
                Text("Aleatório")
            }
            IconButton(onClick = { actions.addToPlaylist(tracks.map { it.id }) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Adicionar tudo a uma playlist")
            }
        }
    }
}

@Composable
fun AlbumScreen(id: Long, onBack: () -> Unit, onArtist: (Long) -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val album = rememberLoadable(id) { actions.repository.album(id) }
    val trackList = rememberTrackListState()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("", onBack)
        LoadableContent(album) { a ->
            LazyColumn(contentPadding = contentPadding) {
                item {
                    CollectionHeader(
                        a.title,
                        listOfNotNull(a.artistName, a.year?.toString(), "${a.trackCount} músicas", formatDuration(a.duration))
                            .joinToString(" · "),
                        a.coverId,
                        a.tracks,
                    )
                }
                item {
                    TextButtonRow("Ver artista: ${a.artistName}") { onArtist(a.artistId) }
                }
                itemsIndexed(a.tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                    TrackRow(
                        track,
                        trackList,
                        onClick = { actions.player.play(a.tracks, i) },
                        leading = {
                            Text(
                                (track.trackNo ?: (i + 1)).toString(),
                                modifier = Modifier.width(32.dp),
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TextButtonRow(text: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(text)
    }
}

@Composable
fun ArtistScreen(id: Long, onBack: () -> Unit, onAlbum: (Long) -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val artist = rememberLoadable(id) { actions.repository.artist(id) }
    val trackList = rememberTrackListState()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("", onBack)
        LoadableContent(artist) { a ->
            LazyColumn(contentPadding = contentPadding) {
                item {
                    CollectionHeader(a.name, "${a.albumCount} álbuns · ${a.trackCount} músicas", a.coverId, a.tracks)
                }
                if (a.albums.isNotEmpty()) {
                    item { SectionTitle("Álbuns") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(a.albums, key = { it.id }) { album ->
                                CoverCard(album.title, album.year?.toString() ?: "", album.coverId, { onAlbum(album.id) })
                            }
                        }
                    }
                }
                item { SectionTitle("Músicas") }
                itemsIndexed(a.tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                    TrackRow(track, trackList, onClick = { actions.player.play(a.tracks, i) })
                }
            }
        }
    }
}

@Composable
fun FolderScreen(path: String, onBack: () -> Unit, onFolder: (String) -> Unit, contentPadding: PaddingValues) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar(path.substringAfterLast('/').ifEmpty { "Pastas" }, onBack)
        FolderContent(path, onFolder, contentPadding)
    }
}

@Composable
fun FavoritesScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val favorites = rememberLoadable { actions.repository.favorites() }
    val trackList = rememberTrackListState()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Favoritas", onBack)
        LoadableContent(favorites) { all ->
            if (all.isEmpty()) return@LoadableContent EmptyState("Toque no coração de uma música para favoritá-la.")
            SearchableList(all, "Buscar nas favoritas", { listOf(it.title, it.artistName, it.albumTitle) }) { tracks ->
                val listState = rememberLazyListState()
                LazyColumn(state = listState, contentPadding = contentPadding) {
                    item {
                        CollectionHeader("Favoritas", "${all.size} músicas", all.firstOrNull()?.coverId, tracks)
                    }
                    itemsIndexed(tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                        TrackRow(track, trackList, onClick = { actions.player.play(tracks, i) })
                    }
                }
                FastScrollbar(listState, contentPadding)
            }
        }
    }
}
