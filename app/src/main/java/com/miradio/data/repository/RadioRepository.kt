package com.miradio.data.repository

import android.util.Log
import com.miradio.data.local.StationDao
import com.miradio.data.model.DefaultStations
import com.miradio.data.model.Station
import com.miradio.data.remote.ApiClient
import com.miradio.data.remote.StationResponse
import kotlinx.coroutines.flow.Flow

class RadioRepository(private val stationDao: StationDao) {

    companion object {
        private const val TAG = "RadioRepository"
    }

    val allStations: Flow<List<Station>> = stationDao.getAllStations()

    suspend fun searchStations(
        name: String? = null,
        tag: String? = null,
        countryCode: String? = null
    ): List<Station> {
        val local = if (name.isNullOrBlank()) {
            DefaultStations.stations
        } else {
            DefaultStations.stations.filter {
                it.name.contains(name, ignoreCase = true) ||
                    it.tags.contains(name, ignoreCase = true)
            }
        }
        val remote = try {
            ApiClient.radioBrowserApi.searchStations(
                name = name,
                tag = tag,
                countryCode = countryCode
            ).map { it.toStation() }
        } catch (e: Exception) {
            Log.e(TAG, "Fallo en la búsqueda remota (name=$name)", e)
            emptyList()
        }
        return (local + remote).distinctBy { it.stationuuid }
    }

    suspend fun getTopStations(): List<Station> {
        val local = DefaultStations.stations
        val remote = try {
            ApiClient.radioBrowserApi.getTopStations().map { it.toStation() }
        } catch (e: Exception) {
            Log.e(TAG, "Fallo en emisoras top", e)
            emptyList()
        }
        return (local + remote).distinctBy { it.stationuuid }
    }

    suspend fun addStation(station: Station) {
        stationDao.insertStation(station)
    }

    suspend fun removeStation(station: Station) {
        stationDao.deleteStation(station)
    }

    suspend fun setFavorite(uuid: String, isFavorite: Boolean) {
        stationDao.setFavorite(uuid, isFavorite)
    }

    suspend fun getStation(uuid: String): Station? {
        return stationDao.getStationByUuid(uuid)
    }

    suspend fun replaceAll(stations: List<Station>) {
        stationDao.deleteAll()
        val withDefaults = (DefaultStations.stations + stations).distinctBy { it.stationuuid }
        withDefaults.forEach { stationDao.insertStation(it) }
    }

    private fun StationResponse.toStation(): Station {
        return Station(
            stationuuid = stationuuid,
            name = name,
            url = url,
            url_resolved = url_resolved,
            homepage = homepage,
            favicon = favicon,
            country = country,
            codec = codec,
            bitrate = bitrate,
            tags = tags
        )
    }
}
