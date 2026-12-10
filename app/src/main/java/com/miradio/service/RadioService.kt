package com.miradio.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.PlayerTransferState
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.miradio.MainActivity
import com.miradio.RadioApp
import com.miradio.data.model.Station
import com.miradio.data.stream.StationStreamOverrides
import com.miradio.data.stream.StreamResolver
import com.miradio.player.PlaybackCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class RadioService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var player: Player? = null
    private var forwardingPlayer: Player? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var stationsList: List<Station> = emptyList()
    private var currentStationUuid: String? = null
    private var currentStationSnapshot: Station? = null
    private var currentResolvedStreamUrl: String? = null
    private var playJob: Job? = null

    private var playbackCoordinator: PlaybackCoordinator? = null
    private val stopForPodcastHandler: () -> Unit = {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            stopForPodcast()
        } else {
            serviceScope.launch {
                stopForPodcast()
            }
        }
    }

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var castWakeLock: PowerManager.WakeLock? = null
    private var reconnectJob: Job? = null
    private var bufferingWatchdogJob: Job? = null
    private var stableReadyJob: Job? = null
    private var userWantsPlayback = false
    private var wasPlayingOnCast = false
    private var retryAttempt = 0
    private var hasReachedReadyForCurrentItem = false
    private val bufferingTimestamps = ArrayDeque<Long>()

    override fun onCreate() {
        super.onCreate()

        val app = application as? RadioApp
        if (app != null) {
            playbackCoordinator = app.playbackCoordinator
            app.playbackCoordinator.registerRadioStopHandler(stopForPodcastHandler)
            serviceScope.launch {
                app.repository.allStations.collectLatest { list ->
                    stationsList = list
                }
            }
        }

        // Buffer ampliado para coche (15s min, 40s max) para evitar microcortes 4G
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 40_000,
                /* bufferForPlaybackMs = */ 2_500,
                /* bufferForPlaybackAfterRebufferMs = */ 5_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(10_000, true)
            .build()

        val userAgent = "VLC/3.0.20 LibVLC/3.0.20"
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)

        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        initPowerAndWifiLocks()

        // Vigilar el reproductor local para cortar al instante bucles de oscilación AudioTrack
        // o cierres silenciosos (EOF) del stream HTTP tras largos periodos de reproducción
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (isRemotePlaybackActive()) return
                when (playbackState) {
                    Player.STATE_READY -> {
                        bufferingWatchdogJob?.cancel()
                        hasReachedReadyForCurrentItem = true
                    }
                    Player.STATE_BUFFERING -> {
                        if (!userWantsPlayback || currentStationUuid == null) return
                        val now = SystemClock.elapsedRealtime()
                        bufferingTimestamps.addLast(now)
                        while (bufferingTimestamps.isNotEmpty() && now - bufferingTimestamps.first() > 4_000L) {
                            bufferingTimestamps.removeFirst()
                        }

                        // Si el stream en vivo ya estaba sonando y cae a BUFFERING con isLoading == false
                        // (el servidor cerró la conexión con EOF) o si oscila >= 3 veces en 4s,
                        // detenemos ExoPlayer de inmediato y forzamos reconexión limpia.
                        if ((hasReachedReadyForCurrentItem && !exoPlayer.isLoading) || bufferingTimestamps.size >= 3) {
                            hasReachedReadyForCurrentItem = false
                            bufferingTimestamps.clear()
                            bufferingWatchdogJob?.cancel()
                            stableReadyJob?.cancel()
                            exoPlayer.stop()
                            handlePlaybackError()
                            return
                        }

                        bufferingWatchdogJob?.cancel()
                        bufferingWatchdogJob = serviceScope.launch {
                            delay(20_000L)
                            if (userWantsPlayback && exoPlayer.playbackState == Player.STATE_BUFFERING) {
                                hasReachedReadyForCurrentItem = false
                                bufferingTimestamps.clear()
                                exoPlayer.stop()
                                handlePlaybackError()
                            }
                        }
                    }
                    Player.STATE_ENDED -> {
                        bufferingWatchdogJob?.cancel()
                        stableReadyJob?.cancel()
                        if (userWantsPlayback && currentStationUuid != null) {
                            hasReachedReadyForCurrentItem = false
                            bufferingTimestamps.clear()
                            exoPlayer.stop()
                            handlePlaybackError()
                        }
                    }
                    Player.STATE_IDLE -> {
                        bufferingWatchdogJob?.cancel()
                        stableReadyJob?.cancel()
                    }
                }
            }
        })

        val basePlayer: Player = try {
            val remotePlayer = RemoteCastPlayer.Builder(this)
                .setMediaItemConverter(LiveRadioMediaItemConverter())
                .build()
            CastPlayer.Builder(this)
                .setLocalPlayer(exoPlayer)
                .setRemotePlayer(remotePlayer)
                .setTransferCallback { sourcePlayer, targetPlayer ->
                    if (targetPlayer === exoPlayer) {
                        // Cast -> Local (desconexión o suspensión temporal de Wi-Fi):
                        // Nunca reproducir automáticamente en el altavoz del teléfono.
                        wasPlayingOnCast = sourcePlayer.playWhenReady || userWantsPlayback
                        userWantsPlayback = false
                        hasReachedReadyForCurrentItem = false
                        bufferingTimestamps.clear()
                        reconnectJob?.cancel()
                        bufferingWatchdogJob?.cancel()
                        stableReadyJob?.cancel()
                        retryAttempt = 0

                        PlayerTransferState.builderFromPlayer(sourcePlayer)
                            .setPlayWhenReady(false)
                            .build()
                            .setToPlayer(targetPlayer)

                        // Forzar STATE_IDLE en sourcePlayer (RemoteCastPlayer ya tiene remoteMediaClient = null)
                        // para evitar que CastPlayerImpl.updateActivePlayer() llame a exoPlayer.prepare()
                        sourcePlayer.stop()
                        releaseCastLocks()
                    } else {
                        // Local -> Cast (inicio de sesión o reanudación tras microcorte Wi-Fi):
                        val shouldPlay = userWantsPlayback || sourcePlayer.playWhenReady || wasPlayingOnCast
                        wasPlayingOnCast = false
                        if (shouldPlay) {
                            userWantsPlayback = true
                            acquireCastLocks()
                        }

                        if (isCastReceiverAlreadyPlayingCurrentStation()) {
                            // La sesión se ha reanudado y el Nest Mini ya sigue reproduciendo la emisora:
                            // no enviar queueLoad nuevo para no interrumpir el audio en el altavoz.
                            sourcePlayer.stop()
                        } else {
                            PlayerTransferState.builderFromPlayer(sourcePlayer)
                                .setPlayWhenReady(shouldPlay)
                                .build()
                                .setToPlayer(targetPlayer)
                        }
                    }
                }
                .build()
        } catch (_: Exception) {
            exoPlayer
        }

        basePlayer.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val id = mediaItem?.mediaId
                if (!id.isNullOrBlank()) {
                    currentStationUuid = id
                    hasReachedReadyForCurrentItem = false
                    bufferingTimestamps.clear()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    reconnectJob?.cancel()
                    stableReadyJob?.cancel()
                    stableReadyJob = serviceScope.launch {
                        delay(5_000L)
                        if (basePlayer.playbackState == Player.STATE_READY && basePlayer.isPlaying) {
                            retryAttempt = 0
                            bufferingTimestamps.clear()
                        }
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    stableReadyJob?.cancel()
                    if (userWantsPlayback && currentStationUuid != null) {
                        handlePlaybackError()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && currentStationUuid != null) {
                    userWantsPlayback = true
                    reconnectJob?.cancel()
                    if (isRemotePlaybackActive()) {
                        acquireCastLocks()
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                handlePlaybackError()
            }
        })

        player = basePlayer

        val wrappedPlayer = RadioForwardingPlayer(
            basePlayer,
            onNext = { playNextStation() },
            onPrevious = { playPreviousStation() },
            onPlayRequested = {
                playbackCoordinator?.onRadioStarted()
                if (currentStationUuid == null) {
                    currentStationUuid = basePlayer.currentMediaItem?.mediaId
                }
                userWantsPlayback = true
                wasPlayingOnCast = false
                if (isRemotePlaybackActive()) {
                    acquireCastLocks()
                }
            },
            onMediaItemChosen = { mediaItem ->
                if (mediaItem.mediaId.isNotBlank()) {
                    currentStationUuid = mediaItem.mediaId
                }
                hasReachedReadyForCurrentItem = false
                bufferingTimestamps.clear()
                userWantsPlayback = true
                wasPlayingOnCast = false
            },
            onPauseOrStop = {
                userWantsPlayback = false
                wasPlayingOnCast = false
                hasReachedReadyForCurrentItem = false
                bufferingTimestamps.clear()
                reconnectJob?.cancel()
                bufferingWatchdogJob?.cancel()
                stableReadyJob?.cancel()
                retryAttempt = 0
                releaseCastLocks()
            },
            onCleared = {
                currentStationUuid = null
                currentResolvedStreamUrl = null
                userWantsPlayback = false
                wasPlayingOnCast = false
                hasReachedReadyForCurrentItem = false
                bufferingTimestamps.clear()
                reconnectJob?.cancel()
                bufferingWatchdogJob?.cancel()
                stableReadyJob?.cancel()
                retryAttempt = 0
                releaseCastLocks()
            }
        )
        forwardingPlayer = wrappedPlayer

        val sessionActivityIntent = Intent(this, MainActivity::class.java)
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            sessionActivityIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, wrappedPlayer)
            .setId("RadioPlaybackServiceSession")
            .setCallback(MediaSessionCallback())
            .setSessionActivity(sessionActivityPendingIntent)
            .build()

        setupNetworkMonitoring()
    }

    private fun initPowerAndWifiLocks() {
        try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiLockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifiManager?.createWifiLock(wifiLockMode, "MiRadio:CastWifiLock")?.apply {
                setReferenceCounted(false)
            }
        } catch (_: Exception) {
        }

        try {
            val powerManager = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            castWakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "MiRadio:CastWakeLock"
            )?.apply {
                setReferenceCounted(false)
            }
        } catch (_: Exception) {
        }
    }

    private fun acquireCastLocks() {
        try {
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Exception) {
        }
        try {
            if (castWakeLock?.isHeld == false) {
                castWakeLock?.acquire(4 * 60 * 60 * 1000L) // Máx 4h por sesión continua
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseCastLocks() {
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {
        }
        try {
            if (castWakeLock?.isHeld == true) {
                castWakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun isRemotePlaybackActive(): Boolean {
        return player?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
    }

    private fun isCastSessionConnectedOrResuming(): Boolean {
        if (isRemotePlaybackActive()) return true
        return try {
            val session = CastContext.getSharedInstance(this).sessionManager.currentCastSession
            session != null && (session.isConnected || session.isConnecting || session.isResuming || session.isSuspended)
        } catch (_: Exception) {
            false
        }
    }

    private fun isCastReceiverAlreadyPlayingCurrentStation(): Boolean {
        val targetUuid = currentStationUuid ?: return false
        val targetUrl = currentResolvedStreamUrl
        return try {
            val client = CastContext.getSharedInstance(this)
                .sessionManager
                .currentCastSession
                ?.remoteMediaClient ?: return false
            val state = client.playerState
            val isActiveState = state == MediaStatus.PLAYER_STATE_PLAYING ||
                state == MediaStatus.PLAYER_STATE_BUFFERING ||
                state == MediaStatus.PLAYER_STATE_LOADING
            if (!isActiveState) return false
            val info = client.mediaInfo ?: return false
            val remoteId = info.contentId.orEmpty()
            val remoteUrl = info.contentUrl.orEmpty()
            remoteId == targetUuid ||
                (!targetUrl.isNullOrBlank() && (remoteUrl == targetUrl || remoteId == targetUrl))
        } catch (_: Exception) {
            false
        }
    }

    private fun stopForPodcast() {
        playJob?.cancel()
        userWantsPlayback = false
        wasPlayingOnCast = false
        currentStationUuid = null
        currentResolvedStreamUrl = null
        hasReachedReadyForCurrentItem = false
        bufferingTimestamps.clear()
        reconnectJob?.cancel()
        bufferingWatchdogJob?.cancel()
        stableReadyJob?.cancel()
        retryAttempt = 0
        releaseCastLocks()
        player?.stop()
        player?.clearMediaItems()
    }

    private fun setupNetworkMonitoring() {
        try {
            connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    serviceScope.launch {
                        // Si estamos en Cast o reanudando una sesión Cast, no forzar reconexión desde el móvil
                        if (isCastSessionConnectedOrResuming() || wasPlayingOnCast) return@launch
                        if (userWantsPlayback && (player?.playbackState == Player.STATE_IDLE || retryAttempt > 0)) {
                            reconnectJob?.cancel()
                            delay(800) // Breve pausa para estabilizar la ruta IP tras salir del túnel
                            if (userWantsPlayback && !isCastSessionConnectedOrResuming() && !wasPlayingOnCast) {
                                reconnectCurrentStation()
                            }
                        }
                    }
                }
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            networkCallback?.let { connectivityManager?.registerNetworkCallback(request, it) }
        } catch (_: Exception) {
        }
    }

    private fun handlePlaybackError() {
        // Si el reproductor activo es Cast y el receptor sigue reproduciendo o la sesión está suspendida,
        // no machacar el stream del Nest Mini con recargas desde el teléfono.
        if (wasPlayingOnCast) return
        if (isRemotePlaybackActive()) {
            val shouldRetryCast = try {
                val client = CastContext.getSharedInstance(this)
                    .sessionManager
                    .currentCastSession
                    ?.remoteMediaClient
                client != null &&
                    client.playerState == MediaStatus.PLAYER_STATE_IDLE &&
                    client.idleReason == MediaStatus.IDLE_REASON_ERROR
            } catch (_: Exception) {
                false
            }
            if (!shouldRetryCast) return
        }

        val stationUuid = currentStationUuid ?: player?.currentMediaItem?.mediaId
        if (!userWantsPlayback || stationUuid.isNullOrBlank()) return
        currentStationUuid = stationUuid
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            retryAttempt++
            val delayMs = when (retryAttempt) {
                1 -> 2_000L
                2 -> 4_000L
                3 -> 7_000L
                4 -> 10_000L
                else -> 15_000L
            }
            delay(delayMs)
            if (userWantsPlayback && !wasPlayingOnCast) {
                reconnectCurrentStation()
            }
        }
    }

    private fun reconnectCurrentStation() {
        val stationUuid = currentStationUuid ?: player?.currentMediaItem?.mediaId ?: return
        val station = stationsList.find { it.stationuuid == stationUuid }
            ?: currentStationSnapshot?.takeIf { it.stationuuid == stationUuid }
            ?: return
        playStation(station)
    }

    fun playNextStation() {
        if (stationsList.isEmpty()) return
        val currentUuid = currentStationUuid
            ?: currentStationSnapshot?.stationuuid
            ?: player?.currentMediaItem?.mediaId
        val currentIndex = stationsList.indexOfFirst { it.stationuuid == currentUuid }
        val nextIndex = if (currentIndex == -1 || currentIndex >= stationsList.size - 1) 0 else currentIndex + 1
        playStation(stationsList[nextIndex])
    }

    fun playPreviousStation() {
        if (stationsList.isEmpty()) return
        val currentUuid = currentStationUuid
            ?: currentStationSnapshot?.stationuuid
            ?: player?.currentMediaItem?.mediaId
        val currentIndex = stationsList.indexOfFirst { it.stationuuid == currentUuid }
        val prevIndex = if (currentIndex <= 0) stationsList.size - 1 else currentIndex - 1
        playStation(stationsList[prevIndex])
    }

    fun playStation(station: Station) {
        playbackCoordinator?.onRadioStarted()
        userWantsPlayback = true
        wasPlayingOnCast = false
        currentStationUuid = station.stationuuid
        currentStationSnapshot = station
        hasReachedReadyForCurrentItem = false
        bufferingTimestamps.clear()
        if (isRemotePlaybackActive()) {
            acquireCastLocks()
        }

        // Guardar última emisora para auto-play al reiniciar (única fuente de verdad - A1)
        try {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_STATION_UUID, station.stationuuid)
                .apply()
        } catch (_: Exception) {
        }

        playJob?.cancel()
        playJob = serviceScope.launch {
            val originalUrl = station.url_resolved.ifBlank { station.url }
            val overriddenUrl = StationStreamOverrides.getStreamUrl(originalUrl, station.stationuuid)
            val streamUrl = StreamResolver.resolve(overriddenUrl)
            if (streamUrl.isNotBlank() && userWantsPlayback && currentStationUuid == station.stationuuid) {
                currentResolvedStreamUrl = streamUrl
                val metadataBuilder = MediaMetadata.Builder()
                    .setTitle(station.name)
                    .setArtist(station.country.ifBlank { "Mi Radio" })
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                if (station.favicon.isNotBlank()) {
                    runCatching { Uri.parse(station.favicon) }.getOrNull()?.let {
                        metadataBuilder.setArtworkUri(it)
                    }
                }
                val mediaItem = MediaItem.Builder()
                    .setMediaId(station.stationuuid)
                    .setUri(streamUrl)
                    .setMediaMetadata(metadataBuilder.build())
                    .build()
                val p = player ?: return@launch
                p.setMediaItem(mediaItem)
                p.prepare()
                p.play()
            } else if (streamUrl.isBlank() && userWantsPlayback) {
                handlePlaybackError()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        playbackCoordinator?.unregisterRadioStopHandler(stopForPodcastHandler)
        playJob?.cancel()
        serviceScope.cancel()
        reconnectJob?.cancel()
        bufferingWatchdogJob?.cancel()
        stableReadyJob?.cancel()
        releaseCastLocks()
        networkCallback?.let {
            try {
                connectivityManager?.unregisterNetworkCallback(it)
            } catch (_: Exception) {
            }
        }
        val session = mediaSession
        mediaSession = null
        val fp = forwardingPlayer
        forwardingPlayer = null
        val p = player
        player = null
        p?.release()
        fp?.release()
        session?.release()
        super.onDestroy()
    }

    private inner class MediaSessionCallback : MediaSession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_PLAY_STATION, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_PLAY_STATION) {
                val uuid = args.getString(EXTRA_STATION_UUID).orEmpty()
                if (uuid.isNotBlank()) {
                    val saved = stationsList.find { it.stationuuid == uuid }
                    val station = saved ?: Station(
                        stationuuid = uuid,
                        name = args.getString(EXTRA_STATION_NAME).orEmpty(),
                        url = args.getString(EXTRA_STATION_URL).orEmpty(),
                        url_resolved = args.getString(EXTRA_STATION_URL_RESOLVED).orEmpty(),
                        homepage = "",
                        favicon = args.getString(EXTRA_STATION_FAVICON).orEmpty(),
                        country = args.getString(EXTRA_STATION_COUNTRY).orEmpty(),
                        codec = "",
                        bitrate = 0,
                        tags = ""
                    )
                    playStation(station)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent
        ): Boolean {
            val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }

            if (keyEvent != null) {
                val keyCode = keyEvent.keyCode
                val isNext = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ||
                    keyCode == KeyEvent.KEYCODE_CHANNEL_UP ||
                    keyCode == KeyEvent.KEYCODE_MEDIA_STEP_FORWARD ||
                    keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
                    keyCode == KeyEvent.KEYCODE_NAVIGATE_NEXT ||
                    keyCode == KeyEvent.KEYCODE_PAGE_UP

                val isPrev = keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ||
                    keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN ||
                    keyCode == KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD ||
                    keyCode == KeyEvent.KEYCODE_MEDIA_REWIND ||
                    keyCode == KeyEvent.KEYCODE_NAVIGATE_PREVIOUS ||
                    keyCode == KeyEvent.KEYCODE_PAGE_DOWN

                if (isNext) {
                    if (keyEvent.action == KeyEvent.ACTION_DOWN) {
                        playNextStation()
                    }
                    return true
                }

                if (isPrev) {
                    if (keyEvent.action == KeyEvent.ACTION_DOWN) {
                        playPreviousStation()
                    }
                    return true
                }
            }
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
    }

    private class RadioForwardingPlayer(
        player: Player,
        private val onNext: () -> Unit,
        private val onPrevious: () -> Unit,
        private val onPlayRequested: () -> Unit,
        private val onMediaItemChosen: (MediaItem) -> Unit,
        private val onPauseOrStop: () -> Unit,
        private val onCleared: () -> Unit
    ) : ForwardingPlayer(player) {

        override fun setMediaItem(mediaItem: MediaItem) {
            onMediaItemChosen(mediaItem)
            super.setMediaItem(mediaItem)
        }

        override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
            onMediaItemChosen(mediaItem)
            super.setMediaItem(mediaItem, startPositionMs)
        }

        override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
            onMediaItemChosen(mediaItem)
            super.setMediaItem(mediaItem, resetPosition)
        }

        override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
            mediaItems.firstOrNull()?.let(onMediaItemChosen)
            super.setMediaItems(mediaItems, resetPosition)
        }

        override fun setMediaItems(
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ) {
            mediaItems.getOrNull(startIndex)?.let(onMediaItemChosen)
            super.setMediaItems(mediaItems, startIndex, startPositionMs)
        }

        override fun play() {
            onPlayRequested()
            if (playbackState == Player.STATE_IDLE && mediaItemCount > 0) {
                prepare()
            }
            super.play()
        }

        override fun pause() {
            onPauseOrStop()
            super.pause()
        }

        override fun stop() {
            onPauseOrStop()
            super.stop()
        }

        override fun clearMediaItems() {
            onCleared()
            super.clearMediaItems()
        }

        override fun getAvailableCommands(): Player.Commands {
            return super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return when (command) {
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                else -> super.isCommandAvailable(command)
            }
        }

        override fun hasNextMediaItem(): Boolean = true
        override fun hasPreviousMediaItem(): Boolean = true

        override fun seekToNext() {
            onNext()
        }

        override fun seekToNextMediaItem() {
            onNext()
        }

        override fun seekToPrevious() {
            onPrevious()
        }

        override fun seekToPreviousMediaItem() {
            onPrevious()
        }
    }

    /**
     * Convierte cada emisora en un flujo de audio en directo (STREAM_TYPE_LIVE) para Google Cast,
     * evitando que DefaultMediaItemConverter fuerce STREAM_TYPE_BUFFERED.
     */
    private class LiveRadioMediaItemConverter : MediaItemConverter {
        private val defaultConverter = DefaultMediaItemConverter()

        override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem {
            val defaultQueueItem = defaultConverter.toMediaQueueItem(mediaItem)
            val originalInfo = defaultQueueItem.media ?: return defaultQueueItem
            val contentUrl = originalInfo.contentUrl
                ?: mediaItem.localConfiguration?.uri?.toString().orEmpty()
            val contentId = originalInfo.contentId.ifBlank { contentUrl }
            val mimeType = originalInfo.contentType
                ?: mediaItem.localConfiguration?.mimeType
                ?: inferRadioMimeType(contentUrl)

            val liveInfo = MediaInfo.Builder(contentId)
                .setStreamType(MediaInfo.STREAM_TYPE_LIVE)
                .setContentType(mimeType)
                .setContentUrl(contentUrl)
                .setStreamDuration(MediaInfo.UNKNOWN_DURATION)
                .apply {
                    originalInfo.metadata?.let { setMetadata(it) }
                    originalInfo.customData?.let { setCustomData(it) }
                }
                .build()

            return MediaQueueItem.Builder(liveInfo).build()
        }

        override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem {
            return try {
                defaultConverter.toMediaItem(mediaQueueItem)
            } catch (_: Exception) {
                val info = mediaQueueItem.media
                val url = info?.contentUrl ?: info?.contentId.orEmpty()
                val id = info?.contentId.orEmpty()
                val title = info?.metadata
                    ?.getString(com.google.android.gms.cast.MediaMetadata.KEY_TITLE)
                    .orEmpty()
                val artist = info?.metadata
                    ?.getString(com.google.android.gms.cast.MediaMetadata.KEY_ARTIST)
                    .orEmpty()
                MediaItem.Builder()
                    .setMediaId(id)
                    .setUri(url)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(title)
                            .setArtist(artist)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                            .build()
                    )
                    .build()
            }
        }

        private fun inferRadioMimeType(url: String): String {
            val clean = url.substringBefore('?').lowercase()
            return when {
                clean.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                clean.endsWith(".aac") -> MimeTypes.AUDIO_AAC
                clean.endsWith(".ogg") || clean.endsWith(".opus") -> MimeTypes.AUDIO_OGG
                clean.endsWith(".flac") -> MimeTypes.AUDIO_FLAC
                else -> MimeTypes.AUDIO_MPEG
            }
        }
    }

    companion object {
        const val PREFS_NAME = "miradio_prefs"
        const val KEY_LAST_STATION_UUID = "last_station_uuid"
        const val ACTION_PLAY_STATION = "com.miradio.action.PLAY_STATION"
        const val EXTRA_STATION_UUID = "station_uuid"
        const val EXTRA_STATION_NAME = "station_name"
        const val EXTRA_STATION_URL = "station_url"
        const val EXTRA_STATION_URL_RESOLVED = "station_url_resolved"
        const val EXTRA_STATION_COUNTRY = "station_country"
        const val EXTRA_STATION_FAVICON = "station_favicon"
    }
}
