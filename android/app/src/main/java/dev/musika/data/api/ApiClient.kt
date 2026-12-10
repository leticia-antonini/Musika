package dev.musika.data.api

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

val MusikaJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/** De onde o cliente lê o servidor e o token atuais. */
interface Credentials {
    val server: HttpUrl?
    val token: String?

    /** O servidor respondeu 401 a uma requisição autenticada: a sessão acabou. */
    fun onUnauthorized()
}

/**
 * O Retrofit é criado uma vez, com uma base fictícia; [ServerInterceptor] troca pela base do
 * servidor da sessão (ou do servidor sendo testado no login) a cada requisição.
 */
class ApiClient(private val credentials: Credentials) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(ServerInterceptor())
        .addInterceptor(AuthInterceptor())
        .build()

    val api: MusikaApi = retrofit(http).create(MusikaApi::class.java)

    /** Cliente para um servidor que ainda não é o da sessão (tela de login). */
    fun forServer(server: HttpUrl): MusikaApi {
        val client = http.newBuilder()
            .apply { interceptors().removeAll { it is ServerInterceptor || it is AuthInterceptor } }
            .build()
        return Retrofit.Builder()
            .baseUrl(ServerUrl.apiBase(server))
            .client(client)
            .addConverterFactory(MusikaJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MusikaApi::class.java)
    }

    private fun retrofit(client: OkHttpClient) = Retrofit.Builder()
        .baseUrl(PLACEHOLDER)
        .client(client)
        .addConverterFactory(MusikaJson.asConverterFactory("application/json".toMediaType()))
        .build()

    private inner class ServerInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url = request.url
            if (url.host != PLACEHOLDER.host) return chain.proceed(request)
            val base = ServerUrl.apiBase(credentials.server ?: throw NotLoggedIn())
            val rest = url.encodedPath.removePrefix(PLACEHOLDER.encodedPath)
            val target = base.newBuilder()
                .encodedPath(base.encodedPath + rest)
                .encodedQuery(url.encodedQuery)
                .build()
            return chain.proceed(request.newBuilder().url(target).build())
        }
    }

    /** Põe o Bearer em toda requisição ao servidor da sessão (API, capas e áudio). */
    private inner class AuthInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val server = credentials.server
            val token = credentials.token
            if (server == null || token == null || !sameOrigin(request.url, server)) return chain.proceed(request)
            val response = chain.proceed(request.newBuilder().header("Authorization", "Bearer $token").build())
            if (response.code == 401 && !request.url.encodedPath.endsWith("/auth/login")) {
                credentials.onUnauthorized()
            }
            return response
        }
    }

    companion object {
        private val PLACEHOLDER = "http://musika.invalid/api/v1/".toHttpUrl()

        fun sameOrigin(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port
    }
}

class NotLoggedIn : java.io.IOException("Sem sessão.")
