package dev.musika.ui.admin

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.AdminJob
import dev.musika.data.api.AdminJobKind
import dev.musika.data.api.LyricsJob
import dev.musika.data.api.PathRequest
import dev.musika.data.api.TranscodeStatus
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.lyricsProgress
import dev.musika.ui.common.lyricsSummary
import dev.musika.ui.common.plural
import dev.musika.ui.common.searchLyrics
import dev.musika.ui.components.ListPage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LibraryToolsViewModel(private val app: AppContainer) : ViewModel() {
    var jobs by mutableStateOf<List<AdminJob>>(emptyList())
        private set
    var scanning by mutableStateOf(false)
        private set
    var lyrics by mutableStateOf<LyricsJob?>(null)
        private set
    private var polling: Job? = null

    init {
        poll()
    }

    /** Acompanha as tarefas enquanto alguma estiver na fila ou rodando. */
    private fun poll() {
        polling?.cancel()
        polling = viewModelScope.launch {
            var wasActive = false
            while (true) {
                attempt { app.api.adminJobs() }.onSuccess { jobs = it }
                val active = jobs.any { it.active }
                if (wasActive && !active) app.libraryChanged()
                wasActive = active
                if (!active) break
                delay(2_000)
            }
        }
    }

    fun scan(onMessage: (String) -> Unit) {
        if (scanning) return
        scanning = true
        viewModelScope.launch {
            attempt { app.api.scan() }
                .onSuccess {
                    app.libraryChanged()
                    onMessage(
                        if (it.added + it.updated + it.removed == 0) "Nada mudou na biblioteca." else
                            "${it.added} novas, ${it.updated} atualizadas, ${it.removed} removidas" +
                                (if (it.errors > 0) ", ${it.errors} com erro." else "."),
                    )
                }
                .onFailure { onMessage(it.userMessage()) }
            scanning = false
        }
    }

    fun searchLyrics(onMessage: (String) -> Unit) {
        if (lyrics != null) return
        viewModelScope.launch {
            val result = searchLyrics(app.api, "") { lyrics = it }
            lyrics = null
            onMessage(result.fold(::lyricsSummary) { it.userMessage() })
        }
    }

    fun start(kind: AdminJobKind, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            attempt {
                when (kind) {
                    AdminJobKind.Organize -> app.api.organize()
                    AdminJobKind.Covers -> app.api.fixCovers()
                    AdminJobKind.Upgrade -> app.api.upgrade(PathRequest(""))
                    AdminJobKind.Translate -> app.api.translateAll(PathRequest(""))
                }
            }
                .onSuccess { poll() }
                .onFailure { onMessage(it.userMessage()) }
        }
    }
}

private data class Tool(val kind: AdminJobKind, val title: String, val description: String, val icon: ImageVector, val confirm: String)

private val TOOLS = listOf(
    Tool(
        AdminJobKind.Organize,
        "Organizar pastas",
        "Move tudo para Artista/Álbum/NN - Título",
        Icons.Rounded.CreateNewFolder,
        "Todos os arquivos da biblioteca vão para Artista/Álbum/NN - Título. Playlists, favoritas e letras continuam valendo.",
    ),
    Tool(
        AdminJobKind.Covers,
        "Corrigir capas",
        "Busca no Deezer a capa dos álbuns sem capa ou com a capa de outro",
        Icons.Rounded.Image,
        "As capas erradas ou ausentes são trocadas pelas do Deezer.",
    ),
    Tool(
        AdminJobKind.Upgrade,
        "Baixar de novo em 320",
        "Troca as músicas de baixa qualidade pela versão MP3 320 do Deezer",
        Icons.Rounded.HighQuality,
        "As músicas abaixo de 320 kbps (ou convertidas de um original ruim) são baixadas de novo do Deezer e convertidas para " +
            "Opus. Pode demorar bastante e usa a conta do Deezer do servidor.",
    ),
    Tool(
        AdminJobKind.Translate,
        "Traduzir todas as letras",
        "Deixa pronta a tradução para português de todas as letras",
        Icons.Rounded.Translate,
        "As letras que ainda não foram traduzidas vão para o computador com o Ollama, uma por vez. O computador precisa " +
            "ficar ligado até terminar; se ele desligar, a tarefa para e pode ser começada de novo depois.",
    ),
)

@Composable
fun LibraryToolsScreen(vm: LibraryToolsViewModel) {
    val context = LocalContext.current
    val toast = { msg: String -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
    var confirming by remember { mutableStateOf<Tool?>(null) }
    ListPage("Ferramentas") {
        item {
            ListItem(
                headlineContent = { Text("Varrer biblioteca") },
                supportingContent = { Text(if (vm.scanning) "Varrendo…" else "Lê de novo as pastas do servidor") },
                leadingContent = { Icon(Icons.Rounded.Sync, null) },
                modifier = Modifier.clickable(enabled = !vm.scanning) { vm.scan(toast) },
            )
        }
        item {
            ListItem(
                headlineContent = { Text("Buscar letras") },
                supportingContent = { Text(vm.lyrics?.let(::lyricsProgress) ?: "Procura no LRCLIB as letras que faltam") },
                leadingContent = { Icon(Icons.Rounded.Lyrics, null) },
                modifier = Modifier.clickable(enabled = vm.lyrics == null) { vm.searchLyrics(toast) },
            )
        }
        items(TOOLS, key = { it.kind }) { tool ->
            val running = vm.jobs.any { it.kind == tool.kind && it.active }
            ListItem(
                headlineContent = { Text(tool.title) },
                supportingContent = { Text(if (running) "Em andamento…" else tool.description) },
                leadingContent = { Icon(tool.icon, null) },
                modifier = Modifier.clickable(enabled = !running) { confirming = tool },
            )
        }
        if (vm.jobs.isNotEmpty()) {
            item {
                Text(
                    "Tarefas recentes",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp),
                )
            }
            items(vm.jobs, key = { it.kind.name + it.id }) { JobRow(it) }
        }
    }
    confirming?.let { tool ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            icon = { Icon(tool.icon, null) },
            title = { Text("${tool.title}?") },
            text = { Text(tool.confirm) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = null
                    vm.start(tool.kind, toast)
                }) { Text("Começar") }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancelar") } },
        )
    }
}

private fun title(kind: AdminJobKind) = when (kind) {
    AdminJobKind.Organize -> "Organizar pastas"
    AdminJobKind.Covers -> "Corrigir capas"
    AdminJobKind.Upgrade -> "Baixar de novo em 320"
    AdminJobKind.Translate -> "Traduzir letras"
}

/** Resumo de uma tarefa terminada. */
fun jobSummary(job: AdminJob): String {
    if (job.status == TranscodeStatus.Failed) return job.error ?: "Falhou."
    if (job.total == 0) return "Nada a fazer."
    val main = when (job.kind) {
        AdminJobKind.Organize -> plural(job.moved, "arquivo movido", "arquivos movidos")
        AdminJobKind.Covers -> plural(job.found, "capa trocada", "capas trocadas")
        AdminJobKind.Upgrade -> plural(job.upgraded, "música melhorada", "músicas melhoradas")
        AdminJobKind.Translate -> plural(job.translated, "letra traduzida", "letras traduzidas")
    }
    return buildString {
        append(main)
        if (job.notFound > 0) append(", ${job.notFound} sem correspondência no Deezer")
        if (job.failed > 0) append(", ${job.failed} com erro")
        append('.')
    }
}

@Composable
private fun JobRow(job: AdminJob) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(
            if (job.active && job.total > 0) "${title(job.kind)} · ${job.done} de ${job.total}" else title(job.kind),
            style = MaterialTheme.typography.titleSmall,
        )
        if (job.active) {
            Spacer(Modifier.height(8.dp))
            if (job.total == 0) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearWavyProgressIndicator(progress = { job.done.toFloat() / job.total }, modifier = Modifier.fillMaxWidth())
            }
        }
        Text(
            if (job.active) job.current?.substringAfterLast('/') ?: "Na fila…" else jobSummary(job),
            style = MaterialTheme.typography.bodySmall,
            color = if (job.status == TranscodeStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
