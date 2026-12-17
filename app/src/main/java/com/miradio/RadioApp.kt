package com.miradio

import android.app.Application
import com.google.android.gms.cast.framework.CastContext
import com.miradio.data.local.AppDatabase
import com.miradio.data.model.DefaultStations
import com.miradio.data.remote.ApiClient
import com.miradio.data.repository.RadioRepository
import com.miradio.player.PlaybackCoordinator
import com.miradio.podcast.data.local.PodcastDatabase
import com.miradio.podcast.data.remote.ItunesSearchApi
import com.miradio.podcast.data.remote.RssFeedParser
import com.miradio.podcast.data.repository.PodcastRepository
import com.miradio.podcast.player.PlayerController
import com.miradio.sync.CloudSyncManager
import com.miradio.sync.GitHubGistClient
import com.miradio.sync.SyncPreferences
import com.miradio.update.GitHubUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class RadioApp : Application() {

    // --- Coordinador global Radio <-> Podcasts (A2) ---
    val playbackCoordinator: PlaybackCoordinator by lazy { PlaybackCoordinator() }

    // --- Cliente HTTP compartido (A4, M6) ---
    val okHttpClient: OkHttpClient
        get() = ApiClient.sharedHttpClient

    // --- Sincronización en la nube (GitHub Gist privado) ---
    val syncPreferences: SyncPreferences by lazy { SyncPreferences(applicationContext) }

    private val gistClient: GitHubGistClient by lazy { GitHubGistClient(okHttpClient) }

    val cloudSyncManager: CloudSyncManager by lazy {
        CloudSyncManager(
            context = applicationContext,
            syncPrefs = syncPreferences,
            gistClient = gistClient,
            radioRepository = repository,
            podcastRepository = podcastRepository
        )
    }

    // --- Radio ---
    val database: AppDatabase by lazy { AppDatabase.getDatabase(this) }
    val repository: RadioRepository by lazy {
        RadioRepository(
            stationDao = database.stationDao(),
            syncPrefs = syncPreferences,
            onSyncNeeded = { immediate -> cloudSyncManager.notifyLocalChange(immediate) }
        )
    }

    // --- Podcasts ---
    val podcastDatabase: PodcastDatabase by lazy { PodcastDatabase.getInstance(this) }

    private val itunesSearchApi: ItunesSearchApi by lazy {
        Retrofit.Builder()
            .baseUrl(ItunesSearchApi.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ItunesSearchApi::class.java)
    }

    private val rssFeedParser: RssFeedParser by lazy {
        RssFeedParser()
    }

    val podcastRepository: PodcastRepository by lazy {
        PodcastRepository(
            context = applicationContext,
            podcastDao = podcastDatabase.podcastDao(),
            itunesApi = itunesSearchApi,
            okHttpClient = okHttpClient,
            rssFeedParser = rssFeedParser,
            syncPrefs = syncPreferences,
            onSyncNeeded = { immediate -> cloudSyncManager.notifyLocalChange(immediate) }
        )
    }

    val podcastPlayerController: PlayerController by lazy {
        PlayerController(
            context = applicationContext,
            playbackCoordinator = playbackCoordinator,
            onProgressUpdate = { guid, positionMs, durationMs ->
                podcastRepository.savePlaybackProgress(guid, positionMs, durationMs)
            },
            onEpisodeCompleted = { guid ->
                podcastRepository.markEpisodeCompleted(guid)
            }
        )
    }

    // --- Actualizaciones automáticas desde GitHub Releases ---
    val updateManager: GitHubUpdateManager by lazy {
        GitHubUpdateManager(
            context = applicationContext,
            okHttpClient = okHttpClient
        )
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        try {
            CastContext.getSharedInstance(this)
        } catch (_: Exception) {
            // Sin Google Play Services, Cast no disponible
        }
        // Inicializar controlador de podcasts para que quede registrado en PlaybackCoordinator
        podcastPlayerController
        appScope.launch {
            runCatching { podcastRepository.cleanupStuckDownloads() }
            runCatching { updateManager.cleanupCachedUpdates() }
        }
        appScope.launch {
            val dao = database.stationDao()
            DefaultStations.stations.forEach { station ->
                if (dao.getStationByUuid(station.stationuuid) == null) {
                    dao.insertStation(station)
                }
            }
            // Sincronizar automáticamente tras asegurar emisoras por defecto
            cloudSyncManager.triggerAutoSync("app_start")
        }
    }
}
