package dev.musika.ui.deezer

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dev.musika.AppContainer
import dev.musika.data.api.DownloadJob
import dev.musika.data.api.DownloadKind
import dev.musika.data.api.DownloadRequest
import dev.musika.data.api.DownloadSearchResult
import dev.musika.data.api.DownloadStatus
import dev.musika.data.api.attempt
import dev.musika.data.api.httpStatus
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.SectionTitle
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Qualidade pedida ao servidor; [wire] nulo usa o padrão configurado lá. */
enum class Quality(val label: String, val wire: String?) {
    Default("Padrão do servidor", null),
    Mp3Low("MP3 128 kbps", "128"),
    Mp3High("MP3 320 kbps", "320"),
    Flac("FLAC", "flac"),
}

/** Estado do botão de baixar de um resultado. */
enum class SendState { Sending, Sent }

class DeezerViewModel(private val app: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var kind by mutableStateOf<DownloadKind?>(null)
        private set
    var quality by mutableStateOf(Quality.Default)
    var results by mutableStateOf<Load<List<DownloadSearchResult>>?>(null)
        private set
    var jobs by mutableStateOf<Load<List<DownloadJob>>>(Load.Loading)
        private set

    /** Resultados já mandados para a fila nesta sessão da tela (chave "tipo:id"). */
    val sent = mutableStateMapOf<String, SendState>()

    /** Mensagem do servidor quando os downloads estão desligados (503). */
    var disabledMessage by mutableStateOf<String?>(null)

    private var searchJob: Job? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)

    fun onQuery(text: String) {
        query = text
        search(debounce = true)
    }

    fun onKind(value: DownloadKind?) {
        kind = value
        search(debounce = false)
    }

    fun retrySearch() = search(debounce = false)

    private fun search(debounce: Boolean) {
        searchJob?.cancel()
        val text = query.trim()
        if (text.isEmpty()) {
            results = null
            return
        }
        searchJob = viewModelScope.launch {
            if (debounce) delay(400) // a busca vai ao Deezer: espera a pessoa parar de digitar
            if (results !is Load.Ready) results = Load.Loading
            results = attempt { app.api.searchDownloads(text, kind?.wire) }
                .fold({ Load.Ready(it) }, { Load.Error(it.userMessage()) })
        }
    }

    fun enqueue(item: DownloadSearchResult, onError: (String) -> Unit) {
        val key = item.key
        if (sent[key] != null) return
        sent[key] = SendState.Sending
        viewModelScope.launch {
            attempt { app.api.enqueueDownload(DownloadRequest(item.type, item.id, item.title, quality.wire)) }
                .onSuccess { job ->
                    sent[key] = SendState.Sent
                    jobs = Load.Ready(listOf(job) + (jobs as? Load.Ready)?.value.orEmpty().filter { it.id != job.id })
                    kick.trySend(Unit)
                }
                .onFailure {
                    sent.remove(key)
                    if (it.httpStatus == 503) disabledMessage = it.userMessage() else onError(it.userMessage())
                }
        }
    }

    fun retryJobs() {
        jobs = Load.Loading
        kick.trySend(Unit)
    }

    /**
     * Atualiza a fila enquanto a tela está visível: a cada 2 s se algum job está na fila ou
     * baixando; parado, só quando algo novo é pedido (ou ao voltar para a tela).
     */
    suspend fun pollJobs() {
        while (true) {
            attempt { app.api.downloads() }
                .onSuccess { jobs = Load.Ready(it) }
                .onFailure { if (jobs !is Load.Ready) jobs = Load.Error(it.userMessage()) }
            val active = (jobs as? Load.Ready)?.value?.any { it.status.active } == true
            if (active) withTimeoutOrNull(2_000) { kick.receive() } else kick.receive()
        }
    }
}

private val DownloadSearchResult.key get() = "${type.wire}:$id"

@Composable
fun DeezerScreen(vm: DeezerViewModel) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.pollJobs() } }
    val focus = LocalFocusManager.current
    val enqueue = { item: DownloadSearchResult ->
        vm.enqueue(item) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = vm.query,
            onValueChange = vm::onQuery,
            placeholder = { Text("Buscar no Deezer") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Rounded.Close, "Limpar") }
            },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            textStyle = MaterialTheme.typography.titleMedium,
            modifier = Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp),
        )
        KindFilter(vm.kind, vm::onKind, Modifier.padding(horizontal = 16.dp))

        val jobs = (vm.jobs as? Load.Ready)?.value.orEmpty()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            val results = vm.results
            if (results == null) {
                // Sem busca: a fila de downloads.
                item(key = "titulo-fila") { SectionTitle("Downloads", action = { QualityMenu(vm.quality) { vm.quality = it } }) }
                when (val state = vm.jobs) {
                    Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.5f)) { LoadingState() } }
                    is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.5f)) { ErrorState(state.message, vm::retryJobs) } }
                    is Load.Ready -> if (state.value.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxHeight(0.6f)) {
                                MessageState(
                                    Icons.Rounded.CloudDownload,
                                    "Baixar do Deezer",
                                    message = "Busque uma música, álbum ou artista para baixar direto para a biblioteca do servidor.",
                                )
                            }
                        }
                    } else {
                        items(state.value, key = { it.id }) { JobRow(it, Modifier.animateItem()) }
                    }
                }
            } else {
                // Buscando: os downloads em andamento continuam visíveis em cima.
                val active = jobs.filter { it.status.active }
                if (active.isNotEmpty()) {
                    item(key = "titulo-andamento") { SectionTitle("Baixando agora") }
                    items(active, key = { "ativo-" + it.id }) { JobRow(it, Modifier.animateItem()) }
                }
                item(key = "titulo-resultados") {
                    SectionTitle("Resultados", action = { QualityMenu(vm.quality) { vm.quality = it } })
                }
                when (results) {
                    Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.5f)) { LoadingState() } }
                    is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.5f)) { ErrorState(results.message, vm::retrySearch) } }
                    is Load.Ready -> if (results.value.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxHeight(0.5f)) {
                                MessageState(Icons.Rounded.SearchOff, "Nada no Deezer", message = "Nada com \"${vm.query.trim()}\".")
                            }
                        }
                    } else {
                        items(results.value, key = { it.key }) { item ->
                            ResultRow(item, vm.sent[item.key]) { enqueue(item) }
                        }
                    }
                }
            }
        }
    }

    vm.disabledMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.disabledMessage = null },
            icon = { Icon(Icons.Rounded.CloudOff, null) },
            title = { Text("Downloads desligados") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { vm.disabledMessage = null }) { Text("Entendi") } },
        )
    }
}

/** Grupo de botões conectados: Tudo / Músicas / Álbuns / Artistas. */
@Composable
private fun KindFilter(selected: DownloadKind?, onSelect: (DownloadKind?) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(null to "Tudo", DownloadKind.Track to "Músicas", DownloadKind.Album to "Álbuns", DownloadKind.Artist to "Artistas")
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, (kind, label) ->
            ToggleButton(
                checked = selected == kind,
                onCheckedChange = { onSelect(kind) },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(label, maxLines = 1)
            }
        }
    }
}

@Composable
private fun QualityMenu(quality: Quality, onChange: (Quality) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(quality.label)
            Icon(Icons.Rounded.ExpandMore, "Escolher qualidade", Modifier.size(18.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Quality.entries.forEach { q ->
                DropdownMenuItem(
                    text = { Text(q.label) },
                    leadingIcon = { if (q == quality) Icon(Icons.Rounded.Check, null) },
                    onClick = { open = false; onChange(q) },
                )
            }
        }
    }
}

private fun kindLabel(kind: DownloadKind) = when (kind) {
    DownloadKind.Track -> "Música"
    DownloadKind.Album -> "Álbum"
    DownloadKind.Artist -> "Artista"
}

private fun kindIcon(kind: DownloadKind): ImageVector = when (kind) {
    DownloadKind.Track -> Icons.Rounded.MusicNote
    DownloadKind.Album -> Icons.Rounded.Album
    DownloadKind.Artist -> Icons.Rounded.Person
}

@Composable
private fun ResultRow(item: DownloadSearchResult, state: SendState?, onDownload: () -> Unit) {
    val shape = if (item.type == DownloadKind.Artist) CircleShape else RoundedCornerShape(12.dp)
    ListItem(
        headlineContent = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text("${kindLabel(item.type)} · ${item.subtitle}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = {
            Box(
                Modifier.size(56.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(kindIcon(item.type), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                // A capa vem do CDN do Deezer (o token do Musika só vai para o servidor da sessão).
                if (item.coverUrl != null) {
                    AsyncImage(item.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        },
        trailingContent = {
            AnimatedContent(
                state,
                transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.6f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.6f)) },
                label = "baixar",
            ) { s ->
                when (s) {
                    null -> FilledTonalIconButton(onClick = onDownload, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.Download, "Baixar ${item.title}")
                    }
                    SendState.Sending -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(36.dp))
                    }
                    SendState.Sent -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.DownloadDone, "Na fila", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** "flac" → FLAC; "320" → MP3 320 kbps. */
fun bitrateLabel(bitrate: String): String = when {
    bitrate.equals("flac", ignoreCase = true) || bitrate == "9" -> "FLAC"
    bitrate.all { it.isDigit() } -> "MP3 $bitrate kbps"
    else -> bitrate.uppercase()
}

/** Linha de status de um job, em português. */
fun statusLabel(job: DownloadJob): String = when (job.status) {
    DownloadStatus.Queued -> "Na fila"
    DownloadStatus.Downloading -> "Baixando ${job.progress.toInt().coerceIn(0, 100)}%"
    DownloadStatus.Completed -> when (job.completedTracks) {
        0 -> "Concluído"
        1 -> "Concluído · 1 música"
        else -> "Concluído · ${job.completedTracks} músicas"
    }
    DownloadStatus.CompletedWithErrors ->
        "Concluído com erros · ${job.completedTracks} ok, ${job.failedTracks} ${if (job.failedTracks == 1) "falhou" else "falharam"}"
    DownloadStatus.Failed -> "Falhou"
}

@Composable
private fun JobRow(job: DownloadJob, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (icon, container, content) = when (job.status) {
        DownloadStatus.Queued -> Triple(Icons.Rounded.Schedule, scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
        DownloadStatus.Downloading -> Triple(kindIcon(job.type), scheme.primaryContainer, scheme.onPrimaryContainer)
        DownloadStatus.Completed -> Triple(Icons.Rounded.DownloadDone, scheme.secondaryContainer, scheme.onSecondaryContainer)
        DownloadStatus.CompletedWithErrors -> Triple(Icons.Rounded.Warning, scheme.tertiaryContainer, scheme.onTertiaryContainer)
        DownloadStatus.Failed -> Triple(Icons.Rounded.ErrorOutline, scheme.errorContainer, scheme.onErrorContainer)
    }
    ListItem(
        modifier = modifier.animateContentSize(),
        headlineContent = { Text(job.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(
                    "${kindLabel(job.type)} · ${bitrateLabel(job.bitrate)} · ${statusLabel(job)}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                AnimatedVisibility(job.status == DownloadStatus.Downloading) {
                    Column {
                        Spacer(Modifier.height(8.dp))
                        LinearWavyProgressIndicator(
                            progress = { (job.progress / 100.0).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        job.currentTrack?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (job.status == DownloadStatus.Failed || job.status == DownloadStatus.CompletedWithErrors) {
                    job.error?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 3) }
                }
            }
        },
        leadingContent = {
            Surface(color = container, contentColor = content, shape = MaterialShapes.Cookie9Sided.toShape(), modifier = Modifier.size(48.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
