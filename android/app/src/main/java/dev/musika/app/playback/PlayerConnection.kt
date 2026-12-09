package dev.musika.app.playback

import android.content.ComponentName
import android.content.Context
import androidx.core.net.toUri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.musika.app.data.MusikaRepository
import dev.musika.app.data.api.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Extras da faixa no `MediaMetadata`: formato e bitrate, mostrados em "Tocando agora". */
const val EXTRA_MIME = "dev.musika.mime"
const val EXTRA_BITRATE = "dev.musika.bitrate"

data class QueueEntry(val index: Int, val trackId: Long, val title: String, val artist: String)

data class PlayerUiState(
    val connected: Boolean = false,
    val current: MediaMetadata? = null,
    val currentTrackId: Long? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<QueueEntry> = emptyList(),
    val queueIndex: Int = 0,
) {
    val hasMedia get() = current != null
}

/**
 * Lado da UI do player: conecta um MediaController ao PlaybackService e expõe o estado
 * como StateFlow para o Compose. Fica no Activity (ver MainActivity) e é liberado no onStop.
 *
 * A posição fica num fluxo à parte ([position]) porque muda a cada 250 ms: assim só quem
 * mostra a posição (barra de progresso, letra) é recomposto, não as telas inteiras.
 */
class PlayerConnection(private val context: Context, private val repository: MusikaRepository) {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var controller: MediaController? = null
    private var ticker: Job? = null

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _position = MutableStateFlow(0L)
    /** Posição da faixa atual em ms. */
    val position: StateFlow<Long> = _position.asStateFlow()

    /** Só a faixa atual, para as listas destacarem a linha sem recompor a cada evento do player. */
    private val _currentTrackId = MutableStateFlow<Long?>(null)
    val currentTrackId: StateFlow<Long?> = _currentTrackId.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()
    }

    fun connect() {
        if (controller != null) return
        scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c = MediaController.Builder(context, token).buildAsync().await()
            c.addListener(listener)
            controller = c
            publish()
            ticker = launch {
                while (isActive) {
                    if (c.isPlaying) publishPosition()
                    delay(250) // frequente o bastante para a letra sincronizada acompanhar
                }
            }
        }
    }

    fun disconnect() {
        ticker?.cancel()
        controller?.run {
            removeListener(listener)
            release()
        }
        controller = null
        _state.value = PlayerUiState()
        _position.value = 0
        _currentTrackId.value = null
    }

    private fun publishPosition() {
        val c = controller ?: return
        _position.value = c.currentPosition.coerceAtLeast(0)
    }

    private fun publish() {
        val c = controller ?: return
        val queue = (0 until c.mediaItemCount).map { i ->
            val item = c.getMediaItemAt(i)
            QueueEntry(
                index = i,
                trackId = item.mediaId.toLongOrNull() ?: -1,
                title = item.mediaMetadata.title?.toString().orEmpty(),
                artist = item.mediaMetadata.artist?.toString().orEmpty(),
            )
        }
        val currentTrackId = c.currentMediaItem?.mediaId?.toLongOrNull()
        _currentTrackId.value = currentTrackId
        _state.value = PlayerUiState(
            connected = true,
            current = c.currentMediaItem?.mediaMetadata,
            currentTrackId = currentTrackId,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            durationMs = c.duration.takeIf { it > 0 } ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            queue = queue,
            queueIndex = c.currentMediaItemIndex,
        )
        publishPosition()
    }

    private fun Track.toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(repository.streamUrl(id))
            .setMimeType(mime)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artistName)
                    .setAlbumTitle(albumTitle)
                    .setAlbumArtist(albumArtistName)
                    .setTrackNumber(trackNo)
                    .setDiscNumber(discNo)
                    .setReleaseYear(year)
                    .setGenre(genre)
                    .setArtworkUri(repository.coverUrl(coverId)?.toUri())
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    // Formato e bitrate para a pílula de "Tocando agora".
                    .setExtras(
                        Bundle().apply {
                            putString(EXTRA_MIME, mime)
                            bitrate?.let { putInt(EXTRA_BITRATE, it) }
                        },
                    )
                    .build(),
            )
            .build()

    /** Substitui a fila e começa a tocar a partir de [startIndex]. */
    fun play(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(tracks.map { it.toMediaItem() }, startIndex.coerceIn(tracks.indices), 0)
        c.prepare()
        c.play()
    }

    fun playNext(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(track))
        c.addMediaItem(c.currentMediaItemIndex + 1, track.toMediaItem())
    }

    fun addToQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(track))
        c.addMediaItem(track.toMediaItem())
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    fun next() = controller?.seekToNext()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        publishPosition()
    }
    fun skipToQueueItem(index: Int) = controller?.seekToDefaultPosition(index)
    fun removeFromQueue(index: Int) = controller?.removeMediaItem(index)
    fun moveInQueue(from: Int, to: Int) = controller?.moveMediaItem(from, to)

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun stop() {
        controller?.run {
            stop()
            clearMediaItems()
        }
    }
}
