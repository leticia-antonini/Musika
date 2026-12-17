package dev.musika.ui.nav

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable sealed interface Route : NavKey

@Serializable data object HomeRoute : Route
@Serializable data object LibraryRoute : Route
@Serializable data object SearchRoute : Route
@Serializable data object PlaylistsRoute : Route
@Serializable data object DeezerRoute : Route
/** Página de um artista do Deezer (aba Baixar); [name] aparece enquanto a página carrega. */
@Serializable data class DeezerArtistRoute(val id: String, val name: String) : Route
@Serializable data class AlbumRoute(val id: Long) : Route
@Serializable data class ArtistRoute(val id: Long) : Route
@Serializable data class FolderRoute(val path: String) : Route
@Serializable data class PlaylistRoute(val id: Long) : Route
@Serializable data object FavoritesRoute : Route
/** Descobrir (só admin). */
@Serializable data object DiscoverRoute : Route
/** Mix automático (humor ou top) pela chave do servidor. */
@Serializable data class MixRoute(val key: String) : Route
@Serializable data object OfflineRoute : Route
@Serializable data object SettingsRoute : Route
@Serializable data object UsersRoute : Route
@Serializable data object LibraryToolsRoute : Route
@Serializable data object StatsRoute : Route
/** Lista completa de um top ([kind] = artists, albums ou tracks) no período [from, to). */
@Serializable data class StatsTopRoute(val kind: String, val from: Long?, val to: Long?, val period: String) : Route
@Serializable data object ListenHistoryRoute : Route
@Serializable data object MissingRoute : Route
@Serializable data object LastfmRoute : Route
@Serializable data object YearRecapRoute : Route

enum class Tab(val label: String, val icon: ImageVector, val root: Route) {
    Home("Início", Icons.Rounded.Home, HomeRoute),
    Library("Biblioteca", Icons.Rounded.LibraryMusic, LibraryRoute),
    Search("Buscar", Icons.Rounded.Search, SearchRoute),
    Playlists("Playlists", Icons.AutoMirrored.Rounded.PlaylistPlay, PlaylistsRoute),

    /** Só para admin: baixar do Deezer para a biblioteca do servidor. */
    Deezer("Baixar", Icons.Rounded.CloudDownload, DeezerRoute),
}
