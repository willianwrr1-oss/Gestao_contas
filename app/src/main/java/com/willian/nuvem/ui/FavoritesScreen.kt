package com.willian.nuvem.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.FavCategory
import com.willian.nuvem.data.Favorites
import com.willian.nuvem.data.FileKind
import com.willian.nuvem.data.LOCAL_ACCOUNT
import com.willian.nuvem.data.fmtSize

/** Arquivo aberto no visualizador, para os controles em tela cheia poderem marcar favorito. */
val LocalViewedFile = compositionLocalOf<Pair<Account, CloudFile>?> { null }

private val Gold = Color(0xFFFFC24B)

@Composable
fun FavoriteStar(account: Account, file: CloudFile, tint: Color = Color.Unspecified) {
    val on = Favorites.has(account.id, file.id)
    IconButton(onClick = { Favorites.toggle(account.id, file) }) {
        Icon(
            if (on) Icons.Filled.Star else Icons.Filled.StarBorder,
            if (on) "Remover dos favoritos" else "Adicionar aos favoritos",
            tint = if (on) Gold else if (tint == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint
        )
    }
}

@Composable
fun FavoriteMenuItem(account: Account, file: CloudFile, onDone: () -> Unit) {
    val on = Favorites.has(account.id, file.id)
    DropdownMenuItem(
        text = { Text(if (on) "Remover dos favoritos" else "Adicionar aos favoritos") },
        leadingIcon = { Icon(if (on) Icons.Filled.Star else Icons.Filled.StarBorder, null) },
        onClick = { Favorites.toggle(account.id, file); onDone() }
    )
}

private fun categoryKind(c: FavCategory) = when (c) {
    FavCategory.PHOTOS -> FileKind.IMAGE
    FavCategory.VIDEOS -> FileKind.VIDEO
    FavCategory.MUSIC -> FileKind.AUDIO
    FavCategory.DOCS -> FileKind.PDF
    FavCategory.OTHER -> FileKind.OTHER
}

/** @param category null mostra os blocos; senão, os arquivos daquela categoria. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    category: FavCategory?,
    onBack: () -> Unit,
    onCategory: (FavCategory) -> Unit,
    onOpen: (Account, CloudFile) -> Unit
) {
    Favorites.load()
    val accounts by Nuvem.accounts.flow.collectAsStateWithLifecycle()
    val byId = (accounts + LOCAL_ACCOUNT).associateBy { it.id }
    val all = Favorites.items.filter { it.accountId in byId }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(category?.label ?: "Favoritos") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } }
        )
    }) { pad ->
        if (category == null) {
            LazyVerticalGrid(
                GridCells.Fixed(2),
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(FavCategory.entries.toList(), span = { GridItemSpan(if (it == FavCategory.OTHER) 2 else 1) }) { c ->
                    val count = all.count { FavCategory.of(it.file) == c }
                    val kind = categoryKind(c)
                    Surface(
                        onClick = { onCategory(c) },
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(kindIcon(kind), null, Modifier.size(34.dp), tint = kindColor(kind))
                            Text(c.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (count == 1) "1 item" else "$count itens",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            val list = all.filter { FavCategory.of(it.file) == category }
            if (list.isEmpty()) {
                Box(Modifier.padding(pad).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Nada aqui ainda. Toque na estrela ao ver um arquivo, ou em “Adicionar aos favoritos” no menu dele.")
                }
            } else {
                LazyColumn(
                    Modifier.padding(pad).fillMaxSize(),
                    contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(list, key = { it.accountId + "|" + it.file.id }) { r ->
                        val a = byId.getValue(r.accountId)
                        PremiumCard {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable { onOpen(a, r.file) },
                                leadingContent = { Thumb(a, r.file, 26.dp, 200, Modifier.size(48.dp)) },
                                headlineContent = { Text(r.file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    val size = if (r.file.size >= 0) " · ${fmtSize(r.file.size)}" else ""
                                    Text("${a.provider.label}$size", color = accent(a.provider))
                                },
                                trailingContent = { FavoriteStar(a, r.file) }
                            )
                        }
                    }
                }
            }
        }
    }
}
