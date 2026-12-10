package com.miradio.podcast.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata as CastMediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.google.common.util.concurrent.MoreExecutors
import com.miradio.player.PlaybackCoordinator
import com.miradio.podcast.data.local.EpisodeEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackUiState(
    val currentEpisode: EpisodeEntity? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isCasting: Boolean = false,
    val castDeviceName: String? = null,
    val castVolume: Float = 1.0f,
    val isCastMuted: Boolean = false
)

class PlayerController(
    private val context: Context,
    private val playbackCoordinator: PlaybackCoordinator,
    private val onProgressUpdate: suspend (guid: String, positionMs: Long, durationMs: Long) -> Unit,
    private val onEpisodeCompleted: suspend (guid: String) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pauseForRadioHandler: () -> Unit = { onRadioPlayStarted() }

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private var mediaController: MediaController? = null
    private var castContext: CastContext? = null
    private var currentCastSession: CastSession? = null
    private var progressPollingJob: Job? = null
    private var lastSavedSecond: Long = -1L
    private var isPodcastCastActive: Boolean = false

    // Petición de reproducción local recibida antes de que el MediaController conecte
    private var pendingLocalPrepare: (() -> Unit)? = null

    // Evita marcar dos veces el mismo episodio como completado (local + Cast)
    private var completedGuid: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (_playbackState.value.isCasting && isPodcastCastActive) return
            _playbackState.update { it.copy(isPlaying = isPlaying) }
            updateProgressFromLocalPlayer()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (_playbackState.value.isCasting && isPodcastCastActive) return
            if (playbackState == Player.STATE_ENDED) {
                handleEpisodeEnded()
                return
            }
            val buffering = playbackState == Player.STATE_BUFFERING
            val duration = mediaController?.duration?.coerceAtLeast(0L) ?: 0L
            _playbackState.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = if (duration > 0) duration else it.durationMs
                )
            }
        }
    }

    private val remoteMediaClientCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            if (!isPodcastCastActive) return
            val client = currentCastSession?.remoteMediaClient ?: return
            val playerState = client.playerState
            if (playerState == MediaStatus.PLAYER_STATE_IDLE &&
                client.idleReason == MediaStatus.IDLE_REASON_FINISHED
            ) {
                handleEpisodeEnded()
                return
            }
            val isPlaying = playerState == MediaStatus.PLAYER_STATE_PLAYING
            val isBuffering = playerState == MediaStatus.PLAYER_STATE_BUFFERING ||
                playerState == MediaStatus.PLAYER_STATE_LOADING
            val duration = client.streamDuration.coerceAtLeast(0L)
            val position = client.approximateStreamPosition.coerceAtLeast(0L)

            _playbackState.update {
                it.copy(
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    currentPositionMs = if (position > 0) position else it.currentPositionMs,
                    durationMs = if (duration > 0) duration else it.durationMs
                )
            }
        }
    }

    private val castListener = object : Cast.Listener() {
        override fun onVolumeChanged() {
            updateCastVolumeState()
        }
    }

    private val castSessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {}

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            attachCastSession(session, handoffCurrentMedia = true)
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {}

        override fun onSessionEnding(session: CastSession) {}

        override fun onSessionEnded(session: CastSession, error: Int) {
            detachCastSession()
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {}

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            attachCastSession(session, handoffCurrentMedia = false)
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {}

        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }

    init {
        playbackCoordinator.registerPodcastPauseHandler(pauseForRadioHandler)
        initMediaController()
        initCastContext()
        startProgressLoop()
    }

    private fun initMediaController() {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PodcastPlaybackService::class.java)
        )
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener(
            {
                try {
                    mediaController = controllerFuture.get()?.apply {
                        addListener(playerListener)
                    }
                    pendingLocalPrepare?.let { pending ->
                        pendingLocalPrepare = null
                        pending()
                    }
                } catch (_: Exception) {
                }
            },
            MoreExecutors.directExecutor()
        )
    }

    private fun initCastContext() {
        try {
            val ctx = CastContext.getSharedInstance(context)
            castContext = ctx
            ctx.sessionManager.addSessionManagerListener(castSessionListener, CastSession::class.java)
            ctx.sessionManager.currentCastSession?.let { activeSession ->
                if (activeSession.isConnected) {
                    attachCastSession(activeSession, handoffCurrentMedia = false)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun attachCastSession(session: CastSession, handoffCurrentMedia: Boolean) {
        try {
            currentCastSession?.removeCastListener(castListener)
        } catch (_: Exception) {}
        currentCastSession?.remoteMediaClient?.unregisterCallback(remoteMediaClientCallback)
        currentCastSession = session
        try {
            session.addCastListener(castListener)
        } catch (_: Exception) {}
        session.remoteMediaClient?.registerCallback(remoteMediaClientCallback)

        val deviceName = session.castDevice?.friendlyName ?: "Google Home / Cast"

        _playbackState.update {
            it.copy(
                isCasting = true,
                castDeviceName = deviceName
            )
        }
        updateCastVolumeState()

        if (isPodcastCastActive) {
            val currentEp = _playbackState.value.currentEpisode
            val currentPos = mediaController?.currentPosition?.coerceAtLeast(0L)
                ?: _playbackState.value.currentPositionMs
            val wasPlaying = mediaController?.isPlaying == true || _playbackState.value.isPlaying

            mediaController?.pause()

            if (handoffCurrentMedia && currentEp != null) {
                loadEpisodeOnCast(currentEp, startPositionMs = currentPos, autoPlay = wasPlaying)
            }
        }
    }

    private fun detachCastSession() {
        val castPos = if (isPodcastCastActive) {
            currentCastSession?.remoteMediaClient?.approximateStreamPosition?.coerceAtLeast(0L)
                ?: _playbackState.value.currentPositionMs
        } else {
            _playbackState.value.currentPositionMs
        }
        try {
            currentCastSession?.removeCastListener(castListener)
        } catch (_: Exception) {}
        currentCastSession?.remoteMediaClient?.unregisterCallback(remoteMediaClientCallback)
        currentCastSession = null

        _playbackState.update {
            it.copy(
                isCasting = false,
                castDeviceName = null,
                isPlaying = false,
                currentPositionMs = castPos
            )
        }

        val currentEp = _playbackState.value.currentEpisode
        if (isPodcastCastActive && currentEp != null) {
            prepareLocalEpisode(currentEp, startPositionMs = castPos, playWhenReady = false)
        }
    }

    fun playEpisode(episode: EpisodeEntity) {
        playbackCoordinator.onPodcastStarted()
        isPodcastCastActive = true
        completedGuid = null
        val savedPosition = if (_playbackState.value.currentEpisode?.guid == episode.guid) {
            _playbackState.value.currentPositionMs
        } else {
            episode.lastPlayedPositionMs
        }
        // Si el episodio se quedó en los últimos segundos (o terminó), empezar desde el principio
        val knownDuration = episode.durationMs.takeIf { it > 0 }
            ?: _playbackState.value.durationMs.takeIf {
                _playbackState.value.currentEpisode?.guid == episode.guid
            } ?: 0L
        val resumePosition = if (knownDuration > 0 && savedPosition >= knownDuration - NEAR_END_MS) {
            0L
        } else {
            savedPosition
        }

        _playbackState.update {
            it.copy(
                currentEpisode = episode,
                currentPositionMs = resumePosition,
                durationMs = episode.durationMs
            )
        }

        if (_playbackState.value.isCasting && currentCastSession?.isConnected == true) {
            loadEpisodeOnCast(episode, startPositionMs = resumePosition, autoPlay = true)
        } else {
            prepareLocalEpisode(episode, startPositionMs = resumePosition, playWhenReady = true)
        }
    }

    private fun prepareLocalEpisode(
        episode: EpisodeEntity,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        val controller = mediaController
        if (controller == null) {
            // El MediaController aún está conectando: ejecutar en cuanto esté listo
            pendingLocalPrepare = { prepareLocalEpisode(episode, startPositionMs, playWhenReady) }
            return
        }
        val localFile = episode.localFilePath?.let { File(it) }
        val mediaUri = if (episode.isDownloaded && localFile != null && localFile.exists()) {
            Uri.fromFile(localFile)
        } else {
            Uri.parse(episode.audioUrl)
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(episode.podcastAuthor)
            .setAlbumTitle(episode.podcastTitle)
            .setSubtitle(episode.podcastTitle)

        if (episode.imageUrl.isNotBlank()) {
            metadataBuilder.setArtworkUri(Uri.parse(episode.imageUrl))
        }

        val mediaItem = MediaItem.Builder()
            .setMediaId(episode.guid)
            .setUri(mediaUri)
            .setMediaMetadata(metadataBuilder.build())
            .build()

        controller.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        controller.prepare()
        controller.playWhenReady = playWhenReady
    }

    private fun loadEpisodeOnCast(
        episode: EpisodeEntity,
        startPositionMs: Long,
        autoPlay: Boolean
    ) {
        val remoteClient = currentCastSession?.remoteMediaClient ?: return

        val castMetadata = CastMediaMetadata(CastMediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(CastMediaMetadata.KEY_TITLE, episode.title)
            putString(CastMediaMetadata.KEY_ARTIST, episode.podcastAuthor)
            putString(CastMediaMetadata.KEY_ALBUM_TITLE, episode.podcastTitle)
            if (episode.imageUrl.isNotBlank()) {
                addImage(WebImage(Uri.parse(episode.imageUrl)))
            }
        }

        val mediaInfo = MediaInfo.Builder(episode.audioUrl)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(inferAudioMimeType(episode.audioUrl))
            .setMetadata(castMetadata)
            .build()

        val loadRequest = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfo)
            .setAutoplay(autoPlay)
            .setCurrentTime(startPositionMs.coerceAtLeast(0L))
            .build()

        remoteClient.load(loadRequest)
    }

    fun onRadioPlayStarted() {
        isPodcastCastActive = false
        mediaController?.pause()
        _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    fun pausePlayback() {
        if (_playbackState.value.isCasting && isPodcastCastActive) {
            currentCastSession?.remoteMediaClient?.pause()
        } else {
            mediaController?.pause()
        }
        _playbackState.update { it.copy(isPlaying = false) }
    }

    fun togglePlayPause() {
        val state = _playbackState.value
        if (state.currentEpisode == null) return

        if (state.isCasting) {
            if (!isPodcastCastActive) {
                playbackCoordinator.onPodcastStarted()
                isPodcastCastActive = true
                loadEpisodeOnCast(
                    episode = state.currentEpisode,
                    startPositionMs = state.currentPositionMs,
                    autoPlay = true
                )
            } else {
                if (!state.isPlaying) {
                    playbackCoordinator.onPodcastStarted()
                }
                currentCastSession?.remoteMediaClient?.togglePlayback()
            }
        } else {
            isPodcastCastActive = true
            val controller = mediaController
            if (controller == null) {
                playbackCoordinator.onPodcastStarted()
                prepareLocalEpisode(
                    episode = state.currentEpisode,
                    startPositionMs = state.currentPositionMs,
                    playWhenReady = true
                )
                return
            }
            if (controller.isPlaying) {
                controller.pause()
            } else {
                playbackCoordinator.onPodcastStarted()
                if (controller.playbackState == Player.STATE_IDLE ||
                    controller.playbackState == Player.STATE_ENDED ||
                    controller.mediaItemCount == 0
                ) {
                    completedGuid = null
                    prepareLocalEpisode(
                        episode = state.currentEpisode,
                        startPositionMs = state.currentPositionMs,
                        playWhenReady = true
                    )
                } else {
                    controller.play()
                }
            }
        }
    }

    /** Fin del episodio (local o Cast): posición a 0 y marca de escuchado. */
    private fun handleEpisodeEnded() {
        val ep = _playbackState.value.currentEpisode ?: return
        if (completedGuid == ep.guid) return
        completedGuid = ep.guid
        lastSavedSecond = -1L
        _playbackState.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                currentPositionMs = 0L,
                currentEpisode = ep.copy(isCompleted = true, lastPlayedPositionMs = 0L)
            )
        }
        scope.launch {
            runCatching { onEpisodeCompleted(ep.guid) }
        }
    }

    fun seekTo(positionMs: Long) {
        val safePosition = positionMs.coerceAtLeast(0L)
        _playbackState.update { it.copy(currentPositionMs = safePosition) }

        if (_playbackState.value.isCasting && isPodcastCastActive) {
            val seekOptions = MediaSeekOptions.Builder()
                .setPosition(safePosition)
                .build()
            currentCastSession?.remoteMediaClient?.seek(seekOptions)
        } else {
            mediaController?.seekTo(safePosition)
        }
    }

    fun skipBackward(millis: Long = 10_000L) {
        val target = (_playbackState.value.currentPositionMs - millis).coerceAtLeast(0L)
        seekTo(target)
    }

    fun skipForward(millis: Long = 30_000L) {
        val duration = _playbackState.value.durationMs
        val rawTarget = _playbackState.value.currentPositionMs + millis
        val target = if (duration > 0) rawTarget.coerceAtMost(duration) else rawTarget
        seekTo(target)
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 0.8f)
        val current = _playbackState.value.playbackSpeed
        val nextIndex = (speeds.indexOfFirst { it == current } + 1) % speeds.size
        val nextSpeed = speeds[nextIndex]

        _playbackState.update { it.copy(playbackSpeed = nextSpeed) }
        if (_playbackState.value.isCasting && isPodcastCastActive) {
            currentCastSession?.remoteMediaClient?.setPlaybackRate(nextSpeed.toDouble())
        } else {
            mediaController?.setPlaybackSpeed(nextSpeed)
        }
    }

    private fun startProgressLoop() {
        progressPollingJob?.cancel()
        progressPollingJob = scope.launch {
            while (isActive) {
                if (_playbackState.value.isCasting && isPodcastCastActive) {
                    val client = currentCastSession?.remoteMediaClient
                    if (client != null && _playbackState.value.isPlaying) {
                        val pos = client.approximateStreamPosition.coerceAtLeast(0L)
                        val dur = client.streamDuration.coerceAtLeast(0L)
                        _playbackState.update {
                            it.copy(
                                currentPositionMs = pos,
                                durationMs = if (dur > 0) dur else it.durationMs
                            )
                        }
                        maybePersistProgress(pos, dur)
                    }
                } else {
                    updateProgressFromLocalPlayer()
                }
                delay(1_000L)
            }
        }
    }

    private fun updateProgressFromLocalPlayer() {
        val controller = mediaController ?: return
        if (_playbackState.value.currentEpisode == null) return
        // Tras terminar, mantener la posición a 0 (no la del final del audio)
        if (controller.playbackState == Player.STATE_ENDED) return
        val pos = controller.currentPosition.coerceAtLeast(0L)
        val dur = controller.duration.coerceAtLeast(0L)
        _playbackState.update {
            it.copy(
                currentPositionMs = pos,
                durationMs = if (dur > 0) dur else it.durationMs
            )
        }
        if (controller.isPlaying) {
            scope.launch {
                maybePersistProgress(pos, dur)
            }
        }
    }

    private suspend fun maybePersistProgress(positionMs: Long, durationMs: Long) {
        val currentEp = _playbackState.value.currentEpisode ?: return
        val currentSec = positionMs / 5_000L
        if (currentSec != lastSavedSecond && positionMs > 0L) {
            lastSavedSecond = currentSec
            onProgressUpdate(currentEp.guid, positionMs, durationMs)
        }
    }

    private fun updateCastVolumeState() {
        val session = currentCastSession ?: return
        try {
            val vol = session.volume.toFloat().coerceIn(0f, 1f)
            val muted = session.isMute
            _playbackState.update {
                it.copy(
                    castVolume = vol,
                    isCastMuted = muted
                )
            }
        } catch (_: Exception) {
        }
    }

    fun setCastVolume(volume: Float) {
        val safeVol = volume.coerceIn(0f, 1f)
        _playbackState.update { it.copy(castVolume = safeVol, isCastMuted = false) }
        try {
            currentCastSession?.volume = safeVol.toDouble()
        } catch (_: Exception) {
        }
    }

    fun setCastMute(mute: Boolean) {
        _playbackState.update { it.copy(isCastMuted = mute) }
        try {
            currentCastSession?.isMute = mute
        } catch (_: Exception) {
        }
    }

    fun toggleCastMute() {
        val nextMute = !_playbackState.value.isCastMuted
        setCastMute(nextMute)
    }

    fun release() {
        progressPollingJob?.cancel()
        playbackCoordinator.unregisterPodcastPauseHandler(pauseForRadioHandler)
        try {
            currentCastSession?.removeCastListener(castListener)
        } catch (_: Exception) {}
        try {
            castContext?.sessionManager?.removeSessionManagerListener(
                castSessionListener,
                CastSession::class.java
            )
        } catch (_: Exception) {}
        mediaController?.removeListener(playerListener)
        mediaController?.release()
    }

    companion object {
        private const val NEAR_END_MS = 10_000L

        internal fun inferAudioMimeType(url: String): String {
            val cleanPath = url.lowercase().substringBefore('?').substringBefore('#')
            return when {
                cleanPath.endsWith(".m4a") || cleanPath.endsWith(".mp4") -> "audio/mp4"
                cleanPath.endsWith(".aac") -> "audio/aac"
                cleanPath.endsWith(".ogg") || cleanPath.endsWith(".oga") || cleanPath.endsWith(".opus") -> "audio/ogg"
                cleanPath.endsWith(".wav") -> "audio/wav"
                else -> "audio/mpeg"
            }
        }
    }
}
