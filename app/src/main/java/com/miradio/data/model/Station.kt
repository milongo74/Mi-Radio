package com.miradio.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "stations")
data class Station(
    @PrimaryKey
    val stationuuid: String,
    val name: String,
    val url: String,
    val url_resolved: String,
    val homepage: String,
    val favicon: String,
    val country: String,
    val codec: String,
    val bitrate: Int,
    val tags: String,
    val isFavorite: Boolean = false
)
