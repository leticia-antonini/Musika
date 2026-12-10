package dev.musika.data.repo

import dev.musika.data.api.MusikaApi
import dev.musika.data.api.attempt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Ids das favoritas da conta, para o coração de toda lista; troca otimista e desfaz se falhar. */
class FavoritesRepository(private val api: () -> MusikaApi) {
    private val _ids = MutableStateFlow<Set<Long>>(emptySet())
    val ids: StateFlow<Set<Long>> = _ids.asStateFlow()

    suspend fun refresh() {
        attempt { api().favoriteIds() }.onSuccess { _ids.value = it.toSet() }
    }

    fun clear() {
        _ids.value = emptySet()
    }

    /** Devolve false se o servidor recusou (o coração volta ao estado anterior). */
    suspend fun toggle(trackId: Long): Boolean {
        val add = trackId !in _ids.value
        _ids.update { if (add) it + trackId else it - trackId }
        val result = attempt { if (add) api().addFavorite(trackId) else api().removeFavorite(trackId) }
        if (result.isFailure) _ids.update { if (add) it - trackId else it + trackId }
        return result.isSuccess
    }
}
