package dev.musika.app.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.DownloadJob
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.EmptyState
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.rememberLoadable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(contentPadding: androidx.compose.foundation.layout.PaddingValues) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var bitrate by remember { mutableStateOf("320") }

    val downloads = rememberLoadable { actions.repository.downloads() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            // Em segundo plano: sem voltar ao indicador de carregamento a cada 2 s.
            downloads.refresh()
        }
    }

    Column(Modifier.fillMaxSize().padding(contentPadding).padding(16.dp)) {
        Text("Baixar músicas", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
        Text(
            "Cole um link do Deezer. O servidor fará o download e adicionará a música à biblioteca.",
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
        )
        OutlinedTextField(
            url,
            { url = it },
            Modifier.fillMaxWidth(),
            label = { Text("Link do Deezer") },
            singleLine = true
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                bitrate,
                { bitrate = it },
                Modifier.weight(1f),
                label = { Text("Qualidade") },
                singleLine = true
            )
            Button(enabled = url.isNotBlank(), onClick = {
                scope.launch {
                    runCatching { actions.repository.enqueueDownload(url.trim(), bitrate) }
                        .onSuccess { url = ""; downloads.reload(); actions.showMessage("Download adicionado à fila.") }
                        .onFailure { actions.showMessage(it.message ?: "Não foi possível iniciar o download.") }
                }
            }) { Text("Baixar") }
        }
        Text(
            "Fila de downloads",
            style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp)
        )
        LoadableContent(downloads) { jobs ->
            if (jobs.isEmpty()) EmptyState("Nenhum download ainda.") else LazyColumn {
                items(
                    jobs,
                    key = { it.id }) { DownloadRow(it) }
            }
        }
    }
}

@Composable
private fun DownloadRow(job: DownloadJob) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(job.currentTrack ?: job.url, maxLines = 1)
        Text(
            "${job.status} · ${job.bitrate} · ${job.progress}% · ${job.completedTracks} concluídas · ${job.failedTracks} com erro",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall
        )
        job.error?.let {
            Text(
                it,
                color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall
            )
        }
    }
}
