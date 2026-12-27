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

All data comes free from NOAA. The forecast is prepared by a small server that you run yourself; the app and the website both use it.

**For planning and as a help under way, not a replacement for the nautical chart.** Forecasts can be wrong, charts
and rules change, and the route check knows only what is in its data. The skipper decides. No warranty.

## What's inside

- `server/`: data fetcher (`ingest.py`), web server (`server.py`) and the website (`static/`)
- `android/`: the Android app, plain views without a map library
- `tools/`: scripts that build the map, chart and area files once
- `tests/`: `node --test tests/core.test.mjs`

## Run your own server

You need a computer that stays on, with [Docker](https://docs.docker.com/engine/install/): a home server, a Raspberry Pi or a
small rented one. No account and no key.

    git clone https://github.com/RafRaf11/goodsail
    cd goodsail
    mkdir data                      # must be writable for user id 1000: sudo chown 1000 data
    docker compose up -d --build

It fetches the first forecast by itself, which takes a few minutes, and then keeps it fresh. `http://ADDRESS:8111/api/health`
shows how old each file is in minutes. `data/` holds nothing but data that can be fetched again.

**Website:** open `http://ADDRESS:8111`. Browsers only allow the position, the compass and offline use over HTTPS, so put a
reverse proxy with a certificate in front (Caddy, Nginx Proxy Manager, a Cloudflare tunnel, ...) if you want those.

**App:** install the APK from the [releases](https://github.com/RafRaf11/goodsail/releases) and enter the address of your server at
the first start, or later in the settings under Server. `192.168.1.20:8111` works at home, `https://sail.example.org` everywhere.
Without a server the maps still work, but there is no forecast.

**Nautical chart for offline use on the website** (optional, slow, about 6 MB; the app already contains it):

    docker compose run --rm -v ./tools:/tools:ro ingest python /tools/fetch_chart.py /data/chart 12

**Good to know:** there is no login, so everyone who can reach the server can read the forecast. It covers Southern California only.
`deploy/deploy.sh HOST` copies everything to another machine over ssh and starts it there.

## Build the app

    cd android
    ./gradlew testDebugUnitTest assembleRelease

Needs JDK 17 and the Android SDK. Ready-made APKs are under Releases.

## Privacy

No account, no tracking. Position, compass, red line, home spot and limits stay on the device. The server keeps no access log.
The pictures of the nautical chart come straight from NOAA and the satellite pictures from USGS, so these two see which section is viewed.

## Data and licences

The code is under the [GPL-3.0](LICENSE). The data has its own terms:

| What | From |
|---|---|
| Wind, waves, currents, tides, buoys, warnings | NOAA (National Weather Service, NDBC, CO-OPS, WCOFS), public domain |
| Nautical chart, buoys, lights, rocks, soundings, areas | NOAA ENC, public domain, **not for navigation**; area rules from 33 CFR |
| Depths | NOAA NCEI |
| Coastline, roads, lakes, place names | © OpenStreetMap contributors, [ODbL](https://opendatacommons.org/licenses/odbl/); the files built from it (`map.json`, `roads.bin`, `names.json`, `land.bin`) too |
| Land outside the forecast area | Natural Earth, public domain |
| Satellite and aerial pictures | USGS, The National Map, and USDA; public domain, loaded live. They cover the USA; elsewhere the simple map shows |
| Map drawing on the website | MapLibre GL JS, BSD ([licence](server/static/vendor/maplibre-LICENSE.txt)) |
