package com.hespek.present

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ALLOWANCE_STEPS = listOf(0, 10, 15, 20, 30, 45, 60, 90, 120)

@Composable
fun LimitsScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    var focusOn by remember { mutableStateOf(Prefs.focusOn(c)) }
    var start by remember { mutableIntStateOf(Prefs.focusStart(c)) }
    var end by remember { mutableIntStateOf(Prefs.focusEnd(c)) }
    var weekdays by remember { mutableStateOf(Prefs.focusWeekdaysOnly(c)) }
    val hasUsage = remember { Perms.hasUsage(c) }
    var goal by remember { mutableIntStateOf(Prefs.dailyGoal(c)) }
    var bedOn by remember { mutableStateOf(Prefs.bedtimeOn(c)) }
    var bedStart by remember { mutableIntStateOf(Prefs.bedStart(c)) }
    var bedEnd by remember { mutableIntStateOf(Prefs.bedEnd(c)) }

    val apps = remember {
        Prefs.guarded(c).map { it to GateActivity.appLabel(c, it) }
            .filter { it.second != "this app" }
            .sortedBy { it.second.lowercase() }
    }
    val limits = remember { mutableStateMapOf<String, Int>().apply { apps.forEach { (p, _) -> put(p, Prefs.allowance(c, p)) } } }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Back", color = P.Leaf) }
        Text("Goal & limits", color = P.Text, fontSize = 28.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka)
        Spacer(Modifier.height(16.dp))

        // ── Daily goal
        SectionIcon(Icons.Rounded.Flag, P.Sky, "Daily phone goal")
        Card {
            Text(
                "Total minutes a day in your guarded apps. Home shows your progress; once you're over, every pause gets 5 seconds longer.",
                color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(0, 30, 60, 90, 120).forEach { m ->
                    val on = goal == m
                    Text(
                        if (m == 0) "Off" else "${m}m",
                        color = if (on) P.OnPrimary else P.Text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(if (on) P.Primary else P.SurfaceHi)
                            .clickable { goal = m; Prefs.setDailyGoal(c, m) }
                            .padding(vertical = 12.dp),
                    )
                }
            }
            Science("Goal setting with regular feedback is one of the most reliable behaviour-change techniques (Michie et al., BCT taxonomy).")
        }
        Spacer(Modifier.height(20.dp))

        // ── Bedtime
        SectionIcon(Icons.Rounded.Bedtime, P.Purple, "Bedtime wind-down")
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pause feeds at night", color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Longer breath, a sleepy nudge, and only 5 minutes at a time.", color = P.Muted, fontSize = 12.sp)
                }
                Switch(
                    checked = bedOn,
                    onCheckedChange = { bedOn = it; Prefs.setBedtimeOn(c, it); Bedtime.schedule(c) },
                    colors = SwitchDefaults.colors(checkedTrackColor = P.Purple, checkedThumbColor = P.OnPrimary),
                )
            }
            if (bedOn) {
                Spacer(Modifier.height(8.dp))
                HourStepper("Wind down from", bedStart) { bedStart = it; Prefs.setBedHours(c, bedStart, bedEnd); Bedtime.schedule(c) }
                HourStepper("Until morning", bedEnd) { bedEnd = it; Prefs.setBedHours(c, bedStart, bedEnd) }
            }
            Science("Phone use in bed is linked to later and worse sleep; a screen-free hour before bed is a standard sleep-hygiene recommendation.")
        }
        Spacer(Modifier.height(20.dp))

        // ── Focus hours
        SectionIcon(Icons.Rounded.CenterFocusStrong, P.Sky, "Focus hours")
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Block feeds while I focus", color = P.Text, fontSize = 16.sp)
                    Text(
                        "Guarded apps stay closed. Emergencies: hold a button for 5 s to get 2 minutes.",
                        color = P.Muted, fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = focusOn,
                    onCheckedChange = { focusOn = it; Prefs.setFocusOn(c, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = P.LeafDeep, checkedThumbColor = P.OnPrimary),
                )
            }
            if (focusOn) {
                Spacer(Modifier.height(12.dp))
                HourStepper("From", start) { start = it; Prefs.setFocusHours(c, start, end) }
                HourStepper("Until", end) { end = it; Prefs.setFocusHours(c, start, end) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Weekdays only", color = P.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = weekdays,
                        onCheckedChange = { weekdays = it; Prefs.setFocusWeekdaysOnly(c, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = P.LeafDeep, checkedThumbColor = P.OnPrimary),
                    )
                }
                Text(
                    if (start == end) "Pick different start and end times."
                    else "Active ${"%02d".format(start)}:00 – ${"%02d".format(end)}:00" +
                        (if (start > end) " (overnight)" else "") + (if (weekdays) ", Mon–Fri" else ", every day"),
                    color = P.Sun, fontSize = 13.sp,
                )
            }
        }

        // ── Daily allowance
        Spacer(Modifier.height(20.dp))
        SectionIcon(Icons.Rounded.HourglassBottom, P.Orange, "Per-app allowance")
        Card {
            Text(
                "Tap an app to set how many minutes a day it gets. When it's used up, the pause tells you — " +
                    "and only lets you in 5 minutes at a time.",
                color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            )
            if (!hasUsage) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Needs Usage access (setup step 1) to measure your time.",
                    color = P.Sun, fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (apps.isEmpty()) Text("No guarded apps installed.", color = P.Muted, fontSize = 14.sp)
            apps.forEach { (pkg, label) ->
                val v = limits[pkg] ?: 0
                val used = Allowance.usedMinutes(c, pkg)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            val next = ALLOWANCE_STEPS[(ALLOWANCE_STEPS.indexOf(v).coerceAtLeast(0) + 1) % ALLOWANCE_STEPS.size]
                            limits[pkg] = next
                            Prefs.setAllowance(c, pkg, next)
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(label, color = P.Text, fontSize = 16.sp)
                        if (used != null) Text("$used min today", color = P.Muted, fontSize = 12.sp)
                    }
                    Text(
                        if (v == 0) "No limit" else "$v min/day",
                        color = if (v == 0) P.Muted else P.Leaf, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HourStepper(label: String, hour: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, color = P.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        RoundButton("−") { onChange((hour + 23) % 24) }
        Text(
            "${"%02d".format(hour)}:00", color = P.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 14.dp),
        )
        RoundButton("+") { onChange((hour + 1) % 24) }
    }
}

@Composable
private fun RoundButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).background(P.SurfaceHi, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = P.Leaf, fontSize = 20.sp) }
}
