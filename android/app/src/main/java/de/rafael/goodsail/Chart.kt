package de.rafael.goodsail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** What the sea chart shows: buoys, lights, rocks, wrecks, soundings. Made by tools/build_chart.py, same rules as in core.js. */
class Sign(val zoom: Double, val lat: Double, val lon: Double, icon: String, val name: String, val label: String, val texts: List<String>, val hit: Boolean) {
    val icon = icon.removeSuffix("*"); val lit = icon.endsWith("*"); val x = mx(lon); val y = my(lat); val text get() = if (Lang.german) texts[1].ifEmpty { texts[0] } else texts[0]
    val title get() = name.ifEmpty { text.split(':', '.', ',')[0] }
}
class Chart(json: String, b: ByteArray) {
    class Part(val fill: String, val line: String, val width: Float, val path: String)
    val made: String; val signs: List<Sign>; val icons: Map<String, List<Part>>; val dangers: List<Sign>
    val n = b.size / 7; val zoom = FloatArray(n); val x = DoubleArray(n); val y = DoubleArray(n); val metres = FloatArray(n)   // soundings, sorted by zoom
    init {
        val j = JSONObject(json); made = j.getString("made"); val t = j.getJSONArray("texts"); val texts = List(t.length()) { i -> t.getJSONArray(i).let { listOf(it.getString(0), it.getString(1)) } }; val m = j.getJSONArray("marks")
        signs = List(m.length()) { i -> m.getJSONArray(i).let { Sign(it.getDouble(0) + 1, it.getDouble(2), it.getDouble(1), it.getString(3), it.getString(4), it.getString(5), texts[it.getInt(6)], it.getInt(7) == 1) } }   // this map's zoom is one more than the website's
        val c = j.getJSONObject("icons"); icons = c.keys().asSequence().associateWith { k -> c.getJSONArray(k).let { a -> List(a.length()) { i -> a.getJSONArray(i).let { p: JSONArray -> Part(p.getString(0), p.getString(1), p.getDouble(2).toFloat(), p.getString(3)) } } } }
        dangers = signs.filter { it.hit && it.icon != "pile" }; val f = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) { zoom[i] = (f.get().toInt() and 255) / 8f + 1; x[i] = mx(-121.02 + (f.short.toInt() and 0xffff) / 65535.0 * 4.04); y[i] = my(32.3 + (f.short.toInt() and 0xffff) / 65535.0 * 2.45); metres[i] = f.short / 10f }
    }
    // Each symbol is drawn once and then used as a picture.
    private val pictures = HashMap<String, Bitmap>()
    fun picture(icon: String, lit: Boolean, d: Float): Bitmap = pictures.getOrPut("$icon $lit $d") {
        val s = ceil(HALF * 2 * d).toInt(); val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); val g = Canvas(b); g.translate(s / 2f, s / 2f); g.scale(d, d); val parts = (if (lit) icons["flare"].orEmpty() else emptyList()) + icons[icon].orEmpty()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE; color = 0xE6FFFFFF.toInt() }
        for (q in parts) { p.strokeWidth = q.width + 2.6f; g.drawPath(outline(q.path), p) }
        for (q in parts) { if (q.fill.isNotEmpty()) { p.style = Paint.Style.FILL; p.color = Color.parseColor(q.fill); g.drawPath(outline(q.path), p) }; if (q.line.isNotEmpty()) { p.style = Paint.Style.STROKE; p.color = Color.parseColor(q.line); p.strokeWidth = q.width; g.drawPath(outline(q.path), p) } }
        b
    }
    companion object {
        const val HALF = 22f   // half the size of a picture
        /** M L C Z as in SVG, O x y r is a circle. */
        fun outline(s: String) = Path().apply {
            for (m in Regex("([MLCZO])([^MLCZO]*)").findAll(s)) { val v = m.groupValues[2].trim().split(' ').filter { it.isNotEmpty() }.map { it.toFloat() }
                when (m.groupValues[1]) { "M" -> moveTo(v[0], v[1]); "L" -> lineTo(v[0], v[1]); "C" -> for (i in v.indices step 6) cubicTo(v[i], v[i + 1], v[i + 2], v[i + 3], v[i + 4], v[i + 5]); "O" -> addCircle(v[0], v[1], v[2], Path.Direction.CW); else -> close() } }
        }
    }
}
/** The symbols of the map with their meaning. */
val KEY get() = listOf("red" to tr("Keep on your right coming in", "Einlaufend rechts lassen"), "green" to tr("Keep on your left coming in", "Einlaufend links lassen"), "safe" to tr("Safe water, harbour approach", "Sicheres Wasser, Ansteuerung"), "yellow" to tr("Special mark", "Sonderzeichen"), "white" to tr("Warning or rule", "Warnung oder Vorschrift"), "redday" to tr("Red beacon", "Rote Bake"), "greenday" to tr("Green beacon", "Grüne Bake"), "light" to tr("Lighthouse", "Leuchtturm"), "lamp" to tr("Light", "Leuchtfeuer"), "rock" to tr("Rock", "Felsen"), "rockunder" to tr("Rock under water", "Felsen unter Wasser"), "wreck" to tr("Wreck", "Wrack"), "obstruction" to tr("Obstruction", "Hindernis"), "pile" to tr("Pile", "Pfahl"), "mooring" to tr("Mooring buoy", "Festmachertonne"), "anchor" to tr("Anchorage", "Ankerplatz"), "kelp" to tr("Kelp", "Seetang"), "bridge" to tr("Bridge or power line", "Brücke oder Stromleitung"))

private const val CLOSE = .1   // nm: closer than this to the way, a rock is worth a word
class Rock(val sign: Sign, val nm: Double, val off: Double, val right: Boolean)
/** Rocks, wrecks and obstructions close to the way, in the order one comes to them. Only the nearest within half a mile of way counts. */
fun dangers(way: List<Point>, all: List<Sign>): List<Rock> {
    val out = ArrayList<Rock>(); var done = 0.0
    for ((a, b) in way.zipWithNext()) {
        val k = cos(a.lat * DEG) * 60; val x = (b.lon - a.lon) * k; val y = (b.lat - a.lat) * 60; val l = hypot(x, y); if (l == 0.0) continue
        val s = min(a.lat, b.lat) - .01; val n = max(a.lat, b.lat) + .01; val w = min(a.lon, b.lon) - .01; val e = max(a.lon, b.lon) + .01
        for (m in all) {
            if (m.lat < s || m.lat > n || m.lon < w || m.lon > e) continue
            val u = (m.lon - a.lon) * k; val v = (m.lat - a.lat) * 60; val f = ((u * x + v * y) / (l * l)).coerceIn(0.0, 1.0); val off = hypot(u - f * x, v - f * y)
            if (off < CLOSE) out += Rock(m, done + f * l, off, u * y - v * x > 0)
        }
        done += l
    }
    val kept = ArrayList<Rock>(); for (o in out.sortedBy { it.off }) if (kept.none { abs(it.nm - o.nm) < .5 }) kept += o
    return kept.sortedBy { it.nm }
}
/** The nearest danger the boat is heading for: within half a mile and close to its course, or right beside it. */
fun ahead(p: Point, cog: Double?, all: List<Sign>): Pair<Sign, Double>? {
    var best: Pair<Sign, Double>? = null; val k = cos(p.lat * DEG) * 60; val c = (cog ?: 0.0) * DEG
    for (m in all) {
        val v = (m.lat - p.lat) * 60; if (abs(v) > .5) continue; val u = (m.lon - p.lon) * k; val nm = hypot(u, v); if (nm > .5 || best != null && nm >= best.second) continue
        val fore = u * sin(c) + v * cos(c); val side = abs(u * cos(c) - v * sin(c)); if (nm < .03 || cog != null && fore > 0 && side < .03 + nm * .08) best = m to nm
    }
    return best
}
