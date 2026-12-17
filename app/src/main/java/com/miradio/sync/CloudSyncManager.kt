package com.miradio.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.miradio.data.repository.RadioRepository
import com.miradio.podcast.data.repository.PodcastRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SyncUiState(
    val isConfigured: Boolean = false,
    val gistId: String? = null,
    val isSyncing: Boolean = false,
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
    val lastSummary: String? = null,
    val hasPendingChanges: Boolean = false
)

class CloudSyncManager(
    context: Context,
    private val syncPrefs: SyncPreferences,
    private val gistClient: GitHubGistClient,
    private val radioRepository: RadioRepository,
    private val podcastRepository: PodcastRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()

    private var debouncedSyncJob: Job? = null
    private var lastAutoSyncAttemptAt: Long = 0L

    private val _uiState = MutableStateFlow(
        SyncUiState(
            isConfigured = syncPrefs.isConfigured,
            gistId = syncPrefs.gistId,
            lastSyncAt = syncPrefs.lastSyncAt.takeIf { it > 0L },
            hasPendingChanges = syncPrefs.hasPendingChanges
        )
    )
    val uiState: StateFlow<SyncUiState> = _uiState.asStateFlow()

    init {
        registerNetworkCallback()
    }

    /**
     * Conecta con GitHub usando un Personal Access Token (permiso 'gist').
     * Si optionalGistId viene vacío, busca automáticamente un Gist previo de Mi Radio
     * o crea uno privado nuevo si todavía no existe.
     */
    suspend fun connectAndSync(
        token: String,
        optionalGistId: String? = null
    ): Result<String> {
        val cleanToken = token.trim()
        val cleanGistId = optionalGistId?.trim().orEmpty()
        if (cleanToken.isBlank()) {
            return Result.failure(IllegalArgumentException("Introduce un token de GitHub válido"))
        }

        _uiState.update { it.copy(isSyncing = true, lastError = null) }

        return try {
            val resolvedGistId: String
            var createdNewGist = false

            if (cleanGistId.isNotBlank()) {
                // Verificar que podemos acceder al Gist indicado
                gistClient.fetchGistContent(cleanToken, cleanGistId).getOrThrow()
                resolvedGistId = cleanGistId
            } else {
                val existingId = gistClient.findExistingSyncGist(cleanToken).getOrThrow()
                if (!existingId.isNullOrBlank()) {
                    resolvedGistId = existingId
                } else {
                    val initialPayload = buildLocalPayload()
                    val json = SyncPayload.toJson(initialPayload)
                    resolvedGistId = gistClient.createSyncGist(cleanToken, json).getOrThrow()
                    createdNewGist = true
                }
            }

            syncPrefs.saveCredentials(cleanToken, resolvedGistId)

            if (createdNewGist) {
                val now = System.currentTimeMillis()
                syncPrefs.lastSyncAt = now
                syncPrefs.hasPendingChanges = false
                val summary = "Gist privado creado y sincronizado"
                _uiState.update {
                    it.copy(
                        isConfigured = true,
                        gistId = resolvedGistId,
                        isSyncing = false,
                        lastSyncAt = now,
                        lastError = null,
                        lastSummary = summary,
                        hasPendingChanges = false
                    )
                }
                Result.success(summary)
            } else {
                _uiState.update {
                    it.copy(
                        isConfigured = true,
                        gistId = resolvedGistId,
                        isSyncing = false
                    )
                }
                syncNowInternal(force = true, reason = "connect")
            }
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "No se pudo conectar con GitHub"
            _uiState.update { it.copy(isSyncing = false, lastError = msg) }
            Result.failure(e)
        }
    }

    fun disconnect() {
        debouncedSyncJob?.cancel()
        syncPrefs.clearCredentials()
        _uiState.value = SyncUiState(isConfigured = false)
    }

    /**
     * Lanza una sincronización en segundo plano (p. ej. al arrancar la app o al volver a primer plano).
     */
    fun triggerAutoSync(reason: String) {
        if (!syncPrefs.isConfigured) return
        scope.launch {
            syncNowInternal(force = false, reason = reason)
        }
    }

    /**
     * Fuerza una sincronización manual inmediata y devuelve el resultado.
     */
    suspend fun syncNow(reason: String = "manual"): Result<String> {
        return syncNowInternal(force = true, reason = reason)
    }

    /**
     * Registra un cambio local y programa una subida automática con debounce.
     * - immediate = true: cambios discretos (suscripciones, favoritos, completado, pausa) -> 2s.
     * - immediate = false: progreso continuo durante reproducción -> 30s.
     */
    fun notifyLocalChange(immediate: Boolean = false) {
        syncPrefs.hasPendingChanges = true
        _uiState.update { it.copy(hasPendingChanges = true) }

        if (!syncPrefs.isConfigured) return

        val delayMs = if (immediate) IMMEDIATE_DEBOUNCE_MS else PROGRESS_DEBOUNCE_MS
        // Si ya hay un sync rápido programado, no lo retrasemos por un progreso periódico
        if (!immediate && debouncedSyncJob?.isActive == true) {
            return
        }

        debouncedSyncJob?.cancel()
        debouncedSyncJob = scope.launch {
            delay(delayMs)
            syncNowInternal(force = true, reason = if (immediate) "local_change" else "progress")
        }
    }

    /**
     * Si hay cambios locales pendientes (p. ej. al pausar o cerrar la app en el coche),
     * intenta subirlos de inmediato sin esperar al debounce.
     */
    fun flushPendingSync() {
        if (!syncPrefs.isConfigured || !syncPrefs.hasPendingChanges) return
        debouncedSyncJob?.cancel()
        scope.launch {
            syncNowInternal(force = true, reason = "flush")
        }
    }

    private suspend fun syncNowInternal(force: Boolean, reason: String): Result<String> {
        val token = syncPrefs.githubToken
        val gistId = syncPrefs.gistId
        if (token.isNullOrBlank() || gistId.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Sincronización no configurada"))
        }

        val now = System.currentTimeMillis()
        if (!force && !syncPrefs.hasPendingChanges && (now - lastAutoSyncAttemptAt) < AUTO_SYNC_COOLDOWN_MS) {
            return Result.success("Sincronizado recientemente")
        }

        return syncMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            if (!force && !syncPrefs.hasPendingChanges && (lockedNow - lastAutoSyncAttemptAt) < AUTO_SYNC_COOLDOWN_MS) {
                return@withLock Result.success("Sincronizado recientemente")
            }
            lastAutoSyncAttemptAt = lockedNow

            _uiState.update { it.copy(isSyncing = true, lastError = null) }

            try {
                // 1. Snapshot local actual
                val localPayload = buildLocalPayload()

                // 2. Descargar estado remoto del Gist
                val remoteJson = gistClient.fetchGistContent(token, gistId).getOrThrow()
                val remotePayload = if (remoteJson.isNullOrBlank()) {
                    SyncPayload.empty()
                } else {
                    SyncPayload.fromJson(remoteJson)
                }

                // 3. Combinar bidireccionalmente (gana el cambio más reciente)
                val mergeResult = SyncMerger.merge(
                    local = localPayload,
                    remote = remotePayload,
                    nowMs = System.currentTimeMillis()
                )

                // 4. Aplicar cambios entrantes a Room sin disparar re-sync recursivo
                var podcastsNeedingFeedRefresh = emptyList<com.miradio.podcast.data.local.PodcastEntity>()
                if (mergeResult.localChanged) {
                    applyStationsLocally(mergeResult.merged.stations)
                    podcastsNeedingFeedRefresh = podcastRepository.applySyncedPodcastsAndEpisodes(
                        podcasts = mergeResult.merged.podcasts.map { it.toPodcastEntity() },
                        episodes = mergeResult.merged.episodes
                    )
                }

                // 5. Persistir timestamps unificados
                syncPrefs.applyMergedTimestamps(mergeResult.merged)

                // 6. Subir al Gist si el remoto necesita cambios
                if (mergeResult.remoteNeedsPush || remoteJson.isNullOrBlank()) {
                    val mergedJson = SyncPayload.toJson(mergeResult.merged)
                    gistClient.updateGistContent(token, gistId, mergedJson).getOrThrow()
                }

                val finishedAt = System.currentTimeMillis()
                syncPrefs.lastSyncAt = finishedAt
                syncPrefs.hasPendingChanges = false

                val activeStations = mergeResult.merged.stations.count { !it.isDeleted }
                val activePodcasts = mergeResult.merged.podcasts.count { it.isSubscribed }
                val summary = "Sincronizado: $activeStations emisoras, $activePodcasts podcasts"

                _uiState.update {
                    it.copy(
                        isConfigured = true,
                        gistId = gistId,
                        isSyncing = false,
                        lastSyncAt = finishedAt,
                        lastError = null,
                        lastSummary = summary,
                        hasPendingChanges = false
                    )
                }

                // 7. Si llegaron nuevos podcasts suscritos sin episodios en caché local,
                // refrescar sus feeds RSS en segundo plano para que estén listos en el coche.
                if (podcastsNeedingFeedRefresh.isNotEmpty()) {
                    scope.launch {
                        podcastsNeedingFeedRefresh.forEach { podcast ->
                            runCatching { podcastRepository.refreshPodcastFeed(podcast) }
                        }
                    }
                }

                Log.i(TAG, "Sync OK ($reason): $summary")
                Result.success(summary)
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Error al sincronizar"
                Log.w(TAG, "Sync falló ($reason): $msg", e)
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        lastError = msg
                    )
                }
                Result.failure(e)
            }
        }
    }

    private suspend fun buildLocalPayload(): SyncPayload {
        val localStations = radioRepository.getAllStationsOnce().map { station ->
            SyncStation.fromStation(
                station = station,
                isDeleted = false,
                updatedAt = syncPrefs.getStationUpdatedAt(station.stationuuid)
            )
        }
        val deletedStations = syncPrefs.getDeletedStations()
            .filter { deleted -> localStations.none { it.stationuuid == deleted.stationuuid } }

        val allPodcasts = podcastRepository.getAllPodcastsOnce().map { podcast ->
            SyncPodcast.fromPodcastEntity(
                entity = podcast,
                updatedAt = syncPrefs.getPodcastUpdatedAt(podcast.collectionId)
            )
        }

        val trackedGuids = syncPrefs.getAllTrackedEpisodeGuids()
        val syncedEpisodes = podcastRepository.getAllSyncedEpisodesOnce(trackedGuids).map { ep ->
            SyncEpisode.fromEpisodeEntity(
                entity = ep,
                updatedAt = syncPrefs.getEpisodeUpdatedAt(ep.guid)
            )
        }

        return SyncPayload(
            app = SyncPayload.APP_ID,
            version = SyncPayload.CURRENT_VERSION,
            updatedAt = System.currentTimeMillis(),
            stations = localStations + deletedStations,
            podcasts = allPodcasts,
            episodes = syncedEpisodes
        )
    }

    private suspend fun applyStationsLocally(mergedStations: List<SyncStation>) {
        val toUpsert = mergedStations.filter { !it.isDeleted }.map { it.toStation() }
        val toDeleteUuids = mergedStations.filter { it.isDeleted }.map { it.stationuuid }
        radioRepository.applySyncedStations(toUpsert, toDeleteUuids)
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!syncPrefs.isConfigured) return
                    val elapsed = System.currentTimeMillis() - syncPrefs.lastSyncAt
                    if (syncPrefs.hasPendingChanges || elapsed > NETWORK_RESYNC_THRESHOLD_MS || _uiState.value.lastError != null) {
                        scope.launch {
                            delay(1_500L) // Pequeña espera a que el enlace IP estabilice en el coche
                            syncNowInternal(force = true, reason = "network_available")
                        }
                    }
                }
            })
        }
    }

    companion object {
        private const val TAG = "CloudSyncManager"
        private const val AUTO_SYNC_COOLDOWN_MS = 15_000L
        private const val IMMEDIATE_DEBOUNCE_MS = 2_000L
        private const val PROGRESS_DEBOUNCE_MS = 30_000L
        private const val NETWORK_RESYNC_THRESHOLD_MS = 2L * 60L * 1000L
    }
}
