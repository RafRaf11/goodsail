package de.rafael.goodsail

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import java.util.concurrent.Executors
import kotlin.math.*

class Scale(val a: String, val b: String, val f: Double, val digits: Int, val steps: List<Pair<Double, Int>>) {
    fun colour(v: Double): Int { var i = steps.size - 1; while (i > 0 && v < steps[i].first) i--; return steps[i].second }
}
private fun steps(vararg s: Pair<Double, String>) = s.map { it.first to Color.parseColor(it.second) }
private val AIR = Scale("kn", "km/h", KMH, 0, steps(0.0 to "#CFE3F1", 5.0 to "#8CC5E3", 10.0 to "#4FB79F", 15.0 to "#A5C93D", 20.0 to "#F5C32C", 25.0 to "#EE8126", 30.0 to "#D7332E", 35.0 to "#8E2A83"))
val SCALES = mapOf("wind" to AIR, "gust" to AIR,
    "wave" to Scale("ft", "m", METRE, 1, steps(0.0 to "#D5E8F0", 2.0 to "#93C6DF", 4.0 to "#4E9FCF", 6.0 to "#4B77C1", 8.0 to "#6A4FB3", 10.0 to "#8E2A83", 13.0 to "#B01E4F")),
    "cur" to Scale("kn", "km/h", KMH, 1, steps(0.0 to "#DCE9E4", 0.3 to "#A8D5C2", 0.6 to "#62B69B", 1.0 to "#2D8F85", 1.5 to "#1F6480", 2.0 to "#2F3F78")))
val LAYERS get() = listOf("wind" to "Wind", "gust" to tr("Gusts", "Böen"), "wave" to tr("Waves", "Wellen"), "cur" to tr("Current", "Strömung"))
val BASES get() = listOf("simple" to tr("Simple", "Einfach"), "chart" to tr("Nautical", "Seekarte"), "photo" to tr("Satellite", "Satellit"))
val MARKS = listOf("–", "✓", "!", "✕")

// Roads by kind (motorway, trunk, primary, secondary) and names by level: from which zoom, how wide, which colour. Same in app.js.
private val ROAD_FROM = doubleArrayOf(5.0, 6.5, 8.6, 10.2); private val ROAD_WIDE = floatArrayOf(1.7f, 1.5f, 1.1f, .8f)
private val ROAD_LIGHT = arrayOf("#D08A3C", "#D6A35F", "#B3A88F", "#C3BAA5"); private val ROAD_DARK = arrayOf("#A97B3F", "#8C6B40", "#4F6785", "#40546E")
private val NAME_FROM = doubleArrayOf(5.0, 8.3, 9.3, 9.8, 11.2, 3.0, 5.6, 7.2, 99.0, 8.8); private val NAME_SIZE = floatArrayOf(14f, 13f, 12.5f, 12f, 11.5f, 13f, 12.5f, 12f, 0f, 10.5f)

private const val LABELS = 12.0   // from here on the satellite map has Esri's names and roads instead of the own ones, which also work without a connection
private const val FAR = 5.4   // further out, only the marked area is shown and not what is in it

/** The map: ground, colours for the chosen hour, arrows, buoys, places. Everything is drawn here, so it also works without a connection. */
@SuppressLint("ViewConstructor")
class Sea(c: Context, private val geo: Geo) : View(c) {
    companion object { var cx = 0.0; var cy = 0.0; var zoom = 0.0; var ruler: Ruler? = null }   // stays when the phone is turned
    var layer = "wind"; var base = "simple"; var time = 0L; var spot: Spot? = null; var me: Spot? = null; var levels: Map<String, Int> = emptyMap()
    var onTap: (Spot) -> Unit = {}; var onLeg: (Int) -> Unit = {}
    var routing = false; var ends = emptyList<Pair<String, Spot>>(); var way = emptyList<Point>(); var legs = emptyList<Leg>(); var leg = -1   // the route check
    var lanes = true; var marks = true; var needle: View? = null   // the arrow at the own position is a view of its own: turning it doesn't draw the map again
    var nav = false; var held = false; var trail = true   // navigation; the map was moved by hand; the red line
    var free = Rect(); var low = 0  // paddings covered by bars and the panel; height of the line about the data at the lower edge
    private val d = resources.displayMetrics.density; private val tiles = Tiles(c.applicationContext) { invalidate() }
    private val world get() = 256.0 * d * 2.0.pow(zoom)
    private fun sx(lon: Double) = ((mx(lon) - cx) * world + width / 2.0).toFloat()
    private fun sy(lat: Double) = ((my(lat) - cy) * world + height / 2.0).toFloat()

    override fun invalidate() { super.invalidate(); val m = me ?: return; needle?.let { it.translationX = sx(m.lon) - it.width / 2f; it.translationY = sy(m.lat) - it.height / 2f } }

    // ---- colours ----
    private val painter = Executors.newSingleThreadExecutor(); private var field: Bitmap? = null; private var wanted = ""
    fun paintField() {
        val f = Store.fc ?: return; val k = "$layer-$time-${Store.version}"; if (k == wanted) return; wanted = k
        val n = f.hour(time); val name = layer; val sc = SCALES.getValue(name)
        painter.execute {
            if (k != wanted) return@execute
            val w = 404; val y0 = my(N); val y1 = my(S); val h = (w * (y1 - y0) / (mx(E) - mx(W))).roundToInt(); val px = IntArray(w * h)
            for (y in 0 until h) { val lat = latOf(y0 + (y + .5) / h * (y1 - y0)); for (x in 0 until w) px[y * w + x] = f.value(name, n, f.corners(lat, W + (x + .5) / w * (E - W)))?.let(sc::colour) ?: 0 }
            val b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888); post { if (k == wanted) { field = b; invalidate() } }
        }
    }

    // ---- moving ----
    private val scroller = OverScroller(c); private var fx = 0; private var fy = 0
    // From Canada to the south of Mexico; the forecast covers the marked part of it.
    private val least get() = max(3.6, ln(max(width, 1) / d / 56.0) / ln(2.0))
    internal fun fling() = hold()   // for the pictures in the tests
    private val most get() = if (base == "photo") 21.0 else 15.5
    private fun hold() { zoom = zoom.coerceIn(least, most); cx = cx.coerceIn(mx(-136.0), mx(-84.0)); cy = cy.coerceIn(my(52.0), my(11.0)); invalidate() }
    private fun zoomAt(f: Double, x: Float, y: Float) { val a = (x - width / 2.0) / world; val b = (y - height / 2.0) / world; val z = zoom; zoom = (zoom + ln(f) / ln(2.0)).coerceIn(least, most); val g = 1 - 2.0.pow(z - zoom); cx += a * g; cy += b * g; hold() }
    private val pinch = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() { override fun onScale(g: ScaleGestureDetector): Boolean { zoomAt(g.scaleFactor.toDouble(), g.focusX, g.focusY); return true } })
    private val touch = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { scroller.forceFinished(true); return true }
        override fun onScroll(a: MotionEvent?, b: MotionEvent, x: Float, y: Float): Boolean { held = true; cx += x / world; cy += y / world; hold(); return true }
        override fun onFling(a: MotionEvent?, b: MotionEvent, x: Float, y: Float): Boolean { fx = 0; fy = 0; scroller.fling(0, 0, -x.toInt(), -y.toInt(), -20000, 20000, -20000, 20000); postInvalidateOnAnimation(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { zoomAt(2.0, e.x, e.y); return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { tap(e.x, e.y); return true }
    })
    @SuppressLint("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent): Boolean { if (pull(e)) return true; pinch.onTouchEvent(e); if (!pinch.isInProgress) touch.onTouchEvent(e); return true }
    override fun computeScroll() { if (scroller.computeScrollOffset()) { cx += (scroller.currX - fx) / world; cy += (scroller.currY - fy) / world; fx = scroller.currX; fy = scroller.currY; hold(); postInvalidateOnAnimation() } }
    fun fit() {
        if (width == 0) return; val w = width - free.left - free.right - 8 * d; val h = height - free.top - free.bottom - 8 * d
        zoom = ln(min(w / (mx(-117.0) - mx(-120.9)), max(h, 80 * d) / (my(32.4) - my(34.6))) / (256 * d)) / ln(2.0)
        cx = mx(-118.95) + (free.right - free.left) / 2 / world; cy = my(33.5) + (free.bottom - free.top) / 2 / world; hold()
    }
    fun go(s: Spot, least: Double = 9.0) { zoom = max(zoom, least); cx = mx(s.lon) + (free.right - free.left) / 2 / world; cy = my(s.lat) + (free.bottom - free.top) / 2 / world; hold() }
    /** What can be seen of the map between the bars. */
    fun box() = Box(latOf(cy + (free.top - height / 2.0) / world), latOf(cy + (height / 2.0 - free.bottom) / world), lonOf(cx + (free.left - width / 2.0) / world), lonOf(cx + (width / 2.0 - free.right) / world))
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); painter.shutdown(); tiles.close() }

    // ---- drawing ----
    init { geo.waiting = { post { invalidate() } } }
    private class Hit(val x: Float, val y: Float, val s: Spot, val leg: Int = -1)
    private val hits = ArrayList<Hit>()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pic = Paint(Paint.FILTER_BITMAP_FLAG); private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val ink = 0xFF0B1626.toInt(); private val halo = 0xE6FFFFFF.toInt()
    private var coast = Path(); private var coastFor = ""
    private var lakes = Path(); private val roads = Array(5) { FloatArray(4096) }; private val filled = IntArray(5); private var points = DoubleArray(4096)
    /** Coast, lakes and roads in screen points, cut to what's visible. */
    private fun coastPath(): Path {
        val k = "$base $cx $cy $zoom $width $height"; if (k == coastFor) return coast; coastFor = k; val m = 30.0 * d; val s = world; val ox = width / 2.0 - cx * s; val oy = height / 2.0 - cy * s
        fun seen(g: Shape) = g.x1 * s + ox > -m && g.x0 * s + ox < width + m && g.y1 * s + oy > -m && g.y0 * s + oy < height + m
        fun area(all: List<Shape>): Path { val p = Path().apply { fillType = Path.FillType.EVEN_ODD }
            for (g in all) {
                if (!seen(g)) continue; if (points.size < g.p.size) points = DoubleArray(g.p.size); val a = points; var n = 0; var lx = 1e9; var ly = 1e9
                var side = 0; var run = 0   // a point between others beyond the same edge changes nothing on the screen
                for (i in 0 until g.p.size / 2) { val x = g.p[2 * i] * s + ox; val y = g.p[2 * i + 1] * s + oy; if (abs(x - lx) + abs(y - ly) < 1.5) continue
                    val o = if (x < -m) 1 else if (x > width + m) 2 else if (y < -m) 3 else if (y > height + m) 4 else 0; run = if (o != 0 && o == side) run + 1 else 0; if (run > 1) { a[n - 2] = x; a[n - 1] = y } else { a[n++] = x; a[n++] = y }; side = o; lx = x; ly = y }
                if (n < 6) continue; val o = clip(a, n, -m, -m, width + m, height + m); if (o.size < 6) continue
                p.moveTo(o[0].toFloat(), o[1].toFloat()); for (i in 1 until o.size / 2) p.lineTo(o[2 * i].toFloat(), o[2 * i + 1].toFloat()); p.close()
            }
            return p }
        val far = zoom < 7.5; coast = area(if (far) geo.coastFar else geo.coast); filled.fill(0); if (base == "chart") { lakes = Path(); return coast }   // the satellite map needs the roads too
        lakes = area((if (far) geo.roadsFar else geo.roads).filter { it.kind == 4 })
        for (g in if (far) geo.roadsFar else geo.roads) {
            val c = if (g.kind == 6) 4 else g.kind; if (g.kind == 4 || c < 4 && zoom < ROAD_FROM[c] || !seen(g)) continue; var x0 = g.p[0] * s + ox; var y0 = g.p[1] * s + oy; val last = g.p.size / 2 - 1
            for (i in 1..last) { val x = g.p[2 * i] * s + ox; val y = g.p[2 * i + 1] * s + oy; if (i < last && abs(x - x0) + abs(y - y0) < 3) continue
                if (max(x, x0) > -m && min(x, x0) < width + m && max(y, y0) > -m && min(y, y0) < height + m) { if (filled[c] + 4 > roads[c].size) roads[c] = roads[c].copyOf(roads[c].size * 2); val r = roads[c]; var n = filled[c]; r[n++] = x0.toFloat(); r[n++] = y0.toFloat(); r[n++] = x.toFloat(); r[n++] = y.toFloat(); filled[c] = n }
                x0 = x; y0 = y }
        }
        return coast
    }
    private fun drawLand(g: Canvas, path: Path, dark: Boolean) {
        fill.color = Color.parseColor(if (dark) "#1D2B3D" else "#E9E4D8"); g.drawPath(path, fill); fill.color = Color.parseColor(if (dark) "#0F2036" else "#BFD6E6"); g.drawPath(lakes, fill)
        drawRoads(g, dark)
        line.color = Color.parseColor(if (dark) "#6F8AA8" else "#6B6658"); line.strokeWidth = d; g.drawPath(path, line)
    }
    private val road = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    /** Cities on land; the closer, the more. */
    private fun drawNames(g: Canvas, dark: Boolean) {
        val night = dark && base == "simple"; val s = world
        for (n in geo.names) {
            if (zoom < NAME_FROM[n.level] || base == "chart" && n.y < my(S) || base == "photo" && zoom >= LABELS) continue;   // the chart has its own, up to the Mexican border
            val x = ((n.x - cx) * s + width / 2.0).toFloat(); val y = ((n.y - cy) * s + height / 2.0).toFloat(); if (x < 0 || y < 0 || x > width || y > height) continue
            val sign = n.level == 9; text.textSize = NAME_SIZE[n.level] * d; text.textAlign = Paint.Align.CENTER; val w = text.measureText(n.name) + 8 * d; if (!room(x - w / 2, y - 9 * d, w, 18 * d)) continue; val b = y - (text.ascent() + text.descent()) / 2; text.style = Paint.Style.FILL
            if (sign) { fill.color = Color.parseColor(if (night) "#3A4C66" else "#FFFFFF"); g.drawRoundRect(x - w / 2, y - 8 * d, x + w / 2, y + 8 * d, 4 * d, 4 * d, fill); line.color = Color.parseColor(if (night) "#C79A55" else "#A8702A"); line.strokeWidth = d; g.drawRoundRect(x - w / 2, y - 8 * d, x + w / 2, y + 8 * d, 4 * d, 4 * d, line) }
            else { text.style = Paint.Style.STROKE; text.strokeWidth = 3 * d; text.strokeJoin = Paint.Join.ROUND; text.color = Color.parseColor(if (night) "#1D2B3D" else "#F6F3EC"); g.drawText(n.name, x, b, text); text.style = Paint.Style.FILL }
            text.color = Color.parseColor(if (night) "#C9D5E4" else "#3C3A33"); g.drawText(n.name, x, b, text)
        }
    }
    /** Roads and the border, on the simple map and from afar on the satellite one. */
    private fun drawRoads(g: Canvas, dark: Boolean) {
        val wide = (1 + (zoom - 8).coerceIn(0.0, 6.0) * .22).toFloat() * d; road.strokeCap = Paint.Cap.ROUND
        for (c in 3 downTo 0) { road.color = Color.parseColor(if (dark) ROAD_DARK[c] else ROAD_LIGHT[c]); road.strokeWidth = ROAD_WIDE[c] * wide; if (filled[c] > 0) g.drawLines(roads[c], 0, filled[c], road) }
        road.color = Color.parseColor(if (dark) "#8E9DB2" else "#8A8272"); road.strokeWidth = 1.4f * d; if (filled[4] > 0) g.drawLines(roads[4], 0, filled[4], road)
    }
    private fun drawTiles(g: Canvas, kind: String) {
        val photo = kind == "photo"   // sharper than the names, whose letters would get too small
        val z = (zoom + if (photo && d > 1.3f) 1.5 else if (photo || kind == "chart") .5 else .0).roundToInt().coerceIn(3, when (kind) { "photo" -> 20; "chart" -> 16; else -> 19 }); val n = 1 shl z; val s = world / n
        val x0 = floor((cx * world - width / 2.0) / s).toInt(); val x1 = floor((cx * world + width / 2.0) / s).toInt(); val y0 = floor((cy * world - height / 2.0) / s).toInt(); val y1 = floor((cy * world + height / 2.0) / s).toInt()
        for (y in y0..y1) for (x in x0..x1) {
            val l = x * s - cx * world + width / 2.0; val t = y * s - cy * world + height / 2.0; val to = RectF(l.toFloat(), t.toFloat(), (l + s).toFloat() + .6f, (t + s).toFloat() + .6f)
            for (up in 0..7) {   // until the sharp one is there, a part of a coarser one
                if (z - up < 3) break; val b = tiles.get(kind, z - up, x shr up, y shr up, up == 0 || up == 2 || photo && tiles.missing(kind, z - up + 1, x shr (up - 1), y shr (up - 1)) || kind == "chart" && (z - up in 6..12 && tiles.has(z - up, x shr up, y shr up) || Maps.has(z - up, x shr up, y shr up))) ?: continue
                val q = b.width.toFloat() / (1 shl up); val fx = (x and ((1 shl up) - 1)) * q; val fy = (y and ((1 shl up) - 1)) * q
                g.drawBitmap(b, Rect(fx.toInt(), fy.toInt(), ceil(fx + q).toInt(), ceil(fy + q).toInt()), to, pic); break
            }
        }
    }
    private val dashes = DashPathEffect(floatArrayOf(7 * d, 5 * d), 0f)
    private val taken = ArrayList<RectF>()
    private fun room(x: Float, y: Float, w: Float, h: Float): Boolean { val r = RectF(x, y, x + w, y + h); if (taken.any { RectF.intersects(it, r) }) return false; taken += r; return true }
    private fun write(g: Canvas, s: String, x: Float, y: Float, size: Float, al: Paint.Align) {
        text.textSize = size * d; text.textAlign = al; val b = y - (text.ascent() + text.descent()) / 2
        text.style = Paint.Style.STROKE; text.strokeWidth = 3.5f * d; text.strokeJoin = Paint.Join.ROUND; text.color = halo; g.drawText(s, x, b, text); text.style = Paint.Style.FILL; text.color = ink; g.drawText(s, x, b, text)
    }
    override fun onDraw(g: Canvas) {
        val dark = Palette.dark; hits.clear(); taken.clear()
        g.drawColor(Color.parseColor(if (dark) "#0F2036" else "#CFE0EC")); val path = coastPath()
        if (base != "simple") { drawLand(g, path, dark); drawTiles(g, base) }   // the simple map shows where there are no pictures
        if (base == "photo") if (zoom >= LABELS) { drawTiles(g, "streets"); drawTiles(g, "places") } else drawRoads(g, false)
        val veil = when (base) { "simple" -> 217; "chart" -> 97; else -> (128 * (15.5 - zoom) / 2.5).toInt().coerceIn(0, 128) }   // close by, the picture itself matters
        if (veil > 0) field?.let { b ->
            pic.alpha = veil; g.save(); if (base != "simple") g.clipOutPath(path)
            g.drawBitmap(b, null, RectF(sx(W), sy(N), sx(E), sy(S)), pic); g.restore(); pic.alpha = 255
        }
        if (base == "simple") drawLand(g, path, dark)
        if (marks && base != "chart") drawLines(g, dark || base == "photo")
        val edge = RectF(sx(W), sy(N), sx(E), sy(S)); val bright = if (dark && base == "simple") 0xFF4FD1C5.toInt() else 0xFF0B7A6F.toInt()
        line.color = halo; line.strokeWidth = 4 * d; if (base != "simple") g.drawRect(edge, line); line.color = bright; line.strokeWidth = 2 * d; line.pathEffect = dashes
        val m = 24 * d; val dash = 12 * d; fun near(v: Float) = if (v < -m) v + dash * floor((-m - v) / dash) else v   // only what can be seen: thousands of dashes outside take long
        if (RectF.intersects(edge, RectF(0f, 0f, width.toFloat(), height.toFloat()))) g.drawRect(near(edge.left), near(edge.top), min(edge.right, width + m), min(edge.bottom, height + m), line); line.pathEffect = null
        if (zoom < 7.4) { write(g, tr("Forecast area", "Vorhersagegebiet"), edge.centerX(), edge.top - 11 * d, 12.5f, Paint.Align.CENTER); taken += RectF(edge.centerX() - 46 * d, edge.top - 21 * d, edge.centerX() + 46 * d, edge.top) }
        if (zoom >= FAR && lanes && base != "chart") drawAreas(g, if (dark && base == "simple") 0xF08AD0 else 0xA81E80)   // the chart has its own
        if (zoom < FAR) { taken += edge; drawNames(g, dark); drawTrail(g); dot(g, dark); measures(g); return }
        val f = Store.fc ?: return measures(g); val n = f.hour(time)

        taken += RectF(free.left.toFloat(), edgeY - 17 * d, free.left + 170 * d, edgeY + 17 * d)
        // Places first: their names keep the arrows away.
        val seen = PLACES.map { Hit(sx(it.lon), sy(it.lat), it) }.filter { it.x > -20 * d && it.y > -20 * d && it.x < width + 20 * d && it.y < height + 20 * d }
        val main = setOf("Santa Barbara", "Marina del Rey", "Long Beach", "Dana Point", "San Diego", "Avalon", "Oceanside", "Santa Cruz Island"); val names = ArrayList<Triple<Hit, Float, Paint.Align>>()
        for (p in seen) taken += RectF(p.x - 11 * d, p.y - 11 * d, p.x + 11 * d, p.y + 11 * d)
        val hours = if (way.isEmpty()) emptyList() else keepClear()   // before the names, so that none covers an hour
        val chart = geo.chartNow; val late = if (chart == null) emptyList() else drawSigns(g, chart)
        text.textSize = 13 * d
        for (p in seen.sortedByDescending { it.s.name in main }) {
            if (zoom < 7.2 && p.s.name !in main) continue; val w = text.measureText(p.s.name) + 4 * d; val o = (if (p.s.name == spot?.name) 19 else 12) * d
            if (p.x + o + w < width && room(p.x + o, p.y - 9 * d, w, 18 * d)) names += Triple(p, p.x + o + 2 * d, Paint.Align.LEFT) else if (room(p.x - o - w, p.y - 9 * d, w, 18 * d)) names += Triple(p, p.x - o - 2 * d, Paint.Align.RIGHT)
        }
        val buoys = Store.buoys.map { it to Hit(sx(it.lon), sy(it.lat), Spot(it.name, it.lat, it.lon, it.id)) }.filter { (_, h) -> h.x > 0 && h.y > 0 && h.x < width && h.y < height && room(h.x - 7 * d, h.y - 7 * d, 14 * d, 14 * d) }

        drawNames(g, dark)

        val dir = when (layer) { "wave" -> "wvdir"; "cur" -> "cdir"; else -> "wdir" }; var step = .64; while (step / 360 * world > 52 * d) step /= 2
        val s0 = max(S, latOf(cy + height / 2.0 / world)); val n0 = min(N, latOf(cy - height / 2.0 / world)); val w0 = max(W, lonOf(cx - width / 2.0 / world)); val e0 = min(E, lonOf(cx + width / 2.0 / world))
        var j = ceil(s0 / (step * .85)).toInt()
        while (j * step * .85 <= n0) { var i = ceil(w0 / step).toInt()
            while (i * step <= e0) { val lat = j * step * .85; val lon = i * step + if (j and 1 == 1) step / 2 else 0.0; i++
                if (lon > e0 || geo.onLand(lat, lon)) continue
                val c = f.corners(lat, lon); val v = f.value(layer, n, c) ?: continue; val a = f.angle(dir, n, c) ?: continue; val x = sx(lon); val y = sy(lat); if (!room(x - 23 * d, y - 21 * d, 46 * d, 42 * d)) continue
                arrow(g, x, y, if (layer == "cur") a else a + 180); write(g, r(v, if (layer == "cur") 1 else 0), x, y, 13f, Paint.Align.CENTER) }
            j++ }
        if (chart != null) drawLate(g, chart, late)
        for ((_, h) in buoys) {
            val p = Path().apply { moveTo(h.x, h.y - 7 * d); lineTo(h.x + 7 * d, h.y); lineTo(h.x, h.y + 7 * d); lineTo(h.x - 7 * d, h.y); close() }
            fill.color = 0xFFFFC542.toInt(); g.drawPath(p, fill); line.color = ink; line.strokeWidth = 1.8f * d; g.drawPath(p, line); hits += h
        }
        for (p in seen) {
            val l = levels[p.s.name] ?: NONE; fill.color = intArrayOf(0xFF5A6778.toInt(), 0xFF147A4B.toInt(), 0xFFFFC542.toInt(), 0xFFB3261E.toInt())[l]; g.drawCircle(p.x, p.y, 9 * d, fill); line.color = Color.WHITE; line.strokeWidth = 2 * d; g.drawCircle(p.x, p.y, 9 * d, line)
            text.style = Paint.Style.FILL; text.textSize = 12 * d; text.textAlign = Paint.Align.CENTER; text.color = if (l == CARE) ink else Color.WHITE; g.drawText(MARKS[l], p.x, p.y - (text.ascent() + text.descent()) / 2, text); hits += p
        }
        if (way.isNotEmpty()) drawWay(g, hours); drawTrail(g); if (nav && way.size > 1) drawAim(g); for ((l, s) in ends) pin(g, sx(s.lon), sy(s.lat), l)
        for ((p, x, al) in names) write(g, p.s.name, x, p.y, 13f, al)
        dot(g, dark); measures(g)
    }
    // ---- the sea chart ---- same look as in app.js, which zooms one less
    private class Line(val from: Double, val kinds: IntRange, val light: String, val dark: String, val width: Float, val dash: FloatArray? = null) { var r = FloatArray(1024); var n = 0; val p = Path() }
    private val lines = listOf(Line(8.5, 20..99, "#6F93B8", "#7FA6CF", .7f), Line(10.0, 14..19, "#4E7BA8", "#8FB8E0", .9f), Line(10.5, 10..13, "#1D5C96", "#A9D0F5", 1.4f), Line(11.0, 1..1, "#A81E80", "#F08AD0", 1.3f, floatArrayOf(6.5f, 4f)), Line(12.0, 2..2, "#147A4B", "#5BC892", 1.2f, floatArrayOf(1.2f, 2.4f)), Line(12.0, 3..3, "#0B1626", "#E6EDF5", 1.2f, floatArrayOf(1.2f, 2.4f)),
        Line(11.5, 5..5, "#A81E80", "#F08AD0", 1f, floatArrayOf(2f, 2f, 6f, 2f)), Line(11.5, 8..8, "#A81E80", "#F08AD0", 1f, floatArrayOf(2f, 2f, 6f, 2f)), Line(12.0, 6..6, "#5A6778", "#B6C3D4", 1.2f, floatArrayOf(7f, 5f)), Line(11.0, 7..7, "#0B1626", "#E6EDF5", 1.2f, floatArrayOf(7f, 3.6f)))
    private val lineOf = IntArray(100) { k -> lines.indexOfFirst { k in it.kinds } }; private val dash = lines.map { l -> l.dash?.let { a -> DashPathEffect(FloatArray(a.size) { a[it] * d }, 0f) } }; private var linesFor = ""
    /** Depth lines and areas. */
    private fun drawLines(g: Canvas, dark: Boolean) {
        val k = "$cx $cy $zoom $width $height"; val s = world; val ox = width / 2.0 - cx * s; val oy = height / 2.0 - cy * s; val m = 20.0 * d
        if (k != linesFor) { linesFor = k; for (l in lines) { l.n = 0; l.p.rewind() }
            if (zoom >= lines[0].from) for (q in if (zoom < 10) geo.linesFar else geo.lines) {
                val l = lines.getOrNull(lineOf[q.kind.coerceAtMost(99)]) ?: continue; if (zoom < l.from || q.x1 * s + ox < -m || q.x0 * s + ox > width + m || q.y1 * s + oy < -m || q.y0 * s + oy > height + m) continue
                var x0 = q.p[0] * s + ox; var y0 = q.p[1] * s + oy; val last = q.p.size / 2 - 1; var open = false
                for (i in 1..last) { val x = q.p[2 * i] * s + ox; val y = q.p[2 * i + 1] * s + oy; if (i < last && abs(x - x0) + abs(y - y0) < 3) continue
                    if (max(x, x0) > -m && min(x, x0) < width + m && max(y, y0) > -m && min(y, y0) < height + m) {
                        if (l.dash != null) { if (!open) l.p.moveTo(x0.toFloat(), y0.toFloat()); l.p.lineTo(x.toFloat(), y.toFloat()); open = true }
                        else { if (l.n + 4 > l.r.size) l.r = l.r.copyOf(l.r.size * 2); l.r[l.n++] = x0.toFloat(); l.r[l.n++] = y0.toFloat(); l.r[l.n++] = x.toFloat(); l.r[l.n++] = y.toFloat() }
                    } else open = false
                    x0 = x; y0 = y }
            } }
        lines.forEachIndexed { i, l -> road.color = Color.parseColor(if (dark) l.dark else l.light); road.alpha = 204; road.strokeWidth = l.width * d; if (l.n > 0) g.drawLines(l.r, 0, l.n, road); if (!l.p.isEmpty) { road.pathEffect = dash[i]; road.strokeCap = Paint.Cap.BUTT; g.drawPath(l.p, road); road.pathEffect = null; road.strokeCap = Paint.Cap.ROUND } }
        road.alpha = 255
    }
    private class Late(val m: Sign, val x: Float, val y: Float, val words: Boolean)
    private val later = setOf("bed", "kelp", "landmark", "name", "rockunder"); private val tall = setOf("red", "green", "rg", "gr", "safe", "yellow", "white", "danger", "sign", "redday", "greenday")
    /** Buoys, lights, rocks and wrecks, from the zoom build_chart.py gave each. What matters comes before the arrows; the rest is handed back and takes the room that's left. */
    private fun drawSigns(g: Canvas, c: Chart): List<Late> {
        val show = marks && base != "chart"; if (!marks && base != "chart") return emptyList(); val out = ArrayList<Late>(); val s = world; val m = 20 * d
        for (q in c.signs) {
            if (q.zoom > zoom) break; val x = ((q.x - cx) * s + width / 2.0).toFloat(); if (x < -m || x > width + m) continue; val y = ((q.y - cy) * s + height / 2.0).toFloat(); if (y < -m || y > height + m) continue
            if (q.icon != "name") hits += Hit(x, if (q.icon in tall) y - 5 * d else y, Spot(q.title, q.lat, q.lon, null, q)); if (!show) continue
            if (q.icon in later) { out += Late(q, x, y, false); continue }
            symbol(g, c, q, x, y); taken += RectF(x - 8 * d, y - 11 * d, x + 8 * d, y + 8 * d); if (q.label.isNotEmpty() && (zoom >= 12.5 || q.icon == "light" && zoom >= 10.5)) out += Late(q, x, y, true)
        }
        return out
    }
    private fun symbol(g: Canvas, c: Chart, q: Sign, x: Float, y: Float) = c.picture(q.icon, q.lit, d).let { g.drawBitmap(it, x - it.width / 2f, y - it.height / 2f, null) }
    private val slanted = Typeface.create("sans-serif-medium", Typeface.ITALIC)
    private fun edged(g: Canvas, t: String, x: Float, y: Float, size: Float, colour: Int) { text.textSize = size * d; text.textAlign = Paint.Align.CENTER; val b = y - (text.ascent() + text.descent()) / 2; text.style = Paint.Style.STROKE; text.strokeWidth = 3 * d; text.strokeJoin = Paint.Join.ROUND; text.color = 0xD0FFFFFF.toInt(); g.drawText(t, x, b, text); text.style = Paint.Style.FILL; text.color = colour; g.drawText(t, x, b, text) }
    private fun drawLate(g: Canvas, c: Chart, all: List<Late>) {
        if (!marks || base == "chart") return; val normal = text.typeface; val s = world
        for (l in all) { val q = l.m; val x = l.x; val y = l.y
            if (l.words) { text.textSize = 11 * d; val w = text.measureText(q.label) + 4 * d; if (room(x + 10 * d, y - 14 * d, w, 14 * d)) write(g, q.label, x + 12 * d, y - 7 * d, 11f, Paint.Align.LEFT) else if (room(x - 10 * d - w, y - 14 * d, w, 14 * d)) write(g, q.label, x - 12 * d, y - 7 * d, 11f, Paint.Align.RIGHT) }
            else if (q.icon == "name" || q.icon == "bed") { val t = q.label.ifEmpty { q.name }; val size = if (q.icon == "bed") 10f else 12f; text.typeface = slanted; text.textSize = size * d; val w = text.measureText(t) + 6 * d; if (room(x - w / 2, y - 8 * d, w, 16 * d)) edged(g, t, x, y, size, if (q.icon == "bed") 0xFF6A4A1E.toInt() else 0xFF274B70.toInt()); text.typeface = normal }
            else if (room(x - 7 * d, y - 7 * d, 14 * d, 14 * d)) symbol(g, c, q, x, y) }
        for (i in 0 until c.n) {   // feet above, metres below
            if (c.zoom[i] > zoom) break; val x = ((c.x[i] - cx) * s + width / 2.0).toFloat(); if (x < 0 || x > width) continue; val y = ((c.y[i] - cy) * s + height / 2.0).toFloat(); if (y < 0 || y > height || !room(x - 17 * d, y - 13 * d, 34 * d, 26 * d)) continue
            val m = c.metres[i].toDouble(); val colour = if (m < 5.5) 0xFF0F4C86.toInt() else 0xFF2F4A66.toInt(); edged(g, "${r(m / METRE)} ft", x, y - 5.5f * d, 11f, colour); edged(g, "${r(m, if (abs(m) < 20) 1 else 0)} m", x, y + 6 * d, 10f, colour)
        }
    }
    private val zone = Path(); private val dotted = DashPathEffect(floatArrayOf(1.5f * d, 4 * d), 0f); private val dashed = DashPathEffect(floatArrayOf(6 * d, 4 * d), 0f); private val bounds = DashPathEffect(floatArrayOf(9 * d, 5 * d), 0f)
    /** Shipping lanes and restricted areas in the magenta of nautical charts. Hatched: only with permission. Dashed: may be closed. Dotted: passing is fine. Same in app.js. */
    private fun drawAreas(g: Canvas, ink: Int) {
        val s = world; val ox = width / 2.0 - cx * s; val oy = height / 2.0 - cy * s; val m = 30.0 * d; val near = s / 360 / 60 / cos(33.5 * DEG) >= 4 * d
        fun ink(a: Double) = ink or ((a * 255).toInt() shl 24)
        for (a in geo.areas) {
            if (a.kind == "wide" || !near && (a.kind == "rig" || a.kind == "note")) continue; val x0 = sx(a.w); val x1 = sx(a.e); val y0 = sy(a.n); val y1 = sy(a.s); if (x1 < 0 || y1 < 0 || x0 > width || y0 > height) continue
            if (a.kind == "rig") { val x = sx(a.at!!.lon); val y = sy(a.at.lat); fill.color = this.ink; g.drawRect(x - 4 * d, y - 4 * d, x + 4 * d, y + 4 * d, fill); line.color = Color.WHITE; line.strokeWidth = 1.5f * d; g.drawRect(x - 4 * d, y - 4 * d, x + 4 * d, y + 4 * d, line); continue }
            zone.rewind(); zone.fillType = Path.FillType.EVEN_ODD
            for (q in a.shapes) { if (points.size < q.p.size) points = DoubleArray(q.p.size); for (i in 0 until q.p.size / 2) { points[2 * i] = q.p[2 * i] * s + ox; points[2 * i + 1] = q.p[2 * i + 1] * s + oy }
                val o = clip(points, q.p.size, -m, -m, width + m, height + m); if (o.size < 6) continue; zone.moveTo(o[0].toFloat(), o[1].toFloat()); for (i in 1 until o.size / 2) zone.lineTo(o[2 * i].toFloat(), o[2 * i + 1].toFloat()); zone.close() }
            val tint = when (a.kind) { "lane", "closed" -> .12; "zone" -> .3; "prec" -> .1; else -> 0.0 }; if (tint > 0) { fill.color = ink(tint); g.drawPath(zone, fill) }
            if (a.kind != "zone" && (near || a.kind in ASK)) { line.color = ink(.9); line.strokeCap = Paint.Cap.BUTT; line.strokeWidth = (if (a.kind == "closed") 1.8f else 1.3f) * d; line.pathEffect = when (a.kind) { "closed" -> null; "note" -> dotted; "limited" -> dashed; else -> bounds }; g.drawPath(zone, line); line.pathEffect = null; line.strokeCap = Paint.Cap.ROUND }
            if (a.kind == "closed") {
                g.save(); g.clipPath(zone); val top = max(0f, y0); val h = min(height.toFloat(), y1) - top; val gap = 9 * d; line.color = ink(.6); line.strokeWidth = d
                var x = floor((max(0f, x0) - h) / gap) * gap; while (x < min(width.toFloat(), x1)) { g.drawLine(x, top + h, x + h, top, line); x += gap }; g.restore()
            }
            if (near && a.flow.isNotEmpty()) {   // arrows the way the ships go
                line.color = ink(.9); line.strokeWidth = 2 * d; shape.rewind(); var left = 45f * d
                for ((p, q) in a.flow.zipWithNext()) { val px = sx(p.lon); val py = sy(p.lat); val n = hypot(sx(q.lon) - px, sy(q.lat) - py); val u = (sx(q.lon) - px) / n * d; val v = (sy(q.lat) - py) / n * d; var t = left
                    while (t < n) { val x = px + u / d * t; val y = py + v / d * t; if (x > -20 * d && y > -20 * d && x < width + 20 * d && y < height + 20 * d) { shape.moveTo(x - u * 11, y - v * 11); shape.lineTo(x + u * 11, y + v * 11); shape.moveTo(x + u * 5 - v * 4.5f, y + v * 5 + u * 4.5f); shape.lineTo(x + u * 11, y + v * 11); shape.lineTo(x + u * 5 + v * 4.5f, y + v * 5 - u * 4.5f) }; t += 110 * d }
                    left = t - n }
                g.drawPath(shape, line)
            }
        }
    }
    /** The own position and the chosen spot. */
    private fun dot(g: Canvas, dark: Boolean) {
        me?.let { fill.color = 0xFF1769E0.toInt(); val x = sx(it.lon); val y = sy(it.lat); g.drawCircle(x, y, 8 * d, fill); line.color = Color.WHITE; line.strokeWidth = 3 * d; g.drawCircle(x, y, 8 * d, line) }
        if (!routing) spot?.takeIf { zoom >= FAR || !inArea(it.lat, it.lon) }?.let { val x = sx(it.lon); val y = sy(it.lat); line.color = Color.WHITE; line.strokeWidth = 5 * d; g.drawCircle(x, y, 15 * d, line); line.color = if (dark && base == "simple") 0xFF0B7A6F.toInt() else ink; line.strokeWidth = 2.5f * d; g.drawCircle(x, y, 15 * d, line) }
    }
    // ---- the route ---- same look as in app.js
    /** Keeps the arrows off the line and says which hours have room for a mark. */
    private fun keepClear(): List<Hit> {
        val q = way.map { PointF(sx(it.lon), sy(it.lat)) }
        for ((a, b) in q.zipWithNext()) { val n = min(400, ceil(hypot(b.x - a.x, b.y - a.y) / (16 * d)).toInt()); for (k in 0..n) { val f = if (n > 0) k.toFloat() / n else 0f; val x = a.x + (b.x - a.x) * f; val y = a.y + (b.y - a.y) * f; if (x > -9 * d && y > -9 * d && x < width + 9 * d && y < height + 9 * d) taken += RectF(x - 6 * d, y - 6 * d, x + 6 * d, y + 6 * d) } }
        val out = ArrayList<Hit>(); val put = arrayListOf(q.first(), q.last())
        if (!nav) for (i in 1 until legs.size - 1) { val l = legs[i]; val x = sx(l.s.lon); val y = sy(l.s.lat); if (i == leg || put.none { hypot(it.x - x, it.y - y) < 24 * d }) { put += PointF(x, y); taken += RectF(x - 12 * d, y - 12 * d, x + 12 * d, y + 12 * d); out += Hit(x, y, Spot("", l.s.lat, l.s.lon), i) } }
        for (p in listOf(q.first(), q.last())) taken += RectF(p.x - 12 * d, p.y - 38 * d, p.x + 12 * d, p.y)
        return out
    }
    private val road2 = Path()
    private fun drawWay(g: Canvas, marks: List<Hit>) {
        road2.rewind(); way.forEachIndexed { i, p -> if (i == 0) road2.moveTo(sx(p.lon), sy(p.lat)) else road2.lineTo(sx(p.lon), sy(p.lat)) }
        line.color = Color.WHITE; line.strokeWidth = 7 * d; g.drawPath(road2, line); line.color = ink; line.strokeWidth = 3 * d; g.drawPath(road2, line)
        for (h in marks) { val l = legs[h.leg]; fill.color = intArrayOf(0xFF5A6778.toInt(), 0xFF147A4B.toInt(), 0xFFFFC542.toInt(), 0xFFB3261E.toInt())[l.level]; g.drawCircle(h.x, h.y, 10 * d, fill); line.color = Color.WHITE; line.strokeWidth = 2 * d; g.drawCircle(h.x, h.y, 10 * d, line)
            text.style = Paint.Style.FILL; text.textSize = 11 * d; text.textAlign = Paint.Align.CENTER; text.color = if (l.level == CARE) ink else Color.WHITE; g.drawText("${local(l.t).hour}", h.x, h.y - (text.ascent() + text.descent()) / 2, text); hits += h }
        legs.getOrNull(leg)?.let { val x = sx(it.s.lon); val y = sy(it.s.lat); line.color = Color.WHITE; line.strokeWidth = 6 * d; g.drawCircle(x, y, 16 * d, line); line.color = ink; line.strokeWidth = 3 * d; g.drawCircle(x, y, 16 * d, line) }
    }
    private val dots = DashPathEffect(floatArrayOf(2 * d, 9 * d), 0f)
    /** From the boat to where it should steer. */
    private fun drawAim(g: Canvas) {
        val m = me ?: return; val a = guide(way, Point(m.lat, m.lon)); if (a.arrived) return; val x = sx(a.aim.lon); val y = sy(a.aim.lat); road2.rewind(); val x0 = sx(m.lon); val y0 = sy(m.lat); val f = min(1f, 6000 * d / max(1f, hypot(x - x0, y - y0))); road2.moveTo(x0, y0); road2.lineTo(x0 + (x - x0) * f, y0 + (y - y0) * f)
        line.pathEffect = dots; line.color = Color.WHITE; line.strokeWidth = 8 * d; g.drawPath(road2, line); line.color = 0xFF1769E0.toInt(); line.strokeWidth = 4.5f * d; g.drawPath(road2, line); line.pathEffect = null
        fill.color = Color.WHITE; g.drawCircle(x, y, 7 * d, fill); line.strokeWidth = 4 * d; g.drawCircle(x, y, 7 * d, line)
    }
    /** Where the boat has been, in red. */
    private fun drawTrail(g: Canvas) {
        val p = Trail.marks; if (!trail || p.isEmpty()) return; val s = world; val ox = width / 2.0 - cx * s; val oy = height / 2.0 - cy * s; val m = 20 * d; road2.rewind(); var x0 = 0f; var y0 = 0f; var open = false
        fun out(x: Float, y: Float) = if (x < -m) 1 else if (x > width + m) 2 else if (y < -m) 3 else if (y > height + m) 4 else 0
        fun to(x: Float, y: Float) { val o = out(x, y); if (o != 0 && o == out(x0, y0)) open = false else { if (!open) road2.moveTo(x0, y0); road2.lineTo(x, y); open = true }; x0 = x; y0 = y }
        for (i in p.indices) { val x = (p[i].x * s + ox).toFloat(); val y = (p[i].y * s + oy).toFloat(); if (i == 0 || !joined(p[i - 1], p[i])) { x0 = x; y0 = y; open = false } else if (i == p.size - 1 || abs(x - x0) + abs(y - y0) >= 2 * d) to(x, y) }
        Nav.fix?.let { f -> me?.let { if (joined(p.last(), Mark(it.lat, it.lon, (f.t / 1000).toInt()))) to(sx(it.lon), sy(it.lat)) } }
        line.color = Color.WHITE; line.strokeWidth = 6 * d; g.drawPath(road2, line); line.color = 0xFFE0141E.toInt(); line.strokeWidth = 3.5f * d; g.drawPath(road2, line)
    }
    private fun pin(g: Canvas, x: Float, y: Float, letter: String) {
        val p = Path().apply { moveTo(x, y); lineTo(x - 8 * d, y - 19 * d); arcTo(RectF(x - 11 * d, y - 37 * d, x + 11 * d, y - 15 * d), 135f, 270f); close() }
        fill.color = 0xFF0B7A6F.toInt(); g.drawPath(p, fill); line.color = Color.WHITE; line.strokeWidth = 2 * d; g.drawPath(p, line)
        text.style = Paint.Style.FILL; text.textSize = 13 * d; text.textAlign = Paint.Align.CENTER; text.color = Color.WHITE; g.drawText(letter, x, y - 26 * d - (text.ascent() + text.descent()) / 2, text)
    }
    /** Shows the whole route between the bars, clear of the buttons at the right. */
    fun view() {
        if (width == 0 || way.isEmpty()) return; val x0 = mx(way.minOf { it.lon }); val x1 = mx(way.maxOf { it.lon }); val y0 = my(way.maxOf { it.lat }); val y1 = my(way.minOf { it.lat })
        val w = max(80 * d, width - free.left - free.right - 104 * d); val h = max(80 * d, height - free.top - free.bottom - 88 * d)
        zoom = (ln(min(w / max(1e-9, x1 - x0), h / max(1e-9, y1 - y0)) / (256 * d)) / ln(2.0)).coerceAtMost(11.0).coerceAtLeast(FAR)
        cx = (x0 + x1) / 2 + (free.right - free.left + 32 * d) / 2 / world; cy = (y0 + y1) / 2 + (free.bottom - free.top - 24 * d) / 2 / world; hold()
    }
    private val shape = Path()
    /** The number sits in the middle, tail and head stick out on both sides. */
    private fun arrow(g: Canvas, x: Float, y: Float, to: Double) {
        val u = (sin(to * DEG) * d).toFloat(); val v = (-cos(to * DEG) * d).toFloat(); shape.rewind()
        shape.moveTo(x - u * 21, y - v * 21); shape.lineTo(x - u * 10, y - v * 10); shape.moveTo(x + u * 10, y + v * 10); shape.lineTo(x + u * 19, y + v * 19)
        shape.moveTo(x + u * 14 - v * 6, y + v * 14 + u * 6); shape.lineTo(x + u * 22, y + v * 22); shape.lineTo(x + u * 14 + v * 6, y + v * 14 - u * 6)
        line.color = halo; line.strokeWidth = 5 * d; g.drawPath(shape, line); line.color = ink; line.strokeWidth = 2.4f * d; g.drawPath(shape, line)
    }
    // ---- the ruler ---- same as in app.js
    private var end = 0; private var gx = 0f; private var gy = 0f
    /** One end of the ruler is under the finger. */
    val grabbed get() = end != 0
    private fun at(x: Float, y: Float) = Point(latOf(cy + (y - height / 2.0) / world), lonOf(cx + (x - width / 2.0) / world))
    /** Lays the ruler on the map: from the own position if that can be seen, otherwise across the middle. */
    fun measure() {
        scroller.forceFinished(true)
        val x = free.left + (width - free.left - free.right) / 2f; val y = free.top + (height - free.top - free.bottom) / 2f; val m = me; val px = m?.let { sx(it.lon) } ?: -1f; val py = m?.let { sy(it.lat) } ?: -1f
        ruler = if (m != null && px > free.left && px < width - free.right && py > free.top && py < height - free.bottom) Ruler(Point(m.lat, m.lon), if (hypot(px - x, py - y) > 80 * d) at(x, y) else at(x, y - 110 * d), true) else Ruler(at(x - 90 * d, y), at(x + 90 * d, y), false)
        invalidate()
    }
    /** Moves an end while it's dragged; a second finger goes back to zooming. */
    private fun pull(e: MotionEvent): Boolean {
        val q = ruler; if (q == null) { end = 0; return false }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { val a = hypot(sx(q.a.lon) - e.x, sy(q.a.lat) - e.y); val b = hypot(sx(q.b.lon) - e.x, sy(q.b.lat) - e.y); end = if (min(a, b) > 32 * d) 0 else if (b <= a) 2 else 1
                if (end == 0) return false; scroller.forceFinished(true); val p = if (end == 1) q.a else q.b; gx = sx(p.lon) - e.x; gy = sy(p.lat) - e.y; return true }
            MotionEvent.ACTION_MOVE -> { if (end == 0) return false; val p = at(e.x + gx, e.y + gy); if (end == 2) q.b = p else { if (q.tied && hypot(sx(q.a.lon) - sx(p.lon), sy(q.a.lat) - sy(p.lat)) < 8 * d) return true; q.a = p; q.tied = false }; invalidate(); return true }
            MotionEvent.ACTION_POINTER_DOWN -> { end = 0; return false }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = end; end = 0; return was != 0 }
        }
        return end != 0
    }
    private fun measures(g: Canvas) { drawScale(g); drawRuler(g) }
    /** The scale at the lower edge, always there: nautical miles above the line, kilometres below it. */
    private val edgeY get() = height - free.bottom - low - 20 * d
    private fun drawScale(g: Canvas) {
        val mile = (world / 21600 / cos(latOf(cy + (free.top - free.bottom) / 2.0 / world) * DEG)).toFloat(); val x = free.left + 14 * d; val y = edgeY   // one nautical mile on the screen
        val top = nice(110.0 * d / mile, 6076.12); val under = nice(110.0 * d / mile * KMH, 1000.0); val a = (top.a * mile).toFloat(); val b = (under.a / KMH * mile).toFloat()
        shape.rewind(); shape.moveTo(x, y); shape.lineTo(x + max(a, b), y); for (i in 0..top.n) { shape.moveTo(x + a * i / top.n, y); shape.rLineTo(0f, -(if (i % top.n == 0) 7 else 4) * d) }; for (i in 0..under.n) { shape.moveTo(x + b * i / under.n, y); shape.rLineTo(0f, (if (i % under.n == 0) 7 else 4) * d) }
        line.color = halo; line.strokeWidth = 4.5f * d; g.drawPath(shape, line); line.color = ink; line.strokeWidth = 1.6f * d; g.drawPath(shape, line)
        write(g, top.name(tr("nm", "sm"), "ft"), x + a + 5 * d, y - 8 * d, 12f, Paint.Align.LEFT); write(g, under.name("km", "m"), x + b + 5 * d, y + 9 * d, 12f, Paint.Align.LEFT)
    }
    private fun drawRuler(g: Canvas) {
        val q = ruler ?: return; if (q.tied) me?.let { q.a = Point(it.lat, it.lon) }; val x0 = sx(q.a.lon); val y0 = sy(q.a.lat); val x1 = sx(q.b.lon); val y1 = sy(q.b.lat); val n = max(.01f, hypot(x1 - x0, y1 - y0)); val u = (x1 - x0) / n; val v = (y1 - y0) / n
        // The part that can be seen, or some spare; the line itself may be far longer.
        var s = 0f; var t = n; val m = 40 * d
        for ((p, w, size) in listOf(Triple(x0, u, width), Triple(y0, v, height))) { if (abs(w) < 1e-4f) { if (p < -m || p > size + m) t = -1f; continue }; val a = (-m - p) / w; val b = (size + m - p) / w; s = max(s, min(a, b)); t = min(t, max(a, b)) }
        if (t > s) { line.color = Color.WHITE; line.strokeWidth = 7 * d; g.drawLine(x0 + u * s, y0 + v * s, x0 + u * t, y0 + v * t, line); line.color = RULE; line.strokeWidth = 3 * d; g.drawLine(x0 + u * s, y0 + v * s, x0 + u * t, y0 + v * t, line) }
        for ((x, y) in if (q.tied) listOf(x1 to y1) else listOf(x0 to y0, x1 to y1)) { if (x < -m || y < -m || x > width + m || y > height + m) continue; fill.color = Color.WHITE; g.drawCircle(x, y, 12 * d, fill); line.color = RULE; line.strokeWidth = 3 * d; g.drawCircle(x, y, 10.5f * d, line); fill.color = RULE; g.drawCircle(x, y, 3 * d, fill) }
        // Beside the middle of what can be seen, always between the bars.
        val far = miles(q.a, q.b); val a = Both.span(far).toString(); val b = course(q.a, q.b).let { "${degrees(it)} ${sector(it)}" }; text.style = Paint.Style.FILL; text.textAlign = Paint.Align.CENTER; text.textSize = 15 * d; val w = max(text.measureText(a), text.measureText(b)) / 2 + 10 * d; val h = 22 * d
        val c = if (t > s) (max(s, 0f) + min(t, n)) / 2 else n / 2; val o = abs(v) * w + abs(u) * h + 14 * d
        fun keep(v: Float, a: Float, b: Float) = if (a > b) (a + b) / 2 else v.coerceIn(a, b)
        fun spot(side: Int) = PointF(x0 + u * c + v * side * o, y0 + v * c - u * side * o).let { p -> p to PointF(keep(p.x, free.left + w + 6 * d, width - free.right - w - 6 * d), keep(p.y, free.top + h + 8 * d, edgeY - h - 22 * d)) }
        val up = if (u >= 0) 1 else -1; val (x, y) = listOf(spot(up), spot(-up)).minByOrNull { (p, q) -> hypot(p.x - q.x, p.y - q.y) }!!.second.let { it.x to it.y }   // above the line, unless there is no room
        fill.color = Color.WHITE; g.drawRoundRect(x - w, y - h, x + w, y + h, 10 * d, 10 * d, fill); line.color = RULE; line.strokeWidth = 1.5f * d; g.drawRoundRect(x - w, y - h, x + w, y + h, 10 * d, 10 * d, line)
        text.color = ink; g.drawText(a, x, y - 4 * d, text); g.drawText(b, x, y + 15 * d, text)
    }
    private fun tap(x: Float, y: Float) {
        ruler?.let { q -> val p = at(x, y); if (!q.tied && hypot(sx(q.a.lon) - x, sy(q.a.lat) - y) < hypot(sx(q.b.lon) - x, sy(q.b.lat) - y)) q.a = p else q.b = p; return invalidate() }
        if (zoom < FAR && x > sx(W) - 12 * d && x < sx(E) + 12 * d && y > sy(N) - 24 * d && y < sy(S) + 12 * d) return fit()   // from far away the area is a button
        val h = hits.filter { hypot(it.x - x, it.y - y) < (if (it.s.mark == null) 26 else 18) * d && !(routing && it.s.mark != null) }.minByOrNull { hypot(it.x - x, it.y - y) }; if (h != null) return if (h.leg >= 0) onLeg(h.leg) else onTap(h.s)
        val lat = latOf(cy + (y - height / 2.0) / world); val lon = lonOf(cx + (x - width / 2.0) / world); onTap(Spot(spotName(lat, lon), lat, lon))
    }
}
private const val RULE = 0xFF6A2BD9.toInt()
/** Two ends; [tied] means the first one is the own position and goes with it. */
class Ruler(var a: Point, var b: Point, var tied: Boolean)
/** The arrow at the own position: where the phone points. It lies over the map and is only turned. */
class Needle(c: Context) : View(c) {
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeWidth = 3 * d }
    private val tip = Path().apply { val m = 50 * d; moveTo(m, m - 47 * d); lineTo(m + 9.5f * d, m - 18 * d); quadTo(m, m - 24 * d, m - 9.5f * d, m - 18 * d); close() }
    override fun onDraw(g: Canvas) { p.style = Paint.Style.FILL; p.color = 0xFF1769E0.toInt(); g.drawPath(tip, p); p.style = Paint.Style.STROKE; p.color = Color.WHITE; g.drawPath(tip, p) }
}
