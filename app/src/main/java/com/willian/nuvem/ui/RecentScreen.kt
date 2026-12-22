package com.willian.nuvem.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.LOCAL_ACCOUNT
import com.willian.nuvem.data.Recents
import com.willian.nuvem.data.fmtDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentScreen(onBack: () -> Unit, onOpen: (Account, CloudFile) -> Unit) {
    Recents.load()
    val accounts by Nuvem.accounts.flow.collectAsStateWithLifecycle()
    val byId = (accounts + LOCAL_ACCOUNT).associateBy { it.id }
    val list = Recents.items.filter { it.accountId in byId }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Recentes") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
            actions = { if (list.isNotEmpty()) TextButton(onClick = { Recents.clear() }) { Text("Limpar") } }
        )
    }) { pad ->
        if (list.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Os arquivos que você abrir aparecem aqui.")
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
                        headlineContent = { Text(r.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${a.provider.label} · ${fmtDate(r.at)}", color = accent(a.provider)) }
                    )
                    }
                }
            }
        }
    }
}
