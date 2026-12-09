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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import retrofit2.HttpException
import java.io.IOException

@Composable
fun SearchScreen(
    onAlbum: (Long, CoverTransition?) -> Unit,
    onArtist: (Long, CoverTransition?) -> Unit,
    contentPadding: PaddingValues,
) {
    val actions = LocalAppActions.current
    val trackList = rememberTrackListState()
    var query by rememberSaveable { mutableStateOf("") }
    var retryAttempt by remember { mutableIntStateOf(0) }
    var view by remember { mutableStateOf<SearchView>(SearchView.Idle) }

    // Busca enquanto digita, com debounce de 300 ms.
    LaunchedEffect(query, retryAttempt) {
        val searchQuery = query.trim()
        if (searchQuery.isEmpty()) {
            view = SearchView.Idle
            return@LaunchedEffect
        }
        view = SearchView.Pending
        delay(300)
        view = try {
            val result = actions.repository.search(searchQuery)
            if (result.tracks.isEmpty() && result.albums.isEmpty() && result.artists.isEmpty()) {
                SearchView.NoResults(searchQuery)
            } else {
                SearchView.Results(result)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SearchView.Error(searchErrorMessage(e))
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Buscar", subtitle = "Na sua biblioteca")
        PillSearchField(
            query = query,
            onQueryChange = { query = it },
            placeholder = "Músicas, álbuns ou artistas",
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        )
        // Indicador de carregamento com fade. Sem AnimatedVisibility aqui: dentro de um Box num
        // Column, o compilador escolhe a versão de ColumnScope e recusa a chamada (DSL_SCOPE_VIOLATION).
        val loadingAlpha by animateFloatAsState(if (view is SearchView.Pending) 1f else 0f, label = "searchLoading")
        if (loadingAlpha > 0f) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth().graphicsLayer { alpha = loadingAlpha })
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
                is SearchView.Error -> SearchFailure(v.message) { retryAttempt++ }
            }
        }
    }
}

private sealed interface SearchView {
    data object Idle : SearchView
    data object Pending : SearchView
    data class NoResults(val query: String) : SearchView
    data class Results(val result: SearchResult) : SearchView
    data class Error(val message: String) : SearchView
}

private fun searchErrorMessage(error: Exception): String = when (error) {
    is HttpException -> "A busca falhou (HTTP ${error.code()}). Tente novamente."
    is IOException -> "Não foi possível conectar. Verifique a conexão e tente novamente."
    else -> error.message ?: "Não foi possível buscar. Tente novamente."
}

@Composable
private fun SearchFailure(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(message, style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(onClick = onRetry, shapes = androidx.compose.material3.ButtonDefaults.shapes()) {
                    Text("Tentar novamente")
                }
            }
        }
    }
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
