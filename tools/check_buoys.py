"""Compares the forecast for the hour nearest to each measurement with the buoys. Run in the ingest container."""
import json, sys
from datetime import datetime
import numpy as np
D = sys.argv[1] if len(sys.argv) > 1 else "/data"
raw = open(D + "/forecast.bin", "rb").read(); n = int.from_bytes(raw[:4], "little"); h = json.loads(raw[4:4 + n])
a = np.frombuffer(raw, np.uint8, offset=4 + n).reshape(len(h["fields"]), h["hours"], h["ny"], h["nx"])
F = {f["name"]: (i, f["scale"]) for i, f in enumerate(h["fields"])}
T = lambda s: datetime.fromisoformat(s.replace("Z", "+00:00"))
def at(name, t, la, lo):
    i, s = F[name]; k = round((T(t) - T(h["start"])).total_seconds() / 3600)
    v = a[i, k, round((la - h["lat0"]) / h["step"]), round((lo - h["lon0"]) / h["step"])]
    return None if v == 255 else round(float(v) * s, 1)
err = {"wind": [], "dir": [], "wave": []}
for s in json.load(open(D + "/obs.json"))["stations"]:
    g = lambda n: at(n, s["time"], s["lat"], s["lon"])
    w, d, wv = g("wind"), g("wdir"), g("wave")
    print(f'{s["id"]:6} wind {s["wind"]} / {w}  from {s["wdir"]} / {d}  wave {s["wave"]} / {wv}')
    if s["wind"] is not None and w is not None: err["wind"].append(w - s["wind"])
    if s["wind"] and s["wind"] > 5 and s["wdir"] is not None: err["dir"].append((d - s["wdir"] + 180) % 360 - 180)
    if s["wave"] is not None and wv is not None: err["wave"].append(wv - s["wave"])
for k, v in err.items(): print(k, "n", len(v), "mean", round(float(np.mean(v)), 1), "abs", round(float(np.mean(np.abs(v))), 1))
for name, (i, s) in F.items():
    v = a[i]; ok = v != 255
    print(name, "missing", [round(100 * float((v[k] == 255).mean())) for k in (0, 24, 48, 60, 84)], "%  mean", [round(float(v[k][ok[k]].mean() * s), 1) if ok[k].any() else None for k in (0, 24, 48, 49, 60, 84)])
