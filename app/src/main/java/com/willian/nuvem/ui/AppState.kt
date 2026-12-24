package com.willian.nuvem.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.Backup
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.Downloader
import com.willian.nuvem.data.FileKind
import com.willian.nuvem.data.FileTypes
import com.willian.nuvem.data.History
import com.willian.nuvem.data.Provider
import com.willian.nuvem.data.SendStatus
import com.willian.nuvem.data.Quota
import com.willian.nuvem.data.Recents
import com.willian.nuvem.data.FavCategory
import com.willian.nuvem.data.Favorites as FavoriteStore
import com.willian.nuvem.provider.MegaApi
import com.willian.nuvem.update.UpdateManager
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthState

sealed interface Screen {
    data object Home : Screen
    data class Browser(val account: Account) : Screen
    data class Trash(val account: Account) : Screen
    data class Viewer(val account: Account, val file: CloudFile) : Screen
    data object Update : Screen
    data object Recent : Screen
    data class Favorites(val category: FavCategory? = null) : Screen
    data object Backup : Screen
    data object History : Screen
    data class Editor(val account: Account, val file: CloudFile) : Screen
}

enum class SortBy(val label: String) {
    NAME_ASC("Nome (A–Z)"),
    NAME_DESC("Nome (Z–A)"),
    DATE_NEW("Data (mais recente)"),
    DATE_OLD("Data (mais antiga)"),
    SIZE_BIG("Tamanho (maior)")
}

/** Lista ou ícones em 3 tamanhos. */
enum class ViewMode(val label: String, val cell: Int, val px: Int, val icon: Int) {
    LIST("Lista", 0, 96, 0),
    GRID_S("Pequenos", 96, 256, 40),
    GRID_M("Médios", 140, 400, 56),
    GRID_L("Grandes", 200, 640, 80)
}

/** Filtro por tipo de arquivo. Pastas continuam visíveis para não travar a navegação. */
enum class TypeFilter(val label: String, private val kinds: Set<FileKind>) {
    ALL("Tudo", emptySet()),
    PHOTOS("Fotos", setOf(FileKind.IMAGE)),
    VIDEOS("Vídeos", setOf(FileKind.VIDEO)),
    DOCS("Documentos", setOf(FileKind.PDF, FileKind.TEXT, FileKind.DOCX, FileKind.XLSX, FileKind.PPTX)),
    AUDIO("Áudios", setOf(FileKind.AUDIO)),
    OTHER("Outros", setOf(FileKind.OTHER));

    fun matches(f: CloudFile) = this == ALL || f.isFolder || FileTypes.kind(f) in kinds
}

data class Transfer(val label: String, val progress: Float?)

/** Estado de navegação de uma conta: pasta atual, lista, busca, envio e download. */
class BrowserController(val account: Account, private val scope: CoroutineScope) {
    private val provider get() = Nuvem.provider(account)

    var started = false
    var stack by mutableStateOf(listOf<CloudFile>())
    var items by mutableStateOf(listOf<CloudFile>())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var searchResults by mutableStateOf<List<CloudFile>?>(null)
    var sort by mutableStateOf(
        runCatching { SortBy.valueOf(Nuvem.prefs.getString("sort", "")!!) }.getOrDefault(SortBy.NAME_ASC)
    )
        private set
    var viewMode by mutableStateOf(
        runCatching { ViewMode.valueOf(Nuvem.prefs.getString("view", "")!!) }.getOrDefault(ViewMode.LIST)
    )
        private set
    var transfer by mutableStateOf<Transfer?>(null)
    var filter by mutableStateOf(TypeFilter.ALL)
    var quota by mutableStateOf<Quota?>(null)
    var onMessage: (String) -> Unit = {}

    private var job: Job? = null
    private var searchJob: Job? = null

    val currentId: String? get() = stack.lastOrNull()?.id

    fun changeSort(s: SortBy) {
        sort = s
        Nuvem.prefs.edit().putString("sort", s.name).apply()
    }

    fun changeView(v: ViewMode) {
        viewMode = v
        Nuvem.prefs.edit().putString("view", v.name).apply()
    }

    /** Filtrada e ordenada só quando a pasta, a busca ou a ordem mudam (não a cada redesenho da tela). */
    val visible: List<CloudFile> by derivedStateOf {
            val base = searchResults
                ?: if (query.isBlank()) items else items.filter { it.name.contains(query.trim(), ignoreCase = true) }
            val cmp: Comparator<CloudFile> = when (sort) {
                SortBy.NAME_ASC -> Comparator<CloudFile> { x, y -> naturalCompare(x.name, y.name) }
                SortBy.NAME_DESC -> Comparator<CloudFile> { x, y -> naturalCompare(y.name, x.name) }
                SortBy.DATE_NEW -> compareByDescending<CloudFile> { it.modified }
                SortBy.DATE_OLD -> compareBy<CloudFile> { it.modified }
                SortBy.SIZE_BIG -> compareByDescending<CloudFile> { it.size }
            }
            base.filter { filter.matches(it) }.sortedWith(compareByDescending<CloudFile> { it.isFolder }.then(cmp))
    }

    /** Última lista lida de cada pasta: voltar ou reabrir aparece na hora, e a atualização vem por trás. */
    private val folderCache = HashMap<String, List<CloudFile>>()

    /** Posição da rolagem: fica guardada aqui para sobreviver à troca de tela (abrir arquivo e voltar). */
    val gridState = androidx.compose.foundation.lazy.grid.LazyGridState()

    private class ScrollPos(val index: Int, val offset: Int)

    /** Posição de rolagem de cada pasta da trilha, para voltar exatamente onde estava. */
    private val savedPos = mutableMapOf<Int, ScrollPos>()
    private var pendingRestore: ScrollPos? = null

    private fun savePos() {
        savedPos[stack.size] = ScrollPos(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
    }

    private fun prepareRestore() {
        savedPos.keys.removeAll { it > stack.size }
        pendingRestore = savedPos[stack.size]
    }

    private fun toTop() {
        scope.launch { gridState.scrollToItem(0) }
    }

    fun load() {
        job?.cancel()
        job = scope.launch {
            val folder = currentId
            val key = folder.orEmpty()
            val cached = folderCache[key]
            // Nunca mostra o conteúdo da pasta anterior enquanto a nova carrega.
            items = cached.orEmpty()
            loading = true
            error = null
            if (cached != null) restoreScroll()
            try {
                val fresh = provider.list(folder)
                folderCache[key] = fresh
                items = fresh
                restoreScroll()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (cached == null) error = e.message ?: e.toString()
                else onMessage("Não foi possível atualizar: ${e.message}")
            }
            loading = false
        }
    }

    /** Botão Atualizar: força a leitura na nuvem, em vez de aproveitar a última lista lida. */
    fun refresh() {
        scope.launch {
            loading = true
            val note = try {
                provider.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Não foi possível atualizar: ${e.message}"
            }
            load()
            loadQuota()
            note?.let { onMessage(it) }
        }
    }

    /** Roda à parte: a rolagem só acontece depois que a lista aparece e não pode segurar a atualização. */
    private fun restoreScroll() {
        val p = pendingRestore ?: return
        pendingRestore = null
        scope.launch { gridState.scrollToItem(p.index, p.offset) }
    }

    fun loadQuota() {
        scope.launch { quota = runCatching { provider.quota() }.getOrNull() }
    }

    fun enter(f: CloudFile) {
        clearSearch()
        savePos()
        pendingRestore = null
        stack = stack + f
        toTop()
        load()
    }

    fun goTo(depth: Int) {
        clearSearch()
        stack = stack.take(depth)
        prepareRestore()
        if (pendingRestore == null) toTop()
        load()
    }

    /** Volta um nível. Retorna false se já está na raiz (então a tela deve sair). */
    fun up(): Boolean {
        if (query.isNotEmpty() || searchResults != null) {
            clearSearch()
            return true
        }
        if (stack.isEmpty()) return false
        stack = stack.dropLast(1)
        prepareRestore()
        if (pendingRestore == null) toTop()
        load()
        return true
    }

    fun clearSearch() {
        searchJob?.cancel()
        query = ""
        searchResults = null
    }

    fun search(q: String) {
        query = q
        searchJob?.cancel()
        searchResults = null
        if (q.isBlank()) return
        searchJob = scope.launch {
            delay(500)
            loading = true
            try {
                searchResults = provider.search(q.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Busca: ${e.message}")
            }
            loading = false
        }
    }

    fun trash(f: CloudFile) {
        scope.launch {
            try {
                provider.trash(f)
                FavoriteStore.remove(account.id, f.id)
                onMessage(if (account.provider == Provider.ONEDRIVE) "Movido para a lixeira do OneDrive." else "Movido para a lixeira.")
                items = items.filter { it.id != f.id }
                folderCache.keys.toList().forEach { k ->
                    folderCache[k] = folderCache.getValue(k).filter { it.id != f.id }
                }
                searchResults = searchResults?.filter { it.id != f.id }
                loadQuota()
            } catch (e: Exception) {
                onMessage("Não foi possível excluir: ${e.message}")
            }
        }
    }

    fun mkdir(name: String) {
        scope.launch {
            // Guarda a pasta onde o pedido foi feito e mostra a barra de andamento enquanto a nuvem responde.
            val parent = currentId
            val busy = Transfer("Criando pasta “${name.trim()}”…", null)
            if (transfer == null) transfer = busy
            try {
                provider.createFolder(parent, name.trim())
                onMessage("Pasta criada: ${name.trim()}")
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Não foi possível criar a pasta: ${e.message}")
            } finally {
                if (transfer === busy) transfer = null
            }
        }
    }

    /** Nome e tamanho informados pelo celular; se ele não souber, o tamanho fica -1. */
    private fun describe(uri: Uri): Pair<String, Long> = runCatching {
        var name = "arquivo"
        var size = -1L
        Nuvem.app.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) name = c.getString(ni) ?: name
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        name to size
    }.getOrDefault((uri.lastPathSegment ?: "arquivo") to -1L)

    /** Envia a fila toda: arquivo com erro vai para o Histórico e não impede os próximos. */
    fun upload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        // O destino é fixado agora: navegar por outras pastas durante o envio não muda para onde os arquivos vão.
        val parent = currentId
        val folder = stack.lastOrNull()?.name ?: "Início"
        val where = if (account.provider == Provider.LOCAL) account.provider.label
            else "${account.provider.label} (${account.email})"
        scope.launch {
            val total = uris.size
            transfer = Transfer("Preparando o envio…", null)
            try {
                val info = withContext(Dispatchers.IO) { uris.map { describe(it) } }
                val ids = History.enqueue(info, where, folder)
                val failures = History.sendEach(ids, uris) { i, uri, failed ->
                    val name = info[i].first
                    val label = "Enviando ${i + 1}/$total" + (if (failed > 0) " ($failed com erro)" else "") + ": $name"
                    transfer = Transfer(label, 0f)
                    sendOne(uri, name, info[i].second, parent, ids[i]) { transfer = Transfer(label, it) }
                }
                onMessage(
                    when {
                        failures == 0 && total == 1 -> "Arquivo enviado."
                        failures == 0 -> "$total arquivos enviados."
                        else -> "${total - failures} de $total enviados. $failures com erro: veja o motivo no Histórico."
                    }
                )
            } finally {
                transfer = null
            }
            load()
            loadQuota()
        }
    }

    private suspend fun sendOne(
        uri: Uri, name: String, knownSize: Long, parent: String?, id: Long, onProgress: (Float?) -> Unit
    ) {
        val cr = Nuvem.app.contentResolver
        var tmp: File? = null
        try {
            val size: Long
            val source = withContext(Dispatchers.IO) {
                cr.openInputStream(uri) ?: throw IOException("Não foi possível abrir o arquivo.")
            }
            val input = if (knownSize >= 0) {
                size = knownSize
                source
            } else {
                // Sem tamanho conhecido, copia antes para medir.
                val copy = withContext(Dispatchers.IO) {
                    File.createTempFile("envio", null, Nuvem.app.cacheDir).also { f ->
                        tmp = f
                        source.use { s -> f.outputStream().use { o -> s.copyTo(o) } }
                    }
                }
                size = copy.length()
                History.set(id, SendStatus.SENDING, size = size)
                copy.inputStream()
            }
            input.use {
                provider.upload(parent, name, size, FileTypes.mime(name), it) { sent ->
                    onProgress(if (size > 0) sent.toFloat() / size else null)
                }
            }
        } finally {
            tmp?.delete()
        }
    }

    fun download(f: CloudFile) {
        scope.launch {
            val label = "Baixando ${f.name}"
            transfer = Transfer(label, 0f)
            try {
                Downloader.save(provider, f) { transfer = Transfer(label, it) }
                onMessage("Salvo em Downloads/Nuvem.")
            } catch (e: Exception) {
                onMessage("Falha ao baixar: ${e.message}")
            }
            transfer = null
        }
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    init { History.load() }

    val nav = mutableStateListOf<Screen>(Screen.Home)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var themeMode by mutableIntStateOf(Nuvem.prefs.getInt("theme", 0))
        private set

    private val browsers = HashMap<String, BrowserController>()

    fun browser(a: Account): BrowserController = browsers.getOrPut(a.id) {
        BrowserController(a, viewModelScope).also { it.onMessage = { m -> message = m } }
    }

    fun replaceTop(s: Screen) {
        nav[nav.lastIndex] = s
    }

    fun push(s: Screen) {
        nav.add(s)
    }

    fun pop() {
        if (nav.size > 1) nav.removeAt(nav.lastIndex)
    }

    var lockOn by mutableStateOf(Nuvem.prefs.getBoolean("lock", true))
        private set

    fun toggleLock() {
        lockOn = !lockOn
        Nuvem.prefs.edit().putBoolean("lock", lockOn).apply()
        message = if (lockOn) "Bloqueio por digital/senha ativado." else "Bloqueio por digital/senha desativado."
    }

    fun cycleTheme() {
        themeMode = if (themeMode == 1) 0 else 1
        Nuvem.prefs.edit().putInt("theme", themeMode).apply()
    }

    // ---- exportar / importar configurações ----

    /** Senha digitada para exportar; fica só na memória até o usuário escolher onde salvar. */
    private var exportPassword: String? = null

    /** Arquivo escolhido para importar, aguardando a senha. */
    var importUri by mutableStateOf<Uri?>(null)

    fun prepareExport(password: String) {
        exportPassword = password
    }

    fun exportBackup(uri: Uri?) {
        val password = exportPassword
        exportPassword = null
        if (uri == null) return
        if (password == null) {
            message = "A exportação foi interrompida. Tente de novo."
            return
        }
        viewModelScope.launch {
            busy = true
            message = try {
                val n = withContext(Dispatchers.IO) { Backup.export(uri, password) }
                "Arquivo salvo com $n conta(s)."
            } catch (e: Exception) {
                "Falha ao exportar: ${e.message}"
            }
            busy = false
        }
    }

    fun importBackup(password: String) {
        val uri = importUri ?: return
        importUri = null
        viewModelScope.launch {
            busy = true
            message = try {
                val n = withContext(Dispatchers.IO) { Backup.import(uri, password) }
                "Configurações restauradas: $n conta(s)."
            } catch (e: Exception) {
                "Falha ao importar: ${e.message}"
            }
            browsers.clear()
            themeMode = Nuvem.prefs.getInt("theme", 0)
            lockOn = Nuvem.prefs.getBoolean("lock", true)
            Recents.reload()
            FavoriteStore.reload()
            UpdateManager.init(Nuvem.app)
            busy = false
        }
    }

    fun removeAccount(a: Account) {
        browsers.remove(a.id)
        Nuvem.forget(a.id)
        Nuvem.accounts.remove(a.id)
        while (nav.size > 1) nav.removeAt(nav.lastIndex)
    }

    /** Conclui o login OAuth (Google ou Microsoft): descobre quem é a conta e a cadastra. */
    fun finishOAuth(p: Provider, state: AuthState) {
        viewModelScope.launch {
            busy = true
            val id = UUID.randomUUID().toString().replace("-", "")
            try {
                val json = state.jsonSerializeString()
                val temp = Account(id, p, p.label, "")
                Nuvem.accounts.upsert(temp, json)
                val (name, email) = Nuvem.provider(temp).identity()
                val existing = Nuvem.accounts.flow.value
                    .firstOrNull { it.provider == p && it.email.equals(email, true) && it.id != id }
                if (existing != null) {
                    Nuvem.accounts.setSecret(existing.id, json)
                    Nuvem.forget(existing.id)
                    Nuvem.forget(id)
                    Nuvem.accounts.remove(id)
                    message = "Essa conta já estava cadastrada. Login renovado."
                    browsers[existing.id]?.let { it.load(); it.loadQuota() }
                } else {
                    Nuvem.accounts.upsert(Account(id, p, name, email), null)
                    message = "Conta adicionada: $email"
                }
            } catch (e: Exception) {
                Nuvem.forget(id)
                Nuvem.accounts.remove(id)
                message = "Não foi possível entrar: ${e.message}"
            }
            busy = false
        }
    }

    fun addMega(email: String, password: String, mfa: String?) {
        viewModelScope.launch {
            busy = true
            try {
                val s = MegaApi(Nuvem.http).login(email, password, mfa)
                val existing = Nuvem.accounts.flow.value
                    .firstOrNull { it.provider == Provider.MEGA && it.email.equals(s.email, true) }
                if (existing != null) {
                    Nuvem.accounts.setSecret(existing.id, s.toJson())
                    Nuvem.forget(existing.id)
                    message = "Essa conta já estava cadastrada. Login renovado."
                } else {
                    val id = UUID.randomUUID().toString().replace("-", "")
                    Nuvem.accounts.upsert(Account(id, Provider.MEGA, s.email, s.email), s.toJson())
                    message = "Conta Mega adicionada: ${s.email}"
                }
            } catch (e: Exception) {
                message = e.message ?: "Não foi possível entrar na Mega."
            }
            busy = false
        }
    }
}

fun Context.findActivity(): android.app.Activity? {
    var c = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}

/** Ordem "natural": números dentro do nome contam pelo valor (2 antes de 10) e maiúsculas não importam. */
fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}
