package com.willian.nuvem.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.willian.nuvem.Nuvem
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException

enum class SendStatus { WAITING, SENDING, OK, ERROR, STOPPED }

/** Um arquivo enviado (ou que deveria ter sido) para uma conta. `reason` explica o que deu errado. */
data class SendRecord(
    val id: Long, val name: String, val size: Long, val where: String, val folder: String,
    val at: Long, val status: SendStatus, val reason: String = ""
) {
    val failed get() = status == SendStatus.ERROR || status == SendStatus.STOPPED
}

/** Histórico de envios deste aparelho. Fica fora da exportação de configurações. */
object History {
    private const val KEY = "sends"
    private const val MAX = 500
    private const val STOPPED = "O envio foi interrompido: o app foi fechado antes de terminar."
    private val sp get() = Nuvem.app.getSharedPreferences("history", Context.MODE_PRIVATE)

    var items by mutableStateOf(listOf<SendRecord>())
        private set

    /** Erros ainda não vistos na tela Histórico. */
    var unseen by mutableStateOf(0)
        private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        var stopped = 0
        val list = runCatching {
            val a = JSONArray(sp.getString(KEY, "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val r = SendRecord(
                    o.getLong("id"), o.getString("name"), o.optLong("size", -1L), o.optString("where"),
                    o.optString("folder"), o.optLong("at"), SendStatus.valueOf(o.getString("st")), o.optString("why")
                )
                // Ficou pela metade quando o app foi encerrado da última vez.
                if (r.status == SendStatus.WAITING || r.status == SendStatus.SENDING) {
                    stopped++
                    r.copy(status = SendStatus.STOPPED, reason = STOPPED)
                } else r
            }
        }.getOrDefault(emptyList())
        unseen = sp.getInt("unseen", 0) + stopped
        items = list
        if (stopped > 0) save(list)
    }

    /** Registra a fila inteira antes de começar, para nada se perder se o app for fechado no meio. */
    fun enqueue(files: List<Pair<String, Long>>, where: String, folder: String): List<Long> {
        load()
        val now = System.currentTimeMillis()
        val first = maxOf(now, (items.maxOfOrNull { it.id } ?: 0L) + 1)
        val added = files.mapIndexed { i, (name, size) ->
            SendRecord(first + i, name, size, where, folder, now, SendStatus.WAITING)
        }
        save((added.asReversed() + items).take(maxOf(MAX, added.size)))
        return added.map { it.id }
    }

    fun set(id: Long, status: SendStatus, reason: String = "", size: Long? = null) {
        if (status == SendStatus.ERROR || status == SendStatus.STOPPED) unseen++
        save(items.map {
            if (it.id != id) it
            else it.copy(status = status, reason = reason, at = System.currentTimeMillis(), size = size ?: it.size)
        })
    }

    fun markSeen() {
        if (unseen == 0) return
        unseen = 0
        sp.edit().putInt("unseen", 0).apply()
    }

    /** Apaga o histórico, menos o que ainda está sendo enviado. */
    fun clear() {
        save(items.filter { it.status == SendStatus.WAITING || it.status == SendStatus.SENDING })
        markSeen()
    }

    private fun save(list: List<SendRecord>) {
        items = list
        val a = JSONArray()
        list.forEach { r ->
            a.put(
                JSONObject().put("id", r.id).put("name", r.name).put("size", r.size).put("where", r.where)
                    .put("folder", r.folder).put("at", r.at).put("st", r.status.name).put("why", r.reason)
            )
        }
        sp.edit().putString(KEY, a.toString()).putInt("unseen", unseen).apply()
    }

    /**
     * Envia um por um. Um arquivo com erro é anotado e a fila segue para o próximo.
     * Devolve quantos falharam.
     */
    suspend fun <T> sendEach(ids: List<Long>, files: List<T>, send: suspend (index: Int, file: T, failures: Int) -> Unit): Int {
        var failures = 0
        var next = 0
        try {
            for ((i, f) in files.withIndex()) {
                set(ids[i], SendStatus.SENDING)
                try {
                    send(i, f, failures)
                    set(ids[i], SendStatus.OK)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failures++
                    set(ids[i], SendStatus.ERROR, reason(e))
                }
                next = i + 1
            }
        } finally {
            for (i in next until files.size) set(ids[i], SendStatus.STOPPED, STOPPED)
        }
        return failures
    }

    /** Traduz os erros mais comuns; os demais mostram o texto devolvido pela nuvem. */
    fun reason(e: Throwable): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException ->
            "Sem conexão com a internet ou com o serviço."
        is java.net.SocketTimeoutException -> "A conexão demorou demais para responder."
        is java.net.SocketException, is javax.net.ssl.SSLException, is java.io.EOFException ->
            "A conexão caiu durante o envio."
        is FileNotFoundException -> "O arquivo não foi encontrado no celular (pode ter sido movido ou apagado)."
        is SecurityException -> "O celular não deu permissão para ler este arquivo."
        is OutOfMemoryError -> "Faltou memória no celular para enviar este arquivo."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Erro desconhecido (${e.javaClass.simpleName})."
    }
}
