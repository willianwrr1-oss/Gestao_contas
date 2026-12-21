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
import com.willian.nuvem.data.Provider

@Composable
fun AppRoot(vm: AppViewModel, onAdd: (Provider) -> Unit) {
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
                onReLogin = if (s.account.provider == Provider.GOOGLE || s.account.provider == Provider.ONEDRIVE) {
                    { onAdd(s.account.provider) }
                } else null
            )
            is Screen.Update -> UpdateScreen(onBack = { vm.pop() })
            is Screen.Trash -> TrashScreen(
                account = s.account,
                onBack = { vm.pop() },
                onChanged = { vm.browser(s.account).let { c -> c.load(); c.loadQuota() } },
                onMessage = { vm.message = it }
            )
            is Screen.Viewer -> {
                val files = remember(s.file.id) { vm.browser(s.account).visible.filter { !it.isFolder } }
                val idx = files.indexOfFirst { it.id == s.file.id }
                fun go(i: Int): (() -> Unit)? =
                    if (idx < 0) null else files.getOrNull(i)?.let { f -> { vm.replaceTop(Screen.Viewer(s.account, f)) } }
                key(s.file.id) {
                    ViewerScreen(
                        account = s.account,
                        file = s.file,
                        onBack = { vm.pop() },
                        onMessage = { vm.message = it },
                        position = if (idx >= 0) "${idx + 1}/${files.size}" else null,
                        onPrev = go(idx - 1),
                        onNext = go(idx + 1)
                    )
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp))
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter).statusBarsPadding())
    }
}
