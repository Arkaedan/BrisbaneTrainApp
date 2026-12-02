package com.arkaedan.nexttrain.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Favourite station ids, in the order they were added. */
class Favourites(context: Context) {
    private val prefs = context.getSharedPreferences("favourites", Context.MODE_PRIVATE)
    private val _ids = MutableStateFlow(load())
    val ids: StateFlow<List<String>> = _ids.asStateFlow()

    fun toggle(stationId: String) {
        val current = _ids.value
        val updated = if (stationId in current) current - stationId else current + stationId
        prefs.edit { putString(KEY, updated.joinToString(SEPARATOR)) }
        _ids.value = updated
    }

    private fun load(): List<String> =
        prefs.getString(KEY, null)?.split(SEPARATOR)?.filter { it.isNotEmpty() } ?: emptyList()

    private companion object {
        const val KEY = "station_ids"
        const val SEPARATOR = ","
    }
}
