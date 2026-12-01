package com.hespek.wifiradar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

/** Animated radar screen: rings, rotating sweep and one blip per access point. */
class RadarView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {

    var aps: List<Ap> = emptyList()
    var selected: String? = null
    /** Compass heading of the phone's top edge; when set, measured networks sit at their real direction. */
    var heading: Float? = null
    var onSelect: ((String) -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private val start = System.currentTimeMillis()
    private val rings = intArrayOf(2, 5, 10, 25, 50, 100)
    private val maxD = 100.0
    private val sweepMs = 4000L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var bg: RadialGradient? = null

    private class Hit(val x: Float, val y: Float, val r: Float, val bssid: String)
    private val hits = ArrayList<Hit>()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val size = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val c = w / 2f
        bg = RadialGradient(c, c, c, 0xFF08301A.toInt(), 0xFF03120A.toInt(), Shader.TileMode.CLAMP)
    }

    private fun radiusFor(d: Double, r: Float) = (r * ln(1 + d) / ln(1 + maxD)).toFloat()

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val rMax = cx - 14 * dp
        val t = System.currentTimeMillis() - start

        // background disc
        fill.shader = bg
        c.drawCircle(cx, cx, rMax, fill)
        fill.shader = null

        // distance rings
        stroke.strokeWidth = dp
        text.typeface = Typeface.MONOSPACE
        text.textSize = 10 * dp
        text.textAlign = Paint.Align.LEFT
        for (d in rings) {
            val r = radiusFor(d.toDouble(), rMax)
            stroke.color = if (d == 100) 0x734DFF8F else 0x294DFF8F
            c.drawCircle(cx, cx, r, stroke)
            text.color = 0x80A0FFC8.toInt()
            c.drawText("${d}m", cx + 4 * dp, cx - r + 12 * dp, text)
        }

        // crosshair + ticks
        stroke.color = 0x1F4DFF8F
        c.drawLine(cx - rMax, cx, cx + rMax, cx, stroke)
        c.drawLine(cx, cx - rMax, cx, cx + rMax, stroke)
        stroke.color = 0x594DFF8F
        for (a in 0 until 360 step 10) {
            val rad = Math.toRadians(a - 90.0)
            val l = (if (a % 30 == 0) 10 else 5) * dp
            val co = cos(rad).toFloat(); val si = sin(rad).toFloat()
            c.drawLine(cx + co * rMax, cx + si * rMax, cx + co * (rMax - l), cx + si * (rMax - l), stroke)
        }

        // sweep (fading trail behind the beam)
        val sweep = (t % sweepMs) / sweepMs.toFloat() * 360f
        oval.set(cx - rMax, cx - rMax, cx + rMax, cx + rMax)
        for (i in 0 until 30) {
            fill.color = Color.argb((60 * (1 - i / 30f)).toInt(), 77, 255, 143)
            c.drawArc(oval, sweep - 90 - (i + 1) * 1.5f, 1.6f, true, fill)
        }
        val srad = Math.toRadians(sweep - 90.0)
        stroke.color = 0xE68CFFB4.toInt()
        stroke.strokeWidth = 2 * dp
        c.drawLine(cx, cx, cx + cos(srad).toFloat() * rMax, cx + sin(srad).toFloat() * rMax, stroke)
        stroke.strokeWidth = dp

        // blips
        hits.clear()
        text.typeface = Typeface.DEFAULT
        text.textSize = 11 * dp
        val hd = heading
        for (ap in aps) {
            val r = radiusFor(ap.distance, rMax)
            val real = ap.bearing != null && hd != null
            val ang = if (real) ((ap.bearing!! - hd!!) % 360 + 360) % 360 else ap.angle
            val rad = Math.toRadians(ang - 90.0)
            val x = cx + cos(rad).toFloat() * r
            val y = cx + sin(rad).toFloat() * r
            val since = ((sweep - ang + 360) % 360) / 360f        // 0 = just swept
            val glow = max(0.25f, 1 - since * 0.85f)
            val col = signalColor(ap.smooth)
            val size = (3 + quality(ap.smooth) / 25f) * dp
            val isSel = ap.bssid == selected

            if (real) {                        // measured direction: beam from you to it
                stroke.color = col; stroke.alpha = 150; stroke.strokeWidth = 2 * dp
                c.drawLine(cx, cx, x, y, stroke)
                stroke.strokeWidth = dp
            }
            fill.color = col
            fill.alpha = (glow * 70).toInt()
            c.drawCircle(x, y, size * 2.2f, fill)
            fill.alpha = (glow * 255).toInt()
            c.drawCircle(x, y, size, fill)

            if (ap.connected) {               // ring marks the network you're on
                stroke.color = 0xFFFFFFFF.toInt()
                stroke.alpha = (glow * 200).toInt()
                c.drawCircle(x, y, size + 3 * dp, stroke)
            }
            if (isSel) {
                val p = (t / 120f) % 10f
                stroke.color = col
                stroke.alpha = ((1 - p / 10f) * 255).toInt()
                stroke.strokeWidth = 1.5f * dp
                c.drawCircle(x, y, size + (6 + p) * dp, stroke)
                stroke.strokeWidth = dp
            }
            if (glow > 0.5f || isSel) {
                text.color = 0xFFD9FFE6.toInt()
                text.alpha = if (isSel) 255 else (glow * 255).toInt()
                val left = x > cx                 // label on the inner side so it never clips
                text.textAlign = if (left) Paint.Align.RIGHT else Paint.Align.LEFT
                val name = ap.ssid.ifEmpty { "‹hidden›" }.take(18)
                c.drawText(name, if (left) x - size - 4 * dp else x + size + 4 * dp, y + 4 * dp, text)
            }
            hits.add(Hit(x, y, size + 14 * dp, ap.bssid))
        }

        // north marker (radar turns with the compass)
        if (hd != null) {
            val nr = Math.toRadians(-hd - 90.0)
            text.typeface = Typeface.DEFAULT_BOLD; text.textSize = 13 * dp
            text.textAlign = Paint.Align.CENTER; text.color = 0xFFFF6B5A.toInt()
            c.drawText("N", cx + cos(nr).toFloat() * (rMax - 22 * dp), cx + sin(nr).toFloat() * (rMax - 22 * dp) + 5 * dp, text)
        }

        // you
        fill.color = Color.WHITE
        fill.alpha = 70
        c.drawCircle(cx, cx, 8 * dp, fill)
        fill.alpha = 255
        c.drawCircle(cx, cx, 4 * dp, fill)
        text.typeface = Typeface.MONOSPACE
        text.textSize = 10 * dp
        text.textAlign = Paint.Align.LEFT
        text.color = 0xB3FFFFFF.toInt()
        c.drawText("YOU", cx + 7 * dp, cx + 15 * dp, text)

        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val best = hits.filter { hypot(it.x - e.x, it.y - e.y) < it.r }
                    .minByOrNull { hypot(it.x - e.x, it.y - e.y) }
                if (best != null) onSelect?.invoke(best.bssid)
                performClick()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}
