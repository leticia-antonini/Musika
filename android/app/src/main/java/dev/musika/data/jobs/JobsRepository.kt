package dev.musika.data.jobs

import dev.musika.data.api.AdminJob
import dev.musika.data.api.ApiClient
import dev.musika.data.api.DownloadJob
import dev.musika.data.api.LyricsJob
import dev.musika.data.api.MusikaJson
import dev.musika.data.api.ServerUrl
import dev.musika.data.api.TranscodeJob
import dev.musika.data.api.attempt
import dev.musika.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** As tarefas do servidor, como chegam do WebSocket `/api/v1/events` (a 1ª mensagem traz tudo). */
@Serializable
data class JobsUpdate(
    val downloads: List<DownloadJob>? = null,
    val transcodes: List<TranscodeJob>? = null,
    val lyrics: List<LyricsJob>? = null,
    val tasks: List<AdminJob>? = null,
)

data class Jobs(
    val downloads: List<DownloadJob> = emptyList(),
    val transcodes: List<TranscodeJob> = emptyList(),
    val lyrics: List<LyricsJob> = emptyList(),
    val tasks: List<AdminJob> = emptyList(),
) {
    fun merge(u: JobsUpdate) = Jobs(
        downloads = u.downloads ?: downloads,
        transcodes = u.transcodes ?: transcodes,
        lyrics = u.lyrics ?: lyrics,
        tasks = u.tasks ?: tasks,
    )

    /** Chaves das tarefas na fila ou rodando, para saber quando alguma termina. */
    val activeKeys: Set<String>
        get() = buildSet {
            downloads.filter { it.status.active }.forEach { add("d:${it.id}") }
            transcodes.filter { it.active }.forEach { add("t:${it.id}") }
            lyrics.filter { it.active }.forEach { add("l:${it.id}") }
            tasks.filter { it.active }.forEach { add("${it.kind}:${it.id}") }
        }
}

/**
 * Progresso das tarefas do servidor (downloads, Opus, letras, organizar, capas, 320, tradução), ao vivo
 * por WebSocket. O estado mora no servidor: reabrir o app ou a tela recebe tudo de novo, com o progresso
 * de onde estiver. A conexão só fica aberta enquanto alguma tela observa [state] (e 5 s depois, para
 * trocas de tela não reconectarem); só contas admin. Se o WebSocket não passar (proxy), cai para uma
 * leitura pela API a cada tentativa de reconectar.
 */
@OptIn(FlowPreview::class)
class JobsRepository(
    private val client: ApiClient,
    private val session: SessionStore,
    scope: CoroutineScope,
    /** Alguma tarefa terminou: a biblioteca pode ter mudado. */
    private val onFinished: () -> Unit,
) {
    private val _state = MutableStateFlow<Jobs?>(null)
    val state: StateFlow<Jobs?> = _state.asStateFlow()

    private val http = client.http.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    init {
        scope.launch {
            _state.subscriptionCount
                .map { it > 0 }
                .distinctUntilChanged()
                .debounce { watching -> if (watching) 0 else 5_000 }
                .collectLatest { watching -> if (watching) connectLoop() }
        }
    }

    /** Mostra já uma tarefa que acabou de ser pedida, antes do servidor avisar. */
    fun put(change: (Jobs) -> Jobs) = apply(_state.value ?: Jobs()) { change(it) }

    /** Espera a tarefa escolhida por [pick] sair da fila e terminar; devolve como ficou. */
    suspend fun <T : Any> awaitFinished(pick: (Jobs) -> T?, active: (T) -> Boolean): T =
        state.map { it?.let(pick) }.first { it != null && !active(it) }!!

    private fun apply(base: Jobs, change: (Jobs) -> Jobs) {
        val before = _state.value
        val after = change(base)
        _state.value = after
        if (before != null && (before.activeKeys - after.activeKeys).isNotEmpty()) onFinished()
    }

    private suspend fun connectLoop() {
        var wait = 1_000L
        while (true) {
            val server = session.server
            if (server != null && session.user?.isAdmin == true) {
                if (listen(ServerUrl.apiBase(server).newBuilder().addPathSegment("events").build().toString())) {
                    wait = 1_000L
                } else {
                    pollOnce()
                }
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(10_000L)
        }
    }

    /** Fica ouvindo até a conexão cair. Devolve se chegou a receber algo. */
    private suspend fun listen(url: String): Boolean {
        val messages = Channel<String?>(Channel.UNLIMITED)
        val socket = http.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages.trySend(text)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    messages.trySend(null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    messages.trySend(null)
                }
            },
        )
        var received = false
        try {
            for (text in messages) {
                if (text == null) break
                val update = runCatching { MusikaJson.decodeFromString<JobsUpdate>(text) }.getOrNull() ?: continue
                // A 1ª mensagem traz todas as listas: parte do zero, sem o que foi posto à mão.
                apply(if (received) _state.value ?: Jobs() else Jobs()) { it.merge(update) }
                received = true
            }
        } finally {
            socket.cancel()
        }
        return received
    }

    private suspend fun pollOnce() {
        val api = client.api
        attempt {
            JobsUpdate(api.downloads(), api.transcodes(), api.lyricsJobs(), api.adminJobs())
        }.onSuccess { update -> apply(Jobs()) { it.merge(update) } }
    }
}
