package com.hespek.present

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the presence plant with plain Android graphics so the app and the
 * home-screen widget show exactly the same thing.
 *
 * stage: 0 seed · 1 sprout · 2 seedling · 3 flowering · 4 young tree · 5 tree (lifetime progress)
 * leavesToday: one leaf per "chose life" today
 * wilting: today you let more through than you turned back
 */
object PlantRenderer {
    private const val LEAF = 0xFF34C46A.toInt()
    private const val LEAF_DEEP = 0xFF15803D.toInt()
    private const val WILT = 0xFFB8A46A.toInt()
    private const val WILT_DEEP = 0xFF8A7A48.toInt()
    private const val SUN = 0xFFFFB020.toInt()
    private const val SOIL = 0xFF7A5236.toInt()
    private const val BARK = 0xFF6B4A33.toInt()

    /** Scale of the newest leaf (0→1 while it grows in). */
    private var pop = 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private const val POT = 0xFFD9744A.toInt()
    private const val POT_RIM = 0xFFB65B36.toInt()
    private const val POT_SHADE = 0xFFC2653F.toInt()
    private const val DIRT = 0xFF5B3A26.toInt()
    private const val HILL = 0xFFE3F4D7.toInt()
    private const val HILL_BACK = 0xFFEFF8E6.toInt()
    private const val SKY_SUN = 0xFFFFE7A3.toInt()

    /**
     * Draws a little scene: sun, hills, terracotta pot and the plant.
     * The plant itself is drawn in a centred square so it never looks lost on a wide card.
     */
    fun draw(
        canvas: Canvas, w: Float, h: Float, stage: Int, leavesToday: Int, wilting: Boolean,
        swayDeg: Float = 0f, night: Boolean = false, newLeaf: Float = 1f,
    ) {
        pop = newLeaf
        // Backdrop: sun and soft hills by day; moon, stars and dusky hills at night
        fill.shader = null
        val r = minOf(w, h) * 0.16f
        if (night) {
            fill.color = 0xFFF3E6C4.toInt()
            canvas.drawCircle(w * 0.80f, h * 0.24f, r * 0.8f, fill)
            fill.color = 0xFF241E18.toInt()
            canvas.drawCircle(w * 0.80f + r * 0.35f, h * 0.24f - r * 0.2f, r * 0.7f, fill)   // crescent
            fill.color = 0x99F3E6C4.toInt()
            listOf(0.12f to 0.18f, 0.3f to 0.1f, 0.55f to 0.22f, 0.92f to 0.5f, 0.2f to 0.42f).forEach { (x, y) ->
                canvas.drawCircle(w * x, h * y, r * 0.06f, fill)
            }
        } else {
            fill.color = SKY_SUN
            canvas.drawCircle(w * 0.80f, h * 0.24f, r, fill)
        }
        fill.color = if (night) 0xFF1E2A20.toInt() else HILL_BACK
        canvas.drawOval(RectF(-w * 0.2f, h * 0.70f, w * 0.65f, h * 1.25f), fill)
        fill.color = if (night) 0xFF243427.toInt() else HILL
        canvas.drawOval(RectF(w * 0.25f, h * 0.76f, w * 1.25f, h * 1.3f), fill)

        val s = minOf(w, h)
        canvas.save()
        canvas.translate((w - s) / 2f, h - s)
        drawScene(canvas, s, s, stage, leavesToday, wilting, swayDeg)
        canvas.restore()
    }

    private fun drawScene(canvas: Canvas, w: Float, h: Float, stage: Int, leavesToday: Int, wilting: Boolean, swayDeg: Float) {
        val baseX = w / 2f
        val groundY = h * 0.72f          // soil line
        val leafA = if (wilting) WILT else LEAF
        val leafB = if (wilting) WILT_DEEP else LEAF_DEEP

        // Ground shadow
        fill.shader = null
        fill.color = 0x22000000
        canvas.drawOval(RectF(baseX - w * 0.24f, h * 0.93f, baseX + w * 0.24f, h * 0.99f), fill)

        // Terracotta pot: tapered body, darker side, thick rim, soil
        val top = groundY + h * 0.03f
        val bottom = h * 0.95f
        val body = Path().apply {
            moveTo(baseX - w * 0.19f, top)
            lineTo(baseX + w * 0.19f, top)
            lineTo(baseX + w * 0.14f, bottom)
            quadTo(baseX, bottom + h * 0.02f, baseX - w * 0.14f, bottom)
            close()
        }
        fill.color = POT
        canvas.drawPath(body, fill)
        val shade = Path().apply {
            moveTo(baseX + w * 0.07f, top)
            lineTo(baseX + w * 0.19f, top)
            lineTo(baseX + w * 0.14f, bottom)
            lineTo(baseX + w * 0.05f, bottom + h * 0.01f)
            close()
        }
        fill.color = POT_SHADE
        canvas.drawPath(shade, fill)
        fill.color = POT_RIM
        canvas.drawRoundRect(RectF(baseX - w * 0.22f, groundY - h * 0.02f, baseX + w * 0.22f, top + h * 0.03f), 14f, 14f, fill)
        fill.color = DIRT
        canvas.drawOval(RectF(baseX - w * 0.18f, groundY - h * 0.025f, baseX + w * 0.18f, groundY + h * 0.02f), fill)

        canvas.save()
        canvas.rotate(swayDeg, baseX, groundY)
        if (stage >= 4) drawTree(canvas, w, h, baseX, groundY, stage, leavesToday, wilting, leafA, leafB)
        else drawPlant(canvas, w, h, baseX, groundY, stage, leavesToday, wilting, leafA, leafB)
        canvas.restore()
    }

    private fun drawPlant(
        canvas: Canvas, w: Float, h: Float, baseX: Float, groundY: Float,
        stage: Int, leavesToday: Int, wilting: Boolean, leafA: Int, leafB: Int,
    ) {
        if (stage == 0 && leavesToday == 0) {
            // A seed just breaking the soil, with a tiny curled shoot.
            fill.shader = null
            fill.color = 0xFF8A5A3C.toInt()
            canvas.drawOval(RectF(baseX - w * 0.045f, groundY - h * 0.05f, baseX + w * 0.045f, groundY + h * 0.005f), fill)
            fill.color = 0xFFA8754F.toInt()
            canvas.drawOval(RectF(baseX - w * 0.03f, groundY - h * 0.045f, baseX + w * 0.0f, groundY - h * 0.02f), fill)
            stroke.color = LEAF_DEEP
            stroke.strokeWidth = w * 0.018f
            val shoot = Path().apply {
                moveTo(baseX, groundY - h * 0.045f)
                quadTo(baseX - w * 0.01f, groundY - h * 0.12f, baseX + w * 0.035f, groundY - h * 0.13f)
            }
            canvas.drawPath(shoot, stroke)
            fill.color = LEAF
            canvas.drawOval(RectF(baseX + w * 0.02f, groundY - h * 0.16f, baseX + w * 0.085f, groundY - h * 0.115f), fill)
            return
        }
        val n = leavesToday.coerceIn(0, 22)
        val stageBoost = stage / 3f
        val stemH = h * (0.16f + 0.32f * (n / 22f) + 0.18f * stageBoost)
        val bend = w * (if (wilting) 0.12f else 0.07f)

        val tipX = if (wilting) baseX + w * 0.08f else baseX
        val tipY = groundY - stemH * (if (wilting) 0.9f else 1f)
        val stem = Path().apply {
            moveTo(baseX, groundY)
            quadTo(baseX - bend * 2f, groundY - stemH / 2f, tipX, tipY)
        }
        stroke.color = leafB
        stroke.strokeWidth = w * 0.018f
        canvas.drawPath(stem, stroke)

        // Leaves: at least a couple from the plant's stage, plus one per choice today.
        val leaves = maxOf(n, stage * 2)
        for (i in 0 until leaves) {
            val grow = if (i == leaves - 1 && leavesToday > 0) pop.coerceAtLeast(0.05f) else 1f
            val leafW = w * 0.13f * grow
            val leafH = w * 0.055f * grow
            val t = (i + 1f) / (leaves + 1f)
            val x = (1 - t) * (1 - t) * baseX + 2 * (1 - t) * t * (baseX - bend * 2f) + t * t * tipX
            val y = (1 - t) * (1 - t) * groundY + 2 * (1 - t) * t * (groundY - stemH / 2f) + t * t * tipY
            val side = if (i % 2 == 0) -1f else 1f
            val droop = if (wilting) 35f else 0f
            canvas.save()
            canvas.rotate(side * -28f + droop * side * -1f + (if (wilting) 30f else 0f), x, y)
            fill.shader = LinearGradient(x, y - leafH, x + side * leafW, y + leafH, leafA, leafB, Shader.TileMode.CLAMP)
            val r = if (side > 0) RectF(x, y - leafH / 2, x + leafW, y + leafH / 2)
            else RectF(x - leafW, y - leafH / 2, x, y + leafH / 2)
            canvas.drawOval(r, fill)
            canvas.restore()
        }
        fill.shader = null
        if (stage >= 3 || n >= 5) drawFlower(canvas, tipX, tipY, w * 0.035f, wilting)
        else {
            fill.color = leafA
            canvas.drawCircle(tipX, tipY, w * 0.02f, fill)
        }
    }

    private fun drawTree(
        canvas: Canvas, w: Float, h: Float, baseX: Float, groundY: Float,
        stage: Int, leavesToday: Int, wilting: Boolean, leafA: Int, leafB: Int,
    ) {
        val trunkH = h * (if (stage >= 5) 0.34f else 0.28f)
        val topY = groundY - trunkH
        val trunk = Path().apply {
            moveTo(baseX - w * 0.035f, groundY)
            quadTo(baseX - w * 0.05f, groundY - trunkH * 0.5f, baseX - w * 0.015f, topY)
            lineTo(baseX + w * 0.015f, topY)
            quadTo(baseX + w * 0.02f, groundY - trunkH * 0.5f, baseX + w * 0.035f, groundY)
            close()
        }
        fill.shader = null
        fill.color = BARK
        canvas.drawPath(trunk, fill)
        stroke.color = BARK
        stroke.strokeWidth = w * 0.014f
        canvas.drawLine(baseX, topY + trunkH * 0.25f, baseX - w * 0.12f, topY - h * 0.02f, stroke)
        canvas.drawLine(baseX, topY + trunkH * 0.35f, baseX + w * 0.13f, topY + h * 0.01f, stroke)

        // Canopy: overlapping circles; bigger for a full tree, thinner when wilting.
        val r = w * (if (stage >= 5) 0.15f else 0.12f) * (if (wilting) 0.85f else 1f)
        val blobs = listOf(0f to -0.9f, -1.1f to -0.2f, 1.1f to -0.2f, -0.55f to 0.45f, 0.55f to 0.45f, 0f to 0f)
        blobs.forEachIndexed { i, (dx, dy) ->
            val cx = baseX + dx * r
            val cy = topY - r * 0.6f + dy * r
            fill.shader = LinearGradient(cx, cy - r, cx, cy + r, leafA, leafB, Shader.TileMode.CLAMP)
            fill.alpha = if (i == blobs.lastIndex) 255 else 235
            canvas.drawCircle(cx, cy, r, fill)
        }
        fill.shader = null
        fill.alpha = 255
        // Today's choices show as blossoms on the canopy.
        val count = leavesToday.coerceAtMost(14)
        for (i in 0 until count) {
            val a = i * 2.4
            val d = r * (0.4f + 0.9f * ((i * 37) % 10) / 10f)
            drawFlower(canvas, baseX + cos(a).toFloat() * d, topY - r * 0.6f + sin(a).toFloat() * d * 0.8f, w * 0.018f, wilting)
        }
    }

    private fun drawFlower(canvas: Canvas, x: Float, y: Float, r: Float, wilting: Boolean) {
        fill.shader = null
        fill.color = if (wilting) WILT else SUN
        for (k in 0 until 6) {
            val a = Math.toRadians(k * 60.0)
            canvas.drawCircle(x + cos(a).toFloat() * r * 1.4f, y + sin(a).toFloat() * r * 1.4f, r, fill)
        }
        fill.color = SOIL
        canvas.drawCircle(x, y, r * 0.9f, fill)
    }

    fun bitmap(sizePx: Int, stage: Int, leavesToday: Int, wilting: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        draw(Canvas(bmp), sizePx.toFloat(), sizePx.toFloat(), stage, leavesToday, wilting)
        return bmp
    }
}
