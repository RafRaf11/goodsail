// The page itself and the downloaded chart work without a connection. Forecast files are kept by app.js, not here.
const VERSION = "__VERSION__", SHELL = "shell-" + VERSION, CHART = "chart";
const FILES = ["./", "style.css", "boot.js", "core.js", "lang.js", "app.js", "map.json", "roads.bin", "names.json", "depth.bin", "areas.json", "marks.json", "soundings.bin", "lines.bin", "app.webmanifest", "icon.svg", "icon-192.png", "icon-512.png", "vendor/maplibre-gl.js", "vendor/maplibre-gl.css"];
self.addEventListener("install", (e) => e.waitUntil(caches.open(SHELL).then((c) => c.addAll(FILES.map((f) => new Request(f, { cache: "reload" })))).then(() => self.skipWaiting())));
self.addEventListener("activate", (e) => e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k.startsWith("shell-") && k !== SHELL).map((k) => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener("fetch", (e) => {
  const u = new URL(e.request.url);
  if (e.request.method !== "GET" || u.origin !== location.origin || u.pathname.startsWith("/api/")) return;
  if (u.pathname.startsWith("/chart/")) {
    if (u.pathname.endsWith(".webp")) e.respondWith(caches.open(CHART).then((c) => c.match(u.pathname)).then((r) => r || fetch(e.request)));
    return;
  }
  e.respondWith(caches.open(SHELL).then((c) => c.match(e.request.mode === "navigate" ? "./" : e.request, { ignoreSearch: true })).then((r) => r || fetch(e.request)));
});
