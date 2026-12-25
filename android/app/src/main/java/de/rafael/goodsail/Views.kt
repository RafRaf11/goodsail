package de.rafael.goodsail

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.View
import android.widget.SeekBar
import kotlin.math.max
import kotlin.math.roundToInt

val WORDS = listOf("No rating", "Good to sail", "Caution", "Bad")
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

/** Colours and what they stand for, in both units. */
@SuppressLint("ViewConstructor")
class Legend(c: Context, private val flat: Boolean) : View(c) {
    var scale = SCALES.getValue("wind"); set(v) { field = v; contentDescription = "Colours in ${v.a} and ${v.b}"; requestLayout(); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val d = resources.displayMetrics.density; private val row = 17 * d
    override fun onMeasure(w: Int, h: Int) = if (flat) setMeasuredDimension(minOf(MeasureSpec.getSize(w), (350 * d).toInt()), (44 * d).toInt()) else setMeasuredDimension((86 * d).toInt(), (row * (scale.steps.size + 1) + 12 * d).toInt())
    private fun step(v: Double) = if (v % 1.0 == 0.0) r(v) else r(v, 1)
    /** One line: each number stands at the left end of its colour. */
    private fun flat(g: Canvas) {
        p.color = Palette.card; g.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 12 * d, 12 * d, p); p.textSize = 11.5f * d; p.textAlign = Paint.Align.LEFT; val x0 = 42 * d; val w = (width - x0 - 8 * d) / scale.steps.size
        p.color = Palette.ink; g.drawText(scale.a, 8 * d, 14 * d, p); p.color = Palette.mute; g.drawText(scale.b, 8 * d, 38 * d, p)
        scale.steps.forEachIndexed { i, (v, c) -> val x = x0 + i * w; p.color = c; g.drawRect(x, 18 * d, x + w + .5f, 26 * d, p); p.color = Palette.ink; g.drawText(step(v) + if (i == scale.steps.size - 1) "+" else "", x, 14 * d, p); p.color = Palette.mute; g.drawText(r(v * scale.f, scale.digits), x, 38 * d, p) }
    }
    override fun onDraw(g: Canvas) {
        if (flat) return flat(g)
        p.color = Palette.card; p.style = Paint.Style.FILL; g.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 12 * d, 12 * d, p); p.textSize = 11.5f * d; p.textAlign = Paint.Align.RIGHT
        fun line(i: Int, a: String, b: String) { val y = 6 * d + row * i + row / 2 - (p.ascent() + p.descent()) / 2; p.color = Palette.ink; g.drawText(a, 46 * d, y, p); p.color = Palette.mute; g.drawText(b, 79 * d, y, p) }
        line(0, scale.a, scale.b)
        scale.steps.reversed().forEachIndexed { i, (v, c) -> p.color = c; g.drawRect(8 * d, 6 * d + row * (i + 1), 19 * d, 6 * d + row * (i + 2) + .5f, p); val t = step(v); line(i + 1, if (i == 0) "$t+" else t, r(v * scale.f, scale.digits)) }
    }
}

/** Wind and gusts over the next days. */
@SuppressLint("ViewConstructor")
class Plot(c: Context, private val hours: List<Slot>, private val l: Limits, private val now: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val d = resources.displayMetrics.density
    init { contentDescription = "Wind and gusts over the next three days" }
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
