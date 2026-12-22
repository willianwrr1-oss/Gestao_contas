package com.willian.nuvem.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.willian.nuvem.Nuvem
import org.json.JSONArray
import org.json.JSONObject

data class Recent(val accountId: String, val file: CloudFile, val at: Long)

/** Últimos 40 arquivos abertos neste aparelho. */
object Recents {
    private const val KEY = "recents"
    var items by mutableStateOf(listOf<Recent>())
        private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        items = runCatching {
            val a = JSONArray(Nuvem.prefs.getString(KEY, "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Recent(
                    o.getString("acc"),
                    CloudFile(
                        o.getString("id"), o.getString("name"), false, o.optLong("size", -1L),
                        o.optLong("mod"), o.optString("mime"), o.optString("thumb").ifEmpty { null }
                    ),
                    o.optLong("at")
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Relê do disco (depois de importar configurações). */
    fun reload() {
        loaded = false
        load()
    }

    fun add(accountId: String, f: CloudFile) {
        load()
        val rest = items.filterNot { it.accountId == accountId && it.file.id == f.id }
        save((listOf(Recent(accountId, f, System.currentTimeMillis())) + rest).take(40))
    }

    fun clear() = save(emptyList())

    private fun save(list: List<Recent>) {
        items = list
        val a = JSONArray()
        list.forEach { r ->
            a.put(
                JSONObject().put("acc", r.accountId).put("id", r.file.id).put("name", r.file.name)
                    .put("size", r.file.size).put("mod", r.file.modified).put("mime", r.file.mime)
                    .put("thumb", r.file.thumb ?: "").put("at", r.at)
            )
        }
        Nuvem.prefs.edit().putString(KEY, a.toString()).apply()
    }
}
