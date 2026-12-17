package com.miradio.podcast.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PodcastDao {

    // --- Podcasts / Suscripciones ---

    @Query("SELECT * FROM podcasts WHERE isSubscribed = 1 ORDER BY addedAt DESC")
    fun observeSubscribedPodcasts(): Flow<List<PodcastEntity>>

    @Query("SELECT * FROM podcasts WHERE isSubscribed = 1")
    suspend fun getAllSubscribedPodcastsOnce(): List<PodcastEntity>

    @Query("SELECT * FROM podcasts")
    suspend fun getAllPodcastsOnce(): List<PodcastEntity>

    @Query("SELECT * FROM podcasts WHERE collectionId = :podcastId LIMIT 1")
    suspend fun getPodcastById(podcastId: Long): PodcastEntity?

    @Query("SELECT * FROM podcasts WHERE LOWER(feedUrl) = LOWER(:feedUrl) LIMIT 1")
    suspend fun getPodcastByFeedUrl(feedUrl: String): PodcastEntity?

    @Query("SELECT * FROM podcasts WHERE collectionId = :podcastId LIMIT 1")
    fun observePodcastById(podcastId: Long): Flow<PodcastEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPodcast(podcast: PodcastEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPodcasts(podcasts: List<PodcastEntity>)

    @Query("UPDATE podcasts SET isSubscribed = :isSubscribed, addedAt = :timestamp WHERE collectionId = :podcastId")
    suspend fun updateSubscription(
        podcastId: Long,
        isSubscribed: Boolean,
        timestamp: Long = System.currentTimeMillis()
    )

    // --- Episodios ---

    @Query("SELECT * FROM episodes WHERE podcastId = :podcastId ORDER BY publishedTimestamp DESC, pubDate DESC")
    fun observeEpisodesForPodcast(podcastId: Long): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE podcastId = :podcastId")
    suspend fun getEpisodesForPodcastOnce(podcastId: Long): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE guid = :guid LIMIT 1")
    suspend fun getEpisodeByGuid(guid: String): EpisodeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodes(episodes: List<EpisodeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisode(episode: EpisodeEntity)

    // --- Descargas Offline ---

    @Query("SELECT * FROM episodes WHERE downloadStatus = 'DOWNLOADED' OR downloadStatus = 'DOWNLOADING' ORDER BY publishedTimestamp DESC")
    fun observeDownloadedEpisodes(): Flow<List<EpisodeEntity>>

    @Query("UPDATE episodes SET downloadStatus = :status, localFilePath = :localPath WHERE guid = :guid")
    suspend fun updateEpisodeDownload(guid: String, status: String, localPath: String?)

    /** Descargas interrumpidas (proceso muerto) que se quedaron en DOWNLOADING. */
    @Query("SELECT * FROM episodes WHERE downloadStatus = 'DOWNLOADING'")
    suspend fun getStuckDownloads(): List<EpisodeEntity>

    @Query("UPDATE episodes SET isCompleted = 1, lastPlayedPositionMs = 0, lastPlayedAt = :playedAt WHERE guid = :guid")
    suspend fun markEpisodeCompleted(guid: String, playedAt: Long = System.currentTimeMillis())

    @Query("UPDATE episodes SET isCompleted = :completed, lastPlayedPositionMs = CASE WHEN :completed = 1 THEN 0 ELSE lastPlayedPositionMs END WHERE guid = :guid")
    suspend fun setEpisodeCompleted(guid: String, completed: Boolean)

    // --- Historial de Reproducción ---

    @Query("SELECT * FROM episodes WHERE lastPlayedAt IS NOT NULL ORDER BY lastPlayedAt DESC LIMIT 50")
    fun observeHistoryEpisodes(): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE lastPlayedAt IS NOT NULL OR lastPlayedPositionMs > 0")
    suspend fun getAllPlayedEpisodesOnce(): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE isCompleted = 1 OR lastPlayedAt IS NOT NULL OR lastPlayedPositionMs > 0")
    suspend fun getAllSyncedEpisodesOnce(): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE guid IN (:guids)")
    suspend fun getEpisodesByGuids(guids: List<String>): List<EpisodeEntity>

    @Query("SELECT COUNT(*) FROM episodes WHERE podcastId = :podcastId")
    suspend fun getEpisodeCountForPodcast(podcastId: Long): Int

    @Query(
        """
        UPDATE episodes
        SET lastPlayedPositionMs = :positionMs,
            durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END,
            lastPlayedAt = :lastPlayedAt,
            isCompleted = :isCompleted
        WHERE guid = :guid
        """
    )
    suspend fun updateEpisodeSyncState(
        guid: String,
        positionMs: Long,
        durationMs: Long,
        lastPlayedAt: Long?,
        isCompleted: Boolean
    )

    @Query(
        """
        UPDATE episodes 
        SET lastPlayedPositionMs = :positionMs, 
            durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END,
            lastPlayedAt = :playedAt 
        WHERE guid = :guid
        """
    )
    suspend fun updatePlaybackProgress(
        guid: String,
        positionMs: Long,
        durationMs: Long,
        playedAt: Long = System.currentTimeMillis()
    )
}
