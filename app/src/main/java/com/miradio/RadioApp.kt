package com.miradio

import android.app.Application
import com.google.android.gms.cast.framework.CastContext
import com.miradio.data.local.AppDatabase
import com.miradio.data.model.DefaultStations
import com.miradio.data.repository.RadioRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RadioApp : Application() {

    val database: AppDatabase by lazy { AppDatabase.getDatabase(this) }
    val repository: RadioRepository by lazy { RadioRepository(database.stationDao()) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        try {
            CastContext.getSharedInstance(this)
        } catch (_: Exception) {
            // Sin Google Play Services, Cast no disponible
        }
        appScope.launch {
            val dao = database.stationDao()
            DefaultStations.stations.forEach { station ->
                if (dao.getStationByUuid(station.stationuuid) == null) {
                    dao.insertStation(station)
                }
            }
        }
    }
}