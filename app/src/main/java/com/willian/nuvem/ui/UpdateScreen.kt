package com.willian.nuvem.ui

import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willian.nuvem.update.InstallResult
import com.willian.nuvem.update.UpdateManager
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val BadgeGreen = Color(0xFF1D9E75)
private val BadgeYellow = Color(0xFFFAC775)

private fun fmtSize(b: Long): String = when {
    b <= 0 -> "tamanho desconhecido"
    b >= 1024L * 1024 -> String.format(Locale("pt", "BR"), "%.1f MB", b / 1048576.0)
    else -> "${b / 1024} KB"
}

private fun fmtDate(ms: Long): String =
    if (ms <= 0) "—" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale("pt", "BR")).format(Date(ms))

/** Ícone de atualização; mostra o selo verde com "!" quando há versão nova que não foi ignorada. */
@Composable
fun UpdateIconBadge(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val show = UpdateManager.hasNew
    val reduced = remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Download, contentDescription = if (show) "Atualização disponível" else "Atualização")
        if (show) {
            var halo = 0f
            var haloAlpha = 0f
            if (!reduced) {
                val t = rememberInfiniteTransition(label = "halo")
                val s by t.animateFloat(1f, 1.9f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "s")
                val a by t.animateFloat(0.5f, 0f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "a")
                halo = s
                haloAlpha = a
            }
            Box(Modifier.align(Alignment.TopEnd).size(14.dp), contentAlignment = Alignment.Center) {
                if (!reduced) {
                    Box(Modifier.size(14.dp).scale(halo).alpha(haloAlpha).background(BadgeGreen, CircleShape))
                }
                Box(Modifier.size(14.dp).background(BadgeGreen, CircleShape), contentAlignment = Alignment.Center) {
                    Text("!", color = BadgeYellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val found = UpdateManager.found
    val newer = UpdateManager.newerAvailable
    val ignored = newer && !UpdateManager.hasNew

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Atualização", fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Versão instalada
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Versão instalada", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(UpdateManager.installedName, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Última verificação: " + if (UpdateManager.lastCheck > 0) fmtDate(UpdateManager.lastCheck) else "nunca",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { scope.launch { UpdateManager.check() } },
                        enabled = !UpdateManager.checking && !UpdateManager.downloading
                    ) { Text(if (UpdateManager.checking) "Verificando…" else "Verificar agora") }
                    if (UpdateManager.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                    UpdateManager.message?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Versão nova
            if (found != null && newer) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.5.dp, BadgeGreen)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Nova versão ${found.versionName}", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Publicada em ${fmtDate(found.publishedMs)} · ${fmtSize(found.size)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val notes = found.notes.lines()
                            .filterNot { it.trim().startsWith("versionCode:", ignoreCase = true) }
                            .joinToString("\n").trim()
                        if (notes.isNotEmpty()) {
                            Text("O que mudou", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                            Text(notes, style = MaterialTheme.typography.bodyMedium)
                        }

                        if (UpdateManager.downloading) {
                            val p = UpdateManager.progress
                            if (p != null && p > 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(
                                "Baixando… " + (p?.let { "${(it * 100).toInt()}%" } ?: ""),
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            Button(
                                onClick = {
                                    scope.launch {
                                        when (val r = UpdateManager.downloadAndInstall(ctx)) {
                                            InstallResult.Started -> UpdateManager.message =
                                                "Confirme a instalação na tela do Android."
                                            InstallResult.NeedPermission -> Unit
                                            is InstallResult.Error -> Unit
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Atualizar agora") }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) { Text("Agora não") }
                                if (ignored) {
                                    OutlinedButton(onClick = { UpdateManager.unignore() }, modifier = Modifier.weight(1f)) {
                                        Text("Voltar a avisar")
                                    }
                                } else {
                                    OutlinedButton(onClick = { UpdateManager.ignoreFound() }, modifier = Modifier.weight(1f)) {
                                        Text("Ignorar esta versão")
                                    }
                                }
                            }
                        }

                        if (UpdateManager.needPermissionHint) {
                            Text(
                                "Para o app se atualizar, ative \"Permitir desta fonte\" para o Next Drive na tela que abriu e volte aqui para tocar em Atualizar agora de novo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        UpdateManager.downloadError?.let { err ->
                            Text("O download dentro do app falhou: $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { UpdateManager.openInBrowser(ctx) }) { Text("Baixar pelo navegador") }
                        }
                    }
                }
            }

            // Busca automática
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Busca automática", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "A busca roda com o app aberto. Nada é baixado nem instalado sem você tocar em Atualizar agora.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    val opts = listOf("Só quando eu pedir", "Toda vez que abrir o app", "Uma vez por dia", "Uma vez por semana")
                    opts.forEachIndexed { i, label ->
                        Row(
                            Modifier.fillMaxWidth().clickable { UpdateManager.chooseMode(i) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = UpdateManager.mode == i, onClick = { UpdateManager.chooseMode(i) })
                            Text(label)
                        }
                    }
                    if (UpdateManager.mode >= 2) {
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Horário:")
                            Spacer(Modifier.width(12.dp))
                            TimePill("%02d".format(UpdateManager.hour), (0..23).map { "%02d".format(it) }) {
                                UpdateManager.setTime(it.toInt(), UpdateManager.minute)
                            }
                            Text(" : ")
                            TimePill("%02d".format(UpdateManager.minute), listOf("00", "15", "30", "45")) {
                                UpdateManager.setTime(UpdateManager.hour, it.toInt())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimePill(value: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(50))
                .clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) { Text(value, fontWeight = FontWeight.SemiBold) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onPick(o) })
            }
        }
    }
}
