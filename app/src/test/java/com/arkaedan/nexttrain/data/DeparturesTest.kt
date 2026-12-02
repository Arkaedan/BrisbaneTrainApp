package com.arkaedan.nexttrain.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Runs against a real rail feed captured from Translink on 2 Dec 2026 (~7:38pm). */
class DeparturesTest {
    private val feed = GtfsRealtime.parse(
        javaClass.classLoader!!.getResourceAsStream("rail_trip_updates.pb").use { it.readBytes() },
    )
    private val rail = RailData.parse(File("src/main/assets/rail_data.json").readText())

    @Test
    fun decodesFeed() {
        assertEquals(1796204310L, feed.timestamp)
        assertEquals(112, feed.trips.size)
        val trip = feed.trips.first { it.tripId == "40304883-QR 26_27-45116-TEE9" }
        assertEquals("BNFG-5", trip.routeId)
        assertEquals(GtfsRealtime.TripRelationship.SCHEDULED, trip.relationship)
        val first = trip.stops.first()
        assertEquals(1, first.stopSequence)
        assertEquals("600240", first.stopId)
        assertEquals(1796206680L, first.departureTime)
        assertEquals(0, first.departureDelay)
    }

    @Test
    fun decodesNegativeDelaysAndSkippedStops() {
        val stops = feed.trips.flatMap { it.stops }
        assertTrue(stops.any { (it.delay ?: 0) < 0 })
        assertTrue(stops.any { it.skipped })
    }

    @Test
    fun nearlyAllFeedStopsMapToStations() {
        val ids = feed.trips.flatMap { it.stops }.mapNotNull { it.stopId }
        val unknown = ids.filter { rail.stationForStop(it) == null }
        assertTrue("unknown: ${unknown.distinct()}", unknown.size <= ids.size / 100)
    }

    @Test
    fun centralDepartures() {
        val central = rail.stations.first { it.name == "Central" }
        val departures = Departures.forStation(central, feed, rail, feed.timestamp)
        assertTrue(departures.size > 10)
        assertEquals(departures.sortedBy { it.time }, departures)
        departures.forEach { d ->
            assertTrue(d.time >= feed.timestamp - 30)
            assertTrue(d.platform in central.platforms.values)
            assertTrue(d.nextStops.isNotEmpty())
            assertTrue(d.destination != "Central")
            assertNotNull(d.route)
        }
        assertEquals(departures.size, departures.map { it.key }.distinct().size)
    }

    @Test
    fun terminatingTrainsAreNotDepartures() {
        // Ferny Grove is a terminus: only trains heading back towards the city depart from it.
        val fernyGrove = rail.stations.first { it.name == "Ferny Grove" }
        val departures = Departures.forStation(fernyGrove, feed, rail, feed.timestamp)
        assertTrue(departures.none { it.destination == "Ferny Grove" })
    }

    @Test
    fun searchPrefersPrefixMatches() {
        val results = rail.search("central")
        assertEquals("Central", results.first().name)
        assertTrue(results.any { it.name == "Springfield Central" })
    }

    @Test
    fun nearestStation() {
        // King George Square, CBD.
        val nearest = rail.nearest(-27.4685, 153.0237, 2).map { it.station.name }
        assertTrue(nearest.toString(), "Central" in nearest || "Roma Street" in nearest)
    }
}
