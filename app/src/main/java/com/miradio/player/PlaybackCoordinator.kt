package com.miradio.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ActiveAudioSource {
    RADIO,
    PODCAST
}

/**
 * Coordinador global de reproducción a nivel de aplicación (A2, O2).
 * Garantiza exclusión mutua entre Radio y Podcasts tanto en primer plano como en segundo plano
 * e incluye temporizador de apagado automático (Sleep Timer).
 */
class PlaybackCoordinator {

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    private val _activeSource = MutableStateFlow(ActiveAudioSource.RADIO)
    val activeSource: StateFlow<ActiveAudioSource> = _activeSource.asStateFlow()

    private val _sleepTimerMinutesLeft = MutableStateFlow<Int?>(null)
    val sleepTimerMinutesLeft: StateFlow<Int?> = _sleepTimerMinutesLeft.asStateFlow()

    private var sleepTimerJob: Job? = null

    private val stopRadioCallbacks = LinkedHashSet<() -> Unit>()
    private val pausePodcastCallbacks = LinkedHashSet<() -> Unit>()

    @Synchronized
    fun registerRadioStopHandler(handler: () -> Unit) {
        stopRadioCallbacks.add(handler)
    }

    @Synchronized
    fun unregisterRadioStopHandler(handler: () -> Unit) {
        stopRadioCallbacks.remove(handler)
    }

    @Synchronized
    fun registerPodcastPauseHandler(handler: () -> Unit) {
        pausePodcastCallbacks.add(handler)
    }

    @Synchronized
    fun unregisterPodcastPauseHandler(handler: () -> Unit) {
        pausePodcastCallbacks.remove(handler)
    }

    fun onRadioStarted() {
        _activeSource.value = ActiveAudioSource.RADIO
        val handlers = synchronized(this) { pausePodcastCallbacks.toList() }
        handlers.forEach { it.invoke() }
    }

    fun onPodcastStarted() {
        _activeSource.value = ActiveAudioSource.PODCAST
        val handlers = synchronized(this) { stopRadioCallbacks.toList() }
        handlers.forEach { it.invoke() }
    }

    fun stopAllPlayback() {
        val radioHandlers = synchronized(this) { stopRadioCallbacks.toList() }
        val podcastHandlers = synchronized(this) { pausePodcastCallbacks.toList() }
        radioHandlers.forEach { it.invoke() }
        podcastHandlers.forEach { it.invoke() }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _sleepTimerMinutesLeft.value = null
            return
        }
        _sleepTimerMinutesLeft.value = minutes
        sleepTimerJob = scope.launch {
            var remaining = minutes
            while (remaining > 0) {
                delay(60_000L)
                remaining--
                _sleepTimerMinutesLeft.value = if (remaining > 0) remaining else null
            }
            stopAllPlayback()
        }
    }
}
