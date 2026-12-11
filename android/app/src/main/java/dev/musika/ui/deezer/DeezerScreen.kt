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
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Transform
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
import dev.musika.data.api.httpStatus
import dev.musika.data.api.DownloadSearchResult
import dev.musika.data.api.DownloadStatus
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.nav.DeezerArtistRoute
import dev.musika.ui.nav.LocalNavigator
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

    /** Baixa em FLAC e o servidor converte com o ffmpeg (bitrate definido lá). */
    Opus("Opus", "opus"),
}

/** Estado do botão de baixar de um resultado. */
enum class SendState { Sending, Sent }

class DeezerViewModel(private val app: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var kind by mutableStateOf<DownloadKind?>(null)
        private set
    var results by mutableStateOf<Load<List<DownloadSearchResult>>?>(null)
        private set
    var jobs by mutableStateOf<Load<List<DownloadJob>>>(Load.Loading)
        private set

    /** Resultados já mandados para a fila nesta sessão da tela. */
    val sender = DownloadSender(app, viewModelScope)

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
        sender.enqueue(item.type, item.id, item.title, onError) { job ->
            jobs = Load.Ready(listOf(job) + (jobs as? Load.Ready)?.value.orEmpty().filter { it.id != job.id })
            kick.trySend(Unit)
        }
    }

    /** Jobs com erro sendo reenviados agora (pelo id do job antigo). */
    val retrying = mutableStateMapOf<String, Boolean>()

    /** Manda de novo para a fila o mesmo item, com a mesma qualidade do job que falhou. */
    fun retry(job: DownloadJob, onError: (String) -> Unit) {
        if (retrying[job.id] == true) return
        retrying[job.id] = true
        viewModelScope.launch {
            attempt { app.api.enqueueDownload(DownloadRequest(job.type, job.deezerId, job.title, job.bitrate)) }
                .onSuccess { new ->
                    jobs = Load.Ready(listOf(new) + (jobs as? Load.Ready)?.value.orEmpty().filter { it.id != new.id })
                    kick.trySend(Unit)
                }
                .onFailure { if (it.httpStatus == 503) sender.disabledMessage = it.userMessage() else onError(it.userMessage()) }
            retrying.remove(job.id)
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

private val DownloadSearchResult.key get() = DownloadSender.key(type, id)

@Composable
fun DeezerScreen(vm: DeezerViewModel) {
    val context = LocalContext.current
    val nav = LocalNavigator.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.pollJobs() } }
    val focus = LocalFocusManager.current
    val toast = { message: String -> Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    val enqueue = { item: DownloadSearchResult -> vm.enqueue(item, toast) }
    val retryAction = { job: DownloadJob, all: List<DownloadJob> ->
        if (canRetry(job, all)) RetryAction(vm.retrying[job.id] == true) { vm.retry(job, toast) } else null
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
                item(key = "titulo-fila") { SectionTitle("Downloads", action = { QualityMenu() }) }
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
                        items(state.value, key = { it.id }) { job ->
                            JobRow(job, Modifier.animateItem(), retry = retryAction(job, state.value))
                        }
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
                    SectionTitle("Resultados", action = { QualityMenu() })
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
                            if (item.type == DownloadKind.Artist) {
                                // Artista abre a página dele: escolher os álbuns em vez de baixar tudo às cegas.
                                ResultRow(item, null, onOpen = { nav.open(DeezerArtistRoute(item.id, item.title)) }) {}
                            } else {
                                ResultRow(item, vm.sender.sent[item.key]) { enqueue(item) }
                            }
                        }
                    }
                }
            }
        }
    }

    DisabledDialog(vm.sender)
}

/**
 * Botão de tentar de novo para um job com erro, a não ser que o mesmo item já tenha sido pedido de
 * novo depois (aí o job mais novo é que vale).
 */

@Composable
internal fun DisabledDialog(sender: DownloadSender) {
    sender.disabledMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { sender.disabledMessage = null },
            icon = { Icon(Icons.Rounded.CloudOff, null) },
            title = { Text("Downloads desligados") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { sender.disabledMessage = null }) { Text("Entendi") } },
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
internal fun QualityMenu() {
    val quality = DownloadQuality.value
    val onChange = { q: Quality -> DownloadQuality.value = q }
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

internal fun kindIcon(kind: DownloadKind): ImageVector = when (kind) {
    DownloadKind.Track -> Icons.Rounded.MusicNote
    DownloadKind.Album -> Icons.Rounded.Album
    DownloadKind.Artist -> Icons.Rounded.Person
}

/**
 * Linha de um item do Deezer. Com [onOpen], a linha toda abre o item (artista) e mostra um chevron; sem,
 * mostra o botão de baixar. [inLibrary] acrescenta "Na biblioteca" ao subtítulo.
 */
@Composable
internal fun ResultRow(
    item: DownloadSearchResult,
    state: SendState?,
    inLibrary: Boolean = false,
    showKind: Boolean = true,
    onOpen: (() -> Unit)? = null,
    onDownload: () -> Unit,
) {
    val shape = if (item.type == DownloadKind.Artist) CircleShape else RoundedCornerShape(12.dp)
    ListItem(
        modifier = if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier,
        headlineContent = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val parts = listOfNotNull(
                // O servidor já começa o subtítulo de artista com "Artista · ".
                kindLabel(item.type).takeIf { showKind && !item.subtitle.startsWith(it) },
                item.subtitle.takeIf { it.isNotEmpty() },
                "Na biblioteca".takeIf { inLibrary },
            )
            Text(parts.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            if (onOpen != null) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Abrir ${item.title}")
            } else DownloadButton(state, item.title, onDownload)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** Botão de baixar que vira "enviando" e depois "na fila". */
@Composable
internal fun DownloadButton(state: SendState?, title: String, onDownload: () -> Unit) {
    AnimatedContent(
        state,
        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.6f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.6f)) },
        label = "baixar",
    ) { s ->
        when (s) {
            null -> FilledTonalIconButton(onClick = onDownload, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Download, "Baixar $title")
            }
            SendState.Sending -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                LoadingIndicator(Modifier.size(36.dp))
            }
            SendState.Sent -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DownloadDone, "Na fila", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** "flac" → FLAC; "320" → MP3 320 kbps; "opus" → Opus. */
fun bitrateLabel(bitrate: String): String = when {
    bitrate.equals("flac", ignoreCase = true) || bitrate == "9" -> "FLAC"
    bitrate.equals("opus", ignoreCase = true) -> "Opus"
    bitrate.all { it.isDigit() } -> "MP3 $bitrate kbps"
    else -> bitrate.uppercase()
}

/** Linha de status de um job, em português. */
fun statusLabel(job: DownloadJob): String = when (job.status) {
    DownloadStatus.Queued -> "Na fila"
    DownloadStatus.Downloading -> "Baixando ${job.progress.toInt().coerceIn(0, 100)}%"
    DownloadStatus.Transcoding -> "Convertendo para Opus"
    DownloadStatus.Completed -> when (job.completedTracks) {
        0 -> "Concluído"
        1 -> "Concluído · 1 música"
        else -> "Concluído · ${job.completedTracks} músicas"
    }
    DownloadStatus.CompletedWithErrors ->
        "Concluído com erros · ${job.completedTracks} ok, ${job.failedTracks} ${if (job.failedTracks == 1) "falhou" else "falharam"}"
    DownloadStatus.Failed -> "Falhou"
}

/** O que o botão de tentar de novo de uma linha da fila mostra e faz. */
class RetryAction(val sending: Boolean, val onClick: () -> Unit)

/**
 * Dá para tentar de novo um job que falhou (ou terminou com erros), a não ser que o mesmo item já
 * tenha sido pedido de novo depois: aí quem vale é o job mais novo.
 */
fun canRetry(job: DownloadJob, all: List<DownloadJob>): Boolean =
    (job.status == DownloadStatus.Failed || job.status == DownloadStatus.CompletedWithErrors) &&
        all.none { it.type == job.type && it.deezerId == job.deezerId && it.createdAt > job.createdAt }

@Composable
private fun JobRow(job: DownloadJob, modifier: Modifier = Modifier, retry: RetryAction? = null) {
    val scheme = MaterialTheme.colorScheme
    val (icon, container, content) = when (job.status) {
        DownloadStatus.Queued -> Triple(Icons.Rounded.Schedule, scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
        DownloadStatus.Downloading -> Triple(kindIcon(job.type), scheme.primaryContainer, scheme.onPrimaryContainer)
        DownloadStatus.Transcoding -> Triple(Icons.Rounded.Transform, scheme.primaryContainer, scheme.onPrimaryContainer)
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
                AnimatedVisibility(job.status == DownloadStatus.Downloading || job.status == DownloadStatus.Transcoding) {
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
        trailingContent = retry?.let { action ->
            {
                if (action.sending) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(36.dp)) }
                } else {
                    FilledTonalIconButton(onClick = action.onClick, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.Refresh, "Tentar de novo")
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
