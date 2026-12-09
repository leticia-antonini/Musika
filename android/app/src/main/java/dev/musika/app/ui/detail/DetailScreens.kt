package dev.musika.app.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import dev.musika.app.ui.components.CoverTransition
import dev.musika.app.ui.components.Loadable
import dev.musika.app.ui.components.rememberFadeIn
import dev.musika.app.ui.components.sharedCover
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.musika.app.data.api.Track
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverCard
import dev.musika.app.ui.components.CoverImage
import dev.musika.app.ui.components.EmptyState
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.SectionTitle
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.rememberTrackListState
import dev.musika.app.ui.components.FastScrollbar
import dev.musika.app.ui.components.SearchableList
import dev.musika.app.ui.components.formatDuration
import dev.musika.app.ui.components.rememberLoadable
import dev.musika.app.ui.library.FolderContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, modifier = Modifier.semantics { heading() }) },
        navigationIcon = {
            // Voltar num botão redondo preenchido, como os botões dos cabeçalhos das abas.
            FilledTonalIconButton(
                onClick = onBack,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
            }
        },
        actions = { actions() },
    )
}

/**
 * Cabeçalho com capa grande e botões Tocar / Aleatório / Adicionar à playlist.
 * @param sharedKey chave do shared element da capa, quando a tela foi aberta a partir dela.
 * @param animateIn faz o texto e os botões entrarem com animação (quando a capa já estava na
 *   tela durante o carregamento e só o resto é novo).
 */
@Composable
fun CollectionHeader(
    title: String,
    subtitle: String,
    coverId: String?,
    tracks: List<Track>,
    sharedKey: String? = null,
    animateIn: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(36.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CoverImage(coverId, 240.dp, Modifier.sharedCover(sharedKey), corner = 28.dp)
            val details = remember { MutableTransitionState(!animateIn).apply { targetState = true } }
            AnimatedVisibility(
                visibleState = details,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(tween(300, delayMillis = 60)),
            ) {
                CollectionDetails(title, subtitle, tracks)
            }
        }
    }
}

/** Mesmo lugar e tamanho da capa do [CollectionHeader], para a capa não pular quando os dados chegam. */
@Composable
internal fun CollectionHeaderPlaceholder(cover: CoverTransition) {
    Surface(
        shape = RoundedCornerShape(36.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CoverImage(cover.coverId, 240.dp, Modifier.sharedCover(cover.key), corner = 28.dp)
            Spacer(Modifier.height(32.dp))
            CircularWavyProgressIndicator()
        }
    }
}

@Composable
private fun CollectionDetails(title: String, subtitle: String, tracks: List<Track>) {
    val actions = LocalAppActions.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.wrapContentWidth(),
        ) {
            Button(
                onClick = { actions.player.play(tracks) },
                enabled = tracks.isNotEmpty(),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.heightIn(min = ButtonDefaults.MediumContainerHeight),
                contentPadding = ButtonDefaults.MediumContentPadding,
            ) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(ButtonDefaults.MediumIconSize))
                Spacer(Modifier.width(ButtonDefaults.MediumIconSpacing))
                Text("Tocar", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
            }
            FilledTonalButton(
                onClick = { actions.player.play(tracks, shuffle = true) },
                enabled = tracks.isNotEmpty(),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.heightIn(min = ButtonDefaults.MediumContainerHeight),
                contentPadding = ButtonDefaults.MediumContentPadding,
            ) {
                Icon(Icons.Default.Shuffle, null, Modifier.size(ButtonDefaults.MediumIconSize))
                Spacer(Modifier.width(ButtonDefaults.MediumIconSpacing))
                Text("Aleatório", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
            }
            OutlinedIconButton(
                onClick = { actions.addToPlaylist(tracks.map { it.id }) },
                enabled = tracks.isNotEmpty(),
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
            ) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Adicionar tudo a uma playlist")
            }
        }
    }
}

@Composable
fun AlbumScreen(
    id: Long,
    cover: CoverTransition?,
    onBack: () -> Unit,
    onArtist: (Long) -> Unit,
    contentPadding: PaddingValues,
) {
    val actions = LocalAppActions.current
    val album = rememberLoadable(id) { actions.repository.album(id) }
    val trackList = rememberTrackListState()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("", onBack)
        // Aberta a partir de uma capa, a tela já mostra a capa no lugar dela enquanto carrega:
        // a transição compartilhada tem onde pousar e, quando os dados chegam, só o resto entra.
        if (cover != null && album.state is Loadable.Loading) {
            CollectionHeaderPlaceholder(cover)
            return@Column
        }
        LoadableContent(album) { a ->
            // Só anima a entrada na primeira vez (não ao voltar para a tela pela pilha).
            var revealed by rememberSaveable { mutableStateOf(false) }
            val animateIn = cover != null && !revealed
            LaunchedEffect(Unit) { revealed = true }
            val rows = rememberFadeIn(enabled = animateIn)
            LazyColumn(contentPadding = contentPadding) {
                item(key = "header") {
                    CollectionHeader(
                        a.title,
                        listOfNotNull(a.artistName, a.year?.toString(), "${a.trackCount} músicas", formatDuration(a.duration))
                            .joinToString(" · "),
                        a.coverId ?: cover?.coverId,
                        a.tracks,
                        sharedKey = cover?.key,
                        animateIn = animateIn,
                    )
                }
                item(key = "artist") {
                    TextButtonRow("Ver artista: ${a.artistName}", Modifier.graphicsLayer { alpha = rows.value }) {
                        onArtist(a.artistId)
                    }
                }
                itemsIndexed(a.tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                    TrackRow(
                        track,
                        trackList,
                        onClick = { actions.player.play(a.tracks, i) },
                        modifier = Modifier.graphicsLayer { alpha = rows.value },
                        leading = {
                            Text(
                                (track.trackNo ?: (i + 1)).toString(),
                                modifier = Modifier.width(32.dp),
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TextButtonRow(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier.padding(horizontal = 8.dp),
    ) {
        Text(text)
    }
}

@Composable
fun ArtistScreen(
    id: Long,
    cover: CoverTransition?,
    onBack: () -> Unit,
    onAlbum: (Long, CoverTransition?) -> Unit,
    contentPadding: PaddingValues,
) {
    val actions = LocalAppActions.current
    val artist = rememberLoadable(id) { actions.repository.artist(id) }
    val trackList = rememberTrackListState()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("", onBack)
        if (cover != null && artist.state is Loadable.Loading) {
            CollectionHeaderPlaceholder(cover)
            return@Column
        }
        LoadableContent(artist) { a ->
            LazyColumn(contentPadding = contentPadding) {
                item(key = "header") {
                    CollectionHeader(
                        a.name,
                        "${a.albumCount} álbuns · ${a.trackCount} músicas",
                        a.coverId ?: cover?.coverId,
                        a.tracks,
                        sharedKey = cover?.key,
                    )
                }
                if (a.albums.isNotEmpty()) {
                    item(key = "albums-title") { SectionTitle("Álbuns") }
                    item(key = "albums-row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(a.albums, key = { it.id }, contentType = { "album" }) { album ->
                                val cover = CoverTransition("album-${album.id}@artist", album.coverId)
                                CoverCard(
                                    album.title,
                                    album.year?.toString() ?: "",
                                    album.coverId,
                                    { onAlbum(album.id, cover) },
                                    sharedKey = cover.key,
                                )
                            }
                        }
                    }
                }
                item(key = "tracks-title") { SectionTitle("Músicas") }
                itemsIndexed(a.tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                    TrackRow(track, trackList, onClick = { actions.player.play(a.tracks, i) })
                }
            }
        }
    }
}

@Composable
fun FolderScreen(path: String, onBack: () -> Unit, onFolder: (String) -> Unit, contentPadding: PaddingValues) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar(path.substringAfterLast('/').ifEmpty { "Pastas" }, onBack)
        FolderContent(path, onFolder, contentPadding)
    }
}

@Composable
fun FavoritesScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val favorites = rememberLoadable { actions.repository.favorites() }
    val trackList = rememberTrackListState()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Favoritas", onBack)
        LoadableContent(favorites) { all ->
            if (all.isEmpty()) return@LoadableContent EmptyState("Toque no coração de uma música para favoritá-la.")
            SearchableList(all, "Buscar nas favoritas", { listOf(it.title, it.artistName, it.albumTitle) }) { tracks ->
                val listState = rememberLazyListState()
                LazyColumn(state = listState, contentPadding = contentPadding) {
                    item(key = "header") {
                        CollectionHeader("Favoritas", "${all.size} músicas", all.firstOrNull()?.coverId, tracks)
                    }
                    itemsIndexed(tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                        TrackRow(track, trackList, onClick = { actions.player.play(tracks, i) }, modifier = Modifier.animateItem())
                    }
                }
                FastScrollbar(listState, contentPadding)
            }
        }
    }
}
