package com.hespek.wifiradar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** Top-down map of a walk, north up: your path, signal colours where you've been, and the strongest spot. */
class WalkView(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var map: WalkMap? = null
    var heading: Float? = null
    var walking = false

    private val dp = resources.displayMetrics.density
    private val HEAD = 26 * dp       // scale and north
    private val FOOT = 34 * dp       // colour key
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val path = Path()

    override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.getSize(w); setMeasuredDimension(s, s + (HEAD + FOOT).toInt()) }

    override fun onDraw(c: Canvas) {
        val m = map ?: WalkMap()
        var x0 = m.trail.minOf { it.x }; var x1 = m.trail.maxOf { it.x }
        var y0 = m.trail.minOf { it.y }; var y1 = m.trail.maxOf { it.y }
        val span = max(10.0, max(x1 - x0, y1 - y0) + 4)
        val k = width / span
        val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2
        fun sx(x: Double) = (width / 2 + (x - mx) * k).toFloat()
        fun sy(y: Double) = (HEAD + width / 2 - (y - my) * k).toFloat()
        c.save(); c.clipRect(0f, HEAD, width.toFloat(), HEAD + width)

        // grid
        val g = if (span <= 16) 1 else if (span <= 60) 5 else 10
        line.color = 0x1478FFAA; line.strokeWidth = dp
        var i = Math.floor((mx - span / 2) / g).toInt()
        while (i * g <= mx + span / 2) { val p = sx((i * g).toDouble()); c.drawLine(p, HEAD, p, HEAD + width, line); i++ }
        i = Math.floor((my - span / 2) / g).toInt()
        while (i * g <= my + span / 2) { val p = sy((i * g).toDouble()); c.drawLine(0f, p, width.toFloat(), p, line); i++ }

        // signal colours: soft halo, then a dot per reading
        for (s in m.samples) {
            fill.color = s.rssi?.let { signalColor(it.toDouble()) } ?: NONE; fill.alpha = 30
            c.drawCircle(sx(s.x), sy(s.y), (1.4 * k).toFloat(), fill)
        }
        path.reset()
        m.trail.forEachIndexed { n, p -> if (n == 0) path.moveTo(sx(p.x), sy(p.y)) else path.lineTo(sx(p.x), sy(p.y)) }
        line.color = 0x80E6F5EC.toInt(); line.strokeWidth = 2 * dp
        c.drawPath(path, line)
        dots.clear()
        for (s in m.samples) { mark(c, sx(s.x), sy(s.y), s.rssi); dots.add(PointF(sx(s.x), sy(s.y))) }

        text.textSize = 12 * dp; text.textAlign = Paint.Align.CENTER
        taken.clear()
        fun ring(x: Float, y: Float, r: Float, color: Int, w: Float) {
            line.color = color; line.strokeWidth = w * dp; c.drawCircle(x, y, r * dp, line)
            taken.add(RectF(x - r * dp, y - r * dp, x + r * dp, y + r * dp))
        }
        val best = m.strongest(); val worst = m.weakest()
        if (m.steps > 3) ring(sx(0.0), sy(0.0), 7f, 0xFFA3C4B1.toInt(), 2f)
        best?.let { ring(sx(it.x), sy(it.y), 11f, 0xFFFFFFFF.toInt(), 2.5f) }
        worst?.let { ring(sx(it.x), sy(it.y), 11f, 0xFFFF7A66.toInt(), 2.5f) }
        // you
        val hx = sx(m.here.x); val hy = sy(m.here.y)
        val s = 11 * dp
        c.save(); c.rotate(heading ?: 0f, hx, hy)
        path.reset(); path.moveTo(hx, hy - s); path.lineTo(hx + s * 0.75f, hy + s * 0.8f); path.lineTo(hx, hy + s * 0.4f); path.lineTo(hx - s * 0.75f, hy + s * 0.8f); path.close()
        fill.color = if (walking) 0xFFFFFFFF.toInt() else 0xFFA3C4B1.toInt(); c.drawPath(path, fill)
        c.restore()
        taken.add(RectF(hx - s, hy - s, hx + s, hy + s))
        firstName = taken.size
        // names last, each in the nearest free place
        worst?.let { label(c, "Weakest", sx(it.x), sy(it.y)) }
        best?.let { label(c, "Strongest", sx(it.x), sy(it.y)) }
        for (l in m.places()) label(c, l.name, sx(l.x), sy(l.y))
        if (m.steps > 3) label(c, "Start", sx(0.0), sy(0.0), needed = false)

        c.restore()
        // scale + north
        val bar = (g * k).toFloat()
        line.color = 0xFFA3C4B1.toInt(); line.strokeWidth = 2 * dp
        val by = 12 * dp
        c.drawLine(2 * dp, by, 2 * dp + bar, by, line)
        text.color = 0xFFA3C4B1.toInt(); text.textAlign = Paint.Align.LEFT
        c.drawText("$g m", bar + 10 * dp, by + 4 * dp, text)
        text.textAlign = Paint.Align.RIGHT
        c.drawText("North ↑", width.toFloat(), by + 4 * dp, text)
        text.textAlign = Paint.Align.LEFT
        val ky = HEAD + width + 22 * dp
        KEY.forEachIndexed { n, (name, level) ->
            val kx = width * n / 4f + 8 * dp
            mark(c, kx, ky, level)
            text.color = 0xFFA3C4B1.toInt(); c.drawText(name, kx + 11 * dp, ky + 4 * dp, text)
        }
    }

    /** Shape as well as colour, so it reads without telling red from green. */
    private fun mark(c: Canvas, x: Float, y: Float, rssi: Int?) {
        val r = 5 * dp
        fill.color = rssi?.let { signalColor(it.toDouble()) } ?: NONE
        when {
            rssi == null -> {
                line.color = NONE; line.strokeWidth = 2.5f * dp
                c.drawLine(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, line); c.drawLine(x - r * 0.8f, y + r * 0.8f, x + r * 0.8f, y - r * 0.8f, line)
            }
            rssi > -60 -> c.drawCircle(x, y, r, fill)
            rssi > -70 -> c.drawRect(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, fill)
            else -> { path.reset(); path.moveTo(x, y - r * 1.1f); path.lineTo(x + r * 1.1f, y + r * 0.9f); path.lineTo(x - r * 1.1f, y + r * 0.9f); path.close(); c.drawPath(path, fill) }
        }
    }

    private companion object {
        const val NONE = 0xFFE6F5EC.toInt()
        val KEY = listOf("Good" to -50, "Fair" to -65, "Weak" to -80, "None" to null)
    }

    private val taken = ArrayList<RectF>()     // rings and arrow first, then names from [firstName] on
    private var firstName = 0
    private val dots = ArrayList<PointF>()

    /** Writes [s] beside a point without covering another name, a ring or the arrow, and over as few readings as it can; drops it if it isn't [needed]. */
    private fun label(c: Canvas, s: String, x: Float, y: Float, needed: Boolean = true) {
        val w = text.measureText(s) / 2 + 5 * dp; val h = 9 * dp
        fun box(dx: Float, dy: Float): RectF {
            val cx = (x + dx).coerceIn(w, width - w); val cy = (y + dy).coerceIn(HEAD + h, HEAD + width - h)
            return RectF(cx - w, cy - h, cx + w, cy + h)
        }
        val spots = listOf(23f, 42f, 61f, 80f).flatMapIndexed { far, d ->
            val v = d * dp; val side = w + (d - 9) * dp
            val corner = v * 0.8f
            listOf(box(0f, -v), box(0f, v), box(side, 0f), box(-side, 0f), box(side, -corner), box(-side, -corner), box(side, corner), box(-side, corner))
                .map { it to far }
        }
        val r = spots.filter { (b, _) -> taken.none { RectF.intersects(it, b) } }
            .minByOrNull { (b, far) -> dots.count { it.x > b.left - 4 * dp && it.x < b.right + 4 * dp && it.y > b.top - 4 * dp && it.y < b.bottom + 4 * dp } + far * 1.5 }?.first
            ?: if (needed) spots[0].first else return
        taken.add(r)
        fill.color = 0xD904110A.toInt()
        c.drawRoundRect(r, 5 * dp, 5 * dp, fill)
        text.color = 0xFFE6F5EC.toInt(); text.textAlign = Paint.Align.CENTER
        c.drawText(s, r.centerX(), r.centerY() + 4 * dp, text)
    }

    /** For tests: how many names cover another name, a ring or the arrow. */
    internal fun overlaps() = (firstName until taken.size).sumOf { i -> (0 until i).count { RectF.intersects(taken[i], taken[it]) } }
}
