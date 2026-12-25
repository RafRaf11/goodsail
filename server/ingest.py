"""Fetches the free NOAA data for Southern California and writes small files the app can keep offline.

Everything lands on one regular grid (0.04 degrees, the grid of the current model). See FIELDS for the byte format."""
import csv, gzip, io, json, math, os, re, time, urllib.error, urllib.parse, urllib.request
from datetime import datetime, timedelta, timezone
import numpy as np

DATA = os.environ.get("GOODSAIL_DATA", "/data")
UA = {"User-Agent": "sailing-forecast-app"}
LAT0, LON0, STEP, NY, NX = 32.30, -121.02, 0.04, 62, 102
LATS, LONS = LAT0 + STEP * np.arange(NY), LON0 + STEP * np.arange(NX)
GLON, GLAT = np.meshgrid(LONS, LATS)
BOX = f"subregion=&toplat={LATS[-1]+.15:.2f}&bottomlat={LATS[0]-.15:.2f}&leftlon={LONS[0]-.15:.2f}&rightlon={LONS[-1]+.15:.2f}"
HOURS = 85          # 48 h of HRRR plus NBM, so that 72 h are left until the next run is in
KN = 1.943844
# name: (scale, unit). A byte times the scale is the value, 255 is "no data".
FIELDS = {"wind": (.25, "kn"), "wdir": (2, "deg from"), "gust": (.4, "kn"), "wave": (.2, "ft"), "wper": (.1, "s"),
          "wvdir": (2, "deg from"), "vis": (.1, "nm"), "cur": (.02, "kn"), "cdir": (2, "deg to")}
ZONES = ["PZZ650", "PZZ655", "PZZ673", "PZZ676", "PZZ740", "PZZ745", "PZZ840"]
NOMADS = "https://nomads.ncep.noaa.gov"
now = lambda: datetime.now(timezone.utc)
iso = lambda t: t.strftime("%Y-%m-%dT%H:%M:%SZ")


def get(url, timeout=60, tries=3):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=timeout) as r:
                want, body = r.headers.get("Content-Length"), r.read()
            if want and int(want.strip()) != len(body):
                raise OSError("cut off")
            return body
        except urllib.error.HTTPError as e:
            if e.code in (404, 400) or n == tries - 1:
                raise
        except OSError:
            if n == tries - 1:
                raise
        time.sleep(4 * (n + 1))


def save(name, body):
    """Plain and gzipped, both swapped in atomically."""
    for path, b in ((name, body), (name + ".gz", gzip.compress(body, 7))):
        tmp = os.path.join(DATA, path + ".tmp")
        with open(tmp, "wb") as f:
            f.write(b)
        os.replace(tmp, os.path.join(DATA, path))


def save_json(name, obj):
    save(name, json.dumps(obj, separators=(",", ":"), ensure_ascii=False).encode())


# ---- GRIB -------------------------------------------------------------------------------------------------------

def messages(raw):
    import eccodes as ec
    f = io.BytesIO(raw)
    pos = 0
    while (pos := raw.find(b"GRIB", pos)) >= 0:
        size = int.from_bytes(raw[pos + 8:pos + 16], "big")
        g = ec.codes_new_from_message(raw[pos:pos + size])
        pos += size
        ec.codes_set(g, "missingValue", 1e20)
        yield g, lambda k, g=g: ec.codes_get(g, k)
        ec.codes_release(g)


def values(g):
    import eccodes as ec
    v = ec.codes_get_values(g)
    return np.where(v > 1e19, np.nan, v)


def places(g):
    import eccodes as ec
    lon = ec.codes_get_array(g, "longitudes")
    return ec.codes_get_array(g, "latitudes"), np.where(lon > 180, lon - 360, lon)


class Regrid:
    """Inverse distance over the four nearest source points; missing ones are left out. reach is in degrees."""
    def __init__(self, lat, lon, reach):
        from scipy.spatial import cKDTree
        k = math.cos(math.radians(33.5))
        d, self.i = cKDTree(np.c_[lat, lon * k]).query(np.c_[GLAT.ravel(), GLON.ravel() * k], k=4)
        self.w = np.where(d <= reach, 1 / np.maximum(d, 1e-4) ** 2, 0)

    def __call__(self, v):
        x = v[self.i]
        w = np.where(np.isnan(x), 0, self.w)
        s = w.sum(1)
        with np.errstate(invalid="ignore", divide="ignore"):
            return np.where(s > 0, (np.nan_to_num(x) * w).sum(1) / s, np.nan).reshape(NY, NX)


def to_uv(speed, deg):
    a = np.radians(deg)
    return speed * np.sin(a), speed * np.cos(a)


def to_deg(u, v):
    return np.degrees(np.arctan2(u, v)) % 360


def true_north(u, v, lon, lov, latin):
    """HRRR gives wind along its own tilted grid; turn it to true east/north."""
    a = np.radians((lon - lov) * math.sin(math.radians(latin)))
    return u * np.cos(a) + v * np.sin(a), v * np.cos(a) - u * np.sin(a)


def filtered(script, folder, name, wanted):
    time.sleep(.6)      # NOMADS asks for fewer than 120 requests a minute
    return get(f"{NOMADS}/cgi-bin/{script}?dir={urllib.parse.quote(folder, safe='')}&file={name}&{wanted}&{BOX}")


def hrrr(run, h, cache):
    raw = filtered("filter_hrrr_2d.pl", f"/hrrr.{run:%Y%m%d}/conus", f"hrrr.t{run:%H}z.wrfsfcf{h:02d}.grib2",
                   "var_UGRD=on&var_VGRD=on&var_GUST=on&var_VIS=on&lev_10_m_above_ground=on&lev_surface=on")
    got = {}
    for g, k in messages(raw):
        name = k("shortName")
        if name in ("10u", "10v", "gust", "vis"):
            got[name] = values(g)
            if "hrrr" not in cache:
                lat, lon = places(g)
                lov = k("LoVInDegrees")
                cache["hrrr"] = Regrid(lat, lon, .06), lon, lov - 360 if lov > 180 else lov, k("Latin1InDegrees")
            if name == "10u":
                turned = not k("uvRelativeToGrid")
    grid, lon, lov, latin = cache["hrrr"]
    u, v = (got["10u"], got["10v"]) if turned else true_north(got["10u"], got["10v"], lon, lov, latin)
    return grid(u) * KN, grid(v) * KN, grid(got["gust"]) * KN, grid(got["vis"]) / 1852


def nbm(run, h, cache):
    raw = filtered("filter_blend.pl", f"/blend.{run:%Y%m%d}/{run:%H}/core", f"blend.t{run:%H}z.core.f{h:03d}.co.grib2",
                   "var_WIND=on&var_WDIR=on&var_GUST=on&var_VIS=on&lev_10_m_above_ground=on&lev_surface=on")
    got = {}
    for g, k in messages(raw):
        name = {"10si": "s", "10wdir": "d", "i10fg": "g", "vis": "vis"}.get(k("shortName"))
        # The same names come again as spread and probabilities; only template 0/8 is the forecast itself.
        if name and name not in got and k("productDefinitionTemplateNumber") in (0, 8):
            got[name] = values(g)
            if "nbm" not in cache:
                cache["nbm"] = Regrid(*places(g), .06)
    grid = cache["nbm"]
    u, v = to_uv(got["s"], got["d"])
    vis = grid(got["vis"]) / 1852 if "vis" in got else np.full((NY, NX), np.nan)
    return -grid(u) * KN, -grid(v) * KN, grid(got["g"]) * KN, vis


def wave_frame(h, per, deg):
    u, v = to_uv(np.ones_like(deg), deg)
    return np.stack([h / .3048, per, u, v])


def gfs_wave(run, h, cache):
    raw = filtered("filter_gfswave.pl", f"/gfs.{run:%Y%m%d}/{run:%H}/wave/gridded", f"gfswave.t{run:%H}z.global.0p16.f{h:03d}.grib2",
                   "var_HTSGW=on&var_PERPW=on&var_DIRPW=on&lev_surface=on")
    got = {}
    for g, k in messages(raw):
        got[k("shortName")] = values(g)
        if "gfs" not in cache:
            cache["gfs"] = Regrid(*places(g), .3)
    f = wave_frame(got["swh"], got["perpw"], got["dirpw"])
    return np.stack([cache["gfs"](x) for x in f])


def nwps(office, run):
    """Coastal wave model of one weather office: {valid time: frame}."""
    raw = get(f"{NOMADS}/pub/data/nccf/com/nwps/prod/wr.{run:%Y%m%d}/{office}/{run:%H}/CG1/nwps.t{run:%H}z.cg1.{office}.grib2", 180)
    parts, grid = {}, None
    for g, k in messages(raw):
        name = k("shortName")
        if name in ("swh", "perpw", "dirpw") and k("step") <= HOURS + 24:
            parts.setdefault(k("step"), {})[name] = values(g)
            grid = grid or Regrid(*places(g), .05)
    out = {}
    for step, p in parts.items():
        if len(p) == 3:
            out[run + timedelta(hours=step)] = np.stack([grid(x) for x in wave_frame(p["swh"], p["perpw"], p["dirpw"])])
    return out


def exists(url):
    try:
        urllib.request.urlopen(urllib.request.Request(url, headers=UA, method="HEAD"), timeout=30).close()
        return True
    except OSError:
        return False


def newest(url, hours, back=4):
    """Newest model run whose last needed file is there. hours are the run times of a day."""
    t = now().replace(minute=0, second=0, microsecond=0)
    for _ in range(24 * back):
        if t.hour in hours and exists(url(t)):
            return t
        t -= timedelta(hours=1)


def between(frames, t):
    """Linear in time between the two frames around t, or None."""
    if t in frames:
        return frames[t]
    a, b = max((x for x in frames if x < t), default=None), min((x for x in frames if x > t), default=None)
    if a is None or b is None or b - a > timedelta(hours=6):
        return None
    f = (t - a) / (b - a)
    return frames[a] * (1 - f) + frames[b] * f


def newest_runs():
    com = NOMADS + "/pub/data/nccf/com"
    six = (0, 6, 12, 18)
    h = newest(lambda t: f"{com}/hrrr/prod/hrrr.{t:%Y%m%d}/conus/hrrr.t{t:%H}z.wrfsfcf48.grib2.idx", six, 2)
    n = newest(lambda t: f"{com}/blend/prod/blend.{t:%Y%m%d}/{t:%H}/core/blend.t{t:%H}z.core.f102.co.grib2.idx", six, 2)
    g = newest(lambda t: f"{com}/gfs/prod/gfs.{t:%Y%m%d}/{t:%H}/wave/gridded/gfswave.t{t:%H}z.global.0p16.f111.grib2.idx", six, 2)
    w = {o: newest(lambda t: f"{com}/nwps/prod/wr.{t:%Y%m%d}/{o}/{t:%H}/CG1/nwps.t{t:%H}z.cg1.{o}.grib2", six, 1) for o in ("lox", "sgx")}
    c = newest(lambda t: current_url(t, 72) + ".dds", (3,), 2)
    return {"wind": h, "wind_later": n, "waves": g, "waves_lox": w["lox"], "waves_sgx": w["sgx"], "currents": c}


def current_url(run, h):
    return (f"https://opendap.co-ops.nos.noaa.gov/thredds/dodsC/NOAA/WCOFS/MODELS/{run:%Y/%m/%d}/"
            f"wcofs.t03z.{run:%Y%m%d}.regulargrid.f{h:03d}.nc")


def currents(run):
    j, i = round((LAT0 - 18.42) / .04), round((LON0 + 145.38) / .04)
    part = f"[0:1:0][0:1:0][{j}:1:{j+NY-1}][{i}:1:{i+NX-1}]"
    out = {}
    for h in range(3, 73, 3):
        q = urllib.parse.quote(f"u_eastward{part},v_northward{part}", safe=":,")
        text = get(current_url(run, h) + ".ascii?" + q, 90).decode()
        got = []
        for name in ("u_eastward", "v_northward"):
            block = text.split(f"\n{name}.{name}[", 1)[1] if f"\n{name}.{name}[" in text else text.split("-----\n", 1)[1].split(f"{name}[", 1)[1]
            rows = re.findall(r"^\[0\]\[0\]\[(\d+)\], (.*)$", block, re.M)[:NY]
            a = np.array([[float(x) for x in r.split(",")] for _, r in rows])
            got.append(np.where(np.isfinite(a) & (np.abs(a) < 20), a, np.nan) * KN)
        out[run + timedelta(hours=h)] = np.stack(got)
        time.sleep(.3)
    return out


def pack(name, a):
    scale, _ = FIELDS[name]
    if name in ("wdir", "wvdir", "cdir"):
        a = a % 360
        q = np.round(a / scale) % 180
    else:
        q = np.clip(np.round(a / scale), 0, 254)
    return np.where(np.isnan(a), 255, q).astype(np.uint8)


def forecast(runs):
    cache, start = {}, runs["wind"]
    times = [start + timedelta(hours=h) for h in range(HOURS)]
    out = {n: np.full((HOURS, NY, NX), 255, np.uint8) for n in FIELDS}
    # NBM is hourly up to 36 h and every 3 h after that.
    run, later = runs["wind_later"], {}
    for h in range(0, 103):
        t = run + timedelta(hours=h)
        if times[48] - timedelta(hours=3) < t <= times[-1] + timedelta(hours=3) and (h <= 36 or h % 3 == 0):
            later[t] = np.stack(nbm(run, h, cache))
    for n, t in enumerate(times):
        u, v, gust, vis = hrrr(start, n, cache) if n <= 48 else between(later, t)
        speed = np.hypot(u, v)
        out["wind"][n], out["wdir"][n] = pack("wind", speed), pack("wdir", to_deg(-u, -v))
        out["gust"][n], out["vis"][n] = pack("gust", np.fmax(gust, speed)), pack("vis", np.minimum(vis, 20))
    problems = []
    coast = []
    for o in ("lox", "sgx"):
        if runs[f"waves_{o}"]:
            try:
                coast.append(nwps(o, runs[f"waves_{o}"]))
            except Exception as e:
                problems.append(f"waves_{o}: {e}")
    sea = {}
    run = runs["waves"]
    for h in range(0, 112, 3):
        t = run + timedelta(hours=h)
        if start - timedelta(hours=3) <= t <= times[-1] + timedelta(hours=3):
            sea[t] = gfs_wave(run, h, cache)
    for n, t in enumerate(times):
        layers = [f for f in (between(c, t) for c in coast + [sea]) if f is not None]
        full = np.full((4, NY, NX), np.nan)
        for f in layers:
            full = np.where(np.isnan(full[0]) & ~np.isnan(f[0]), f, full)
        out["wave"][n], out["wper"][n] = pack("wave", full[0]), pack("wper", full[1])
        out["wvdir"][n] = pack("wvdir", to_deg(full[2], full[3]))
    if runs["currents"]:
        try:
            cur = currents(runs["currents"])
            for n, t in enumerate(times):
                f = between(cur, t)
                if f is not None:
                    out["cur"][n], out["cdir"][n] = pack("cur", np.hypot(*f)), pack("cdir", to_deg(*f))
        except Exception as e:
            problems.append(f"currents: {e}")
    head = {"v": 1, "made": iso(now()), "start": iso(start), "hours": HOURS, "lat0": LAT0, "lon0": LON0, "step": STEP, "ny": NY, "nx": NX,
            "fields": [{"name": n, "scale": s, "unit": u} for n, (s, u) in FIELDS.items()],
            "runs": {k: v and iso(v) for k, v in runs.items()}, "problems": problems}
    h = json.dumps(head).encode()
    h += b" " * (-(len(h) + 4) % 8)
    save("forecast.bin", len(h).to_bytes(4, "little") + h + b"".join(out[n].tobytes() for n in FIELDS))
    save_json("forecast.json", head)
    return head


# ---- live values, warnings, tides ------------------------------------------------------------------------------

def inside(lat, lon):
    return LATS[0] <= lat <= LATS[-1] and LONS[0] <= lon <= LONS[-1]


def observations(names={}):
    if not names:
        for m in re.finditer(r'<station id="([^"]+)" lat="[^"]*" lon="[^"]*"[^>]*? name="([^"]*)"', get("https://www.ndbc.noaa.gov/activestations.xml").decode("utf8", "replace")):
            names[m[1].upper()] = re.sub(r"^\d+ - ", "", m[2].replace("&amp;", "&").replace("&apos;", "'"))
    lines = get("https://www.ndbc.noaa.gov/data/latest_obs/latest_obs.txt").decode().splitlines()
    cols = lines[0].lstrip("#").split()
    out = []
    for line in lines[2:]:
        p = line.split()
        r = dict(zip(cols, p))
        lat, lon = float(r["LAT"]), float(r["LON"])
        if not inside(lat, lon):
            continue
        num = lambda k, f=1.0: None if r.get(k, "MM") == "MM" else round(float(r[k]) * f, 2)
        t = datetime(int(r["YYYY"]), int(p[4]), int(p[5]), int(p[6]), int(p[7]), tzinfo=timezone.utc)
        s = {"id": r["STN"], "name": names.get(r["STN"], r["STN"]), "lat": lat, "lon": lon, "time": iso(t), "wind": num("WSPD", KN), "wdir": num("WDIR"),
             "gust": num("GST", KN), "wave": num("WVHT", 1 / .3048), "wper": num("DPD"), "wvdir": num("MWD"), "air": num("ATMP"), "water": num("WTMP")}
        if now() - t < timedelta(hours=3) and any(s[k] is not None for k in ("wind", "wave", "water")):
            out.append(s)
    if not out:
        raise ValueError("no stations")
    save_json("obs.json", {"made": iso(now()), "stations": out})


def warnings():
    d = json.loads(get("https://api.weather.gov/alerts/active?zone=" + ",".join(ZONES)))
    out = []
    for f in d["features"]:
        p = f["properties"]
        out.append({"id": p["id"], "event": p["event"], "severity": p["severity"], "from": p.get("onset") or p["effective"], "to": p.get("ends") or p["expires"],
                    "zones": [z for z in p["geocode"].get("UGC", []) if z in ZONES], "headline": p.get("headline"), "text": p.get("description"), "advice": p.get("instruction")})
    save_json("warnings.json", {"made": iso(now()), "warnings": out})


TIDES = {"9411406": "Point Conception (Platform Harvest)", "9411340": "Santa Barbara", "9411189": "Ventura", "9411065": "Port Hueneme", "9410840": "Santa Monica",
         "9410738": "King Harbor", "9410660": "Los Angeles Harbor", "9410680": "Long Beach", "9410580": "Newport Beach", "TWC0419": "San Clemente", "9410230": "La Jolla",
         "TWC0413": "Mission Bay", "9410166": "San Diego Bay entrance", "9410170": "San Diego", "9410079": "Avalon, Catalina", "9410092": "Catalina Harbor",
         "9410032": "San Clemente Island", "TWC0463": "Santa Barbara Island", "9410068": "San Nicolas Island", "9410962": "Santa Rosa Island",
         "9410971": "Santa Cruz Island", "9410988": "San Miguel Island"}


def tides():
    where = {s["id"]: s for s in json.loads(get("https://api.tidesandcurrents.noaa.gov/mdapi/prod/webapi/stations.json?type=tidepredictions"))["stations"]}
    out = []
    for i, name in TIDES.items():
        d = json.loads(get("https://api.tidesandcurrents.noaa.gov/api/prod/datagetter?product=predictions&datum=MLLW&interval=hilo&units=english&time_zone=gmt&format=json"
                           f"&station={i}&begin_date={now()-timedelta(days=1):%Y%m%d}&range=168"))
        if "predictions" in d:
            out.append({"id": i, "name": name, "lat": where[i]["lat"], "lon": where[i]["lng"],
                        "hl": [[p["t"].replace(" ", "T") + ":00Z", float(p["v"]), p["type"]] for p in d["predictions"]]})
        time.sleep(.3)
    if len(out) < len(TIDES) // 2:
        raise ValueError("too few tide stations")
    save_json("tides.json", {"made": iso(now()), "unit": "ft above MLLW", "stations": out})


def loop():
    due, runs = {"warnings": 0, "obs": 0, "tides": 0, "forecast": 0}, None
    try:
        runs = json.load(open(os.path.join(DATA, "forecast.json")))["runs"]
    except (OSError, ValueError, KeyError):
        pass
    while True:
        for name, every, job in (("warnings", 300, warnings), ("obs", 600, observations), ("tides", 43200, tides), ("forecast", 1200, None)):
            if time.time() < due[name]:
                continue
            due[name] = time.time() + every
            try:
                if job:
                    job()
                else:
                    new = newest_runs()
                    flat = {k: v and iso(v) for k, v in new.items()}
                    if not all(new[k] for k in ("wind", "wind_later", "waves")):
                        raise ValueError(f"model runs missing: {flat}")
                    if flat != runs:
                        head = forecast(new)
                        # A part that failed is tried again next time.
                        runs = None if head["problems"] else flat
                        print("forecast", flat, head["problems"], flush=True)
            except Exception as e:
                due[name] = time.time() + min(every, 300)
                print(name, "failed:", repr(e)[:300], flush=True)
        time.sleep(15)


if __name__ == "__main__":
    loop()
