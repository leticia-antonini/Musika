@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.musika.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.musika.MainActivity
import dev.musika.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Toca em segundo plano, com notificação, tela de bloqueio e fones (MediaSession). */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        val app = container
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(app.media.playbackDataSource()))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // Uma escuta conta depois de metade da faixa ou 4 minutos tocando (ListenTracker) e vai pela fila,
        // que guarda no aparelho enquanto não há internet.
        val tracker = ListenTracker(SystemClock::elapsedRealtime, System::currentTimeMillis) { id, playedAt ->
            app.plays.record(id, playedAt)
        }
        val handler = Handler(Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                tracker.check()
                schedule()
            }

            fun schedule() {
                handler.removeCallbacks(this)
                val remaining = tracker.remainingMs() ?: return
                if (player.isPlaying) handler.postDelayed(this, remaining.coerceAtLeast(500))
            }
        }
        fun duration() = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val radio = RadioFiller(player, app, scope)
        player.addListener(object : Player.Listener {
            // "Guardar o que tocar" dispara quando uma faixa nova começa a tocar de fato.
            private var pending = true

            private fun started() {
                val item = player.currentMediaItem ?: return
                pending = false
                // A faixa vai para as baixadas (download() ignora as que já estão lá).
                if (app.settings.settings.value.saveStreamed) item.track()?.let { app.offline.download(listOf(it)) }
            }

            /** Índice da faixa anterior, para não contar o "voltar" como pulo. */
            private var lastIndex = C.INDEX_UNSET

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Pulo: a pessoa avançou (botão próxima ou outra faixa mais à frente na fila) com menos de
                // 30 s tocados. O rádio e os mixes passam a evitar a música.
                val index = player.currentMediaItemIndex
                val previous = tracker.currentId
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && previous != null && index > lastIndex) {
                    val played = tracker.playedMs()
                    if (played < SKIP_MS) app.plays.recordSkip(previous, System.currentTimeMillis(), played)
                }
                lastIndex = index
                radio.check()
                pending = true
                tracker.start(mediaItem?.mediaId?.toLongOrNull(), duration(), player.isPlaying)
                tick.schedule()
                if (player.isPlaying) started()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                tracker.setPlaying(isPlaying)
                tick.schedule()
                if (isPlaying && pending) started()
            }

            override fun onRepeatModeChanged(repeatMode: Int) = radio.check()

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) radio.check()
                if (playbackState == Player.STATE_READY) {
                    tracker.setDuration(duration())
                    tick.schedule()
                }
            }
        })
        app.plays.flushLater()
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            // As capas exigem o token: carregadas pelo mesmo OkHttp da API.
            .setBitmapLoader(CacheBitmapLoader(DataSourceBitmapLoader.Builder(this).setDataSourceFactory(app.media.http).build()))
            .build()
    }

    private companion object {
        /** Passar para a próxima antes disso conta como pulo. */
        const val SKIP_MS = 30_000L
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // Fechar o app pelo multitarefa com a música pausada encerra o serviço.
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player ?: return stopSelf()
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
