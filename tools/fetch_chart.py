"""Fetches NOAA's ready-made chart tiles once and keeps them as WebP for offline use, gently. python fetch_chart.py /data/chart [maxzoom]
Run it again to refresh (after deleting the folder)."""
import io, json, math, os, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
from PIL import Image
OUT, MAXZ = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 12
W, S, E, N = -121.1, 32.2, -116.95, 34.8
URL = "https://gis.charttools.noaa.gov/arcgis/rest/services/MarineChart_Services/NOAACharts/MapServer/tile/{}/{}/{}"  # its zoom counts from 2
tx = lambda lon, z: int((lon + 180) / 360 * 2 ** z)
ty = lambda lat, z: int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * 2 ** z)


def one(t):
    z, x, y = t
    p = f"{OUT}/{z}/{x}/{y}.webp"
    for n in range(5):
        if os.path.exists(p):
            return os.path.getsize(p)
        try:
            raw = urllib.request.urlopen(urllib.request.Request(URL.format(z - 2, y, x), headers={"User-Agent": "sailing-forecast-app"}), timeout=60).read()
            os.makedirs(os.path.dirname(p), exist_ok=True)
            im = Image.open(io.BytesIO(raw)).convert("RGBA")
            Image.alpha_composite(Image.new("RGBA", im.size, "white"), im).convert("RGB").save(p + ".tmp", "WEBP", quality=60, method=6)
            os.replace(p + ".tmp", p)
            time.sleep(.1)
        except Exception as e:
            print(t, repr(e)[:120], flush=True); time.sleep(3 * (n + 1))
    return None


tiles = [(z, x, y) for z in range(6, MAXZ + 1) for x in range(tx(W, z), tx(E, z) + 1) for y in range(ty(N, z), ty(S, z) + 1)]
with ThreadPoolExecutor(4) as pool:
    sizes = list(pool.map(one, tiles))
print(len(tiles), "tiles", sizes.count(None), "missing", round(sum(filter(None, sizes)) / 1e6, 1), "MB")
if None not in sizes:
    json.dump({"minzoom": 6, "maxzoom": MAXZ, "bytes": sum(sizes), "made": time.strftime("%Y-%m-%d"), "tiles": ["/".join(map(str, t)) for t in tiles]}, open(OUT + "/index.json", "w"))
