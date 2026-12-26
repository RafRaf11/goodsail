// German or English: what the browser is set to, unless chosen in the settings. Also loaded by the tests, where there is no page.
const kept = (() => { try { return JSON.parse(localStorage.getItem("lang")) ?? ""; } catch { return ""; } })();
export const german = (kept || globalThis.navigator?.language || "en").toLowerCase().startsWith("de");
export const tr = (en, de) => (german ? de : en);
export const LOCALE = german ? "de-DE" : "en-US";
// A number as written in this language: 1.5 or 1,5.
export const num = (x, digits = 0) => (german ? x.toFixed(digits).replace(".", ",") : x.toFixed(digits));
if (globalThis.document) {
  document.documentElement.lang = german ? "de" : "en";
  if (german) for (const e of document.querySelectorAll("[data-de],[data-de-label]")) { if (e.dataset.de) e.textContent = e.dataset.de; if (e.dataset.deLabel) e.setAttribute("aria-label", e.dataset.deLabel); }
}
// The Weather Service writes in English. The usual warnings by their German name; the text itself stays as it is.
const EVENTS = { "Small Craft Advisory": "Warnung für kleine Boote", "Gale Warning": "Sturmwarnung", "Gale Watch": "Vorwarnung vor Sturm", "Storm Warning": "Schwere Sturmwarnung", "Storm Watch": "Vorwarnung vor schwerem Sturm", "Hazardous Seas Warning": "Warnung vor gefährlichem Seegang", "Hazardous Seas Watch": "Vorwarnung vor gefährlichem Seegang", "Special Marine Warning": "Besondere Seewarnung", "Marine Weather Statement": "Hinweis zum Seewetter", "Dense Fog Advisory": "Nebelwarnung", "Dense Smoke Advisory": "Warnung vor dichtem Rauch", "High Surf Advisory": "Warnung vor hoher Brandung", "High Surf Warning": "Warnung vor gefährlicher Brandung", "Beach Hazards Statement": "Hinweis auf Gefahren am Strand", "Rip Current Statement": "Hinweis auf Rippströmungen", "Wind Advisory": "Windwarnung", "High Wind Warning": "Warnung vor starkem Wind", "Tropical Storm Warning": "Tropensturmwarnung", "Tropical Storm Watch": "Vorwarnung vor Tropensturm", "Hurricane Warning": "Hurrikanwarnung", "Hurricane Watch": "Vorwarnung vor Hurrikan", "Tsunami Warning": "Tsunamiwarnung", "Tsunami Advisory": "Tsunamihinweis", "Tsunami Watch": "Tsunami-Vorwarnung", "Low Water Advisory": "Warnung vor Niedrigwasser", "Coastal Flood Advisory": "Hochwasserwarnung für die Küste" };
export const event = (name) => (german && EVENTS[name]) || name;
