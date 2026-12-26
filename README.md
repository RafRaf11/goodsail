# Goodsail

Is it good to sail? Wind, gusts, waves, currents, tides, buoys and official warnings for Southern California
(Point Conception to the Mexican border), with a rating for a keelboat, a route check
and NOAA's shipping lanes and restricted areas. Works offline with the last 3-day forecast.

Live: https://sail.rmanhart.org. All data comes free from NOAA. For planning, not for navigation.

- `server/`: data fetcher, web server and the website
- `android/`: the Android app
- `deploy/deploy.sh`: puts it on the home server
- `tests/`: `node --test tests/core.test.mjs`

Coastline, roads and place names © OpenStreetMap contributors (ODbL). Map drawing: MapLibre GL JS (licence in `server/static/vendor`).
