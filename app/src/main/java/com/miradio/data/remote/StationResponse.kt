package com.miradio.data.remote

data class StationResponse(
    val stationuuid: String,
    val name: String,
    val url: String,
    val url_resolved: String,
    val homepage: String,
    val favicon: String,
    val country: String,
    val codec: String,
    val bitrate: Int,
    val tags: String
)
