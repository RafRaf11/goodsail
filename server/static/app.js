import * as C from "./core.js";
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
const WORD = ["No rating", "Good to sail", "Caution", "Bad"], MARK = ["–", "✓", "!", "✕"];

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
const LAYERS = [["wind", "Wind", "wdir"], ["gust", "Gusts", "wdir"], ["wave", "Waves", "wvdir"], ["cur", "Current", "cdir"]];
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
// Satellite: pictures, roads and names come from Esri. Not every place has the finest pictures: then the coarser ones stay.
const ESRI = "esri://services.arcgisonline.com/ArcGIS/rest/services/", MOST = { simple: 15, chart: 15, photo: 20 }, LABELS = 11; // from LABELS on Esri's names replace the own ones, which also work without a connection
maplibregl.addProtocol("esri", async ({ url }, { signal }) => {
  const r = await fetch("https" + url.slice(4) + "?blankTile=false", { signal }).catch((e) => { if (signal.aborted) throw e; }); // a missing picture answers without permission to read it
  if (!r?.ok) throw new Error("no picture"); return { data: await r.arrayBuffer() };
});
function makeMap() {
  map = new maplibregl.Map({
    container: "map", attributionControl: { compact: true, customAttribution: "NOAA · © OpenStreetMap contributors" }, transformRequest: (url) => ({ url: url.replace(/\/tile\/z(\d+)\//, (_, z) => `/tile/${z - 2}/`) }), dragRotate: false, pitchWithRotate: false, touchPitch: false, minZoom: least(), maxZoom: 15,
    maxBounds: [[-170, -12], [-50, 68]], bounds: [[-120.9, 32.4], [-117, 34.6]], fitBoundsOptions: { padding: room() },
    style: {
      version: 8, sources: {
        chartwide: { type: "raster", tiles: [NOAA], tileSize: 256, minzoom: 3, maxzoom: 17 },
        chart: { type: "raster", tiles: [location.origin + "/chart/{z}/{x}/{y}.webp"], tileSize: 256, minzoom: 6, maxzoom: 12, bounds: [-121.1, 32.2, -116.95, 34.8], attribution: "Chart: NOAA ENC, not for navigation" },
        chartfine: { type: "raster", tiles: [NOAA], tileSize: 256, minzoom: 13, maxzoom: 17, bounds: [-121.1, 32.2, -116.95, 34.8] },
        photo: { type: "raster", tiles: [ESRI + "World_Imagery/MapServer/tile/{z}/{y}/{x}"], tileSize: devicePixelRatio > 1.3 ? 128 : 256, maxzoom: 20, attribution: "Esri, Maxar, Earthstar Geographics" },
        streets: { type: "raster", tiles: [ESRI + "Reference/World_Transportation/MapServer/tile/{z}/{y}/{x}"], tileSize: 256, minzoom: LABELS, maxzoom: 19 },
        places: { type: "raster", tiles: [ESRI + "Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}"], tileSize: 256, minzoom: LABELS, maxzoom: 19 },
        field: { type: "canvas", canvas: field, animate: false, coordinates: [[B.w, B.n], [B.e, B.n], [B.e, B.s], [B.w, B.s]] },
        land: { type: "geojson", data: S.geo.land, tolerance: 0.2 }, detail: { type: "geojson", data: S.detail, tolerance: 0.3 }, zones: { type: "geojson", data: S.geo.zones }, lines: { type: "geojson", data: S.lines, tolerance: 0.3 },
      },
      layers: [
        { id: "bg", type: "background", paint: { "background-color": seaColour() } },
        { id: "land", type: "fill", source: "land", paint: { "fill-color": landColour() } }, // also under the pictures: they don't reach everywhere
        { id: "photo", type: "raster", source: "photo", layout: { visibility: "none" } },
        ...["streets", "places"].map((id) => ({ id, type: "raster", source: id, minzoom: LABELS, layout: { visibility: "none" } })),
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
  map.on("click", tap);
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
  show("chart", S.base === "chart"); show("chartwide", S.base === "chart"); show("border", S.base !== "chart"); map.setPaintProperty("border", "line-color", borderColour()); show("chartfine", S.base === "chart"); for (const id of ["photo", "streets", "places"]) show(id, S.base === "photo"); map.setMaxZoom(MOST[S.base]); show("coast", S.base === "simple"); show("lakes", S.base === "simple"); map.setPaintProperty("lakes", "fill-color", lakeColour());
  for (let k = 0; k < 4; k++) { show("road" + k, S.base !== "chart"); map.setLayerZoomRange("road" + k, ROAD_FROM[k], S.base === "photo" ? LABELS : 24); map.setPaintProperty("road" + k, "line-color", roadColour(k)); }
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
function drawOver() {
  const r = devicePixelRatio || 1, W = map.getContainer().clientWidth, H = map.getContainer().clientHeight;
  if (over.width !== Math.round(W * r) || over.height !== Math.round(H * r)) { over.width = Math.round(W * r); over.height = Math.round(H * r); }
  const g = over.getContext("2d"); g.setTransform(r, 0, 0, r, 0, 0); g.clearRect(0, 0, W, H); hits = [];
  const e0 = map.project([B.w, B.n]), e1 = map.project([B.e, B.s]), far = map.getZoom() < FAR, bright = isDark() && S.base === "simple" ? "#4FD1C5" : "#0B7A6F";
  if (S.base !== "simple") { g.strokeStyle = "rgba(255,255,255,.9)"; g.lineWidth = 4; g.strokeRect(e0.x, e0.y, e1.x - e0.x, e1.y - e0.y); }
  g.strokeStyle = bright; g.lineWidth = 2; g.setLineDash([7, 5]);
  const left = e0.x < -24 ? e0.x + 12 * Math.floor((-24 - e0.x) / 12) : e0.x, top = e0.y < -24 ? e0.y + 12 * Math.floor((-24 - e0.y) / 12) : e0.y; // only what can be seen: thousands of dashes outside take seconds to draw
  if (left < W && top < H && e1.x > 0 && e1.y > 0) g.strokeRect(left, top, Math.min(e1.x, W + 24) - left, Math.min(e1.y, H + 24) - top); g.setLineDash([]);
  me.hidden = !S.me; if (S.me) { const q = map.project([S.me.lon, S.me.lat]); me.style.transform = `translate(${q.x}px,${q.y}px)`; }
  if (!S.fc) return;
  const n = S.fc.hour(shown()), night = isDark() && S.base === "simple", labels = [], ink = "#0B1626", halo = "rgba(255,255,255,.9)";
  const free = (x, y, w, h) => { if (labels.some((b) => x < b[2] && x + w > b[0] && y < b[3] && y + h > b[1])) return false; labels.push([x, y, x + w, y + h]); return true; };
  const text = (s, x, y, size, align = "center", weight = 600) => { g.font = `${weight} ${size}px system-ui,sans-serif`; g.textAlign = align; g.textBaseline = "middle"; g.lineWidth = 3.5; g.lineJoin = "round"; g.strokeStyle = halo; g.strokeText(s, x, y); g.fillStyle = ink; g.fillText(s, x, y); };

  if (map.getZoom() < 6.4) { const x = (e0.x + e1.x) / 2; text("Forecast area", x, e0.y - 11, 12.5); labels.push([x - 46, e0.y - 21, x + 46, e0.y]); }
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
    if (zoom < NAME_FROM[level] || (S.base === "chart" && lat > B.s) || (S.base === "photo" && zoom >= LABELS)) continue;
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
const markName = (m) => m.name || m.text[0].split(/[:.,]/)[0];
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
  const m = (x, p, q) => `${Math.floor(Math.abs(x))}° ${((Math.abs(x) % 1) * 60).toFixed(1)}′ ${x < 0 ? q : p}`;
  return `${m(lat, "N", "S")}, ${m(lon, "E", "W")}`;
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
  document.body.classList.toggle("routing", S.routing); document.body.classList.toggle("nav", S.nav); $("#close").setAttribute("aria-label", S.nav ? "End navigation" : "Close the route");
  const p = S.spot; if (S.routing) plan(); hours = S.routing ? R?.slots ?? hoursOf(S.route.from ?? S.route.to ?? p) : hoursOf(p);
  $("#place").textContent = S.nav ? `To ${S.route.to ? short(S.route.to) : "the destination"}` : S.routing ? `${S.route.from ? short(S.route.from) : "Start?"} → ${S.route.to ? short(S.route.to) : "destination?"}` : p.name;
  const home = store.get("home", null), isHome = home && home.lat === p.lat && home.lon === p.lon;
  $("#startext").textContent = isHome ? "Home spot ✓" : "Set as home spot"; $("#star").setAttribute("aria-label", isHome ? "This is your home spot" : "Set as home spot"); $("#star").setAttribute("aria-pressed", !!isHome); $("#star").style.visibility = inArea(p.lat, p.lon) ? "" : "hidden";
  const tm = $("#time"); tm.max = hours.length - 1; tm.value = Math.round((S.t - hours[0].t) / 36e5);
  strip(); moment(); rest();
}
function moment() {
  $("#go").hidden = !S.routing || !R || !!S.pick; if (S.nav) return navMoment(); $("#go").textContent = "Start"; $("#go").setAttribute("aria-label", "Start navigation");
  if (S.routing) return routeMoment();
  const p = S.spot, v = S.fc.at(S.fc.hour(S.t), p.lat, p.lon), sea = v.wave != null, r = ratingAt(p, S.t), b = $("#badge");
  if (expired()) { b.className = "l3"; b.textContent = "Forecast is over"; $("#why").textContent = "The saved forecast has ended. Update as soon as you have a connection."; }
  else {
    b.className = "l" + r.level; b.textContent = `${MARK[r.level]} ${WORD[r.level]}`;
    $("#why").textContent = p.mark ? p.mark.text[0] : !inArea(p.lat, p.lon) ? "Outside the forecast area, which is Southern California (the dashed box)." : r.level === 0 && !sea ? (onLand(p.lat, p.lon) ? "This spot is on land. Tap the water." : "There is no wave forecast here, so no rating.") : r.why.join(", ").replace(/^./, (c) => c.toUpperCase());
  }
  const n = Math.round((S.t - first()) / 36e5); $("#now").classList.toggle("idle", n === 0);
  $("#when").textContent = `${C.dayText(S.t)}, ${C.timeText(S.t)}${n === 0 ? " (now)" : ""}`;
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
const from = (d, w = "from") => (d == null ? "" : `${w} ${C.sector(d)} (${Math.round(d)}°)`);
const OUTSIDE = "There are no wind, wave, tide or warning data here. Tap a spot inside the dashed box.";
function rest() {
  if (S.nav) return navRest(); if (S.routing) return routeRest();
  const p = S.spot, v = S.fc.at(S.fc.hour(S.t), p.lat, p.lon), box = $("#rest"), y = box.scrollTop, out = [];
  if (!inArea(p.lat, p.lon)) return box.replaceChildren(el("p", { className: "note", textContent: OUTSIDE }));
  if (p.mark) out.push(el("h3", { textContent: "On the chart" }), el("div", { className: "card rule" }, el("strong", { textContent: [p.mark.name, p.mark.label].filter(Boolean).join(" · ") || markName(p.mark) }), el("p", { textContent: p.mark.text[0] }), el("small", { textContent: `${spotName(p.lat, p.lon)} · NOAA charts, ${S.chart.made}` })));
  if (!onLand(p.lat, p.lon)) out.push(entry(p));
  const areas = areasAt(p); if (areas.length) out.push(el("h3", { textContent: "Lanes and restricted areas here" }), ...areas.map((a) => { const f = C.flow(a, p); return rule(a, null, f == null ? null : `Ships go towards ${C.sector(f)} (${Math.round(f)}°).`); }));
  const warn = warningsAt(p, null);
  if (warn.length) {
    out.push(el("h3", { textContent: "Official warnings" }));
    for (const w of warn) out.push(el("details", { className: "card warn" + (C.warningLevel(w) === 3 ? " l3b" : "") }, el("summary", { textContent: w.event }),
      el("small", { textContent: `${C.dayText(Date.parse(w.from))} ${C.timeText(Date.parse(w.from))} to ${C.dayText(Date.parse(w.to))} ${C.timeText(Date.parse(w.to))}` }), el("p", { textContent: [w.text, w.advice].filter(Boolean).join("\n\n") })));
  }
  if (S.warnings && Date.now() - Date.parse(S.warnings.made) > 6 * 36e5) out.push(el("p", { className: "note l3", textContent: `Warnings were last checked ${C.age(Date.now() - Date.parse(S.warnings.made))}. There may be new ones.` }));
  const cards = el("div", { className: "cards" });
  if (v.wind != null) cards.append(card("Wind", ...C.both.speed(v.wind), from(v.wdir)), card("Gusts", ...C.both.speed(v.gust)));
  if (v.wave != null) cards.append(card("Waves", ...C.both.height(v.wave), `${v.wper == null ? "" : v.wper.toFixed(0) + " s apart, "}${from(v.wvdir)}`));
  if (v.vis != null) cards.append(card("Visibility", ...(v.vis > 9.9 ? ["over 10 nm", "over 18 km"] : C.both.far(v.vis))));
  if (v.cur != null && v.wave != null) cards.append(card("Current", ...C.both.slow(v.cur), from(v.cdir, "towards")));
  const ts = S.tides && C.nearest(S.tides.stations, p), td = ts && C.tide(ts.s, S.t);
  if (td) cards.append(card("Tide", ...C.both.height(td.now), `${td.rising ? "rising" : "falling"} · ${ts.s.name}`));
  const ft = S.depth?.feet(p.lat, p.lon);
  if (ft > 0 && !onLand(p.lat, p.lon)) cards.append(card("Water depth, about", ...C.both.depth(ft), "from a 500 m grid, not for navigation"));
  out.push(el("h3", { textContent: `Forecast for ${C.dayText(S.t)}, ${C.timeText(S.t)}` }), cards);
  if (td) out.push(el("p", { className: "note", textContent: "Next: " + td.next.map((x) => `${x.high ? "high" : "low"} water ${C.timeText(x.t)} (${C.pair(C.both.height(x.h))})`).join(", ") + ". Above mean lower low water." }));
  const near = S.obs && (p.buoy ? { s: S.obs.stations.find((s) => s.id === p.buoy), nm: 0 } : null);
  const w1 = near?.s ? near : S.obs && C.nearest(S.obs.stations, p, (s) => s.wind != null), w2 = near?.s ? null : S.obs && C.nearest(S.obs.stations, p, (s) => s.wave != null);
  const live = el("div", { className: "cards" });
  const where = (x) => `${x.nm < 0.5 ? "" : C.both.far(x.nm)[0] + " away · "}${x.s.name}, ${C.age(Date.now() - Date.parse(x.s.time))}`;
  if (w1?.s?.wind != null) live.append(card("Wind measured", ...C.both.speed(w1.s.wind), `${from(w1.s.wdir)}${w1.s.gust == null ? "" : `, gusts ${C.pair(C.both.speed(w1.s.gust))}`} · ${where(w1)}`));
  const wv = w2 ?? w1;
  if (wv?.s?.wave != null) live.append(card("Waves measured", ...C.both.height(wv.s.wave), `${wv.s.wper == null ? "" : wv.s.wper + " s apart · "}${where(wv)}`));
  const wt = near?.s ? near : S.obs && C.nearest(S.obs.stations, p, (s) => s.water != null);
  if (wt?.s?.water != null) live.append(card("Water temperature", ...C.both.temp(wt.s.water), where(wt)));
  if (live.children.length) out.push(el("h3", { textContent: "Measured" }), live);
  if (hours.some((h) => h.v.wind != null)) out.push(el("h3", { textContent: "Wind and gusts, next 3 days" }), plot());
  const win = C.windows(hours);
  out.push(el("h3", { textContent: "Good daylight windows" }));
  if (hours.some((h) => h.level)) out.push(win.length ? el("ul", {}, ...win.map((w) => el("li", { textContent: `${C.dayText(w.from)}, ${C.timeText(w.from)} to ${C.timeText(w.to)}` }))) : el("p", { className: "note", textContent: "None of 3 hours or more in this forecast. Warnings count too." }));
  out.push(el("p", { className: "note", textContent: "All times are Pacific time. Goodsail helps with planning. It doesn't replace nautical charts, the official marine forecast or your own judgement. Wind close behind islands and inside harbours is less exact." }));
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
  box.innerHTML = `<svg class="plot" viewBox="0 0 ${W} ${H}" role="img" aria-label="Wind and gusts over the next three days">${s}</svg><small>Left kn, right km/h. Solid: wind. Dotted: gusts. Dashed: your wind limit.</small>`;
  return box;
}

// ---- route check ---- the route stays on this device
let R = null, W = null; // the planned route, and what finds a way
const short = (p) => (/^\d/.test(p.name) ? "map spot" : p.name), cap = (a) => a.join(", ").replace(/^./, (c) => c.toUpperCase());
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
  if (!inArea(p.lat, p.lon)) return alert("There is no forecast outside the dashed box.");
  if (onLand(p.lat, p.lon)) return alert("That spot is on land. Tap the water.");
  S.route[k] = { name: p.name, lat: p.lat, lon: p.lon }; S.leg = null; S.pick = missing(); store.set("route", S.route); const had = R; all(); if (!tapped || !had) view();
}
function view() {
  if (!R || !ready) return; const x = R.way.map((p) => p.lon), y = R.way.map((p) => p.lat);
  map.fitBounds([[Math.min(...x), Math.min(...y)], [Math.max(...x), Math.max(...y)]], { padding: Object.fromEntries(Object.entries(room()).map(([k, v]) => [k, v + (k === "right" ? 68 : k === "left" ? 36 : 44)])), maxZoom: 11 });
}
function under(i) { S.leg = i; paintField(); moment(); drawOver(); if ($("#panel").classList.contains("open") || innerWidth >= 900) rest(); }
const entry = (p) => {
  const b = (t, f) => { const x = el("button", { textContent: t }); x.onclick = f; return x; }, home = store.get("home", null), same = (a) => a && a.lat === p.lat && a.lon === p.lon, here = { name: p.name, lat: p.lat, lon: p.lon }, { from: a, to: z } = S.route;
  return el("div", { className: "two" }, b("Route from here", () => routing(true, { from: here, to: same(z) ? null : z })), b("Route to here", () => routing(true, { to: here, from: same(a) ? null : a ?? (same(home) ? null : home) })));
};
function routeMoment() {
  const b = $("#badge"), n = Math.round((S.t - first()) / 36e5); $("#now").classList.toggle("idle", n === 0 && S.leg == null);
  if (!R || S.pick) {
    b.className = "l0"; b.textContent = "Route"; if (!R) $("#when").textContent = "Choose both ends first";
    return void ($("#why").textContent = !S.pick ? "Start and destination are the same spot." : `Tap the ${S.pick === "from" ? "start" : "destination"} on the map, or open this panel and pick a place.`);
  }
  const v = R.now = R.trip(S.t), x = v.legs[S.leg] ?? v;
  b.className = "l" + x.level; b.textContent = `${MARK[x.level]} ${WORD[x.level]}`; $("#why").textContent = cap(x.why);
  if (expired()) { b.className = "l3"; b.textContent = "Forecast is over"; $("#why").textContent = "The saved forecast has ended. Update as soon as you have a connection."; }
  $("#when").textContent = x === v ? `Leave ${C.dayText(S.t).split(",")[0]} ${C.timeText(S.t)}, arrive ${clock(v.arrive, S.t)}` : `${clock(x.t, 0)} under way, ${C.pair(C.both.far(x.nm))}`;
  $("#time").setAttribute("aria-valuetext", `${$("#when").textContent}: ${WORD[x.level]}`);
}
function routeRest() {
  if (document.activeElement?.closest("#rest .pairin")) return $("#news").replaceChildren(...(R ? routeNews() : [])); // someone is typing the speed
  const box = $("#rest"), y = box.scrollTop, out = [], home = store.get("home", null), { from: a, to: z, speed } = S.route;
  const pick = (k, name) => {
    const own = S.route[k], list = [["Tap on the map…", "tap"], ...(home ? [["Home spot: " + home.name, home]] : []), ...(S.me ? [["My position", { name: "My position", ...S.me }]] : []), ...C.PLACES.map((p) => [p.name, p])], i = S.pick === k ? 0 : own ? list.findIndex(([, p]) => p.lat === own.lat && p.lon === own.lon) : -1;
    if (i < 0) list.unshift([own ? own.name : "Choose…", own]); const s = el("select", {}, ...list.map(([t], n) => el("option", { value: n, textContent: t, selected: n === Math.max(0, i) }))); s.setAttribute("aria-label", name);
    s.onchange = () => { const p = list[s.value][1]; if (p === "tap") { S.pick = k; if (innerWidth < 900) $("#grip").click(); moment(); } else if (p) end(k, p); }; return el("label", { className: "end" }, el("span", { textContent: name }), s);
  };
  const swap = el("button", { textContent: "⇅" }); swap.setAttribute("aria-label", "Swap start and destination"); swap.onclick = () => routing(true, { from: z, to: a });
  const kn = el("input", { type: "number", min: 1, max: 40, step: 0.5, value: speed, inputMode: "decimal" }), km = el("input", { type: "number", min: 1, step: "any", value: (speed * C.KMH).toFixed(1), inputMode: "decimal" }); kn.setAttribute("aria-label", "Boat speed in kn"); km.setAttribute("aria-label", "Boat speed in km/h");
  const fast = (v) => { if (v >= 1 && v <= 40) { S.route.speed = v; S.leg = null; store.set("route", S.route); plan(); hours = R?.slots ?? hours; strip(); moment(); drawOver(); news(); } };
  kn.oninput = () => { km.value = (kn.value * C.KMH).toFixed(1); fast(+kn.value); }; km.oninput = () => { const v = Math.round((km.value / C.KMH) * 10) / 10; kn.value = v; fast(v); };
  out.push(el("div", { className: "ends" }, pick("from", "Start (A)"), pick("to", "Destination (B)"), swap), el("div", { className: "pairin" }, el("span", { textContent: "Boat speed" }), kn, "kn", km, "km/h"));
  // Only this part is new after another speed, so the field being typed in stays.
  const part = el("div", { id: "news" }), news = () => part.replaceChildren(...(R ? routeNews() : [])); news(); box.replaceChildren(...out, part); box.scrollTop = y;
}
// Within 0.1 nm of the way, with how far along it they are.
const rocks = (list, done) => [el("div", { className: "card rule" }, ...list.slice(0, 12).map((r) => el("p", { textContent: `${C.pair(C.both.far(r.nm - done))} on, ${C.pair(C.both.near(r.off))} to the ${r.right ? "right" : "left"}: ${r.m.name ? r.m.name + ", " : ""}${r.m.text[0].replace(/^./, (c) => (r.m.name ? c.toLowerCase() : c))}` })), ...(list.length > 12 ? [el("small", { textContent: `and ${list.length - 12} more, see the map` })] : []))];
function routeNews() {
  const v = R.now, out = [], day = (t) => `${C.dayText(t)}, ${C.timeText(t)}`, both = (x, f) => (x == null ? ["no data", ""] : f(x));
  out.push(el("h3", { textContent: `Leaving ${day(S.t)}` }), el("div", { className: "cards" }, card("Arrival", clock(v.arrive, S.t), `${lasts(v.legs.at(-1).h)} under way`, C.dayText(v.arrive)), card("Distance", ...C.both.far(R.nm), "round land, shallow water and closed areas"), card("Strongest wind", ...both(v.wind, C.both.speed), v.gust == null ? "" : `gusts ${C.pair(C.both.speed(v.gust))}`), card("Highest waves", ...both(v.wave, C.both.height))));
  if (v.ahead) out.push(el("p", { className: "note", textContent: `The wind comes from ahead in ${v.ahead} of ${v.legs.length} hours. Tacking takes longer than shown here.` }));
  const led = plan.danger.passes; if (led.length) out.push(el("h3", { textContent: "Lanes and restricted areas on the way" }), ...led.map((p) => { const t = (nm) => clock(S.t + (nm / S.route.speed) * 36e5, S.t), a = t(p.from), z = t(p.to); return rule(p.a, a === z ? `at ${a}` : `${a} to ${z}`, p.side && `Ships come ${p.side}.`); }));
  if (plan.danger.rocks.length) out.push(el("h3", { textContent: "Rocks and wrecks close to the way" }), ...rocks(plan.danger.rocks, 0));
  const good = C.windows(R.slots, 1), b = C.best(R.slots, S.t), go = (t, text) => { const x = el("button", { textContent: text }); x.onclick = () => setTime(t); return x; };
  out.push(el("h3", { textContent: "When to leave" }));
  if (good.length) out.push(...good.slice(0, 6).map((w) => el("div", { className: "row" }, el("span", { textContent: `${C.dayText(w.from)}: ${C.timeText(w.from)}${w.to - w.from > 36e5 ? " to " + C.timeText(w.to - 36e5) : ""}` }), go(w.from, "Leave " + C.timeText(w.from)))), el("p", { className: "note", textContent: "Good all the way and in daylight, for departures on the hour." }));
  else out.push(el("p", { className: "note", textContent: "No departure in this forecast is good all the way in daylight." }), ...(b.level !== 3 && b.t !== S.t ? [el("div", { className: "row" }, el("span", { textContent: `Best one: ${day(b.t)} (${WORD[b.level].toLowerCase()})` }), go(b.t, "Leave " + C.timeText(b.t)))] : []));
  out.push(el("h3", { textContent: "Under way" }), el("div", { className: "legs" }, ...v.legs.map((l, i) => {
    const x = el("button", {}, el("b", { textContent: clock(l.t, S.t) }), el("i", { className: "l" + l.level, textContent: MARK[l.level] }), el("span", {}, el("span", { textContent: l.v.wind == null ? "No wind forecast" : `Wind ${C.pair(C.both.speed(l.v.wind))}${l.v.wdir == null ? "" : " from " + C.sector(l.v.wdir)}` }),
      el("small", { textContent: [C.pointOfSail(l.angle), l.v.gust != null && `gusts ${C.pair(C.both.speed(l.v.gust))}`].filter(Boolean).join(", ") }), el("small", { textContent: [l.v.wave == null ? "no wave forecast" : `waves ${C.pair(C.both.height(l.v.wave))}`, l.day ? "" : "dark"].filter(Boolean).join(", ") }), el("small", { textContent: i === v.legs.length - 1 ? "Arrival" : i ? `after ${C.pair(C.both.far(l.nm))}` : "Departure" })));
    x.setAttribute("aria-pressed", S.leg === i); x.setAttribute("aria-label", `${clock(l.t, S.t)}: ${WORD[l.level]}, show on the map`); x.onclick = () => { if (innerWidth < 900 && $("#panel").classList.contains("open")) $("#grip").click(); under(i); }; return x;
  })), el("p", { className: "note", textContent: "For planning only, not for navigation. The way is a rough one: round land, shallow water and closed areas, and across shipping lanes the short way. It keeps away from charted rocks and wrecks where it can, but it doesn't follow buoys and doesn't know other boats or closures announced by radio. Your boat speed is taken as constant, without current. All times are Pacific time." }));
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
  if (on && !navigator.geolocation) return alert("This browser can't tell your position.");
  S.nav = on; S.hold = false; S.leg = null; play(false); store.set("nav", on ? Date.now() : 0); if ($("#panel").classList.contains("open") && innerWidth < 900) $("#grip").click();
  if (on) { S.t = first(); compass(); wake(); away(); follow = true; locate(); } else { lock?.release().catch(() => {}); lock = null; away(); if (S.me) locate(); }
  all(); if (!on) view();
}
// From here to the same destination.
function reroute() {
  if (!S.me || C.miles(S.me, S.route.to) < 0.3) return; if (!inArea(S.me.lat, S.me.lon)) return alert("There is no forecast outside the dashed box.");
  S.route.from = { name: "My position", ...S.me }; store.set("route", S.route); S.hold = false; all(); centre();
}
function centre(zoom = map.getZoom()) { const r = room(); map.easeTo({ center: [S.me.lon, S.me.lat], zoom, offset: [(r.left - r.right) / 2, (r.top - r.bottom) / 2], duration: 600 }); }
const old = () => S.fix && Date.now() - S.fix.t > 6e4;
function navMoment() {
  const b = $("#badge"), g = S.me && R ? C.guide(R.way, S.me) : null, go = $("#go"); b.className = "l9"; go.textContent = "New route"; go.setAttribute("aria-label", "New route from my position"); go.hidden = !g || g.off < 0.2 || g.arrived;
  if (!g) { b.textContent = "…"; $("#why").textContent = "Looking for your position…"; $("#when").textContent = ""; return; }
  b.textContent = g.arrived ? "Arrived" : `Steer ${deg(g.steer)} ${C.sector(g.steer)}`;
  $("#why").textContent = cap([...(old() ? [`the position is from ${C.age(Date.now() - S.fix.t)}`] : []), ...(C.crosses(S.me, g.aim, ground) ? ["land lies on the straight line to the route"] : []), ...C.advice(g, old() ? null : S.fix?.kn, S.fix?.cog, plan.danger.passes, S.chart && !old() ? C.ahead(S.me, S.fix?.kn >= 1 ? S.fix.cog : null, S.chart.dangers) : null)]);
  const kn = S.fix?.kn, eta = Date.now() + (g.left / pace()) * 36e5;
  $("#when").replaceChildren(el("span", { textContent: kn == null ? "Speed unknown" : C.pair(C.both.slow(kn)) }), el("span", { textContent: g.arrived ? "" : `${nmText(g.left)}, arrive ${clock(eta, Date.now())}` }));
}
let ahead = null;
function navRest() {
  const box = $("#rest"), y = box.scrollTop, out = [];
  if (!S.me || !R) return box.replaceChildren();
  const g = C.guide(R.way, S.me), v = S.fix ?? {}, now = Date.now(), at = (nm) => clock(now + ((nm - g.nm) / pace()) * 36e5, now), cards = el("div", { className: "cards" });
  cards.append(card("Steer", `${deg(g.steer)} ${C.sector(g.steer)}`, `${deg(g.steer - C.declination(S.me.lat, S.me.lon) + 360)} on a magnetic compass`), card("Your course", v.cog == null ? "–" : `${deg(v.cog)} ${C.sector(v.cog)}`, v.cog == null ? "from 1 kn on" : "over ground"),
    card("Speed", ...(v.kn == null ? ["–"] : C.both.slow(v.kn)), "over ground"), card("Still to go", ...C.both.far(g.left)), card("Arrival", clock(now + (g.left / pace()) * 36e5, now), `in ${lasts(g.left / pace())}`, v.kn >= 1 ? "at your speed now" : "at the planned boat speed"), card("Beside the route", ...C.both.far(g.off), g.off < 0.05 ? "" : g.right ? "on its right side" : "on its left side"));
  if (g.turn) cards.append(card("Next turn", ...C.both.far(g.turn.nm), `${g.turn.by < 0 ? "left" : "right"} to ${deg(g.turn.to)}`));
  // The rest of the trip with the forecast, once a minute.
  const key = `${Math.floor(now / 6e4)} ${g.i} ${S.fc.made}`; if (ahead?.key !== key) ahead = { key, v: g.arrived ? null : C.voyage(C.stops([S.me, ...R.way.slice(g.i)], pace()), now, S.fc.end, (s, t) => ({ v: S.fc.at(S.fc.hour(t), s.lat, s.lon), warnings: warningsAt(s, t) }), S.limits) };
  out.push(el("h3", { textContent: "Now" }), cards); const w = ahead.v;
  if (w) out.push(el("h3", { textContent: "Forecast for the rest of the trip" }), el("p", { className: "l" + w.level }, el("b", { textContent: `${MARK[w.level]} ${WORD[w.level]}` })), el("p", { className: "note", textContent: cap(w.why) + "." }));
  const led = plan.danger.passes.filter((p) => p.to > g.nm); if (led.length) out.push(el("h3", { textContent: "Lanes and restricted areas ahead" }), ...led.map((p) => rule(p.a, p.from <= g.nm ? "you are in it" : `about ${at(p.from)}, in ${nmText(p.from - g.nm)}`, p.side && `Ships come ${p.side}.`)));
  out.push(el("p", { className: "note", textContent: "A help, not a chart plotter: the way doesn't follow buoys, not every rock is charted, and it knows no other boats. Keep a lookout and use the nautical chart. Directions are true, not magnetic. Keep this page open: in the background or with the screen off, a website gets no position." }));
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
    return $("#legend").replaceChildren(cell(s.unit[0], "", s.unit[1]), ...s.steps.map(([v, c]) => cell(`${v}${v === s.steps.at(-1)[0] ? "+" : ""}`, c, (v * s.f).toFixed(d))));
  }
  const g = el("div", {}, el("i"), el("span", { textContent: s.unit[0] }), el("span", { textContent: s.unit[1] }));
  for (const [v, c] of [...s.steps].reverse()) { const i = el("i"); i.style.background = c; g.append(i, el("span", { textContent: `${v}${v === s.steps.at(-1)[0] ? "+" : ""}` }), el("span", { textContent: (v * s.f).toFixed(d) })); }
  $("#legend").replaceChildren(g);
}
function setTime(t, light) {
  S.leg = null; S.t = Math.min(last(), Math.max(expired() ? S.fc.start : first(), t)); $("#time").value = Math.round((S.t - hours[0].t) / 36e5);
  paintField(); moment(); if (!light) rest();
}
function play(on) {
  clearInterval(S.playing); S.playing = 0;
  if (on) S.playing = setInterval(() => S.routing && R ? under(((S.leg ?? -1) + 1) % R.now.legs.length) : setTime(S.t + 36e5 > last() ? first() : S.t + 36e5, !$("#panel").classList.contains("open") && innerWidth < 900), 700);
  $("#play").innerHTML = S.playing ? ICON.stop : ICON.play; $("#play").setAttribute("aria-label", S.playing ? "Stop" : "Play the forecast");
}
function sheet() { document.documentElement.style.setProperty("--sheet", Math.min($("#panel").offsetHeight, 330) + "px"); }
function ageLine() {
  const a = $("#age"); a.className = "";
  if (S.busy) return void (a.textContent = "Updating…");
  if (!S.fc) return void (a.textContent = S.failed ? "No connection and nothing saved yet" : "Loading…");
  const m = Date.now() - S.fc.made, old = m > 15 * 36e5;
  a.textContent = `${S.failed ? "Offline · forecast" : "Forecast"} from ${C.age(m)}${old ? ", outdated" : ""}`; a.className = old ? "old" : "";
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
function notice(title, text, part, kind = "") {
  const n = $("#notice"); clearTimeout(leaving); n.hidden = false; n.className = kind; n.querySelector("b").textContent = title; n.querySelector("span").textContent = text;
  const p = n.querySelector("progress"); p.hidden = part == null; if (part != null) p.value = part; else leaving = setTimeout(() => { n.hidden = true; }, kind === "bad" ? 7000 : 5000);
}
const WHAT = { "forecast.bin": "wind, waves and current", "obs.json": "buoy readings", "warnings.json": "warnings", "tides.json": "tides" };
async function update(press = false) {
  asked ||= press; if (S.busy) return tell();
  S.busy = true; $("#update").classList.add("busy"); ageLine();
  let ok = 0; const before = S.fc?.made, open = new Set(API); tell = () => { const x = (API.length - open.size) / API.length; $("#update").style.setProperty("--part", x); if (asked) notice("Updating the forecast", open.size ? "Getting " + [...open].map((n) => WHAT[n]).join(", ") : "", Math.max(x, 0.03)); };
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
  const old = S.fc && C.age(Date.now() - S.fc.made);
  if (S.failed) notice("Couldn't update everything", S.fc ? `The saved forecast stays, from ${old}.` : "No connection, and nothing is saved yet.", null, "bad");
  else if (S.fc.made !== before) notice("New forecast", `Made ${old}. Buoys, warnings and tides are fresh.`, null, "good");
  else notice("Up to date", `No newer forecast yet, this one was made ${old}. Buoys, warnings and tides are fresh.`, null, "good");
}
function all() {
  ageLine(); if (!S.fc) return;
  if (S.t == null || S.t < first() || S.t > last()) S.t = expired() ? S.fc.start : first();
  if (S.leg != null && S.leg >= (R?.list.length ?? 0)) S.leg = null;
  panel(); paintField(); if (ready) drawOver(); sheet();
}

// ---- settings ----
// The symbols of the map with their meaning.
const KEY = [["red", "Keep on your right coming in"], ["green", "Keep on your left coming in"], ["safe", "Safe water, harbour approach"], ["yellow", "Special mark"], ["white", "Warning or rule"], ["redday", "Red beacon"], ["greenday", "Green beacon"], ["light", "Lighthouse"], ["lamp", "Light"], ["rock", "Rock"], ["rockunder", "Rock under water"], ["wreck", "Wreck"], ["obstruction", "Obstruction"], ["pile", "Pile"], ["mooring", "Mooring buoy"], ["anchor", "Anchorage"], ["kelp", "Kelp"], ["bridge", "Bridge or power line"]];
function key() {
  if (!S.chart) return ""; const box = el("div", { className: "key" });
  for (const [icon, name] of KEY) { const c = el("canvas", { width: 80, height: 80 }), g = c.getContext("2d"); g.scale(2, 2); symbol(g, 20, /day|red|green|safe|yellow|white/.test(icon) ? 26 : 20, { icon }); box.append(el("span", {}, c, name)); }
  return box;
}
async function setup() {
  const box = $("#setup"), out = [];
  out.push(el("h3", { textContent: "My limits" }), el("p", { className: "note", textContent: "Conditions are bad from these values on, and caution from three quarters of them." }));
  for (const [k, name, a, b, f, st] of [["wind", "Wind", "kn", "km/h", C.KMH, 1], ["gust", "Gusts", "kn", "km/h", C.KMH, 1], ["wave", "Waves", "ft", "m", C.M, 0.5]]) {
    const i = el("input", { type: "number", min: 1, step: st, value: S.limits[k], inputMode: "decimal" }), m = el("input", { type: "number", min: 0.1, step: "any", value: (S.limits[k] * f).toFixed(k === "wave" ? 1 : 0), inputMode: "decimal" });
    i.setAttribute("aria-label", `${name} in ${a}`); m.setAttribute("aria-label", `${name} in ${b}`);
    const set = (v) => { if (v > 0 && v < 100) { S.limits[k] = v; store.set("limits", S.limits); all(); } };
    i.oninput = () => { m.value = (i.value * f).toFixed(k === "wave" ? 1 : 0); set(+i.value); }; m.oninput = () => { const v = Math.round((m.value / f) * 10) / 10; i.value = v; set(v); };
    out.push(el("div", { className: "pairin" }, el("span", { textContent: name }), i, a, m, b));
  }
  const reset = el("button", { textContent: "Back to the standard limits" }); reset.onclick = () => { S.limits = { ...C.LIMITS }; store.set("limits", S.limits); setup(); all(); };
  out.push(reset, el("h3", { textContent: "Offline" }));
  out.push(el("p", { className: "note", textContent: S.fc ? `Saved: simple map, depths and the forecast until ${C.dayText(S.fc.end)}, ${C.timeText(S.fc.end)}. Buoys, tides and warnings are saved as of the last update.` : "Nothing saved yet." }));
  out.push(await chartBox());
  const lanes = el("input", { type: "checkbox", checked: S.lanes }); lanes.onchange = () => { S.lanes = lanes.checked; store.set("lanes", S.lanes); drawOver(); };
  out.push(el("h3", { textContent: "Map" }), el("label", { className: "check" }, lanes, el("span", { textContent: "Shipping lanes and restricted areas" })), el("p", { className: "note", textContent: "Arrows: where the ships go. Hatched: only with permission. Dashed: may be closed, ask first. Dotted: passing is fine. Black squares: oil platforms. The nautical chart shows its own. The route check always knows them." }));
  const marks = el("input", { type: "checkbox", checked: S.marks }); marks.onchange = () => { S.marks = marks.checked; store.set("marks", S.marks); restyle(); drawOver(); };
  out.push(el("label", { className: "check" }, marks, el("span", { textContent: "Buoys, lights, rocks and depths" })), el("p", { className: "note", textContent: "As on a sea chart; the closer you zoom in, the more there is. Tap a symbol to read what it means. Depths are at low tide." }), key());
  const trail = el("input", { type: "checkbox", checked: S.trail }), wipe = el("button", { textContent: "Delete the red line", disabled: !S.track.length }); trail.onchange = () => { S.trail = trail.checked; store.set("trail", S.trail); drawOver(); }; wipe.onclick = () => { S.track = []; keep(); wipe.disabled = true; drawOver(); };
  out.push(el("label", { className: "check" }, trail, el("span", { textContent: "Where I have been (red line)" })), el("p", { className: "note", textContent: "Drawn while your position is shown and this page is open. Kept for 7 days, only on this device." }), wipe);
  const th = el("select", {}, ...[["auto", "Same as the device"], ["light", "Light"], ["dark", "Dark"]].map(([v, t]) => el("option", { value: v, textContent: t, selected: S.theme === v })));
  th.setAttribute("aria-label", "Appearance"); th.onchange = () => { S.theme = th.value; store.set("theme", S.theme); look(); restyle(); all(); };
  out.push(el("h3", { textContent: "Appearance" }), th, el("h3", { textContent: "Where the data comes from" }));
  const run = S.fc?.head.runs ?? {}, t = (x) => (x ? `${C.dayText(Date.parse(x))}, ${C.timeText(Date.parse(x))}` : "not available");
  out.push(el("ul", {}, ...[`Wind: NOAA HRRR (${t(run.wind)}), after 48 h NBM (${t(run.wind_later)})`, `Waves: NOAA coastal wave models (${t(run.waves_lox)} and ${t(run.waves_sgx)}), further out GFS wave (${t(run.waves)})`, `Currents: NOAA West Coast model (${t(run.currents)})`,
    "Measurements: National Data Buoy Center. Tides: NOAA CO-OPS. Warnings: National Weather Service", "Shipping lanes and restricted areas: NOAA charts and federal rules (33 CFR) of December 2026. New closures are only in the Local Notice to Mariners and on VHF 16", `Buoys, lights, rocks, wrecks and soundings: NOAA electronic charts of ${S.chart.made}. Buoys can be moved: the Local Notice to Mariners has the latest`, "Depths of the grid: NOAA NCEI. Coastline: OpenStreetMap contributors"].map((x) => el("li", { className: "note", textContent: x }))),
    el("p", { className: "note", textContent: "Your position, compass, red line, home spot and limits stay on this device." }));
  box.replaceChildren(...out);
}
let loading = null;
async function chartBox() {
  const box = el("div", { className: "card" }), draw = async () => {
    const c = await caches.open("chart"), idx = await (async () => { try { const r = await fetch("/chart/index.json", { signal: AbortSignal.timeout(8000) }); if (r.ok) return await r.json(); } catch { /* offline */ } return null; })();
    const done = await c.match("/chart/index.json").then((r) => r?.json()).catch(() => null);
    const kids = [el("h4", { textContent: "Nautical chart" })];
    if (loading) kids.push(loading);
    else if (done) {
      kids.push(el("p", { textContent: `Saved on this device (${Math.round(done.bytes / 1e6)} MB, chart of ${done.made}).` }));
      const b = el("button", { textContent: "Remove" }); b.onclick = async () => { await caches.delete("chart"); draw(); }; kids.push(b);
    } else if (idx) {
      const b = el("button", { className: "main", textContent: `Download for offline use (${Math.round(idx.bytes / 1e6)} MB)` });
      b.onclick = () => download(idx, box, draw); kids.push(b, el("small", { textContent: "The most detailed harbour views still need a connection." }));
    } else kids.push(el("p", { className: "note", textContent: navigator.onLine ? "The offline chart isn't ready on the server yet." : "Connect once to download the chart." }));
    box.replaceChildren(...kids);
  };
  await draw(); return box;
}
async function download(idx, box, draw) {
  navigator.storage?.persist?.();
  const bar = el("progress", { max: idx.tiles.length, value: 0 }); loading = bar; box.replaceChildren(el("h4", { textContent: "Nautical chart" }), bar);
  const c = await caches.open("chart"), todo = [...idx.tiles]; let bad = 0;
  await Promise.all(Array.from({ length: 6 }, async () => {
    for (let k; (k = todo.pop()); bar.value++) { const u = `/chart/${k}.webp`; try { if (!(await c.match(u))) { const r = await fetch(u); if (!r.ok) throw 0; await c.put(u, r); } } catch { bad++; } }
  }));
  loading = null;
  if (!bad) await c.put("/chart/index.json", new Response(JSON.stringify({ ...idx, tiles: [] })));
  await draw(); if (bad) box.append(el("p", { className: "l3", textContent: `${bad} pieces are missing. Tap download again to continue.` }));
}

// ---- start ----
seg($("#layers"), LAYERS, "layer", () => { legend(); paintField(); drawOver(); });
const BASES = [["simple", "Simple"], ["chart", "Nautical"], ["photo", "Satellite"]], bases = () => { seg($("#bases"), BASES, "base", () => { restyle(); $("#base").value = S.base; }); $("#base").value = S.base; };
$("#base").replaceChildren(...BASES.map(([value, textContent]) => el("option", { value, textContent }))); bases();
$("#base").onchange = () => { S.base = $("#base").value; store.set("base", S.base); bases(); restyle(); };
legend(); play(false);
$("#update").onclick = () => update(true);
$("#more").onclick = () => { setup(); $("#settings").showModal(); };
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
      follow = false; if (!S.routing) S.spot = { name: "My position", ...S.me }; map.easeTo({ center: [c.longitude, c.latitude], zoom: Math.max(9, map.getZoom()) }); panel();
      if (!inArea(c.latitude, c.longitude)) alert("You are outside the forecast area (the dashed box).");
    } else if (!S.routing && S.spot.name === "My position" && C.miles(S.spot, S.me) > 0.1) { S.spot = { name: "My position", ...S.me }; panel(); }
    drawOver();
  }, (e) => { if (S.nav && e.code !== 1) return; if (follow) alert("Your position isn't available. Allow location access in the browser and try again."); follow = false; away(); if (S.nav) navigate(false); }, { enableHighAccuracy: true, timeout: 20000, maximumAge: S.nav ? 2000 : 60000 });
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
landPath(); ground = C.landIndex(S.geo.land.features); await saved(); makeMap(); all(); update();
if (Date.now() - store.get("nav", 0) < 18 * 36e5) { routing(true); if (R && !S.pick) navigate(true); else routing(false); } // the page was closed or thrown out under way
