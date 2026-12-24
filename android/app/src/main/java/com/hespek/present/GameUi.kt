package com.hespek.present

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Lets any screen pop the reward overlay: celebrate(reward, title). */
val LocalCelebrate = compositionLocalOf<(Game.Reward, String) -> Unit> { { _, _ -> } }

@Composable
fun LevelCard(refresh: Int) {
    val c = LocalContext.current
    val level = remember(refresh) { Game.level(c) }
    val xp = remember(refresh) { Game.xp(c) }
    val (frac, left) = remember(refresh) { Game.levelProgress(c) }
    Card(color = P.Surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LevelBadge(level, 60)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Level $level", color = P.Sun, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(Game.title(level), color = P.Text, fontSize = 24.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka)
                Spacer(Modifier.height(6.dp))
                FatBar(frac, P.LeafDeep)
                Text(
                    "${CountUp(xp)} XP · $left to level ${level + 1}",
                    color = P.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
fun DailyQuests(refresh: Int) {
    val c = LocalContext.current
    val quests = remember(refresh) { Game.todaysQuests() }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTitle(Icons.Rounded.SportsScore, P.Orange, "Daily quests", Modifier.weight(1f))
            Chip("${quests.count { Game.questDone(c, it) }}/3", P.Yellow)
        }
        Text("New ones every morning.", color = P.Muted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        quests.forEach { q ->
            val done = Game.questDone(c, q)
            val progress = Game.questProgress(c, q).coerceAtMost(q.target)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (done) P.TintYellow else P.Bg)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(if (done) Icons.Rounded.Check else q.icon, if (done) P.Orange else P.LeafDeep, 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(q.title, color = P.Text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                        Text("$progress/${q.target}", color = P.Muted, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    FatBar(progress.toFloat() / q.target, if (done) P.Orange else P.LeafDeep, track = P.Line)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (done) "Done" else "+${q.xp}",
                    color = if (done) P.Sun else P.Leaf, fontSize = 14.sp, fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

@Composable
fun BadgeStrip(refresh: Int, onSeeAll: () -> Unit) {
    val c = LocalContext.current
    val got = remember(refresh) { Game.BADGES.filter { Game.unlocked(c, it.id) } }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTitle(Icons.Rounded.WorkspacePremium, P.Yellow, "Badges", Modifier.weight(1f))
            TextButton(onClick = onSeeAll) { Text("${got.size}/${Game.BADGES.size} · See all →", color = P.Leaf, fontWeight = FontWeight.ExtraBold) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val show = (got + Game.BADGES.filter { it !in got }).take(5)
            show.forEach { b -> BadgeCoin(b, b in got, 52) }
        }
    }
}

@Composable
private fun BadgeCoin(b: Game.Badge, on: Boolean, size: Int) {
    // Unlocked: a gold medal on a ribbon with the badge's icon. Locked: a quiet grey coin with a lock.
    Box(Modifier.size(size.dp, (size * 1.18f).dp), contentAlignment = Alignment.TopCenter) {
        if (on) {
            androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                val w = this.size.width
                val h = this.size.height
                val tail = { x0: Float, col: androidx.compose.ui.graphics.Color ->
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(x0, h * 0.62f)
                        lineTo(x0 + w * 0.2f, h * 0.62f)
                        lineTo(x0 + w * 0.2f, h)
                        lineTo(x0 + w * 0.1f, h * 0.9f)
                        lineTo(x0, h)
                        close()
                    }
                    drawPath(p, col)
                }
                tail(w * 0.26f, P.Sky)
                tail(w * 0.54f, P.Purple)
            }
        }
        Coin(b, on, size)
    }
}

@Composable
private fun Coin(b: Game.Badge, on: Boolean, size: Int) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(50))
            .background(if (on) P.Yellow.darker(0.85f) else P.Line)
            .padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (on) {
            IconBadge(b.icon, P.Yellow, (size - 6).dp, tint = P.Ink, shape = RoundedCornerShape(50))
        } else {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(50)).background(P.SurfaceHi),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = P.Muted, modifier = Modifier.size((size * 0.4f).dp)) }
        }
    }
}

@Composable
fun BadgesScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Back", color = P.Leaf, fontWeight = FontWeight.Bold) }
        Text("Badges", color = P.Text, fontSize = 30.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka)
        Text("Collect them by choosing real life.", color = P.Muted, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        Game.BADGES.chunked(3).forEachIndexed { row, items ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp).enter(row)) {
                items.forEach { b ->
                    val on = Game.unlocked(c, b.id)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                            .background(if (on) P.Surface else P.SurfaceHi)
                            .border(2.dp, P.Line, RoundedCornerShape(20.dp))
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BadgeCoin(b, on, 60)
                        Spacer(Modifier.height(6.dp))
                        Text(b.title, color = P.Text, fontSize = 13.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                        Text(b.how, color = P.Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
                    }
                }
                repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
