package com.arkaedan.nexttrain.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/**
 * Timetabled destination (trip_headsign) for each rail trip.
 *
 * The realtime feed only lists stops up to an hour ahead for trains that haven't started
 * their run, so its last stop isn't always the real destination. The timetable's trips.txt
 * has it; we pull just that file out of Translink's GTFS zip (see [RemoteZip]) and cache the
 * rail rows, re-checking the zip's ETag at most once a day.
 */
class TripHeadsigns(
    context: Context,
    private val railRouteIds: Set<String>,
    private val zipUrl: String = GTFS_ZIP_URL,
) {
    private val file = File(context.filesDir, "rail_trip_headsigns.tsv")
    private val prefs = context.getSharedPreferences("gtfs_static", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _byTripId = MutableStateFlow<Map<String, String>>(emptyMap())
    val byTripId: StateFlow<Map<String, String>> = _byTripId.asStateFlow()

    /** Loads the cache, then refreshes it if it's older than [maxAgeMs]. Never throws. */
    suspend fun refreshIfStale(maxAgeMs: Long) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (_byTripId.value.isEmpty() && file.exists()) {
                runCatching { _byTripId.value = file.bufferedReader().use(::readCache) }
            }
            val checkedAt = prefs.getLong(KEY_CHECKED_AT, 0)
            if (System.currentTimeMillis() - checkedAt < maxAgeMs && _byTripId.value.isNotEmpty()) return@withContext
            runCatching { download() }.onFailure { Log.w(TAG, "Timetable download failed", it) }
        }
    }

    private fun download() {
        val source = HttpRangeSource(zipUrl)
        // A one-byte request returns the zip's ETag, which says whether it changed.
        source.tail(1)
        val version = source.version
        if (version != null && version == prefs.getString(KEY_VERSION, null) && file.exists() &&
            _byTripId.value.isNotEmpty()
        ) {
            prefs.edit { putLong(KEY_CHECKED_AT, System.currentTimeMillis()) }
            return
        }
        val map = RemoteZip.openEntry(source, "trips.txt").use { parseTrips(it, railRouteIds) }
        if (map.isEmpty()) return
        val tmp = File(file.path + ".tmp")
        tmp.bufferedWriter().use { w -> map.forEach { (trip, head) -> w.append(trip).append('\t').append(head).append('\n') } }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        prefs.edit {
            putString(KEY_VERSION, version)
            putLong(KEY_CHECKED_AT, System.currentTimeMillis())
        }
        _byTripId.value = map
    }

    companion object {
        const val GTFS_ZIP_URL = "https://gtfsrt.api.translink.com.au/GTFS/SEQ_GTFS.zip"
        private const val TAG = "TripHeadsigns"
        private const val KEY_VERSION = "zip_version"
        private const val KEY_CHECKED_AT = "checked_at"

        private fun readCache(reader: java.io.BufferedReader): Map<String, String> {
            val map = HashMap<String, String>()
            reader.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) map[line.substring(0, tab)] = line.substring(tab + 1)
            }
            return map
        }

        /** trips.txt -> trip_id to destination station name, for rail trips only. */
        fun parseTrips(input: InputStream, railRouteIds: Set<String>): Map<String, String> {
            val reader = input.bufferedReader(Charsets.UTF_8)
            val header = parseCsvLine(reader.readLine()?.removePrefix("﻿") ?: return emptyMap())
            val routeCol = header.indexOf("route_id")
            val tripCol = header.indexOf("trip_id")
            val headsignCol = header.indexOf("trip_headsign")
            if (routeCol < 0 || tripCol < 0 || headsignCol < 0) return emptyMap()
            val map = HashMap<String, String>()
            reader.forEachLine { line ->
                // Cheap pre-filter: rail trip ids contain "-QR " (Queensland Rail); skip the bus/ferry bulk unparsed.
                if (!line.contains("-QR ") && railRouteIds.none { line.startsWith(it) }) return@forEachLine
                val cols = parseCsvLine(line)
                val trip = cols.getOrNull(tripCol) ?: return@forEachLine
                val route = cols.getOrNull(routeCol) ?: return@forEachLine
                if (route !in railRouteIds && !trip.contains("-QR ")) return@forEachLine
                val headsign = cols.getOrNull(headsignCol)?.let(::stationName)?.takeIf { it.isNotEmpty() }
                    ?: return@forEachLine
                map[trip] = headsign
            }
            return map
        }

        fun stationName(raw: String): String = raw.trim().removeSuffix(" station").removeSuffix(" Station")

        fun parseCsvLine(line: String): List<String> {
            val out = ArrayList<String>()
            val sb = StringBuilder()
            var quoted = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    c == ',' && !quoted -> { out += sb.toString(); sb.clear() }
                    else -> sb.append(c)
                }
                i++
            }
            out += sb.toString()
            return out
        }
    }
}
