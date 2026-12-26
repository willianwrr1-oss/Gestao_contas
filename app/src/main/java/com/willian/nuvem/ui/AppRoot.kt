package com.willian.nuvem.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.willian.nuvem.update.UpdateManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.FileKind
import com.willian.nuvem.data.FileTypes
import com.willian.nuvem.data.Provider
import com.willian.nuvem.data.Recents

@Composable
fun AppRoot(
    vm: AppViewModel,
    onAdd: (Provider) -> Unit,
    onExport: (String) -> Unit,
    onPickBackup: () -> Unit
) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snack.showSnackbar(it)
            vm.message = null
        }
    }
    // Busca automática de atualização: ao abrir o app e ao voltar para ele (só se estiver na hora).
    LifecycleEventEffect(Lifecycle.Event.ON_START) { UpdateManager.autoCheckIfDue() }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (val s = vm.nav.last()) {
            is Screen.Home -> HomeScreen(vm, onAdd)
            is Screen.Browser -> BrowserScreen(
                ctl = vm.browser(s.account),
                onExit = { vm.pop() },
                onOpen = { vm.push(Screen.Viewer(s.account, it)) },
                onTrash = { vm.push(Screen.Trash(s.account)) },
                onHistory = { vm.push(Screen.History) },
                onReLogin = if (s.account.provider == Provider.GOOGLE || s.account.provider == Provider.ONEDRIVE) {
                    { onAdd(s.account.provider) }
                } else null
            )
            is Screen.Update -> UpdateScreen(onBack = { vm.pop() })
            is Screen.Backup -> BackupScreen(vm, onBack = { vm.pop() }, onExport = onExport, onPickFile = onPickBackup)
            is Screen.History -> HistoryScreen(onBack = { vm.pop() })
            is Screen.Recent -> RecentScreen(onBack = { vm.pop() }, onOpen = { a, f -> vm.push(Screen.Viewer(a, f)) })
            is Screen.Favorites -> FavoritesScreen(
                category = s.category,
                onBack = { vm.pop() },
                onCategory = { vm.push(Screen.Favorites(it)) },
                onOpen = { a, f -> vm.push(Screen.Viewer(a, f)) }
            )
            is Screen.Trash -> TrashScreen(
                account = s.account,
                onBack = { vm.pop() },
                onChanged = { vm.browser(s.account).let { c -> c.load(); c.loadQuota() } },
                onMessage = { vm.message = it }
            )
            is Screen.Editor -> {
                val ctl = vm.browser(s.account)
                // Só oferece "mesma pasta" quando a foto está de fato na pasta aberta (não em Recentes ou busca).
                val inFolder = remember(s.file.id) { ctl.searchResults == null && ctl.items.any { it.id == s.file.id } }
                EditorScreen(
                    account = s.account,
                    file = s.file,
                    folderId = ctl.currentId,
                    canSaveInFolder = inFolder,
                    onClose = { vm.pop() },
                    onSaved = {
                        if (inFolder) ctl.load()
                        vm.pop()
                    },
                    onMessage = { vm.message = it }
                )
            }
            is Screen.Viewer -> {
                val files = remember(s.file.id) { vm.browser(s.account).visible.filter { !it.isFolder } }
                // Fotos e vídeos navegam só entre si; os demais formatos, entre todos os arquivos.
                val media = files.filter { isMedia(it) }
                val list = if (isMedia(s.file)) media else files
                val idx = list.indexOfFirst { it.id == s.file.id }
                fun open(f: CloudFile) = vm.replaceTop(Screen.Viewer(s.account, f))
                fun go(i: Int): (() -> Unit)? =
                    if (idx < 0) null else list.getOrNull(i)?.let { f -> { open(f) } }
                val nextPhoto: (() -> Unit)? =
                    if (idx < 0) null else list.drop(idx + 1).firstOrNull { FileTypes.kind(it) == FileKind.IMAGE }
                        ?.let { f -> { open(f) } }
                LaunchedEffect(s.file.id) { Recents.add(s.account.id, s.file) }
                key(s.file.id) {
                    ViewerScreen(
                        account = s.account,
                        file = s.file,
                        onBack = { vm.pop() },
                        onMessage = { vm.message = it },
                        position = if (idx >= 0) "${idx + 1}/${list.size}" else null,
                        onPrev = go(idx - 1),
                        onNext = go(idx + 1),
                        strip = if (isMedia(s.file) && idx >= 0 && list.size > 1) list else emptyList(),
                        onSelect = { open(it) },
                        onSlideNext = nextPhoto,
                        // GIF fica de fora para não perder a animação.
                        onEdit = if (FileTypes.kind(s.file) == FileKind.IMAGE && FileTypes.ext(s.file.name) != "gif") {
                            { vm.push(Screen.Editor(s.account, s.file)) }
                        } else null
                    )
                }
            }
        }
        ShareTarget.current?.let { (account, file) ->
            key(account.id, file.id) { ShareDialog(account, file) { ShareTarget.current = null } }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp))
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter).statusBarsPadding())
    }
}

private fun isMedia(f: CloudFile): Boolean =
    FileTypes.kind(f).let { it == FileKind.IMAGE || it == FileKind.VIDEO }
