package com.hespek.wifiradar

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** Top-down map of a walk, north up: your path, signal colours where you've been, and the router's likely spot. */
class WalkView(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var map: WalkMap? = null
    var fix: RouterFix? = null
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
        fix?.let { x0 = min(x0, it.x - it.radius); x1 = max(x1, it.x + it.radius); y0 = min(y0, it.y - it.radius); y1 = max(y1, it.y + it.radius) }
        val span = max(10.0, max(x1 - x0, y1 - y0) + 4)
        val k = width / span
        val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2
        fun sx(x: Double) = (width / 2 + (x - mx) * k).toFloat()
        fun sy(y: Double) = (HEAD + width / 2 - (y - my) * k).toFloat()
        c.save(); c.clipRect(0f, HEAD, width.toFloat(), HEAD + width)

        // grid
        val g = if (span <= 16) 1 else if (span <= 60) 5 else 10
        line.color = 0x1478FFAA; line.strokeWidth = dp; line.pathEffect = null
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
        for (s in m.samples) mark(c, sx(s.x), sy(s.y), s.rssi)

        // start
        text.textSize = 12 * dp; text.textAlign = Paint.Align.CENTER
        if (m.steps > 3) {
            line.color = 0xFFA3C4B1.toInt(); line.strokeWidth = 2 * dp
            c.drawCircle(sx(0.0), sy(0.0), 7 * dp, line)
            label(c, "Start", sx(0.0), sy(0.0) + 22 * dp)
        }
        // router
        fix?.let { f ->
            val r = (f.radius * k).toFloat()
            fill.color = 0x1FFFFFFF; c.drawCircle(sx(f.x), sy(f.y), r, fill)
            line.color = 0xFFFFFFFF.toInt(); line.strokeWidth = 2 * dp
            line.pathEffect = DashPathEffect(floatArrayOf(7 * dp, 6 * dp), 0f)
            c.drawCircle(sx(f.x), sy(f.y), r, line)
            line.pathEffect = null
            label(c, "Router", sx(f.x), sy(f.y) + 4 * dp)
        }
        for (l in m.labels) label(c, l.name, sx(l.x), sy(l.y) - 12 * dp)
        // you
        val hx = sx(m.here.x); val hy = sy(m.here.y)
        val s = 11 * dp
        c.save(); c.rotate(heading ?: 0f, hx, hy)
        path.reset(); path.moveTo(hx, hy - s); path.lineTo(hx + s * 0.75f, hy + s * 0.8f); path.lineTo(hx, hy + s * 0.4f); path.lineTo(hx - s * 0.75f, hy + s * 0.8f); path.close()
        fill.color = if (walking) 0xFFFFFFFF.toInt() else 0xFFA3C4B1.toInt(); c.drawPath(path, fill)
        c.restore()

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

    private fun label(c: Canvas, s: String, x: Float, y: Float) {
        val w = text.measureText(s) / 2 + 5 * dp
        val cx = x.coerceIn(w, width - w)
        fill.color = 0xD904110A.toInt()
        c.drawRoundRect(cx - w, y - 13 * dp, cx + w, y + 5 * dp, 5 * dp, 5 * dp, fill)
        text.color = 0xFFE6F5EC.toInt(); text.textAlign = Paint.Align.CENTER
        c.drawText(s, cx, y, text)
    }
}
