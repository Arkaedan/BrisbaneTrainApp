package com.arkaedan.nexttrain.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TripHeadsignsTest {

    private val tripsCsv = """
        route_id,service_id,trip_id,trip_headsign,direction_id,block_id,shape_id
        R395-10,ATS_MGB 26-41783,35907071-ATS_MGB 26-41783,"Keperra station",1,,R3950220
        BNFG-5,QR 26_27-45116,40304883-QR 26_27-45116-TEE9,"Ferny Grove station",1,,BNFG1
        SHBR-5,QR 26_27-45116,40304509-QR 26_27-45116-D968,"Roma Street station",0,,SHBR1
        XX-5,QR 26_27-45116,4-QR 26_27-1-X,"Say ""hi"", there",0,,X
    """.trimIndent()

    private class BytesRangeSource(private val bytes: ByteArray) : RangeSource {
        var bytesServed = 0L
        override fun tail(count: Int): Pair<ByteArray, Long> {
            val n = minOf(count, bytes.size)
            bytesServed += n
            return bytes.copyOfRange(bytes.size - n, bytes.size) to bytes.size.toLong()
        }

        override fun open(start: Long, endInclusive: Long): InputStream {
            val end = minOf(endInclusive, bytes.size - 1L)
            bytesServed += end - start + 1
            return ByteArrayInputStream(bytes, start.toInt(), (end - start + 1).toInt())
        }
    }

    private fun zip(vararg entries: Pair<String, ByteArray>, stored: Set<String> = emptySet()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in entries) {
                val e = ZipEntry(name)
                if (name in stored) {
                    e.method = ZipEntry.STORED
                    e.size = data.size.toLong()
                    e.crc = java.util.zip.CRC32().apply { update(data) }.value
                }
                z.putNextEntry(e)
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun readsDeflatedAndStoredEntriesWithoutReadingTheRest() {
        val big = ByteArray(2_000_000).also { java.util.Random(1).nextBytes(it) } // incompressible filler
        val trips = tripsCsv.toByteArray()
        val bytes = zip("shapes.txt" to big, "trips.txt" to trips, "agency.txt" to "a,b\n".toByteArray(), stored = setOf("agency.txt"))
        val source = BytesRangeSource(bytes)
        val read = RemoteZip.openEntry(source, "trips.txt").use { it.readBytes() }
        assertEquals(tripsCsv, read.toString(Charsets.UTF_8))
        assertTrue("served ${source.bytesServed} of ${bytes.size}", source.bytesServed < bytes.size / 4)
        assertEquals("a,b\n", RemoteZip.openEntry(source, "agency.txt").use { it.readBytes() }.toString(Charsets.UTF_8))
    }

    @Test
    fun parsesRailTripsOnly() {
        val map = TripHeadsigns.parseTrips(ByteArrayInputStream(tripsCsv.toByteArray()), setOf("BNFG-5", "SHBR-5"))
        assertEquals(
            mapOf(
                "40304883-QR 26_27-45116-TEE9" to "Ferny Grove",
                "40304509-QR 26_27-45116-D968" to "Roma Street",
                "4-QR 26_27-1-X" to "Say \"hi\", there",
            ),
            map,
        )
    }

    @Test
    fun usesTimetabledDestinationWhenFeedStopsShort() {
        val feed = GtfsRealtime.parse(
            javaClass.classLoader!!.getResourceAsStream("rail_trip_updates.pb").use { it.readBytes() },
        )
        val rail = RailData.parse(File("src/main/assets/rail_data.json").readText())
        val beenleigh = rail.stations.first { it.name == "Beenleigh" }
        val tripId = "40304883-QR 26_27-45116-TEE9" // Beenleigh -> Ferny Grove, listed only part way

        val withTimetable = Departures.forStation(beenleigh, feed, rail, feed.timestamp, mapOf(tripId to "Somewhere"))
            .single { it.key.startsWith(tripId) }
        assertEquals("Somewhere", withTimetable.destination)
        assertFalse(withTimetable.nextStopsComplete)

        // Without the timetable, fall back to the route's terminus rather than the last listed stop.
        val withoutTimetable = Departures.forStation(beenleigh, feed, rail, feed.timestamp)
            .single { it.key.startsWith(tripId) }
        assertEquals("Ferny Grove", withoutTimetable.destination)
    }

    @Test
    fun completeFeedTripsIgnoreTimetable() {
        val feed = GtfsRealtime.parse(
            javaClass.classLoader!!.getResourceAsStream("rail_trip_updates.pb").use { it.readBytes() },
        )
        val rail = RailData.parse(File("src/main/assets/rail_data.json").readText())
        val central = rail.stations.first { it.name == "Central" }
        val everything = feed.trips.associate { it.tripId to "Wrong" }
        val departures = Departures.forStation(central, feed, rail, feed.timestamp, everything)
        val soon = departures.filter { it.nextStopsComplete }
        assertTrue(soon.isNotEmpty())
        soon.forEach { assertEquals(it.nextStops.last(), it.destination) }
    }
}
