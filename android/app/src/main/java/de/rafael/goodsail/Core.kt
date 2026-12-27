package de.rafael.goodsail

// Data and rules without any screen in it. Same rules as server/static/core.js: change both together.
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

const val HOUR = 3_600_000L
const val KMH = 1.852
const val METRE = 0.3048
const val DEG = PI / 180

data class Spot(val name: String, val lat: Double, val lon: Double, val buoy: String? = null, val mark: Sign? = null)
val PLACES = listOf(
    Spot("Santa Barbara", 34.398, -119.69), Spot("Ventura", 34.243, -119.275), Spot("Channel Islands Harbor", 34.152, -119.235), Spot("Marina del Rey", 33.958, -118.468),
    Spot("King Harbor", 33.838, -118.405), Spot("Los Angeles", 33.698, -118.245), Spot("Long Beach", 33.714, -118.16), Spot("Newport Beach", 33.585, -117.885), Spot("Dana Point", 33.448, -117.7),
    Spot("Oceanside", 33.198, -117.408), Spot("Mission Bay", 32.755, -117.27), Spot("San Diego", 32.655, -117.235), Spot("Avalon", 33.352, -118.312), Spot("Two Harbors", 33.452, -118.49),
    Spot("Santa Cruz Island", 34.03, -119.68), Spot("Santa Rosa Island", 34.02, -120.04), Spot("San Miguel Island", 34.065, -120.34), Spot("Santa Barbara Island", 33.485, -119.02),
    Spot("San Clemente Island", 33.02, -118.55), Spot("San Nicolas Island", 33.28, -119.49))

data class Limits(val wind: Double = 22.0, val gust: Double = 28.0, val wave: Double = 7.0)
const val NONE = 0; const val GOOD = 1; const val CARE = 2; const val BAD = 3

fun time(s: String): Long = OffsetDateTime.parse(s).toInstant().toEpochMilli()
fun JSONObject.num(k: String): Double? = optDouble(k).takeIf { !it.isNaN() }
fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

class Corners(val k: IntArray, val g: DoubleArray)
class Hour(val wind: Double?, val wdir: Double?, val gust: Double?, val wave: Double?, val wper: Double?, val wvdir: Double?, val vis: Double?, val cur: Double?, val cdir: Double?)

class Forecast(private val b: ByteArray) {
    val head: JSONObject; val start: Long; val end: Long; val made: Long; val hours: Int
    private val lat0: Double; private val lon0: Double; private val step: Double; private val ny: Int; private val nx: Int; private val cell: Int
    private class Field(val at: Int, val scale: Double)
    private val fields = HashMap<String, Field>()
    init {
        val n = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int
        require(n in 2..b.size - 4) { tr("This forecast file can't be read", "Diese Vorhersagedatei lässt sich nicht lesen") }
        head = JSONObject(String(b, 4, n)); hours = head.getInt("hours"); start = time(head.getString("start")); end = start + (hours - 1) * HOUR; made = time(head.getString("made"))
        lat0 = head.getDouble("lat0"); lon0 = head.getDouble("lon0"); step = head.getDouble("step"); ny = head.getInt("ny"); nx = head.getInt("nx"); cell = ny * nx
        val f = head.getJSONArray("fields")
        for (i in 0 until f.length()) f.getJSONObject(i).let { fields[it.getString("name")] = Field(4 + n + i * hours * cell, it.getDouble("scale")) }
        require(head.getInt("v") == 1 && b.size >= 4 + n + f.length() * hours * cell) { tr("This forecast file can't be read", "Diese Vorhersagedatei lässt sich nicht lesen") }
    }
    /** The four grid points around a position with their weights. */
    fun corners(lat: Double, lon: Double): Corners? {
        val y = (lat - lat0) / step; val x = (lon - lon0) / step
        if (y < 0 || x < 0 || y > ny - 1 || x > nx - 1) return null
        val j = min(ny - 2, y.toInt()); val i = min(nx - 2, x.toInt()); val q = y - j; val p = x - i; val k = j * nx + i
        return Corners(intArrayOf(k, k + 1, k + nx, k + nx + 1), doubleArrayOf((1 - p) * (1 - q), p * (1 - q), (1 - p) * q, p * q))
    }
    fun hour(t: Long) = ((t - start).toDouble() / HOUR).roundToInt()
    /** Points without data are left out; null when nothing is near. */
    fun value(name: String, n: Int, c: Corners?): Double? {
        val f = fields[name]; if (c == null || f == null || n < 0 || n >= hours) return null
        var s = 0.0; var w = 0.0
        for (i in 0..3) { val v = b[f.at + n * cell + c.k[i]].toInt() and 255; if (v != 255) { s += v * c.g[i]; w += c.g[i] } }
        return if (w > .05) s / w * f.scale else null
    }
    fun angle(name: String, n: Int, c: Corners?): Double? {
        val f = fields[name]; if (c == null || f == null || n < 0 || n >= hours) return null
        var u = 0.0; var v = 0.0; var w = 0.0
        for (i in 0..3) { val x = b[f.at + n * cell + c.k[i]].toInt() and 255; if (x != 255) { val a = x * f.scale * DEG; u += sin(a) * c.g[i]; v += cos(a) * c.g[i]; w += c.g[i] } }
        return if (w > .05) (atan2(u, v) / DEG + 360) % 360 else null
    }
    fun at(n: Int, lat: Double, lon: Double): Hour {
        val c = corners(lat, lon)
        fun v(k: String) = value(k, n, c)
        fun a(k: String) = angle(k, n, c)
        return Hour(v("wind"), a("wdir"), v("gust"), v("wave"), v("wper"), a("wvdir"), v("vis"), v("cur"), a("cdir"))
    }
}

class Depth(b: ByteArray) {
    private val h: JSONObject; private val d: ByteBuffer; private val at: Int
    init { d = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); val n = d.getInt(0); h = JSONObject(String(b, 4, n)); at = 4 + n }
    fun feet(lat: Double, lon: Double): Int? {
        val j = floor((h.getDouble("north") - lat) / h.getDouble("dlat")).toInt(); val i = floor((lon - h.getDouble("west")) / h.getDouble("dlon")).toInt()
        return if (j < 0 || i < 0 || j >= h.getInt("ny") || i >= h.getInt("nx")) null else d.getShort(at + 2 * (j * h.getInt("nx") + i)).toInt()
    }
}

// ---- both units, always ----
fun r(x: Double, d: Int = 0): String = String.format(Locale.US, "%.${d}f", x).let { if (Lang.german) it.replace('.', ',') else it }
class Two(val a: String, val b: String) { override fun toString() = "$a · $b" }
object Both {
    fun speed(kn: Double) = Two("${r(kn)} kn", "${r(kn * KMH)} km/h")
    fun slow(kn: Double) = Two("${r(kn, 1)} kn", "${r(kn * KMH, 1)} km/h")
    fun height(ft: Double) = Two("${r(ft, 1)} ft", "${r(ft * METRE, 1)} m")
    fun depth(ft: Double) = Two("${r(ft)} ft", "${r(ft * METRE, if (ft < 65) 1 else 0)} m")
    fun near(nm: Double) = Two("${(nm * 607.6).roundToInt() * 10} ft", "${(nm * 185.2).roundToInt() * 10} m")
    fun far(nm: Double) = Two("${r(nm, if (nm < 10) 1 else 0)} ${tr("nm", "sm")}", "${r(nm * KMH, if (nm < 5) 1 else 0)} km")
    /** For the ruler: finer than [far]. Feet and metres up close. */
    fun span(nm: Double) = if (nm < .25) near(nm) else Two("${r(nm, if (nm < 10) 2 else 1)} ${tr("nm", "sm")}", "${r(nm * KMH, if (nm < 5.4) 2 else 1)} km")
    fun temp(c: Double) = Two("${r(c * 9 / 5 + 32)} °F", "${r(c)} °C")
}
fun sector(d: Double) = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")[(d / 22.5).roundToInt() % 16].let { if (Lang.german) it.replace('E', 'O') else it }
/** The Weather Service writes in English. The usual warnings by their German name; the text itself stays as it is. Same list in lang.js. */
private val EVENTS = mapOf("Small Craft Advisory" to "Warnung für kleine Boote", "Gale Warning" to "Sturmwarnung", "Gale Watch" to "Vorwarnung vor Sturm", "Storm Warning" to "Schwere Sturmwarnung", "Storm Watch" to "Vorwarnung vor schwerem Sturm", "Hazardous Seas Warning" to "Warnung vor gefährlichem Seegang", "Hazardous Seas Watch" to "Vorwarnung vor gefährlichem Seegang", "Special Marine Warning" to "Besondere Seewarnung", "Marine Weather Statement" to "Hinweis zum Seewetter",
    "Dense Fog Advisory" to "Nebelwarnung", "Dense Smoke Advisory" to "Warnung vor dichtem Rauch", "High Surf Advisory" to "Warnung vor hoher Brandung", "High Surf Warning" to "Warnung vor gefährlicher Brandung", "Beach Hazards Statement" to "Hinweis auf Gefahren am Strand", "Rip Current Statement" to "Hinweis auf Rippströmungen", "Wind Advisory" to "Windwarnung", "High Wind Warning" to "Warnung vor starkem Wind", "Tropical Storm Warning" to "Tropensturmwarnung", "Tropical Storm Watch" to "Vorwarnung vor Tropensturm",
    "Hurricane Warning" to "Hurrikanwarnung", "Hurricane Watch" to "Vorwarnung vor Hurrikan", "Tsunami Warning" to "Tsunamiwarnung", "Tsunami Advisory" to "Tsunamihinweis", "Tsunami Watch" to "Tsunami-Vorwarnung", "Low Water Advisory" to "Warnung vor Niedrigwasser", "Coastal Flood Advisory" to "Hochwasserwarnung für die Küste")
fun eventName(event: String) = if (Lang.german) EVENTS[event] ?: event else event

// ---- areas and warnings ----
class Ring(val x: DoubleArray, val y: DoubleArray) {
    val w = x.min(); val e = x.max(); val s = y.min(); val n = y.max()
    fun has(px: Double, py: Double): Boolean {
        if (px < w || px > e || py < s || py > n) return false
        var inside = false; var j = x.size - 1
        for (i in x.indices) { if ((y[i] > py) != (y[j] > py) && px < (x[j] - x[i]) * (py - y[i]) / (y[j] - y[i]) + x[i]) inside = !inside; j = i }
        return inside
    }
}
/** Is a point on land? The coastline is sorted into narrow strips by latitude, so only the few pieces at the same height are looked at. */
class LandIndex(rings: List<Ring>) {
    private val step = .02; private val s0 = floor(rings.minOf { it.s } / step).toInt(); private val from: IntArray; private val e: DoubleArray
    private fun strip(y: Double) = floor(y / step).toInt() - s0
    init {
        val count = IntArray(strip(rings.maxOf { it.n }) + 2)
        fun each(f: (Int, Ring, Int, Int) -> Unit) { for (r in rings) { var j = r.x.size - 1; for (i in r.x.indices) { if (r.y[i] != r.y[j]) for (k in strip(min(r.y[i], r.y[j]))..strip(max(r.y[i], r.y[j]))) f(k, r, i, j); j = i } } }
        each { k, _, _, _ -> count[k + 1]++ }; for (k in 1 until count.size) count[k] += count[k - 1]; from = count; e = DoubleArray(4 * count.last()); val at = count.copyOf()
        each { k, r, i, j -> val o = 4 * at[k]++; e[o] = r.x[i]; e[o + 1] = r.y[i]; e[o + 2] = r.x[j]; e[o + 3] = r.y[j] }
    }
    fun has(x: Double, y: Double): Boolean {
        val k = strip(y); if (k < 0 || k + 1 >= from.size) return false; var inside = false
        for (n in from[k] until from[k + 1]) { val o = 4 * n; val yi = e[o + 1]; val yj = e[o + 3]; if ((yi > y) != (yj > y) && x < (e[o + 2] - e[o]) * (y - yi) / (yj - yi) + e[o]) inside = !inside }
        return inside
    }
}
class Zone(val id: String, val parts: List<List<Ring>>) { fun has(lon: Double, lat: Double) = parts.any { p -> p[0].has(lon, lat) && p.drop(1).none { it.has(lon, lat) } } }
class Warning(val id: String, val event: String, val from: Long, val to: Long, val zones: List<String>, val text: String) {
    val level = if (Regex("gale|storm|hurricane|tropical|tsunami|special marine", RegexOption.IGNORE_CASE).containsMatchIn(event) && !event.contains("watch", true)) BAD else CARE
    fun activeAt(t: Long) = from <= t + HOUR / 2 && t - HOUR / 2 <= to
}

// ---- rating ----
class Rating(val level: Int, val why: List<String>) { val sentence get() = why.joinToString(", ").replaceFirstChar { it.uppercase() } }
/** Bad from the limits on, caution from three quarters of them. Without wind or waves there is never a "good". */
fun rate(v: Hour, warnings: List<Warning>, l: Limits): Rating {
    val bad = ArrayList<String>(); val care = ArrayList<String>(); val missing = ArrayList<String>()
    fun check(x: Double?, limit: Double, name: String, none: String, f: (Double) -> Two) { when { x == null -> missing += none; x >= limit -> bad += "$name ${f(x)}"; x >= limit * .75 -> care += "$name ${f(x)}" } }
    check(v.wind, l.wind, tr("wind", "Wind"), tr("no wind forecast", "keine Windvorhersage"), Both::speed); check(v.gust, l.gust, tr("gusts", "Böen"), tr("no gusts forecast", "keine Böenvorhersage"), Both::speed); check(v.wave, l.wave, tr("waves", "Wellen"), tr("no waves forecast", "keine Wellenvorhersage"), Both::height)
    if (v.wave != null && v.wave >= 3 && v.wper != null) { if (v.wper <= v.wave) bad += tr("steep waves, only ${r(v.wper)} s apart", "steile Wellen, nur ${r(v.wper)} s Abstand") else if (v.wper < v.wave * 1.6) care += tr("short waves, ${r(v.wper)} s apart", "kurze Wellen, ${r(v.wper)} s Abstand") }
    if (v.vis != null) { if (v.vis < .5) bad += tr("fog, visibility ${Both.far(v.vis)}", "Nebel, Sicht ${Both.far(v.vis)}") else if (v.vis < 2) care += tr("poor visibility, ${Both.far(v.vis)}", "schlechte Sicht, ${Both.far(v.vis)}") }
    for (w in warnings) (if (w.level == BAD) bad else care) += eventName(w.event)
    return when {
        bad.isNotEmpty() -> Rating(BAD, bad + care); missing.isNotEmpty() -> Rating(NONE, missing + care); care.isNotEmpty() -> Rating(CARE, care)
        v.wind!! < 5 -> Rating(CARE, listOf(tr("hardly any wind, ${Both.speed(v.wind)}: expect to motor", "kaum Wind, ${Both.speed(v.wind)}: rechne mit dem Motor"))); else -> Rating(GOOD, listOf(tr("wind, gusts and waves are within your limits", "Wind, Böen und Wellen liegen in deinen Grenzen")))
    }
}

// ---- sun and time ----
fun daylight(t: Long, lat: Double, lon: Double): Boolean {
    val d = t / 864e5 - 10957.5; val g = (357.529 + .98560028 * d) * DEG; val l = (280.459 + .98564736 * d + 1.915 * sin(g) + .02 * sin(2 * g)) * DEG; val e = 23.439 * DEG
    val ra = atan2(cos(e) * sin(l), cos(l)); val dec = asin(sin(e) * sin(l)); val h = (280.46061837 + 360.98564736629 * d + lon) * DEG - ra; val p = lat * DEG
    return asin(sin(p) * sin(dec) + cos(p) * cos(dec) * cos(h)) > -.0145
}
class Slot(val t: Long, val v: Hour, val level: Int, val day: Boolean)
/** Runs of good daylight hours, at least three hours long. */
fun windows(hours: List<Slot>, min: Int = 3): List<LongRange> {
    val out = ArrayList<LongRange>(); var from = -1L; var last = -1L
    for (h in hours + null) { if (h != null && h.level == GOOD && h.day) { if (from < 0) from = h.t; last = h.t; continue }; if (from >= 0 && last - from >= (min - 1) * HOUR) out += from..last + HOUR; from = -1 }
    return out
}
val PACIFIC: ZoneId = ZoneId.of("America/Los_Angeles")
private val DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US); private val TAG = DateTimeFormatter.ofPattern("EEE, d. MMM", Locale.GERMAN); private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
fun local(t: Long) = Instant.ofEpochMilli(t).atZone(PACIFIC)
/** A day for the records: the same in both languages. */
fun dayKey(t: Long): String = DAY.format(local(t))
fun dayText(t: Long): String = if (Lang.german) TAG.format(local(t)).replace(".,", ",") else DAY.format(local(t))
fun clock(t: Long): String = CLOCK.format(local(t))
fun age(ms: Long): String { val m = max(0L, (ms / 6e4).roundToLong()); return when { m < 1 -> tr("just now", "gerade eben"); m < 60 -> tr("$m min ago", "vor $m min"); m < 2880 -> (m / 60.0).roundToInt().let { tr("$it h ago", "vor $it h") }; else -> (m / 1440.0).roundToInt().let { tr("$it days ago", "vor $it Tagen") } } }

// ---- tides and buoys ----
class Water(val t: Long, val h: Double, val high: Boolean)
class Tide(val now: Double, val rising: Boolean, val next: List<Water>)
class Harbour(val name: String, val lat: Double, val lon: Double, val hl: List<Water>) {
    fun at(t: Long): Tide? { val i = hl.indexOfFirst { it.t > t }; if (i < 1) return null; val a = hl[i - 1]; val b = hl[i]
        return Tide((a.h + b.h) / 2 + (a.h - b.h) / 2 * cos(PI * (t - a.t) / (b.t - a.t)), b.h > a.h, hl.subList(i, min(hl.size, i + 2))) }
}
class Buoy(val id: String, val name: String, val lat: Double, val lon: Double, val time: Long, val wind: Double?, val wdir: Double?, val gust: Double?, val wave: Double?, val wper: Double?, val water: Double?)
fun miles(a: Double, b: Double, c: Double, d: Double): Double { val s = sin((c - a) * DEG / 2).pow(2) + cos(a * DEG) * cos(c * DEG) * sin((d - b) * DEG / 2).pow(2); return 2 * 3440.065 * asin(sqrt(s)) }
fun spotName(lat: Double, lon: Double): String { fun m(x: Double, p: String, q: String): String { val t = (abs(x) * 600).roundToLong(); return "${t / 600}° ${r(t % 600 / 10.0, 1)}′ ${if (x < 0) q else p}" }; return "${m(lat, "N", "S")}${tr(", ", " ")}${m(lon, tr("E", "O"), "W")}" }

// ---- shipping lanes and restricted areas ---- areas.json, see tools/build_areas.py; same rules and numbers as in core.js
/** Kinds: lane, zone (between lanes), prec (ships cross), closed (only with permission), limited (open unless the Navy closes it), note, wide (a note, not drawn), rig. */
class Area(val kind: String, private val en: String, private val enText: String, val rule: String, val rings: List<Ring>, val flow: List<Point>, val at: Point?, private val de: String = en, private val deText: String = enText) {
    val name get() = tr(en, de); val text get() = tr(enText, deText)
    val w = rings.minOf { it.w }; val e = rings.maxOf { it.e }; val s = rings.minOf { it.s }; val n = rings.maxOf { it.n }
    val shapes = rings.map { r -> Shape(9, DoubleArray(r.x.size * 2) { if (it % 2 == 0) mx(r.x[it / 2]) else my(r.y[it / 2]) }) }   // for the map
    fun has(lat: Double, lon: Double) = lon in w..e && lat in s..n && rings.count { it.has(lon, lat) } % 2 == 1
    /** Which way the ships go in a lane, at the part of it nearest to p. */
    fun flowAt(p: Point): Double? {
        val k = cos(p.lat * DEG); var best = Double.MAX_VALUE; var out: Double? = null
        for ((a, b) in flow.zipWithNext()) { val x = (b.lon - a.lon) * k; val y = b.lat - a.lat; val f = (((p.lon - a.lon) * k * x + (p.lat - a.lat) * y) / (x * x + y * y)).coerceIn(0.0, 1.0); val d = hypot((p.lon - a.lon) * k - f * x, p.lat - a.lat - f * y); if (d < best) { best = d; out = course(a, b) } }
        return out
    }
}
fun areas(json: String): List<Area> { val a = JSONArray(json); return List(a.length()) { i -> val o = a.getJSONObject(i); val r = o.getJSONArray("r"); val d = o.optJSONArray("d")
    Area(o.getString("k"), o.getString("n"), o.getString("t"), o.optString("c"), List(r.length()) { r.getJSONArray(it).let { g -> Ring(DoubleArray(g.length()) { k -> g.getJSONArray(k).getDouble(0) }, DoubleArray(g.length()) { k -> g.getJSONArray(k).getDouble(1) }) } },
        if (d == null) emptyList() else List(d.length()) { d.getJSONArray(it).let { p -> Point(p.getDouble(1), p.getDouble(0)) } }, o.optJSONArray("p")?.let { Point(it.getDouble(1), it.getDouble(0)) }, o.getString("nd"), o.getString("td")) } }
/** What half a mile costs there when looking for a way: so it crosses lanes the short way and goes round what may be closed, with every square of the grid it touches. */
private val TOLL = mapOf("lane" to 4, "zone" to 4, "prec" to 3, "limited" to 60, "closed" to 120, "rig" to 120); private const val STEEP = 30.0
val ASK get() = linkedMapOf("closed" to tr("permission needed", "nur mit Erlaubnis"), "limited" to tr("ask first", "erst fragen"), "rig" to tr("very close", "ganz nah"))   // what makes a trip at least "caution"
private fun reasons(a: List<Area>) = ASK.mapNotNull { (k, s) -> a.filter { it.kind == k }.map { it.name }.distinct().takeIf { it.isNotEmpty() }?.let { "$s: ${it.joinToString(", ")}" } }
/** A rating at a spot inside these areas: good weather alone doesn't make it a good place to go. */
fun Rating.there(a: List<Area>): Rating { val w = reasons(a); return if (w.isEmpty()) this else if (level == GOOD) Rating(CARE, w) else Rating(level, w + why) }
/** Where the ships of a lane come from for a boat on this heading. */
fun side(head: Double, ships: Double): String { val a = (ships + 180 - head + 720) % 360; return if (a < 30 || a > 330) tr("from ahead", "von vorn") else if (a > 150 && a < 210) tr("from behind", "von hinten") else if (a < 180) tr("from the right", "von rechts") else tr("from the left", "von links") }
/** One area on the way: from and to in miles after the start. */
class Pass(val a: Area, val from: Double, var to: Double, val side: String? = null)
/** What the way leads through, in order. The zone between two lanes only counts at an end, a mere corner only where asking is needed. */
fun passes(way: List<Point>, areas: List<Area>): List<Pass> {
    val nm = long(way); val n = max(1, ceil(nm / .05).toInt()); val out = ArrayList<Pass>()
    for (k in 0..n) { val d = nm * k / n; val p = along(way, d); for (a in areas) if (a.has(p.lat, p.lon)) { val o = out.findLast { it.a === a }; if (o != null && d - o.to < .5) o.to = d else out += Pass(a, d, d) } }
    return out.filter { it.a.kind in ASK || it.from == 0.0 || it.to == nm || it.a.kind != "zone" && it.to - it.from > .3 }.map { o -> val p = along(way, (o.from + o.to) / 2); Pass(o.a, o.from, o.to, o.a.flowAt(Point(p.lat, p.lon))?.let { side(p.head, it) }) }
}

// ---- compass ----
/** Where the phone points, 0 to 360 from the matrix' north (phone to east, north and up). Works flat (upper edge) and upright (back), also between. [turn]: how far the screen is turned. */
fun facing(m: FloatArray, turn: Int = 0): Double? { val u = sin(turn * DEG); val v = cos(turn * DEG); val x = m[0] * u + m[1] * v - m[2]; val y = m[3] * u + m[4] * v - m[5]; return if (hypot(x, y) < .2) null else (atan2(x, y) / DEG + 360) % 360 }
/** A part of the way from one direction to another, the short way round. */
fun swing(from: Double, to: Double, part: Double) = (from + (((to - from) % 360 + 540) % 360 - 180) * part + 360) % 360

// ---- route check ---- same rules and numbers as in core.js
const val SHALLOW = 10; private const val NEAR = 1.0; private const val HARD = 400.0
class Point(val lat: Double, val lon: Double)
fun miles(a: Point, b: Point) = miles(a.lat, a.lon, b.lat, b.lon)
/** A way round land and shallow water on a grid of about 500 m: water costs 1, close to a coast 2, land or less than 10 ft 400, lanes and restricted areas what TOLL says. So there is always a way,
 *  also out of a harbour that is narrower than the grid; what's left of it on land is reported by [voyage]. */
class Way(private val land: (Double, Double) -> Boolean, private val depth: (Double, Double) -> Int?, rings: List<Ring> = emptyList(), areas: List<Area> = emptyList(), rocks: List<Sign> = emptyList()) {
    private val s = 32.3; private val w = -121.02; private val ny = 488; private val nx = 674; private val dy = .005; private val dx = .006
    private val c = ByteArray(ny * nx); private val looks = arrayOf(.5 to .5, .1 to .1, .1 to .9, .9 to .1, .9 to .9)   // where a square is looked at
    init { for (g in rings) if (g.e - g.w < .01 && g.n - g.s < .01) { val j = floor(((g.s + g.n) / 2 - s) / dy).toInt(); val i = floor(((g.w + g.e) / 2 - w) / dx).toInt(); if (j in 0 until ny && i in 0 until nx) mark(j * nx + i, 2) } }   // rocks can lie between the points looked at
    private val toll = ByteArray(ny * nx) { 2 }
    init {
        fun put(j: Int, i: Int, t: Int) { if (j >= 0 && i >= 0 && j < ny && i < nx) toll[j * nx + i] = max(toll[j * nx + i].toInt(), t).toByte() }
        for (m in rocks) put(floor((m.lat - s) / dy).toInt(), floor((m.lon - w) / dx).toInt(), 8)   // squares with a rock or wreck cost four times as much
        for (a in areas) { val t = TOLL[a.kind] ?: continue
            if (t > 4) for (r in a.rings) for (i in 1 until r.x.size) { val n = ceil(max(abs(r.x[i] - r.x[i - 1]) / dx, abs(r.y[i] - r.y[i - 1]) / dy) * 4).toInt() + 1; for (q in 0..n) put(floor((r.y[i - 1] + (r.y[i] - r.y[i - 1]) * q / n - s) / dy).toInt(), floor((r.x[i - 1] + (r.x[i] - r.x[i - 1]) * q / n - w) / dx).toInt(), t) }
            var j = max(0, floor((a.s - s) / dy).toInt()); while (j < ny && s + j * dy <= a.n) {
                val y = s + (j + .5) * dy; val xs = ArrayList<Double>(); for (r in a.rings) for (i in 1 until r.x.size) if ((r.y[i - 1] > y) != (r.y[i] > y)) xs += (r.x[i] - r.x[i - 1]) * (y - r.y[i - 1]) / (r.y[i] - r.y[i - 1]) + r.x[i - 1]; xs.sort()
                for (n in 0 until xs.size - 1 step 2) { var i = max(0, ceil((xs[n] - w) / dx - .5).toInt()); while (i < nx && w + (i + .5) * dx < xs[n + 1]) put(j, i++, t) }
                j++ } }
    }
    private fun mark(k: Int, bit: Int) { c[k] = (c[k].toInt() or bit).toByte() }
    private fun blocked(j: Int, i: Int): Boolean {
        if (j < 0 || i < 0 || j >= ny || i >= nx) return false; val k = j * nx + i
        if (c[k].toInt() and 3 == 0) mark(k, if (looks.any { (y, x) -> val lat = s + (j + y) * dy; val lon = w + (i + x) * dx; land(lat, lon) || (depth(lat, lon) ?: SHALLOW) < SHALLOW }) 2 else 1)
        return c[k].toInt() and 2 != 0
    }
    private fun cost(j: Int, i: Int): Double {
        if (j < 0 || i < 0 || j >= ny || i >= nx) return HARD; val k = j * nx + i
        if (c[k].toInt() and 12 == 0) mark(k, if ((-2..2).any { y -> (-2..2).any { x -> blocked(j + y, i + x) } }) 8 else 4)
        return if (blocked(j, i)) HARD else (if (c[k].toInt() and 8 != 0) 2.0 else 1.0) * toll[k] / 2
    }
    /** Miles times cost along the straight line; stops counting above [most]. */
    private fun straight(a: Point, b: Point, most: Double = Double.MAX_VALUE): Double {
        val nm = miles(a, b); val n = max(1, ceil(nm / .15).toInt()); var sum = 0.0; var k = 0
        while (k < n && sum <= most) { val f = (k + .5) / n; sum += cost(floor((a.lat + (b.lat - a.lat) * f - s) / dy).toInt(), floor((a.lon + (b.lon - a.lon) * f - w) / dx).toInt()) * nm / n; k++ }
        return sum
    }
    /** The points of the way from a to b, both included. */
    fun find(a: Point, b: Point): List<Point> {
        fun at(p: Point) = floor((p.lat - s) / dy).toInt().coerceIn(0, ny - 1) * nx + floor((p.lon - w) / dx).toInt().coerceIn(0, nx - 1)
        val from = at(a); val to = at(b); val h = dy * 60; val v = dx * 60 * cos(33.5 * DEG); val tj = to / nx; val ti = to % nx
        val g = DoubleArray(ny * nx) { Double.MAX_VALUE }; val back = IntArray(ny * nx) { -1 }; val shut = BooleanArray(ny * nx); val q = Heap()
        fun left(j: Int, i: Int) = hypot((j - tj) * h, (i - ti) * v)
        g[from] = 0.0; q.push(left(from / nx, from % nx), from)
        while (q.n > 0) {
            val k = q.pop(); if (k == to) break; if (shut[k]) continue; shut[k] = true; val j = k / nx; val i = k % nx; val here = cost(j, i)
            for (y in -1..1) for (x in -1..1) { val jj = j + y; val ii = i + x; if (x == 0 && y == 0 || jj < 0 || ii < 0 || jj >= ny || ii >= nx) continue; val m = jj * nx + ii; if (shut[m]) continue
                // Between two squares by the corner: what's costly on either side counts in full.
                val e = if (x != 0 && y != 0) max(cost(jj, i), cost(j, ii)) else 0.0; val d = g[k] + hypot(y * h, x * v) * max(if (e >= STEEP) e else 0.0, (here + cost(jj, ii)) / 2); if (d < g[m]) { g[m] = d; back[m] = k; q.push(d + left(jj, ii), m) } }
        }
        val p = ArrayList<Point>(); p += b; var k = back[to]; while (k >= 0 && k != from) { p += Point(s + (k / nx + .5) * dy, w + (k % nx + .5) * dx); k = back[k] }; p += a; p.reverse()
        // Straight pieces as long as they cost hardly more than the steps they replace. The 3 is less than one look at land costs.
        val sum = DoubleArray(p.size); for (i in 1 until p.size) sum[i] = sum[i - 1] + straight(p[i - 1], p[i])
        val out = arrayListOf(p[0]); var i = 0
        while (i < p.size - 1) { var j = p.size - 1; while (j > i + 1) { val old = sum[j] - sum[i]; val most = old + min(3.0, .5 + old * .02); if (straight(p[i], p[j], most) <= most) break; j-- }; out += p[j]; i = j }
        return out
    }
}
private class Heap {
    var n = 0; private var k = DoubleArray(1024); private var v = IntArray(1024)
    fun push(key: Double, x: Int) { if (n == k.size) { k = k.copyOf(2 * n); v = v.copyOf(2 * n) }; var i = n++; while (i > 0) { val p = (i - 1) shr 1; if (k[p] <= key) break; k[i] = k[p]; v[i] = v[p]; i = p }; k[i] = key; v[i] = x }
    fun pop(): Int { val out = v[0]; n--; if (n > 0) { val key = k[n]; val x = v[n]; var i = 0; while (true) { var c = 2 * i + 1; if (c >= n) break; if (c + 1 < n && k[c + 1] < k[c]) c++; if (k[c] >= key) break; k[i] = k[c]; v[i] = v[c]; i = c }; k[i] = key; v[i] = x }; return out }
}
fun course(a: Point, b: Point) = (atan2((b.lon - a.lon) * cos((a.lat + b.lat) / 2 * DEG), b.lat - a.lat) / DEG + 360) % 360
fun long(way: List<Point>) = way.zipWithNext { a, b -> miles(a, b) }.sum()
/** One hour under way: where, which way the boat heads, miles and hours since the departure. */
class Stop(val lat: Double, val lon: Double, val head: Double, val nm: Double, val h: Double)
fun along(way: List<Point>, nm: Double, h: Double = 0.0): Stop {
    var left = nm
    for (i in 1 until way.size) { val a = way[i - 1]; val b = way[i]; val d = miles(a, b); if (left <= d || i == way.size - 1) { val f = if (d > 0) min(1.0, left / d) else 1.0; return Stop(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f, course(a, b), nm, h) }; left -= d }
    return Stop(way[0].lat, way[0].lon, 0.0, nm, h)
}
/** One stop for each hour under way and one for the arrival. */
fun stops(way: List<Point>, speed: Double): List<Stop> { val nm = long(way); val h = nm / speed; val out = ArrayList<Stop>(); var k = 0; while (k < h - .1) { out += along(way, k * speed, k.toDouble()); k++ }; out += along(way, nm, h); return out }
class Danger(val land: Double = 0.0, val shallow: Int? = null, val passes: List<Pass> = emptyList(), val rocks: List<Rock> = emptyList())
/** Land and shallow water more than a mile away from both ends. The harbours themselves are left to the chart. */
fun hazards(way: List<Point>, land: (Double, Double) -> Boolean, depth: (Double, Double) -> Int?, areas: List<Area> = emptyList(), rocks: List<Sign> = emptyList()): Danger {
    val nm = long(way); var on = 0.0; var least: Int? = null; var d = NEAR
    while (d <= nm - NEAR) { val p = along(way, d); if (land(p.lat, p.lon)) on += .1 else { val ft = depth(p.lat, p.lon); if (ft != null && ft < SHALLOW && (least == null || ft < least)) least = max(0, ft) }; d += .1 }
    return Danger(on, least, passes(way, areas), dangers(way, rocks))
}
/** How the wind comes in: 0 from ahead, 180 from behind. */
fun windAngle(head: Double, wdir: Double?) = wdir?.let { abs((it - head + 540) % 360 - 180) }
fun pointOfSail(a: Double?) = when { a == null -> ""; a < 40 -> tr("against the wind", "gegen den Wind"); a < 70 -> tr("close-hauled", "hart am Wind"); a < 110 -> tr("beam reach", "halber Wind"); a < 155 -> tr("broad reach", "Raumwind"); else -> tr("running", "vor dem Wind") }
class Leg(val s: Stop, val t: Long, val v: Hour, val rating: Rating, val day: Boolean) { val angle = windAngle(s.head, v.wdir); val level get() = rating.level }
class Voyage(val dep: Long, val arrive: Long, val rating: Rating, val legs: List<Leg>) {
    val level get() = rating.level
    private fun most(f: (Hour) -> Double?) = legs.mapNotNull { f(it.v) }.maxOrNull()
    val wind = most { it.wind }; val gust = most { it.gust }; val wave = most { it.wave }; val ahead = legs.count { (it.angle ?: 180.0) < 40 && (it.v.wind ?: 0.0) >= 5 }
}
private val ORDER = intArrayOf(2, 0, 1, 3)   // by level: good, then caution, then no rating, then bad
private fun dark(legs: List<Leg>): String {
    val d = legs.indexOfFirst { it.day }; if (d < 0) return tr("in the dark all the way", "die ganze Zeit im Dunkeln"); val n = legs.withIndex().indexOfFirst { (i, l) -> i > d && !l.day }
    val p = listOfNotNull(if (d > 0) tr("until ", "bis ") + clock(legs[d].t) else null, if (n > 0) tr("from ", "ab ") + clock(legs[n].t) else null); return if (p.isEmpty()) "" else tr("in the dark ", "im Dunkeln ") + p.joinToString(tr(" and ", " und "))
}
/** The whole trip for one departure. [at] gives the values and warnings there and then. */
fun voyage(list: List<Stop>, dep: Long, end: Long, at: (Stop, Long) -> Pair<Hour, List<Warning>>, limits: Limits, danger: Danger = Danger()): Voyage {
    val legs = list.map { s -> val t = dep + (s.h * HOUR).roundToLong(); val (v, w) = at(s, t); Leg(s, t, v, rate(v, w, limits), daylight(t, s.lat, s.lon)) }
    val arrive = legs.last().t; val worst = legs.reduce { a, b -> if (ORDER[b.level] > ORDER[a.level]) b else a }; val night = dark(legs); val why = ArrayList<String>(); var level = worst.level
    if (arrive > end) { why += tr("the forecast ends before you arrive", "die Vorhersage endet vor deiner Ankunft"); if (level != BAD) level = NONE }
    if (danger.land > .25) { why += tr("the way crosses land for ${Both.far(danger.land)}", "der Weg führt ${Both.far(danger.land)} über Land"); level = BAD }
    val ask = reasons(danger.passes.map { it.a }); if (ask.isNotEmpty()) { why += ask; if (level == GOOD) level = CARE }
    if (worst.level != GOOD && !(arrive > end && worst.level == NONE)) { val same = legs.filter { it.level == worst.level }; val a = clock(same[0].t); val b = clock(same.last().t); why += "${if (a == b) tr("at $a", "um $a") else tr("between $a and $b", "zwischen $a und $b")}: ${worst.rating.why.joinToString(", ")}" }
    if (danger.shallow != null) { why += tr("shallow water on the way, about ${Both.depth(danger.shallow.toDouble())}", "flaches Wasser unterwegs, etwa ${Both.depth(danger.shallow.toDouble())}"); if (level == GOOD) level = CARE }
    if (night.isNotEmpty()) { why += night; if (level == GOOD) level = CARE }
    if (why.isEmpty()) why += tr("wind, gusts and waves stay within your limits all the way", "Wind, Böen und Wellen bleiben den ganzen Weg in deinen Grenzen")
    return Voyage(dep, arrive, Rating(level, why), legs)
}
/** The best departure: good before caution before no rating before bad, then daylight, then close to the chosen time. */
fun best(slots: List<Slot>, t: Long): Slot = slots.minWith(compareBy({ ORDER[it.level] }, { !it.day }, { abs(it.t - t) }))
fun lasts(h: Double): String { val m = (h * 60).roundToInt(); return if (m < 60) "$m min" else "${m / 60} h" + if (m % 60 > 0) " ${m % 60} min" else "" }
/** A name for the heading: a tapped spot only has its position as a name. */
val Spot.short get() = if (name.first().isDigit()) tr("map spot", "Punkt auf der Karte") else name

// ---- navigation ---- same rules and numbers as in core.js
private const val BY = .1   // miles: this close, a corner or the destination counts as reached
class Turn(val nm: Double, val to: Double, val by: Double)
/** Where the boat is on the way and what to steer. [nm]: miles behind it, [left]: miles to go, [off]: miles beside the way, [right]: on its right side. */
class Guide(val i: Int, val off: Double, val right: Boolean, val aim: Point, val steer: Double, val turn: Turn?, val left: Double, val nm: Double, val arrived: Boolean)
fun guide(way: List<Point>, p: Point): Guide {
    class Foot(val i: Int, val at: Point, val off: Double, val right: Boolean)
    val k = cos(p.lat * DEG); val last = way.size - 1
    fun foot(i: Int): Foot {
        val a = way[i - 1]; val b = way[i]; val x = (b.lon - a.lon) * k; val y = b.lat - a.lat; val u = (p.lon - a.lon) * k; val v = p.lat - a.lat; val n = x * x + y * y; val f = if (n > 0) ((u * x + v * y) / n).coerceIn(0.0, 1.0) else 0.0
        return Foot(i, Point(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f), hypot(u - f * x, v - f * y) * 60, x * v - y * u < 0)
    }
    var at = foot(1); for (i in 2..last) { val f = foot(i); if (f.off < at.off) at = f }
    while (at.i < last && miles(p, way[at.i]) < BY) at = foot(at.i + 1)
    // Aims at the next corner, or back to the way when the boat is beside it. Never past the corner: that could be over land.
    val next = way[at.i]; val d = miles(at.at, next); val ahead = max(.5, 3 * at.off); val f = if (d > ahead) ahead / d else 1.0; val aim = Point(at.at.lat + (next.lat - at.at.lat) * f, at.at.lon + (next.lon - at.at.lon) * f)
    val rest = long(way.drop(at.i)); val turn = if (at.i < last) course(next, way[at.i + 1]).let { Turn(miles(p, next), it, bend(course(way[at.i - 1], next), it)) } else null
    return Guide(at.i, at.off, at.right, aim, course(p, aim), turn, miles(p, aim) + miles(aim, next) + rest, long(way) - d - rest, miles(p, way[last]) < BY)
}
/** Is there land on the straight line? The first steps don't count: at a dock the map is often a little off. */
fun crosses(a: Point, b: Point, land: (Double, Double) -> Boolean): Boolean { val nm = miles(a, b); var d = .1; while (d < nm) { if (land(a.lat + (b.lat - a.lat) * d / nm, a.lon + (b.lon - a.lon) * d / nm)) return true; d += .05 }; return false }
/** From one direction to another: -180 to 180, positive is to the right. */
fun bend(from: Double, to: Double) = ((to - from) % 360 + 540) % 360 - 180
/** What to know now, the most urgent first. [kn] and [cog]: speed and course made good, null when unknown. */
fun advice(g: Guide, kn: Double?, cog: Double?, passes: List<Pass> = emptyList(), rock: Pair<Sign, Double>? = null): List<String> {
    if (g.arrived) return listOf(tr("you have arrived", "du bist angekommen")); val out = ArrayList<String>(); val t = if (cog == null || kn == null || kn < 1) 0.0 else bend(cog, g.steer)
    fun way(d: Double) = if (d < 0) tr("left", "links") else tr("right", "rechts")
    rock?.let { (m, nm) -> out += m.text.split(':', '.')[0].let { tr("careful, ${it.lowercase()} ${Both.near(nm)} ${if (nm < .03) "away" else "ahead"}", "Vorsicht, $it, ${Both.near(nm)} ${if (nm < .03) "entfernt" else "voraus"}") } }
    if (abs(t) > 10) out += tr("turn ${(abs(t) / 5).roundToInt() * 5}° to the ${way(t)}", "${(abs(t) / 5).roundToInt() * 5}° nach ${way(t)} drehen")
    if (g.off > BY) out += "${Both.far(g.off)} " + if (g.right) tr("right of the route", "rechts der Route") else tr("left of the route", "links der Route")
    passes.firstOrNull { it.a.kind != "zone" && it.to > g.nm && it.from - g.nm < 1 }?.let { l -> out += "${if (l.from - g.nm < .05) tr("now in", "jetzt hier") else "in ${Both.far(l.from - g.nm)}"}: ${l.a.name}${l.side?.let { tr(", ships come $it", ", Schiffe kommen $it") } ?: ""}" }
    out += g.turn?.let { tr("in ${Both.far(it.nm)} turn ${way(it.by)} to ${it.to.roundToInt() % 360}°", "in ${Both.far(it.nm)} nach ${way(it.by)} auf ${it.to.roundToInt() % 360}°") } ?: tr("then straight to the destination", "dann geradeaus zum Ziel"); return out
}
/** Where the boat has been. [t] in seconds. A new point after 20 m; no line over a long gap. */
class Mark(val lat: Double, val lon: Double, val t: Int) { val x = mx(lon); val y = my(lat) }
fun moved(a: Mark?, p: Point, acc: Double = 0.0) = acc <= 50 && (a == null || miles(a.lat, a.lon, p.lat, p.lon) * 1852 > max(20.0, acc))
fun joined(a: Mark, b: Mark) = b.t - a.t < 600 || miles(a.lat, a.lon, b.lat, b.lon) < .3
/** A stretch of the red line without a pause of 3 hours; [parts] where there is no line over a gap. */
class Trip(val parts: List<List<Mark>>) {
    val from = parts.first().first().t; val to = parts.last().last().t; val nm = parts.sumOf { p -> p.zipWithNext { a, b -> miles(a.lat, a.lon, b.lat, b.lon) }.sum() }
    private val a get() = from * 1000L; private val b get() = to * 1000L
    val day: String get() = local(a).toLocalDate().toString()
    val title get() = "${dayText(a)}, ${clock(a)}–${if (dayText(a) == dayText(b)) "" else dayText(b) + ", "}${clock(b)}"
}
fun trips(marks: List<Mark>): List<Trip> { val out = ArrayList<Trip>(); var parts = ArrayList<ArrayList<Mark>>(); var last: Mark? = null
    fun end() { if (parts.sumOf { it.size } > 1) out += Trip(parts); parts = ArrayList() }
    for (m in marks) { val l = last; if (l != null && m.t - l.t >= 3 * 3600) end(); if (parts.isEmpty() || l == null || !joined(l, m)) parts += ArrayList<Mark>(); parts.last() += m; last = m }; end(); return out }
/** The file other programs read: https://www.topografix.com/GPX/1/1. Always with points in the numbers and the time in UTC. */
fun gpx(trips: List<Trip>) = buildString {
    fun n(x: Double) = String.format(Locale.US, "%.5f", x)
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Goodsail\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
    for (t in trips) { append("<trk><name>Goodsail ${t.day}</name>\n"); for (p in t.parts) { append("<trkseg>\n"); for (m in p) append("<trkpt lat=\"${n(m.lat)}\" lon=\"${n(m.lon)}\"><time>${java.time.Instant.ofEpochSecond(m.t.toLong())}</time></trkpt>\n"); append("</trkseg>\n") }; append("</trk>\n") }
    append("</gpx>\n")
}

/** A round length for the scale of the map, at most [most] long, in [n] parts. Under a tenth it's told in the small unit, of which [small] make one. */
class Length(val a: Double, val n: Int, private val small: Double) { fun name(unit: String, tiny: String) = if (a < .0999) "${r(a * small)} $tiny" else "${r(a, if (a < .999) 1 else 0)} $unit" }
fun nice(most: Double, small: Double): Length {
    val f = if (most < .1) small else 1.0; val p = 10.0.pow(floor(log10(most * f))); val k = most * f / p; val m = if (k >= 5) 5 else if (k >= 2) 2 else 1
    return Length(m * p / f, if (m == 2) 4 else 5, small)
}

// ---- map projection: the whole world is 0..1 ----
fun mx(lon: Double) = (lon + 180) / 360
fun my(lat: Double) = .5 - ln(tan(PI / 4 + lat * DEG / 2)) / (2 * PI)
fun lonOf(x: Double) = x * 360 - 180
fun latOf(y: Double) = atan(sinh(PI * (1 - 2 * y))) / DEG
const val W = -121.02; const val E = -116.98; const val S = 32.3; const val N = 34.74

/** A line or area in world units: 0 motorway, 1 trunk, 2 primary, 3 secondary road, 4 lake, 5 land, 6 country border. */
class Shape(val kind: Int, val p: DoubleArray) {
    var x0 = 9.0; var y0 = 9.0; var x1 = -9.0; var y1 = -9.0
    init { for (i in 0 until p.size / 2) { x0 = min(x0, p[2 * i]); x1 = max(x1, p[2 * i]); y0 = min(y0, p[2 * i + 1]); y1 = max(y1, p[2 * i + 1]) } }
}
/** The same line with fewer points, for a map seen from far away. Null when too little is left. */
fun Shape.thin(gap: Double): Shape? {
    val o = DoubleArray(p.size); var n = 0; val last = p.size / 2 - 1
    for (i in 0..last) if (i == 0 || i == last || abs(p[2 * i] - o[n - 2]) + abs(p[2 * i + 1] - o[n - 1]) >= gap) { o[n++] = p[2 * i]; o[n++] = p[2 * i + 1] }
    return if (n < (if (kind in 4..5) 6 else 4)) null else Shape(kind, o.copyOf(n))
}
fun inArea(lat: Double, lon: Double) = lat in S..N && lon in W..E
class Name(val name: String, val x: Double, val y: Double, val level: Int)
/** Reads roads.bin, see tools/build_detail.py. */
fun shapes(b: ByteArray): List<Shape> = ArrayList<Shape>().also { out -> steps(b) { k, p -> for (j in p.indices step 2) { p[j] = mx(p[j]); p[j + 1] = my(p[j + 1]) }; out += Shape(k, p) } }
/** The land as rings in degrees. */
fun rings(b: ByteArray): List<Ring> = ArrayList<Ring>().also { out -> steps(b) { _, p -> out += Ring(DoubleArray(p.size / 2) { p[2 * it] }, DoubleArray(p.size / 2) { p[2 * it + 1] }) } }
private fun steps(b: ByteArray, each: (Int, DoubleArray) -> Unit) {
    var i = 0
    fun step(): Int { var v = 0; var s = 0; while (true) { val x = b[i++].toInt(); v = v or ((x and 127) shl s); if (x >= 0) return (v ushr 1) xor -(v and 1); s += 7 } }
    while (i < b.size) {
        val k = b[i++].toInt(); var n = 0; var s = 0; while (true) { val x = b[i++].toInt(); n = n or ((x and 127) shl s); if (x >= 0) break; s += 7 }
        var x = 0; var y = 0; val p = DoubleArray(2 * n); for (j in 0 until n) { x += step(); y += step(); p[2 * j] = x / 1e5; p[2 * j + 1] = y / 1e5 }; each(k, p)
    }
}

/** Cuts a ring to a box (Sutherland-Hodgman). Points are x, y, x, y... */
fun clip(p: DoubleArray, n0: Int, x0: Double, y0: Double, x1: Double, y1: Double): DoubleArray {
    var a = p.copyOf(n0)
    for (side in 0..3) {
        val o = DoubleArray(a.size * 2 + 4); var m = 0; val n = a.size / 2; if (n == 0) return a
        fun d(x: Double, y: Double) = when (side) { 0 -> x - x0; 1 -> x1 - x; 2 -> y - y0; else -> y1 - y }
        var px = a[2 * n - 2]; var py = a[2 * n - 1]; var pd = d(px, py)
        for (i in 0 until n) { val x = a[2 * i]; val y = a[2 * i + 1]; val q = d(x, y)
            if ((q >= 0) != (pd >= 0)) { val f = pd / (pd - q); o[m++] = px + (x - px) * f; o[m++] = py + (y - py) * f }
            if (q >= 0) { o[m++] = x; o[m++] = y }
            px = x; py = y; pd = q }
        a = o.copyOf(m)
    }
    return a
}

/** What an entered server address can mean, the most likely first; empty when it isn't one. Unencrypted without being asked for only at home. */
fun addresses(entered: String): List<String> {
    val s = entered.trim().trimEnd('/'); val scheme = Regex("^([a-z]+)://", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)?.lowercase()
    if (scheme != null && scheme != "http" && scheme != "https") return emptyList()
    val rest = if (scheme != null) s.substring(scheme.length + 3) else s
    val host = Regex("^([A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?)(:\\d{1,5})?(/[A-Za-z0-9._~/-]*)?$").find(rest)?.groupValues?.get(1)?.lowercase() ?: return emptyList()
    if (scheme != null) return listOf("$scheme://$rest")
    val home = '.' !in host || Regex("^(10|127|192\\.168|172\\.(1[6-9]|2\\d|3[01])|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7]))\\.[0-9.]+$").matches(host) || listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".box").any { host.endsWith(it) }
    return if (home) listOf("http://$rest", "https://$rest") else listOf("https://$rest")
}

/** Makes the white places without a picture see-through: whole blocks of 8 x 8 first, then the white next to them. A few white roofs don't count. Same in app.js. */
fun cutWhite(px: IntArray, w: Int): Boolean {
    val h = px.size / w; fun white(c: Int, least: Int) = c ushr 24 != 0 && (c shr 16 and 255) >= least && (c shr 8 and 255) >= least && (c and 255) >= least
    val blocks = ArrayList<Int>()
    for (y in 0..h - 8 step 8) for (x in 0..w - 8 step 8) if ((0 until 64).all { white(px[(y + it / 8) * w + x + it % 8], 252) }) blocks += y * w + x
    if (blocks.size < 48) return false
    val todo = IntArray(px.size); var n = 0
    for (b in blocks) for (i in 0 until 64) { val p = b + i / 8 * w + i % 8; px[p] = 0; todo[n++] = p }
    while (n > 0) { val p = todo[--n]; val x = p % w; for (q in intArrayOf(if (x > 0) p - 1 else -1, if (x < w - 1) p + 1 else -1, p - w, p + w)) if (q >= 0 && q < px.size && white(px[q], 225)) { px[q] = 0; todo[n++] = q } }
    return true
}
