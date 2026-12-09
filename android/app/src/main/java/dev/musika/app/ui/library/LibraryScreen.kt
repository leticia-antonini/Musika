package dev.musika.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.FolderRef
import dev.musika.app.data.api.Track
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverCard
import dev.musika.app.ui.components.CoverTransition
import dev.musika.app.ui.components.CoverImage
import dev.musika.app.ui.components.EmptyState
import dev.musika.app.ui.components.FastScrollbar
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.SearchableList
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.rememberTrackListState
import dev.musika.app.ui.components.rememberLoadable
import kotlinx.coroutines.launch

private val TABS = listOf("Álbuns", "Artistas", "Músicas", "Pastas")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onAlbum: (Long, CoverTransition?) -> Unit,
    onArtist: (Long) -> Unit,
    onFolder: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    val pager = rememberPagerState { TABS.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Biblioteca") })
        PrimaryTabRow(selectedTabIndex = pager.currentPage) {
            TABS.forEachIndexed { i, title ->
                Tab(
                    selected = pager.currentPage == i,
                    onClick = { scope.launch { pager.animateScrollToPage(i) } },
                    text = { Text(title) },
                )
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> AlbumsTab(onAlbum, contentPadding)
                1 -> ArtistsTab(onArtist, contentPadding)
                2 -> TracksTab(contentPadding)
                else -> FoldersTab(onFolder, contentPadding)
            }
        }
    }
}

@Composable
private fun AlbumsTab(onAlbum: (Long, CoverTransition?) -> Unit, contentPadding: PaddingValues) {
    val repo = LocalAppActions.current.repository
    val albums = rememberLoadable { repo.albums() }
    LoadableContent(albums) { all ->
        if (all.isEmpty()) return@LoadableContent EmptyState("Nenhum álbum ainda.")
        SearchableList(all, "Buscar álbum ou artista", { listOf(it.title, it.artistName) }) { list ->
            val gridState = rememberLazyGridState()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(list, key = { it.id }) { album ->
                    val cover = CoverTransition("album-${album.id}@library", album.coverId)
                    CoverCard(
                        title = album.title,
                        subtitle = listOfNotNull(album.artistName, album.year?.toString()).joinToString(" · "),
                        coverId = album.coverId,
                        onClick = { onAlbum(album.id, cover) },
                        size = null,
                        sharedKey = cover.key,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            FastScrollbar(gridState, contentPadding)
        }
    }
}

@Composable
private fun ArtistsTab(onArtist: (Long) -> Unit, contentPadding: PaddingValues) {
    val repo = LocalAppActions.current.repository
    val artists = rememberLoadable { repo.artists() }
    LoadableContent(artists) { all ->
        if (all.isEmpty()) return@LoadableContent EmptyState("Nenhum artista ainda.")
        SearchableList(all, "Buscar artista", { listOf(it.name) }) { list ->
            val listState = rememberLazyListState()
            LazyColumn(state = listState, contentPadding = contentPadding) {
                items(list, key = { it.id }) { artist ->
                    ListItem(
                        supportingContent = {
                            Text(
                                "${artist.albumCount} álbuns · ${artist.trackCount} músicas",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingContent = { CoverImage(artist.coverId, 48.dp, corner = 24.dp) },
                        modifier = Modifier.animateItem().clickable { onArtist(artist.id) },
                    ) { Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            FastScrollbar(listState, contentPadding)
        }
    }
}

@Composable
private fun TracksTab(contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val tracks = rememberLoadable { actions.repository.tracks() }
    val trackList = rememberTrackListState()
    LoadableContent(tracks) { all ->
        if (all.isEmpty()) return@LoadableContent EmptyState("Nenhuma música ainda.")
        SearchableList(all, "Buscar música, artista ou álbum", { listOf(it.title, it.artistName, it.albumTitle) }) { list ->
            val listState = rememberLazyListState()
            LazyColumn(state = listState, contentPadding = contentPadding) {
                item(key = "shuffle") {
                    ListItem(
                        leadingContent = { Icon(Icons.Default.Shuffle, null) },
                        modifier = Modifier.animateItem().fillMaxWidth().clickable { actions.player.play(list, shuffle = true) },
                    ) { Text("Tocar tudo em ordem aleatória") }
                }
                itemsIndexed(list, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                    TrackRow(track, trackList, onClick = { actions.player.play(list, i) }, modifier = Modifier.animateItem())
                }
            }
            FastScrollbar(listState, contentPadding)
        }
    }
}

@Composable
private fun FoldersTab(onFolder: (String) -> Unit, contentPadding: PaddingValues) {
    FolderContent(path = "", onFolder = onFolder, contentPadding = contentPadding)
}

/** Item de uma pasta: subpasta ou música, para filtrar as duas coisas com a mesma busca. */
private sealed interface FolderEntry {
    data class Sub(val folder: FolderRef) : FolderEntry
    data class Song(val track: Track) : FolderEntry
}

/** Conteúdo de uma pasta da biblioteca: subpastas e músicas. Reusado pela tela de pasta. */
@Composable
fun FolderContent(path: String, onFolder: (String) -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val listing = rememberLoadable(path) { actions.repository.folder(path) }
    val trackList = rememberTrackListState()
    LoadableContent(listing) { folder ->
        if (folder.folders.isEmpty() && folder.tracks.isEmpty()) return@LoadableContent EmptyState("Pasta vazia.")
        val entries = remember(folder) {
            folder.folders.map { FolderEntry.Sub(it) } + folder.tracks.map { FolderEntry.Song(it) }
        }
        val fields: (FolderEntry) -> List<String?> = { e ->
            when (e) {
                is FolderEntry.Sub -> listOf(e.folder.name)
                is FolderEntry.Song -> listOf(e.track.title, e.track.artistName, e.track.albumTitle)
            }
        }
        SearchableList(entries, "Buscar nesta pasta", fields) { list ->
            val subs = remember(list) { list.filterIsInstance<FolderEntry.Sub>().map { it.folder } }
            val songs = remember(list) { list.filterIsInstance<FolderEntry.Song>().map { it.track } }
            val listState = rememberLazyListState()
            LazyColumn(state = listState, contentPadding = contentPadding) {
                items(subs, key = { "d:" + it.path }, contentType = { "folder" }) { sub ->
                    ListItem(
                        leadingContent = { Icon(Icons.Default.Folder, null) },
                        modifier = Modifier.animateItem().clickable { onFolder(sub.path) },
                    ) { Text(sub.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                itemsIndexed(songs, key = { _, t -> "t:" + t.id }, contentType = { _, _ -> "track" }) { i, track ->
                    TrackRow(track, trackList, onClick = { actions.player.play(songs, i) }, modifier = Modifier.animateItem())
                }
            }
            FastScrollbar(listState, contentPadding)
        }
    }
}
