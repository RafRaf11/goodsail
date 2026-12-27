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

Live: https://sail.rmanhart.org. All data comes free from NOAA. For planning and as a help under way, not a replacement for the nautical chart.

- `server/`: data fetcher, web server and the website
- `android/`: the Android app
- `deploy/deploy.sh`: puts it on the home server
- `tests/`: `node --test tests/core.test.mjs`

Coastline, roads and place names © OpenStreetMap contributors (ODbL). Map drawing: MapLibre GL JS (licence in `server/static/vendor`).
