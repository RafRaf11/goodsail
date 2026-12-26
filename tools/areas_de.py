"""German names and texts for areas.json, as `nd` and `td` beside `n` and `t`: python3 tools/areas_de.py server/static/areas.json
Run it after build_areas.py. It stops at a name or text without a translation."""
import json, sys
TEXT = {
"It keeps the ships' two lanes apart. Enter it only to cross.": "Sie trennt die beiden Fahrspuren der Schiffe. Nur zum Queren hineinfahren.",
"Cross it at a right angle and keep out of the ships' way.": "Im rechten Winkel queren und den Schiffen aus dem Weg bleiben.",
"Ships cross here from all directions and pick up pilots. Don't anchor or linger. San Pedro Traffic is on VHF 14.": "Hier kreuzen Schiffe aus allen Richtungen und nehmen Lotsen an Bord. Nicht ankern und nicht verweilen. San Pedro Traffic ist auf UKW-Kanal 14.",
"Ships use this fairway. Keep out of their way.": "Schiffe benutzen dieses Fahrwasser. Ihnen aus dem Weg bleiben.",
"Entry only with permission. Ask San Clemente Island Range Control, \"Starburst\", on VHF 82A or 619-313-2293, and tell them when you are out again. Some sections are open at times, see scisland.org.": "Einfahrt nur mit Erlaubnis. San Clemente Island Range Control, „Starburst“, auf UKW 82A oder unter 619-313-2293 fragen und Bescheid geben, wenn du wieder draußen bist. Manche Abschnitte sind zeitweise offen, siehe scisland.org.",
"No entry without the base's permission: 805-989-7907.": "Keine Einfahrt ohne Erlaubnis des Stützpunkts: 805-989-7907.",
"Entry only with clearance from \"Control 1\" on VHF 06 or 805-982-3938.": "Einfahrt nur mit Freigabe von „Control 1“ auf UKW 06 oder unter 805-982-3938.",
"No entry. Only the Coast Guard can permit it: VHF 16 or 800-221-8724.": "Keine Einfahrt. Nur die Küstenwache kann sie erlauben: UKW 16 oder 800-221-8724.",
"Government boats only.": "Nur für Boote der Regierung.",
"Security zone. No entry without the Coast Guard's permission, VHF 16.": "Sicherheitszone. Keine Einfahrt ohne Erlaubnis der Küstenwache, UKW 16.",
"No entry and no anchoring without the Navy's permission.": "Einfahrt und Ankern nur mit Erlaubnis der Marine.",
"Reserved for the Navy. No entry without permission.": "Der Marine vorbehalten. Keine Einfahrt ohne Erlaubnis.",
"Open unless the Navy closes it. Ask \"Plead Control\" on VHF 11 or 16, or hear the recording at 805-989-1470. Stay 300 yards (275 m) off the shore.": "Offen, solange die Marine es nicht sperrt. „Plead Control“ auf UKW 11 oder 16 fragen oder die Ansage unter 805-989-1470 hören. 275 m (300 yards) Abstand zum Ufer halten.",
"No entry while firing is scheduled. Ask on VHF 16 or 619-437-2231. There are unexploded shells.": "Keine Einfahrt, solange Schießen angesetzt ist. Auf UKW 16 oder unter 619-437-2231 fragen. Dort liegen Blindgänger.",
"Stay out while a red flag or red flashing light shows on the tower at the beach. Firing is likely on any day, mostly from 06:00 to 18:00. Listen to VHF 16.": "Draußen bleiben, solange am Turm am Strand eine rote Flagge oder ein rotes Blinklicht zu sehen ist. Geschossen wird möglicherweise an jedem Tag, meist von 06:00 bis 18:00. UKW 16 mithören.",
"Open unless firing is under way, which can be on any day from sunrise to sunset. Follow sirens and patrol boats.": "Offen, solange nicht geschossen wird; das ist an jedem Tag von Sonnenaufgang bis Sonnenuntergang möglich. Auf Sirenen und Patrouillenboote achten.",
"Stay out while three red flags, at night red flashing lights, show at the beach. No anchoring. Schedule: 619-545-8413.": "Draußen bleiben, solange am Strand drei rote Flaggen, nachts rote Blinklichter, zu sehen sind. Ankern verboten. Zeitplan: 619-545-8413.",
"Open unless closed for a launch or test. Closures are announced on VHF 16 and in the Local Notice to Mariners. No stopping between the Santa Ynez River and Point Arguello.": "Offen, solange es nicht für einen Start oder Test gesperrt ist. Sperrungen werden auf UKW 16 und in der Local Notice to Mariners bekannt gegeben. Zwischen Santa Ynez River und Point Arguello nicht anhalten.",
"Open when no bomb drops are scheduled. Ask \"Plead Control\" on VHF 16; announcements are at 08:00 and 12:00.": "Offen, wenn keine Bombenabwürfe angesetzt sind. „Plead Control“ auf UKW 16 fragen; Ansagen um 08:00 und 12:00.",
"Stay in the entrance channel. The Navy can close it at any time.": "In der Einfahrtsrinne bleiben. Die Marine kann sie jederzeit sperren.",
"The chart says that many restrictions apply. Ask the Mexican authorities first.": "Laut Karte gelten hier viele Einschränkungen. Vorher bei den mexikanischen Behörden fragen.",
"No anchoring. Passing through is fine.": "Ankern verboten. Durchfahren ist erlaubt.",
"No anchoring and no stopping. Passing through is fine.": "Ankern und Anhalten verboten. Durchfahren ist erlaubt.",
"No anchoring. Cross it by the shortest way.": "Ankern verboten. Auf dem kürzesten Weg queren.",
"Training is possible from 06:00 to midnight every day. See the Local Notice to Mariners.": "Übungen sind jeden Tag von 06:00 bis Mitternacht möglich. Siehe Local Notice to Mariners.",
"No anchoring and no stopping. Cross it by the shortest way.": "Ankern und Anhalten verboten. Auf dem kürzesten Weg queren.",
"Navy test range, parts of it can be closed. See the Local Notice to Mariners and listen to VHF 16.": "Testgebiet der Marine, Teile davon können gesperrt sein. Siehe Local Notice to Mariners und UKW 16 mithören.",
"Keep well clear of it and of its supply boats.": "Von ihr und ihren Versorgungsbooten weit wegbleiben.",
}
NAME = {
"Separation zone between the lanes": "Trennzone zwischen den Fahrspuren",
"Northbound shipping lane": "Fahrspur der Schiffe nach Norden", "Southbound shipping lane": "Fahrspur der Schiffe nach Süden",
"North-westbound shipping lane": "Fahrspur der Schiffe nach Nordwesten", "South-eastbound shipping lane": "Fahrspur der Schiffe nach Südosten",
"Precautionary area off Los Angeles and Long Beach": "Vorsichtsgebiet vor Los Angeles und Long Beach",
"Shipping fairway to Port Hueneme": "Schifffahrtsweg nach Port Hueneme",
"San Clemente Island safety zone": "Sicherheitszone San Clemente Island", "Point Mugu naval base": "Marinestützpunkt Point Mugu",
"Port Hueneme harbor": "Hafen Port Hueneme", "El Segundo tanker terminal": "Tankerterminal El Segundo",
"Camp Pendleton boat basin": "Bootshafen Camp Pendleton", "Naval Station San Diego": "Marinestützpunkt San Diego",
"Naval Base Point Loma": "Marinestützpunkt Point Loma", "Naval Air Station North Island": "Marineflugplatz North Island",
"Naval Amphibious Base Coronado": "Marinestützpunkt Coronado", "San Nicolas Island, east end": "San Nicolas Island, Ostende",
"Long Beach naval area": "Marinegebiet Long Beach", "San Nicolas Island naval area": "Marinegebiet San Nicolas Island",
"San Clemente Island bombardment area": "Beschussgebiet San Clemente Island", "Point Mugu firing ranges": "Schießgebiete Point Mugu",
"Point Vicente firing range": "Schießgebiet Point Vicente", "Naval Base Coronado firing range": "Schießgebiet des Marinestützpunkts Coronado",
"Vandenberg launch danger zone": "Gefahrenzone der Raketenstarts Vandenberg", "San Miguel Island danger zone": "Gefahrenzone San Miguel Island",
"Seal Beach naval harbor": "Marinehafen Seal Beach", "Mexican nature reserve, Coronado Islands": "Mexikanisches Naturschutzgebiet Coronado-Inseln",
"Restricted area off Point Loma": "Sperrgebiet vor Point Loma", "Restricted area off Camp Pendleton": "Sperrgebiet vor Camp Pendleton",
"Restricted area north of Oceanside Harbor": "Sperrgebiet nördlich des Hafens Oceanside", "Military exercise area off Camp Pendleton": "Militärisches Übungsgebiet vor Camp Pendleton",
"Naval restricted area in San Diego Bay": "Marinesperrgebiet in der Bucht von San Diego", "Point Mugu Sea Range": "Seegebiet Point Mugu",
}
f = sys.argv[1]; a = json.load(open(f))
for x in a:
    x["nd"] = x["n"].replace("Oil platform", "Ölplattform") if x["n"].startswith("Oil platform") else NAME[x["n"]]
    x["td"] = TEXT[x["t"]]
json.dump(a, open(f, "w"), separators=(",", ":"), ensure_ascii=False); print(len(a))
