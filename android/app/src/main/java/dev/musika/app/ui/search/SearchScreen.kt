package dev.musika.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.SearchResult
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverCard
import dev.musika.app.ui.components.CoverImage
import dev.musika.app.ui.components.EmptyState
import dev.musika.app.ui.components.SectionTitle
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.rememberTrackListState
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(onAlbum: (Long) -> Unit, onArtist: (Long) -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val trackList = rememberTrackListState()
    var query by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<SearchResult?>(null) }
    var loading by remember { mutableStateOf(false) }

    // Busca enquanto digita, com debounce de 300 ms.
    LaunchedEffect(query) {
        if (query.isBlank()) {
            result = null
            return@LaunchedEffect
        }
        delay(300)
        loading = true
        result = runCatching { actions.repository.search(query) }.getOrNull()
        loading = false
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Músicas, álbuns ou artistas") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Limpar") }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        Box(Modifier.fillMaxWidth()) { if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()) }
        val r = result
        when {
            query.isBlank() -> EmptyState("Busque na sua biblioteca.")
            r == null -> Unit
            r.tracks.isEmpty() && r.albums.isEmpty() && r.artists.isEmpty() -> EmptyState("Nada encontrado para \"$query\".")
            else -> LazyColumn(contentPadding = contentPadding) {
                if (r.artists.isNotEmpty()) {
                    item { SectionTitle("Artistas") }
                    items(r.artists, key = { "ar" + it.id }) { artist ->
                        ListItem(
                            headlineContent = { Text(artist.name) },
                            supportingContent = { Text("${artist.trackCount} músicas") },
                            leadingContent = { CoverImage(artist.coverId, 48.dp, corner = 24.dp) },
                            modifier = Modifier.clickable { onArtist(artist.id) },
                        )
                    }
                }
                if (r.albums.isNotEmpty()) {
                    item { SectionTitle("Álbuns") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(r.albums, key = { it.id }) { album ->
                                CoverCard(album.title, album.artistName, album.coverId, { onAlbum(album.id) })
                            }
                        }
                    }
                }
                if (r.tracks.isNotEmpty()) {
                    item { SectionTitle("Músicas") }
                    itemsIndexed(r.tracks, key = { _, t -> "t" + t.id }, contentType = { _, _ -> "track" }) { i, track ->
                        TrackRow(track, trackList, onClick = { actions.player.play(r.tracks, i) })
                    }
                }
            }
        }
    }
}
