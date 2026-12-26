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
        val f = org.json.JSONObject(java.io.File("src/main/assets/map.json").readText()).getJSONObject("land").getJSONArray("features")
        val rings = List(f.length()) { f.getJSONObject(it).getJSONObject("geometry").getJSONArray("coordinates") }.flatMap { c -> List(c.length()) { c.getJSONArray(it).let { r -> Ring(DoubleArray(r.length()) { i -> r.getJSONArray(i).getDouble(0) }, DoubleArray(r.length()) { i -> r.getJSONArray(i).getDouble(1) }) } } }
        val t0 = System.nanoTime(); val x = LandIndex(rings); val t1 = System.nanoTime(); val q = java.util.Random(1); val p = List(4000) { if (it < 3000) -121.02 + q.nextDouble() * 4.04 to 32.3 + q.nextDouble() * 2.44 else -140 + q.nextDouble() * 60 to 5 + q.nextDouble() * 60 }
        val slow = p.map { (a, b) -> rings.count { it.has(a, b) } % 2 == 1 }; val t2 = System.nanoTime(); assertEquals(slow, p.map { (a, b) -> x.has(a, b) }); val t3 = System.nanoTime()
        println("land index: built in ${(t1 - t0) / 1000000} ms, 4000 points ${(t2 - t1) / 1000000} ms before, ${(t3 - t2) / 1000} µs now")
    }
    @Test fun roads() { val s = shapes(java.io.File("src/main/assets/roads.bin").readBytes()); assertTrue(s.size > 10000); assertTrue(s.all { it.kind in listOf(0, 1, 2, 3, 4, 6) && it.x0 > mx(-180.0) && it.x1 < mx(-34.0) && it.y0 > my(77.0) && it.y1 < my(-26.0) }) }

    // ---- route check ----
    private fun sea(): Triple<(Double, Double) -> Boolean, (Double, Double) -> Int?, Way> {
        fun ring(a: org.json.JSONArray) = Ring(DoubleArray(a.length()) { a.getJSONArray(it).getDouble(0) }, DoubleArray(a.length()) { a.getJSONArray(it).getDouble(1) })
        val dir = listOf("src/main/assets", "app/src/main/assets", "../server/static", "../../server/static").map { java.io.File(it) }.first { java.io.File(it, "depth.bin").exists() }
        val f = org.json.JSONObject(java.io.File(dir, "map.json").readText()).getJSONObject("land").getJSONArray("features"); val rings = List(f.length()) { f.getJSONObject(it).getJSONObject("geometry").getJSONArray("coordinates") }.flatMap { a -> List(a.length()) { ring(a.getJSONArray(it)) } }
        val index = LandIndex(rings); val depth = Depth(java.io.File(dir, "depth.bin").readBytes()); val land = { a: Double, o: Double -> index.has(o, a) }; return Triple(land, depth::feet, Way(land, depth::feet, rings))
    }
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
}
