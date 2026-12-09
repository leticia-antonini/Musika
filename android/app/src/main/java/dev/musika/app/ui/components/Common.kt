package dev.musika.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import coil3.compose.AsyncImage
import dev.musika.app.data.api.Track
import dev.musika.app.ui.AppActions
import dev.musika.app.ui.LocalAppActions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Estado de carregamento simples para telas que buscam dados uma vez. */
sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Error(val message: String) : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
}

/**
 * @property reload recarrega mostrando o indicador de carregamento.
 * @property refresh recarrega em segundo plano, mantendo o conteúdo na tela (para atualização
 *   periódica); se falhar, o conteúdo atual continua.
 */
class LoadableHandle<T>(val state: Loadable<T>, val reload: () -> Unit, val refresh: () -> Unit)

@Composable
fun <T> rememberLoadable(vararg keys: Any?, load: suspend () -> T): LoadableHandle<T> {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(*keys) { mutableStateOf<Loadable<T>>(Loadable.Loading) }
    LaunchedEffect(*keys, attempt) {
        val result = try {
            Loadable.Ready(load())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Loadable.Error(e.message ?: "Erro ao carregar.")
        }
        // Num refresh que falhou, mantém o que já estava na tela.
        if (result is Loadable.Ready || state !is Loadable.Ready) state = result
    }
    return LoadableHandle(
        state,
        reload = {
            state = Loadable.Loading
            attempt++
        },
        refresh = { attempt++ },
    )
}

/**
 * Mostra carregando, erro ou o conteúdo, com fade entre os três (o conteúdo não "pisca" ao
 * chegar). Atualizações do conteúdo já pronto não animam aqui.
 */
@Composable
fun <T> LoadableContent(handle: LoadableHandle<T>, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = handle.state,
        contentKey = { it::class },
        transitionSpec = { fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(90)) },
        label = "loadable",
    ) { state -> LoadableState(state, handle.reload, content) }
}

@Composable
private fun <T> LoadableState(state: Loadable<T>, reload: () -> Unit, content: @Composable (T) -> Unit) {
    when (val s = state) {
        Loadable.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularWavyProgressIndicator() }
        is Loadable.Error -> Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(s.message, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            Button(onClick = reload, shapes = ButtonDefaults.shapes()) { Text("Tentar de novo") }
        }
        is Loadable.Ready -> content(s.value)
    }
}

/**
 * Capa quadrada. Com [size] nulo, ocupa toda a largura disponível (útil em células de grid),
 * mantendo a proporção 1:1.
 */
@Composable
fun CoverImage(coverId: String?, size: Dp?, modifier: Modifier = Modifier, corner: Dp = 8.dp) {
    val repo = LocalAppActions.current.repository
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .then(if (size != null) Modifier.size(size) else Modifier.fillMaxWidth().aspectRatio(1f))
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Default.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(if (size != null) size / 2.5f else 48.dp),
        )
        val url = repo.coverUrl(coverId)
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

fun formatDuration(seconds: Double): String {
    val total = seconds.toLong()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * O que as linhas de faixa de uma lista compartilham: faixa atual, favoritos, ações e escopo.
 * Criado uma vez por tela com [rememberTrackListState], acima da lista: cada linha só lê os
 * estados, em vez de cada uma assinar os fluxos do player e dos favoritos.
 */
@Stable
class TrackListState(
    val actions: AppActions,
    val scope: CoroutineScope,
    private val currentTrackId: State<Long?>,
    private val favoriteIds: State<Set<Long>>,
) {
    fun isCurrent(trackId: Long): Boolean = currentTrackId.value == trackId
    fun isFavorite(trackId: Long): Boolean = trackId in favoriteIds.value
}

@Composable
fun rememberTrackListState(): TrackListState {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val currentTrackId = actions.player.currentTrackId.collectAsStateWithLifecycle()
    val favoriteIds = actions.repository.favoriteIds.collectAsStateWithLifecycle()
    return remember(actions, scope, currentTrackId, favoriteIds) {
        TrackListState(actions, scope, currentTrackId, favoriteIds)
    }
}

/**
 * Linha de faixa com favorito e menu (tocar a seguir, fila, playlist). Cantos arredondados e,
 * quando é a faixa que está tocando, fundo destacado e um ícone de equalizador sobre a capa.
 */
@Composable
fun TrackRow(
    track: Track,
    list: TrackListState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    extraMenu: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    val actions = list.actions
    val isCurrent = list.isCurrent(track.id)
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (isCurrent) colors.secondaryContainer else colors.surfaceContainer,
        label = "trackRowBackground",
    )

    // Lista "segmentada": cada faixa é um cartão próprio, separado dos vizinhos por um respiro.
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(TrackRowShape)
            .drawBehind { drawRect(background) }
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        } else {
            Box(contentAlignment = Alignment.Center) {
                CoverImage(track.coverId, 52.dp, corner = 14.dp)
                // Equalizador sobre a capa da faixa atual; aparece crescendo, e só desenha enquanto visível.
                val overlay by animateFloatAsState(if (isCurrent) 1f else 0f, label = "nowPlayingOverlay")
                if (overlay > 0f) {
                    Box(
                        Modifier
                            .size(52.dp)
                            .graphicsLayer {
                                alpha = overlay
                                scaleX = 0.6f + 0.4f * overlay
                                scaleY = 0.6f + 0.4f * overlay
                            }
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.GraphicEq, contentDescription = "Tocando", tint = Color.White)
                    }
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                color = if (isCurrent) colors.onSecondaryContainer else colors.onSurface,
            )
            Text(
                "${track.artistName} · ${formatDuration(track.duration)}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (isCurrent) colors.onSecondaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val fav = list.isFavorite(track.id)
        IconButton(
            onClick = { list.scope.launch { runCatching { actions.repository.toggleFavorite(track.id) } } },
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = if (fav) "Remover dos favoritos" else "Favoritar",
                tint = if (fav) colors.primary else colors.onSurfaceVariant,
            )
        }
        Box {
            // Botão redondo com fundo, como um "chip" de ações da faixa.
            FilledTonalIconButton(
                onClick = { menu = true },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (isCurrent) colors.surfaceContainerLowest.copy(alpha = 0.5f) else colors.surfaceContainerHigh,
                    contentColor = colors.onSurfaceVariant,
                ),
            ) { Icon(Icons.Default.MoreVert, contentDescription = "Mais opções") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem("Tocar a seguir", Icons.Default.SkipNext) {
                    actions.player.playNext(track)
                    menu = false
                }
                MenuItem("Adicionar à fila", Icons.AutoMirrored.Filled.QueueMusic) {
                    actions.player.addToQueue(track)
                    menu = false
                }
                MenuItem("Adicionar à playlist", Icons.AutoMirrored.Filled.PlaylistAdd) {
                    actions.addToPlaylist(listOf(track.id))
                    menu = false
                }
                extraMenu?.invoke { menu = false }
            }
        }
    }
}

private val TrackRowShape = RoundedCornerShape(24.dp)

@Composable
fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, contentDescription = null) }, onClick = onClick)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.semantics { heading() }.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(width = 5.dp, height = 24.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary),
        )
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
        androidx.compose.material3.Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(horizontal = 28.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Cabeçalho grande das abas: título em destaque (display, negrito, na cor primária), subtítulo
 * opcional e botões redondos à direita. Fica abaixo da barra de status.
 */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Botão redondo e preenchido do [ScreenHeader]. */
@Composable
fun HeaderAction(icon: ImageVector, description: String, onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
    ) {
        Icon(icon, contentDescription = description)
    }
}
