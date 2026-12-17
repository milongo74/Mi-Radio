package com.miradio.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergerTest {

    @Test
    fun mergeStations_remoteDeletionNewerThanLocal_deletesStation() {
        val local = SyncPayload(
            stations = listOf(
                SyncStation(
                    stationuuid = "st-1",
                    name = "RNE",
                    isFavorite = true,
                    isDeleted = false,
                    updatedAt = 1_000L
                )
            )
        )
        val remote = SyncPayload(
            stations = listOf(
                SyncStation(
                    stationuuid = "st-1",
                    name = "RNE",
                    isFavorite = true,
                    isDeleted = true,
                    updatedAt = 2_000L
                )
            )
        )

        val result = SyncMerger.merge(local, remote, nowMs = 3_000L)
        assertTrue(result.localChanged)
        assertFalse(result.remoteNeedsPush)
        assertEquals(1, result.merged.stations.size)
        assertTrue(result.merged.stations.first().isDeleted)
    }

    @Test
    fun mergeStations_localFavoriteNewerThanRemote_winsAndPushes() {
        val local = SyncPayload(
            stations = listOf(
                SyncStation(
                    stationuuid = "st-1",
                    name = "SER",
                    isFavorite = true,
                    updatedAt = 5_000L
                )
            )
        )
        val remote = SyncPayload(
            stations = listOf(
                SyncStation(
                    stationuuid = "st-1",
                    name = "SER",
                    isFavorite = false,
                    updatedAt = 1_000L
                )
            )
        )

        val result = SyncMerger.merge(local, remote, nowMs = 6_000L)
        assertFalse(result.localChanged)
        assertTrue(result.remoteNeedsPush)
        assertTrue(result.merged.stations.first().isFavorite)
    }

    @Test
    fun mergePodcasts_deduplicatesByFeedUrlAndRespectsUnsubscribe() {
        val local = SyncPayload(
            podcasts = listOf(
                SyncPodcast(
                    collectionId = 100L,
                    collectionName = "Podcast A",
                    feedUrl = "https://Example.com/feed.xml",
                    isSubscribed = true,
                    addedAt = 1_000L,
                    updatedAt = 1_000L
                )
            )
        )
        val remote = SyncPayload(
            podcasts = listOf(
                SyncPodcast(
                    collectionId = 200L,
                    collectionName = "Podcast A",
                    feedUrl = "https://example.com/feed.xml",
                    isSubscribed = false,
                    addedAt = 2_000L,
                    updatedAt = 2_000L
                )
            )
        )

        val result = SyncMerger.merge(local, remote, nowMs = 3_000L)
        assertEquals(1, result.merged.podcasts.size)
        assertFalse(result.merged.podcasts.first().isSubscribed)
        assertTrue(result.localChanged)
    }

    @Test
    fun mergeEpisodes_newerPlaybackWinsAndPreservesFallbackMetadata() {
        val local = SyncPayload(
            episodes = listOf(
                SyncEpisode(
                    guid = "ep-1",
                    podcastId = 10L,
                    podcastTitle = "Mi Podcast",
                    title = "Episodio 1",
                    audioUrl = "https://cdn/ep1.mp3",
                    lastPlayedPositionMs = 120_000L,
                    durationMs = 3_600_000L,
                    lastPlayedAt = 1_000L,
                    isCompleted = false,
                    updatedAt = 1_000L
                )
            )
        )
        val remote = SyncPayload(
            episodes = listOf(
                SyncEpisode(
                    guid = "ep-1",
                    podcastId = 10L,
                    podcastTitle = "",
                    title = "",
                    audioUrl = "",
                    lastPlayedPositionMs = 0L,
                    durationMs = 0L,
                    lastPlayedAt = 5_000L,
                    isCompleted = true,
                    updatedAt = 5_000L
                )
            )
        )

        val result = SyncMerger.merge(local, remote, nowMs = 6_000L)
        assertTrue(result.localChanged)
        val ep = result.merged.episodes.first()
        assertTrue(ep.isCompleted)
        assertEquals("Mi Podcast", ep.podcastTitle)
        assertEquals("Episodio 1", ep.title)
        assertEquals("https://cdn/ep1.mp3", ep.audioUrl)
        assertEquals(3_600_000L, ep.durationMs)
    }

    @Test
    fun mergeEpisodes_freshCarDeviceReceivesMobileEpisodesAndPodcasts() {
        val carLocal = SyncPayload(
            stations = listOf(
                SyncStation(stationuuid = "default-1", name = "Default", updatedAt = 0L)
            )
        )
        val mobileRemote = SyncPayload(
            stations = listOf(
                SyncStation(stationuuid = "default-1", name = "Default", isFavorite = true, updatedAt = 10_000L),
                SyncStation(stationuuid = "custom-2", name = "Rock FM", isFavorite = true, updatedAt = 11_000L)
            ),
            podcasts = listOf(
                SyncPodcast(
                    collectionId = 42L,
                    collectionName = "Historia",
                    feedUrl = "https://historia.com/rss",
                    isSubscribed = true,
                    updatedAt = 12_000L
                )
            ),
            episodes = listOf(
                SyncEpisode(
                    guid = "ep-42",
                    podcastId = 42L,
                    title = "Cap 1",
                    lastPlayedPositionMs = 600_000L,
                    isCompleted = false,
                    updatedAt = 13_000L
                )
            )
        )

        val result = SyncMerger.merge(carLocal, mobileRemote, nowMs = 14_000L)
        assertTrue(result.localChanged)
        assertFalse(result.remoteNeedsPush)
        assertEquals(2, result.merged.stations.size)
        assertTrue(result.merged.stations.first { it.stationuuid == "default-1" }.isFavorite)
        assertEquals(1, result.merged.podcasts.size)
        assertEquals(1, result.merged.episodes.size)
        assertEquals(600_000L, result.merged.episodes.first().lastPlayedPositionMs)
    }

    @Test
    fun payloadSerialization_roundTripAndNullSafety() {
        val original = SyncPayload(
            updatedAt = 999L,
            stations = listOf(SyncStation(stationuuid = "u1", name = "Radio 1", isFavorite = true, updatedAt = 100L)),
            podcasts = listOf(SyncPodcast(collectionId = 1L, collectionName = "Pod", feedUrl = "https://a/b", isSubscribed = true, updatedAt = 200L)),
            episodes = listOf(SyncEpisode(guid = "g1", podcastId = 1L, title = "Ep", isCompleted = true, updatedAt = 300L))
        )

        val json = SyncPayload.toJson(original)
        val parsed = SyncPayload.fromJson(json)
        assertEquals(original, parsed)

        // JSON parcial con campos ausentes no debe lanzar NPE
        val partial = SyncPayload.fromJson("""{"app":"MiRadio","stations":[{"stationuuid":"x"}]}""")
        assertEquals(1, partial.stations.size)
        assertEquals("", partial.stations.first().name)
        assertTrue(partial.podcasts.isEmpty())
        assertTrue(partial.episodes.isEmpty())
    }
}
