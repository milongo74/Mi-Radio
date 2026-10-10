package com.miradio.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.media3.cast.MediaRouteButton
import com.miradio.ui.screens.HomeScreen
import com.miradio.ui.screens.SearchScreen
import com.miradio.ui.viewmodel.RadioViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioScreen(viewModel: RadioViewModel) {
    var selectedTab by remember { mutableStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showImportConfirm by remember { mutableStateOf(false) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = viewModel.writeBackup(uri, viewModel.exportBackupJson())
                Toast.makeText(
                    context,
                    if (ok) "Backup guardado" else "Error al guardar el backup",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.readBackup(uri)
                if (json.isNullOrBlank()) {
                    Toast.makeText(context, "No se pudo leer el archivo", Toast.LENGTH_SHORT).show()
                } else {
                    pendingImportJson = json
                    showImportConfirm = true
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mi Radio") },
                actions = {
                    MediaRouteButton()
                    BackupMenu(
                        onExport = { exportLauncher.launch("mi_radio_backup.json") },
                        onImport = {
                            importLauncher.launch(
                                arrayOf("application/json", "application/octet-stream", "text/plain")
                            )
                        }
                    )
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Mis emisoras") },
                    label = { Text("Radio") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Search, contentDescription = "Buscar") },
                    label = { Text("Buscar") }
                )
            }
        }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            when (selectedTab) {
                0 -> HomeScreen(viewModel)
                1 -> SearchScreen(viewModel)
            }
        }
    }

    if (showImportConfirm) {
        AlertDialog(
            onDismissRequest = { showImportConfirm = false; pendingImportJson = null },
            title = { Text("Importar emisoras") },
            text = { Text("Se reemplazará tu lista actual por el contenido del backup. ¿Continuar?") },
            confirmButton = {
                TextButton(onClick = {
                    val json = pendingImportJson
                    showImportConfirm = false
                    pendingImportJson = null
                    if (json != null) {
                        viewModel.importBackup(json) { ok, msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }) {
                    Text("Importar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportConfirm = false; pendingImportJson = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun BackupMenu(
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "Opciones")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("Exportar emisoras") },
                onClick = {
                    expanded = false
                    onExport()
                }
            )
            DropdownMenuItem(
                text = { Text("Importar emisoras") },
                onClick = {
                    expanded = false
                    onImport()
                }
            )
        }
    }
}