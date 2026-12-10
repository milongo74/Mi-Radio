package com.miradio.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miradio.BuildConfig
import com.miradio.update.UpdateInfo
import com.miradio.update.UpdateUiState
import java.io.File
import java.util.Locale

@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDownloadAndInstall: (UpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: (File) -> Unit,
    onOpenInstallSettings: () -> Unit,
    onSkipVersion: (String) -> Unit,
    onRetryCheck: () -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        UpdateUiState.Idle -> Unit

        UpdateUiState.Checking -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = { Text("Buscando actualizaciones", fontWeight = FontWeight.Bold) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Text("Consultando GitHub...")
                    }
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Cerrar")
                    }
                }
            )
        }

        is UpdateUiState.Available -> {
            val info = state.info
            val variantLabel = if (info.isCarBuild) "Versión Coche" else "Versión Normal"
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = {
                    Text(
                        text = "Nueva versión disponible (${info.versionTag})",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = "$variantLabel • Actual: ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )

                        val sizeText = if (info.sizeBytes > 0L) {
                            " (${formatFileSize(info.sizeBytes)})"
                        } else {
                            ""
                        }
                        Text(
                            text = "Archivo: ${info.assetName}$sizeText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (info.releaseNotes.isNotBlank()) {
                            HorizontalDivider()
                            Text(
                                text = "Novedades:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = info.releaseNotes,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { onDownloadAndInstall(info) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Descargar e instalar")
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.isAutoCheck) {
                            TextButton(
                                onClick = { onSkipVersion(info.versionTag) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Omitir")
                            }
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Más tarde")
                        }
                    }
                }
            )
        }

        is UpdateUiState.Downloading -> {
            val progress = state.progress
            AlertDialog(
                onDismissRequest = { /* Evitar cierre accidental durante descarga */ },
                icon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = {
                    Text(
                        text = "Descargando ${state.info.versionTag}",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            val percent = (progress * 100).toInt()
                            Text(
                                text = "$percent% • ${formatFileSize(state.downloadedBytes)} / ${formatFileSize(state.totalBytes)}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "${formatFileSize(state.downloadedBytes)} descargados...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancelar")
                    }
                }
            )
        }

        is UpdateUiState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = {
                    Text(
                        text = if (state.needsInstallPermission) {
                            "Permiso necesario"
                        } else {
                            "Actualización lista"
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = if (state.needsInstallPermission) {
                            "La actualización ${state.info.versionTag} se ha descargado. Activa \"Permitir desde esta fuente\" para Mi Radio y vuelve para instalarla."
                        } else {
                            "Se ha descargado ${state.info.versionTag}. Pulsa \"Instalar ahora\" para abrir el instalador de Android."
                        }
                    )
                },
                confirmButton = {
                    if (state.needsInstallPermission) {
                        Button(
                            onClick = onOpenInstallSettings,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Abrir ajustes")
                        }
                    } else {
                        Button(
                            onClick = { onInstallApk(state.apkFile) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Instalar ahora")
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cerrar")
                    }
                }
            )
        }

        is UpdateUiState.UpToDate -> {
            val variantLabel = if (BuildConfig.IS_CAR_BUILD) "Versión Coche" else "Versión Normal"
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = { Text("App actualizada", fontWeight = FontWeight.Bold) },
                text = {
                    Text("Ya tienes la última versión disponible (${state.currentVersion} • $variantLabel).")
                },
                confirmButton = {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Aceptar")
                    }
                }
            )
        }

        is UpdateUiState.Error -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                title = { Text("Error de actualización", fontWeight = FontWeight.Bold) },
                text = { Text(state.message) },
                confirmButton = {
                    Button(
                        onClick = {
                            if (state.info != null) {
                                onDownloadAndInstall(state.info)
                            } else {
                                onRetryCheck()
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Reintentar")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cerrar")
                    }
                }
            )
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.getDefault(), "%.1f MB", mb)
    } else {
        val kb = bytes / 1024.0
        String.format(Locale.getDefault(), "%.0f KB", kb)
    }
}
