package com.miradio.sync

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import com.miradio.data.model.Station
import com.miradio.podcast.data.local.DownloadStatus
import com.miradio.podcast.data.local.EpisodeEntity
import com.miradio.podcast.data.local.PodcastEntity

data class SyncStation(
    @SerializedName("stationuuid") val stationuuid: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("url") val url: String = "",
    @SerializedName("url_resolved") val url_resolved: String = "",
    @SerializedName("homepage") val homepage: String = "",
    @SerializedName("favicon") val favicon: String = "",
    @SerializedName("country") val country: String = "",
    @SerializedName("codec") val codec: String = "",
    @SerializedName("bitrate") val bitrate: Int = 0,
    @SerializedName("tags") val tags: String = "",
    @SerializedName("isFavorite") val isFavorite: Boolean = false,
    @SerializedName("isDeleted") val isDeleted: Boolean = false,
    @SerializedName("updatedAt") val updatedAt: Long = 0L
) {
    fun toStation(): Station = Station(
        stationuuid = stationuuid,
        name = name,
        url = url,
        url_resolved = url_resolved,
        homepage = homepage,
        favicon = favicon,
        country = country,
        codec = codec,
        bitrate = bitrate,
        tags = tags,
        isFavorite = isFavorite
    )

    companion object {
        fun fromStation(
            station: Station,
            isDeleted: Boolean = false,
            updatedAt: Long = 0L
        ): SyncStation = SyncStation(
            stationuuid = station.stationuuid,
            name = station.name,
            url = station.url,
            url_resolved = station.url_resolved,
            homepage = station.homepage,
            favicon = station.favicon,
            country = station.country,
            codec = station.codec,
            bitrate = station.bitrate,
            tags = station.tags,
            isFavorite = station.isFavorite,
            isDeleted = isDeleted,
            updatedAt = updatedAt
        )
    }
}

data class SyncPodcast(
    @SerializedName("collectionId") val collectionId: Long = 0L,
    @SerializedName("collectionName") val collectionName: String = "",
    @SerializedName("artistName") val artistName: String = "",
    @SerializedName("artworkUrl") val artworkUrl: String = "",
    @SerializedName("feedUrl") val feedUrl: String = "",
    @SerializedName("primaryGenreName") val primaryGenreName: String = "",
    @SerializedName("description") val description: String = "",
    @SerializedName("isSubscribed") val isSubscribed: Boolean = false,
    @SerializedName("addedAt") val addedAt: Long = 0L,
    @SerializedName("updatedAt") val updatedAt: Long = 0L
) {
    fun toPodcastEntity(): PodcastEntity = PodcastEntity(
        collectionId = collectionId,
        collectionName = collectionName,
        artistName = artistName,
        artworkUrl = artworkUrl,
        feedUrl = feedUrl,
        primaryGenreName = primaryGenreName,
        description = description,
        isSubscribed = isSubscribed,
        addedAt = if (addedAt > 0L) addedAt else updatedAt
    )

    companion object {
        fun fromPodcastEntity(entity: PodcastEntity, updatedAt: Long): SyncPodcast = SyncPodcast(
            collectionId = entity.collectionId,
            collectionName = entity.collectionName,
            artistName = entity.artistName,
            artworkUrl = entity.artworkUrl,
            feedUrl = entity.feedUrl,
            primaryGenreName = entity.primaryGenreName,
            description = entity.description,
            isSubscribed = entity.isSubscribed,
            addedAt = entity.addedAt,
            updatedAt = maxOf(updatedAt, entity.addedAt)
        )
    }
}

data class SyncEpisode(
    @SerializedName("guid") val guid: String = "",
    @SerializedName("podcastId") val podcastId: Long = 0L,
    @SerializedName("podcastTitle") val podcastTitle: String = "",
    @SerializedName("podcastAuthor") val podcastAuthor: String = "",
    @SerializedName("title") val title: String = "",
    @SerializedName("pubDate") val pubDate: String = "",
    @SerializedName("publishedTimestamp") val publishedTimestamp: Long = 0L,
    @SerializedName("audioUrl") val audioUrl: String = "",
    @SerializedName("duration") val duration: String = "",
    @SerializedName("imageUrl") val imageUrl: String = "",
    @SerializedName("lastPlayedPositionMs") val lastPlayedPositionMs: Long = 0L,
    @SerializedName("durationMs") val durationMs: Long = 0L,
    @SerializedName("lastPlayedAt") val lastPlayedAt: Long? = null,
    @SerializedName("isCompleted") val isCompleted: Boolean = false,
    @SerializedName("updatedAt") val updatedAt: Long = 0L
) {
    fun toEpisodeEntity(): EpisodeEntity = EpisodeEntity(
        guid = guid,
        podcastId = podcastId,
        podcastTitle = podcastTitle,
        podcastAuthor = podcastAuthor,
        title = title,
        description = "",
        pubDate = pubDate,
        publishedTimestamp = publishedTimestamp,
        audioUrl = audioUrl,
        duration = duration,
        imageUrl = imageUrl,
        localFilePath = null,
        downloadStatus = DownloadStatus.NONE,
        lastPlayedPositionMs = lastPlayedPositionMs,
        durationMs = durationMs,
        lastPlayedAt = lastPlayedAt,
        isCompleted = isCompleted
    )

    companion object {
        fun fromEpisodeEntity(entity: EpisodeEntity, updatedAt: Long): SyncEpisode = SyncEpisode(
            guid = entity.guid,
            podcastId = entity.podcastId,
            podcastTitle = entity.podcastTitle,
            podcastAuthor = entity.podcastAuthor,
            title = entity.title,
            pubDate = entity.pubDate,
            publishedTimestamp = entity.publishedTimestamp,
            audioUrl = entity.audioUrl,
            duration = entity.duration,
            imageUrl = entity.imageUrl,
            lastPlayedPositionMs = entity.lastPlayedPositionMs,
            durationMs = entity.durationMs,
            lastPlayedAt = entity.lastPlayedAt,
            isCompleted = entity.isCompleted,
            updatedAt = maxOf(updatedAt, entity.lastPlayedAt ?: 0L)
        )
    }
}

data class SyncPayload(
    @SerializedName("app") val app: String = APP_ID,
    @SerializedName("version") val version: Int = CURRENT_VERSION,
    @SerializedName("updatedAt") val updatedAt: Long = 0L,
    @SerializedName("stations") val stations: List<SyncStation> = emptyList(),
    @SerializedName("podcasts") val podcasts: List<SyncPodcast> = emptyList(),
    @SerializedName("episodes") val episodes: List<SyncEpisode> = emptyList()
) {
    private data class RawPayload(
        @SerializedName("app") val app: String?,
        @SerializedName("version") val version: Int?,
        @SerializedName("updatedAt") val updatedAt: Long?,
        @SerializedName("stations") val stations: List<SyncStation?>?,
        @SerializedName("podcasts") val podcasts: List<SyncPodcast?>?,
        @SerializedName("episodes") val episodes: List<SyncEpisode?>?
    )

    companion object {
        const val APP_ID = "MiRadio"
        const val CURRENT_VERSION = 1

        private val gson: Gson = GsonBuilder().create()

        fun empty(): SyncPayload = SyncPayload()

        fun toJson(payload: SyncPayload): String = gson.toJson(payload)

        fun fromJson(json: String): SyncPayload {
            if (json.isBlank()) return empty()
            val raw = gson.fromJson(json, RawPayload::class.java) ?: return empty()
            return SyncPayload(
                app = raw.app ?: APP_ID,
                version = raw.version ?: CURRENT_VERSION,
                updatedAt = raw.updatedAt ?: 0L,
                stations = raw.stations.orEmpty().filterNotNull().mapNotNull(::sanitizeStation),
                podcasts = raw.podcasts.orEmpty().filterNotNull().mapNotNull(::sanitizePodcast),
                episodes = raw.episodes.orEmpty().filterNotNull().mapNotNull(::sanitizeEpisode)
            )
        }

        @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
        private fun sanitizeStation(s: SyncStation): SyncStation? {
            if (s.stationuuid == null || s.stationuuid.isBlank()) return null
            return s.copy(
                name = s.name ?: "",
                url = s.url ?: "",
                url_resolved = s.url_resolved ?: "",
                homepage = s.homepage ?: "",
                favicon = s.favicon ?: "",
                country = s.country ?: "",
                codec = s.codec ?: "",
                tags = s.tags ?: ""
            )
        }

        @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
        private fun sanitizePodcast(p: SyncPodcast): SyncPodcast? {
            if (p.collectionId == 0L && (p.feedUrl == null || p.feedUrl.isBlank())) return null
            return p.copy(
                collectionName = p.collectionName ?: "",
                artistName = p.artistName ?: "",
                artworkUrl = p.artworkUrl ?: "",
                feedUrl = p.feedUrl ?: "",
                primaryGenreName = p.primaryGenreName ?: "",
                description = p.description ?: ""
            )
        }

        @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
        private fun sanitizeEpisode(e: SyncEpisode): SyncEpisode? {
            if (e.guid == null || e.guid.isBlank()) return null
            return e.copy(
                podcastTitle = e.podcastTitle ?: "",
                podcastAuthor = e.podcastAuthor ?: "",
                title = e.title ?: "",
                pubDate = e.pubDate ?: "",
                audioUrl = e.audioUrl ?: "",
                duration = e.duration ?: "",
                imageUrl = e.imageUrl ?: ""
            )
        }
    }
}
