"""Download chart objects from NOAA's ENC Direct for the forecast area: python fetch_enc.py <folder>
One GeoJSON file per scale band and kind. Slow on purpose; files already there are kept."""
import json, os, sys, time, urllib.parse, urllib.request
BOX = "-121.02,32.3,-116.98,34.75"; BASE = "https://encdirect.noaa.gov/arcgis/rest/services/encdirect/"
KINDS = """Beacon_Lateral_point Beacon_Safe_Water_point Beacon_Special_Purpose_General_point Beacon_Isolated_Danger_point Beacon_Cardinal_point
Buoy_Cardinal_point Buoy_Isolated_Danger_point Buoy_Lateral_point Buoy_Safe_Water_point Buoy_Special_Purpose_General_point Daymark_point Light_point Light_Float_point
Fog_Signal_point Radar_Transponder_Beacon_point Landmark_point Obstruction_point Underwater_Awash_Rock_point Wreck_point Water_Turbulence_point Pile_point
Offshore_Platform_point Mooring_Warping_Facility_point Small_Craft_Facility_point Weed_Kelp_point Seabed_Area_point Sounding_point Anchorage_Area_point Anchor_Berth_point
Coastguard_Station_point Bridge_line Cable_Overhead_line Depth_Contour_line Obstruction_line Cable_Submarine_line Navigation_Line Recommended_Track_line Shoreline_Construction_line
Obstruction_area Wreck_area Weed_Kelp_area Anchorage_Area Anchor_Berth_area Cable_Area Pipeline_Area Bridge_area Fairway_area Dredged_Area Caution_Area Marine_Farm_Culture_area Marine_Farm_Culture_point
Dumping_Ground_area Quality_of_Data_area Coverage_area Pilot_Boarding_Place_point Pilot_Boarding_Place_area Mooring_Warping_Facility_area Fishing_Facility_point Fishing_Facility_area
Sea_Area_Named_Water_Area_point Land_Region_point""".split()
def get(url):
    for n in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "goodsail/1.0"}), timeout=120) as r: d = json.load(r)
            if "error" in d: raise OSError(d["error"])
            return d
        except (OSError, ValueError) as e: print("  again:", str(e)[:120], flush=True); time.sleep(5 * (n + 1))
    raise SystemExit("gave up: " + url)
def main(out):
    os.makedirs(out, exist_ok=True)
    for band in ("harbour", "approach", "coastal", "general"):
        top = f"{BASE}enc_{band}/MapServer"; layers = {l["name"].split(".")[-1]: l["id"] for l in get(top + "?f=json")["layers"] if "." in l["name"]}
        for k in KINDS:
            f = f"{out}/{band}-{k}.json"
            if k not in layers or os.path.exists(f): continue
            info = get(f"{top}/{layers[k]}?f=json"); key = next((x["name"] for x in info.get("fields") or [] if x["type"] == "esriFieldTypeOID"), None)
            if not key: print(band, k, "NOT READABLE", flush=True); continue
            all = []
            while True:
                q = dict(geometry=BOX, geometryType="esriGeometryEnvelope", inSR=4326, outSR=4326, spatialRel="esriSpatialRelIntersects", where="1=1", outFields="*", f="geojson", returnGeometry="true", geometryPrecision=6, resultOffset=len(all), resultRecordCount=1000, orderByFields=key)
                d = get(f"{top}/{layers[k]}/query?" + urllib.parse.urlencode(q)); n = d["features"]; all += n; time.sleep(.3)
                if len(n) < 1000 and not d.get("exceededTransferLimit") and not d.get("properties", {}).get("exceededTransferLimit"): break
            with open(f, "w") as o: json.dump(all, o)
            if all: print(band, k, len(all), flush=True)
if __name__ == "__main__": main(sys.argv[1])
