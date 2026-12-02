package com.arkaedan.nexttrain.ui

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arkaedan.nexttrain.data.Departures
import com.arkaedan.nexttrain.data.Station
import com.arkaedan.nexttrain.shortcuts.StationShortcuts

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationScreen(vm: AppViewModel, station: Station, onBack: () -> Unit) {
    val context = LocalContext.current
    val feed by vm.feed.collectAsStateWithLifecycle()
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    val headsigns by vm.headsigns.collectAsStateWithLifecycle()
    val now = rememberNowSeconds()

    var platformFilter by rememberSaveable(station.id) { mutableStateOf<String?>(null) }
    var expandedKey by rememberSaveable(station.id) { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    val departures = remember(feed.feed, now, station, headsigns) {
        feed.feed?.let { Departures.forStation(station, it, vm.rail, now, headsigns) }
    }
    val platforms = remember(departures, platformFilter) {
        (departures.orEmpty().mapNotNull { it.platform } + listOfNotNull(platformFilter))
            .distinct()
            .sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
    }
    val shown = departures?.filter { platformFilter == null || it.platform == platformFilter }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(station.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    FavouriteButton(station.id in favourites) { vm.toggleFavourite(station.id) }
                    IconButton(onClick = vm::refresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Add to home screen") },
                            leadingIcon = { Icon(Icons.Filled.Home, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                val requested = StationShortcuts.canPin(context) &&
                                    StationShortcuts.requestPin(context, station)
                                if (!requested) {
                                    Toast.makeText(
                                        context,
                                        "Your home screen app doesn't support shortcuts",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            },
                        )
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = feed.loading && feed.feed != null,
            onRefresh = vm::refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (platforms.size > 1) {
                    item(key = "filters") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = platformFilter == null,
                                onClick = { platformFilter = null },
                                label = { Text("All platforms") },
                            )
                            platforms.forEach { p ->
                                FilterChip(
                                    selected = platformFilter == p,
                                    onClick = { platformFilter = if (platformFilter == p) null else p },
                                    label = { Text("Platform $p") },
                                )
                            }
                        }
                    }
                }

                when {
                    shown == null -> item(key = "state") {
                        Message(if (feed.loading) "Loading departures…" else "Departures unavailable")
                    }
                    shown.isEmpty() -> item(key = "state") {
                        Message(
                            if (platformFilter != null) "No departures from platform $platformFilter in the next hour"
                            else "No departures in the next hour",
                        )
                    }
                    else -> items(shown, key = { it.key }) { departure ->
                        DepartureRow(
                            departure = departure,
                            now = now,
                            expanded = expandedKey == departure.key,
                            onClick = { expandedKey = if (expandedKey == departure.key) null else departure.key },
                        )
                        HorizontalDivider()
                    }
                }

                item(key = "status") { FeedStatusLine(feed) }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    )
}
