package de.rafael.goodsail

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val HOW = "https://github.com/RafRaf11/goodsail#run-your-own-server"

/** Is a Goodsail server there? Null: no. False: yes, but it is still fetching its first forecast. */
private fun greet(address: String): Boolean? = try {
    val h = URL("$address/api/health").openConnection() as HttpURLConnection
    try { h.connectTimeout = 8000; h.readTimeout = 8000; h.useCaches = false; h.setRequestProperty("User-Agent", "Goodsail")
        if (h.responseCode != 200) null else !JSONObject(h.inputStream.use { it.readBytes() }.decodeToString()).getJSONObject("minutes").isNull("forecast.bin")
    } finally { h.disconnect() }
} catch (_: Exception) { null }

/** Asks for the address of the user's own server and only takes one that answers. */
fun askServer(a: Activity, done: () -> Unit): AlertDialog {
    val field = EditText(a).apply { setText(Store.server.orEmpty()); hint = "https://sail.example.org"; contentDescription = tr("Address of the server", "Adresse des Servers"); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; isSingleLine = true; setTextColor(Palette.ink); setHintTextColor(Palette.mute); textSize = 16f; background = a.round(Palette.cardHi, 10); setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12)) }
    val says = a.tv("", 13.5f, false, Palette.amber).apply { visibility = android.view.View.GONE; setPadding(0, a.dp(10), 0, 0) }
    val box = a.column(a.tv(tr("Goodsail gets its forecast from a small server that you run yourself, for example on a home server or a Raspberry Pi. The maps work without it.", "Goodsail holt die Vorhersage von einem kleinen Server, den du selbst betreibst, zum Beispiel auf einem Heimserver oder Raspberry Pi. Die Karten gehen auch ohne."), 14.5f).apply { setPadding(0, 0, 0, a.dp(12)) }, field, says).apply { setPadding(a.dp(22), a.dp(12), a.dp(22), 0) }
    val d = AlertDialog.Builder(a).setCustomTitle(a.tv(tr("Your server", "Dein Server"), 20f, true).apply { setPadding(a.dp(22), a.dp(20), a.dp(22), 0) }).setView(box).setPositiveButton(tr("Connect", "Verbinden"), null).setNeutralButton(tr("How to set it up", "So geht es"), null)
        .setNegativeButton(if (Store.server.isNullOrEmpty()) tr("Later", "Später") else tr("Cancel", "Abbrechen")) { _, _ -> Prefs.set(a, "server_later", "yes") }.setOnCancelListener { Prefs.set(a, "server_later", "yes") }.create()
    d.show()   // in the colours chosen in the app, which can differ from the system's
    d.window!!.setBackgroundDrawable(android.graphics.drawable.InsetDrawable(a.round(Palette.card, 22), a.dp(16)))
    for (b in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) d.getButton(b).setTextColor(Palette.teal)
    fun say(s: String) { says.text = s; says.visibility = android.view.View.VISIBLE }
    d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(HOW))) } catch (_: ActivityNotFoundException) { say(HOW) } }
    val go = d.getButton(AlertDialog.BUTTON_POSITIVE)
    go.setOnClickListener {
        val all = addresses(field.text.toString()); if (all.isEmpty()) return@setOnClickListener say(tr("That isn't an address. Example: https://sail.example.org or 192.168.1.20:8111", "Das ist keine Adresse. Beispiel: https://sail.example.org oder 192.168.1.20:8111"))
        go.isEnabled = false; say(tr("Looking for the server…", "Suche den Server…"))
        Thread { val found = all.firstNotNullOfOrNull { x -> greet(x)?.let { x to it } }
            a.runOnUiThread { if (!d.isShowing) return@runOnUiThread; go.isEnabled = true
                when {
                    found == null -> say(tr("No Goodsail server answers there. Check the address, and whether this device can reach it.", "Dort antwortet kein Goodsail-Server. Prüfe die Adresse und ob dieses Gerät ihn erreicht."))
                    else -> { Prefs.set(a, "server", found.first); Store.server = found.first; d.dismiss(); done()
                        if (!found.second) android.widget.Toast.makeText(a.applicationContext, tr("Connected. The server is still fetching its first forecast; try again in a few minutes.", "Verbunden. Der Server holt noch seine erste Vorhersage; versuche es in ein paar Minuten noch einmal."), android.widget.Toast.LENGTH_LONG).show() }
                } } }.start()
    }
    return d
}
