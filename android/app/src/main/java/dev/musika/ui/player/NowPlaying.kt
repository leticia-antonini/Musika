package dev.musika.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.musika.data.api.Track
import dev.musika.player.PlayerController
import dev.musika.player.PlayerState
import dev.musika.player.RepeatMode
import dev.musika.ui.components.Cover
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.ArtistRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.theme.MusikaTheme
import dev.musika.ui.theme.rememberCoverColor
import kotlin.math.roundToInt

/** Tela cheia do player, na cor da capa. Arrastar para baixo ou voltar fecha. */
@Composable
fun NowPlaying(state: PlayerState, player: PlayerController, favorite: Boolean, onClose: () -> Unit) {
    val track = state.current ?: return
    val seed = rememberCoverColor(track.coverId)
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val closeDistance = with(LocalDensity.current) { 160.dp.toPx() }
    val position by player.position.collectAsStateWithLifecycle()
    BackHandler(onBack = onClose)

    MusikaTheme(seed = seed) {
        Column(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(0, dragY.roundToInt()) }
                .background(
                    Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceContainerLowest),
                    ),
                )
                .draggable(
                    rememberDraggableState { dragY = (dragY + it).coerceAtLeast(0f) },
                    Orientation.Vertical,
                    onDragStopped = { if (dragY > closeDistance) onClose() else dragY = 0f },
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Header(track, onClose)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AnimatedContent(showLyrics, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "letra") { lyrics ->
                    if (lyrics) {
                        LyricsView(track.id, { position }, player::seekTo, Modifier.fillMaxSize())
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Cover(
                                track.coverId,
                                Modifier.fillMaxWidth().aspectRatio(1f).clickable { showLyrics = true },
                                RoundedCornerShape(48.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            TitleRow(track, favorite)
            Spacer(Modifier.height(8.dp))
            WavySeekBar(position, state.durationMs, state.playing, player::seekTo)
            Spacer(Modifier.height(8.dp))
            Controls(state, player)
            Text(
                audioInfo(track),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            HorizontalFloatingToolbar(
                expanded = true,
                colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
                modifier = Modifier.padding(vertical = 16.dp),
            ) {
                FilledIconToggleButton(checked = showLyrics, onCheckedChange = { showLyrics = it }) { Icon(Icons.Rounded.Lyrics, "Letra") }
                IconButton(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Fila") }
                val actions = LocalTrackActions.current
                IconButton(onClick = { actions.download(listOf(track)) }) { Icon(Icons.Rounded.Download, "Baixar") }
            }
        }
        if (showQueue) QueueSheet(state, player) { showQueue = false }
    }
}

@Composable
private fun Header(track: Track, onClose: () -> Unit) {
    val nav = LocalNavigator.current
    val actions = LocalTrackActions.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.ExpandMore, "Fechar") }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Tocando de",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
            )
            Text(
                track.albumTitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.basicMarquee().clickable {
                    onClose()
                    nav.open(AlbumRoute(track.albumId))
                },
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mais opções") }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Adicionar à playlist") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = { menu = false; actions.addToPlaylist(listOf(track)) },
                )
                DropdownMenuItem(
                    text = { Text("Ir para o álbum") },
                    leadingIcon = { Icon(Icons.Rounded.Album, null) },
                    onClick = { menu = false; onClose(); nav.open(AlbumRoute(track.albumId)) },
                )
                DropdownMenuItem(
                    text = { Text("Ir para o artista") },
                    leadingIcon = { Icon(Icons.Rounded.Person, null) },
                    onClick = { menu = false; onClose(); nav.open(ArtistRoute(track.artistId)) },
                )
            }
        }
    }
}

@Composable
private fun TitleRow(track: Track, favorite: Boolean) {
    val actions = LocalTrackActions.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.headlineMediumEmphasized, maxLines = 1, modifier = Modifier.basicMarquee())
            Text(
                track.artistName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        FilledTonalIconToggleButton(checked = favorite, onCheckedChange = { actions.toggleFavorite(track) }) {
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (favorite) "Tirar das favoritas" else "Favoritar",
            )
        }
    }
}

@Composable
private fun Controls(state: PlayerState, player: PlayerController) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconToggleButton(checked = state.shuffle, onCheckedChange = { player.toggleShuffle() }) {
            Icon(Icons.Rounded.Shuffle, if (state.shuffle) "Desligar aleatório" else "Aleatório")
        }
        FilledTonalIconButton(onClick = player::previous, modifier = Modifier.size(64.dp), shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(28.dp))
        }
        FilledIconButton(
            onClick = player::togglePlay,
            modifier = Modifier.size(width = 112.dp, height = 80.dp),
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (state.playing) "Pausar" else "Tocar",
                Modifier.size(40.dp),
            )
        }
        FilledTonalIconButton(
            onClick = player::next,
            enabled = state.index < state.queue.lastIndex || state.repeat == RepeatMode.All,
            modifier = Modifier.size(64.dp),
            shapes = IconButtonDefaults.shapes(),
        ) { Icon(Icons.Rounded.SkipNext, "Próxima", Modifier.size(28.dp)) }
        IconToggleButton(checked = state.repeat != RepeatMode.Off, onCheckedChange = { player.cycleRepeat() }) {
            Icon(
                if (state.repeat == RepeatMode.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                when (state.repeat) {
                    RepeatMode.Off -> "Repetir"
                    RepeatMode.All -> "Repetindo a fila"
                    RepeatMode.One -> "Repetindo a música"
                },
            )
        }
    }
}

private fun audioInfo(track: Track): String {
    val format = when {
        track.mime.contains("flac") -> "FLAC"
        track.mime.contains("mpeg") -> "MP3"
        track.mime.contains("mp4") || track.mime.contains("aac") -> "AAC"
        track.mime.contains("ogg") -> "OGG"
        track.mime.contains("opus") -> "OPUS"
        track.mime.contains("wav") -> "WAV"
        else -> track.mime.substringAfter('/').uppercase()
    }
    return listOfNotNull(format, track.bitrate?.let { "$it kbps" }).joinToString(" · ")
}
