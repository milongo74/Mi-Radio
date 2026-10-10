package com.miradio.data.stream

object StationStreamOverrides {

    private val overrides: Map<String, String> = mapOf(
        // Onda Cero Vigo: el enlace de radio-browser apunta a Onda Cero Madrid
        "9ba0bf2c-6572-4c0a-b0c8-75525c5a2ae4" to
            "http://atres-live.ondacero.es/delegaciones/oc/vigo/master.m3u8"
    )

    fun getStreamUrl(originalUrl: String, stationUuid: String): String {
        return overrides[stationUuid] ?: originalUrl
    }
}