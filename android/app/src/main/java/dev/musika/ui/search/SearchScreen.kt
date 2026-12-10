package dev.musika.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.SearchResult
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.components.AlbumCard
import dev.musika.ui.components.ArtistBubble
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.ArtistRoute
import dev.musika.ui.nav.LocalNavigator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SearchViewModel(private val app: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var result by mutableStateOf<Load<SearchResult>?>(null)
        private set
    private var job: Job? = null

    /** Busca enquanto digita, com uma pausa curta para não disparar a cada tecla. */
    fun onQuery(text: String) {
        query = text
        job?.cancel()
        if (text.isBlank()) {
            result = null
            return
        }
        job = viewModelScope.launch {
            delay(250)
            if (result !is Load.Ready) result = Load.Loading
            result = attempt { app.api.search(text.trim(), 30) }.fold({ Load.Ready(it) }, { Load.Error(it.userMessage()) })
        }
    }

    fun retry() = onQuery(query)
}

@Composable
fun SearchScreen(vm: SearchViewModel, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    val nav = LocalNavigator.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (vm.query.isEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        TextField(
            value = vm.query,
            onValueChange = vm::onQuery,
            placeholder = { Text("Músicas, álbuns, artistas") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (vm.query.isNotEmpty()) IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Rounded.Close, "Limpar") } },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            textStyle = MaterialTheme.typography.titleMedium,
            modifier = Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).focusRequester(focus),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            when (val r = vm.result) {
                null -> item {
                    Box(Modifier.fillParentMaxHeight(0.8f)) {
                        MessageState(Icons.Rounded.Search, "Buscar na biblioteca", message = "Digite o nome de uma música, álbum ou artista.")
                    }
                }
                Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
                is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(r.message, vm::retry) } }
                is Load.Ready -> {
                    val s = r.value
                    if (s.tracks.isEmpty() && s.albums.isEmpty() && s.artists.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxHeight(0.6f)) {
                                MessageState(Icons.Rounded.SearchOff, "Nada encontrado", message = "Nada com \"${vm.query.trim()}\".")
                            }
                        }
                    }
                    if (s.artists.isNotEmpty()) {
                        item { SectionTitle("Artistas") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(s.artists, key = { it.id }) { a -> ArtistBubble(a, { nav.open(ArtistRoute(a.id)) }) }
                            }
                        }
                    }
                    if (s.albums.isNotEmpty()) {
                        item { SectionTitle("Álbuns") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(s.albums, key = { it.id }) { a -> AlbumCard(a, { nav.open(AlbumRoute(a.id)) }, Modifier.width(150.dp)) }
                            }
                        }
                    }
                    if (s.tracks.isNotEmpty()) {
                        item { SectionTitle("Músicas") }
                        itemsIndexed(s.tracks, key = { _, t -> t.id }) { i, t ->
                            TrackRow(t, { actions.play(s.tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                        }
                    }
                }
            }
        }
    }
}
