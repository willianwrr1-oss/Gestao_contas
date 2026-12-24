package com.willian.nuvem.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.willian.nuvem.data.History
import com.willian.nuvem.data.SendRecord
import com.willian.nuvem.data.SendStatus
import com.willian.nuvem.data.fmtDate
import com.willian.nuvem.data.fmtSize

/** Histórico de envios: o que foi, o que falhou e por quê. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var onlyErrors by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    // Com a tela aberta, erros novos já contam como vistos.
    LaunchedEffect(History.unseen) { History.markSeen() }
    val all = History.items
    val errors = all.count { it.failed }
    val list = if (onlyErrors) all.filter { it.failed } else all

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Histórico de envios") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
            actions = { if (all.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text("Limpar") } }
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !onlyErrors, onClick = { onlyErrors = false }, label = { Text("Todos (${all.size})") })
                FilterChip(selected = onlyErrors, onClick = { onlyErrors = true }, label = { Text("Com erro ($errors)") })
            }
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (onlyErrors) "Nenhum envio com erro." else "Os arquivos que você enviar aparecem aqui.")
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(list, key = { it.id }) { r -> PremiumCard { RecordRow(r) } }
                }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Limpar o histórico?") },
            text = { Text("Só a lista é apagada. Os arquivos enviados continuam na nuvem.") },
            confirmButton = { TextButton(onClick = { History.clear(); confirm = false }) { Text("Limpar") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun RecordRow(r: SendRecord) {
    val error = MaterialTheme.colorScheme.error
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            when {
                r.failed -> Icon(Icons.Filled.Warning, "Erro", tint = error)
                r.status == SendStatus.OK -> Icon(Icons.Filled.CheckCircle, "Enviado", tint = Color(0xFF22BFAE))
                else -> Icon(Icons.Filled.Upload, "Na fila")
            }
        },
        headlineContent = { Text(r.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${r.where} · ${r.folder}")
                Text(
                    listOf(
                        when (r.status) {
                            SendStatus.WAITING -> "Na fila"
                            SendStatus.SENDING -> "Enviando…"
                            SendStatus.OK -> "Enviado"
                            SendStatus.ERROR -> "Não enviado"
                            SendStatus.STOPPED -> "Interrompido"
                        },
                        fmtDate(r.at), fmtSize(r.size)
                    ).filter { it.isNotEmpty() }.joinToString(" · ")
                )
                if (r.failed) Text("Motivo: ${r.reason}", color = error)
            }
        }
    )
}
