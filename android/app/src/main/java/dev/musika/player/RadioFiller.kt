package dev.musika.player

import androidx.media3.common.Player
import dev.musika.AppContainer
import dev.musika.data.api.RadioRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * "Continuar tocando": quando a fila chega na última música (sem repetir), pede ao servidor músicas
 * da biblioteca parecidas com as últimas e põe no fim da fila, marcadas como do rádio. Se a fila já
 * tinha acabado (sem internet na hora), volta a tocar quando elas chegam.
 */
class RadioFiller(
    private val player: Player,
    private val app: AppContainer,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun check() {
        if (!app.settings.settings.value.continueSimilar) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF) return
        val count = player.mediaItemCount
        if (count == 0 || player.currentMediaItemIndex < count - 1) return
        if (job?.isActive == true) return
        val server = app.session.server ?: return
        val items = (0 until count).map { player.getMediaItemAt(it) }
        val ids = items.mapNotNull { it.mediaId.toLongOrNull() }
        // Sementes: as últimas escolhidas pela pessoa; só as do rádio quando não há outras.
        val chosen = items.filterNot { it.isRadio() }.mapNotNull { it.mediaId.toLongOrNull() }
        val seeds = (chosen.takeLast(SEEDS) + ids.takeLast(2)).distinct().takeLast(SEEDS)
        if (seeds.isEmpty()) return
        job = scope.launch {
            val tracks = runCatching {
                app.api.radio(RadioRequest(seeds = seeds, exclude = ids.takeLast(MAX_EXCLUDE), limit = BATCH))
            }.getOrNull().orEmpty()
            if (tracks.isEmpty() || app.session.server != server) return@launch
            val ended = player.playbackState == Player.STATE_ENDED
            val first = player.mediaItemCount
            player.addMediaItems(tracks.map { it.toMediaItem(server, radio = true) })
            if (ended) {
                player.seekTo(first, 0)
                player.prepare()
                player.play()
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private companion object {
        const val SEEDS = 5
        const val BATCH = 15
        const val MAX_EXCLUDE = 2000
    }
}
