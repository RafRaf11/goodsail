package de.rafael.goodsail

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/** The text in the language in use. Both languages stand side by side where the text is used. */
fun tr(en: String, de: String): String = if (Lang.german) de else en

/** German or English: what the device is set to, unless chosen in the settings. */
object Lang {
    var german = false
        private set
    /** "" for the device's language, else "de" or "en". */
    var choice = ""
        private set
    val locale: Locale get() = if (german) Locale.GERMAN else Locale.ENGLISH
    /** For the settings: what to store and what to show. */
    val options get() = listOf("" to tr("Like the device", "Wie das Gerät"), "de" to "Deutsch", "en" to "English")

    private fun prefs(c: Context) = c.getSharedPreferences("language", Context.MODE_PRIVATE)

    fun load(c: Context) = use(prefs(c).getString("choice", "")!!)

    /** Screens already drawn keep their text: recreate the activity afterwards. */
    fun choose(c: Context, tag: String) {
        prefs(c).edit().putString("choice", tag).apply()
        use(tag)
    }

    private fun use(tag: String) {
        val system = Resources.getSystem().configuration.locales[0]
        choice = tag
        german = tag.ifEmpty { system.language } == "de"
        // Numbers and dates follow.
        Locale.setDefault(if (tag.isEmpty()) system else Locale.forLanguageTag(tag))
    }
}

