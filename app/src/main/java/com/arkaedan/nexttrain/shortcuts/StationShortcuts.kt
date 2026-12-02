package com.arkaedan.nexttrain.shortcuts

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.arkaedan.nexttrain.MainActivity
import com.arkaedan.nexttrain.data.Station

/** Home-screen (pinned) shortcuts and launcher long-press shortcuts for stations. */
object StationShortcuts {
    const val EXTRA_STATION_ID = "com.arkaedan.nexttrain.STATION_ID"

    fun canPin(context: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /** Asks the launcher to add a shortcut to [station]; the launcher shows its own confirmation. */
    fun requestPin(context: Context, station: Station): Boolean =
        ShortcutManagerCompat.requestPinShortcut(context, build(context, station), null)

    /** Mirrors favourites into the app icon's long-press menu. */
    fun setFavourites(context: Context, stations: List<Station>) {
        val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtMost(4)
        ShortcutManagerCompat.setDynamicShortcuts(context, stations.take(max).map { build(context, it) })
    }

    private fun build(context: Context, station: Station): ShortcutInfoCompat {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(EXTRA_STATION_ID, station.id)
        return ShortcutInfoCompat.Builder(context, "station_${station.id}")
            .setShortLabel(station.name)
            .setLongLabel("${station.name} departures")
            .setIcon(IconCompat.createWithAdaptiveBitmap(iconBitmap(station.name)))
            .setIntent(intent)
            .build()
    }

    /** Adaptive icon: station initials on the app's blue, kept within the 66/108 safe zone. */
    private fun iconBitmap(name: String): Bitmap {
        val size = 432
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(0x0B, 0x4F, 0x8A))
        val label = initials(name)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = if (label.length > 1) size * 0.26f else size * 0.32f
        }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(label, size / 2f, y, paint)
        return bitmap
    }

    private fun initials(name: String): String {
        val words = name.split(' ', '-').filter { it.isNotBlank() }
        return when {
            words.size >= 2 -> "${words[0][0]}${words[1][0]}".uppercase()
            else -> name.take(2).replaceFirstChar { it.uppercase() }
        }
    }
}
