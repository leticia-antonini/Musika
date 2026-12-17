package dev.musika.ui.stats

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import dev.musika.ui.components.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.LastfmAccount
import dev.musika.data.api.LastfmJob
import dev.musika.data.api.LastfmUsername
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class LastfmViewModel(private val app: AppContainer) : LoadViewModel<LastfmAccount>() {
    var busy by mutableStateOf(false)
        private set
    /** Erro da última ação. */
    var message by mutableStateOf<String?>(null)

    /** Aviso de uma ação que deu certo (ex.: quantas escutas saíram). */
    var notice by mutableStateOf<String?>(null)

    init {
        start()
    }

    override suspend fun load() = app.api.lastfm()

    private fun act(block: suspend () -> LastfmAccount?) {
        busy = true
        message = null
        notice = null
        viewModelScope.launch {
            attempt { block() }
                .onSuccess { account -> account?.let { state = Load.Ready(it) } }
                .onFailure { message = it.userMessage() }
            busy = false
        }
    }

    fun save(username: String) = act { app.api.setLastfmUser(LastfmUsername(username.trim())) }

    fun import() = act { app.api.importLastfm() }

    /** Envia o arquivo exportado direto do seletor, sem carregar tudo na memória. */
    fun importFile(resolver: ContentResolver, uri: Uri) = act {
        val body = object : RequestBody() {
            override fun contentType() = "application/json".toMediaType()

            override fun writeTo(sink: BufferedSink) {
                val input = resolver.openInputStream(uri) ?: throw IOException("Não deu para abrir o arquivo.")
                input.source().use { sink.writeAll(it) }
            }
        }
        withContext(Dispatchers.IO) { app.api.importLastfmFile(body) }
    }

    fun forget() = act {
        app.api.forgetLastfm()
        app.api.lastfm()
    }

    fun removeImported() = act {
        val removed = app.api.deleteImportedPlays().removed
        notice = "${formatCount(removed)} escutas importadas removidas."
        app.api.lastfm()
    }

    /** Acompanha a importação enquanto ela roda (a tela fica aberta). */
    suspend fun poll() {
        while (true) {
            delay(2_000)
            attempt { app.api.lastfm() }.onSuccess { state = Load.Ready(it) }
            if ((state as? Load.Ready)?.value?.job?.active != true) break
        }
    }
}

private val dateTime = DateTimeFormatter.ofPattern("d 'de' MMM 'de' yyyy, HH:mm", PtBr)

private fun formatAt(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateTime)

@Composable
fun LastfmScreen(vm: LastfmViewModel) {
    val account = (vm.state as? Load.Ready)?.value
    val active = account?.job?.active == true
    LaunchedEffect(active) { if (active) vm.poll() }
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    val resolver = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(resolver, uri)
    }
    ListPage("Last.fm", subtitle = "Importar o seu histórico") {
        when (val s = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.7f)) { ErrorState(s.message, vm::retry) } }
            is Load.Ready -> {
                val a = s.value
                val idle = !vm.busy && !active
                item {
                    Text(
                        "As escutas do seu Last.fm entram nas suas estatísticas e no histórico. Só a sua conta vê. " +
                            "Importar de novo não duplica nada.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                item { FileSection(enabled = idle, onPick = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) }
                vm.message?.let { msg ->
                    item {
                        Text(
                            msg,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }
                vm.notice?.let { msg ->
                    item {
                        Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                }
                a.job?.let { job -> item { JobCard(job) } }
                // Pela API só quando o servidor tem uma API key (o Last.fm cobra o Pro por ela).
                if (a.available) {
                    item { SectionTitle("Pela API do Last.fm") }
                    item {
                        Text(
                            "Lê direto do seu perfil (precisa ser público). \"Atualizar\" traz só o que for novo.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        )
                    }
                    item { UsernameField(a.username, enabled = idle, onSave = vm::save) }
                    if (a.username != null) {
                        item {
                            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = idle, onClick = vm::import) {
                                    Icon(Icons.Rounded.CloudSync, null)
                                    Text(if (a.importedAt == null) "Importar tudo" else "Atualizar", Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                        a.importedAt?.let { at ->
                            item {
                                Text(
                                    "Última importação: ${formatAt(at)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
                item {
                    ListItem(
                        headlineContent = { Text("Remover escutas importadas") },
                        supportingContent = { Text("Apaga do Musika tudo o que veio do Last.fm (o Last.fm não muda)") },
                        leadingContent = { Icon(Icons.Rounded.DeleteSweep, null) },
                        modifier = Modifier.padding(top = 16.dp).clickable(enabled = !vm.busy && !active) { confirmRemove = true },
                    )
                }
                if (a.username != null) {
                    item {
                        ListItem(
                            headlineContent = { Text("Desconectar ${a.username}") },
                            supportingContent = { Text("As escutas já importadas ficam") },
                            leadingContent = { Icon(Icons.Rounded.LinkOff, null) },
                            modifier = Modifier.clickable(enabled = !vm.busy && !active) { confirmForget = true },
                        )
                    }
                }
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remover escutas importadas?") },
            text = { Text("Todas as escutas que vieram do Last.fm saem do histórico e das estatísticas. Dá para importar de novo depois.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    vm.removeImported()
                }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancelar") } },
        )
    }
    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Desconectar do Last.fm?") },
            text = { Text("O Musika esquece o seu usuário do Last.fm. As escutas já importadas continuam.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    vm.forget()
                }) { Text("Desconectar") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun UsernameField(current: String?, enabled: Boolean, onSave: (String) -> Unit) {
    var text by remember(current) { mutableStateOf(current.orEmpty()) }
    val changed = text.isNotBlank() && text.trim() != current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Usuário do Last.fm") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { if (changed) onSave(text) }),
            modifier = Modifier.weight(1f),
        )
        TextButton(enabled = enabled && changed, onClick = { onSave(text) }, modifier = Modifier.padding(top = 8.dp)) {
            Text(if (current == null) "Salvar" else "Trocar")
        }
    }
}

@Composable
private fun JobCard(job: LastfmJob) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (job.status == "failed") MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = when (job.status) {
                "queued" -> "Na fila…"
                "running" -> if (job.source == "file") "Importando do arquivo…" else "Importando de ${job.username}…"
                "completed" -> "Importação concluída"
                else -> "A importação falhou"
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (job.active) {
                val progress = if (job.total > 0) job.done.toFloat() / job.total else 0f
                LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text("${formatCount(job.done)} de ${formatCount(job.total)} scrobbles", style = MaterialTheme.typography.bodyMedium)
            } else if (job.status == "completed") {
                Text(
                    "${formatCount(job.imported)} novas, ${formatCount(job.matched)} delas na biblioteca" +
                        if (job.skipped > 0) " · ${formatCount(job.skipped)} já estavam aqui" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            job.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

private const val EXPORT_SITE = "https://lastfm.ghan.nl/export/"

/** Passo a passo para exportar o histórico e o botão de enviar o arquivo. */
@Composable
private fun FileSection(enabled: Boolean, onPick: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pelo arquivo exportado", style = MaterialTheme.typography.titleMedium)
            listOf(
                "Abra o lastfm.ghan.nl/export e digite o seu usuário do Last.fm.",
                "Escolha \"Scrobbles\" e o formato JSON, e espere baixar.",
                "Envie aqui o arquivo baixado (recenttracks-….json).",
            ).forEachIndexed { i, step ->
                Row {
                    Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(20.dp))
                    Text(step, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                "No Last.fm, \"Ocultar histórico de escutas\" precisa estar desligado para o site conseguir ler.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = enabled, onClick = onPick) {
                    Icon(Icons.Rounded.UploadFile, null)
                    Text("Enviar arquivo", Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = { uriHandler.openUri(EXPORT_SITE) }) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null)
                    Text("Abrir o site", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
