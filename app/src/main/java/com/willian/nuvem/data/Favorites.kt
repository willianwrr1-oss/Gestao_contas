package com.willian.nuvem.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.willian.nuvem.Nuvem
import org.json.JSONArray
import org.json.JSONObject

data class Favorite(val accountId: String, val file: CloudFile)

/** Categorias da tela de Favoritos; cada arquivo cai em uma, pelo tipo. */
enum class FavCategory(val label: String) {
    PHOTOS("Fotos"), VIDEOS("Vídeos"), MUSIC("Músicas"), DOCS("Documentos"), OTHER("Outros");

    companion object {
        fun of(f: CloudFile) = when (FileTypes.kind(f)) {
            FileKind.IMAGE -> PHOTOS
            FileKind.VIDEO -> VIDEOS
            FileKind.AUDIO -> MUSIC
            FileKind.PDF, FileKind.TEXT, FileKind.DOCX, FileKind.XLSX, FileKind.PPTX -> DOCS
            else -> OTHER
        }
    }
}

/** Atalhos para arquivos marcados com estrela. Nada é copiado nem movido. */
object Favorites {
    private const val KEY = "favorites"
    var items by mutableStateOf(listOf<Favorite>())
        private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        items = runCatching {
            val a = JSONArray(Nuvem.prefs.getString(KEY, "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Favorite(
                    o.getString("acc"),
                    CloudFile(
                        o.getString("id"), o.getString("name"), false, o.optLong("size", -1L),
                        o.optLong("mod"), o.optString("mime"), o.optString("thumb").ifEmpty { null }
                    )
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Relê do disco (depois de importar configurações). */
    fun reload() {
        loaded = false
        load()
    }

    fun has(accountId: String, fileId: String): Boolean {
        load()
        return items.any { it.accountId == accountId && it.file.id == fileId }
    }

    /** Marca ou desmarca. Devolve true se passou a ser favorito. */
    fun toggle(accountId: String, f: CloudFile): Boolean {
        if (has(accountId, f.id)) {
            remove(accountId, f.id)
            return false
        }
        save(listOf(Favorite(accountId, f)) + items)
        return true
    }

    fun remove(accountId: String, fileId: String) {
        load()
        save(items.filterNot { it.accountId == accountId && it.file.id == fileId })
    }

    private fun save(list: List<Favorite>) {
        items = list
        val a = JSONArray()
        list.forEach { r ->
            a.put(
                JSONObject().put("acc", r.accountId).put("id", r.file.id).put("name", r.file.name)
                    .put("size", r.file.size).put("mod", r.file.modified).put("mime", r.file.mime)
                    .put("thumb", r.file.thumb ?: "")
            )
        }
        Nuvem.prefs.edit().putString(KEY, a.toString()).apply()
    }
}
