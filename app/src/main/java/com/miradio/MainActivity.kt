package com.miradio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.miradio.player.ActiveAudioSource
import com.miradio.podcast.ui.PodcastViewModel
import com.miradio.ui.RadioScreen
import com.miradio.ui.theme.MiRadioTheme
import com.miradio.ui.viewmodel.RadioViewModel

class MainActivity : AppCompatActivity() {

    private val radioViewModel: RadioViewModel by viewModels()

    private val podcastViewModel: PodcastViewModel by viewModels {
        val app = application as RadioApp
        PodcastViewModel.provideFactory(
            repository = app.podcastRepository,
            playerController = app.podcastPlayerController
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )

        requestNotificationPermission()

        setContent {
            val isDarkMode by radioViewModel.isDarkMode.collectAsStateWithLifecycle()
            MiRadioTheme(darkTheme = isDarkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    RadioScreen(
                        radioViewModel = radioViewModel,
                        podcastViewModel = podcastViewModel
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as? RadioApp)?.cloudSyncManager?.triggerAutoSync("activity_start")
    }

    override fun onStop() {
        super.onStop()
        (application as? RadioApp)?.cloudSyncManager?.flushPendingSync()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val coordinator = (application as? RadioApp)?.playbackCoordinator
        val podcastPlayback = podcastViewModel.playbackState.value
        val isPodcastActive = podcastPlayback.isPlaying ||
            (coordinator?.activeSource?.value == ActiveAudioSource.PODCAST &&
                podcastPlayback.currentEpisode != null &&
                !radioViewModel.isPlaying.value)

        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_MEDIA_STEP_FORWARD,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_NAVIGATE_NEXT,
                KeyEvent.KEYCODE_PAGE_UP -> {
                    if (isPodcastActive) {
                        podcastViewModel.skipForward()
                    } else {
                        radioViewModel.playNextStation()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD,
                KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_NAVIGATE_PREVIOUS,
                KeyEvent.KEYCODE_PAGE_DOWN -> {
                    if (isPodcastActive) {
                        podcastViewModel.skipBackward()
                    } else {
                        radioViewModel.playPreviousStation()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_HEADSETHOOK -> {
                    if (isPodcastActive) {
                        podcastViewModel.togglePlayPause()
                    } else {
                        radioViewModel.togglePlayPause()
                    }
                    return true
                }
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_MEDIA_STEP_FORWARD,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_NAVIGATE_NEXT,
                KeyEvent.KEYCODE_PAGE_UP,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD,
                KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_NAVIGATE_PREVIOUS,
                KeyEvent.KEYCODE_PAGE_DOWN,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_HEADSETHOOK -> {
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
}
