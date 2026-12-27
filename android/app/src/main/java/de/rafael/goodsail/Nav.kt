package de.rafael.goodsail

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

fun degrees(d: Double) = "${d.roundToInt() % 360}°"

/** Where the boat has been: kept for 7 days in a file on this phone. Only used on the main thread. */
object Trail {
    private const val MOST = 20_000; private const val DAYS = 7
    val marks = ArrayList<Mark>(); private var loaded = false
    private fun file(c: Context) = File(c.filesDir, "track.bin")
    private fun DataOutputStream.put(m: Mark) { writeInt((m.lat * 1e5).roundToInt()); writeInt((m.lon * 1e5).roundToInt()); writeInt(m.t) }
    fun load(c: Context) {
        if (loaded) return; loaded = true; val f = file(c); if (!f.exists()) return; val n = (f.length() / 12).toInt(); val since = System.currentTimeMillis() / 1000 - DAYS * 86400L
        DataInputStream(f.inputStream().buffered()).use { s -> repeat(n) { Mark(s.readInt() / 1e5, s.readInt() / 1e5, s.readInt()).let { if (it.t > since) marks += it } } }
        if (marks.size > MOST) marks.subList(0, marks.size - MOST).clear(); if (marks.size < n) save(c)
    }
    private fun save(c: Context) = DataOutputStream(file(c).outputStream().buffered()).use { s -> marks.forEach { s.put(it) } }
    fun add(c: Context, p: Point, t: Long, acc: Double) {
        load(c); val last = marks.lastOrNull(); if (!moved(last, p, acc)) return; val m = Mark(p.lat, p.lon, (t / 1000).toInt()); marks += m
        if (marks.size > MOST) { marks.subList(0, 1000).clear(); save(c) } else DataOutputStream(FileOutputStream(file(c), true).buffered()).use { it.put(m) }
    }
    fun clear(c: Context) { marks.clear(); file(c).delete() }
}

class Fix(val p: Point, val t: Long, val acc: Double, val kn: Double?, val cog: Double?)
/** Navigation along the planned way, and the position in the background. Shared by the screen and the service that goes on behind it. */
object Nav {
    var on = false; private set
    var rec = false; private set   // the position goes on in the background, also without navigation
    var since = 0L; private set
    var way = emptyList<Point>(); private set
    var goal = ""; private set
    private var speed = 5.0
    var fix: Fix? = null; private set
    var ended: (() -> Unit)? = null   // the screen wants to know when it's ended from the notification
    val old get() = fix?.let { System.currentTimeMillis() - it.t > 60_000 } ?: false
    val pace get() = fix?.kn?.takeIf { it >= 1 } ?: speed
    fun guide(): Guide? = fix?.let { f -> if (way.size > 1) guide(way, f.p) else null }
    fun follow(c: Context, w: List<Point>, to: String, kn: Double) { way = w; goal = to; speed = kn; if (!on) { on = true; if (old) fix = null; renew(c) } }
    fun end(c: Context) { if (!on) return; on = false; renew(c); ended?.invoke() }
    /** Wanted in the settings, and not stopped in the notification since. "rec" outlives the app being closed by Android. */
    fun wanted(c: Context) = Prefs.get(c, "behind", "") == "yes" && Prefs.get(c, "rec", "") == "yes"
    fun record(c: Context) { Prefs.set(c, "rec", "yes"); if (rec) return; rec = true; since = System.currentTimeMillis(); if (old) fix = null; renew(c) }
    fun rest(c: Context) { Prefs.set(c, "rec", null); if (!rec) return; rec = false; renew(c) }
    /** A running service is only told: starting it again from the background isn't always allowed. */
    private fun renew(c: Context) { val s = Sailing.now; if (s != null) s.renew() else if (on || rec) c.startForegroundService(Intent(c, Sailing::class.java)) else c.stopService(Intent(c, Sailing::class.java)) }
    /** A new position. False when it's worse than what is known already. */
    fun take(c: Context, l: Location): Boolean {
        val o = fix; val acc = l.accuracy.toDouble(); if (o != null) { if (l.time == o.t && l.latitude == o.p.lat) return true; if (l.time < o.t || l.time - o.t < 15_000 && acc > max(30.0, 2 * o.acc)) return false }
        val near = o != null && l.time - o.t < 60_000; val raw = if (l.hasSpeed()) l.speed * 1.94384 else null; val was = if (near) o?.kn else null
        val kn = if (raw == null) was else if (was == null) raw else was + (raw - was) * .4
        val p = Point(l.latitude, l.longitude); fix = Fix(p, l.time, acc, kn, if (kn == null || kn < 1) null else if (l.hasBearing()) l.bearing.toDouble() else if (near) o?.cog else null)
        Trail.add(c, p, l.time, acc); return true
    }
}

/** Keeps the position, the red line and the notification going while the screen is off or another app is open: during navigation, and otherwise when that is wanted ("behind"). */
class Sailing : Service() {
    private var told = 0L
    private val listener = object : LocationListener { override fun onLocationChanged(l: Location) { if ((Nav.on || Nav.rec) && Nav.take(this@Sailing, l) && l.time - told > 4000) { told = l.time; getSystemService(NotificationManager::class.java).notify(ID, sign()) } }; @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}; override fun onProviderEnabled(p: String) {}; override fun onProviderDisabled(p: String) {} }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); now = this }
    /** After navigation or recording began or ended. */
    fun renew() { if (Nav.on || Nav.rec) getSystemService(NotificationManager::class.java).notify(ID, sign()) else { now = null; stopSelf() } }
    @SuppressLint("MissingPermission") override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("nav", "Navigation", NotificationManager.IMPORTANCE_LOW))
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, sign(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(ID, sign())
            if (i?.action == END) Nav.end(this) else if (i?.action == REST) Nav.rest(this)
            if (!Nav.on && !Nav.rec) { now = null; stopSelf() } else if (i?.action == null) getSystemService(LocationManager::class.java).run { removeUpdates(listener); if (LocationManager.GPS_PROVIDER in allProviders) requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 5f, listener) }
        } catch (_: SecurityException) { Nav.end(this); Nav.rest(this); now = null; stopSelf() }   // the location permission was taken away
        return START_NOT_STICKY
    }
    override fun onDestroy() { if (now === this) now = null; getSystemService(LocationManager::class.java).removeUpdates(listener); super.onDestroy() }
    private fun sign(): Notification {
        val g = Nav.guide(); val now = System.currentTimeMillis()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun plain() = Notification.Builder(this, "nav").setSmallIcon(R.drawable.ic_sail).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setContentIntent(open).apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
        if (!Nav.on) return plain().setContentTitle(tr("GPS is on, the red line goes on", "GPS ist an, die rote Linie läuft weiter"))
            .setContentText((if (Nav.fix == null) tr("Looking for your position…", "Suche deine Position…") else Nav.fix?.kn?.let { Both.slow(it).toString() } ?: tr("Speed unknown", "Tempo unbekannt")) + tr(", since ", ", seit ") + clock(Nav.since))
            .addAction(Notification.Action.Builder(null, tr("Stop", "Anhalten"), PendingIntent.getService(this, 3, Intent(this, Sailing::class.java).setAction(REST), PendingIntent.FLAG_IMMUTABLE)).build()).build()
        val end = PendingIntent.getService(this, 1, Intent(this, Sailing::class.java).setAction(END), PendingIntent.FLAG_IMMUTABLE)
        return plain().setContentTitle(if (g == null) tr("To ${Nav.goal}", "Ziel: ${Nav.goal}") else if (g.arrived) tr("Arrived: ${Nav.goal}", "Angekommen: ${Nav.goal}") else tr("Steer ${degrees(g.steer)} ${sector(g.steer)}", "Steuere ${degrees(g.steer)} ${sector(g.steer)}"))
            .setContentText(if (g == null) tr("Looking for your position…", "Suche deine Position…") else if (g.arrived) tr("The red line goes on until you end it", "Die rote Linie läuft weiter, bis du sie beendest") else tr("${Both.far(g.left)}, arrive ${clock(now + (g.left / Nav.pace * HOUR).toLong())}", "${Both.far(g.left)}, an ${clock(now + (g.left / Nav.pace * HOUR).toLong())}")).addAction(Notification.Action.Builder(null, tr("End navigation", "Navigation beenden"), end).build()).build()
    }
    companion object { private const val ID = 7; private const val END = "end"; private const val REST = "rest"; @SuppressLint("StaticFieldLeak") var now: Sailing? = null; private set }
}
