package com.miradio.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import androidx.media3.cast.CastPlayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.miradio.MainActivity
import com.miradio.RadioApp
import com.miradio.data.model.Station
import com.miradio.data.stream.StationStreamOverrides
import com.miradio.data.stream.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class RadioService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var player: Player? = null
    private var forwardingPlayer: Player? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var stationsList: List<Station> = emptyList()
    private var currentStationUuid: String? = null

    override fun onCreate() {
        super.onCreate()

        val app = application as? RadioApp
        if (app != null) {
            serviceScope.launch {
                app.repository.allStations.collectLatest { list ->
                    stationsList = list
                }
            }
        }

        val userAgent = "VLC/3.0.20 LibVLC/3.0.20"
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        val basePlayer: Player = try {
            CastPlayer.Builder(this)
                .setLocalPlayer(exoPlayer)
                .build()
        } catch (_: Exception) {
            exoPlayer
        }

        player = basePlayer

        val wrappedPlayer = RadioForwardingPlayer(
            basePlayer,
            onNext = { playNextStation() },
            onPrevious = { playPreviousStation() }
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
            .setCallback(MediaSessionCallback())
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    fun playNextStation() {
        if (stationsList.isEmpty()) return
        val currentUuid = currentStationUuid ?: player?.currentMediaItem?.mediaId
        val currentIndex = stationsList.indexOfFirst { it.stationuuid == currentUuid }
        val nextIndex = if (currentIndex == -1 || currentIndex >= stationsList.size - 1) 0 else currentIndex + 1
        playStation(stationsList[nextIndex])
    }

    fun playPreviousStation() {
        if (stationsList.isEmpty()) return
        val currentUuid = currentStationUuid ?: player?.currentMediaItem?.mediaId
        val currentIndex = stationsList.indexOfFirst { it.stationuuid == currentUuid }
        val prevIndex = if (currentIndex <= 0) stationsList.size - 1 else currentIndex - 1
        playStation(stationsList[prevIndex])
    }

    fun playStation(station: Station) {
        currentStationUuid = station.stationuuid
        serviceScope.launch {
            val originalUrl = station.url_resolved.ifBlank { station.url }
            val overriddenUrl = StationStreamOverrides.getStreamUrl(originalUrl, station.stationuuid)
            val streamUrl = StreamResolver.resolve(overriddenUrl)
            if (streamUrl.isNotBlank()) {
                val mediaItem = MediaItem.Builder()
                    .setMediaId(station.stationuuid)
                    .setUri(streamUrl)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(station.name)
                            .setArtist(station.country.ifBlank { "Mi Radio" })
                            .build()
                    )
                    .build()
                val p = player ?: return@launch
                p.setMediaItem(mediaItem)
                p.prepare()
                p.play()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        serviceScope.cancel()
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
        private val onPrevious: () -> Unit
    ) : ForwardingPlayer(player) {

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
}
