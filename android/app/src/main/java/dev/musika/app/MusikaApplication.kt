package dev.musika.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.musika.app.data.ApiProvider
import dev.musika.app.data.AppUpdater
import dev.musika.app.data.MusikaRepository
import dev.musika.app.data.SessionStore
import dev.musika.app.data.SettingsStore
import dev.musika.app.data.buildHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient

/** Container de dependências simples (sem framework de DI). Acesse via `context.musika`. */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val sessions = SessionStore(app, scope)
    val settings = SettingsStore(app, scope)
    val httpClient: OkHttpClient = buildHttpClient(sessions, scope)
    val repository = MusikaRepository(sessions, ApiProvider(httpClient))
    val updater = AppUpdater(app, httpClient, scope)
}

class MusikaApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    // Capas passam pelo mesmo OkHttpClient para levar o token de autenticação.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.httpClient })) }
            .crossfade(true)
            .build()
}

val android.content.Context.musika: AppContainer
    get() = (applicationContext as MusikaApplication).container
