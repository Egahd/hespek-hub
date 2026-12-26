package com.hespek.wifiradar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** Who is using which part of a band: one hump per network, as wide as it is and as tall as it's strong. */
class ChannelView(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var band = "2.4 GHz"
    var aps: List<Ap> = emptyList()

    private val dp = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (220 * dp).toInt())

    override fun onDraw(c: Canvas) {
        val (lo, hi, ticks) = when (band) {
            "2.4 GHz" -> Triple(2398, 2487, listOf(1, 3, 6, 9, 11, 13))
            "5 GHz" -> Triple(5160, 5900, listOf(36, 52, 100, 116, 132, 149, 165))
            else -> Triple(5935, 7125, listOf(1, 37, 69, 101, 133, 165, 197, 229))
        }
        val base = height - 24 * dp; val top = 22 * dp
        fun x(mhz: Float) = (mhz - lo) / (hi - lo) * width
        fun y(dbm: Double) = (base - (dbm.coerceIn(-95.0, -30.0) + 95) / 65 * (base - top)).toFloat()

        line.strokeWidth = dp; text.textSize = 11 * dp
        for (v in listOf(-80, -60, -40)) { line.color = 0x1478FFAA; c.drawLine(0f, y(v.toDouble()), width.toFloat(), y(v.toDouble()), line) }
        line.color = 0x3D78FFAA; c.drawLine(0f, base, width.toFloat(), base, line)
        text.color = 0xFFA3C4B1.toInt()
        for (t in ticks) {
            val f = when (band) { "2.4 GHz" -> 2407 + 5 * t; "5 GHz" -> 5000 + 5 * t; else -> 5950 + 5 * t }
            c.drawText("$t", x(f.toFloat()).coerceIn(10 * dp, width - 10 * dp), height - 7 * dp, text)
        }
        val order = aps.filter { it.band == band }.sortedBy { it.connected }      // yours is drawn on top
        for (a in order) {
            val l = x(a.center - a.width / 2f); val r = x(a.center + a.width / 2f); val t = y(a.smooth)
            val s = (r - l) * 0.18f
            path.reset(); path.moveTo(l, base); path.cubicTo(l + s, base, l + s * 0.6f, t, l + 2 * s, t)
            path.lineTo(r - 2 * s, t); path.cubicTo(r - s * 0.6f, t, r - s, base, r, base)
            fill.color = if (a.connected) 0x4D5CF59A else 0x1AA3C4B1; c.drawPath(path, fill)
            line.color = if (a.connected) 0xFF5CF59A.toInt() else 0x99A3C4B1.toInt()
            line.strokeWidth = (if (a.connected) 2.5f else 1.25f) * dp
            c.drawPath(path, line)
        }
        // names: yours, then strongest, where they fit
        val taken = ArrayList<RectF>()
        for (a in order.sortedWith(compareByDescending<Ap> { it.connected }.thenByDescending { it.smooth })) {
            val name = a.label.take(16); val w = text.measureText(name) / 2 + 3 * dp
            val cx = x(a.center.toFloat()).coerceIn(w, width - w); val by = y(a.smooth) - 5 * dp
            val b = RectF(cx - w, by - 11 * dp, cx + w, by + 3 * dp)
            if (taken.any { RectF.intersects(it, b) }) continue
            taken.add(b)
            text.color = if (a.connected) 0xFF5CF59A.toInt() else 0xFFE6F5EC.toInt()
            text.isFakeBoldText = a.connected
            c.drawText(name, cx, by, text)
            text.isFakeBoldText = false
        }
    }
}
