package com.hespek.present

import android.app.usage.UsageStatsManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 30 days of minutes in guarded apps, from Usage Access. */
object Report {
    data class Day(val label: String, val minutes: Long)

    fun load(c: Context): List<Day>? {
        if (!Perms.hasUsage(c)) return null
        val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val guarded = Prefs.guarded(c)
        val fmt = SimpleDateFormat("d MMM", Locale.getDefault())
        return (29 downTo 0).map { ago ->
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, -ago)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val from = cal.timeInMillis
            val to = if (ago == 0) System.currentTimeMillis() else from + 24L * 3600 * 1000
            val minutes = try {
                val stats = usm.queryAndAggregateUsageStats(from, to)
                guarded.sumOf { stats[it]?.totalTimeInForeground ?: 0L } / 60_000
            } catch (_: Exception) {
                0L
            }
            Day(if (ago == 0) "Today" else fmt.format(cal.time), minutes)
        }
    }
}

/** Single-series bar chart of daily feed minutes with the goal as a dashed line. Tap a bar for its value. */
@Composable
fun MonthReport() {
    val c = LocalContext.current
    var days by remember { mutableStateOf<List<Report.Day>?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(29) }
    LaunchedEffect(Unit) {
        days = withContext(Dispatchers.IO) { Report.load(c) }
        loaded = true
    }
    val goal = Prefs.dailyGoal(c)

    Card {
        IconTitle(Icons.Rounded.CalendarMonth, P.Sky, "Last 30 days")
        Spacer(Modifier.height(4.dp))
        Text("Minutes a day in your feed apps", color = P.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        val list = days
        when {
            !loaded -> CircularProgressIndicator(color = P.Leaf, modifier = Modifier.padding(16.dp))
            list == null -> Text("Needs Usage access to build this report.", color = P.Sun, fontSize = 13.sp)
            else -> {
                val max = (list.maxOf { it.minutes }.coerceAtLeast(goal.toLong())).coerceAtLeast(10)
                val barColor = P.LeafDeep
                val lineColor = P.Sun
                val axis = P.Line
                val hi = P.SurfaceHi
                Canvas(
                    Modifier.fillMaxWidth().height(150.dp).pointerInput(list) {
                        detectTapGestures { o -> selected = (o.x / (size.width / list.size)).toInt().coerceIn(0, list.lastIndex) }
                    },
                ) {
                    val slot = size.width / list.size
                    val bw = slot * 0.62f
                    val base = size.height - 1.dp.toPx()
                    drawLine(axis, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
                    list.forEachIndexed { i, d ->
                        val h = (size.height - 6.dp.toPx()) * d.minutes / max
                        val x = slot * i + (slot - bw) / 2
                        if (i == selected) drawRoundRect(hi, Offset(slot * i, 0f), Size(slot, size.height), CornerRadius(4.dp.toPx()))
                        if (h > 0) drawRoundRect(barColor, Offset(x, base - h), Size(bw, h), CornerRadius(3.dp.toPx()))
                    }
                    if (goal > 0) {
                        val y = base - (size.height - 6.dp.toPx()) * goal / max
                        drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(list.first().label, color = P.Muted, fontSize = 11.sp)
                    Text("Today", color = P.Muted, fontSize = 11.sp)
                }
                Spacer(Modifier.height(10.dp))
                val d = list[selected]
                Text("${d.label}: ${d.minutes} min", color = P.Text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                val tracked = list.dropLast(1).filter { it.minutes > 0 }
                val avg = if (tracked.isEmpty()) 0 else tracked.sumOf { it.minutes } / tracked.size
                // The honest test (IDEAS.md): your last 7 days against your first 3 days with Present.
                val baseline = Streak.baselineMinutes(c)
                val lastWeekAvg = list.takeLast(8).dropLast(1).let { w -> if (w.isEmpty()) 0L else w.sumOf { it.minutes } / w.size }
                Column(Modifier.padding(top = 6.dp)) {
                    Text("Average: $avg min/day", color = P.Muted, fontSize = 13.sp)
                    if (goal > 0) {
                        val under = list.dropLast(1).count { it.minutes <= goal }
                        Text("Under your $goal-min goal on $under of 29 days (dashed line)", color = P.Muted, fontSize = 13.sp)
                    }
                    if (baseline != null && baseline > 0) {
                        val change = ((lastWeekAvg - baseline) * 100 / baseline)
                        Text(
                            (if (change <= 0) "Last 7 days: ${-change}% less than when you started"
                            else "Last 7 days: $change% more than when you started") +
                                " ($lastWeekAvg vs $baseline min/day)",
                            color = if (change <= -30) P.Leaf else P.Sun, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        )
                        Text(if (change <= -30) "That's the 30% you aimed for." else "The aim is 30% less.", color = P.Muted, fontSize = 13.sp)
                    } else {
                        Text("Your starting point is measured over your first 3 days.", color = P.Muted, fontSize = 13.sp)
                    }
                    Text("Tap a bar to see that day.", color = P.Muted, fontSize = 12.sp)
                }
            }
        }
    }
}
