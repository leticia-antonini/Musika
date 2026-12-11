package dev.musika.ui.admin

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.musika.AppContainer
import dev.musika.data.api.MetadataEdit
import dev.musika.data.api.MoveRequest
import dev.musika.data.api.PathRequest
import dev.musika.data.api.Track
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import kotlinx.coroutines.launch

/**
 * Editar uma faixa (só admin): tags (gravadas no arquivo quando o formato deixa, e travadas contra a
 * varredura), caminho do arquivo e apagar.
 */
@Composable
fun EditTrackSheet(app: AppContainer, track: Track, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(track.artistRefs.joinToString("; ") { it.name }) }
    var album by remember { mutableStateOf(track.albumTitle) }
    var albumArtist by remember { mutableStateOf(track.albumArtistName) }
    var year by remember { mutableStateOf(track.year?.toString().orEmpty()) }
    var trackNo by remember { mutableStateOf(track.trackNo?.toString().orEmpty()) }
    var discNo by remember { mutableStateOf(track.discNo?.toString().orEmpty()) }
    var genre by remember { mutableStateOf(track.genre.orEmpty()) }
    var path by remember { mutableStateOf(track.path) }
    var locked by remember { mutableStateOf(track.metadataLocked) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    fun close() = scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    fun run(block: suspend () -> String) {
        busy = true
        scope.launch {
            attempt { block() }
                .onSuccess {
                    app.libraryChanged()
                    toast(it)
                    close()
                }
                .onFailure { toast(it.userMessage()) }
            busy = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Editar informações", style = MaterialTheme.typography.titleLarge)
            if (locked) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "Editada à mão: a varredura não muda as tags.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            attempt { app.api.unlockTrack(track.id) }
                                .onSuccess {
                                    locked = false
                                    app.libraryChanged()
                                    toast("Destravada: a próxima varredura lê as tags do arquivo.")
                                }
                                .onFailure { toast(it.userMessage()) }
                            busy = false
                        }
                    }) { Text("Destravar") }
                }
            }
            Field("Título", title) { title = it }
            Field("Artistas (separe com ;)", artist) { artist = it }
            Field("Álbum", album) { album = it }
            Field("Artista do álbum", albumArtist) { albumArtist = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Ano", year, Modifier.weight(1f), number = true) { year = it }
                Field("Faixa", trackNo, Modifier.weight(1f), number = true) { trackNo = it }
                Field("Disco", discNo, Modifier.weight(1f), number = true) { discNo = it }
            }
            Field("Gênero", genre) { genre = it }
            Button(
                enabled = !busy && title.isNotBlank() && artist.isNotBlank() && album.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    run {
                        val r = app.api.editTrack(
                            track.id,
                            MetadataEdit(
                                title = title.trim(),
                                artist = artist.trim(),
                                album = album.trim(),
                                albumArtist = albumArtist.trim().ifEmpty { null },
                                year = year.toIntOrNull(),
                                trackNo = trackNo.toIntOrNull(),
                                discNo = discNo.toIntOrNull(),
                                genre = genre.trim().ifEmpty { null },
                            ),
                        )
                        if (r.writtenToFile) "Salvo no arquivo." else "Salvo no Musika (este formato não aceita gravar as tags no arquivo)."
                    }
                },
            ) { Text("Salvar") }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Arquivo", style = MaterialTheme.typography.titleMedium)
            Field("Caminho na biblioteca", path) { path = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy && path.isNotBlank() && path.trim() != track.path,
                    modifier = Modifier.weight(1f),
                    onClick = { run { "Movido para ${app.api.move(MoveRequest(track.path, path.trim())).path}." } },
                ) { Text("Mover / renomear") }
                OutlinedButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = { confirmDelete = true }) {
                    Icon(Icons.Rounded.Delete, null)
                    Text("Apagar", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text("Apagar \"${track.title}\"?") },
            text = { Text("O arquivo é apagado do servidor e a música sai das playlists e favoritas. Não dá para desfazer.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    run {
                        app.api.delete(PathRequest(track.path))
                        "Música apagada."
                    }
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier, number: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        { onChange(if (number) it.filter(Char::isDigit).take(4) else it) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = if (modifier == Modifier) Modifier.fillMaxWidth() else modifier,
    )
}
