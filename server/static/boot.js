// MapLibre is a classic script; load it first, then the app.
const s = document.createElement("script");
s.src = "vendor/maplibre-gl.js";
s.onload = () => import("./app.js");
document.head.append(s);
if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js");
