"""Adds the land around the forecast area (Natural Earth, public domain) to map.json, roads.bin and names.json. Run once, after build_map.py and build_detail.py.
python build_wide.py ne_dir static_dir   (shapely needed; ne_dir has ne_10m_*.geojson)
In roads.bin these are motorways (0), lakes (4) and country borders (6); in names.json levels 5 (big city) to 7."""
import json, sys
from shapely import make_valid
from shapely.geometry import Polygon, box, shape
from shapely.ops import linemerge, unary_union
ne, st = sys.argv[1:]
FINE, ROADS, WIDE = box(-124.4, 30.3, -113.6, 36.7), box(-121.2, 32.2, -116.85, 34.95), box(-179, -25, -35, 76)
NEAR = box(-132, 12, -84, 49.2)          # finer here, coarser further away
load = lambda n: json.load(open(f"{ne}/ne_10m_{n}.geojson"))["features"]
geoms = lambda n, ok=lambda p: True: [g for f in load(n) if f["geometry"] and ok(f["properties"]) and (g := shape(f["geometry"])).intersects(WIDE)]
polys = lambda g: [p for p in getattr(g, "geoms", [g]) if p.geom_type == "Polygon"]
lines = lambda g: [p for p in getattr(g, "geoms", [g]) if p.geom_type == "LineString" and not p.is_empty]
m = json.load(open(st + "/map.json")); fine = unary_union([make_valid(shape(f["geometry"])) for f in m["land"]["features"]]).intersection(FINE)
raw = unary_union([make_valid(g) for n in ("land", "minor_islands") for g in geoms(n)]).intersection(WIDE)
thin = lambda g, tol: unary_union([make_valid(p.simplify(tol)) for p in polys(g)])
near = thin(raw, .008).intersection(NEAR).difference(FINE); far = thin(raw, .07).difference(NEAR)   # first thinner, then cut: the cuts stay straight
land = unary_union([fine, near.buffer(1e-6, join_style="mitre"), far.buffer(1e-3, join_style="mitre")])
keep = [p for p in polys(land) if p.intersects(FINE) or p.area > (4e-4 if p.intersects(NEAR) else .15)]
ring = lambda r: [[round(x, 5), round(y, 5)] for x, y in r.coords]
m["land"]["features"] = [{"type": "Feature", "properties": {}, "geometry": {"type": "Polygon", "coordinates": [ring(p.exterior)] + [ring(i) for i in p.interiors if Polygon(i).area > 1e-7]}} for p in keep]
json.dump(m, open(st + "/map.json", "w"), separators=(",", ":")); print("land", len(keep), "points", sum(len(r) for f in m["land"]["features"] for r in f["geometry"]["coordinates"]))
def num(n):
    o = bytearray()
    while n > 127: o.append(n & 127 | 128); n >>= 7
    o.append(n); return o
zz = lambda v: num((v << 1) ^ (v >> 63))
out = bytearray()
def put(kind, c):
    q = [(round(x * 1e5), round(y * 1e5)) for x, y in c]; out.append(kind); out.extend(num(len(q))); a = b = 0
    for x, y in q: out.extend(zz(x - a)); out.extend(zz(y - b)); a, b = x, y
road = [g.intersection(NEAR).difference(ROADS) for g in geoms("roads", lambda p: p["type"] == "Major Highway" and p["scalerank"] <= 6)]
merged = linemerge([l for g in road for l in lines(g)]); n = 0
for l in lines(merged):
    if l.length > .1: put(0, l.simplify(.006).coords); n += 1
print("roads", n, len(out))
for g in geoms("admin_0_boundary_lines_land"):
    for l in lines(g.intersection(WIDE)): put(6, l.simplify(.004 if l.intersects(NEAR) else .03).coords)
for g in geoms("lakes", lambda p: p["scalerank"] <= 6):
    for p in polys(make_valid(g).intersection(NEAR).difference(ROADS)):
        if p.area > .02: put(4, p.simplify(.005).exterior.coords)
open(st + "/roads.bin", "ab").write(out); print("added", len(out))
names = json.load(open(st + "/names.json")); have = {x[0] for x in names if x[3] != 9}
for x in names:
    if x[0] in ("Los Angeles", "San Diego"): x[3] = 5
add = []
for f in load("populated_places_simple"):
    p = f["properties"]; x, y = f["geometry"]["coordinates"][:2]; pt = shape(f["geometry"])
    if not pt.within(NEAR) or pt.within(ROADS) or p["name"] in have: continue
    r = p["scalerank"]; level = 5 if r <= 3 else 6 if r <= 6 else 7
    add.append((r, -p["pop_max"], [p["name"], round(y, 4), round(x, 4), level]))
names = [a[2] for a in sorted(add) if a[2][3] == 5] + names + [a[2] for a in sorted(add) if a[2][3] > 5]
json.dump(names, open(st + "/names.json", "w"), separators=(",", ":"), ensure_ascii=False); print("names", len(add))
from shapely.geometry import Point
from shapely.prepared import prep
q = prep(unary_union(keep))
for name, x, y, want in (("Guadalupe I", -118.28, 29.03, 1), ("Mexico City", -99.1, 19.4, 1), ("Gulf of California", -111.3, 26.6, 0), ("Socorro I", -110.97, 18.8, 1), ("Catalina", -118.42, 33.39, 1), ("Channel", -119.5, 34.2, 0), ("Vancouver I", -125.5, 49.6, 1), ("Seam N", -121, 36.7, 1), ("Seam E", -113.6, 33, 1), ("Seam S", -115.5, 30.3, 1), ("Pacific", -128, 40, 0), ("San Francisco sea", -122.8, 37.7, 0)):
    print(name, "ok" if q.contains(Point(x, y)) == bool(want) else "WRONG")
