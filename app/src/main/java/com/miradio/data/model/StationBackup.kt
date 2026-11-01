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
    /**
     * Gson no respeta los valores por defecto de Kotlin: los campos ausentes en el JSON
     * (p. ej. backups v1 que solo contienen emisoras) llegan como null. Este DTO con tipos
     * anulables se usa para parsear de forma segura y luego normalizar.
     */
    private data class RawBackup(
        val app: String?,
        val version: Int?,
        val stations: List<Station?>?,
        val podcasts: List<PodcastEntity?>?,
        val episodeHistory: List<EpisodeEntity?>?
    )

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
            val raw = gson.fromJson(json, RawBackup::class.java)
                ?: throw IllegalArgumentException("Backup vacío")
            return StationBackup(
                app = raw.app.orEmpty(),
                version = raw.version ?: 1,
                stations = raw.stations.orEmpty().filterNotNull().mapNotNull(::sanitizeStation),
                podcasts = raw.podcasts.orEmpty().filterNotNull(),
                episodeHistory = raw.episodeHistory.orEmpty().filterNotNull()
            )
        }

        /** Rellena campos de texto ausentes (null vía Gson) para no violar NOT NULL en Room. */
        @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
        private fun sanitizeStation(s: Station): Station? {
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
    }
}
