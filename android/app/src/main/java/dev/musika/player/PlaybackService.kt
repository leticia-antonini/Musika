@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.musika.player

import android.app.PendingIntent
import android.content.Intent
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
import dev.musika.data.api.PlayRequest
import dev.musika.data.api.attempt
import kotlinx.coroutines.launch

/** Toca em segundo plano, com notificação, tela de bloqueio e fones (MediaSession). */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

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
        player.addListener(object : Player.Listener {
            // Conta uma reprodução no servidor quando uma faixa nova começa a tocar de fato
            // ("tocadas recentemente", "mais tocadas").
            private var pending = true

            private fun record() {
                val item = player.currentMediaItem ?: return
                val id = item.mediaId.toLongOrNull() ?: return
                pending = false
                app.scope.launch { attempt { app.api.recordPlay(PlayRequest(id)) } }
                // "Guardar o que tocar": a faixa vai para as baixadas (download() ignora as que já estão lá).
                if (app.settings.settings.value.saveStreamed) item.track()?.let { app.offline.download(listOf(it)) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                pending = true
                if (player.isPlaying) record()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && pending) record()
            }
        })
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

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // Fechar o app pelo multitarefa com a música pausada encerra o serviço.
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player ?: return stopSelf()
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
