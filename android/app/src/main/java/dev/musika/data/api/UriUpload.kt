package dev.musika.data.api

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source

/** Arquivo escolhido no seletor do sistema, enviado em streaming (sem copiar para a memória). */
class UriRequestBody(private val resolver: ContentResolver, private val uri: Uri, private val size: Long) : RequestBody() {
    override fun contentType(): MediaType? = resolver.getType(uri)?.toMediaTypeOrNull()

    override fun contentLength() = size

    override fun writeTo(sink: BufferedSink) {
        val input = resolver.openInputStream(uri) ?: throw java.io.IOException("Não deu para ler o arquivo.")
        input.source().use { sink.writeAll(it) }
    }
}

/** Parte `files` do upload para cada [uris], com o nome e o tamanho que o provedor informa. */
fun uploadParts(resolver: ContentResolver, uris: List<Uri>): List<MultipartBody.Part> = uris.map { uri ->
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "arquivo"
    var size = -1L
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            c.getString(0)?.let { name = it }
            if (!c.isNull(1)) size = c.getLong(1)
        }
    }
    MultipartBody.Part.createFormData("files", name, UriRequestBody(resolver, uri, size))
}
