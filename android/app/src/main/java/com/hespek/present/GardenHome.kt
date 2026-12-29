package com.hespek.present

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ───────────────────────── The scene

private enum class Sky { DAWN, DAY, DUSK, NIGHT }

private fun skyNow(night: Boolean): Sky {
    if (night) return Sky.NIGHT
    return when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..7 -> Sky.DAWN
        in 8..16 -> Sky.DAY
        in 17..19 -> Sky.DUSK
        else -> Sky.NIGHT
    }
}

/** True when the phone's "Remove animations" setting is on. */
fun reducedMotion(c: android.content.Context): Boolean = try {
    Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
} catch (_: Exception) {
    false
}

/**
 * The living garden: sky that follows the time of day (night in dark mode), drifting clouds
 * or fireflies, hills, a fence and a garden bed with one plant for every "no thanks" today.
 * What lasts grows from good days (days you stayed in control), not points:
 * pond (3 good days), tree (7), stone path (14), flower bushes (30).
 */
@Composable
fun GardenScene(planted: Int, goodDays: Int, wilting: Boolean, growNew: Boolean, modifier: Modifier = Modifier) {
    val c = LocalContext.current
    val still = remember { reducedMotion(c) }
    val sky = skyNow(P.dark)
    val t by rememberInfiniteTransition(label = "garden").animateFloat(
        0f, 1f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    val time = if (still) 0.3f else t
    val grow = remember { Animatable(if (growNew) 0f else 1f) }
    LaunchedEffect(growNew) {
        if (growNew) {
            kotlinx.coroutines.delay(400)
            grow.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 140f))
        }
    }

    Canvas(modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        val (top, bottom) = when (sky) {
            Sky.DAWN -> Color(0xFFF6C9A8) to Color(0xFFFBE8D2)
            Sky.DAY -> Color(0xFFA9D8EC) to Color(0xFFE9F4EE)
            Sky.DUSK -> Color(0xFFE9A07A) to Color(0xFFF3D3B5)
            Sky.NIGHT -> Color(0xFF141A33) to Color(0xFF2B2E52)
        }
        drawRect(Brush.verticalGradient(listOf(top, bottom)))

        // Sun or moon
        val orb = Offset(w * 0.8f, h * (if (sky == Sky.DAWN || sky == Sky.DUSK) 0.3f else 0.17f))
        if (sky == Sky.NIGHT) {
            for (i in 0 until 22) {
                val sx = (i * 97 % 100) / 100f * w
                val sy = (i * 61 % 100) / 100f * h * 0.5f
                drawCircle(Color(0xFFF4EBDD), 1.6f + (i % 3), Offset(sx, sy), alpha = 0.35f + 0.4f * ((i * 7) % 5) / 5f)
            }
            drawCircle(Color(0xFFF3E6C4), w * 0.075f, orb)
            drawCircle(top, w * 0.068f, orb + Offset(w * 0.035f, -w * 0.02f))
        } else {
            drawCircle(Color(0xFFF7D774).copy(alpha = 0.25f), w * 0.13f, orb)
            drawCircle(Color(0xFFF7D774), w * 0.09f, orb)
            // Drifting clouds
            listOf(0.17f to 0.12f, 0.27f to 0.55f).forEachIndexed { i, (yy, x0) ->
                val x = ((x0 + time * (0.6f + i * 0.3f)) % 1.3f - 0.15f) * w
                val y = h * yy
                drawOval(Color.White.copy(alpha = 0.9f), Offset(x - w * 0.1f, y - h * 0.02f), Size(w * 0.2f, h * 0.05f))
                drawOval(Color.White.copy(alpha = 0.9f), Offset(x - w * 0.03f, y - h * 0.045f), Size(w * 0.12f, h * 0.06f))
            }
        }

        val night = sky == Sky.NIGHT
        val bedY = h * 0.84f
        // Hills
        val back = Path().apply {
            moveTo(0f, bedY - h * 0.2f)
            quadraticTo(w * 0.25f, bedY - h * 0.33f, w * 0.52f, bedY - h * 0.22f)
            quadraticTo(w * 0.78f, bedY - h * 0.12f, w, bedY - h * 0.25f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(back, if (night) Color(0xFF2A4232) else Color(0xFFA6CF8C))
        val front = Path().apply {
            moveTo(0f, bedY - h * 0.09f)
            quadraticTo(w * 0.32f, bedY - h * 0.2f, w * 0.65f, bedY - h * 0.1f)
            quadraticTo(w * 0.85f, bedY - h * 0.05f, w, bedY - h * 0.12f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(front, if (night) Color(0xFF2F4A35) else Color(0xFF7FB069))

        // Tree (7 good days)
        if (goodDays >= 7) {
            val tx = w * 0.12f
            val ty = bedY - h * 0.12f
            drawRoundRect(Color(0xFF7C5230), Offset(tx - w * 0.015f, ty - h * 0.16f), Size(w * 0.03f, h * 0.17f))
            val leaf = if (night) Color(0xFF365A3D) else Color(0xFF4E8A45)
            drawCircle(leaf, w * 0.09f, Offset(tx, ty - h * 0.2f))
            drawCircle(leaf, w * 0.07f, Offset(tx - w * 0.07f, ty - h * 0.15f))
            drawCircle(leaf, w * 0.07f, Offset(tx + w * 0.07f, ty - h * 0.15f))
        }

        // Fence
        val wood = if (night) Color(0xFF6B4C33) else Color(0xFFB07A45)
        val fenceY = bedY - h * 0.15f
        var fx = w * 0.04f
        while (fx < w) {
            drawRoundRect(wood, Offset(fx, fenceY), Size(w * 0.018f, h * 0.075f), androidx.compose.ui.geometry.CornerRadius(3f))
            fx += w * 0.11f
        }
        drawRect(wood, Offset(0f, fenceY + h * 0.015f), Size(w, h * 0.012f))
        drawRect(wood, Offset(0f, fenceY + h * 0.045f), Size(w, h * 0.012f))

        // Pond (3 good days)
        if (goodDays >= 3) {
            drawOval(if (night) Color(0xFF3B5B7A) else Color(0xFF6FB6CF), Offset(w * 0.7f, bedY - h * 0.02f), Size(w * 0.22f, h * 0.05f))
        }
        // Stone path (14 good days)
        if (goodDays >= 14) {
            for (i in 0 until 4) drawOval(
                if (night) Color(0xFF555A6E) else Color(0xFFCFC6B4),
                Offset(w * (0.62f - i * 0.05f), h * (0.9f + i * 0.025f)), Size(w * 0.06f, h * 0.018f),
            )
        }

        // Garden bed
        val bedL = w * 0.1f
        val bedR = w * 0.66f
        val soil = Path().apply {
            moveTo(bedL, bedY)
            quadraticTo((bedL + bedR) / 2, bedY - h * 0.035f, bedR, bedY)
            lineTo(bedR, bedY + h * 0.07f)
            quadraticTo((bedL + bedR) / 2, bedY + h * 0.045f, bedL, bedY + h * 0.07f)
            close()
        }
        drawPath(soil, if (night) Color(0xFF3A2618) else Color(0xFF6B4428))

        val n = planted.coerceIn(0, 10)
        val slots = maxOf(n, 3)
        for (i in 0 until slots) {
            val x = bedL + (bedR - bedL) * (i + 0.5f) / slots
            val y = bedY + h * 0.01f
            if (i >= n) {
                drawOval(Color(0xFF8A5C3A).copy(alpha = 0.6f), Offset(x - w * 0.02f, y - h * 0.008f), Size(w * 0.04f, h * 0.014f))
                continue
            }
            val scale = (if (i == n - 1) grow.value else 1f) * (h / 520f)
            val kind = when {
                i % 4 == 0 -> 2
                i % 2 == 1 -> 1
                else -> 0
            }
            plant(Offset(x, y), scale, kind, wilting, night, if (still) 0f else sin(time * 2 * PI.toFloat() * 20 + i).toFloat())
        }

        // Flower bushes (30 good days)
        if (goodDays >= 30) {
            listOf(0.72f, 0.9f).forEach { bx ->
                drawCircle(if (night) Color(0xFF2F5236) else Color(0xFF5E9B50), w * 0.045f, Offset(w * bx, bedY + h * 0.04f))
                drawCircle(Color(0xFFF2B33D), w * 0.012f, Offset(w * bx - w * 0.015f, bedY + h * 0.03f))
                drawCircle(Color(0xFFE77A9A), w * 0.012f, Offset(w * bx + w * 0.02f, bedY + h * 0.035f))
            }
        }

        // Fireflies at night
        if (night) {
            for (i in 0 until 7) {
                val a = (time * 2 * PI.toFloat() * (3 + i)) + i
                val p = Offset(w * (0.15f + i * 0.12f) + cos(a) * w * 0.02f, bedY - h * (0.12f + (i % 3) * 0.06f) + sin(a) * h * 0.02f)
                drawCircle(Color(0xFFF7E39A).copy(alpha = 0.25f), w * 0.016f, p)
                drawCircle(Color(0xFFF7E39A), w * 0.006f, p)
            }
        }
    }
}

/** One plant: 0 sprout, 1 leafy, 2 flowering. [sway] in -1..1. */
internal fun DrawScope.plant(base: Offset, s: Float, kind: Int, wilting: Boolean, night: Boolean, sway: Float) {
    if (s <= 0.01f) return
    val stem = if (night) Color(0xFF4F8A57) else Color(0xFF3F7A3A)
    val leafA = when {
        wilting -> Color(0xFFB8A46A)
        night -> Color(0xFF5E9B66)
        else -> Color(0xFF6FA35B)
    }
    val leafB = when {
        wilting -> Color(0xFFCDB97C)
        night -> Color(0xFF79B57C)
        else -> Color(0xFF86BE6C)
    }
    val hgt = 34f * s * 2.2f
    rotate(sway * 3f, pivot = base) {
        val p = Path().apply {
            moveTo(base.x, base.y)
            quadraticTo(base.x - 2f * s, base.y - hgt / 2, base.x, base.y - hgt)
        }
        drawPath(p, stem, style = Stroke(width = 4f * s * 2.2f, cap = StrokeCap.Round))
        val lw = 22f * s * 2.2f
        val lh = 10f * s * 2.2f
        rotate(-25f, pivot = Offset(base.x - lw / 2, base.y - hgt * 0.45f)) {
            drawOval(leafA, Offset(base.x - lw, base.y - hgt * 0.45f - lh / 2), Size(lw, lh))
        }
        rotate(25f, pivot = Offset(base.x + lw / 2, base.y - hgt * 0.7f)) {
            drawOval(leafB, Offset(base.x, base.y - hgt * 0.7f - lh / 2), Size(lw, lh))
        }
        if (kind >= 1) rotate(-30f, pivot = Offset(base.x - lw / 2, base.y - hgt * 0.88f)) {
            drawOval(leafA, Offset(base.x - lw * 0.85f, base.y - hgt * 0.88f - lh / 2), Size(lw * 0.85f, lh * 0.85f))
        }
        if (kind >= 2 && !wilting) {
            val top = Offset(base.x, base.y - hgt - 4f * s)
            for (k in 0 until 5) {
                val a = k * 2 * PI / 5
                drawCircle(Color(0xFFF2B33D), 5.5f * s * 2.2f / 2, top + Offset((cos(a) * 6.5f * s * 1.1f).toFloat(), (sin(a) * 6.5f * s * 1.1f).toFloat()))
            }
            drawCircle(Color(0xFFC2410C), 4f * s * 1.1f, top)
        }
    }
}

// ───────────────────────── Signs and packets

/** A wooden sign: warm wood, darker edge underneath, two faint grain lines. */
@Composable
fun WoodSign(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().padding(top = 4.dp).clip(shape).background(P.WoodDark))
        Box(
            Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(shape).background(P.Wood)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp, start = 14.dp, end = 14.dp).fillMaxWidth().height(2.dp)
                .background(P.WoodDark.copy(alpha = 0.35f)))
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp, start = 14.dp, end = 14.dp).fillMaxWidth().height(2.dp)
                .background(P.WoodDark.copy(alpha = 0.35f)))
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), content = content)
        }
    }
}

/** A seed packet showing one daily quest. */
@Composable
private fun SeedPacket(q: Game.Quest, modifier: Modifier = Modifier) {
    val c = LocalContext.current
    val done = Game.questDone(c, q)
    val progress = Game.questProgress(c, q).coerceAtMost(q.target)
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.heightIn(min = 112.dp)) {
        Box(Modifier.matchParentSize().padding(top = 3.dp).clip(shape).background(P.Line))
        Column(Modifier.fillMaxWidth().padding(bottom = 3.dp).clip(shape).background(if (done) P.TintYellow else P.Surface)) {
            // crimped top edge
            Row(Modifier.fillMaxWidth().height(10.dp).background(P.Line.copy(alpha = 0.6f)), horizontalArrangement = Arrangement.SpaceEvenly) {
                repeat(8) { Box(Modifier.width(4.dp).height(10.dp).background(P.Surface.copy(alpha = 0.6f))) }
            }
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Icon(if (done) Icons.Rounded.CheckCircle else q.icon, contentDescription = null,
                    tint = if (done) P.Sun else P.Leaf, modifier = Modifier.height(20.dp).width(20.dp))
                Spacer(Modifier.height(4.dp))
                Text(q.title, color = P.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 17.sp, minLines = 2, maxLines = 2)
                Spacer(Modifier.height(6.dp))
                FatBar(progress.toFloat() / q.target, if (done) P.Gold else P.LeafDeep, track = P.Line, modifier = Modifier.height(8.dp))
                Spacer(Modifier.height(4.dp))
                Text(if (done) "Done" else "$progress/${q.target} · +${q.xp}", color = if (done) P.Sun else P.Muted,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
            }
        }
    }
}

// ───────────────────────── Home

private fun greetingNow(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good\nmorning"
    in 12..17 -> "Good\nafternoon"
    in 18..22 -> "Good\nevening"
    else -> "Time to\nrest"
}

@Composable
internal fun GardenHome(refresh: Int, onChanged: () -> Unit, go: (Screen) -> Unit) {
    val c = LocalContext.current
    val back = remember(refresh) { Prefs.get(c, Prefs.kBack()) }
    val opened = remember(refresh) {
        val since = Prefs.startOfToday()
        Prefs.events(c).count { it.kind == Prefs.OPENED && it.time >= since }
    }
    val wilting = remember(refresh) { Prefs.wilting(c) }
    val streak = remember(refresh) { Prefs.streak(c) }
    val goodDays = remember(refresh) { Streak.goodDays(c) }
    val baseline = remember(refresh) { Streak.baselineMinutes(c) }
    val goal = remember(refresh) { Prefs.dailyGoal(c) }
    val used = remember(refresh) { Allowance.totalGuardedMinutes(c) }
    val quests = remember(refresh) { Game.todaysQuests() }
    val ready = remember(refresh) { (Perms.hasUsage(c) || Perms.hasAccessibility(c)) && Perms.hasOverlay(c) }
    val enabled = remember(refresh) { Prefs.isEnabled(c) }
    val setupLeft = remember(refresh) {
        listOf(Perms.hasUsage(c), Perms.hasOverlay(c), Perms.hasNotifications(c), Perms.ignoresBatteryLimits(c)).count { !it }
    }
    val growNew = remember(refresh) {
        val key = "plant_seen_${Prefs.today()}"
        val seen = Prefs.get(c, key)
        if (back > seen) Prefs.inc(c, key, back - seen)
        back > seen
    }

    Column(Modifier.fillMaxSize().background(P.Bg)) {
        // The garden fills whatever space the sign and packets leave.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            GardenScene(back, goodDays, wilting, growNew, Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SceneChip("$streak ${if (streak == 1) "day" else "days"}", Icons.Rounded.LocalFireDepartment) { go(Screen.INSIGHTS) }
                    SceneChip("$goodDays good ${if (goodDays == 1) "day" else "days"}", Icons.Rounded.Yard) { go(Screen.BADGES) }
                    Spacer(Modifier.weight(1f))
                    SceneChip(if (enabled && ready) "On" else "Off", if (enabled && ready) Icons.Rounded.Shield else Icons.Rounded.GppMaybe) {
                        go(Screen.SETTINGS)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    greetingNow(), color = if (P.dark || skyNow(P.dark) == Sky.NIGHT) Color(0xFFF4EBDD) else P.Ink,
                    fontSize = 34.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka,
                )
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 10.dp)) {
            when {
                setupLeft > 0 && !ready -> {
                    Banner("Finish setup · $setupLeft step${if (setupLeft == 1) "" else "s"} left", "So Present can step in when a feed opens.") {
                        go(Screen.SETTINGS)
                    }
                    Spacer(Modifier.height(10.dp))
                }
                ready && !enabled -> {
                    Banner("Your gate is off", "Tap to turn it on.") {
                        Prefs.setEnabled(c, true)
                        GuardService.start(c)
                        onChanged()
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            // The sign leads with the outcome that matters: time in feeds, against your start.
            WoodSign {
                val headline = when {
                    used == null -> if (back == 0) "Nothing planted yet today" else "$back planted today"
                    baseline != null && baseline > 0 -> {
                        val pct = ((baseline - used) * 100 / baseline).toInt()
                        "Feeds today: $used min · " + if (pct >= 0) "$pct% under your start" else "${-pct}% over your start"
                    }
                    goal > 0 -> "Feeds today: $used of $goal min"
                    else -> "Feeds today: $used min"
                }
                Text(headline, color = Color(0xFFFFF6E4), fontSize = 21.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
                val detail = buildList {
                    add(if (back == 0) "Nothing planted yet" else "$back planted")
                    add("$opened let in")
                    if (baseline == null && used != null) add("your start is measured over your first 3 days")
                }.joinToString(" · ")
                Text(detail, color = Color(0xFFFFF6E4).copy(alpha = 0.92f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                quests.forEach { SeedPacket(it, Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(14.dp))
            ChunkyButton("Take a breath", onClick = { go(Screen.URGE) }, icon = Icons.Rounded.Air)
        }
    }
}

@Composable
private fun SceneChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(P.Surface.copy(alpha = 0.92f)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = P.Sun, modifier = Modifier.height(18.dp).width(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = P.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** A small paper notice above the sign, for setup and an off gate. */
@Composable
private fun Banner(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.TintYellow).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = P.Sun, modifier = Modifier.height(22.dp).width(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
            Text(sub, color = P.Muted, fontSize = 13.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = P.Muted)
    }
}

// ───────────────────────── Setup + gate (lives in Settings now)

@Composable
fun SetupAndGate(refresh: Int, onChanged: () -> Unit, askNotifications: () -> Unit) {
    val c = LocalContext.current
    val usage = remember(refresh) { Perms.hasUsage(c) }
    val overlay = remember(refresh) { Perms.hasOverlay(c) }
    val notif = remember(refresh) { Perms.hasNotifications(c) }
    val battery = remember(refresh) { Perms.ignoresBatteryLimits(c) }
    val instant = remember(refresh) { Perms.hasAccessibility(c) }
    val enabled = remember(refresh) { Prefs.isEnabled(c) }
    val ready = (usage || instant) && overlay
    val guardedCount = remember(refresh) { Prefs.guarded(c).size }
    val strict = remember(refresh) { Prefs.strict(c) }

    WoodSign {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Mindful gate", color = Color(0xFFFFF6E4), fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
                Text(
                    if (!ready) "Finish setup below to turn it on"
                    else if (enabled && strict) "Watching $guardedCount apps · locked by strict mode"
                    else if (enabled) "Watching $guardedCount apps${if (instant) " · instant" else ""}" else "Off",
                    color = Color(0xFFFFF6E4).copy(alpha = 0.92f), fontSize = 14.sp,
                )
            }
            Switch(
                checked = enabled && ready, enabled = ready && !(enabled && strict),
                onCheckedChange = { on ->
                    Prefs.setEnabled(c, on)
                    if (on) GuardService.start(c) else GuardService.stop(c)
                    onChanged()
                },
                colors = SwitchDefaults.colors(checkedTrackColor = P.Gold, checkedThumbColor = P.Ink),
            )
        }
    }
    if (!usage || !overlay || !notif || !battery || (BuildConfig.INSTANT && !instant)) {
        Spacer(Modifier.height(12.dp))
        Card {
            Text("Setup", color = P.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
            Text("Present needs these to step in. Nothing leaves your phone.", color = P.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            SetupRow("Usage access", usage) { c.startActivity(Perms.usageIntent()) }
            SetupRow("Display over other apps", overlay) { c.startActivity(Perms.overlayIntent(c)) }
            SetupRow("Notifications", notif) { askNotifications() }
            SetupRow("Battery: unrestricted", battery) {
                try {
                    c.startActivity(Perms.batteryIntent(c))
                } catch (_: Exception) {
                    c.startActivity(Perms.appInfoIntent(c))
                }
            }
            if (!battery) {
                Text(
                    "Samsung puts background apps to sleep. Also check Settings → Battery → Background usage limits " +
                        "and make sure Present isn't a \"Sleeping app\".",
                    color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
            if (BuildConfig.INSTANT) {
                SetupRow("Instant pause", instant) { c.startActivity(Perms.accessibilityIntent()) }
                if (!instant) {
                    Text(
                        "In Accessibility, switch on \"Present instant pause\". Greyed out? App info → ⋮ → Allow restricted settings.",
                        color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupRow(label: String, granted: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !granted, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (granted) Chip("Done", P.LeafDeep, P.OnPrimary, icon = Icons.Rounded.Check)
        else Chip("Grant", P.Gold, P.Ink, icon = Icons.Rounded.ChevronRight)
    }
}
