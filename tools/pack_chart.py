"""Packs the chart tiles into one file for the Android app. python pack_chart.py /data/chart out.bin
uint32 count, then per tile: uint8 zoom, uint16 x, uint16 y, uint32 offset, uint32 length (little endian, sorted), then the WebP files."""
import json, struct, sys
idx = json.load(open(sys.argv[1] + "/index.json"))
t = sorted(tuple(map(int, k.split("/"))) for k in idx["tiles"])
blobs = [open(f"{sys.argv[1]}/{z}/{x}/{y}.webp", "rb").read() for z, x, y in t]
at, head, body, seen = 4 + 13 * len(t), b"", b"", {}
for k, b in zip(t, blobs):
    if b not in seen:                       # empty sea is always the same picture
        seen[b] = at + len(body); body += b
    head += struct.pack("<BHHII", *k, seen[b], len(b))
open(sys.argv[2], "wb").write(struct.pack("<I", len(t)) + head + body)
print(len(t), "tiles", len(seen), "different", round((len(head) + len(body)) / 1e6, 1), "MB")
