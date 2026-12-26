package com.willian.nuvem.provider

import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.Quota
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

/** O que a pessoa pode fazer com o item compartilhado. */
enum class ShareRole(val label: String) { VIEW("Pode ver"), EDIT("Pode editar") }

/** Link público de um item. `active` sem `link` = existe um link, mas o app não consegue montá-lo (ver `note`). */
class ShareInfo(val active: Boolean, val link: String?, val role: ShareRole, val note: String? = null)

/** Contrato único: cada nuvem (e o armazenamento do celular) implementa estas operações. */
interface CloudProvider {
    val account: Account
    val supportsTrashList: Boolean

    /** (nome, e-mail) da conta. */
    suspend fun identity(): Pair<String, String>

    /** Lista uma pasta. `folderId == null` significa a raiz. */
    suspend fun list(folderId: String?): List<CloudFile>
    suspend fun search(query: String): List<CloudFile>
    suspend fun quota(): Quota?

    /** Abre o conteúdo a partir de `offset` (permite avançar em vídeos e músicas). */
    suspend fun open(file: CloudFile, offset: Long = 0): InputStream

    suspend fun upload(
        parentId: String?, name: String, size: Long, mime: String,
        input: InputStream, onProgress: (Long) -> Unit
    )

    suspend fun createFolder(parentId: String?, name: String)
    suspend fun trash(file: CloudFile)
    suspend fun listTrash(): List<CloudFile>
    suspend fun restore(file: CloudFile)
    suspend fun deleteForever(file: CloudFile)
    suspend fun emptyTrash()

    /** Botão Atualizar: descarta o que estiver guardado em memória. Pode devolver um resumo para mostrar na tela. */
    suspend fun refresh(): String? = null

    // ---- compartilhar (o celular não oferece) ----

    /** Permissões que o link pode ter; lista vazia = não compartilha por link. */
    val shareRoles: List<ShareRole> get() = emptyList()

    /** Se dá para convidar uma pessoa pelo e-mail. */
    val canInvite: Boolean get() = false

    suspend fun shareInfo(file: CloudFile): ShareInfo = throw IOException("Esta conta não compartilha arquivos.")

    /** Cria o link ou troca a permissão do link que já existe. */
    suspend fun shareLink(file: CloudFile, role: ShareRole): ShareInfo = throw IOException("Esta conta não compartilha arquivos.")
    suspend fun stopSharing(file: CloudFile) { throw IOException("Esta conta não compartilha arquivos.") }
    suspend fun invite(file: CloudFile, email: String, role: ShareRole) { throw IOException("Esta conta não envia convites.") }
}

object Net {
    val JSON = "application/json; charset=utf-8".toMediaType()

    /** Converte uma resposta HTTP de erro em uma mensagem legível (e fecha a resposta). */
    fun error(r: Response): IOException {
        val body = runCatching { r.body?.string() }.getOrNull()
        val code = r.code
        r.close()
        val msg = runCatching {
            val o = JSONObject(body!!)
            o.optJSONObject("error")?.optString("message") ?: o.optString("error_description")
        }.getOrNull()
        return IOException(
            when {
                code == 401 -> "Sessão expirada. Remova a conta e adicione de novo."
                !msg.isNullOrBlank() -> msg
                else -> "Erro HTTP $code"
            }
        )
    }
}

/** Corpo de requisição que envia um InputStream sem carregá-lo todo na memória. */
class StreamBody(
    private val type: okhttp3.MediaType?,
    private val length: Long,
    private val input: InputStream,
    private val onProgress: (Long) -> Unit
) : RequestBody() {
    override fun contentType() = type
    override fun contentLength() = length
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            sink.write(buf, 0, n)
            total += n
            onProgress(total)
        }
    }
}
