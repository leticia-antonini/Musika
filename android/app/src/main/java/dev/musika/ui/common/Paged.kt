package dev.musika.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Lista paginada pelo servidor (`limit`/`offset`), carregada sob demanda ao rolar. */
class Paged<T>(
    private val scope: CoroutineScope,
    private val pageSize: Int = 100,
    private val fetch: suspend (limit: Int, offset: Int) -> List<T>,
) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var done by mutableStateOf(false)
        private set
    private var job: Job? = null

    val started get() = items.isNotEmpty() || loading || done || error != null

    fun loadMore() {
        if (loading || done) return
        loading = true
        error = null
        job = scope.launch {
            attempt { fetch(pageSize, items.size) }
                .onSuccess {
                    items = items + it
                    done = it.size < pageSize
                }
                .onFailure { error = it.userMessage() }
            loading = false
        }
    }

    /** Carrega todas as páginas que faltam (para filtrar a lista inteira). */
    fun loadAll() {
        if (loading || done) return
        loading = true
        error = null
        job = scope.launch {
            while (!done) {
                val page = attempt { fetch(500, items.size) }.getOrElse {
                    error = it.userMessage()
                    break
                }
                items = items + page
                done = page.size < 500
            }
            loading = false
        }
    }

    fun reset() {
        job?.cancel()
        items = emptyList()
        loading = false
        error = null
        done = false
    }
}
