package de.rafael.goodsail

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/**
 * The settings page all the owner's apps share, for the apps drawn with views: the same sizes and order as `Nightline.kt` in the others.
 * Language and appearance come first, then the app's own [groups], the version last.
 */
class SettingsPage(private val a: Activity, private val name: String, private val groups: SettingsPage.() -> Unit) {
    private val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private var card: LinearLayout? = null
    /** As dense as in the other apps. */
    fun px(v: Int) = (v * a.resources.displayMetrics.density * .94f).toInt()
    private fun text(s: String, size: Float, color: Int = Palette.ink, bold: Boolean = false) = TextView(a).apply { text = s; textSize = size * .94f; setTextColor(color); if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    /** Puts the page on the screen. */
    fun show() {
        Palette.apply(a); fill()
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(px(16), 0, px(16), 0); addView(Narrow(a, px(640)).apply { addView(body) }) }
        val bar = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(4), px(4), px(16), px(4))
            addView(ImageView(a).apply { setImageResource(R.drawable.ic_back); setColorFilter(Palette.ink); scaleType = ImageView.ScaleType.CENTER; contentDescription = tr("Back", "Zurück"); background = a.pressable(0, 24); isClickable = true; isFocusable = true; role("android.widget.Button"); setOnClickListener { a.finish() } }, LinearLayout.LayoutParams(px(48), px(48)))
            addView(text(tr("Settings", "Einstellungen"), 22f).apply { setTypeface(typeface, Typeface.BOLD); if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }) }
        val all = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.bg); addView(bar, LinearLayout.LayoutParams(-1, -2)); addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f)) }
        @Suppress("DEPRECATION") all.setOnApplyWindowInsetsListener { v, i -> if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()).let { v.setPadding(it.left, it.top, it.right, it.bottom) } else v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom); i }
        a.setContentView(all)
        if (Build.VERSION.SDK_INT >= 30) { a.window.setDecorFitsSystemWindows(false); val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; a.window.insetsController?.setSystemBarsAppearance(if (Palette.dark) 0 else light, light) }
        @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 35) { a.window.statusBarColor = Palette.bg; a.window.navigationBarColor = Palette.bg }
    }

    /** Draws everything again, after something changed. */
    fun fill() {
        body.removeAllViews(); card = null
        group(tr("General", "Allgemein"))
        choice(tr("Language", "Sprache"), listOf("" to tr("Automatic", "Automatisch"), "de" to "Deutsch", "en" to "English"), Lang.choice) { Lang.choose(a, it); a.recreate() }
        choice(tr("Appearance", "Darstellung"), listOf("system" to tr("Automatic", "Automatisch"), "light" to tr("Light", "Hell"), "dark" to tr("Dark", "Dunkel")), Prefs.get(a, "ui", "system")) { Prefs.set(a, "ui", it); Palette.apply(a); a.recreate() }
        groups()
        body.addView(text("$name ${a.packageManager.getPackageInfo(a.packageName, 0).versionName}", 13f, Palette.mute).apply { gravity = Gravity.CENTER; setPadding(0, px(16), 0, px(32)) }, LinearLayout.LayoutParams(-1, -2))
    }

    fun group(title: String) {
        body.addView(text(title, 14f, Palette.teal, true).apply { setPadding(px(4), px(18), 0, px(8)); if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true })
        card = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = a.round(Palette.card, 14); setPadding(0, px(6), 0, px(6)) }.also { body.addView(it, LinearLayout.LayoutParams(-1, -2)) }
    }

    /** Anything of the app's own, with the margins of the page. */
    fun own(v: View) { card!!.addView(v, LinearLayout.LayoutParams(-1, -2).apply { setMargins(px(16), px(4), px(16), px(4)) }) }

    fun note(s: String) = own(text(s, 13f, Palette.mute))

    /** One of a few: all of them side by side. */
    fun <T> choice(title: String, options: List<Pair<T, String>>, current: T, under: String? = null, choose: (T) -> Unit) {
        val row = LinearLayout(a).apply { background = a.round(Palette.cardHi, 12); setPadding(px(3), px(3), px(3), px(3)) }
        for ((value, label) in options) { val on = value == current
            row.addView(text(label, 14f, if (!on) Palette.ink else if (Palette.dark) Palette.bg else Color.WHITE, on).apply {
                gravity = Gravity.CENTER; minHeight = px(42); setPadding(px(4), px(6), px(4), px(6)); background = a.pressable(if (on) Palette.teal else 0, 10); isClickable = true; isFocusable = true; contentDescription = "$title: $label"; role("android.widget.RadioButton", on); setOnClickListener { if (!on) choose(value) }
            }, LinearLayout.LayoutParams(0, -1, 1f)) }
        card!!.addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(8)); addView(text(title, 16f)); if (under != null) addView(text(under, 13f, Palette.mute)); addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }) })
    }

    @Suppress("DEPRECATION")
    fun switch(title: String, under: String?, on: Boolean, usable: Boolean = true, change: (Boolean) -> Unit) {
        val s = Switch(a).apply { isChecked = on; isEnabled = usable; isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()); thumbTintList = ColorStateList(states, intArrayOf(Palette.teal, Palette.mute)); trackTintList = ColorStateList(states, intArrayOf(Palette.teal, Palette.mute)) }
        val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(10), px(16), px(10)); minimumHeight = px(52); background = a.pressable(0, 14); isEnabled = usable; isClickable = usable; isFocusable = usable; alpha = if (usable) 1f else .45f
            addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, px(12), 0); addView(text(title, 16f)); if (under != null) addView(text(under, 13f, Palette.mute)) }, LinearLayout.LayoutParams(0, -2, 1f)); addView(s) }
        row.contentDescription = listOfNotNull(title, under).joinToString(". "); row.role("android.widget.Switch") { s.isChecked }; if (usable) row.setOnClickListener { s.isChecked = !s.isChecked; change(s.isChecked) }; card!!.addView(row)
    }

    fun button(label: String, primary: Boolean = false, color: Int? = null, press: () -> Unit) = own(LinearLayout(a).apply { addView(a.btn(label, primary, press).apply { color?.let { setTextColor(it) } }) })

    private fun View.role(kind: String, on: Boolean) = role(kind) { on }
    private fun View.role(kind: String, on: (() -> Boolean)? = null) { accessibilityDelegate = object : View.AccessibilityDelegate() { override fun onInitializeAccessibilityNodeInfo(v: View, n: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, n); n.className = kind; if (on != null) { n.isCheckable = true; @Suppress("DEPRECATION") run { n.isChecked = on() } } } } }

    /** Lines do not get longer than this on a wide screen. */
    private class Narrow(a: Activity, val most: Int) : android.widget.FrameLayout(a) { override fun onMeasure(w: Int, h: Int) { val wide = MeasureSpec.getSize(w); super.onMeasure(MeasureSpec.makeMeasureSpec(minOf(wide, most), MeasureSpec.EXACTLY), h) } }
}
