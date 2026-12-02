package com.arkaedan.nexttrain.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arkaedan.nexttrain.data.Departure
import com.arkaedan.nexttrain.data.Departures
import com.arkaedan.nexttrain.data.LocationProvider
import com.arkaedan.nexttrain.data.Station

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, listState: LazyListState) {
    val feed by vm.feed.collectAsStateWithLifecycle()
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val headsigns by vm.headsigns.collectAsStateWithLifecycle()
    val now = rememberNowSeconds()
    val focus = LocalFocusManager.current

    val hasPermission = vm.hasLocationPermission()
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted -> if (granted.values.any { it }) vm.locate() }

    BackHandler(enabled = query.isNotEmpty()) { vm.query.value = "" }

    LifecycleResumeEffect(hasPermission) {
        if (hasPermission) vm.locateIfStale()
        onPauseOrDispose { }
    }

    val departuresFor = remember(feed.feed, now, headsigns) {
        { station: Station ->
            feed.feed?.let { Departures.forStation(station, it, vm.rail, now, headsigns) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Next Train") },
                actions = {
                    IconButton(onClick = vm::refresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { vm.query.value = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Search stations") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { vm.query.value = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Search,
                    ),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                )
            }

            if (query.isNotBlank()) {
                val results = vm.rail.search(query)
                if (results.isEmpty()) {
                    item { Hint("No stations match \"$query\"") }
                }
                items(results, key = { "search_${it.id}" }) { station ->
                    StationListRow(
                        station,
                        isFavourite = station.id in favourites,
                        onClick = { focus.clearFocus(); vm.openStation(station.id) },
                        onToggleFavourite = { vm.toggleFavourite(station.id) },
                    )
                }
                return@LazyColumn
            }

            item(key = "nearest_header") { SectionHeader("Nearest") }
            when {
                !hasPermission -> item(key = "nearest_permission") {
                    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                "See departures from the station closest to you.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.size(12.dp))
                            Button(onClick = { permissionLauncher.launch(LocationProvider.PERMISSIONS) }) {
                                Icon(Icons.Filled.LocationOn, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Use my location")
                            }
                        }
                    }
                }
                location is LocationState.Found -> items(
                    (location as LocationState.Found).nearest,
                    key = { "nearest_${it.station.id}" },
                ) { near ->
                    StationCard(
                        station = near.station,
                        distance = Format.distance(near.metres),
                        departures = departuresFor(near.station),
                        loading = feed.loading,
                        now = now,
                        isFavourite = near.station.id in favourites,
                        onClick = { vm.openStation(near.station.id) },
                        onToggleFavourite = { vm.toggleFavourite(near.station.id) },
                    )
                }
                location is LocationState.Unavailable -> item(key = "nearest_unavailable") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Couldn't get your location. Is location turned on?",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = vm::locate) { Text("Retry") }
                    }
                }
                else -> item(key = "nearest_locating") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Finding the nearest station…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            item(key = "fav_header") { SectionHeader("Favourites") }
            val favStations = favourites.mapNotNull(vm.rail::station)
            if (favStations.isEmpty()) {
                item(key = "fav_empty") { Hint("Tap the heart on a station to keep it here.") }
            }
            items(favStations, key = { "fav_${it.id}" }) { station ->
                StationCard(
                    station = station,
                    distance = null,
                    departures = departuresFor(station),
                    loading = feed.loading,
                    now = now,
                    isFavourite = true,
                    onClick = { vm.openStation(station.id) },
                    onToggleFavourite = { vm.toggleFavourite(station.id) },
                )
            }

            item(key = "feed_status") { FeedStatusLine(feed) }

            item(key = "all_header") { SectionHeader("All stations") }
            items(vm.rail.stations, key = { "all_${it.id}" }) { station ->
                StationListRow(
                    station,
                    isFavourite = station.id in favourites,
                    onClick = { vm.openStation(station.id) },
                    onToggleFavourite = { vm.toggleFavourite(station.id) },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun StationCard(
    station: Station,
    distance: String?,
    departures: List<Departure>?,
    loading: Boolean,
    now: Long,
    isFavourite: Boolean,
    onClick: () -> Unit,
    onToggleFavourite: () -> Unit,
) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(station.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (distance != null) {
                        Text(
                            "$distance away",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FavouriteButton(isFavourite, onToggleFavourite)
            }
            Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val next = departures?.take(3)
                when {
                    next == null && loading -> Hint2("Loading departures…")
                    next == null -> Hint2("Departures unavailable")
                    next.isEmpty() -> Hint2("No departures in the next hour")
                    else -> next.forEach { CompactDepartureRow(it, now) }
                }
            }
        }
    }
}

@Composable
private fun Hint2(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

@Composable
private fun StationListRow(
    station: Station,
    isFavourite: Boolean,
    onClick: () -> Unit,
    onToggleFavourite: () -> Unit,
) {
    Column {
        ListItem(
            headlineContent = { Text(station.name) },
            supportingContent = {
                val platforms = station.platforms.values.filter { it.isNotEmpty() }
                    .sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
                if (platforms.isNotEmpty()) {
                    Text(
                        if (platforms.size == 1) "Platform ${platforms[0]}" else "Platforms ${platforms.joinToString(", ")}",
                    )
                }
            },
            trailingContent = { FavouriteButton(isFavourite, onToggleFavourite) },
            modifier = Modifier.clickable(onClick = onClick),
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
    }
}
