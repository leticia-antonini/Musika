package dev.musika.app.ui.navigation

import androidx.navigation3.runtime.NavKey

/** Trata os eventos de navegação (ir e voltar) atualizando o [NavigationState]. */
class Navigator(val state: NavigationState) {
    fun navigate(route: NavKey) {
        if (route in state.backStacks.keys) {
            // Aba da barra inferior: só troca de pilha, preservando o que já estava aberto nela.
            state.topLevelRoute = route
        } else {
            state.backStacks[state.topLevelRoute]?.add(route)
        }
    }

    fun goBack() {
        val currentStack = state.backStacks[state.topLevelRoute]
            ?: error("Pilha de ${state.topLevelRoute} não encontrada")
        // Na raiz de uma aba, volta para a aba inicial.
        if (currentStack.last() == state.topLevelRoute) {
            state.topLevelRoute = state.startRoute
        } else {
            currentStack.removeLastOrNull()
        }
    }
}
