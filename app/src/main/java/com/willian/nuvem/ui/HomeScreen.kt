package com.willian.nuvem.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings as SettingsIcon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.LOCAL_ACCOUNT
import com.willian.nuvem.data.Provider
import com.willian.nuvem.data.Quota
import com.willian.nuvem.data.fmtSize
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Cores do painel escuro da tela inicial (usadas também nos diálogos dela). */
private val Painel = darkColorScheme(
    primary = Color(0xFF8AA4FF),
    onPrimary = Color(0xFF0B1024),
    secondaryContainer = Color(0xFF2A3566),
    onSecondaryContainer = Color(0xFFE0E6FF),
    background = Color(0xFF0B1024),
    onBackground = Color(0xFFEEF1FF),
    surface = Color(0xFF0B1024),
    onSurface = Color(0xFFEEF1FF),
    surfaceVariant = Color(0xFF232C55),
    onSurfaceVariant = Color(0xFFAAB4DE),
    surfaceContainerLow = Color(0xFF141B38),
    surfaceContainer = Color(0xFF141B38),
    surfaceContainerHigh = Color(0xFF1A2244),
    surfaceContainerHighest = Color(0xFF222B55),
    outlineVariant = Color(0xFF232C55),
    error = Color(0xFFFFB4AB)
)

private fun accent(p: Provider): Color = when (p) {
    Provider.LOCAL -> Color(0xFFF2A632)
    Provider.GOOGLE -> Color(0xFF5B7CFF)
    Provider.ONEDRIVE -> Color(0xFF22BFAE)
    Provider.MEGA -> Color(0xFFEE6189)
}

/** Último espaço lido de cada conta, para o painel não "piscar" ao voltar para a tela. */
private val quotaCache = mutableStateMapOf<String, Quota>()

@Composable
fun HomeScreen(vm: AppViewModel, onAdd: (Provider) -> Unit) {
    DarkSystemBars()
    MaterialTheme(colorScheme = Painel) { Panel(vm, onAdd) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Panel(vm: AppViewModel, onAdd: (Provider) -> Unit) {
    val ctx = LocalContext.current
    val accounts by Nuvem.accounts.flow.collectAsStateWithLifecycle()
    val labels by Nuvem.accounts.labels.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var showMega by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Account?>(null) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var granted by remember { mutableStateOf(Environment.isExternalStorageManager()) }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) granted = Environment.isExternalStorageManager()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    val ordered = listOf(LOCAL_ACCOUNT) +
        listOf(Provider.GOOGLE, Provider.ONEDRIVE, Provider.MEGA).flatMap { p -> accounts.filter { it.provider == p } }

    LaunchedEffect(accounts, granted) {
        if (granted) launch { runCatching { Nuvem.local.quota() }.getOrNull()?.let { quotaCache[LOCAL_ACCOUNT.id] = it } }
        accounts.forEach { a ->
            launch { runCatching { Nuvem.provider(a).quota() }.getOrNull()?.let { quotaCache[a.id] = it } }
        }
    }

    fun openAccount(a: Account) {
        if (a.id != LOCAL_ACCOUNT.id || granted) vm.push(Screen.Browser(a))
        else ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Painel.background),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LogoMark()
                        Spacer(Modifier.width(10.dp))
                        Text("Next Drive", fontWeight = FontWeight.Bold)
                    }
                },
                actions = { IconButton(onClick = { vm.push(Screen.Update) }) { UpdateIconBadge() } }
            )
        },
        bottomBar = {
            Surface(color = Painel.surfaceContainer) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NavItem("Início", Icons.Filled.Home, true) { }
                    NavItem("Recentes", Icons.Filled.History) { vm.push(Screen.Recent) }
                    Box(
                        Modifier.size(56.dp).clip(CircleShape).background(Color(0xFF5B7CFF))
                            .clickable { showAdd = true },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.Add, "Adicionar conta", tint = Color.White, modifier = Modifier.size(30.dp)) }
                    NavItem("Lixeira", Icons.Filled.Delete) { showTrash = true }
                    NavItem("Ajustes", Icons.Filled.SettingsIcon) { showSettings = true }
                }
            }
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 16.dp)
        ) {
            item { Gauge(ordered) }
            items(ordered, key = { it.id }) { a ->
                AccountRow(
                    a = a,
                    quota = quotaCache[a.id],
                    label = labels[a.id],
                    needsPermission = a.id == LOCAL_ACCOUNT.id && !granted,
                    onOpen = { openAccount(a) },
                    onEdit = { editing = a },
                    onTrash = { vm.push(Screen.Trash(a)) },
                    onRemove = if (a.id == LOCAL_ACCOUNT.id) null else ({ removing = a })
                )
            }
            if (accounts.isEmpty()) {
                item {
                    Text(
                        "Toque em + para adicionar contas do Google Drive, OneDrive e Mega. Você pode ter várias do mesmo serviço.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                    TextButton(onClick = { vm.push(Screen.Backup) }) { Text("Importar configurações salvas") }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Adicionar conta") },
            text = {
                Column {
                    for (p in listOf(Provider.GOOGLE, Provider.ONEDRIVE, Provider.MEGA)) {
                        ListItem(
                            modifier = Modifier.clickable {
                                showAdd = false
                                if (p == Provider.MEGA) showMega = true else onAdd(p)
                            },
                            leadingContent = { IconBadge(providerIcon(p), accent(p), 40) },
                            headlineContent = { Text(p.label) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAdd = false }) { Text("Cancelar") } }
        )
    }

    if (showTrash) {
        AlertDialog(
            onDismissRequest = { showTrash = false },
            title = { Text("Lixeira de qual conta?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ordered.forEach { a ->
                        ListItem(
                            modifier = Modifier.clickable { showTrash = false; vm.push(Screen.Trash(a)) },
                            leadingContent = { IconBadge(providerIcon(a.provider), accent(a.provider), 40) },
                            headlineContent = { Text(accountName(a)) },
                            supportingContent = { Text(a.provider.label) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTrash = false }) { Text("Cancelar") } }
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Ajustes") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Bloqueio por digital ou senha", Modifier.weight(1f))
                        Switch(checked = vm.lockOn, onCheckedChange = { vm.toggleLock() })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Tema das outras telas")
                            Text(
                                "A tela inicial é sempre escura.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { vm.cycleTheme() }) {
                            Text(when (vm.themeMode) { 1 -> "Claro"; 2 -> "Escuro"; else -> "Automático" })
                        }
                    }
                    TextButton(onClick = { showSettings = false; vm.push(Screen.Update) }) { Text("Atualização do app") }
                    TextButton(onClick = { showSettings = false; vm.push(Screen.Backup) }) { Text("Exportar e importar configurações") }
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Fechar") } }
        )
    }

    if (showMega) MegaLoginDialog(
        onDismiss = { showMega = false },
        onLogin = { e, p, c -> showMega = false; vm.addMega(e, p, c) }
    )

    editing?.let { a ->
        LabelDialog(
            title = a.email.ifEmpty { a.name },
            initial = labels[a.id].orEmpty(),
            onDismiss = { editing = null },
            onSave = { Nuvem.accounts.setLabel(a.id, it); editing = null }
        )
    }

    removing?.let { a ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remover conta?") },
            text = { Text("A conta ${a.email.ifEmpty { a.name }} será removida deste app. Seus arquivos na nuvem não são apagados.") },
            confirmButton = {
                TextButton(onClick = { vm.removeAccount(a); quotaCache.remove(a.id); removing = null }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancelar") } }
        )
    }
}

private fun accountName(a: Account): String =
    if (a.id == LOCAL_ACCOUNT.id) "Este celular" else a.email.ifEmpty { a.name }.substringBefore("@")

/** Ícone do app em miniatura. */
@Composable
private fun LogoMark() {
    Canvas(Modifier.size(30.dp)) {
        val u = size.width / 108f
        drawRoundRect(Color(0xFF2A3A8C), cornerRadius = androidx.compose.ui.geometry.CornerRadius(28 * u))
        listOf(Color.White, Color(0xFF9DB4FF), Color(0xFF4FD1C0)).forEachIndexed { i, c ->
            drawRoundRect(
                c, topLeft = Offset(24 * u, (28 + 19 * i) * u), size = Size(60 * u, 15 * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(7 * u)
            )
        }
    }
}

/** Anel com o espaço somado de todas as contas, um trecho colorido para cada uma. */
@Composable
private fun Gauge(accounts: List<Account>) {
    val parts = accounts.mapNotNull { a -> quotaCache[a.id]?.takeIf { it.total > 0 }?.let { a.provider to it } }
    val total = parts.sumOf { it.second.total }
    val used = parts.sumOf { it.second.used }
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 17.dp.toPx()
                val arc = Size(size.width - w, size.height - w)
                val tl = Offset(w / 2, w / 2)
                drawArc(Color(0xFF1F2850), 0f, 360f, false, topLeft = tl, size = arc, style = Stroke(w))
                var start = -90f
                if (total > 0) parts.forEach { (p, q) ->
                    val sweep = (360.0 * q.used / total).toFloat().coerceIn(0f, 360f)
                    drawArc(accent(p), start, (sweep - 1f).coerceAtLeast(0f), false, topLeft = tl, size = arc, style = Stroke(w))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (total > 0) "${(100.0 * used / total).roundToInt()}%" else "…",
                    fontSize = 34.sp, fontWeight = FontWeight.Bold
                )
                if (total > 0) Text(
                    "${fmtSize(used)} de ${fmtSize(total)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AccountRow(
    a: Account,
    quota: Quota?,
    label: String?,
    needsPermission: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onTrash: () -> Unit,
    onRemove: (() -> Unit)?
) {
    var menu by remember { mutableStateOf(false) }
    val color = accent(a.provider)
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(5.dp).height(40.dp).clip(RoundedCornerShape(4.dp)).background(color))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(accountName(a), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val space = when {
                    needsPermission -> "Toque para permitir o acesso aos arquivos"
                    quota == null -> "…"
                    quota.total > 0 -> "${fmtSize(quota.used)} de ${fmtSize(quota.total)}"
                    else -> "${fmtSize(quota.used)} usados"
                }
                Text(
                    if (a.id == LOCAL_ACCOUNT.id) space else "${a.provider.label} · $space",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!label.isNullOrBlank()) LabelTag(label)
            }
            if (quota != null && quota.total > 0) Text(
                "${(quota.fraction * 100).roundToInt()}%",
                color = if (quota.fraction >= 0.9f) MaterialTheme.colorScheme.error else color,
                fontWeight = FontWeight.Bold
            )
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Opções") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Etiqueta") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Lixeira") }, onClick = { menu = false; onTrash() })
                    if (onRemove != null) DropdownMenuItem(text = { Text("Remover conta") }, onClick = { menu = false; onRemove() })
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

@Composable
private fun NavItem(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean = false, onClick: () -> Unit) {
    val c = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = c)
        Text(text, style = MaterialTheme.typography.labelSmall, color = c)
    }
}

@Composable
private fun LabelTag(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.padding(top = 6.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LabelDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Etiqueta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 80) text = it },
                    label = { Text("Anotação") },
                    placeholder = { Text("Ex.: fotos da família") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Deixe em branco para apagar.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun MegaLoginDialog(onDismiss: () -> Unit, onLogin: (String, String, String?) -> Unit) {
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Entrar na Mega") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = email, onValueChange = { email = it }, label = { Text("E-mail") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it }, label = { Text("Senha") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = code, onValueChange = { code = it }, label = { Text("Código de 2 etapas (se usar)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "A senha não fica guardada: ela só é usada agora, no aparelho, para abrir sua conta.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = email.isNotBlank() && pass.isNotEmpty(),
                onClick = { onLogin(email, pass, code.ifBlank { null }) }
            ) { Text("Entrar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
