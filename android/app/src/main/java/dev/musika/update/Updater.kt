package dev.musika.update

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.musika.BuildConfig
import dev.musika.data.api.MusikaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** Uma release do GitHub que tem o APK anexado. */
data class AppRelease(val version: String, val notes: String, val apkUrl: String, val size: Long, val page: String)

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tag: String,
    val body: String? = null,
    @SerialName("html_url") val page: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
private data class GitHubAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
)

/**
 * Atualiza o app pelas releases do GitHub (o mesmo APK que o workflow de release anexa): procura a
 * última, baixa o APK para o cache e abre o instalador do sistema. Só funciona entre APKs assinados
 * com a mesma chave (o de release); um build de debug não é substituído pelo de release.
 */
class Updater(private val context: Context, http: OkHttpClient) {
    // Sem os interceptadores da API: o GitHub não recebe o token do servidor.
    private val http = OkHttpClient.Builder()
        .connectTimeout(http.connectTimeoutMillis.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val dir get() = File(context.cacheDir, "updates")

    /** A release mais nova, se for mais nova que a instalada; null se o app está em dia. */
    suspend fun check(): AppRelease? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Musika/${BuildConfig.VERSION_NAME}")
            .build()
        val release = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub respondeu ${response.code}.")
            MusikaJson.decodeFromString(GitHubRelease.serializer(), (response.body ?: throw IOException("Resposta vazia do GitHub.")).string())
        }
        val version = release.tag.removePrefix("v")
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
        if (release.draft || release.prerelease || apk == null || !isNewer(version, BuildConfig.VERSION_NAME)) {
            null
        } else {
            AppRelease(version, release.body.orEmpty().trim(), apk.url, apk.size, release.page)
        }
    }

    /** Baixa o APK (de novo, se já houver um pela metade), informando o progresso de 0 a 1. */
    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        dir.deleteRecursively()
        dir.mkdirs()
        val file = File(dir, "musika-${release.version}.apk")
        val request = Request.Builder().url(release.apkUrl).header("User-Agent", "Musika/${BuildConfig.VERSION_NAME}").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Falha ao baixar o APK (${response.code}).")
            val body = response.body ?: throw IOException("Resposta vazia.")
            val total = body.contentLength().takeIf { it > 0 } ?: release.size
            body.byteStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        }
        file
    }

    /** O sistema só deixa o app abrir o instalador depois que a pessoa permite, uma vez. */
    fun canInstall() = context.packageManager.canRequestPackageInstalls()

    fun permissionIntent() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        const val REPO = "leticia-antonini/Musika"

        /** Compara "0.13.0" com "0.12.3" número a número (sufixos como "-debug" são ignorados). */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
