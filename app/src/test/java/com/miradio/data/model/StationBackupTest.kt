package com.miradio.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StationBackupTest {

    @Test
    fun `fromJson parses legacy v1 backup without podcasts or episodeHistory fields`() {
        val v1Json = """
            {
              "app": "MiRadio",
              "version": 1,
              "stations": [
                {
                  "stationuuid": "uuid-1",
                  "name": "Radio Nacional",
                  "url": "https://example.com/rne.mp3",
                  "url_resolved": "https://example.com/rne.mp3",
                  "homepage": "https://rtve.es",
                  "favicon": "",
                  "country": "Spain",
                  "codec": "MP3",
                  "bitrate": 128,
                  "tags": "news"
                }
              ]
            }
        """.trimIndent()

        val backup = StationBackup.fromJson(v1Json)

        assertEquals("MiRadio", backup.app)
        assertEquals(1, backup.version)
        assertEquals(1, backup.stations.size)
        assertEquals("Radio Nacional", backup.stations.first().name)
        assertNotNull(backup.podcasts)
        assertTrue(backup.podcasts.isEmpty())
        assertNotNull(backup.episodeHistory)
        assertTrue(backup.episodeHistory.isEmpty())
    }

    @Test
    fun `fromJson sanitizes stations with missing nullable text fields from Gson`() {
        val sparseJson = """
            {
              "app": "MiRadio",
              "stations": [
                {
                  "stationuuid": "uuid-sparse",
                  "name": "Emisora Minima",
                  "url": "https://example.com/live.aac"
                },
                {
                  "stationuuid": "",
                  "name": "Invalida sin UUID"
                }
              ]
            }
        """.trimIndent()

        val backup = StationBackup.fromJson(sparseJson)

        assertEquals(1, backup.stations.size)
        val station = backup.stations.first()
        assertEquals("uuid-sparse", station.stationuuid)
        assertEquals("Emisora Minima", station.name)
        assertEquals("", station.url_resolved)
        assertEquals("", station.country)
        assertEquals("", station.tags)
    }

    @Test
    fun `toJson and fromJson roundtrip v2 backup with stations and podcasts`() {
        val station = Station(
            stationuuid = "s-1",
            name = "Cadena SER",
            url = "https://example.com/ser.mp3",
            url_resolved = "https://example.com/ser.mp3",
            homepage = "",
            favicon = "",
            country = "Spain",
            codec = "MP3",
            bitrate = 128,
            tags = "talk",
            isFavorite = true
        )

        val json = StationBackup.toJson(stations = listOf(station))
        val restored = StationBackup.fromJson(json)

        assertEquals("MiRadio", restored.app)
        assertEquals(2, restored.version)
        assertEquals(1, restored.stations.size)
        assertTrue(restored.stations.first().isFavorite)
    }
}
