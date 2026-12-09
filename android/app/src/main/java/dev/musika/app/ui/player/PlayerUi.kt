package dev.musika.app.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import dev.musika.app.playback.EXTRA_BITRATE
import dev.musika.app.playback.EXTRA_MIME
import dev.musika.app.playback.PlayerConnection
import dev.musika.app.playback.PlayerUiState
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.stableKeys
import dev.musika.app.ui.theme.ArtworkTheme
import kotlinx.coroutines.launch

/**
 * Barra compacta acima da navegação inferior. Tocar abre a tela "Tocando agora"; arrastar para
 * cima puxa a tela junto com o dedo. Entra e sai encolhendo quando a fila começa ou acaba.
 */
@Composable
fun MiniPlayer(sheet: PlayerSheetState, modifier: Modifier = Modifier) {
    val player = LocalAppActions.current.player
    val state by player.state.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = state.hasMedia,
        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
        modifier = modifier,
    ) {
        // Cores da capa da música atual, como no "Tocando agora".
        ArtworkTheme(state.current?.artworkUri) { MiniPlayerContent(state, player, sheet) }
    }
}

@Composable
private fun MiniPlayerContent(state: PlayerUiState, player: PlayerConnection, sheet: PlayerSheetState) {
    // Lida só dentro do lambda de progresso (fase de desenho): a posição não recompõe o MiniPlayer.
    val position = player.position.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    Surface(
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = shape,
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(shape)
            .draggable(
                state = rememberDraggableState { delta -> sheet.dragBy(delta) },
                orientation = Orientation.Vertical,
                onDragStopped = { velocity -> sheet.settle(velocity) },
            )
            .clickable { sheet.open() },
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Capa redonda dentro de um anel ondulado que mostra o progresso da faixa.
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                CircularWavyProgressIndicator(
                    progress = {
                        val duration = state.durationMs
                        if (duration > 0) (position.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    },
                    color = colors.primary,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxSize(),
                )
                Artwork(state, Modifier.size(44.dp), CircleShape)
            }
            Spacer(Modifier.width(12.dp))
            TrackTitle(
                title = state.current?.title?.toString().orEmpty(),
                subtitle = state.current?.artist?.toString().orEmpty(),
                titleStyle = MaterialTheme.typography.titleMedium,
                subtitleStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            // Anterior · tocar/pausar · próxima: o de tocar se destaca na cor primária.
            val skipColors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.onPrimaryContainer.copy(alpha = 0.1f),
                contentColor = colors.onPrimaryContainer,
            )
            FilledTonalIconButton(
                onClick = { player.previous() },
                shapes = IconButtonDefaults.shapes(),
                colors = skipColors,
            ) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior")
            }
            Spacer(Modifier.width(4.dp))
            FilledIconButton(
                onClick = player::togglePlay,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
            ) {
                PlayPauseIcon(state.isPlaying)
            }
            Spacer(Modifier.width(4.dp))
            FilledTonalIconButton(
                onClick = { player.next() },
                shapes = IconButtonDefaults.shapes(),
                colors = skipColors,
            ) {
                Icon(Icons.Default.SkipNext, contentDescription = "Próxima")
            }
        }
    }
}

/**
 * Título e subtítulo da faixa. Ao trocar de faixa, o texto novo entra deslizando na direção
 * da troca, em vez de só ser substituído.
 */
@Composable
private fun TrackTitle(
    title: String,
    subtitle: String,
    titleStyle: TextStyle,
    subtitleStyle: TextStyle,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
) {
    AnimatedContent(
        targetState = title to subtitle,
        transitionSpec = {
            (slideInVertically { it / 2 } + fadeIn(tween(220, delayMillis = 60)))
                .togetherWith(slideOutVertically { -it / 2 } + fadeOut(tween(90)))
                .using(SizeTransform(clip = false))
        },
        contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
        label = "trackTitle",
        modifier = modifier,
    ) { (t, sub) ->
        val align = if (centered) TextAlign.Center else TextAlign.Start
        // O subtítulo segue a cor do conteúdo (mini player colorido, tela do player), mais suave.
        Column(horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
            Text(t, style = titleStyle, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                sub,
                style = subtitleStyle,
                color = LocalContentColor.current.copy(alpha = 0.75f),
                textAlign = align,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Ícone de tocar/pausar que gira e cruza ao trocar. */
@Composable
private fun PlayPauseIcon(isPlaying: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.6f))
                .togetherWith(fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.6f))
        },
        label = "playPause",
    ) { playing ->
        Icon(
            if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = if (playing) "Pausar" else "Tocar",
            modifier = modifier,
        )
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

/** "FLAC · 941 kbps", a partir dos extras da faixa; nulo sem informação. */
private fun audioInfo(metadata: MediaMetadata?): String? {
    val extras = metadata?.extras ?: return null
    val format = extras.getString(EXTRA_MIME)?.let(::formatLabel)
    val kbps = extras.getInt(EXTRA_BITRATE, 0).takeIf { it > 0 }?.let { "$it kbps" }
    return listOfNotNull(format, kbps).joinToString(" · ").ifEmpty { null }
}

private fun formatLabel(mime: String): String = when (mime.substringAfter('/').lowercase()) {
    "flac", "x-flac" -> "FLAC"
    "mpeg", "mp3" -> "MP3"
    "mp4", "m4a", "x-m4a", "aac" -> "AAC"
    "ogg", "vorbis" -> "OGG"
    "opus" -> "Opus"
    "wav", "x-wav", "wave" -> "WAV"
    "aiff", "x-aiff" -> "AIFF"
    else -> mime.substringAfter('/').uppercase()
}

/** Altura dos botões anterior / tocar / próxima. */
private val PlayerControlHeight = 80.dp

private fun formatMs(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * Slider e tempos. É o único trecho de "Tocando agora" que recompõe a cada atualização da
 * posição; o resto da tela só muda com eventos do player.
 */
@Composable
private fun SeekBar(player: PlayerConnection, durationMs: Long, info: String?) {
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
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shown = if (dragging) (slider.value * duration).toLong() else positionMs
        Text(formatMs(shown), style = MaterialTheme.typography.labelMedium)
        // Formato e bitrate do arquivo numa pílula entre os tempos.
        if (info != null) {
            Surface(shape = CircleShape, color = LocalContentColor.current.copy(alpha = 0.1f)) {
                Text(
                    info,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        Text(formatMs(durationMs), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val state by LocalAppActions.current.player.state.collectAsStateWithLifecycle()
    // A tela toda usa as cores da capa da música atual.
    ArtworkTheme(state.current?.artworkUri) { NowPlayingContent(onClose) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingContent(onClose: () -> Unit) {
    val actions = LocalAppActions.current
    val player = actions.player
    val state by player.state.collectAsStateWithLifecycle()
    // Não é lida aqui: vai como provedor para a letra, que a observa sozinha.
    val position = player.position.collectAsStateWithLifecycle()
    val favorites by actions.repository.favoriteIds.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }

    val colors = MaterialTheme.colorScheme
    // A tela toda ganha a cor de destaque do tema, como um "cartão" da música que está tocando.
    Surface(Modifier.fillMaxSize(), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Alça: indica que a tela pode ser arrastada para baixo para fechar.
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.onPrimaryContainer.copy(alpha = 0.4f)),
            )
            val chipColors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.onPrimaryContainer.copy(alpha = 0.1f),
                contentColor = colors.onPrimaryContainer,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalIconButton(
                    onClick = onClose,
                    shapes = IconButtonDefaults.shapes(),
                    colors = chipColors,
                    modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
                ) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Fechar")
                }
                Text(
                    "Tocando agora",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                FilledTonalIconButton(
                    onClick = { showQueue = true },
                    shapes = IconButtonDefaults.shapes(),
                    colors = chipColors,
                    modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
                ) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Fila")
                }
            }
            val trackId = state.currentTrackId
            // Capa ⇄ letra com fade e leve mudança de escala, em vez de trocar de uma vez.
            AnimatedContent(
                targetState = showLyrics && trackId != null,
                transitionSpec = {
                    (fadeIn(tween(220, delayMillis = 90)) + scaleIn(tween(220, delayMillis = 90), initialScale = 0.92f))
                        .togetherWith(fadeOut(tween(90)))
                },
                contentAlignment = Alignment.Center,
                label = "lyricsOrArtwork",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { lyrics ->
                if (lyrics && trackId != null) {
                    LyricsView(
                        trackId = trackId,
                        position = { position.value },
                        onSeek = player::seekTo,
                        modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                    )
                } else {
                    Box(Modifier.fillMaxSize().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                        Artwork(
                            state,
                            Modifier.fillMaxWidth().widthIn(max = 420.dp).aspectRatio(1f),
                            RoundedCornerShape(36.dp),
                        )
                    }
                }
            }

            // Título alinhado à esquerda, com o botão da letra ao lado.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TrackTitle(
                    title = state.current?.title?.toString().orEmpty(),
                    subtitle = listOfNotNull(state.current?.artist, state.current?.albumTitle).joinToString(" · "),
                    titleStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    subtitleStyle = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                FilledTonalIconToggleButton(
                    checked = showLyrics,
                    onCheckedChange = { showLyrics = it },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
                ) {
                    Icon(Icons.Default.Lyrics, contentDescription = if (showLyrics) "Mostrar capa" else "Mostrar letra")
                }
            }
            Spacer(Modifier.height(16.dp))

            SeekBar(player, state.durationMs, audioInfo(state.current))
            Spacer(Modifier.height(16.dp))

            // Anterior · tocar/pausar · próxima: botões grandes num grupo expressivo, em que o
            // pressionado cresce e empurra os vizinhos. Pular na cor primária; tocar na terciária,
            // que contrasta com as duas.
            val bigSkipColors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            )
            ButtonGroup(
                overflowIndicator = {},
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween * 4),
                modifier = Modifier.fillMaxWidth(),
            ) {
                customItem(
                    buttonGroupContent = {
                        val source = remember { MutableInteractionSource() }
                        FilledTonalIconButton(
                            onClick = { player.previous() },
                            shapes = IconButtonDefaults.shapes(),
                            colors = bigSkipColors,
                            interactionSource = source,
                            modifier = Modifier
                                .weight(1f)
                                .height(PlayerControlHeight)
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
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = colors.tertiary,
                                contentColor = colors.onTertiary,
                            ),
                            interactionSource = source,
                            modifier = Modifier
                                .weight(1.2f)
                                .height(PlayerControlHeight)
                                .animateWidth(source),
                        ) {
                            PlayPauseIcon(state.isPlaying, Modifier.size(IconButtonDefaults.largeIconSize))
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
                            colors = bigSkipColors,
                            interactionSource = source,
                            modifier = Modifier
                                .weight(1f)
                                .height(PlayerControlHeight)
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
            Spacer(Modifier.height(20.dp))

            // Barra de modos em pílula: aleatório, repetir e favoritar.
            Surface(
                shape = CircleShape,
                color = colors.onPrimaryContainer.copy(alpha = 0.08f),
                contentColor = colors.onPrimaryContainer,
                modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val modeModifier = Modifier.weight(1f).height(48.dp)
                    FilledTonalIconToggleButton(
                        checked = state.shuffle,
                        onCheckedChange = { player.toggleShuffle() },
                        shapes = IconButtonDefaults.toggleableShapes(),
                        modifier = modeModifier,
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = "Aleatório")
                    }
                    FilledTonalIconToggleButton(
                        checked = state.repeatMode != Player.REPEAT_MODE_OFF,
                        onCheckedChange = { player.cycleRepeat() },
                        shapes = IconButtonDefaults.toggleableShapes(),
                        modifier = modeModifier,
                    ) {
                        Icon(
                            if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            contentDescription = "Repetir",
                        )
                    }
                    val id = state.currentTrackId
                    val fav = id != null && id in favorites
                    FilledTonalIconToggleButton(
                        checked = fav,
                        enabled = id != null,
                        onCheckedChange = {
                            if (id != null) scope.launch { runCatching { actions.repository.toggleFavorite(id) } }
                        },
                        shapes = IconButtonDefaults.toggleableShapes(),
                        modifier = modeModifier,
                    ) {
                        Icon(
                            if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = if (fav) "Remover dos favoritos" else "Favoritar",
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showQueue) {
        ModalBottomSheet(onDismissRequest = { showQueue = false }) {
            Text("Fila", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.queueIndex.coerceAtLeast(0))
            LazyColumn(state = listState) {
                // Chave estável por faixa (com contagem para repetidas): remover ou pular anima
                // os itens para o lugar novo, em vez de redesenhar a lista toda.
                val keys = stableKeys(state.queue) { it.trackId }
                itemsIndexed(
                    state.queue,
                    key = { i, _ -> keys[i] },
                    contentType = { _, _ -> "queue-track" },
                ) { i, entry ->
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
                        modifier = Modifier.animateItem().clickable { player.skipToQueueItem(i) },
                    ) { Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}
