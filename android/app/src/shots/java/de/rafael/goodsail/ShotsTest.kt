package de.rafael.goodsail

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress

/** Draws the screens with real data saved in src/shots/data (not in the repository: curl the five /api files there). */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], qualifiers = "w360dp-h780dp-port-xxhdpi")
class ShotsTest {
    private val c get() = RuntimeEnvironment.getApplication() as Context
    private fun settle(n: Int = 25) { for (i in 0 until n) { Thread.sleep(60); shadowOf(Looper.getMainLooper()).idle() } }
    private fun shot(a: Activity, name: String) { val v = a.window.decorView; for (i in 0..1) { v.draw(Canvas(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888))); settle(if ("photo" in name) 90 else 25) }; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val t = System.nanoTime(); v.draw(Canvas(b)); println("$name drawn in ${(System.nanoTime() - t) / 1_000_000} ms"); File("build/shots").mkdirs(); File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun find(v: View, d: String): View? { if (v.contentDescription == d || (v as? android.widget.TextView)?.text?.toString() == d) return v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), d)?.let { return it }; return null }
    private fun all(theme: String) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", theme); Prefs.home(c, PLACES[3]); Sea.zoom = 0.0
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView; assertTrue(Store.fc != null); shot(m, "$theme-1map")
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        val sea = sea(root)!!; Sea.zoom = 9.6; sea.go(PLACES[6]); settle(5); shot(m, "$theme-2la"); Sea.zoom = 11.6; sea.go(PLACES[11]); settle(5); shot(m, "$theme-3sandiego")
        sea.base = "chart"; settle(20); shot(m, "$theme-4chart"); Sea.zoom = 9.0; sea.go(PLACES[12]); settle(20); shot(m, "$theme-4chartfar"); sea.base = "photo"; settle(90); shot(m, "$theme-4photo"); sea.base = "simple"; find(root, "Show more or less")!!.performClick(); settle(20); shot(m, "$theme-5open"); find(root, "Show more or less")!!.performClick(); settle(20); fun strip(v: View): Strip? = if (v is Strip) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { strip(v.getChildAt(it)) } else null
        Sea.zoom = 8.2; sea.go(PLACES[12]); find(root, "Waves")!!.performClick(); m.runOnUiThread { root.findFocus() }; strip(root)!!.let { it.progress = 28 }; settle(10); shot(m, "$theme-7waves")
        find(root, "Wind")!!.performClick(); Sea.zoom = 3.0; Sea.cx = mx(-112.0); Sea.cy = my(29.0); sea.fling(); settle(5); shot(m, "$theme-8far"); Sea.zoom = 6.0; Sea.cx = mx(-117.0); Sea.cy = my(31.0); sea.fling(); shot(m, "$theme-8mid"); Sea.zoom = 5.6; Sea.cx = mx(-123.0); Sea.cy = my(37.0); sea.base = "photo"; sea.fling(); shot(m, "$theme-8photo"); sea.base = "chart"; sea.fling(); shot(m, "$theme-8photochart")
        Sea.zoom = 6.0; Sea.cx = mx(-110.0); Sea.cy = my(24.0); sea.fling(); sea.onTap(Spot("Off Cabo", 22.5, -110.0)); shot(m, "$theme-8photocabo"); sea.base = "simple"
        a.pause().stop().destroy(); val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(4); shot(q.get(), "$theme-6settings"); q.pause().stop().destroy(); s.stop(0)
    }
    private fun way(theme: String) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", theme); Sea.zoom = 0.0
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView; fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        fun tap(d: String) { (find(root, d) ?: if (theme == "wide" && d == "Show more or less") return else error("no $d")).let { if (theme == "tall" && d == "Show more or less") return; it }.performClick(); settle(20) }; fun says() = println("$theme: " + listOf(Prefs.spot(c, "from")?.name, Prefs.spot(c, "to")?.name) + " " + texts(root).filter { it.length > 7 })
        val sea = sea(root)!!; sea.onTap(PLACES[3]); settle(4); if (find(root, "Route from here") == null) tap("Show more or less"); shot(m, "$theme-r1entry"); tap("Route from here"); says(); shot(m, "$theme-r2from"); tap("Show more or less"); sea.onTap(PLACES[8]); settle(8); says(); shot(m, "$theme-r3map")
        sea.onTap(PLACES[12]); settle(4); says(); tap("Show more or less"); shot(m, "$theme-r4panel"); fun scroll(v: View): android.widget.ScrollView? = if (v is android.widget.ScrollView) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { scroll(v.getChildAt(it)) } else null
        scroll(root)!!.scrollTo(0, 2400); settle(4); shot(m, "$theme-r5legs"); (find(root, "Boat speed in kn") as android.widget.EditText).setText("7"); settle(4); says(); tap("Show more or less"); sea.onLeg(3); settle(6); says(); shot(m, "$theme-r6leg"); tap("Close the route"); says(); a.pause().stop().destroy(); s.stop(0)
    }
    private fun texts(v: View): List<String> = if (v.visibility != View.VISIBLE) emptyList() else if (v is android.widget.TextView) listOf(v.text.toString()) else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
    private fun lanes(theme: String) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", theme); Sea.zoom = 0.0
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        val sea = sea(root)!!; val me = Spot("My position", 33.65, -118.2); sea.me = me; sea.needle!!.apply { visibility = View.VISIBLE; rotation = 60f }; Sea.zoom = 9.9; sea.go(me); sea.onTap(me); settle(8); shot(m, "$theme-l1here")
        find(root, "Show more or less")!!.performClick(); settle(25); scroll(root)!!.scrollTo(0, 400); settle(4); shot(m, "$theme-l2panel"); find(root, "Show more or less")!!.performClick(); settle(25)
        Sea.zoom = 9.4; sea.go(PLACES[18]); sea.onTap(PLACES[18]); settle(8); shot(m, "$theme-l3clemente"); Sea.zoom = 7.6; sea.go(PLACES[12]); settle(8); shot(m, "$theme-l4all"); sea.base = "photo"; Sea.zoom = 9.4; sea.go(PLACES[5]); settle(60); shot(m, "$theme-l5photo"); sea.base = "simple"
        sea.lanes = false; sea.invalidate(); settle(4); shot(m, "$theme-l6off"); a.pause().stop().destroy()
        val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(4); scroll(q.get().window.decorView)!!.scrollTo(0, 2600); settle(4); shot(q.get(), "$theme-l7settings"); q.pause().stop().destroy(); s.stop(0)
    }
    private fun chart(theme: String) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", theme); Sea.zoom = 0.0
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        val sea = sea(root)!!; shot(m, "$theme-c0"); for ((n, z, p) in listOf(Triple("c1", 9.5, PLACES[7]), Triple("c2", 11.0, PLACES[7]), Triple("c3", 13.4, PLACES[7]), Triple("c4", 14.5, PLACES[7]), Triple("c5", 12.8, PLACES[6]))) { Sea.zoom = z; sea.go(p); settle(5); shot(m, "$theme-$n") }
        val b = Store.geo(c).chart.signs.first { it.name.startsWith("Newport Harbor") && it.icon == "safe" }; Sea.zoom = 14.0; sea.go(Spot("", b.lat, b.lon)); sea.onTap(Spot(b.title, b.lat, b.lon, null, b)); settle(5); shot(m, "$theme-c6tap"); find(root, "Show more or less")?.performClick(); settle(20); shot(m, "$theme-c7panel"); a.pause().stop().destroy()
        val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(4); scroll(q.get().window.decorView)!!.scrollTo(0, 3000); settle(4); shot(q.get(), "$theme-c8settings"); q.pause().stop().destroy(); s.stop(0)
    }
    @Test fun hybrid() {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", "dark"); Sea.zoom = 0.0
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        val sea = sea(root)!!; sea.base = "photo"; for ((n, z) in listOf("h1" to 10.0, "h2" to 13.0, "h3" to 18.5, "h4" to 20.8)) { Sea.zoom = z; sea.go(Spot("", if (n == "h4") 33.342 else 33.604, if (n == "h4") -118.327 else -117.893)); shot(m, "photo-$n") }; a.pause().stop().destroy(); s.stop(0)
    }
    @Test fun lightChart() = chart("light")
    @Test fun darkChart() = chart("dark")
    private fun scroll(v: View): android.widget.ScrollView? = if (v is android.widget.ScrollView) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { scroll(v.getChildAt(it)) } else null
    /** A simulated trip: along the route with a detour, then off it, a new route, and the end from the notification. */
    private fun sail(theme: String) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", theme); Prefs.spot(c, "from", PLACES[3]); Prefs.spot(c, "to", PLACES[12]); Sea.zoom = 0.0; Trail.clear(c)
        shadowOf(c as android.app.Application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.POST_NOTIFICATIONS)
        val gps = shadowOf(c.getSystemService(android.location.LocationManager::class.java)); gps.setProviderEnabled("gps", true); var t = System.currentTimeMillis() - 325_000
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        fun at(lat: Double, lon: Double, kn: Double, head: Float) { t += 2100; gps.simulateLocation(android.location.Location("gps").apply { latitude = lat; longitude = lon; speed = (kn / 1.94384).toFloat(); bearing = head; accuracy = 6f; time = t; elapsedRealtimeNanos = t * 1_000_000 }); shadowOf(Looper.getMainLooper()).idle() }
        fun says(n: String) = println("$theme $n: " + texts(root).filter { it.length > 3 }.take(12))
        fun tap(d: String) { (find(root, d) ?: error("no $d")).performClick(); settle(20) }
        val sea = sea(root)!!; sea.onTap(PLACES[3]); settle(4); if (find(root, "Route to here") == null) tap("Show more or less"); tap("Route from here"); if (theme != "wide") tap("Show more or less"); shot(m, "$theme-n1route"); says("route")
        tap("Start navigation"); println("service: " + shadowOf(c as android.app.Application).peekNextStartedService()); val service = Robolectric.buildService(Sailing::class.java).create().startCommand(0, 1); says("start")
        var lat = 33.956; var lon = -118.472; for (i in 0 until 150) { lat -= .0011; lon -= if (i < 50) .0009 else -.0004 + Math.sin(i / 8.0) * .0012; at(lat, lon, 5.4, if (i < 50) 214f else 180f) }; settle(6); says("under way"); shot(m, "$theme-n2nav"); println("points ${Trail.marks.size}")
        val n = shadowOf(c.getSystemService(android.app.NotificationManager::class.java)).allNotifications.first(); println("notification: ${n.extras.getCharSequence("android.title")} | ${n.extras.getCharSequence("android.text")} | ${n.actions.map { it.title }}")
        if (theme != "wide") tap("Show more or less"); shot(m, "$theme-n3panel"); scroll(root)!!.scrollTo(0, 1500); settle(3); shot(m, "$theme-n4panel"); if (theme != "wide") tap("Show more or less")
        tap("New route from my position"); says("new route"); shot(m, "$theme-n5new"); at(33.3525, -118.3125, 3.0, 120f); settle(4); says("arrived"); service.withIntent(android.content.Intent(c, Sailing::class.java).setAction("end")).startCommand(0, 2); settle(20); says("ended"); shot(m, "$theme-n6ended"); assertTrue(!Nav.on); tap("Close the route")
        a.pause().stop().destroy(); s.stop(0)
    }
    @Test fun darkSail() = sail("dark")
    @Test fun lightSail() = sail("light")
    @Test @Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-xhdpi") fun wideSail() = sail("wide")
    @Test fun darkLanes() = lanes("dark")
    @Test fun lightLanes() = lanes("light")
    @Test fun darkRoute() = way("dark")
    @Test fun lightRoute() = way("light")
    @Test @Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-xhdpi") fun wideRoute() = way("wide")
    @Test @Config(sdk = [36], qualifiers = "sw711dp-w711dp-h1138dp-port-xhdpi") fun tallRoute() = way("tall")
    @Test @Config(sdk = [36], qualifiers = "sw711dp-w711dp-h1138dp-port-xhdpi") fun tallAll() = all("tall")
    @Test fun dark() = all("dark")
    @Test fun light() = all("light")
    @Test fun updating() {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> if (x.requestURI.path.endsWith("forecast.bin")) Thread.sleep(1500); val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", "light"); Sea.zoom = 0.0
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(80); val m = a.get(); val root = m.window.decorView
        find(root, "Update the forecast")!!.performClick(); settle(4); shot(m, "u1"); settle(60); find(root, "Update the forecast")!!.performClick(); settle(20); shot(m, "u2"); s.stop(0); settle(80); find(root, "Update the forecast")!!.performClick(); settle(20); shot(m, "u3")
    }
    /** The same in German: panel, route, navigation, settings. */
    private fun german(theme: String, big: Boolean) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", if (theme == "de-dark") "dark" else "light"); Prefs.home(c, PLACES[3]); Prefs.spot(c, "from", PLACES[3]); Prefs.spot(c, "to", PLACES[12]); Sea.zoom = 0.0; Lang.choose(c, "de")
        try {
            shadowOf(c as android.app.Application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.POST_NOTIFICATIONS); val gps = shadowOf(c.getSystemService(android.location.LocationManager::class.java)); gps.setProviderEnabled("gps", true)
            val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView; shot(m, "$theme-1map")
            fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
            fun tap(d: String) { (find(root, d) ?: error("no $d in ${texts(root)}")).performClick(); settle(20) }; fun fold() { if (!big) tap("Mehr oder weniger zeigen") }; fun says(n: String) = println("$theme $n: ${texts(root).filter { it.length > 3 }}")
            fold(); shot(m, "$theme-2open"); says("spot"); scroll(root)!!.scrollTo(0, 900); settle(4); shot(m, "$theme-3more"); tap("Route von hier"); if (find(root, "Bootstempo") == null) fold(); shot(m, "$theme-4route"); says("route"); scroll(root)!!.scrollTo(0, 1200); settle(4); shot(m, "$theme-5legs")
            tap("Navigation starten"); var t = System.currentTimeMillis() - 100_000; var lat = 33.956; var lon = -118.472; for (i in 0 until 40) { lat -= .0011; lon -= .0012; t += 2100; gps.simulateLocation(android.location.Location("gps").apply { latitude = lat; longitude = lon; speed = 2.7f; bearing = 214f; accuracy = 6f; time = t; elapsedRealtimeNanos = t * 1_000_000 }); shadowOf(Looper.getMainLooper()).idle() }; settle(6)
            Robolectric.buildService(Sailing::class.java).create().startCommand(0, 1); shadowOf(c.getSystemService(android.app.NotificationManager::class.java)).allNotifications.first().let { println("notification: ${it.extras.getCharSequence("android.title")} | ${it.extras.getCharSequence("android.text")}") }
            fold(); shot(m, "$theme-6nav"); says("nav"); Nav.end(c); settle(10); tap("Route schließen"); a.pause().stop()
            // Another language or look chosen in the settings: the map is drawn anew when it comes back.
            Lang.choose(c, "en"); a.restart().start().resume(); settle(20); println("$theme english: ${texts(a.get().window.decorView).filter { it.length > 3 }.take(8)}"); a.pause().stop().destroy(); Lang.choose(c, "de")
            val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(4); shot(q.get(), "$theme-7settings"); for (i in 1..3) { scroll(q.get().window.decorView)!!.scrollTo(0, i * if (big) 1000 else 1900); settle(4); shot(q.get(), "$theme-7settings$i") }; q.pause().stop().destroy()
        } finally { Lang.choose(c, ""); s.stop(0) }
    }
    @Test fun germanDark() = german("de-dark", false)
    @Test fun germanLight() = german("de-light", false)
    @Test @Config(sdk = [36], qualifiers = "sw711dp-w711dp-h1138dp-port-xhdpi") fun germanTall() = german("de-tall", true)
    @Test @Config(sdk = [36], qualifiers = "sw711dp-w1138dp-h711dp-land-xhdpi") fun germanWide() = german("de-wide", true)

    /** Saving a section with pictures from the real services, then the map without a connection. */
    /** The ruler, and the position going on in the background. */
    private fun ruling(theme: String, lang: String) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", if (theme.startsWith("light")) "light" else "dark"); Lang.choose(c, lang); Sea.zoom = 0.0; Sea.ruler = null; Trail.clear(c); for (k in listOf("behind", "rec", "ruled")) Prefs.set(c, k, null)
        shadowOf(c as android.app.Application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.POST_NOTIFICATIONS)
        val gps = shadowOf(c.getSystemService(android.location.LocationManager::class.java)); gps.setProviderEnabled("gps", true); var t = System.currentTimeMillis() - 200_000
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView; fun find(d: String) = find(root, d) ?: error("no $d in ${texts(root)}")
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        fun at(lat: Double, lon: Double) { t += 2100; gps.simulateLocation(android.location.Location("gps").apply { latitude = lat; longitude = lon; speed = 2.8f; bearing = 180f; accuracy = 6f; time = t; elapsedRealtimeNanos = t * 1_000_000 }); shadowOf(Looper.getMainLooper()).idle() }
        val sea = sea(root)!!; sea.base = "chart"; Sea.zoom = 12.0; sea.go(PLACES.first { it.name == "Avalon" }); settle(6); val d = m.resources.displayMetrics.density; fun ruler() = Sea.ruler!!.let { "${Both.span(miles(it.a, it.b))} ${degrees(course(it.a, it.b))} tied ${it.tied}" }
        find(tr("Ruler", "Lineal")).performClick(); settle(4); println("$theme laid: ${ruler()}"); shot(m, "$theme-u1ruler")
        fun drag(x0: Float, y0: Float, x1: Float, y1: Float) { val n = android.os.SystemClock.uptimeMillis(); for ((i, act) in listOf(0, 2, 2, 2, 1).withIndex()) { val f = minOf(i, 3) / 3f; android.view.MotionEvent.obtain(n, n + i * 20, act, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, 0).let { sea.dispatchTouchEvent(it); it.recycle() } }; settle(12) }
        fun x(p: Point) = ((mx(p.lon) - Sea.cx) * 256 * d * Math.pow(2.0, Sea.zoom) + sea.width / 2).toFloat()
        fun y(p: Point) = ((my(p.lat) - Sea.cy) * 256 * d * Math.pow(2.0, Sea.zoom) + sea.height / 2).toFloat()
        val before = Sea.cx to Sea.cy; val b0 = Sea.ruler!!.b; val a0 = Sea.ruler!!.a; drag(x(b0) + 10 * d, y(b0), x(b0) - 20 * d, y(b0) + 90 * d); println("$theme dragged: ${ruler()}"); assertTrue(before == Sea.cx to Sea.cy && Sea.ruler!!.a === a0 && Math.abs(y(Sea.ruler!!.b) - y(b0) - 90 * d) < 3); shot(m, "$theme-u2dragged")
        drag(x(b0) - 10 * d, y(b0) - 100 * d, x(b0) - 70 * d, y(b0) - 60 * d); assertTrue("the map moves beside the ruler", before != Sea.cx to Sea.cy)
        find(tr("Ruler", "Lineal")).performClick(); settle(3); assertTrue(Sea.ruler == null); Sea.zoom = 5.0; sea.fling(); find(tr("Ruler", "Lineal")).performClick(); settle(3); shot(m, "$theme-u3far"); find(tr("Ruler", "Lineal")).performClick()
        for ((n, z, k) in listOf(Triple("u8", 9.0, "simple"), Triple("u9", 15.3, "chart"))) { sea.base = k; Sea.zoom = z; sea.go(PLACES.first { it.name == "Avalon" }); settle(6); shot(m, "$theme-$n") }; sea.base = "chart"
        // The position: asked once, then a service that goes on after the app is left.
        val app = shadowOf(c as android.app.Application); while (app.nextStartedService != null) { }; at(33.36, -118.31); Sea.zoom = 12.0; find(tr("Show my position", "Meine Position zeigen")).performClick(); settle(4); assertTrue(app.peekNextStartedService() == null)
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()!!.let { val v = it.window!!.decorView; val o = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(o)); File("build/shots/$theme-u4ask.png").outputStream().use { f -> o.compress(Bitmap.CompressFormat.PNG, 90, f) }; it.getButton(-1).performClick() }; settle(4)
        println("$theme service: ${app.peekNextStartedService()}"); assertTrue(Nav.rec); val service = Robolectric.buildService(Sailing::class.java).create().startCommand(0, 1); at(33.359, -118.31); find(tr("Ruler", "Lineal")).performClick(); settle(3); assertTrue(Sea.ruler!!.tied); val r0 = ruler(); at(33.355, -118.30); settle(3); println("$theme $r0 -> ${ruler()}"); shot(m, "$theme-u5tied")
        fun told() = shadowOf(c.getSystemService(android.app.NotificationManager::class.java)).allNotifications.map { "${it.extras.getCharSequence("android.title")} | ${it.extras.getCharSequence("android.text")} | ${it.actions?.map { x -> x.title }}" }
        a.pause().stop(); val n = Trail.marks.size; for (i in 1..20) at(33.355 - i * .001, -118.30); println("$theme behind: ${Trail.marks.size - n} new points, ${told()}"); assertTrue(Trail.marks.size - n == 20)
        a.restart().start().resume(); settle(6); shot(m, "$theme-u6back"); a.pause().stop()
        service.withIntent(android.content.Intent(c, Sailing::class.java).setAction("rest")).startCommand(0, 2); assertTrue(!Nav.rec && !Nav.wanted(c)); service.destroy(); val k = Trail.marks.size; at(33.3, -118.30); assertTrue(Trail.marks.size == k)
        a.restart().start().resume(); settle(4); assertTrue("stopped stays stopped", !Nav.rec); a.pause().stop().destroy()
        val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(6); val w = q.get().window.decorView; val box = scroll(w)!!; (find(w, tr("Keep GPS on in the background", "GPS im Hintergrund anlassen")) ?: error("no switch")).let { v -> var y = 0; var p: View = v; while (p !== box) { y += p.top; p = p.parent as View }; box.scrollTo(0, y - 500) }; settle(4); shot(q.get(), "$theme-u7settings"); q.pause().stop().destroy()
        Sea.ruler = null; Lang.choose(c, ""); s.stop(0)
    }
    /** The red line as a file: two trips to choose from, then Android asks where and the file is written. */
    private fun keeping(theme: String, lang: String) {
        Prefs.set(c, "ui", theme); Lang.choose(c, lang); Trail.clear(c); val app = shadowOf(c as android.app.Application); while (app.nextStartedService != null) { }; val now = System.currentTimeMillis()
        for ((h, lat) in listOf(50 to 33.36, 6 to 33.60)) for (i in 0..200) Trail.add(c, Point(lat - i * .001, -118.30 + Math.sin(i / 9.0) * .01), now - h * 3_600_000L + i * 60_000L, 5.0)
        val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(8); val w = q.get().window.decorView; val box = scroll(w)!!; val b = find(w, tr("Save the red line as a file (GPX)", "Rote Linie als Datei speichern (GPX)")) ?: error("no button in ${texts(w)}")
        var y = 0; var p: View = b; while (p !== box) { y += p.top; p = p.parent as View }; box.scrollTo(0, y - 900); settle(4); shot(q.get(), "$theme-f1settings")
        fun press(i: Int): android.content.Intent { b.performClick(); settle(3); val d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()!!; val v = d.window!!.decorView; val o = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(o)); File("build/shots/$theme-f2ask.png").outputStream().use { x -> o.compress(Bitmap.CompressFormat.PNG, 90, x) }; println("$theme asks: ${texts(v)}"); d.listView.performItemClick(null, i, i.toLong()); settle(2); return shadowOf(q.get()).nextStartedActivityForResult.intent }
        for ((i, points) in listOf(0 to 201, 2 to 402)) { val n = press(i); val to = android.net.Uri.parse("content://test/$i"); val out = java.io.ByteArrayOutputStream(); shadowOf(c.contentResolver).registerOutputStream(to, out); shadowOf(q.get()).receiveResult(n, android.app.Activity.RESULT_OK, android.content.Intent().setData(to)); settle(8)
            val x = out.toString(); println("$theme ${n.getStringExtra(android.content.Intent.EXTRA_TITLE)}: ${x.length} letters, ${org.robolectric.shadows.ShadowToast.getTextOfLatestToast()}"); assertTrue(Regex("<trkpt").findAll(x).count() == points && x.endsWith("</gpx>\n")) }
        q.pause().stop().destroy(); Trail.clear(c); Lang.choose(c, "")
    }
    @Test fun keepDark() = keeping("dark", "de")
    @Test fun keepLight() = keeping("light", "en")
    @Test fun rulerDark() = ruling("dark", "de")
    @Test fun rulerLight() = ruling("light", "en")
    @Test @Config(sdk = [36], qualifiers = "w780dp-h360dp-land-xxhdpi") fun rulerSide() = ruling("light-side", "en")
    @Test @Config(sdk = [36], qualifiers = "sw711dp-w711dp-h1138dp-port-xhdpi") fun rulerTall() = ruling("dark-tall", "de")
    private fun saving(theme: String, lang: String) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Prefs.set(c, "ui", theme); Lang.choose(c, lang); Sea.zoom = 0.0; Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).run { copyPixelsToBuffer(java.nio.ByteBuffer.allocateDirect(16)); copyPixelsToBuffer(java.nio.ShortBuffer.allocate(8)) }; File(c.filesDir, "maps").deleteRecursively()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView; val b = tr("Save this part of the nautical chart", "Diesen Teil der Seekarte speichern")
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        fun press() { find(root, b)!!.performClick(); settle(4) }; fun dialog() = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        fun window(n: String) { val v = dialog()!!.window!!.decorView; val o = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(o)); File("build/shots").mkdirs(); File("build/shots/$theme-$n.png").outputStream().use { o.compress(Bitmap.CompressFormat.PNG, 90, it) }; println("$n: ${texts(v)}") }
        val sea = sea(root)!!; Sea.zoom = 5.0; sea.fling(); settle(4); press(); shot(m, "$theme-m0toolarge")
        Sea.zoom = 13.2; sea.go(PLACES.first { it.name == "Avalon" }); sea.base = "chart"; settle(4); println(sea.box()); press(); window("m1ask"); dialog()!!.getButton(-1).performClick(); settle(20); shot(m, "$theme-m2busy"); press(); window("m3busy"); dialog()!!.dismiss()
        Robolectric.buildService(Saving::class.java).create().startCommand(0, 1); settle(3); shadowOf(c.getSystemService(android.app.NotificationManager::class.java)).allNotifications.forEach { println("notification: ${it.extras.getCharSequence("android.title")} | ${it.extras.getCharSequence("android.text")}") }
        val t = System.currentTimeMillis(); while (Maps.busy != null && System.currentTimeMillis() - t < 400_000) settle(10); settle(6); assertTrue(Maps.sections.single().done); println("$theme: ${(System.currentTimeMillis() - t) / 1000} s, ${Maps.sections.map { listOf(it.name, it.finest, it.done, it.bytes) }}"); shot(m, "$theme-m4done")
        val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(6); val w = q.get().window.decorView; val box = scroll(w)!!; box.scrollTo(0, 100000); settle(4); box.scrollTo(0, box.scrollY - 1500); settle(4); shot(q.get(), "$theme-m5settings"); q.pause().stop().destroy()
        // No connection: a new screen, and nothing but the saved pictures.
        a.pause().stop().destroy(); File(c.cacheDir, "tiles").deleteRecursively(); for (k in listOf("http", "https")) { System.setProperty("$k.proxyHost", "127.0.0.1"); System.setProperty("$k.proxyPort", "9") }
        val cut = try { java.net.URL("https://gis.charttools.noaa.gov/").openConnection().getInputStream().read(); false } catch (_: java.io.IOException) { true }; assertTrue("still online", cut)
        val a2 = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val sea2 = sea(a2.get().window.decorView)!!
        for ((n, z) in listOf("m6" to 13.2, "m7" to 16.5, "m8" to 11.0)) for (k in listOf("chart")) { sea2.base = k; Sea.zoom = z; sea2.go(PLACES.first { it.name == "Avalon" }); settle(8); shot(a2.get(), "$theme-$n$k") }
        Maps.delete(c, Maps.sections[0]); settle(20); for (k in listOf("http", "https")) { System.clearProperty("$k.proxyHost"); System.clearProperty("$k.proxyPort") }; assertTrue(File(c.filesDir, "maps").list()!!.isEmpty()); println("left: ${File(c.filesDir, "maps").list()?.size} ${Maps.sections.size}"); a2.pause().stop().destroy(); Lang.choose(c, ""); s.stop(0)
    }
    @Test fun saveMapDark() = saving("dark", "de")
    @Test fun saveMapLight() = saving("light", "en")
    /** A first start without a server: the question, a wrong address, the right one. Then the pictures from USGS. */
    private fun first(theme: String) {
        var there = false
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { x -> val n = x.requestURI.path.substringAfterLast('/'); val b = if (n == "health") """{"ok":true,"minutes":{"forecast.bin":12}}""".toByteArray() else File("src/shots/data/$n").readBytes(); x.sendResponseHeaders(if (there) 200 else 502, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = ""; Prefs.set(c, "ui", if (theme == "firstDark") "dark" else "light"); Lang.choose(c, if (theme == "firstDark") "de" else "en"); Sea.zoom = 0.0
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView
        fun box() = org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.AlertDialog
        fun draw(n: String) { val v = box().window!!.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File("build/shots").mkdirs(); File("build/shots/$theme-$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        assertTrue(box().isShowing); draw("1ask"); fun field(v: View): android.widget.EditText? = if (v is android.widget.EditText) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { field(v.getChildAt(it)) } else null
        val go = box().getButton(android.app.AlertDialog.BUTTON_POSITIVE); val f = field(box().window!!.decorView)!!
        f.setText("my boat"); go.performClick(); settle(3); println("$theme odd: ${texts(box().window!!.decorView).last { it.length > 30 }}"); f.setText("127.0.0.1:${s.address.port}"); go.performClick(); settle(25); assertTrue(box().isShowing); println("$theme silent: ${texts(box().window!!.decorView).last { it.length > 30 }}"); draw("2no")
        box().getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick(); settle(5); shot(m, "$theme-3none")
        find(root, tr("Update the forecast", "Vorhersage aktualisieren"))!!.performClick(); settle(5); assertTrue(box().isShowing); there = true; field(box().window!!.decorView)!!.setText("127.0.0.1:${s.address.port}"); box().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); settle(50)
        assertTrue(!box().isShowing); assertTrue(Store.fc != null); println("$theme server: ${Store.server} ${Prefs.get(c, "server", "")}"); shot(m, "$theme-4on")
        fun sea(v: View): Sea? = if (v is Sea) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { sea(v.getChildAt(it)) } else null
        val sea = sea(root)!!; sea.base = "photo"
        for ((n, z) in listOf("p1" to 9.6, "p2" to 10.6, "p3" to 14.0, "p4" to 17.8)) { Sea.zoom = z; sea.go(Spot("", if (n == "p2") 32.6 else 33.346, if (n == "p2") -117.15 else -118.325)); shot(m, "$theme-photo$n") }
        a.pause().stop().destroy(); val q = Robolectric.buildActivity(SettingsActivity::class.java).setup(); settle(4); scroll(q.get().window.decorView)!!.scrollTo(0, 5600); settle(4); shot(q.get(), "$theme-5settings"); q.pause().stop().destroy(); s.stop(0)
    }
    @Test fun firstLight() = first("firstLight")
    @Test fun firstDark() = first("firstDark")
}
