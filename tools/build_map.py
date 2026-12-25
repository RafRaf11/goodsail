"""Builds static/map.json: land polygons from OpenStreetMap's coastline and the forecast zones of the weather service.
python build_map.py coast.json zones_dir out.json   (shapely needed)"""
import glob, json, sys
from shapely import set_precision
from shapely.geometry import LineString, MultiPolygon, Point, Polygon, box, shape, mapping
from shapely.ops import linemerge, polygonize, unary_union
from shapely.strtree import STRtree
W, S, E, N = -124.4, 30.3, -113.6, 36.7      # wider than the map can be moved
area = box(W, S, E, N)
ways = [LineString([(p["lon"], p["lat"]) for p in w["geometry"]]) for w in json.load(open(sys.argv[1]))["elements"]]
cut = [g for w in ways for g in getattr(w.intersection(area), "geoms", [w.intersection(area)]) if g.geom_type == "LineString" and g.length]
faces = list(polygonize(unary_union(cut + [area.exterior])))
tree = STRtree(cut)
land = []
for f in faces:  # In OpenStreetMap land is on the left of a coastline. Vote with points just beside it.
    vote = 0
    for i in tree.query(f, "intersects"):
        c = list(cut[i].coords)
        for a, b in list(zip(c, c[1:]))[::3]:
            dx, dy = b[0] - a[0], b[1] - a[1]; L = (dx * dx + dy * dy) ** .5
            if L:
                m = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2); e = 2e-5
                vote += f.contains(Point(m[0] - dy / L * e, m[1] + dx / L * e)) - f.contains(Point(m[0] + dy / L * e, m[1] - dx / L * e))
    if vote > 0: land.append(f)
u = unary_union(land).simplify(.00006)
polys = [p for p in getattr(u, "geoms", [u]) if p.area > 3e-8]
r = lambda ring: [[round(x, 5), round(y, 5)] for x, y in ring.coords]
feats = [{"type": "Feature", "properties": {}, "geometry": {"type": "Polygon", "coordinates": [r(p.exterior)] + [r(i) for i in p.interiors if Polygon(i).area > 1e-7]}} for p in polys]
zones = []
for f in sorted(glob.glob(sys.argv[2] + "/*.json")):
    d = json.load(open(f))
    if d.get("geometry"):
        g = shape(d["geometry"]).buffer(0).simplify(.004).intersection(area)
        if g.area > .001: zones.append({"type": "Feature", "properties": {"id": d["properties"]["id"], "name": d["properties"]["name"]}, "geometry": json.loads(json.dumps(mapping(set_precision(g, .001))))})
json.dump({"land": {"type": "FeatureCollection", "features": feats}, "zones": {"type": "FeatureCollection", "features": zones}}, open(sys.argv[3], "w"), separators=(",", ":"))
print(len(ways), "ways", len(faces), "faces", len(polys), "land", sum(len(x) for f in feats for x in f["geometry"]["coordinates"]), "points", [z["properties"]["id"] for z in zones])
for name, x, y, want in (("LA downtown", -118.25, 34.05, 1), ("Catalina", -118.42, 33.39, 1), ("San Clemente I", -118.48, 32.9, 1), ("Channel", -119.5, 34.2, 0), ("SD Bay", -117.13, 32.66, 0), ("Santa Cruz I", -119.75, 34.02, 1), ("Tijuana", -117.0, 32.45, 1), ("Open sea", -120.5, 32.8, 0), ("Newport", -117.88, 33.58, 0)):
    print(name, "ok" if any(p.contains(Point(x, y)) for p in polys) == bool(want) else "WRONG")
