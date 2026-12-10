package com.miradio.podcast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.miradio.podcast.data.local.DownloadStatus
import com.miradio.podcast.data.local.EpisodeEntity
import com.miradio.podcast.data.local.PodcastEntity
import com.miradio.podcast.data.repository.PodcastRepository
import com.miradio.podcast.player.PlaybackUiState
import com.miradio.podcast.player.PlayerController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val results: List<PodcastEntity> = emptyList(),
    val errorMessage: String? = null
)

data class PodcastDetailUiState(
    val isLoadingFeed: Boolean = false,
    val errorMessage: String? = null
)

data class AddRssUiState(
    val isAdding: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class PodcastViewModel(
    val repository: PodcastRepository,
    val playerController: PlayerController
) : ViewModel() {

    // --- Estado de Búsqueda (iTunes API) ---
    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    // --- Suscripciones / Favoritos (Room) ---
    val subscribedPodcasts: StateFlow<List<PodcastEntity>> = repository.subscribedPodcasts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- Descargas Offline e Historial (Room) ---
    val downloadedEpisodes: StateFlow<List<EpisodeEntity>> = repository.downloadedEpisodes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyEpisodes: StateFlow<List<EpisodeEntity>> = repository.historyEpisodes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- Podcast seleccionado y sus Episodios RSS ---
    private val _selectedPodcastId = MutableStateFlow<Long?>(null)

    val selectedPodcast: StateFlow<PodcastEntity?> = _selectedPodcastId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else repository.observePodcast(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val selectedPodcastEpisodes: StateFlow<List<EpisodeEntity>> = _selectedPodcastId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeEpisodes(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _detailState = MutableStateFlow(PodcastDetailUiState())
    val detailState: StateFlow<PodcastDetailUiState> = _detailState.asStateFlow()

    // --- Estado para añadir Feed RSS personalizado ---
    private val _addRssState = MutableStateFlow(AddRssUiState())
    val addRssState: StateFlow<AddRssUiState> = _addRssState.asStateFlow()

    // --- Reproductor Local (Media3 ExoPlayer) + Google Cast ---
    val playbackState: StateFlow<PlaybackUiState> = playerController.playbackState

    // --- Mensajes Snackbar ---
    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var hasLoadedInitialSearch = false

    fun ensureInitialSearchLoaded() {
        if (!hasLoadedInitialSearch && _searchState.value.results.isEmpty() && !_searchState.value.isLoading) {
            hasLoadedInitialSearch = true
            searchPodcasts("Tecnología")
        }
    }

    fun onSearchQueryChange(newQuery: String) {
        _searchState.update { it.copy(query = newQuery) }
    }

    fun searchPodcasts(queryOverride: String? = null) {
        val query = (queryOverride ?: _searchState.value.query).trim()
        if (query.isBlank()) return

        _searchState.update { it.copy(query = query, isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            repository.searchPodcasts(query)
                .onSuccess { list ->
                    _searchState.update {
                        it.copy(
                            isLoading = false,
                            results = list,
                            errorMessage = if (list.isEmpty()) "No se encontraron podcasts para \"$query\"" else null
                        )
                    }
                }
                .onFailure { err ->
                    _searchState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Error al consultar iTunes API: ${err.localizedMessage ?: "Error de red"}"
                        )
                    }
                }
        }
    }

    fun openPodcastDetail(podcast: PodcastEntity) {
        _selectedPodcastId.value = podcast.collectionId
        _detailState.update { it.copy(isLoadingFeed = true, errorMessage = null) }

        viewModelScope.launch {
            repository.refreshPodcastFeed(podcast)
                .onSuccess {
                    _detailState.update { state -> state.copy(isLoadingFeed = false, errorMessage = null) }
                }
                .onFailure { err ->
                    _detailState.update { state ->
                        state.copy(
                            isLoadingFeed = false,
                            errorMessage = "No se pudo actualizar el feed RSS: ${err.localizedMessage ?: "Error"}"
                        )
                    }
                }
        }
    }

    fun clearSelectedPodcast() {
        _selectedPodcastId.value = null
    }

    fun refreshSelectedPodcast() {
        val current = selectedPodcast.value ?: return
        openPodcastDetail(current)
    }

    fun toggleSubscription(podcast: PodcastEntity) {
        viewModelScope.launch {
            val isNowSubscribed = repository.toggleSubscription(podcast)
            _searchState.update { state ->
                state.copy(
                    results = state.results.map { item ->
                        if (item.collectionId == podcast.collectionId) {
                            item.copy(isSubscribed = isNowSubscribed)
                        } else {
                            item
                        }
                    }
                )
            }
            _snackbarMessage.value = if (isNowSubscribed) {
                "Añadido a Favoritos: ${podcast.collectionName}"
            } else {
                "Eliminado de Favoritos: ${podcast.collectionName}"
            }
        }
    }

    fun addCustomPodcastByRss(
        rssUrl: String,
        onSuccess: (PodcastEntity) -> Unit = {}
    ) {
        val cleanedUrl = rssUrl.trim()
        if (cleanedUrl.isBlank()) {
            _addRssState.update {
                it.copy(isAdding = false, errorMessage = "Introduce una URL de feed RSS válida")
            }
            return
        }

        _addRssState.update { it.copy(isAdding = true, errorMessage = null) }
        viewModelScope.launch {
            repository.addCustomPodcastByRssUrl(cleanedUrl)
                .onSuccess { podcast ->
                    _addRssState.update { it.copy(isAdding = false, errorMessage = null) }
                    _snackbarMessage.value = "Añadido a Favoritos: ${podcast.collectionName}"
                    onSuccess(podcast)
                }
                .onFailure { err ->
                    _addRssState.update {
                        it.copy(
                            isAdding = false,
                            errorMessage = err.localizedMessage ?: "No se pudo leer el feed RSS"
                        )
                    }
                }
        }
    }

    fun clearAddRssError() {
        _addRssState.update { it.copy(errorMessage = null) }
    }

    fun playEpisode(episode: EpisodeEntity) {
        playerController.playEpisode(episode)
        val startPos = playerController.playbackState.value.currentPositionMs
        viewModelScope.launch {
            repository.savePlaybackProgress(
                guid = episode.guid,
                positionMs = startPos,
                durationMs = episode.durationMs
            )
        }
    }

    fun togglePlayPause() {
        playerController.togglePlayPause()
    }

    fun pausePlayback() {
        playerController.onRadioPlayStarted()
    }

    fun seekTo(positionMs: Long) {
        playerController.seekTo(positionMs)
    }

    fun skipBackward() {
        playerController.skipBackward(10_000L)
    }

    fun skipForward() {
        playerController.skipForward(30_000L)
    }

    fun cyclePlaybackSpeed() {
        playerController.cyclePlaybackSpeed()
    }

    fun setCastVolume(volume: Float) {
        playerController.setCastVolume(volume)
    }

    fun setCastMute(mute: Boolean) {
        playerController.setCastMute(mute)
    }

    fun toggleCastMute() {
        playerController.toggleCastMute()
    }

    fun toggleEpisodeDownload(episode: EpisodeEntity) {
        viewModelScope.launch {
            when (episode.downloadStatus) {
                DownloadStatus.DOWNLOADED -> {
                    repository.deleteEpisodeDownload(episode)
                    _snackbarMessage.value = "Descarga eliminada: ${episode.title}"
                }
                DownloadStatus.DOWNLOADING -> {
                    _snackbarMessage.value = "El episodio ya se está descargando..."
                }
                else -> {
                    _snackbarMessage.value = "Descargando episodio para uso offline..."
                    repository.downloadEpisodeInBackground(episode) { result ->
                        result
                            .onSuccess {
                                _snackbarMessage.value = "Episodio descargado: ${episode.title}"
                            }
                            .onFailure { err ->
                                _snackbarMessage.value = "Error al descargar: ${err.localizedMessage ?: "Error"}"
                            }
                    }
                }
            }
        }
    }

    fun clearSnackbarMessage() {
        _snackbarMessage.value = null
    }

    fun toggleEpisodeCompleted(episode: EpisodeEntity) {
        viewModelScope.launch {
            val newState = !episode.isCompleted
            repository.setEpisodeCompleted(episode.guid, newState)
            _snackbarMessage.value = if (newState) {
                "Marcado como escuchado: ${episode.title}"
            } else {
                "Marcado como pendiente: ${episode.title}"
            }
        }
    }

    companion object {
        fun provideFactory(
            repository: PodcastRepository,
            playerController: PlayerController
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PodcastViewModel(repository, playerController) as T
            }
        }
    }
}
