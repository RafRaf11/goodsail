import test from "node:test"; import assert from "node:assert/strict"; import * as C from "../server/static/core.js"; import { readFileSync } from "node:fs";
const calm = { wind: 12, gust: 15, wave: 3, wper: 12, vis: 10 };
test("rating", () => {
  assert.equal(C.rate(calm, []).level, 1);
  assert.equal(C.rate({ ...calm, wind: 22 }, []).level, 3); assert.equal(C.rate({ ...calm, gust: 28 }, []).level, 3); assert.equal(C.rate({ ...calm, wave: 7 }, []).level, 3);
  assert.equal(C.rate({ ...calm, wind: 17 }, []).level, 2); assert.equal(C.rate({ ...calm, wind: 3 }, []).level, 2);
  assert.equal(C.rate({ ...calm, wave: 5, wper: 5 }, []).level, 3); assert.equal(C.rate({ ...calm, vis: 0.3 }, []).level, 3);
  assert.equal(C.rate({ ...calm, wave: null }, []).level, 0); assert.equal(C.rate({ ...calm, wave: null, wind: 30 }, []).level, 3); assert.equal(C.rate({ ...calm, wind: null }, []).level, 0);
  assert.equal(C.rate(calm, [{ event: "Gale Warning" }]).level, 3); assert.equal(C.rate(calm, [{ event: "Small Craft Advisory" }]).level, 2); assert.equal(C.rate(calm, [{ event: "Gale Watch" }]).level, 2);
  assert.equal(C.rate(calm, [], { wind: 10, gust: 28, wave: 7 }).level, 3);
});
test("both units", () => { assert.deepEqual(C.both.speed(22), ["22 kn", "41 km/h"]); assert.deepEqual(C.both.height(7), ["7.0 ft", "2.1 m"]); assert.deepEqual(C.both.temp(20), ["68 °F", "20 °C"]); });
test("reading a file, gaps and directions around north", () => {
  const head = { v: 1, made: "2026-12-25T00:00:00Z", start: "2026-12-25T00:00:00Z", hours: 1, lat0: 32, lon0: -120, step: 1, ny: 2, nx: 2, fields: [{ name: "wind", scale: 0.25 }, { name: "wdir", scale: 2 }] };
  let h = new TextEncoder().encode(JSON.stringify(head)); const b = new Uint8Array(4 + h.length + 8); new DataView(b.buffer).setUint32(0, h.length, true); b.set(h, 4); b.set([40, 80, 255, 255, 175, 5, 255, 255], 4 + h.length);
  const f = new C.Forecast(b.buffer), c = f.corners(32.5, -119.5);
  assert.equal(f.value("wind", 0, c), 15); const a = f.angle("wdir", 0, c); assert.ok(a < 0.01 || a > 359.99);
  assert.equal(f.corners(35, -119), null); assert.equal(f.value("wind", 5, c), null); assert.equal(f.value("wind", 0, f.corners(33, -120)), null);
});
test("daylight and windows", () => {
  const t = (s) => Date.parse(s);
  assert.equal(C.daylight(t("2026-12-25T20:00:00Z"), 33.9, -118.4), true); assert.equal(C.daylight(t("2026-12-25T14:40:00Z"), 33.9, -118.4), false); assert.equal(C.daylight(t("2026-12-25T15:10:00Z"), 33.9, -118.4), true);
  assert.equal(C.daylight(t("2026-12-26T00:40:00Z"), 33.9, -118.4), true); assert.equal(C.daylight(t("2026-12-26T01:05:00Z"), 33.9, -118.4), false);
  const h = [1, 1, 1, 2, 1, 1].map((level, i) => ({ t: i * 36e5, level, day: true })); assert.deepEqual(C.windows(h), [{ from: 0, to: 3 * 36e5 }]);
});
test("tide between low and high", () => { const s = { hl: [["2026-12-25T00:00:00Z", 0, "L"], ["2026-12-25T06:00:00Z", 6, "H"]] }; const x = C.tide(s, Date.parse("2026-12-25T03:00:00Z")); assert.ok(Math.abs(x.now - 3) < 1e-9 && x.rising); });

test("roads and lakes", async () => { const { readFileSync } = await import("node:fs"); const b = readFileSync(new URL("../server/static/roads.bin", import.meta.url)); const f = C.shapes(b.buffer.slice(b.byteOffset, b.byteOffset + b.length)).features; assert.ok(f.length > 10000); for (const { geometry: g, properties: p } of f) { assert.ok(p.k <= 6); for (const [x, y] of p.k === 4 ? g.coordinates[0] : g.coordinates) assert.ok(x > -180 && x < -34 && y > -26 && y < 77); } });
test("land index agrees with the plain check", async () => { const { readFileSync } = await import("node:fs"); const fs = JSON.parse(readFileSync(new URL("../server/static/map.json", import.meta.url))).land.features; const has = C.landIndex(fs); for (let i = 0; i < 1500; i++) { const x = -121 + ((i * 0.618) % 1) * 4, y = 32.3 + ((i * 0.414) % 1) * 2.4; assert.equal(has(x, y), fs.some((f) => C.inside(f.geometry, x, y))); } });

// ---- route check ---- the same cases as in CoreTest.kt
const sea = async () => { const { readFileSync } = await import("node:fs"); const get = (n) => { const b = readFileSync(new URL("../server/static/" + n, import.meta.url)); return b.buffer.slice(b.byteOffset, b.byteOffset + b.length); }; const f = JSON.parse(new TextDecoder().decode(get("map.json"))).land.features, land = C.landIndex(f), depth = new C.Depth(get("depth.bin")); const areas = new C.Areas(JSON.parse(new TextDecoder().decode(get("areas.json")))); return { land, depth, areas, way: new C.Way(land, depth, f), careful: new C.Way(land, depth, f, areas) }; };
const spot = (n) => C.PLACES.find((p) => p.name === n), near = (a, b, d) => assert.ok(Math.abs(a - b) <= d, `${a} is not ${b}`);
test("a way round land between all places", async () => {
  const { land, depth, way: w } = await sea();
  for (const a of C.PLACES) for (const b of C.PLACES) if (a !== b) { const p = w.find(a, b), h = C.hazards(p, land, depth), n = `${a.name} to ${b.name}`; assert.equal(h.land, 0, n); assert.equal(h.shallow, null, n); assert.ok(C.long(p) < C.miles(a, b) * 1.6 + 1, `${n}: ${C.long(p)}`); assert.deepEqual([p[0], p.at(-1)], [a, b]); }
  near(C.long(w.find(spot("Marina del Rey"), spot("Avalon"))), 37.6, 0.3); near(C.long(w.find(spot("Marina del Rey"), spot("Dana Point"))), 54.2, 0.5); // round Palos Verdes, 49 straight
  assert.ok(C.hazards([spot("Marina del Rey"), spot("Dana Point")], land, depth).land > 3);
});
const line = [{ lat: 33, lon: -119 }, { lat: 33.5, lon: -119 }]; // 30 miles north
test("stops every hour and at the end", () => {
  const s = C.stops(line, 8); assert.deepEqual(s.map((x) => +x.h.toFixed(2)), [0, 1, 2, 3, 3.75]); near(s[1].nm, 8, 1e-9); near(s[2].lat, 33.2665, 1e-3); near(s[0].head, 0, 1e-9); near(s.at(-1).lat, 33.5, 1e-9);
  assert.equal(C.stops(line, 10).length, 4); near(C.course(line[0], { lat: 33, lon: -118 }), 90, 1e-9);
  assert.equal(C.windAngle(350, 10), 20); assert.equal(C.windAngle(0, 180), 180); assert.equal(C.pointOfSail(20), "against the wind"); assert.equal(C.pointOfSail(90), "beam reach"); assert.equal(C.pointOfSail(170), "running");
});
test("rating of a whole trip", () => {
  const s = C.stops(line, 10), t = Date.parse("2026-12-26T18:00:00Z"), far = t + 1e9, go = (f, dep = t, end = far, danger) => C.voyage(s, dep, end, (x, at) => ({ v: { ...calm, wdir: 0, ...f?.(x) }, warnings: [] }), C.LIMITS, danger);
  let v = go(); assert.equal(v.level, 1); near(v.arrive - t, v.legs.at(-1).h * 36e5, 1); assert.equal(v.ahead, 4); assert.equal(v.wind, 12);
  v = go((x) => (x.h === 2 ? { gust: 30 } : {})); assert.equal(v.level, 3); assert.deepEqual(v.why, ["at 12:00: gusts 30 kn · 56 km/h"]); assert.equal(v.gust, 30);
  v = go((x) => (x.h >= 1 && x.h < 3 ? { wind: 18 } : {})); assert.equal(v.level, 2); assert.deepEqual(v.why, ["between 11:00 and 12:00: wind 18 kn · 33 km/h"]);
  assert.equal(go((x) => (x.h === 1 ? { wave: null } : {})).level, 0); assert.equal(go((x) => (x.h === 1 ? { wave: null } : x.h === 2 ? { wind: 40 } : {})).level, 3);
  v = go(null, t, t + 36e5); assert.equal(v.level, 0); assert.match(v.why[0], /ends before/); assert.equal(go(null, t, far, { land: 2, shallow: null }).level, 3); assert.equal(go(null, t, far, { land: 0, shallow: 6 }).level, 2);
  v = go(null, Date.parse("2026-12-26T23:00:00Z")); assert.equal(v.level, 2); assert.deepEqual(v.why, ["in the dark from 17:00"]); v = go(null, Date.parse("2026-12-26T14:00:00Z")); assert.deepEqual(v.why, ["in the dark until 07:00"]); assert.deepEqual(go(null, Date.parse("2026-12-26T06:00:00Z")).why, ["in the dark all the way"]);
});
test("best departure", () => { const s = [[0, 3, true], [1, 1, false], [2, 2, true], [3, 1, true], [4, 1, true], [5, 0, true]].map(([t, level, day]) => ({ t, level, day })); assert.equal(C.best(s, 0).t, 3); assert.equal(C.best(s, 5).t, 4); assert.equal(C.best([s[0], s[2], s[5]], 5).t, 2); assert.equal(C.best([s[0], s[5]], 0).t, 5); });

// ---- shipping lanes, restricted areas, compass ---- the same cases as in CoreTest.kt
test("restricted areas are left alone, lanes are crossed the short way", async () => {
  const { land, depth, areas, way, careful: w } = await sea(), ends = { "San Miguel Island": "limited", "San Clemente Island": "closed", "San Nicolas Island": "limited" };
  assert.deepEqual(areas.at(33.45, -118.17).map((a) => a.n), ["Southbound shipping lane"]); assert.deepEqual(areas.at(33.46, -118.13).map((a) => a.k), ["zone"]); assert.deepEqual(areas.at(33.65, -118.2).map((a) => a.k), ["prec"]);
  assert.deepEqual(areas.at(32.95, -118.6).map((a) => a.k), ["closed"]); assert.deepEqual(areas.at(32.9, -118.47), []); assert.deepEqual(areas.at(33.9, -118.6), []); // on San Clemente Island itself, and in open water
  for (const a of C.PLACES) for (const b of C.PLACES) if (a !== b) { const p = w.find(a, b), h = C.hazards(p, land, depth), n = `${a.name} to ${b.name}`; assert.equal(h.land, 0, n); assert.equal(h.shallow, null, n); assert.ok(C.long(p) < C.long(way.find(a, b)) * 1.15, n);
    assert.deepEqual(C.passes(p, areas).filter((x) => C.asks(x.a.k)).map((x) => x.a.k).sort(), [ends[a.name], ends[b.name]].filter(Boolean).sort(), n); }
  assert.deepEqual(C.passes(w.find(spot("Marina del Rey"), spot("Avalon")), areas).map((x) => [x.a.n, x.side]), [["North-westbound shipping lane", "from the left"], ["South-eastbound shipping lane", "from the right"]]);
  assert.deepEqual(C.passes(w.find(spot("Avalon"), spot("Marina del Rey")), areas).map((x) => [x.a.n, x.side]), [["South-eastbound shipping lane", "from the left"], ["North-westbound shipping lane", "from the right"]]);
  const lane = areas.list.find((a) => a.n === "North-westbound shipping lane"); near(C.flow(lane, { lat: 33.64, lon: -118.31 }), 270, 1); near(C.flow(lane, { lat: 33.9, lon: -118.9 }), 300, 1.5); near(C.flow(lane, { lat: 34.3, lon: -120.3 }), 285, 1.5);
  assert.deepEqual([C.side(0, 270), C.side(0, 90), C.side(90, 270), C.side(90, 90)], ["from the right", "from the left", "from ahead", "from behind"]);
});
test("a restricted area makes a trip caution", () => {
  const s = C.stops(line, 10), t = Date.parse("2026-12-26T18:00:00Z"), go = (...k) => C.voyage(s, t, t + 1e9, () => ({ v: { ...calm, wdir: 0 }, warnings: [] }), C.LIMITS, { land: 0, shallow: null, passes: k.map((x, i) => ({ a: { k: x, n: "Area " + i } })) });
  assert.equal(go("lane", "prec", "note", "wide").level, 1); let v = go("closed", "limited", "limited"); assert.equal(v.level, 2); assert.deepEqual(v.why, ["permission needed: Area 0", "ask first: Area 1, Area 2"]);
  const at = (level, ...k) => C.there({ level, why: ["w"] }, k.map((x) => ({ k: x, n: "X" }))); assert.deepEqual(at(1, "lane"), { level: 1, why: ["w"] }); assert.deepEqual(at(1, "closed"), { level: 2, why: ["permission needed: X"] }); assert.deepEqual(at(3, "limited"), { level: 3, why: ["ask first: X", "w"] });
});
test("compass", () => {
  const f = (a, b, g, turn) => C.facing(C.turned(a, b, g), turn); near(f(0, 0, 0), 0, 1e-9); near(f(90, 0, 0), 270, 1e-9); near(f(270, 45, 0), 90, 1e-9); near(f(200, 90, 0), 160, 1e-9); near(f(30, 60, 0), 330, 1e-9);
  near(f(0, 0, 0, 90), 90, 1e-9); near(f(0, 0, 0, 270), 270, 1e-9); // on its side the right or left edge is up
  near(C.declination(33.98, -118.45), 11.35, 0.1); near(C.declination(32.7, -117.2), 10.85, 0.1); near(C.declination(34.4, -120.5), 11.82, 0.1);
  near(C.swing(350, 10, 0.5), 0, 1e-9); near(C.swing(10, 350, 0.25), 5, 1e-9); near(C.swing(90, 180, 1), 180, 1e-9);
});

// ---- navigation ---- the same cases as in CoreTest.kt
test("navigation along the way", () => {
  const way = [{ lat: 33, lon: -119 }, { lat: 33.5, lon: -119 }, { lat: 33.5, lon: -118.4 }], at = (lat, lon) => C.guide(way, { lat, lon }), all = C.long(way); // 30 miles north, then 30 east
  let g = at(33.1, -119); near(g.steer, 0, 1e-6); near(g.off, 0, 1e-6); near(g.nm, 6, 0.02); near(g.left, all - 6, 0.02); near(g.turn.nm, 24, 0.03); near(g.turn.by, 90, 0.5); assert.equal(g.i, 1); assert.equal(g.arrived, false);
  g = at(33.1, -118.98); near(g.off, 1, 0.01); assert.equal(g.right, true); near(g.steer, 341.5, 0.5); // a mile beside it: back to the way three miles ahead
  g = at(33.1, -119.02); assert.equal(g.right, false); near(g.steer, 18.5, 0.5);
  g = at(33.499, -119); assert.equal(g.i, 2); near(g.steer, 90, 8); assert.equal(g.turn, null); near(g.left, 30, 0.1); // the corner counts as reached
  g = at(33.45, -118.7); assert.equal(g.i, 2); assert.equal(g.right, true); near(g.off, 3, 0.01);
  g = at(33.5, -118.401); assert.equal(g.arrived, true); near(g.nm, all, 0.1); g = at(32.9, -119); near(g.nm, 0, 1e-6); near(g.off, 6, 0.01); near(g.steer, 0, 1e-6);
  const wall = (lon, lat) => lat > 33.2 && lat < 33.21; assert.equal(C.crosses(way[0], way[1], wall), true); assert.equal(C.crosses(way[1], way[2], wall), false); assert.equal(C.crosses({ lat: 33.209, lon: -119 }, way[1], wall), false);
  assert.equal(C.bend(350, 10), 20); assert.equal(C.bend(10, 350), -20);
});
test("what navigation says", () => {
  const way = [{ lat: 33, lon: -119 }, { lat: 33.5, lon: -119 }, { lat: 33.5, lon: -118.4 }], g = C.guide(way, { lat: 33.1, lon: -119 }), lane = { a: { k: "lane", n: "Lane" }, from: 6.5, to: 7.5, side: "from the left" };
  assert.deepEqual(C.advice(g, 5, 2), ["in 24 nm · 44 km turn right to 90°"]); assert.deepEqual(C.advice(g, 5, 31)[0], "turn 30° to the left"); assert.equal(C.advice(g, 0.4, 90).length, 1); assert.equal(C.advice(g, null, null).length, 1);
  assert.equal(C.advice(g, 5, 0, [lane])[0], "in 0.5 nm · 0.9 km: Lane, ships come from the left"); assert.equal(C.advice(g, 5, 0, [{ ...lane, from: 5 }])[0], "now in: Lane, ships come from the left"); assert.equal(C.advice(g, 5, 0, [{ ...lane, from: 8, to: 9 }]).length, 1);
  assert.equal(C.advice(C.guide(way, { lat: 33.1, lon: -118.98 }), 5, 340)[0], "1.0 nm · 1.9 km right of the route"); assert.deepEqual(C.advice(C.guide(way, way[2]), 5, 0), ["you have arrived"]);
});
test("the line of where the boat has been", () => {
  const a = [33, -119, 1000], p = (m) => ({ lat: 33 + m / 111120, lon: -119 }); assert.equal(C.moved(null, p(0)), true); assert.equal(C.moved(a, p(10)), false); assert.equal(C.moved(a, p(30)), true); assert.equal(C.moved(a, p(30), 40), false); assert.equal(C.moved(a, p(900), 80), false);
  assert.equal(C.joined(a, [33.1, -119, 1500]), true); assert.equal(C.joined(a, [33.1, -119, 9000]), false); assert.equal(C.joined(a, [33.001, -119, 9000]), true);
});
test("the red line as a file", () => {
  const day = 1798300800, m = (h, lat) => [lat, -118.5, day + h * 3600]; // 26 Dec 2026, 8:00 in California
  const all = [m(0, 33), m(0.1, 33.01), m(1, 33.1), m(1.1, 33.11), m(9, 33.11), m(9.1, 33.12), m(30, 33.5)], list = C.trips(all);
  assert.deepEqual(list.map((t) => t.parts.map((p) => p.length)), [[2, 2], [2]]); assert.equal(list[0].day, "2026-12-26"); assert.equal(list[0].title, "Sat, Dec 26, 08:00–09:06"); assert.ok(Math.abs(list[0].nm - 1.2) < 0.01);
  const x = C.gpx(list); assert.equal(x.match(/<trk>/g).length, 2); assert.equal(x.match(/<trkseg>/g).length, 3); assert.ok(x.includes('<trkpt lat="33.00000" lon="-118.50000"><time>2026-12-26T16:00:00Z</time></trkpt>')); assert.deepEqual(C.trips([]), []);
});

test("sea chart: rocks close to the way, and the one ahead", () => {
  const rock = (lat, lon) => ({ lat, lon, text: ["Rock: dry at low tide."] }), a = { lat: 33, lon: -118 }, b = { lat: 33.2, lon: -118 };
  const list = [rock(33.05, -118.001), rock(33.051, -118.0005), rock(33.1, -117.9), rock(33.15, -117.9985)], d = C.dangers([a, b], list);
  assert.equal(d.length, 2); assert.equal(d[0].m, list[1]); assert.equal(d[0].right, false); assert.equal(d[1].right, true); assert.ok(Math.abs(d[1].nm - 9) < 0.02 && Math.abs(d[1].off - 0.0755) < 0.002);
  assert.equal(C.ahead({ lat: 33.046, lon: -118.001 }, 0, list).m, list[0]); assert.equal(C.ahead({ lat: 33.046, lon: -118.001 }, 180, list), null); assert.equal(C.ahead({ lat: 33.046, lon: -118.001 }, null, list), null);
  assert.match(C.advice({ steer: 0, off: 0, turn: null }, 5, 0, [], { m: list[0], nm: 0.2 })[0], /careful, rock 1220 ft · 370 m ahead/);
});
test("the chart files are whole", () => {
  const dir = new URL("../server/static/", import.meta.url), j = JSON.parse(readFileSync(new URL("marks.json", dir))), s = readFileSync(new URL("soundings.bin", dir)), c = new C.Chart(j, s.buffer.slice(s.byteOffset, s.byteOffset + s.length));
  assert.ok(c.marks.length > 8000 && c.soundings.length > 40000 && c.dangers.length > 2000);
  for (const m of c.marks) assert.ok(c.icons[m.icon] && m.text?.length === 2 && m.lat > 32.2 && m.lat < 34.8 && m.lon > -121.1 && m.lon < -116.9);
  for (let i = 1; i < c.marks.length; i++) assert.ok(c.marks[i].z >= c.marks[i - 1].z);
  assert.ok(c.marks.some((m) => m.icon === "safe" && m.name.startsWith("Newport Harbor") && m.label.includes("Mo(A)W 8s")));
});
test("numbers on the ruler and the scale of the map", () => {
  const span = (nm) => C.pair(C.both.span(nm)); assert.deepEqual([0.1, 1.5, 7, 26.4].map(span), ["610 ft · 190 m", "1.50 nm · 2.78 km", "7.00 nm · 13.0 km", "26.4 nm · 48.9 km"]);
  for (const [most, name] of [[9.9, "5 nm"], [260, "200 nm"], [1.3, "1 nm"], [0.4, "0.2 nm"], [0.1, "0.1 nm"], [0.09, "500 ft"]]) assert.equal(C.nice(most, 6076.12).name("nm", "ft"), name);
  assert.equal(C.nice(0.07, 1000).name("km", "m"), "50 m");
});
