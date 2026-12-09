package dev.musika.app.ui.player

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Estado da tela "Tocando agora" como uma folha que cobre o app. [offset] vai de 0 (aberta) a
 * 1 (fechada, abaixo da tela) e é dirigido tanto pelas animações quanto pelo dedo: arrastar a
 * folha para baixo a fecha, e arrastar o mini player para cima a abre.
 */
@Stable
class PlayerSheetState(initiallyOpen: Boolean, private val scope: CoroutineScope) {
    val offset = Animatable(if (initiallyOpen) 0f else 1f)

    /** Progresso do gesto de voltar preditivo (0 a 1), que encolhe a folha. */
    val backProgress = Animatable(0f)

    var isOpen by mutableStateOf(initiallyOpen)
        private set

    /** Altura da folha em px, medida pelo [PlayerSheet]. */
    internal var heightPx = 0f

    /** Velocidade, em px/s, acima da qual soltar o dedo decide o lado pela direção do gesto. */
    internal var flingThresholdPx = 1000f

    fun open(velocity: Float = 0f) = animateTo(open = true, velocity)

    fun close(velocity: Float = 0f) = animateTo(open = false, velocity)

    /** Move a folha junto com o dedo ([deltaPx] positivo = para baixo). */
    fun dragBy(deltaPx: Float) {
        if (heightPx <= 0f) return
        scope.launch { offset.snapTo((offset.value + deltaPx / heightPx).coerceIn(0f, 1f)) }
    }

    /** Ao soltar o dedo: a velocidade decide; se foi devagar, vale a posição. */
    fun settle(velocityPx: Float) {
        val open = when {
            velocityPx > flingThresholdPx -> false
            velocityPx < -flingThresholdPx -> true
            // Aberta, basta descer um quarto para fechar; fechada, basta subir um quarto para abrir.
            isOpen -> offset.value < 0.25f
            else -> offset.value < 0.75f
        }
        animateTo(open, velocityPx)
    }

    private fun animateTo(open: Boolean, velocityPx: Float) {
        isOpen = open
        val velocity = if (heightPx > 0f) velocityPx / heightPx else 0f
        scope.launch {
            // Abrir tem um leve quique (expressivo); fechar assenta sem passar do ponto.
            val spec: AnimationSpec<Float> = if (open) {
                spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
            } else {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            }
            offset.animateTo(if (open) 0f else 1f, spec, initialVelocity = velocity)
            if (!open) backProgress.snapTo(0f)
        }
    }
}

@Composable
fun rememberPlayerSheetState(): PlayerSheetState {
    // Só o "aberta ou fechada" sobrevive à recriação da Activity; a posição recomeça parada.
    var saved by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = remember { PlayerSheetState(saved, scope) }
    LaunchedEffect(state.isOpen) { saved = state.isOpen }
    return state
}

/**
 * Folha em tela cheia por cima do app. Arrastar para baixo em qualquer ponto que não role
 * (capa, títulos, controles) fecha; o gesto de voltar encolhe a folha antes de fechar.
 */
@Composable
fun PlayerSheet(state: PlayerSheetState, content: @Composable () -> Unit) {
    val visible by remember { derivedStateOf { state.isOpen || state.offset.value < 1f } }
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = state.isOpen) { progress ->
        try {
            progress.collect { event -> state.backProgress.snapTo(event.progress) }
            state.close()
        } catch (e: CancellationException) {
            scope.launch { state.backProgress.animateTo(0f) }
            throw e
        }
    }

    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        state.heightPx = constraints.maxHeight.toFloat()
        state.flingThresholdPx = with(density) { 400.dp.toPx() }
        // Medida sempre, mesmo fechada: o arrasto do mini player precisa da altura para abrir.
        if (!visible) return@BoxWithConstraints
        // Escurece o app por trás conforme a folha sobe, para dar profundidade.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 1f - state.offset.value }
                .background(Color.Black.copy(alpha = 0.4f)),
        )
        val maxCorner = with(density) { 28.dp.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Lidos só na fase de desenho: arrastar não recompõe a tela do player.
                    val back = state.backProgress.value
                    translationY = state.offset.value * size.height
                    val scale = 1f - 0.1f * back
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    // Cantos arredondados quando a folha sai do lugar (arrasto ou voltar).
                    val corner = maxCorner * maxOf(back, (state.offset.value * 4f).coerceAtMost(1f))
                    shape = RoundedCornerShape(corner)
                    clip = corner > 0f
                }
                .draggable(
                    state = rememberDraggableState { delta -> state.dragBy(delta) },
                    orientation = Orientation.Vertical,
                    onDragStopped = { velocity -> state.settle(velocity) },
                ),
        ) {
            content()
        }
    }
}
