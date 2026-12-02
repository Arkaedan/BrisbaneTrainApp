package com.arkaedan.nexttrain.data

import java.io.DataInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** Byte-range access to a file, so a single zip entry can be read without downloading the whole archive. */
interface RangeSource {
    /** The last [count] bytes of the file and the file's total length. */
    fun tail(count: Int): Pair<ByteArray, Long>

    fun open(start: Long, endInclusive: Long): InputStream
}

/**
 * Reads one entry out of a zip archive via [RangeSource]. Translink's GTFS zip is ~47 MB, but
 * trips.txt inside it is ~1.2 MB compressed. Supports stored and deflated entries (not zip64).
 */
object RemoteZip {
    private const val EOCD_SIG = 0x06054b50
    private const val CEN_SIG = 0x02014b50
    private const val LOC_SIG = 0x04034b50
    private const val TAIL_BYTES = 65_536 + 22

    fun openEntry(source: RangeSource, name: String): InputStream {
        val (tail, total) = source.tail(TAIL_BYTES)
        val tailStart = total - tail.size
        val t = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        val eocd = (tail.size - 22 downTo 0).firstOrNull { t.getInt(it) == EOCD_SIG }
            ?: throw IOException("Not a zip file")
        val cdSize = t.getInt(eocd + 12).toUInt().toLong()
        val cdOffset = t.getInt(eocd + 16).toUInt().toLong()

        val cd: ByteBuffer = if (cdOffset >= tailStart) {
            ByteBuffer.wrap(tail, (cdOffset - tailStart).toInt(), cdSize.toInt()).slice()
        } else {
            ByteBuffer.wrap(source.open(cdOffset, cdOffset + cdSize - 1).use { it.readBytes() })
        }.order(ByteOrder.LITTLE_ENDIAN)

        var p = 0
        while (p + 46 <= cd.limit() && cd.getInt(p) == CEN_SIG) {
            val method = cd.getShort(p + 10).toInt() and 0xFFFF
            val compressedSize = cd.getInt(p + 20).toUInt().toLong()
            val nameLen = cd.getShort(p + 28).toInt() and 0xFFFF
            val extraLen = cd.getShort(p + 30).toInt() and 0xFFFF
            val commentLen = cd.getShort(p + 32).toInt() and 0xFFFF
            val localOffset = cd.getInt(p + 42).toUInt().toLong()
            val entryName = ByteArray(nameLen).also { cd.get(p + 46, it) }.toString(Charsets.UTF_8)
            if (entryName == name) return openLocal(source, total, method, compressedSize, localOffset)
            p += 46 + nameLen + extraLen + commentLen
        }
        throw IOException("$name not found in zip")
    }

    private fun ByteBuffer.get(index: Int, dst: ByteArray) {
        for (i in dst.indices) dst[i] = get(index + i)
    }

    private fun openLocal(source: RangeSource, total: Long, method: Int, compressedSize: Long, offset: Long): InputStream {
        // The local header's name/extra lengths are only known once read; allow for their maximum.
        val end = minOf(total - 1, offset + 30 + 0xFFFF * 2 + compressedSize)
        val raw = source.open(offset, end)
        try {
            val din = DataInputStream(raw)
            val header = ByteArray(30).also(din::readFully)
            val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            if (h.getInt(0) != LOC_SIG) throw IOException("Bad local header")
            val skip = (h.getShort(26).toInt() and 0xFFFF) + (h.getShort(28).toInt() and 0xFFFF)
            din.skipFully(skip)
            val body = Bounded(raw, compressedSize)
            return when (method) {
                0 -> body
                8 -> {
                    val inflater = Inflater(true)
                    object : InflaterInputStream(body, inflater, 64 * 1024) {
                        override fun close() {
                            try { super.close() } finally { inflater.end() }
                        }
                    }
                }
                else -> throw IOException("Unsupported zip compression method $method")
            }
        } catch (e: Exception) {
            raw.close()
            throw e
        }
    }

    private fun DataInputStream.skipFully(n: Int) {
        var left = n
        while (left > 0) {
            val skipped = skipBytes(left)
            if (skipped <= 0) throw IOException("Unexpected end of zip data")
            left -= skipped
        }
    }

    /** Limits reads to [limit] bytes; closing closes the underlying stream. */
    private class Bounded(input: InputStream, private var limit: Long) : FilterInputStream(input) {
        override fun read(): Int {
            if (limit <= 0) return -1
            val b = super.read()
            if (b >= 0) limit--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (limit <= 0) return -1
            val n = super.read(b, off, minOf(len.toLong(), limit).toInt())
            if (n > 0) limit -= n
            return n
        }

        override fun available(): Int = minOf(super.available().toLong(), limit).toInt()
    }
}

/**
 * HTTP range requests. After [tail], later reads send If-Match with the file's ETag so a
 * file replaced mid-download fails instead of mixing two versions.
 */
class HttpRangeSource(private val url: String) : RangeSource {
    private var etag: String? = null

    /** Identifies the file's current version (ETag, else Last-Modified), known after [tail]. */
    var version: String? = null
        private set

    override fun tail(count: Int): Pair<ByteArray, Long> {
        val conn = connect("bytes=-$count", ifMatch = null)
        try {
            etag = conn.getHeaderField("ETag")
            version = etag ?: conn.getHeaderField("Last-Modified")
            val total = conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: throw IOException("Server did not return a byte range")
            return conn.inputStream.use { it.readBytes() } to total
        } finally {
            conn.disconnect()
        }
    }

    override fun open(start: Long, endInclusive: Long): InputStream {
        val conn = connect("bytes=$start-$endInclusive", ifMatch = etag)
        return object : FilterInputStream(conn.inputStream) {
            override fun close() {
                try { super.close() } finally { conn.disconnect() }
            }
        }
    }

    private fun connect(range: String, ifMatch: String?): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("Range", range)
        // Android otherwise asks for gzip and transparently un-gzips, which breaks byte ranges.
        conn.setRequestProperty("Accept-Encoding", "identity")
        conn.setRequestProperty("User-Agent", "NextTrain-Android")
        if (ifMatch != null) conn.setRequestProperty("If-Match", ifMatch)
        val code = conn.responseCode
        if (code != HttpURLConnection.HTTP_PARTIAL) {
            conn.disconnect()
            throw IOException("Expected partial content, got HTTP $code")
        }
        return conn
    }
}
