# BrisbaneTrainApp

Live Train Station Departures App: an Android app ("Next Train") for people who already know their way around Brisbane's train network and just want to know when the next train leaves, and from which platform.

## Features

- **Live departures** for every SEQ train station, refreshed every 30 seconds while the app is open (pull down or tap refresh to update sooner).
- **Platform first.** Each departure leads with a large platform badge. The platform comes from the live feed, so it reflects changes on the day.
- Destination, line colour, countdown, clock time, and delay status ("On time", "3 min late", "Cancelled", "Not stopping here"). Tap a departure to see the stations it stops at.
- **Platform filter** on a station's page to show just the platform you're standing on.
- **Nearest stations**: the two closest stations, with their next departures, on the home screen.
- **Search** all stations and mark **favourites**, which show their next departures on the home screen.
- **Home-screen shortcuts**: on a station, ⋮ → *Add to home screen* adds an icon that opens straight to that station. Favourites also appear when you long-press the app icon.

## Data

All data is from [Translink open data](https://translink.com.au/about-translink/open-data) (CC BY 4.0). No API key is needed.

| What | Source | When |
| --- | --- | --- |
| Live trips, times, delays, platforms | GTFS-realtime `SEQ/TripUpdates/Rail` (~110 KB) | Every 30 s while visible |
| Stations, platform stop ids, line colours | Bundled `app/src/main/assets/rail_data.json` | Built in |
| Timetabled destination of each trip | `trips.txt`, read straight out of the SEQ GTFS zip with HTTP range requests (~1.2 MB of the 47 MB zip) | Checked daily; re-downloaded only when the zip's ETag changes |

Translink's live feed lists a not-yet-started trip's stops only up to an hour ahead, so its last listed stop isn't always where the train ends up. That's why the app also caches the timetabled destination. It follows these rules:

- If the live feed lists the whole trip, its final stop is the destination. This covers rerouted and shortened services.
- Otherwise the destination comes from the timetable.
- If the timetable hasn't downloaded yet, the app uses the line's terminus as a fallback.

This also means departures are shown for about the next hour.

### Refreshing the bundled station list

Stations and platforms rarely change. When they do (for example, a new station opens), regenerate the list:

```
python tools/generate_station_data.py
```

## Building

Requires JDK 17+ and the Android SDK (compileSdk 37). The app supports Android 12 (API 31) and later.

```
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. `assembleRelease` produces a minified build signed with the debug key, so you can sideload it.

## Project layout

- `data/GtfsRealtime.kt`: a small dependency-free protobuf decoder for GTFS-realtime trip updates.
- `data/Departures.kt`: turns the feed into a station's departures (platform, destination, stops, status).
- `data/RemoteZip.kt`, `data/TripHeadsigns.kt`: fetch and cache timetabled destinations.
- `data/RailData.kt`: bundled stations and routes, search, and the nearest-station lookup.
- `shortcuts/StationShortcuts.kt`: pinned and long-press shortcuts.
- `ui/`: Jetpack Compose screens.

Unit tests run against a real rail feed captured on 2 December 2026 (`app/src/test/resources`).
