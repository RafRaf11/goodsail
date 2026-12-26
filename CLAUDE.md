# Goodsail: notes for Claude

Read PLAN.md for what's done and what the owner chose.

- **Where:** `/opt/goodsail` on prod-docker, port 8111, `./deploy/deploy.sh`. Containers `web` (server.py) and `ingest` (ingest.py). `data/` stays on the server; everything in it can be fetched again.
- **Public** https://sail.rmanhart.org, no login: Cloudflare tunnel → NPM hand-written block in `/data/nginx/custom/http.conf` → 8111. Access log is off on purpose.
- **Only use nomads.ncep.noaa.gov, not NOAA's Amazon buckets:** the owner's Pi-hole blocks `s3-w.us-east-1.amazonaws.com`. Don't work around it. NOMADS cuts out the region itself (filter scripts) and wants < 120 requests a minute.
- **Models:** HRRR 0–48 h, then NBM (hourly to 36 h, 3-hourly after). Waves: NWPS from offices lox + sgx, gaps from GFS wave. Currents: WCOFS regular grid by OPeNDAP. HRRR wind is relative to its grid and is turned to true north; checked against NBM (within 3°). In light wind the buoys can differ by 20–30°, that's real.
- **forecast.bin:** uint32 header length, JSON header, then uint8 [field][hour][row][col], 255 = no data. `core.js` reads it. Change `v` when the format changes: devices keep old files.
- **Rating** is in `core.js` (`rate`), with tests. No wind or wave data must never give "good".
- **Warning zones** PZZ650, 655, 673, 676, 740, 745, 840 (San Diego is 740/745).
- **Offline:** `sw.js` keeps the page; `app.js` keeps the data in the cache "data"; the chart is a download into the cache "chart". server.py stamps sw.js with a hash of `static/`.
- After changing `static/map.json`, `depth.bin` or `vendor/maplibre-gl.js`, renew the `.gz` next to it: the server prefers it.
- **Chart tiles:** `tools/fetch_chart.py /data/chart 12` in the `goodsail` image, slow (NOAA). The tile service's zoom is 2 lower than usual.
- **Tools:** `check_buoys.py` compares forecast and buoys; `build_map.py` coast (Overpass) + zones; `build_depth.py` from NOAA's `DEM_global_mosaic` exportImage, 808x490, F32, box -121.02,32.3,-116.98,34.75.
- Browser tests run in `mcr.microsoft.com/playwright:v1.60.0-noble` on prod-docker (libraries are missing on the dev machine).
- Colours follow Nightline. Position, home spot and limits never leave the device. No addresses in the repo.
- **Android app** (`android/`, package de.rafael.goodsail): plain views, no map library, `Sea.kt` draws everything. `Core.kt` has the same rules as `core.js`, with the same test cases: change both together. Road and name levels are in `Sea.kt` and `app.js`: same there (MapLibre's zoom is about 0.8 lower for the same view).
- Its assets are copies: `map.json`, `roads.bin`, `names.json`, `depth.bin` from `server/static/`, and `chart.bin` (`tools/pack_chart.py`, from the server's chart tiles).
- **Shoreline, roads, cities:** `tools/build_map.py` and `tools/build_detail.py` (OpenStreetMap, need shapely: run in python:3.13-slim on prod-docker).
- **Alerts:** `AlertJob` about once an hour, only with a home spot. A warning counts as known by its kind and end, a good window by its day.
- **Build:** `cd android; JAVA_HOME=~/tools/jdk17 ANDROID_HOME=~/tools/android-sdk ./gradlew testDebugUnitTest assembleDebug`. Every version: GitHub release with the APK. Pictures of the screens: `-Pshots`, needs JDK 21 and the five api files in `src/shots/data`; draw twice, tiles are only asked for while drawing.
- **Layout on phones** (owner's wish: show more of the map): one bar with the colour key under it, round buttons at the right, a low panel. Keep new controls out of the map; app and website phone view look the same.
- **Map and forecast area differ** (owner's wish): the map goes from Canada to the south of Mexico, the forecast only covers the dashed box. Land around it comes from Natural Earth through `tools/build_wide.py`, run once after `build_map.py` and `build_detail.py`. Outside the box there is no rating and no home spot. NOAA's charts end at the Mexican border; the simple map shows underneath.
- **Land check:** `LandIndex` (Core.kt) and `landIndex` (core.js). Never test points against whole coast rings: the arrows ask hundreds of times per zoom step, that froze 0.3.0 for up to 0.6 s.
- **Route check** (`Way`, `stops`, `hazards`, `voyage`, `best` in core.js and Core.kt, same test cases): A* on a 500 m grid, then straight pieces. Land and shallow water cost 400 instead of being forbidden, so a harbour never ends without a way; the last mile at both ends isn't checked. The tests run all 380 pairs of places: none may touch land or water under 10 ft. In route mode the time slider is the departure and its colours are the rating of the whole trip; the panel is the same one, nothing new is on the map except the route. A tap on the map only sets an end after "Tap on the map…" or while one is missing. Order of ratings for a trip: bad, no rating, caution, good; darkness makes a good trip "caution".
