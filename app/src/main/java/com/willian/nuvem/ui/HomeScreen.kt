package com.willian.nuvem.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
    // Quais serviços estão abertos (lembrado entre aberturas do app).
    var open by remember {
        mutableStateOf(Nuvem.prefs.getString("homeOpen", "").orEmpty().split(",").filter { it.isNotEmpty() }.toSet())
    }
    fun toggle(p: Provider) {
        open = if (p.name in open) open - p.name else open + p.name
        Nuvem.prefs.edit().putString("homeOpen", open.joinToString(",")).apply()
    }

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
            val row: @Composable (Account) -> Unit = { a ->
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
            item(key = "local") { LocalCard { row(LOCAL_ACCOUNT) } }
            listOf(Provider.GOOGLE, Provider.ONEDRIVE, Provider.MEGA).forEach { p ->
                val list = accounts.filter { it.provider == p }
                if (list.isNotEmpty()) item(key = p.name) {
                    ServiceCard(p, list, expanded = p.name in open, onToggle = { toggle(p) }) {
                        list.forEach { row(it) }
                    }
                }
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

/** Moldura de "Este celular", no mesmo estilo dos cartões de serviço. */
@Composable
private fun LocalCard(content: @Composable () -> Unit) {
    StripeCard(accent(Provider.LOCAL)) {
        Column(Modifier.padding(horizontal = 12.dp)) { content() }
    }
}

/** Cartão de um serviço: resumo do espaço; tocar abre ou fecha as contas. */
@Composable
private fun ServiceCard(
    p: Provider,
    accounts: List<Account>,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    val color = accent(p)
    val quotas = accounts.mapNotNull { quotaCache[it.id] }
    val used = quotas.sumOf { it.used }
    val total = quotas.sumOf { it.total }
    StripeCard(color) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.label, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    val count = if (accounts.size == 1) "1 conta" else "${accounts.size} contas"
                    Text(
                        when {
                            quotas.isEmpty() -> "$count · …"
                            total > 0 -> "$count · ${fmtSize(used)} de ${fmtSize(total)}"
                            else -> "$count · ${fmtSize(used)} usados"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    if (expanded) "Recolher" else "Abrir",
                    tint = color
                )
            }
            val fraction = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
            Box(
                Modifier.padding(top = 10.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(Modifier.fillMaxWidth(fraction).height(6.dp).background(color))
            }
        }
        if (expanded) Column(Modifier.padding(horizontal = 12.dp)) { content() }
    }
}

@Composable
private fun StripeCard(color: Color, content: @Composable () -> Unit) {
    Row(
        Modifier.padding(bottom = 12.dp).fillMaxWidth().height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f)) { content() }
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
