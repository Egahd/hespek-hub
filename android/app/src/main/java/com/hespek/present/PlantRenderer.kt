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
    private const val LEAF = 0xFF9BE3B0.toInt()
    private const val LEAF_DEEP = 0xFF4FA56A.toInt()
    private const val WILT = 0xFFB8A46A.toInt()
    private const val WILT_DEEP = 0xFF8A7A48.toInt()
    private const val SUN = 0xFFF2C46D.toInt()
    private const val SOIL = 0xFF7A5236.toInt()
    private const val BARK = 0xFF6B4A33.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun draw(canvas: Canvas, w: Float, h: Float, stage: Int, leavesToday: Int, wilting: Boolean, swayDeg: Float = 0f) {
        val baseX = w / 2f
        val groundY = h * 0.86f
        val leafA = if (wilting) WILT else LEAF
        val leafB = if (wilting) WILT_DEEP else LEAF_DEEP

        // Pot
        fill.shader = null
        fill.color = SOIL
        canvas.drawRoundRect(RectF(baseX - w * 0.14f, groundY - h * 0.01f, baseX + w * 0.14f, groundY + h * 0.11f), 18f, 18f, fill)
        fill.color = (SOIL and 0x00FFFFFF) or (0xB3 shl 24)
        canvas.drawRoundRect(RectF(baseX - w * 0.17f, groundY - h * 0.03f, baseX + w * 0.17f, groundY + h * 0.01f), 10f, 10f, fill)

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
            fill.shader = null
            fill.color = SUN
            canvas.drawOval(RectF(baseX - w * 0.025f, groundY - h * 0.045f, baseX + w * 0.025f, groundY - h * 0.01f), fill)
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
        val leafW = w * 0.13f
        val leafH = w * 0.055f
        for (i in 0 until leaves) {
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
        val trunkH = h * (if (stage >= 5) 0.42f else 0.34f)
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
