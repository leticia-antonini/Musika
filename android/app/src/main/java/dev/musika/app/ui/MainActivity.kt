package dev.musika.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.musika.app.data.SessionState
import dev.musika.app.musika
import dev.musika.app.playback.PlayerConnection
import dev.musika.app.ui.detail.AlbumScreen
import dev.musika.app.ui.detail.ArtistScreen
import dev.musika.app.ui.detail.FavoritesScreen
import dev.musika.app.ui.detail.FolderScreen
import dev.musika.app.ui.home.HomeScreen
import dev.musika.app.ui.library.LibraryScreen
import dev.musika.app.ui.login.LoginScreen
import dev.musika.app.ui.player.MiniPlayer
import dev.musika.app.ui.player.NowPlayingScreen
import dev.musika.app.ui.playlists.AddToPlaylistDialog
import dev.musika.app.ui.playlists.PlaylistScreen
import dev.musika.app.ui.playlists.PlaylistsScreen
import dev.musika.app.ui.search.SearchScreen
import dev.musika.app.ui.theme.MusikaTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// Rotas type-safe do Navigation Compose.
@Serializable object HomeRoute
@Serializable object LibraryRoute
@Serializable object SearchRoute
@Serializable object PlaylistsRoute
@Serializable object FavoritesRoute
@Serializable data class AlbumRoute(val id: Long)
@Serializable data class ArtistRoute(val id: Long)
@Serializable data class FolderRoute(val path: String)
@Serializable data class PlaylistRoute(val id: Long)

private data class Tab(val route: Any, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab(HomeRoute, "Início", Icons.Default.Home),
    Tab(LibraryRoute, "Biblioteca", Icons.Default.LibraryMusic),
    Tab(SearchRoute, "Buscar", Icons.Default.Search),
    Tab(PlaylistsRoute, "Playlists", Icons.AutoMirrored.Filled.QueueMusic),
)

class MainActivity : ComponentActivity() {
    private lateinit var player: PlayerConnection

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = musika
        player = PlayerConnection(this, container.repository)

        setContent {
            MusikaTheme {
                val session by container.sessions.state.collectAsStateWithLifecycle()
                Surface(Modifier.fillMaxSize()) {
                    when (val s = session) {
                        SessionState.Loading -> Unit
                        SessionState.LoggedOut -> {
                            LaunchedEffect(Unit) { player.stop() }
                            LoginScreen(container.repository, container.sessions)
                        }
                        is SessionState.LoggedIn -> {
                            LaunchedEffect(s.session.serverUrl, s.session.username) {
                                runCatching { container.repository.refreshFavorites() }
                            }
                            MainApp(s.session.username)
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        player.connect()
    }

    override fun onStop() {
        player.disconnect()
        super.onStop()
    }

    @Composable
    private fun MainApp(username: String) {
        val nav = rememberNavController()
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        var addToPlaylist by remember { mutableStateOf<List<Long>?>(null) }
        var nowPlaying by rememberSaveable { mutableStateOf(false) }

        val actions = remember {
            AppActions(
                repository = musika.repository,
                player = player,
                addToPlaylist = { addToPlaylist = it },
                showMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
            )
        }

        NotificationPermission()

        CompositionLocalProvider(LocalAppActions provides actions) {
            Box(Modifier.fillMaxSize()) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbar) },
                    bottomBar = {
                        Column {
                            MiniPlayer(onExpand = { nowPlaying = true })
                            BottomBar(nav)
                        }
                    },
                ) { padding ->
                    val content = PaddingValues(bottom = padding.calculateBottomPadding())
                    NavHost(nav, startDestination = HomeRoute) {
                        composable<HomeRoute> {
                            HomeScreen(
                                username = username,
                                onAlbum = { nav.navigate(AlbumRoute(it)) },
                                onFavorites = { nav.navigate(FavoritesRoute) },
                                contentPadding = content,
                            )
                        }
                        composable<LibraryRoute> {
                            LibraryScreen(
                                onAlbum = { nav.navigate(AlbumRoute(it)) },
                                onArtist = { nav.navigate(ArtistRoute(it)) },
                                onFolder = { nav.navigate(FolderRoute(it)) },
                                contentPadding = content,
                            )
                        }
                        composable<SearchRoute> {
                            SearchScreen(
                                onAlbum = { nav.navigate(AlbumRoute(it)) },
                                onArtist = { nav.navigate(ArtistRoute(it)) },
                                contentPadding = content,
                            )
                        }
                        composable<PlaylistsRoute> {
                            PlaylistsScreen(onPlaylist = { nav.navigate(PlaylistRoute(it)) }, contentPadding = content)
                        }
                        composable<FavoritesRoute> {
                            FavoritesScreen(onBack = { nav.popBackStack() }, contentPadding = content)
                        }
                        composable<AlbumRoute> { entry ->
                            AlbumScreen(
                                id = entry.toRoute<AlbumRoute>().id,
                                onBack = { nav.popBackStack() },
                                onArtist = { nav.navigate(ArtistRoute(it)) },
                                contentPadding = content,
                            )
                        }
                        composable<ArtistRoute> { entry ->
                            ArtistScreen(
                                id = entry.toRoute<ArtistRoute>().id,
                                onBack = { nav.popBackStack() },
                                onAlbum = { nav.navigate(AlbumRoute(it)) },
                                contentPadding = content,
                            )
                        }
                        composable<FolderRoute> { entry ->
                            FolderScreen(
                                path = entry.toRoute<FolderRoute>().path,
                                onBack = { nav.popBackStack() },
                                onFolder = { nav.navigate(FolderRoute(it)) },
                                contentPadding = content,
                            )
                        }
                        composable<PlaylistRoute> { entry ->
                            PlaylistScreen(
                                id = entry.toRoute<PlaylistRoute>().id,
                                onBack = { nav.popBackStack() },
                                contentPadding = content,
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = nowPlaying,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it },
                ) {
                    BackHandler { nowPlaying = false }
                    NowPlayingScreen(onClose = { nowPlaying = false })
                }
            }

            addToPlaylist?.let { ids -> AddToPlaylistDialog(ids, onDismiss = { addToPlaylist = null }) }
        }
    }

    @Composable
    private fun BottomBar(nav: androidx.navigation.NavHostController) {
        val entry by nav.currentBackStackEntryAsState()
        NavigationBar {
            TABS.forEach { tab ->
                val selected = entry?.destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
                NavigationBarItem(
                    selected = selected,
                    onClick = {
                        nav.navigate(tab.route) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(tab.label) },
                )
            }
        }
    }

    /** Android 13+: pede permissão para mostrar os controles de mídia na notificação. */
    @Composable
    private fun NotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }
}
