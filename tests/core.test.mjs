import test from "node:test"; import assert from "node:assert/strict"; import * as C from "../server/static/core.js";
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
const sea = async () => { const { readFileSync } = await import("node:fs"); const get = (n) => { const b = readFileSync(new URL("../server/static/" + n, import.meta.url)); return b.buffer.slice(b.byteOffset, b.byteOffset + b.length); }; const f = JSON.parse(new TextDecoder().decode(get("map.json"))).land.features, land = C.landIndex(f), depth = new C.Depth(get("depth.bin")); return { land, depth, way: new C.Way(land, depth, f) }; };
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
