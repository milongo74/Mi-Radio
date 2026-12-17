package com.miradio.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.miradio.RadioApp
import com.miradio.data.model.Station
import com.miradio.data.model.StationBackup
import com.miradio.service.RadioService
import com.miradio.sync.SyncUiState
import com.miradio.update.UpdateCheckResult
import com.miradio.update.UpdateInfo
import com.miradio.update.UpdateUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class RadioViewModel(application: Application) : AndroidViewModel(application) {

    private val radioApp = application as RadioApp
    private val repository = radioApp.repository
    private val podcastRepository = radioApp.podcastRepository
    private val playbackCoordinator = radioApp.playbackCoordinator
    private val updateManager = radioApp.updateManager
    private val cloudSyncManager = radioApp.cloudSyncManager

    val syncUiState: StateFlow<SyncUiState> = cloudSyncManager.uiState

    private val prefs = application.getSharedPreferences(
        RadioService.PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _isDarkMode = MutableStateFlow(
        if (prefs.contains(KEY_DARK_MODE)) {
            prefs.getBoolean(KEY_DARK_MODE, true)
        } else {
            val nightMode = application.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
            nightMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    )
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun toggleDarkMode() {
        val next = !_isDarkMode.value
        _isDarkMode.value = next
        prefs.edit().putBoolean(KEY_DARK_MODE, next).apply()
    }

    fun setDarkMode(enabled: Boolean) {
        _isDarkMode.value = enabled
        prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
    }

    private val _stations = MutableStateFlow<List<Station>>(emptyList())
    val stations: StateFlow<List<Station>> = _stations.asStateFlow()

    private val _currentStation = MutableStateFlow<Station?>(null)
    val currentStation: StateFlow<Station?> = _currentStation.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val sleepTimerMinutesLeft: StateFlow<Int?> = playbackCoordinator.sleepTimerMinutesLeft

    private val _updateUiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateUiState: StateFlow<UpdateUiState> = _updateUiState.asStateFlow()

    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null

    fun setSleepTimer(minutes: Int?) {
        playbackCoordinator.setSleepTimer(minutes)
    }

    fun setCastVolume(volume: Float) {
        radioApp.podcastPlayerController.setCastVolume(volume)
    }

    fun toggleCastMute() {
        radioApp.podcastPlayerController.toggleCastMute()
    }

    private var mediaController: MediaController? = null
    private var pendingStation: Station? = null
    private var hasAutoPlayed = false
    private var isRadioActive = false

    private val stopForPodcastHandler: () -> Unit = {
        isRadioActive = false
        _isPlaying.value = false
        _isLoading.value = false
        _error.value = null
    }

    init {
        playbackCoordinator.registerRadioStopHandler(stopForPodcastHandler)
        viewModelScope.launch {
            repository.allStations.collect {
                _stations.value = it
                checkAutoPlay()
            }
        }
        initMediaController()
        checkForUpdates(manual = false)
    }

    private fun checkAutoPlay() {
        if (hasAutoPlayed) return
        val controller = mediaController ?: return
        val list = _stations.value
        if (list.isEmpty()) return

        hasAutoPlayed = true
        if (controller.isPlaying) {
            val currentId = controller.currentMediaItem?.mediaId
            if (!currentId.isNullOrBlank()) {
                isRadioActive = true
                _currentStation.value = list.find { it.stationuuid == currentId }
            }
            return
        }

        val prefs = getApplication<Application>().getSharedPreferences(
            RadioService.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val lastUuid = prefs.getString(RadioService.KEY_LAST_STATION_UUID, null)
        val stationToPlay = list.find { it.stationuuid == lastUuid } ?: list.firstOrNull()
        if (stationToPlay != null) {
            playStation(stationToPlay)
        }
    }

    private fun initMediaController() {
        val app = getApplication<Application>()
        val serviceComponent = ComponentName(app, RadioService::class.java)
        val sessionToken = SessionToken(app, serviceComponent)
        val controllerFuture = MediaController.Builder(app, sessionToken).buildAsync()
        val mainExecutor = ContextCompat.getMainExecutor(app)

        controllerFuture.addListener({
            val controller = controllerFuture.get()
            mediaController = controller
            controller.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isRadioActive && isPlaying) return
                    _isPlaying.value = isPlaying
                    if (isPlaying) {
                        _error.value = null
                        _isLoading.value = false
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (!isRadioActive && playbackState != Player.STATE_IDLE) return
                    _isLoading.value = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) {
                        _error.value = null
                    }
                    if (playbackState == Player.STATE_IDLE && _error.value == null) {
                        _isPlaying.value = false
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!isRadioActive) return
                    _error.value = "Reconectando señal..."
                    _isLoading.value = true
                    _isPlaying.value = false
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val uuid = mediaItem?.mediaId
                    if (!uuid.isNullOrBlank()) {
                        _stations.value.find { it.stationuuid == uuid }?.let { station ->
                            isRadioActive = true
                            _currentStation.value = station
                        }
                    }
                }
            })

            if (pendingStation != null) {
                val station = pendingStation!!
                pendingStation = null
                playStation(station)
            } else {
                checkAutoPlay()
            }
        }, mainExecutor)
    }

    /**
     * Delega en RadioService (única fuente de verdad - A1) mediante SessionCommand.
     */
    fun playStation(station: Station) {
        isRadioActive = true
        playbackCoordinator.onRadioStarted()
        _currentStation.value = station
        _error.value = null

        val controller = mediaController
        if (controller == null) {
            pendingStation = station
            return
        }

        _isLoading.value = true
        val args = Bundle().apply {
            putString(RadioService.EXTRA_STATION_UUID, station.stationuuid)
            putString(RadioService.EXTRA_STATION_NAME, station.name)
            putString(RadioService.EXTRA_STATION_URL, station.url)
            putString(RadioService.EXTRA_STATION_URL_RESOLVED, station.url_resolved)
            putString(RadioService.EXTRA_STATION_COUNTRY, station.country)
            putString(RadioService.EXTRA_STATION_FAVICON, station.favicon)
        }
        controller.sendCustomCommand(
            SessionCommand(RadioService.ACTION_PLAY_STATION, Bundle.EMPTY),
            args
        )
    }

    fun playNextStation() {
        val controller = mediaController
        if (controller != null) {
            isRadioActive = true
            playbackCoordinator.onRadioStarted()
            controller.seekToNext()
        } else {
            val list = _stations.value
            if (list.isEmpty()) return
            val currentUuid = _currentStation.value?.stationuuid
            val currentIndex = list.indexOfFirst { it.stationuuid == currentUuid }
            val nextIndex = if (currentIndex == -1 || currentIndex >= list.size - 1) 0 else currentIndex + 1
            playStation(list[nextIndex])
        }
    }

    fun playPreviousStation() {
        val controller = mediaController
        if (controller != null) {
            isRadioActive = true
            playbackCoordinator.onRadioStarted()
            controller.seekToPrevious()
        } else {
            val list = _stations.value
            if (list.isEmpty()) return
            val currentUuid = _currentStation.value?.stationuuid
            val currentIndex = list.indexOfFirst { it.stationuuid == currentUuid }
            val prevIndex = if (currentIndex <= 0) list.size - 1 else currentIndex - 1
            playStation(list[prevIndex])
        }
    }

    fun togglePlayPause() {
        mediaController?.let { controller ->
            if (controller.isPlaying && isRadioActive) {
                controller.pause()
            } else {
                val station = _currentStation.value
                if (station != null) {
                    if (!isRadioActive || controller.mediaItemCount == 0 || controller.playbackState == Player.STATE_IDLE) {
                        playStation(station)
                    } else {
                        isRadioActive = true
                        playbackCoordinator.onRadioStarted()
                        controller.play()
                    }
                }
            }
        }
    }

    suspend fun searchStations(query: String): List<Station> {
        return if (query.isBlank()) {
            repository.getTopStations()
        } else {
            repository.searchStations(name = query)
        }
    }

    fun saveStation(station: Station) {
        viewModelScope.launch {
            repository.addStation(station)
        }
    }

    fun removeStation(station: Station) {
        viewModelScope.launch {
            repository.removeStation(station)
        }
    }

    fun toggleFavorite(station: Station) {
        viewModelScope.launch {
            repository.setFavorite(station.stationuuid, !station.isFavorite)
        }
    }

    fun isStationSaved(stationUuid: String): Boolean {
        return _stations.value.any { it.stationuuid == stationUuid }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val podcasts = podcastRepository.getAllSubscribedPodcastsOnce()
        val episodes = podcastRepository.getAllPlayedEpisodesOnce()
        StationBackup.toJson(_stations.value, podcasts, episodes)
    }

    suspend fun writeBackup(uri: Uri, json: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            }
        }.isSuccess
    }

    suspend fun readBackup(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            getApplication<Application>().contentResolver.openInputStream(uri)?.use { ins ->
                ins.readBytes().toString(Charsets.UTF_8)
            }
        }.getOrNull()
    }

    fun importBackup(json: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val backup = StationBackup.fromJson(json).takeIf { it.app == "MiRadio" }
                if (backup == null || (backup.stations.isEmpty() && backup.podcasts.isEmpty())) {
                    return@runCatching false to "Archivo no válido o sin datos"
                }

                if (backup.stations.isNotEmpty()) {
                    repository.replaceAll(backup.stations)
                }

                if (backup.podcasts.isNotEmpty() || backup.episodeHistory.isNotEmpty()) {
                    podcastRepository.restoreBackupData(backup.podcasts, backup.episodeHistory)
                }

                true to "Importadas ${backup.stations.size} emisoras y ${backup.podcasts.size} podcasts"
            }.getOrElse { e ->
                false to "Error al importar: ${e.localizedMessage ?: "formato desconocido"}"
            }

            withContext(Dispatchers.Main) {
                onResult(result.first, result.second)
            }
        }
    }

    fun checkForUpdates(manual: Boolean) {
        if (!manual) {
            val lastCheck = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
            if (System.currentTimeMillis() - lastCheck < AUTO_CHECK_INTERVAL_MS) {
                return
            }
        }
        if (updateCheckJob?.isActive == true || updateDownloadJob?.isActive == true) {
            return
        }

        updateCheckJob = viewModelScope.launch {
            if (manual) {
                _updateUiState.value = UpdateUiState.Checking
            }
            val result = updateManager.checkForUpdate()
            prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, System.currentTimeMillis()).apply()

            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val skippedTag = prefs.getString(KEY_SKIPPED_UPDATE_TAG, null)
                    if (!manual && skippedTag == result.info.versionTag) {
                        _updateUiState.value = UpdateUiState.Idle
                    } else {
                        _updateUiState.value = UpdateUiState.Available(
                            info = result.info,
                            isAutoCheck = !manual
                        )
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateUiState.value = if (manual) {
                        UpdateUiState.UpToDate(result.currentVersion)
                    } else {
                        UpdateUiState.Idle
                    }
                }
                is UpdateCheckResult.NoCompatibleAsset -> {
                    _updateUiState.value = if (manual) {
                        val variant = if (result.isCarBuild) "la versión coche" else "la versión normal"
                        UpdateUiState.Error(
                            "Se encontró la versión ${result.remoteTag} en GitHub, pero todavía no incluye un APK compatible para $variant."
                        )
                    } else {
                        UpdateUiState.Idle
                    }
                }
                is UpdateCheckResult.Error -> {
                    _updateUiState.value = if (manual) {
                        UpdateUiState.Error(result.message)
                    } else {
                        UpdateUiState.Idle
                    }
                }
            }
        }
    }

    fun startUpdateDownload(info: UpdateInfo) {
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            _updateUiState.value = UpdateUiState.Downloading(
                info = info,
                downloadedBytes = 0L,
                totalBytes = info.sizeBytes
            )
            try {
                val apkFile = updateManager.downloadApk(info) { downloaded, total ->
                    _updateUiState.value = UpdateUiState.Downloading(
                        info = info,
                        downloadedBytes = downloaded,
                        totalBytes = total
                    )
                }
                val needsPermission = !updateManager.canInstallPackages()
                _updateUiState.value = UpdateUiState.ReadyToInstall(
                    info = info,
                    apkFile = apkFile,
                    needsInstallPermission = needsPermission
                )
            } catch (_: CancellationException) {
                _updateUiState.value = UpdateUiState.Idle
            } catch (e: Exception) {
                _updateUiState.value = UpdateUiState.Error(
                    message = e.localizedMessage ?: "Error al descargar la actualización.",
                    info = info
                )
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _updateUiState.value = UpdateUiState.Idle
    }

    fun dismissUpdateDialog() {
        if (_updateUiState.value !is UpdateUiState.Downloading) {
            updateCheckJob?.cancel()
            _updateUiState.value = UpdateUiState.Idle
        }
    }

    fun skipUpdateVersion(versionTag: String) {
        prefs.edit().putString(KEY_SKIPPED_UPDATE_TAG, versionTag).apply()
        _updateUiState.value = UpdateUiState.Idle
    }

    fun refreshInstallPermission() {
        val current = _updateUiState.value
        if (current is UpdateUiState.ReadyToInstall && current.needsInstallPermission) {
            if (updateManager.canInstallPackages()) {
                _updateUiState.value = current.copy(needsInstallPermission = false)
            }
        }
    }

    fun createInstallIntent(apkFile: File): Intent = updateManager.createInstallIntent(apkFile)

    fun createUnknownSourcesSettingsIntent(): Intent = updateManager.createUnknownSourcesSettingsIntent()

    // --- Sincronización en la nube (GitHub Gist) ---

    fun connectCloudSync(
        token: String,
        optionalGistId: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val result = cloudSyncManager.connectAndSync(token, optionalGistId)
            result.fold(
                onSuccess = { msg -> onResult(true, msg) },
                onFailure = { err -> onResult(false, err.localizedMessage ?: "Error al conectar") }
            )
        }
    }

    fun syncCloudNow(onResult: ((Boolean, String) -> Unit)? = null) {
        viewModelScope.launch {
            val result = cloudSyncManager.syncNow(reason = "manual")
            if (onResult != null) {
                result.fold(
                    onSuccess = { msg -> onResult(true, msg) },
                    onFailure = { err -> onResult(false, err.localizedMessage ?: "Error al sincronizar") }
                )
            }
        }
    }

    fun disconnectCloudSync() {
        cloudSyncManager.disconnect()
    }

    override fun onCleared() {
        updateCheckJob?.cancel()
        updateDownloadJob?.cancel()
        playbackCoordinator.unregisterRadioStopHandler(stopForPodcastHandler)
        mediaController?.release()
        super.onCleared()
    }

    companion object {
        const val KEY_DARK_MODE = "is_dark_mode"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
        private const val KEY_SKIPPED_UPDATE_TAG = "skipped_update_tag"
        private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}
