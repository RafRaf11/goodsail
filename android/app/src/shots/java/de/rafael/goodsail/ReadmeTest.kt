package de.rafael.goodsail

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.sun.net.httpserver.HttpServer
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

/** The pictures in the README (docs/screenshots), phone and tablet: real forecast, made-up trip between public harbours. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], qualifiers = "w360dp-h780dp-port-xxhdpi")
class ReadmeTest {
    private val c get() = RuntimeEnvironment.getApplication() as Context
    private fun settle(n: Int = 25) { for (i in 0 until n) { Thread.sleep(60); shadowOf(Looper.getMainLooper()).idle() } }

    private fun shot(a: Activity, name: String, wait: Int = 40, times: Int = 2) {
        val v = a.window.decorView
        // Map tiles are only asked for while drawing.
        for (i in 0 until times) { v.draw(Canvas(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888))); settle(wait) }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/shots").mkdirs(); File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun <T : Any> look(v: View, f: (View) -> T?): T? = f(v) ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { look(g.getChildAt(it), f) } }
    private fun find(v: View, d: String) = look(v) { x -> x.takeIf { it.isShown && (it.contentDescription == d || (it as? android.widget.TextView)?.text?.toString() == d) } }

    private fun draw(p: String, slides: Boolean) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { x -> val b = File("src/shots/data/" + x.requestURI.path.substringAfterLast('/')).readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; s.start()
        Store.server = "http://127.0.0.1:${s.address.port}"; Lang.choose(c, "en"); Prefs.set(c, "ui", "dark"); Sea.zoom = 0.0; Trail.clear(c)
        val marina = PLACES.first { it.name == "Marina del Rey" }; val avalon = PLACES.first { it.name == "Avalon" }; Prefs.home(c, marina)
        shadowOf(c as android.app.Application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.POST_NOTIFICATIONS)
        val gps = shadowOf(c.getSystemService(android.location.LocationManager::class.java)); gps.setProviderEnabled("gps", true); var t = System.currentTimeMillis() - 325_000
        val a = Robolectric.buildActivity(MainActivity::class.java).setup(); settle(40); val m = a.get(); val root = m.window.decorView
        val sea = look(root) { it as? Sea }!!
        fun tap(d: String) { (find(root, d) ?: error("no $d")).performClick(); settle(20) }
        fun fold() { if (slides) tap("Show more or less") }
        // Eight in the morning, so that the trip is not one in the dark.
        fun morning() { val z = java.time.ZoneId.of("America/Los_Angeles"); val now = Store.first(); val at = (1..30).first { java.time.Instant.ofEpochMilli(now + it * HOUR).atZone(z).hour == 8 }; look(root) { it as? Strip }!!.performAccessibilityAction(android.R.id.accessibilityActionSetProgress, android.os.Bundle().apply { putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, at.toFloat()) }); settle(10) }
        sea.onTap(marina); settle(8); morning(); shot(m, "${p}map")
        fold(); shot(m, "${p}forecast"); fold()
        sea.base = "chart"; val port = PLACES.first { it.name == "Los Angeles" }; Sea.zoom = 12.0; sea.go(port); sea.onTap(port); settle(20); shot(m, "${p}chart", 100, 8); sea.base = "simple"
        Prefs.spot(c, "to", avalon); sea.onTap(marina); settle(4); if (find(root, "Route from here") == null) fold(); tap("Route from here"); settle(10); morning(); settle(20); shot(m, "${p}route"); if (slides) fold()
        tap("Start navigation"); val service = Robolectric.buildService(Sailing::class.java).create().startCommand(0, 1)
        var lat = 33.956; var lon = -118.472
        for (i in 0 until 150) {
            lat -= .0011; lon -= if (i < 50) .0009 else -.0004 + Math.sin(i / 8.0) * .0012; t += 2100
            gps.simulateLocation(android.location.Location("gps").apply { latitude = lat; longitude = lon; speed = 2.8f; bearing = if (i < 50) 214f else 180f; accuracy = 6f; time = t; elapsedRealtimeNanos = t * 1_000_000 }); shadowOf(Looper.getMainLooper()).idle()
        }
        settle(6); shot(m, "${p}navigation")
        service.withIntent(android.content.Intent(c, Sailing::class.java).setAction("end")).startCommand(0, 2); settle(10); tap("Close the route"); a.pause().stop().destroy(); s.stop(0)
    }

    @Test fun phone() = draw("", true)
    @Test @Config(sdk = [36], qualifiers = "sw711dp-w1138dp-h711dp-land-xhdpi") fun tablet() = draw("tablet-", false)
    @Test @Config(sdk = [36], qualifiers = "sw711dp-w711dp-h1138dp-port-xhdpi") fun tall() = draw("tall-", false)
}
