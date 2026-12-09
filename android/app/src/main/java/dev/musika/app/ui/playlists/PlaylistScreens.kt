package dev.musika.app.ui.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.PlaylistDetail
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverImage
import dev.musika.app.ui.components.CoverTransition
import dev.musika.app.ui.components.EmptyState
import dev.musika.app.ui.components.FastScrollbar
import dev.musika.app.ui.components.HeaderAction
import dev.musika.app.ui.components.ScreenHeader
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.Loadable
import dev.musika.app.ui.components.MenuItem
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.stableKeys
import dev.musika.app.ui.components.rememberTrackListState
import dev.musika.app.ui.components.formatDuration
import dev.musika.app.ui.components.rememberLoadable
import dev.musika.app.ui.components.sharedCover
import dev.musika.app.ui.detail.BackTopBar
import dev.musika.app.ui.detail.CollectionHeaderPlaceholder
import dev.musika.app.ui.detail.CollectionHeader
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(onPlaylist: (Long, CoverTransition?) -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val playlists = rememberLoadable { actions.repository.playlists() }
    var creating by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Playlists") {
            HeaderAction(Icons.Default.Add, "Nova playlist") { creating = true }
        }
        LoadableContent(playlists) { list ->
            if (list.isEmpty()) return@LoadableContent EmptyState("Nenhuma playlist. Toque em + para criar.")
            LazyColumn(contentPadding = contentPadding) {
                items(list, key = { it.id }, contentType = { "playlist" }) { p ->
                    val cover = CoverTransition("playlist-${p.id}@playlists", p.coverId)
                    ListItem(
                        supportingContent = { Text("${p.trackCount} músicas · ${formatDuration(p.duration)}") },
                        leadingContent = {
                            CoverImage(p.coverId, 64.dp, Modifier.sharedCover(cover.key), corner = 18.dp)
                        },
                        modifier = Modifier.animateItem().clickable { onPlaylist(p.id, cover) },
                    ) { Text(p.name) }
                }
            }
        }
    }

    if (creating) {
        NameDialog(
            title = "Nova playlist",
            initial = "",
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                scope.launch {
                    runCatching { actions.repository.createPlaylist(name) }
                        .onSuccess { onPlaylist(it.id, null) }
                        .onFailure { actions.showMessage("Não foi possível criar a playlist.") }
                }
            },
        )
    }
}

@Composable
fun PlaylistScreen(id: Long, cover: CoverTransition?, onBack: () -> Unit, contentPadding: PaddingValues) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val loaded = rememberLoadable(id) { actions.repository.playlist(id) }
    val trackList = rememberTrackListState()
    // Cópia local para refletir edições sem recarregar a tela.
    var edited by remember(id) { mutableStateOf<PlaylistDetail?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun save(block: suspend () -> PlaylistDetail) {
        scope.launch {
            runCatching { block() }
                .onSuccess { edited = it }
                .onFailure { actions.showMessage("Não foi possível salvar a playlist.") }
        }
    }

    Column(Modifier.fillMaxSize()) {
        BackTopBar("", onBack) {
            IconButton(onClick = { renaming = true }) { Icon(Icons.Default.Edit, contentDescription = "Renomear") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Apagar") }
        }
        if (cover != null && loaded.state is Loadable.Loading) {
            CollectionHeaderPlaceholder(cover)
            return@Column
        }
        LoadableContent(loaded) { initial ->
            val p = edited ?: initial
            val ids = remember(p) { p.tracks.map { it.id } }
            // Chaves estáveis: mover ou remover uma faixa anima a lista para a ordem nova.
            val keys = remember(p) { stableKeys(p.tracks) { it.id } }
            val listState = rememberLazyListState()
            Box(Modifier.fillMaxSize()) {
                LazyColumn(state = listState, contentPadding = contentPadding) {
                    item(key = "header") {
                        CollectionHeader(
                            p.name,
                            "${p.trackCount} músicas · ${formatDuration(p.duration)}",
                            p.coverId ?: cover?.coverId,
                            p.tracks,
                            sharedKey = cover?.key,
                        )
                    }
                    if (p.tracks.isEmpty()) {
                        item(key = "empty") { EmptyState("Adicione músicas pelo menu ⋮ de qualquer faixa.") }
                    }
                    itemsIndexed(p.tracks, key = { i, _ -> keys[i] }, contentType = { _, _ -> "track" }) { i, track ->
                        TrackRow(
                            track,
                            trackList,
                            onClick = { actions.player.play(p.tracks, i) },
                            modifier = Modifier.animateItem(),
                            extraMenu = { dismiss ->
                                if (i > 0) {
                                    MenuItem("Mover para cima", Icons.Default.ArrowUpward) {
                                        dismiss()
                                        save { actions.repository.setPlaylistTracks(p.id, ids.move(i, i - 1)) }
                                    }
                                }
                                if (i < ids.lastIndex) {
                                    MenuItem("Mover para baixo", Icons.Default.ArrowDownward) {
                                        dismiss()
                                        save { actions.repository.setPlaylistTracks(p.id, ids.move(i, i + 1)) }
                                    }
                                }
                                MenuItem("Remover da playlist", Icons.Default.RemoveCircleOutline) {
                                    dismiss()
                                    save { actions.repository.setPlaylistTracks(p.id, ids.filterIndexed { j, _ -> j != i }) }
                                }
                            },
                        )
                    }
                }
                FastScrollbar(listState, contentPadding)
            }

            if (renaming) {
                NameDialog("Renomear playlist", p.name, onDismiss = { renaming = false }) { name ->
                    renaming = false
                    save { actions.repository.renamePlaylist(p.id, name) }
                }
            }
            if (confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Apagar \"${p.name}\"?") },
                    text = { Text("As músicas continuam na biblioteca.") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmDelete = false
                            scope.launch {
                                runCatching { actions.repository.deletePlaylist(p.id) }
                                    .onSuccess { onBack() }
                                    .onFailure { actions.showMessage("Não foi possível apagar a playlist.") }
                            }
                        }) { Text("Apagar") }
                    },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
                )
            }
        }
    }
}

private fun <T> List<T>.move(from: Int, to: Int): List<T> =
    toMutableList().apply { add(to, removeAt(from)) }

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nome") })
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Seletor de playlist usado pelo "Adicionar à playlist" de qualquer tela. */
@Composable
fun AddToPlaylistDialog(trackIds: List<Long>, onDismiss: () -> Unit) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val playlists = rememberLoadable { actions.repository.playlists() }
    var creating by remember { mutableStateOf(false) }

    fun done(name: String) {
        onDismiss()
        actions.showMessage("Adicionado a \"$name\".")
    }

    if (creating) {
        NameDialog("Nova playlist", "", onDismiss = onDismiss) { name ->
            scope.launch {
                runCatching { actions.repository.createPlaylist(name, trackIds) }
                    .onSuccess { done(name) }
                    .onFailure { actions.showMessage("Não foi possível criar a playlist.") }
            }
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adicionar à playlist") },
        text = {
            LoadableContent(playlists) { list ->
                LazyColumn {
                    item {
                        ListItem(
                            leadingContent = { Icon(Icons.Default.Add, null) },
                            modifier = Modifier.clickable { creating = true },
                        ) { Text("Nova playlist…") }
                    }
                    items(list, key = { it.id }, contentType = { "playlist" }) { p ->
                        ListItem(
                            supportingContent = { Text("${p.trackCount} músicas") },
                            modifier = Modifier.clickable {
                                scope.launch {
                                    runCatching { actions.repository.addToPlaylist(p.id, trackIds) }
                                        .onSuccess { done(p.name) }
                                        .onFailure { actions.showMessage("Não foi possível adicionar.") }
                                }
                            },
                        ) { Text(p.name) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
