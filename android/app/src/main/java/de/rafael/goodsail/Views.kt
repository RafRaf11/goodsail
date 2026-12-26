package de.rafael.goodsail

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.View
import android.widget.SeekBar
import kotlin.math.max
import kotlin.math.roundToInt

val WORDS get() = listOf(tr("No rating", "Keine Bewertung"), tr("Good to sail", "Gut zum Segeln"), tr("Caution", "Vorsicht"), tr("Bad", "Schlecht"))
fun levelColour(l: Int) = when (l) { GOOD -> if (Palette.dark) 0xFF62D394.toInt() else 0xFF147A4B.toInt(); CARE -> Palette.amber; BAD -> Palette.red; else -> Palette.mute }

/** The hours as a slider: the worse, the taller and the redder. */
@SuppressLint("ViewConstructor")
class Strip(c: Context) : SeekBar(c) {
    var hours: List<Slot> = emptyList(); set(v) { field = v; max = max(1, v.size - 1); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val d = resources.displayMetrics.density
    init { setPadding(0, 0, 0, 0); thumb = null; background = null; progressDrawable = null; minimumHeight = (48 * d).toInt(); splitTrack = false }
    override fun onDraw(g: Canvas) {
        if (hours.isEmpty()) return; val h = height - 16 * d; val w = width.toFloat() / hours.size
        hours.forEachIndexed { i, s ->
            val x = i * w; p.color = if (s.day) Palette.card else Palette.cardHi; g.drawRect(x, 0f, x + w + .5f, h, p)
            val k = floatArrayOf(.25f, .4f, .7f, 1f)[s.level] * h; p.color = levelColour(s.level); g.drawRect(x, h - k, x + w + .5f, h, p)
        }
        hours.forEachIndexed { i, s -> if (i > 0 && local(s.t).hour == 0) { p.color = Palette.mute; g.drawRect(i * w, 0f, i * w + d, height.toFloat(), p); if ((hours.size - i) * w > 40 * d) { p.textSize = 11.5f * d; g.drawText(dayText(s.t).substringBefore(","), i * w + 4 * d, height - 3 * d, p) } } }
        val x = (progress.toFloat() / max * (width - 14 * d)); p.color = Palette.bg; g.drawRoundRect(x - 2 * d, 0f, x + 16 * d, h + 2 * d, 6 * d, 6 * d, p); p.color = Palette.ink; g.drawRoundRect(x, 0f, x + 14 * d, h, 5 * d, 5 * d, p)
    }
}

/** Colours and what they stand for, in both units. Each number stands at the left end of its colour. */
@SuppressLint("ViewConstructor")
class Legend(c: Context) : View(c) {
    var scale = SCALES.getValue("wind"); set(v) { field = v; contentDescription = tr("Colours in ${v.a} and ${v.b}", "Farben in ${v.a} und ${v.b}"); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val d = resources.displayMetrics.density
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (34 * d).toInt())
    override fun onDraw(g: Canvas) {
        p.color = Palette.card; g.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 10 * d, 10 * d, p); p.textSize = 10.5f * d; val x0 = 36 * d; val w = (width - x0 - 7 * d) / scale.steps.size
        p.color = Palette.ink; g.drawText(scale.a, 7 * d, 11.5f * d, p); p.color = Palette.mute; g.drawText(scale.b, 7 * d, 30 * d, p)
        scale.steps.forEachIndexed { i, (v, c) -> val x = x0 + i * w; p.color = c; g.drawRect(x, 14 * d, x + w + .5f, 20 * d, p); p.color = Palette.ink; g.drawText((if (v % 1.0 == 0.0) r(v) else r(v, 1)) + if (i == scale.steps.size - 1) "+" else "", x, 11.5f * d, p); p.color = Palette.mute; g.drawText(r(v * scale.f, scale.digits), x, 30 * d, p) }
    }
}

/** Wind and gusts over the next days. */
@SuppressLint("ViewConstructor")
class Plot(c: Context, private val hours: List<Slot>, private val l: Limits, private val now: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val d = resources.displayMetrics.density
    init { contentDescription = tr("Wind and gusts over the next three days", "Wind und Böen in den nächsten drei Tagen") }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (160 * d).toInt())
    override fun onDraw(g: Canvas) {
        if (hours.size < 2) return
        val left = 28 * d; val right = width - 32 * d; val t = 8 * d; val b = height - 20 * d; val top = max(max(30.0, l.gust + 4), hours.maxOf { it.v.gust ?: 0.0 })
        fun x(i: Int) = left + (right - left) * i / (hours.size - 1)
        fun y(v: Double) = (b - (b - t) * v / top).toFloat()
        p.textSize = 11.5f * d; p.strokeWidth = d
        for (v in 0..top.toInt() step 10) { p.color = Palette.cardHi; g.drawLine(left, y(v.toDouble()), right, y(v.toDouble()), p); p.color = Palette.mute; p.textAlign = Paint.Align.RIGHT; g.drawText("$v", left - 5 * d, y(v.toDouble()) + 4 * d, p); p.textAlign = Paint.Align.LEFT; g.drawText("${(v * KMH).roundToInt()}", right + 5 * d, y(v.toDouble()) + 4 * d, p) }
        p.textAlign = Paint.Align.CENTER
        hours.forEachIndexed { i, h -> when (local(h.t).hour) { 0 -> { p.color = Palette.cardHi; g.drawLine(x(i), t, x(i), b, p) }; 12 -> { p.color = Palette.mute; g.drawText(dayText(h.t).substringBefore(","), x(i), height - 5 * d, p) } } }
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.BUTT
        fun path(f: (Hour) -> Double?): Path { val q = Path(); var on = false; hours.forEachIndexed { i, h -> val v = f(h.v); if (v == null) on = false else { if (on) q.lineTo(x(i), y(v)) else q.moveTo(x(i), y(v)); on = true } }; return q }
        p.color = Palette.red; p.strokeWidth = 1.5f * d; p.pathEffect = DashPathEffect(floatArrayOf(6 * d, 4 * d), 0f); g.drawPath(Path().apply { moveTo(left, y(l.wind)); lineTo(right, y(l.wind)) }, p)
        p.color = Palette.amber; p.strokeWidth = 2 * d; p.pathEffect = DashPathEffect(floatArrayOf(2 * d, 3 * d), 0f); g.drawPath(path { it.gust }, p)
        p.pathEffect = null; p.color = Palette.teal; p.strokeWidth = 2.5f * d; g.drawPath(path { it.wind }, p); p.color = Palette.ink; p.strokeWidth = 1.5f * d; g.drawLine(x(now), t, x(now), b, p); p.style = Paint.Style.FILL
    }
}

/** A ring round the update button that fills up; the sign under it turns. */
class Turning(private val on: View, private val color: Int) : android.graphics.drawable.Drawable() {
    var part = 0f; set(v) { field = v; invalidateSelf() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = on.context.dp(3).toFloat() }
    override fun draw(c: Canvas) {
        val i = p.strokeWidth * 1.1f; val b = bounds; c.save(); c.rotate(-on.rotation, b.exactCenterX(), b.exactCenterY())
        p.color = (color and 0xFFFFFF) or 0x40000000; c.drawArc(b.left + i, b.top + i, b.right - i, b.bottom - i, 0f, 360f, false, p)
        p.color = color; c.drawArc(b.left + i, b.top + i, b.right - i, b.bottom - i, -90f, 360f * part.coerceIn(.02f, 1f), false, p); c.restore()
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: android.graphics.ColorFilter?) {}
    @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** The message of the update: what it is getting, then what came of it. */
class Notice(c: Context) : android.widget.LinearLayout(c) {
    private val head = c.tv("", 14.5f, true); private val sub = c.tv("", 13f, false, Palette.mute); private val mark = c.tv("", 17f, true).apply { gravity = android.view.Gravity.CENTER }
    private val bar = android.widget.ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressTintList = android.content.res.ColorStateList.valueOf(Palette.teal); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Palette.mute) }
    init {
        orientation = VERTICAL; background = c.round(Palette.card); elevation = c.dp(4).toFloat(); setPadding(c.dp(14), c.dp(10), c.dp(14), c.dp(10)); visibility = GONE; accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        addView(c.row(mark, c.column(head, sub).grow())); addView(bar, LayoutParams(-1, c.dp(5)).apply { topMargin = c.dp(6) }); setOnClickListener { leave() }
    }
    private val leaving = Runnable { leave() }
    private fun leave() { animate().alpha(0f).setDuration(200).withEndAction { visibility = GONE } }
    fun show(title: String, text: String, part: Float? = null, sign: String = "", color: Int = Palette.teal, stay: Long = 0) {
        removeCallbacks(leaving); animate().cancel(); alpha = 1f; visibility = VISIBLE; if (head.text.toString() != title) head.text = title; if (sub.text.toString() != text) sub.text = text
        mark.visibility = if (sign.isEmpty()) GONE else VISIBLE; mark.text = sign; mark.setTextColor(color); mark.minWidth = context.dp(26); mark.setPadding(0, 0, context.dp(8), 0)
        bar.visibility = if (part == null) GONE else VISIBLE; part?.let { bar.setProgress((it * 1000).toInt(), true) }; if (stay > 0) postDelayed(leaving, stay)
    }
}
