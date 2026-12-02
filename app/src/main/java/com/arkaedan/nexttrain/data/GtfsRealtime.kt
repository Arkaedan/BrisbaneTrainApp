package com.arkaedan.nexttrain.data

/**
 * Minimal decoder for the parts of a GTFS-realtime FeedMessage that departures need
 * (trip updates only). Field numbers follow gtfs-realtime.proto; unknown fields
 * and extensions are skipped, so the decoder tolerates feed additions.
 */
object GtfsRealtime {

    data class Feed(val timestamp: Long, val trips: List<TripUpdate>)

    data class TripUpdate(
        val tripId: String,
        val routeId: String?,
        val relationship: TripRelationship,
        val stops: List<StopTimeUpdate>,
    )

    data class StopTimeUpdate(
        val stopSequence: Int?,
        val stopId: String?,
        val arrivalTime: Long?,
        val arrivalDelay: Int?,
        val departureTime: Long?,
        val departureDelay: Int?,
        val skipped: Boolean,
    ) {
        /** Best-known time the train leaves (or reaches) this stop, epoch seconds. */
        val time: Long? get() = departureTime ?: arrivalTime
        val delay: Int? get() = departureDelay ?: arrivalDelay
    }

    enum class TripRelationship {
        SCHEDULED, ADDED, UNSCHEDULED, CANCELED, REPLACEMENT, DUPLICATED, DELETED, NEW, OTHER;

        companion object {
            fun of(value: Int) = when (value) {
                0 -> SCHEDULED
                1 -> ADDED
                2 -> UNSCHEDULED
                3 -> CANCELED
                5 -> REPLACEMENT
                6 -> DUPLICATED
                7 -> DELETED
                8 -> NEW
                else -> OTHER
            }
        }
    }

    fun parse(bytes: ByteArray): Feed {
        val r = ProtoReader(bytes, 0, bytes.size)
        var timestamp = 0L
        val trips = ArrayList<TripUpdate>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when {
                tag.field == 1 && tag.wire == WIRE_LEN -> timestamp = parseHeader(r.sub())
                tag.field == 2 && tag.wire == WIRE_LEN -> parseEntity(r.sub())?.let(trips::add)
                else -> r.skip(tag.wire)
            }
        }
        return Feed(timestamp, trips)
    }

    private fun parseHeader(r: ProtoReader): Long {
        var ts = 0L
        while (r.hasMore()) {
            val tag = r.readTag()
            if (tag.field == 3 && tag.wire == WIRE_VARINT) ts = r.readVarint() else r.skip(tag.wire)
        }
        return ts
    }

    private fun parseEntity(r: ProtoReader): TripUpdate? {
        var update: TripUpdate? = null
        var deleted = false
        while (r.hasMore()) {
            val tag = r.readTag()
            when {
                tag.field == 2 && tag.wire == WIRE_VARINT -> deleted = r.readVarint() != 0L
                tag.field == 3 && tag.wire == WIRE_LEN -> update = parseTripUpdate(r.sub())
                else -> r.skip(tag.wire)
            }
        }
        return if (deleted) null else update
    }

    private fun parseTripUpdate(r: ProtoReader): TripUpdate? {
        var tripId: String? = null
        var routeId: String? = null
        var relationship = TripRelationship.SCHEDULED
        val stops = ArrayList<StopTimeUpdate>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when {
                tag.field == 1 && tag.wire == WIRE_LEN -> {
                    val t = r.sub()
                    while (t.hasMore()) {
                        val tt = t.readTag()
                        when {
                            tt.field == 1 && tt.wire == WIRE_LEN -> tripId = t.readString()
                            tt.field == 4 && tt.wire == WIRE_VARINT ->
                                relationship = TripRelationship.of(t.readVarint().toInt())
                            tt.field == 5 && tt.wire == WIRE_LEN -> routeId = t.readString()
                            else -> t.skip(tt.wire)
                        }
                    }
                }
                tag.field == 2 && tag.wire == WIRE_LEN -> stops += parseStopTimeUpdate(r.sub())
                else -> r.skip(tag.wire)
            }
        }
        return tripId?.let { TripUpdate(it, routeId, relationship, stops) }
    }

    private fun parseStopTimeUpdate(r: ProtoReader): StopTimeUpdate {
        var seq: Int? = null
        var stopId: String? = null
        var arrival = Event()
        var departure = Event()
        var skipped = false
        while (r.hasMore()) {
            val tag = r.readTag()
            when {
                tag.field == 1 && tag.wire == WIRE_VARINT -> seq = r.readVarint().toInt()
                tag.field == 2 && tag.wire == WIRE_LEN -> arrival = parseEvent(r.sub())
                tag.field == 3 && tag.wire == WIRE_LEN -> departure = parseEvent(r.sub())
                tag.field == 4 && tag.wire == WIRE_LEN -> stopId = r.readString()
                // StopTimeUpdate.ScheduleRelationship: 1 = SKIPPED
                tag.field == 5 && tag.wire == WIRE_VARINT -> skipped = r.readVarint() == 1L
                else -> r.skip(tag.wire)
            }
        }
        return StopTimeUpdate(seq, stopId, arrival.time, arrival.delay, departure.time, departure.delay, skipped)
    }

    private class Event(val time: Long? = null, val delay: Int? = null)

    private fun parseEvent(r: ProtoReader): Event {
        var time: Long? = null
        var delay: Int? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when {
                // int32 delay: negative values are sign-extended 64-bit varints; toInt() recovers them.
                tag.field == 1 && tag.wire == WIRE_VARINT -> delay = r.readVarint().toInt()
                tag.field == 2 && tag.wire == WIRE_VARINT -> time = r.readVarint()
                else -> r.skip(tag.wire)
            }
        }
        return Event(time, delay)
    }

    private const val WIRE_VARINT = 0
    private const val WIRE_I64 = 1
    private const val WIRE_LEN = 2
    private const val WIRE_I32 = 5

    private class Tag(raw: Int) {
        val field = raw ushr 3
        val wire = raw and 7
    }

    private class ProtoReader(private val buf: ByteArray, private var pos: Int, private val end: Int) {
        fun hasMore() = pos < end

        fun readTag() = Tag(readVarint().toInt())

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (shift < 64) {
                check(pos < end) { "Truncated varint" }
                val b = buf[pos++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
            error("Malformed varint")
        }

        private fun readLength(): Int {
            val len = readVarint()
            check(len >= 0 && pos + len <= end) { "Length out of bounds" }
            return len.toInt()
        }

        fun sub(): ProtoReader {
            val len = readLength()
            return ProtoReader(buf, pos, pos + len).also { pos += len }
        }

        fun readString(): String {
            val len = readLength()
            return String(buf, pos, len, Charsets.UTF_8).also { pos += len }
        }

        fun skip(wire: Int) {
            when (wire) {
                WIRE_VARINT -> readVarint()
                WIRE_I64 -> pos += 8
                WIRE_LEN -> {
                    // Read the length first: `pos += readLength()` would use pos from before the length varint.
                    val len = readLength()
                    pos += len
                }
                WIRE_I32 -> pos += 4
                else -> error("Unsupported wire type $wire")
            }
            check(pos <= end) { "Field out of bounds" }
        }
    }
}
