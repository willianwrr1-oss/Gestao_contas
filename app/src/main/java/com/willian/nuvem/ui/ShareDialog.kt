package com.willian.nuvem.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.History
import com.willian.nuvem.data.Provider
import com.willian.nuvem.provider.ShareInfo
import com.willian.nuvem.provider.ShareRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Item escolhido no menu Compartilhar; a janela é aberta por cima de qualquer tela. */
object ShareTarget {
    var current by mutableStateOf<Pair<Account, CloudFile>?>(null)
}

@Composable
fun ShareMenuItem(account: Account, f: CloudFile, onDone: () -> Unit) {
    if (account.provider == Provider.LOCAL) return
    DropdownMenuItem(
        text = { Text("Compartilhar") },
        leadingIcon = { Icon(Icons.Filled.Share, null) },
        onClick = { onDone(); ShareTarget.current = account to f }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareDialog(account: Account, file: CloudFile, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<ShareInfo?>(null) }
    var role by remember { mutableStateOf(ShareRole.VIEW) }
    var roles by remember { mutableStateOf(listOf(ShareRole.VIEW)) }
    var canInvite by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var inviteRole by remember { mutableStateOf(ShareRole.VIEW) }
    var busy by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun attempt(block: suspend () -> Unit) {
        busy = true
        note = null
        error = null
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = History.reason(e)
            // Se a troca de permissão falhou, volta a mostrar a que está valendo.
            info?.let { if (it.active) role = it.role }
        } finally {
            busy = false
        }
    }

    fun run(block: suspend () -> Unit) {
        if (!busy) scope.launch { attempt(block) }
    }

    fun show(i: ShareInfo) {
        info = i
        role = i.role
    }

    LaunchedEffect(Unit) {
        attempt {
            val p = Nuvem.provider(account)
            roles = p.shareRoles
            canInvite = p.canInvite
            show(p.shareInfo(file))
        }
    }

    AlertDialog(
        // Fechar no meio de um pedido deixaria a pessoa sem saber se o link foi criado.
        onDismissRequest = { if (!busy || info == null) onClose() },
        title = { Text("Compartilhar") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                info?.let { i ->
                    Text(
                        if (i.active) "Qualquer pessoa com o link tem acesso" + (if (file.isFolder) " a tudo que está na pasta." else ".")
                        else "Ainda não há link. Ao criar, qualquer pessoa com ele terá acesso" +
                            (if (file.isFolder) " a tudo que está na pasta." else ".")
                    )
                    i.note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (roles.size > 1) RoleChips(roles, role, !busy) { r ->
                        role = r
                        if (i.active && r != i.role) run {
                            show(Nuvem.provider(account).shareLink(file, r))
                            note = "Permissão alterada. Confira o link: ele pode ter mudado."
                        }
                    }
                    val link = i.link
                    if (link != null) {
                        SelectionContainer { Text(link, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = {
                                clipboard.setText(AnnotatedString(link))
                                note = "Link copiado."
                            }) { Text("Copiar") }
                            OutlinedButton(enabled = !busy, onClick = {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                                ctx.startActivity(Intent.createChooser(send, "Enviar link"))
                            }) { Text("Enviar") }
                        }
                    }
                    if (!i.active) Button(enabled = !busy, onClick = {
                        run {
                            show(Nuvem.provider(account).shareLink(file, role))
                            note = "Link criado."
                        }
                    }) { Text("Criar link") }
                    else TextButton(enabled = !busy, onClick = {
                        run {
                            val p = Nuvem.provider(account)
                            p.stopSharing(file)
                            show(p.shareInfo(file))
                            note = "O link deixou de funcionar."
                        }
                    }) { Text("Parar de compartilhar o link", color = MaterialTheme.colorScheme.error) }

                    if (canInvite) {
                        HorizontalDivider()
                        Text("Convidar uma pessoa")
                        OutlinedTextField(
                            value = email, onValueChange = { email = it }, singleLine = true, enabled = !busy,
                            label = { Text("E-mail") }, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                        )
                        RoleChips(roles, inviteRole, !busy) { inviteRole = it }
                        val to = email.trim()
                        OutlinedButton(enabled = !busy && to.contains('@') && to.contains('.'), onClick = {
                            run {
                                Nuvem.provider(account).invite(file, to, inviteRole)
                                email = ""
                                note = "Convite enviado para $to."
                            }
                        }) { Text("Convidar") }
                    }
                }
                note?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onClose, enabled = !busy || info == null) { Text("Fechar") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoleChips(roles: List<ShareRole>, selected: ShareRole, enabled: Boolean, onSelect: (ShareRole) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        roles.forEach { r ->
            FilterChip(selected = r == selected, enabled = enabled, onClick = { onSelect(r) }, label = { Text(r.label) })
        }
    }
}
