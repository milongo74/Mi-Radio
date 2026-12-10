package com.miradio.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.Gson
import com.miradio.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class GitHubUpdateManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val gson: Gson = Gson()
) {

    private val updatesDir: File
        get() = File(context.cacheDir, "updates").apply { mkdirs() }

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MiRadio-Android/${BuildConfig.VERSION_NAME}")
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorMsg = when (response.code) {
                        404 -> "No hay versiones publicadas en GitHub todavía."
                        403 -> "Límite de consultas de GitHub alcanzado. Inténtalo más tarde."
                        else -> "Error al consultar GitHub (HTTP ${response.code})."
                    }
                    return@withContext UpdateCheckResult.Error(errorMsg)
                }

                val bodyString = response.body?.string()
                if (bodyString.isNullOrBlank()) {
                    return@withContext UpdateCheckResult.Error("Respuesta vacía de GitHub.")
                }

                val release = gson.fromJson(bodyString, GitHubRelease::class.java)
                if (release == null || release.tagName.isBlank()) {
                    return@withContext UpdateCheckResult.Error("No se pudo leer la información de la versión.")
                }

                if (release.draft || release.prerelease) {
                    return@withContext UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }

                if (!UpdateMatcher.isNewerVersion(release.tagName, BuildConfig.VERSION_NAME)) {
                    return@withContext UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }

                val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
                val bestAsset = UpdateMatcher.selectBestApkAsset(
                    assets = release.assets,
                    isCarBuild = BuildConfig.IS_CAR_BUILD,
                    carTargetSdk = BuildConfig.CAR_TARGET_SDK,
                    supportedAbis = supportedAbis
                ) ?: return@withContext UpdateCheckResult.NoCompatibleAsset(
                    remoteTag = release.tagName,
                    isCarBuild = BuildConfig.IS_CAR_BUILD
                )

                val info = UpdateInfo(
                    versionTag = release.tagName,
                    releaseName = release.name?.takeIf { it.isNotBlank() } ?: release.tagName,
                    releaseNotes = release.body?.trim().orEmpty(),
                    htmlUrl = release.htmlUrl.orEmpty(),
                    assetName = bestAsset.name,
                    downloadUrl = bestAsset.browserDownloadUrl,
                    sizeBytes = bestAsset.size,
                    isCarBuild = BuildConfig.IS_CAR_BUILD
                )
                UpdateCheckResult.UpdateAvailable(info)
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error("Sin conexión con GitHub: ${e.localizedMessage ?: "error de red"}")
        } catch (e: Exception) {
            UpdateCheckResult.Error("Error al comprobar actualizaciones: ${e.localizedMessage ?: "desconocido"}")
        }
    }

    suspend fun downloadApk(
        updateInfo: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        cleanupCachedUpdates()

        val safeName = updateInfo.assetName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }

        val targetFile = File(updatesDir, safeName)
        val tempFile = File(updatesDir, "$safeName.part")

        val request = Request.Builder()
            .url(updateInfo.downloadUrl)
            .header("User-Agent", "MiRadio-Android/${BuildConfig.VERSION_NAME}")
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Error al descargar el APK (HTTP ${response.code})")
                }
                val body = response.body ?: throw IOException("Archivo vacío")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: updateInfo.sizeBytes

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastReported = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded - lastReported >= 64 * 1024 || downloaded == totalBytes) {
                                lastReported = downloaded
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                        onProgress(downloaded, totalBytes)
                    }
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                throw IOException("No se pudo guardar el archivo APK descargado")
            }
            targetFile
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createInstallIntent(apkFile: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createUnknownSourcesSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun cleanupCachedUpdates() {
        runCatching {
            updatesDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }
}
