package dev.musika.ui.player

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.draw.drawBehind
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import dev.musika.player.PlayerController
import dev.musika.player.PlayerState
import dev.musika.ui.components.Cover
import dev.musika.ui.theme.MusikaTheme
import dev.musika.ui.theme.rememberCoverColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/**
 * Estado do player que se expande a partir do mini player. [progress] vai de 0 (mini player) a 1
 * (tela cheia) e é a única fonte da animação: arrastar, tocar, voltar e o voltar preditivo só mexem
 * nele, então qualquer gesto pode ser interrompido no meio por outro.
 */
@Stable
class PlayerSheetState(private val scope: CoroutineScope, open: Boolean) {
    val progress = Animatable(if (open) 1f else 0f)

    /** Progresso do gesto de voltar preditivo (0 parado, 1 no fim do gesto). */
    var back by mutableFloatStateOf(0f)
        internal set
    var backEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
        internal set

    /** Onde o mini player e a capa dele estão, em coordenadas da raiz. */
    var miniBounds by mutableStateOf(Rect.Zero)
    var miniCoverBounds by mutableStateOf(Rect.Zero)

    val isOpen: Boolean get() = progress.targetValue > 0.5f

    // Distância que o topo do player percorre entre mini e tela cheia: o dedo arrasta o topo.
    private val dragRange get() = miniBounds.top.takeIf { it > 0f } ?: 1000f
    private var dragTarget = 0f

    fun open(velocity: Float = 0f) = scope.launch { progress.animateTo(1f, OpenSpec, velocity) }

    fun close(velocity: Float = 0f) = scope.launch { progress.animateTo(0f, CloseSpec, velocity) }

    fun snapClosed() = scope.launch { progress.snapTo(0f) }

    /** [delta] em pixels, positivo para baixo. */
    fun dragBy(delta: Float) {
        if (progress.isRunning) dragTarget = progress.value
        dragTarget = (dragTarget - delta / dragRange).coerceIn(0f, 1f)
        if (dragTarget == 0f && progress.value == 0f) return
        val target = dragTarget
        scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(target) }
    }

    /**
     * Fim do arrasto: um arremesso decide pela direção; se o dedo parou, basta ter levado o player
     * um quarto do caminho para fora de onde começou.
     */
    fun settle(velocityPx: Float) {
        dragTarget = progress.value
        if (progress.value == 0f && velocityPx >= 0f) return
        val velocity = -velocityPx / dragRange
        val p = progress.value
        when {
            velocity > 1f -> open(velocity)
            velocity < -1f -> close(velocity)
            dragFromOpen -> if (p < 0.75f) close(velocity) else open(velocity)
            else -> if (p > 0.25f) open(velocity) else close(velocity)
        }
    }

    private var dragFromOpen = false

    internal fun startDrag() {
        dragTarget = progress.value
        dragFromOpen = progress.value > 0.5f
    }

    companion object {
        // Abrir tem um leve quique (expressivo); fechar assenta sem passar do mini player.
        val OpenSpec = spring(dampingRatio = 0.82f, stiffness = 360f, visibilityThreshold = 0.0005f)
        val CloseSpec = spring(dampingRatio = 1f, stiffness = 520f, visibilityThreshold = 0.0005f)
    }
}

@Composable
fun rememberPlayerSheetState(): PlayerSheetState {
    val scope = rememberCoroutineScope()
    var saved by rememberSaveable { mutableStateOf(false) }
    val state = remember { PlayerSheetState(scope, saved) }
    LaunchedEffect(state) { snapshotFlow { state.isOpen }.collect { saved = it } }
    return state
}

private val MiniCorner = 28.dp
private val BackCorner = 32.dp

/**
 * O player inteiro: desenha o mini player crescendo até a tela cheia (e o caminho de volta), com
 * a capa voando do mini player para o lugar dela e mudando de forma (biscoito → quadrado
 * arredondado). Fica por cima do resto do app; com [PlayerSheetState.progress] em 0 não é posto na
 * tela (e não recebe toques), mas continua composto para abrir sem engasgar.
 */
@Composable
fun PlayerSheet(sheet: PlayerSheetState, state: PlayerState, player: PlayerController, favorite: Boolean) {
    val track = state.current ?: return
    val density = LocalDensity.current
    val outerScheme = MaterialTheme.colorScheme
    val seed = rememberCoverColor(track.coverId)
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var screen by remember { mutableStateOf(Size.Zero) }
    val geometry = remember { CoverTargets() }
    val coverTarget = remember { Animatable(Rect.Zero, Rect.VectorConverter) }
    val scope = rememberCoroutineScope()

    // A capa vai até o lugar dela no player: grande, ou pequena ao lado do título com a letra aberta.
    LaunchedEffect(Unit) {
        snapshotFlow { if (showLyrics) geometry.small else geometry.big }.collect { target ->
            if (target == Rect.Zero) return@collect
            if (coverTarget.value == Rect.Zero || !sheet.isOpen || sheet.progress.value < 1f) {
                coverTarget.snapTo(target)
            } else {
                launch { coverTarget.animateTo(target, spring(dampingRatio = 0.8f, stiffness = 380f)) }
            }
        }
    }

    PredictiveBackHandler(enabled = sheet.isOpen) { events ->
        try {
            events.collect {
                sheet.back = it.progress
                sheet.backEdge = it.swipeEdge
            }
            // Confirmado: fecha a partir de onde o gesto deixou; a escala do gesto se desfaz junto.
            sheet.close().join()
            sheet.back = 0f
        } catch (e: CancellationException) {
            scope.launch { animate(sheet.back, 0f, animationSpec = spring(stiffness = 600f)) { v, _ -> sheet.back = v } }
            throw e
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                origin = it.positionInRoot()
                screen = Size(it.size.width.toFloat(), it.size.height.toFloat())
            }
            // Fechado: continua composto, mas não é posicionado (não desenha nem recebe toques).
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { if (sheet.progress.value > 0f) placeable.place(0, 0) }
            },
    ) {
        val p = { sheet.progress.value.coerceIn(0f, 1f) }
        val mini = { sheet.miniBounds.translate(-origin).takeIf { sheet.miniBounds != Rect.Zero } ?: Rect(0f, screen.height, screen.width, screen.height) }
        val containerTop = { lerp(mini().top, 0f, p()) }

        // Escurece o app atrás enquanto o player cresce.
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.5f * p()) })

        MusikaTheme(seed = seed) {
            val scheme = MaterialTheme.colorScheme
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // Voltar preditivo: o player encolhe e anda para o lado do gesto. Ao fechar,
                        // o efeito some na mesma proporção em que ele vira mini player.
                        val b = sheet.back * p()
                        val s = 1f - 0.1f * b
                        scaleX = s
                        scaleY = s
                        val direction = if (sheet.backEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                        translationX = direction * b * 16.dp.toPx()
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    },
            ) {
                // Fundo e conteúdo recortados pelo retângulo que cresce do mini player à tela cheia.
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val rect = lerp(mini(), Rect(Offset.Zero, size), p())
                            val corner = lerp(MiniCorner.toPx(), 0f, p()) + BackCorner.toPx() * sheet.back * p()
                            shape = RoundRectShape(rect, corner)
                            clip = true
                        }
                        .drawBehind {
                            drawRect(outerScheme.secondaryContainer)
                            drawRect(
                                Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.surfaceContainerLowest)),
                                alpha = (p() * 2f).coerceAtMost(1f),
                            )
                        }
                        .draggable(
                            rememberDraggableState { sheet.dragBy(it) },
                            Orientation.Vertical,
                            onDragStarted = { sheet.startDrag() },
                            onDragStopped = { sheet.settle(it) },
                        ),
                ) {
                    // O mini player, no topo do retângulo, some logo no começo.
                    MaterialTheme(colorScheme = outerScheme) {
                        CompositionLocalProvider(LocalContentColor provides outerScheme.onSecondaryContainer) {
                            MiniPlayerContent(
                                state,
                                player,
                                cover = { Box(Modifier.size(MiniCoverSize)) },
                                modifier = Modifier
                                    // Só visual: quem lê a tela usa o "Tocando agora".
                                    .clearAndSetSemantics {}
                                    .layout { measurable, constraints ->
                                        val m = mini()
                                        val placeable = measurable.measure(constraints.copy(minWidth = m.width.toInt(), maxWidth = m.width.toInt()))
                                        layout(constraints.maxWidth, constraints.maxHeight) {
                                            placeable.placeWithLayer(m.left.toInt(), containerTop().toInt()) {
                                                alpha = (1f - p() / 0.2f).coerceIn(0f, 1f)
                                            }
                                        }
                                    },
                            )
                        }
                    }
                    // "Tocando agora" acompanha o topo do retângulo e aparece na segunda metade.
                    CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
                        NowPlayingContent(
                            state,
                            player,
                            favorite,
                            showLyrics = showLyrics,
                            onShowLyrics = { showLyrics = it },
                            onClose = { sheet.close() },
                            targets = geometry,
                            modifier = Modifier.graphicsLayer {
                                translationY = containerTop()
                                alpha = ((p() - 0.2f) / 0.6f).coerceIn(0f, 1f)
                            },
                        )
                    }
                }

                // A capa, desenhada uma vez só no tamanho grande e escalada até onde precisa estar.
                val baseSize = with(density) { (geometry.big.width.takeIf { it > 0f } ?: (screen.width - 32.dp.toPx())).coerceAtLeast(1f) }
                // O Coil fixa o tamanho do pedido na primeira medida: antes de saber a largura da tela a
                // capa mediria 1 px e aceitaria do cache a versão pequena do mini player. Por isso ela só
                // entra depois do layout, e um tamanho novo refaz o pedido.
                if (screen.width > 0f) key(baseSize.roundToInt()) {
                Cover(
                    track.coverId,
                    Modifier
                        .size(with(density) { baseSize.toDp() })
                        .graphicsLayer {
                            val raw = sheet.progress.value // sem limitar: a capa acompanha o quique ao abrir
                            val target = coverTarget.value.takeIf { it != Rect.Zero }
                                ?: Rect(Offset(16.dp.toPx(), screen.height * 0.15f), Size(baseSize, baseSize))
                            val from = sheet.miniCoverBounds.translate(-origin)
                            val to = target.translate(0f, containerTop())
                            // Vai um pouco à frente do resto (chega antes), mantendo o quique ao abrir.
                            val t = raw + 0.5f * raw * (1f - raw)
                            val rect = if (from == Rect.Zero) to else lerp(from, to, t)
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = rect.left
                            translationY = rect.top
                            scaleX = rect.width / baseSize
                            scaleY = rect.height / baseSize
                            shape = CoverMorphShape((p() * 1.6f).coerceAtMost(1f))
                            clip = true
                        },
                )
                }
            }
        }
    }
}

/** Onde a capa fica dentro de "Tocando agora" (coordenadas do conteúdo, sem a animação). */
@Stable
class CoverTargets {
    var big by mutableStateOf(Rect.Zero)
    var small by mutableStateOf(Rect.Zero)
}

private class RoundRectShape(private val rect: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(rect, CornerRadius(corner)))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val coverMorph = Morph(
    MaterialShapes.Cookie9Sided,
    RoundedPolygon.rectangle(width = 1f, height = 1f, rounding = CornerRounding(0.12f)).normalized(),
)

/** Forma da capa: biscoito de 9 lados (mini player) em 0, quadrado arredondado em 1. */
class CoverMorphShape(private val progress: Float) : Shape {
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = coverMorph.toPath(progress, Path())
        path.transform(Matrix().apply { scale(size.width, size.height) })
        path.translate(Offset(size.width / 2f, size.height / 2f) - path.getBounds().center)
        return Outline.Generic(path)
    }

    override fun equals(other: Any?) = other is CoverMorphShape && other.progress == progress
    override fun hashCode() = progress.hashCode()
}
