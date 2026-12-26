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
        fun tap(d: String) { (find(root, d) ?: if (theme == "wide" && d == "Show more or less") return else error("no $d")).performClick(); settle(20) }; fun says() = println("$theme: " + listOf(Prefs.spot(c, "from")?.name, Prefs.spot(c, "to")?.name) + " " + texts(root).filter { it.length > 7 })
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
    private fun scroll(v: View): android.widget.ScrollView? = if (v is android.widget.ScrollView) v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { scroll(v.getChildAt(it)) } else null
    @Test fun darkLanes() = lanes("dark")
    @Test fun lightLanes() = lanes("light")
    @Test fun darkRoute() = way("dark")
    @Test fun lightRoute() = way("light")
    @Test @Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-xhdpi") fun wideRoute() = way("wide")
    @Test fun dark() = all("dark")
    @Test fun light() = all("light")
}
