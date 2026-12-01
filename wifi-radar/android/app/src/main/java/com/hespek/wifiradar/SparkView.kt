package com.hespek.wifiradar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** Small line graph of recent signal readings (-100..-30 dBm). */
class SparkView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    private val dp = resources.displayMetrics.density
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp; color = 0x1F4DFF8F
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * dp
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private var data: List<Int> = emptyList()

    fun set(values: List<Int>, color: Int) {
        data = values
        line.color = color
        invalidate()
    }

    private fun yFor(v: Int): Float {
        val h = height.toFloat() - 4 * dp
        return 2 * dp + h - (v.coerceIn(-100, -30) + 100) / 70f * h
    }

    override fun onDraw(c: Canvas) {
        for (v in intArrayOf(-40, -60, -80)) c.drawLine(0f, yFor(v), width.toFloat(), yFor(v), grid)
        if (data.size < 2) return
        path.reset()
        data.forEachIndexed { i, v ->
            val x = i / 39f * width
            if (i == 0) path.moveTo(x, yFor(v)) else path.lineTo(x, yFor(v))
        }
        c.drawPath(path, line)
    }
}
