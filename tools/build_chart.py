"""Buoys, lights, rocks, wrecks, soundings and depth lines from NOAA's electronic charts, packed small for website and app.
python build_chart.py enc_dir out_dir   (enc_dir from fetch_enc.py; shapely needed)
marks.json: {made, contours: [metres], icons, texts: [[English, German]], marks: [[zoom, lon, lat, icon, name, label, text, danger]]}, sorted by zoom.
  A star after the icon: it carries a light. zoom = from which zoom of the website the mark has room (the app's zoom is 1 higher). danger 1 = a keelboat can hit it.
soundings.bin: per sounding uint8 zoom * 8, uint16 x, uint16 y (parts of the forecast box), int16 depth in 1/10 m; sorted by zoom.
lines.bin: the format of roads.bin; kind 1 anchorage, 2 kelp, 3 foul ground, 5 cable or pipeline area, 6 fairway, 7 sea farm, 8 cable, 10 + n = depth line contours[n]."""
import datetime, glob, json, math, os, re, struct, sys
from collections import Counter, defaultdict
from shapely.geometry import LineString, Point, shape
from shapely.ops import linemerge, unary_union
from shapely.prepared import prep
SRC, OUT = sys.argv[1:3]; BANDS = ["harbour", "approach", "coastal", "general"]; W, S, E, N = -121.02, 32.3, -116.98, 34.75
raw = lambda b, k: json.load(open(f)) if os.path.exists(f := f"{SRC}/{b}-{k}.json") else []
covers, finer, seen = {}, {}, None
for b in BANDS:   # a coarser chart only counts where there is no finer one
    finer[b] = seen; c = [shape(f["geometry"]).buffer(0) for f in raw(b, "Coverage_area") if "no " not in str(f["properties"].get("CATCOV", "")) and f["geometry"]]
    seen = unary_union(c + ([seen] if seen else [])) if c or seen else None
ready = {b: prep(g) if g else None for b, g in finer.items()}
def points(*kinds):
    for b in BANDS:
        for k in kinds:
            for f in raw(b, k):
                g = f["geometry"]
                if not g: continue
                g = shape(g); p = g if g.geom_type == "Point" else g.representative_point()
                if W <= p.x <= E and S <= p.y <= N and not (ready[b] and ready[b].contains(Point(p.x, p.y))): yield b, k, p.x, p.y, {a: (v if v != " " else None) for a, v in f["properties"].items()}
texts, index = [], {}
def text(en, de):
    if (en, de) not in index: index[en, de] = len(texts); texts.append([en, de])
    return index[en, de]
num = lambda v: f"{v:.1f}".rstrip("0").rstrip(".")
def deep(m): return f"{round(m / .3048)} ft · {num(round(m, 1))} m"
codes = lambda v: [int(x) for x in str(v or "").split(",") if x.strip().isdigit()]

# ---- symbols: [fill, line, width, path], the position is 0,0. M, L, C, Z as in SVG, O x y r is a circle. Drawn on a white edge.
INK, RED, GREEN, BLUE, MAG = "#0B1626", "#D7332E", "#147A4B", "#BFE0F5", "#A81E80"
CAN, NUN, PILLAR = "M-4.5 0L-4.5 -11L4.5 -11L4.5 0Z", "M-5.5 0L-2 -12L2 -12L5.5 0Z", "M-5 0L-1.5 -13L1.5 -13L5 0Z"
FOOT = ["#FFFFFF", INK, 1.2, "O0 0 1.8"]
ICONS = {
    "red": [[RED, INK, 1.2, NUN], FOOT], "green": [[GREEN, INK, 1.2, CAN], FOOT], "rg": [[GREEN, INK, 1.2, CAN], [RED, "", 0, "M-4 -5.5L-4 -10.5L4 -10.5L4 -5.5Z"], FOOT], "gr": [[RED, INK, 1.2, CAN], [GREEN, "", 0, "M-4 -5.5L-4 -10.5L4 -10.5L4 -5.5Z"], FOOT],
    "safe": [["#FFFFFF", INK, 1.2, "O0 -6.5 6"], [RED, "", 0, "M-1.8 -12L1.8 -12L1.8 -1L-1.8 -1Z"], FOOT], "yellow": [["#FFD23F", INK, 1.2, PILLAR], FOOT], "white": [["#FFFFFF", INK, 1.2, PILLAR], ["#EE8126", "", 0, "M-3.4 -4L-2.6 -8L2.6 -8L3.4 -4Z"], FOOT], "danger": [[INK, INK, 1.2, PILLAR], [RED, "", 0, "M-3.4 -4L-2.6 -8L2.6 -8L3.4 -4Z"], FOOT],
    "redday": [[RED, INK, 1.2, "M0 -11L6 0L-6 0Z"]], "greenday": [[GREEN, INK, 1.2, "M-4.5 -9L4.5 -9L4.5 0L-4.5 0Z"]], "sign": [["#FFFFFF", INK, 1.2, "M-4 -10L4 -10L4 -4L-4 -4Z"], ["", INK, 1.4, "M0 -4L0 1"]],
    "flare": [[MAG, "#FFFFFF", .8, "M1.5 1.5C6 2.5 13 9 12 12.5C9 14 2.5 7 1.5 1.5Z"]], "light": [[MAG, "#FFFFFF", .8, "M1.5 1.5C7 3 17 12 15.5 16.5C11 18 3 8.5 1.5 1.5Z"], [INK, "#FFFFFF", 1, "M0 -6L1.6 -1.8L6 -1.8L2.5 .9L3.7 5L0 2.6L-3.7 5L-2.5 .9L-6 -1.8L-1.6 -1.8Z"]], "lamp": [[MAG, "#FFFFFF", .8, "M1.5 1.5C6 2.5 13 9 12 12.5C9 14 2.5 7 1.5 1.5Z"], [INK, "#FFFFFF", 1, "O0 0 2.6"]],
    "rock": [["", INK, 1.8, "M-5 0L5 0M0 -5L0 5"], [INK, "", 0, "O-3.5 -3.5 1.1O3.5 -3.5 1.1O-3.5 3.5 1.1O3.5 3.5 1.1"]], "rockunder": [[BLUE, INK, .8, "O0 0 7"], ["", INK, 1.8, "M-4.5 0L4.5 0M0 -4.5L0 4.5"]],
    "wreck": [[BLUE, INK, .8, "O0 0 8.5"], ["", INK, 1.6, "M-7 0L7 0M-3.5 -3L-3.5 3M0 -4.5L0 4.5M3.5 -3L3.5 3"]], "wreckup": [[INK, "#FFFFFF", .8, "M-8 0L7 0L5 5L-5 5Z"], ["", INK, 1.6, "M-1 0L3 -8"]], "obstruction": [[BLUE, INK, 1, "O0 0 6"], ["", INK, 1.8, "M0 -3L0 .5M0 2.9L0 3"]],
    "pile": [[INK, "#FFFFFF", .8, "O0 0 2.4"]], "mooring": [["#FFFFFF", INK, 1.2, "O0 0 4.5"], ["#1769E0", "", 0, "M-4 -1.2L4 -1.2L4 1.2L-4 1.2Z"]], "landmark": [["#FFFFFF", INK, 1.3, "O0 0 4"], [INK, "", 0, "O0 0 1.2"]], "service": [["#1769E0", "#FFFFFF", 1, "M-7 -7L7 -7L7 7L-7 7Z"], ["", "#FFFFFF", 1.5, "M-3 4L-3 -4L1 -4L1 4M-4 4L2 4M1 -1L3.5 -1L3.5 3M3.5 -1L3.5 -3"]],
    "anchor": [["", MAG, 1.8, "O0 -6 1.8M0 -4L0 7M-4 -1.5L4 -1.5M-6 2C-5 6 -2 7 0 7C2 7 5 6 6 2"]], "kelp": [["", "#147A4B", 1.6, "M-3 6C-7 2 1 -1 -3 -6M3 6C-1 2 7 -1 3 -6"]], "bridge": [["", INK, 1.8, "M-7 4L-7 -2M7 4L7 -2M-9 -2L9 -2M-7 3C-4 -2 4 -2 7 3"]], "bed": [], "name": []}
# ---- buoys, beacons and lights: what stands at one place belongs together ----
COL = {1: ("white", "weiß", "W"), 2: ("black", "schwarz", "B"), 3: ("red", "rot", "R"), 4: ("green", "grün", "G"), 5: ("blue", "blau", "Bu"), 6: ("yellow", "gelb", "Y"), 9: ("amber", "gelb", "Y"), 11: ("orange", "orange", "Or")}
CHAR = {1: ("F", "steady", "Festfeuer"), 2: ("Fl", "flashing", "Blitz"), 3: ("LFl", "long flash", "Blink"), 4: ("Q", "quick flashing", "Funkel"), 5: ("VQ", "very quick flashing", "schnelles Funkel"), 7: ("Iso", "equal light and dark", "Gleichtakt"), 8: ("Oc", "mostly on", "unterbrochen"), 9: ("IQ", "interrupted quick", "unterbrochenes Funkel"), 12: ("Mo", "Morse", "Morse"), 13: ("FFl", "steady with flashes", "Festfeuer mit Blitz"), 19: ("Al Fl", "alternating flashes", "Wechselblitz"), 25: ("Q+LFl", "quick and long flash", "Funkel und Blink"), 28: ("Al", "alternating", "Wechselfeuer")}
spots = defaultdict(list)
for b, k, x, y, a in points("Buoy_Lateral_point", "Buoy_Safe_Water_point", "Buoy_Special_Purpose_General_point", "Buoy_Isolated_Danger_point", "Buoy_Cardinal_point", "Beacon_Lateral_point", "Beacon_Safe_Water_point", "Beacon_Special_Purpose_General_point", "Beacon_Isolated_Danger_point", "Beacon_Cardinal_point", "Daymark_point", "Light_point", "Light_Float_point", "Fog_Signal_point", "Radar_Transponder_Beacon_point"):
    if str(a.get("CATLIT") or "").startswith(("air", "aero")): continue
    spots[round(x, 4), round(y, 4)].append((k, a, x, y))
def light(ls):
    """One line for all lights at a place, as printed on charts: Fl(2) W 20s 14M."""
    best = max(ls, key=lambda a: a.get("VALNMR") or 0); c = CHAR.get(codes(best["LITCHR"])[0] if codes(best["LITCHR"]) else 0); g = (best.get("SIGGRP") or "").strip()
    if not c: return "Lt", "light", "Feuer"
    cols = [COL[i][2] for i in dict.fromkeys(i for a in ls for i in codes(a["COLOUR"])) if i in COL]; g = "" if g in ("(1)", "()", "") else re.sub(r"\(1\)|\(\)", "", g); per = best.get("SIGPER"); far = max(a.get("VALNMR") or 0 for a in ls)
    s = c[0] + g + (" " if not g else "") + "".join(cols) + (f" {num(per)}s" if per else "") + (f" {num(far)}M" if far else "")
    en, de = c[1], c[2]; h = max((a.get("HEIGHT") or 0 for a in ls), default=0)
    if per: en += f", every {num(per)} s"; de += f", alle {num(per)} s"
    if far: en += f", seen from {num(far)} nm · {round(far * 1.852)} km"; de += f", sichtbar aus {num(far)} nm · {round(far * 1.852)} km"
    if h: en += f", {deep(h)} high"; de += f", {deep(h)} hoch"
    if any(a.get("SECTR1") is not None for a in ls): en += ", not the same from every side"; de += ", nicht von allen Seiten gleich"
    return s, en, de
marks = []   # rank, first zoom, room in px, lon, lat, icon, name, label, text, danger
def mark(rank, zoom, gap, x, y, icon, name, label, t, danger=0): marks.append((rank, zoom, gap, round(x, 5), round(y, 5), icon, name or "", label or "", t, danger))
used = set()
for key, all in sorted(spots.items()):
    kinds = {k for k, *_ in all}; x, y = all[0][2], all[0][3]; body = next((a for k, a, *_ in all if k.startswith(("Buoy", "Beacon", "Light_Float"))), None); kind = next((k for k, *_ in all if k.startswith(("Buoy", "Beacon", "Light_Float"))), "")
    ls = [a for k, a, *_ in all if k == "Light_point"]; day = next((a for k, a, *_ in all if k == "Daymark_point"), None); name = next((a.get("OBJNAM") for _, a, *_ in all if a.get("OBJNAM")), "")
    cols = codes(body and body.get("COLOUR")) or codes(day and day.get("COLOUR")); buoy = kind.startswith(("Buoy", "Light_Float")); far = max((a.get("VALNMR") or 0 for a in ls), default=0); lat = str(body.get("CATLAM") or "") if body else ""
    if not lat and day and cols[:1] in ([3], [4]) and str(day.get("TOPSHP")) in ("24", "19"): lat = "2" if cols[0] == 3 else "1"
    en, de = [], []
    if "Lateral" in kind or lat:
        thing = ("buoy", "Tonne") if buoy else ("beacon", "Bake")
        if lat == "2": icon = "red" if buoy else "redday"; en.append(f"Red {thing[0]}: keep it on your right when coming in from the sea"); de.append(f"Rote {thing[1]}: beim Einlaufen rechts lassen")
        elif lat == "1": icon = "green" if buoy else "greenday"; en.append(f"Green {thing[0]}: keep it on your left when coming in from the sea"); de.append(f"Grüne {thing[1]}: beim Einlaufen links lassen")
        else: icon = "rg" if cols[:1] == [3] else "gr"; en.append(f"Channel splits here, main channel to the {'left' if icon == 'rg' else 'right'} when coming in"); de.append(f"Fahrwasser teilt sich, Hauptfahrwasser beim Einlaufen {'links' if icon == 'rg' else 'rechts'}")
    elif "Safe_Water" in kind: icon = "safe"; en.append("Safe water all round, marks the way into a harbour"); de.append("Tiefes Wasser rundum, Ansteuerung eines Hafens")
    elif "Isolated" in kind: icon = "danger"; en.append("Danger right here, water around it"); de.append("Einzelne Gefahr genau hier, Wasser rundherum")
    elif buoy: icon = "white" if 11 in cols or cols[:1] == [1] else "yellow"; en.append("White and orange buoy: warning or rule, read it" if icon == "white" else "Yellow buoy: special mark, such as research, a farm or a pipe"); de.append("Weiß-orange Tonne: Warnung oder Vorschrift, bitte lesen" if icon == "white" else "Gelbe Tonne: Sonderzeichen, etwa Messgerät, Zucht oder Rohr")
    elif ls and (far >= 9 or not body and not day): icon = "light" if far >= 9 else "lamp"; en.append("Lighthouse" if far >= 13 else "Light"); de.append("Leuchtturm" if far >= 13 else "Feuer")
    elif body or day: icon = "sign"; en.append("Beacon or sign" + (": warning, read it" if 11 in cols else "")); de.append("Bake oder Schild" + (": Warnung, bitte lesen" if 11 in cols else ""))
    elif "Radar" in next(iter(kinds)): icon = "sign"; en.append("Radar beacon"); de.append("Radarbake")
    else: icon = "sign"; en.append("Fog signal"); de.append("Nebelsignal")
    label = ""
    if ls: label, a, z = light(ls); lit = "/".join(dict.fromkeys(COL[i][0] for l in ls for i in codes(l["COLOUR"]) if i in COL)); litd = "/".join(dict.fromkeys(COL[i][1] for l in ls for i in codes(l["COLOUR"]) if i in COL)); en.append(f"Light {label}: {lit}, {a}"); de.append(f"Feuer {label}: {litd}, {z}")
    fog = next((a for k, a, *_ in all if k == "Fog_Signal_point"), None)
    if fog and fog.get("CATFOG"): en.append("Sound: " + fog["CATFOG"]); de.append("Schall: " + {"horn": "Horn", "whistle": "Pfeife", "bell": "Glocke", "gong": "Gong"}.get(fog["CATFOG"], fog["CATFOG"]))
    if any("Radar" in k for k in kinds) and len(kinds) > 1: en.append("Answers radar (racon)"); de.append("Antwortet auf Radar (Racon)")
    note = next((a["INFORM"] for _, a, *_ in all if a.get("INFORM") and "IALA" not in a["INFORM"]), None)
    if note and len(note) < 120: en.append("Chart note: " + note.strip(" .")); de.append("Kartenhinweis (englisch): " + note.strip(" ."))
    no = re.search(r"\b(\d{1,3}[A-Z]?|[A-Z]{1,3}\d?)$", name or ""); short = f'"{no[1]}"' if no and buoy else ""
    bar = "Security Barrier" in (name or "")
    if ls and icon not in ("light", "lamp"): icon += "*"   # carries a light
    bare = icon.rstrip("*")
    rank, zoom = (0, 6.5) if far >= 13 else (1, 7.5) if bare in ("safe", "light") else (2, 9) if bare in ("red", "green", "rg", "gr", "danger") else (3, 9) if bare in ("yellow", "white") and not bar else (4, 10.5) if bare in ("redday", "greenday") else (6, 11.5)
    mark(rank, zoom, 24, x, y, icon, name, " ".join(filter(None, (short, label))), text(". ".join(en) + ".", ". ".join(de) + "."))

# ---- what a boat can hit ----
def below(a):
    v, w = a.get("VALSOU"), codes(a.get("WATLEV"))[:1]
    if v is not None and v > 0: return f"{deep(v)} of water over it at low tide", f"bei Niedrigwasser {deep(v)} Wasser darüber"
    if w == [2] or w == [1]: return "always above water", "immer über Wasser"
    if w == [5] or v == 0: return "just at the surface at low tide", "bei Niedrigwasser genau an der Oberfläche"
    if w == [4] or v is not None: return ("dry at low tide, hidden at high tide" + (f", rises {deep(-v)} above low water" if v else ""), "bei Niedrigwasser trocken, bei Hochwasser verdeckt" + (f", ragt {deep(-v)} über Niedrigwasser" if v else ""))
    return "under water, depth unknown", "unter Wasser, Tiefe unbekannt"
HIT = 4.0   # metres: less water than this over it counts as a danger for a keelboat
got = set()
def hit(rank, zoom, icon, x, y, a, en, de, danger):
    k = (icon, round(x, 4), round(y, 4))
    if k in got: return
    got.add(k); p, q = below(a); note = a.get("INFORM"); note = note.strip(" .") if note and len(note) < 100 else ""
    mark(rank, zoom, 20, x, y, icon, a.get("OBJNAM"), "", text(f"{en}: {p}." + (f" Chart note: {note}." if note else ""), f"{de}: {q}." + (f" Kartenhinweis (englisch): {note}." if note else "")), int(danger))
shallow = lambda a: a.get("VALSOU") is None or a["VALSOU"] < HIT
grid = defaultdict(list)
for b, k, x, y, a in points("Sounding_point"):
    if a.get("Z") is not None: grid[int(x / .01), int(y / .01)].append(a["Z"])
def deepwater(x, y):
    """Only deep soundings around: a wreck of unknown depth there is on the bottom, far below any keel."""
    i, j = int(x / .01), int(y / .01); z = [d for u in (-1, 0, 1) for v in (-1, 0, 1) for d in grid[i + u, j + v]]; return bool(z) and min(z) > 15
for b, k, x, y, a in points("Underwater_Awash_Rock_point"): s = shallow(a); hit(5 if s else 8, 9.5 if s else 11.5, "rock" if codes(a.get("WATLEV"))[:1] != [3] or a.get("VALSOU") is not None and a["VALSOU"] <= 0 else "rockunder", x, y, a, "Rock", "Felsen", s)
for b, k, x, y, a in points("Wreck_point", "Wreck_area"): safe = "non-dangerous" in str(a.get("CATWRK")); s = shallow(a) and not safe and not (a.get("VALSOU") is None and "showing" not in str(a.get("CATWRK")) and deepwater(x, y)); hit(5 if s else 8, 10 if s else 11.5, "wreckup" if "showing" in str(a.get("CATWRK")) else "wreck", x, y, a, "Wreck", "Wrack", s)
WHAT = {"snag/stump": ("Snag or stump", "Baumstumpf oder Pfahlrest"), "foul area": ("Foul ground, obstacles on the bottom", "Unreiner Grund, Hindernisse am Boden"), "foul ground": ("Foul ground, bad for anchoring", "Unreiner Grund, schlecht zum Ankern"), "wellhead": ("Old oil well", "Altes Bohrloch"), "crib": ("Intake structure", "Einlaufbauwerk"), "fish haven": ("Artificial reef", "Künstliches Riff"), "boom": ("Floating barrier", "Schwimmsperre")}
for b, k, x, y, a in points("Obstruction_point", "Obstruction_area"):
    c = str(a.get("CATOBS") or ""); en, de = WHAT.get(c, ("Obstruction", "Hindernis")); s = shallow(a) and c not in ("foul ground",) and not (c == "fish haven" and a.get("VALSOU") is None) and not (a.get("VALSOU") is None and codes(a.get("WATLEV"))[:1] in ([], [3]) and deepwater(x, y)); hit(5 if s else 8, 10.5 if s else 12, "obstruction", x, y, a, en, de, s)
for b, k, x, y, a in points("Water_Turbulence_point"): mark(5, 10.5, 20, x, y, "obstruction", "", "", text("Breaking waves", "Brechende Wellen"), 1)
for b, k, x, y, a in points("Pile_point"): mark(7, 12, 18, x, y, "pile", a.get("OBJNAM"), "", text("Pile", "Pfahl"), 1)
for b, k, x, y, a in points("Mooring_Warping_Facility_point"): dol = "dolphin" in str(a.get("CATMOR")); mark(7, 11.5, 20, x, y, "pile" if dol else "mooring", a.get("OBJNAM"), "", text("Mooring post", "Festmachepfahl") if dol else text("Mooring buoy", "Festmachetonne"), int(dol))
for b, k, x, y, a in points("Landmark_point"):
    c = str(a.get("CATLMK") or ""); de = {"tower": "Turm", "chimney": "Schornstein", "dome": "Kuppel", "flagstaff": "Fahnenmast", "mast": "Mast", "spire/minaret": "Kirchturm", "monument": "Denkmal"}.get(c); mark(9, 11, 30, x, y, "landmark", a.get("OBJNAM"), "", text(f"Landmark: {c or 'seen well from the sea'}", f"Landmarke: {de or 'von See gut zu sehen'}"))
for b, k, x, y, a in points("Small_Craft_Facility_point"):
    c = str(a.get("CATSCF") or ""); de = {"fuel station": "Tankstelle", "sewerage pump-out station": "Fäkalien-Absaugung", "camping site": "Zeltplatz"}.get(c)
    if de and "camp" not in c: mark(6, 11.5, 24, x, y, "service", a.get("OBJNAM"), "", text(c.capitalize(), de))
for b, k, x, y, a in points("Anchorage_Area_point", "Anchorage_Area"):
    c = str(a.get("CATACH") or ""); boom = "explosive" in c; small = "small" in c or "Newport" in str(a.get("OBJNAM")) or "Shelter" in str(a.get("OBJNAM")); mark(4 if not boom else 7, 10, 34, x, y, "anchor", a.get("OBJNAM"), "", text("Anchorage for ships with explosives: stay out" if boom else "Anchorage for small boats" if small else "Anchorage. Read the local rules first, many need a permit or are for ships", "Ankerplatz für Schiffe mit Sprengstoff: fernbleiben" if boom else "Ankerplatz für kleine Boote" if small else "Ankerplatz. Erst die örtlichen Regeln lesen, viele brauchen eine Erlaubnis oder sind für Schiffe"))
for b, k, x, y, a in points("Weed_Kelp_point"): mark(10, 12, 40, x, y, "kelp", "", "", text("Kelp: can wrap round propeller and rudder", "Seetang: kann sich um Propeller und Ruder wickeln"))
for b, k, x, y, a in points("Bridge_area", "Bridge_line", "Cable_Overhead_line"):
    h = a.get("VERCLR") or a.get("VERCCL"); wire = "Cable" in k
    if h and h > 2: mark(4, 11.5, 26, x, y, "bridge", a.get("OBJNAM"), f"{round(h / .3048)} ft", text(f"{'Power line' if wire else 'Bridge'}: {deep(h)} of room under it at high tide", f"{'Stromleitung' if wire else 'Brücke'}: bei Hochwasser {deep(h)} Durchfahrtshöhe"))
BED = {"sand": ("S", "Sand"), "mud": ("M", "Schlick"), "rock": ("Rk", "Fels"), "shells": ("Sh", "Muscheln"), "gravel": ("G", "Kies"), "clay": ("Cy", "Ton"), "silt": ("Si", "Schluff"), "stone": ("St", "Steine"), "pebbles": ("P", "Kiesel"), "cobbles": ("Cb", "Steine"), "coral": ("Co", "Korallen"), "boulder": ("Bo", "Blöcke")}
for b, k, x, y, a in points("Seabed_Area_point"):
    ns = [n for n in str(a.get("NATSUR") or "").split(",") if n in BED]
    if ns: mark(11, 12, 90, x, y, "bed", "", ".".join(BED[n][0] for n in ns), text("Bottom: " + ", ".join(ns) + (", bad for anchoring" if ns[0] == "rock" else ", good for anchoring" if ns[0] in ("sand", "mud", "clay") else ""), "Grund: " + ", ".join(BED[n][1] for n in ns) + (", schlecht zum Ankern" if ns[0] == "rock" else ", gut zum Ankern" if ns[0] in ("sand", "mud", "clay") else "")))
names = set()
for b, k, x, y, a in points("Sea_Area_Named_Water_Area_point", "Land_Region_point"):
    n = a.get("OBJNAM")
    if n and re.search(r"Landing|Cove|Harbor|Point |Island|Rock|Gulch", n) and (n, round(x, 1), round(y, 1)) not in names: names.add((n, round(x, 1), round(y, 1))); mark(4, 8.5 if re.search(r"Point |Cape|Channel|Bay$|Gulf|Bank|Basin", n) else 10.5, 60, x, y, "name", n, "", text("Name on the chart", "Name in der Karte"))

# ---- from which zoom each has room: computed once here, so website and app show the same ----
class Room:
    def __init__(s): s.g = defaultdict(list)
    def near(s, z, x, y, gap):
        f = 512 * 2 ** z; c = 64 / f; i, j = int(x / c), int(y / c); r = 1 + int(gap / 64)
        return any(math.hypot(a - x, b - y) * f < max(gap, g) for u in range(i - r, i + r + 1) for v in range(j - r, j + r + 1) for a, b, g in s.g[z, u, v])
    def put(s, z, x, y, gap): c = 64 / (512 * 2 ** z); s.g[z, int(x / c), int(y / c)].append((x, y, gap))
mx = lambda lon: (lon + 180) / 360; my = lambda lat: .5 - math.log(math.tan(math.pi / 4 + math.radians(lat) / 2)) / 2 / math.pi
STEPS = [6 + i / 2 for i in range(18)]; LAST = 14.5
def place(items, first, gap, room, keep):
    """Every item gets the lowest zoom at which nothing more important is too near; from there on it stays."""
    out, waiting = [], list(range(len(items)))
    for z in STEPS:
        for q in [q for q, zz in out]: room.put(z, items[q][0], items[q][1], items[q][2])
        rest = []
        for q in waiting:
            x, y, g, f = items[q]
            if z >= f and (not room.near(z, x, y, g) or z == LAST and keep): out.append((q, z)); room.put(z, x, y, g)
            else: rest.append(q)
        waiting = rest
    return out
marks.sort(key=lambda m: (m[0], -m[9], m[3], m[4])); room = Room()
put = place([(mx(m[3]), my(m[4]), m[2], m[1]) for m in marks], 0, 0, room, True)
rows = sorted(([z, *marks[q][3:]] for q, z in put), key=lambda r: r[0])
# ---- soundings, the shallow ones first ----
deeps = {}
for b, k, x, y, a in points("Sounding_point"):
    if a.get("Z") is not None and a["Z"] < 3200: key = (round(x, 4), round(y, 4)); deeps[key] = min(deeps.get(key, 9e9), a["Z"])
deeps = sorted((d, x, y) for (x, y), d in deeps.items()); own = Room()
low = place([(mx(x), my(y), 58, 9.5) for d, x, y in deeps], 0, 0, own, False); low.sort(key=lambda t: t[1])
with open(OUT + "/soundings.bin", "wb") as f:
    for q, z in low: d, x, y = deeps[q]; f.write(struct.pack("<BHHh", int(z * 8), round((x - W) / (E - W) * 65535), round((y - S) / (N - S) * 65535), round(d * 10)))
# ---- lines and areas ----
def zz(v):
    v = v << 1 if v >= 0 else (-v << 1) - 1; o = bytearray()
    while v > 127: o.append(v & 127 | 128); v >>= 7
    o.append(v); return o
def count(n):
    o = bytearray()
    while n > 127: o.append(n & 127 | 128); n >>= 7
    o.append(n); return o
out, tally = bytearray(), Counter()
def line(kind, c):
    q = []
    for x, y, *_ in c:
        p = (round(x * 1e5), round(y * 1e5))
        if not q or p != q[-1]: q.append(p)
    if len(q) < 2: return
    out.append(kind); out.extend(count(len(q))); px = py = 0; tally[kind] += len(q)
    for x, y in q: out.extend(zz(x - px)); out.extend(zz(y - py)); px, py = x, y
parts = lambda g, t: [x for p in getattr(g, "geoms", [g]) for x in getattr(p, "geoms", [p]) if x.geom_type == t and not x.is_empty]
by = defaultdict(list)
for b in BANDS:
    for f in raw(b, "Depth_Contour_line"):
        v = f["properties"].get("VALDCO")
        if v and f["geometry"]:
            g = shape(f["geometry"]); g = g.difference(finer[b]) if finer[b] and g.intersects(finer[b]) else g; by[round(v, 1)] += parts(g, "LineString")
common = sorted(v for v, l in by.items() if sum(x.length for x in l) > 1)
for i, v in enumerate(common):
    for l in parts(linemerge(by[v]) if len(by[v]) > 1 else by[v][0], "LineString"):
        l = l.simplify(.00008 if v < 40 else .0002)
        if l.length > (.003 if v < 40 else .01): line(10 + i, l.coords)
for kind, tol, ks in ((1, .0001, ("Anchorage_Area",)), (2, .0002, ("Weed_Kelp_area",)), (3, .0001, ("Obstruction_area",)), (8, .0003, ("Cable_Submarine_line",)), (5, .0002, ("Cable_Area", "Pipeline_Area")), (6, .0001, ("Fairway_area",)), (7, .0001, ("Marine_Farm_Culture_area",))):
    done = set()
    for b in BANDS:
        for k in ks:
            for f in raw(b, k):
                if not f["geometry"]: continue
                g = shape(f["geometry"]); g = g.buffer(0) if "Polygon" in g.geom_type else g; g = g.difference(finer[b]) if finer[b] and g.intersects(finer[b]) else g
                for p in parts(g, "Polygon"):
                    p = p.simplify(tol); key = (round(p.centroid.x, 4), round(p.centroid.y, 4))
                    if p.area > 1e-7 and not p.is_empty and key not in done: done.add(key); line(kind, p.exterior.coords)
                for p in parts(g, "LineString"): line(kind, p.simplify(tol).coords)
open(OUT + "/lines.bin", "wb").write(out)
json.dump({"made": datetime.date.today().isoformat(), "contours": common, "icons": ICONS, "texts": texts, "marks": rows}, open(OUT + "/marks.json", "w"), separators=(",", ":"), ensure_ascii=False)
print("marks", len(rows), Counter(r[3] for r in rows).most_common(), "danger", sum(r[7] for r in rows), "texts", len(texts)); print("by zoom", sorted(Counter(r[0] for r in rows).items())); print("soundings", len(deeps), "->", len(low)); print("contours", common, "points", sum(tally.values()), dict(tally), {n: os.path.getsize(f"{OUT}/{n}") for n in ("marks.json", "soundings.bin", "lines.bin")})
