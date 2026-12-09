package dev.musika.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavKeySerializer
import androidx.savedstate.compose.serialization.serializers.MutableStateSerializer
import dev.musika.app.ui.components.rememberOpaqueScreenNavEntryDecorator

/**
 * Estado da navegação: uma pilha por aba da barra inferior e a aba atual. Sobrevive a
 * mudanças de configuração e à morte do processo.
 */
@Composable
fun rememberNavigationState(startRoute: NavKey, topLevelRoutes: Set<NavKey>): NavigationState {
    val topLevelRoute = rememberSerializable(
        startRoute,
        topLevelRoutes,
        serializer = MutableStateSerializer(NavKeySerializer()),
    ) {
        mutableStateOf(startRoute)
    }
    val backStacks = topLevelRoutes.associateWith { key -> rememberNavBackStack(key) }
    return remember(startRoute, topLevelRoutes) {
        NavigationState(startRoute, topLevelRoute, backStacks)
    }
}

/**
 * @param startRoute aba inicial; é por ela que o usuário sai do app.
 * @param topLevelRoute aba atual.
 * @param backStacks pilha de cada aba.
 */
class NavigationState(
    val startRoute: NavKey,
    topLevelRoute: MutableState<NavKey>,
    val backStacks: Map<NavKey, NavBackStack<NavKey>>,
) {
    var topLevelRoute: NavKey by topLevelRoute

    /**
     * Se a última navegação trocou de aba (em vez de abrir ou fechar uma tela dentro da aba).
     * A animação do NavDisplay lê isto para usar "fade through" entre abas e deslize lateral
     * dentro de uma aba. Não é estado observável: só é lido quando a transição começa.
     */
    var lastWasTabSwitch: Boolean = false

    /** Fora da aba inicial, a pilha dela fica embaixo: voltar da raiz de outra aba leva ao Início. */
    val stacksInUse: List<NavKey>
        get() = if (topLevelRoute == startRoute) listOf(startRoute) else listOf(startRoute, topLevelRoute)
}

/** Converte o estado nas entradas que o NavDisplay mostra. */
@Composable
fun NavigationState.toEntries(entryProvider: (NavKey) -> NavEntry<NavKey>): SnapshotStateList<NavEntry<NavKey>> {
    val decoratedEntries = backStacks.mapValues { (_, stack) ->
        val decorators = listOf(rememberSaveableStateHolderNavEntryDecorator<NavKey>(), rememberOpaqueScreenNavEntryDecorator())
        rememberDecoratedNavEntries(backStack = stack, entryDecorators = decorators, entryProvider = entryProvider)
    }
    return stacksInUse.flatMap { decoratedEntries[it] ?: emptyList() }.toMutableStateList()
}
