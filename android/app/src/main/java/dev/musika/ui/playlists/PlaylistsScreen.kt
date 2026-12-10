package dev.musika.ui.playlists

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import dev.musika.data.api.Track
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.valueOrNull
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.AppContainer
import dev.musika.data.api.Playlist
import dev.musika.data.api.PlaylistDetail
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.common.formatLongDuration
import dev.musika.ui.common.plural
import dev.musika.ui.components.Cover
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.TrackActions
import dev.musika.ui.components.TrackRow
import dev.musika.ui.nav.FavoritesRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.nav.PlaylistRoute

class PlaylistsViewModel(private val app: AppContainer) : LoadViewModel<List<Playlist>>() {
    init {
        start()
        // Recarrega quando uma playlist é criada, editada ou apagada em qualquer lugar do app.
        viewModelScope.launch { app.playlists.version.drop(1).collect { refresh() } }
    }

    override suspend fun load() = app.api.playlists()
}

@Composable
fun PlaylistsScreen(vm: PlaylistsViewModel, app: AppContainer) {
    val nav = LocalNavigator.current
    var creating by rememberSaveable { mutableStateOf(false) }
    ListPage(
        "Playlists",
        showBack = false,
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
        actions = {
            FilledTonalIconButton(onClick = { creating = true }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Add, "Nova playlist")
            }
        },
    ) {
        item {
            PlaylistRow("Favoritas", "Músicas com coração", null, Icons.Rounded.Favorite) { nav.open(FavoritesRoute) }
        }
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> if (s.value.isEmpty()) {
                item {
                    Box(Modifier.fillParentMaxHeight(0.6f)) {
                        MessageState(
                            Icons.AutoMirrored.Rounded.PlaylistPlay,
                            "Nenhuma playlist",
                            message = "Crie uma no + acima ou pelo menu de qualquer música.",
                        )
                    }
                }
            } else {
                items(s.value, key = { it.id }) { p ->
                    PlaylistRow(p.name, "${plural(p.trackCount, "música", "músicas")} · ${formatLongDuration(p.duration)}", p.coverId) {
                        nav.open(PlaylistRoute(p.id))
                    }
                }
            }
        }
    }
    if (creating) {
        PlaylistNameDialog("Nova playlist", "Criar", onDismiss = { creating = false }) { name ->
            attempt { app.playlists.create(name) }.onSuccess { nav.open(PlaylistRoute(it.id)) }
        }
    }
}

@Composable
private fun PlaylistRow(
    name: String,
    subtitle: String,
    coverId: String?,
    icon: ImageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverId, Modifier.size(64.dp), RoundedCornerShape(18.dp), placeholder = icon)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

class PlaylistViewModel(private val app: AppContainer, val id: Long) : LoadViewModel<PlaylistDetail>() {
    /** Cópia da lista no modo de edição (null fora dele). As chaves sobrevivem ao arrastar. */
    var editing by mutableStateOf<List<EditEntry>?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var deleted by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    init {
        start()
        viewModelScope.launch { app.playlists.version.drop(1).collect { if (!deleted && editing == null) refresh() } }
    }

    override suspend fun load() = app.api.playlist(id)

    fun startEditing() {
        val tracks = state.valueOrNull?.tracks ?: return
        editing = tracks.mapIndexed { i, t -> EditEntry(i, t) }
    }

    fun cancelEditing() {
        editing = null
    }

    fun move(from: Int, to: Int) {
        editing = editing?.toMutableList()?.apply { add(to, removeAt(from)) }
    }

    fun removeAt(index: Int) {
        editing = editing?.toMutableList()?.apply { removeAt(index) }
    }

    fun save() {
        val entries = editing ?: return
        saving = true
        viewModelScope.launch {
            attempt { app.playlists.setTracks(id, entries.map { it.track.id }) }
                .onSuccess {
                    update { _ -> it }
                    editing = null
                }
                .onFailure { message = it.userMessage() }
            saving = false
        }
    }

    suspend fun rename(name: String) = attempt { app.playlists.rename(id, name) }.onSuccess { renamed -> update { renamed } }

    fun delete() {
        viewModelScope.launch {
            attempt { app.playlists.delete(id) }
                .onSuccess { deleted = true }
                .onFailure { message = it.userMessage() }
        }
    }
}

data class EditEntry(val key: Int, val track: Track)

@Composable
fun PlaylistScreen(vm: PlaylistViewModel, favorites: Set<Long>, playingId: Long?, actions: TrackActions) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val p = vm.state.valueOrNull
    val editing = vm.editing
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm.deleted) { if (vm.deleted) nav.back() }
    LaunchedEffect(vm.message) {
        vm.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        vm.message = null
    }
    BackHandler(enabled = editing != null, onBack = vm::cancelEditing)

    val list = rememberLazyListState()
    // Itens antes das faixas no modo de edição: a dica no topo.
    val headerCount = 1
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        vm.move(from.index - headerCount, to.index - headerCount)
    }

    ListPage(
        if (editing != null) "Editando" else p?.name ?: "Playlist",
        subtitle = when {
            editing != null -> p?.name
            p != null -> "${plural(p.trackCount, "música", "músicas")} · ${formatLongDuration(p.duration)}"
            else -> null
        },
        refreshing = vm.refreshing,
        onRefresh = if (editing == null) vm::refresh else null,
        listState = list,
        actions = {
            if (editing != null) {
                TextButton(onClick = vm::cancelEditing, enabled = !vm.saving) { Text("Cancelar") }
                Button(onClick = vm::save, enabled = !vm.saving, shapes = ButtonDefaults.shapes()) { Text("Salvar") }
            } else if (p != null) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mais opções") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Renomear") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menu = false; renaming = true },
                        )
                        if (p.tracks.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("Baixar playlist") },
                                leadingIcon = { Icon(Icons.Rounded.Download, null) },
                                onClick = { menu = false; actions.download(p.tracks) },
                            )
                            DropdownMenuItem(
                                text = { Text("Editar músicas") },
                                leadingIcon = { Icon(Icons.Rounded.SwapVert, null) },
                                onClick = { menu = false; vm.startEditing() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Apagar playlist") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { menu = false; confirmDelete = true },
                        )
                    }
                }
            }
        },
    ) {
        if (editing != null) {
            item(key = "dica") {
                Text(
                    "Arraste pela alça para mudar a ordem. As mudanças só valem ao salvar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            itemsIndexed(editing, key = { _, e -> e.key }) { i, e ->
                ReorderableItem(reorder, key = e.key) { dragging ->
                    EditRow(e.track, dragging, onRemove = { vm.removeAt(i) }, handle = Modifier.draggableHandle())
                }
            }
            return@ListPage
        }
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> {
                val tracks = s.value.tracks
                if (tracks.isEmpty()) {
                    item {
                        Box(Modifier.fillParentMaxHeight(0.6f)) {
                            MessageState(
                                Icons.AutoMirrored.Rounded.PlaylistAdd,
                                "Playlist vazia",
                                message = "Adicione músicas pelo menu ⋮ de qualquer faixa.",
                            )
                        }
                    }
                } else {
                    item { PlayButtons(tracks) }
                    itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                        TrackRow(t, { actions.play(tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
                    }
                }
            }
        }
    }

    if (renaming && p != null) {
        PlaylistNameDialog("Renomear playlist", "Salvar", initial = p.name, onDismiss = { renaming = false }) { vm.rename(it) }
    }
    if (confirmDelete && p != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text("Apagar \"${p.name}\"?") },
            text = { Text("A playlist some para sempre. As músicas continuam na biblioteca.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete() }) {
                    Text("Apagar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun EditRow(track: Track, dragging: Boolean, onRemove: () -> Unit, handle: Modifier) {
    Surface(
        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface,
        shadowElevation = if (dragging) 8.dp else 0.dp,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.RemoveCircleOutline, "Tirar da playlist", tint = MaterialTheme.colorScheme.error)
            }
            Cover(track.coverId, Modifier.size(44.dp), RoundedCornerShape(12.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artistName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            IconButton(onClick = {}, modifier = handle) { Icon(Icons.Rounded.DragHandle, "Arrastar para mover") }
        }
    }
}
