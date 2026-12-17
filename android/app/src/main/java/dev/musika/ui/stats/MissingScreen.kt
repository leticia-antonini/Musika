package dev.musika.ui.stats

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import dev.musika.AppContainer
import dev.musika.data.api.MissingFromLibrary
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.nav.Tab as NavTab

class MissingViewModel(private val app: AppContainer) : LoadViewModel<MissingFromLibrary>() {
    init {
        start()
    }

    override suspend fun load() = app.api.missingFromLibrary(limit = 200)

    /** Abre a aba Baixar já buscando [query] (só admin tem a aba). */
    fun searchDeezer(query: String) {
        app.deezerSearch.value = query
    }
}

@Composable
fun MissingScreen(vm: MissingViewModel, isAdmin: Boolean) {
    val nav = LocalNavigator.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    fun search(query: String) {
        vm.searchDeezer(query)
        nav.select(NavTab.Deezer)
    }
    ListPage(
        "Faltando na biblioteca",
        subtitle = "O que você mais ouviu e não está no servidor",
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
    ) {
        item {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Músicas") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Artistas") })
            }
        }
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> {
                val m = s.value
                val empty = if (tab == 0) m.tracks.isEmpty() else m.artists.isEmpty()
                if (empty) {
                    item {
                        Box(Modifier.fillParentMaxHeight(0.6f)) {
                            MessageState(
                                Icons.Rounded.LibraryAddCheck,
                                "Nada faltando",
                                message = "Tudo o que você ouviu está na biblioteca. Escutas importadas do Last.fm aparecem aqui quando a música não está no servidor.",
                            )
                        }
                    }
                } else if (tab == 0) {
                    itemsIndexed(m.tracks, key = { i, t -> "t:$i:${t.artist}:${t.title}" }) { _, t ->
                        ListItem(
                            headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("${t.artist} · ${playsLabel(t.plays)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = if (isAdmin) {
                                { DeezerButton { search(deezerQuery(t.artist, t.title)) } }
                            } else {
                                null
                            },
                        )
                    }
                } else {
                    itemsIndexed(m.artists, key = { i, a -> "a:$i:${a.name}" }) { _, a ->
                        ListItem(
                            headlineContent = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(playsLabel(a.plays)) },
                            trailingContent = if (isAdmin) {
                                { DeezerButton { search(a.name) } }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Busca mais limpa no Deezer: só o primeiro artista e o título sem "(feat. …)" e afins. */
internal fun deezerQuery(artist: String, title: String): String {
    val first = artist.split(" • ", ", ", " & ", " feat. ", " ft. ", " x ").first().trim()
    val cleanTitle = title.replace(Regex("""\s*[(\[](feat|ft|with)\.?\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "").trim()
    return "$first $cleanTitle"
}

@Composable
private fun DeezerButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Rounded.CloudDownload, "Buscar no Deezer", tint = MaterialTheme.colorScheme.primary)
    }
}
