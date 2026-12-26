package de.rafael.goodsail

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private val ESRI = mapOf("photo" to "World_Imagery", "streets" to "Reference/World_Transportation", "places" to "Reference/World_Boundaries_and_Places")

/** Map pictures. The nautical chart up to zoom 12 is in the app, sections the user saved are in [Maps], the rest comes from NOAA and Esri and is kept for a while. */
class Tiles(private val c: Context, private val ready: () -> Unit) {
    private val memory = object : LruCache<String, Bitmap>(110_000_000) { override fun sizeOf(k: String, v: Bitmap) = v.allocationByteCount }
    private val asked = ConcurrentHashMap<String, Long>(); private val main = Handler(Looper.getMainLooper())
    private val pool = ThreadPoolExecutor(5, 5, 20, TimeUnit.SECONDS, object : LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) }).apply { allowCoreThreadTimeOut(true) } // newest wish first
    private val chart: ByteBuffer by lazy { ByteBuffer.wrap(c.assets.open("chart.bin").use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN) }  // 6 MB, only when the chart is shown
    private val index: Map<Int, Int> by lazy { HashMap<Int, Int>().apply { for (i in 0 until chart.getInt(0)) { val o = 4 + 13 * i; put(key(chart.get(o).toInt(), chart.getShort(o + 1).toInt() and 65535, chart.getShort(o + 3).toInt() and 65535), o + 5) } } }
    private fun key(z: Int, x: Int, y: Int) = (z shl 24) or (x shl 12) or y   // enough up to zoom 12
    /** Is this picture in the app itself? */
    fun has(z: Int, x: Int, y: Int) = index.containsKey(key(z, x, y))
    private val dir = File(c.cacheDir, "tiles").apply { mkdirs() }

    init { pool.execute { Maps.load(c); main.post(ready) } }
    private val none = ConcurrentHashMap.newKeySet<String>()
    /** There is no picture this fine of the place. */
    fun missing(kind: String, z: Int, x: Int, y: Int) = "$kind-$z-$x-$y" in none

    fun get(kind: String, z: Int, x: Int, y: Int, ask: Boolean = true): Bitmap? {
        val k = "$kind-$z-$x-$y"; memory.get(k)?.let { return it }
        if (ask && k !in none && (asked[k] ?: 0) < System.currentTimeMillis()) {
            asked[k] = Long.MAX_VALUE
            pool.execute { val b = try { load(kind, k, z, x, y) } catch (_: Throwable) { null }; if (b != null) { memory.put(k, b); asked.remove(k) } else asked[k] = System.currentTimeMillis() + 20_000; main.post(ready) }
        }
        return null
    }
    private fun load(kind: String, k: String, z: Int, x: Int, y: Int): Bitmap? {
        if (kind == "chart" && z <= 12) index[key(z, x, y)]?.let { o -> val b = ByteArray(chart.getInt(o + 4)); chart.duplicate().apply { position(chart.getInt(o)); get(b) }; return BitmapFactory.decodeByteArray(b, 0, b.size) }
        if (kind == "chart") Maps.read(c, z, x, y)?.let { return it }
        val f = File(dir, k)
        if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { f.setLastModified(System.currentTimeMillis()); return it }
        // NOAA's zoom counts from 2. Esri would send a grey picture for a missing one.
        val u = if (kind == "chart") "https://gis.charttools.noaa.gov/arcgis/rest/services/MarineChart_Services/NOAACharts/MapServer/tile/${z - 2}/$y/$x" else "https://services.arcgisonline.com/ArcGIS/rest/services/${ESRI[kind]}/MapServer/tile/$z/$y/$x?blankTile=false"
        val h = URL(u).openConnection() as HttpURLConnection
        val b = try { h.connectTimeout = 10000; h.readTimeout = 25000; h.setRequestProperty("User-Agent", "sailing-forecast-app"); if (h.responseCode == 404) none += k; if (h.responseCode != 200) return null; h.inputStream.use { it.readBytes() } } finally { h.disconnect() }
        val p = BitmapFactory.decodeByteArray(b, 0, b.size) ?: return null
        val t = File(dir, "$k.new${Thread.currentThread().id}"); t.writeBytes(b); t.renameTo(f); return p
    }
    fun close() { pool.shutdownNow(); val all = dir.listFiles() ?: return; if (all.sumOf { it.length() } > 300_000_000) all.sortedBy { it.lastModified() }.take(all.size / 2).forEach { it.delete() } }
}
