package dev.musika.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// DTOs de `/api/v1/admin` (server/src/api/admin.ts) e da troca de senha. Só contas admin, fora a senha.

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class TokenResponse(val token: String)

@Serializable
data class ScanResult(val added: Int, val updated: Int, val removed: Int, val errors: Int)

@Serializable
data class MetadataEdit(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String? = null,
    val year: Int? = null,
    val trackNo: Int? = null,
    val discNo: Int? = null,
    val genre: String? = null,
)

@Serializable
data class MetadataResult(val track: Track, val writtenToFile: Boolean)

@Serializable
data class CreateFolderRequest(val parent: String, val name: String)

@Serializable
data class MoveRequest(val from: String, val to: String)

@Serializable
data class PathRequest(val path: String)

@Serializable
data class PathResponse(val path: String)

@Serializable
data class DeleteResponse(val parent: String)

@Serializable
data class UploadResult(val saved: Int, val indexed: Int, val rejected: List<String> = emptyList(), val errors: List<String> = emptyList())

@Serializable
enum class AdminJobKind {
    @SerialName("organize") Organize,
    @SerialName("covers") Covers,
    @SerialName("upgrade") Upgrade,
    @SerialName("translate") Translate,
}

/** Organizar pastas, corrigir capas, baixar de novo em 320 ou traduzir letras; os contadores que não se aplicam vêm 0. */
@Serializable
data class AdminJob(
    val kind: AdminJobKind,
    val id: String,
    val status: TranscodeStatus,
    val createdAt: Long,
    val finishedAt: Long? = null,
    val path: String? = null,
    val total: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val moved: Int = 0,
    val found: Int = 0,
    val upgraded: Int = 0,
    val translated: Int = 0,
    val skipped: Int = 0,
    val notFound: Int = 0,
    val current: String? = null,
    val error: String? = null,
) {
    val active: Boolean get() = status == TranscodeStatus.Queued || status == TranscodeStatus.Running
}

@Serializable
data class CreateUserRequest(val username: String, val password: String, val role: String = "user")

@Serializable
data class UpdateUserRequest(val role: String? = null, val password: String? = null)

/** `GET /admin/stats`: números da biblioteca (só admin). */
@Serializable
data class LibraryOverview(
    val tracks: Int,
    val albums: Int,
    val artists: Int,
    /** Segundos de áudio. */
    val duration: Double,
    val size: Long,
    val users: Int,
    val lyrics: LyricsOverview,
    val withoutCover: Int,
    val lowQuality: Int,
    val formats: List<FormatCount> = emptyList(),
)

@Serializable
data class LyricsOverview(
    val with: Int,
    val synced: Int,
    val without: Int,
    val translated: Int,
    /** Já em português: não precisam de tradução. */
    val portuguese: Int,
    val untranslated: Int,
)

@Serializable
data class FormatCount(val format: String, val count: Int)
