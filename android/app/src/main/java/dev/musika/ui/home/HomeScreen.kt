package dev.musika.ui.home

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import dev.musika.offline.OfflineStatus
import dev.musika.ui.common.Load
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.offline.libraryOrder
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.musika.AppContainer
import dev.musika.data.api.Album
import dev.musika.data.api.Mix
import dev.musika.data.api.Release
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import android.widget.Toast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import dev.musika.data.api.Track
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.greeting
import dev.musika.ui.components.Cover
import dev.musika.ui.components.LoadContent
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.components.TrackRow
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.FavoritesRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.nav.MixRoute
import dev.musika.ui.nav.DiscoverRoute
import androidx.compose.material.icons.rounded.Explore
import dev.musika.ui.stats.utcOffsetMinutes
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import dev.musika.ui.nav.OfflineRoute
import dev.musika.ui.nav.SettingsRoute
import dev.musika.ui.nav.StatsRoute
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalTime

data class HomeData(
    val mix: List<Track>,
    val recentAlbums: List<Album>,
    val recent: List<Track>,
    val top: List<Track>,
    val mixes: List<Mix> = emptyList(),
    val releases: List<Release> = emptyList(),
)

class HomeViewModel(private val app: AppContainer) : LoadViewModel<HomeData>() {
    init {
        start()
    }

    /** Baixar (admin) ou dispensar um lançamento; some da lista na hora. Devolve o erro, se houver. */
    suspend fun answerRelease(release: Release, download: Boolean): String? {
        val result = attempt {
            if (download) app.api.downloadRelease(release.id) else app.api.dismissRelease(release.id)
        }
        result.onSuccess { update { data -> data.copy(releases = data.releases.filterNot { it.id == release.id }) } }
        return result.exceptionOrNull()?.userMessage()
    }

    override suspend fun load(): HomeData = coroutineScope {
        val api = app.api
        val mix = async { api.randomTracks(50) }
        val albums = async { api.recentAlbums(20) }
        val recent = async { api.recentlyPlayed(6) }
        val top = async { api.mostPlayed(6) }
        // Os mixes são um extra: se falharem (servidor antigo), a Home abre sem eles.
        val mixes = async { runCatching { api.mixes(utcOffsetMinutes()) }.getOrDefault(emptyList()) }
        val releases = async { runCatching { api.releases() }.getOrDefault(emptyList()) }
        HomeData(mix.await(), albums.await(), recent.await(), top.await(), mixes.await(), releases.await())
    }
}

@Composable
fun HomeScreen(vm: HomeViewModel, app: AppContainer) {
    val nav = LocalNavigator.current
    val actions = LocalTrackActions.current
    val favorites by app.favorites.ids.collectAsStateWithLifecycle()
    val playingId by app.nowPlayingId.collectAsStateWithLifecycle()
    val offline by app.offline.tracks.collectAsStateWithLifecycle()
    val downloaded = offline.values.filter { it.status == OfflineStatus.Done }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            greeting(LocalTime.now().hour),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            app.session.user?.username.orEmpty().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.displayMediumEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { nav.open(SettingsRoute) }) { Icon(Icons.Rounded.Settings, "Configurações") }
                }
            }
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(onClick = { nav.open(FavoritesRoute) }, label = { Text("Favoritas") }, leadingIcon = { Icon(Icons.Rounded.Favorite, null) })
                    AssistChip(onClick = { nav.open(OfflineRoute) }, label = { Text("Baixadas") }, leadingIcon = { Icon(Icons.Rounded.DownloadDone, null) })
                    AssistChip(onClick = { nav.open(StatsRoute) }, label = { Text("Estatísticas") }, leadingIcon = { Icon(Icons.Rounded.BarChart, null) })
                    if (app.session.user?.isAdmin == true) {
                        AssistChip(onClick = { nav.open(DiscoverRoute) }, label = { Text("Descobrir") }, leadingIcon = { Icon(Icons.Rounded.Explore, null) })
                    }
                }
            }
            // Sem servidor: em vez do erro, o que foi baixado.
            val state = vm.state
            if (state is Load.Error && downloaded.isNotEmpty()) {
                item { OfflineBanner(state.message, vm::retry) }
                item { SectionTitle("Baixadas") }
                val tracks = downloaded.libraryOrder()
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, { actions.play(tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                }
                return@LazyColumn
            }
            item {
                LoadContent(vm.state, vm::retry, Modifier.height(320.dp)) { data ->
                    Column {
                        MixCard(data.mix) { actions.play(data.mix) }
                        if (data.mixes.isNotEmpty()) {
                            SectionTitle("Feitos para você")
                            MadeForYou(data.mixes) { nav.open(MixRoute(it.key)) }
                        }
                        if (data.releases.isNotEmpty()) {
                            SectionTitle("Lançamentos")
                            Releases(data.releases, app.session.user?.isAdmin == true) { release, download ->
                                scope.launch {
                                    vm.answerRelease(release, download)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                                    if (download) Toast.makeText(context, "Baixando ${release.title}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        if (data.recentAlbums.isNotEmpty()) {
                            SectionTitle("Adicionados recentemente")
                            RecentAlbums(data.recentAlbums) { nav.open(AlbumRoute(it.id)) }
                        }
                        if (data.recent.isNotEmpty()) {
                            SectionTitle("Tocadas recentemente")
                            data.recent.forEachIndexed { i, t ->
                                TrackRow(t, { actions.play(data.recent, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                            }
                        }
                        if (data.top.isNotEmpty()) {
                            SectionTitle("Mais tocadas")
                            data.top.forEachIndexed { i, t ->
                                TrackRow(t, { actions.play(data.top, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MixCard(mix: List<Track>, onPlay: () -> Unit) {
    val covers = mix.mapNotNull { it.coverId }.distinct()
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(36.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Seu mix", style = MaterialTheme.typography.headlineMediumEmphasized)
                Text("${mix.size} músicas aleatórias", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onPlay, enabled = mix.isNotEmpty(), shapes = ButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Tocar")
                }
            }
            Box(Modifier.size(120.dp)) {
                Cover(covers.getOrNull(0), Modifier.size(78.dp).align(Alignment.TopEnd), MaterialShapes.Cookie7Sided.toShape())
                Cover(covers.getOrNull(1), Modifier.size(70.dp).align(Alignment.BottomStart), MaterialShapes.Clover4Leaf.toShape())
                Cover(
                    covers.getOrNull(2),
                    Modifier.size(48.dp).align(Alignment.BottomEnd).offset((-6).dp),
                    MaterialShapes.Sunny.toShape(),
                )
            }
        }
    }
}

@Composable
private fun MadeForYou(mixes: List<Mix>, onOpen: (Mix) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(mixes, key = { it.key }) { mix ->
            Column(Modifier.width(156.dp).clip(MaterialTheme.shapes.large).clickable { onOpen(mix) }) {
                CoverMosaic(mix.coverIds, Modifier.size(156.dp).clip(MaterialTheme.shapes.extraLarge))
                Text(
                    mix.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    mix.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Uma capa só, ou quatro em grade quando o mix tem álbuns diferentes. */
@Composable
private fun CoverMosaic(coverIds: List<String>, modifier: Modifier) {
    if (coverIds.size < 4) {
        Cover(coverIds.firstOrNull(), modifier)
        return
    }
    Column(modifier) {
        for (row in 0..1) {
            Row(Modifier.weight(1f)) {
                for (col in 0..1) Cover(coverIds[row * 2 + col], Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun Releases(releases: List<Release>, canDownload: Boolean, onAnswer: (Release, Boolean) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(releases, key = { it.id }) { release ->
            Column(Modifier.width(156.dp)) {
                Box(Modifier.size(156.dp).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    if (release.coverUrl != null) {
                        AsyncImage(release.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
                Text(
                    release.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    "${release.artist} · ${releaseDate(release.releaseDate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row {
                    if (canDownload) {
                        if (release.status == "downloading") {
                            Text("Baixando…", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(12.dp))
                        } else {
                            IconButton(onClick = { onAnswer(release, true) }) { Icon(Icons.Rounded.CloudDownload, "Baixar ${release.title}") }
                        }
                    }
                    IconButton(onClick = { onAnswer(release, false) }) { Icon(Icons.Rounded.Close, "Dispensar ${release.title}") }
                }
            }
        }
    }
}

/** "2026-12-10" vira "10/12". */
private fun releaseDate(date: String): String =
    date.split("-").takeIf { it.size == 3 }?.let { (_, m, d) -> "$d/$m" } ?: date

@Composable
private fun RecentAlbums(albums: List<Album>, onOpen: (Album) -> Unit) {
    HorizontalMultiBrowseCarousel(
        state = rememberCarouselState { albums.size },
        preferredItemWidth = 200.dp,
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.height(220.dp),
    ) { i ->
        val album = albums[i]
        Box(Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.extraLarge).clickable { onOpen(album) }) {
            Cover(album.coverId, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.65f)),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Text(album.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(album.artistName, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun OfflineBanner(message: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text("Sem conexão com o servidor", style = MaterialTheme.typography.titleSmall)
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            TextButton(onClick = onRetry) { Text("Tentar") }
        }
    }
}
