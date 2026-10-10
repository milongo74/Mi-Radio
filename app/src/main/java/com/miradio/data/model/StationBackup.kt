package com.miradio.data.model

import com.google.gson.Gson

data class StationBackup(
    val app: String,
    val version: Int,
    val stations: List<Station>
) {
    companion object {
        private val gson = Gson()

        fun toJson(stations: List<Station>): String =
            gson.toJson(StationBackup("MiRadio", 1, stations))

        fun fromJson(json: String): StationBackup {
            return gson.fromJson(json, StationBackup::class.java)
        }
    }
}