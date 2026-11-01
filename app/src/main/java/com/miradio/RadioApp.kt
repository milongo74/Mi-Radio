package com.miradio

import android.app.Application
import com.google.android.gms.cast.framework.CastContext
import com.miradio.data.local.AppDatabase
import com.miradio.data.model.DefaultStations
import com.miradio.data.repository.RadioRepository
import com.miradio.podcast.data.local.PodcastDatabase
import com.miradio.podcast.data.remote.ItunesSearchApi
import com.miradio.podcast.data.remote.RssFeedParser
import com.miradio.podcast.data.repository.PodcastRepository
import com.miradio.podcast.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class RadioApp : Application() {

    // --- Radio ---
    val database: AppDatabase by lazy { AppDatabase.getDatabase(this) }
    val repository: RadioRepository by lazy { RadioRepository(database.stationDao()) }

    // --- Podcasts ---
    val podcastDatabase: PodcastDatabase by lazy { PodcastDatabase.getInstance(this) }

    val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(logging)
            .build()
    }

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
            rssFeedParser = rssFeedParser
        )
    }

    val podcastPlayerController: PlayerController by lazy {
        PlayerController(
            context = applicationContext,
            onProgressUpdate = { guid, positionMs, durationMs ->
                podcastRepository.savePlaybackProgress(guid, positionMs, durationMs)
            },
            onEpisodeCompleted = { guid ->
                podcastRepository.markEpisodeCompleted(guid)
            }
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
        appScope.launch {
            runCatching { podcastRepository.cleanupStuckDownloads() }
        }
        appScope.launch {
            val dao = database.stationDao()
            DefaultStations.stations.forEach { station ->
                if (dao.getStationByUuid(station.stationuuid) == null) {
                    dao.insertStation(station)
                }
            }
        }
    }
}
