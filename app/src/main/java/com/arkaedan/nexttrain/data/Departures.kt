package com.arkaedan.nexttrain.data

import com.arkaedan.nexttrain.data.GtfsRealtime.TripRelationship

data class Departure(
    /** Unique per trip visit, stable across refreshes. */
    val key: String,
    val route: Route?,
    /** Platform code from the live feed, so platform changes are reflected. Null if unknown. */
    val platform: String?,
    val destination: String,
    /** Epoch seconds. */
    val time: Long,
    /** Seconds behind (positive) or ahead of (negative) the timetable; null if not reported. */
    val delaySeconds: Int?,
    val status: Status,
    /** An extra service that isn't in the published timetable. */
    val isExtra: Boolean,
    /** Stations this train stops at after this one, in order. */
    val nextStops: List<String>,
    /** False when the feed hasn't listed the rest of the trip yet, so [nextStops] is partial. */
    val nextStopsComplete: Boolean,
) {
    enum class Status { NORMAL, NOT_STOPPING, CANCELLED }
}

object Departures {
    /** How long after its departure time a train still appears (it may still be at the platform). */
    private const val GRACE_SECONDS = 30

    /**
     * Translink lists stops of not-yet-started trips only up to an hour past the feed time. A trip
     * whose last listed stop is close to that cut-off may continue beyond it.
     */
    private const val FEED_HORIZON_MARGIN_SECONDS = 50 * 60

    /**
     * @param headsigns timetabled destination per trip id (see [TripHeadsigns]); used when the
     *   feed hasn't listed a trip's stops all the way to its terminus.
     */
    fun forStation(
        station: Station,
        feed: GtfsRealtime.Feed,
        rail: RailData,
        nowEpochSeconds: Long,
        headsigns: Map<String, String> = emptyMap(),
    ): List<Departure> {
        val result = ArrayList<Departure>()
        for (trip in feed.trips) {
            if (trip.relationship == TripRelationship.DELETED) continue
            val lastListed = trip.stops.lastOrNull { !it.skipped }?.time
            val complete = lastListed != null && lastListed < feed.timestamp + FEED_HORIZON_MARGIN_SECONDS
            val route = rail.route(trip.routeId)

            trip.stops.forEachIndexed { index, stu ->
                val stopId = stu.stopId ?: return@forEachIndexed
                val platform = station.platforms[stopId] ?: return@forEachIndexed
                val time = stu.time ?: return@forEachIndexed
                if (time < nowEpochSeconds - GRACE_SECONDS) return@forEachIndexed

                val nextStops = trip.stops.subList(index + 1, trip.stops.size)
                    .asSequence()
                    .filter { !it.skipped }
                    .mapNotNull { s -> s.stopId?.let { rail.stationForStop(it)?.name } }
                    .filter { it != station.name }
                    .toList()

                // A complete stop list wins: it reflects rerouted or shortened services.
                val destination = if (complete) {
                    nextStops.lastOrNull()
                } else {
                    headsigns[trip.tripId] ?: routeTerminus(route) ?: nextStops.lastOrNull()
                }
                // Terminates here: it's an arrival, not a departure.
                if (destination == null || destination == station.name) return@forEachIndexed

                val status = when {
                    trip.relationship == TripRelationship.CANCELED -> Departure.Status.CANCELLED
                    stu.skipped -> Departure.Status.NOT_STOPPING
                    else -> Departure.Status.NORMAL
                }
                result += Departure(
                    key = "${trip.tripId}#${stu.stopSequence ?: index}",
                    route = route,
                    platform = platform.ifEmpty { null },
                    destination = destination,
                    time = time,
                    delaySeconds = stu.delay,
                    status = status,
                    isExtra = trip.relationship in EXTRA,
                    nextStops = nextStops,
                    nextStopsComplete = complete,
                )
            }
        }
        result.sortBy { it.time }
        return result
    }

    /** "Beenleigh - Ferny Grove" -> "Ferny Grove": a fallback when the timetable isn't available. */
    private fun routeTerminus(route: Route?): String? =
        route?.name?.substringAfter(" - ", "")?.takeIf { it.isNotBlank() }

    private val EXTRA = setOf(TripRelationship.ADDED, TripRelationship.NEW, TripRelationship.UNSCHEDULED)
}
