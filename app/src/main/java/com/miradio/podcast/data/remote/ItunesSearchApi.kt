package com.miradio.podcast.data.remote

import com.google.gson.annotations.SerializedName
import com.miradio.podcast.data.local.PodcastEntity
import retrofit2.http.GET
import retrofit2.http.Query

data class ItunesSearchResponse(
    @SerializedName("resultCount")
    val resultCount: Int = 0,
    @SerializedName("results")
    val results: List<ItunesPodcastDto> = emptyList()
)

data class ItunesPodcastDto(
    @SerializedName("collectionId")
    val collectionId: Long = 0L,
    @SerializedName("collectionName")
    val collectionName: String? = null,
    @SerializedName("artistName")
    val artistName: String? = null,
    @SerializedName("artworkUrl600")
    val artworkUrl600: String? = null,
    @SerializedName("artworkUrl100")
    val artworkUrl100: String? = null,
    @SerializedName("feedUrl")
    val feedUrl: String? = null,
    @SerializedName("primaryGenreName")
    val primaryGenreName: String? = null
) {
    fun toEntity(isSubscribed: Boolean = false): PodcastEntity? {
        val validFeedUrl = feedUrl?.takeIf { it.isNotBlank() } ?: return null
        if (collectionId == 0L) return null
        return PodcastEntity(
            collectionId = collectionId,
            collectionName = collectionName ?: "Podcast sin título",
            artistName = artistName ?: "Autor desconocido",
            artworkUrl = artworkUrl600 ?: artworkUrl100 ?: "",
            feedUrl = validFeedUrl,
            primaryGenreName = primaryGenreName ?: "",
            isSubscribed = isSubscribed
        )
    }
}

interface ItunesSearchApi {

    @GET("search")
    suspend fun searchPodcasts(
        @Query("term") term: String,
        @Query("media") media: String = "podcast",
        @Query("entity") entity: String = "podcast",
        @Query("limit") limit: Int = 35
    ): ItunesSearchResponse

    companion object {
        const val BASE_URL = "https://itunes.apple.com/"
    }
}
