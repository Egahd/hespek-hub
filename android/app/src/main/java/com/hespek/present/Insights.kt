package com.hespek.present

import android.app.usage.UsageStatsManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// Validated pair on white cards (light mode): all categorical checks pass.
private val TurnedBack = Color(0xFF22A55B)
private val LetThrough = Color(0xFF8B5CF6)

private data class Day(val label: String, val attempts: Int, val back: Int, val opened: Int)
private data class AppRow(val label: String, val attempts24h: Int, val week: Int, val minutesToday: Long?)

private fun startOfDay(daysAgo: Int): Long = Calendar.getInstance().apply {
    add(Calendar.DAY_OF_YEAR, -daysAgo)
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun buildWeek(events: List<Prefs.Event>): List<Day> {
    val fmt = SimpleDateFormat("EEE", Locale.getDefault())
    return (6 downTo 0).map { ago ->
        val from = startOfDay(ago)
        val to = if (ago == 0) Long.MAX_VALUE else startOfDay(ago - 1)
        val day = events.filter { it.time in from until to }
        Day(
            label = if (ago == 0) "Today" else fmt.format(from),
            attempts = day.count { it.kind == Prefs.ATTEMPT },
            back = day.count { it.kind == Prefs.BACK },
            opened = day.count { it.kind == Prefs.OPENED },
        )
    }
}

private fun buildApps(c: Context, events: List<Prefs.Event>): List<AppRow> {
    val dayAgo = System.currentTimeMillis() - 24L * 3600 * 1000
    val weekAgo = startOfDay(6)
    val usage: Map<String, Long>? = if (Perms.hasUsage(c)) {
        try {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            usm.queryAndAggregateUsageStats(startOfDay(0), System.currentTimeMillis())
                .mapValues { it.value.totalTimeInForeground }
        } catch (_: Exception) {
            null
        }
    } else null
    return Prefs.guarded(c).filter { GateActivity.appLabel(c, it) != "this app" }.map { pkg ->
        AppRow(
            label = GateActivity.appLabel(c, pkg),
            attempts24h = events.count { it.pkg == pkg && it.kind == Prefs.ATTEMPT && it.time >= dayAgo },
            week = events.count { it.pkg == pkg && it.kind == Prefs.ATTEMPT && it.time >= weekAgo },
            minutesToday = usage?.let { (it[pkg] ?: 0L) / 60_000 },
        )
    }.filter { it.week > 0 || (it.minutesToday ?: 0) > 0 }
        .sortedByDescending { it.week }
}

@Composable
fun Insights(onBack: (() -> Unit)? = null, onBadges: (() -> Unit)? = null) {
    val c = LocalContext.current
    val events = remember { Prefs.events(c) }
    val week = remember(events) { buildWeek(events) }
    val apps = remember(events) { buildApps(c, events) }
    var selected by remember { mutableIntStateOf(6) }

    val decided = week.sumOf { it.back + it.opened }
    val backPct = if (decided == 0) null else week.sumOf { it.back } * 100 / decided

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        if (onBack != null) TextButton(onClick = onBack) { Text("← Back", color = P.Leaf) }
        Text("Insights", color = P.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka)
        Spacer(Modifier.height(12.dp))
        LevelCard(0)
        Spacer(Modifier.height(12.dp))
        BadgeStrip(0) { onBadges?.invoke() }
        Spacer(Modifier.height(16.dp))

        // Hero number
        if (backPct == null) {
            Card(color = P.TintSky) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.QueryStats, P.Sky, 56.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Nothing to show yet", color = P.Text, fontSize = 20.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka)
                        Text(
                            "Turn on the Mindful gate and open a guarded app. Your stats fill in from the first pause.",
                            color = P.Muted, fontSize = 14.sp, lineHeight = 19.sp,
                        )
                    }
                }
            }
        } else {
            Card {
                Text("$backPct%", color = P.Leaf, fontSize = 56.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka)
                Text("of pauses this week ended with you choosing not to open the app.", color = P.Muted, fontSize = 14.sp)
            }
        }

        Spacer(Modifier.height(16.dp))
        val reflection = remember(events) { Weekly.lines(Weekly.summary(c)) }
        Card {
            Text("Your week, honestly", color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            reflection.forEach {
                Text("• $it", color = P.Text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
            Text(
                "This also arrives as a notification on Sunday evenings.",
                color = P.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }

        Spacer(Modifier.height(16.dp))
        Card {
            Text("Last 7 days", color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegendItem(TurnedBack, "Turned back")
                LegendItem(LetThrough, "Let through")
            }
            Spacer(Modifier.height(12.dp))
            WeekBars(week, selected, onSelect = { selected = it }, modifier = Modifier.fillMaxWidth().height(170.dp))
            Row(Modifier.fillMaxWidth()) {
                week.forEachIndexed { i, d ->
                    Text(
                        d.label, color = if (i == selected) P.Text else P.Muted, fontSize = 11.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            val d = week[selected]
            Text(
                "${d.label}: ${d.attempts} attempt${if (d.attempts == 1) "" else "s"} · " +
                    "${d.back} turned back · ${d.opened} let through",
                color = P.Text, fontSize = 14.sp,
            )
            Text(
                if (week.all { it.back + it.opened == 0 }) "Bars appear here as you pause, day by day." else "Tap a day to see its numbers.",
                color = P.Muted, fontSize = 12.sp,
            )
        }

        Spacer(Modifier.height(16.dp))
        MonthReport()
        Spacer(Modifier.height(10.dp))
        ChunkyOutline("Share my week", onClick = { c.startActivity(Weekly.shareIntent(c)) }, icon = Icons.Rounded.Share)
        Spacer(Modifier.height(16.dp))
        Section("By app")
        if (apps.isEmpty()) {
            Text("Nothing yet.", color = P.Muted, fontSize = 14.sp)
        } else {
            Card {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Text("App", color = P.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text("24h", color = P.Muted, fontSize = 12.sp, modifier = Modifier.width(48.dp), textAlign = TextAlign.End)
                    Text("7 days", color = P.Muted, fontSize = 12.sp, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
                    Text("Today", color = P.Muted, fontSize = 12.sp, modifier = Modifier.width(64.dp), textAlign = TextAlign.End)
                }
                apps.forEach { a ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(a.label, color = P.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("${a.attempts24h}", color = P.Text, fontSize = 15.sp, modifier = Modifier.width(48.dp), textAlign = TextAlign.End)
                        Text("${a.week}", color = P.Text, fontSize = 15.sp, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
                        Text(
                            a.minutesToday?.let { formatMinutes(it) } ?: "—",
                            color = P.Text, fontSize = 15.sp, modifier = Modifier.width(64.dp), textAlign = TextAlign.End,
                        )
                    }
                }
                Text(
                    "24h / 7 days = attempts to open. Today = time spent in the app.",
                    color = P.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun formatMinutes(m: Long) = if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(6.dp))
        Text(label, color = P.Text, fontSize = 13.sp)
    }
}

/** Stacked bars: turned back (bottom) + let through (top), 2px gap, rounded data-end. */
@Composable
private fun WeekBars(week: List<Day>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val max = (week.maxOfOrNull { it.back + it.opened } ?: 0).coerceAtLeast(1)
    Canvas(
        modifier.pointerInput(week) {
            detectTapGestures { o -> onSelect((o.x / (size.width / week.size)).toInt().coerceIn(0, week.size - 1)) }
        },
    ) {
        val slot = size.width / week.size
        val barW = (slot * 0.5f).coerceAtMost(28.dp.toPx())
        val base = size.height - 1.dp.toPx()
        val gap = 2.dp.toPx()
        val r = 4.dp.toPx()
        drawLine(P.Muted.copy(alpha = 0.35f), Offset(0f, base), Offset(size.width, base), strokeWidth = 1.dp.toPx())

        week.forEachIndexed { i, d ->
            val x = slot * i + (slot - barW) / 2f
            if (i == selected && d.back + d.opened > 0) {
                drawRoundRect(
                    P.SurfaceHi, topLeft = Offset(slot * i + 2.dp.toPx(), 0f),
                    size = Size(slot - 4.dp.toPx(), size.height), cornerRadius = CornerRadius(8.dp.toPx()),
                )
            }
            val hBack = (size.height - 8.dp.toPx()) * d.back / max
            val hOpen = (size.height - 8.dp.toPx()) * d.opened / max
            val backTop = base - hBack
            if (hBack > 0) {
                roundedTop(Rect(x, backTop, x + barW, base), if (hOpen > 0) 0f else r, TurnedBack)
            }
            if (hOpen > 0) {
                val bottom = if (hBack > 0) backTop - gap else base
                roundedTop(Rect(x, bottom - hOpen, x + barW, bottom), r, LetThrough)
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.roundedTop(rect: Rect, radius: Float, color: Color) {
    val rad = radius.coerceAtMost(rect.height)
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                rect,
                topLeft = CornerRadius(rad), topRight = CornerRadius(rad),
                bottomRight = CornerRadius.Zero, bottomLeft = CornerRadius.Zero,
            )
        )
    }
    drawPath(path, color)
}
