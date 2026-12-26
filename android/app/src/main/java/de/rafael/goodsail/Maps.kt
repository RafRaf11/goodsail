package de.rafael.goodsail

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/** A part of the map, in degrees. */
data class Box(val n: Double, val s: Double, val w: Double, val e: Double) {
    val high get() = (n - s) * 60; val across get() = (e - w) * 60 * cos((n + s) / 2 * DEG)
    fun columns(z: Int) = floor(mx(w) * (1 shl z)).toInt()..floor(mx(e) * (1 shl z)).toInt()
    fun rows(z: Int) = floor(my(n) * (1 shl z)).toInt()..floor(my(s) * (1 shl z)).toInt()
}
class Tile(val z: Int, val x: Int, val y: Int)

/** The nautical chart up to zoom 12 is part of the app inside this box. */
private fun inApp(z: Int, x: Int, y: Int) = z <= 12 && latOf((y + .5) / (1 shl z)).let { it > 32.25 && it < 34.75 } && lonOf((x + .5) / (1 shl z)).let { it > -121.05 && it < -117.0 }

/** NOAA draws its chart while one waits, about two pictures a second, so fewer of them. */
const val MOST_TILES = 2500; private const val FIRST = 6; const val FINEST = 16
/** Coarser than this there is nothing to gain. */
private const val LEAST = 13

/** What a download would be: how fine, and how many pictures at most. */
class Offer(val finest: Int, val count: Int) { val bytes get() = count * 20_000L }

fun tiles(b: Box, z: Int): List<Tile> = b.rows(z).flatMap { y -> b.columns(z).map { Tile(z, it, y) } }.filter { !inApp(z, it.x, it.y) }
/** As fine as the number of pictures allows; null when the section is too large for that to be of use. */
fun offer(b: Box): Offer? {
    var n = 0; var best: Offer? = null
    for (z in FIRST..FINEST) { if ((b.rows(z).count().toLong() * b.columns(z).count()) > 50_000) break; n += tiles(b, z).size; if (n > MOST_TILES) break; best = Offer(z, n) }
    return best?.takeIf { it.finest >= LEAST }
}

class Section(val id: Long, val name: String, val box: Box, val finest: Int, val since: Long, val done: Boolean, val bytes: Long, val made: Long) {
    fun with(since: Long = this.since, done: Boolean = this.done, bytes: Long = this.bytes, made: Long = this.made) = Section(id, name, box, finest, since, done, bytes, made)
}

/**
 * Sections of the nautical chart saved for good, for places without a connection. NOAA's charts are public domain.
 * Only the chart (owner's wish); Esri's satellite pictures may not be downloaded in bulk anyway.
 */
object Maps {
    private const val URL_OF_TILES = "https://gis.charttools.noaa.gov/arcgis/rest/services/MarineChart_Services/NOAACharts/MapServer/tile"
    @Volatile var sections = emptyList<Section>(); private set
    /** The section being saved now, how far it is, and what came of the last one ("done", "broken", "full", "stopped"). */
    @Volatile var busy: Section? = null; private set
    @Volatile var part = 0f; private set
    @Volatile var news: String? = null
    @Volatile private var halt = false; @Volatile private var loaded = false
    val listeners = LinkedHashSet<() -> Unit>(); private val main = Handler(Looper.getMainLooper())
    private val have = ConcurrentHashMap.newKeySet<Long>()
    private fun tell() { main.post { listeners.toList().forEach { it() } } }
    private fun dir(c: Context) = File(c.filesDir, "maps").apply { mkdirs() }
    private fun list(c: Context) = File(c.filesDir, "maps.json")
    private fun name(z: Int, x: Int, y: Int) = "chart-$z-$x-$y"
    private fun key(z: Int, x: Int, y: Int) = (z.toLong() shl 48) or (x.toLong() shl 24) or y.toLong()

    /** Reads what is saved. Not on the main thread. */
    @Synchronized fun load(c: Context) {
        if (loaded) return
        for (n in dir(c).list().orEmpty()) { val p = n.split("-"); if (p.size == 4) p[3].toIntOrNull()?.let { have += key(p[1].toInt(), p[2].toInt(), it) } }
        sections = try { JSONArray(list(c).readText()).let { a -> List(a.length()) { a.getJSONObject(it) } }.map { j -> Section(j.getLong("id"), j.getString("name"), Box(j.getDouble("n"), j.getDouble("s"), j.getDouble("w"), j.getDouble("e")), j.getInt("finest"), j.getLong("since"), j.getBoolean("done"), j.getLong("bytes"), j.getLong("made")) } } catch (_: Exception) { emptyList() }
        loaded = true; tell()
    }
    @Synchronized private fun put(c: Context, s: Section?, id: Long = s!!.id) {
        sections = if (s == null) sections.filter { it.id != id } else if (sections.any { it.id == id }) sections.map { if (it.id == id) s else it } else sections + s
        val t = File(c.filesDir, "maps.json.new"); t.writeText(JSONArray(sections.map { JSONObject().put("id", it.id).put("name", it.name).put("n", it.box.n).put("s", it.box.s).put("w", it.box.w).put("e", it.box.e).put("finest", it.finest).put("since", it.since).put("done", it.done).put("bytes", it.bytes).put("made", it.made) }).toString()); t.renameTo(list(c))
    }
    fun has(z: Int, x: Int, y: Int) = key(z, x, y) in have
    fun read(c: Context, z: Int, x: Int, y: Int) = if (has(z, x, y)) BitmapFactory.decodeFile(File(dir(c), name(z, x, y)).path) else null

    /** Starts or goes on with a section. */
    fun save(c: Context, s: Section) {
        if (busy != null) return; val a = c.applicationContext; busy = s; part = 0f; halt = false; news = null; tell()
        Thread { load(a); put(a, s); news = try { run(a, s) } catch (_: java.io.IOException) { "full" } catch (_: Exception) { "broken" }; busy = null; tell() }.start()   // the service sees that and ends itself
        try { a.startForegroundService(Intent(a, Saving::class.java)) } catch (_: IllegalStateException) { /* the app is in the background: goes on as long as it lives */ }
    }
    fun stop() { halt = true }
    /** Pictures another section also needs stay. */
    fun delete(c: Context, s: Section) {
        val a = c.applicationContext; Thread { put(a, null, s.id); val others = sections
            for (z in FIRST..s.finest) for (t in tiles(s.box, z)) if (others.none { o -> o.finest >= z && t.x in o.box.columns(z) && t.y in o.box.rows(z) }) { have -= key(z, t.x, t.y); val n = name(z, t.x, t.y); File(dir(a), n).delete(); File(dir(a), "$n-no").delete() }
            tell() }.start()
    }

    private fun run(c: Context, s: Section): String {
        val total = (FIRST..s.finest).sumOf { tiles(s.box, it).size }
        val seen = AtomicInteger(); val bytes = AtomicLong(); val bad = AtomicInteger(); val row = AtomicInteger(); val full = AtomicInteger(); var told = 0L
        val pool = Executors.newFixedThreadPool(6); val none = ConcurrentHashMap.newKeySet<Long>()   // where there is nothing, there is nothing finer either
        try { for (z in FIRST..s.finest) {
            tiles(s.box, z).map { t -> pool.submit {
                if (halt || row.get() >= 8 || full.get() > 0) return@submit
                if (key(z - 1, t.x / 2, t.y / 2) in none) none += key(z, t.x, t.y)
                else try { val n = one(c, t, s.since); row.set(0); if (n < 0) none += key(z, t.x, t.y) else bytes.addAndGet(n) }
                catch (e: java.io.IOException) { if (dir(c).usableSpace < 50_000_000) full.incrementAndGet(); bad.incrementAndGet(); row.incrementAndGet() }
                part = seen.incrementAndGet().toFloat() / total; System.currentTimeMillis().let { if (it - told > 500) { told = it; tell() } }
            } }.forEach { it.get() }
            if (halt || row.get() >= 8 || full.get() > 0) break
        } } finally { pool.shutdownNow() }
        val end = when { full.get() > 0 -> "full"; halt -> "stopped"; bad.get() > 0 -> "broken"; else -> "done" }
        put(c, s.with(done = end == "done", bytes = if (end == "done") bytes.get() else maxOf(bytes.get(), s.bytes), made = System.currentTimeMillis())); return end
    }
    /** Fetches one picture unless it is there and new enough. Its size, or -1 when there is none of the place. */
    private fun one(c: Context, t: Tile, since: Long): Long {
        val n = name(t.z, t.x, t.y); val f = File(dir(c), n); val no = File(dir(c), "$n-no")
        if (f.exists() && f.lastModified() >= since) return f.length(); if (no.exists() && no.lastModified() >= since) return -1
        var wait = 1000L
        for (again in 0..2) try {
            val h = URL("$URL_OF_TILES/${t.z - 2}/${t.y}/${t.x}").openConnection() as HttpURLConnection   // NOAA's zoom counts from 2, and a place without a chart is a tiny blank picture or a 404
            val b = try { h.connectTimeout = 15000; h.readTimeout = 40000; h.setRequestProperty("User-Agent", "sailing-forecast-app"); when (h.responseCode) { 200 -> h.inputStream.use { it.readBytes() }; 404 -> ByteArray(0); else -> throw java.io.IOException("Answer ${h.responseCode}") } } finally { h.disconnect() }
            if (b.size < 200) { no.createNewFile(); no.setLastModified(System.currentTimeMillis()); f.delete(); have -= key(t.z, t.x, t.y); return -1 }
            if (BitmapFactory.decodeByteArray(b, 0, b.size) == null) throw java.io.IOException("not a picture")
            val x = File(dir(c), "$n.new"); x.writeBytes(b); x.renameTo(f); no.delete(); have += key(t.z, t.x, t.y); return b.size.toLong()
        } catch (e: java.io.IOException) { if (again == 2 || halt || dir(c).usableSpace < 50_000_000) throw e; Thread.sleep(wait); wait *= 3 }
        return -1
    }

    /** The harbour in the section that is closest to its middle, or the closest of all. */
    fun nameOf(b: Box): String {
        val y = (b.n + b.s) / 2; val x = (b.w + b.e) / 2
        fun far(p: Spot) = hypot(p.lat - y, (p.lon - x) * cos(y * DEG))
        val p = PLACES.minBy { far(it) }
        return if (p.lat in b.s..b.n && p.lon in b.w..b.e) p.name else if (far(p) < .5) tr("Near ${p.name}", "Bei ${p.name}") else "${r(kotlin.math.abs(y), 1)}° ${if (y < 0) "S" else "N"}, ${r(kotlin.math.abs(x), 1)}° W"
    }
}
fun megabytes(b: Long) = if (b < 950_000) tr("under 1 MB", "unter 1 MB") else "${r(b / 1e6)} MB"
/** What can be made out at this zoom. */
fun detail(z: Int) = when { z >= 16 -> tr("down to single piers", "bis zu einzelnen Stegen"); z == 15 -> tr("down to harbour basins", "bis zu Hafenbecken"); z == 14 -> tr("down to harbour entrances", "bis zu Hafeneinfahrten"); else -> tr("bays and coastline", "Buchten und Küstenlinie") }

/** Keeps a download going while the app isn't on the screen. */
class Saving : Service() {
    private fun moved() { if (Maps.busy != null) getSystemService(NotificationManager::class.java).notify(ID, sign()) }
    private var awake: PowerManager.WakeLock? = null; private var told = 0L
    private val tick: () -> Unit = { if (Maps.busy == null) stopSelf(); val t = System.currentTimeMillis(); if (t - told > 1500) { told = t; moved() } }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("maps", tr("Map downloads", "Karten-Downloads"), NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, sign(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, sign())
        if (i?.action == "stop") Maps.stop()
        if (Maps.busy == null) stopSelf() else { Maps.listeners += tick; if (awake == null) awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "goodsail:maps").apply { acquire(3 * HOUR) } }
        return START_NOT_STICKY
    }
    override fun onTimeout(id: Int, type: Int) { Maps.stop(); stopSelf() }
    override fun onDestroy() { Maps.listeners -= tick; awake?.let { if (it.isHeld) it.release() }; awake = null; super.onDestroy() }
    private fun sign(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 2, Intent(this, Saving::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "maps").setSmallIcon(R.drawable.ic_download).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setContentIntent(open).setContentTitle(tr("Saving map: ${Maps.busy?.name ?: ""}", "Karte wird gespeichert: ${Maps.busy?.name ?: ""}"))
            .setContentText("${(Maps.part * 100).toInt()} %").setProgress(100, (Maps.part * 100).toInt(), false).addAction(Notification.Action.Builder(null, tr("Stop", "Anhalten"), stop).build()).build()
    }
    private companion object { const val ID = 8 }
}
