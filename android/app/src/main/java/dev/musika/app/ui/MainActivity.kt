package dev.musika.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import dev.musika.app.data.SessionState
import dev.musika.app.musika
import dev.musika.app.playback.PlayerConnection
import dev.musika.app.ui.components.CoverTransition
import dev.musika.app.ui.components.LocalSharedTransitionScope
import dev.musika.app.ui.components.NavTransitions
import dev.musika.app.ui.detail.AlbumScreen
import dev.musika.app.ui.detail.ArtistScreen
import dev.musika.app.ui.detail.FavoritesScreen
import dev.musika.app.ui.downloads.DownloadsScreen
import dev.musika.app.ui.detail.FolderScreen
import dev.musika.app.ui.home.HomeScreen
import dev.musika.app.ui.library.LibraryScreen
import dev.musika.app.ui.login.LoginScreen
import dev.musika.app.ui.navigation.NavigationState
import dev.musika.app.ui.navigation.Navigator
import dev.musika.app.ui.navigation.rememberNavigationState
import dev.musika.app.ui.navigation.toEntries
import dev.musika.app.ui.player.MiniPlayer
import dev.musika.app.ui.player.NowPlayingScreen
import dev.musika.app.ui.player.PlayerSheet
import dev.musika.app.ui.player.PlayerSheetState
import dev.musika.app.ui.player.rememberPlayerSheetState
import dev.musika.app.ui.playlists.AddToPlaylistDialog
import dev.musika.app.ui.playlists.PlaylistScreen
import dev.musika.app.ui.playlists.PlaylistsScreen
import dev.musika.app.ui.search.SearchScreen
import dev.musika.app.ui.settings.SettingsScreen
import dev.musika.app.ui.theme.MusikaTheme
import dev.musika.app.ui.theme.isDark
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// Rotas do Navigation 3. Serializáveis para a pilha sobreviver à morte do processo.
@Serializable data object HomeRoute : NavKey
@Serializable data object LibraryRoute : NavKey
@Serializable data object SearchRoute : NavKey
@Serializable data object PlaylistsRoute : NavKey
@Serializable data object DownloadsRoute : NavKey
@Serializable data object FavoritesRoute : NavKey
@Serializable data object SettingsRoute : NavKey
@Serializable data class AlbumRoute(val id: Long, val cover: CoverTransition? = null) : NavKey
@Serializable data class ArtistRoute(val id: Long, val cover: CoverTransition? = null) : NavKey
@Serializable data class FolderRoute(val path: String) : NavKey
@Serializable data class PlaylistRoute(val id: Long, val cover: CoverTransition? = null) : NavKey

private data class Tab(val route: NavKey, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val TABS = listOf(
    Tab(HomeRoute, "Início", Icons.Outlined.Home, Icons.Default.Home),
    Tab(LibraryRoute, "Biblioteca", Icons.Outlined.LibraryMusic, Icons.Default.LibraryMusic),
    Tab(SearchRoute, "Buscar", Icons.Outlined.Search, Icons.Default.Search),
    Tab(PlaylistsRoute, "Playlists", Icons.AutoMirrored.Outlined.QueueMusic, Icons.AutoMirrored.Filled.QueueMusic),
    Tab(DownloadsRoute, "Baixar", Icons.Outlined.Download, Icons.Default.Download),
)

/** Cada aba tem a sua pilha; o Início é a aba inicial e a de saída do app. */
private val TOP_LEVEL_ROUTES: Set<NavKey> = TABS.mapTo(LinkedHashSet()) { it.route }
private val EXPANDED_NAVIGATION_WIDTH = 600.dp
private val EXPANDED_NAVIGATION_HEIGHT = 480.dp

private fun navigationTabs(isAdmin: Boolean) = TABS.filter { isAdmin || it.route != DownloadsRoute }

class MainActivity : ComponentActivity() {
    private lateinit var player: PlayerConnection

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = musika
        player = PlayerConnection(this, container.repository)

        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val dark = settings.themeMode.isDark()
            // Ícones da barra de status/navegação seguem o tema escolhido, não só o do sistema.
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                )
            }
            MusikaTheme(darkTheme = dark, dynamicColor = settings.dynamicColor) {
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
                            MainApp(s.session.username, s.session.isAdmin)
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

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Composable
    private fun MainApp(username: String, isAdmin: Boolean) {
        val navigationState = rememberNavigationState(startRoute = HomeRoute, topLevelRoutes = TOP_LEVEL_ROUTES)
        val nav = remember(navigationState) { Navigator(navigationState) }
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        var addToPlaylist by remember { mutableStateOf<List<Long>?>(null) }
        val playerSheet = rememberPlayerSheetState()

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
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val useNavigationRail =
                    maxWidth >= EXPANDED_NAVIGATION_WIDTH && maxHeight >= EXPANDED_NAVIGATION_HEIGHT
                Box(Modifier.fillMaxSize()) {
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbar) },
                        bottomBar = {
                            BottomChrome(playerSheet, navigationState, nav, isAdmin, showNavigation = !useNavigationRail)
                        },
                    ) { padding ->
                        Row(Modifier.fillMaxSize()) {
                            if (useNavigationRail) {
                                NavigationRailChrome(navigationState, nav, isAdmin)
                            }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                val content = PaddingValues(bottom = padding.calculateBottomPadding())
                                val entryProvider = entryProvider {
                                    entry<HomeRoute> {
                                        HomeScreen(
                                            username = username,
                                            onAlbum = { id, cover -> nav.navigate(AlbumRoute(id, cover)) },
                                            onFavorites = { nav.navigate(FavoritesRoute) },
                                            onSettings = { nav.navigate(SettingsRoute) },
                                            contentPadding = content,
                                        )
                                    }
                                    entry<LibraryRoute> {
                                        LibraryScreen(
                                            onAlbum = { id, cover -> nav.navigate(AlbumRoute(id, cover)) },
                                            onArtist = { id, cover -> nav.navigate(ArtistRoute(id, cover)) },
                                            onFolder = { nav.navigate(FolderRoute(it)) },
                                            contentPadding = content,
                                        )
                                    }
                                    entry<SearchRoute> {
                                        SearchScreen(
                                            onAlbum = { id, cover -> nav.navigate(AlbumRoute(id, cover)) },
                                            onArtist = { id, cover -> nav.navigate(ArtistRoute(id, cover)) },
                                            contentPadding = content,
                                        )
                                    }
                                    entry<PlaylistsRoute> {
                                        PlaylistsScreen(
                                            onPlaylist = { id, cover -> nav.navigate(PlaylistRoute(id, cover)) },
                                            contentPadding = content,
                                        )
                                    }
                                    entry<DownloadsRoute> {
                                        DownloadsScreen(contentPadding = content)
                                    }
                                    entry<SettingsRoute> {
                                        SettingsScreen(username = username, onBack = nav::goBack, contentPadding = content)
                                    }
                                    entry<FavoritesRoute> {
                                        FavoritesScreen(onBack = nav::goBack, contentPadding = content)
                                    }
                                    entry<AlbumRoute> { key ->
                                        AlbumScreen(
                                            id = key.id,
                                            cover = key.cover,
                                            onBack = nav::goBack,
                                            onArtist = { nav.navigate(ArtistRoute(it)) },
                                            contentPadding = content,
                                        )
                                    }
                                    entry<ArtistRoute> { key ->
                                        ArtistScreen(
                                            id = key.id,
                                            cover = key.cover,
                                            onBack = nav::goBack,
                                            onAlbum = { id, cover -> nav.navigate(AlbumRoute(id, cover)) },
                                            contentPadding = content,
                                        )
                                    }
                                    entry<FolderRoute> { key ->
                                        FolderScreen(
                                            path = key.path,
                                            onBack = nav::goBack,
                                            onFolder = { nav.navigate(FolderRoute(it)) },
                                            contentPadding = content,
                                        )
                                    }
                                    entry<PlaylistRoute> { key ->
                                        PlaylistScreen(
                                            id = key.id,
                                            cover = key.cover,
                                            onBack = nav::goBack,
                                            contentPadding = content,
                                        )
                                    }
                                }
                                SharedTransitionLayout {
                                    CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                                        NavDisplay(
                                            entries = navigationState.toEntries(entryProvider),
                                            onBack = nav::goBack,
                                            transitionSpec = {
                                                if (navigationState.lastWasTabSwitch) {
                                                    NavTransitions.tabSwitch()
                                                } else {
                                                    NavTransitions.push()
                                                }
                                            },
                                            popTransitionSpec = {
                                                if (navigationState.lastWasTabSwitch) {
                                                    NavTransitions.tabSwitch()
                                                } else {
                                                    NavTransitions.pop()
                                                }
                                            },
                                            predictivePopTransitionSpec = { NavTransitions.predictivePop() },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerSheet(playerSheet) {
                        NowPlayingScreen(onClose = { playerSheet.close() })
                    }
                }
            }

            addToPlaylist?.let { ids -> AddToPlaylistDialog(ids, onDismiss = { addToPlaylist = null }) }
        }
    }

    /**
     * Mini player e barra de navegação flutuantes: dois cartões arredondados que não encostam
     * nas bordas, sobre um degradê que esconde o conteúdo rolando por baixo.
     */
    @Composable
    private fun BottomChrome(
        sheet: PlayerSheetState,
        state: NavigationState,
        nav: Navigator,
        isAdmin: Boolean,
        showNavigation: Boolean,
    ) {
        val surface = MaterialTheme.colorScheme.surface
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to surface.copy(alpha = 0.9f), 1f to surface))
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        ) {
            if (showNavigation) {
                MiniPlayer(sheet)
                BottomBar(state, nav, isAdmin)
            } else {
                Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    MiniPlayer(sheet, Modifier.widthIn(max = 720.dp))
                }
            }
        }
    }

    @Composable
    private fun NavigationRailChrome(
        state: NavigationState,
        nav: Navigator,
        isAdmin: Boolean,
        modifier: Modifier = Modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 3.dp,
            modifier = modifier
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
                .statusBarsPadding()
                .navigationBarsPadding()
                .width(88.dp)
                .fillMaxHeight(),
        ) {
            NavigationRail(
                modifier = Modifier.fillMaxHeight(),
                containerColor = Color.Transparent,
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                navigationTabs(isAdmin).forEach { tab ->
                    val selected = tab.route == state.topLevelRoute
                    NavigationRailItem(
                        selected = selected,
                        onClick = { nav.navigate(tab.route) },
                        icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                        label = { Text(tab.label) },
                        alwaysShowLabel = true,
                    )
                }
            }
        }
    }

    /**
     * Barra de abas desenhada à mão: uma linha com uma célula de peso igual por aba. O
     * ShortNavigationBar do Material 3 mostrava só o Início em alguns aparelhos (v0.6.0 a
     * v0.7.0), então a barra não depende mais do layout dele.
     */
    @Composable
    private fun BottomBar(state: NavigationState, nav: Navigator, isAdmin: Boolean) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .padding(horizontal = 8.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Downloads gravam na biblioteca compartilhada; o servidor só aceita contas admin.
                navigationTabs(isAdmin).forEach { tab ->
                    BottomBarItem(
                        tab = tab,
                        selected = tab.route == state.topLevelRoute,
                        onClick = { nav.navigate(tab.route) },
                        modifier = Modifier.weight(1f),
                    )
                }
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

@Composable
private fun BottomBarItem(tab: Tab, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val indicator by animateColorAsState(
        if (selected) colors.secondaryContainer else Color.Transparent,
        label = "indicador da aba",
    )
    val content = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(width = 56.dp, height = 32.dp)
                .clip(CircleShape)
                .background(indicator),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null, tint = content)
        }
        Text(
            tab.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
