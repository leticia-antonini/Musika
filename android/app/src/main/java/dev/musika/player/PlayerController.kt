@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.musika.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.musika.data.api.Track
import dev.musika.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RepeatMode { Off, All, One }

data class PlayerState(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val error: String? = null,
    /** Ids das faixas que entraram sozinhas pelo "continuar tocando". */
    val radioIds: Set<Long> = emptySet(),
) {
    val current: Track? get() = queue.getOrNull(index)
}

/**
 * Lado do app do player: um MediaController ligado ao [PlaybackService]. A fila espelhada em
 * [state]; a posição fica num fluxo à parte ([position], 4x por segundo enquanto toca) para só
 * a barra de progresso e a letra recompor.
 */
class PlayerController(private val context: Context, private val session: SessionStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var connecting: Job? = null
    private var ticker: Job? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()

    /** Ordem original da fila antes do aleatório, para voltar a ela ao desligar. */
    private var unshuffled: List<Long>? = null

    init {
        connect()
    }

    private fun connect(): Job {
        connecting?.let { if (it.isActive || controller != null) return it }
        return scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c = MediaController.Builder(context, token).buildAsync().await()
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = sync()
            })
            sync()
        }.also { connecting = it }
    }

    private fun withController(block: (MediaController) -> Unit) {
        controller?.let(block) ?: scope.launch {
            connect().join()
            controller?.let(block)
        }
    }

    private fun sync() {
        val c = controller ?: return
        val items = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
        val queue = items.mapNotNull { it.track() }
        _state.value = PlayerState(
            queue = queue,
            radioIds = items.filter { it.isRadio() }.mapNotNull { it.mediaId.toLongOrNull() }.toSet(),
            index = if (queue.isEmpty()) -1 else c.currentMediaItemIndex,
            playing = c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING),
            buffering = c.playbackState == Player.STATE_BUFFERING,
            durationMs = c.duration.takeIf { it > 0 } ?: ((queue.getOrNull(c.currentMediaItemIndex)?.duration ?: 0.0) * 1000).toLong(),
            shuffle = unshuffled != null,
            repeat = when (c.repeatMode) {
                Player.REPEAT_MODE_ONE -> RepeatMode.One
                Player.REPEAT_MODE_ALL -> RepeatMode.All
                else -> RepeatMode.Off
            },
            error = c.playerError?.let { "Não foi possível tocar: ${it.errorCodeName}" },
        )
        _position.value = c.currentPosition
        if (c.isPlaying) startTicker() else stopTicker()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                controller?.let { _position.value = it.currentPosition }
                delay(250)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun items(tracks: List<Track>): List<MediaItem> {
        val server = session.server ?: return emptyList()
        return tracks.map { it.toMediaItem(server) }
    }

    fun play(tracks: List<Track>, start: Int = 0) {
        if (tracks.isEmpty()) return
        unshuffled = null
        withController {
            it.setMediaItems(items(tracks), start.coerceIn(0, tracks.lastIndex), 0)
            it.prepare()
            it.play()
        }
    }

    fun shuffle(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        play(tracks.shuffled())
        unshuffled = tracks.map { it.id }
    }

    fun playNext(track: Track) = withController {
        if (it.mediaItemCount == 0) return@withController play(listOf(track))
        it.addMediaItems(it.currentMediaItemIndex + 1, items(listOf(track)))
    }

    fun enqueue(tracks: List<Track>) = withController {
        if (it.mediaItemCount == 0) return@withController play(tracks)
        it.addMediaItems(items(tracks))
    }

    fun togglePlay() = withController {
        if (it.playbackState == Player.STATE_ENDED) it.seekTo(0, 0)
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
        if (it.isPlaying) it.pause() else it.play()
    }

    fun next() = withController { it.seekToNextMediaItem() }

    /** Volta ao início da faixa se já tocou mais de 3 s; senão, vai para a anterior. */
    fun previous() = withController { it.seekToPrevious() }

    fun seekTo(ms: Long) = withController {
        it.seekTo(ms)
        _position.value = ms
    }

    fun skipTo(index: Int) = withController {
        it.seekTo(index, 0)
        it.play()
    }

    fun remove(index: Int) = withController { it.removeMediaItem(index) }

    fun move(from: Int, to: Int) = withController { it.moveMediaItem(from, to) }

    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /**
     * Aleatório reordena de verdade as próximas faixas (a fila mostra a ordem que vai tocar),
     * sem parar a atual; desligar volta à ordem original.
     */
    fun toggleShuffle() = withController { c ->
        val queue = _state.value.queue
        val index = c.currentMediaItemIndex
        if (queue.isEmpty()) return@withController
        val upcoming = queue.drop(index + 1)
        val reordered = if (unshuffled == null) {
            unshuffled = queue.map { it.id }
            upcoming.shuffled()
        } else {
            val order = unshuffled!!.withIndex().associate { (i, id) -> id to i }
            unshuffled = null
            upcoming.sortedBy { order[it.id] ?: Int.MAX_VALUE }
        }
        if (upcoming.isNotEmpty()) {
            c.removeMediaItems(index + 1, c.mediaItemCount)
            c.addMediaItems(items(reordered))
        }
        sync()
    }

    fun stop() = withController {
        it.stop()
        it.clearMediaItems()
        unshuffled = null
    }
}
