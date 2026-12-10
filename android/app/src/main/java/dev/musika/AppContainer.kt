package dev.musika

import android.content.Context
import dev.musika.data.api.ApiClient
import dev.musika.data.api.attempt
import dev.musika.data.repo.FavoritesRepository
import dev.musika.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Dependências do app, criadas uma vez em [MusikaApp]. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val session = SessionStore(context, scope)
    val client = ApiClient(session)
    val api get() = client.api
    val favorites = FavoritesRepository { api }

    /** Id da faixa tocando agora (para destacar nas listas). O player atualiza. */
    val nowPlayingId: StateFlow<Long?> = MutableStateFlow(null)

    suspend fun logout() {
        attempt { api.logout() }
        favorites.clear()
        session.clear()
    }
}
