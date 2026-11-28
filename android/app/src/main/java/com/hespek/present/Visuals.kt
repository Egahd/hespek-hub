package com.hespek.present

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * A plant that grows one leaf every time you choose real life over the feed today,
 * and grows taller with your lifetime total.
 */
@Composable
fun PresencePlant(leavesToday: Int, lifetime: Int, modifier: Modifier = Modifier) {
    val sway = rememberInfiniteTransition(label = "sway")
    val angle by sway.animateFloat(
        initialValue = -2.5f, targetValue = 2.5f,
        animationSpec = infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "angle",
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val baseX = w / 2f
        val groundY = h * 0.86f
        val n = leavesToday.coerceIn(0, 22)
        val growth = (lifetime.coerceAtMost(200) / 200f)
        val stemH = h * (0.18f + 0.38f * (n / 22f) + 0.2f * growth)
        val bend = w * 0.07f

        // pot
        drawRoundRect(
            color = P.Soil,
            topLeft = Offset(baseX - w * 0.14f, groundY - h * 0.01f),
            size = Size(w * 0.28f, h * 0.12f),
            cornerRadius = CornerRadius(18f, 18f),
        )
        drawRoundRect(
            color = P.Soil.copy(alpha = 0.7f),
            topLeft = Offset(baseX - w * 0.17f, groundY - h * 0.03f),
            size = Size(w * 0.34f, h * 0.04f),
            cornerRadius = CornerRadius(10f, 10f),
        )

        rotate(angle, pivot = Offset(baseX, groundY)) {
            val stem = Path().apply {
                moveTo(baseX, groundY)
                quadraticTo(baseX - bend * 2f, groundY - stemH / 2f, baseX, groundY - stemH)
            }
            drawPath(stem, P.LeafDeep, style = Stroke(width = w * 0.018f, cap = StrokeCap.Round))

            val leafW = w * 0.13f
            val leafH = w * 0.055f
            for (i in 0 until n) {
                val t = (i + 1f) / (n + 1f)
                val y = groundY - stemH * t
                val x = baseX - 2f * (1 - t) * t * bend * 2f
                val side = if (i % 2 == 0) -1f else 1f
                val tl = if (side > 0) Offset(x, y - leafH / 2f) else Offset(x - leafW, y - leafH / 2f)
                rotate(side * -28f, pivot = Offset(x, y)) {
                    drawOval(
                        brush = Brush.linearGradient(listOf(P.Leaf, P.LeafDeep)),
                        topLeft = tl,
                        size = Size(leafW, leafH),
                    )
                }
            }

            val top = Offset(baseX, groundY - stemH)
            if (n >= 5) {
                val r = w * 0.035f
                for (k in 0 until 6) {
                    val a = Math.toRadians(k * 60.0)
                    drawCircle(P.Sun, r, Offset(top.x + cos(a).toFloat() * r * 1.4f, top.y + sin(a).toFloat() * r * 1.4f))
                }
                drawCircle(P.Soil, r * 0.9f, top)
            } else {
                drawCircle(P.Leaf, w * 0.02f, top)
            }
        }
    }
}

/** A breathing orb: expands for 4s (inhale), contracts for 4s (exhale). */
@Composable
fun BreathingOrb(diameter: Dp, content: @Composable () -> Unit = {}) {
    val t = rememberInfiniteTransition(label = "breath")
    val s by t.animateFloat(
        initialValue = 0.55f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "scale",
    )
    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(diameter)) {
            val r = size.minDimension / 2f
            drawCircle(P.Leaf.copy(alpha = 0.08f), r)
            drawCircle(
                brush = Brush.radialGradient(listOf(P.Leaf.copy(alpha = 0.9f), P.LeafDeep.copy(alpha = 0.35f))),
                radius = r * s,
            )
            drawCircle(P.Leaf.copy(alpha = 0.5f), r * s, style = Stroke(width = 3f))
        }
        content()
    }
}
