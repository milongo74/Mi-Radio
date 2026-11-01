package com.miradio.data.model

import com.google.gson.Gson
import com.miradio.podcast.data.local.EpisodeEntity
import com.miradio.podcast.data.local.PodcastEntity

data class StationBackup(
    val app: String,
    val version: Int,
    val stations: List<Station> = emptyList(),
    val podcasts: List<PodcastEntity> = emptyList(),
    val episodeHistory: List<EpisodeEntity> = emptyList()
) {
    companion object {
        private val gson = Gson()

        fun toJson(
            stations: List<Station>,
            podcasts: List<PodcastEntity> = emptyList(),
            episodeHistory: List<EpisodeEntity> = emptyList()
        ): String =
            gson.toJson(
                StationBackup(
                    app = "MiRadio",
                    version = 2,
                    stations = stations,
                    podcasts = podcasts,
                    episodeHistory = episodeHistory
                )
            )

        fun fromJson(json: String): StationBackup {
            return gson.fromJson(json, StationBackup::class.java)
        }
    }
}
