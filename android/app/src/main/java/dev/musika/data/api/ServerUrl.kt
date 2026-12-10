package dev.musika.data.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Endereço do servidor como a pessoa digita ("192.168.0.10:4533", "https://musika.casa"). */
object ServerUrl {
    /**
     * Normaliza para a raiz do servidor, sem barra final: acrescenta `http://` quando falta o
     * esquema e tira um `/api/v1` colado por engano. Devolve null se não for um endereço válido.
     */
    fun normalize(input: String): HttpUrl? {
        var text = input.trim().trimEnd('/')
        if (text.isEmpty()) return null
        if (!text.contains("://")) text = "http://$text"
        text = text.removeSuffix("/api/v1")
        val url = text.toHttpUrlOrNull() ?: return null
        if (url.scheme != "http" && url.scheme != "https") return null
        return url.newBuilder().query(null).fragment(null).build()
    }

    /** Base da API (`<servidor>/api/v1/`), com barra final, como o Retrofit pede. */
    fun apiBase(server: HttpUrl): HttpUrl = server.newBuilder().addPathSegments("api/v1/").build()

    fun cover(server: HttpUrl, coverId: String): String =
        server.newBuilder().addPathSegments("api/v1/covers").addPathSegment(coverId).build().toString()

    fun stream(server: HttpUrl, trackId: Long): String =
        server.newBuilder().addPathSegments("api/v1/tracks/$trackId/stream").build().toString()
}
