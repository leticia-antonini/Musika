package dev.musika.ui.deezer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.musika.AppContainer
import dev.musika.data.api.DownloadJob
import dev.musika.data.api.DownloadKind
import dev.musika.data.api.DownloadRequest
import dev.musika.data.api.attempt
import dev.musika.data.api.httpStatus
import dev.musika.data.api.userMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Qualidade escolhida para os próximos downloads; vale para a aba e para as páginas de artista. */
object DownloadQuality {
    var value by mutableStateOf(Quality.Default)
}

/**
 * Manda itens do Deezer para a fila do servidor e lembra o que já foi enviado nesta tela (chave
 * "tipo:id"), para trocar o botão de baixar por um "na fila".
 */
class DownloadSender(private val app: AppContainer, private val scope: CoroutineScope) {
    val sent = mutableStateMapOf<String, SendState>()

    /** Mensagem do servidor quando os downloads estão desligados (503). */
    var disabledMessage by mutableStateOf<String?>(null)

    fun state(type: DownloadKind, id: String): SendState? = sent[key(type, id)]

    fun enqueue(
        type: DownloadKind,
        id: String,
        title: String,
        onError: (String) -> Unit,
        onQueued: (DownloadJob) -> Unit = {},
    ) {
        val key = key(type, id)
        if (sent[key] != null) return
        sent[key] = SendState.Sending
        scope.launch {
            attempt { app.api.enqueueDownload(DownloadRequest(type, id, title, DownloadQuality.value.wire)) }
                .onSuccess { job ->
                    sent[key] = SendState.Sent
                    app.jobs.put { it.copy(downloads = listOf(job) + it.downloads.filter { d -> d.id != job.id }) }
                    onQueued(job)
                }
                .onFailure {
                    sent.remove(key)
                    if (it.httpStatus == 503) disabledMessage = it.userMessage() else onError(it.userMessage())
                }
        }
    }

    companion object {
        fun key(type: DownloadKind, id: String) = "${type.wire}:$id"
    }
}
