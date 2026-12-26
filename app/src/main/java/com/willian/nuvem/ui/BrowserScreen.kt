package com.willian.nuvem.ui

import kotlin.math.roundToInt
import com.willian.nuvem.data.Quota
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.HorizontalDivider
import com.willian.nuvem.data.Account
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.FileKind
import com.willian.nuvem.data.FileTypes
import com.willian.nuvem.data.Provider
import com.willian.nuvem.data.fmtDate
import com.willian.nuvem.data.fmtSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    ctl: BrowserController,
    onExit: () -> Unit,
    onOpen: (CloudFile) -> Unit,
    onTrash: () -> Unit,
    onHistory: () -> Unit,
    onReLogin: (() -> Unit)? = null
) {
    LaunchedEffect(ctl) {
        if (!ctl.started) {
            ctl.started = true
            ctl.load()
            ctl.loadQuota()
        }
    }
    var searching by remember { mutableStateOf(ctl.query.isNotEmpty()) }
    var viewSheet by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var toTrash by remember { mutableStateOf<CloudFile?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) ctl.upload(uris)
    }

    BackHandler {
        if (searching) {
            searching = false
            ctl.clearSearch()
        } else if (!ctl.up()) onExit()
    }

    val isLocal = ctl.account.provider == Provider.LOCAL

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        val focus = remember { FocusRequester() }
                        TextField(
                            value = ctl.query,
                            onValueChange = { ctl.search(it) },
                            placeholder = { Text(if (isLocal) "Pesquisar em todo o celular" else "Pesquisar") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus)
                        )
                        LaunchedEffect(Unit) { focus.requestFocus() }
                    } else {
                        Column {
                            Text(
                                ctl.stack.lastOrNull()?.name
                                    ?: if (isLocal) "Este celular" else ctl.account.email.ifEmpty { ctl.account.name }.substringBefore("@"),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                ctl.account.provider.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = accent(ctl.account.provider),
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (searching) {
                            searching = false
                            ctl.clearSearch()
                        } else if (!ctl.up()) onExit()
                    }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") }
                },
                actions = {
                    if (!searching) {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Pesquisar") }
                    } else if (ctl.query.isNotEmpty()) {
                        IconButton(onClick = { ctl.clearSearch() }) { Icon(Icons.Filled.Close, "Limpar") }
                    }
                    IconButton(onClick = { viewSheet = true }) { Icon(viewIcon(ctl.viewMode), "Exibição") }
                    IconButton(onClick = { ctl.refresh() }) { Icon(Icons.Filled.Refresh, "Atualizar") }
                    IconButton(onClick = onTrash) { Icon(Icons.Filled.Delete, "Lixeira") }
                }
            )
        },
        floatingActionButton = {
            Box {
                FloatingActionButton(onClick = { addMenu = true }) { Icon(Icons.Filled.Add, "Adicionar") }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isLocal) "Copiar arquivos para cá" else "Enviar arquivos") },
                        leadingIcon = { Icon(Icons.Filled.Upload, null) },
                        onClick = { addMenu = false; picker.launch(arrayOf("*/*")) }
                    )
                    DropdownMenuItem(
                        text = { Text("Nova pasta") },
                        leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                        onClick = { addMenu = false; newFolder = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Histórico de envios") },
                        leadingIcon = { Icon(Icons.Filled.History, null) },
                        onClick = { addMenu = false; onHistory() }
                    )
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!searching) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { ctl.goTo(0) }) { Text("Início") }
                    ctl.stack.forEachIndexed { i, f ->
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp))
                        TextButton(onClick = { ctl.goTo(i + 1) }) { Text(f.name, maxLines = 1) }
                    }
                }
                if (ctl.stack.isEmpty()) {
                    AccountHeader(ctl.account, ctl.quota)
                }
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TypeFilter.values().forEach { t ->
                    FilterChip(selected = ctl.filter == t, onClick = { ctl.filter = t }, label = { Text(t.label) })
                }
            }

            val list = ctl.visible
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val err = ctl.error
                when {
                    err != null -> Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
                        Text(err, color = MaterialTheme.colorScheme.error)
                        Button(onClick = { ctl.load() }) { Text("Tentar de novo") }
                        if (onReLogin != null) {
                            OutlinedButton(onClick = onReLogin) { Text("Entrar novamente nesta conta") }
                        }
                    }
                    ctl.loading && list.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isEmpty() -> Text(
                        when {
                            ctl.query.isNotBlank() -> "Nada encontrado"
                            ctl.filter != TypeFilter.ALL -> "Nenhum arquivo deste tipo"
                            else -> "Pasta vazia"
                        },
                        Modifier.align(Alignment.Center),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> {
                        val asList = ctl.viewMode == ViewMode.LIST
                        // A lista já vem com as pastas na frente.
                        val folderCount = list.indexOfFirst { !it.isFolder }.let { if (it < 0) list.size else it }
                        val folders = list.subList(0, folderCount)
                        val files = list.subList(folderCount, list.size)
                        LazyVerticalGrid(
                            columns = if (asList) GridCells.Fixed(2) else GridCells.Adaptive(ctl.viewMode.cell.dp),
                            modifier = Modifier.fillMaxSize(),
                            state = ctl.gridState,
                            contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(if (asList) 4.dp else 8.dp)
                        ) {
                            if (folders.isNotEmpty()) {
                                item(key = "titulo_pastas", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionTitle("Pastas", folders.size)
                                }
                                gridItems(folders, key = { it.id }, contentType = { "pasta" }) { f ->
                                    FolderCard(ctl.account, f, onClick = { ctl.enter(f) }, onTrash = { toTrash = f })
                                }
                            }
                            if (files.isNotEmpty()) {
                                item(key = "titulo_arquivos", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionTitle("Arquivos", files.size)
                                }
                                gridItems(
                                    files,
                                    key = { it.id },
                                    span = { GridItemSpan(if (asList) maxLineSpan else 1) },
                                    contentType = { "arquivo" }
                                ) { f ->
                                    if (asList) FileRow(
                                        ctl.account, f,
                                        onClick = { onOpen(f) },
                                        onDownload = { ctl.download(f) },
                                        onTrash = { toTrash = f }
                                    ) else GridItem(
                                        ctl.account, f, ctl.viewMode,
                                        onClick = { onOpen(f) },
                                        onDownload = { ctl.download(f) },
                                        onTrash = { toTrash = f }
                                    )
                                }
                            }
                        }
                    }
                }
                if (ctl.loading && list.isNotEmpty()) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                }
            }

            ctl.transfer?.let { t ->
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(t.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val p = t.progress
                        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                        else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                }
            }
        }
    }

    if (viewSheet) ViewSheet(ctl, onDismiss = { viewSheet = false })

    if (newFolder) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFolder = false },
            title = { Text("Nova pasta") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { ctl.mkdir(name); newFolder = false }) { Text("Criar") }
            },
            dismissButton = { TextButton(onClick = { newFolder = false }) { Text("Cancelar") } }
        )
    }

    toTrash?.let { f ->
        AlertDialog(
            onDismissRequest = { toTrash = null },
            title = { Text("Mover para a lixeira?") },
            text = { Text(f.name) },
            confirmButton = { TextButton(onClick = { ctl.trash(f); toTrash = null }) { Text("Mover") } },
            dismissButton = { TextButton(onClick = { toTrash = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun FileRow(account: Account, f: CloudFile, onClick: () -> Unit, onDownload: () -> Unit, onTrash: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val kind = FileTypes.kind(f)
    PremiumCard {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Thumb(account, f, 26.dp, 128, Modifier.size(44.dp)) },
        headlineContent = { Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val s = listOf(if (f.isFolder) "" else fmtSize(f.size), fmtDate(f.modified)).filter { it.isNotEmpty() }.joinToString("  •  ")
            if (s.isNotEmpty()) Text(s)
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Opções") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (kind != FileKind.FOLDER) {
                        DropdownMenuItem(
                            text = { Text("Baixar para o celular") },
                            leadingIcon = { Icon(Icons.Filled.Download, null) },
                            onClick = { menu = false; onDownload() }
                        )
                        FavoriteMenuItem(account, f) { menu = false }
                    }
                    ShareMenuItem(account, f) { menu = false }
                    DropdownMenuItem(
                        text = { Text("Mover para a lixeira") },
                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { menu = false; onTrash() }
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    }
}

private fun viewIcon(v: ViewMode) = when (v) {
    ViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
    ViewMode.GRID_S -> Icons.Filled.Apps
    ViewMode.GRID_M -> Icons.Filled.GridView
    ViewMode.GRID_L -> Icons.Filled.ViewAgenda
}

/** Painel de exibição: tamanho dos ícones e ordenação. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewSheet(ctl: BrowserController, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Visualização", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewMode.values().forEach { v ->
                    val on = ctl.viewMode == v
                    Surface(
                        onClick = { ctl.changeView(v) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(viewIcon(v), null, Modifier.size(28.dp))
                            Text(v.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
            }
            Text("Ordenar por", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            SortBy.values().forEach { o ->
                Row(
                    Modifier.fillMaxWidth().clickable { ctl.changeSort(o) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(o.label, Modifier.weight(1f))
                    if (ctl.sort == o) Icon(Icons.Filled.Check, "Selecionado", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, count: Int) {
    Text(
        "$text  •  $count",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderCard(account: Account, f: CloudFile, onClick: () -> Unit, onTrash: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.padding(top = 4.dp, bottom = 4.dp).size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(kindColor(FileKind.FOLDER).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) { Icon(kindIcon(FileKind.FOLDER), null, Modifier.size(28.dp), tint = kindColor(FileKind.FOLDER)) }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Opções") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        ShareMenuItem(account, f) { menu = false }
                        DropdownMenuItem(
                            text = { Text("Mover para a lixeira") },
                            leadingIcon = { Icon(Icons.Filled.Delete, null) },
                            onClick = { menu = false; onTrash() }
                        )
                    }
                }
            }
            Text(
                f.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(end = 8.dp)
            )
            val date = fmtDate(f.modified)
            if (date.isNotEmpty()) Text(
                date,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Cartão do topo da conta: serviço, e-mail e espaço, com a cor do serviço. */
@Composable
private fun AccountHeader(account: Account, quota: Quota?) {
    val color = accent(account.provider)
    val base = MaterialTheme.colorScheme.surfaceContainer
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.30f).compositeOver(base), base)))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(providerIcon(account.provider), color, 44)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    if (account.provider == Provider.LOCAL) "Este celular" else account.email.ifEmpty { account.name },
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    when {
                        quota == null -> "Lendo o espaço…"
                        quota.total > 0 -> "${fmtSize(quota.used)} de ${fmtSize(quota.total)}"
                        else -> "${fmtSize(quota.used)} usados"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (quota != null && quota.total > 0) Text(
                "${(quota.fraction * 100).roundToInt()}%",
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
            )
        }
        if (quota != null && quota.total > 0) {
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(quota.fraction.coerceIn(0f, 1f)).height(8.dp).background(color))
            }
            Text(
                "${fmtSize((quota.total - quota.used).coerceAtLeast(0))} livres",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
