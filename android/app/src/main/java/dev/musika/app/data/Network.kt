package dev.musika.app.data

import dev.musika.app.data.api.MusikaApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/**
 * Adiciona o token da sessão nas requisições para o servidor atual e encerra a sessão local
 * quando o servidor responde 401 (token expirado ou revogado, por exemplo após troca de senha).
 * O mesmo OkHttpClient é usado pela API, pelo player (streaming) e pelo Coil (capas).
 */
class AuthInterceptor(private val sessions: SessionStore, private val scope: CoroutineScope) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val session = sessions.current
        val request = chain.request()
        val sameServer = session != null && request.url.toString().startsWith(session.serverUrl)
        val authed = if (sameServer && request.header("Authorization") == null) {
            request.newBuilder().header("Authorization", "Bearer ${session!!.token}").build()
        } else {
            request
        }
        val response = chain.proceed(authed)
        if (response.code == 401 && sameServer && !request.url.encodedPath.endsWith("/auth/login")) {
            scope.launch { sessions.clear() }
        }
        return response
    }
}

fun buildHttpClient(sessions: SessionStore, scope: CoroutineScope): OkHttpClient =
    OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(sessions, scope))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

/** Retrofit depende da URL base, que muda quando o usuário troca de servidor. */
class ApiProvider(private val client: OkHttpClient) {
    @Volatile private var cached: Pair<String, MusikaApi>? = null

    fun forServer(baseUrl: String): MusikaApi {
        cached?.let { (url, api) -> if (url == baseUrl) return api }
        val api = Retrofit.Builder()
            .baseUrl("${baseUrl}api/v1/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MusikaApi::class.java)
        cached = baseUrl to api
        return api
    }
}
