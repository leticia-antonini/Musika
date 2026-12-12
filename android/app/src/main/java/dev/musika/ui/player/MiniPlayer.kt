package dev.musika.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.musika.player.PlayerController
import dev.musika.player.PlayerState
import dev.musika.ui.components.Cover
import kotlinx.coroutines.launch

/**
 * Card encostado na barra de navegação. Tocar abre "Tocando agora"; arrastar para cima abre
 * acompanhando o dedo. Enquanto o player está (mesmo que parcialmente) aberto, quem desenha o mini
 * player é o [PlayerSheet], então este fica invisível no lugar.
 */
@Composable
fun MiniPlayer(state: PlayerState, player: PlayerController, sheet: PlayerSheetState, modifier: Modifier = Modifier) {
    val track = state.current ?: return
    val scope = rememberCoroutineScope()
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .fillMaxWidth()
            .onGloballyPositioned { sheet.miniBounds = it.boundsInRoot() }
            .graphicsLayer { alpha = if (sheet.progress.value > 0f) 0f else 1f }
            .draggable(
                rememberDraggableState { sheet.dragBy(it) },
                Orientation.Vertical,
                onDragStarted = { sheet.startDrag() },
                onDragStopped = { sheet.settle(it) },
            )
            .clickable { scope.launch { sheet.open() } },
    ) {
        MiniPlayerContent(
            state,
            player,
            cover = {
                Cover(
                    track.coverId,
                    Modifier.size(MiniCoverSize).onGloballyPositioned { sheet.miniCoverBounds = it.boundsInRoot() },
                    CoverMorphShape(0f),
                )
            },
        )
    }
}

val MiniCoverSize = 48.dp

/** Conteúdo do mini player, também desenhado pelo [PlayerSheet] enquanto ele abre/fecha. */
@Composable
fun MiniPlayerContent(state: PlayerState, player: PlayerController, cover: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val track = state.current ?: return
    val position by player.position.collectAsStateWithLifecycle()
    Row(modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        cover()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                track.artistName,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.alpha(0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // O progresso da música é o anel em volta do play.
        Box(Modifier.size(MiniCoverSize), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { if (state.durationMs > 0) (position.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.matchParentSize(),
                strokeWidth = 3.dp,
                trackColor = LocalContentColor.current.copy(alpha = 0.15f),
                gapSize = 0.dp,
            )
            FilledIconButton(
                onClick = player::togglePlay,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(38.dp),
            ) {
                Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.playing) "Pausar" else "Tocar")
            }
        }
        IconButton(onClick = player::next, enabled = state.index < state.queue.lastIndex) {
            Icon(Icons.Rounded.SkipNext, "Próxima")
        }
    }
}
