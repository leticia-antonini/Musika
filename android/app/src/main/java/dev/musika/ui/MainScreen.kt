package dev.musika.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.musika.AppContainer
import dev.musika.container
import dev.musika.data.api.Track
import dev.musika.ui.album.AlbumScreen
import dev.musika.ui.album.AlbumViewModel
import dev.musika.ui.artist.ArtistScreen
import dev.musika.ui.artist.ArtistViewModel
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.TrackActions
import dev.musika.ui.favorites.FavoritesScreen
import dev.musika.ui.favorites.FavoritesViewModel
import dev.musika.ui.folder.FolderScreen
import dev.musika.ui.folder.FolderViewModel
import dev.musika.ui.home.HomeScreen
import dev.musika.ui.home.HomeViewModel
import dev.musika.ui.library.LibraryScreen
import dev.musika.ui.library.LibraryViewModel
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.ArtistRoute
import dev.musika.ui.nav.DeezerRoute
import dev.musika.ui.nav.FavoritesRoute
import dev.musika.ui.nav.FolderRoute
import dev.musika.ui.nav.HomeRoute
import dev.musika.ui.nav.LibraryRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.nav.Navigator
import dev.musika.ui.nav.OfflineRoute
import dev.musika.ui.nav.PlaylistRoute
import dev.musika.ui.nav.PlaylistsRoute
import dev.musika.ui.nav.SearchRoute
import dev.musika.ui.nav.SettingsRoute
import dev.musika.ui.nav.Tab
import dev.musika.ui.nav.rememberNavigator
import dev.musika.ui.playlists.PlaylistScreen
import dev.musika.ui.playlists.PlaylistViewModel
import dev.musika.ui.playlists.PlaylistsScreen
import dev.musika.ui.playlists.PlaylistsViewModel
import dev.musika.ui.search.SearchScreen
import dev.musika.ui.search.SearchViewModel
import dev.musika.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

/** App logado: abas com pilhas próprias, barra de navegação e (em breve) o mini player. */
@Composable
fun MainScreen() {
    val app = LocalContext.current.container
    val nav = rememberNavigator()
    val context = LocalContext.current
    val isAdmin = app.session.user?.isAdmin == true
    val tabs = remember(isAdmin) { Tab.entries.filter { it != Tab.Deezer || isAdmin } }
    LaunchedEffect(Unit) { app.favorites.refresh() }

    // Até o player existir (etapa 5), as ações de tocar só avisam.
    val actions = remember {
        object : TrackActions {
            private fun soon() = Toast.makeText(context, "O player chega na próxima etapa.", Toast.LENGTH_SHORT).show()
            override fun play(tracks: List<Track>, start: Int) = soon()
            override fun shuffle(tracks: List<Track>) = soon()
            override fun playNext(track: Track) = soon()
            override fun enqueue(tracks: List<Track>) = soon()
            override fun toggleFavorite(track: Track) {
                app.scope.launch { app.favorites.toggle(track.id) }
            }
            override fun addToPlaylist(tracks: List<Track>) = soon()
            override fun download(tracks: List<Track>) = soon()
        }
    }

    BackHandler(enabled = nav.stack.size == 1 && nav.tab != Tab.Home) { nav.back() }

    CompositionLocalProvider(LocalNavigator provides nav, LocalTrackActions provides actions) {
        Column(Modifier.fillMaxSize()) {
            val holder = rememberSaveableStateHolder()
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                holder.SaveableStateProvider(nav.tab.name) {
                    TabContent(nav, app, actions)
                }
            }
            ShortNavigationBar {
                tabs.forEach { tab ->
                    ShortNavigationBarItem(
                        selected = nav.tab == tab,
                        onClick = { nav.select(tab) },
                        icon = { Icon(tab.icon, null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TabContent(nav: Navigator, app: AppContainer, actions: TrackActions) {
    val favorites by app.favorites.ids.collectAsStateWithLifecycle()
    val playingId by app.nowPlayingId.collectAsStateWithLifecycle()
    NavDisplay(
        backStack = nav.stack,
        onBack = { nav.back() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider<NavKey> {
            entry<HomeRoute> { HomeScreen(viewModel { HomeViewModel(app) }, app) }
            entry<LibraryRoute> { LibraryScreen(viewModel { LibraryViewModel(app) }, favorites, playingId, actions) }
            entry<SearchRoute> { SearchScreen(viewModel { SearchViewModel(app) }, favorites, playingId, actions) }
            entry<PlaylistsRoute> { PlaylistsScreen(viewModel { PlaylistsViewModel(app) }) }
            entry<DeezerRoute> {
                MessageState(Icons.Rounded.CloudDownload, "Baixar do Deezer", message = "Chega numa próxima etapa.")
            }
            entry<AlbumRoute> { AlbumScreen(viewModel { AlbumViewModel(app, it.id) }, app) }
            entry<ArtistRoute> { ArtistScreen(viewModel { ArtistViewModel(app, it.id) }, app) }
            entry<FolderRoute> { r ->
                FolderScreen(viewModel { FolderViewModel(app, r.path) }, { nav.open(FolderRoute(it)) }, favorites, playingId, actions)
            }
            entry<PlaylistRoute> { PlaylistScreen(viewModel { PlaylistViewModel(app, it.id) }, favorites, playingId, actions) }
            entry<FavoritesRoute> { FavoritesScreen(viewModel { FavoritesViewModel(app) }, favorites, playingId, actions) }
            entry<OfflineRoute> {
                MessageState(Icons.Rounded.DownloadDone, "Baixadas", message = "Ouvir offline chega numa próxima etapa.")
            }
            entry<SettingsRoute> { SettingsScreen(app) }
        },
    )
}
