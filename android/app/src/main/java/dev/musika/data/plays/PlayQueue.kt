package dev.musika.data.plays

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import dev.musika.data.api.MusikaApi
import dev.musika.data.api.MusikaJson
import dev.musika.data.api.PlayBatch
import dev.musika.data.api.PlayRequest
import dev.musika.data.api.SkipBatch
import dev.musika.data.api.SkipRequest
import dev.musika.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import java.io.File

/**
 * Uma escuta (ou um pulo, com [skip]) ainda não entregue, com a conta (servidor + id) que a fez. Num pulo,
 * [playedAt] é o momento do pulo e [positionMs] quanto tinha tocado.
 */
@Serializable
data class PendingPlay(
    val account: String,
    val trackId: Long,
    val playedAt: Long,
    val skip: Boolean = false,
    val positionMs: Long = 0,
)

/**
 * Escutas esperando o servidor. Cada uma vai para um arquivo antes de ser enviada, então escutas sem
 * internet (ou com o servidor fora do ar) chegam depois com a hora certa. Envia ao registrar, ao abrir o
 * app e quando a rede volta; só tira do arquivo depois que o servidor aceitou. Cada escuta só é
 * enviada pela conta que a fez.
 */
class PlayQueue(
    context: Context,
    private val session: SessionStore,
    private val scope: CoroutineScope,
    private val api: () -> MusikaApi,
) {
    private val file = File(context.filesDir, "pending-plays.json")
    private val mutex = Mutex()

    init {
        context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    flushLater()
                }
            },
        )
    }

    private val account: String?
        get() = session.server?.let { server -> session.user?.let { "$server#${it.id}" } }

    fun record(trackId: Long, playedAt: Long) = add { PendingPlay(it, trackId, playedAt) }

    /** A música foi pulada com [positionMs] tocados. */
    fun recordSkip(trackId: Long, skippedAt: Long, positionMs: Long) =
        add { PendingPlay(it, trackId, skippedAt, skip = true, positionMs = positionMs) }

    private fun add(entry: (account: String) -> PendingPlay) {
        val account = account ?: return
        scope.launch {
            mutex.withLock { write(read() + entry(account)) }
            flush()
        }
    }

    fun flushLater() {
        scope.launch { flush() }
    }

    suspend fun flush(): Unit = mutex.withLock {
        val account = account ?: return@withLock
        val all = read()
        val mine = all.filter { it.account == account }
        if (mine.isEmpty()) return@withLock
        val sent = mine.take(MAX_BATCH)
        val ok = try {
            send(sent)
            true
        } catch (e: HttpException) {
            // 4xx que não seja de autenticação: o servidor recusou o lote; descarta para não travar a fila.
            e.code() in 400..499 && e.code() != 401 && e.code() != 403
        } catch (_: Exception) {
            false
        }
        if (ok) {
            val done = sent.toSet()
            write(all.filterNot { it in done })
            if (mine.size > sent.size) scope.launch { flush() }
        }
    }

    private suspend fun send(entries: List<PendingPlay>) {
        val (skips, plays) = entries.partition { it.skip }
        if (skips.isNotEmpty()) {
            try {
                api().recordSkips(SkipBatch(skips.map { SkipRequest(it.trackId, it.playedAt, it.positionMs) }))
            } catch (e: HttpException) {
                // Servidor antigo, sem /skips: os pulos são descartados.
                if (e.code() != 404) throw e
            }
        }
        if (plays.isEmpty()) return
        val body = plays.map { PlayRequest(it.trackId, it.playedAt) }
        try {
            api().recordPlays(PlayBatch(body))
        } catch (e: HttpException) {
            // Servidor antigo, sem /plays/batch: manda uma por vez.
            if (e.code() != 404) throw e
            for (play in body) {
                try {
                    api().recordPlay(play)
                } catch (e: HttpException) {
                    if (e.code() != 404) throw e
                }
            }
        }
    }

    private suspend fun read(): List<PendingPlay> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext emptyList()
        runCatching { MusikaJson.decodeFromString<List<PendingPlay>>(file.readText()) }.getOrDefault(emptyList())
    }

    private suspend fun write(plays: List<PendingPlay>) = withContext(Dispatchers.IO) {
        // Guarda no máximo as últimas 5000 (um mês offline ouvindo muito).
        val kept = plays.takeLast(MAX_KEPT)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(MusikaJson.encodeToString(kept))
        tmp.renameTo(file)
    }

    private companion object {
        const val MAX_BATCH = 500
        const val MAX_KEPT = 5000
    }
}
