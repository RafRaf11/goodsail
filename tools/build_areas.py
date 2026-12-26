"""Shipping lanes, restricted areas and oil platforms -> server/static/areas.json (copy it to the app's assets too).

Lanes: coordinates straight from 33 CFR 167.450-503 (eCFR, 2026-12-22). Areas and platforms: shapes from NOAA's ENC Direct
(encdirect.noaa.gov), rules read in 33 CFR and written down here in short. ENC Direct doesn't say what a rule means for a sailboat.
Needs shapely; run in python:3.13-slim:  pip install shapely; python build_areas.py areas.json
"""
import json, re, sys, time, urllib.parse, urllib.request
from shapely.geometry import Point, Polygon, box, shape
from shapely.ops import unary_union

BOX = (-121.02, 32.3, -116.98, 34.75)
URL = "https://encdirect.noaa.gov/arcgis/rest/services/encdirect/enc_%s/MapServer/%d/query?"
LAYERS = {"coastal": (124, 141), "approach": (167, 202), "harbour": (162, 197)}  # military practice, restricted
PLATFORMS = ("approach", 50)

# kind: closed = only with permission, limited = open unless the Navy closes it, note = passing is fine, wide = so big that it's only listed, not drawn
RULES = [
    ("closed", r"165\.1141", "San Clemente Island safety zone", "Entry only with permission. Ask San Clemente Island Range Control, \"Starburst\", on VHF 82A or 619-313-2293, and tell them when you are out again. Some sections are open at times, see scisland.org.", None),
    ("closed", r"334\.1126", "Point Mugu naval base", "No entry without the base's permission: 805-989-7907.", None),
    ("closed", r"334\.1127", "Port Hueneme harbor", "Entry only with clearance from \"Control 1\" on VHF 06 or 805-982-3938.", None),
    ("closed", r"165\.1156", "El Segundo tanker terminal", "No entry. Only the Coast Guard can permit it: VHF 16 or 800-221-8724.", None),
    ("closed", r"334\.910", "Camp Pendleton boat basin", "Government boats only.", None),
    ("closed", r"165\.1101", "Naval Station San Diego", "Security zone. No entry without the Coast Guard's permission, VHF 16.", None),
    ("closed", r"165\.110[23]", "Naval Base Point Loma", "Security zone. No entry without the Coast Guard's permission, VHF 16.", None),
    ("closed", r"165\.110[45]", "Naval Air Station North Island", "Security zone. No entry without the Coast Guard's permission, VHF 16.", None),
    ("closed", r"165\.1120", "Naval Amphibious Base Coronado", "Security zone. No entry without the Coast Guard's permission, VHF 16.", None),
    ("closed", r"110\.220", "San Nicolas Island, east end", "No entry and no anchoring without the Navy's permission.", None),
    ("closed", r"334\.990", "Long Beach naval area", "Reserved for the Navy. No entry without permission.", None),
    ("limited", r"334\.980", "San Nicolas Island naval area", "Open unless the Navy closes it. Ask \"Plead Control\" on VHF 11 or 16, or hear the recording at 805-989-1470. Stay 300 yards (275 m) off the shore.", None),
    ("limited", r"334\.950", "San Clemente Island bombardment area", "No entry while firing is scheduled. Ask on VHF 16 or 619-437-2231. There are unexploded shells.", None),
    ("limited", r"334\.112[05]", "Point Mugu firing ranges", "Stay out while a red flag or red flashing light shows on the tower at the beach. Firing is likely on any day, mostly from 06:00 to 18:00. Listen to VHF 16.", (-119.3, 33.9, -119.0, 34.2)),
    ("limited", r"334\.940", "Point Vicente firing range", "Open unless firing is under way, which can be on any day from sunrise to sunset. Follow sirens and patrol boats.", None),
    ("limited", r"334\.866", "Naval Base Coronado firing range", "Stay out while three red flags, at night red flashing lights, show at the beach. No anchoring. Schedule: 619-545-8413.", None),
    ("limited", r"334\.1130", "Vandenberg launch danger zone", "Open unless closed for a launch or test. Closures are announced on VHF 16 and in the Local Notice to Mariners. No stopping between the Santa Ynez River and Point Arguello.", None),
    ("limited", r"334\.1140", "San Miguel Island danger zone", "Open when no bomb drops are scheduled. Ask \"Plead Control\" on VHF 16; announcements are at 08:00 and 12:00.", None),
    ("limited", r"334\.930", "Seal Beach naval harbor", "Stay in the entrance channel. The Navy can close it at any time.", None),
    ("limited", r"NATURE RESERVE", "Mexican nature reserve, Coronado Islands", "The chart says that many restrictions apply. Ask the Mexican authorities first.", None),
    ("note", r"334\.890", "Restricted area off Point Loma", "No anchoring. Passing through is fine.", None),
    ("note", r"334\.905", "Restricted area off Camp Pendleton", "No anchoring and no stopping. Passing through is fine.", None),
    ("note", r"334\.900", "Restricted area north of Oceanside Harbor", "No anchoring. Cross it by the shortest way.", None),
    ("note", r"[Mm]ilitary (Exercise|training)", "Military exercise area off Camp Pendleton", "Training is possible from 06:00 to midnight every day. See the Local Notice to Mariners.", None),
    ("note", r"334\.8(60|65|70)", "Naval restricted area in San Diego Bay", "No anchoring and no stopping. Cross it by the shortest way.", None),
    ("wide", r"Point Mugu Sea Range", "Point Mugu Sea Range", "Navy test range, parts of it can be closed. See the Local Notice to Mariners and listen to VHF 16.", None),
]
LANE = "Cross it at a right angle and keep out of the ships' way."
ZONE = "It keeps the ships' two lanes apart. Enter it only to cross."


def dm(s):  # "3420.90 12030.16" -> lon, lat
    a, b = s.split()
    return (-(int(b[:-5]) + float(b[-5:]) / 60), int(a[:-5]) + float(a[-5:]) / 60)


def line(*p):
    return [dm(x) for x in p]


# Santa Barbara Channel, then its bend at Point Conception, then Los Angeles west and south.
N1 = line("3420.90 12030.16", "3404.00 11915.96", "3344.90 11835.75", "3337.70 11820.90", "3337.70 11817.60")
S1 = line("3418.90 12030.96", "3402.20 11917.46", "3343.20 11836.95", "3336.50 11823.10", "3336.50 11817.60")
NO = line("3421.80 12029.96", "3404.80 11915.16", "3345.80 11835.15", "3338.70 11820.60", "3338.70 11817.60")
SO = line("3418.00 12031.16", "3401.40 11918.26", "3342.30 11837.55", "3335.50 11823.43", "3335.50 11817.60")
NX, SX, NOX, SOX = (line(x) for x in ("3425.70 12051.81", "3423.75 12052.51", "3426.60 12051.51", "3422.80 12052.76"))
A, B2 = line("3335.50 11810.30", "3319.70 11803.50"), line("3335.50 11812.75", "3319.00 11805.60")
AO, BO = line("3335.50 11809.00", "3320.00 11802.30"), line("3335.50 11814.00", "3318.70 11806.75")
mid = lambda p, q: [((a + c) / 2, (b + d) / 2) for (a, b), (c, d) in zip(p, q)]
# Which way the ships go: the middle of each lane, in their direction.
FLOW = {"Northbound shipping lane": mid(AO, A)[::-1], "Southbound shipping lane": mid(BO, B2), "North-westbound shipping lane": mid(NOX + NO, NX + N1)[::-1], "South-eastbound shipping lane": mid(SOX + SO, SX + S1)}
LANES = [("zone", "Separation zone between the lanes", ZONE, "", NX + N1 + S1[::-1] + SX), ("zone", "Separation zone between the lanes", ZONE, "", A + B2[::-1]),
         ("lane", "Northbound shipping lane", LANE, "", AO + A[::-1]), ("lane", "Southbound shipping lane", LANE, "", BO + B2[::-1]),
         ("lane", "North-westbound shipping lane", LANE, "", NOX + NO + N1[::-1] + NX), ("lane", "South-eastbound shipping lane", LANE, "", SOX + SO + S1[::-1] + SX),
         ("prec", "Precautionary area off Los Angeles and Long Beach", "Ships cross here from all directions and pick up pilots. Don't anchor or linger. San Pedro Traffic is on VHF 14.", "",
          line("3342.30 11817.60", "3335.50 11817.60", "3335.50 11809.00", "3337.70 11806.50", "3343.40 11810.80")),
         ("lane", "Shipping fairway to Port Hueneme", "Ships use this fairway. Keep out of their way.", "", line("3406.50 11915.00", "3407.62 11914.42", "3408.75 11913.05", "3408.55 11912.80", "3408.35 11912.25", "3407.17 11913.33", "3405.80 11913.38"))]


def get(band, layer):
    out, off = [], 0
    while True:
        q = dict(where="1=1", geometry=",".join(map(str, BOX)), geometryType="esriGeometryEnvelope", inSR=4326, outSR=4326, spatialRel="esriSpatialRelIntersects", outFields="*", f="geojson", geometryPrecision=5, resultOffset=off, resultRecordCount=500)
        with urllib.request.urlopen(urllib.request.Request(URL % (band, layer) + urllib.parse.urlencode(q), headers={"User-Agent": "Mozilla/5.0"}), timeout=60) as r:
            d = json.load(r)["features"]
        out += d; off += 500; time.sleep(.3)
        if len(d) < 500:
            return out


def rings(g, tol):
    g = g.intersection(box(*BOX)).buffer(0)
    out = []
    for p in getattr(g, "geoms", [g]):
        p = p.simplify(tol)
        if p.geom_type != "Polygon" or p.area < 2e-6:
            continue
        out += [[[round(x, 4), round(y, 4)] for x, y in r.coords] for r in [p.exterior, *(i for i in p.interiors if Polygon(i).area > 1e-5)]]
    return out


if __name__ == "__main__":
    enc = {b: [(" ".join(str(f["properties"].get(k) or "") for k in ("OBJNAM", "INFORM")), shape(f["geometry"]).buffer(0)) for i in ids for f in get(b, i) if f["geometry"]] for b, ids in LAYERS.items()}
    out = [{"k": k, "n": n, "t": t, "c": c, "r": rings(Polygon(p).buffer(0), 0), **({"d": [[round(x, 4), round(y, 4)] for x, y in FLOW[n]]} if n in FLOW else {})} for k, n, t, c, p in LANES]
    for k, find, name, text, only in RULES:
        best = {b: unary_union([g for s, g in fs if re.search(find, s) and (not only or box(*only).contains(g.centroid))]) for b, fs in enc.items()}
        most = max(g.area for g in best.values()); band = next(b for b in ("approach", "coastal", "harbour") if best[b].area > .97 * most) if most else None
        print(k, name, {b: round(g.area * 1e4, 1) for b, g in best.items()}, band, file=sys.stderr)
        cite = re.search(r"\d+\\\.\d+", find)
        out.append({"k": k, "n": name, "t": text, "c": "33 CFR " + cite[0].replace("\\", "") if cite and "[" not in find and "(" not in find else "", "r": rings(best[band].buffer(.0004).buffer(-.0004), .004 if k == "wide" else .0003)})
    seen = {}
    for f in get(*PLATFORMS):
        n = (f["properties"].get("OBJNAM") or "").capitalize()
        if n:
            seen[n] = f["geometry"]["coordinates"]
    for n, (x, y) in sorted(seen.items()):
        out.append({"k": "rig", "n": "Oil platform " + n, "t": "Keep well clear of it and of its supply boats.", "c": "", "p": [round(x, 4), round(y, 4)], "r": [[[round(x + a, 4), round(y + b, 4)] for a, b in ((.0045, 0), (.0032, .0027), (0, .0037), (-.0032, .0027), (-.0045, 0), (-.0032, -.0027), (0, -.0037), (.0032, -.0027), (.0045, 0))]]})
    json.dump(out, open(sys.argv[1], "w"), separators=(",", ":"), ensure_ascii=False)
    print(len(out), "areas,", sum(len(r) for a in out for r in a["r"]), "points", file=sys.stderr)
