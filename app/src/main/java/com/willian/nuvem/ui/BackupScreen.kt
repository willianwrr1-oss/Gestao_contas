package com.willian.nuvem.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

private const val MIN_PASSWORD = 8

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(vm: AppViewModel, onBack: () -> Unit, onExport: (String) -> Unit, onPickFile: () -> Unit) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Exportar e importar") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Exportar", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Salva contas conectadas, etiquetas e ajustes em um arquivo protegido por senha. " +
                            "Guarde a senha: sem ela o arquivo não abre.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    PasswordField(pass, "Senha (mínimo $MIN_PASSWORD caracteres)") { pass = it }
                    PasswordField(confirm, "Repita a senha") { confirm = it }
                    if (confirm.isNotEmpty() && confirm != pass) {
                        Text("As senhas não são iguais.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        enabled = !vm.busy && pass.length >= MIN_PASSWORD && pass == confirm,
                        onClick = { onExport(pass); pass = ""; confirm = "" }
                    ) { Text("Exportar para arquivo") }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Importar", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Escolha um arquivo exportado antes. As contas dele são somadas às que já estão aqui.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(enabled = !vm.busy, onClick = onPickFile) { Text("Escolher arquivo") }
                }
            }
        }
    }

    vm.importUri?.let {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.importUri = null },
            title = { Text("Senha do arquivo") },
            text = { PasswordField(password, "Senha") { v -> password = v } },
            confirmButton = {
                TextButton(enabled = password.isNotEmpty(), onClick = { vm.importBackup(password) }) { Text("Importar") }
            },
            dismissButton = { TextButton(onClick = { vm.importUri = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun PasswordField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth()
    )
}
