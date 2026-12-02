#!/usr/bin/env python3
"""Generate the bundled station/route data for the app from TransLink's SEQ GTFS feed.

Live departures come from the GTFS-realtime rail feed, which identifies stops by
platform-level stop_id. This script builds the lookup the app needs to turn
those ids into stations and platforms, plus route colours.

Usage:
    python tools/generate_station_data.py            # downloads the feed
    python tools/generate_station_data.py SEQ_GTFS.zip

Writes app/src/main/assets/rail_data.json. Re-run when TransLink adds stations
or platforms (the feed is refreshed every few weeks; stations rarely change).
Stdlib only.
"""
import csv
import io
import json
import os
import sys
import urllib.request
import zipfile

GTFS_URL = "https://gtfsrt.api.translink.com.au/GTFS/SEQ_GTFS.zip"
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "rail_data.json")
RAIL_ROUTE_TYPE = "2"


def rows(zf, name):
    with zf.open(name) as f:
        yield from csv.DictReader(io.TextIOWrapper(f, encoding="utf-8-sig"))


def station_name(raw):
    name = raw.strip()
    for suffix in (" station", " Station"):
        if name.endswith(suffix):
            name = name[: -len(suffix)]
    return name


def main():
    if len(sys.argv) > 1:
        zf = zipfile.ZipFile(sys.argv[1])
    else:
        print("Downloading", GTFS_URL, file=sys.stderr)
        with urllib.request.urlopen(GTFS_URL) as resp:
            zf = zipfile.ZipFile(io.BytesIO(resp.read()))

    routes = {}
    for r in rows(zf, "routes.txt"):
        if r["route_type"] == RAIL_ROUTE_TYPE:
            routes[r["route_id"]] = {
                "name": r["route_long_name"],
                "color": r["route_color"] or "888888",
                "textColor": r["route_text_color"] or "FFFFFF",
            }

    rail_trips = {t["trip_id"] for t in rows(zf, "trips.txt") if t["route_id"] in routes}

    rail_stop_ids = set()
    for st in rows(zf, "stop_times.txt"):
        if st["trip_id"] in rail_trips:
            rail_stop_ids.add(st["stop_id"])

    stops = {s["stop_id"]: s for s in rows(zf, "stops.txt")}

    stations = {}
    for stop_id in sorted(rail_stop_ids):
        s = stops.get(stop_id)
        if s is None:
            continue
        parent_id = s["parent_station"] or stop_id
        parent = stops.get(parent_id, s)
        st = stations.setdefault(parent_id, {
            "id": parent_id,
            "name": station_name(parent["stop_name"]),
            "lat": round(float(parent["stop_lat"]), 6),
            "lon": round(float(parent["stop_lon"]), 6),
            "platforms": {},
        })
        st["platforms"][stop_id] = s.get("platform_code") or ""

    # Also include platforms of those stations that no current timetable uses
    # (e.g. closed for trackwork), since realtime trips can be moved onto them.
    for s in stops.values():
        parent_id = s["parent_station"]
        if (parent_id in stations and s["location_type"] in ("", "0")
                and "platform" in s["stop_name"].lower()):
            stations[parent_id]["platforms"].setdefault(s["stop_id"], s.get("platform_code") or "")

    data = {
        "source": "Translink SEQ GTFS (CC BY 4.0)",
        "routes": routes,
        "stations": sorted(stations.values(), key=lambda x: x["name"]),
    }
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Wrote {len(stations)} stations, {len(routes)} routes to {os.path.normpath(OUT)}", file=sys.stderr)


if __name__ == "__main__":
    main()
