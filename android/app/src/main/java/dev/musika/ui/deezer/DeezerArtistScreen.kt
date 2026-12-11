package dev.musika.ui.deezer

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dev.musika.AppContainer
import dev.musika.data.api.DeezerArtistPage
import dev.musika.data.api.DeezerRelease
import dev.musika.data.api.DownloadKind
import dev.musika.data.api.DownloadSearchResult
import dev.musika.data.api.RecordType
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.plural
import dev.musika.ui.components.ArtistShape
import dev.musika.ui.components.BackButton
import dev.musika.ui.components.LoadContent
import dev.musika.ui.components.SectionTitle
import androidx.compose.material3.AlertDialog

class DeezerArtistViewModel(app: AppContainer, private val id: String) : LoadViewModel<DeezerArtistPage>() {
    private val api = app.api
    val sender = DownloadSender(app, viewModelScope)

    init {
        start()
    }

    override suspend fun load() = api.deezerArtist(id)

    /** Manda para a fila os lançamentos que ainda não estão na biblioteca nem foram enviados. */
    fun enqueueAll(releases: List<DeezerRelease>, onError: (String) -> Unit) {
        releases.filter { !it.inLibrary }.forEach { enqueue(it, onError) }
    }

    fun enqueue(release: DeezerRelease, onError: (String) -> Unit) =
        sender.enqueue(DownloadKind.Album, release.id, release.title, onError)
}

/** Seções da página, na ordem em que aparecem. */
internal fun sectionTitle(type: RecordType) = when (type) {
    RecordType.Album -> "Álbuns"
    RecordType.Ep -> "EPs"
    RecordType.Single -> "Singles"
    RecordType.Compilation -> "Coletâneas"
}

/** "2001 · 14 faixas", omitindo o que o Deezer não informou. */
internal fun releaseSubtitle(release: DeezerRelease): String =
    listOfNotNull(release.year?.toString(), release.tracks?.let { plural(it, "faixa", "faixas") }).joinToString(" · ")

@Composable
fun DeezerArtistScreen(vm: DeezerArtistViewModel, name: String) {
    val context = LocalContext.current
    val toast = { message: String -> Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    var confirmAll by remember { mutableStateOf<Pair<String, List<DeezerRelease>>?>(null) }
    var confirmDiscography by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LoadContent(vm.state, vm::retry) { page ->
            val artist = page.artist
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "cabecalho") {
                    Column(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(top = 48.dp, start = 24.dp, end = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(200.dp).clip(ArtistShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Person, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (artist.pictureUrl != null) {
                                AsyncImage(artist.pictureUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Text(
                            artist.name,
                            style = MaterialTheme.typography.displaySmallEmphasized,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 20.dp),
                        )
                        val owned = page.releases.count { it.inLibrary }
                        Text(
                            listOfNotNull(
                                plural(page.releases.size, "lançamento", "lançamentos"),
                                "$owned na biblioteca".takeIf { owned > 0 },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            Modifier.padding(top = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val state = vm.sender.state(DownloadKind.Artist, artist.id)
                            Button(
                                onClick = { confirmDiscography = true },
                                enabled = state == null,
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                            ) {
                                Icon(Icons.Rounded.CloudDownload, null, Modifier.size(ButtonDefaults.IconSize))
                                Text(
                                    if (state == SendState.Sent) "Discografia na fila" else "Baixar discografia",
                                    Modifier.padding(start = ButtonDefaults.IconSpacing),
                                )
                            }
                            QualityMenu()
                        }
                    }
                }

                if (page.top.isNotEmpty()) {
                    item(key = "titulo-top") { SectionTitle("Top músicas") }
                    items(page.top, key = { "top-" + it.id }) { track ->
                        val result = DownloadSearchResult(track.type, track.id, track.title, track.subtitle, track.coverUrl)
                        ResultRow(result, vm.sender.state(track.type, track.id), inLibrary = track.inLibrary, showKind = false) {
                            vm.sender.enqueue(track.type, track.id, track.title, toast)
                        }
                    }
                }

                RecordType.entries.forEach { type ->
                    val releases = page.releases.filter { it.recordType == type }
                    if (releases.isEmpty()) return@forEach
                    val missing = releases.filter { !it.inLibrary && vm.sender.state(DownloadKind.Album, it.id) == null }
                    item(key = "titulo-${type.name}") {
                        SectionTitle(
                            "${sectionTitle(type)} (${releases.size})",
                            action = {
                                if (missing.isNotEmpty()) {
                                    TextButton(onClick = { confirmAll = sectionTitle(type) to missing }) {
                                        Text("Baixar ${missing.size}")
                                    }
                                }
                            },
                        )
                    }
                    item(key = "lista-${type.name}") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(releases, key = { it.id }) { release ->
                                ReleaseCard(release, vm.sender.state(DownloadKind.Album, release.id), Modifier.width(156.dp)) {
                                    vm.enqueue(release, toast)
                                }
                            }
                        }
                    }
                }

                if (page.releases.isEmpty() && page.top.isEmpty()) {
                    item {
                        Text(
                            "O Deezer não tem lançamentos deste artista.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }

            if (confirmDiscography) {
                AlertDialog(
                    onDismissRequest = { confirmDiscography = false },
                    icon = { Icon(Icons.Rounded.CloudDownload, null) },
                    title = { Text("Baixar a discografia?") },
                    text = {
                        Text(
                            "Todos os ${plural(page.releases.size, "lançamento", "lançamentos")} de ${artist.name} vão para a fila, " +
                                "inclusive os que já estão na biblioteca (arquivos existentes não são baixados de novo).",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmDiscography = false
                            vm.sender.enqueue(DownloadKind.Artist, artist.id, artist.name, toast)
                        }) { Text("Baixar") }
                    },
                    dismissButton = { TextButton(onClick = { confirmDiscography = false }) { Text("Cancelar") } },
                )
            }
        }

        // Enquanto carrega (ou se falhar), o nome que veio da busca já aparece no topo.
        if (vm.state !is dev.musika.ui.common.Load.Ready) {
            Text(
                name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.statusBarsPadding().padding(start = 72.dp, top = 20.dp, end = 24.dp),
            )
        }
        Box(Modifier.statusBarsPadding().padding(8.dp)) { BackButton(tonal = true) }
    }

    confirmAll?.let { (section, releases) ->
        AlertDialog(
            onDismissRequest = { confirmAll = null },
            icon = { Icon(Icons.Rounded.Album, null) },
            title = { Text("Baixar ${section.lowercase()}?") },
            text = { Text("${plural(releases.size, "item vai", "itens vão")} para a fila. O que já está na biblioteca fica de fora.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = null
                    vm.enqueueAll(releases, toast)
                }) { Text("Baixar") }
            },
            dismissButton = { TextButton(onClick = { confirmAll = null }) { Text("Cancelar") } },
        )
    }
    DisabledDialog(vm.sender)
}

/** Capa do lançamento com o botão de baixar e o selo "Na biblioteca". */
@Composable
private fun ReleaseCard(release: DeezerRelease, state: SendState?, modifier: Modifier = Modifier, onDownload: () -> Unit) {
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Icon(
                Icons.Rounded.Album,
                null,
                Modifier.align(Alignment.Center).size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Capa direto do CDN do Deezer, como nos resultados da busca.
            if (release.coverUrl != null) {
                AsyncImage(release.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (release.inLibrary) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(14.dp))
                        Text("Na biblioteca", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { DownloadButton(state, release.title, onDownload) }
        }
        Text(
            release.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        val subtitle = releaseSubtitle(release)
        if (subtitle.isNotEmpty()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
