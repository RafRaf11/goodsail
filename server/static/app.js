import * as C from "./core.js";
const $ = (s) => document.querySelector(s);
const el = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };
const store = { get(k, d) { try { return JSON.parse(localStorage.getItem(k)) ?? d; } catch { return d; } }, set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch { /* private mode */ } } };

const S = {
  fc: null, obs: null, warnings: null, tides: null, geo: null, depth: null,
  t: null, spot: store.get("home", C.PLACES.find((p) => p.name === "Marina del Rey")), layer: store.get("layer", "wind"), base: store.get("base", "simple"),
  limits: { ...C.LIMITS, ...store.get("limits", {}) }, theme: store.get("theme", "auto"), me: null, playing: 0, failed: false, busy: false,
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
let map, land, ready = false;
// Roads by kind (motorway, trunk, primary, secondary) and names by level. Same in the app's Sea.kt.
const ROAD_FROM = [5, 6.5, 8.6, 10.2], ROAD_WIDE = [1.7, 1.5, 1.1, 0.8], NAME_FROM = [5, 8.3, 9.3, 9.8, 11.2, 2, 4.6, 6.2, , 8.8], NAME_SIZE = [14, 13, 12.5, 12, 11.5, 13, 12.5, 12, , 10.5];
const roadColour = (k) => (isDark() ? ["#A97B3F", "#8C6B40", "#4F6785", "#40546E"] : ["#D08A3C", "#D6A35F", "#B3A88F", "#C3BAA5"])[k], lakeColour = () => (isDark() ? "#0F2036" : "#BFD6E6");
const borderColour = () => (isDark() ? "#8E9DB2" : "#8A8272"), seaColour = () => (isDark() ? "#0F2036" : "#CFE0EC"), landColour = () => (isDark() ? "#1D2B3D" : "#E9E4D8"), coast = () => (isDark() ? "#6F8AA8" : "#6B6658");

// From Canada to the south of Mexico; the forecast covers the marked part of it.
const least = () => Math.max(2.6, Math.log2(innerWidth / 112)), FAR = 4.6; // further out than FAR, only the marked area is shown and not what is in it
function makeMap() {
  map = new maplibregl.Map({
    container: "map", attributionControl: { compact: true, customAttribution: "NOAA · © OpenStreetMap contributors" }, transformRequest: (url) => ({ url: url.replace(/\/tile\/z(\d+)\//, (_, z) => `/tile/${z - 2}/`) }), dragRotate: false, pitchWithRotate: false, touchPitch: false, minZoom: least(), maxZoom: 15,
    maxBounds: [[-170, -12], [-50, 68]], bounds: [[-120.9, 32.4], [-117, 34.6]], fitBoundsOptions: { padding: room() },
    style: {
      version: 8, sources: {
        chartwide: { type: "raster", tiles: [NOAA], tileSize: 256, minzoom: 3, maxzoom: 17 },
        chart: { type: "raster", tiles: [location.origin + "/chart/{z}/{x}/{y}.webp"], tileSize: 256, minzoom: 6, maxzoom: 12, bounds: [-121.1, 32.2, -116.95, 34.8], attribution: "Chart: NOAA ENC, not for navigation" },
        chartfine: { type: "raster", tiles: [NOAA], tileSize: 256, minzoom: 13, maxzoom: 17, bounds: [-121.1, 32.2, -116.95, 34.8] },
        photo: { type: "raster", tiles: ["https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/{z}/{y}/{x}"], tileSize: 256, maxzoom: 16, attribution: "Imagery: USGS" },
        field: { type: "canvas", canvas: field, animate: false, coordinates: [[B.w, B.n], [B.e, B.n], [B.e, B.s], [B.w, B.s]] },
        land: { type: "geojson", data: S.geo.land, tolerance: 0.2 }, detail: { type: "geojson", data: S.detail, tolerance: 0.3 }, zones: { type: "geojson", data: S.geo.zones },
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
        { id: "coast", type: "line", source: "land", paint: { "line-color": coast(), "line-width": 1 } },
      ],
    },
  });
  map.touchZoomRotate.disableRotation();
  map.getCanvasContainer().after(over);
  map.on("error", () => {}); // tiles that can't load without a connection
  map.on("load", () => { ready = true; restyle(); paintField(); });
  map.on("render", drawOver);
  map.on("click", tap);
  window.__map = map;
}
function restyle() {
  if (!ready) return;
  const show = (id, on) => map.setLayoutProperty(id, "visibility", on ? "visible" : "none");
  map.setPaintProperty("bg", "background-color", seaColour());
  map.setPaintProperty("land", "fill-color", landColour());
  map.setPaintProperty("coast", "line-color", coast());
  show("chart", S.base === "chart"); show("chartwide", S.base === "chart"); show("border", S.base === "simple"); map.setPaintProperty("border", "line-color", borderColour()); show("chartfine", S.base === "chart"); show("photo", S.base === "photo"); show("coast", S.base === "simple"); show("lakes", S.base === "simple"); map.setPaintProperty("lakes", "fill-color", lakeColour());
  for (let k = 0; k < 4; k++) { show("road" + k, S.base === "simple"); map.setPaintProperty("road" + k, "line-color", roadColour(k)); }
  map.setPaintProperty("field", "raster-opacity", S.base === "simple" ? 0.85 : S.base === "chart" ? 0.38 : 0.5);
}
const room = () => (innerWidth >= 900 ? { left: 420, top: 20, right: 90, bottom: 20 } : { top: 96, bottom: 180, left: 4, right: 4 }), inArea = (lat, lon) => lat >= B.s && lat <= B.n && lon >= B.w && lon <= B.e;
const px = (lon) => ((lon - B.w) / (B.e - B.w)) * field.width, py = (lat) => ((my(B.n) - my(lat)) / (my(B.n) - my(B.s))) * field.height;
function landPath() {
  land = new Path2D();
  for (const f of S.geo.land.features) for (const ring of f.geometry.coordinates) { ring.forEach(([x, y], i) => (i ? land.lineTo(px(x), py(y)) : land.moveTo(px(x), py(y)))); land.closePath(); }
}
const probe = field.getContext("2d");
const dry = new Map();
function onLand(lat, lon) {
  const k = `${lat.toFixed(4)},${lon.toFixed(4)}`;
  if (!dry.has(k)) dry.set(k, probe.isPointInPath(land, px(lon), py(lat), "evenodd"));
  return dry.get(k);
}
// Colours for the chosen hour. Land is cut out, so they never cover a coast.
function paintField() {
  if (!S.fc || !ready) return;
  const g = small.getContext("2d"), w = small.width, h = small.height, img = g.createImageData(w, h), sc = SCALES[S.layer], n = S.fc.hour(S.t);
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
  g.strokeStyle = bright; g.lineWidth = 2; g.setLineDash([7, 5]); g.strokeRect(e0.x, e0.y, e1.x - e0.x, e1.y - e0.y); g.setLineDash([]);
  if (!S.fc) return;
  const n = S.fc.hour(S.t), night = isDark() && S.base === "simple", labels = [], ink = "#0B1626", halo = "rgba(255,255,255,.9)";
  const free = (x, y, w, h) => { if (labels.some((b) => x < b[2] && x + w > b[0] && y < b[3] && y + h > b[1])) return false; labels.push([x, y, x + w, y + h]); return true; };
  const text = (s, x, y, size, align = "center", weight = 600) => { g.font = `${weight} ${size}px system-ui,sans-serif`; g.textAlign = align; g.textBaseline = "middle"; g.lineWidth = 3.5; g.lineJoin = "round"; g.strokeStyle = halo; g.strokeText(s, x, y); g.fillStyle = ink; g.fillText(s, x, y); };

  if (map.getZoom() < 6.4) { const x = (e0.x + e1.x) / 2; text("Forecast area", x, e0.y - 11, 12.5); labels.push([x - 46, e0.y - 21, x + 46, e0.y]); }
  if (far) labels.push([e0.x, e0.y, e1.x, e1.y]);
  // Places first: their names keep the arrows away.
  const spots = (far ? [] : C.PLACES).map((p) => ({ p, q: map.project([p.lon, p.lat]) })).filter(({ q }) => q.x > -20 && q.y > -20 && q.x < W + 20 && q.y < H + 20);
  const zoom = map.getZoom(), big = new Set(["Santa Barbara", "Marina del Rey", "Long Beach", "Dana Point", "San Diego", "Avalon", "Oceanside", "Santa Cruz Island"]);
  for (const { p, q } of spots) labels.push([q.x - 11, q.y - 11, q.x + 11, q.y + 11]);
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
  for (const { s, q } of buoys) {
    g.beginPath(); g.moveTo(q.x, q.y - 7); g.lineTo(q.x + 7, q.y); g.lineTo(q.x, q.y + 7); g.lineTo(q.x - 7, q.y); g.closePath();
    g.fillStyle = "#FFC542"; g.fill(); g.strokeStyle = ink; g.lineWidth = 1.8; g.stroke(); hits.push({ x: q.x, y: q.y, buoy: s });
  }
  for (const { p, q } of spots) {
    const l = ratingAt(p, S.t).level;
    g.beginPath(); g.arc(q.x, q.y, 9, 0, 7); g.fillStyle = ["#5A6778", "#147A4B", "#FFC542", "#B3261E"][l]; g.fill(); g.strokeStyle = "#fff"; g.lineWidth = 2; g.stroke();
    g.font = "800 12px system-ui,sans-serif"; g.textAlign = "center"; g.textBaseline = "middle"; g.fillStyle = l === 2 ? ink : "#fff"; g.fillText(MARK[l], q.x, q.y + 0.5); hits.push({ x: q.x, y: q.y, place: p });
  }
  for (const [s, x, y, al] of names) text(s, x, y, 13, al);
  if (S.me) { const q = map.project([S.me.lon, S.me.lat]); g.beginPath(); g.arc(q.x, q.y, 8, 0, 7); g.fillStyle = "#1769E0"; g.fill(); g.strokeStyle = "#fff"; g.lineWidth = 3; g.stroke(); }
  if (S.spot && !(far && inArea(S.spot.lat, S.spot.lon))) { const q = map.project([S.spot.lon, S.spot.lat]); g.beginPath(); g.arc(q.x, q.y, 15, 0, 7); g.strokeStyle = "#fff"; g.lineWidth = 5; g.stroke(); g.strokeStyle = night ? "#0B7A6F" : ink; g.lineWidth = 2.5; g.stroke(); }
}
function tap(e) {
  const l = e.lngLat;
  if (map.getZoom() < FAR && l.lng > B.w - 0.5 && l.lng < B.e + 0.5 && l.lat > B.s - 0.5 && l.lat < B.n + 1) return map.fitBounds([[-120.9, 32.4], [-117, 34.6]], { padding: room() }); // from far away the area is a button
  const h = hits.map((h) => ({ ...h, d: Math.hypot(h.x - e.point.x, h.y - e.point.y) })).filter((h) => h.d < 24).sort((a, b) => a.d - b.d)[0];
  if (h?.place) S.spot = h.place;
  else if (h?.buoy) S.spot = { name: h.buoy.name, lat: h.buoy.lat, lon: h.buoy.lon, buoy: h.buoy.id };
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
const ratingAt = (p, t) => C.rate(S.fc.at(S.fc.hour(t), p.lat, p.lon), warningsAt(p, t), S.limits);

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
  const p = S.spot; hours = hoursOf(p);
  $("#place").textContent = p.name;
  const home = store.get("home", null), isHome = home && home.lat === p.lat && home.lon === p.lon;
  $("#startext").textContent = isHome ? "Home spot ✓" : "Set as home spot"; $("#star").setAttribute("aria-label", isHome ? "This is your home spot" : "Set as home spot"); $("#star").setAttribute("aria-pressed", !!isHome); $("#star").style.visibility = inArea(p.lat, p.lon) ? "" : "hidden";
  const tm = $("#time"); tm.max = hours.length - 1; tm.value = Math.round((S.t - hours[0].t) / 36e5);
  strip(); moment(); rest();
}
function moment() {
  const p = S.spot, v = S.fc.at(S.fc.hour(S.t), p.lat, p.lon), sea = v.wave != null, r = ratingAt(p, S.t), b = $("#badge");
  if (expired()) { b.className = "l3"; b.textContent = "Forecast is over"; $("#why").textContent = "The saved forecast has ended. Update as soon as you have a connection."; }
  else {
    b.className = "l" + r.level; b.textContent = `${MARK[r.level]} ${WORD[r.level]}`;
    $("#why").textContent = !inArea(p.lat, p.lon) ? "Outside the forecast area, which is Southern California (the dashed box)." : r.level === 0 && !sea ? (onLand(p.lat, p.lon) ? "This spot is on land. Tap the water." : "There is no wave forecast here, so no rating.") : r.why.join(", ").replace(/^./, (c) => c.toUpperCase());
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
  const p = S.spot, v = S.fc.at(S.fc.hour(S.t), p.lat, p.lon), box = $("#rest"), y = box.scrollTop, out = [];
  if (!inArea(p.lat, p.lon)) return box.replaceChildren(el("p", { className: "note", textContent: OUTSIDE }));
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
  S.t = Math.min(last(), Math.max(expired() ? S.fc.start : first(), t)); $("#time").value = Math.round((S.t - hours[0].t) / 36e5);
  paintField(); moment(); if (!light) rest();
}
function play(on) {
  clearInterval(S.playing); S.playing = 0;
  if (on) S.playing = setInterval(() => setTime(S.t + 36e5 > last() ? first() : S.t + 36e5, !$("#panel").classList.contains("open") && innerWidth < 900), 700);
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
async function update() {
  if (S.busy) return;
  S.busy = true; $("#update").disabled = true; ageLine();
  let ok = 0;
  await Promise.all(API.map(async (n) => {
    try {
      const r = await fetch("/api/" + n, { signal: AbortSignal.timeout(45000), cache: "no-cache" });
      if (!r.ok) throw 0;
      const copy = r.clone(); await take(n, r); ok++;
      try { await (await caches.open("data")).put("/api/" + n, copy); } catch { /* no room */ }
    } catch { /* keep the saved one */ }
  }));
  S.busy = false; S.failed = ok < API.length; $("#update").disabled = false; all();
}
function all() {
  ageLine(); if (!S.fc) return;
  if (S.t == null || S.t < first() || S.t > last()) S.t = expired() ? S.fc.start : first();
  panel(); paintField(); if (ready) drawOver(); sheet();
}

// ---- settings ----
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
  const th = el("select", {}, ...[["auto", "Same as the device"], ["light", "Light"], ["dark", "Dark"]].map(([v, t]) => el("option", { value: v, textContent: t, selected: S.theme === v })));
  th.setAttribute("aria-label", "Appearance"); th.onchange = () => { S.theme = th.value; store.set("theme", S.theme); look(); restyle(); all(); };
  out.push(el("h3", { textContent: "Appearance" }), th, el("h3", { textContent: "Where the data comes from" }));
  const run = S.fc?.head.runs ?? {}, t = (x) => (x ? `${C.dayText(Date.parse(x))}, ${C.timeText(Date.parse(x))}` : "not available");
  out.push(el("ul", {}, ...[`Wind: NOAA HRRR (${t(run.wind)}), after 48 h NBM (${t(run.wind_later)})`, `Waves: NOAA coastal wave models (${t(run.waves_lox)} and ${t(run.waves_sgx)}), further out GFS wave (${t(run.waves)})`, `Currents: NOAA West Coast model (${t(run.currents)})`,
    "Measurements: National Data Buoy Center. Tides: NOAA CO-OPS. Warnings: National Weather Service", "Depths: NOAA NCEI. Coastline: OpenStreetMap contributors"].map((x) => el("li", { className: "note", textContent: x }))),
    el("p", { className: "note", textContent: "Your position, home spot and limits stay on this device." }));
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
$("#update").onclick = update;
$("#more").onclick = () => { setup(); $("#settings").showModal(); };
$("#grip").onclick = () => { const o = $("#panel").classList.toggle("open"); $("#grip").setAttribute("aria-expanded", o); if (o) rest(); sheet(); };
let y0 = null;
$("#top").addEventListener("touchstart", (e) => { y0 = e.target.id === "time" ? null : e.touches[0].clientY; }, { passive: true });
$("#top").addEventListener("touchend", (e) => { if (y0 == null) return; const d = e.changedTouches[0].clientY - y0; if (Math.abs(d) > 40 && d < 0 !== $("#panel").classList.contains("open")) $("#grip").click(); });
$("#time").oninput = (e) => { play(false); setTime(hours[0].t + e.target.value * 36e5); };
$("#play").onclick = () => play(!S.playing);
$("#now").onclick = () => { play(false); setTime(first()); };
$("#star").onclick = () => { store.set("home", { name: S.spot.name, lat: S.spot.lat, lon: S.spot.lon }); panel(); };
$("#here").onclick = () => {
  if (!navigator.geolocation) return;
  navigator.geolocation.getCurrentPosition(({ coords: c }) => {
    S.me = { lat: c.latitude, lon: c.longitude };
    { S.spot = { name: "My position", ...S.me }; map.easeTo({ center: [c.longitude, c.latitude], zoom: Math.max(9, map.getZoom()) }); panel(); }
    if (!inArea(c.latitude, c.longitude)) alert("You are outside the forecast area (the dashed box).");
    drawOver();
  }, () => alert("Your position isn't available. Allow location access in the browser and try again."), { enableHighAccuracy: true, timeout: 20000, maximumAge: 60000 });
};
addEventListener("resize", () => { map?.setMinZoom(least()); legend(); if (S.fc) { strip(); sheet(); } });
new ResizeObserver(() => { if (S.fc && !$("#panel").classList.contains("open")) sheet(); }).observe($("#top"));
addEventListener("online", update);
document.addEventListener("visibilitychange", () => { if (!document.hidden && S.fc) { all(); if (Date.now() - (S.obs ? Date.parse(S.obs.made) : 0) > 15 * 6e4) update(); } });
setInterval(() => { if (!document.hidden) { ageLine(); if (navigator.onLine && S.obs && Date.now() - Date.parse(S.obs.made) > 30 * 6e4) update(); } }, 6e4);
const [geo, roads, names, depth] = await Promise.all([fetch("map.json").then((r) => r.json()), fetch("roads.bin").then((r) => r.arrayBuffer()), fetch("names.json").then((r) => r.json()), fetch("depth.bin").then((r) => r.arrayBuffer()).catch(() => null)]);
S.geo = geo; S.detail = C.shapes(roads); S.names = names.filter((n) => !C.PLACES.some((p) => p.name === n[0])); if (depth) S.depth = new C.Depth(depth);
landPath(); await saved(); makeMap(); all(); update();
