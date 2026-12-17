package dev.musika.ui.mixes

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.musika.AppContainer
import dev.musika.data.api.MixDetail
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.plural
import dev.musika.ui.common.valueOrNull
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow
import dev.musika.ui.stats.utcOffsetMinutes
import kotlinx.coroutines.launch

class MixViewModel(private val app: AppContainer, val key: String) : LoadViewModel<MixDetail>() {
    init {
        start()
    }

    override suspend fun load() = app.api.mix(key, utcOffsetMinutes())
}

/** Um mix automático (humor ou top), só para ouvir; "Salvar" guarda uma cópia como playlist. */
@Composable
fun MixScreen(vm: MixViewModel, app: AppContainer, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    val mix = vm.state.valueOrNull
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    ListPage(
        mix?.name ?: "Mix",
        subtitle = mix?.let { "${it.description} · ${plural(it.trackCount, "música", "músicas")}" },
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
        actions = {
            if (mix != null && mix.tracks.isNotEmpty()) {
                IconButton(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        scope.launch {
                            val result = attempt { app.playlists.saveMix(vm.key, utcOffsetMinutes()) }
                            saving = false
                            val text = result.fold({ "Salva nas playlists: ${it.name}" }, { it.userMessage() })
                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Salvar como playlist") }
            }
        },
    ) {
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> if (s.value.tracks.isEmpty()) {
                item {
                    Box(Modifier.fillParentMaxHeight(0.7f)) {
                        MessageState(Icons.Rounded.AutoAwesome, "Nada por aqui ainda", message = "Ouça mais músicas e volte depois.")
                    }
                }
            } else {
                val tracks = s.value.tracks
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, { actions.play(tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                }
            }
        }
    }
}
