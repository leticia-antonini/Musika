package dev.musika.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.Album
import dev.musika.data.api.Artist
import dev.musika.data.api.FolderListing
import dev.musika.data.api.Track
import dev.musika.ui.common.Load
import dev.musika.ui.common.Paged
import dev.musika.ui.common.matchesFilter
import dev.musika.ui.components.AlbumCard
import dev.musika.ui.components.ArtistRow
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow
import dev.musika.ui.folder.folderItems
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.ArtistRoute
import dev.musika.ui.nav.FolderRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import kotlinx.coroutines.launch

enum class LibraryTab(val label: String) { Albums("Álbuns"), Artists("Artistas"), Tracks("Músicas"), Folders("Pastas") }

class LibraryViewModel(private val app: AppContainer) : ViewModel() {
    var tab by mutableStateOf(LibraryTab.Albums)
    var filter by mutableStateOf("")
    val albums = Paged<Album>(viewModelScope) { l, o -> app.api.albums(l, o) }
    val artists = Paged<Artist>(viewModelScope) { l, o -> app.api.artists(l, o) }
    val tracks = Paged<Track>(viewModelScope) { l, o -> app.api.tracks(l, o) }
    var root by mutableStateOf<Load<FolderListing>>(Load.Loading)
        private set
    private var rootStarted = false

    fun ensureLoaded() {
        val paged = when (tab) {
            LibraryTab.Albums -> albums
            LibraryTab.Artists -> artists
            LibraryTab.Tracks -> tracks
            LibraryTab.Folders -> null
        }
        if (paged != null) {
            if (filter.isNotBlank()) paged.loadAll() else if (!paged.started) paged.loadMore()
        } else if (!rootStarted) {
            loadRoot()
        }
    }

    fun loadRoot() {
        rootStarted = true
        root = Load.Loading
        viewModelScope.launch {
            root = attempt { app.api.folder("") }.fold({ Load.Ready(it) }, { Load.Error(it.userMessage()) })
        }
    }
}

@Composable
fun LibraryScreen(vm: LibraryViewModel, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    val nav = LocalNavigator.current
    LaunchedEffect(vm.tab, vm.filter.isBlank()) { vm.ensureLoaded() }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Biblioteca", style = MaterialTheme.typography.headlineLargeEmphasized, modifier = Modifier.weight(1f))
            }
            if (vm.tab != LibraryTab.Folders) {
                TextField(
                    value = vm.filter,
                    onValueChange = { vm.filter = it },
                    placeholder = { Text("Filtrar ${vm.tab.label.lowercase()}") },
                    leadingIcon = { Icon(Icons.Rounded.FilterList, null) },
                    trailingIcon = {
                        if (vm.filter.isNotEmpty()) IconButton(onClick = { vm.filter = "" }) { Icon(Icons.Rounded.Close, "Limpar") }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            PrimaryTabRow(selectedTabIndex = vm.tab.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
                LibraryTab.entries.forEach { t ->
                    Tab(selected = vm.tab == t, onClick = { vm.tab = t }, text = { Text(t.label) })
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (vm.tab) {
                LibraryTab.Albums -> AlbumsGrid(vm) { nav.open(AlbumRoute(it.id)) }
                LibraryTab.Artists -> PagedList(vm.artists, vm.filter, { matchesFilter(vm.filter, it.name) }) { a, _, _ ->
                    ArtistRow(a) { nav.open(ArtistRoute(a.id)) }
                }
                LibraryTab.Tracks -> PagedList(
                    vm.tracks,
                    vm.filter,
                    { matchesFilter(vm.filter, it.title, it.artistName, it.albumTitle) },
                    header = { visible -> PlayButtons(visible) },
                ) { t, i, visible ->
                    TrackRow(t, { actions.play(visible, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                }
                LibraryTab.Folders -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    folderItems(vm.root, vm::loadRoot, { nav.open(FolderRoute(it)) }, favorites, playingId, actions)
                }
            }
        }
    }
}

@Composable
private fun AlbumsGrid(vm: LibraryViewModel, open: (Album) -> Unit) {
    val paged = vm.albums
    val visible = remember(paged.items, vm.filter) { paged.items.filter { matchesFilter(vm.filter, it.title, it.artistName) } }
    val grid = rememberLazyGridState()
    val nearEnd by remember { derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 >= grid.layoutInfo.totalItemsCount - 12 } }
    LaunchedEffect(nearEnd, paged.items.size) { if (nearEnd && vm.filter.isBlank()) paged.loadMore() }
    PagedStates(paged, visible.isEmpty(), vm.filter) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(156.dp),
            state = grid,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(visible, key = { it.id }) { AlbumCard(it, { open(it) }) }
            if (paged.loading) item(span = { GridItemSpan(maxLineSpan) }) { Footer() }
        }
    }
}

@Composable
private fun <T : Any> PagedList(
    paged: Paged<T>,
    filter: String,
    matches: (T) -> Boolean,
    header: (@Composable (List<T>) -> Unit)? = null,
    row: @Composable (T, Int, List<T>) -> Unit,
) {
    val visible = remember(paged.items, filter) { paged.items.filter(matches) }
    val list = rememberLazyListState()
    LaunchedEffect(list, paged) {
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 15 }
            .collect { if (it && filter.isBlank()) paged.loadMore() }
    }
    PagedStates(paged, visible.isEmpty(), filter) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            if (header != null) item { header(visible) }
            itemsIndexed(visible) { i, item -> row(item, i, visible) }
            if (paged.loading) item { Footer() }
        }
    }
}

@Composable
private fun PagedStates(paged: Paged<*>, empty: Boolean, filter: String, content: @Composable () -> Unit) {
    when {
        empty && paged.error != null -> ErrorState(paged.error!!, { paged.loadMore() })
        empty && paged.loading -> LoadingState()
        empty && filter.isNotBlank() -> MessageState(Icons.Rounded.SearchOff, "Nada encontrado", message = "Nada com \"$filter\".")
        empty && paged.done -> MessageState(Icons.Rounded.SearchOff, "Biblioteca vazia", message = "Adicione músicas pelo painel do servidor.")
        else -> content()
    }
}

@Composable
private fun Footer() {
    Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
}
