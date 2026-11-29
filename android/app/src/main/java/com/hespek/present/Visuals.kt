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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * The presence plant: grows through stages with your lifetime total, gets a leaf
 * (or blossom, once it's a tree) for every choice today, and droops if today
 * you let more through than you turned back.
 */
@Composable
fun PresencePlant(stage: Int, leavesToday: Int, wilting: Boolean, modifier: Modifier = Modifier, growNew: Boolean = false) {
    val grow = remember { androidx.compose.animation.core.Animatable(if (growNew) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(growNew) {
        if (growNew) {
            kotlinx.coroutines.delay(450)
            grow.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 120f))
        }
    }
    val sway = rememberInfiniteTransition(label = "sway")
    val angle by sway.animateFloat(
        initialValue = -2.5f, targetValue = 2.5f,
        animationSpec = infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "angle",
    )
    Canvas(modifier.clipToBounds()) {
        drawIntoCanvas { canvas ->
            PlantRenderer.draw(canvas.nativeCanvas, size.width, size.height, stage, leavesToday, wilting, angle, night = P.dark, newLeaf = grow.value)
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
            drawCircle(P.LeafDeep.copy(alpha = 0.12f), r)
            drawCircle(P.Leaf, r * s, center = center.copy(y = center.y + 10f))  // chunky ledge
            drawCircle(
                brush = Brush.radialGradient(listOf(P.LeafDeep, P.Leaf)),
                radius = r * s,
            )
            drawCircle(P.OnPrimary.copy(alpha = 0.35f), r * s * 0.82f, style = Stroke(width = 6f))
        }
        content()
    }
}
