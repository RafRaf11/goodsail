"""Turns NOAA's elevation model (tools/README in CLAUDE.md for the link) into static/depth.bin: feet below sea level, int16, north row first."""
import gzip, json, sys
import numpy as np
from PIL import Image
a = np.array(Image.open(sys.argv[1]))
print(a.shape, a.min(), a.max())
d = np.clip(np.round(-a / .3048), -32000, 32000).astype("<i2")
h = json.dumps({"north": 34.75, "west": -121.02, "dlat": 2.45 / a.shape[0], "dlon": 4.04 / a.shape[1], "ny": a.shape[0], "nx": a.shape[1]}).encode()
h += b" " * (-(len(h) + 4) % 8)
b = len(h).to_bytes(4, "little") + h + d.tobytes()
open(sys.argv[2], "wb").write(b); open(sys.argv[2] + ".gz", "wb").write(gzip.compress(b, 9)); print(len(b))
for n, la, lo in (("San Pedro Valley", 33.62, -118.33), ("off Point Fermin", 33.69, -118.25), ("Santa Cruz Basin", 33.8, -119.5)): print(n, d[int((34.75 - la) / 2.45 * a.shape[0]), int((lo + 121.02) / 4.04 * a.shape[1])], "ft")
