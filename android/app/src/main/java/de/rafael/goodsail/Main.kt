package de.rafael.goodsail

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity() {
    companion object { private var spot: Spot? = null; private var time = 0L; private var open = false }
    private val now get() = System.currentTimeMillis()
    private lateinit var geo: Geo; private lateinit var sea: Sea; private lateinit var panel: LinearLayout; private lateinit var head: LinearLayout; private lateinit var top: LinearLayout; private lateinit var body: ScrollView; private lateinit var rest: LinearLayout
    private lateinit var ageText: TextView; private lateinit var place: TextView; private lateinit var badge: TextView; private lateinit var why: TextView; private lateinit var whenText: TextView
    private lateinit var update: View; private lateinit var star: android.widget.ImageButton; private lateinit var nowButton: View; private lateinit var strip: Strip; private lateinit var legend: Legend; private lateinit var here: View; private lateinit var credit: TextView; private lateinit var play: android.widget.ImageButton
    private lateinit var root: FrameLayout; private lateinit var foot: View; private lateinit var controls: LinearLayout
    private var hours = emptyList<Slot>(); private var wide = false; private var bars = Rect(); private var fitted = false
    private val main = Handler(Looper.getMainLooper()); private var playing = false
    private val limits get() = Prefs.limits(this)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Palette.apply(this); geo = Store.geo(this); Store.load(this)
        if (spot == null || intent.getBooleanExtra("home", false)) spot = Prefs.home(this) ?: PLACES.first { it.name == "Marina del Rey" }
        wide = resources.configuration.screenWidthDp >= 680; if (wide) open = true
        build(); Alerts.plan(this)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.getBooleanExtra("home", false)) Prefs.home(this)?.let { spot = it; all() } }

    // ---- screen ----
    private fun choices(items: List<Pair<String, String>>, key: String, done: () -> Unit): View {
        val box = LinearLayout(this).apply { background = round(Palette.card, 14); setPadding(dp(3), dp(3), dp(3), dp(3)) }
        fun draw() { box.removeAllViews(); val on = Prefs.get(this, key, items[0].first)
            for ((k, n) in items) box.addView(tv(n, 14.5f, k == on, if (k == on) Palette.bg else Palette.ink).apply { gravity = Gravity.CENTER; background = pressable(if (k == on) Palette.teal else Palette.card, 11); setPadding(dp(12), 0, dp(12), 0); isSelected = k == on; isClickable = true; isFocusable = true
                setOnClickListener { Prefs.set(this@MainActivity, key, k); draw(); done() } }, LinearLayout.LayoutParams(-2, dp(38))) }
        draw(); return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(box); layoutParams = LinearLayout.LayoutParams(-2, -2) }
    }
    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(Palette.bg) }
        sea = Sea(this, geo).apply { layer = Prefs.get(context, "layer", "wind"); base = Prefs.get(context, "base", "simple"); contentDescription = "Map. Tap the place name below for a list of places."; onTap = { s -> choose(s) } }
        root.addView(sea, FrameLayout.LayoutParams(-1, -1))
        // Everything on the map is small, so the map stays visible: one bar with its colours at the top, round buttons at the right.
        ageText = tv("", 11.5f); update = sign(R.drawable.ic_update, "Update the forecast", Palette.bg, Palette.teal) { Store.update(this) }
        head = column(update, sign(R.drawable.ic_layers, "Map style", back = Palette.card) { styles() }, sign(R.drawable.ic_settings, "Settings", back = Palette.card) { settings() }).apply { for (i in 0 until childCount) (getChildAt(i).layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(6) }
        controls = column(choices(LAYERS, "layer") { sea.layer = Prefs.get(this, "layer", "wind"); legend.scale = SCALES.getValue(sea.layer); sea.paintField(); sea.invalidate() })
        legend = Legend(this).apply { scale = SCALES.getValue(sea.layer) }; credit = tv("", 10.5f)
        foot = row(ageText, credit).apply { background = round((Palette.card and 0xFFFFFF) or 0xCC000000.toInt(), 8); setPadding(dp(6), dp(2), dp(6), dp(2)) }; credits()
        here = sign(R.drawable.ic_here, "Show my position", back = Palette.card) { locate() }; nowButton = btn("Now") { play(false); setTime(now) }.apply { background = pressable(Palette.card, 24); visibility = View.GONE }

        place = tv("", 18f, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL; minHeight = dp(44); isClickable = true; isFocusable = true; background = pressable(Palette.bg, 10); setOnClickListener { places() } }
        star = sign(R.drawable.ic_home, "Set as home spot") { Prefs.home(this, spot!!); Toast.makeText(this, "Home spot: ${spot!!.name}", Toast.LENGTH_SHORT).show(); Alerts.plan(this); show(); if (!Alerts.allowed(this) && Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2) }
        badge = tv("", 15f, true).apply { setPadding(dp(10), dp(5), dp(10), dp(5)) }; why = tv("", 14f).apply { maxLines = if (open) 8 else 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, 0, 0, dp(4)) }; whenText = tv("", 13.5f, true)
        play = sign(R.drawable.ic_play, "Play the forecast", back = Palette.cardHi) { play(!playing) }
        strip = Strip(this).apply { contentDescription = "Time"; setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { invalidate(); if (user) { play(false); hours.getOrNull(p)?.let { setTime(it.t, true) } } }; override fun onStartTrackingTouch(s: SeekBar) {}; override fun onStopTrackingTouch(s: SeekBar) { details() } }) }
        val grip = FrameLayout(this).apply { addView(View(context).apply { background = round(Palette.mute, 3) }, FrameLayout.LayoutParams(dp(40), dp(4), Gravity.CENTER)); contentDescription = "Show more or less"; isClickable = true; isFocusable = true; setOnClickListener { slide(!open) } }
        val hoursBox = column(whenText).apply { addView(strip, LinearLayout.LayoutParams(-1, dp(46))) }.grow(); (play.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
        top = column(row(place.grow(), star, badge), why, row(play, hoursBox)); top.setPadding(dp(14), 0, dp(14), dp(4))
        rest = column().apply { setPadding(dp(14), dp(4), dp(14), dp(24)) }; body = ScrollView(this).apply { addView(rest) }
        panel = object : LinearLayout(this) {   // a swipe up or down on the upper part opens and closes it
            var x0 = 0f; var y0 = 0f
            override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
                if (wide) return false
                when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y }; MotionEvent.ACTION_MOVE -> { val dy = e.y - y0; if (y0 < body.top && y0 < this@MainActivity.top.top + why.bottom && abs(dy) > dp(18) && abs(dy) > abs(e.x - x0) * 1.5f) { slide(dy < 0); return true } } }
                return false
            }
            override fun onTouchEvent(e: MotionEvent) = true
        }.apply { orientation = LinearLayout.VERTICAL; background = round(Palette.bg, 22).apply { if (!wide) cornerRadii = FloatArray(8) { if (it < 4) dp(22).toFloat() else 0f } } }
        if (!wide) panel.addView(grip, LinearLayout.LayoutParams(-1, dp(18)))
        panel.addView(top); panel.addView(body, LinearLayout.LayoutParams(-1, 0))
        root.addView(foot, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START)); root.addView(here, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM or Gravity.END)); root.addView(nowButton, FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM or Gravity.END))
        root.addView(legend, FrameLayout.LayoutParams(dp(264), -2, Gravity.TOP or Gravity.START)); root.addView(controls, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START)); root.addView(head, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        root.addView(panel, FrameLayout.LayoutParams(if (wide) dp(380) else -1, -2, Gravity.BOTTOM or Gravity.START))
        root.setOnApplyWindowInsetsListener { _, i -> bars = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { Rect(it.left, it.top, it.right, it.bottom) } else Rect(); place(); i }
        head.addOnLayoutChangeListener { _, _, a, _, b, _, c, _, e -> if (b - a != e - c) root.post { place() } }; top.addOnLayoutChangeListener { _, _, a, _, b, _, c, _, e -> if (b - a != e - c) root.post { place() } }
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) root.post { place() } }
        setContentView(root); if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
    }
    private fun styles() = android.widget.PopupMenu(this, head.getChildAt(1)).run {
        BASES.forEachIndexed { i, (k, n) -> menu.add(1, i, i, n).isChecked = k == sea.base }; menu.setGroupCheckable(1, true, true)
        setOnMenuItemClickListener { sea.base = BASES[it.itemId].first; Prefs.set(this@MainActivity, "base", sea.base); credits(); sea.invalidate(); true }; show()
    }
    private fun credits() { credit.text = " · NOAA · © OpenStreetMap" + when (sea.base) { "chart" -> " · not for navigation"; "photo" -> " · USGS"; else -> "" } }
    private fun View.edges(l: Int = -1, t: Int = -1, r: Int = -1, b: Int = -1) { val p = layoutParams as FrameLayout.LayoutParams; val o = listOf(p.leftMargin, p.topMargin, p.rightMargin, p.bottomMargin); if (l >= 0) p.leftMargin = l; if (t >= 0) p.topMargin = t; if (r >= 0) p.rightMargin = r; if (b >= 0) p.bottomMargin = b; if (o != listOf(p.leftMargin, p.topMargin, p.rightMargin, p.bottomMargin)) layoutParams = p }
    private fun View.high(h: Int) { if (layoutParams.height != h) { layoutParams.height = h; requestLayout() } }
    private fun openHeight() = max(0, root.height - bars.top - dp(8) - top.height - dp(if (wide) 16 else 18) - bars.bottom)
    /** Puts everything between the system bars and next to the panel. */
    private fun place() {
        if (root.height == 0 || top.height == 0 || head.height == 0) return
        val g = dp(8); val low = (if (wide) 0 else dp(18) + top.height) + bars.bottom; val side = if (wide) dp(380) + bars.left + g else bars.left; val bottom = if (wide) bars.bottom else low
        controls.edges(side + g, bars.top + g); legend.edges(side + g, bars.top + g + controls.height + dp(4)); head.edges(t = bars.top + g, r = bars.right + g)
        panel.edges(if (wide) bars.left + g else 0); panel.setPadding(0, if (wide) dp(8) else 0, 0, bars.bottom)
        foot.edges(side + g, b = bottom + dp(6)); here.edges(r = bars.right + g, b = bottom + g); nowButton.edges(r = bars.right + g + dp(54), b = bottom + g)
        if (!sliding) body.high(if (open) openHeight() else 0)
        sea.free = Rect(if (wide) side else 0, bars.top + g + controls.height + legend.height, bars.right, bottom)
        if (!fitted) { fitted = true; if (Sea.zoom == 0.0) sea.fit() }
    }
    private var sliding = false
    private fun slide(to: Boolean) {
        if (wide || sliding || open == to) return; open = to; why.maxLines = if (to) 8 else 2; if (to) details(); sliding = true
        ValueAnimator.ofInt(body.height, if (to) openHeight() else 0).apply { duration = 220; addUpdateListener { body.high(it.animatedValue as Int); if (it.animatedFraction == 1f) { sliding = false; root.post { place() } } }; start() }
    }

    // ---- content ----
    private fun choose(s: Spot) { spot = s; show() }
    private fun places() { val home = Prefs.home(this); val all = listOfNotNull(home?.let { "Home spot: ${it.name}" to it }) + PLACES.map { "${MARKS[sea.levels[it.name] ?: NONE]}  ${it.name}" to it }
        AlertDialog.Builder(this).setTitle("Places").setItems(all.map { it.first }.toTypedArray()) { _, i -> choose(all[i].second); sea.go(all[i].second) }.show() }
    private fun expired() = Store.fc?.let { now > it.end } ?: false
    private fun ages() {
        val f = Store.fc; val old = f != null && now - f.made > 15 * HOUR; update.isEnabled = !Store.busy; update.alpha = if (Store.busy) .5f else 1f
        ageText.text = when { Store.busy -> "Updating…"; f == null -> if (Store.failed) "No connection, nothing saved yet" else "Loading…"; else -> "${if (Store.failed) "Offline ·" else "From"} ${age(now - f.made)}${if (old) ", outdated" else ""}" }
        ageText.setTextColor(if (old || (f == null && Store.failed)) Palette.red else Palette.ink)
    }
    /** After new data, new limits or a new hour. */
    private fun all() {
        ages(); val f = Store.fc
        if (f == null) { place.text = spot!!.name; badge.text = "…"; why.text = "The first forecast needs a connection."; return }
        if (time < Store.first() || time > f.end) time = Store.first()
        show()
    }
    private fun levels() { val l = limits; sea.levels = PLACES.associate { it.name to if (expired()) NONE else Store.rating(this, it, time, l).level } }
    private fun show() {
        val s = spot ?: return; place.text = "${s.name} ▾"; val h = Prefs.home(this); val isHome = h != null && h.lat == s.lat && h.lon == s.lon; star.setImageResource(if (isHome) R.drawable.ic_home_full else R.drawable.ic_home); star.setColorFilter(if (isHome) Palette.teal else Palette.ink); star.visibility = if (inArea(s.lat, s.lon)) View.VISIBLE else View.INVISIBLE; star.contentDescription = if (isHome) "This is your home spot" else "Set as home spot"
        if (Store.fc == null) { sea.spot = s; sea.invalidate(); return }
        hours = Store.hours(this, s, limits); strip.hours = hours; setTime(time, false)
    }
    private fun setTime(t: Long, light: Boolean = false) {
        val f = Store.fc ?: return; time = t.coerceIn(Store.first(), f.end) / HOUR * HOUR; strip.progress = ((time - hours[0].t) / HOUR).toInt(); strip.invalidate()
        sea.time = time; sea.spot = spot; levels(); sea.paintField(); sea.invalidate(); moment(); if (!light) details()
    }
    private fun moment() {
        val s = spot ?: return; val f = Store.fc ?: return; val r = Store.rating(this, s, time, limits); val v = f.at(f.hour(time), s.lat, s.lon); var l = r.level
        if (expired()) { l = BAD; badge.text = "Forecast is over"; why.text = "The saved forecast has ended. Update as soon as you have a connection." }
        else { badge.text = "${MARKS[l]} ${WORDS[l]}"; why.text = if (!inArea(s.lat, s.lon)) "Outside the forecast area, which is Southern California (the dashed box)." else if (l == NONE && v.wave == null) (if (geo.onLand(s.lat, s.lon)) "This spot is on land. Tap the water." else "There is no wave forecast here, so no rating.") else r.sentence }
        badge.setTextColor(levelColour(l)); badge.background = round(Palette.card, 12).apply { setStroke(dp(2), levelColour(l)) }
        nowButton.visibility = if (time == Store.first()) View.GONE else View.VISIBLE; whenText.text = "${dayText(time)}, ${clock(time)}${if (time == Store.first() && !expired()) " (now)" else ""}"; if (Build.VERSION.SDK_INT >= 30) strip.stateDescription = "${whenText.text}: ${badge.text}"
    }
    private fun title(s: String) = tv(s, 16f, true).apply { setPadding(0, dp(14), 0, dp(8)) }
    private fun note(s: String, c: Int = Palette.mute) = tv(s, 13.5f, false, c).apply { setPadding(0, dp(4), 0, dp(4)) }
    private fun card(t: String, x: Two, extra: String = "") = column(tv(t, 13f, false, Palette.mute), tv(x.a, 20f, true), tv(x.b, 15f), tv(extra, 12.5f, false, Palette.mute)).apply { background = round(Palette.card, 14); setPadding(dp(12), dp(10), dp(12), dp(10)) }
    private fun grid(k: List<View>) { val n = 2; for (i in k.indices step n) rest.addView(LinearLayout(this).apply { isBaselineAligned = false; for (j in 0 until n) addView(k.getOrNull(i + j) ?: View(context), LinearLayout.LayoutParams(0, -1, 1f).apply { if (j > 0) marginStart = dp(8) }) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
    private fun from(d: Double?, w: String = "from") = if (d == null) "" else "$w ${sector(d)} (${d.roundToInt()}°)"
    private fun details() {
        val s = spot ?: return; val f = Store.fc ?: return; if (!open) return; val y = body.scrollY; rest.removeAllViews(); if (!inArea(s.lat, s.lon)) return rest.addView(note("There are no wind, wave, tide or warning data here. Tap a spot inside the dashed box.")); val v = f.at(f.hour(time), s.lat, s.lon); val warn = Store.warningsAt(this, s)
        if (warn.isNotEmpty()) { rest.addView(title("Official warnings")); for (w in warn) { val more = note(w.text, Palette.ink).apply { visibility = View.GONE }
            rest.addView(cardBox(tv(w.event, 16f, true, levelColour(w.level)), note("${dayText(w.from)} ${clock(w.from)} to ${dayText(w.to)} ${clock(w.to)} · tap for the text"), more).apply { isClickable = true; isFocusable = true; setOnClickListener { more.visibility = if (more.visibility == View.GONE) View.VISIBLE else View.GONE } }) } }
        if (Store.warnings == null || now - Store.warningsMade > 6 * HOUR) rest.addView(note(if (Store.warnings == null) "Official warnings aren't loaded yet." else "Warnings were last checked ${age(now - Store.warningsMade)}. There may be new ones.", Palette.red))
        rest.addView(title("Forecast for ${dayText(time)}, ${clock(time)}")); val k = ArrayList<View>()
        v.wind?.let { k += card("Wind", Both.speed(it), from(v.wdir)) }; v.gust?.let { k += card("Gusts", Both.speed(it)) }; v.wave?.let { k += card("Waves", Both.height(it), (v.wper?.let { p -> "${r(p)} s apart, " } ?: "") + from(v.wvdir)) }
        v.vis?.let { k += card("Visibility", if (it > 9.9) Two("over 10 nm", "over 18 km") else Both.far(it)) }; if (v.wave != null) v.cur?.let { k += card("Current", Both.slow(it), from(v.cdir, "towards")) }
        val port = Store.tides.minByOrNull { miles(it.lat, it.lon, s.lat, s.lon) }; val td = port?.at(time); td?.let { k += card("Tide", Both.height(it.now), "${if (it.rising) "rising" else "falling"} · ${port.name}") }
        if (!geo.onLand(s.lat, s.lon)) geo.depth.feet(s.lat, s.lon)?.takeIf { it > 0 }?.let { k += card("Water depth, about", Both.depth(it.toDouble()), "from a 500 m grid, not for navigation") }
        grid(k); td?.let { rest.addView(note("Next: " + it.next.joinToString(", ") { w -> "${if (w.high) "high" else "low"} water ${clock(w.t)} (${Both.height(w.h)})" } + ". Above mean lower low water.")) }
        val own = Store.buoys.find { it.id == s.buoy }
        fun near(ok: (Buoy) -> Boolean) = own ?: Store.buoys.filter(ok).minByOrNull { miles(it.lat, it.lon, s.lat, s.lon) }
        fun where(b: Buoy) = miles(b.lat, b.lon, s.lat, s.lon).let { if (it < .5) "" else "${Both.far(it)} away · " } + "${b.name}, ${age(now - b.time)}"
        val live = ArrayList<View>()
        near { it.wind != null }?.let { b -> b.wind?.let { live += card("Wind measured", Both.speed(it), listOfNotNull(from(b.wdir).ifEmpty { null }, b.gust?.let { g -> "gusts ${Both.speed(g)}" }).joinToString(", ") + "\n" + where(b)) } }
        near { it.wave != null }?.let { b -> b.wave?.let { live += card("Waves measured", Both.height(it), (b.wper?.let { p -> "${r(p)} s apart · " } ?: "") + where(b)) } }; near { it.water != null }?.let { b -> b.water?.let { live += card("Water temperature", Both.temp(it), where(b)) } }
        if (live.isNotEmpty()) { rest.addView(title("Measured")); grid(live) }
        if (hours.any { it.v.wind != null }) { rest.addView(title("Wind and gusts, next 3 days")); rest.addView(cardBox(Plot(this, hours, limits, strip.progress), note("Left kn, right km/h. Solid: wind. Dotted: gusts. Dashed: your wind limit."))) }
        if (hours.any { it.level != NONE }) { rest.addView(title("Good daylight windows")); val w = windows(hours); if (w.isEmpty()) rest.addView(note("None of 3 hours or more in this forecast. Warnings count too.")); for (x in w) rest.addView(tv("${dayText(x.first)}, ${clock(x.first)} to ${clock(x.last)}", 15f).apply { setPadding(0, dp(3), 0, dp(3)) }) }
        rest.addView(note("All times are Pacific time. Goodsail helps with planning. It doesn't replace nautical charts, the official marine forecast or your own judgement. Wind close behind islands and inside harbours is less exact.").apply { setPadding(0, dp(14), 0, 0) }); body.post { body.scrollTo(0, y) }
    }
    private val tick = object : Runnable { override fun run() { if (!playing) return; val f = Store.fc ?: return; setTime(if (time + HOUR > f.end) Store.first() else time + HOUR, true); main.postDelayed(this, 700) } }
    private fun play(on: Boolean) { if (on == playing) return; playing = on && Store.fc != null; main.removeCallbacks(tick); play.setImageResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play); play.contentDescription = if (playing) "Stop" else "Play the forecast"; if (playing) main.postDelayed(tick, 300) else details() }

    // ---- position: only while the app is open, never sent anywhere ----
    private var watching = false; private var follow = false
    private val listener = object : LocationListener { override fun onLocationChanged(l: Location) = position(l); @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}; override fun onProviderEnabled(p: String) {}; override fun onProviderDisabled(p: String) {} }
    private fun position(l: Location) {
        val s = Spot("My position", l.latitude, l.longitude); sea.me = s; sea.invalidate()
        if (follow) { follow = false; sea.go(s); choose(s); if (!inArea(s.lat, s.lon)) Toast.makeText(this, "You are outside the forecast area (the dashed box).", Toast.LENGTH_LONG).show() }
        else if (spot?.name == "My position" && miles(spot!!.lat, spot!!.lon, s.lat, s.lon) > .1) choose(s)
    }
    private fun granted() = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun locate() { if (!granted()) return requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1); follow = true; watching = true; watch() }
    @SuppressLint("MissingPermission") private fun watch() {
        val m = getSystemService(LocationManager::class.java); val p = m.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
        if (p.isEmpty()) { follow = false; Toast.makeText(this, "Location is switched off on this phone.", Toast.LENGTH_LONG).show(); return }
        m.removeUpdates(listener); var asked = false; for (x in p) try { m.requestLocationUpdates(x, 5000, 10f, listener); asked = true } catch (_: SecurityException) { /* only the rough position is allowed */ }
        if (!asked) return
        p.mapNotNull { try { m.getLastKnownLocation(it) } catch (_: SecurityException) { null } }.filter { now - it.time < 120_000 }.maxByOrNull { it.time }?.let(::position) ?: Toast.makeText(this, "Looking for your position…", Toast.LENGTH_SHORT).show()
    }
    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) { if (code == 1) { if (granted()) locate() else Toast.makeText(this, "Without location access the map can't show your position.", Toast.LENGTH_LONG).show() } }

    // ---- life ----
    private val changed: () -> Unit = { all() }
    private val net = object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: Network) { main.post { if (Store.failed) Store.update(this@MainActivity) } } }
    private val minute = object : Runnable { override fun run() { ages(); if (now - Store.obsMade > 30 * 60_000 && !Store.failed) Store.update(this@MainActivity); if (Store.fc != null && time < Store.first()) all(); main.postDelayed(this, 60_000) } }
    override fun onStart() { super.onStart(); Store.listeners += changed; all(); if (now - Store.obsMade > 15 * 60_000 || Store.fc == null) Store.update(this); getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(net); main.postDelayed(minute, 60_000); if (watching && granted()) watch() }
    override fun onStop() { super.onStop(); play(false); Store.listeners -= changed; main.removeCallbacks(minute); getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(net); getSystemService(LocationManager::class.java).removeUpdates(listener) }
    @Deprecated("") override fun onBackPressed() { if (open && !wide) slide(false) else @Suppress("DEPRECATION") super.onBackPressed() }
    private fun settings() = startActivity(Intent(this, SettingsActivity::class.java))
}
