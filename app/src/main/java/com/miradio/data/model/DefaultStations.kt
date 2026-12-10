package com.miradio.data.model

object DefaultStations {

    val stations: List<Station> = listOf(
        Station(
            stationuuid = "3b7e0c9e-1d2f-4a5b-8c9d-0e1f2a3b4c5d",
            name = "Europa FM Vigo",
            url = "https://atres-live.europafm.com/live/delegaciones/efm/vigo/bitrate_1.m3u8",
            url_resolved = "https://atres-live.europafm.com/live/delegaciones/efm/vigo/bitrate_1.m3u8",
            homepage = "https://www.europafm.com",
            favicon = "",
            country = "España",
            codec = "AAC",
            bitrate = 112,
            tags = "vigo,galicia,musica"
        ),
        Station(
            stationuuid = "9ba0bf2c-6572-4c0a-b0c8-75525c5a2ae4",
            name = "Onda Cero Vigo",
            url = "http://atres-live.ondacero.es/delegaciones/oc/vigo/master.m3u8",
            url_resolved = "http://atres-live.ondacero.es/delegaciones/oc/vigo/master.m3u8",
            homepage = "https://www.ondacero.es",
            favicon = "",
            country = "España",
            codec = "AAC",
            bitrate = 128,
            tags = "vigo,galicia,noticias"
        ),
        Station(
            stationuuid = "e4f8c2a1-7b3d-4e9a-a6c5-8d2f1e0b9a47",
            name = "Onda Cero Eventos",
            url = "https://radio-atres-live.ondacero.es/api/livestream-redirect/OC_MADRID_EVAAC.m3u8",
            url_resolved = "https://radio-atres-live.ondacero.es/api/livestream-redirect/OC_MADRID_EVAAC.m3u8",
            homepage = "https://www.ondacero.es",
            favicon = "",
            country = "España",
            codec = "AAC",
            bitrate = 128,
            tags = "ondacero,eventos,noticias,brujula"
        )
    )
}