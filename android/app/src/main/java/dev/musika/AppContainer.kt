package dev.musika

import android.content.Context
import dev.musika.data.api.ApiClient
import dev.musika.data.api.attempt
import dev.musika.data.jobs.JobsRepository
import dev.musika.data.plays.PlayQueue
import dev.musika.data.repo.FavoritesRepository
import dev.musika.data.repo.PlaylistsRepository
import dev.musika.data.session.SessionStore
import dev.musika.data.settings.SettingsStore
import dev.musika.update.Updater
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import dev.musika.offline.OfflineManager
import dev.musika.player.MediaCaches
import dev.musika.data.discover.DiscoverRepository
import dev.musika.player.PlayerController

/** Dependências do app, criadas uma vez em [MusikaApp]. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val session = SessionStore(context, scope)
    val settings = SettingsStore(context, scope)
    val client = ApiClient(session)
    val api get() = client.api
    val favorites = FavoritesRepository { api }
    val playlists = PlaylistsRepository { api }
    val discover = DiscoverRepository { api }
    val media = MediaCaches(context, client.http, settings.initial.streamCacheMb.toLong() shl 20)
    val player = PlayerController(context, session)
    val offline = OfflineManager(context, session, media, settings)

    /** Escutas esperando o servidor (sem internet elas ficam no aparelho e vão depois). */
    val plays = PlayQueue(context, session, scope) { api }

    /** Id da faixa tocando agora (para destacar nas listas). */
    val nowPlayingId: StateFlow<Long?> = player.state
        .map { it.current?.id }
        .stateIn(scope, SharingStarted.Eagerly, null)

    val updater = Updater(context, client.http)

    /** Muda quando um admin edita a biblioteca pelo app (metadados, arquivos), para as telas recarregarem. */
    val libraryVersion = MutableStateFlow(0)

    fun libraryChanged() = libraryVersion.update { it + 1 }

    /** Progresso das tarefas do servidor, ao vivo (só admin). */
    val jobs = JobsRepository(client, session, scope) { libraryChanged() }

    /** Busca pedida para a aba Baixar (ex.: "Faltando na biblioteca"); o DeezerViewModel consome. */
    val deezerSearch = MutableStateFlow<String?>(null)

    /** Pedido para abrir "Tocando agora" (ex.: toque na notificação). */
    val openPlayer = MutableStateFlow(false)

    suspend fun logout() {
        withContext(Dispatchers.Main) { player.stop() }
        attempt { api.logout() }
        favorites.clear()
        discover.clear()
        session.clear()
    }
}
