package de.rafael.goodsail

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("goodsail", 0)
    fun get(c: Context, k: String, d: String): String = p(c).getString(k, d) ?: d
    fun set(c: Context, k: String, v: String?) = p(c).edit().putString(k, v).apply()
    fun on(c: Context, k: String) = get(c, k, "yes") == "yes"
    fun limits(c: Context) = Limits().let { d -> Limits(get(c, "wind", "").toDoubleOrNull() ?: d.wind, get(c, "gust", "").toDoubleOrNull() ?: d.gust, get(c, "wave", "").toDoubleOrNull() ?: d.wave) }
    fun spot(c: Context, k: String): Spot? = get(c, k, "").takeIf { it.isNotEmpty() }?.let { JSONObject(it) }?.let { Spot(it.getString("name"), it.getDouble("lat"), it.getDouble("lon")) }
    fun spot(c: Context, k: String, s: Spot?) = set(c, k, s?.let { JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon).toString() })
    fun home(c: Context) = spot(c, "home")
    fun home(c: Context, s: Spot) = spot(c, "home", s)
}

private const val FAR_GAP = 8e-6   // about one dot of the screen at zoom 7.5
/** What's in the app itself: coast, warning zones, depths. */
class Geo(c: Context) {
    val land: List<Ring>; val zones: List<Zone>; val depth: Depth; val coast: List<Shape>; val roads: List<Shape>; val coastFar: List<Shape>; val roadsFar: List<Shape>; val names: List<Name>; val areas: List<Area>
    /** The sea chart takes a moment to read, so the map doesn't wait for it. */
    private val reading = java.util.concurrent.FutureTask { Chart(c.assets.open("marks.json").use { it.readBytes() }.decodeToString(), c.assets.open("soundings.bin").use { it.readBytes() }).also { waiting?.invoke() } }
    @Volatile var waiting: (() -> Unit)? = null
    val chart: Chart get() = reading.get(); val chartNow: Chart? get() = if (reading.isDone) reading.get() else null
    val lines: List<Shape> = shapes(c.assets.open("lines.bin").use { it.readBytes() }); val linesFar = lines.filter { it.kind >= 14 }.mapNotNull { it.thin(3e-6) }
    init { Thread(reading).start() }
    private val ground: LandIndex; private val zoneOf = HashMap<Long, List<String>>()
    init {
        fun ring(a: JSONArray) = Ring(DoubleArray(a.length()) { a.getJSONArray(it).getDouble(0) }, DoubleArray(a.length()) { a.getJSONArray(it).getDouble(1) })
        fun rings(a: JSONArray) = List(a.length()) { ring(a.getJSONArray(it)) }
        val m = JSONObject(c.assets.open("map.json").use { it.readBytes() }.decodeToString())
        fun features(k: String) = m.getJSONObject(k).getJSONArray("features").let { f -> List(f.length()) { f.getJSONObject(it) } }
        land = features("land").flatMap { rings(it.getJSONObject("geometry").getJSONArray("coordinates")) }
        ground = LandIndex(land)
        zones = features("zones").map { f -> val g = f.getJSONObject("geometry"); val k = g.getJSONArray("coordinates"); Zone(f.getJSONObject("properties").getString("id"), if (g.getString("type") == "Polygon") listOf(rings(k)) else List(k.length()) { rings(k.getJSONArray(it)) }) }
        coast = land.map { r -> Shape(5, DoubleArray(r.x.size * 2) { if (it % 2 == 0) mx(r.x[it / 2]) else my(r.y[it / 2]) }) }
        roads = shapes(c.assets.open("roads.bin").use { it.readBytes() })
        coastFar = coast.mapNotNull { it.thin(FAR_GAP) }; roadsFar = roads.filter { it.kind != 2 && it.kind != 3 }.mapNotNull { it.thin(FAR_GAP) }
        val own = PLACES.map { it.name }; val a = JSONArray(c.assets.open("names.json").use { it.readBytes() }.decodeToString())
        names = List(a.length()) { i -> a.getJSONArray(i).let { Name(it.getString(0), mx(it.getDouble(2)), my(it.getDouble(1)), it.getInt(3)) } }.filter { it.name !in own }
        areas = areas(c.assets.open("areas.json").use { it.readBytes() }.decodeToString())
        depth = Depth(c.assets.open("depth.bin").use { it.readBytes() })
    }
    private fun key(lat: Double, lon: Double) = Math.round(lat * 1e5) * 100_000_000L + Math.round(lon * 1e5)
    fun onLand(lat: Double, lon: Double) = ground.has(lon, lat)
    val way by lazy { Way(::onLand, depth::feet, land, areas, chart.dangers) }
    private val within = HashMap<Long, List<Area>>()
    @Synchronized fun areasAt(s: Spot) = within.getOrPut(key(s.lat, s.lon)) { areas.filter { it.has(s.lat, s.lon) } }
    @Synchronized fun zonesAt(s: Spot) = zoneOf.getOrPut(key(s.lat, s.lon)) { zones.filter { it.has(s.lon, s.lat) }.map { it.id } }
}

/** The route check: the way, its hours, and how every departure would be. */
class Plan(val key: String, val way: List<Point>, val danger: Danger, val list: List<Stop>, val slots: List<Slot>, val trip: (Long) -> Voyage) { val nm = long(way) }

/** The forecast and the rest. The saved copy is there at once, the network only makes it newer. */
object Store {
    var server = "https://sail.rmanhart.org"
    private val NAMES = listOf("forecast.bin", "obs.json", "warnings.json", "tides.json")
    @Volatile var fc: Forecast? = null; private set
    @Volatile var buoys = emptyList<Buoy>(); private set
    @Volatile var obsMade = 0L; private set
    @Volatile var warnings: List<Warning>? = null; private set
    @Volatile var warningsMade = 0L; private set
    @Volatile var tides = emptyList<Harbour>(); private set
    @Volatile var busy = false; private set
    @Volatile var failed = false; private set
    @Volatile var version = 0; private set
    private lateinit var made: Geo
    private var loaded = false
    private val work = Executors.newSingleThreadExecutor(); private val main = Handler(Looper.getMainLooper())
    val listeners = LinkedHashSet<() -> Unit>()

    @Synchronized fun geo(c: Context): Geo { if (!::made.isInitialized) made = Geo(c.applicationContext); return made }
    private fun dir(c: Context) = File(c.filesDir, "data").apply { mkdirs() }
    private fun tell() { main.post { listeners.toList().forEach { it() } } }

    private fun read(name: String, b: ByteArray) {
        when (name) {
            "forecast.bin" -> fc = Forecast(b)
            "obs.json" -> { val j = JSONObject(b.decodeToString()); val a = j.getJSONArray("stations"); buoys = List(a.length()) { i -> a.getJSONObject(i).let { Buoy(it.getString("id"), it.getString("name"), it.getDouble("lat"), it.getDouble("lon"), time(it.getString("time")), it.num("wind"), it.num("wdir"), it.num("gust"), it.num("wave"), it.num("wper"), it.num("water")) } }; obsMade = time(j.getString("made")) }
            "warnings.json" -> { val j = JSONObject(b.decodeToString()); val a = j.getJSONArray("warnings"); warnings = List(a.length()) { i -> a.getJSONObject(i).let { w -> val z = w.getJSONArray("zones"); Warning(w.getString("id"), w.getString("event"), time(w.getString("from")), time(w.getString("to")), List(z.length()) { z.getString(it) }, listOf(w.str("text"), w.str("advice")).filter { it.isNotEmpty() }.joinToString("\n\n")) } }; warningsMade = time(j.getString("made")) }
            "tides.json" -> { val a = JSONObject(b.decodeToString()).getJSONArray("stations"); tides = List(a.length()) { i -> a.getJSONObject(i).let { s -> val h = s.getJSONArray("hl"); Harbour(s.getString("name"), s.getDouble("lat"), s.getDouble("lon"), List(h.length()) { k -> h.getJSONArray(k).let { Water(time(it.getString(0)), it.getDouble(1), it.getString(2).startsWith("H")) } }) } } }
        }
        version++
    }
    @Synchronized fun load(c: Context) {
        if (loaded) return; loaded = true
        for (n in NAMES) File(dir(c), n).takeIf { it.exists() }?.let { f -> try { read(n, f.readBytes()) } catch (_: Exception) { f.delete() } }
    }
    private fun fetch(path: String): ByteArray {
        val h = URL("$server/api/$path").openConnection() as HttpURLConnection
        try { h.connectTimeout = 15000; h.readTimeout = 45000; h.useCaches = false; h.setRequestProperty("User-Agent", "Goodsail"); if (h.responseCode != 200) throw java.io.IOException("Answer ${h.responseCode}"); return h.inputStream.use { it.readBytes() } } finally { h.disconnect() }
    }
    /** Runs in the calling thread. True when everything is as new as on the server. */
    @Synchronized fun refresh(c: Context): Boolean {
        load(c); busy = true; tell(); var ok = 0
        for (n in NAMES) try {
            // The forecast is the big one: only fetch it when there is a newer one.
            val have = fc; if (n != "forecast.bin" || have == null || JSONObject(fetch("forecast.json").decodeToString()).getString("made") != have.head.getString("made")) {
                val b = fetch(n); read(n, b); val t = File(dir(c), "$n.new"); t.writeBytes(b); if (!t.renameTo(File(dir(c), n))) t.delete()
            }
            ok++
        } catch (_: Exception) { /* keep the saved one */ }
        busy = false; failed = ok < NAMES.size; tell(); return !failed
    }
    fun update(c: Context) { val a = c.applicationContext; if (!busy) { busy = true; tell(); work.execute { refresh(a) } } }

    fun warningsAt(c: Context, s: Spot, t: Long? = null): List<Warning> { val z = geo(c).zonesAt(s); return warnings.orEmpty().filter { w -> w.zones.any { it in z } && (t == null || w.activeAt(t)) } }
    fun rating(c: Context, s: Spot, t: Long, l: Limits): Rating = fc?.let { rate(it.at(it.hour(t), s.lat, s.lon), warningsAt(c, s, t), l).there(geo(c).areasAt(s)) } ?: Rating(NONE, listOf("no forecast"))
    fun first(now: Long = System.currentTimeMillis()): Long { val f = fc ?: return 0; return if (now > f.end) f.start else maxOf(f.start, now / HOUR * HOUR) }
    fun hours(c: Context, s: Spot, l: Limits): List<Slot> { val f = fc ?: return emptyList(); return (first()..f.end step HOUR).map { Slot(it, f.at(f.hour(it), s.lat, s.lon), rating(c, s, it, l).level, daylight(it, s.lat, s.lon)) } }
    /** The forecast for the rest of a trip, leaving now. */
    fun ahead(c: Context, way: List<Point>, speed: Double, l: Limits, now: Long): Voyage? { val f = fc ?: return null; val z = geo(c).zones
        return voyage(stops(way, speed), now, f.end, { s, x -> val own = z.filter { it.has(s.lon, s.lat) }.map { it.id }; f.at(f.hour(x), s.lat, s.lon) to warnings.orEmpty().filter { w -> w.activeAt(x) && w.zones.any { it in own } } }, l) }
    /** Null without a forecast or when both ends are the same. [old] saves looking for the same way again. */
    fun plan(c: Context, a: Spot, b: Spot, speed: Double, l: Limits, old: Plan?): Plan? {
        val f = fc ?: return null; val g = geo(c); if (miles(a.lat, a.lon, b.lat, b.lon) < .3) return null
        val key = "${a.lat} ${a.lon} ${b.lat} ${b.lon}"; val same = old?.takeIf { it.key == key }; val way = same?.way ?: g.way.find(Point(a.lat, a.lon), Point(b.lat, b.lon)); val danger = same?.danger ?: hazards(way, g::onLand, g.depth::feet, g.areas, g.chart.dangers)
        val list = stops(way, speed); val warn = list.associateWith { s -> val z = g.zones.filter { it.has(s.lon, s.lat) }.map { it.id }; warnings.orEmpty().filter { w -> w.zones.any { it in z } } }
        val trip = { t: Long -> voyage(list, t, f.end, { s, x -> f.at(f.hour(x), s.lat, s.lon) to warn.getValue(s).filter { it.activeAt(x) } }, l, danger) }
        return Plan(key, way, danger, list, (first()..f.end step HOUR).map { Slot(it, f.at(f.hour(it), a.lat, a.lon), trip(it).level, daylight(it, a.lat, a.lon)) }, trip)
    }
}
