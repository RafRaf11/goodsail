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
