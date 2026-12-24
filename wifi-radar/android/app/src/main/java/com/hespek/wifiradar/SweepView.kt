package com.hespek.wifiradar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * "Signal flower": one petal per compass sector, longer = stronger.
 * Rotates with the phone so the top is always the way you're facing.
 * After a sweep, a big arrow points toward the router.
 */
class SweepView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    var sweep: DirectionSweep? = null
    var heading: Float = 0f
    var bearing: Float? = null
    var sweeping = false
    /** Direction the user should face now (guided sweep), and how far through holding still (0..1). */
    var target: Float? = null
    var hold = 0f

    private val dp = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val oval = RectF()
    private val arrow = Path()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, min(w, (280 * dp).toInt()))
    }

    // canvas angle (0 = right, clockwise) for a compass bearing, relative to where we face
    private fun screenDeg(bearing: Float) = bearing - heading - 90f

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val rMax = min(cx, cy) - 18 * dp
        val s = sweep

        // rim + ticks
        stroke.strokeWidth = dp; stroke.color = 0x404DFF8F
        c.drawCircle(cx, cy, rMax, stroke)
        c.drawCircle(cx, cy, rMax * 0.5f, stroke.apply { color = 0x1F4DFF8F })

        // petals
        if (s != null) {
            val cur = target?.let { s.binOf(it) } ?: -1
            for (i in 0 until s.bins) {
                val start = screenDeg(i * s.width) - s.width / 2 + 1.5f
                val m = s.mean(i)
                if (m == null) {
                    fill.color = 0x0F4DFF8F
                    oval.set(cx - rMax, cy - rMax, cx + rMax, cy + rMax)
                    c.drawArc(oval, start, s.width - 3f, true, fill)
                } else {
                    val r = rMax * (0.22f + 0.78f * quality(m) / 100f)
                    fill.color = signalColor(m); fill.alpha = 170
                    oval.set(cx - r, cy - r, cx + r, cy + r)
                    c.drawArc(oval, start, s.width - 3f, true, fill)
                }
                if (sweeping && i == cur) {
                    stroke.color = 0xCCFFFFFF.toInt(); stroke.strokeWidth = 2 * dp
                    oval.set(cx - rMax, cy - rMax, cx + rMax, cy + rMax)
                    c.drawArc(oval, start, s.width - 3f, true, stroke)
                    stroke.strokeWidth = dp
                }
            }
        }

        // north marker on the rim
        val nr = Math.toRadians(screenDeg(0f).toDouble())
        text.textSize = 13 * dp; text.typeface = Typeface.DEFAULT_BOLD; text.color = 0xFFFF6B5A.toInt()
        c.drawText("N", cx + cos(nr).toFloat() * (rMax + 10 * dp), cy + sin(nr).toFloat() * (rMax + 10 * dp) + 5 * dp, text)

        // "you face this way" marker
        fill.color = 0xFFD9FFE6.toInt()
        arrow.reset()
        arrow.moveTo(cx, cy - rMax - 2 * dp)
        arrow.lineTo(cx - 6 * dp, cy - rMax - 12 * dp)
        arrow.lineTo(cx + 6 * dp, cy - rMax - 12 * dp)
        arrow.close()
        if (sweeping) c.drawPath(arrow, fill)

        // result arrow toward the router
        bearing?.let { b ->
            val a = Math.toRadians(screenDeg(b).toDouble())
            val ux = cos(a).toFloat(); val uy = sin(a).toFloat()
            val tipX = cx + ux * rMax * 0.95f; val tipY = cy + uy * rMax * 0.95f
            stroke.color = 0xFFFFFFFF.toInt(); stroke.strokeWidth = 5 * dp; stroke.strokeCap = Paint.Cap.ROUND
            c.drawLine(cx - ux * rMax * 0.25f, cy - uy * rMax * 0.25f, tipX, tipY, stroke)
            stroke.strokeWidth = dp; stroke.strokeCap = Paint.Cap.BUTT
            val px = -uy; val py = ux            // perpendicular
            arrow.reset()
            arrow.moveTo(tipX + ux * 10 * dp, tipY + uy * 10 * dp)
            arrow.lineTo(tipX - ux * 12 * dp + px * 11 * dp, tipY - uy * 12 * dp + py * 11 * dp)
            arrow.lineTo(tipX - ux * 12 * dp - px * 11 * dp, tipY - uy * 12 * dp - py * 11 * dp)
            arrow.close()
            fill.color = 0xFFFFFFFF.toInt()
            c.drawPath(arrow, fill)
        }

        // arrow toward the direction to face next
        val t = target
        if (sweeping && t != null) {
            val a = Math.toRadians(screenDeg(t).toDouble())
            val ux = cos(a).toFloat(); val uy = sin(a).toFloat()
            stroke.color = 0xB3FFFFFF.toInt(); stroke.strokeWidth = 3 * dp; stroke.strokeCap = Paint.Cap.ROUND
            c.drawLine(cx + ux * 22 * dp, cy + uy * 22 * dp, cx + ux * rMax * 0.55f, cy + uy * rMax * 0.55f, stroke)
            stroke.strokeWidth = dp; stroke.strokeCap = Paint.Cap.BUTT
        }

        // centre (+ hold-still progress ring)
        fill.color = 0xFF050F0A.toInt(); c.drawCircle(cx, cy, 16 * dp, fill)
        stroke.color = 0x804DFF8F.toInt(); c.drawCircle(cx, cy, 16 * dp, stroke)
        if (sweeping && hold > 0f) {
            stroke.color = 0xFF4DFF8F.toInt(); stroke.strokeWidth = 4 * dp
            oval.set(cx - 20 * dp, cy - 20 * dp, cx + 20 * dp, cy + 20 * dp)
            c.drawArc(oval, -90f, 360f * hold.coerceIn(0f, 1f), false, stroke)
            stroke.strokeWidth = dp
        }
        text.textSize = 11 * dp; text.typeface = Typeface.DEFAULT_BOLD; text.color = 0xFFE6F5EC.toInt()
        c.drawText("You", cx, cy + 4 * dp, text)
    }
}
