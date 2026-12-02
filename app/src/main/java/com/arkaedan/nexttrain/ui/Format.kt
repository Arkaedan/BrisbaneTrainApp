package com.arkaedan.nexttrain.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Format {
    val BRISBANE: ZoneId = ZoneId.of("Australia/Brisbane")
    private val clock24 = DateTimeFormatter.ofPattern("H:mm", Locale.getDefault())
    private val clock12 = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    private val clockSeconds24 = DateTimeFormatter.ofPattern("H:mm:ss", Locale.getDefault())
    private val clockSeconds12 = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.getDefault())

    /** "Now", "4 min", "58 min", then clock time for anything an hour or more away. */
    fun countdown(epochSeconds: Long, nowEpochSeconds: Long, is24Hour: Boolean): String {
        val minutes = ((epochSeconds - nowEpochSeconds) / 60.0).let { if (it < 0) 0 else it.toInt() }
        return when {
            minutes < 1 -> "Now"
            minutes < 60 -> "$minutes min"
            else -> clock(epochSeconds, is24Hour)
        }
    }

    fun clock(epochSeconds: Long, is24Hour: Boolean): String =
        (if (is24Hour) clock24 else clock12).format(Instant.ofEpochSecond(epochSeconds).atZone(BRISBANE))
            .lowercase(Locale.getDefault())

    fun clockWithSeconds(epochMillis: Long, is24Hour: Boolean): String =
        (if (is24Hour) clockSeconds24 else clockSeconds12).format(Instant.ofEpochMilli(epochMillis).atZone(BRISBANE))
            .lowercase(Locale.getDefault())

    /** Null when the feed doesn't report a delay. */
    fun delay(delaySeconds: Int?): DelayText? {
        delaySeconds ?: return null
        val minutes = (abs(delaySeconds) / 60.0).roundToInt()
        return when {
            minutes == 0 -> DelayText("On time", late = false)
            delaySeconds > 0 -> DelayText("$minutes min late", late = true)
            else -> DelayText("$minutes min early", late = false)
        }
    }

    data class DelayText(val text: String, val late: Boolean)

    fun distance(metres: Double): String = when {
        metres < 1000 -> "${(metres / 10).roundToInt() * 10} m"
        else -> String.format(Locale.getDefault(), "%.1f km", metres / 1000)
    }
}
