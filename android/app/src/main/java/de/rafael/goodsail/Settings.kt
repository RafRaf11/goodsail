package de.rafael.goodsail

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import kotlin.math.round

class SettingsActivity : Activity() {
    private lateinit var page: SettingsPage
    private var symbols = false
    override fun onCreate(b: Bundle?) { super.onCreate(b); wanted = b?.getInt("trip") ?: 0; page = SettingsPage(this, "Goodsail") { groups() }; page.show(); if (phone) Thread { Maps.load(applicationContext) }.start() }
    private val phone get() = resources.configuration.smallestScreenWidthDp < 600
    private var shown = ""; private val maps: () -> Unit = { val k = "${Maps.busy?.id} ${Maps.sections.map { it.id to it.done }}"; if (k != shown) { shown = k; page.fill() } else percent?.text = working() }
    private var percent: android.widget.TextView? = null
    private fun working() = tr("Saving, ${(Maps.part * 100).toInt()} %", "Wird gespeichert, ${(Maps.part * 100).toInt()} %")
    override fun onStart() { super.onStart(); if (phone) Maps.listeners += maps }
    override fun onStop() { super.onStop(); Maps.listeners -= maps }
    override fun onRequestPermissionsResult(c: Int, p: Array<String>, r: IntArray) = page.fill()

    /** Which trip is being saved while Android asks where: when it began, or 0 for all of them. */
    private var wanted = 0
    private fun chosen() = trips(Trail.marks).let { all -> if (wanted == 0) all else all.filter { it.from == wanted } }
    private fun export() { val all = trips(Trail.marks).reversed()   // the newest first
        fun ask(t: Trip?) { wanted = t?.from ?: 0; val name = if (t != null) t.day else "${all.last().day}_${all.first().day}"
            try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/gpx+xml").putExtra(Intent.EXTRA_TITLE, "goodsail-$name.gpx"), 7) }
            catch (e: ActivityNotFoundException) { say(tr("This device has no app to save files with.", "Auf diesem Gerät gibt es keine App zum Speichern von Dateien.")) } }
        if (all.size == 1) return ask(all[0])
        val names = all.map { "${it.title}\n${Both.far(it.nm)}" } + tr("Everything in one file", "Alles in einer Datei")
        AlertDialog.Builder(this).setTitle(tr("Which trip?", "Welche Fahrt?")).setItems(names.toTypedArray()) { _, i -> ask(all.getOrNull(i)) }.setNegativeButton(tr("Cancel", "Abbrechen"), null).show()
    }
    private fun say(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_LONG).show()
    override fun onSaveInstanceState(b: Bundle) { super.onSaveInstanceState(b); b.putInt("trip", wanted) }
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); val to = data?.data; if (code != 7 || result != RESULT_OK || to == null) return
        Trail.load(this); val text = gpx(chosen())   // the list belongs to the main thread, writing to the cloud may take a while
        Thread { val ok = try { contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) }; true } catch (e: Exception) { false }
            runOnUiThread { say(if (ok) tr("The red line is saved.", "Die rote Linie ist gespeichert.") else tr("Saving didn't work. Try another folder.", "Speichern hat nicht geklappt. Versuche einen anderen Ordner.")) } }.start()
    }

    private fun SettingsPage.groups() {
        val a = this@SettingsActivity; val l = Prefs.limits(a); val home = Prefs.home(a); val chart = Store.geo(a).chart
        fun toggle(title: String, under: String?, k: String, usable: Boolean = true) = switch(title, under, usable && Prefs.on(a, k), usable) { Prefs.set(a, k, if (it) "yes" else "no"); Alerts.plan(a) }
        fun limit(name: String, k: String, v: Double, x: String, y: String, f: Double, digits: Int) = own(twoFields(name, v, x, y, f, digits) { if (it > 0 && it < 100) Prefs.set(a, k, it.toString()) })

        group(tr("My limits", "Meine Grenzen"))
        note(tr("Conditions are bad from these values on, and caution from three quarters of them.", "Ab diesen Werten gelten die Bedingungen als schlecht, ab drei Vierteln davon heißt es Vorsicht."))
        limit("Wind", "wind", l.wind, "kn", "km/h", KMH, 0); limit(tr("Gusts", "Böen"), "gust", l.gust, "kn", "km/h", KMH, 0); limit(tr("Waves", "Wellen"), "wave", l.wave, "ft", "m", METRE, 1)
        button(tr("Back to the standard limits", "Zurück zu den Standardgrenzen")) { listOf("wind", "gust", "wave").forEach { Prefs.set(a, it, null) }; fill() }

        group(tr("Notifications", "Benachrichtigungen"))
        note(if (home == null) tr("Choose a home spot on the map first: tap a place, then the house button.", "Wähle zuerst auf der Karte einen Heimatort: Tippe auf einen Ort, dann auf das Haus.") else tr("For your home spot: ${home.name}. Checked about once an hour while there is a connection.", "Für deinen Heimatort: ${home.name}. Etwa einmal pro Stunde geprüft, solange Verbindung besteht."))
        toggle(tr("New official warnings", "Neue amtliche Warnungen"), null, "tell_warnings", home != null)
        toggle(tr("Good sailing windows", "Gute Zeiten zum Segeln"), tr("3 hours or more", "ab 3 Stunden"), "tell_good", home != null)
        if (home != null && !Alerts.allowed(a)) button(tr("Allow notifications", "Benachrichtigungen erlauben"), true) { if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }

        group(tr("Map", "Karte"))
        toggle(tr("Shipping lanes and restricted areas", "Fahrspuren und Sperrgebiete"), tr("Arrows: where the ships go. Hatched: only with permission. Dashed: may be closed, ask first. Dotted: passing is fine. Black squares: oil platforms. The nautical chart shows its own. The route check always knows them.", "Pfeile: Fahrtrichtung der Schiffe. Schraffiert: nur mit Erlaubnis. Gestrichelt: kann gesperrt sein, erst fragen. Gepunktet: Durchfahren erlaubt. Schwarze Quadrate: Ölplattformen. Die Seekarte zeigt ihre eigenen. Die Routenprüfung kennt sie immer."), "lanes")
        toggle(tr("Buoys, lights, rocks and depths", "Tonnen, Leuchtfeuer, Felsen und Tiefen"), tr("As on a sea chart; the closer you zoom in, the more there is. Tap a symbol to read what it means. Depths are at low tide.", "Wie auf einer Seekarte; je näher du zoomst, desto mehr erscheint. Tippe auf ein Zeichen, um zu lesen, was es bedeutet. Tiefen gelten bei Niedrigwasser."), "marks")
        if (symbols) { val one = resources.displayMetrics.density; for (x in KEY.chunked(2)) own(row(*x.map { (k, n) -> row(ImageView(a).apply { setImageBitmap(chart.picture(k, false, one)) }, tv(n, 13f)).grow() }.toTypedArray())) }
        else button(tr("What the symbols mean", "Was die Zeichen bedeuten")) { symbols = true; fill() }
        toggle(tr("Where I have been (red line)", "Wo ich war (rote Linie)"), tr("Drawn while the app shows your position, and in the background during navigation or with the switch below. Kept for 7 days, only on this device.", "Wird gezeichnet, solange die App deine Position zeigt, und im Hintergrund während der Navigation oder mit dem Schalter darunter. Bleibt 7 Tage, nur auf diesem Gerät."), "trail"); Trail.load(a)
        switch(tr("Keep GPS on in the background", "GPS im Hintergrund anlassen"), tr("The red line goes on with the screen off or in another app, until you press Stop in the notification. The position button on the map starts it again. Needs more battery.", "Die rote Linie läuft bei ausgeschaltetem Bildschirm und in anderen Apps weiter, bis du in der Benachrichtigung auf Anhalten tippst. Der Positionsknopf auf der Karte startet sie wieder. Braucht mehr Akku."), Prefs.get(a, "behind", "") == "yes") { Prefs.set(a, "behind", if (it) "yes" else "no"); if (it) Prefs.set(a, "rec", "yes") else Nav.rest(a) }
        if (trips(Trail.marks).isNotEmpty()) {
            button(tr("Save the red line as a file (GPX)", "Rote Linie als Datei speichern (GPX)")) { export() }
            note(tr("To keep a trip for longer. OpenCPN, Google Earth and many sports apps open the file. It contains your positions with times.", "Um eine Fahrt länger zu behalten. OpenCPN, Google Earth und viele Sport-Apps öffnen die Datei. Sie enthält deine Positionen mit Uhrzeit."))
        }
        if (Trail.marks.isNotEmpty()) button(tr("Delete the red line", "Rote Linie löschen"), false, Palette.red) { Trail.clear(a); fill() }

        group("Server")
        val at = Store.server.orEmpty()
        note(if (at.isEmpty()) tr("None yet. The forecast comes from a small server that you run yourself.", "Noch keiner. Die Vorhersage kommt von einem kleinen Server, den du selbst betreibst.") else tr("The forecast comes from $at", "Die Vorhersage kommt von $at"))
        button(if (at.isEmpty()) tr("Enter the address", "Adresse eingeben") else tr("Change the address", "Adresse ändern"), at.isEmpty()) { askServer(a) { Store.update(a); fill() } }

        val f = Store.fc
        fun t(k: String) = f?.head?.optJSONObject("runs")?.str(k)?.takeIf { it.isNotEmpty() }?.let { "${dayText(time(it))}, ${clock(time(it))}" } ?: tr("not available", "nicht verfügbar")
        group("Offline")
        note(if (f == null) tr("No forecast saved yet.", "Noch keine Vorhersage gespeichert.") else tr("Saved: the forecast until ${dayText(f.end)}, ${clock(f.end)}.", "Gespeichert: die Vorhersage bis ${dayText(f.end)}, ${clock(f.end)}."))
        if (phone) saved()
        note(if (phone) tr("The simple map, the nautical chart and the depths are part of the app. For the closest harbour views of the chart, save a section with the arrow button on the map. Satellite pictures need a connection, but stay for a while once you've seen them.", "Die einfache Karte, die Seekarte und die Tiefen gehören zur App. Für die nächsten Hafenansichten der Seekarte kannst du einen Ausschnitt speichern: mit dem Pfeil-Knopf auf der Karte. Satellitenbilder brauchen eine Verbindung, bleiben aber eine Weile, wenn du sie einmal gesehen hast.") else tr("The simple map, the nautical chart and the depths are part of the app. The closest harbour views and satellite pictures need a connection, but stay for a while once you've seen them.", "Die einfache Karte, die Seekarte und die Tiefen gehören zur App. Die nächsten Hafenansichten und Satellitenbilder brauchen eine Verbindung, bleiben aber eine Weile, wenn du sie einmal gesehen hast."))

        group(tr("Where the data comes from", "Woher die Daten kommen"))
        for (s in listOf(tr("Wind: NOAA HRRR (${t("wind")}), after 48 h NBM (${t("wind_later")})", "Wind: NOAA HRRR (${t("wind")}), nach 48 h NBM (${t("wind_later")})"),
            tr("Waves: NOAA coastal wave models (${t("waves_lox")} and ${t("waves_sgx")}), further out GFS wave (${t("waves")})", "Wellen: Küstenmodelle der NOAA (${t("waves_lox")} und ${t("waves_sgx")}), weiter draußen GFS Wave (${t("waves")})"),
            tr("Currents: NOAA West Coast model (${t("currents")})", "Strömung: Westküstenmodell der NOAA (${t("currents")})"),
            tr("Measurements: National Data Buoy Center. Tides: NOAA CO-OPS. Warnings: National Weather Service", "Messwerte: National Data Buoy Center. Gezeiten: NOAA CO-OPS. Warnungen: National Weather Service"),
            tr("Shipping lanes and restricted areas: NOAA charts and federal rules (33 CFR) of December 2026. New closures are only in the Local Notice to Mariners and on VHF 16", "Fahrspuren und Sperrgebiete: NOAA-Karten und US-Vorschriften (33 CFR) vom Dezember 2026. Neue Sperrungen stehen nur in der Local Notice to Mariners und kommen auf UKW 16"),
            tr("Buoys, lights, rocks, wrecks and soundings: NOAA electronic charts of ${chart.made}. Buoys can be moved: the Local Notice to Mariners has the latest", "Tonnen, Leuchtfeuer, Felsen, Wracks und Lotungen: elektronische Karten der NOAA vom ${chart.made}. Tonnen können verlegt werden: Aktuelles steht in der Local Notice to Mariners"),
            tr("Chart: NOAA ENC, not for navigation. Depths: NOAA NCEI. Satellite and aerial pictures: USGS, The National Map, and USDA. Coastline: © OpenStreetMap contributors", "Seekarte: NOAA ENC, nicht zum Navigieren. Tiefen: NOAA NCEI. Satelliten- und Luftbilder: USGS, The National Map, und USDA. Küstenlinie: © OpenStreetMap-Mitwirkende"))) note(s)
        note(tr("Your position, compass, red line, home spot and limits stay on this device.", "Deine Position, der Kompass, die rote Linie, dein Heimatort und deine Grenzen bleiben auf diesem Gerät."))
    }

    /** The map sections saved on this phone. */
    private fun SettingsPage.saved() { val a = this@SettingsActivity; percent = null
        for (s in Maps.sections) { val now = Maps.busy?.id == s.id
            own(column(tv(s.name, 15f), tv(tr("Nautical chart", "Seekarte") + ", ${Both.far(s.box.across).a} × ${Both.far(s.box.high).a}", 12.5f, false, Palette.mute),
                tv(if (now) working() else if (s.done) "${megabytes(s.bytes)}, ${dayText(s.made)}" else tr("Not complete yet, ${megabytes(s.bytes)}", "Noch nicht vollständig, ${megabytes(s.bytes)}"), 12.5f, false, if (s.done || now) Palette.mute else Palette.amber).also { if (now) percent = it }))
            if (now) button(tr("Stop", "Anhalten")) { Maps.stop() }
            else own(row(*listOfNotNull(if (Maps.busy != null) null else if (s.done) btn(tr("Load again", "Neu laden")) { Maps.save(a, s.with(since = System.currentTimeMillis(), done = false)) } else btn(tr("Go on", "Weiterladen"), true) { Maps.save(a, s) },
                btn(tr("Delete", "Löschen")) { android.app.AlertDialog.Builder(a).setMessage(tr("Delete the saved map \"${s.name}\"?", "Die gespeicherte Karte „${s.name}“ löschen?")).setNegativeButton(tr("Cancel", "Abbrechen"), null).setPositiveButton(tr("Delete", "Löschen")) { _, _ -> Maps.delete(a, s) }.show() }.apply { setTextColor(Palette.red) }).toTypedArray()))
        }
    }
}

/** One value with a field per unit; typing in one changes the other. */
fun Context.twoFields(name: String, v: Double, a: String, b: String, f: Double, digits: Int, save: (Double) -> Unit): LinearLayout {
    fun plain(x: Double) = if (x % 1.0 == 0.0) r(x) else r(x, 1)
    var own = false
    fun field(x: String, unit: String) = EditText(this).apply { setText(x); textSize = 17f; setTextColor(Palette.ink); gravity = Gravity.CENTER; keyListener = DigitsKeyListener.getInstance("0123456789.,"); setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL); contentDescription = "$name in $unit"; background = round(Palette.cardHi, 10); isSingleLine = true; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE; layoutParams = LinearLayout.LayoutParams(dp(68), dp(48)) }
    val x = field(plain(v), a); val y = field(r(v * f, digits), b)
    fun link(from: EditText, to: EditText, g: (Double) -> Pair<Double, String>) = from.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, p: Int, c: Int, n: Int) {}; override fun onTextChanged(s: CharSequence?, p: Int, c: Int, n: Int) {}
        override fun afterTextChanged(e: Editable) { if (own) return; val q = e.toString().replace(',', '.').toDoubleOrNull() ?: return; val (kn, other) = g(q); own = true; to.setText(other); own = false; save(kn) } })
    link(x, y) { it to r(it * f, digits) }; link(y, x) { q -> (round(q / f * 10) / 10).let { it to plain(it) } }
    return row(tv(name, 16f).grow(), x, tv(" $a", 15f, false, Palette.mute).apply { width = dp(38) }, y, tv(" $b", 15f, false, Palette.mute).apply { width = dp(50) }).apply { setPadding(0, dp(4), 0, dp(4)) }
}
