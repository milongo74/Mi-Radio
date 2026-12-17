package com.miradio.data.local

import androidx.room.*
import com.miradio.data.model.Station
import kotlinx.coroutines.flow.Flow

@Dao
interface StationDao {

    @Query("SELECT * FROM stations ORDER BY isFavorite DESC, name ASC")
    fun getAllStations(): Flow<List<Station>>

    @Query("SELECT * FROM stations ORDER BY isFavorite DESC, name ASC")
    suspend fun getAllStationsOnce(): List<Station>

    @Query("UPDATE stations SET isFavorite = :isFavorite WHERE stationuuid = :uuid")
    suspend fun setFavorite(uuid: String, isFavorite: Boolean)

    @Query("SELECT * FROM stations WHERE stationuuid = :uuid")
    suspend fun getStationByUuid(uuid: String): Station?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStation(station: Station)

    @Delete
    suspend fun deleteStation(station: Station)

    @Query("DELETE FROM stations WHERE stationuuid = :uuid")
    suspend fun deleteStationByUuid(uuid: String)

    @Query("SELECT COUNT(*) FROM stations")
    suspend fun getStationCount(): Int

    @Query("DELETE FROM stations")
    suspend fun deleteAll()
}
