package dev.musika.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack

/** Uma pilha por aba; abrir uma tela empilha na aba atual (a barra continua visível). */
class Navigator(private val stacks: Map<Tab, NavBackStack<NavKey>>, initial: Tab) {
    var tab by mutableStateOf(initial)
        private set

    val stack: NavBackStack<NavKey> get() = stacks.getValue(tab)

    fun stackOf(tab: Tab) = stacks.getValue(tab)

    fun open(route: Route) {
        if (stack.lastOrNull() != route) stack.add(route)
    }

    /** Devolve false quando já está na raiz da aba (o voltar sai do app). */
    fun back(): Boolean {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        if (tab != Tab.Home) {
            tab = Tab.Home
            return true
        }
        return false
    }

    /** Tocar na aba atual volta para a raiz dela. */
    fun select(target: Tab) {
        if (target == tab) {
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        } else {
            tab = target
        }
    }
}

@Composable
fun rememberNavigator(): Navigator {
    val stacks = Tab.entries.associateWith { rememberNavBackStack(it.root) }
    val saved = rememberSaveable { mutableStateOf(Tab.Home) }
    return androidx.compose.runtime.remember(stacks) { Navigator(stacks, saved.value) }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Navigator fora do MainScreen") }
