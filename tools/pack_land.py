"""The app's copy of map.json, quick to read: land.bin (kind, count, steps as in roads.bin, 1e-5 degrees) and zones.json.
python pack_land.py server/static android/app/src/main/assets"""
import json, sys
src, out = sys.argv[1:3]; m = json.load(open(src + "/map.json"))
def num(n):
    o = bytearray()
    while n > 127: o.append(n & 127 | 128); n >>= 7
    o.append(n); return o
zz = lambda v: num((v << 1) ^ (v >> 63))
def ring(kind, r):
    o = bytearray([kind]) + num(len(r)); x = y = 0
    for p in r: a, b = round(p[0] * 1e5), round(p[1] * 1e5); o += zz(a - x) + zz(b - y); x, y = a, b
    return o
b = bytearray(); n = 0
for f in m["land"]["features"]:
    for r in f["geometry"]["coordinates"]: b += ring(5, r); n += 1
open(out + "/land.bin", "wb").write(b)
json.dump(m["zones"], open(out + "/zones.json", "w"), separators=(",", ":")); print(n, "rings,", len(b), "bytes")
