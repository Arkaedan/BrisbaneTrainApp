package com.arkaedan.nexttrain.data

import org.json.JSONObject
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Station(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    /** Platform-level GTFS stop_id -> platform code shown on signage ("1", "2", ...). */
    val platforms: Map<String, String>,
)

data class Route(
    val id: String,
    val name: String,
    val color: Int,
    val textColor: Int,
)

data class StationDistance(val station: Station, val metres: Double)

/**
 * Static rail network lookup: stations, their platform stop ids and route colours.
 * Generated from Translink's GTFS schedule by tools/generate_station_data.py.
 */
class RailData(
    val stations: List<Station>,
    val routes: Map<String, Route>,
) {
    private val stationById = stations.associateBy { it.id }
    private val stationByStopId: Map<String, Station> =
        stations.flatMap { st -> st.platforms.keys.map { it to st } }.toMap()

    fun station(id: String): Station? = stationById[id]

    fun stationForStop(stopId: String): Station? = stationByStopId[stopId]

    fun route(id: String?): Route? = id?.let { routes[it] }

    fun search(query: String): List<Station> {
        val q = query.trim()
        if (q.isEmpty()) return stations
        val matches = stations.filter { it.name.contains(q, ignoreCase = true) }
        // Names starting with the query first, then any other match; both alphabetical.
        return matches.sortedWith(compareBy({ !it.name.startsWith(q, ignoreCase = true) }, { it.name }))
    }

    fun nearest(lat: Double, lon: Double, count: Int): List<StationDistance> =
        stations.map { StationDistance(it, distanceMetres(lat, lon, it.lat, it.lon)) }
            .sortedBy { it.metres }
            .take(count)

    companion object {
        fun parse(json: String): RailData {
            val root = JSONObject(json)
            val routesJson = root.getJSONObject("routes")
            val routes = routesJson.keys().asSequence().associateWith { id ->
                val r = routesJson.getJSONObject(id)
                Route(
                    id = id,
                    name = r.getString("name"),
                    color = parseColor(r.getString("color")),
                    textColor = parseColor(r.getString("textColor")),
                )
            }
            val stationsJson = root.getJSONArray("stations")
            val stations = (0 until stationsJson.length()).map { i ->
                val s = stationsJson.getJSONObject(i)
                val p = s.getJSONObject("platforms")
                Station(
                    id = s.getString("id"),
                    name = s.getString("name"),
                    lat = s.getDouble("lat"),
                    lon = s.getDouble("lon"),
                    platforms = p.keys().asSequence().associateWith { p.getString(it) },
                )
            }
            return RailData(stations, routes)
        }

        private fun parseColor(hex: String): Int = (0xFF000000 or hex.toLong(16)).toInt()

        fun distanceMetres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2 * r * asin(sqrt(a))
        }
    }
}
