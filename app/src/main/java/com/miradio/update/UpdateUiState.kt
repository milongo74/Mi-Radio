package com.miradio.update

import java.io.File

sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data object Checking : UpdateUiState()
    data class Available(
        val info: UpdateInfo,
        val isAutoCheck: Boolean
    ) : UpdateUiState()

    data class Downloading(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState() {
        val progress: Float?
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data class ReadyToInstall(
        val info: UpdateInfo,
        val apkFile: File,
        val needsInstallPermission: Boolean
    ) : UpdateUiState()

    data class UpToDate(val currentVersion: String) : UpdateUiState()

    data class Error(
        val message: String,
        val info: UpdateInfo? = null
    ) : UpdateUiState()
}
