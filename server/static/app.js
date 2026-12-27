import * as C from "./core.js";
import { tr, german, num, event } from "./lang.js";
const $ = (s) => document.querySelector(s);
const el = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };
const store = { get(k, d) { try { return JSON.parse(localStorage.getItem(k)) ?? d; } catch { return d; } }, set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch { /* private mode */ } } };

const S = {
  fc: null, obs: null, warnings: null, tides: null, geo: null, depth: null,
  t: null, spot: store.get("home", C.PLACES.find((p) => p.name === "Marina del Rey")), layer: store.get("layer", "wind"), base: store.get("base", "simple"),
  limits: { ...C.LIMITS, ...store.get("limits", {}) }, theme: store.get("theme", "auto"), lanes: store.get("lanes", true), marks: store.get("marks", true), areas: null, me: null, head: null, playing: 0, failed: false, busy: false,
  route: { from: null, to: null, speed: 5, ...store.get("route", {}) }, routing: false, pick: null, leg: null, nav: false, hold: false, fix: null, trail: store.get("trail", true), track: store.get("track", []).filter((p) => p[2] > Date.now() / 1000 - 7 * 86400), // the route check: on or off, which end the next tap sets, the chosen hour under way
};
const ICON = { play: '<svg viewBox="0 0 24 24"><path d="M8 5l11 7-11 7z" fill="currentColor"/></svg>', stop: '<svg viewBox="0 0 24 24"><path d="M8 5v14M16 5v14" stroke-width="4"/></svg>' };
const WORD = [tr('No rating', 'Keine Bewertung'), tr('Good to sail', 'Gut zum Segeln'), tr('Caution', 'Vorsicht'), tr('Bad', 'Schlecht')], MARK = ["–", "✓", "!", "✕"];

// ---- look ----
const dark = matchMedia("(prefers-color-scheme: dark)");
const isDark = () => S.theme === "dark" || (S.theme === "auto" && dark.matches);
const css = (n) => getComputedStyle(document.documentElement).getPropertyValue(n).trim();
const look = () => { document.documentElement.dataset.theme = isDark() ? "dark" : "light"; };
look();
dark.addEventListener("change", () => { look(); restyle(); all(); });

// ---- colours: value from, colour. Steps, so the legend can be read back exactly. ----
const SCALES = {
  wind: { unit: ["kn", "km/h"], f: C.KMH, steps: [[0, "#CFE3F1"], [5, "#8CC5E3"], [10, "#4FB79F"], [15, "#A5C93D"], [20, "#F5C32C"], [25, "#EE8126"], [30, "#D7332E"], [35, "#8E2A83"]] },
  wave: { unit: ["ft", "m"], f: C.M, d: 1, steps: [[0, "#D5E8F0"], [2, "#93C6DF"], [4, "#4E9FCF"], [6, "#4B77C1"], [8, "#6A4FB3"], [10, "#8E2A83"], [13, "#B01E4F"]] },
  cur: { unit: ["kn", "km/h"], f: C.KMH, d: 1, steps: [[0, "#DCE9E4"], [0.3, "#A8D5C2"], [0.6, "#62B69B"], [1, "#2D8F85"], [1.5, "#1F6480"], [2, "#2F3F78"]] },
};
SCALES.gust = SCALES.wind;
const LAYERS = [["wind", "Wind", "wdir"], ["gust", tr(tr('Gusts', 'Böen'), "Böen"), "wdir"], ["wave", tr(tr('Waves', 'Wellen'), "Wellen"), "wvdir"], ["cur", tr(tr('Current', 'Strömung'), "Strömung"), "cdir"]];
const rgb = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
for (const s of Object.values(SCALES)) s.rgb = s.steps.map(([v, c]) => [v, rgb(c)]);
function colour(sc, v) {
  const a = sc.rgb; let i = a.length - 1;
  while (i && v < a[i][0]) i--;
  return a[i][1];
}

// ---- map ----
const B = { w: -121.02, e: -116.98, s: 32.3, n: 34.74 };
const my = (lat) => Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360));
const NOAA = "https://gis.charttools.noaa.gov/arcgis/rest/services/MarineChart_Services/NOAACharts/MapServer/tile/z{z}/{y}/{x}"; // its zoom counts from 2, see transformRequest
const field = el("canvas", { width: 1212, height: Math.round((1212 * (my(B.n) - my(B.s))) / (((B.e - B.w) * Math.PI) / 180)) });
const small = el("canvas", { width: 404, height: Math.round(field.height / 3) });
const over = el("canvas", { className: "over" });
const me = el("div", { id: "me", hidden: true }); me.innerHTML = '<svg viewBox="-50 -50 100 100" aria-hidden="true"><path id="needle" d="M0 -47L9.5 -18Q0 -24 -9.5 -18Z" visibility="hidden"/><circle r="8"/></svg>'; // the own position, with an arrow where the device points
let map, land, ready = false;
// Roads by kind (motorway, trunk, primary, secondary) and names by level. Same in the app's Sea.kt.
const ROAD_FROM = [5, 6.5, 8.6, 10.2], ROAD_WIDE = [1.7, 1.5, 1.1, 0.8], NAME_FROM = [5, 8.3, 9.3, 9.8, 11.2, 2, 4.6, 6.2, , 8.8], NAME_SIZE = [14, 13, 12.5, 12, 11.5, 13, 12.5, 12, , 10.5];
const roadColour = (k) => (isDark() && S.base === "simple" ? ["#A97B3F", "#8C6B40", "#4F6785", "#40546E"] : ["#D08A3C", "#D6A35F", "#B3A88F", "#C3BAA5"])[k], lakeColour = () => (isDark() ? "#0F2036" : "#BFD6E6");
const borderColour = () => (isDark() ? "#8E9DB2" : "#8A8272"), seaColour = () => (isDark() ? "#0F2036" : "#CFE0EC"), landColour = () => (isDark() ? "#1D2B3D" : "#E9E4D8"), coast = () => (isDark() ? "#6F8AA8" : "#6B6658");

// From Canada to the south of Mexico; the forecast covers the marked part of it.
const least = () => Math.max(2.6, Math.log2(innerWidth / 112)), FAR = 4.6; // further out than FAR, only the marked area is shown and not what is in it
// Satellite: pictures from USGS, down to about 2 m; roads and names are the own ones. Where there is no picture, the simple map shows.
const MOST = { simple: 15, chart: 15, photo: 17 };
maplibregl.addProtocol("usgs", async ({ url }, { signal }) => {
  const r = await fetch("https" + url.slice(4), { signal }).catch((e) => { if (signal.aborted) throw e; });
  if (!r?.ok) throw new Error("no picture"); const data = await r.arrayBuffer(); if (new Uint8Array(data)[0] !== 0xff) return { data }; // the PNGs are already see-through where nothing is
  const b = await createImageBitmap(new Blob([data])), c = el("canvas", { width: b.width, height: b.height }), g = c.getContext("2d", { willReadFrequently: true }); g.drawImage(b, 0, 0);
  const img = g.getImageData(0, 0, b.width, b.height); if (!cutWhite(new Uint32Array(img.data.buffer), b.width)) return { data }; g.putImageData(img, 0, 0); return { data: await createImageBitmap(c) };
});
// The JPEGs are white where there is no picture: whole blocks of 8 x 8 first, then the white next to them. A few white roofs don't count. Same in the app's Core.kt.
function cutWhite(px, w) {
  const h = px.length / w, white = (c, least) => c >>> 24 && (c & 255) >= least && ((c >> 8) & 255) >= least && ((c >> 16) & 255) >= least, todo = [];
  for (let y = 0; y <= h - 8; y += 8) next: for (let x = 0; x <= w - 8; x += 8) { for (let i = 0; i < 64; i++) if (!white(px[(y + (i >> 3)) * w + x + (i & 7)], 252)) continue next; for (let i = 0; i < 64; i++) todo.push((y + (i >> 3)) * w + x + (i & 7)); }
  if (todo.length < 48 * 64) return false;
  for (const p of todo) px[p] = 0;
  while (todo.length) { const p = todo.pop(), x = p % w; for (const q of [x > 0 ? p - 1 : -1, x < w - 1 ? p + 1 : -1, p - w, p + w]) if (q >= 0 && q < px.length && white(px[q], 225)) { px[q] = 0; todo.push(q); } }
  return true;
}
function makeMap() {
  map = new maplibregl.Map({
    container: "map", attributionControl: { compact: true, customAttribution: "NOAA · © OpenStreetMap contributors" }, transformRequest: (url) => ({ url: url.replace(/\/tile\/z(\d+)\//, (_, z) => `/tile/${z - 2}/`) }), dragRotate: false, pitchWithRotate: false, touchPitch: false, minZoom: least(), maxZoom: 15,
    maxBounds: [[-170, -12], [-50, 68]], bounds: [[-120.9, 32.4], [-117, 34.6]], fitBoundsOptions: { padding: room() },
    style: {
      version: 8, sources: {
        chartwide: { type: "raster", tiles: [NOAA], tileSize: 256, minzoom: 3, maxzoom: 17 },
        chart: { type: "raster", tiles: [location.origin + "/chart/{z}/{x}/{y}.webp"], tileSize: 256, minzoom: 6, maxzoom: 12, bounds: [-121.1, 32.2, -116.95, 34.8], attribution: "Chart: NOAA ENC, not for navigation" },
        chartfine: { type: "raster", tiles: [NOAA], tileSize: 256, minzoom: 13, maxzoom: 17, bounds: [-121.1, 32.2, -116.95, 34.8] },
        photo: { type: "raster", tiles: ["usgs://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/{z}/{y}/{x}"], tileSize: devicePixelRatio > 1.3 ? 128 : 256, maxzoom: 16, attribution: "USGS The National Map, USDA" },
        field: { type: "canvas", canvas: field, animate: false, coordinates: [[B.w, B.n], [B.e, B.n], [B.e, B.s], [B.w, B.s]] },
        land: { type: "geojson", data: S.geo.land, tolerance: 0.2 }, detail: { type: "geojson", data: S.detail, tolerance: 0.3 }, zones: { type: "geojson", data: S.geo.zones }, lines: { type: "geojson", data: S.lines, tolerance: 0.3 },
      },
      layers: [
        { id: "bg", type: "background", paint: { "background-color": seaColour() } },
        { id: "land", type: "fill", source: "land", paint: { "fill-color": landColour() } }, // also under the pictures: they don't reach everywhere
        { id: "photo", type: "raster", source: "photo", layout: { visibility: "none" } },
        { id: "chartwide", type: "raster", source: "chartwide", layout: { visibility: "none" } },
        { id: "chart", type: "raster", source: "chart", layout: { visibility: "none" }, paint: { "raster-fade-duration": 0 } },
        { id: "chartfine", type: "raster", source: "chartfine", minzoom: 11.5, layout: { visibility: "none" } },
        { id: "lakes", type: "fill", source: "detail", filter: ["==", ["get", "k"], 4], paint: { "fill-color": lakeColour() } },
        ...[3, 2, 1, 0].map((k) => ({ id: "road" + k, type: "line", source: "detail", minzoom: ROAD_FROM[k], filter: ["==", ["get", "k"], k], layout: { "line-join": "round", "line-cap": "round" }, paint: { "line-color": roadColour(k), "line-width": ["interpolate", ["linear"], ["zoom"], 8, ROAD_WIDE[k], 14, ROAD_WIDE[k] * 2.3] } })),
        { id: "border", type: "line", source: "detail", filter: ["==", ["get", "k"], 6], paint: { "line-color": borderColour(), "line-width": 1.4 } },
        { id: "field", type: "raster", source: "field", paint: { "raster-fade-duration": 0, "raster-opacity": 0.85 } },
        ...LINES.map(([id, from, filter, , , width, dash]) => ({ id, type: "line", source: "lines", minzoom: from, filter, layout: { "line-join": "round" }, paint: { "line-color": lineColour(id), "line-width": width, "line-opacity": 0.8, ...(dash ? { "line-dasharray": dash } : {}) } })),
        { id: "coast", type: "line", source: "land", paint: { "line-color": coast(), "line-width": 1 } },
      ],
    },
  });
  map.touchZoomRotate.disableRotation();
  map.getCanvasContainer().after(over); over.after(me);
  let again = 0; map.on("error", (e) => { if (e.error?.message === "no picture") { clearTimeout(again); again = setTimeout(() => map._update(), 60); } }); // tiles that can't load; the coarser one is only fetched when the map looks again
  map.on("load", () => { ready = true; restyle(); paintField(); });
  map.on("render", drawOver); map.on("dragstart", () => { S.hold = true; });
  map.on("click", tap); for (const k of ["mousedown", "touchstart"]) map.on(k, grab); for (const k of ["mousemove", "touchmove"]) map.on(k, pull); for (const k of ["mouseup", "touchend", "touchcancel"]) addEventListener(k, () => { held = null; });
  window.__map = map;
}
// Depth lines and areas of the sea chart: from which zoom, which kinds (build_chart.py), colour on light and on dark or pictures, width, dashes. Same in the app's Sea.kt.
const LINES = [["deep", 7.5, [">=", ["get", "k"], 20], "#6F93B8", "#7FA6CF", 0.7], ["mid", 9, ["all", [">=", ["get", "k"], 14], ["<", ["get", "k"], 20]], "#4E7BA8", "#8FB8E0", 0.9], ["shoal", 9.5, ["all", [">=", ["get", "k"], 10], ["<", ["get", "k"], 14]], "#1D5C96", "#A9D0F5", 1.4],
  ["anchorage", 10, ["==", ["get", "k"], 1], "#A81E80", "#F08AD0", 1.3, [5, 3]], ["kelp", 11, ["==", ["get", "k"], 2], "#147A4B", "#5BC892", 1.2, [1, 2]], ["foul", 11, ["==", ["get", "k"], 3], "#0B1626", "#E6EDF5", 1.2, [1, 2]], ["cable", 10.5, ["in", ["get", "k"], ["literal", [5, 8]]], "#A81E80", "#F08AD0", 1, [2, 2, 6, 2]], ["fairway", 11, ["==", ["get", "k"], 6], "#5A6778", "#B6C3D4", 1.2, [6, 4]], ["farm", 10, ["==", ["get", "k"], 7], "#0B1626", "#E6EDF5", 1.2, [6, 3]]];
const lineColour = (id) => LINES.find((l) => l[0] === id)[S.base === "photo" || isDark() ? 4 : 3];
function restyle() {
  if (!ready) return;
  const show = (id, on) => map.setLayoutProperty(id, "visibility", on ? "visible" : "none");
  map.setPaintProperty("bg", "background-color", seaColour());
  map.setPaintProperty("land", "fill-color", landColour());
  map.setPaintProperty("coast", "line-color", coast());
  show("chart", S.base === "chart"); show("chartwide", S.base === "chart"); show("border", S.base !== "chart"); map.setPaintProperty("border", "line-color", borderColour()); show("chartfine", S.base === "chart"); show("photo", S.base === "photo"); map.setMaxZoom(MOST[S.base]); show("coast", S.base === "simple"); show("lakes", S.base === "simple"); map.setPaintProperty("lakes", "fill-color", lakeColour());
  for (let k = 0; k < 4; k++) { show("road" + k, S.base !== "chart"); map.setPaintProperty("road" + k, "line-opacity", S.base === "photo" ? ["interpolate", ["linear"], ["zoom"], 12, 1, 15, 0.35] : 1); map.setPaintProperty("road" + k, "line-color", roadColour(k)); }
  for (const [id] of LINES) { show(id, S.marks && S.base !== "chart"); map.setPaintProperty(id, "line-color", lineColour(id)); }
  map.setPaintProperty("field", "raster-opacity", S.base === "simple" ? 0.85 : S.base === "chart" ? 0.38 : ["interpolate", ["linear"], ["zoom"], 12, 0.5, 14.5, 0]); // close by, the picture itself matters
}
const room = () => (innerWidth >= 900 ? { left: 420, top: 20, right: 90, bottom: 20 } : { top: 96, bottom: 180, left: 4, right: 4 }), inArea = (lat, lon) => lat >= B.s && lat <= B.n && lon >= B.w && lon <= B.e;
const px = (lon) => ((lon - B.w) / (B.e - B.w)) * field.width, py = (lat) => ((my(B.n) - my(lat)) / (my(B.n) - my(B.s))) * field.height;
function landPath() {
  land = new Path2D();
  for (const f of S.geo.land.features) for (const ring of f.geometry.coordinates) { ring.forEach(([x, y], i) => (i ? land.lineTo(px(x), py(y)) : land.moveTo(px(x), py(y)))); land.closePath(); }
}
let ground;
const onLand = (lat, lon) => ground(lon, lat);
// Colours for the chosen hour. Land is cut out, so they never cover a coast.
function paintField() {
  if (!S.fc || !ready) return;
  const g = small.getContext("2d"), w = small.width, h = small.height, img = g.createImageData(w, h), sc = SCALES[S.layer], n = S.fc.hour(shown());
  for (let y = 0; y < h; y++) {
    const m = my(B.n) - ((y + 0.5) / h) * (my(B.n) - my(B.s)), lat = (Math.atan(Math.exp(m)) * 360) / Math.PI - 90;
    for (let x = 0; x < w; x++) {
      const v = S.fc.value(S.layer, n, S.fc.corners(lat, B.w + ((x + 0.5) / w) * (B.e - B.w)));
      if (v == null) continue;
      const c = colour(sc, v), o = (y * w + x) * 4;
      img.data[o] = c[0]; img.data[o + 1] = c[1]; img.data[o + 2] = c[2]; img.data[o + 3] = 255;
    }
  }
  g.putImageData(img, 0, 0);
  const f = field.getContext("2d");
  f.clearRect(0, 0, field.width, field.height);
  f.imageSmoothingQuality = "high";
  f.drawImage(small, 0, 0, field.width, field.height);
  f.globalCompositeOperation = "destination-out"; f.fill(land, "evenodd"); f.globalCompositeOperation = "source-over";
  const src = map.getSource("field"); src.play(); src.pause(); map.triggerRepaint();
}

// Arrows, buoys and places, always at a readable size.
let hits = [];
function drawOver() { const g = drawMap(); drawScale(g); drawRuler(g); }
function drawMap() {
  const r = devicePixelRatio || 1, W = map.getContainer().clientWidth, H = map.getContainer().clientHeight;
  if (over.width !== Math.round(W * r) || over.height !== Math.round(H * r)) { over.width = Math.round(W * r); over.height = Math.round(H * r); }
  const g = over.getContext("2d"); g.setTransform(r, 0, 0, r, 0, 0); g.clearRect(0, 0, W, H); hits = [];
  const e0 = map.project([B.w, B.n]), e1 = map.project([B.e, B.s]), far = map.getZoom() < FAR, bright = isDark() && S.base === "simple" ? "#4FD1C5" : "#0B7A6F";
  if (S.base !== "simple") { g.strokeStyle = "rgba(255,255,255,.9)"; g.lineWidth = 4; g.strokeRect(e0.x, e0.y, e1.x - e0.x, e1.y - e0.y); }
  g.strokeStyle = bright; g.lineWidth = 2; g.setLineDash([7, 5]);
  const left = e0.x < -24 ? e0.x + 12 * Math.floor((-24 - e0.x) / 12) : e0.x, top = e0.y < -24 ? e0.y + 12 * Math.floor((-24 - e0.y) / 12) : e0.y; // only what can be seen: thousands of dashes outside take seconds to draw
  if (left < W && top < H && e1.x > 0 && e1.y > 0) g.strokeRect(left, top, Math.min(e1.x, W + 24) - left, Math.min(e1.y, H + 24) - top); g.setLineDash([]);
  me.hidden = !S.me; if (S.me) { const q = map.project([S.me.lon, S.me.lat]); me.style.transform = `translate(${q.x}px,${q.y}px)`; }
  if (!S.fc) return g;
  const n = S.fc.hour(shown()), night = isDark() && S.base === "simple", labels = [], ink = "#0B1626", halo = "rgba(255,255,255,.9)";
  const free = (x, y, w, h) => { if (labels.some((b) => x < b[2] && x + w > b[0] && y < b[3] && y + h > b[1])) return false; labels.push([x, y, x + w, y + h]); return true; };
  { const f = clear(); labels.push([f.x0, f.edge - 17, f.x0 + 190, f.edge + 17]); } // the scale
  const text = (s, x, y, size, align = "center", weight = 600) => { g.font = `${weight} ${size}px system-ui,sans-serif`; g.textAlign = align; g.textBaseline = "middle"; g.lineWidth = 3.5; g.lineJoin = "round"; g.strokeStyle = halo; g.strokeText(s, x, y); g.fillStyle = ink; g.fillText(s, x, y); };

  if (map.getZoom() < 6.4) { const x = (e0.x + e1.x) / 2; text(tr('Forecast area', 'Vorhersagegebiet'), x, e0.y - 11, 12.5); labels.push([x - 46, e0.y - 21, x + 46, e0.y]); }
  if (!far && S.lanes && S.base !== "chart") drawAreas(g, W, H, S.base === "simple" && isDark() ? "#F08AD0" : "#A81E80"); // the chart has its own
  if (far) labels.push([e0.x, e0.y, e1.x, e1.y]);
  // Places first: their names keep the arrows away.
  const spots = (far ? [] : C.PLACES).map((p) => ({ p, q: map.project([p.lon, p.lat]) })).filter(({ q }) => q.x > -20 && q.y > -20 && q.x < W + 20 && q.y < H + 20);
  const zoom = map.getZoom(), big = new Set(["Santa Barbara", "Marina del Rey", "Long Beach", "Dana Point", "San Diego", "Avalon", "Oceanside", "Santa Cruz Island"]);
  for (const { p, q } of spots) labels.push([q.x - 11, q.y - 11, q.x + 11, q.y + 11]);
  const way = !far && S.routing && R ? drawnWay(labels) : null; // before the names, so that none covers an hour
  const chart = far || !S.chart ? null : drawMarks(g, W, H, free, text, labels);
  const names = [];
  for (const { p, q } of spots.sort((a, b) => big.has(b.p.name) - big.has(a.p.name))) {
    if (zoom < 7.2 && !big.has(p.name)) continue;
    g.font = "600 13px system-ui,sans-serif"; const w = g.measureText(p.name).width + 4, o = p.name === S.spot?.name ? 19 : 12;
    if (q.x + o + w < W && free(q.x + o, q.y - 9, w, 18)) names.push([p.name, q.x + o + 2, q.y, "left"]);
    else if (free(q.x - o - w, q.y - 9, w, 18)) names.push([p.name, q.x - o - 2, q.y, "right"]);
  }
  const buoys = (far ? [] : S.obs?.stations ?? []).map((s) => ({ s, q: map.project([s.lon, s.lat]) })).filter(({ q }) => q.x > 0 && q.y > 0 && q.x < W && q.y < H && free(q.x - 7, q.y - 7, 14, 14));

  // Cities and road numbers on land; the closer, the more. The chart has its own, up to the Mexican border.
  for (const [name, lat, lon, level] of S.names) {
    if (zoom < NAME_FROM[level] || (S.base === "chart" && lat > B.s)) continue;
    const q = map.project([lon, lat]); if (q.x < 0 || q.y < 0 || q.x > W || q.y > H) continue;
    g.font = `600 ${NAME_SIZE[level]}px system-ui,sans-serif`; const w = g.measureText(name).width + 8; if (!free(q.x - w / 2, q.y - 9, w, 18)) continue;
    g.textAlign = "center"; g.textBaseline = "middle"; g.lineJoin = "round";
    if (level === 9) { g.beginPath(); g.roundRect(q.x - w / 2, q.y - 8, w, 16, 4); g.fillStyle = night ? "#3A4C66" : "#fff"; g.fill(); g.strokeStyle = night ? "#C79A55" : "#A8702A"; g.lineWidth = 1; g.stroke(); }
    else { g.strokeStyle = night ? "#1D2B3D" : "#F6F3EC"; g.lineWidth = 3; g.strokeText(name, q.x, q.y); }
    g.fillStyle = night ? "#C9D5E4" : "#3C3A33"; g.fillText(name, q.x, q.y + 0.5);
  }
  const [, , dirName] = LAYERS.find((l) => l[0] === S.layer), sc = SCALES[S.layer], a = map.unproject([W / 2, H / 2]);
  const perDeg = Math.abs(map.project([a.lng + 0.1, a.lat]).x - map.project([a.lng, a.lat]).x) * 10;
  let step = 0.64; while (step * perDeg > 52) step /= 2; // finer than needed, free() thins them out
  const bb = map.getBounds(), y0 = Math.max(B.s, bb.getSouth()), y1 = Math.min(B.n, bb.getNorth()), x0 = Math.max(B.w, bb.getWest()), x1 = Math.min(B.e, bb.getEast());
  if (!far) for (let j = Math.ceil(y0 / (step * 0.85)); j * step * 0.85 <= y1; j++) for (let i = Math.ceil(x0 / step); i * step <= x1; i++) {
    const lat = j * step * 0.85, lon = i * step + (j % 2 ? step / 2 : 0);
    if (lon > x1 || onLand(lat, lon)) continue;
    const c = S.fc.corners(lat, lon), v = S.fc.value(S.layer, n, c), d = S.fc.angle(dirName, n, c);
    if (v == null || d == null) continue;
    const q = map.project([lon, lat]), num = v.toFixed(S.layer === "cur" ? 1 : 0);
    if (!free(q.x - 23, q.y - 21, 46, 42)) continue;
    const go = ((S.layer === "cur" ? d : d + 180) * Math.PI) / 180, ux = Math.sin(go), uy = -Math.cos(go);
    // The number sits in the middle, the arrow's tail and head stick out on both sides.
    const path = () => { g.beginPath(); g.moveTo(q.x - ux * 21, q.y - uy * 21); g.lineTo(q.x - ux * 10, q.y - uy * 10); g.moveTo(q.x + ux * 10, q.y + uy * 10); g.lineTo(q.x + ux * 19, q.y + uy * 19);
      g.moveTo(q.x + ux * 14 - uy * 6, q.y + uy * 14 + ux * 6); g.lineTo(q.x + ux * 22, q.y + uy * 22); g.lineTo(q.x + ux * 14 + uy * 6, q.y + uy * 14 - ux * 6); };
    g.lineCap = "round"; g.lineJoin = "round"; path(); g.strokeStyle = halo; g.lineWidth = 5; g.stroke(); path(); g.strokeStyle = ink; g.lineWidth = 2.4; g.stroke();
    text(num, q.x, q.y + 0.5, 13, "center", 700);
  }
  chart?.later();
  for (const { s, q } of buoys) {
    g.beginPath(); g.moveTo(q.x, q.y - 7); g.lineTo(q.x + 7, q.y); g.lineTo(q.x, q.y + 7); g.lineTo(q.x - 7, q.y); g.closePath();
    g.fillStyle = "#FFC542"; g.fill(); g.strokeStyle = ink; g.lineWidth = 1.8; g.stroke(); hits.push({ x: q.x, y: q.y, buoy: s });
  }
  for (const { p, q } of spots) {
    const l = ratingAt(p, shown()).level;
    g.beginPath(); g.arc(q.x, q.y, 9, 0, 7); g.fillStyle = ["#5A6778", "#147A4B", "#FFC542", "#B3261E"][l]; g.fill(); g.strokeStyle = "#fff"; g.lineWidth = 2; g.stroke();
    g.font = "800 12px system-ui,sans-serif"; g.textAlign = "center"; g.textBaseline = "middle"; g.fillStyle = l === 2 ? ink : "#fff"; g.fillText(MARK[l], q.x, q.y + 0.5); hits.push({ x: q.x, y: q.y, place: p });
  }
  if (way) drawWay(g, way, ink); if (S.trail) drawTrail(g); if (S.nav && S.me && R && !far) drawAim(g, ink); if (S.routing && !far) for (const [k, l] of [["from", "A"], ["to", "B"]]) if (S.route[k]) pin(g, map.project([S.route[k].lon, S.route[k].lat]), l);
  for (const [s, x, y, al] of names) text(s, x, y, 13, al);
  if (S.spot && !S.routing && !(far && inArea(S.spot.lat, S.spot.lon))) { const q = map.project([S.spot.lon, S.spot.lat]); g.beginPath(); g.arc(q.x, q.y, 15, 0, 7); g.strokeStyle = "#fff"; g.lineWidth = 5; g.stroke(); g.strokeStyle = night ? "#0B7A6F" : ink; g.lineWidth = 2.5; g.stroke(); }
  return g;
}

// ---- ruler and scale, the same as in the app's Sea.kt ----
const RULE = "#6A2BD9", at = (p) => map.project([p.lon, p.lat]), spotAt = (x, y) => { const l = map.unproject([x, y]); return { lat: l.lat, lon: l.lng }; };
let held = null; // the end being dragged: { end, dx, dy }
/** The part of the map between the bars, and the height of the scale in it (on phones above the credits). */
function clear() {
  const W = innerWidth, H = innerHeight, wide = W >= 900, y1 = H - (wide ? 0 : low);
  if (!wide && H <= 480) return { x0: 0, lx: 300, x1: W - 116, y0: 8, y1, edge: y1 - 76 }; // on its side: beside the bars
  return wide ? { x0: 416, x1: W - 8, y0: 60, y1, edge: y1 - 26 } : { x0: 0, x1: W - 60, y0: 104, y1, edge: y1 - 76 };
}
/** Always there: nautical miles above the line, kilometres below it. */
function drawScale(g) {
  const f = clear(), x = f.x0 + 14, y = f.edge, a0 = spotAt((f.x0 + f.x1) / 2, (f.y0 + f.y1) / 2), mile = (512 * 2 ** map.getZoom()) / 21600 / Math.cos((a0.lat * Math.PI) / 180);
  const top = C.nice(110 / mile, 6076.12), under = C.nice((110 / mile) * C.KMH, 1000), a = top.a * mile, b = (under.a / C.KMH) * mile, night = isDark() && S.base === "simple", ink = night ? "#EAF1FA" : "#0B1626", halo = night ? "rgba(11,22,38,.85)" : "rgba(255,255,255,.9)";
  g.beginPath(); g.moveTo(x, y); g.lineTo(x + Math.max(a, b), y);
  for (const [l, n, up] of [[a, top.n, -1], [b, under.n, 1]]) for (let i = 0; i <= n; i++) { g.moveTo(x + (l * i) / n, y); g.lineTo(x + (l * i) / n, y + up * (i % n ? 4 : 7)); }
  g.lineCap = g.lineJoin = "round"; g.strokeStyle = halo; g.lineWidth = 4.5; g.stroke(); g.strokeStyle = ink; g.lineWidth = 1.6; g.stroke();
  g.font = "600 12px system-ui,sans-serif"; g.textAlign = "left"; g.textBaseline = "middle"; g.lineWidth = 3.5; g.strokeStyle = halo; g.fillStyle = ink;
  for (const [s, l, h] of [[top.name(tr("nm", "sm"), "ft"), a, -8], [under.name("km", "m"), b, 9]]) { g.strokeText(s, x + l + 5, y + h); g.fillText(s, x + l + 5, y + h); }
}
function drawRuler(g) {
  const q = S.rule; if (!q) return; if (q.tied && S.me) q.a = S.me;
  const W = innerWidth, H = innerHeight, p0 = at(q.a), p1 = at(q.b), n = Math.max(0.01, Math.hypot(p1.x - p0.x, p1.y - p0.y)), u = (p1.x - p0.x) / n, v = (p1.y - p0.y) / n, m = 40;
  let s = 0, t = n; // the part that can be seen; the line itself may be far longer
  for (const [p, w, size] of [[p0.x, u, W], [p0.y, v, H]]) { if (Math.abs(w) < 1e-4) { if (p < -m || p > size + m) t = -1; continue; } const a = (-m - p) / w, b = (size + m - p) / w; s = Math.max(s, Math.min(a, b)); t = Math.min(t, Math.max(a, b)); }
  g.lineCap = "round"; if (t > s) for (const [c, w] of [["#fff", 7], [RULE, 3]]) { g.beginPath(); g.moveTo(p0.x + u * s, p0.y + v * s); g.lineTo(p0.x + u * t, p0.y + v * t); g.strokeStyle = c; g.lineWidth = w; g.stroke(); }
  for (const p of q.tied ? [p1] : [p0, p1]) { const dot = (r) => { g.beginPath(); g.arc(p.x, p.y, r, 0, 7); }; dot(12); g.fillStyle = "#fff"; g.fill(); dot(10.5); g.strokeStyle = RULE; g.lineWidth = 3; g.stroke(); dot(3); g.fillStyle = RULE; g.fill(); }
  // Beside the middle of what can be seen, always between the bars, on the side with room.
  const f = clear(), far = C.pair(C.both.span(C.miles(q.a, q.b))), c0 = C.course(q.a, q.b), way = `${Math.round(c0) % 360}° ${C.sector(c0)}`; g.font = "600 15px system-ui,sans-serif";
  const w = Math.max(g.measureText(far).width, g.measureText(way).width) / 2 + 10, h = 22, c = t > s ? (s + t) / 2 : n / 2, o = Math.abs(v) * w + Math.abs(u) * h + 14, fit = (x, a, b) => (a > b ? (a + b) / 2 : Math.min(b, Math.max(a, x)));
  const place = (side) => { const x = p0.x + u * c + v * side * o, y = p0.y + v * c - u * side * o, X = fit(x, (f.lx ?? f.x0) + w + 6, f.x1 - w - 6), Y = fit(y, f.y0 + h + 8, f.lx ? f.y1 - h - 8 : f.edge - h - 22); return [X, Y, Math.hypot(X - x, Y - y)]; }, up = u >= 0 ? 1 : -1, A = place(up), Z = place(-up), [x, y] = A[2] <= Z[2] ? A : Z;
  g.beginPath(); g.roundRect(x - w, y - h, 2 * w, 2 * h, 10); g.fillStyle = "#fff"; g.fill(); g.strokeStyle = RULE; g.lineWidth = 1.5; g.stroke();
  g.fillStyle = "#0B1626"; g.textAlign = "center"; g.textBaseline = "alphabetic"; g.fillText(far, x, y - 4); g.fillText(way, x, y + 15);
}
/** The end of the ruler close to a place on the screen: "a", "b" or null. */
function endAt(x, y) {
  if (!S.rule) return null; const d = (p) => Math.hypot(at(p).x - x, at(p).y - y), a = d(S.rule.a), b = d(S.rule.b);
  return Math.min(a, b) > 32 ? null : b <= a ? "b" : "a";
}
function measure(on) {
  if (on && map) {
    map.stop(); const f = clear(), x = ((f.lx ?? f.x0) + f.x1) / 2, y = (f.y0 + (f.lx ? f.y1 : f.edge)) / 2, m = S.me && at(S.me);
    S.rule = m && m.x > (f.lx ?? f.x0) && m.x < f.x1 && m.y > f.y0 && m.y < f.y1 ? { a: S.me, b: Math.hypot(m.x - x, m.y - y) > 80 ? spotAt(x, y) : spotAt(x, y - 110), tied: true } : { a: spotAt(x - 90, y), b: spotAt(x + 90, y), tied: false };
    if (!store.get("ruled", false)) { store.set("ruled", true); notice(tr("Ruler", "Lineal"), tr("Drag its ends, or tap where it should go. Press the button again to put it away.", "Zieh an den Enden oder tippe, wohin es gehen soll. Noch einmal auf den Knopf, und es ist weg."), null, "", 7000); }
  } else { S.rule = null; held = null; if (map) map.getCanvas().style.cursor = ""; }
  $("#rule").setAttribute("aria-pressed", !!S.rule); if (map) drawOver();
}
function grab(e) {
  held = null; const end = e.points?.length > 1 || e.originalEvent.button > 0 ? null : endAt(e.point.x, e.point.y); if (!end) return; // two fingers zoom
  e.preventDefault(); map.stop(); const p = at(S.rule[end]); held = { end, dx: p.x - e.point.x, dy: p.y - e.point.y };
}
function pull(e) {
  if (!held) { if (S.rule && e.type === "mousemove") map.getCanvas().style.cursor = endAt(e.point.x, e.point.y) ? "move" : ""; return; }
  const p = spotAt(e.point.x + held.dx, e.point.y + held.dy), q = S.rule; if (held.end === "a" && q.tied) { const c = at(q.a), n = at(p); if (Math.hypot(c.x - n.x, c.y - n.y) < 8) return; q.tied = false; }
  q[held.end] = p; drawOver();
}

// Buoys, lights, rocks and wrecks as on a sea chart, from the zoom build_chart.py gave each. What matters comes before the arrows, soundings and the rest take the room that's left. Same in the app's Sea.kt.
const paths = new Map(), LATER = new Set(["bed", "kelp", "landmark", "name", "rockunder"]), WORDS_FROM = 11.5;
function shape(d) { // M L C Z as in SVG, O x y r is a circle
  if (!paths.has(d)) paths.set(d, new Path2D(d.replace(/O(\S+) (\S+) ([\d.]+)/g, (_, x, y, r) => `M${+x + +r} ${y}A${r} ${r} 0 1 1 ${x - r} ${y}A${r} ${r} 0 1 1 ${+x + +r} ${y}`))); return paths.get(d);
}
function symbol(g, x, y, m) {
  const parts = [...(m.lit ? S.chart.icons.flare : []), ...S.chart.icons[m.icon]]; g.save(); g.translate(x, y); g.lineJoin = g.lineCap = "round"; g.strokeStyle = "rgba(255,255,255,.9)";
  for (const [, , w, d] of parts) { g.lineWidth = w + 2.6; g.stroke(shape(d)); }
  for (const [fill, line, w, d] of parts) { if (fill) { g.fillStyle = fill; g.fill(shape(d)); } if (line) { g.strokeStyle = line; g.lineWidth = w; g.stroke(shape(d)); } }
  g.restore();
}
function drawMarks(g, W, H, free, text, labels) {
  const zoom = map.getZoom(), show = S.marks && S.base !== "chart", b = map.getBounds(), w = b.getWest() - 0.01, e = b.getEast() + 0.01, s = b.getSouth() - 0.01, n = b.getNorth() + 0.01, late = [];
  if (!S.marks && S.base !== "chart") return null;
  const seen = []; for (const m of S.chart.marks) { if (m.z > zoom) break; if (m.lon > w && m.lon < e && m.lat > s && m.lat < n) seen.push(m); }
  for (const m of seen) {
    const q = map.project([m.lon, m.lat]); if (m.icon !== "name") hits.push({ x: q.x, y: q.y - (/^(red|green|rg|gr|safe|yellow|white|danger|sign)/.test(m.icon) ? 5 : 0), mark: m }); if (!show) continue;
    if (LATER.has(m.icon)) { late.push([m, q]); continue; }
    symbol(g, q.x, q.y, m); labels.push([q.x - 8, q.y - 11, q.x + 8, q.y + 8]);
    if (m.label && (zoom >= WORDS_FROM || m.icon === "light" && zoom >= 9.5)) late.push([m, q, true]);
  }
  return { later() {
    if (!show) return;
    for (const [m, q, words] of late) {
      if (words) { g.font = "600 11px system-ui,sans-serif"; const l = g.measureText(m.label).width + 4; if (free(q.x + 10, q.y - 14, l, 14)) text(m.label, q.x + 12, q.y - 7, 11, "left"); else if (free(q.x - 10 - l, q.y - 14, l, 14)) text(m.label, q.x - 12, q.y - 7, 11, "right"); }
      else if (m.icon === "name" || m.icon === "bed") { const t = m.label || m.name, size = m.icon === "bed" ? 10 : 12; g.font = `italic 600 ${size}px system-ui,sans-serif`; const l = g.measureText(t).width + 6; if (!free(q.x - l / 2, q.y - 8, l, 16)) continue; g.textAlign = "center"; g.textBaseline = "middle"; g.lineWidth = 3; g.lineJoin = "round"; g.strokeStyle = "rgba(255,255,255,.85)"; g.strokeText(t, q.x, q.y); g.fillStyle = m.icon === "bed" ? "#6A4A1E" : "#274B70"; g.fillText(t, q.x, q.y); }
      else if (free(q.x - 7, q.y - 7, 14, 14)) symbol(g, q.x, q.y, m);
    }
    for (const d of S.chart.soundings) { // feet above, metres below
      if (d.z > zoom) break; if (d.lon < w || d.lon > e || d.lat < s || d.lat > n) continue; const q = map.project([d.lon, d.lat]); if (q.x < 0 || q.y < 0 || q.x > W || q.y > H || !free(q.x - 17, q.y - 13, 34, 26)) continue;
      const ink = d.m < 5.5 ? "#0F4C86" : "#2F4A66", ft = Math.round(d.m / C.M), m = Math.abs(d.m) < 20 ? d.m.toFixed(1) : Math.round(d.m); g.textAlign = "center"; g.textBaseline = "middle"; g.lineJoin = "round"; g.strokeStyle = "rgba(255,255,255,.8)"; g.lineWidth = 3;
      for (const [t, y, font] of [[ft + " ft", -5.5, d.m < 5.5 ? "700 11px" : "500 11px"], [m + " m", 6, "500 10px"]]) { g.font = font + " system-ui,sans-serif"; g.strokeText(t, q.x, q.y + y); g.fillStyle = ink; g.fillText(t, q.x, q.y + y); }
    }
  } };
}
const markName = (m) => m.name || C.said(m).split(/[:.,]/)[0];
// Shipping lanes and restricted areas in the magenta of nautical charts. Hatched: only with permission. Dashed: may be closed. Dotted: passing is fine. Same in the app's Sea.kt.
/** The part of a shape within the view and a margin; far beyond it, outlines and dashes would take seconds. */
function clipTo(p, W, H, m = 30) {
  for (const d of [([x]) => x + m, ([x]) => W + m - x, ([, y]) => y + m, ([, y]) => H + m - y]) {
    const o = []; let a = p[p.length - 1]; if (!a) return p;
    for (const b of p) { const u = d(a), v = d(b); if (u >= 0 !== v >= 0) { const f = u / (u - v); o.push([a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f]); } if (v >= 0) o.push(b); a = b; }
    p = o;
  }
  return p;
}
function drawAreas(g, W, H, ink) {
  const o = map.project([0, 0]), x1 = map.project([1, 0]).x - o.x, mile = x1 / 60 / Math.cos((33.5 * Math.PI) / 180), near = mile >= 4, at = ([x, y]) => map.project([x, y]);
  g.save(); g.lineJoin = "round"; g.lineCap = "butt"; g.strokeStyle = g.fillStyle = ink;
  for (const a of S.areas.list) {
    if (a.k === "wide" || (!near && (a.k === "rig" || a.k === "note"))) continue; const p = at([a.x0, a.y1]), q = at([a.x1, a.y0]); if (q.x < 0 || q.y < 0 || p.x > W || p.y > H) continue;
    if (a.k === "rig") { const c = at(a.p); g.fillStyle = "#0B1626"; g.strokeStyle = "#fff"; g.lineWidth = 1.5; g.beginPath(); g.rect(c.x - 4, c.y - 4, 8, 8); g.fill(); g.stroke(); g.strokeStyle = g.fillStyle = ink; continue; }
    g.beginPath(); for (const r of a.r) { const c = clipTo(r.map((v) => { const c = at(v); return [c.x, c.y]; }), W, H); if (c.length < 3) continue; c.forEach((v, i) => (i ? g.lineTo(...v) : g.moveTo(...v))); g.closePath(); }
    const tint = { lane: 0.12, zone: 0.3, prec: 0.1, closed: 0.12 }[a.k]; if (tint) { g.globalAlpha = tint; g.fill("evenodd"); }
    g.globalAlpha = 0.9;
    if (near || a.k === "closed" || a.k === "limited") { g.lineWidth = a.k === "closed" ? 1.8 : 1.3; g.setLineDash({ closed: [], note: [1.5, 4], limited: [6, 4] }[a.k] ?? [9, 5]); if (a.k !== "zone") g.stroke(); g.setLineDash([]); }
    if (a.k === "closed") { g.save(); g.clip("evenodd"); g.beginPath(); const h = Math.min(H, q.y) - Math.max(0, p.y), top = Math.max(0, p.y); for (let x = Math.floor((Math.max(0, p.x) - h) / 9) * 9; x < Math.min(W, q.x); x += 9) { g.moveTo(x, top + h); g.lineTo(x + h, top); } g.lineWidth = 1; g.globalAlpha = 0.6; g.stroke(); g.restore(); }
    if (a.d && near) { // arrows the way the ships go
      g.lineWidth = 2; g.lineCap = "round"; g.beginPath(); let left = 45;
      for (let i = 1; i < a.d.length; i++) { const c = at(a.d[i - 1]), e = at(a.d[i]), n = Math.hypot(e.x - c.x, e.y - c.y), u = (e.x - c.x) / n, v = (e.y - c.y) / n; let t = left; for (; t < n; t += 110) { const x = c.x + u * t, y = c.y + v * t; if (x > -20 && y > -20 && x < W + 20 && y < H + 20) { g.moveTo(x - u * 11, y - v * 11); g.lineTo(x + u * 11, y + v * 11); g.moveTo(x + u * 5 - v * 4.5, y + v * 5 + u * 4.5); g.lineTo(x + u * 11, y + v * 11); g.lineTo(x + u * 5 + v * 4.5, y + v * 5 - u * 4.5); } } left = t - n; }
      g.stroke(); g.lineCap = "butt";
    }
  }
  g.restore();
}
function tap(e) {
  const l = e.lngLat;
  if (S.rule) { // a tap lays the nearer end there
    if (endAt(e.point.x, e.point.y)) return; const d = (p) => Math.hypot(at(p).x - e.point.x, at(p).y - e.point.y), q = S.rule; q[!q.tied && d(q.a) < d(q.b) ? "a" : "b"] = { lat: l.lat, lon: l.lng }; return drawOver();
  }
  if (map.getZoom() < FAR && l.lng > B.w - 0.5 && l.lng < B.e + 0.5 && l.lat > B.s - 0.5 && l.lat < B.n + 1) return map.fitBounds([[-120.9, 32.4], [-117, 34.6]], { padding: room() }); // from far away the area is a button
  const h = hits.map((h) => ({ ...h, d: Math.hypot(h.x - e.point.x, h.y - e.point.y) })).filter((h) => h.d < (h.mark ? 16 : 24) && !(h.mark && S.routing)).sort((a, b) => a.d - b.d)[0];
  if (h?.leg != null) return under(h.leg);
  if (S.nav) return; if (S.routing) return S.pick && end(S.pick, h?.place ?? { name: h?.buoy?.name ?? spotName(l.lat, l.lng), lat: h?.buoy?.lat ?? l.lat, lon: h?.buoy?.lon ?? l.lng }, true);
  if (h?.place) S.spot = h.place;
  else if (h?.buoy) S.spot = { name: h.buoy.name, lat: h.buoy.lat, lon: h.buoy.lon, buoy: h.buoy.id };
  else if (h?.mark) S.spot = { name: markName(h.mark), lat: h.mark.lat, lon: h.mark.lon, mark: h.mark };
  else S.spot = { name: spotName(e.lngLat.lat, e.lngLat.lng), lat: e.lngLat.lat, lon: e.lngLat.lng };
  panel(); drawOver();
}
function spotName(lat, lon) {
  const m = (x, p, q) => `${Math.floor(Math.abs(x))}° ${num((Math.abs(x) % 1) * 60, 1)}′ ${x < 0 ? q : p}`;
  return `${m(lat, "N", "S")}${german ? " " : ", "}${m(lon, tr("E", "O"), "W")}`;
}

// ---- rating ----
const zoneOf = new Map();
function warningsAt(p, t) {
  const k = p.lat + "," + p.lon;
  if (!zoneOf.has(k)) zoneOf.set(k, S.geo.zones.features.filter((z) => C.inside(z.geometry, p.lon, p.lat)).map((z) => z.properties.id));
  const z = zoneOf.get(k);
  return (S.warnings?.warnings ?? []).filter((w) => w.zones.some((x) => z.includes(x)) && (t == null || C.activeAt(w, t)));
}
const inside = new Map(), areasAt = (p) => { const k = p.lat + "," + p.lon; if (!inside.has(k)) inside.set(k, S.areas.at(p.lat, p.lon)); return inside.get(k); };
const ratingAt = (p, t) => C.there(C.rate(S.fc.at(S.fc.hour(t), p.lat, p.lon), warningsAt(p, t), S.limits), areasAt(p));

// ---- panel ----
const first = () => Math.max(S.fc.start, Math.floor(Date.now() / 36e5) * 36e5), last = () => S.fc.end;
const expired = () => Date.now() > S.fc.end;
function hoursOf(p) {
  const out = [];
  for (let t = expired() ? S.fc.start : first(); t <= last(); t += 36e5) out.push({ t, v: S.fc.at(S.fc.hour(t), p.lat, p.lon), level: ratingAt(p, t).level, day: C.daylight(t, p.lat, p.lon) });
  return out;
}
let hours = [];
function panel() {
  if (!S.fc) return;
  document.body.classList.toggle("routing", S.routing); document.body.classList.toggle("nav", S.nav); $("#close").setAttribute("aria-label", S.nav ? tr('End navigation', 'Navigation beenden') : tr('Close the route', 'Route schließen'));
  const p = S.spot; if (S.routing) plan(); hours = S.routing ? R?.slots ?? hoursOf(S.route.from ?? S.route.to ?? p) : hoursOf(p);
  $("#place").textContent = S.nav ? `${tr("To", "Nach")} ${S.route.to ? short(S.route.to) : tr("the destination", "dem Ziel")}` : S.routing ? `${S.route.from ? short(S.route.from) : "Start?"} → ${S.route.to ? short(S.route.to) : tr("destination?", "Ziel?")}` : p.name;
  const home = store.get("home", null), isHome = home && home.lat === p.lat && home.lon === p.lon;
  $("#startext").textContent = isHome ? tr('Home spot ✓', 'Heimatort ✓') : tr('Set as home spot', 'Als Heimatort'); $("#star").setAttribute("aria-label", isHome ? tr('This is your home spot', 'Das ist dein Heimatort') : tr('Set as home spot', 'Als Heimatort')); $("#star").setAttribute("aria-pressed", !!isHome); $("#star").style.visibility = inArea(p.lat, p.lon) ? "" : "hidden";
  const tm = $("#time"); tm.max = hours.length - 1; tm.value = Math.round((S.t - hours[0].t) / 36e5);
  strip(); moment(); rest();
}
function moment() {
  $("#go").hidden = !S.routing || !R || !!S.pick; if (S.nav) return navMoment(); $("#go").textContent = "Start"; $("#go").setAttribute("aria-label", tr('Start navigation', 'Navigation starten'));
  if (S.routing) return routeMoment();
  const p = S.spot, v = S.fc.at(S.fc.hour(S.t), p.lat, p.lon), sea = v.wave != null, r = ratingAt(p, S.t), b = $("#badge");
  if (expired()) { b.className = "l3"; b.textContent = tr('Forecast is over', 'Vorhersage ist zu Ende'); $("#why").textContent = tr('The saved forecast has ended. Update as soon as you have a connection.', 'Die gespeicherte Vorhersage ist abgelaufen. Aktualisiere, sobald du Verbindung hast.'); }
  else {
    b.className = "l" + r.level; b.textContent = `${MARK[r.level]} ${WORD[r.level]}`;
    $("#why").textContent = p.mark ? C.said(p.mark) : !inArea(p.lat, p.lon) ? tr("Outside the forecast area, which is Southern California (the dashed box).", "Außerhalb des Vorhersagegebiets Südkalifornien (gestrichelter Rahmen).") : r.level === 0 && !sea ? (onLand(p.lat, p.lon) ? tr('This spot is on land. Tap the water.', 'Dieser Punkt liegt an Land. Tippe auf das Wasser.') : tr('There is no wave forecast here, so no rating.', 'Hier gibt es keine Wellenvorhersage, deshalb keine Bewertung.')) : r.why.join(", ").replace(/^./, (c) => c.toUpperCase());
  }
  const n = Math.round((S.t - first()) / 36e5); $("#now").classList.toggle("idle", n === 0);
  $("#when").textContent = `${C.dayText(S.t)}, ${C.timeText(S.t)}${n === 0 ? tr(" (now)", " (jetzt)") : ""}`;
  $("#time").setAttribute("aria-valuetext", `${$("#when").textContent}: ${WORD[r.level]}`);
}
function strip() {
  const c = $("#strip"), r = devicePixelRatio || 1, W = c.clientWidth, H = c.clientHeight; c.width = W * r; c.height = H * r;
  const g = c.getContext("2d"); g.scale(r, r); const w = W / hours.length, col = ["--none", "--good", "--care", "--bad"].map(css);
  hours.forEach((h, i) => {
    // Height as well as colour: the worse, the taller.
    const k = [0.25, 0.4, 0.7, 1][h.level] * (H - 14);
    g.fillStyle = h.day ? css("--card") : css("--line"); g.fillRect(i * w, 0, w + 0.5, H - 14);
    g.fillStyle = col[h.level]; g.fillRect(i * w, H - 14 - k, w + 0.5, k);
    if (C.hourOf(h.t) === 0 && i) { g.fillStyle = css("--dim"); g.font = "11px system-ui"; g.textAlign = "left"; if ((hours.length - i) * w > 40) g.fillText(C.dayText(h.t).split(",")[0], i * w + 3, H - 2); g.fillRect(i * w, 0, 1, H); }
  });
}
const card = (title, main, second, extra) => el("div", { className: "card" }, el("h4", { textContent: title }), el("strong", { textContent: main }), el("span", { textContent: second ?? "" }), el("small", { textContent: extra ?? "" }));
const from = (d, w = tr("from", "aus")) => (d == null ? "" : `${w} ${C.sector(d)} (${Math.round(d)}°)`);
const OUTSIDE = tr('There are no wind, wave, tide or warning data here. Tap a spot inside the dashed box.', 'Hier gibt es keine Daten zu Wind, Wellen, Gezeiten oder Warnungen. Tippe in den gestrichelten Rahmen.');
function rest() {
  if (S.nav) return navRest(); if (S.routing) return routeRest();
  const p = S.spot, v = S.fc.at(S.fc.hour(S.t), p.lat, p.lon), box = $("#rest"), y = box.scrollTop, out = [];
  if (!inArea(p.lat, p.lon)) return box.replaceChildren(el("p", { className: "note", textContent: OUTSIDE }));
  if (p.mark) out.push(el("h3", { textContent: tr('On the chart', 'Auf der Seekarte') }), el("div", { className: "card rule" }, el("strong", { textContent: [p.mark.name, p.mark.label].filter(Boolean).join(" · ") || markName(p.mark) }), el("p", { textContent: C.said(p.mark) }), el("small", { textContent: `${spotName(p.lat, p.lon)} · ${tr("NOAA charts", "NOAA-Karten")}, ${S.chart.made}` })));
  if (!onLand(p.lat, p.lon)) out.push(entry(p));
  const areas = areasAt(p); if (areas.length) out.push(el("h3", { textContent: tr('Lanes and restricted areas here', 'Fahrspuren und Sperrgebiete hier') }), ...areas.map((a) => { const f = C.flow(a, p); return rule(a, null, f == null ? null : tr(`Ships go towards ${C.sector(f)} (${Math.round(f)}°).`, `Schiffe fahren hier nach ${C.sector(f)} (${Math.round(f)}°).`)); }));
  const warn = warningsAt(p, null);
  if (warn.length) {
    out.push(el("h3", { textContent: tr('Official warnings', 'Amtliche Warnungen') }));
    for (const w of warn) out.push(el("details", { className: "card warn" + (C.warningLevel(w) === 3 ? " l3b" : "") }, el("summary", { textContent: event(w.event) }),
      el("small", { textContent: `${C.dayText(Date.parse(w.from))} ${C.timeText(Date.parse(w.from))} ${tr("to", "bis")} ${C.dayText(Date.parse(w.to))} ${C.timeText(Date.parse(w.to))}` }), ...(german ? [el("small", { textContent: "Der amtliche Text ist auf Englisch." })] : []), el("p", { lang: "en", textContent: [w.text, w.advice].filter(Boolean).join("\n\n") })));
  }
  if (S.warnings && Date.now() - Date.parse(S.warnings.made) > 6 * 36e5) out.push(el("p", { className: "note l3", textContent: tr(`Warnings were last checked ${C.age(Date.now() - Date.parse(S.warnings.made))}. There may be new ones.`, `Warnungen zuletzt ${C.age(Date.now() - Date.parse(S.warnings.made))} geprüft. Es kann neue geben.`) }));
  const cards = el("div", { className: "cards" });
  if (v.wind != null) cards.append(card("Wind", ...C.both.speed(v.wind), from(v.wdir)), card(tr('Gusts', 'Böen'), ...C.both.speed(v.gust)));
  if (v.wave != null) cards.append(card(tr('Waves', 'Wellen'), ...C.both.height(v.wave), `${v.wper == null ? "" : v.wper.toFixed(0) + tr(" s apart, ", " s Abstand, ")}${from(v.wvdir)}`));
  if (v.vis != null) cards.append(card(tr('Visibility', 'Sicht'), ...(v.vis > 9.9 ? [tr("over 10 nm", "über 10 sm"), tr("over 18 km", "über 18 km")] : C.both.far(v.vis))));
  if (v.cur != null && v.wave != null) cards.append(card(tr('Current', 'Strömung'), ...C.both.slow(v.cur), from(v.cdir, tr("towards", "nach"))));
  const ts = S.tides && C.nearest(S.tides.stations, p), td = ts && C.tide(ts.s, S.t);
  if (td) cards.append(card(tr('Tide', 'Gezeiten'), ...C.both.height(td.now), `${td.rising ? tr("rising", "steigt") : tr("falling", "fällt")} · ${ts.s.name}`));
  const ft = S.depth?.feet(p.lat, p.lon);
  if (ft > 0 && !onLand(p.lat, p.lon)) cards.append(card(tr('Water depth, about', 'Wassertiefe, etwa'), ...C.both.depth(ft), tr('from a 500 m grid, not for navigation', 'aus einem 500-m-Raster, nicht zum Navigieren')));
  out.push(el("h3", { textContent: tr(`Forecast for ${C.dayText(S.t)}, ${C.timeText(S.t)}`, `Vorhersage für ${C.dayText(S.t)}, ${C.timeText(S.t)}`) }), cards);
  if (td) out.push(el("p", { className: "note", textContent: tr("Next: ", "Als Nächstes: ") + td.next.map((x) => `${x.high ? tr("high water", "Hochwasser") : tr("low water", "Niedrigwasser")} ${C.timeText(x.t)} (${C.pair(C.both.height(x.h))})`).join(", ") + tr(". Above mean lower low water.", ". Über dem mittleren niedrigeren Niedrigwasser (MLLW).") }));
  const near = S.obs && (p.buoy ? { s: S.obs.stations.find((s) => s.id === p.buoy), nm: 0 } : null);
  const w1 = near?.s ? near : S.obs && C.nearest(S.obs.stations, p, (s) => s.wind != null), w2 = near?.s ? null : S.obs && C.nearest(S.obs.stations, p, (s) => s.wave != null);
  const live = el("div", { className: "cards" });
  const where = (x) => `${x.nm < 0.5 ? "" : C.both.far(x.nm)[0] + tr(" away · ", " entfernt · ")}${x.s.name}, ${C.age(Date.now() - Date.parse(x.s.time))}`;
  if (w1?.s?.wind != null) live.append(card(tr('Wind measured', 'Wind gemessen'), ...C.both.speed(w1.s.wind), `${from(w1.s.wdir)}${w1.s.gust == null ? "" : `, ${tr("gusts", "Böen")} ${C.pair(C.both.speed(w1.s.gust))}`} · ${where(w1)}`));
  const wv = w2 ?? w1;
  if (wv?.s?.wave != null) live.append(card(tr('Waves measured', 'Wellen gemessen'), ...C.both.height(wv.s.wave), `${wv.s.wper == null ? "" : num(wv.s.wper, wv.s.wper % 1 ? 1 : 0) + tr(" s apart · ", " s Abstand · ")}${where(wv)}`));
  const wt = near?.s ? near : S.obs && C.nearest(S.obs.stations, p, (s) => s.water != null);
  if (wt?.s?.water != null) live.append(card(tr('Water temperature', 'Wassertemperatur'), ...C.both.temp(wt.s.water), where(wt)));
  if (live.children.length) out.push(el("h3", { textContent: tr('Measured', 'Gemessen') }), live);
  if (hours.some((h) => h.v.wind != null)) out.push(el("h3", { textContent: tr('Wind and gusts, next 3 days', 'Wind und Böen, nächste 3 Tage') }), plot());
  const win = C.windows(hours);
  out.push(el("h3", { textContent: tr('Good daylight windows', 'Gute Zeiten bei Tageslicht') }));
  if (hours.some((h) => h.level)) out.push(win.length ? el("ul", {}, ...win.map((w) => el("li", { textContent: `${C.dayText(w.from)}, ${C.timeText(w.from)} ${tr("to", "bis")} ${C.timeText(w.to)}` }))) : el("p", { className: "note", textContent: tr('None of 3 hours or more in this forecast. Warnings count too.', 'Keine ab 3 Stunden in dieser Vorhersage. Warnungen zählen mit.') }));
  out.push(el("p", { className: "note", textContent: tr("All times are Pacific time. Goodsail helps with planning. It doesn't replace nautical charts, the official marine forecast or your own judgement. Wind close behind islands and inside harbours is less exact.", 'Alle Zeiten in pazifischer Zeit. Goodsail hilft beim Planen. Es ersetzt weder Seekarten noch den amtlichen Seewetterbericht noch dein eigenes Urteil. Wind dicht hinter Inseln und in Häfen ist ungenauer.') }));
  box.replaceChildren(...out); box.scrollTop = y;
}
const rule = (a, when, ships) => el("div", { className: "card rule" + (C.asks(a.k) ? " ask" : "") }, el("strong", { textContent: a.n }), ...(when ? [el("span", { textContent: when })] : []), el("p", { textContent: [ships, a.t].filter(Boolean).join(" ") }), ...(a.c ? [el("small", { textContent: a.c })] : []));
function plot() {
  const W = 372, H = 150, L = 30, R = 34, T = 8, Bm = 18, top = Math.max(30, S.limits.gust + 4, ...hours.map((h) => h.v.gust ?? 0)), x = (i) => L + (i / (hours.length - 1)) * (W - L - R), y = (v) => T + (1 - v / top) * (H - T - Bm);
  const line = (k) => hours.map((h, i) => (h.v[k] == null ? "" : `${i && hours[i - 1].v[k] != null ? "L" : "M"}${x(i).toFixed(1)} ${y(h.v[k]).toFixed(1)}`)).join("");
  let s = "";
  for (let v = 0; v <= top; v += 10) s += `<path d="M${L} ${y(v)}H${W - R}" stroke="var(--line)" stroke-width="1"/><text x="${L - 4}" y="${y(v) + 4}" text-anchor="end">${v}</text><text x="${W - R + 4}" y="${y(v) + 4}">${Math.round(v * C.KMH)}</text>`;
  hours.forEach((h, i) => { if (C.hourOf(h.t) === 0) s += `<path d="M${x(i)} ${T}V${H - Bm}" stroke="var(--line)" stroke-width="1"/>`; if (C.hourOf(h.t) === 12) s += `<text x="${x(i)}" y="${H - 4}" text-anchor="middle">${C.dayText(h.t).split(",")[0]}</text>`; });
  const n = (S.t - hours[0].t) / 36e5;
  s += `<path d="M${L} ${y(S.limits.wind)}H${W - R}" stroke="var(--bad)" stroke-width="1.5" stroke-dasharray="5 4"/><path d="${line("gust")}" stroke="var(--care)" stroke-dasharray="2 4"/><path d="${line("wind")}" stroke="var(--teal)" stroke-width="2.5"/><path d="M${x(n)} ${T}V${H - Bm}" stroke="var(--text)" stroke-width="1.5"/>`;
  const box = el("div", { className: "card" });
  box.innerHTML = `<svg class="plot" viewBox="0 0 ${W} ${H}" role="img" aria-label="${tr("Wind and gusts over the next three days", "Wind und Böen in den nächsten drei Tagen")}">${s}</svg><small>${tr("Left kn, right km/h. Solid: wind. Dotted: gusts. Dashed: your wind limit.", "Links kn, rechts km/h. Durchgezogen: Wind. Gepunktet: Böen. Gestrichelt: deine Windgrenze.")}</small>`;
  return box;
}

// ---- route check ---- the route stays on this device
let R = null, W = null; // the planned route, and what finds a way
const short = (p) => (/^\d/.test(p.name) ? tr('map spot', 'Punkt auf der Karte') : p.name), cap = (a) => a.join(", ").replace(/^./, (c) => c.toUpperCase());
const shown = () => (S.routing && S.leg != null && R?.now ? Math.min(last(), Math.round(R.now.legs[S.leg].t / 36e5) * 36e5) : S.t); // the hour on the map
const clock = (t, than) => (C.dayText(t) === C.dayText(than) ? "" : C.dayText(t).split(",")[0] + " ") + C.timeText(t);
const lasts = (h) => { const m = Math.round(h * 60); return m < 60 ? `${m} min` : `${Math.floor(m / 60)} h${m % 60 ? ` ${m % 60} min` : ""}`; };
function plan() {
  const { from: a, to: b, speed } = S.route; R = null; if (!S.fc || !a || !b || C.miles(a, b) < 0.3) return;
  W ??= new C.Way(ground, S.depth, S.geo.land.features, S.areas, S.chart?.dangers);
  const key = [a.lat, a.lon, b.lat, b.lon].join(); if (plan.key !== key) { plan.key = key; plan.way = W.find(a, b); plan.danger = { ...C.hazards(plan.way, ground, S.depth), passes: C.passes(plan.way, S.areas), rocks: S.chart ? C.dangers(plan.way, S.chart.dangers) : [] }; }
  const list = C.stops(plan.way, speed), warn = new Map(list.map((s) => [s, warningsAt(s, null)]));
  const at = (s, t) => ({ v: S.fc.at(S.fc.hour(t), s.lat, s.lon), warnings: warn.get(s).filter((w) => C.activeAt(w, t)) }), trip = (t) => C.voyage(list, t, S.fc.end, at, S.limits, plan.danger);
  const slots = []; for (let t = expired() ? S.fc.start : first(); t <= last(); t += 36e5) slots.push({ t, level: trip(t).level, day: C.daylight(t, a.lat, a.lon) });
  R = { way: plan.way, nm: C.long(plan.way), list, trip, slots, now: trip(S.t) };
}
const missing = () => (!S.route.from ? "from" : !S.route.to ? "to" : null);
function routing(on, set = {}) { S.routing = on; S.leg = null; play(false); if (on) { Object.assign(S.route, set); store.set("route", S.route); S.pick = missing(); } all(); if (on) view(); }
// Sets one end. After a tap on the map the view stays as it is, once there is a route.
function end(k, p, tapped) {
  if (!inArea(p.lat, p.lon)) return alert(tr('There is no forecast outside the dashed box.', 'Außerhalb des gestrichelten Rahmens gibt es keine Vorhersage.'));
  if (onLand(p.lat, p.lon)) return alert(tr('That spot is on land. Tap the water.', 'Dieser Punkt liegt an Land. Tippe auf das Wasser.'));
  S.route[k] = { name: p.name, lat: p.lat, lon: p.lon }; S.leg = null; S.pick = missing(); store.set("route", S.route); const had = R; all(); if (!tapped || !had) view();
}
function view() {
  if (!R || !ready) return; const x = R.way.map((p) => p.lon), y = R.way.map((p) => p.lat);
  map.fitBounds([[Math.min(...x), Math.min(...y)], [Math.max(...x), Math.max(...y)]], { padding: Object.fromEntries(Object.entries(room()).map(([k, v]) => [k, v + (k === "right" ? 68 : k === "left" ? 36 : 44)])), maxZoom: 11 });
}
function under(i) { S.leg = i; paintField(); moment(); drawOver(); if ($("#panel").classList.contains("open") || innerWidth >= 900) rest(); }
const entry = (p) => {
  const b = (t, f) => { const x = el("button", { textContent: t }); x.onclick = f; return x; }, home = store.get("home", null), same = (a) => a && a.lat === p.lat && a.lon === p.lon, here = { name: p.name, lat: p.lat, lon: p.lon }, { from: a, to: z } = S.route;
  return el("div", { className: "two" }, b(tr('Route from here', 'Route von hier'), () => routing(true, { from: here, to: same(z) ? null : z })), b(tr('Route to here', 'Route hierher'), () => routing(true, { to: here, from: same(a) ? null : a ?? (same(home) ? null : home) })));
};
function routeMoment() {
  const b = $("#badge"), n = Math.round((S.t - first()) / 36e5); $("#now").classList.toggle("idle", n === 0 && S.leg == null);
  if (!R || S.pick) {
    b.className = "l0"; b.textContent = "Route"; if (!R) $("#when").textContent = tr('Choose both ends first', 'Wähle zuerst Start und Ziel');
    return void ($("#why").textContent = !S.pick ? tr('Start and destination are the same spot.', 'Start und Ziel sind derselbe Punkt.') : tr(`Tap the ${S.pick === "from" ? "start" : "destination"} on the map, or open this panel and pick a place.`, `Tippe ${S.pick === "from" ? "den Start" : "das Ziel"} auf der Karte an, oder öffne diese Leiste und wähle einen Ort.`));
  }
  const v = R.now = R.trip(S.t), x = v.legs[S.leg] ?? v;
  b.className = "l" + x.level; b.textContent = `${MARK[x.level]} ${WORD[x.level]}`; $("#why").textContent = cap(x.why);
  if (expired()) { b.className = "l3"; b.textContent = tr('Forecast is over', 'Vorhersage ist zu Ende'); $("#why").textContent = tr('The saved forecast has ended. Update as soon as you have a connection.', 'Die gespeicherte Vorhersage ist abgelaufen. Aktualisiere, sobald du Verbindung hast.'); }
  $("#when").textContent = x === v ? `${tr("Leave", "Ab")} ${C.dayText(S.t).split(",")[0]} ${C.timeText(S.t)}, ${tr("arrive", "an")} ${clock(v.arrive, S.t)}` : `${clock(x.t, 0)} ${tr("under way", "unterwegs")}, ${C.pair(C.both.far(x.nm))}`;
  $("#time").setAttribute("aria-valuetext", `${$("#when").textContent}: ${WORD[x.level]}`);
}
function routeRest() {
  if (document.activeElement?.closest("#rest .pairin")) return $("#news").replaceChildren(...(R ? routeNews() : [])); // someone is typing the speed
  const box = $("#rest"), y = box.scrollTop, out = [], home = store.get("home", null), { from: a, to: z, speed } = S.route;
  const pick = (k, name) => {
    const own = S.route[k], list = [[tr('Tap on the map…', 'Auf der Karte antippen…'), "tap"], ...(home ? [[tr("Home spot: ", "Heimatort: ") + home.name, home]] : []), ...(S.me ? [[tr('My position', 'Meine Position'), { name: tr('My position', 'Meine Position'), ...S.me }]] : []), ...C.PLACES.map((p) => [p.name, p])], i = S.pick === k ? 0 : own ? list.findIndex(([, p]) => p.lat === own.lat && p.lon === own.lon) : -1;
    if (i < 0) list.unshift([own ? own.name : tr('Choose…', 'Wählen…'), own]); const s = el("select", {}, ...list.map(([t], n) => el("option", { value: n, textContent: t, selected: n === Math.max(0, i) }))); s.setAttribute("aria-label", name);
    s.onchange = () => { const p = list[s.value][1]; if (p === "tap") { S.pick = k; if (innerWidth < 900) $("#grip").click(); moment(); } else if (p) end(k, p); }; return el("label", { className: "end" }, el("span", { textContent: name }), s);
  };
  const swap = el("button", { textContent: "⇅" }); swap.setAttribute("aria-label", tr('Swap start and destination', 'Start und Ziel tauschen')); swap.onclick = () => routing(true, { from: z, to: a });
  const kn = el("input", { type: "number", min: 1, max: 40, step: 0.5, value: speed, inputMode: "decimal" }), km = el("input", { type: "number", min: 1, step: "any", value: (speed * C.KMH).toFixed(1), inputMode: "decimal" }); kn.setAttribute("aria-label", tr('Boat speed in kn', 'Bootsgeschwindigkeit in kn')); km.setAttribute("aria-label", tr('Boat speed in km/h', 'Bootsgeschwindigkeit in km/h'));
  const fast = (v) => { if (v >= 1 && v <= 40) { S.route.speed = v; S.leg = null; store.set("route", S.route); plan(); hours = R?.slots ?? hours; strip(); moment(); drawOver(); news(); } };
  kn.oninput = () => { km.value = (kn.value * C.KMH).toFixed(1); fast(+kn.value); }; km.oninput = () => { const v = Math.round((km.value / C.KMH) * 10) / 10; kn.value = v; fast(v); };
  out.push(el("div", { className: "ends" }, pick("from", "Start (A)"), pick("to", tr('Destination (B)', 'Ziel (B)')), swap), el("div", { className: "pairin" }, el("span", { textContent: tr('Boat speed', 'Bootstempo') }), kn, "kn", km, "km/h"));
  // Only this part is new after another speed, so the field being typed in stays.
  const part = el("div", { id: "news" }), news = () => part.replaceChildren(...(R ? routeNews() : [])); news(); box.replaceChildren(...out, part); box.scrollTop = y;
}
// Within 0.1 nm of the way, with how far along it they are.
const rocks = (list, done) => [el("div", { className: "card rule" }, ...list.slice(0, 12).map((r) => el("p", { textContent: `${tr(`${C.pair(C.both.far(r.nm - done))} on, ${C.pair(C.both.near(r.off))} to the ${r.right ? "right" : "left"}`, `Nach ${C.pair(C.both.far(r.nm - done))}, ${C.pair(C.both.near(r.off))} ${r.right ? "rechts" : "links"}`)}: ${r.m.name ? r.m.name + ", " : ""}${C.said(r.m).replace(/^./, (c) => (r.m.name && !german ? c.toLowerCase() : c))}` })), ...(list.length > 12 ? [el("small", { textContent: tr(`and ${list.length - 12} more, see the map`, `und ${list.length - 12} weitere, siehe Karte`) })] : []))];
function routeNews() {
  const v = R.now, out = [], day = (t) => `${C.dayText(t)}, ${C.timeText(t)}`, both = (x, f) => (x == null ? [tr('no data', 'keine Daten'), ""] : f(x));
  out.push(el("h3", { textContent: tr(`Leaving ${day(S.t)}`, `Abfahrt ${day(S.t)}`) }), el("div", { className: "cards" }, card(tr('Arrival', 'Ankunft'), clock(v.arrive, S.t), `${lasts(v.legs.at(-1).h)} ${tr("under way", "unterwegs")}`, C.dayText(v.arrive)), card(tr('Distance', 'Strecke'), ...C.both.far(R.nm), tr('round land, shallow water and closed areas', 'um Land, flaches Wasser und Sperrgebiete herum')), card(tr('Strongest wind', 'Stärkster Wind'), ...both(v.wind, C.both.speed), v.gust == null ? "" : `${tr("gusts", "Böen")} ${C.pair(C.both.speed(v.gust))}`), card(tr('Highest waves', 'Höchste Wellen'), ...both(v.wave, C.both.height))));
  if (v.ahead) out.push(el("p", { className: "note", textContent: tr(`The wind comes from ahead in ${v.ahead} of ${v.legs.length} hours. Tacking takes longer than shown here.`, `In ${v.ahead} von ${v.legs.length} Stunden kommt der Wind von vorn. Kreuzen dauert länger als hier gezeigt.`) }));
  const led = plan.danger.passes; if (led.length) out.push(el("h3", { textContent: tr('Lanes and restricted areas on the way', 'Fahrspuren und Sperrgebiete unterwegs') }), ...led.map((p) => { const t = (nm) => clock(S.t + (nm / S.route.speed) * 36e5, S.t), a = t(p.from), z = t(p.to); return rule(p.a, a === z ? `${tr("at", "um")} ${a}` : `${a} ${tr("to", "bis")} ${z}`, p.side && tr(`Ships come ${p.side}.`, `Schiffe kommen ${p.side}.`)); }));
  if (plan.danger.rocks.length) out.push(el("h3", { textContent: tr('Rocks and wrecks close to the way', 'Felsen und Wracks nahe am Weg') }), ...rocks(plan.danger.rocks, 0));
  const good = C.windows(R.slots, 1), b = C.best(R.slots, S.t), go = (t, text) => { const x = el("button", { textContent: text }); x.onclick = () => setTime(t); return x; };
  out.push(el("h3", { textContent: tr('When to leave', 'Wann losfahren') }));
  if (good.length) out.push(...good.slice(0, 6).map((w) => el("div", { className: "row" }, el("span", { textContent: `${C.dayText(w.from)}: ${C.timeText(w.from)}${w.to - w.from > 36e5 ? tr(" to ", " bis ") + C.timeText(w.to - 36e5) : ""}` }), go(w.from, tr('Leave ', 'Ab ') + C.timeText(w.from)))), el("p", { className: "note", textContent: tr('Good all the way and in daylight, for departures on the hour.', 'Durchgehend gut und bei Tageslicht, für Abfahrten zur vollen Stunde.') }));
  else out.push(el("p", { className: "note", textContent: tr('No departure in this forecast is good all the way in daylight.', 'Keine Abfahrt in dieser Vorhersage ist durchgehend gut bei Tageslicht.') }), ...(b.level !== 3 && b.t !== S.t ? [el("div", { className: "row" }, el("span", { textContent: `${tr("Best one", "Am besten")}: ${day(b.t)} (${german ? WORD[b.level] : WORD[b.level].toLowerCase()})` }), go(b.t, tr('Leave ', 'Ab ') + C.timeText(b.t)))] : []));
  out.push(el("h3", { textContent: tr('Under way', 'Unterwegs') }), el("div", { className: "legs" }, ...v.legs.map((l, i) => {
    const x = el("button", {}, el("b", { textContent: clock(l.t, S.t) }), el("i", { className: "l" + l.level, textContent: MARK[l.level] }), el("span", {}, el("span", { textContent: l.v.wind == null ? tr('No wind forecast', 'Keine Windvorhersage') : `Wind ${C.pair(C.both.speed(l.v.wind))}${l.v.wdir == null ? "" : tr(" from ", " aus ") + C.sector(l.v.wdir)}` }),
      el("small", { textContent: [C.pointOfSail(l.angle), l.v.gust != null && `${tr("gusts", "Böen")} ${C.pair(C.both.speed(l.v.gust))}`].filter(Boolean).join(", ") }), el("small", { textContent: [l.v.wave == null ? tr("no wave forecast", "keine Wellenvorhersage") : `${tr("waves", "Wellen")} ${C.pair(C.both.height(l.v.wave))}`, l.day ? "" : tr("dark", "dunkel")].filter(Boolean).join(", ") }), el("small", { textContent: i === v.legs.length - 1 ? tr('Arrival', 'Ankunft') : i ? `${tr("after", "nach")} ${C.pair(C.both.far(l.nm))}` : tr('Departure', 'Abfahrt') })));
    x.setAttribute("aria-pressed", S.leg === i); x.setAttribute("aria-label", `${clock(l.t, S.t)}: ${WORD[l.level]}, ${tr("show on the map", "auf der Karte zeigen")}`); x.onclick = () => { if (innerWidth < 900 && $("#panel").classList.contains("open")) $("#grip").click(); under(i); }; return x;
  })), el("p", { className: "note", textContent: tr("For planning only, not for navigation. The way is a rough one: round land, shallow water and closed areas, and across shipping lanes the short way. It keeps away from charted rocks and wrecks where it can, but it doesn't follow buoys and doesn't know other boats or closures announced by radio. Your boat speed is taken as constant, without current. All times are Pacific time.", 'Nur zum Planen, nicht zum Navigieren. Der Weg ist grob: um Land, flaches Wasser und Sperrgebiete herum und auf kurzem Weg über die Fahrspuren der Schiffe. Er hält möglichst Abstand zu kartierten Felsen und Wracks, folgt aber keinen Tonnen und kennt weder andere Boote noch Sperrungen, die über Funk angesagt werden. Dein Bootstempo gilt als gleichbleibend, ohne Strömung. Alle Zeiten in pazifischer Zeit.') }));
  return out;
}
// Where the hours lie on the screen; keeps the arrows off the line.
function drawnWay(labels) {
  const q = R.way.map((p) => map.project([p.lon, p.lat])), stops = [];
  for (let i = 1; i < q.length; i++) { const a = q[i - 1], b = q[i], n = Math.min(400, Math.ceil(Math.hypot(b.x - a.x, b.y - a.y) / 16)); for (let k = 0; k <= n; k++) { const x = a.x + ((b.x - a.x) * k) / n, y = a.y + ((b.y - a.y) * k) / n; labels.push([x - 6, y - 6, x + 6, y + 6]); } }
  const put = [], ends = [q[0], q.at(-1)]; R.now.legs.forEach((l, i) => { if (S.nav || !i || i === R.now.legs.length - 1) return; const p = map.project([l.lon, l.lat]); if (i === S.leg || ![...put, ...ends].some((o) => Math.hypot(o.x - p.x, o.y - p.y) < 24)) { put.push(p); labels.push([p.x - 12, p.y - 12, p.x + 12, p.y + 12]); stops.push({ x: p.x, y: p.y, l, i }); } });
  for (const p of ends) labels.push([p.x - 12, p.y - 38, p.x + 12, p.y]);
  const s = R.now.legs[S.leg]; return { q, stops, boat: s ? map.project([s.lon, s.lat]) : null };
}
function drawWay(g, { q, stops, boat }, ink) {
  const path = () => { g.beginPath(); q.forEach((p, i) => (i ? g.lineTo(p.x, p.y) : g.moveTo(p.x, p.y))); }; g.lineJoin = g.lineCap = "round"; path(); g.strokeStyle = "#fff"; g.lineWidth = 7; g.stroke(); path(); g.strokeStyle = "#0B1626"; g.lineWidth = 3; g.stroke();
  for (const { x, y, l, i } of stops) { g.beginPath(); g.arc(x, y, 10, 0, 7); g.fillStyle = ["#5A6778", "#147A4B", "#FFC542", "#B3261E"][l.level]; g.fill(); g.strokeStyle = "#fff"; g.lineWidth = 2; g.stroke(); g.font = "700 11px system-ui,sans-serif"; g.textAlign = "center"; g.textBaseline = "middle"; g.fillStyle = l.level === 2 ? ink : "#fff"; g.fillText(C.hourOf(l.t), x, y + 0.5); hits.push({ x, y, leg: i }); }
  if (boat) { g.beginPath(); g.arc(boat.x, boat.y, 16, 0, 7); g.strokeStyle = "#fff"; g.lineWidth = 6; g.stroke(); g.strokeStyle = ink; g.lineWidth = 3; g.stroke(); }
}
function pin(g, { x, y }, letter) {
  g.beginPath(); g.moveTo(x, y); g.lineTo(x - 8, y - 19); g.arc(x, y - 26, 11, Math.PI * 0.75, Math.PI * 0.25); g.closePath(); g.fillStyle = "#0B7A6F"; g.strokeStyle = "#fff"; g.lineWidth = 2; g.lineJoin = "round"; g.fill(); g.stroke();
  g.font = "800 13px system-ui,sans-serif"; g.textAlign = "center"; g.textBaseline = "middle"; g.fillStyle = "#fff"; g.fillText(letter, x, y - 25.5);
}

// ---- navigation ---- follows the planned way; the position never leaves this device
const nmText = (nm) => C.pair(C.both.far(nm)), deg = (d) => `${Math.round(d) % 360}°`, pace = () => (S.fix?.kn >= 1 ? S.fix.kn : S.route.speed);
let lock = null; const wake = async () => { try { lock = await navigator.wakeLock?.request("screen"); } catch { /* not allowed, the screen may go dark */ } };
function navigate(on) {
  if (on && !navigator.geolocation) return alert(tr("This browser can't tell your position.", 'Dieser Browser kann deine Position nicht bestimmen.'));
  S.nav = on; S.hold = false; S.leg = null; play(false); store.set("nav", on ? Date.now() : 0); if ($("#panel").classList.contains("open") && innerWidth < 900) $("#grip").click();
  if (on) { S.t = first(); compass(); wake(); away(); follow = true; locate(); } else { lock?.release().catch(() => {}); lock = null; away(); if (S.me) locate(); }
  all(); if (!on) view();
}
// From here to the same destination.
function reroute() {
  if (!S.me || C.miles(S.me, S.route.to) < 0.3) return; if (!inArea(S.me.lat, S.me.lon)) return alert(tr('There is no forecast outside the dashed box.', 'Außerhalb des gestrichelten Rahmens gibt es keine Vorhersage.'));
  S.route.from = { name: tr('My position', 'Meine Position'), ...S.me }; store.set("route", S.route); S.hold = false; all(); centre();
}
function centre(zoom = map.getZoom()) { const r = room(); map.easeTo({ center: [S.me.lon, S.me.lat], zoom, offset: [(r.left - r.right) / 2, (r.top - r.bottom) / 2], duration: 600 }); }
const old = () => S.fix && Date.now() - S.fix.t > 6e4;
function navMoment() {
  const b = $("#badge"), g = S.me && R ? C.guide(R.way, S.me) : null, go = $("#go"); b.className = "l9"; go.textContent = tr('New route', 'Neue Route'); go.setAttribute("aria-label", tr('New route from my position', 'Neue Route ab meiner Position')); go.hidden = !g || g.off < 0.2 || g.arrived;
  if (!g) { b.textContent = "…"; $("#why").textContent = tr('Looking for your position…', 'Suche deine Position…'); $("#when").textContent = ""; return; }
  b.textContent = g.arrived ? tr('Arrived', 'Angekommen') : `${tr(tr('Steer', 'Steuern'), "Steuere")} ${deg(g.steer)} ${C.sector(g.steer)}`;
  $("#why").textContent = cap([...(old() ? [tr(`the position is from ${C.age(Date.now() - S.fix.t)}`, `Position ist ${C.age(Date.now() - S.fix.t)} bestimmt`)] : []), ...(C.crosses(S.me, g.aim, ground) ? [tr('land lies on the straight line to the route', 'auf der geraden Linie zur Route liegt Land')] : []), ...C.advice(g, old() ? null : S.fix?.kn, S.fix?.cog, plan.danger.passes, S.chart && !old() ? C.ahead(S.me, S.fix?.kn >= 1 ? S.fix.cog : null, S.chart.dangers) : null)]);
  const kn = S.fix?.kn, eta = Date.now() + (g.left / pace()) * 36e5;
  $("#when").replaceChildren(el("span", { textContent: kn == null ? tr('Speed unknown', 'Tempo unbekannt') : C.pair(C.both.slow(kn)) }), el("span", { textContent: g.arrived ? "" : `${nmText(g.left)}, ${tr("arrive", "an")} ${clock(eta, Date.now())}` }));
}
let ahead = null;
function navRest() {
  const box = $("#rest"), y = box.scrollTop, out = [];
  if (!S.me || !R) return box.replaceChildren();
  const g = C.guide(R.way, S.me), v = S.fix ?? {}, now = Date.now(), at = (nm) => clock(now + ((nm - g.nm) / pace()) * 36e5, now), cards = el("div", { className: "cards" });
  cards.append(card(tr('Steer', 'Steuern'), `${deg(g.steer)} ${C.sector(g.steer)}`, `${deg(g.steer - C.declination(S.me.lat, S.me.lon) + 360)} ${tr("on a magnetic compass", "auf dem Magnetkompass")}`), card(tr('Your course', 'Dein Kurs'), v.cog == null ? "–" : `${deg(v.cog)} ${C.sector(v.cog)}`, v.cog == null ? tr('from 1 kn on', 'ab 1 kn') : tr('over ground', 'über Grund')),
    card(tr('Speed', 'Tempo'), ...(v.kn == null ? ["–"] : C.both.slow(v.kn)), tr('over ground', 'über Grund')), card(tr('Still to go', 'Noch'), ...C.both.far(g.left)), card(tr('Arrival', 'Ankunft'), clock(now + (g.left / pace()) * 36e5, now), `in ${lasts(g.left / pace())}`, v.kn >= 1 ? tr('at your speed now', 'bei deinem jetzigen Tempo') : tr('at the planned boat speed', 'beim geplanten Bootstempo')), card(tr('Beside the route', 'Neben der Route'), ...C.both.far(g.off), g.off < 0.05 ? "" : g.right ? tr('on its right side', 'rechts davon') : tr('on its left side', 'links davon')));
  if (g.turn) cards.append(card(tr('Next turn', 'Nächste Kursänderung'), ...C.both.far(g.turn.nm), `${g.turn.by < 0 ? tr("left", "links") : tr("right", "rechts")} ${tr("to", "auf")} ${deg(g.turn.to)}`));
  // The rest of the trip with the forecast, once a minute.
  const key = `${Math.floor(now / 6e4)} ${g.i} ${S.fc.made}`; if (ahead?.key !== key) ahead = { key, v: g.arrived ? null : C.voyage(C.stops([S.me, ...R.way.slice(g.i)], pace()), now, S.fc.end, (s, t) => ({ v: S.fc.at(S.fc.hour(t), s.lat, s.lon), warnings: warningsAt(s, t) }), S.limits) };
  out.push(el("h3", { textContent: tr('Now', 'Jetzt') }), cards); const w = ahead.v;
  if (w) out.push(el("h3", { textContent: tr('Forecast for the rest of the trip', 'Vorhersage für den Rest der Fahrt') }), el("p", { className: "l" + w.level }, el("b", { textContent: `${MARK[w.level]} ${WORD[w.level]}` })), el("p", { className: "note", textContent: cap(w.why) + "." }));
  const led = plan.danger.passes.filter((p) => p.to > g.nm); if (led.length) out.push(el("h3", { textContent: tr('Lanes and restricted areas ahead', 'Fahrspuren und Sperrgebiete voraus') }), ...led.map((p) => rule(p.a, p.from <= g.nm ? tr('you are in it', 'du bist darin') : `${tr("about", "etwa")} ${at(p.from)}, in ${nmText(p.from - g.nm)}`, p.side && tr(`Ships come ${p.side}.`, `Schiffe kommen ${p.side}.`))));
  out.push(el("p", { className: "note", textContent: tr("A help, not a chart plotter: the way doesn't follow buoys, not every rock is charted, and it knows no other boats. Keep a lookout and use the nautical chart. Directions are true, not magnetic. Keep this page open: in the background or with the screen off, a website gets no position.", 'Eine Hilfe, kein Kartenplotter: Der Weg folgt keinen Tonnen, nicht jeder Felsen ist kartiert, und andere Boote kennt er nicht. Halte Ausguck und benutze die Seekarte. Richtungen sind rechtweisend, nicht magnetisch. Lass diese Seite offen: Im Hintergrund oder bei ausgeschaltetem Bildschirm bekommt eine Website keine Position.') }));
  box.replaceChildren(...out); box.scrollTop = y;
}
function drawAim(g, ink) {
  const { aim, arrived } = C.guide(R.way, S.me); if (arrived) return; const a = map.project([S.me.lon, S.me.lat]), b = map.project([aim.lon, aim.lat]), f = Math.min(1, 6000 / (Math.hypot(b.x - a.x, b.y - a.y) || 1)), path = () => { g.beginPath(); g.moveTo(a.x, a.y); g.lineTo(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f); };
  g.save(); g.lineCap = "round"; g.setLineDash([2, 9]); path(); g.strokeStyle = "#fff"; g.lineWidth = 8; g.stroke(); path(); g.strokeStyle = "#1769E0"; g.lineWidth = 4.5; g.stroke(); g.restore();
  g.beginPath(); g.arc(b.x, b.y, 7, 0, 7); g.fillStyle = "#fff"; g.fill(); g.strokeStyle = "#1769E0"; g.lineWidth = 4; g.stroke();
}
// ---- where the boat has been ---- a red line, kept for 7 days
let kept = 0; const keep = () => { kept = Date.now(); store.set("track", S.track); };
function mark(acc) {
  const last = S.track.at(-1); if (!C.moved(last, S.me, acc)) return; S.track.push([+S.me.lat.toFixed(5), +S.me.lon.toFixed(5), Math.round(Date.now() / 1000)]);
  if (S.track.length > 20000) S.track.splice(0, 1000); if (Date.now() - kept > 2e4) keep();
}
function drawTrail(g) {
  const o = map.project([0, 0]), k = map.project([1, 0]).x - o.x, r = (k * 180) / Math.PI, p = S.track, path = new Path2D(); let x0, y0, open = false; if (!p.length) return;
  for (let i = 0; i < p.length; i++) { const x = o.x + p[i][1] * k, y = o.y - my(p[i][0]) * r; if (!i || !C.joined(p[i - 1], p[i])) { if (open) path.lineTo(x0, y0); path.moveTo(x, y); open = true; } else if (i < p.length - 1 && Math.abs(x - x0) + Math.abs(y - y0) < 2) continue; else path.lineTo(x, y); x0 = x; y0 = y; }
  if (S.me && S.fix && C.joined(p.at(-1), [S.me.lat, S.me.lon, S.fix.t / 1000])) { const q = map.project([S.me.lon, S.me.lat]); path.lineTo(q.x, q.y); }
  g.save(); g.lineJoin = g.lineCap = "round"; g.strokeStyle = "#fff"; g.lineWidth = 6; g.stroke(path); g.strokeStyle = "#E0141E"; g.lineWidth = 3.5; g.stroke(path); g.restore();
}

// ---- controls ----
function seg(box, items, key, done) {
  box.replaceChildren(...items.map(([k, label]) => {
    const b = el("button", { textContent: label, type: "button" }); b.setAttribute("role", "radio"); b.setAttribute("aria-checked", S[key] === k);
    b.onclick = () => { S[key] = k; store.set(key, k); seg(box, items, key, done); done(); }; return b;
  }));
}
function legend() {
  const s = SCALES[S.layer], d = s.d ?? 0;
  if (innerWidth < 900) { // one flat line, each number at the left end of its colour
    const cell = (a, c, b) => { const i = el("i"); if (c) i.style.background = c; return el("div", {}, el("span", { textContent: a }), i, el("span", { textContent: b })); };
    return $("#legend").replaceChildren(cell(s.unit[0], "", s.unit[1]), ...s.steps.map(([v, c]) => cell(`${german ? String(v).replace(".", ",") : v}${v === s.steps.at(-1)[0] ? "+" : ""}`, c, num(v * s.f, d))));
  }
  const g = el("div", {}, el("i"), el("span", { textContent: s.unit[0] }), el("span", { textContent: s.unit[1] }));
  for (const [v, c] of [...s.steps].reverse()) { const i = el("i"); i.style.background = c; g.append(i, el("span", { textContent: `${german ? String(v).replace(".", ",") : v}${v === s.steps.at(-1)[0] ? "+" : ""}` }), el("span", { textContent: num(v * s.f, d) })); }
  $("#legend").replaceChildren(g);
}
function setTime(t, light) {
  S.leg = null; S.t = Math.min(last(), Math.max(expired() ? S.fc.start : first(), t)); $("#time").value = Math.round((S.t - hours[0].t) / 36e5);
  paintField(); moment(); if (!light) rest();
}
function play(on) {
  clearInterval(S.playing); S.playing = 0;
  if (on) S.playing = setInterval(() => S.routing && R ? under(((S.leg ?? -1) + 1) % R.now.legs.length) : setTime(S.t + 36e5 > last() ? first() : S.t + 36e5, !$("#panel").classList.contains("open") && innerWidth < 900), 700);
  $("#play").innerHTML = S.playing ? ICON.stop : ICON.play; $("#play").setAttribute("aria-label", S.playing ? tr("Stop", "Anhalten") : tr("Play the forecast", "Vorhersage abspielen"));
}
let low = 170; // how much of the map the panel covers on phones
function sheet() { const h = Math.min($("#panel").offsetHeight, 330); document.documentElement.style.setProperty("--sheet", h + "px"); if (h !== low) { low = h; if (ready) drawOver(); } }
function ageLine() {
  const a = $("#age"); a.className = "";
  if (S.busy) return void (a.textContent = tr('Updating…', 'Aktualisiert…'));
  if (!S.fc) return void (a.textContent = S.failed ? tr('No connection and nothing saved yet', 'Keine Verbindung und noch nichts gespeichert') : tr('Loading…', 'Lädt…'));
  const m = Date.now() - S.fc.made, old = m > 15 * 36e5;
  a.textContent = `${S.failed ? tr("Offline · forecast from", "Offline · Vorhersage") : tr("Forecast from", "Vorhersage")} ${german ? C.age(m).replace("gerade eben", "von gerade eben") : C.age(m)}${old ? tr(", outdated", ", veraltet") : ""}`; a.className = old ? "old" : "";
}

// ---- data: saved copy first, then the server ----
const API = ["forecast.bin", "obs.json", "warnings.json", "tides.json"];
async function take(name, res) {
  if (name === "forecast.bin") S.fc = new C.Forecast(await res.arrayBuffer());
  else S[name.split(".")[0]] = await res.json();
}
async function saved() {
  try { const c = await caches.open("data"); await Promise.all(API.map(async (n) => { const r = await c.match("/api/" + n); if (r) await take(n, r); })); } catch { /* nothing saved */ }
}
/** What the update is doing, then what came of it: only for whoever pressed the button. */
let leaving = 0, asked = false, tell = () => {};
function notice(title, text, part, kind = "", stay = kind === "bad" ? 7000 : 5000) {
  const n = $("#notice"); clearTimeout(leaving); n.hidden = false; n.className = kind; n.querySelector("b").textContent = title; n.querySelector("span").textContent = text;
  const p = n.querySelector("progress"); p.hidden = part == null; if (part != null) p.value = part; else leaving = setTimeout(() => { n.hidden = true; }, stay);
}
const WHAT = { "forecast.bin": tr("wind, waves and current", "Wind, Wellen und Strömung"), "obs.json": tr("buoy readings", "Messwerte der Bojen"), "warnings.json": tr("warnings", "Warnungen"), "tides.json": tr("tides", "Gezeiten") };
async function update(press = false) {
  asked ||= press; if (S.busy) return tell();
  S.busy = true; $("#update").classList.add("busy"); ageLine();
  let ok = 0; const before = S.fc?.made, open = new Set(API); tell = () => { const x = (API.length - open.size) / API.length; $("#update").style.setProperty("--part", x); if (asked) notice(tr('Updating the forecast', 'Vorhersage wird aktualisiert'), open.size ? tr("Getting ", "Lädt: ") + [...open].map((n) => WHAT[n]).join(", ") : "", Math.max(x, 0.03)); };
  tell();
  await Promise.all(API.map(async (n) => {
    try {
      const r = await fetch("/api/" + n, { signal: AbortSignal.timeout(45000), cache: "no-cache" });
      if (!r.ok) throw 0;
      const copy = r.clone(); await take(n, r); ok++;
      try { await (await caches.open("data")).put("/api/" + n, copy); } catch { /* no room */ }
    } catch { /* keep the saved one */ }
    open.delete(n); tell();
  }));
  S.busy = false; S.failed = ok < API.length; $("#update").classList.remove("busy"); all();
  if (!asked) return; asked = false;
  const age = S.fc && C.age(Date.now() - S.fc.made);
  if (S.failed) notice(tr("Couldn't update everything", 'Nicht alles aktualisiert'), S.fc ? tr(`The saved forecast stays, from ${age}.`, `Die gespeicherte Vorhersage bleibt, erstellt ${age}.`) : tr('No connection, and nothing is saved yet.', 'Keine Verbindung, und noch ist nichts gespeichert.'), null, "bad");
  else if (S.fc.made !== before) notice(tr('New forecast', 'Neue Vorhersage'), tr(`Made ${age}. Buoys, warnings and tides are fresh.`, `Erstellt ${age}. Bojen, Warnungen und Gezeiten sind frisch.`), null, "good");
  else notice(tr('Up to date', 'Auf dem neuesten Stand'), tr(`No newer forecast yet, this one was made ${age}. Buoys, warnings and tides are fresh.`, `Noch keine neuere Vorhersage, diese wurde ${age} erstellt. Bojen, Warnungen und Gezeiten sind frisch.`), null, "good");
}
function all() {
  ageLine(); if (!S.fc) return;
  if (S.t == null || S.t < first() || S.t > last()) S.t = expired() ? S.fc.start : first();
  if (S.leg != null && S.leg >= (R?.list.length ?? 0)) S.leg = null;
  panel(); paintField(); if (ready) drawOver(); sheet();
}

// ---- settings ----
// The symbols of the map with their meaning.
const KEY = [["red", tr("Keep on your right coming in", "Einlaufend rechts lassen")], ["green", tr("Keep on your left coming in", "Einlaufend links lassen")], ["safe", tr("Safe water, harbour approach", "Sicheres Wasser, Ansteuerung")], ["yellow", tr("Special mark", "Sonderzeichen")], ["white", tr("Warning or rule", "Warnung oder Vorschrift")], ["redday", tr("Red beacon", "Rote Bake")], ["greenday", tr("Green beacon", "Grüne Bake")], ["light", tr("Lighthouse", "Leuchtturm")], ["lamp", tr("Light", "Leuchtfeuer")], ["rock", tr("Rock", "Felsen")], ["rockunder", tr("Rock under water", "Felsen unter Wasser")], ["wreck", tr("Wreck", "Wrack")], ["obstruction", tr("Obstruction", "Hindernis")], ["pile", tr("Pile", "Pfahl")], ["mooring", tr("Mooring buoy", "Festmachertonne")], ["anchor", tr("Anchorage", "Ankerplatz")], ["kelp", tr("Kelp", "Seetang")], ["bridge", tr("Bridge or power line", "Brücke oder Stromleitung")]];
function key() {
  if (!S.chart) return ""; const box = el("div", { className: "key" });
  for (const [icon, name] of KEY) { const c = el("canvas", { width: 80, height: 80 }), g = c.getContext("2d"); g.scale(2, 2); symbol(g, 20, /day|red|green|safe|yellow|white/.test(icon) ? 26 : 20, { icon }); box.append(el("span", {}, c, name)); }
  return box;
}
// The same page as in the owner's other apps: groups on cards, language and appearance first, the version last.
const group = (title, ...kids) => el("section", { className: "group" }, el("h3", { textContent: title }), el("div", { className: "card" }, ...kids.filter(Boolean)));
const note = (textContent) => el("p", { className: "note", textContent });
function choice(title, options, now, done) {
  const box = el("div", { className: "seg" }); box.setAttribute("role", "radiogroup"); box.setAttribute("aria-label", title);
  box.append(...options.map(([v, textContent]) => { const b = el("button", { type: "button", textContent }); b.setAttribute("role", "radio"); b.setAttribute("aria-checked", v === now); b.onclick = () => { for (const x of box.children) x.setAttribute("aria-checked", x === b); done(v); }; return b; }));
  return el("div", { className: "choice" }, el("span", { textContent: title }), box);
}
const tick = (title, under, on, done) => { const i = el("input", { type: "checkbox", checked: on }); i.onchange = () => done(i.checked); return el("label", { className: "check" }, el("span", {}, el("b", { textContent: title }), ...(under ? [el("small", { textContent: under })] : [])), i); };
async function setup() {
  const out = [], put = (k, v) => { S[k] = v; store.set(k, v); };
  out.push(group(tr("General", "Allgemein"),
    choice(tr("Language", "Sprache"), [["", tr("Automatic", "Automatisch")], ["en", "English"], ["de", "Deutsch"]], store.get("lang", ""), (v) => { store.set("lang", v); try { sessionStorage.setItem("settings", 1); } catch { /* not kept */ } location.reload(); }),
    choice(tr("Appearance", "Darstellung"), [["auto", tr("Automatic", "Automatisch")], ["light", tr("Light", "Hell")], ["dark", tr("Dark", "Dunkel")]], S.theme, (v) => { put("theme", v); look(); restyle(); all(); })));
  const pairs = [["wind", "Wind", "kn", "km/h", C.KMH, 1], ["gust", tr("Gusts", "Böen"), "kn", "km/h", C.KMH, 1], ["wave", tr("Waves", "Wellen"), "ft", "m", C.M, 0.5]].map(([k, name, a, b, f, st]) => {
    const i = el("input", { type: "number", min: 1, step: st, value: S.limits[k], inputMode: "decimal" }), m = el("input", { type: "number", min: 0.1, step: "any", value: (S.limits[k] * f).toFixed(k === "wave" ? 1 : 0), inputMode: "decimal" });
    i.setAttribute("aria-label", `${name} in ${a}`); m.setAttribute("aria-label", `${name} in ${b}`);
    const set = (v) => { if (v > 0 && v < 100) { S.limits[k] = v; store.set("limits", S.limits); all(); } };
    i.oninput = () => { m.value = (i.value * f).toFixed(k === "wave" ? 1 : 0); set(+i.value); }; m.oninput = () => { const v = Math.round((m.value / f) * 10) / 10; i.value = v; set(v); };
    return el("div", { className: "pairin" }, el("span", { textContent: name }), i, a, m, b);
  });
  const reset = el("button", { type: "button", textContent: tr("Back to the standard limits", "Zurück zu den Standardgrenzen") }); reset.onclick = () => { S.limits = { ...C.LIMITS }; store.set("limits", S.limits); setup(); all(); };
  out.push(group(tr("My limits", "Meine Grenzen"), note(tr("Conditions are bad from these values on, and caution from three quarters of them.", "Ab diesen Werten gelten die Bedingungen als schlecht, ab drei Vierteln davon heißt es Vorsicht.")), ...pairs, reset));
  const wipe = el("button", { type: "button", textContent: tr("Delete the red line", "Rote Linie löschen"), disabled: !S.track.length }); wipe.onclick = () => { S.track = []; keep(); setup(); drawOver(); };
  const all = C.trips(S.track).reverse(), file = (list, name, label) => { const b = el("button", { type: "button", textContent: label }); b.onclick = () => { const a = el("a", { href: URL.createObjectURL(new Blob([C.gpx(list)], { type: "application/gpx+xml" })), download: `goodsail-${name}.gpx` }); document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 6e4); }; return b; };
  const files = all.length ? [el("details", { className: "files" }, el("summary", { textContent: tr("Save the red line as a file (GPX)", "Rote Linie als Datei speichern (GPX)") }), note(tr("To keep a trip for longer. OpenCPN, Google Earth and many sports apps open the file. It contains your positions with times.", "Um eine Fahrt länger zu behalten. OpenCPN, Google Earth und viele Sport-Apps öffnen die Datei. Sie enthält deine Positionen mit Uhrzeit.")),
    ...all.map((t) => file([t], t.day, `${t.title} · ${C.pair(C.both.far(t.nm))}`)), ...(all.length > 1 ? [file([...all].reverse(), `${all.at(-1).day}_${all[0].day}`, tr("Everything in one file", "Alles in einer Datei"))] : []))] : [];
  const symbols = el("details", {}, el("summary", { textContent: tr("What the symbols mean", "Was die Zeichen bedeuten") }), key());
  out.push(group(tr("Map", "Karte"),
    tick(tr("Shipping lanes and restricted areas", "Fahrspuren und Sperrgebiete"), tr("Arrows: where the ships go. Hatched: only with permission. Dashed: may be closed, ask first. Dotted: passing is fine. Black squares: oil platforms. The nautical chart shows its own. The route check always knows them.", "Pfeile: Fahrtrichtung der Schiffe. Schraffiert: nur mit Erlaubnis. Gestrichelt: kann gesperrt sein, erst fragen. Gepunktet: Durchfahren erlaubt. Schwarze Quadrate: Ölplattformen. Die Seekarte zeigt ihre eigenen. Die Routenprüfung kennt sie immer."), S.lanes, (v) => { put("lanes", v); drawOver(); }),
    tick(tr("Buoys, lights, rocks and depths", "Tonnen, Leuchtfeuer, Felsen und Tiefen"), tr("As on a sea chart; the closer you zoom in, the more there is. Tap a symbol to read what it means. Depths are at low tide.", "Wie auf einer Seekarte; je näher du zoomst, desto mehr erscheint. Tippe auf ein Zeichen, um zu lesen, was es bedeutet. Tiefen gelten bei Niedrigwasser."), S.marks, (v) => { put("marks", v); restyle(); drawOver(); }), symbols,
    tick(tr("Where I have been (red line)", "Wo ich war (rote Linie)"), tr("Drawn while your position is shown and this page is open. Kept for 7 days, only on this device.", "Wird gezeichnet, solange deine Position gezeigt wird und diese Seite offen ist. Bleibt 7 Tage, nur auf diesem Gerät."), S.trail, (v) => { put("trail", v); drawOver(); }), ...files, wipe));
  const build = await caches.keys().then((k) => k.find((x) => x.startsWith("shell-"))?.slice(6, 14)).catch(() => null);
  const until = S.fc && `${C.dayText(S.fc.end)}, ${C.timeText(S.fc.end)}`;
  out.push(group("Offline", note(S.fc ? tr(`Saved: simple map, depths and the forecast until ${until}. Buoys, tides and warnings are saved as of the last update.`, `Gespeichert: einfache Karte, Tiefen und die Vorhersage bis ${until}. Bojen, Gezeiten und Warnungen auf dem Stand der letzten Aktualisierung.`) : tr("Nothing saved yet.", "Noch nichts gespeichert.")), await chartBox()));
  const run = S.fc?.head.runs ?? {}, t = (x) => (x ? `${C.dayText(Date.parse(x))}, ${C.timeText(Date.parse(x))}` : tr("not available", "nicht verfügbar"));
  out.push(group(tr("Where the data comes from", "Woher die Daten kommen"), el("ul", {}, ...[tr(`Wind: NOAA HRRR (${t(run.wind)}), after 48 h NBM (${t(run.wind_later)})`, `Wind: NOAA HRRR (${t(run.wind)}), nach 48 h NBM (${t(run.wind_later)})`),
    tr(`Waves: NOAA coastal wave models (${t(run.waves_lox)} and ${t(run.waves_sgx)}), further out GFS wave (${t(run.waves)})`, `Wellen: Küstenmodelle der NOAA (${t(run.waves_lox)} und ${t(run.waves_sgx)}), weiter draußen GFS Wave (${t(run.waves)})`),
    tr(`Currents: NOAA West Coast model (${t(run.currents)})`, `Strömung: Westküstenmodell der NOAA (${t(run.currents)})`),
    tr("Measurements: National Data Buoy Center. Tides: NOAA CO-OPS. Warnings: National Weather Service", "Messwerte: National Data Buoy Center. Gezeiten: NOAA CO-OPS. Warnungen: National Weather Service"),
    tr("Shipping lanes and restricted areas: NOAA charts and federal rules (33 CFR) of December 2026. New closures are only in the Local Notice to Mariners and on VHF 16", "Fahrspuren und Sperrgebiete: NOAA-Karten und US-Vorschriften (33 CFR) vom Dezember 2026. Neue Sperrungen stehen nur in der Local Notice to Mariners und kommen auf UKW 16"),
    tr(`Buoys, lights, rocks, wrecks and soundings: NOAA electronic charts of ${S.chart.made}. Buoys can be moved: the Local Notice to Mariners has the latest`, `Tonnen, Leuchtfeuer, Felsen, Wracks und Lotungen: elektronische Karten der NOAA vom ${S.chart.made}. Tonnen können verlegt werden: Aktuelles steht in der Local Notice to Mariners`),
    tr("Depths of the grid: NOAA NCEI. Coastline: OpenStreetMap contributors", "Tiefen des Rasters: NOAA NCEI. Küstenlinie: OpenStreetMap-Mitwirkende")].map((x) => el("li", { className: "note", textContent: x }))),
    note(tr("Your position, compass, red line, home spot and limits stay on this device.", "Deine Position, der Kompass, die rote Linie, dein Heimatort und deine Grenzen bleiben auf diesem Gerät."))));
  $("#setup").replaceChildren(...out, el("p", { className: "note end-note", textContent: ["Goodsail", build].filter(Boolean).join(" · ") }));
}
let loading = null;
async function chartBox() {
  const box = el("div", { className: "card" }), draw = async () => {
    const c = await caches.open("chart"), idx = await (async () => { try { const r = await fetch("/chart/index.json", { signal: AbortSignal.timeout(8000) }); if (r.ok) return await r.json(); } catch { /* offline */ } return null; })();
    const done = await c.match("/chart/index.json").then((r) => r?.json()).catch(() => null);
    const kids = [el("h4", { textContent: tr('Nautical chart', 'Seekarte') })];
    if (loading) kids.push(loading);
    else if (done) {
      kids.push(el("p", { textContent: tr(`Saved on this device (${Math.round(done.bytes / 1e6)} MB, chart of ${done.made}).`, `Auf diesem Gerät gespeichert (${Math.round(done.bytes / 1e6)} MB, Karte vom ${done.made}).`) }));
      const b = el("button", { textContent: tr('Remove', 'Entfernen') }); b.onclick = async () => { await caches.delete("chart"); draw(); }; kids.push(b);
    } else if (idx) {
      const b = el("button", { className: "main", textContent: tr(`Download for offline use (${Math.round(idx.bytes / 1e6)} MB)`, `Für offline laden (${Math.round(idx.bytes / 1e6)} MB)`) });
      b.onclick = () => download(idx, box, draw); kids.push(b, el("small", { textContent: tr('The most detailed harbour views still need a connection.', 'Die genauesten Hafenansichten brauchen weiter eine Verbindung.') }));
    } else kids.push(el("p", { className: "note", textContent: navigator.onLine ? tr("The offline chart isn't ready on the server yet.", 'Die Offline-Karte ist auf dem Server noch nicht fertig.') : tr('Connect once to download the chart.', 'Verbinde dich einmal, um die Karte zu laden.') }));
    box.replaceChildren(...kids);
  };
  await draw(); return box;
}
async function download(idx, box, draw) {
  navigator.storage?.persist?.();
  const bar = el("progress", { max: idx.tiles.length, value: 0 }); loading = bar; box.replaceChildren(el("h4", { textContent: tr('Nautical chart', 'Seekarte') }), bar);
  const c = await caches.open("chart"), todo = [...idx.tiles]; let bad = 0;
  await Promise.all(Array.from({ length: 6 }, async () => {
    for (let k; (k = todo.pop()); bar.value++) { const u = `/chart/${k}.webp`; try { if (!(await c.match(u))) { const r = await fetch(u); if (!r.ok) throw 0; await c.put(u, r); } } catch { bad++; } }
  }));
  loading = null;
  if (!bad) await c.put("/chart/index.json", new Response(JSON.stringify({ ...idx, tiles: [] })));
  await draw(); if (bad) box.append(el("p", { className: "l3", textContent: tr(`${bad} pieces are missing. Tap download again to continue.`, `${bad} Teile fehlen. Tippe noch einmal auf Laden, um weiterzumachen.`) }));
}

// ---- start ----
seg($("#layers"), LAYERS, "layer", () => { legend(); paintField(); drawOver(); });
const BASES = [["simple", tr('Simple', 'Einfach')], ["chart", tr('Nautical', 'Seekarte')], ["photo", tr('Satellite', 'Satellit')]], bases = () => { seg($("#bases"), BASES, "base", () => { restyle(); $("#base").value = S.base; }); $("#base").value = S.base; };
$("#base").replaceChildren(...BASES.map(([value, textContent]) => el("option", { value, textContent }))); bases();
$("#base").onchange = () => { S.base = $("#base").value; store.set("base", S.base); bases(); restyle(); };
legend(); play(false);
$("#update").onclick = () => update(true);
const settings = async () => { await setup(); $("#settings").showModal(); $("#settings").scrollTop = 0; };
$("#more").onclick = settings; $("#rule").onclick = () => measure(!S.rule);
addEventListener("keydown", (e) => { if (e.key === "Escape" && S.rule && !$("#settings").open) measure(false); });
$("#grip").onclick = () => { const o = $("#panel").classList.toggle("open"); $("#grip").setAttribute("aria-expanded", o); if (o) rest(); sheet(); };
let y0 = null;
$("#top").addEventListener("touchstart", (e) => { y0 = e.target.id === "time" ? null : e.touches[0].clientY; }, { passive: true });
$("#top").addEventListener("touchend", (e) => { if (y0 == null) return; const d = e.changedTouches[0].clientY - y0; if (Math.abs(d) > 40 && d < 0 !== $("#panel").classList.contains("open")) $("#grip").click(); });
$("#time").oninput = (e) => { play(false); setTime(hours[0].t + e.target.value * 36e5); };
$("#play").onclick = () => play(!S.playing);
$("#now").onclick = () => { play(false); setTime(first()); };
$("#star").onclick = () => { store.set("home", { name: S.spot.name, lat: S.spot.lat, lon: S.spot.lon }); panel(); };
$("#close").onclick = () => (S.nav ? navigate(false) : routing(false)); $("#go").onclick = () => (S.nav ? reroute() : navigate(true));
// Position and compass: from the first tap on, and only while the page is looked at.
let watch = null, follow = false;
function motion(c, t) { // speed and course made good; browsers without them get the speed from the last position
  const o = S.fix, dt = o ? (t - o.t) / 36e5 : 0, kn = c.speed ?? null, raw = kn != null ? kn * 1.94384 : o?.at && dt > 5e-4 && dt < 0.02 ? C.miles(o.at, S.me) / dt : null;
  const v = raw == null ? (o && t - o.t < 6e4 ? o.kn : null) : o?.kn == null || t - o.t > 6e4 ? raw : o.kn + (raw - o.kn) * 0.4;
  return { t, at: S.me, kn: v, cog: !(v >= 1) ? null : c.heading != null && !isNaN(c.heading) ? c.heading : o?.at && C.miles(o.at, S.me) > 0.005 ? C.course(o.at, S.me) : o?.cog ?? null };
}
function locate() {
  watch ??= navigator.geolocation.watchPosition(({ coords: c }) => {
    S.me = { lat: c.latitude, lon: c.longitude }; S.fix = motion(c, Date.now()); mark(c.accuracy);
    if (S.nav) { if (follow) { follow = false; S.hold = false; centre(Math.max(11, map.getZoom())); } else if (!S.hold && !map.isZooming()) centre(); moment(); if ($("#panel").classList.contains("open") || innerWidth >= 900) rest(); }
    else if (follow) {
      follow = false; if (!S.routing) S.spot = { name: tr('My position', 'Meine Position'), ...S.me }; map.easeTo({ center: [c.longitude, c.latitude], zoom: Math.max(9, map.getZoom()) }); panel();
      if (!inArea(c.latitude, c.longitude)) alert(tr('You are outside the forecast area (the dashed box).', 'Du bist außerhalb des Vorhersagegebiets (gestrichelter Rahmen).'));
    } else if (!S.routing && S.spot.name === tr('My position', 'Meine Position') && C.miles(S.spot, S.me) > 0.1) { S.spot = { name: tr('My position', 'Meine Position'), ...S.me }; panel(); }
    drawOver();
  }, (e) => { if (S.nav && e.code !== 1) return; if (follow) alert(tr("Your position isn't available. Allow location access in the browser and try again.", 'Deine Position ist nicht verfügbar. Erlaube den Standort im Browser und versuche es noch einmal.')); follow = false; away(); if (S.nav) navigate(false); }, { enableHighAccuracy: true, timeout: 20000, maximumAge: S.nav ? 2000 : 60000 });
}
function away() { if (watch != null) navigator.geolocation.clearWatch(watch); watch = null; }
function turn(e) {
  const a = screen.orientation?.angle ?? window.orientation ?? 0, w = e.webkitCompassHeading; if (!S.me) return;
  const h = w != null ? (e.webkitCompassAccuracy < 0 ? null : w + a) : e.absolute && e.alpha != null ? C.facing(C.turned(e.alpha, e.beta, e.gamma), a) : null; if (h == null) return;
  const to = h + C.declination(S.me.lat, S.me.lon); S.head = S.head == null ? to : C.swing(S.head, to, 0.25); const n = $("#needle"); n.setAttribute("visibility", "visible"); n.setAttribute("transform", `rotate(${S.head.toFixed(1)})`);
}
let turning = false;
function compass() {
  if (turning || !window.DeviceOrientationEvent) return; const on = () => { turning = true; addEventListener("ondeviceorientationabsolute" in window ? "deviceorientationabsolute" : "deviceorientation", turn); };
  if (DeviceOrientationEvent.requestPermission) DeviceOrientationEvent.requestPermission().then((r) => r === "granted" && on()).catch(() => {}); else on(); // iPhones ask
}
$("#here").onclick = () => { if (!navigator.geolocation) return; compass(); follow = true; away(); locate(); };
document.addEventListener("visibilitychange", () => { if (document.hidden) { away(); keep(); } else { if (S.me || S.nav) locate(); if (S.nav) wake(); } });
addEventListener("resize", () => { map?.setMinZoom(least()); legend(); if (S.fc) { strip(); sheet(); } });
new ResizeObserver(() => { if (S.fc && !$("#panel").classList.contains("open")) sheet(); }).observe($("#top"));
addEventListener("online", () => update());
document.addEventListener("visibilitychange", () => { if (!document.hidden && S.fc) { all(); if (Date.now() - (S.obs ? Date.parse(S.obs.made) : 0) > 15 * 6e4) update(); } });
setInterval(() => { if (!document.hidden) { ageLine(); if (S.nav && S.fc) { if (S.t < first()) all(); else moment(); } if (navigator.onLine && S.obs && Date.now() - Date.parse(S.obs.made) > 30 * 6e4) update(); } }, 6e4);
const [geo, roads, names, depth, areas, marks, soundings, lines] = await Promise.all([fetch("map.json").then((r) => r.json()), fetch("roads.bin").then((r) => r.arrayBuffer()), fetch("names.json").then((r) => r.json()), fetch("depth.bin").then((r) => r.arrayBuffer()).catch(() => null), fetch("areas.json").then((r) => r.json()), fetch("marks.json").then((r) => r.json()), fetch("soundings.bin").then((r) => r.arrayBuffer()), fetch("lines.bin").then((r) => r.arrayBuffer())]);
S.geo = geo; S.detail = C.shapes(roads); S.names = names.filter((n) => !C.PLACES.some((p) => p.name === n[0])); if (depth) S.depth = new C.Depth(depth); S.areas = new C.Areas(areas); S.chart = new C.Chart(marks, soundings); S.lines = C.shapes(lines);
try { if (sessionStorage.getItem("settings")) { sessionStorage.removeItem("settings"); settings(); } } catch { /* not kept */ } // after another language
landPath(); ground = C.landIndex(S.geo.land.features); await saved(); makeMap(); all(); update();
if (Date.now() - store.get("nav", 0) < 18 * 36e5) { routing(true); if (R && !S.pick) navigate(true); else routing(false); } // the page was closed or thrown out under way
