package com.arkaedan.nexttrain.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arkaedan.nexttrain.NextTrainApp
import com.arkaedan.nexttrain.data.GtfsRealtime
import com.arkaedan.nexttrain.data.Station
import com.arkaedan.nexttrain.data.StationDistance
import com.arkaedan.nexttrain.shortcuts.StationShortcuts
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class FeedState(
    val feed: GtfsRealtime.Feed? = null,
    /** Wall-clock millis of the last successful fetch. */
    val fetchedAt: Long? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

sealed interface LocationState {
    data object Idle : LocationState
    data object Locating : LocationState
    data class Found(val nearest: List<StationDistance>, val elapsedRealtime: Long) : LocationState
    data object Unavailable : LocationState
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NextTrainApp
    val rail = app.railData
    private val repository = app.feedRepository
    private val locationProvider = app.locationProvider

    val favourites: StateFlow<List<String>> = app.favourites.ids

    private val _selectedStation = MutableStateFlow<String?>(null)
    val selectedStation: StateFlow<String?> = _selectedStation.asStateFlow()

    val query = MutableStateFlow("")

    private val _location = MutableStateFlow<LocationState>(LocationState.Idle)
    val location: StateFlow<LocationState> = _location.asStateFlow()
    private var locateJob: Job? = null

    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private var lastFeed = FeedState()

    /**
     * Live feed, refreshed every [REFRESH_INTERVAL_MS] while the UI is visible (collection stops
     * shortly after the app goes to the background) and on demand via [refresh].
     */
    val feed: StateFlow<FeedState> = flow {
        while (true) {
            emit(lastFeed.copy(loading = true))
            lastFeed = try {
                val fetched = repository.fetch()
                checkTimetableCoverage(fetched)
                FeedState(feed = fetched, fetchedAt = System.currentTimeMillis())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastFeed.copy(loading = false, error = e.message ?: "Couldn't reach Translink")
            }
            emit(lastFeed)
            withTimeoutOrNull(REFRESH_INTERVAL_MS) { refreshRequests.receive() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), lastFeed)

    /** Timetabled destinations by trip id; see [com.arkaedan.nexttrain.data.TripHeadsigns]. */
    val headsigns: StateFlow<Map<String, String>> = app.tripHeadsigns.byTripId

    init {
        viewModelScope.launch {
            favourites.collect { ids ->
                StationShortcuts.setFavourites(app, ids.mapNotNull(rail::station))
            }
        }
        viewModelScope.launch { app.tripHeadsigns.refreshIfStale(TIMETABLE_MAX_AGE_MS) }
    }

    /** Many live trips missing from the cached timetable means Translink published a new one. */
    private fun checkTimetableCoverage(feed: GtfsRealtime.Feed) {
        val known = headsigns.value
        if (feed.trips.isEmpty()) return
        val unknown = feed.trips.count { it.tripId !in known }
        if (unknown * 4 > feed.trips.size) {
            viewModelScope.launch { app.tripHeadsigns.refreshIfStale(TIMETABLE_RECHECK_MS) }
        }
    }

    fun refresh() {
        refreshRequests.trySend(Unit)
    }

    fun openStation(id: String) {
        if (rail.station(id) != null) _selectedStation.value = id
    }

    fun closeStation() {
        _selectedStation.value = null
    }

    fun toggleFavourite(id: String) = app.favourites.toggle(id)

    fun hasLocationPermission() = locationProvider.hasPermission()

    /** Finds the nearest stations unless a recent fix is already showing. */
    fun locateIfStale() {
        val current = _location.value
        val fresh = current is LocationState.Found &&
            SystemClock.elapsedRealtime() - current.elapsedRealtime < LOCATION_MAX_AGE_MS
        if (!fresh) locate()
    }

    fun locate() {
        if (locateJob?.isActive == true) return
        locateJob = viewModelScope.launch {
            // Show a cached fix straight away, then refine with a fresh one.
            locationProvider.lastKnown()?.let { publish(it.latitude, it.longitude) }
            if (_location.value !is LocationState.Found) _location.value = LocationState.Locating
            val fix = locationProvider.current()
            when {
                fix != null -> publish(fix.latitude, fix.longitude)
                _location.value !is LocationState.Found -> _location.value = LocationState.Unavailable
            }
        }
    }

    private fun publish(lat: Double, lon: Double) {
        _location.value = LocationState.Found(rail.nearest(lat, lon, NEAREST_COUNT), SystemClock.elapsedRealtime())
    }

    fun station(id: String): Station? = rail.station(id)

    companion object {
        const val REFRESH_INTERVAL_MS = 30_000L
        const val LOCATION_MAX_AGE_MS = 2 * 60_000L
        const val NEAREST_COUNT = 2
        const val TIMETABLE_MAX_AGE_MS = 24 * 60 * 60_000L
        const val TIMETABLE_RECHECK_MS = 60 * 60_000L
    }
}
