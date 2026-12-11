package dev.musika.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEvent

/*
 * Transições entre telas de uma aba (eixo X compartilhado do Material):
 * - abrir: a tela nova entra pela direita por cima da antiga, que recua um pouco e some;
 * - voltar: o contrário;
 * - voltar preditivo: a tela atual acompanha o gesto (encolhe, arredonda os cantos e anda para o
 *   lado do gesto) e a anterior aparece por trás. As animações do gesto são tween lineares porque
 *   o NavDisplay "segura" a transição na fração do gesto.
 */

// Curva "emphasized" do Material: sai rápido e assenta devagar, sem quique.
private val EmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val slideSpec = tween<IntOffset>(durationMillis = 420, easing = EmphasizedEasing)
private val fadeInSpec = tween<Float>(durationMillis = 250, delayMillis = 50, easing = LinearEasing)
private val fadeOutSpec = tween<Float>(durationMillis = 120, easing = LinearEasing)

fun <T : Any> pushTransition(): AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform = {
    (slideInHorizontally(slideSpec) { it / 3 } + fadeIn(fadeInSpec)) togetherWith
        (slideOutHorizontally(slideSpec) { -it / 8 } + fadeOut(fadeOutSpec))
}

fun <T : Any> popTransition(): AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform = {
    (slideInHorizontally(slideSpec) { -it / 8 } + fadeIn(fadeInSpec)) togetherWith
        (slideOutHorizontally(slideSpec) { it / 3 } + fadeOut(fadeOutSpec))
}

private const val PREDICTIVE_MS = 400

fun <T : Any> predictivePopTransition(): AnimatedContentTransitionScope<Scene<T>>.(Int) -> ContentTransform = { edge ->
    // Gesto pela borda direita empurra a tela para a esquerda, e vice-versa.
    val direction = if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1
    val enter = fadeIn(tween(PREDICTIVE_MS, easing = LinearEasing), initialAlpha = 0.75f) +
        scaleIn(tween(PREDICTIVE_MS, easing = FastOutSlowInEasing), initialScale = 0.95f)
    val exit = scaleOut(tween(PREDICTIVE_MS, easing = LinearEasing), targetScale = 0.86f) +
        slideOutHorizontally(tween(PREDICTIVE_MS, easing = LinearEasing)) { direction * it / 10 } +
        // Fica opaca durante quase todo o gesto e só some no fim (depois de confirmar).
        fadeOut(
            keyframes {
                durationMillis = PREDICTIVE_MS
                1f at (PREDICTIVE_MS * 0.7f).toInt()
                0f at PREDICTIVE_MS
            },
        )
    enter togetherWith exit
}

/**
 * Arredonda os cantos da tela enquanto ela entra ou sai (no voltar preditivo ela vira um "cartão")
 * e pinta o fundo, para a tela de baixo não aparecer através de telas transparentes.
 */
fun <T : Any> cardTransitionDecorator(): NavEntryDecorator<T> = NavEntryDecorator { entry ->
    val transition = LocalNavAnimatedContentScope.current.transition
    val corner by transition.animateDp(
        transitionSpec = { tween(PREDICTIVE_MS, easing = LinearEasing) },
        label = "cantos",
    ) { if (it == EnterExitState.Visible) 0.dp else 32.dp }
    Box(Modifier.clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surface)) {
        entry.Content()
    }
}
