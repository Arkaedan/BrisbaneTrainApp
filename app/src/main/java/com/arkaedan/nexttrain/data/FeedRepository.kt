package com.arkaedan.nexttrain.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Fetches Translink's live rail trip updates (GTFS-realtime, no API key required). */
class FeedRepository(private val url: String = RAIL_TRIP_UPDATES_URL) {

    suspend fun fetch(): GtfsRealtime.Feed = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/x-protobuf")
            conn.setRequestProperty("User-Agent", "NextTrain-Android")
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("Translink returned HTTP $code")
            val bytes = conn.inputStream.use { it.readBytes() }
            GtfsRealtime.parse(bytes)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val RAIL_TRIP_UPDATES_URL = "https://gtfsrt.api.translink.com.au/api/realtime/SEQ/TripUpdates/Rail"
    }
}
