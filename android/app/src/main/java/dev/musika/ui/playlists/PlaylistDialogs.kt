package dev.musika.ui.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.AppContainer
import dev.musika.data.api.Playlist
import dev.musika.data.api.Track
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.common.plural
import dev.musika.ui.components.Cover
import dev.musika.ui.components.ErrorState
import kotlinx.coroutines.launch

/** Pede um nome (criar ou renomear). O botão só habilita com texto. */
@Composable
fun PlaylistNameDialog(
    title: String,
    confirm: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: suspend (String) -> Result<*>,
) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val valid = text.text.isNotBlank() && text.text.trim().length <= 200
    fun submit() {
        if (!valid || busy) return
        busy = true
        scope.launch {
            onConfirm(text.text.trim()).onFailure { error = it.userMessage() }.onSuccess { onDismiss() }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text,
                { text = it; error = null },
                label = { Text("Nome") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = valid && !busy, shapes = ButtonDefaults.shapes()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancelar") } },
    )
}

/**
 * Escolher a playlist que recebe [tracks], ou criar uma nova já com elas.
 * [onDone] recebe a mensagem para o aviso ("Adicionada a …").
 */
@Composable
fun AddToPlaylistSheet(app: AppContainer, tracks: List<Track>, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    val state by produceState<Load<List<Playlist>>>(Load.Loading, reload) {
        value = attempt { app.api.playlists() }.fold({ Load.Ready(it) }, { Load.Error(it.userMessage()) })
    }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val what = if (tracks.size == 1) tracks[0].title else plural(tracks.size, "música", "músicas")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Adicionar à playlist",
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Text(
            what,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                SheetRow("Nova playlist", null, icon = Icons.Rounded.Add, highlighted = true, enabled = !busy) { creating = true }
            }
            when (val s = state) {
                Load.Loading -> item {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
                is Load.Error -> item { Box(Modifier.height(240.dp)) { ErrorState(s.message, { reload++ }) } }
                is Load.Ready -> items(s.value, key = { it.id }) { p ->
                    SheetRow(p.name, plural(p.trackCount, "música", "músicas"), p.coverId, enabled = !busy) {
                        busy = true
                        scope.launch {
                            attempt { app.playlists.append(p.id, tracks.map { it.id }) }
                                .onSuccess { onDone("Adicionada a ${p.name}"); onDismiss() }
                                .onFailure { onDone(it.userMessage()) }
                            busy = false
                        }
                    }
                }
            }
        }
    }
    if (creating) {
        PlaylistNameDialog("Nova playlist", "Criar", onDismiss = { creating = false }) { name ->
            attempt { app.playlists.create(name, tracks.map { it.id }) }.onSuccess {
                onDone("Criada: $name")
                onDismiss()
            }
        }
    }
}

@Composable
private fun SheetRow(
    name: String,
    subtitle: String?,
    coverId: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (highlighted) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        } else {
            Cover(coverId, Modifier.size(52.dp), RoundedCornerShape(16.dp), placeholder = icon)
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
