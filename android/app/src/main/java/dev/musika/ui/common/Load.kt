package dev.musika.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Error(val message: String) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

val <T> Load<T>.valueOrNull: T? get() = (this as? Load.Ready<T>)?.value

/**
 * ViewModel de uma tela que carrega um valor só. [refresh] recarrega mantendo o valor atual
 * na tela (para puxar para atualizar); [retry] volta ao estado de carregando.
 */
abstract class LoadViewModel<T> : ViewModel() {
    var state by mutableStateOf<Load<T>>(Load.Loading)
        protected set
    var refreshing by mutableStateOf(false)
        private set
    private var job: Job? = null

    protected abstract suspend fun load(): T

    protected fun start() = retry()

    fun retry() {
        state = Load.Loading
        fetch()
    }

    fun refresh() {
        refreshing = true
        fetch()
    }

    private fun fetch() {
        job?.cancel()
        job = viewModelScope.launch {
            attempt { load() }
                .onSuccess { state = Load.Ready(it) }
                .onFailure { if (state !is Load.Ready) state = Load.Error(it.userMessage()) }
            refreshing = false
        }
    }

    /** Troca o valor carregado (edições locais otimistas). */
    protected fun update(transform: (T) -> T) {
        val current = state
        if (current is Load.Ready) state = Load.Ready(transform(current.value))
    }
}
