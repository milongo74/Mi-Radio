package com.miradio.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCoordinatorTest {

    @Test
    fun `onPodcastStarted switches activeSource and notifies radio stop handlers`() {
        val coordinator = PlaybackCoordinator()
        var radioStopped = false
        coordinator.registerRadioStopHandler { radioStopped = true }

        coordinator.onPodcastStarted()

        assertEquals(ActiveAudioSource.PODCAST, coordinator.activeSource.value)
        assertTrue(radioStopped)
    }

    @Test
    fun `onRadioStarted switches activeSource and notifies podcast pause handlers`() {
        val coordinator = PlaybackCoordinator()
        var podcastPaused = false
        coordinator.registerPodcastPauseHandler { podcastPaused = true }

        coordinator.onPodcastStarted()
        coordinator.onRadioStarted()

        assertEquals(ActiveAudioSource.RADIO, coordinator.activeSource.value)
        assertTrue(podcastPaused)
    }
}
