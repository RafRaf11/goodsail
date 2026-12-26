package de.rafael.goodsail

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
    companion object { private var spot: Spot? = null; private var time = 0L; private var open = false
        private var routing = false; private var leg = -1; private var pick: String? = null   // the route check: on, the chosen hour under way, which end the next tap sets
    }
    private val now get() = System.currentTimeMillis()
    private lateinit var geo: Geo; private lateinit var sea: Sea; private lateinit var needle: Needle; private lateinit var panel: LinearLayout; private lateinit var head: LinearLayout; private lateinit var top: LinearLayout; private lateinit var body: ScrollView; private lateinit var rest: LinearLayout
    private lateinit var ageText: TextView; private lateinit var place: TextView; private lateinit var badge: TextView; private lateinit var why: TextView; private lateinit var whenText: TextView
    private lateinit var update: View; private lateinit var ring: Turning; private lateinit var notice: Notice; private var asked = false; private var turn: android.animation.ObjectAnimator? = null; private lateinit var star: android.widget.ImageButton; private lateinit var close: View; private lateinit var nowButton: View; private lateinit var strip: Strip; private lateinit var legend: Legend; private lateinit var here: View; private lateinit var credit: TextView; private lateinit var play: android.widget.ImageButton; private lateinit var go: android.widget.Button
    private lateinit var root: FrameLayout; private lateinit var foot: View; private lateinit var controls: LinearLayout
    private var hours = emptyList<Slot>(); private var wide = false; private var tall = false; private var bars = Rect(); private var fitted = false
    private val main = Handler(Looper.getMainLooper()); private var playing = false
    private val limits get() = Prefs.limits(this)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Palette.apply(this); if (Store.ready) return begin()
        setContentView(FrameLayout(this).apply { setBackgroundColor(Palette.bg); addView(tv("Goodsail", 22f, true, Palette.teal).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1)) })
        Store.prepare(this) { if (!isDestroyed && !isFinishing) { begin(); if (started) live(true) } }
    }
    private var begun = false; private var started = false
    /** Builds the screen, once the map and the saved forecast are read. */
    private fun begin() {
        begun = true; geo = Store.geo(this); Trail.load(this); if (Nav.on) { routing = true; watching = true }
        if (spot == null || intent.getBooleanExtra("home", false)) spot = Prefs.home(this) ?: PLACES.first { it.name == "Marina del Rey" }
        resources.configuration.run { wide = screenWidthDp >= 680 && screenWidthDp > screenHeightDp; tall = !wide && screenWidthDp >= 600 }; if (wide || tall) open = true   // wide: panel at the side; tall (a tablet held upright): map above, panel below; phone: panel slides over the map
        build(); Alerts.plan(this)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (begun && i.getBooleanExtra("home", false)) Prefs.home(this)?.let { spot = it; all() } }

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
        sea = Sea(this, geo).apply { layer = Prefs.get(context, "layer", "wind"); base = Prefs.get(context, "base", "simple"); contentDescription = "Map. Tap the place name below for a list of places."; onTap = { s -> choose(s) }; onLeg = { i -> under(i) } }
        root.addView(sea, FrameLayout.LayoutParams(-1, -1)); needle = Needle(this).apply { visibility = View.GONE }; root.addView(needle, FrameLayout.LayoutParams(dp(100), dp(100))); sea.needle = needle; needle.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sea.invalidate() }
        // Everything on the map is small, so the map stays visible: one bar with its colours at the top, round buttons at the right.
        ageText = tv("", 11.5f); update = sign(R.drawable.ic_update, "Update the forecast", Palette.bg, Palette.teal) { asked = true; Store.update(this); updating() }; ring = Turning(update, Palette.bg); notice = Notice(this)
        head = column(update, sign(R.drawable.ic_layers, "Map style", back = Palette.card) { styles() }, sign(R.drawable.ic_settings, "Settings", back = Palette.card) { settings() }).apply { for (i in 0 until childCount) (getChildAt(i).layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(6) }
        controls = column(choices(LAYERS, "layer") { sea.layer = Prefs.get(this, "layer", "wind"); legend.scale = SCALES.getValue(sea.layer); sea.paintField(); sea.invalidate() })
        legend = Legend(this).apply { scale = SCALES.getValue(sea.layer) }; credit = tv("", 10.5f)
        foot = row(ageText, credit).apply { background = round((Palette.card and 0xFFFFFF) or 0xCC000000.toInt(), 8); setPadding(dp(6), dp(2), dp(6), dp(2)) }; credits()
        here = sign(R.drawable.ic_here, "Show my position", back = Palette.card) { locate() }; nowButton = btn("Now") { play(false); setTime(now) }.apply { background = pressable(Palette.card, 24); visibility = View.GONE }

        place = tv("", 18f, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL; minHeight = dp(44); isClickable = true; isFocusable = true; background = pressable(Palette.bg, 10); setOnClickListener { if (routing) slide(true) else places() } }
        close = sign(R.drawable.ic_close, "Close the route") { if (Nav.on) Nav.end(this) else route(false) }
        go = btn("Start", true) { if (Nav.on) reroute() else navigate() }.apply { (layoutParams as LinearLayout.LayoutParams).apply { marginEnd = 0; marginStart = dp(12) } }
        star = sign(R.drawable.ic_home, "Set as home spot") { Prefs.home(this, spot!!); Toast.makeText(this, "Home spot: ${spot!!.name}", Toast.LENGTH_SHORT).show(); Alerts.plan(this); show(); if (!Alerts.allowed(this) && Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2) }
        badge = tv("", 15f, true).apply { setPadding(dp(10), dp(5), dp(10), dp(5)) }; why = tv("", 14f).apply { maxLines = lines(); ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, 0, 0, dp(4)) }; whenText = tv("", 13.5f, true)
        play = sign(R.drawable.ic_play, "Play the forecast", back = Palette.cardHi) { play(!playing) }
        strip = Strip(this).apply { contentDescription = "Time"; setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { invalidate(); if (user) { play(false); hours.getOrNull(p)?.let { setTime(it.t, true) } } }; override fun onStartTrackingTouch(s: SeekBar) {}; override fun onStopTrackingTouch(s: SeekBar) { details() } }) }
        val grip = FrameLayout(this).apply { addView(View(context).apply { background = round(Palette.mute, 3) }, FrameLayout.LayoutParams(dp(40), dp(4), Gravity.CENTER)); contentDescription = "Show more or less"; isClickable = true; isFocusable = true; setOnClickListener { slide(!open) } }
        val hoursBox = column(whenText).apply { addView(strip, LinearLayout.LayoutParams(-1, dp(46))) }.grow(); (play.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
        top = column(row(place.grow(), star, close, badge), why, row(play, hoursBox, go)); top.setPadding(dp(14), 0, dp(14), dp(4))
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
        root.addView(legend, FrameLayout.LayoutParams(dp(264), -2, Gravity.TOP or Gravity.START)); root.addView(controls, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START)); root.addView(head, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)); root.addView(notice, FrameLayout.LayoutParams(dp(264), -2, Gravity.TOP or Gravity.START))
        root.addView(panel, FrameLayout.LayoutParams(if (wide) dp(380) else -1, -2, Gravity.BOTTOM or Gravity.START))
        root.setOnApplyWindowInsetsListener { _, i -> bars = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { Rect(it.left, it.top, it.right, it.bottom) } else Rect(); place(); i }
        head.addOnLayoutChangeListener { _, _, a, _, b, _, c, _, e -> if (b - a != e - c) root.post { place() } }; top.addOnLayoutChangeListener { _, _, a, _, b, _, c, _, e -> if (b - a != e - c) root.post { place() } }
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) root.post { place() } }
        setContentView(root); if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
    }
    private fun styles() = android.widget.PopupMenu(this, head.getChildAt(1)).run {
        BASES.forEachIndexed { i, (k, n) -> menu.add(1, i, i, n).isChecked = k == sea.base }; menu.setGroupCheckable(1, true, true)
        setOnMenuItemClickListener { sea.base = BASES[it.itemId].first; sea.fling(); Prefs.set(this@MainActivity, "base", sea.base); credits(); sea.invalidate(); true }; show()
    }
    /** The button turns and fills its ring during an update; whoever pressed it also gets told what happens. */
    private fun updating() {
        // Pressed during an automatic update it just shows the message.
        if (Store.busy) {
            ring.part = Store.part; if (turn == null) { update.foreground = ring; turn = android.animation.ObjectAnimator.ofFloat(update, "rotation", 0f, 360f).apply { duration = 1100; repeatCount = -1; interpolator = android.view.animation.LinearInterpolator(); start() } }
            if (asked) notice.show(tr("Updating the forecast", "Vorhersage wird aktualisiert"), when (Store.getting) { "obs.json" -> tr("Buoy readings", "Messwerte der Bojen"); "warnings.json" -> tr("Warnings", "Warnungen"); "tides.json" -> tr("Tides", "Gezeiten"); else -> tr("Wind, gusts, waves and current", "Wind, Böen, Wellen und Strömung") }, Store.part)
            return
        }
        turn?.cancel(); turn = null; update.rotation = 0f; update.foreground = null
        if (!asked) return; asked = false; val f = Store.fc
        when {
            Store.failed -> notice.show(tr("Couldn't update everything", "Nicht alles aktualisiert"), if (f == null) tr("No connection, and nothing is saved yet.", "Keine Verbindung und noch nichts gespeichert.") else tr("No connection. The saved forecast stays, from ${age(now - f.made)}.", "Keine Verbindung. Die gespeicherte Vorhersage bleibt (${age(now - f.made)})."), sign = "!", color = Palette.amber, stay = 7000)
            f != null -> notice.show(if (Store.renewed) tr("New forecast", "Neue Vorhersage") else tr("Up to date", "Alles aktuell"), (if (Store.renewed) tr("Made ", "Berechnet ") else tr("No newer forecast yet, this one was made ", "Es gibt noch keine neuere. Berechnet ")) + age(now - f.made) + tr(". Buoys, warnings and tides are fresh.", ". Bojen, Warnungen und Gezeiten sind frisch."), sign = "✓", stay = 5000)
        }
    }
    private fun credits() { credit.text = " · NOAA · © OpenStreetMap" + when (sea.base) { "chart" -> " · not for navigation"; "photo" -> " · Esri, Maxar, Earthstar Geographics"; else -> "" } }
    private fun View.edges(l: Int = -1, t: Int = -1, r: Int = -1, b: Int = -1) { val p = layoutParams as FrameLayout.LayoutParams; val o = listOf(p.leftMargin, p.topMargin, p.rightMargin, p.bottomMargin); if (l >= 0) p.leftMargin = l; if (t >= 0) p.topMargin = t; if (r >= 0) p.rightMargin = r; if (b >= 0) p.bottomMargin = b; if (o != listOf(p.leftMargin, p.topMargin, p.rightMargin, p.bottomMargin)) layoutParams = p }
    private fun View.high(h: Int) { if (layoutParams.height != h) { layoutParams.height = h; requestLayout() } }
    private fun openHeight() = max(0, (if (tall) (root.height * .44).toInt() else root.height - bars.top - dp(8)) - top.height - dp(if (wide) 16 else 18) - bars.bottom)
    /** Puts everything between the system bars and next to the panel. */
    private fun place() {
        if (root.height == 0 || top.height == 0 || head.height == 0) return
        val g = dp(8); val low = (if (wide) 0 else dp(18) + top.height + if (tall && open) openHeight() else 0) + bars.bottom; val side = if (wide) dp(380) + bars.left + g else bars.left; val bottom = if (wide) bars.bottom else low
        controls.edges(side + g, bars.top + g); legend.edges(side + g, bars.top + g + controls.height + dp(4)); notice.edges(side + g, bars.top + g + controls.height + legend.height + dp(12)); head.edges(t = bars.top + g, r = bars.right + g)
        panel.edges(if (wide) bars.left + g else 0); panel.setPadding(0, if (wide) dp(8) else 0, 0, bars.bottom)
        foot.edges(side + g, b = bottom + dp(6)); here.edges(r = bars.right + g, b = bottom + g); nowButton.edges(r = bars.right + g + dp(54), b = bottom + g)
        if (!sliding) body.high(if (open) openHeight() else 0)
        sea.free = Rect(if (wide) side else 0, bars.top + g + controls.height + legend.height, bars.right, bottom)
        if (!fitted) { fitted = true; if (Sea.zoom == 0.0) sea.fit() }
    }
    private var sliding = false
    private fun lines() = if (open) 8 else if (Nav.on) 3 else 2
    private fun slide(to: Boolean) {
        if (wide || sliding || open == to) return; open = to; why.maxLines = lines(); if (to) details(); sliding = true
        ValueAnimator.ofInt(body.height, if (to) openHeight() else 0).apply { duration = 220; addUpdateListener { body.high(it.animatedValue as Int); if (it.animatedFraction == 1f) { sliding = false; root.post { place() } } }; start() }
    }

    // ---- content ----
    private fun choose(s: Spot) { if (routing) { pick?.let { end(it, s, true) }; return }; spot = s; show() }
    private fun places() { val home = Prefs.home(this); val all = listOfNotNull(home?.let { "Home spot: ${it.name}" to it }) + PLACES.map { "${MARKS[sea.levels[it.name] ?: NONE]}  ${it.name}" to it }
        AlertDialog.Builder(this).setTitle("Places").setItems(all.map { it.first }.toTypedArray()) { _, i -> choose(all[i].second); sea.go(all[i].second) }.show() }
    private fun expired() = Store.fc?.let { now > it.end } ?: false
    private fun ages() {
        val f = Store.fc; val old = f != null && now - f.made > 15 * HOUR; updating()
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
        if (routing) star.visibility = View.GONE; close.visibility = if (routing) View.VISIBLE else View.GONE; if (routing) place.text = if (Nav.on) "To ${Nav.goal}" else "${from?.short ?: "Start?"} → ${to?.short ?: "destination?"}"; mode()
        if (Store.fc == null) { sea.spot = s; sea.invalidate(); return }
        if (routing) replan(); hours = if (routing) plan?.slots ?: Store.hours(this, from ?: to ?: s, limits) else Store.hours(this, s, limits); strip.hours = hours; val keep = leg; setTime(time, true); if (keep >= 0 && routing && keep < sea.legs.size) under(keep) else details()
    }
    private fun setTime(t: Long, light: Boolean = false) {
        val f = Store.fc ?: return; leg = -1; time = t.coerceIn(Store.first(), f.end) / HOUR * HOUR; strip.progress = ((time - hours[0].t) / HOUR).toInt(); strip.invalidate()
        trip = if (routing) plan?.trip?.invoke(time) else null; mapRoute(); sea.time = time; sea.spot = spot; levels(); sea.paintField(); sea.invalidate(); moment(); if (!light) details()
    }
    private fun moment() {
        go.visibility = if (routing && trip != null && pick == null) View.VISIBLE else View.GONE; if (Nav.on) return navMoment(); if (go.text != "Start" || go.contentDescription == null) { go.text = "Start"; go.contentDescription = "Start navigation" }
        if (routing) return routeMoment()
        val s = spot ?: return; val f = Store.fc ?: return; val r = Store.rating(this, s, time, limits); val v = f.at(f.hour(time), s.lat, s.lon); var l = r.level
        if (expired()) { l = BAD; badge.text = "Forecast is over"; why.text = "The saved forecast has ended. Update as soon as you have a connection." }
        else { badge.text = "${MARKS[l]} ${WORDS[l]}"; why.text = if (s.mark != null) s.mark.text else if (!inArea(s.lat, s.lon)) "Outside the forecast area, which is Southern California (the dashed box)." else if (l == NONE && v.wave == null) (if (geo.onLand(s.lat, s.lon)) "This spot is on land. Tap the water." else "There is no wave forecast here, so no rating.") else r.sentence }
        badge.setTextColor(levelColour(l)); badge.background = round(Palette.card, 12).apply { setStroke(dp(2), levelColour(l)) }
        nowButton.visibility = if (time == Store.first()) View.GONE else View.VISIBLE; whenText.text = "${dayText(time)}, ${clock(time)}${if (time == Store.first() && !expired()) " (now)" else ""}"; if (Build.VERSION.SDK_INT >= 30) strip.stateDescription = "${whenText.text}: ${badge.text}"
    }
    private fun title(s: String) = tv(s, 16f, true).apply { setPadding(0, dp(14), 0, dp(8)) }
    private fun note(s: String, c: Int = Palette.mute) = tv(s, 13.5f, false, c).apply { setPadding(0, dp(4), 0, dp(4)) }
    private fun card(t: String, x: Two, extra: String = "") = column(tv(t, 13f, false, Palette.mute), tv(x.a, 20f, true), tv(x.b, 15f), tv(extra, 12.5f, false, Palette.mute)).apply { background = round(Palette.card, 14); setPadding(dp(12), dp(10), dp(12), dp(10)) }
    private fun grid(k: List<View>, box: LinearLayout = rest) { val n = if (tall) 4 else 2; for (i in k.indices step n) box.addView(LinearLayout(this).apply { isBaselineAligned = false; for (j in 0 until n) addView(k.getOrNull(i + j) ?: View(context), LinearLayout.LayoutParams(0, -1, 1f).apply { if (j > 0) marginStart = dp(8) }) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
    private fun from(d: Double?, w: String = "from") = if (d == null) "" else "$w ${sector(d)} (${d.roundToInt()}°)"
    private fun rule(a: Area, at: String?, ships: String?): View = column(*listOfNotNull(tv(a.name, 16f, true), at?.let { tv(it, 14f) }, tv(listOfNotNull(ships, a.text).joinToString(" "), 14f).apply { setPadding(0, dp(3), 0, 0) }, a.rule.takeIf { it.isNotEmpty() }?.let { tv(it, 12.5f, false, Palette.mute) }).toTypedArray()).apply {
        val side = if (a.kind in ASK) Palette.amber else 0xFFA81E80.toInt(); background = android.graphics.drawable.LayerDrawable(arrayOf(round(side, 14), round(Palette.card, 14))).apply { setLayerInset(1, dp(5), 0, 0, 0) }; setPadding(dp(16), dp(10), dp(12), dp(10)); layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }
    private fun details() {
        val s = spot ?: return; val f = Store.fc ?: return; if (!open) return; if (Nav.on) return navDetails(); if (routing) return routeDetails(); val y = body.scrollY; rest.removeAllViews(); news = null; if (!inArea(s.lat, s.lon)) return rest.addView(note("There are no wind, wave, tide or warning data here. Tap a spot inside the dashed box.")); val v = f.at(f.hour(time), s.lat, s.lon); val warn = Store.warningsAt(this, s); s.mark?.let { m -> rest.addView(title("On the chart")); rest.addView(cardBox(tv(listOf(m.name, m.label).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { m.title }, 16f, true), tv(m.text, 14f), note("${spotName(s.lat, s.lon)} · NOAA charts, ${geo.chart.made}")), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
        if (!geo.onLand(s.lat, s.lon)) rest.addView(entry(s))
        geo.areasAt(s).let { a -> if (a.isNotEmpty()) { rest.addView(title("Lanes and restricted areas here")); for (x in a) rest.addView(rule(x, null, x.flowAt(Point(s.lat, s.lon))?.let { "Ships go towards ${sector(it)} (${it.roundToInt()}°)." })) } }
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
    private val tick = object : Runnable { override fun run() { if (!playing) return; val f = Store.fc ?: return; if (trip != null) under((leg + 1) % sea.legs.size) else setTime(if (time + HOUR > f.end) Store.first() else time + HOUR, true); main.postDelayed(this, 700) } }
    private fun play(on: Boolean) { if (on == playing) return; playing = on && Store.fc != null; main.removeCallbacks(tick); play.setImageResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play); play.contentDescription = if (playing) "Stop" else "Play the forecast"; if (playing) main.postDelayed(tick, 300) else details() }

    // ---- route check ---- start, destination and speed stay on this phone
    private var plan: Plan? = null; private var trip: Voyage? = null; private var news: LinearLayout? = null
    private val from get() = Prefs.spot(this, "from"); private val to get() = Prefs.spot(this, "to"); private val speed get() = Prefs.get(this, "speed", "").toDoubleOrNull() ?: 5.0
    private fun replan() { val a = from; val b = to; plan = if (a != null && b != null) Store.plan(this, a, b, speed, limits, plan) else null }
    private fun mapRoute() { sea.routing = routing; sea.nav = Nav.on; sea.ends = if (routing) listOfNotNull(from?.let { "A" to it }, to?.let { "B" to it }) else emptyList(); sea.way = if (trip != null) plan!!.way else emptyList(); sea.legs = trip?.legs.orEmpty(); sea.leg = leg }
    private fun missing() = if (from == null) "from" else if (to == null) "to" else null
    private fun route(on: Boolean) { play(false); routing = on; leg = -1; pick = if (on) missing() else null; all(); if (on) sea.view() }
    private fun route(a: Spot?, b: Spot?) { Prefs.spot(this, "from", a); Prefs.spot(this, "to", b); route(true) }
    /** Sets one end. After a tap on the map the view stays as it is, once there is a route. */
    private fun end(k: String, s: Spot, tapped: Boolean = false) {
        val wrong = if (!inArea(s.lat, s.lon)) "There is no forecast outside the dashed box." else if (geo.onLand(s.lat, s.lon)) "That spot is on land. Tap the water." else null
        if (wrong != null) return Toast.makeText(this, wrong, Toast.LENGTH_LONG).show()
        val had = trip != null; Prefs.spot(this, k, s); leg = -1; pick = missing(); all(); if (!tapped || !had) sea.view()
    }
    /** Shows one hour under way: its wind on the map and its rating. */
    private fun under(i: Int) { val t = sea.legs.getOrNull(i) ?: return; leg = i; sea.leg = i; sea.time = ((t.t + HOUR / 2) / HOUR * HOUR).coerceAtMost(Store.fc!!.end); val l = limits; sea.levels = PLACES.associate { it.name to Store.rating(this, it, sea.time, l).level }; sea.paintField(); sea.invalidate(); moment(); if (!playing) details() }
    private fun weekday(t: Long, than: Long) = (if (dayText(t) == dayText(than)) "" else dayText(t).substringBefore(",") + " ") + clock(t)
    private fun entry(s: Spot): View {
        val home = Prefs.home(this); fun same(o: Spot?) = o != null && o.lat == s.lat && o.lon == s.lon
        fun b(t: String, f: () -> Unit) = btn(t, false, f).apply { layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4); marginStart = dp(4); topMargin = dp(4) }; setPadding(dp(6), 0, dp(6), 0) }
        return row(b("Route from here") { route(s, to?.takeIf { !same(it) }) }, b("Route to here") { route((from ?: home)?.takeIf { !same(it) } ?: home?.takeIf { !same(it) }, s) })
    }
    private fun routeMoment() {
        val v = trip; val x = v?.legs?.getOrNull(leg); nowButton.visibility = if (time == Store.first() && x == null) View.GONE else View.VISIBLE; var l = NONE
        if (v == null || pick != null) { badge.text = "Route"; why.text = if (pick == null) "Start and destination are the same spot." else "Tap the ${if (pick == "from") "start" else "destination"} on the map, or open this panel and pick a place." }
        else { val r = x?.rating ?: v.rating; l = r.level; badge.text = "${MARKS[l]} ${WORDS[l]}"; why.text = r.sentence }
        if (expired()) { l = BAD; badge.text = "Forecast is over"; why.text = "The saved forecast has ended. Update as soon as you have a connection." }
        badge.setTextColor(levelColour(l)); badge.background = round(Palette.card, 12).apply { setStroke(dp(2), levelColour(l)) }
        whenText.text = if (v == null) "Choose both ends first" else if (x == null) "Leave ${weekday(time, 0)}, arrive ${weekday(v.arrive, time)}" else "${weekday(x.t, 0)} under way, ${Both.far(x.s.nm)}"; if (Build.VERSION.SDK_INT >= 30) strip.stateDescription = "${whenText.text}: ${badge.text}"
    }
    private fun ask(k: String) {
        val home = Prefs.home(this); val all = listOf("Tap on the map…" to null) + listOfNotNull(home?.let { "Home spot: ${it.name}" to it }, sea.me?.let { "My position" to it }) + PLACES.map { it.name to it }
        AlertDialog.Builder(this).setTitle(if (k == "from") "Start (A)" else "Destination (B)").setItems(all.map { it.first }.toTypedArray()) { _, i -> all[i].second?.let { end(k, it) } ?: run { pick = k; if (!tall) slide(false); moment() } }.show()
    }
    private fun routeDetails() {
        if (news != null && rest.findFocus() is android.widget.EditText) return fillNews()   // someone is typing the speed
        val y = body.scrollY; rest.removeAllViews()
        fun field(k: String, name: String, s: Spot?) = row(tv(name, 15f).apply { width = dp(116) }, tv("${s?.name ?: "Choose…"} ▾", 15.5f).apply { gravity = Gravity.CENTER_VERTICAL; background = pressable(Palette.card, 10); setPadding(dp(12), dp(6), dp(12), dp(6)); minHeight = dp(48); isClickable = true; isFocusable = true; contentDescription = "$name: ${s?.name ?: "not chosen"}"; setOnClickListener { ask(k) } }.grow()).apply { setPadding(0, dp(3), 0, dp(3)) }
        rest.addView(row(column(field("from", "Start (A)", from), field("to", "Destination (B)", to)).grow(), sign(R.drawable.ic_swap, "Swap start and destination", back = Palette.cardHi) { route(to, from) }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8) }))
        rest.addView(twoFields("Boat speed", speed, "kn", "km/h", KMH, 1) { if (it in 1.0..40.0) { Prefs.set(this, "speed", it.toString()); leg = -1; replan(); hours = plan?.slots ?: hours; strip.hours = hours; setTime(time, true); fillNews() } })
        news = column().also { rest.addView(it) }; fillNews(); body.post { body.scrollTo(0, y) }
    }
    private fun fillNews() {
        val box = news ?: return; box.removeAllViews(); val v = trip ?: return; val p = plan ?: return
        fun day(t: Long) = "${dayText(t)}, ${clock(t)}"
        fun two(x: Double?, f: (Double) -> Two) = x?.let(f) ?: Two("no data", "")
        fun leave(t: Long, s: String) = box.addView(row(tv(s, 15f).grow(), btn("Leave ${clock(t)}") { setTime(t) }))
        box.addView(title("Leaving ${day(time)}")); grid(listOf(card("Arrival", Two(weekday(v.arrive, time), "${lasts(v.legs.last().s.h)} under way"), dayText(v.arrive)), card("Distance", Both.far(p.nm), "round land, shallow water and closed areas"),
            card("Strongest wind", two(v.wind, Both::speed), v.gust?.let { "gusts ${Both.speed(it)}" } ?: ""), card("Highest waves", two(v.wave, Both::height))), box)
        if (v.ahead > 0) box.addView(note("The wind comes from ahead in ${v.ahead} of ${v.legs.size} hours. Tacking takes longer than shown here."))
        if (p.danger.passes.isNotEmpty()) {
            fun at(nm: Double) = weekday(time + (nm / speed * HOUR).toLong(), time)
            box.addView(title("Lanes and restricted areas on the way")); for (x in p.danger.passes) { val a = at(x.from); val z = at(x.to); box.addView(rule(x.a, if (a == z) "at $a" else "$a to $z", x.side?.let { "Ships come $it." })) } }
        p.danger.rocks.let { l -> if (l.isNotEmpty()) { box.addView(title("Rocks and wrecks close to the way")); for (x in l.take(12)) box.addView(tv("${Both.far(x.nm)} on, ${Both.near(x.off)} to the ${if (x.right) "right" else "left"}: ${if (x.sign.name.isEmpty()) x.sign.text else "${x.sign.name}, ${x.sign.text.replaceFirstChar { it.lowercase() }}"}", 14f).apply { setPadding(0, dp(3), 0, dp(3)) }); if (l.size > 12) box.addView(note("and ${l.size - 12} more, see the map")) } }
        box.addView(title("When to leave")); val good = windows(p.slots, 1); val b = best(p.slots, time)
        for (w in good.take(6)) leave(w.first, "${dayText(w.first)}: ${clock(w.first)}" + if (w.last - w.first > HOUR) " to ${clock(w.last - HOUR)}" else "")
        if (good.isNotEmpty()) box.addView(note("Good all the way and in daylight, for departures on the hour.")) else { box.addView(note("No departure in this forecast is good all the way in daylight.")); if (b.level != BAD && b.t != time) leave(b.t, "Best one: ${day(b.t)} (${WORDS[b.level].lowercase()})") }
        box.addView(title("Under way"))
        val rows = v.legs.mapIndexed { i, l ->
            val info = column(tv(l.v.wind?.let { "Wind ${Both.speed(it)}${l.v.wdir?.let { d -> " from ${sector(d)}" } ?: ""}" } ?: "No wind forecast", 15f), tv(listOfNotNull(pointOfSail(l.angle).ifEmpty { null }, l.v.gust?.let { "gusts ${Both.speed(it)}" }).joinToString(", "), 13f, false, Palette.mute),
                tv(listOfNotNull(l.v.wave?.let { "waves ${Both.height(it)}" } ?: "no wave forecast", if (l.day) null else "dark").joinToString(", "), 13f, false, Palette.mute), tv(if (i == v.legs.size - 1) "Arrival" else if (i == 0) "Departure" else "after ${Both.far(l.s.nm)}", 13f, false, Palette.mute))
            row(tv(weekday(l.t, time), 15f, true).apply { width = dp(58) }, tv(MARKS[l.level], 18f, true, levelColour(l.level)).apply { width = dp(28); gravity = Gravity.CENTER }, info.grow()).apply { background = pressable(if (i == leg) Palette.cardHi else Palette.card, 12); setPadding(dp(12), dp(8), dp(12), dp(8)); isClickable = true; isFocusable = true; contentDescription = "${weekday(l.t, time)}: ${WORDS[l.level]}, show on the map"; setOnClickListener { if (!tall) slide(false); under(i) } }
        }
        for (two in rows.chunked(if (tall) 2 else 1)) box.addView(LinearLayout(this).apply { isBaselineAligned = false; for (j in 0 until if (tall) 2 else 1) addView(two.getOrNull(j) ?: View(context), LinearLayout.LayoutParams(0, -1, 1f).apply { if (j > 0) marginStart = dp(8) }) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        box.addView(note("For planning only, not for navigation. The way is a rough one: round land, shallow water and closed areas, and across shipping lanes the short way. It keeps away from charted rocks and wrecks where it can, but it doesn't follow buoys and doesn't know other boats or closures announced by radio. Your boat speed is taken as constant, without current. All times are Pacific time."))
    }

    // ---- navigation ---- along the planned way; goes on in [Sailing] when the screen is off
    private fun precise() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun navigate(asked: Boolean = false) {
        val p = plan ?: return
        if (!precise() || !asked && !Alerts.allowed(this)) { if (asked) Toast.makeText(this, "Navigation needs your precise location.", Toast.LENGTH_LONG).show() else requestPermissions(listOfNotNull(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null).toTypedArray(), 3); return }
        if (!getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER)) return Toast.makeText(this, "Location is switched off on this phone.", Toast.LENGTH_LONG).show()
        play(false); leg = -1; sea.held = false; follow = true; watching = true; Nav.follow(this, p.way, to?.short ?: "the destination", speed); time = Store.first(); slide(false); all(); watch()
    }
    /** From here to the same destination. */
    private fun reroute() {
        val s = sea.me ?: return; if (!inArea(s.lat, s.lon)) return Toast.makeText(this, "There is no forecast outside the dashed box.", Toast.LENGTH_LONG).show()
        val z = to ?: return; if (miles(s.lat, s.lon, z.lat, z.lon) < .3) return
        Prefs.spot(this, "from", s); replan(); plan?.let { Nav.follow(this, it.way, z.short, speed) }; sea.held = false; all(); sea.go(s)
    }
    private fun mode() {
        val v = if (Nav.on) View.GONE else View.VISIBLE; play.visibility = v; strip.visibility = v; why.maxLines = lines(); whenText.textSize = if (Nav.on) 15.5f else 13.5f; close.contentDescription = if (Nav.on) "End navigation" else "Close the route"
        if (Nav.on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    private fun navMoment() {
        val g = Nav.guide(); val f = Nav.fix; nowButton.visibility = View.GONE; badge.setTextColor(Palette.teal); badge.background = round(Palette.card, 12).apply { setStroke(dp(2), Palette.teal) }
        if (go.text != "New route") { go.text = "New route"; go.contentDescription = "New route from my position" }; go.visibility = if (g != null && g.off >= .2 && !g.arrived) View.VISIBLE else View.GONE
        if (g == null || f == null) { badge.text = "…"; why.text = "Looking for your position…"; whenText.text = ""; return }
        badge.text = if (g.arrived) "Arrived" else "Steer ${degrees(g.steer)} ${sector(g.steer)}"
        why.text = (listOfNotNull(if (Nav.old) "the position is from ${age(now - f.t)}" else null, if (crosses(f.p, g.aim, geo::onLand)) "land lies on the straight line to the route" else null) + advice(g, if (Nav.old) null else f.kn, f.cog, plan?.danger?.passes.orEmpty(), if (Nav.old) null else geo.chartNow?.let { ahead(f.p, if ((f.kn ?: 0.0) >= 1) f.cog else null, it.dangers) })).joinToString(", ").replaceFirstChar { it.uppercase() }
        whenText.text = (f.kn?.let { Both.slow(it).toString() } ?: "Speed unknown") + if (g.arrived) "" else "\n${Both.far(g.left)}, arrive ${weekday(now + (g.left / Nav.pace * HOUR).toLong(), now)}"
    }
    private var ahead: Voyage? = null; private var aheadFor = ""; private var filled = 0L
    private fun navDetails() {
        val y = body.scrollY; rest.removeAllViews(); news = null; filled = 0; val g = Nav.guide() ?: return; val f = Nav.fix ?: return; val t = now; filled = t; fun at(nm: Double) = weekday(t + (nm / Nav.pace * HOUR).toLong(), t)
        val turn = GeomagneticField(f.p.lat.toFloat(), f.p.lon.toFloat(), 0f, t).declination; val far = Both.far(g.left); val off = Both.far(g.off)
        rest.addView(title("Now")); grid(listOfNotNull(card("Steer", Two("${degrees(g.steer)} ${sector(g.steer)}", "${degrees(g.steer - turn + 360)} on a magnetic compass")), card("Your course", f.cog?.let { Two("${degrees(it)} ${sector(it)}", "over ground") } ?: Two("–", "from 1 kn on")),
            card("Speed", f.kn?.let(Both::slow) ?: Two("–", ""), "over ground"), card("Still to go", far), card("Arrival", Two(at(g.left), "in ${lasts(g.left / Nav.pace)}"), if ((f.kn ?: 0.0) >= 1) "at your speed now" else "at the planned boat speed"), card("Beside the route", off, if (g.off < .05) "" else if (g.right) "on its right side" else "on its left side"),
            g.turn?.let { card("Next turn", Both.far(it.nm), "${if (it.by < 0) "left" else "right"} to ${degrees(it.to)}") }))
        // The rest of the trip with the forecast, once a minute.
        val key = "${t / 60_000} ${g.i} ${Store.version}"; if (key != aheadFor) { aheadFor = key; ahead = if (g.arrived) null else Store.ahead(this, listOf(f.p) + Nav.way.drop(g.i), Nav.pace, limits, t) }
        ahead?.let { rest.addView(title("Forecast for the rest of the trip")); rest.addView(cardBox(tv("${MARKS[it.level]} ${WORDS[it.level]}", 16f, true, levelColour(it.level)), note(it.rating.sentence, Palette.ink))) }
        val led = plan?.danger?.passes.orEmpty().filter { it.to > g.nm }; if (led.isNotEmpty()) { rest.addView(title("Lanes and restricted areas ahead")); for (x in led) rest.addView(rule(x.a, if (x.from <= g.nm) "you are in it" else "about ${at(x.from - g.nm)}, in ${Both.far(x.from - g.nm)}", x.side?.let { "Ships come $it." })) }
        rest.addView(note("A help, not a chart plotter: the way doesn't follow buoys, not every rock is charted, and it knows no other boats. Keep a lookout and use the nautical chart. Directions are true, not magnetic. It goes on with the screen off or in another app, until you end it here or in the notification.")); body.post { body.scrollTo(0, y) }
    }

    // ---- position: only while the app is open or during navigation, never sent anywhere ----
    private var watching = false; private var follow = false
    private val listener = object : LocationListener { override fun onLocationChanged(l: Location) = position(l); @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}; override fun onProviderEnabled(p: String) {}; override fun onProviderDisabled(p: String) {} }
    private fun position(l: Location) {
        if (!Nav.take(this, l)) return
        val s = Spot("My position", l.latitude, l.longitude); sea.me = s; sea.invalidate()
        if (Nav.on) { if (follow) { follow = false; sea.go(s, 11.8) } else if (!sea.held) sea.go(s, 5.4); moment(); if (now - filled > 4000) details() }
        else if (follow) { follow = false; sea.go(s); if (!routing) choose(s); if (!inArea(s.lat, s.lon)) Toast.makeText(this, "You are outside the forecast area (the dashed box).", Toast.LENGTH_LONG).show() }
        else if (!routing && spot?.name == "My position" && miles(spot!!.lat, spot!!.lon, s.lat, s.lon) > .1) choose(s)
    }
    // The compass turns the arrow while the position is shown.
    private var heading = -1.0; private val matrix = FloatArray(9)
    private val compass = object : SensorEventListener {
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        override fun onSensorChanged(e: SensorEvent) {
            val s = sea.me ?: return; SensorManager.getRotationMatrixFromVector(matrix, e.values); @Suppress("DEPRECATION") val turn = (if (Build.VERSION.SDK_INT >= 30) display?.rotation ?: 0 else windowManager.defaultDisplay.rotation) * 90
            val h = (facing(matrix, turn) ?: return) + GeomagneticField(s.lat.toFloat(), s.lon.toFloat(), 0f, now).declination; heading = if (heading < 0) (h + 360) % 360 else swing(heading, h, .25); needle.rotation = heading.toFloat(); needle.visibility = View.VISIBLE
        }
    }
    private fun turning(on: Boolean) { val m = getSystemService(SensorManager::class.java); m.unregisterListener(compass); if (on) m.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { m.registerListener(compass, it, SensorManager.SENSOR_DELAY_UI) } }
    private fun granted() = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun locate() { if (!granted()) return requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1); follow = true; watching = true; sea.held = false; watch() }
    @SuppressLint("MissingPermission") private fun watch() {
        val m = getSystemService(LocationManager::class.java); val p = m.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
        if (p.isEmpty()) { follow = false; Toast.makeText(this, "Location is switched off on this phone.", Toast.LENGTH_LONG).show(); return }
        m.removeUpdates(listener); var asked = false; for (x in p) try { m.requestLocationUpdates(x, if (Nav.on) 2000 else 5000, if (Nav.on) 5f else 10f, listener); asked = true } catch (_: SecurityException) { /* only the rough position is allowed */ }
        if (!asked) return; turning(true)
        p.mapNotNull { try { m.getLastKnownLocation(it) } catch (_: SecurityException) { null } }.filter { now - it.time < 120_000 }.maxByOrNull { it.time }?.let(::position) ?: Toast.makeText(this, "Looking for your position…", Toast.LENGTH_SHORT).show()
    }
    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) { if (code == 1) { if (granted()) locate() else Toast.makeText(this, "Without location access the map can't show your position.", Toast.LENGTH_LONG).show() } else if (code == 3) navigate(true) }

    // ---- life ----
    private val changed: () -> Unit = { all() }
    private val ended: () -> Unit = { leg = -1; time = 0; all(); if (watching && granted()) watch(); sea.view() }
    private val net = object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: Network) { main.post { if (Store.failed) Store.update(this@MainActivity) } } }
    private val minute = object : Runnable { override fun run() { ages(); if (now - Store.obsMade > 30 * 60_000 && !Store.failed) Store.update(this@MainActivity); if (Store.fc != null && time < Store.first()) all() else if (Nav.on) moment(); main.postDelayed(this, 60_000) } }
    override fun onStart() { super.onStart(); started = true; if (begun) live(true) }
    private fun live(on: Boolean) { if (!on) return hide(); Store.listeners += changed; Store.progress = { updating() }; Nav.ended = ended; sea.lanes = Prefs.on(this, "lanes"); sea.marks = Prefs.on(this, "marks"); sea.trail = Prefs.on(this, "trail"); if (Nav.on) Nav.fix?.let { sea.me = Spot("My position", it.p.lat, it.p.lon) }; all(); if (now - Store.obsMade > 15 * 60_000 || Store.fc == null) Store.update(this); getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(net); main.postDelayed(minute, 60_000); if (watching && granted()) watch() }
    override fun onStop() { super.onStop(); started = false; if (begun) live(false) }
    private fun hide() { play(false); Store.listeners -= changed; Store.progress = null; turn?.cancel(); turn = null; update.rotation = 0f; Nav.ended = null; main.removeCallbacks(minute); getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(net); getSystemService(LocationManager::class.java).removeUpdates(listener); turning(false) }
    @Deprecated("") override fun onBackPressed() { if (begun && open && !wide && !tall) slide(false) else if (Nav.on) moveTaskToBack(true) else if (routing) route(false) else @Suppress("DEPRECATION") super.onBackPressed() }
    private fun settings() = startActivity(Intent(this, SettingsActivity::class.java))
}
