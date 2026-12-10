package dev.musika.data.api

import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException

/** Mensagem em português para mostrar ao usuário a partir de qualquer falha de rede ou da API. */
fun Throwable.userMessage(): String = when (this) {
    is HttpException -> serverMessage() ?: when (code()) {
        401 -> "Sessão inválida. Entre de novo."
        403 -> "Você não tem permissão para isso."
        404 -> "Não encontrado."
        429 -> "Muitas tentativas. Espere um pouco."
        in 500..599 -> "Erro no servidor (${code()})."
        else -> "Erro ${code()}."
    }
    is UnknownHostException -> "Servidor não encontrado. Confira o endereço."
    is ConnectException -> "Não foi possível conectar ao servidor."
    is SocketTimeoutException -> "O servidor demorou demais para responder."
    is SSLException -> "Falha na conexão segura (HTTPS) com o servidor."
    is SerializationException -> "Resposta inesperada do servidor. Ele está atualizado?"
    is IOException -> "Sem conexão com o servidor."
    else -> message ?: "Algo deu errado."
}

val Throwable.httpStatus: Int? get() = (this as? HttpException)?.code()

private fun HttpException.serverMessage(): String? = runCatching {
    response()?.errorBody()?.string()?.let { MusikaJson.decodeFromString<ErrorBody>(it).error }
}.getOrNull()

/** Igual a runCatching, mas não engole o cancelamento de corrotinas. */
inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
