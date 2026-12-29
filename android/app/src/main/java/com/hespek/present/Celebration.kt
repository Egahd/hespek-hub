package com.hespek.present

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import kotlin.random.Random

private data class Bit(val x: Float, val speed: Float, val drift: Float, val spin: Float, val size: Float, val color: Color, val delay: Float)

/** Falling confetti, played once. */
@Composable
fun Confetti(modifier: Modifier = Modifier, pieces: Int = 90) {
    val colors = listOf(P.LeafDeep, P.Orange, P.Yellow, P.Purple, P.Sky, Color(0xFFFF5A8A))
    val bits = remember {
        List(pieces) {
            Bit(
                x = Random.nextFloat(), speed = 0.7f + Random.nextFloat() * 0.8f, drift = Random.nextFloat() * 2 - 1,
                spin = Random.nextFloat() * 720 - 360, size = 8f + Random.nextFloat() * 10f,
                color = colors[it % colors.size], delay = Random.nextFloat() * 0.25f,
            )
        }
    }
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(2600, easing = LinearEasing)) }
    Canvas(modifier) {
        val p = t.value
        bits.forEach { b ->
            val local = ((p - b.delay) / (1 - b.delay)).coerceIn(0f, 1f)
            if (local <= 0f || local >= 1f) return@forEach
            val y = -40f + local * b.speed * size.height * 1.2f
            val x = b.x * size.width + b.drift * 80f * local
            rotate(b.spin * local, pivot = Offset(x, y)) {
                drawRect(b.color.copy(alpha = 1f - local * 0.6f), topLeft = Offset(x, y), size = Size(b.size, b.size * 0.55f))
            }
        }
    }
}

/**
 * Full-screen reward: XP count-up, animated level bar, level-up, quests and badges.
 * Tapping anywhere (or [autoCloseMs]) calls [onDone].
 */
@Composable
fun CelebrationOverlay(reward: Game.Reward, title: String, onDone: () -> Unit, autoCloseMs: Long? = null) {
    val c = LocalContext.current
    val pop = remember { Animatable(0.6f) }
    val count = remember { Animatable(0f) }
    val bar = remember { Animatable(0f) }
    val before = reward.totalXp - reward.xp
    val levelNow = reward.levelAfter
    val a = Game.xpForLevel(levelNow)
    val b = Game.xpForLevel(levelNow + 1)
    val startFrac = if (reward.leveledUp) 0f else ((before - a).toFloat() / (b - a)).coerceIn(0f, 1f)
    val endFrac = ((reward.totalXp - a).toFloat() / (b - a)).coerceIn(0f, 1f)

    LaunchedEffect(Unit) {
        Feedback.win(c, big = reward.leveledUp)
        launch { pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)) }
        launch { count.animateTo(reward.xp.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
        bar.snapTo(startFrac)
        delay(300)
        bar.animateTo(endFrac, tween(900, easing = FastOutSlowInEasing))
        if (autoCloseMs != null) {
            delay(autoCloseMs)
            onDone()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC2B2118))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        val big = reward.leveledUp || reward.badges.isNotEmpty()
        val still = remember { reducedMotion(c) }
        if (big && !still) Confetti(Modifier.fillMaxSize())
        Column(
            Modifier
                .padding(28.dp)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Card {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.Center) {
                        if (big && !still) Sunburst(if (reward.leveledUp) P.Purple else P.Orange, Modifier.size(150.dp))
                        IconBadge(
                            if (reward.leveledUp) Icons.Rounded.Celebration else if (reward.xp >= 10) Icons.Rounded.AutoAwesome else Icons.Rounded.FitnessCenter,
                            if (reward.leveledUp) P.Purple else if (reward.xp >= 10) P.Orange else P.Sky,
                            80.dp,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (reward.leveledUp) "Level up!" else title,
                        color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka, textAlign = TextAlign.Center,
                    )
                    Text(
                        "+${count.value.toInt()} XP",
                        color = P.Leaf, fontSize = 48.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka,
                    )
                    reward.note?.let {
                        Text(it, color = P.Muted, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LevelBadge(levelNow, 44)
                        Column(Modifier.weight(1f)) {
                            Text("Level $levelNow", color = P.Text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.height(4.dp))
                            FatBar(bar.value, P.LeafDeep, animate = false)
                        }
                    }
                    reward.quests.forEach {
                        Spacer(Modifier.height(10.dp))
                        Chip("Quest complete: ${it.title}  +${it.xp}", P.Yellow, icon = it.icon)
                    }
                    reward.badges.forEach {
                        Spacer(Modifier.height(10.dp))
                        Chip("New badge: ${it.title}", P.TintLavender, icon = it.icon)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Tap to continue", color = P.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Slowly turning rays behind a reward icon. */
@Composable
fun Sunburst(color: Color, modifier: Modifier = Modifier) {
    val spin by rememberInfiniteTransition(label = "rays").animateFloat(
        0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "spin",
    )
    Canvas(modifier) {
        val r = size.minDimension / 2f
        rotate(spin) {
            for (k in 0 until 12) {
                val a0 = Math.toRadians(k * 30.0)
                val a1 = Math.toRadians(k * 30.0 + 12)
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(center.x, center.y)
                    lineTo(center.x + r * kotlin.math.cos(a0).toFloat(), center.y + r * kotlin.math.sin(a0).toFloat())
                    lineTo(center.x + r * kotlin.math.cos(a1).toFloat(), center.y + r * kotlin.math.sin(a1).toFloat())
                    close()
                }
                drawPath(path, androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(color.copy(alpha = 0.45f), color.copy(alpha = 0f)), center = center, radius = r,
                ))
            }
        }
    }
}

/** Round level medallion with a little 3D ledge. */
@Composable
fun LevelBadge(level: Int, sizeDp: Int = 56) {
    Box(Modifier.size((sizeDp + 4).dp)) {
        Box(Modifier.size(sizeDp.dp).offset(y = 4.dp).background(P.Yellow.darker(), CircleShape))
        Box(
            Modifier.size(sizeDp.dp).background(P.Yellow, CircleShape).border(3.dp, P.Yellow.darker(0.88f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("$level", color = P.Ink, fontSize = (sizeDp * 0.42f).sp, fontWeight = FontWeight.Black)
        }
    }
}
