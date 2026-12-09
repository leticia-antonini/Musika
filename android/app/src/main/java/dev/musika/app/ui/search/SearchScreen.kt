package dev.musika.app.ui.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.SearchResult
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverCard
import dev.musika.app.ui.components.CoverTransition
import dev.musika.app.ui.components.TrackListState
import dev.musika.app.ui.components.CoverImage
import dev.musika.app.ui.components.EmptyState
import dev.musika.app.ui.components.PillSearchField
import dev.musika.app.ui.components.ScreenHeader
import dev.musika.app.ui.components.SectionTitle
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.rememberTrackListState
import dev.musika.app.ui.components.sharedCover
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    onAlbum: (Long, CoverTransition?) -> Unit,
    onArtist: (Long, CoverTransition?) -> Unit,
    contentPadding: PaddingValues,
) {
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

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Buscar")
        PillSearchField(
            query = query,
            onQueryChange = { query = it },
            placeholder = "Músicas, álbuns ou artistas",
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        )
        // Indicador de carregamento com fade. Sem AnimatedVisibility aqui: dentro de um Box num
        // Column, o compilador escolhe a versão de ColumnScope e recusa a chamada (DSL_SCOPE_VIOLATION).
        val loadingAlpha by animateFloatAsState(if (loading) 1f else 0f, label = "searchLoading")
        if (loadingAlpha > 0f) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth().graphicsLayer { alpha = loadingAlpha })
        }
        val r = result
        val view = when {
            query.isBlank() -> SearchView.Idle
            r == null -> SearchView.Pending
            r.tracks.isEmpty() && r.albums.isEmpty() && r.artists.isEmpty() -> SearchView.NoResults(query)
            else -> SearchView.Results(r)
        }
        // Troca entre "busque", "nada encontrado" e resultados com fade; dentro dos resultados,
        // cada item anima ao entrar, sair ou mudar de posição enquanto se digita.
        AnimatedContent(
            targetState = view,
            contentKey = { it::class },
            transitionSpec = { fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(90)) },
            label = "searchView",
            modifier = Modifier.fillMaxSize(),
        ) { v ->
            when (v) {
                SearchView.Idle -> EmptyState("Busque na sua biblioteca.")
                SearchView.Pending -> Box(Modifier.fillMaxSize())
                is SearchView.NoResults -> EmptyState("Nada encontrado para \"${v.query}\".")
                is SearchView.Results -> SearchResults(v.result, trackList, onAlbum, onArtist, contentPadding)
            }
        }
    }
}

private sealed interface SearchView {
    data object Idle : SearchView
    data object Pending : SearchView
    data class NoResults(val query: String) : SearchView
    data class Results(val result: SearchResult) : SearchView
}

@Composable
private fun SearchResults(
    r: SearchResult,
    trackList: TrackListState,
    onAlbum: (Long, CoverTransition?) -> Unit,
    onArtist: (Long, CoverTransition?) -> Unit,
    contentPadding: PaddingValues,
) {
    val actions = LocalAppActions.current
    LazyColumn(contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
        if (r.artists.isNotEmpty()) {
            item(key = "h:artists") { SectionTitle("Artistas", Modifier.animateItem()) }
            items(r.artists, key = { "ar" + it.id }, contentType = { "artist" }) { artist ->
                val cover = CoverTransition("artist-${artist.id}@search", artist.coverId)
                ListItem(
                    supportingContent = { Text("${artist.trackCount} músicas") },
                    leadingContent = {
                        CoverImage(artist.coverId, 48.dp, Modifier.sharedCover(cover.key), corner = 24.dp)
                    },
                    modifier = Modifier.animateItem().clickable { onArtist(artist.id, cover) },
                ) { Text(artist.name) }
            }
        }
        if (r.albums.isNotEmpty()) {
            item(key = "h:albums") { SectionTitle("Álbuns", Modifier.animateItem()) }
            item(key = "albums") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.animateItem(),
                ) {
                    items(r.albums, key = { it.id }, contentType = { "album" }) { album ->
                        val cover = CoverTransition("album-${album.id}@search", album.coverId)
                        CoverCard(
                            album.title,
                            album.artistName,
                            album.coverId,
                            { onAlbum(album.id, cover) },
                            modifier = Modifier.animateItem(),
                            sharedKey = cover.key,
                        )
                    }
                }
            }
        }
        if (r.tracks.isNotEmpty()) {
            item(key = "h:tracks") { SectionTitle("Músicas", Modifier.animateItem()) }
            itemsIndexed(r.tracks, key = { _, t -> "t" + t.id }, contentType = { _, _ -> "track" }) { i, track ->
                TrackRow(track, trackList, onClick = { actions.player.play(r.tracks, i) }, modifier = Modifier.animateItem())
            }
        }
    }
}
