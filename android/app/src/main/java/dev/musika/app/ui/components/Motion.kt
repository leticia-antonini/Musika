package dev.musika.app.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import kotlinx.serialization.Serializable

/** Escopo do `SharedTransitionLayout` em volta do NavDisplay; nulo fora dele (diálogos, player). */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/**
 * Capa que "voa" da tela de origem até o cabeçalho da tela de detalhe (shared element).
 * [key] inclui a tela de origem, para a mesma capa visível em duas abas não casar durante a
 * troca de aba. [coverId] deixa a tela de detalhe mostrar a capa antes dos dados chegarem.
 */
@Serializable
data class CoverTransition(val key: String, val coverId: String?)

/** Aplica o shared element da capa quando há [key] e a tela está dentro do NavDisplay. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedCover(key: String?): Modifier {
    if (key == null) return this
    val shared = LocalSharedTransitionScope.current ?: return this
    val animatedScope = LocalNavAnimatedContentScope.current
    return with(shared) {
        this@sharedCover.sharedElement(rememberSharedContentState(key), animatedScope)
    }
}

/**
 * Opacidade que vai de 0 a 1 quando o conteúdo aparece, se [enabled]. Para conteúdo que entra
 * na tela depois de um carregamento sem "piscar".
 */
@Composable
fun rememberFadeIn(enabled: Boolean, durationMillis: Int = 300): Animatable<Float, AnimationVector1D> {
    val alpha = remember { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(durationMillis, easing = LinearOutSlowInEasing)) }
    return alpha
}

/**
 * Transições entre telas, no padrão do Material (eixo X compartilhado dentro de uma aba,
 * "fade through" entre abas). Molas no deslocamento deixam a animação contínua quando é
 * interrompida no meio (voltar logo depois de abrir uma tela, por exemplo).
 */
object NavTransitions {
    private val slideSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntOffset.VisibilityThreshold,
    )

    /** Fração da largura que a tela desliza: pouco, para o movimento ficar leve. */
    private fun shift(width: Int) = (width * 0.12f).toInt()

    fun push(): ContentTransform =
        (slideInHorizontally(slideSpec) { shift(it) } + fadeIn(tween(220, delayMillis = 60, easing = LinearOutSlowInEasing)))
            .togetherWith(slideOutHorizontally(slideSpec) { -shift(it) } + fadeOut(tween(90, easing = FastOutLinearInEasing)))

    fun pop(): ContentTransform =
        (slideInHorizontally(slideSpec) { -shift(it) } + fadeIn(tween(220, delayMillis = 60, easing = LinearOutSlowInEasing)))
            .togetherWith(slideOutHorizontally(slideSpec) { shift(it) } + fadeOut(tween(90, easing = FastOutLinearInEasing)))

    /**
     * Voltar preditivo: a tela atual encolhe e acompanha o dedo, com a anterior aparecendo por
     * baixo, como no voltar entre apps do Android. A animação é "arrastada" pelo progresso do
     * gesto; por isso só usa tweens, que mapeiam o progresso de forma linear e previsível.
     */
    fun predictivePop(): ContentTransform =
        (slideInHorizontally(tween(300)) { -shift(it) / 2 } + fadeIn(tween(300), initialAlpha = 0.4f))
            .togetherWith(
                scaleOut(tween(300), targetScale = 0.9f) +
                    slideOutHorizontally(tween(300)) { shift(it) / 2 } +
                    fadeOut(tween(120, delayMillis = 180)),
            )
            .apply { targetContentZIndex = -1f }

    /** Troca de aba: a tela atual some rápido e a nova aparece crescendo levemente. */
    fun tabSwitch(): ContentTransform =
        (fadeIn(tween(220, delayMillis = 90)) + scaleIn(tween(220, delayMillis = 90), initialScale = 0.94f))
            .togetherWith(fadeOut(tween(90)))
}

/**
 * Dá a cada tela do NavDisplay um fundo opaco. As telas desenham direto sobre o fundo do
 * Scaffold, então sem isto, durante uma transição (sobretudo o voltar preditivo, em que a tela
 * de baixo já aparece inteira), as duas se misturavam. A tela que sai ganha cantos
 * arredondados que acompanham a animação, para encolher como um cartão.
 */
@Composable
fun <T : Any> rememberOpaqueScreenNavEntryDecorator(): NavEntryDecorator<T> = remember {
    NavEntryDecorator<T> { entry ->
        val transition = LocalNavAnimatedContentScope.current.transition
        val corner by transition.animateDp(label = "screenCorner") { state ->
            if (state == EnterExitState.PostExit) 28.dp else 0.dp
        }
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(corner))
                .background(MaterialTheme.colorScheme.background),
        ) {
            entry.Content()
        }
    }
}
