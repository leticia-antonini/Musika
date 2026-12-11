package dev.musika.ui.folder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.AppContainer
import dev.musika.data.api.FolderListing
import dev.musika.data.api.FolderRef
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import androidx.compose.material.icons.rounded.Lyrics
import dev.musika.data.api.LyricsJob
import dev.musika.data.api.TranscodeJob
import dev.musika.ui.common.lyricsProgress
import dev.musika.ui.common.lyricsSummary
import dev.musika.ui.common.searchLyrics
import dev.musika.data.api.TranscodeRequest
import dev.musika.data.api.TranscodeStatus
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.plural
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.OutlinedTextField
import dev.musika.data.api.CreateFolderRequest
import dev.musika.data.api.MoveRequest
import dev.musika.data.api.PathRequest
import dev.musika.data.api.uploadParts
import dev.musika.ui.nav.FolderRoute
import dev.musika.ui.nav.LocalNavigator
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.launch

class FolderViewModel(private val app: AppContainer, val path: String) : LoadViewModel<FolderListing>() {
    /** Converter para Opus reescreve arquivos da biblioteca compartilhada: só admin. */
    val canConvert = app.session.user?.isAdmin == true

    /** Conversão desta pasta em andamento (acompanhada enquanto a tela existe). */
    var converting by mutableStateOf<TranscodeJob?>(null)
        private set

    /** Busca de letras desta pasta em andamento. */
    var searchingLyrics by mutableStateOf<LyricsJob?>(null)
        private set

    /** Envio de arquivos em andamento (quantos). */
    var uploading by mutableStateOf<Int?>(null)
        private set

    init {
        start()
        // Edição feita por um admin em outra tela (metadados, mover, apagar): recarrega.
        viewModelScope.launch { app.libraryVersion.drop(1).collect { refresh() } }
    }

    override suspend fun load() = app.api.folder(path)

    private fun admin(onMessage: (String) -> Unit, block: suspend () -> String?) {
        viewModelScope.launch {
            attempt { block() }
                .onSuccess { msg ->
                    app.libraryChanged()
                    msg?.let(onMessage)
                }
                .onFailure { onMessage(it.userMessage()) }
        }
    }

    fun createFolder(name: String, onMessage: (String) -> Unit) = admin(onMessage) {
        app.api.createFolder(CreateFolderRequest(path, name))
        "Pasta \"$name\" criada."
    }

    /** Renomeia esta pasta; [onMoved] recebe o caminho novo. */
    fun rename(name: String, onMessage: (String) -> Unit, onMoved: (String) -> Unit) = admin(onMessage) {
        val parent = path.substringBeforeLast('/', "")
        val moved = app.api.move(MoveRequest(path, if (parent.isEmpty()) name else "$parent/$name")).path
        onMoved(moved)
        null
    }

    fun deleteFolder(onMessage: (String) -> Unit, onDeleted: () -> Unit) = admin(onMessage) {
        app.api.delete(PathRequest(path))
        onDeleted()
        "Pasta apagada."
    }

    fun upload(resolver: ContentResolver, uris: List<Uri>, onMessage: (String) -> Unit) {
        if (uris.isEmpty() || uploading != null) return
        uploading = uris.size
        admin(onMessage) {
            try {
                val r = app.api.upload(path.toRequestBody(), uploadParts(resolver, uris))
                buildString {
                    append(plural(r.saved, "arquivo enviado", "arquivos enviados"))
                    if (r.rejected.isNotEmpty()) append("; recusados (formato): ${r.rejected.joinToString()}")
                    if (r.errors.isNotEmpty()) append("; ${r.errors.size} não deram para ler")
                    append('.')
                }
            } finally {
                uploading = null
            }
        }
    }

    fun convertToOpus(onMessage: (String) -> Unit) {
        if (converting != null) return
        viewModelScope.launch {
            val started = attempt { app.api.transcode(TranscodeRequest(path)) }
                .getOrElse { onMessage(it.userMessage()); return@launch }
            converting = started
            var job = started
            while (job.status == TranscodeStatus.Queued || job.status == TranscodeStatus.Running) {
                delay(2_000)
                attempt { app.api.transcodes() }.getOrNull()?.find { it.id == started.id }?.let {
                    job = it
                    converting = it
                }
            }
            converting = null
            onMessage(transcodeSummary(job))
            refresh()
        }
    }


    fun searchLyrics(onMessage: (String) -> Unit) {
        if (searchingLyrics != null) return
        viewModelScope.launch {
            val result = searchLyrics(app.api, path) { searchingLyrics = it }
            searchingLyrics = null
            onMessage(result.fold(::lyricsSummary) { it.userMessage() })
        }
    }
}

/** Resumo de uma conversão terminada, para o aviso. */
fun transcodeSummary(job: TranscodeJob): String = when {
    job.total == 0 -> "Nada para converter: tudo já está em Opus."
    job.status == TranscodeStatus.Completed -> "${plural(job.done, "música convertida", "músicas convertidas")} para Opus."
    job.status == TranscodeStatus.CompletedWithErrors -> "${job.done} convertidas, ${job.failed} com erro. ${job.error.orEmpty()}".trim()
    else -> job.error ?: "A conversão para Opus falhou."
}

@Composable
fun FolderScreen(vm: FolderViewModel, open: (String) -> Unit, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    val name = vm.path.substringAfterLast('/').ifEmpty { "Pastas" }
    val parent = vm.path.substringBeforeLast('/', "").takeIf { vm.path.contains('/') }
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<FolderDialog?>(null) }
    val nav = LocalNavigator.current
    val toast = { msg: String -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.upload(context.contentResolver, uris, toast)
    }
    ListPage(
        name,
        subtitle = parent,
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
        actions = {
            if (vm.canConvert) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mais opções") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Enviar músicas") },
                            leadingIcon = { Icon(Icons.Rounded.UploadFile, null) },
                            enabled = vm.uploading == null,
                            onClick = { menu = false; picker.launch(arrayOf("audio/*", "text/*", "application/octet-stream")) },
                        )
                        DropdownMenuItem(
                            text = { Text("Nova pasta") },
                            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                            onClick = { menu = false; dialog = FolderDialog.Create },
                        )
                        if (vm.path.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("Renomear pasta") },
                                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                                onClick = { menu = false; dialog = FolderDialog.Rename },
                            )
                            DropdownMenuItem(
                                text = { Text("Apagar pasta") },
                                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                onClick = { menu = false; dialog = FolderDialog.Delete },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Converter para Opus") },
                            leadingIcon = { Icon(Icons.Rounded.Transform, null) },
                            enabled = vm.converting == null,
                            onClick = { menu = false; confirm = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Buscar letras") },
                            leadingIcon = { Icon(Icons.Rounded.Lyrics, null) },
                            enabled = vm.searchingLyrics == null,
                            onClick = {
                                menu = false
                                vm.searchLyrics { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                            },
                        )
                    }
                }
            }
        },
    ) {
        vm.uploading?.let { n ->
            item(key = "enviando") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Enviando ${plural(n, "arquivo", "arquivos")}…", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
        vm.converting?.let { job -> item(key = "convertendo") { ConvertingRow(job) } }
        vm.searchingLyrics?.let { job -> item(key = "letras") { LyricsSearchRow(job) } }
        folderItems(vm.state, vm::retry, open, favorites, playingId, actions)
    }
    when (dialog) {
        null -> Unit
        FolderDialog.Create -> NameDialog("Nova pasta", "", "Criar", onDismiss = { dialog = null }) {
            dialog = null
            vm.createFolder(it, toast)
        }
        FolderDialog.Rename -> NameDialog("Renomear pasta", name, "Renomear", onDismiss = { dialog = null }) { newName ->
            dialog = null
            vm.rename(newName, toast) { moved ->
                nav.back()
                nav.open(FolderRoute(moved))
            }
        }
        FolderDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text("Apagar \"$name\"?") },
            text = { Text("A pasta e tudo dentro dela são apagados do servidor; as músicas saem das playlists e favoritas. Não dá para desfazer.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    vm.deleteFolder(toast) { nav.back() }
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancelar") } },
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.Rounded.Transform, null) },
            title = { Text("Converter para Opus?") },
            text = {
                Text(
                    "Todas as músicas de \"$name\" e das subpastas serão convertidas no servidor. Os arquivos originais " +
                        "são apagados; playlists, favoritos e letras continuam valendo.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    vm.convertToOpus { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                }) { Text("Converter") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

private enum class FolderDialog { Create, Rename, Delete }

@Composable
private fun NameDialog(title: String, initial: String, action: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value, { value = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            TextButton(enabled = value.isNotBlank() && value.trim() != initial, onClick = { onConfirm(value.trim()) }) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun ConvertingRow(job: TranscodeJob) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(
            if (job.total == 0) "Preparando a conversão para Opus…" else "Convertendo para Opus · ${job.done + job.failed} de ${job.total}",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(8.dp))
        if (job.total == 0) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LinearWavyProgressIndicator(
                progress = { (job.done + job.failed).toFloat() / job.total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        job.current?.let {
            Text(
                it.substringAfterLast('/'),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun LyricsSearchRow(job: LyricsJob) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(lyricsProgress(job), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        if (job.total == 0) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LinearWavyProgressIndicator(progress = { job.done.toFloat() / job.total }, modifier = Modifier.fillMaxWidth())
        }
        job.current?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Conteúdo de uma pasta (também usado na aba Pastas da biblioteca). */
fun LazyListScope.folderItems(
    state: Load<FolderListing>,
    retry: () -> Unit,
    open: (String) -> Unit,
    favorites: Set<Long>,
    playingId: Long?,
    actions: TrackActions,
) {
    when (state) {
        Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
        is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(state.message, retry) } }
        is Load.Ready -> {
            val listing = state.value
            if (listing.tracks.isNotEmpty()) item { PlayButtons(listing.tracks) }
            items(listing.folders, key = { "d:" + it.path }) { FolderRow(it) { open(it.path) } }
            itemsIndexed(listing.tracks, key = { _, t -> "t:" + t.id }) { i, t ->
                TrackRow(t, { actions.play(listing.tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
            }
        }
    }
}

@Composable
private fun FolderRow(folder: FolderRef, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(56.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.onTertiaryContainer) }
        }
        Spacer(Modifier.width(16.dp))
        Text(folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
