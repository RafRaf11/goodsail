# Goodsail

Is it good to sail? Wind, gusts, waves, currents, tides, buoys and official warnings for Southern California
(Point Conception to the Mexican border), with a rating for a keelboat, a route check,
NOAA's shipping lanes and restricted areas, guidance along the planned route and a red line where the boat has been. Works offline with the last 3-day forecast.

<p align="center">
  <img src="docs/screenshots/map.png" width="200" alt="Wind on the map on a phone, with a rating for each harbour">
  <img src="docs/screenshots/forecast.png" width="200" alt="The forecast for one place: wind, gusts, waves, visibility, current, tide and depth">
  <img src="docs/screenshots/route.png" width="200" alt="A checked route from Marina del Rey to Avalon, with its rating hour by hour">
  <img src="docs/screenshots/navigation.png" width="200" alt="Guidance along the route, with the red line where the boat has been">
</p>

<p align="center">
  <img src="docs/screenshots/tablet-route.png" width="540" alt="The same route on a tablet held sideways, with lanes and restricted areas on the way">
  <img src="docs/screenshots/tall-chart.png" width="250" alt="NOAA’s nautical chart with wind arrows on a tablet held upright">
</p>

<p align="center"><sub>Phone and tablet, with a made-up trip. Charts: NOAA. Map © OpenStreetMap contributors.</sub></p>

Live: https://sail.rmanhart.org. All data comes free from NOAA.

**For planning and as a help under way, not a replacement for the nautical chart.** Forecasts can be wrong, charts
and rules change, and the route check knows only what is in its data. The skipper decides. No warranty.

## What's inside

- `server/`: data fetcher (`ingest.py`), web server (`server.py`) and the website (`static/`)
- `android/`: the Android app, plain views without a map library
- `tools/`: scripts that build the map, chart and area files once
- `tests/`: `node --test tests/core.test.mjs`

## Run your own server

    mkdir data          # must be writable for user id 1000
    docker compose up -d --build

It listens on port 8111 and fetches the first forecast by itself; `data/` holds nothing but data that can be fetched
again. `deploy/deploy.sh HOST` copies it to another machine over ssh and starts it there. The app asks
`https://sail.rmanhart.org`; for your own server change `server` in `Store.kt` and build it.

## Build the app

    cd android
    ./gradlew testDebugUnitTest assembleRelease

Needs JDK 17 and the Android SDK. Ready-made APKs are under Releases.

## Privacy

No account, no tracking. Position, compass, red line, home spot and limits stay on the device. The server keeps no access log.
The pictures of the nautical chart come straight from NOAA and the satellite pictures from Esri, so these two see which section is viewed.

## Data and licences

The code is under the [GPL-3.0](LICENSE). The data has its own terms:

| What | From |
|---|---|
| Wind, waves, currents, tides, buoys, warnings | NOAA (National Weather Service, NDBC, CO-OPS, WCOFS), public domain |
| Nautical chart, buoys, lights, rocks, soundings, areas | NOAA ENC, public domain, **not for navigation**; area rules from 33 CFR |
| Depths | NOAA NCEI |
| Coastline, roads, lakes, place names | © OpenStreetMap contributors, [ODbL](https://opendatacommons.org/licenses/odbl/); the files built from it (`map.json`, `roads.bin`, `names.json`, `land.bin`) too |
| Land outside the forecast area | Natural Earth, public domain |
| Satellite pictures | Esri, Maxar, Earthstar Geographics; loaded live, not part of this repo, Esri's terms apply |
| Map drawing on the website | MapLibre GL JS, BSD ([licence](server/static/vendor/maplibre-LICENSE.txt)) |
