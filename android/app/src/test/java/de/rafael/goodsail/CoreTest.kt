package de.rafael.goodsail

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The same cases as tests/core.test.mjs: website and app have to agree. */
class CoreTest {
    private fun h(wind: Double? = 12.0, gust: Double? = 15.0, wave: Double? = 3.0, wper: Double? = 12.0, vis: Double? = 10.0) = Hour(wind, 0.0, gust, wave, wper, 0.0, vis, 0.0, 0.0)
    private fun w(e: String) = Warning("1", e, 0, 1, emptyList(), "")
    private fun l(x: Hour, vararg w: Warning, l: Limits = Limits()) = rate(x, w.toList(), l).level
    @Test fun rating() {
        assertEquals(GOOD, l(h())); assertEquals(BAD, l(h(wind = 22.0))); assertEquals(BAD, l(h(gust = 28.0))); assertEquals(BAD, l(h(wave = 7.0))); assertEquals(CARE, l(h(wind = 17.0))); assertEquals(CARE, l(h(wind = 3.0)))
        assertEquals(BAD, l(h(wave = 5.0, wper = 5.0))); assertEquals(BAD, l(h(vis = .3))); assertEquals(NONE, l(h(wave = null))); assertEquals(BAD, l(h(wave = null, wind = 30.0))); assertEquals(NONE, l(h(wind = null)))
        assertEquals(BAD, l(h(), w("Gale Warning"))); assertEquals(CARE, l(h(), w("Small Craft Advisory"))); assertEquals(CARE, l(h(), w("Gale Watch"))); assertEquals(BAD, l(h(), l = Limits(wind = 10.0)))
    }
    @Test fun units() { assertEquals("22 kn · 41 km/h", "${Both.speed(22.0)}"); assertEquals("7.0 ft · 2.1 m", "${Both.height(7.0)}"); assertEquals("68 °F · 20 °C", "${Both.temp(20.0)}"); assertEquals("34° 0.0′ N, 118° 30.0′ W", spotName(33.99999, -118.5)) }
    @Test fun file() {
        val j = """{"v":1,"made":"2026-12-25T00:00:00Z","start":"2026-12-25T00:00:00Z","hours":1,"lat0":32,"lon0":-120,"step":1,"ny":2,"nx":2,"fields":[{"name":"wind","scale":0.25},{"name":"wdir","scale":2}]}""".toByteArray()
        val b = ByteBuffer.allocate(4 + j.size + 8).order(ByteOrder.LITTLE_ENDIAN).putInt(j.size).put(j).put(byteArrayOf(40, 80, -1, -1, 175.toByte(), 5, -1, -1)).array(); val f = Forecast(b); val c = f.corners(32.5, -119.5)
        assertEquals(15.0, f.value("wind", 0, c)!!, 1e-9); val a = f.angle("wdir", 0, c)!!; assertTrue(a < .01 || a > 359.99); assertNull(f.corners(35.0, -119.0)); assertNull(f.value("wind", 5, c)); assertNull(f.value("wind", 0, f.corners(33.0, -120.0)))
        assertThrows(Exception::class.java) { Forecast(b.copyOf(b.size - 1)) }
    }
    @Test fun sunAndWindows() {
        fun d(s: String) = daylight(time(s), 33.9, -118.4)
        assertTrue(d("2026-12-25T20:00:00Z")); assertFalse(d("2026-12-25T14:40:00Z")); assertTrue(d("2026-12-25T15:10:00Z")); assertTrue(d("2026-12-26T00:40:00Z")); assertFalse(d("2026-12-26T01:05:00Z"))
        assertEquals(listOf(0L..3 * HOUR), windows(listOf(1, 1, 1, 2, 1, 1).mapIndexed { i, x -> Slot(i * HOUR, h(), x, true) }))
    }
    @Test fun tide() { val x = Harbour("", 0.0, 0.0, listOf(Water(0, 0.0, false), Water(6 * HOUR, 6.0, true))).at(3 * HOUR)!!; assertEquals(3.0, x.now, 1e-9); assertTrue(x.rising) }
    @Test fun projectionAndClip() {
        assertEquals(33.5, latOf(my(33.5)), 1e-9); assertEquals(-118.0, lonOf(mx(-118.0)), 1e-9)
        val o = clip(doubleArrayOf(-5.0, -5.0, 15.0, -5.0, 15.0, 15.0, -5.0, 15.0), 8, 0.0, 0.0, 10.0, 10.0); assertEquals(8, o.size); assertTrue(o.all { it == 0.0 || it == 10.0 }); assertEquals(0, clip(doubleArrayOf(20.0, 20.0, 30.0, 20.0, 30.0, 30.0), 6, 0.0, 0.0, 10.0, 10.0).size)
    }
    @Test fun alertsOnlyOnce() { val (n, k) = Alerts.fresh(setOf("a", "b"), setOf("b", "c")); assertEquals(setOf("a"), n); assertEquals(setOf("a", "b"), k) }
    @Test fun landIndex() {
        val rings = rings(java.io.File("src/main/assets/land.bin").readBytes()); assertEquals(581, rings.size)
        val t0 = System.nanoTime(); val x = LandIndex(rings); val t1 = System.nanoTime(); val q = java.util.Random(1); val p = List(4000) { if (it < 3000) -121.02 + q.nextDouble() * 4.04 to 32.3 + q.nextDouble() * 2.44 else -140 + q.nextDouble() * 60 to 5 + q.nextDouble() * 60 }
        val slow = p.map { (a, b) -> rings.count { it.has(a, b) } % 2 == 1 }; val t2 = System.nanoTime(); assertEquals(slow, p.map { (a, b) -> x.has(a, b) }); val t3 = System.nanoTime()
        println("land index: built in ${(t1 - t0) / 1000000} ms, 4000 points ${(t2 - t1) / 1000000} ms before, ${(t3 - t2) / 1000} µs now")
    }
    @Test fun roads() { val s = shapes(java.io.File("src/main/assets/roads.bin").readBytes()); assertTrue(s.size > 10000); assertTrue(s.all { it.kind in listOf(0, 1, 2, 3, 4, 6) && it.x0 > mx(-180.0) && it.x1 < mx(-34.0) && it.y0 > my(77.0) && it.y1 < my(-26.0) }) }

    // ---- route check ----
    private fun sea(areas: List<Area> = emptyList()): Triple<(Double, Double) -> Boolean, (Double, Double) -> Int?, Way> {
        fun ring(a: org.json.JSONArray) = Ring(DoubleArray(a.length()) { a.getJSONArray(it).getDouble(0) }, DoubleArray(a.length()) { a.getJSONArray(it).getDouble(1) })
        val dir = listOf("src/main/assets", "app/src/main/assets").map { java.io.File(it) }.first { java.io.File(it, "depth.bin").exists() }
        val rings = rings(java.io.File(dir, "land.bin").readBytes())
        val index = LandIndex(rings); val depth = Depth(java.io.File(dir, "depth.bin").readBytes()); val land = { a: Double, o: Double -> index.has(o, a) }; return Triple(land, depth::feet, Way(land, depth::feet, rings, areas))
    }
    private val zones by lazy { val dir = listOf("src/main/assets", "app/src/main/assets").map { java.io.File(it) }.first { java.io.File(it, "areas.json").exists() }; areas(java.io.File(dir, "areas.json").readText()) }
    private val Spot.p get() = Point(lat, lon)
    @Test fun wayRoundLand() {
        val (land, depth, w) = sea(); fun at(n: String) = PLACES.first { it.name == n }.p
        for (a in PLACES) for (b in PLACES) if (a != b) { val p = w.find(a.p, b.p); val h = hazards(p, land, depth); val n = "${a.name} to ${b.name}"; assertEquals(n, 0.0, h.land, 0.0); assertNull(n, h.shallow); assertTrue(n, long(p) < miles(a.p, b.p) * 1.6 + 1); assertEquals(a.lat, p[0].lat, 0.0); assertEquals(b.lat, p.last().lat, 0.0) }
        assertEquals(37.6, long(w.find(at("Marina del Rey"), at("Avalon"))), .3); assertEquals(54.2, long(w.find(at("Marina del Rey"), at("Dana Point"))), .5)
        assertTrue(hazards(listOf(at("Marina del Rey"), at("Dana Point")), land, depth).land > 3)
    }
    private val line = listOf(Point(33.0, -119.0), Point(33.5, -119.0))   // 30 miles north
    @Test fun stopsEveryHour() {
        val s = stops(line, 8.0); assertEquals(listOf("0.00", "1.00", "2.00", "3.00", "3.75"), s.map { r(it.h, 2) }); assertEquals(8.0, s[1].nm, 1e-9); assertEquals(33.2665, s[2].lat, 1e-3); assertEquals(0.0, s[0].head, 1e-9); assertEquals(33.5, s.last().lat, 1e-9)
        assertEquals(4, stops(line, 10.0).size); assertEquals(90.0, course(line[0], Point(33.0, -118.0)), 1e-9); assertEquals(20.0, windAngle(350.0, 10.0)!!, 1e-9); assertEquals(180.0, windAngle(0.0, 180.0)!!, 1e-9)
        assertEquals("against the wind", pointOfSail(20.0)); assertEquals("beam reach", pointOfSail(90.0)); assertEquals("running", pointOfSail(170.0))
    }
    @Test fun wholeTrip() {
        val s = stops(line, 10.0); val t = time("2026-12-26T18:00:00Z"); val far = t + 1_000_000_000
        fun go(dep: Long = t, end: Long = far, d: Danger = Danger(), f: (Double) -> Hour = { h() }) = voyage(s, dep, end, { x, _ -> f(x.h) to emptyList() }, Limits(), d)
        var v = go(); assertEquals(GOOD, v.level); assertEquals(v.legs.last().s.h * HOUR, (v.arrive - t).toDouble(), 1.0); assertEquals(4, v.ahead); assertEquals(12.0, v.wind!!, 0.0)
        v = go { if (it == 2.0) h(gust = 30.0) else h() }; assertEquals(BAD, v.level); assertEquals(listOf("at 12:00: gusts 30 kn · 56 km/h"), v.rating.why); assertEquals(30.0, v.gust!!, 0.0)
        v = go { if (it >= 1 && it < 3) h(wind = 18.0) else h() }; assertEquals(CARE, v.level); assertEquals(listOf("between 11:00 and 12:00: wind 18 kn · 33 km/h"), v.rating.why)
        assertEquals(NONE, go { if (it == 1.0) h(wave = null) else h() }.level); assertEquals(BAD, go { if (it == 1.0) h(wave = null) else if (it == 2.0) h(wind = 40.0) else h() }.level)
        v = go(end = t + HOUR); assertEquals(NONE, v.level); assertTrue("ends before" in v.rating.why[0]); assertEquals(BAD, go(d = Danger(2.0)).level); assertEquals(CARE, go(d = Danger(0.0, 6)).level)
        assertEquals(CARE to listOf("in the dark from 17:00"), go(time("2026-12-26T23:00:00Z")).let { it.level to it.rating.why }); assertEquals(listOf("in the dark until 07:00"), go(time("2026-12-26T14:00:00Z")).rating.why); assertEquals(listOf("in the dark all the way"), go(time("2026-12-26T06:00:00Z")).rating.why)
    }
    @Test fun bestDeparture() { val s = listOf(3 to true, 1 to false, 2 to true, 1 to true, 1 to true, 0 to true).mapIndexed { i, (l, d) -> Slot(i.toLong(), h(), l, d) }; assertEquals(3, best(s, 0).t); assertEquals(4, best(s, 5).t); assertEquals(2, best(listOf(s[0], s[2], s[5]), 5).t); assertEquals(5, best(listOf(s[0], s[5]), 0).t) }

    // ---- shipping lanes, restricted areas, compass ----
    @Test fun restrictedAreasAreLeftAlone() {
        val (land, depth, way) = sea(); val w = sea(zones).third; val ends = mapOf("San Miguel Island" to "limited", "San Clemente Island" to "closed", "San Nicolas Island" to "limited")
        fun at(a: Double, o: Double) = zones.filter { it.has(a, o) }
        fun p(n: String) = PLACES.first { it.name == n }.p
        assertEquals(listOf("Southbound shipping lane"), at(33.45, -118.17).map { it.name }); assertEquals(listOf("zone"), at(33.46, -118.13).map { it.kind }); assertEquals(listOf("prec"), at(33.65, -118.2).map { it.kind })
        assertEquals(listOf("closed"), at(32.95, -118.6).map { it.kind }); assertTrue(at(32.9, -118.47).isEmpty()); assertTrue(at(33.9, -118.6).isEmpty())
        val t0 = System.nanoTime(); var sum = 0L
        for (a in PLACES) for (b in PLACES) if (a != b) { val t = System.nanoTime(); val x = w.find(a.p, b.p); sum += System.nanoTime() - t; val h = hazards(x, land, depth, zones); val n = "${a.name} to ${b.name}"; assertEquals(n, 0.0, h.land, 0.0); assertNull(n, h.shallow); assertTrue(n, long(x) < long(way.find(a.p, b.p)) * 1.15)
            assertEquals(n, listOfNotNull(ends[a.name], ends[b.name]).sorted(), h.passes.map { it.a.kind }.filter { it in ASK }.sorted()) }
        println("ways round areas: ${sum / 380_000} µs each, ${(System.nanoTime() - t0) / 1_000_000} ms in all")
        assertEquals(listOf("North-westbound shipping lane" to "from the left", "South-eastbound shipping lane" to "from the right"), passes(w.find(p("Marina del Rey"), p("Avalon")), zones).map { it.a.name to it.side })
        assertEquals(listOf("South-eastbound shipping lane" to "from the left", "North-westbound shipping lane" to "from the right"), passes(w.find(p("Avalon"), p("Marina del Rey")), zones).map { it.a.name to it.side })
        val lane = zones.first { it.name == "North-westbound shipping lane" }; assertEquals(270.0, lane.flowAt(Point(33.64, -118.31))!!, 1.0); assertEquals(300.0, lane.flowAt(Point(33.9, -118.9))!!, 1.5); assertEquals(285.0, lane.flowAt(Point(34.3, -120.3))!!, 1.5)
        assertEquals(listOf("from the right", "from the left", "from ahead", "from behind"), listOf(side(0.0, 270.0), side(0.0, 90.0), side(90.0, 270.0), side(90.0, 90.0)))
    }
    @Test fun restrictedAreaMeansCaution() {
        fun a(k: String, n: String) = zones.first().let { Area(k, n, "", "", it.rings, emptyList(), null) }
        val s = stops(line, 10.0); val t = time("2026-12-26T18:00:00Z")
        fun go(vararg k: String) = voyage(s, t, t + 1_000_000_000, { _, _ -> h() to emptyList() }, Limits(), Danger(passes = k.mapIndexed { i, x -> Pass(a(x, "Area $i"), 0.0, 1.0) }))
        assertEquals(GOOD, go("lane", "prec", "note", "wide").level); go("closed", "limited", "limited").let { assertEquals(CARE, it.level); assertEquals(listOf("permission needed: Area 0", "ask first: Area 1, Area 2"), it.rating.why) }
        fun at(l: Int, k: String) = Rating(l, listOf("w")).there(listOf(a(k, "X"))).let { it.level to it.why }
        assertEquals(GOOD to listOf("w"), at(GOOD, "lane")); assertEquals(CARE to listOf("permission needed: X"), at(GOOD, "closed")); assertEquals(BAD to listOf("ask first: X", "w"), at(BAD, "limited"))
    }
    @Test fun compass() {
        // The same angles as on the website: alpha, beta, gamma to a matrix from the phone to east, north and up.
        fun m(al: Double, be: Double, ga: Double): FloatArray { val a = Math.sin(al * DEG); val c = Math.cos(al * DEG); val b = Math.sin(be * DEG); val d = Math.cos(be * DEG); val g = Math.sin(ga * DEG); val e = Math.cos(ga * DEG)
            return doubleArrayOf(c * e - a * b * g, -d * a, e * a * b + c * g, e * a + c * b * g, c * d, a * g - c * e * b, -d * g, b, d * e).map { it.toFloat() }.toFloatArray() }
        fun f(a: Double, b: Double, turn: Int = 0) = facing(m(a, b, 0.0), turn)!!
        fun like(a: Double, b: Double) = assertEquals(0.0, (b - a + 540) % 360 - 180, 1e-3)
        like(0.0, f(0.0, 0.0)); like(270.0, f(90.0, 0.0)); like(90.0, f(270.0, 45.0)); like(160.0, f(200.0, 90.0)); like(330.0, f(30.0, 60.0)); like(90.0, f(0.0, 0.0, 90)); like(270.0, f(0.0, 0.0, 270))
        like(0.0, swing(350.0, 10.0, .5)); like(5.0, swing(10.0, 350.0, .25)); like(180.0, swing(90.0, 180.0, 1.0))
    }

    // ---- navigation ----
    private val corner = listOf(Point(33.0, -119.0), Point(33.5, -119.0), Point(33.5, -118.4))   // 30 miles north, then 30 east
    @Test fun navigationAlongTheWay() {
        val all = long(corner); fun at(a: Double, o: Double) = guide(corner, Point(a, o))
        var g = at(33.1, -119.0); assertEquals(0.0, g.steer, 1e-6); assertEquals(0.0, g.off, 1e-6); assertEquals(6.0, g.nm, .02); assertEquals(all - 6, g.left, .02); assertEquals(24.0, g.turn!!.nm, .03); assertEquals(90.0, g.turn!!.by, .5); assertEquals(1, g.i); assertTrue(!g.arrived)
        g = at(33.1, -118.98); assertEquals(1.0, g.off, .01); assertTrue(g.right); assertEquals(341.5, g.steer, .5)
        g = at(33.1, -119.02); assertTrue(!g.right); assertEquals(18.5, g.steer, .5)
        g = at(33.499, -119.0); assertEquals(2, g.i); assertEquals(90.0, g.steer, 8.0); assertNull(g.turn); assertEquals(30.0, g.left, .1)
        g = at(33.45, -118.7); assertEquals(2, g.i); assertTrue(g.right); assertEquals(3.0, g.off, .01)
        g = at(33.5, -118.401); assertTrue(g.arrived); assertEquals(all, g.nm, .1); g = at(32.9, -119.0); assertEquals(0.0, g.nm, 1e-6); assertEquals(6.0, g.off, .01); assertEquals(0.0, g.steer, 1e-6)
        val wall = { a: Double, _: Double -> a > 33.2 && a < 33.21 }; assertTrue(crosses(corner[0], corner[1], wall)); assertTrue(!crosses(corner[1], corner[2], wall)); assertTrue(!crosses(Point(33.209, -119.0), corner[1], wall))
        assertEquals(20.0, bend(350.0, 10.0), 1e-9); assertEquals(-20.0, bend(10.0, 350.0), 1e-9)
    }
    @Test fun whatNavigationSays() {
        val g = guide(corner, Point(33.1, -119.0)); val a = zones.first().let { Area("lane", "Lane", "", "", it.rings, emptyList(), null) }
        fun lane(from: Double, to: Double) = listOf(Pass(a, from, to, "from the left"))
        assertEquals(listOf("in 24 nm · 44 km turn right to 90°"), advice(g, 5.0, 2.0)); assertEquals("turn 30° to the left", advice(g, 5.0, 31.0)[0]); assertEquals(1, advice(g, .4, 90.0).size); assertEquals(1, advice(g, null, null).size)
        assertEquals("in 0.5 nm · 0.9 km: Lane, ships come from the left", advice(g, 5.0, 0.0, lane(6.5, 7.5))[0]); assertEquals("now in: Lane, ships come from the left", advice(g, 5.0, 0.0, lane(5.0, 7.5))[0]); assertEquals(1, advice(g, 5.0, 0.0, lane(8.0, 9.0)).size)
        assertEquals("1.0 nm · 1.9 km right of the route", advice(guide(corner, Point(33.1, -118.98)), 5.0, 340.0)[0]); assertEquals(listOf("you have arrived"), advice(guide(corner, corner[2]), 5.0, 0.0))
    }
    @Test fun whereTheBoatHasBeen() {
        val a = Mark(33.0, -119.0, 1000)
        fun p(m: Double) = Point(33 + m / 111120, -119.0)
        assertTrue(moved(null, p(0.0))); assertTrue(!moved(a, p(10.0))); assertTrue(moved(a, p(30.0))); assertTrue(!moved(a, p(30.0), 40.0)); assertTrue(!moved(a, p(900.0), 80.0))
        assertTrue(joined(a, Mark(33.1, -119.0, 1500))); assertTrue(!joined(a, Mark(33.1, -119.0, 9000))); assertTrue(joined(a, Mark(33.001, -119.0, 9000)))
    }
    @Test fun redLineAsAFile() {
        val day = 1798300800; fun m(h: Double, lat: Double) = Mark(lat, -118.5, day + (h * 3600).toInt())   // 26 Dec 2026, 8:00 in California
        val list = trips(listOf(m(0.0, 33.0), m(.1, 33.01), m(1.0, 33.1), m(1.1, 33.11), m(9.0, 33.11), m(9.1, 33.12), m(30.0, 33.5)))
        assertEquals(listOf(listOf(2, 2), listOf(2)), list.map { t -> t.parts.map { it.size } }); assertEquals("2026-12-26", list[0].day); assertEquals("Sat, Dec 26, 08:00–09:06", list[0].title.replace("Sat 26 Dec", "Sat, Dec 26")); assertEquals(1.2, list[0].nm, .01)
        val x = gpx(list); assertEquals(2, Regex("<trk>").findAll(x).count()); assertEquals(3, Regex("<trkseg>").findAll(x).count()); assertTrue(x, "<trkpt lat=\"33.00000\" lon=\"-118.50000\"><time>2026-12-26T16:00:00Z</time></trkpt>" in x); assertTrue(trips(emptyList()).isEmpty())
        javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(x.byteInputStream())
    }
    @Test fun rocksOnTheWay() {
        fun rock(lat: Double, lon: Double) = Sign(9.0, lat, lon, "rock", "", "", listOf("Rock: dry at low tide.", ""), true)
        val list = listOf(rock(33.05, -118.001), rock(33.051, -118.0005), rock(33.1, -117.9), rock(33.15, -117.9985)); val r = dangers(listOf(Point(33.0, -118.0), Point(33.2, -118.0)), list)
        assertEquals(2, r.size); assertSame(list[1], r[0].sign); assertFalse(r[0].right); assertTrue(r[1].right); assertEquals(9.0, r[1].nm, .02); assertEquals(.0755, r[1].off, .002)
        val p = Point(33.046, -118.001); assertSame(list[0], ahead(p, 0.0, list)!!.first); assertNull(ahead(p, 180.0, list)); assertNull(ahead(p, null, list))
    }
    @Test fun theChartIsWhole() {
        val f = java.io.File("src/main/assets"); val c = Chart(java.io.File(f, "marks.json").readText(), java.io.File(f, "soundings.bin").readBytes())
        assertTrue(c.signs.size > 8000 && c.n > 40000 && c.dangers.size > 2000); assertTrue(c.signs.all { it.icon in c.icons }); assertTrue(c.signs.zipWithNext().all { (a, b) -> a.zoom <= b.zoom })
        val m = c.signs.first { it.icon == "safe" && it.name.startsWith("Newport Harbor") }; assertTrue(m.lit && "Mo(A)W 8s" in m.label); assertEquals(33.59, m.lat, .02)
    }

    // ---- saved sections of the chart ----
    private val harbour = Box(34.0, 33.93, -118.52, -118.42)
    @Test fun offers() {
        val coast = Box(33.8, 33.5, -118.4, -118.0); assertEquals(16, offer(harbour)!!.finest); assertTrue(offer(harbour)!!.count < 700); assertTrue(offer(coast)!!.finest in 14..15)
        assertNull(offer(Box(45.0, 25.0, -130.0, -110.0))); assertNull(offer(Box(34.7, 32.4, -121.0, -117.0)))
        for (b in listOf(harbour, coast)) offer(b)!!.let { o -> assertEquals(o.count, (6..o.finest).sumOf { tiles(b, it).size }); assertTrue(o.count <= MOST_TILES) }
    }
    @Test fun chartOfTheAppIsNotFetched() { assertTrue((6..12).all { tiles(harbour, it).isEmpty() }); assertFalse(tiles(harbour, 13).isEmpty()); assertFalse(tiles(Box(37.9, 37.7, -122.6, -122.3), 11).isEmpty()) }
    @Test fun tilesCoverTheBox() { val b = harbour; val t = tiles(b, 14); val n = 1 shl 14
        assertTrue(t.minOf { it.x } / n.toDouble() <= mx(b.w)); assertTrue((t.maxOf { it.x } + 1) / n.toDouble() >= mx(b.e)); assertTrue(t.minOf { it.y } / n.toDouble() <= my(b.n)); assertTrue((t.maxOf { it.y } + 1) / n.toDouble() >= my(b.s)) }
    @Test fun rulerNumbers() { assertEquals("610 ft · 190 m", Both.span(.1).toString()); assertEquals("1.50 nm · 2.78 km", Both.span(1.5).toString()); assertEquals("7.00 nm · 13.0 km", Both.span(7.0).toString()); assertEquals("26.4 nm · 48.9 km", Both.span(26.4).toString()) }
    @Test fun scaleOfTheMap() {
        fun mile(x: Double) = nice(x, 6076.12).name("nm", "ft")
        assertEquals("5 nm", mile(9.9)); assertEquals("200 nm", mile(260.0)); assertEquals("1 nm", mile(1.3)); assertEquals("0.2 nm", mile(.4)); assertEquals("0.1 nm", mile(.1)); assertEquals("500 ft", mile(.09)); assertEquals("50 m", nice(.07, 1000.0).name("km", "m")); assertEquals(5.0, nice(9.9, 1.0).a, 1e-9) }
    @Test fun serverAddresses() {
        assertEquals(listOf("https://sail.example.org"), addresses(" sail.example.org/ ")); assertEquals(listOf("http://192.168.1.20:8111", "https://192.168.1.20:8111"), addresses("192.168.1.20:8111"))
        assertEquals(listOf("http://pi:8111", "https://pi:8111"), addresses("pi:8111")); assertEquals(listOf("http://sail.example.org"), addresses("http://sail.example.org")); assertEquals(listOf("https://x.org/sail"), addresses("https://x.org/sail/"))
        assertEquals(listOf("https://172.40.0.1"), addresses("172.40.0.1")); for (s in listOf("", "ftp://x.org", "my server", "https://", "http://a b")) assertEquals(s, emptyList<String>(), addresses(s))
    }
    @Test fun whiteWithoutPicture() {
        val w = 64; val sea = 0xFF204060.toInt(); val white = -1; val px = IntArray(w * w) { if (it / w < 53) white else sea }; px[60 * w + 5] = white
        assertTrue(cutWhite(px, w)); assertEquals(0, px[0]); assertEquals(0, px[52 * w + 7]); assertEquals(sea, px[53 * w + 7]); assertEquals(white, px[60 * w + 5])
        val roof = IntArray(w * w) { if (it / w < 16 && it % w < 16) white else sea }; assertFalse(cutWhite(roof, w)); assertEquals(white, roof[0])
    }
}
