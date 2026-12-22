package com.willian.nuvem.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.willian.nuvem.Nuvem
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.crypto.AEADBadTagException

/**
 * Exporta e importa contas (com o login), etiquetas e preferências.
 * A senha das contas nunca é guardada pelo app, então também não vai no arquivo.
 */
object Backup {
    private const val MAX_BYTES = 8 * 1024 * 1024

    private fun sp(name: String): SharedPreferences = Nuvem.app.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** Grava o arquivo em [uri] e devolve quantas contas foram incluídas. */
    fun export(uri: Uri, password: String): Int {
        val accounts = JSONArray()
        val labels = Nuvem.accounts.labels.value
        for (a in Nuvem.accounts.flow.value) {
            val secret = Nuvem.accounts.secret(a.id) ?: continue
            accounts.put(
                JSONObject().put("id", a.id).put("provider", a.provider.name).put("name", a.name)
                    .put("email", a.email).put("label", labels[a.id] ?: "").put("secret", secret)
            )
        }
        val update = sp("update")
        val json = JSONObject()
            .put("version", 1)
            .put("accounts", accounts)
            .put("localLabel", labels[LOCAL_ACCOUNT.id] ?: "")
            .put("ui", dump(sp("ui")))
            .put("positions", dump(sp("positions")))
            .put(
                "update", JSONObject().put("mode", update.getInt("mode", 0))
                    .put("hour", update.getInt("hour", 9)).put("minute", update.getInt("minute", 0))
            )
        val data = BackupCrypto.seal(json.toString().toByteArray(Charsets.UTF_8), password)
        val out = Nuvem.app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Não foi possível criar o arquivo.")
        out.use { it.write(data) }
        return accounts.length()
    }

    /** Lê o arquivo e junta com o que já existe. Devolve quantas contas foram restauradas. */
    fun import(uri: Uri, password: String): Int {
        val bytes = ByteArrayOutputStream()
        (Nuvem.app.contentResolver.openInputStream(uri) ?: throw IOException("Não foi possível ler o arquivo.")).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                bytes.write(buf, 0, n)
                if (bytes.size() > MAX_BYTES) throw IOException("Este não é um arquivo de configurações do Next Drive.")
            }
        }
        val plain = try {
            BackupCrypto.open(bytes.toByteArray(), password)
        } catch (e: AEADBadTagException) {
            throw IOException("Senha incorreta ou arquivo danificado.")
        }
        val json = JSONObject(String(plain, Charsets.UTF_8))
        if (json.optInt("version") != 1) throw IOException("Arquivo de uma versão mais nova do app. Atualize e tente de novo.")

        // id do arquivo -> id usado neste aparelho (quando a conta já existe aqui)
        val ids = HashMap<String, String>()
        val arr = json.getJSONArray("accounts")
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val provider = Provider.valueOf(o.getString("provider"))
            val email = o.optString("email")
            val oldId = o.getString("id")
            val existing = Nuvem.accounts.flow.value.firstOrNull {
                it.id == oldId || (it.provider == provider && email.isNotEmpty() && it.email.equals(email, true))
            }
            val id = existing?.id ?: oldId
            ids[oldId] = id
            Nuvem.accounts.upsert(Account(id, provider, o.optString("name"), email), o.getString("secret"))
            o.optString("label").takeIf { it.isNotBlank() }?.let { Nuvem.accounts.setLabel(id, it) }
            Nuvem.forget(id)
        }
        json.optString("localLabel").takeIf { it.isNotBlank() }?.let { Nuvem.accounts.setLabel(LOCAL_ACCOUNT.id, it) }

        val ui = json.getJSONObject("ui")
        for (key in listOf("recents", "favorites")) ui.optJSONObject(key)?.let { entry ->
            val list = JSONArray(entry.getString("v"))
            for (i in 0 until list.length()) {
                val r = list.getJSONObject(i)
                ids[r.getString("acc")]?.let { r.put("acc", it) }
            }
            entry.put("v", list.toString())
        }
        restore(sp("ui"), ui) { it }
        restore(sp("positions"), json.getJSONObject("positions")) { key ->
            val old = key.substringBefore('|')
            (ids[old] ?: old) + "|" + key.substringAfter('|')
        }
        val u = json.getJSONObject("update")
        sp("update").edit().putInt("mode", u.optInt("mode")).putInt("hour", u.optInt("hour", 9))
            .putInt("minute", u.optInt("minute")).commit()
        return arr.length()
    }

    // Guarda o tipo de cada preferência para devolver exatamente igual.
    private fun dump(p: SharedPreferences): JSONObject {
        val o = JSONObject()
        for ((k, v) in p.all) {
            val type = when (v) {
                is Boolean -> "b"
                is Int -> "i"
                is Long -> "l"
                is Float -> "f"
                is String -> "s"
                else -> continue
            }
            o.put(k, JSONObject().put("t", type).put("v", v))
        }
        return o
    }

    private fun restore(p: SharedPreferences, o: JSONObject, mapKey: (String) -> String) {
        val e = p.edit()
        for (k in o.keys()) {
            val item = o.getJSONObject(k)
            val key = mapKey(k)
            when (item.getString("t")) {
                "b" -> e.putBoolean(key, item.getBoolean("v"))
                "i" -> e.putInt(key, item.getInt("v"))
                "l" -> e.putLong(key, item.getLong("v"))
                "f" -> e.putFloat(key, item.getDouble("v").toFloat())
                "s" -> e.putString(key, item.getString("v"))
            }
        }
        e.commit()
    }
}
