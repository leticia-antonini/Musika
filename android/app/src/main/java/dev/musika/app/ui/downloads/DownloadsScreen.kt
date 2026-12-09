package dev.musika.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.musika.app.data.api.DownloadJob
import dev.musika.app.data.api.DownloadSearchResult
import dev.musika.app.data.json
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.Loadable
import dev.musika.app.ui.components.rememberLoadable
import dev.musika.app.ui.components.ScreenHeader
import dev.musika.app.ui.components.SectionTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException

private val KINDS = listOf(null to "Tudo", "track" to "Músicas", "album" to "Álbuns", "artist" to "Artistas")
private val BITRATES = listOf("320" to "MP3 320", "flac" to "FLAC", "128" to "MP3 128")

private fun kindLabel(type: String) = when (type) {
    "track" -> "Música"
    "album" -> "Álbum"
    "artist" -> "Artista"
    else -> type
}

/** Mensagem do servidor (`{"error": "..."}`) ou uma genérica. */
private fun errorMessage(e: Throwable, fallback: String): String = when (e) {
    is HttpException -> runCatching {
        json.parseToJsonElement(e.response()?.errorBody()?.string().orEmpty()).jsonObject["error"]?.jsonPrimitive?.content
    }.getOrNull() ?: fallback

    is IOException -> "Não foi possível conectar ao servidor."
    else -> e.message ?: fallback
}

@Composable
fun DownloadsScreen(contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    var bitrate by rememberSaveable { mutableStateOf("320") }
    // null = nenhuma busca feita ainda.
    var results by remember { mutableStateOf<Loadable<List<DownloadSearchResult>>?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    val downloads = rememberLoadable { actions.repository.downloads() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            // Em segundo plano: sem voltar ao indicador de carregamento a cada 2 s.
            downloads.refresh()
        }
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        focus.clearFocus()
        searchJob?.cancel()
        results = Loadable.Loading
        searchJob = scope.launch {
            results = try {
                Loadable.Ready(actions.repository.searchDownloads(q, kind))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Loadable.Error(errorMessage(e, "Não foi possível buscar."))
            }
        }
    }

    fun download(item: DownloadSearchResult) {
        scope.launch {
            runCatching { actions.repository.enqueueDownload(item, bitrate) }
                .onSuccess { downloads.refresh(); actions.showMessage("“${item.title}” adicionado à fila.") }
                .onFailure { actions.showMessage(errorMessage(it, "Não foi possível iniciar o download.")) }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "header", contentType = "header") {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                ScreenHeader("Baixar músicas", subtitle = "Busca e downloads")
                Text(
                    "Busque no Deezer e escolha o que baixar. O servidor faz o download e adiciona à biblioteca. " +
                        "Um artista traz a discografia inteira.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                )
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Música, álbum ou artista") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton({ query = "" }) { Icon(Icons.Default.Clear, contentDescription = "Limpar") }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
                Text(
                    "Tipo",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
                ConnectedToggleGroup(KINDS, selected = kind, onSelect = {
                    kind = it
                    if (results != null) search()
                })
                Text(
                    "Qualidade",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                ConnectedToggleGroup(BITRATES, selected = bitrate, onSelect = { bitrate = it })
            }
        }

        when (val state = results) {
            null -> Unit
            Loadable.Loading ->             item(key = "results-loading", contentType = "status") {
                Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
            }

            is Loadable.Error -> item(key = "results-error", contentType = "status") {
                Message(state.message, error = true)
            }

            is Loadable.Ready -> {
                item(key = "results-title", contentType = "section") { SectionHeader("Resultados") }
                if (state.value.isEmpty()) {
                    item(key = "results-empty", contentType = "status") { Message("Nada encontrado.") }
                } else {
                    items(
                        state.value,
                        key = { "r-${it.type}-${it.id}" },
                        contentType = { "search-result" },
                    ) { item ->
                        SearchResultRow(item, onDownload = { download(item) })
                    }
                }
            }
        }

        item(key = "queue-title", contentType = "section") { SectionHeader("Fila de downloads") }
        when (val state = downloads.state) {
            Loadable.Loading -> item(key = "queue-loading", contentType = "status") {
                Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
            }

            is Loadable.Error -> item(key = "queue-error", contentType = "status") { Message(state.message, error = true) }
            is Loadable.Ready -> if (state.value.isEmpty()) {
                item(key = "queue-empty", contentType = "status") { Message("Nenhum download ainda.") }
            } else {
                items(state.value, key = { "j-${it.id}" }, contentType = { "download-job" }) { DownloadRow(it) }
            }
        }
    }
}

/** Botões conectados (Material 3 Expressive): um item marcado por vez, como um seletor segmentado. */
@Composable
private fun <T> ConnectedToggleGroup(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, (value, label) ->
            ToggleButton(
                checked = selected == value,
                onCheckedChange = { onSelect(value) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    SectionTitle(text)
}

@Composable
private fun Message(text: String, error: Boolean = false) {
    Text(
        text,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun SearchResultRow(item: DownloadSearchResult, onDownload: () -> Unit) {
    val shape = if (item.type == "artist") CircleShape else RoundedCornerShape(8.dp)
    ListItem(
        supportingContent = {
            val subtitle = listOf(kindLabel(item.type), item.subtitle).filter { it.isNotBlank() }.joinToString(" · ")
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = {
            Box(
                Modifier.size(48.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when (item.type) {
                        "artist" -> Icons.Default.Person
                        "album" -> Icons.Default.Album
                        else -> Icons.Default.MusicNote
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // A capa vem da CDN do Deezer; o AuthInterceptor só manda o token ao próprio servidor.
                if (item.coverUrl != null) {
                    AsyncImage(
                        model = item.coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        },
        trailingContent = {
            FilledTonalIconButton(onClick = onDownload, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Default.Download, contentDescription = "Baixar ${item.title}")
            }
        },
    ) { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun DownloadRow(job: DownloadJob) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
    ) {
        Text(job.currentTrack ?: job.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${kindLabel(job.type)} · ${job.status} · ${job.bitrate} · ${job.progress}% · " +
                "${job.completedTracks} concluídas · ${job.failedTracks} com erro",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearWavyProgressIndicator(
            progress = { (job.progress / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        job.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}
