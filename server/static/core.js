// Data and rules without any page in it: reading the forecast file, units, the sailing rating, tides. Also used by the tests.
import { tr, german, num, event, LOCALE } from "./lang.js";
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
    if (head.v !== 1 || buf.byteLength < at + head.fields.length * head.hours * this.cell) throw new Error(tr("This forecast file can't be read", 'Diese Vorhersagedatei lässt sich nicht lesen'));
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

export const sector = (d) => ["N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"][Math.round(d / 22.5) % 16].replace("E", german ? "O" : "E").replace("E", german ? "O" : "E");
const r = num, NM = tr("nm", "sm");
// Both units, always.
export const both = {
  speed: (kn) => [`${r(kn)} kn`, `${r(kn * KMH)} km/h`],
  slow: (kn) => [`${r(kn, 1)} kn`, `${r(kn * KMH, 1)} km/h`],
  height: (ft) => [`${r(ft, 1)} ft`, `${r(ft * M, 1)} m`],
  depth: (ft) => [`${r(ft)} ft`, `${r(ft * M, ft < 65 ? 1 : 0)} m`],
  near: (nm) => [`${Math.round(nm * 607.6) * 10} ft`, `${Math.round(nm * 185.2) * 10} m`],
  far: (nm) => [`${r(nm, nm < 10 ? 1 : 0)} ${NM}`, `${r(nm * KMH, nm < 5 ? 1 : 0)} km`],
  span: (nm) => (nm < 0.25 ? both.near(nm) : [`${r(nm, nm < 10 ? 2 : 1)} ${NM}`, `${r(nm * KMH, nm < 5.4 ? 2 : 1)} km`]), // on the ruler
  temp: (c) => [`${r(c * 9 / 5 + 32)} °F`, `${r(c)} °C`],
};
export const pair = (p) => p.join(" · ");
/** The longest round length up to `most` for the scale: how long, in how many parts, and its name. `small` = how many of the small unit make one. */
export function nice(most, small) {
  const f = most < 0.1 ? small : 1, p = 10 ** Math.floor(Math.log10(most * f)), k = (most * f) / p, m = k >= 5 ? 5 : k >= 2 ? 2 : 1, a = (m * p) / f;
  return { a, n: m === 2 ? 4 : 5, name: (unit, tiny) => (a < 0.0999 ? `${r(a * small)} ${tiny}` : `${r(a, a < 0.999 ? 1 : 0)} ${unit}`) };
}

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
  const check = (x, limit, name, none, fmt) => {
    if (x == null) return missing.push(none);
    if (x >= limit) bad.push(`${name} ${pair(fmt(x))}`);
    else if (x >= limit * 0.75) care.push(`${name} ${pair(fmt(x))}`);
  };
  check(v.wind, limits.wind, tr("wind", "Wind"), tr("no wind forecast", "keine Windvorhersage"), both.speed);
  check(v.gust, limits.gust, tr("gusts", "Böen"), tr("no gusts forecast", "keine Böenvorhersage"), both.speed);
  check(v.wave, limits.wave, tr("waves", "Wellen"), tr("no waves forecast", "keine Wellenvorhersage"), both.height);
  // Steep, short waves are rough well below the height limit.
  if (v.wave >= 3 && v.wper != null) {
    if (v.wper <= v.wave) bad.push(tr(`steep waves, only ${r(v.wper)} s apart`, `steile Wellen, nur ${r(v.wper)} s Abstand`));
    else if (v.wper < v.wave * 1.6) care.push(tr(`short waves, ${r(v.wper)} s apart`, `kurze Wellen, ${r(v.wper)} s Abstand`));
  }
  if (v.vis != null) {
    if (v.vis < 0.5) bad.push(tr(`fog, visibility ${pair(both.far(v.vis))}`, `Nebel, Sicht ${pair(both.far(v.vis))}`));
    else if (v.vis < 2) care.push(tr(`poor visibility, ${pair(both.far(v.vis))}`, `schlechte Sicht, ${pair(both.far(v.vis))}`));
  }
  for (const w of warnings) (warningLevel(w) === 3 ? bad : care).push(event(w.event));
  if (bad.length) return { level: 3, why: bad.concat(care) };
  if (missing.length) return { level: 0, why: missing.concat(care) };
  if (care.length) return { level: 2, why: care };
  return v.wind < 5 ? { level: 2, why: [tr(`hardly any wind, ${pair(both.speed(v.wind))}: expect to motor`, `kaum Wind, ${pair(both.speed(v.wind))}: rechne mit dem Motor`)] } : { level: 1, why: [tr('wind, gusts and waves are within your limits', 'Wind, Böen und Wellen liegen in deinen Grenzen')] };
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
const f = (o) => new Intl.DateTimeFormat(LOCALE, { timeZone: Z, hour12: false, hourCycle: "h23", ...o });
const F = { day: f({ weekday: "short", day: "numeric", month: "short" }), time: f({ hour: "2-digit", minute: "2-digit" }), hour: f({ hour: "numeric" }) };
export const dayText = (t) => F.day.format(t).replace(".,", ","), timeText = (t) => F.time.format(t), hourOf = (t) => parseInt(F.hour.format(t), 10);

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
  return m < 1 ? tr('just now', 'gerade eben') : m < 60 ? tr(`${m} min ago`, `vor ${m} min`) : m < 48 * 60 ? tr(`${Math.round(m / 60)} h ago`, `vor ${Math.round(m / 60)} h`) : tr(`${Math.round(m / 1440)} days ago`, `vor ${Math.round(m / 1440)} Tagen`);
}

// ---- shipping lanes and restricted areas ---- reads areas.json, see tools/build_areas.py
// Kinds: lane, zone (between lanes), prec (ships cross), closed (only with permission), limited (open unless the Navy closes it), note, wide (a note, not drawn), rig.
// What half a mile costs there when looking for a way: so it crosses lanes the short way and goes round what may be closed, with every square of the grid it touches.
const TOLL = { lane: 4, zone: 4, prec: 3, limited: 60, closed: 120, rig: 120 };
const odd = (rings, x, y) => { let hit = false; for (const r of rings) for (let i = 1; i < r.length; i++) { const [ax, ay] = r[i - 1], [bx, by] = r[i]; if (ay > y !== by > y && x < ((bx - ax) * (y - ay)) / (by - ay) + ax) hit = !hit; } return hit; };
export class Areas {
  constructor(list = []) { this.list = list.map((a) => { const x = a.r.flat().map((p) => p[0]), y = a.r.flat().map((p) => p[1]); return { ...a, ...(german && a.nd ? { n: a.nd, t: a.td } : {}), x0: Math.min(...x), x1: Math.max(...x), y0: Math.min(...y), y1: Math.max(...y) }; }); }
  at(lat, lon) { return this.list.filter((a) => lon >= a.x0 && lon <= a.x1 && lat >= a.y0 && lat <= a.y1 && odd(a.r, lon, lat)); }
  // The tolls on the grid of the route check, 2 where there is nothing.
  tolls() {
    const { ny, nx, dy, dx, s, w } = GRID, out = new Uint8Array(ny * nx).fill(2);
    const put = (j, i, c) => { if (j >= 0 && i >= 0 && j < ny && i < nx) out[j * nx + i] = Math.max(out[j * nx + i], c); };
    for (const a of this.list) { const c = TOLL[a.k]; if (!c) continue;
      if (c > 4) for (const r of a.r) for (let i = 1; i < r.length; i++) { const [ax, ay] = r[i - 1], [bx, by] = r[i], n = Math.ceil(Math.max(Math.abs(bx - ax) / dx, Math.abs(by - ay) / dy) * 4) + 1; for (let q = 0; q <= n; q++) put(Math.floor((ay + ((by - ay) * q) / n - s) / dy), Math.floor((ax + ((bx - ax) * q) / n - w) / dx), c); }
      for (let j = Math.max(0, Math.floor((a.y0 - s) / dy)); j < ny && s + j * dy <= a.y1; j++) {
        const y = s + (j + 0.5) * dy, xs = []; for (const r of a.r) for (let i = 1; i < r.length; i++) { const [ax, ay] = r[i - 1], [bx, by] = r[i]; if (ay > y !== by > y) xs.push(((bx - ax) * (y - ay)) / (by - ay) + ax); } xs.sort((p, q) => p - q);
        for (let n = 0; n + 1 < xs.length; n += 2) for (let i = Math.max(0, Math.ceil((xs[n] - w) / dx - 0.5)); i < nx && w + (i + 0.5) * dx < xs[n + 1]; i++) put(j, i, c);
    } }
    return out;
  }
}
// Which way the ships go in a lane, at the part of it nearest to p.
export function flow(area, p) {
  if (!area.d) return null; const k = Math.cos((p.lat * Math.PI) / 180); let best = Infinity, out = null;
  for (let i = 1; i < area.d.length; i++) { const [ax, ay] = area.d[i - 1], [bx, by] = area.d[i], x = (bx - ax) * k, y = by - ay, f = Math.min(1, Math.max(0, ((p.lon - ax) * k * x + (p.lat - ay) * y) / (x * x + y * y))), d = Math.hypot((p.lon - ax) * k - f * x, p.lat - ay - f * y); if (d < best) { best = d; out = course({ lat: ay, lon: ax }, { lat: by, lon: bx }); } }
  return out;
}
// Where the ships of a lane come from for a boat on this heading.
export function side(head, ships) { const a = (ships + 180 - head + 720) % 360; return a < 30 || a > 330 ? tr('from ahead', 'von vorn') : a > 150 && a < 210 ? tr('from behind', 'von hinten') : a < 180 ? tr('from the right', 'von rechts') : tr('from the left', 'von links'); }
// What the way leads through, in order: [{ a, from, to, side }], from and to in miles after the start. The zone between two lanes only counts at an end, a mere corner only where asking is needed.
export function passes(way, areas) {
  const nm = long(way), n = Math.max(1, Math.ceil(nm / 0.05)), out = [];
  for (let k = 0; k <= n; k++) { const d = (nm * k) / n, p = along(way, d); for (const a of areas.at(p.lat, p.lon)) { const o = out.findLast((x) => x.a === a); if (o && d - o.to < 0.5) o.to = d; else out.push({ a, from: d, to: d }); } }
  return out.filter((o) => ASK[o.a.k] || o.from === 0 || o.to === nm || (o.a.k !== "zone" && o.to - o.from > 0.3)).map((o) => { const p = along(way, (o.from + o.to) / 2), f = flow(o.a, p); return { ...o, side: f == null ? null : side(p.head, f) }; });
}
const ASK = { closed: tr('permission needed', 'nur mit Erlaubnis'), limited: tr('ask first', 'erst fragen'), rig: tr('very close', 'ganz nah') }; // what makes a trip at least "caution"
export const asks = (k) => ASK[k];
const reasons = (areas) => Object.keys(ASK).map((k) => [k, [...new Set(areas.filter((a) => a.k === k).map((a) => a.n))]]).filter(([, n]) => n.length).map(([k, n]) => `${ASK[k]}: ${n.join(", ")}`);
// A rating at a spot inside these areas: good weather alone doesn't make it a good place to go.
export function there(rating, areas) { const w = reasons(areas); return w.length ? { level: rating.level === 1 ? 2 : rating.level, why: rating.level === 1 ? w : [...w, ...rating.why] } : rating; }

// ---- compass ----
// A phone's angles (deviceorientation) as a matrix from the phone to east, north and up. Android gives the matrix itself.
export function turned(alpha, beta, gamma) {
  const r = Math.PI / 180, a = Math.sin(alpha * r), A = Math.cos(alpha * r), b = Math.sin(beta * r), B = Math.cos(beta * r), g = Math.sin(gamma * r), G = Math.cos(gamma * r);
  return [A * G - a * b * g, -B * a, G * a * b + A * g, G * a + A * b * g, A * B, a * g - A * G * b, -B * g, b, B * G];
}
// Where the phone points, 0 to 360 from the matrix' north. Works flat (upper edge) and upright (back), also between. turn: how far the screen is turned.
export function facing(m, turn = 0) {
  const u = Math.sin((turn * Math.PI) / 180), v = Math.cos((turn * Math.PI) / 180), x = m[0] * u + m[1] * v - m[2], y = m[3] * u + m[4] * v - m[5];
  return Math.hypot(x, y) < 0.2 ? null : ((Math.atan2(x, y) * 180) / Math.PI + 360) % 360;
}
// How far magnetic north lies east of true north. Fitted to the World Magnetic Model for 2027 round Southern California.
export const declination = (lat, lon) => 11.37 + 0.192 * (Math.min(45, Math.max(25, lat)) - 33.5) - 0.204 * (Math.min(-108, Math.max(-130, lon)) + 119);
// A part of the way from one direction to another, the short way round.
export const swing = (from, to, part) => (from + ((((to - from) % 360) + 540) % 360 - 180) * part + 360) % 360;

// ---- route check ---- same rules and numbers as in the app's Core.kt
// A way round land and shallow water on a grid of about 500 m: water costs 1, close to a coast 2, land or less than 10 ft 400, shipping lanes and restricted areas what TOLL says. So there is always a way,
// also out of a harbour that is narrower than the grid; what's left of it on land is reported by voyage().
export const GRID = { s: 32.3, w: -121.02, ny: 488, nx: 674, dy: 0.005, dx: 0.006 }, SHALLOW = 10, NEAR = 1, HARD = 400, ROCKY = 8;
const SPOTS = [[0.5, 0.5], [0.1, 0.1], [0.1, 0.9], [0.9, 0.1], [0.9, 0.9]]; // where a square is looked at
export class Way {
  constructor(land, depth, features = [], areas = null, rocks = []) {
    this.land = land; this.depth = depth; this.c = new Uint8Array(GRID.ny * GRID.nx); this.toll = areas?.tolls() ?? new Uint8Array(GRID.ny * GRID.nx).fill(2);
    for (const m of rocks) { const j = Math.floor((m.lat - GRID.s) / GRID.dy), i = Math.floor((m.lon - GRID.w) / GRID.dx), k = j * GRID.nx + i; if (j >= 0 && i >= 0 && j < GRID.ny && i < GRID.nx) this.toll[k] = Math.max(this.toll[k], ROCKY); } // squares with a rock or wreck cost four times as much
    // Rocks and islets can lie between the points looked at.
    for (const f of features) for (const g of f.geometry.coordinates) { let w = 999, e = -999, s = 99, n = -99; for (const [x, y] of g) { w = Math.min(w, x); e = Math.max(e, x); s = Math.min(s, y); n = Math.max(n, y); }
      if (e - w < 0.01 && n - s < 0.01) { const j = Math.floor(((s + n) / 2 - GRID.s) / GRID.dy), i = Math.floor(((w + e) / 2 - GRID.w) / GRID.dx); if (j >= 0 && i >= 0 && j < GRID.ny && i < GRID.nx) this.c[j * GRID.nx + i] |= 2; } }
  }
  blocked(j, i) {
    if (j < 0 || i < 0 || j >= GRID.ny || i >= GRID.nx) return false;
    const k = j * GRID.nx + i;
    if (!(this.c[k] & 3)) { let hit = false; for (const [y, x] of SPOTS) { const lat = GRID.s + (j + y) * GRID.dy, lon = GRID.w + (i + x) * GRID.dx, d = this.depth?.feet(lat, lon); if (this.land(lon, lat) || (d != null && d < SHALLOW)) { hit = true; break; } } this.c[k] |= hit ? 2 : 1; }
    return (this.c[k] & 2) > 0;
  }
  cost(j, i) {
    if (j < 0 || i < 0 || j >= GRID.ny || i >= GRID.nx) return HARD;
    const k = j * GRID.nx + i;
    if (!(this.c[k] & 12)) { let near = false; for (let y = -2; y <= 2 && !near; y++) for (let x = -2; x <= 2; x++) if (this.blocked(j + y, i + x)) { near = true; break; } this.c[k] |= near ? 8 : 4; }
    return this.blocked(j, i) ? HARD : (this.c[k] & 8 ? 2 : 1) * this.toll[k] / 2;
  }
  // Miles times cost along the straight line; stops counting above `most`.
  straight(a, b, most = Infinity) {
    const nm = miles(a, b), n = Math.max(1, Math.ceil(nm / 0.15)); let s = 0;
    for (let k = 0; k < n && s <= most; k++) { const f = (k + 0.5) / n; s += (this.cost(Math.floor((a.lat + (b.lat - a.lat) * f - GRID.s) / GRID.dy), Math.floor((a.lon + (b.lon - a.lon) * f - GRID.w) / GRID.dx)) * nm) / n; }
    return s;
  }
  // The points of the way from a to b, both included.
  find(a, b) {
    const { ny, nx, dy, dx, s, w } = GRID, at = (p) => Math.min(ny - 1, Math.max(0, Math.floor((p.lat - s) / dy))) * nx + Math.min(nx - 1, Math.max(0, Math.floor((p.lon - w) / dx)));
    const from = at(a), to = at(b), h = dy * 60, v = dx * 60 * Math.cos((33.5 * Math.PI) / 180), tj = Math.floor(to / nx), ti = to % nx;
    const g = new Float64Array(ny * nx).fill(Infinity), back = new Int32Array(ny * nx).fill(-1), shut = new Uint8Array(ny * nx), q = new Heap(), left = (j, i) => Math.hypot((j - tj) * h, (i - ti) * v);
    g[from] = 0; q.push(left(Math.floor(from / nx), from % nx), from);
    while (q.n) {
      const k = q.pop(); if (k === to) break; if (shut[k]) continue; shut[k] = 1;
      const j = Math.floor(k / nx), i = k % nx, c = this.cost(j, i);
      for (let y = -1; y <= 1; y++) for (let x = -1; x <= 1; x++) {
        const jj = j + y, ii = i + x, m = jj * nx + ii; if ((!x && !y) || jj < 0 || ii < 0 || jj >= ny || ii >= nx || shut[m]) continue;
        // Between two squares by the corner: what's costly on either side counts in full.
        const e = x && y ? Math.max(this.cost(jj, i), this.cost(j, ii)) : 0, d = g[k] + Math.hypot(y * h, x * v) * Math.max(e >= TOLL.limited / 2 ? e : 0, (c + this.cost(jj, ii)) / 2); if (d < g[m]) { g[m] = d; back[m] = k; q.push(d + left(jj, ii), m); }
      }
    }
    const p = [b]; for (let k = back[to]; k >= 0 && k !== from; k = back[k]) p.push({ lat: s + (Math.floor(k / nx) + 0.5) * dy, lon: w + ((k % nx) + 0.5) * dx }); p.push(a); p.reverse();
    // Straight pieces as long as they cost hardly more than the steps they replace. The 3 is less than one look at land costs.
    const sum = [0]; for (let i = 1; i < p.length; i++) sum.push(sum[i - 1] + this.straight(p[i - 1], p[i]));
    const out = [p[0]]; for (let i = 0; i < p.length - 1; ) { let j = p.length - 1; for (; j > i + 1; j--) { const c = sum[j] - sum[i], most = c + Math.min(3, 0.5 + c * 0.02); if (this.straight(p[i], p[j], most) <= most) break; } out.push(p[j]); i = j; }
    return out;
  }
}
class Heap {
  k = []; v = []; get n() { return this.k.length; }
  push(k, v) { let i = this.k.length; this.k.push(k); this.v.push(v); while (i) { const p = (i - 1) >> 1; if (this.k[p] <= k) break; this.k[i] = this.k[p]; this.v[i] = this.v[p]; i = p; } this.k[i] = k; this.v[i] = v; }
  pop() { const out = this.v[0], k = this.k.pop(), v = this.v.pop(), n = this.k.length; if (n) { let i = 0; for (;;) { let c = 2 * i + 1; if (c >= n) break; if (c + 1 < n && this.k[c + 1] < this.k[c]) c++; if (this.k[c] >= k) break; this.k[i] = this.k[c]; this.v[i] = this.v[c]; i = c; } this.k[i] = k; this.v[i] = v; } return out; }
}
export const course = (a, b) => ((Math.atan2((b.lon - a.lon) * Math.cos(((a.lat + b.lat) / 2 * Math.PI) / 180), b.lat - a.lat) * 180) / Math.PI + 360) % 360;
export const long = (way) => way.slice(1).reduce((s, p, i) => s + miles(way[i], p), 0);
// Where the boat is `nm` miles after the start, and which way it heads.
export function along(way, nm) {
  for (let i = 1; i < way.length; i++) {
    const a = way[i - 1], b = way[i], d = miles(a, b);
    if (nm <= d || i === way.length - 1) { const f = d ? Math.min(1, nm / d) : 1; return { lat: a.lat + (b.lat - a.lat) * f, lon: a.lon + (b.lon - a.lon) * f, head: course(a, b), nm }; }
    nm -= d;
  }
}
// One stop for each hour under way and one for the arrival. h: hours since the departure.
export function stops(way, speed) {
  const nm = long(way), h = nm / speed, out = [];
  for (let k = 0; k < h - 0.1; k++) out.push({ ...along(way, k * speed), nm: k * speed, h: k });
  out.push({ ...along(way, nm), nm, h }); return out;
}
// Land and shallow water more than a mile away from both ends. The harbours themselves are left to the chart.
export function hazards(way, land, depth) {
  const nm = long(way); let onLand = 0, least = null;
  for (let d = NEAR; d <= nm - NEAR; d += 0.1) { const p = along(way, d); if (land(p.lon, p.lat)) onLand += 0.1; else { const ft = depth?.feet(p.lat, p.lon); if (ft != null && ft < SHALLOW && (least == null || ft < least)) least = Math.max(0, ft); } }
  return { land: onLand, shallow: least };
}
// How the wind comes in: 0 from ahead, 180 from behind.
export const windAngle = (head, wdir) => (wdir == null ? null : Math.abs(((wdir - head + 540) % 360) - 180));
export const pointOfSail = (a) => (a == null ? "" : a < 40 ? tr('against the wind', 'gegen den Wind') : a < 70 ? tr('close-hauled', 'hart am Wind') : a < 110 ? tr('beam reach', 'halber Wind') : a < 155 ? tr('broad reach', 'Raumwind') : tr('running', 'vor dem Wind'));
const ORDER = [2, 0, 1, 3]; // by level: good, then caution, then no rating, then bad
function dark(legs) {
  const d = legs.findIndex((l) => l.day), n = legs.findIndex((l, i) => i > d && !l.day), p = []; if (d < 0) return tr('in the dark all the way', 'die ganze Zeit im Dunkeln');
  if (d > 0) p.push(tr("until ", "bis ") + timeText(legs[d].t)); if (n > 0) p.push(tr("from ", "ab ") + timeText(legs[n].t)); return p.length ? tr("in the dark ", "im Dunkeln ") + p.join(tr(" and ", " und ")) : "";
}
// The whole trip for one departure. at(stop, t) gives { v, warnings } there and then.
export function voyage(list, dep, end, at, limits, danger = { land: 0, shallow: null }) {
  const legs = list.map((s) => { const t = dep + s.h * 36e5, { v, warnings } = at(s, t), x = rate(v, warnings, limits); return { ...s, t, v, ...x, day: daylight(t, s.lat, s.lon), angle: windAngle(s.head, v.wdir) }; });
  const arrive = legs.at(-1).t, worst = legs.reduce((a, b) => (ORDER[b.level] > ORDER[a.level] ? b : a)), night = dark(legs), why = []; let level = worst.level;
  if (arrive > end) { why.push(tr('the forecast ends before you arrive', 'die Vorhersage endet vor deiner Ankunft')); if (level !== 3) level = 0; }
  if (danger.land > 0.25) { why.push(tr(`the way crosses land for ${pair(both.far(danger.land))}`, `der Weg führt ${pair(both.far(danger.land))} über Land`)); level = 3; }
  const ask = reasons((danger.passes ?? []).map((p) => p.a)); if (ask.length) { why.push(...ask); if (level === 1) level = 2; }
  if (worst.level !== 1 && !(arrive > end && worst.level === 0)) { const same = legs.filter((l) => l.level === worst.level), a = timeText(same[0].t), b = timeText(same.at(-1).t); why.push(`${a === b ? tr("at ", "um ") + a : tr(`between ${a} and ${b}`, `zwischen ${a} und ${b}`)}: ${worst.why.join(", ")}`); }
  if (danger.shallow != null) { why.push(tr(`shallow water on the way, about ${pair(both.depth(danger.shallow))}`, `flaches Wasser unterwegs, etwa ${pair(both.depth(danger.shallow))}`)); if (level === 1) level = 2; }
  if (night) { why.push(night); if (level === 1) level = 2; }
  if (!why.length) why.push(tr('wind, gusts and waves stay within your limits all the way', 'Wind, Böen und Wellen bleiben den ganzen Weg in deinen Grenzen'));
  const most = (k) => legs.reduce((m, l) => (l.v[k] == null ? m : Math.max(m ?? 0, l.v[k])), null);
  return { dep, arrive, level, why, legs, wind: most("wind"), gust: most("gust"), wave: most("wave"), ahead: legs.filter((l) => l.angle != null && l.angle < 40 && l.v.wind >= 5).length };
}
// The best departure: good before caution before no rating before bad, then daylight, then close to the chosen time. slots: [{ t, level, day }]
export const best = (slots, t) => slots.reduce((a, b) => { const k = (x) => [ORDER[x.level], x.day ? 0 : 1, Math.abs(x.t - t)], p = k(a), q = k(b), i = p.findIndex((v, n) => v !== q[n]); return i >= 0 && q[i] < p[i] ? b : a; });

// ---- navigation ---- same rules and numbers as in the app's Core.kt
const BY = 0.1; // miles: this close, a corner or the destination counts as reached
// Where a boat at p is on the way and what to steer. nm: miles behind it, left: miles to go, off: miles beside the way, right: on its right side.
export function guide(way, p) {
  const k = Math.cos((p.lat * Math.PI) / 180), foot = (i) => {
    const a = way[i - 1], b = way[i], x = (b.lon - a.lon) * k, y = b.lat - a.lat, u = (p.lon - a.lon) * k, v = p.lat - a.lat, n = x * x + y * y, f = n ? Math.min(1, Math.max(0, (u * x + v * y) / n)) : 0;
    return { i, lat: a.lat + (b.lat - a.lat) * f, lon: a.lon + (b.lon - a.lon) * f, off: Math.hypot(u - f * x, v - f * y) * 60, right: x * v - y * u < 0 };
  };
  const last = way.length - 1; let at = foot(1); for (let i = 2; i <= last; i++) { const f = foot(i); if (f.off < at.off) at = f; }
  while (at.i < last && miles(p, way[at.i]) < BY) at = foot(at.i + 1);
  // Aims at the next corner, or back to the way when the boat is beside it. Never past the corner: that could be over land.
  const next = way[at.i], d = miles(at, next), ahead = Math.max(0.5, 3 * at.off), f = d > ahead ? ahead / d : 1, aim = { lat: at.lat + (next.lat - at.lat) * f, lon: at.lon + (next.lon - at.lon) * f };
  const rest = long(way.slice(at.i)), turn = at.i < last ? { nm: miles(p, next), to: course(next, way[at.i + 1]), by: bend(course(way[at.i - 1], next), course(next, way[at.i + 1])) } : null;
  return { i: at.i, off: at.off, right: at.right, aim, steer: course(p, aim), turn, left: miles(p, aim) + miles(aim, next) + rest, nm: long(way) - d - rest, arrived: miles(p, way[last]) < BY };
}
// Is there land on the straight line? The first steps don't count: at a dock the map is often a little off.
export function crosses(a, b, land) { const nm = miles(a, b); for (let d = 0.1; d < nm; d += 0.05) if (land(a.lon + ((b.lon - a.lon) * d) / nm, a.lat + ((b.lat - a.lat) * d) / nm)) return true; return false; }
// From one direction to another: -180 to 180, positive is to the right.
export const bend = (from, to) => ((((to - from) % 360) + 540) % 360) - 180;
// What to know now, the most urgent first. kn and cog: speed and course made good, null when unknown.
export function advice(g, kn, cog, passes = [], rock = null) {
  if (g.arrived) return [tr('you have arrived', 'du bist angekommen')]; const out = rock ? [tr(`careful, ${said(rock.m).split(/[:.]/)[0].toLowerCase()} ${pair(both.near(rock.nm))} ${rock.nm < 0.03 ? "away" : "ahead"}`, `Vorsicht, ${said(rock.m).split(/[:.]/)[0]}, ${pair(both.near(rock.nm))} ${rock.nm < 0.03 ? "entfernt" : "voraus"}`)] : [], t = cog == null || kn == null || kn < 1 ? 0 : bend(cog, g.steer), way = (d) => (d < 0 ? tr("left", "links") : tr("right", "rechts")), far = (nm) => pair(both.far(nm)), deg = (d) => `${Math.round(d) % 360}°`;
  if (Math.abs(t) > 10) out.push(tr(`turn ${Math.round(Math.abs(t) / 5) * 5}° to the ${way(t)}`, `${Math.round(Math.abs(t) / 5) * 5}° nach ${way(t)} drehen`));
  if (g.off > BY) out.push(tr(`${far(g.off)} ${g.right ? "right" : "left"} of the route`, `${far(g.off)} ${g.right ? "rechts" : "links"} der Route`));
  const l = passes.find((x) => x.a.k !== "zone" && x.to > g.nm && x.from - g.nm < 1); if (l) out.push(`${l.from - g.nm < 0.05 ? tr("now in", "jetzt hier") : `in ${far(l.from - g.nm)}`}: ${l.a.n}${l.side ? tr(`, ships come ${l.side}`, `, Schiffe kommen ${l.side}`) : ""}`);
  out.push(g.turn ? tr(`in ${far(g.turn.nm)} turn ${way(g.turn.by)} to ${deg(g.turn.to)}`, `in ${far(g.turn.nm)} nach ${way(g.turn.by)} auf ${deg(g.turn.to)}`) : tr('then straight to the destination', 'dann geradeaus zum Ziel')); return out;
}
// The line of where the boat has been: points [lat, lon, seconds]. A new one after 20 m; no line over a long gap.
export const moved = (a, p, acc = 0) => acc <= 50 && (!a || miles({ lat: a[0], lon: a[1] }, p) * 1852 > Math.max(20, acc));
export const joined = (a, b) => b[2] - a[2] < 600 || miles({ lat: a[0], lon: a[1] }, { lat: b[0], lon: b[1] }) < 0.3;
/** The red line in stretches without a pause of 3 hours; `parts` where there is no line over a gap. */
export function trips(track) {
  const out = []; let parts = [], last = null;
  const end = () => {
    if (parts.flat().length > 1) {
      const from = parts[0][0][2], to = parts.at(-1).at(-1)[2], a = from * 1000, b = to * 1000, nm = parts.reduce((s, p) => s + long(p.map(([lat, lon]) => ({ lat, lon }))), 0);
      out.push({ parts, from, to, nm, day: new Intl.DateTimeFormat("sv-SE", { timeZone: Z }).format(a), title: `${dayText(a)}, ${timeText(a)}–${dayText(a) === dayText(b) ? "" : `${dayText(b)}, `}${timeText(b)}` });
    }
    parts = [];
  };
  for (const m of track) { if (last && m[2] - last[2] >= 3 * 3600) end(); if (!parts.length || !joined(last, m)) parts.push([]); parts.at(-1).push(m); last = m; }
  end(); return out;
}
/** The file other programs read: https://www.topografix.com/GPX/1/1 */
export const gpx = (list) => `<?xml version="1.0" encoding="UTF-8"?>\n<gpx version="1.1" creator="Goodsail" xmlns="http://www.topografix.com/GPX/1/1">\n${list.map((t) => `<trk><name>Goodsail ${t.day}</name>\n${t.parts.map((p) => `<trkseg>\n${p.map((m) => `<trkpt lat="${m[0].toFixed(5)}" lon="${m[1].toFixed(5)}"><time>${new Date(m[2] * 1000).toISOString().replace(".000", "")}</time></trkpt>\n`).join("")}</trkseg>\n`).join("")}</trk>\n`).join("")}</gpx>\n`;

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

// ---- what the sea chart shows: buoys, lights, rocks, wrecks, soundings ---- (tools/build_chart.py)
export const said = (m) => (german && m.text[1]) || m.text[0]; // what a mark is, in the chosen language
export class Chart {
  constructor(j, buf) {
    this.made = j.made; this.contours = j.contours; this.icons = j.icons;
    this.marks = j.marks.map(([z, lon, lat, icon, name, label, t, hit]) => ({ z, lon, lat, icon: icon.replace("*", ""), lit: icon.endsWith("*"), name, label, text: j.texts[t], hit: hit === 1 }));
    this.dangers = this.marks.filter((m) => m.hit && m.icon !== "pile");
    const v = new DataView(buf), n = Math.floor(buf.byteLength / 7), a = this.soundings = new Array(n);
    for (let i = 0; i < n; i++) a[i] = { z: v.getUint8(7 * i) / 8, lon: -121.02 + (v.getUint16(7 * i + 1, true) / 65535) * 4.04, lat: 32.3 + (v.getUint16(7 * i + 3, true) / 65535) * 2.45, m: v.getInt16(7 * i + 5, true) / 10 };
  }
}
export const CLOSE = 0.1; // nm: closer than this to the way, a rock is worth a word
// Rocks, wrecks and obstructions close to the way, in the order one comes to them. Only the nearest within half a mile of way counts.
export function dangers(way, all) {
  const out = []; let done = 0;
  for (let i = 1; i < way.length; i++) {
    const a = way[i - 1], b = way[i], k = Math.cos((a.lat * Math.PI) / 180) * 60, x = (b.lon - a.lon) * k, y = (b.lat - a.lat) * 60, l = Math.hypot(x, y); if (!l) continue;
    const s = Math.min(a.lat, b.lat) - 0.01, n = Math.max(a.lat, b.lat) + 0.01, w = Math.min(a.lon, b.lon) - 0.01, e = Math.max(a.lon, b.lon) + 0.01;
    for (const m of all) {
      if (m.lat < s || m.lat > n || m.lon < w || m.lon > e) continue;
      const u = (m.lon - a.lon) * k, v = (m.lat - a.lat) * 60, f = Math.min(1, Math.max(0, (u * x + v * y) / (l * l))), off = Math.hypot(u - f * x, v - f * y);
      if (off < CLOSE) out.push({ m, nm: done + f * l, off, right: u * y - v * x > 0 });
    }
    done += l;
  }
  const kept = []; for (const o of out.sort((p, q) => p.off - q.off)) if (!kept.some((p) => Math.abs(p.nm - o.nm) < 0.5)) kept.push(o);
  return kept.sort((p, q) => p.nm - q.nm);
}
// The nearest danger the boat is heading for: within half a mile and close to its course, or right beside it.
export function ahead(p, cog, all) {
  let best = null; const k = Math.cos((p.lat * Math.PI) / 180) * 60;
  for (const m of all) {
    const v = (m.lat - p.lat) * 60; if (Math.abs(v) > 0.5) continue; const u = (m.lon - p.lon) * k, nm = Math.hypot(u, v); if (nm > 0.5 || (best && nm >= best.nm)) continue;
    const c = ((cog ?? 0) * Math.PI) / 180, fore = u * Math.sin(c) + v * Math.cos(c), side = Math.abs(u * Math.cos(c) - v * Math.sin(c));
    if (nm < 0.03 || (cog != null && fore > 0 && side < 0.03 + nm * 0.08)) best = { m, nm };
  }
  return best;
}
