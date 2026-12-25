"""Roads, lakes and names on land, from OpenStreetMap, packed small for website and app.
python build_detail.py osm_dir out_dir   (shapely needed; osm_dir has roads.json, lakes.json, places.json from Overpass, queries below)
  [out:json];way[highway~"^(motorway|trunk|primary|secondary)$"](BOX);out tags geom;
  [out:json];(way[natural=water](if:length()>1500)(BOX);rel[natural=water][name](BOX););out geom;
  [out:json];node[place~"^(city|town|village|suburb)$"][name](BOX);out;          BOX = 32.2,-121.2,34.95,-116.85
roads.bin: per shape uint8 kind (0 motorway, 1 trunk, 2 primary, 3 secondary, 4 water area), then varint point count, then zigzag varints:
lon, lat of the first point and the steps to the next ones, in 1/100000 degree.
names.json: [[name, lat, lon, level]], level 0 = largest city ... 4 = district, 9 = road number."""
import json, re, sys
from shapely.geometry import LineString, Polygon, box
from shapely.ops import linemerge, polygonize, unary_union
from shapely.strtree import STRtree
KIND = {"motorway": 0, "trunk": 1, "primary": 2, "secondary": 3}
load = lambda n: json.load(open(f"{sys.argv[1]}/{n}.json"))["elements"]
def zz(v):
    v = (v << 1) ^ (v >> 63); o = bytearray()
    while v > 127: o.append(v & 127 | 128); v >>= 7
    o.append(v); return bytes(o)
def count(n):
    o = bytearray()
    while n > 127: o.append(n & 127 | 128); n >>= 7
    o.append(n); return bytes(o)
out, points = bytearray(), [0] * 5
def put(kind, c):
    q = []
    for x, y in c:
        p = (round(x * 1e5), round(y * 1e5))
        if not q or p != q[-1]: q.append(p)
    if len(q) < 2: return
    out.append(kind); out.extend(count(len(q))); px = py = 0; points[kind] += len(q)
    for x, y in q: out.extend(zz(x - px)); out.extend(zz(y - py)); px, py = x, y

roads, signs = {0: [], 1: [], 2: [], 3: []}, {}
for w in load("roads"):
    k = KIND[w["tags"]["highway"]]; g = [(p["lon"], p["lat"]) for p in w["geometry"] if p]
    if len(g) > 1: roads[k].append(LineString(g))
    ref = re.match(r"(I|US|CA|MEX) \d+D?", w["tags"].get("ref", ""))
    if k < 2 and ref and len(g) > 1: signs.setdefault(ref[0], []).append(g[len(g) // 2])
lines = lambda g: [x for x in getattr(g, "geoms", [g]) if x.geom_type == "LineString"]
for k, tol in ((3, .00012), (2, .0001), (1, .00006), (0, .00006)):
    m = sorted((l.simplify(tol) for l in lines(linemerge(roads[k]))), key=lambda l: -l.length)
    # Both directions of a road are separate lines next to each other: keep one.
    fat = [l.buffer(.00035, quad_segs=2, cap_style="flat") for l in m]; tree = STRtree(fat); n = 0
    for i, l in enumerate(m):
        near = [fat[j] for j in tree.query(l) if j < i]
        for part in lines(l.difference(unary_union(near)) if near else l):
            if part.length > (.0012 if near else .0006): put(k, part.coords); n += 1
    print(k, len(m), "->", n, points[k], "points", len(out))
for e in load("lakes"):
    if e["tags"].get("water") in ("basin", "ditch", "drain", "stream", "wastewater", "canal"): continue
    ls = [e["geometry"]] if e["type"] == "way" else [m["geometry"] for m in e["members"] if m.get("role") in ("outer", "") and m.get("geometry")]
    ls = [LineString([(p["lon"], p["lat"]) for p in g if p]) for g in ls if len([p for p in g if p]) > 1]
    for p in polygonize(unary_union(ls)) if ls else []:
        if p.area > 4e-6: put(4, p.simplify(.00008).exterior.coords)
names = []
for e in load("places"):
    t = e["tags"]; kind = t["place"]; pop = int(re.sub(r"\D", "", t.get("population", "")) or 0)
    level = 4 if kind in ("suburb", "village") else 0 if pop > 400000 else 1 if pop > 140000 else 2 if kind == "city" or pop > 40000 else 3
    if t["name"] in ("Santa Barbara", "Oceanside"): level = 0
    names.append((level, -pop, [t.get("name:en") or t["name"], round(e["lat"], 4), round(e["lon"], 4), level]))
names = [n for _, _, n in sorted(names)]
for ref, ps in sorted(signs.items()):   # a road number about every 12 km
    kept = []
    for x, y in ps:
        if all(abs(x - a) + abs(y - b) > .13 for a, b in kept): kept.append((x, y)); names.append([ref.replace("CA ", "").replace("MEX ", ""), round(y, 4), round(x, 4), 9])
open(sys.argv[2] + "/roads.bin", "wb").write(out); json.dump(names, open(sys.argv[2] + "/names.json", "w"), separators=(",", ":"), ensure_ascii=False)
print("points", points, "bytes", len(out), "names", len(names))
