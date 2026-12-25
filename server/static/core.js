// Data and rules without any page in it: reading the forecast file, units, the sailing rating, tides. Also used by the tests.
export const KMH = 1.852, M = 0.3048;
export const PLACES = [
  ["Santa Barbara", 34.398, -119.69], ["Ventura", 34.243, -119.275], ["Channel Islands Harbor", 34.152, -119.235], ["Marina del Rey", 33.958, -118.468],
  ["King Harbor", 33.838, -118.405], ["Los Angeles", 33.698, -118.245], ["Long Beach", 33.714, -118.16], ["Newport Beach", 33.585, -117.885], ["Dana Point", 33.448, -117.7],
  ["Oceanside", 33.198, -117.408], ["Mission Bay", 32.755, -117.27], ["San Diego", 32.655, -117.235], ["Avalon", 33.352, -118.312], ["Two Harbors", 33.452, -118.49],
  ["Santa Cruz Island", 34.03, -119.68], ["Santa Rosa Island", 34.02, -120.04], ["San Miguel Island", 34.065, -120.34], ["Santa Barbara Island", 33.485, -119.02],
  ["San Clemente Island", 33.02, -118.55], ["San Nicolas Island", 33.28, -119.49],
].map(([name, lat, lon]) => ({ name, lat, lon }));

// Bad from these values on, caution from three quarters of them.
export const LIMITS = { wind: 22, gust: 28, wave: 7 };
export const LEVELS = ["unknown", "good", "caution", "bad"];

function split(buf) {
  const n = new DataView(buf).getUint32(0, true);
  return [JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 4, n))), 4 + n];
}

export class Forecast {
  constructor(buf) {
    const [head, at] = split(buf);
    this.head = head;
    this.start = Date.parse(head.start);
    this.end = this.start + (head.hours - 1) * 36e5;
    this.made = Date.parse(head.made);
    this.cell = head.ny * head.nx;
    this.f = {};
    head.fields.forEach((f, i) => (this.f[f.name] = { data: new Uint8Array(buf, at + i * head.hours * this.cell, head.hours * this.cell), scale: f.scale }));
    if (head.v !== 1 || buf.byteLength < at + head.fields.length * head.hours * this.cell) throw new Error("This forecast file can't be read");
  }
  // Four corners with their weights; corners without data are left out. Null when nothing is near.
  corners(lat, lon) {
    const h = this.head, y = (lat - h.lat0) / h.step, x = (lon - h.lon0) / h.step;
    if (y < 0 || x < 0 || y > h.ny - 1 || x > h.nx - 1) return null;
    const j = Math.min(h.ny - 2, Math.floor(y)), i = Math.min(h.nx - 2, Math.floor(x)), b = y - j, a = x - i, k = j * h.nx + i;
    return [[k, (1 - a) * (1 - b)], [k + 1, a * (1 - b)], [k + h.nx, (1 - a) * b], [k + h.nx + 1, a * b]];
  }
  hour(t) { return Math.round((t - this.start) / 36e5); }
  value(name, n, c) {
    if (!c || n < 0 || n >= this.head.hours) return null;
    const { data, scale } = this.f[name], o = n * this.cell;
    let s = 0, w = 0;
    for (const [k, g] of c) if (data[o + k] !== 255) { s += data[o + k] * g; w += g; }
    return w > 0.05 ? (s / w) * scale : null;
  }
  angle(name, n, c) {
    if (!c || n < 0 || n >= this.head.hours) return null;
    const { data, scale } = this.f[name], o = n * this.cell;
    let u = 0, v = 0, w = 0;
    for (const [k, g] of c) if (data[o + k] !== 255) { const a = data[o + k] * scale * Math.PI / 180; u += Math.sin(a) * g; v += Math.cos(a) * g; w += g; }
    return w > 0.05 ? (Math.atan2(u, v) * 180 / Math.PI + 360) % 360 : null;
  }
  at(n, lat, lon) {
    const c = this.corners(lat, lon), v = (k) => this.value(k, n, c), a = (k) => this.angle(k, n, c);
    return { wind: v("wind"), wdir: a("wdir"), gust: v("gust"), wave: v("wave"), wper: v("wper"), wvdir: a("wvdir"), vis: v("vis"), cur: v("cur"), cdir: a("cdir") };
  }
}

export class Depth {
  constructor(buf) { const [h, at] = split(buf); this.h = h; this.d = new Int16Array(buf, at, h.ny * h.nx); }
  feet(lat, lon) {
    const h = this.h, j = Math.floor((h.north - lat) / h.dlat), i = Math.floor((lon - h.west) / h.dlon);
    return j < 0 || i < 0 || j >= h.ny || i >= h.nx ? null : this.d[j * h.nx + i];
  }
}

export const sector = (d) => ["N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"][Math.round(d / 22.5) % 16];
const r = (x, d = 0) => x.toFixed(d);
// Both units, always.
export const both = {
  speed: (kn) => [`${r(kn)} kn`, `${r(kn * KMH)} km/h`],
  slow: (kn) => [`${r(kn, 1)} kn`, `${r(kn * KMH, 1)} km/h`],
  height: (ft) => [`${r(ft, 1)} ft`, `${r(ft * M, 1)} m`],
  depth: (ft) => [`${r(ft)} ft`, `${r(ft * M, ft < 65 ? 1 : 0)} m`],
  far: (nm) => [`${r(nm, nm < 10 ? 1 : 0)} nm`, `${r(nm * KMH, nm < 5 ? 1 : 0)} km`],
  temp: (c) => [`${r(c * 9 / 5 + 32)} °F`, `${r(c)} °C`],
};
export const pair = (p) => p.join(" · ");

// ---- warnings ----
export function inRing(ring, x, y) {
  let s = false;
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const [xi, yi] = ring[i], [xj, yj] = ring[j];
    if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) s = !s;
  }
  return s;
}
// Is a point on land? The coastline is sorted into narrow strips by latitude, so only the few pieces at the same height are looked at.
export function landIndex(features, step = 0.02) {
  const strips = new Map(), at = (y) => Math.floor(y / step);
  for (const f of features) for (const r of f.geometry.coordinates) for (let i = 0, j = r.length - 1; i < r.length; j = i++) {
    const [xi, yi] = r[i], [xj, yj] = r[j]; if (yi === yj) continue;
    for (let k = at(Math.min(yi, yj)), e = at(Math.max(yi, yj)); k <= e; k++) { let s = strips.get(k); if (!s) strips.set(k, (s = [])); s.push(xi, yi, xj, yj); }
  }
  return (x, y) => {
    const s = strips.get(at(y)) ?? []; let inside = false;
    for (let o = 0; o < s.length; o += 4) { const yi = s[o + 1], yj = s[o + 3]; if (yi > y !== yj > y && x < ((s[o + 2] - s[o]) * (y - yi)) / (yj - yi) + s[o]) inside = !inside; }
    return inside;
  };
}
export function inside(geometry, lon, lat) {
  const ps = geometry.type === "Polygon" ? [geometry.coordinates] : geometry.type === "MultiPolygon" ? geometry.coordinates : [];
  return ps.some((p) => inRing(p[0], lon, lat) && !p.slice(1).some((h) => inRing(h, lon, lat)));
}
export const warningLevel = (w) => /gale|storm|hurricane|tropical|tsunami|special marine/i.test(w.event) && !/watch/i.test(w.event) ? 3 : 2;
export const activeAt = (w, t) => Date.parse(w.from) <= t + 18e5 && t - 18e5 <= Date.parse(w.to);

// ---- rating ----
// v: values of one hour, warnings: those valid there and then. Without wind or waves there is never a "good".
export function rate(v, warnings, limits = LIMITS) {
  const bad = [], care = [], missing = [];
  const check = (x, limit, name, fmt) => {
    if (x == null) return missing.push(`no ${name} forecast`);
    if (x >= limit) bad.push(`${name} ${pair(fmt(x))}`);
    else if (x >= limit * 0.75) care.push(`${name} ${pair(fmt(x))}`);
  };
  check(v.wind, limits.wind, "wind", both.speed);
  check(v.gust, limits.gust, "gusts", both.speed);
  check(v.wave, limits.wave, "waves", both.height);
  // Steep, short waves are rough well below the height limit.
  if (v.wave >= 3 && v.wper != null) {
    if (v.wper <= v.wave) bad.push(`steep waves, only ${r(v.wper)} s apart`);
    else if (v.wper < v.wave * 1.6) care.push(`short waves, ${r(v.wper)} s apart`);
  }
  if (v.vis != null) {
    if (v.vis < 0.5) bad.push(`fog, visibility ${pair(both.far(v.vis))}`);
    else if (v.vis < 2) care.push(`poor visibility, ${pair(both.far(v.vis))}`);
  }
  for (const w of warnings) (warningLevel(w) === 3 ? bad : care).push(w.event);
  if (bad.length) return { level: 3, why: bad.concat(care) };
  if (missing.length) return { level: 0, why: missing.concat(care) };
  if (care.length) return { level: 2, why: care };
  return v.wind < 5 ? { level: 2, why: [`hardly any wind, ${pair(both.speed(v.wind))}: expect to motor`] } : { level: 1, why: ["wind, gusts and waves are within your limits"] };
}

// ---- sun and time ----
// Is the sun up? Good to a few minutes.
export function daylight(t, lat, lon) {
  const d = t / 864e5 - 10957.5, g = (357.529 + 0.98560028 * d) * Math.PI / 180, q = 280.459 + 0.98564736 * d;
  const l = (q + 1.915 * Math.sin(g) + 0.02 * Math.sin(2 * g)) * Math.PI / 180, e = 23.439 * Math.PI / 180;
  const ra = Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l)), dec = Math.asin(Math.sin(e) * Math.sin(l));
  const h = ((280.46061837 + 360.98564736629 * d + lon) * Math.PI) / 180 - ra, p = lat * Math.PI / 180;
  return Math.asin(Math.sin(p) * Math.sin(dec) + Math.cos(p) * Math.cos(dec) * Math.cos(h)) > -0.0145;
}
// Runs of good daylight hours, at least `min` hours long. hours: [{t, level, day}]
export function windows(hours, min = 3) {
  const out = [];
  let from = null, last = null;
  for (const h of [...hours, { level: 0 }]) {
    if (h.level === 1 && h.day) { from ??= h; last = h; continue; }
    if (from && last.t - from.t >= (min - 1) * 36e5) out.push({ from: from.t, to: last.t + 36e5 });
    from = null;
  }
  return out;
}
const Z = "America/Los_Angeles";
const f = (o) => new Intl.DateTimeFormat("en-US", { timeZone: Z, hour12: false, hourCycle: "h23", ...o });
const F = { day: f({ weekday: "short", day: "numeric", month: "short" }), time: f({ hour: "2-digit", minute: "2-digit" }), hour: f({ hour: "numeric" }) };
export const dayText = (t) => F.day.format(t), timeText = (t) => F.time.format(t), hourOf = (t) => +F.hour.format(t);

// ---- tides ----
// Height by the usual cosine between high and low water.
export function tide(station, t) {
  const hl = station.hl.map(([s, h, k]) => ({ t: Date.parse(s), h, high: k.startsWith("H") }));
  const i = hl.findIndex((x) => x.t > t);
  if (i < 1) return null;
  const a = hl[i - 1], b = hl[i];
  return { now: (a.h + b.h) / 2 + ((a.h - b.h) / 2) * Math.cos((Math.PI * (t - a.t)) / (b.t - a.t)), rising: b.h > a.h, next: hl.slice(i, i + 2) };
}
export function miles(a, b) {
  const p = Math.PI / 180, s = Math.sin(((b.lat - a.lat) * p) / 2) ** 2 + Math.cos(a.lat * p) * Math.cos(b.lat * p) * Math.sin(((b.lon - a.lon) * p) / 2) ** 2;
  return 2 * 3440.065 * Math.asin(Math.sqrt(s));
}
export const nearest = (list, p, ok = () => true) => list.filter(ok).map((s) => ({ s, nm: miles(s, p) })).sort((a, b) => a.nm - b.nm)[0];
export function age(ms) {
  const m = Math.max(0, Math.round(ms / 6e4));
  return m < 1 ? "just now" : m < 60 ? `${m} min ago` : m < 48 * 60 ? `${Math.round(m / 60)} h ago` : `${Math.round(m / 1440)} days ago`;
}

// ---- roads and lakes ---- reads roads.bin, see tools/build_detail.py
export function shapes(buf) {
  const b = new Uint8Array(buf), features = [];
  let i = 0;
  const next = () => { let v = 0, s = 0, x; do { x = b[i++]; v |= (x & 127) << s; s += 7; } while (x > 127); return v >>> 0; }, step = () => { const v = next(); return (v >>> 1) ^ -(v & 1); };
  while (i < b.length) {
    const k = b[i++], n = next(), c = []; let x = 0, y = 0;
    for (let j = 0; j < n; j++) { x += step(); y += step(); c.push([x / 1e5, y / 1e5]); }
    features.push({ type: "Feature", properties: { k }, geometry: k === 4 ? { type: "Polygon", coordinates: [c] } : { type: "LineString", coordinates: c } });
  }
  return { type: "FeatureCollection", features };
}
