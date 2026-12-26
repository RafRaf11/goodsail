# Plan (interview 2026-12-25)

Area: all of Southern California (forecast); since 0.3.0 the map itself goes from Canada to the south of Mexico. Boat: keelboat. Platforms: Android phone and website. Both units everywhere (kn and km/h, ft and m).
Wind as arrows plus colours. 3 days offline. Limits "normal": bad from 22 kn wind, 28 kn gusts, 7 ft waves; can be changed.

1. [x] Server and data
2. [x] Website: map, rating, offline, three map styles (simple, nautical, satellite). **Then wait for the owner's feedback.**
3. [x] Android app 0.1.0 (native, `android/`): GPS, alerts (new warnings, good sailing windows). Finer shoreline, roads, cities and lakes in app and website (owner's wish 2026-12-25)
4. [x] Route check in both (0.4.0): start, destination, departure, boat speed. Finds a way round land and shallow water by itself, rates every hour under way and every departure
5. [x] Shipping lanes and restricted areas on the map and in the route check, compass arrow at the own position (0.5.0, owner's wish 2026-12-26)
   - [x] Navigation along the planned route and a red line where the boat has been, in both (0.6.0, owner's wish 2026-12-26)
6. [ ] Icon check on the phone, airplane mode test

Not in version 1: tablet layout, Windows, widget, wind animation, alerts on the website.
