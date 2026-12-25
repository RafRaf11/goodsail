package de.rafael.goodsail

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Nightline colours; follows the system's light or dark setting unless overridden in the settings. */
object Palette {
    var dark = true
    val bg get() = c("#0B1626", "#F2F5F9")
    val card get() = c("#14233A", "#FFFFFF")
    val cardHi get() = c("#1B3358", "#E3EAF3")
    val teal get() = c("#4FD1C5", "#0F7F74")
    val amber get() = c("#FFC542", "#8A5F00")
    val red get() = c("#FF8A8A", "#B3261E")
    val ink get() = c("#E6EDF5", "#0B1626")
    val mute get() = c("#9DB0C8", "#51617A")
    private fun c(d: String, l: String) = Color.parseColor(if (dark) d else l)
    fun apply(a: Activity) {
        val pref = Prefs.get(a, "ui", "system")
        if (Build.VERSION.SDK_INT >= 31) a.getSystemService(UiModeManager::class.java).setApplicationNightMode(when (pref) { "light" -> UiModeManager.MODE_NIGHT_NO; "dark" -> UiModeManager.MODE_NIGHT_YES; else -> UiModeManager.MODE_NIGHT_AUTO })
        dark = when (pref) { "light" -> false; "dark" -> true; else -> (a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES }
    }
}

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.tv(s: String, size: Float = 15f, bold: Boolean = false, color: Int = Palette.ink) = TextView(this).apply { text = s; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD) }
fun Context.round(color: Int, r: Int = 14) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }
fun Context.pressable(color: Int, r: Int = 14) = RippleDrawable(ColorStateList.valueOf(0x40808080), round(color, r), round(Color.WHITE, r))
fun Context.btn(s: String, primary: Boolean = false, onClick: () -> Unit) = Button(this).apply {
    text = s; isAllCaps = false; textSize = 15f; minHeight = dp(48); minimumHeight = dp(48); minWidth = 0; minimumWidth = dp(48); stateListAnimator = null
    setTextColor(if (primary) Palette.bg else Palette.ink); background = pressable(if (primary) Palette.teal else Palette.cardHi, 24)
    setPadding(dp(18), 0, dp(18), 0); setOnClickListener { onClick() }
    layoutParams = LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(8); topMargin = dp(5); bottomMargin = dp(5) }
}
fun Context.row(vararg v: View) = LinearLayout(this).apply { isBaselineAligned = false; gravity = Gravity.CENTER_VERTICAL; v.forEach { addView(it) } }
fun Context.column(vararg v: View) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; v.forEach { addView(it) } }
fun Context.cardBox(vararg v: View) = column(*v).apply { background = round(Palette.card); setPadding(dp(16), dp(14), dp(16), dp(16)); layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) } }
fun <T : View> T.grow(): T = apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }

/** A round button with a sign only; [name] is read aloud. */
fun Context.sign(icon: Int, name: String, color: Int = Palette.ink, back: Int = Color.TRANSPARENT, onClick: () -> Unit) = ImageButton(this).apply {
    setImageResource(icon); setColorFilter(color); contentDescription = name; if (Build.VERSION.SDK_INT >= 26) tooltipText = name; background = pressable(back, 24); scaleType = ImageView.ScaleType.CENTER
    setOnClickListener { onClick() }; layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
}
/** The large button at the bottom: what comes next. */
fun Context.big(s: String, icon: Int, primary: Boolean = true, onClick: () -> Unit) = LinearLayout(this).apply {
    val color = if (primary) Palette.bg else Palette.ink; gravity = Gravity.CENTER; background = pressable(if (primary) Palette.teal else Palette.cardHi, 28); setPadding(dp(12), 0, dp(16), 0); isClickable = true; isFocusable = true; contentDescription = s
    addView(ImageView(context).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) }); addView(tv(s, 17f, true, color).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
    accessibilityDelegate = object : View.AccessibilityDelegate() { override fun onInitializeAccessibilityNodeInfo(v: View, n: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, n); n.className = "android.widget.Button" } }
    setOnClickListener { onClick() }; layoutParams = LinearLayout.LayoutParams(-2, dp(56))
}
