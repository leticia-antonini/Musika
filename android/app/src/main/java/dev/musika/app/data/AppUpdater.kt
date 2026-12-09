package dev.musika.app.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Release do GitHub, só com os campos que o atualizador usa. */
@Serializable
data class GithubRelease(
    @SerialName("tag_name") val tagName: String,
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
data class GithubAsset(
    val name: String,
    val size: Long = 0,
    @SerialName("browser_download_url") val downloadUrl: String,
)

/** Regras puras da atualização (testadas em `AppUpdaterTest`). */
object UpdateRules {
    /** "v0.7.1" ou "0.7.1-beta" → [0, 7, 1]. Retorna null se não houver número. */
    fun parseVersion(raw: String): List<Int>? {
        val core = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        val parts = core.split('.').map { it.toIntOrNull() ?: return null }
        return parts.takeIf { it.isNotEmpty() }
    }

    /** true se [candidate] for estritamente mais nova que [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parseVersion(candidate) ?: return false
        val b = parseVersion(current) ?: return true
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** O APK anexado pelo release.yml se chama `musika-vX.Y.Z.apk`; aceita qualquer .apk como reserva. */
    fun pickApk(release: GithubRelease): GithubAsset? =
        release.assets.firstOrNull { it.name.equals("musika-${release.tagName}.apk", ignoreCase = true) }
            ?: release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** [progress] de 0 a 1, ou null quando o tamanho é desconhecido. */
    data class Downloading(val version: String, val progress: Float?) : UpdateState
    /** APK baixado; falta o usuário confirmar no instalador do Android. */
    data class ReadyToInstall(val version: String, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Busca a última release do GitHub, baixa o APK e abre o instalador do Android.
 * O Android não deixa um app instalado por fora da Play Store se atualizar sem confirmação:
 * o usuário sempre toca em "Atualizar" no diálogo do sistema. Como o APK de release é assinado
 * sempre com a mesma chave (desde a v0.6.1), ele instala por cima e mantém os dados.
 */
class AppUpdater(
    private val context: Context,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null

    val currentVersion: String by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: "0"
    }

    private val updatesDir get() = File(context.cacheDir, "updates")

    /** Busca e, se houver versão nova, já baixa e abre o instalador. */
    fun checkAndUpdate() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = UpdateState.Checking
            _state.value = try {
                val release = fetchLatest()
                if (!UpdateRules.isNewer(release.tagName, currentVersion)) {
                    updatesDir.deleteRecursively()
                    UpdateState.UpToDate
                } else {
                    val asset = UpdateRules.pickApk(release)
                        ?: throw IOException("A versão ${release.tagName} não tem APK anexado.")
                    val file = download(release.tagName, asset)
                    UpdateState.ReadyToInstall(release.tagName, file)
                }
            } catch (e: IOException) {
                UpdateState.Failed(e.message ?: "Falha de rede ao buscar atualização.")
            } catch (e: kotlinx.serialization.SerializationException) {
                UpdateState.Failed("Resposta inesperada do GitHub.")
            }
            (_state.value as? UpdateState.ReadyToInstall)?.let(::install)
        }
    }

    /** Abre o instalador do sistema para o APK baixado (ou a tela de permissão, se faltar). */
    fun install(ready: UpdateState.ReadyToInstall) {
        val intent = if (!context.packageManager.canRequestPackageInstalls()) {
            // Primeira vez: o usuário precisa permitir "Instalar apps desconhecidos" para o Musika.
            // Depois de permitir, volta e toca em "Instalar" de novo.
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", ready.file)
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            _state.value = UpdateState.Failed("Não foi possível abrir o instalador do Android.")
        }
    }

    private suspend fun fetchLatest(): GithubRelease = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(LATEST_RELEASE_URL)
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) throw IOException("Nenhuma versão publicada ainda.")
            if (!response.isSuccessful) throw IOException("O GitHub respondeu ${response.code}.")
            val body = response.body?.string() ?: throw IOException("Resposta vazia do GitHub.")
            json.decodeFromString(GithubRelease.serializer(), body)
        }
    }

    private suspend fun download(version: String, asset: GithubAsset): File = withContext(Dispatchers.IO) {
        val dir = updatesDir.apply { deleteRecursively(); mkdirs() }
        val partial = File(dir, "musika.apk.part")
        val target = File(dir, "musika-$version.apk")
        _state.value = UpdateState.Downloading(version, 0f)
        client.newCall(Request.Builder().url(asset.downloadUrl).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Falha ao baixar o APK (${response.code}).")
            val body = response.body ?: throw IOException("Resposta vazia ao baixar o APK.")
            val total = body.contentLength().takeIf { it > 0 } ?: asset.size.takeIf { it > 0 }
            body.byteStream().use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read = 0L
                    var lastReported = -1
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        read += n
                        val percent = total?.let { (read * 100 / it).toInt() } ?: -1
                        if (percent != lastReported) {
                            lastReported = percent
                            _state.value = UpdateState.Downloading(version, total?.let { read.toFloat() / it })
                        }
                    }
                }
            }
        }
        if (!partial.renameTo(target)) throw IOException("Não foi possível salvar o APK.")
        target
    }

    companion object {
        const val REPO = "leticia-antonini/Musika"
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/$REPO/releases/latest"
    }
}
