package com.willian.nuvem.provider

import android.util.Base64
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.Quota
import com.willian.nuvem.data.readFully
import com.willian.nuvem.data.skipFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * Cliente da Mega escrito direto sobre a API pública do protocolo (https://mega.nz/doc).
 * A Mega não publica o SDK Android em repositório aberto, então o protocolo é implementado aqui.
 * Toda a criptografia roda no aparelho: a senha nunca é guardada, só a sessão e a chave mestra
 * (ambas cifradas pelo Android Keystore).
 */

class MegaException(val code: Int) : IOException(describe(code)) {
    companion object {
        fun describe(c: Int) = when (c) {
            -9 -> "Mega: e-mail ou senha incorretos."
            -26 -> "Mega: esta conta exige o código de verificação em duas etapas."
            -15 -> "Mega: sessão expirada. Remova a conta e entre novamente."
            -16 -> "Mega: conta bloqueada."
            -17 -> "Mega: limite de transferência ou de espaço excedido."
            -3, -4, -18 -> "Mega: servidor ocupado, tente de novo em instantes."
            else -> "Mega: erro $c."
        }
    }
}

object MegaCrypto {
    private val flags = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

    fun b64d(s: String): ByteArray = Base64.decode(s, flags)
    fun b64e(b: ByteArray): String = Base64.encodeToString(b, flags)

    fun ecb(key: ByteArray, data: ByteArray, encrypt: Boolean): ByteArray {
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        return c.doFinal(data)
    }

    fun cbc(key: ByteArray, data: ByteArray, encrypt: Boolean): ByteArray {
        val c = Cipher.getInstance("AES/CBC/NoPadding")
        c.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16))
        )
        return c.doFinal(data)
    }

    fun xor(a: ByteArray, b: ByteArray): ByteArray = ByteArray(a.size) { (a[it].toInt() xor b[it].toInt()).toByte() }

    fun pbkdf2Sha512(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(password, "HmacSHA512"))
        val out = ByteArray(length)
        var pos = 0
        var block = 1
        while (pos < length) {
            mac.update(salt)
            mac.update(byteArrayOf(0, 0, 0, block.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val n = minOf(t.size, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            block++
        }
        return out
    }

    /** Contas antigas (versão 1): chave derivada com 65536 rodadas de AES. */
    fun prepareKeyV1(password: String): ByteArray {
        val pw = password.toByteArray(Charsets.UTF_8)
        val size = maxOf(16, ((pw.size + 15) / 16) * 16)
        val padded = pw.copyOf(size)
        var pkey = byteArrayOf(
            0x93.toByte(), 0xC4.toByte(), 0x67, 0xE3.toByte(), 0x7D, 0xB0.toByte(), 0xC7.toByte(), 0xA4.toByte(),
            0xD1.toByte(), 0xBE.toByte(), 0x3F, 0x81.toByte(), 0x01, 0x52, 0xCB.toByte(), 0x56
        )
        val ciphers = (0 until size / 16).map {
            Cipher.getInstance("AES/ECB/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(padded.copyOfRange(it * 16, it * 16 + 16), "AES"))
            }
        }
        repeat(65536) { for (c in ciphers) pkey = c.doFinal(pkey) }
        return pkey
    }

    fun userHashV1(email: String, passKey: ByteArray): String {
        val e = email.lowercase().toByteArray(Charsets.UTF_8)
        var h = ByteArray(16)
        for (i in e.indices) h[i % 16] = (h[i % 16].toInt() xor e[i].toInt()).toByte()
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(passKey, "AES"))
        repeat(16384) { h = c.doFinal(h) }
        return b64e(h.copyOfRange(0, 4) + h.copyOfRange(8, 12))
    }

    fun encAttr(key16: ByteArray, name: String): String {
        var b = ("MEGA" + JSONObject().put("n", name).toString()).toByteArray(Charsets.UTF_8)
        b = b.copyOf(b.size + (16 - b.size % 16) % 16)
        return b64e(cbc(key16, b, true))
    }

    private class Mpi(val v: BigInteger, val next: Int)

    private fun mpi(b: ByteArray, off: Int): Mpi {
        val bits = ((b[off].toInt() and 0xff) shl 8) or (b[off + 1].toInt() and 0xff)
        val len = (bits + 7) / 8
        return Mpi(BigInteger(1, b.copyOfRange(off + 2, off + 2 + len)), off + 2 + len)
    }

    /** Decifra o identificador de sessão (csid) com a chave RSA privada da conta. */
    fun decryptSessionId(master: ByteArray, privkB64: String, csidB64: String): String {
        val priv = ecb(master, b64d(privkB64), false)
        val p = mpi(priv, 0)
        val q = mpi(priv, p.next)
        val d = mpi(priv, q.next)
        val c = mpi(b64d(csidB64), 0).v
        val m = c.modPow(d.v, p.v.multiply(q.v))
        var mb = m.toByteArray()
        if (mb.size > 1 && mb[0] == 0.toByte()) mb = mb.copyOfRange(1, mb.size)
        return b64e(mb.copyOfRange(0, 43))
    }
}

class MegaSession(val email: String, val sid: String, val master: ByteArray, val userHandle: String) {
    fun toJson(): String = JSONObject().put("email", email).put("sid", sid)
        .put("master", MegaCrypto.b64e(master)).put("u", userHandle).toString()

    companion object {
        fun fromJson(s: String): MegaSession {
            val o = JSONObject(s)
            return MegaSession(o.getString("email"), o.getString("sid"), MegaCrypto.b64d(o.getString("master")), o.getString("u"))
        }
    }
}

/**
 * Desafio de prova de trabalho (hashcash) que a Mega passou a exigir no login.
 * A Mega responde HTTP 402 com o cabeçalho "X-Hashcash: 1:<dificuldade>:<hora>:<token>" e espera a
 * mesma requisição de volta com "X-Hashcash: 1:<token>:<prefixo>", onde <prefixo> são 4 bytes tais que
 * o SHA-256 de [prefixo + 262144 cópias do token (48 bytes)] começa com um número <= limite.
 */
object MegaHashcash {
    private const val REPS = 262_144
    private const val SLOT = 48

    fun solve(header: String): String {
        val parts = header.trim().split(":")
        if (parts.size < 4 || parts[0] != "1") throw IOException("Desafio da Mega não reconhecido.")
        val easiness = parts[1].toIntOrNull() ?: throw IOException("Desafio da Mega não reconhecido.")
        val tokenStr = parts[3]
        val tokenBytes = MegaCrypto.b64d(tokenStr)
        val slot = ByteArray(SLOT)
        System.arraycopy(tokenBytes, 0, slot, 0, minOf(tokenBytes.size, SLOT))

        val base = ((easiness and 63) shl 1) + 1
        val shifts = (easiness shr 6) * 7 + 3
        val threshold = (base.toLong() shl shifts) and 0xFFFFFFFFL

        val workers = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val found = java.util.concurrent.atomic.AtomicLong(-1)
        val deadline = System.currentTimeMillis() + 100_000
        val threads = (0 until workers).map { w ->
            Thread {
                val buf = ByteArray(4 + REPS * SLOT)
                for (i in 0 until REPS) System.arraycopy(slot, 0, buf, 4 + i * SLOT, SLOT)
                val md = java.security.MessageDigest.getInstance("SHA-256")
                var c = (w + 1).toLong()
                while (found.get() < 0 && System.currentTimeMillis() < deadline) {
                    buf[0] = (c shr 24).toByte(); buf[1] = (c shr 16).toByte()
                    buf[2] = (c shr 8).toByte(); buf[3] = c.toByte()
                    md.update(buf)
                    val h = md.digest()
                    val v = ((h[0].toLong() and 0xFF) shl 24) or ((h[1].toLong() and 0xFF) shl 16) or
                        ((h[2].toLong() and 0xFF) shl 8) or (h[3].toLong() and 0xFF)
                    if (v <= threshold) { found.compareAndSet(-1, c); break }
                    c += workers
                }
            }.also { it.start() }
        }
        threads.forEach { it.join() }
        val c = found.get()
        if (c < 0) throw IOException("Não foi possível resolver o desafio de segurança da Mega a tempo.")
        val prefix = byteArrayOf((c shr 24).toByte(), (c shr 16).toByte(), (c shr 8).toByte(), c.toByte())
        return "1:$tokenStr:${MegaCrypto.b64e(prefix)}"
    }
}

class MegaApi(private val http: OkHttpClient, var sid: String? = null) {
    private var seq = (System.currentTimeMillis() % 1_000_000).toInt()

    /** Envia um comando e devolve a resposta (JSONObject, JSONArray, Int ou String). */
    suspend fun call(cmd: JSONObject): Any = withContext(Dispatchers.IO) {
        var attempt = 0
        var solves = 0
        var hashcash: String? = null
        var result: Any? = null
        val id = seq++
        while (result == null) {
            val url = "https://g.api.mega.co.nz/cs?id=$id" + (sid?.let { "&sid=$it" } ?: "")
            val rb = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Nuvem/1.0")
                .post(JSONArray().put(cmd).toString().toRequestBody("text/plain;charset=UTF-8".toMediaType()))
            hashcash?.let { rb.header("X-Hashcash", it) }
            var code = 0
            var challenge: String? = null
            val text = http.newCall(rb.build()).execute().use {
                code = it.code
                challenge = it.header("X-Hashcash")
                it.body?.string().orEmpty().trim()
            }
            if (code == 402 && challenge != null && solves < 3) {
                solves++
                hashcash = MegaHashcash.solve(challenge!!)
                continue
            }
            val r: Any = when {
                text.startsWith("[") -> JSONArray(text).get(0)
                text.startsWith("{") -> JSONObject(text)
                text.toIntOrNull() != null -> text.toInt()
                else -> throw IOException("Resposta inesperada da Mega (HTTP $code): " + text.take(120).ifBlank { "vazia" })
            }
            if (r is Int && r < 0) {
                if ((r == -3 || r == -18) && attempt < 6) {
                    delay(500L shl attempt)
                    attempt++
                    continue
                }
                throw MegaException(r)
            }
            result = r
        }
        result!!
    }

    /**
     * Mudanças feitas na conta depois do ponto `sn`. A resposta traz "a" (mudanças) e o próximo "sn",
     * ou "w" quando não há mais nada a receber.
     */
    suspend fun changes(sn: String): JSONObject = withContext(Dispatchers.IO) {
        val client = http.newBuilder().callTimeout(25, java.util.concurrent.TimeUnit.SECONDS).build()
        val url = "https://g.api.mega.co.nz/sc?sn=$sn&ssl=1" + (sid?.let { "&sid=$it" } ?: "")
        var hashcash: String? = null
        var attempt = 0
        while (true) {
            val rb = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Nuvem/1.0")
                .post("".toRequestBody("text/plain;charset=UTF-8".toMediaType()))
            hashcash?.let { rb.header("X-Hashcash", it) }
            var code = 0
            var challenge: String? = null
            val text = client.newCall(rb.build()).execute().use {
                code = it.code
                challenge = it.header("X-Hashcash")
                it.body?.string().orEmpty().trim()
            }
            if (text.startsWith("{")) return@withContext JSONObject(text)
            if (attempt++ >= 4) throw IOException("sem resposta (HTTP $code)")
            val error = text.trim('[', ']').toIntOrNull()
            when {
                code == 402 && challenge != null -> hashcash = MegaHashcash.solve(challenge!!)
                error == -3 || error == -4 || error == -18 -> delay(500L shl attempt)
                error != null && error < 0 -> throw MegaException(error)
                else -> throw IOException("resposta inesperada (HTTP $code)")
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw IllegalStateException()
    }

    suspend fun login(email: String, password: String, mfa: String?): MegaSession {
        val mail = email.trim().lowercase()
        val pre = call(JSONObject().put("a", "us0").put("user", mail)) as JSONObject
        val passKey: ByteArray
        val userHash: String
        if (pre.optInt("v", 1) == 2) {
            val dk = MegaCrypto.pbkdf2Sha512(password.toByteArray(Charsets.UTF_8), MegaCrypto.b64d(pre.getString("s")), 100_000, 32)
            passKey = dk.copyOfRange(0, 16)
            userHash = MegaCrypto.b64e(dk.copyOfRange(16, 32))
        } else {
            passKey = MegaCrypto.prepareKeyV1(password)
            userHash = MegaCrypto.userHashV1(mail, passKey)
        }
        val cmd = JSONObject().put("a", "us").put("user", mail).put("uh", userHash)
        if (!mfa.isNullOrBlank()) cmd.put("mfa", mfa.trim())
        val r = call(cmd) as JSONObject
        val master = MegaCrypto.ecb(passKey, MegaCrypto.b64d(r.getString("k")), false)
        val session = if (r.has("tsid")) r.getString("tsid")
        else MegaCrypto.decryptSessionId(master, r.getString("privk"), r.getString("csid"))
        sid = session
        val me = call(JSONObject().put("a", "ug")) as JSONObject
        return MegaSession(mail, session, master, me.getString("u"))
    }
}

class MegaNode(
    val h: String,
    val p: String,
    val t: Int,          // 0 arquivo, 1 pasta, 2 nuvem, 3 entrada, 4 lixeira
    val name: String,
    val size: Long,
    val ts: Long,
    val aesKey: ByteArray,
    val nonce: ByteArray?,
    val restoreTo: String?,
    val key: ByteArray? = null   // chave completa (32 bytes no arquivo, 16 na pasta), usada nos links
)

class MegaProvider(
    override val account: Account,
    private val api: MegaApi,
    private val session: MegaSession
) : CloudProvider {
    private val http = Nuvem.http
    private val master = session.master
    private val mutex = Mutex()
    @Volatile private var nodes: Map<String, MegaNode> = emptyMap()
    private var shareKeys: Map<String, ByteArray> = emptyMap()
    private var syncNote = ""

    /** Itens com link público: item → código do link. */
    private val exported = HashMap<String, String>()

    /** Pastas compartilhadas → com quem ("EXP" é o link público; os demais são contatos). */
    private val outShares = HashMap<String, MutableSet<String>>()
    private fun withContacts(h: String) = outShares[h].orEmpty().any { it != "EXP" }
    private val created = HashMap<String, MegaNode>()
    private val gone = HashSet<String>()
    private var rootH = ""
    private var rubbishH = ""
    private var lastRefresh = 0L

    override val supportsTrashList = true

    companion object {
        fun create(a: Account): MegaProvider {
            val json = Nuvem.accounts.secret(a.id)
                ?: throw IOException("Sessão da Mega não encontrada. Remova a conta e entre novamente.")
            val s = MegaSession.fromJson(json)
            return MegaProvider(a, MegaApi(Nuvem.http, s.sid), s)
        }
    }

    // ---- árvore de nós -------------------------------------------------------------------------

    private suspend fun ensure(force: Boolean = false) = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (force || nodes.isEmpty() || System.currentTimeMillis() - lastRefresh > 60_000) refreshLocked()
        }
    }

    private suspend fun refreshLocked() {
        val r = api.call(JSONObject().put("a", "f").put("c", 1).put("r", 1)) as JSONObject
        val arr = r.optJSONArray("f") ?: JSONArray()
        // Chaves das pastas que esta conta compartilha (itens criados por convidados só abrem com elas).
        val shares = HashMap<String, ByteArray>()
        r.optJSONArray("ok")?.let { ok ->
            for (i in 0 until ok.length()) ok.optJSONObject(i)?.let { readShareKey(it.optString("h"), it, shares) }
        }
        shareKeys = shares
        exported.clear()
        outShares.clear()
        r.optJSONArray("ph")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { exported[it.optString("h")] = it.optString("ph") }
        }
        r.optJSONArray("s")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let {
                outShares.getOrPut(it.optString("h")) { HashSet() }.add(it.optString("u"))
            }
        }
        val map = HashMap<String, MegaNode>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val t = o.optInt("t")
            val h = o.getString("h")
            if (t >= 2) {
                if (t == 2) rootH = h
                if (t == 4) rubbishH = h
                map[h] = MegaNode(h, "", t, "", 0, 0, ByteArray(16), null, null)
                continue
            }
            map[h] = decryptNode(o) ?: unreadable(o)
        }
        val applied = runCatching { catchUp(r.optString("sn"), map) }
        applied.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        syncNote = applied.fold({ "$it mudanças recentes" }, { "mudanças recentes não lidas: ${it.message}" })
        shareKeys = shareKeys + savedShareKeys().filterKeys { it !in shareKeys }
        // Pasta criada por aqui que o servidor ainda não incluiu na lista continua visível.
        created.values.forEach { if (it.h !in map && it.h !in gone) map[it.h] = it }
        nodes = map
        lastRefresh = System.currentTimeMillis()
    }

    /**
     * A lista do comando "f" pode vir de uma cópia antiga guardada pelo servidor. Aqui são aplicadas, em ordem,
     * as mudanças feitas depois dela: itens novos ou movidos ("t"), renomeados ("u") e apagados ("d").
     */
    private suspend fun catchUp(start: String, map: HashMap<String, MegaNode>): Int {
        var sn = start
        if (sn.isEmpty()) return 0
        var count = 0
        val deleted = LinkedHashSet<String>()
        for (page in 0 until 1000) {
            val r = api.changes(sn)
            val packets = r.optJSONArray("a")
            for (i in 0 until (packets?.length() ?: 0)) {
                val p = packets!!.optJSONObject(i) ?: continue
                when (p.optString("a")) {
                    "t" -> {
                        val f = p.optJSONObject("t")?.optJSONArray("f") ?: continue
                        for (j in 0 until f.length()) {
                            val o = f.optJSONObject(j) ?: continue
                            if (o.optInt("t") > 1) continue
                            val h = o.getString("h")
                            // Mover chega como "d" seguido de "t" com o mesmo item.
                            deleted.remove(h)
                            gone.remove(h)
                            map[h] = decryptNode(o) ?: unreadable(o)
                            count++
                        }
                    }
                    "u" -> {
                        val old = map[p.optString("n")] ?: continue
                        val attr = readAttr(old.aesKey, p.optString("at")) ?: continue
                        map[old.h] = MegaNode(
                            old.h, old.p, old.t, attr.optString("n"), old.size, old.ts,
                            old.aesKey, old.nonce, attr.optString("rr").ifEmpty { null }, old.key
                        )
                        count++
                    }
                    "d" -> { deleted.add(p.optString("n")); count++ }
                    "ph" -> {
                        if (p.optInt("d") == 1) exported.remove(p.optString("h"))
                        else exported[p.optString("h")] = p.optString("ph")
                    }
                    "s", "s2" -> {
                        val h = p.optString("n")
                        shareKeys = HashMap(shareKeys).also { readShareKey(h, p, it) }
                        val users = outShares.getOrPut(h) { HashSet() }
                        if (p.has("r")) users.add(p.optString("u")) else users.remove(p.optString("u"))
                    }
                }
            }
            val next = r.optString("sn")
            if (r.has("w") || next.isEmpty() || next == sn) break
            sn = next
        }
        // Apaga o item e tudo o que estava dentro dele.
        var level: Set<String> = deleted
        while (level.isNotEmpty()) {
            level.forEach { map.remove(it) }
            gone.addAll(level)
            val parents = level
            level = map.values.filter { it.p in parents }.map { it.h }.toSet()
        }
        return count
    }

    override suspend fun refresh(): String {
        ensure(true)
        val all = nodes.values.filter { it.t in 0..1 }
        val root = all.filter { it.p == rootH }
        return "${session.email}: ${root.count { it.t == 1 }} pastas e ${root.count { it.t == 0 }} arquivos no início, " +
            "${all.size} itens na conta, $syncNote."
    }

    private fun readAttr(aes: ByteArray, a: String): JSONObject? = runCatching {
        val raw = String(MegaCrypto.cbc(aes, MegaCrypto.b64d(a), false), Charsets.UTF_8)
        if (raw.startsWith("MEGA{")) JSONObject(raw.substring(4).substringBefore('\u0000')) else null
    }.getOrNull()

    /**
     * Lê um item da conta. O campo "k" pode trazer uma ou várias chaves separadas por "/", cada uma como
     * "dono:chave" ou só "chave". Testa todas e fica com a que abre o nome: exigir que o dono fosse
     * exatamente o usuário da sessão fazia pastas válidas sumirem da lista.
     */
    private fun decryptNode(o: JSONObject): MegaNode? {
        val t = o.optInt("t")
        for (part in o.optString("k").split('/')) {
            if (part.isEmpty()) continue
            val owner = part.substringBefore(':', "")
            val wrapped = runCatching { MegaCrypto.b64d(part.substringAfterLast(':')) }.getOrNull() ?: continue
            // Chaves simétricas têm 16 (pasta) ou 32 bytes (arquivo); as maiores são RSA, de outros usuários.
            if (wrapped.size != 16 && wrapped.size != 32) continue
            for (wrapper in listOfNotNull(shareKeys[owner], master)) {
                runCatching { readNode(o, t, MegaCrypto.ecb(wrapper, wrapped, false)) }.getOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun readNode(o: JSONObject, t: Int, full: ByteArray): MegaNode? {
        val aes: ByteArray
        var nonce: ByteArray? = null
        if (t == 0) {
            if (full.size < 32) return null
            aes = MegaCrypto.xor(full.copyOfRange(0, 16), full.copyOfRange(16, 32))
            nonce = full.copyOfRange(16, 24)
        } else {
            aes = full.copyOf(16)
        }
        val attr = readAttr(aes, o.optString("a")) ?: return null
        return MegaNode(
            o.getString("h"), o.optString("p"), t, attr.optString("n"),
            o.optLong("s", -1), o.optLong("ts") * 1000, aes, nonce, attr.optString("rr").ifEmpty { null },
            full.copyOf(if (t == 0) 32 else 16)
        )
    }

    /** Item que existe na conta mas cujo nome não abriu: aparece identificado, em vez de sumir sem aviso. */
    private fun unreadable(o: JSONObject): MegaNode {
        val t = o.optInt("t")
        val h = o.getString("h")
        return MegaNode(
            h, o.optString("p"), t, (if (t == 1) "Pasta" else "Arquivo") + " sem leitura ($h)",
            o.optLong("s", -1), o.optLong("ts") * 1000, ByteArray(16), null, null
        )
    }

    private fun toFile(n: MegaNode) = CloudFile(n.h, n.name, n.t == 1, if (n.t == 1) -1 else n.size, n.ts)

    private fun inRubbish(n: MegaNode): Boolean {
        var cur: MegaNode? = n
        var guard = 0
        while (cur != null && guard++ < 200) {
            if (cur.p == rubbishH || cur.h == rubbishH) return true
            cur = nodes[cur.p]
        }
        return false
    }

    // ---- CloudProvider ---------------------------------------------------------------------------

    override suspend fun identity() = session.email to session.email

    override suspend fun list(folderId: String?): List<CloudFile> {
        ensure()
        val parent = folderId ?: rootH
        return withContext(Dispatchers.Default) {
            nodes.values.filter { it.p == parent && it.t in 0..1 }.map { toFile(it) }
        }
    }

    override suspend fun search(query: String): List<CloudFile> {
        ensure()
        val q = query.lowercase()
        return withContext(Dispatchers.Default) {
            nodes.values.filter { it.t in 0..1 && it.name.lowercase().contains(q) && !inRubbish(it) }
                .take(300).map { toFile(it) }
        }
    }

    override suspend fun quota(): Quota? {
        val r = api.call(JSONObject().put("a", "uq").put("strg", 1)) as JSONObject
        return Quota(r.optLong("cstrg"), r.optLong("mstrg"))
    }

    override suspend fun open(file: CloudFile, offset: Long): InputStream = withContext(Dispatchers.IO) {
        ensure()
        val n = nodes[file.id] ?: throw IOException("Arquivo não encontrado na Mega.")
        val nonce = n.nonce ?: throw IOException("Isto não é um arquivo.")
        val r = api.call(JSONObject().put("a", "g").put("g", 1).put("ssl", 1).put("n", n.h)) as JSONObject
        val url = r.getString("g").replace("http://", "https://")
        val size = r.getLong("s")
        if (offset >= size) return@withContext ByteArrayInputStream(ByteArray(0))
        val aligned = offset - offset % 16
        val resp = http.newCall(Request.Builder().url("$url/$aligned-${size - 1}").build()).execute()
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            throw IOException("Mega: erro $code ao baixar.")
        }
        val iv = ByteBuffer.allocate(16).put(nonce).putLong(aligned / 16).array()
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(n.aesKey, "AES"), IvParameterSpec(iv))
        val s = CipherInputStream(resp.body!!.byteStream(), cipher)
        s.skipFully(offset - aligned)
        s
    }

    private fun chunkSize(i: Int): Int = if (i < 8) 131_072 * (i + 1) else 1_048_576

    override suspend fun upload(
        parentId: String?, name: String, size: Long, mime: String,
        input: InputStream, onProgress: (Long) -> Unit
    ) {
        if (size <= 0L) throw IOException("A Mega não aceita enviar arquivos vazios por aqui.")
        ensure()
        val parent = parentId ?: rootH
        val up = api.call(JSONObject().put("a", "u").put("s", size)) as JSONObject
        val uploadUrl = up.getString("p").replace("http://", "https://")

        val rnd = SecureRandom()
        val key = ByteArray(16).also { rnd.nextBytes(it) }
        val nonce = ByteArray(8).also { rnd.nextBytes(it) }
        val ctr = Cipher.getInstance("AES/CTR/NoPadding")
        ctr.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(nonce + ByteArray(8)))
        val ecb = Cipher.getInstance("AES/ECB/NoPadding")
        ecb.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val chunkIv = nonce + nonce

        var fileMac = ByteArray(16)
        var offset = 0L
        var idx = 0
        var token = ""
        withContext(Dispatchers.IO) {
            while (offset < size) {
                val len = minOf(chunkSize(idx).toLong(), size - offset).toInt()
                val plain = ByteArray(len)
                input.readFully(plain, len)

                // MAC do trecho (CBC-MAC) e acumulação no MAC do arquivo
                var cm = chunkIv.copyOf()
                var i = 0
                while (i < len) {
                    val blk = ByteArray(16)
                    System.arraycopy(plain, i, blk, 0, minOf(16, len - i))
                    cm = ecb.doFinal(MegaCrypto.xor(cm, blk))
                    i += 16
                }
                fileMac = ecb.doFinal(MegaCrypto.xor(fileMac, cm))

                val enc = ctr.update(plain)
                val req = Request.Builder().url("$uploadUrl/$offset")
                    .post(enc.toRequestBody("application/octet-stream".toMediaType())).build()
                val body = http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("Mega: erro ${r.code} ao enviar.")
                    r.body?.string().orEmpty().trim()
                }
                if (body.length > 20) token = body
                else if (body.startsWith("-")) throw MegaException(body.toIntOrNull() ?: -1)
                offset += len
                idx++
                onProgress(offset)
            }
        }
        if (token.isEmpty()) throw IOException("A Mega não confirmou o envio.")

        // chave final do nó: [k0^n0, k1^n1, k2^m0, k3^m1, n0, n1, m0, m1], m = MAC condensado
        val mac = ByteArray(8)
        for (i in 0 until 4) {
            mac[i] = (fileMac[i].toInt() xor fileMac[i + 4].toInt()).toByte()
            mac[i + 4] = (fileMac[i + 8].toInt() xor fileMac[i + 12].toInt()).toByte()
        }
        val nodeKey = ByteArray(32)
        for (i in 0 until 8) nodeKey[i] = (key[i].toInt() xor nonce[i].toInt()).toByte()
        for (i in 8 until 16) nodeKey[i] = (key[i].toInt() xor mac[i - 8].toInt()).toByte()
        System.arraycopy(nonce, 0, nodeKey, 16, 8)
        System.arraycopy(mac, 0, nodeKey, 24, 8)

        val node = JSONObject().put("h", token).put("t", 0)
            .put("a", MegaCrypto.encAttr(key, name))
            .put("k", MegaCrypto.b64e(MegaCrypto.ecb(master, nodeKey, true)))
        api.call(
            JSONObject().put("a", "p").put("t", parent).put("n", JSONArray().put(node)).withShareKeys(parent, token, nodeKey)
        )
        // O arquivo já está na Mega: falhar ao reler a lista não pode ser contado como erro de envio.
        try {
            ensure(true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            lastRefresh = 0L
        }
    }

    override suspend fun createFolder(parentId: String?, name: String) {
        ensure()
        val key = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val node = JSONObject().put("h", "xxxxxxxx").put("t", 1)
            .put("a", MegaCrypto.encAttr(key, name))
            .put("k", MegaCrypto.b64e(MegaCrypto.ecb(master, key, true)))
        val parent = parentId ?: rootH
        if (parent.isEmpty()) throw IOException("Mega: a pasta principal da conta não foi carregada. Atualize e tente de novo.")
        val answer = api.call(
            JSONObject().put("a", "p").put("t", parent).put("n", JSONArray().put(node)).withShareKeys(parent, "xxxxxxxx", key)
        )
        // A Mega devolve a pasta criada; ela entra direto na lista, sem baixar a conta inteira de novo.
        val made = (answer as? JSONObject)?.optJSONArray("f")?.optJSONObject(0)
            ?: throw IOException("A Mega não confirmou a criação da pasta (resposta: ${answer.toString().take(80)}).")
        mutex.withLock {
            // Nome e chave acabaram de ser gerados aqui; da resposta só é preciso o identificador.
            val folder = MegaNode(
                made.getString("h"), parent, 1, name, -1,
                made.optLong("ts", System.currentTimeMillis() / 1000) * 1000, key, null, null, key
            )
            created[folder.h] = folder
            nodes = nodes + (folder.h to folder)
        }
    }

    override suspend fun trash(file: CloudFile) {
        ensure()
        api.call(JSONObject().put("a", "m").put("n", file.id).put("t", rubbishH))
        created.remove(file.id)
        ensure(true)
    }

    override suspend fun listTrash(): List<CloudFile> {
        ensure(true)
        return nodes.values.filter { it.p == rubbishH && it.t in 0..1 }.map { toFile(it) }
    }

    override suspend fun restore(file: CloudFile) {
        ensure()
        val target = nodes[file.id]?.restoreTo?.takeIf { nodes.containsKey(it) } ?: rootH
        api.call(JSONObject().put("a", "m").put("n", file.id).put("t", target))
        ensure(true)
    }

    override suspend fun deleteForever(file: CloudFile) {
        api.call(JSONObject().put("a", "d").put("n", file.id))
        created.remove(file.id)
        ensure(true)
    }

    override suspend fun emptyTrash() {
        ensure(true)
        nodes.values.filter { it.p == rubbishH }.forEach { api.call(JSONObject().put("a", "d").put("n", it.h)) }
        ensure(true)
    }

    // ---- compartilhar ----
    // O link da Mega leva a chave que abre os arquivos: a do próprio arquivo ou, na pasta, uma chave de
    // compartilhamento que precisa ser entregue à Mega junto com a de cada item, cifrada com ela.

    /** Só leitura: a Mega não oferece link comum de edição. */
    override val shareRoles get() = listOf(ShareRole.VIEW)

    private val savedKey = "megaShares:${session.email}"

    /** Chaves criadas neste app, guardadas cifradas com a chave mestra da conta. */
    private fun savedShareKeys(): Map<String, ByteArray> = runCatching {
        val o = JSONObject(Nuvem.prefs.getString(savedKey, "{}")!!)
        o.keys().asSequence().toList().filter { h ->
            // Só vale para o link que este app criou; se outro foi feito pelo site, a chave é outra.
            val ph = o.getJSONObject(h).optString("ph")
            h in exported && (ph.isEmpty() || ph == exported[h])
        }.associateWith { MegaCrypto.ecb(master, MegaCrypto.b64d(o.getJSONObject(it).getString("k")), false) }
    }.getOrDefault(emptyMap())

    private fun saveShareKey(h: String, key: ByteArray?, ph: String = "") {
        val o = runCatching { JSONObject(Nuvem.prefs.getString(savedKey, "{}")!!) }.getOrDefault(JSONObject())
        if (key == null) o.remove(h)
        else o.put(h, JSONObject().put("k", MegaCrypto.b64e(MegaCrypto.ecb(master, key, true))).put("ph", ph))
        Nuvem.prefs.edit().putString(savedKey, o.toString()).apply()
    }

    /** Assinatura da pasta: confirma que a chave de compartilhamento foi gravada por esta conta. */
    private fun shareAuth(h: String) = MegaCrypto.b64e(MegaCrypto.ecb(master, (h + h).toByteArray(Charsets.US_ASCII), true))

    /** Contas novas recebem "ok" preenchido com zeros; sem a assinatura certa, a chave não vale. */
    private fun readShareKey(h: String, o: JSONObject, into: MutableMap<String, ByteArray>) {
        runCatching {
            if (h.length != 8 || o.optString("ha") != shareAuth(h)) return
            into[h] = MegaCrypto.ecb(master, MegaCrypto.b64d(o.getString(if (o.has("ok")) "ok" else "k")), false)
        }
    }

    /** Item novo dentro de pasta compartilhada: sem isto, quem tem o link veria o item sem conseguir abrir. */
    private fun JSONObject.withShareKeys(parent: String, handle: String, key: ByteArray): JSONObject {
        val shares = ArrayList<String>()
        var cur = nodes[parent]
        while (cur != null && shares.size < 50) {
            if (cur.h in shareKeys && (cur.h in exported || !outShares[cur.h].isNullOrEmpty())) shares.add(cur.h)
            cur = nodes[cur.p]
        }
        if (shares.isEmpty()) return this
        val keys = JSONArray()
        shares.forEachIndexed { i, s -> keys.put(i).put(0).put(MegaCrypto.b64e(MegaCrypto.ecb(shareKeys.getValue(s), key, true))) }
        return put("cr", JSONArray().put(JSONArray(shares)).put(JSONArray().put(handle)).put(keys))
    }

    private fun node(file: CloudFile) = nodes[file.id] ?: throw IOException("Item não encontrado na Mega.")

    private fun link(n: MegaNode): ShareInfo {
        val ph = exported[n.h] ?: return ShareInfo(false, null, ShareRole.VIEW)
        val key = if (n.t == 1) shareKeys[n.h] else n.key
        val note = "Esta pasta já tem um link criado fora deste app, e só o site da Mega consegue mostrá-lo. " +
            "Copie por lá ou pare de compartilhar aqui e crie outro."
        return if (key == null) ShareInfo(true, null, ShareRole.VIEW, note)
        else ShareInfo(true, "https://mega.nz/${if (n.t == 1) "folder" else "file"}/$ph#${MegaCrypto.b64e(key)}", ShareRole.VIEW)
    }

    override suspend fun shareInfo(file: CloudFile): ShareInfo {
        ensure()
        return link(node(file))
    }

    override suspend fun shareLink(file: CloudFile, role: ShareRole): ShareInfo {
        ensure(true)
        val n = node(file)
        if (n.h in exported) return link(n)
        if (n.key == null) throw IOException("O app não conseguiu ler a chave deste item.")
        if (n.t == 1) {
            // Trocar a chave de uma pasta já compartilhada tiraria o acesso de quem a recebeu.
            if (withContacts(n.h) && n.h !in shareKeys)
                throw IOException("Esta pasta já está compartilhada com contatos. Crie o link pelo site da Mega.")
            val key = shareKeys[n.h] ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
            // Guarda antes de enviar: se a resposta se perder, a chave do link não se perde junto.
            saveShareKey(n.h, key)
            val items = ArrayList<MegaNode>()
            var level = listOf(n)
            val children = nodes.values.groupBy { it.p }
            while (level.isNotEmpty()) {
                items.addAll(level)
                level = level.flatMap { children[it.h].orEmpty() }
            }
            val ids = JSONArray()
            val keys = JSONArray()
            items.filter { it.key != null }.forEachIndexed { i, it ->
                ids.put(it.h)
                keys.put(0).put(i).put(MegaCrypto.b64e(MegaCrypto.ecb(key, it.key!!, true)))
            }
            val r = api.call(
                JSONObject().put("a", "s2").put("n", n.h)
                    .put("s", JSONArray().put(JSONObject().put("u", "EXP").put("r", 0)))
                    .put("ok", MegaCrypto.b64e(MegaCrypto.ecb(master, key, true))).put("ha", shareAuth(n.h))
                    .put("cr", JSONArray().put(JSONArray().put(n.h)).put(ids).put(keys))
            )
            val code = (r as? JSONObject)?.optJSONArray("r")?.optInt(0) ?: 0
            if (code < 0) throw MegaException(code)
            shareKeys = shareKeys + (n.h to key)
            outShares.getOrPut(n.h) { HashSet() }.add("EXP")
        }
        val answer = api.call(JSONObject().put("a", "l").put("n", n.h))
        val ph = (answer as? JSONObject)?.optString("ph") ?: answer.toString()
        if (ph.length != 8) throw IOException("A Mega não devolveu o link (resposta: ${ph.take(40)}).")
        exported[n.h] = ph
        if (n.t == 1) saveShareKey(n.h, shareKeys[n.h], ph)
        return link(n)
    }

    override suspend fun stopSharing(file: CloudFile) {
        ensure()
        val n = node(file)
        if (n.t == 1) api.call(
            JSONObject().put("a", "s2").put("n", n.h).put("s", JSONArray().put(JSONObject().put("u", "EXP").put("r", "")))
        ) else api.call(JSONObject().put("a", "l").put("n", n.h).put("d", 1))
        exported.remove(n.h)
        if (n.t == 1) {
            saveShareKey(n.h, null)
            outShares[n.h]?.remove("EXP")
            // Sem contatos, o próximo link usa uma chave nova.
            if (!withContacts(n.h)) shareKeys = shareKeys - n.h
        }
    }
}
