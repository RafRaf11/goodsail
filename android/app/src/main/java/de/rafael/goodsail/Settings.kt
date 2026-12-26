package de.rafael.goodsail

import android.content.Context
import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import kotlin.math.round

class SettingsActivity : Activity() {
    private lateinit var box: LinearLayout
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Palette.apply(this); box = column().apply { setPadding(dp(16), dp(8), dp(16), dp(32)) }
        val s = ScrollView(this).apply { setBackgroundColor(Palette.bg); clipToPadding = false; addView(box) }
        s.setOnApplyWindowInsetsListener { v, i -> if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()).let { v.setPadding(it.left, it.top, it.right, it.bottom) }; i }
        setContentView(s); if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false); fill()
    }
    private fun title(s: String) = tv(s, 17f, true).apply { setPadding(0, dp(18), 0, dp(6)) }
    private fun note(s: String) = tv(s, 14f, false, Palette.mute).apply { setPadding(0, dp(2), 0, dp(6)) }
    private fun fill() {
        box.removeAllViews(); box.addView(row(tv("Settings", 24f, true).grow(), btn("Done", true) { finish() })); box.addView(title("My limits")); box.addView(note("Conditions are bad from these values on, and caution from three quarters of them."))
        val l = Prefs.limits(this); limit("Wind", "wind", l.wind, "kn", "km/h", KMH, 0); limit("Gusts", "gust", l.gust, "kn", "km/h", KMH, 0); limit("Waves", "wave", l.wave, "ft", "m", METRE, 1)
        box.addView(btn("Back to the standard limits") { listOf("wind", "gust", "wave").forEach { Prefs.set(this, it, null) }; fill() })
        box.addView(title("Notifications")); val home = Prefs.home(this)
        box.addView(note(if (home == null) "Choose a home spot on the map first: tap a place, then the house button." else "For your home spot: ${home.name}. Checked about once an hour while there is a connection."))
        toggle("New official warnings", "tell_warnings", home != null); toggle("Good sailing windows (3 hours or more)", "tell_good", home != null)
        if (home != null && !Alerts.allowed(this)) box.addView(btn("Allow notifications") { if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) })
        val f = Store.fc
        fun t(k: String) = f?.head?.optJSONObject("runs")?.str(k)?.takeIf { it.isNotEmpty() }?.let { "${dayText(time(it))}, ${clock(time(it))}" } ?: "not available"
        box.addView(title("Offline")); box.addView(note((if (f == null) "No forecast saved yet." else "Saved: the forecast until ${dayText(f.end)}, ${clock(f.end)}.") + " The simple map, the nautical chart and the depths are part of the app. The closest harbour views and satellite pictures need a connection, but stay for a while once you've seen them."))
        box.addView(title("Map")); toggle("Shipping lanes and restricted areas", "lanes", true); box.addView(note("Arrows: where the ships go. Hatched: only with permission. Dashed: may be closed, ask first. Dotted: passing is fine. Black squares: oil platforms. The nautical chart shows its own. The route check always knows them."))
        toggle("Buoys, lights, rocks and depths", "marks", true); box.addView(note("As on a sea chart; the closer you zoom in, the more there is. Tap a symbol to read what it means. Depths are at low tide.")); val chart = Store.geo(this).chart; val one = resources.displayMetrics.density
        for (l in KEY.chunked(2)) box.addView(row(*l.map { (k, n) -> row(android.widget.ImageView(this).apply { setImageBitmap(chart.picture(k, false, one)) }, tv(n, 13f)).grow() }.toTypedArray()))
        toggle("Where I have been (red line)", "trail", true); box.addView(note("Drawn while the app shows your position, and all the time during navigation. Kept for 7 days, only on this phone.")); Trail.load(this)
        if (Trail.marks.isNotEmpty()) box.addView(btn("Delete the red line") { Trail.clear(this); fill() })
        box.addView(title("Appearance")); val on = Prefs.get(this, "ui", "system")
        box.addView(row(*listOf("system" to "Like the phone", "light" to "Light", "dark" to "Dark").map { (k, n) -> btn(n, k == on) { Prefs.set(this, "ui", k); Palette.apply(this); recreate() } }.toTypedArray()))
        box.addView(title("Where the data comes from"))
        for (s in listOf("Wind: NOAA HRRR (${t("wind")}), after 48 h NBM (${t("wind_later")})", "Waves: NOAA coastal wave models (${t("waves_lox")} and ${t("waves_sgx")}), further out GFS wave (${t("waves")})", "Currents: NOAA West Coast model (${t("currents")})", "Measurements: National Data Buoy Center. Tides: NOAA CO-OPS. Warnings: National Weather Service", "Shipping lanes and restricted areas: NOAA charts and federal rules (33 CFR) of December 2026. New closures are only in the Local Notice to Mariners and on VHF 16", "Buoys, lights, rocks, wrecks and soundings: NOAA electronic charts of ${chart.made}. Buoys can be moved: the Local Notice to Mariners has the latest", "Chart: NOAA ENC, not for navigation. Depths: NOAA NCEI. Satellite: USGS. Coastline: © OpenStreetMap contributors")) box.addView(note(s))
        box.addView(note("Your position, compass, red line, home spot and limits stay on this phone.")); box.addView(note("Goodsail ${BuildConfig.VERSION_NAME}"))
    }
    override fun onRequestPermissionsResult(c: Int, p: Array<String>, r: IntArray) = fill()
    private fun toggle(s: String, k: String, usable: Boolean) = box.addView(Switch(this).apply { text = s; textSize = 15.5f; setTextColor(if (usable) Palette.ink else Palette.mute); minHeight = dp(48); isChecked = usable && Prefs.on(context, k); isEnabled = usable; setOnCheckedChangeListener { _, on -> Prefs.set(context, k, if (on) "yes" else "no"); Alerts.plan(context) } }, LinearLayout.LayoutParams(-1, -2))
    private fun limit(name: String, key: String, v: Double, a: String, b: String, f: Double, digits: Int) = box.addView(twoFields(name, v, a, b, f, digits) { if (it > 0 && it < 100) Prefs.set(this, key, it.toString()) })
}

/** One value with a field per unit; typing in one changes the other. */
fun Context.twoFields(name: String, v: Double, a: String, b: String, f: Double, digits: Int, save: (Double) -> Unit): LinearLayout {
    fun plain(x: Double) = if (x % 1.0 == 0.0) r(x) else r(x, 1)
    var own = false
    fun field(x: String, unit: String) = EditText(this).apply { setText(x); textSize = 17f; setTextColor(Palette.ink); gravity = Gravity.CENTER; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; contentDescription = "$name in $unit"; background = round(Palette.card, 10); isSingleLine = true; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE; layoutParams = LinearLayout.LayoutParams(dp(68), dp(48)) }
    val x = field(plain(v), a); val y = field(r(v * f, digits), b)
    fun link(from: EditText, to: EditText, g: (Double) -> Pair<Double, String>) = from.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, p: Int, c: Int, n: Int) {}; override fun onTextChanged(s: CharSequence?, p: Int, c: Int, n: Int) {}
        override fun afterTextChanged(e: Editable) { if (own) return; val q = e.toString().replace(',', '.').toDoubleOrNull() ?: return; val (kn, other) = g(q); own = true; to.setText(other); own = false; save(kn) } })
    link(x, y) { it to r(it * f, digits) }; link(y, x) { q -> (round(q / f * 10) / 10).let { it to plain(it) } }
    return row(tv(name, 16f).grow(), x, tv(" $a", 15f, false, Palette.mute).apply { width = dp(38) }, y, tv(" $b", 15f, false, Palette.mute).apply { width = dp(50) }).apply { setPadding(0, dp(4), 0, dp(4)) }
}
