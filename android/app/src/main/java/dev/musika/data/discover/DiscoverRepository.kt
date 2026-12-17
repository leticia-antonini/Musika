package dev.musika.data.discover

import dev.musika.data.api.DiscoverState
import dev.musika.data.api.Discovery
import dev.musika.data.api.MusikaApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Estado do Descobrir (só admin), compartilhado entre a tela e o player, que mostra o "Gostei" quando a
 * faixa tocando é uma descoberta. Toda ação devolve o estado novo do servidor.
 */
class DiscoverRepository(private val api: () -> MusikaApi) {
    private val _state = MutableStateFlow<DiscoverState?>(null)
    val state: StateFlow<DiscoverState?> = _state.asStateFlow()

    suspend fun refresh(): DiscoverState = api().discover().also { _state.value = it }

    suspend fun generate(): DiscoverState = api().runDiscover().also { _state.value = it }

    suspend fun keep(id: Long): DiscoverState = api().keepDiscovery(id).also { _state.value = it }

    suspend fun reject(id: Long): DiscoverState = api().rejectDiscovery(id).also { _state.value = it }

    /** A descoberta da faixa [trackId], buscando o estado se ainda não tiver. */
    suspend fun forTrack(trackId: Long): Discovery? =
        (_state.value ?: refresh()).items.firstOrNull { it.track?.id == trackId }

    fun clear() {
        _state.value = null
    }

    companion object {
        /** Pasta do servidor com as músicas do Descobrir (catalog.ts). */
        const val DIR = "Descobertas/"
    }
}
