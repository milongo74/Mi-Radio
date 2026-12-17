package com.miradio.sync

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.miradio.data.model.Station

private data class SyncLocalMeta(
    @SerializedName("stationUpdatedAt") val stationUpdatedAt: MutableMap<String, Long> = mutableMapOf(),
    @SerializedName("deletedStations") val deletedStations: MutableMap<String, SyncStation> = mutableMapOf(),
    @SerializedName("podcastUpdatedAt") val podcastUpdatedAt: MutableMap<String, Long> = mutableMapOf(),
    @SerializedName("episodeUpdatedAt") val episodeUpdatedAt: MutableMap<String, Long> = mutableMapOf()
)

class SyncPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val lock = Any()

    @Volatile
    private var cachedMeta: SyncLocalMeta? = null

    var githubToken: String?
        get() = prefs.getString(KEY_GITHUB_TOKEN, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_GITHUB_TOKEN, value?.trim()).apply()
        }

    var gistId: String?
        get() = prefs.getString(KEY_GIST_ID, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_GIST_ID, value?.trim()).apply()
        }

    var lastSyncAt: Long
        get() = prefs.getLong(KEY_LAST_SYNC_AT, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_SYNC_AT, value).apply()
        }

    var hasPendingChanges: Boolean
        get() = prefs.getBoolean(KEY_HAS_PENDING_CHANGES, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HAS_PENDING_CHANGES, value).apply()
        }

    val isConfigured: Boolean
        get() = !githubToken.isNullOrBlank() && !gistId.isNullOrBlank()

    fun saveCredentials(token: String, gistId: String) {
        prefs.edit()
            .putString(KEY_GITHUB_TOKEN, token.trim())
            .putString(KEY_GIST_ID, gistId.trim())
            .apply()
    }

    fun clearCredentials() {
        prefs.edit()
            .remove(KEY_GITHUB_TOKEN)
            .remove(KEY_GIST_ID)
            .remove(KEY_LAST_SYNC_AT)
            .putBoolean(KEY_HAS_PENDING_CHANGES, false)
            .apply()
    }

    private fun getMetaLocked(): SyncLocalMeta {
        cachedMeta?.let { return it }
        val raw = prefs.getString(KEY_LOCAL_META, null)
        val parsed = if (raw.isNullOrBlank()) {
            SyncLocalMeta()
        } else {
            runCatching { gson.fromJson(raw, SyncLocalMeta::class.java) }.getOrNull()
                ?: SyncLocalMeta()
        }
        cachedMeta = parsed
        return parsed
    }

    private fun persistMetaLocked(meta: SyncLocalMeta) {
        cachedMeta = meta
        prefs.edit().putString(KEY_LOCAL_META, gson.toJson(meta)).apply()
    }

    fun markStationChanged(uuid: String, timestamp: Long = System.currentTimeMillis()) = synchronized(lock) {
        val meta = getMetaLocked()
        meta.stationUpdatedAt[uuid] = timestamp
        meta.deletedStations.remove(uuid)
        persistMetaLocked(meta)
    }

    fun markStationDeleted(station: Station, timestamp: Long = System.currentTimeMillis()) = synchronized(lock) {
        val meta = getMetaLocked()
        meta.stationUpdatedAt[station.stationuuid] = timestamp
        meta.deletedStations[station.stationuuid] = SyncStation.fromStation(
            station = station,
            isDeleted = true,
            updatedAt = timestamp
        )
        persistMetaLocked(meta)
    }

    fun markPodcastChanged(collectionId: Long, timestamp: Long = System.currentTimeMillis()) = synchronized(lock) {
        val meta = getMetaLocked()
        meta.podcastUpdatedAt[collectionId.toString()] = timestamp
        persistMetaLocked(meta)
    }

    fun markEpisodeChanged(guid: String, timestamp: Long = System.currentTimeMillis()) = synchronized(lock) {
        val meta = getMetaLocked()
        meta.episodeUpdatedAt[guid] = timestamp
        persistMetaLocked(meta)
    }

    fun getStationUpdatedAt(uuid: String): Long = synchronized(lock) {
        getMetaLocked().stationUpdatedAt[uuid] ?: 0L
    }

    fun getDeletedStations(): List<SyncStation> = synchronized(lock) {
        getMetaLocked().deletedStations.values.toList()
    }

    fun getPodcastUpdatedAt(collectionId: Long): Long = synchronized(lock) {
        getMetaLocked().podcastUpdatedAt[collectionId.toString()] ?: 0L
    }

    fun getEpisodeUpdatedAt(guid: String): Long = synchronized(lock) {
        getMetaLocked().episodeUpdatedAt[guid] ?: 0L
    }

    fun getAllTrackedEpisodeGuids(): Set<String> = synchronized(lock) {
        getMetaLocked().episodeUpdatedAt.keys.toSet()
    }

    fun applyMergedTimestamps(merged: SyncPayload) = synchronized(lock) {
        val meta = getMetaLocked()
        meta.deletedStations.clear()
        merged.stations.forEach { st ->
            if (st.updatedAt > 0L) {
                meta.stationUpdatedAt[st.stationuuid] = st.updatedAt
            }
            if (st.isDeleted) {
                meta.deletedStations[st.stationuuid] = st
            }
        }
        merged.podcasts.forEach { p ->
            if (p.updatedAt > 0L) {
                meta.podcastUpdatedAt[p.collectionId.toString()] = p.updatedAt
            }
        }
        merged.episodes.forEach { ep ->
            if (ep.updatedAt > 0L) {
                meta.episodeUpdatedAt[ep.guid] = ep.updatedAt
            }
        }
        persistMetaLocked(meta)
    }

    companion object {
        private const val PREFS_NAME = "miradio_cloud_sync_prefs"
        private const val KEY_GITHUB_TOKEN = "github_token"
        private const val KEY_GIST_ID = "gist_id"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_HAS_PENDING_CHANGES = "has_pending_changes"
        private const val KEY_LOCAL_META = "local_meta_json"
    }
}
