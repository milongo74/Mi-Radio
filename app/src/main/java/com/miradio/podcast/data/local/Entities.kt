package com.miradio.podcast.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "podcasts")
data class PodcastEntity(
    @PrimaryKey
    val collectionId: Long,
    val collectionName: String,
    val artistName: String,
    val artworkUrl: String,
    val feedUrl: String,
    val primaryGenreName: String = "",
    val description: String = "",
    val isSubscribed: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)

object DownloadStatus {
    const val NONE = "NONE"
    const val DOWNLOADING = "DOWNLOADING"
    const val DOWNLOADED = "DOWNLOADED"
    const val FAILED = "FAILED"
}

@Entity(
    tableName = "episodes",
    indices = [Index(value = ["podcastId"])]
)
data class EpisodeEntity(
    @PrimaryKey
    val guid: String,
    val podcastId: Long,
    val podcastTitle: String,
    val podcastAuthor: String,
    val title: String,
    val description: String,
    val pubDate: String,
    val publishedTimestamp: Long = 0L,
    val audioUrl: String,
    val duration: String = "",
    val imageUrl: String = "",
    val localFilePath: String? = null,
    val downloadStatus: String = DownloadStatus.NONE,
    val lastPlayedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastPlayedAt: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val isCompleted: Boolean = false
) {
    val isDownloaded: Boolean
        get() = downloadStatus == DownloadStatus.DOWNLOADED && !localFilePath.isNullOrBlank()
}
