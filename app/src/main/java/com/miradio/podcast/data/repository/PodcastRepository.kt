package com.miradio.podcast.data.repository

import android.content.Context
import com.miradio.podcast.data.local.DownloadStatus
import com.miradio.podcast.data.local.EpisodeEntity
import com.miradio.podcast.data.local.PodcastDao
import com.miradio.podcast.data.local.PodcastEntity
import com.miradio.podcast.data.remote.ItunesSearchApi
import com.miradio.podcast.data.remote.RssFeedParser
import com.miradio.sync.SyncEpisode
import com.miradio.sync.SyncPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

class PodcastRepository(
    private val context: Context,
    private val podcastDao: PodcastDao,
    private val itunesApi: ItunesSearchApi,
    private val okHttpClient: OkHttpClient,
    private val rssFeedParser: RssFeedParser,
    private val syncPrefs: SyncPreferences? = null,
    private val onSyncNeeded: ((immediate: Boolean) -> Unit)? = null
) {

    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val subscribedPodcasts: Flow<List<PodcastEntity>> = podcastDao.observeSubscribedPodcasts()
    val downloadedEpisodes: Flow<List<EpisodeEntity>> = podcastDao.observeDownloadedEpisodes()
    val historyEpisodes: Flow<List<EpisodeEntity>> = podcastDao.observeHistoryEpisodes()

    suspend fun getAllSubscribedPodcastsOnce(): List<PodcastEntity> = withContext(Dispatchers.IO) {
        podcastDao.getAllSubscribedPodcastsOnce()
    }

    suspend fun getAllPodcastsOnce(): List<PodcastEntity> = withContext(Dispatchers.IO) {
        podcastDao.getAllPodcastsOnce()
    }

    suspend fun getAllPlayedEpisodesOnce(): List<EpisodeEntity> = withContext(Dispatchers.IO) {
        podcastDao.getAllPlayedEpisodesOnce()
    }

    suspend fun getAllSyncedEpisodesOnce(extraTrackedGuids: Set<String>): List<EpisodeEntity> =
        withContext(Dispatchers.IO) {
            val byGuid = LinkedHashMap<String, EpisodeEntity>()
            podcastDao.getAllSyncedEpisodesOnce().forEach { ep ->
                byGuid[ep.guid] = ep
            }
            val missingGuids = extraTrackedGuids.filter { it !in byGuid }
            if (missingGuids.isNotEmpty()) {
                missingGuids.chunked(500).forEach { chunk ->
                    podcastDao.getEpisodesByGuids(chunk).forEach { ep ->
                        byGuid[ep.guid] = ep
                    }
                }
            }
            byGuid.values.toList()
        }

    /**
     * Aplica podcasts y estado de episodios recibidos de la nube sin disparar re-sync.
     * Conserva las descargas locales (localFilePath y downloadStatus) intactas.
     * Devuelve los podcasts suscritos que aún no tienen episodios cacheados en local.
     */
    suspend fun applySyncedPodcastsAndEpisodes(
        podcasts: List<PodcastEntity>,
        episodes: List<SyncEpisode>
    ): List<PodcastEntity> = withContext(Dispatchers.IO) {
        if (podcasts.isNotEmpty()) {
            podcastDao.upsertPodcasts(podcasts)
        }
        episodes.forEach { syncEp ->
            val existing = podcastDao.getEpisodeByGuid(syncEp.guid)
            if (existing != null) {
                podcastDao.updateEpisodeSyncState(
                    guid = syncEp.guid,
                    positionMs = syncEp.lastPlayedPositionMs,
                    durationMs = syncEp.durationMs,
                    lastPlayedAt = syncEp.lastPlayedAt,
                    isCompleted = syncEp.isCompleted
                )
            } else {
                podcastDao.upsertEpisode(syncEp.toEpisodeEntity())
            }
        }
        podcasts.filter { podcast ->
            podcast.isSubscribed &&
                podcast.feedUrl.isNotBlank() &&
                podcastDao.getEpisodeCountForPodcast(podcast.collectionId) == 0
        }
    }

    suspend fun restoreBackupData(
        podcasts: List<PodcastEntity>,
        episodes: List<EpisodeEntity>
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (podcasts.isNotEmpty()) {
            podcastDao.upsertPodcasts(podcasts)
            podcasts.forEach { syncPrefs?.markPodcastChanged(it.collectionId, now) }
        }
        if (episodes.isNotEmpty()) {
            val sanitizedEpisodes = episodes.map { ep ->
                val localFile = ep.localFilePath?.let { File(it) }
                if (localFile != null && localFile.exists()) {
                    ep
                } else {
                    ep.copy(
                        localFilePath = null,
                        downloadStatus = DownloadStatus.NONE
                    )
                }
            }
            podcastDao.upsertEpisodes(sanitizedEpisodes)
            sanitizedEpisodes.forEach { syncPrefs?.markEpisodeChanged(it.guid, now) }
        }
        if (podcasts.isNotEmpty() || episodes.isNotEmpty()) {
            onSyncNeeded?.invoke(true)
        }
    }

    fun observePodcast(podcastId: Long): Flow<PodcastEntity?> =
        podcastDao.observePodcastById(podcastId)

    fun observeEpisodes(podcastId: Long): Flow<List<EpisodeEntity>> =
        podcastDao.observeEpisodesForPodcast(podcastId)

    suspend fun searchPodcasts(query: String): Result<List<PodcastEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val response = itunesApi.searchPodcasts(term = query.trim())
            response.results.mapNotNull { dto ->
                val existing = podcastDao.getPodcastById(dto.collectionId)
                dto.toEntity(isSubscribed = existing?.isSubscribed ?: false)?.copy(
                    description = existing?.description ?: ""
                )
            }
        }
    }

    suspend fun refreshPodcastFeed(podcast: PodcastEntity): Result<PodcastEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val existingPodcast = podcastDao.getPodcastById(podcast.collectionId)
            val basePodcast = existingPodcast?.copy(
                collectionName = podcast.collectionName,
                artistName = podcast.artistName,
                artworkUrl = podcast.artworkUrl.ifBlank { existingPodcast.artworkUrl },
                feedUrl = podcast.feedUrl
            ) ?: podcast

            podcastDao.upsertPodcast(basePodcast)

            val request = Request.Builder()
                .url(basePodcast.feedUrl)
                .header("User-Agent", "PodcastApp-Android/1.0")
                .build()

            val parsedFeed = okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Error HTTP ${response.code} al leer el feed RSS")
                }
                val bodyStream = response.body?.byteStream()
                    ?: throw IllegalStateException("Respuesta RSS vacía")

                rssFeedParser.parse(
                    inputStream = bodyStream,
                    podcastId = basePodcast.collectionId,
                    podcastTitle = basePodcast.collectionName,
                    podcastAuthor = basePodcast.artistName,
                    defaultArtworkUrl = basePodcast.artworkUrl
                )
            }

            val updatedPodcast = basePodcast.copy(
                collectionName = basePodcast.collectionName.ifBlank { parsedFeed.channelTitle },
                artistName = basePodcast.artistName.ifBlank { parsedFeed.channelAuthor },
                description = parsedFeed.channelDescription.ifBlank { basePodcast.description },
                artworkUrl = basePodcast.artworkUrl.ifBlank { parsedFeed.channelImageUrl }
            )
            podcastDao.upsertPodcast(updatedPodcast)

            val existingEpisodesByGuid = podcastDao.getEpisodesForPodcastOnce(basePodcast.collectionId)
                .associateBy { it.guid }

            val mergedEpisodes = parsedFeed.episodes.map { remoteEp ->
                val localEp = existingEpisodesByGuid[remoteEp.guid]
                if (localEp != null) {
                    remoteEp.copy(
                        localFilePath = localEp.localFilePath,
                        downloadStatus = localEp.downloadStatus,
                        lastPlayedPositionMs = localEp.lastPlayedPositionMs,
                        durationMs = localEp.durationMs,
                        lastPlayedAt = localEp.lastPlayedAt,
                        isCompleted = localEp.isCompleted
                    )
                } else {
                    remoteEp
                }
            }

            podcastDao.upsertEpisodes(mergedEpisodes)
            updatedPodcast
        }
    }

    suspend fun addCustomPodcastByRssUrl(rssUrl: String): Result<PodcastEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val rawUrl = rssUrl.trim()
            if (rawUrl.isBlank()) {
                throw IllegalArgumentException("La URL del feed RSS no puede estar vacía")
            }

            val normalizedUrl = if (
                rawUrl.startsWith("http://", ignoreCase = true) ||
                rawUrl.startsWith("https://", ignoreCase = true)
            ) {
                rawUrl
            } else {
                "https://$rawUrl"
            }

            val existingPodcast = podcastDao.getPodcastByFeedUrl(normalizedUrl)
            val podcastId = existingPodcast?.collectionId ?: generatePodcastIdFromUrl(normalizedUrl)

            val request = Request.Builder()
                .url(normalizedUrl)
                .header("User-Agent", "PodcastApp-Android/1.0")
                .build()

            val parsedFeed = okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Error HTTP ${response.code} al descargar el feed RSS")
                }
                val bodyStream = response.body?.byteStream()
                    ?: throw IllegalStateException("Respuesta RSS vacía")

                rssFeedParser.parse(
                    inputStream = bodyStream,
                    podcastId = podcastId,
                    podcastTitle = existingPodcast?.collectionName ?: "",
                    podcastAuthor = existingPodcast?.artistName ?: "",
                    defaultArtworkUrl = existingPodcast?.artworkUrl ?: ""
                )
            }

            if (parsedFeed.episodes.isEmpty() &&
                parsedFeed.channelDescription.isBlank() &&
                parsedFeed.channelTitle == "Podcast personalizado"
            ) {
                throw IllegalStateException("No se encontró un feed RSS válido en la URL indicada")
            }

            val subscribedPodcast = PodcastEntity(
                collectionId = podcastId,
                collectionName = parsedFeed.channelTitle.ifBlank {
                    existingPodcast?.collectionName ?: "Podcast personalizado"
                },
                artistName = parsedFeed.channelAuthor.ifBlank {
                    existingPodcast?.artistName ?: "Feed RSS"
                },
                artworkUrl = parsedFeed.channelImageUrl.ifBlank {
                    existingPodcast?.artworkUrl ?: ""
                },
                feedUrl = normalizedUrl,
                primaryGenreName = existingPodcast?.primaryGenreName?.ifBlank { "RSS" } ?: "RSS",
                description = parsedFeed.channelDescription.ifBlank {
                    existingPodcast?.description ?: ""
                },
                isSubscribed = true,
                addedAt = System.currentTimeMillis()
            )

            podcastDao.upsertPodcast(subscribedPodcast)

            val existingEpisodesByGuid = podcastDao.getEpisodesForPodcastOnce(podcastId)
                .associateBy { it.guid }

            val mergedEpisodes = parsedFeed.episodes.map { remoteEp ->
                val localEp = existingEpisodesByGuid[remoteEp.guid]
                if (localEp != null) {
                    remoteEp.copy(
                        localFilePath = localEp.localFilePath,
                        downloadStatus = localEp.downloadStatus,
                        lastPlayedPositionMs = localEp.lastPlayedPositionMs,
                        durationMs = localEp.durationMs,
                        lastPlayedAt = localEp.lastPlayedAt,
                        isCompleted = localEp.isCompleted
                    )
                } else {
                    remoteEp
                }
            }

            podcastDao.upsertEpisodes(mergedEpisodes)
            syncPrefs?.markPodcastChanged(subscribedPodcast.collectionId)
            onSyncNeeded?.invoke(true)
            subscribedPodcast
        }
    }

    suspend fun toggleSubscription(podcast: PodcastEntity): Boolean = withContext(Dispatchers.IO) {
        val current = podcastDao.getPodcastById(podcast.collectionId)
        val newSubscribedState = !(current?.isSubscribed ?: podcast.isSubscribed)
        val now = System.currentTimeMillis()
        val entityToSave = (current ?: podcast).copy(
            isSubscribed = newSubscribedState,
            addedAt = now
        )
        podcastDao.upsertPodcast(entityToSave)
        syncPrefs?.markPodcastChanged(entityToSave.collectionId, now)
        onSyncNeeded?.invoke(true)
        newSubscribedState
    }

    suspend fun downloadEpisode(episode: EpisodeEntity): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            // Actualizar solo el estado de descarga (no sobrescribir progreso con una copia antigua)
            podcastDao.updateEpisodeDownload(
                guid = episode.guid,
                status = DownloadStatus.DOWNLOADING,
                localPath = null
            )

            val podcastsDir = File(context.filesDir, "podcasts").apply {
                if (!exists()) mkdirs()
            }
            val safeFileName = hashGuid(episode.guid) + ".mp3"
            val destinationFile = File(podcastsDir, safeFileName)

            val request = Request.Builder()
                .url(episode.audioUrl)
                .header("User-Agent", "PodcastApp-Android/1.0")
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Error descargando audio: HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("Audio vacío")
                    body.byteStream().use { input ->
                        FileOutputStream(destinationFile).use { output ->
                            input.copyTo(output, bufferSize = 16 * 1024)
                        }
                    }
                }
                podcastDao.updateEpisodeDownload(
                    guid = episode.guid,
                    status = DownloadStatus.DOWNLOADED,
                    localPath = destinationFile.absolutePath
                )
                destinationFile
            } catch (e: Exception) {
                if (destinationFile.exists()) {
                    destinationFile.delete()
                }
                podcastDao.updateEpisodeDownload(
                    guid = episode.guid,
                    status = DownloadStatus.FAILED,
                    localPath = null
                )
                throw e
            }
        }
    }

    suspend fun deleteEpisodeDownload(episode: EpisodeEntity) = withContext(Dispatchers.IO) {
        episode.localFilePath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                file.delete()
            }
        }
        podcastDao.updateEpisodeDownload(
            guid = episode.guid,
            status = DownloadStatus.NONE,
            localPath = null
        )
    }

    suspend fun savePlaybackProgress(guid: String, positionMs: Long, durationMs: Long) =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            podcastDao.updatePlaybackProgress(
                guid = guid,
                positionMs = positionMs,
                durationMs = durationMs,
                playedAt = now
            )
            syncPrefs?.markEpisodeChanged(guid, now)
            onSyncNeeded?.invoke(false)
        }

    suspend fun markEpisodeCompleted(guid: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        podcastDao.markEpisodeCompleted(guid, now)
        syncPrefs?.markEpisodeChanged(guid, now)
        onSyncNeeded?.invoke(true)
    }

    suspend fun setEpisodeCompleted(guid: String, completed: Boolean) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        podcastDao.setEpisodeCompleted(guid, completed)
        syncPrefs?.markEpisodeChanged(guid, now)
        onSyncNeeded?.invoke(true)
    }

    /**
     * Lanza la descarga en un ámbito de aplicación (no ligado a la pantalla/ViewModel),
     * para que no se cancele al salir de la Activity.
     */
    fun downloadEpisodeInBackground(
        episode: EpisodeEntity,
        onComplete: (Result<File>) -> Unit
    ) {
        downloadScope.launch {
            onComplete(downloadEpisode(episode))
        }
    }

    /** Al arrancar: las descargas que quedaron en DOWNLOADING (proceso muerto) se limpian. */
    suspend fun cleanupStuckDownloads() = withContext(Dispatchers.IO) {
        podcastDao.getStuckDownloads().forEach { ep ->
            File(File(context.filesDir, "podcasts"), hashGuid(ep.guid) + ".mp3").let { partial ->
                if (partial.exists()) partial.delete()
            }
            podcastDao.updateEpisodeDownload(
                guid = ep.guid,
                status = DownloadStatus.NONE,
                localPath = null
            )
        }
    }

    private fun hashGuid(guid: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(guid.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun generatePodcastIdFromUrl(feedUrl: String): Long {
        val normalized = feedUrl.trim().lowercase()
        val bytes = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
        var hash = 0L
        for (i in 0 until 8) {
            hash = (hash shl 8) or (bytes[i].toLong() and 0xFFL)
        }
        val positiveId = hash and Long.MAX_VALUE
        return if (positiveId == 0L) 1L else positiveId
    }
}
