package dev.musika.app.ui.player

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import dev.musika.app.playback.PlayerConnection
import dev.musika.app.playback.PlayerUiState
import dev.musika.app.ui.LocalAppActions
import kotlinx.coroutines.launch

/** Barra compacta acima da navegação inferior. Toque abre a tela "Tocando agora". */
@Composable
fun MiniPlayer(onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val player = LocalAppActions.current.player
    val state by player.state.collectAsStateWithLifecycle()
    // Lida só dentro do lambda de progresso (fase de desenho): a posição não recompõe o MiniPlayer.
    val position = player.position.collectAsStateWithLifecycle()
    if (!state.hasMedia) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(onClick = onExpand),
    ) {
        Column {
            Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(state, Modifier.size(48.dp), MaterialTheme.shapes.large)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.current?.title?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        state.current?.artist?.toString().orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalIconButton(onClick = player::togglePlay, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pausar" else "Tocar",
                    )
                }
                IconButton(onClick = { player.next() }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Próxima")
                }
            }
            LinearWavyProgressIndicator(
                progress = {
                    val duration = state.durationMs
                    if (duration > 0) position.value.toFloat() / duration else 0f
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun Artwork(state: PlayerUiState, modifier: Modifier, shape: Shape) {
    Box(modifier.clip(shape)) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxSize()) {}
        AsyncImage(
            model = state.current?.artworkUri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun formatMs(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * Slider e tempos. É o único trecho de "Tocando agora" que recompõe a cada atualização da
 * posição; o resto da tela só muda com eventos do player.
 */
@Composable
private fun SeekBar(player: PlayerConnection, durationMs: Long) {
    val positionMs by player.position.collectAsStateWithLifecycle()
    // Enquanto o usuário arrasta o slider, mostramos a posição do dedo, não a do player.
    var dragging by remember { mutableStateOf(false) }
    val slider = remember { SliderState() }
    val duration = durationMs.coerceAtLeast(1)
    if (!dragging) slider.value = (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    Slider(
        state = slider,
        onValueChange = {
            dragging = true
            slider.value = it
        },
        onValueChangeFinished = {
            player.seekTo((slider.value * duration).toLong())
            dragging = false
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val shown = if (dragging) (slider.value * duration).toLong() else positionMs
        Text(formatMs(shown), style = MaterialTheme.typography.labelMedium)
        Text(formatMs(durationMs), style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val actions = LocalAppActions.current
    val player = actions.player
    val state by player.state.collectAsStateWithLifecycle()
    // Não é lida aqui: vai como provedor para a letra, que a observa sozinha.
    val position = player.position.collectAsStateWithLifecycle()
    val favorites by actions.repository.favoriteIds.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Fechar")
                }
                Text(
                    "Tocando agora",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                IconToggleButton(
                    checked = showLyrics,
                    onCheckedChange = { showLyrics = it },
                    shapes = IconButtonDefaults.toggleableShapes(),
                ) {
                    Icon(Icons.Default.Lyrics, contentDescription = if (showLyrics) "Mostrar capa" else "Mostrar letra")
                }
                IconButton(onClick = { showQueue = true }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Fila")
                }
            }
            val trackId = state.currentTrackId
            if (showLyrics && trackId != null) {
                LyricsView(
                    trackId = trackId,
                    position = { position.value },
                    onSeek = player::seekTo,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
                Artwork(
                    state,
                    Modifier.fillMaxWidth().widthIn(max = 420.dp).aspectRatio(1f),
                    RoundedCornerShape(32.dp),
                )
                Spacer(Modifier.weight(1f))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        state.current?.title?.toString().orEmpty(),
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(state.current?.artist, state.current?.albumTitle).joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val id = state.currentTrackId
                if (id != null) {
                    val fav = id in favorites
                    FilledTonalIconToggleButton(
                        checked = fav,
                        onCheckedChange = { scope.launch { runCatching { actions.repository.toggleFavorite(id) } } },
                        shapes = IconButtonDefaults.toggleableShapes(),
                    ) {
                        Icon(
                            if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = if (fav) "Remover dos favoritos" else "Favoritar",
                        )
                    }
                }
            }

            SeekBar(player, state.durationMs)
            Spacer(Modifier.height(16.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconToggleButton(
                    checked = state.shuffle,
                    onCheckedChange = { player.toggleShuffle() },
                    shapes = IconButtonDefaults.toggleableShapes(),
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = "Aleatório")
                }
                // Anterior · tocar/pausar · próxima: grupo expressivo em que o botão pressionado
                // cresce e empurra os vizinhos.
                ButtonGroup(
                    overflowIndicator = {},
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween * 4),
                ) {
                    customItem(
                        buttonGroupContent = {
                            val source = remember { MutableInteractionSource() }
                            FilledTonalIconButton(
                                onClick = { player.previous() },
                                shapes = IconButtonDefaults.shapes(),
                                interactionSource = source,
                                modifier = Modifier
                                    .size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Narrow))
                                    .animateWidth(source),
                            ) {
                                Icon(
                                    Icons.Default.SkipPrevious,
                                    contentDescription = "Anterior",
                                    modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                                )
                            }
                        },
                        menuContent = {},
                    )
                    customItem(
                        buttonGroupContent = {
                            val source = remember { MutableInteractionSource() }
                            FilledIconButton(
                                onClick = player::togglePlay,
                                shapes = IconButtonDefaults.shapes(),
                                interactionSource = source,
                                modifier = Modifier
                                    .size(IconButtonDefaults.largeContainerSize(IconButtonDefaults.IconButtonWidthOption.Wide))
                                    .animateWidth(source),
                            ) {
                                Icon(
                                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (state.isPlaying) "Pausar" else "Tocar",
                                    modifier = Modifier.size(IconButtonDefaults.largeIconSize),
                                )
                            }
                        },
                        menuContent = {},
                    )
                    customItem(
                        buttonGroupContent = {
                            val source = remember { MutableInteractionSource() }
                            FilledTonalIconButton(
                                onClick = { player.next() },
                                shapes = IconButtonDefaults.shapes(),
                                interactionSource = source,
                                modifier = Modifier
                                    .size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Narrow))
                                    .animateWidth(source),
                            ) {
                                Icon(
                                    Icons.Default.SkipNext,
                                    contentDescription = "Próxima",
                                    modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                                )
                            }
                        },
                        menuContent = {},
                    )
                }
                IconToggleButton(
                    checked = state.repeatMode != Player.REPEAT_MODE_OFF,
                    onCheckedChange = { player.cycleRepeat() },
                    shapes = IconButtonDefaults.toggleableShapes(),
                ) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repetir",
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showQueue) {
        ModalBottomSheet(onDismissRequest = { showQueue = false }) {
            Text("Fila", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.queueIndex.coerceAtLeast(0))
            LazyColumn(state = listState) {
                itemsIndexed(state.queue, key = { i, e -> "$i-${e.trackId}" }) { i, entry ->
                    val current = i == state.queueIndex
                    ListItem(
                        supportingContent = { Text(entry.artist, maxLines = 1) },
                        colors = if (current) {
                            ListItemDefaults.colors(headlineColor = MaterialTheme.colorScheme.primary)
                        } else {
                            ListItemDefaults.colors()
                        },
                        trailingContent = {
                            if (!current) {
                                IconButton(onClick = { player.removeFromQueue(i) }, shapes = IconButtonDefaults.shapes()) {
                                    Icon(Icons.Default.Close, contentDescription = "Remover da fila")
                                }
                            }
                        },
                        modifier = Modifier.clickable { player.skipToQueueItem(i) },
                    ) { Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}
