package com.miradio.sync

data class MergeResult(
    val merged: SyncPayload,
    val localChanged: Boolean,
    val remoteNeedsPush: Boolean
)

/**
 * Motor puro de combinación bidireccional (Last-Write-Wins por entidad).
 * Sin dependencias de Android para ser 100% verificable con tests unitarios.
 */
object SyncMerger {

    private const val MAX_SYNCED_EPISODES = 1000

    fun merge(
        local: SyncPayload,
        remote: SyncPayload,
        nowMs: Long = System.currentTimeMillis()
    ): MergeResult {
        val mergedStations = mergeStations(local.stations, remote.stations)
        val mergedPodcasts = mergePodcasts(local.podcasts, remote.podcasts)
        val mergedEpisodes = mergeEpisodes(local.episodes, remote.episodes)

        val localChanged =
            !stationsEquivalent(local.stations, mergedStations) ||
                !podcastsEquivalent(local.podcasts, mergedPodcasts) ||
                !episodesEquivalent(local.episodes, mergedEpisodes)

        val remoteNeedsPush =
            !stationsEquivalent(remote.stations, mergedStations) ||
                !podcastsEquivalent(remote.podcasts, mergedPodcasts) ||
                !episodesEquivalent(remote.episodes, mergedEpisodes)

        val mergedUpdatedAt = if (remoteNeedsPush) {
            maxOf(nowMs, local.updatedAt, remote.updatedAt)
        } else {
            maxOf(local.updatedAt, remote.updatedAt)
        }

        return MergeResult(
            merged = SyncPayload(
                app = SyncPayload.APP_ID,
                version = SyncPayload.CURRENT_VERSION,
                updatedAt = mergedUpdatedAt,
                stations = mergedStations,
                podcasts = mergedPodcasts,
                episodes = mergedEpisodes
            ),
            localChanged = localChanged,
            remoteNeedsPush = remoteNeedsPush
        )
    }

    private fun mergeStations(
        local: List<SyncStation>,
        remote: List<SyncStation>
    ): List<SyncStation> {
        val localMap = local.associateBy { it.stationuuid }
        val remoteMap = remote.associateBy { it.stationuuid }
        val allKeys = (localMap.keys + remoteMap.keys).sorted()

        return allKeys.mapNotNull { uuid ->
            val l = localMap[uuid]
            val r = remoteMap[uuid]
            when {
                l == null -> r
                r == null -> l
                r.updatedAt > l.updatedAt -> r
                l.updatedAt > r.updatedAt -> l
                // Empate en timestamp: si alguno fue borrado explícitamente o favorito
                r.isDeleted != l.isDeleted -> if (r.isDeleted) r else l
                r.isFavorite != l.isFavorite -> if (r.isFavorite) r else l
                else -> r
            }
        }
    }

    private fun mergePodcasts(
        local: List<SyncPodcast>,
        remote: List<SyncPodcast>
    ): List<SyncPodcast> {
        // Indexar por feedUrl normalizado (cuando existe) para evitar duplicados del mismo feed
        val byKey = LinkedHashMap<String, SyncPodcast>()

        fun podcastKey(p: SyncPodcast): String {
            val normalizedFeed = p.feedUrl.trim().lowercase()
            return if (normalizedFeed.isNotBlank()) "feed:$normalizedFeed" else "id:${p.collectionId}"
        }

        val localMap = local.associateBy { podcastKey(it) }
        val remoteMap = remote.associateBy { podcastKey(it) }
        val allKeys = (localMap.keys + remoteMap.keys)

        for (key in allKeys) {
            val l = localMap[key]
            val r = remoteMap[key]
            val winner = when {
                l == null -> r!!
                r == null -> l
                r.updatedAt > l.updatedAt -> r
                l.updatedAt > r.updatedAt -> l
                // Empate exacto: preferir suscrito para no perder suscripciones
                r.isSubscribed != l.isSubscribed -> if (r.isSubscribed) r else l
                else -> r
            }
            byKey[key] = winner
        }

        return byKey.values.sortedByDescending { it.addedAt }
    }

    private fun mergeEpisodes(
        local: List<SyncEpisode>,
        remote: List<SyncEpisode>
    ): List<SyncEpisode> {
        val localMap = local.associateBy { it.guid }
        val remoteMap = remote.associateBy { it.guid }
        val allKeys = localMap.keys + remoteMap.keys

        val merged = allKeys.mapNotNull { guid ->
            val l = localMap[guid]
            val r = remoteMap[guid]
            when {
                l == null -> r
                r == null -> l
                r.updatedAt > l.updatedAt -> mergeMetadataFallback(winner = r, fallback = l)
                l.updatedAt > r.updatedAt -> mergeMetadataFallback(winner = l, fallback = r)
                // Empate exacto de timestamp: preferir completado o mayor posición
                r.isCompleted != l.isCompleted ->
                    if (r.isCompleted) mergeMetadataFallback(r, l) else mergeMetadataFallback(l, r)
                r.lastPlayedPositionMs >= l.lastPlayedPositionMs ->
                    mergeMetadataFallback(r, l)
                else -> mergeMetadataFallback(l, r)
            }
        }

        return merged
            .sortedByDescending { it.updatedAt }
            .take(MAX_SYNCED_EPISODES)
    }

    /** Conserva metadatos no vacíos del otro dispositivo si el ganador los tuviera en blanco. */
    private fun mergeMetadataFallback(winner: SyncEpisode, fallback: SyncEpisode): SyncEpisode {
        return winner.copy(
            podcastTitle = winner.podcastTitle.ifBlank { fallback.podcastTitle },
            podcastAuthor = winner.podcastAuthor.ifBlank { fallback.podcastAuthor },
            title = winner.title.ifBlank { fallback.title },
            pubDate = winner.pubDate.ifBlank { fallback.pubDate },
            publishedTimestamp = if (winner.publishedTimestamp > 0L) winner.publishedTimestamp else fallback.publishedTimestamp,
            audioUrl = winner.audioUrl.ifBlank { fallback.audioUrl },
            duration = winner.duration.ifBlank { fallback.duration },
            imageUrl = winner.imageUrl.ifBlank { fallback.imageUrl },
            durationMs = if (winner.durationMs > 0L) winner.durationMs else fallback.durationMs
        )
    }

    private fun stationsEquivalent(a: List<SyncStation>, b: List<SyncStation>): Boolean {
        if (a.size != b.size) return false
        val mapA = a.associateBy { it.stationuuid }
        val mapB = b.associateBy { it.stationuuid }
        if (mapA.keys != mapB.keys) return false
        return mapA.all { (uuid, sa) ->
            val sb = mapB[uuid] ?: return@all false
            sa.isFavorite == sb.isFavorite &&
                sa.isDeleted == sb.isDeleted &&
                sa.name == sb.name &&
                sa.url == sb.url &&
                sa.url_resolved == sb.url_resolved &&
                sa.updatedAt == sb.updatedAt
        }
    }

    private fun podcastsEquivalent(a: List<SyncPodcast>, b: List<SyncPodcast>): Boolean {
        if (a.size != b.size) return false
        val mapA = a.associateBy { it.feedUrl.trim().lowercase().ifBlank { it.collectionId.toString() } }
        val mapB = b.associateBy { it.feedUrl.trim().lowercase().ifBlank { it.collectionId.toString() } }
        if (mapA.keys != mapB.keys) return false
        return mapA.all { (key, pa) ->
            val pb = mapB[key] ?: return@all false
            pa.isSubscribed == pb.isSubscribed &&
                pa.collectionName == pb.collectionName &&
                pa.feedUrl == pb.feedUrl &&
                pa.updatedAt == pb.updatedAt
        }
    }

    private fun episodesEquivalent(a: List<SyncEpisode>, b: List<SyncEpisode>): Boolean {
        if (a.size != b.size) return false
        val mapA = a.associateBy { it.guid }
        val mapB = b.associateBy { it.guid }
        if (mapA.keys != mapB.keys) return false
        return mapA.all { (guid, ea) ->
            val eb = mapB[guid] ?: return@all false
            ea.isCompleted == eb.isCompleted &&
                ea.lastPlayedPositionMs == eb.lastPlayedPositionMs &&
                ea.durationMs == eb.durationMs &&
                ea.lastPlayedAt == eb.lastPlayedAt &&
                ea.updatedAt == eb.updatedAt
        }
    }
}
