package dev.musika.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import dev.musika.ui.player.MiniPlayer
import dev.musika.ui.offline.OfflineScreen
import dev.musika.ui.components.LocalOfflineTracks
import dev.musika.ui.playlists.AddToPlaylistSheet
import dev.musika.ui.player.PlayerSheet
import dev.musika.ui.deezer.DeezerScreen
import dev.musika.ui.deezer.DeezerViewModel
import dev.musika.ui.deezer.DeezerArtistScreen
import dev.musika.ui.deezer.DeezerArtistViewModel
import dev.musika.ui.player.rememberPlayerSheetState
import dev.musika.ui.nav.LastfmRoute
import dev.musika.ui.nav.ListenHistoryRoute
import dev.musika.ui.nav.MissingRoute
import dev.musika.ui.nav.StatsRoute
import dev.musika.ui.nav.StatsTopRoute
import dev.musika.ui.nav.YearRecapRoute
import dev.musika.ui.nav.cardTransitionDecorator
import dev.musika.ui.stats.LastfmScreen
import dev.musika.ui.stats.LastfmViewModel
import dev.musika.ui.stats.ListenHistoryScreen
import dev.musika.ui.stats.ListenHistoryViewModel
import dev.musika.ui.stats.MissingScreen
import dev.musika.ui.stats.MissingViewModel
import dev.musika.ui.stats.StatsScreen
import dev.musika.ui.stats.StatsTopScreen
import dev.musika.ui.stats.StatsTopViewModel
import dev.musika.ui.stats.StatsViewModel
import dev.musika.ui.stats.YearRecapScreen
import dev.musika.ui.stats.YearRecapViewModel
import dev.musika.ui.nav.popTransition
import dev.musika.ui.nav.predictivePopTransition
import dev.musika.ui.nav.pushTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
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
import androidx.navigation3.runtime.NavEntryDecorator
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
import dev.musika.ui.nav.DeezerArtistRoute
import dev.musika.ui.nav.FavoritesRoute
import dev.musika.ui.nav.MixRoute
import dev.musika.data.discover.DiscoverRepository
import dev.musika.ui.nav.DiscoverRoute
import dev.musika.ui.discover.DiscoverScreen
import dev.musika.ui.discover.DiscoverViewModel
import dev.musika.ui.mixes.MixScreen
import dev.musika.ui.mixes.MixViewModel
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
import dev.musika.ui.settings.UpdateDialog
import dev.musika.ui.admin.EditTrackSheet
import dev.musika.ui.admin.LibraryToolsScreen
import dev.musika.ui.admin.LibraryToolsViewModel
import dev.musika.ui.admin.UsersScreen
import dev.musika.ui.admin.UsersViewModel
import dev.musika.ui.nav.LibraryToolsRoute
import dev.musika.ui.nav.UsersRoute
import dev.musika.update.AppRelease
import dev.musika.data.api.attempt
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.musika.data.api.userMessage

/** App logado: abas com pilhas próprias, barra de navegação, mini player e "Tocando agora". */
@Composable
fun MainScreen() {
    val app = LocalContext.current.container
    val nav = rememberNavigator()
    val context = LocalContext.current
    val isAdmin = app.session.user?.isAdmin == true
    val tabs = remember(isAdmin) { Tab.entries.filter { it != Tab.Deezer || isAdmin } }
    LaunchedEffect(Unit) { app.favorites.refresh() }

    val player = app.player
    val playerState by player.state.collectAsStateWithLifecycle()
    val favorites by app.favorites.ids.collectAsStateWithLifecycle()
    val openRequest by app.openPlayer.collectAsStateWithLifecycle()
    val sheet = rememberPlayerSheetState()
    LaunchedEffect(openRequest) {
        if (openRequest) {
            if (playerState.current != null) sheet.open()
            app.openPlayer.value = false
        }
    }
    LaunchedEffect(playerState.current == null) { if (playerState.current == null) sheet.snapClosed() }

    // A notificação do player precisa dessa permissão; pede na primeira vez que algo toca.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(playerState.queue.isNotEmpty()) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (playerState.queue.isNotEmpty() && !granted) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    var adding by remember { mutableStateOf<List<Track>?>(null) }
    var editing by remember { mutableStateOf<Track?>(null) }

    // Versão nova no GitHub: avisa uma vez por abertura do app.
    var release by remember { mutableStateOf<AppRelease?>(null) }
    LaunchedEffect(Unit) {
        if (app.settings.settings.value.checkUpdates) release = attempt { app.updater.check() }.getOrNull()
    }
    val actions = remember {
        object : TrackActions {
            override fun play(tracks: List<Track>, start: Int) = player.play(tracks, start)
            override fun shuffle(tracks: List<Track>) = player.shuffle(tracks)
            override fun playNext(track: Track) {
                player.playNext(track)
                Toast.makeText(context, "Toca a seguir: ${track.title}", Toast.LENGTH_SHORT).show()
            }
            override fun enqueue(tracks: List<Track>) {
                player.enqueue(tracks)
                Toast.makeText(context, if (tracks.size == 1) "Na fila: ${tracks[0].title}" else "${tracks.size} músicas na fila", Toast.LENGTH_SHORT).show()
            }
            override fun toggleFavorite(track: Track) {
                app.scope.launch { app.favorites.toggle(track.id) }
            }
            override fun addToPlaylist(tracks: List<Track>) {
                if (tracks.isNotEmpty()) adding = tracks
            }
            override fun download(tracks: List<Track>) {
                app.offline.download(tracks)
                Toast.makeText(
                    context,
                    if (tracks.size == 1) "Baixando ${tracks[0].title}" else "Baixando ${tracks.size} músicas",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            override fun removeDownload(tracks: List<Track>) = app.offline.remove(tracks.map { it.id })
            override val canEdit = isAdmin
            override fun edit(track: Track) {
                editing = track
            }
            override fun isDiscovery(track: Track) = isAdmin && track.path.startsWith(DiscoverRepository.DIR)
            override fun keepDiscovery(track: Track) {
                app.scope.launch {
                    val message = attempt {
                        val discovery = app.discover.forTrack(track.id)
                        when {
                            discovery == null || discovery.status == "kept" || discovery.status == "keeping" ->
                                "Esta música já foi para a biblioteca"
                            else -> {
                                app.discover.keep(discovery.id)
                                "Baixando o álbum de ${track.title}"
                            }
                        }
                    }.fold({ it }, { it.userMessage() })
                    withContext(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
                }
            }
        }
    }

    BackHandler(enabled = nav.stack.size == 1 && nav.tab != Tab.Home) { nav.back() }

    val offline by app.offline.tracks.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalNavigator provides nav, LocalTrackActions provides actions, LocalOfflineTracks provides offline) {
        Box(Modifier.fillMaxSize()) {
            // Com o player aberto, o que fica atrás some para leitores de tela.
            Column(Modifier.fillMaxSize().then(if (sheet.isOpen) Modifier.clearAndSetSemantics {} else Modifier)) {
                val holder = rememberSaveableStateHolder()
                // Os decoradores de cada aba vivem aqui, fora da aba: assim trocar de aba mantém os
                // ViewModels e o estado salvo das telas dela. Os ViewModels só são descartados num
                // voltar de verdade (na aba visível) ou ao sair da conta.
                val tabDecorators = Tab.entries.associateWith { tab ->
                    listOf(
                        rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                        rememberViewModelStoreNavEntryDecorator<NavKey>(
                            removeViewModelStoreOnPop = { tab == nav.tab || app.session.user == null },
                        ),
                        remember { cardTransitionDecorator<NavKey>() },
                    )
                }
                // Trocar de aba: "fade through" do Material (a antiga some rápido, a nova cresce de leve).
                AnimatedContent(
                    nav.tab,
                    transitionSpec = {
                        (fadeIn(tween(210, delayMillis = 90)) + scaleIn(tween(210, delayMillis = 90), initialScale = 0.96f)) togetherWith
                            fadeOut(tween(90))
                    },
                    label = "aba",
                    modifier = Modifier.weight(1f),
                ) { tab ->
                    holder.SaveableStateProvider(tab.name) {
                        TabContent(nav, tab, tabDecorators.getValue(tab), app, actions)
                    }
                }
                AnimatedVisibility(
                    playerState.current != null,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(),
                    exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(),
                ) {
                    MiniPlayer(playerState, player, sheet)
                }
                // A barra desce enquanto o player abre.
                ShortNavigationBar(
                    Modifier.graphicsLayer { translationY = size.height * sheet.progress.value.coerceIn(0f, 1f) },
                ) {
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
            PlayerSheet(sheet, playerState, player, favorite = playerState.current?.id in favorites)
            editing?.let { EditTrackSheet(app, it, onDismiss = { editing = null }) }
            release?.let { UpdateDialog(app, it, onDismiss = { release = null }) }
            adding?.let { tracks ->
                AddToPlaylistSheet(app, tracks, onDismiss = { adding = null }) {
                    Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
private fun TabContent(nav: Navigator, tab: Tab, decorators: List<NavEntryDecorator<NavKey>>, app: AppContainer, actions: TrackActions) {
    val favorites by app.favorites.ids.collectAsStateWithLifecycle()
    val playingId by app.nowPlayingId.collectAsStateWithLifecycle()
    NavDisplay(
        backStack = nav.stackOf(tab),
        onBack = { nav.back() },
        entryDecorators = decorators,
        transitionSpec = pushTransition(),
        popTransitionSpec = popTransition(),
        predictivePopTransitionSpec = predictivePopTransition(),
        entryProvider = entryProvider<NavKey> {
            entry<HomeRoute> { HomeScreen(viewModel { HomeViewModel(app) }, app) }
            entry<LibraryRoute> { LibraryScreen(viewModel { LibraryViewModel(app) }, favorites, playingId, actions) }
            entry<SearchRoute> { SearchScreen(viewModel { SearchViewModel(app) }, favorites, playingId, actions) }
            entry<PlaylistsRoute> { PlaylistsScreen(viewModel { PlaylistsViewModel(app) }, app) }
            entry<DeezerRoute> { DeezerScreen(viewModel { DeezerViewModel(app) }) }
            entry<DeezerArtistRoute> { r -> DeezerArtistScreen(viewModel { DeezerArtistViewModel(app, r.id) }, r.name) }
            entry<AlbumRoute> { AlbumScreen(viewModel { AlbumViewModel(app, it.id) }, app) }
            entry<ArtistRoute> { ArtistScreen(viewModel { ArtistViewModel(app, it.id) }, app) }
            entry<FolderRoute> { r ->
                FolderScreen(viewModel { FolderViewModel(app, r.path) }, { nav.open(FolderRoute(it)) }, favorites, playingId, actions)
            }
            entry<PlaylistRoute> { PlaylistScreen(viewModel { PlaylistViewModel(app, it.id) }, favorites, playingId, actions) }
            entry<DiscoverRoute> { DiscoverScreen(viewModel { DiscoverViewModel(app) }, app, playingId, actions) }
            entry<MixRoute> { MixScreen(viewModel { MixViewModel(app, it.key) }, app, favorites, playingId, actions) }
            entry<FavoritesRoute> { FavoritesScreen(viewModel { FavoritesViewModel(app) }, favorites, playingId, actions) }
            entry<OfflineRoute> { OfflineScreen(LocalOfflineTracks.current, favorites, playingId, app.offline::removeAll) }
            entry<SettingsRoute> { SettingsScreen(app) }
            entry<UsersRoute> { UsersScreen(viewModel { UsersViewModel(app) }) }
            entry<LibraryToolsRoute> { LibraryToolsScreen(viewModel { LibraryToolsViewModel(app) }) }
            entry<StatsRoute> { StatsScreen(viewModel { StatsViewModel(app) }, favorites, playingId) }
            entry<StatsTopRoute> { r ->
                StatsTopScreen(viewModel { StatsTopViewModel(app, r.kind, r.from, r.to) }, r.period, favorites, playingId)
            }
            entry<ListenHistoryRoute> { ListenHistoryScreen(viewModel { ListenHistoryViewModel(app) }) }
            entry<MissingRoute> { MissingScreen(viewModel { MissingViewModel(app) }, app.session.user?.isAdmin == true) }
            entry<LastfmRoute> { LastfmScreen(viewModel { LastfmViewModel(app) }) }
            entry<YearRecapRoute> { YearRecapScreen(viewModel { YearRecapViewModel(app) }, favorites, playingId) }
        },
    )
}
