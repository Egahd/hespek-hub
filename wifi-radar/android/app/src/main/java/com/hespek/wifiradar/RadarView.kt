package com.hespek.wifiradar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.animation.ValueAnimator
import android.graphics.RectF as Box
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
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
    private val rings = intArrayOf(1, 2, 5, 10, 20, 50, 100)
    private val ranges = intArrayOf(5, 10, 20, 50, 100)
    /** Outer ring in metres: zooms to fit most of the networks shown (far outliers sit on the rim). */
    var range = 20
        private set
    private var rangeDraw = 20.0
    var onRange: ((Int) -> Unit)? = null
    private val boxes = ArrayList<Box>()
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
        bg = RadialGradient(c, c, c, 0xFF0A2C19.toInt(), 0xFF04110A.toInt(), Shader.TileMode.CLAMP)
    }

    private fun radiusFor(d: Double, r: Float) = (r * min(1.0, ln(1 + d) / ln(1 + rangeDraw))).toFloat()

    private fun fitRange() {
        val ds = aps.map { it.distance }.sorted()
        val far = if (ds.isEmpty()) 0.0 else ds[max(0, ceil(ds.size * 0.85).toInt() - 1)]
        val sel = aps.firstOrNull { it.bssid == selected }?.distance ?: 0.0
        val want = max(far, sel) * 1.1
        val r = ranges.firstOrNull { it >= want } ?: 100
        if (r != range) { range = r; onRange?.invoke(r) }
    }

    private fun overlaps(b: Box) = boxes.any { RectF.intersects(it, b) }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val rMax = cx - 14 * dp
        val motion = ValueAnimator.areAnimatorsEnabled()
        val t = System.currentTimeMillis() - start
        fitRange()
        rangeDraw += (range - rangeDraw) * (if (motion) 0.08 else 1.0)
        boxes.clear()
        boxes.add(Box(cx - 16 * dp, cx - 10 * dp, cx + 16 * dp, cx + 22 * dp))   // "You"

        // background disc
        fill.shader = bg
        c.drawCircle(cx, cx, rMax, fill)
        fill.shader = null

        // distance rings, labelled along the upper-right diagonal (away from the axes)
        stroke.strokeWidth = dp
        text.typeface = Typeface.MONOSPACE
        text.textSize = 10.5f * dp
        text.textAlign = Paint.Align.LEFT
        var lastR = -99f
        val drawn = ArrayList<Pair<Int, Float>>()
        for (d in rings.filter { it < rangeDraw * 0.98 } + range) {
            val r = radiusFor(d.toDouble(), rMax)
            if (r - lastR < 16 * dp && d != range) continue
            lastR = r
            stroke.color = if (d == range) 0x6678FFAA else 0x2278FFAA
            c.drawCircle(cx, cx, r, stroke)
            drawn.add(d to r)
        }
        for ((d, r) in drawn.asReversed()) {            // outer ring's label wins any clash
            val lx = cx + r * 0.7071f; val ly = cx - r * 0.7071f
            val label = "$d m"; val w = text.measureText(label) + 6 * dp
            val b = Box(lx - dp, ly - 7 * dp, lx + w, ly + 7 * dp)
            if (overlaps(b)) continue
            boxes.add(b)
            fill.color = 0xD904110A.toInt(); c.drawRect(b, fill)
            text.color = 0xD9A3C4B1.toInt()
            c.drawText(label, lx + 2 * dp, ly + 4 * dp, text)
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

        // sweep (fading trail behind the beam); still when animations are turned off
        val sweep = if (motion) (t % sweepMs) / sweepMs.toFloat() * 360f else -1e6f
        if (motion) {
            oval.set(cx - rMax, cx - rMax, cx + rMax, cx + rMax)
            for (i in 0 until 30) {
                fill.color = Color.argb((50 * (1 - i / 30f)).toInt(), 92, 245, 154)
                c.drawArc(oval, sweep - 90 - (i + 1) * 1.5f, 1.6f, true, fill)
            }
            val srad = Math.toRadians(sweep - 90.0)
            stroke.color = 0xD996FFBE.toInt()
            stroke.strokeWidth = 1.5f * dp
            c.drawLine(cx, cx, cx + cos(srad).toFloat() * rMax, cx + sin(srad).toFloat() * rMax, stroke)
            stroke.strokeWidth = dp
        }

        // blips
        hits.clear()
        text.typeface = Typeface.DEFAULT
        text.textSize = 11 * dp
        val hd = heading
        class Pt(val ap: Ap, val x: Float, val y: Float, val size: Float)
        val pts = ArrayList<Pt>()
        for (ap in aps) {
            val r = radiusFor(ap.distance, rMax)
            val real = ap.bearing != null && hd != null
            val ang = if (real) ((ap.bearing!! - hd!!) % 360 + 360) % 360 else ap.angle
            val rad = Math.toRadians(ang - 90.0)
            val x = cx + cos(rad).toFloat() * r
            val y = cx + sin(rad).toFloat() * r
            val since = if (motion) ((sweep - ang + 360) % 360) / 360f else 0f   // 0 = just swept
            val glow = max(0.45f, 1 - since * 0.6f)
            val col = signalColor(ap.smooth)
            val size = (3.5f + quality(ap.smooth) / 28f) * dp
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
            pts.add(Pt(ap, x, y, size))
            hits.add(Hit(x, y, size + 14 * dp, ap.bssid))
        }

        // labels: most important first; skip any that would cover another label or dot
        text.typeface = Typeface.DEFAULT
        text.textSize = 12 * dp
        text.textAlign = Paint.Align.LEFT
        val order = pts.sortedWith(compareByDescending<Pt> { it.ap.bssid == selected }
            .thenByDescending { it.ap.connected }.thenByDescending { it.ap.smooth })
        var shown = 0
        for (p in order) {
            val isSel = p.ap.bssid == selected
            if (shown >= 8 && !isSel) break
            val name = (if (p.ap.ssid.isEmpty()) "Hidden" else p.ap.ssid).take(18)
            val w = text.measureText(name) + 8 * dp; val h = 17 * dp; val gap = p.size + 5 * dp
            val cands = listOf(
                Box(p.x + gap, p.y - h / 2, p.x + gap + w, p.y + h / 2),
                Box(p.x - gap - w, p.y - h / 2, p.x - gap, p.y + h / 2),
                Box(p.x - w / 2, p.y - gap - h, p.x + w / 2, p.y - gap),
                Box(p.x - w / 2, p.y + gap, p.x + w / 2, p.y + gap + h))
            val ok = cands.firstOrNull { b ->
                b.left > 2 * dp && b.top > 2 * dp && b.right < width - 2 * dp && b.bottom < width - 2 * dp &&
                    !overlaps(b) && pts.none { o -> o !== p && RectF.intersects(b, Box(o.x - o.size, o.y - o.size, o.x + o.size, o.y + o.size)) }
            }
            if (ok == null && !isSel) continue
            val b = ok ?: cands[0]
            boxes.add(b); shown++
            fill.color = if (isSel) 0xF20F261A.toInt() else 0xC704110A.toInt()
            c.drawRoundRect(b, 4 * dp, 4 * dp, fill)
            text.color = if (isSel) Color.WHITE else if (p.ap.ssid.isEmpty()) 0xFFA3C4B1.toInt() else 0xFFE6F5EC.toInt()
            c.drawText(name, b.left + 4 * dp, b.top + 12.5f * dp, text)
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
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 11 * dp
        text.textAlign = Paint.Align.CENTER
        text.color = 0xCCFFFFFF.toInt()
        c.drawText("You", cx, cx + 19 * dp, text)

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
