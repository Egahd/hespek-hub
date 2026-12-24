package com.hespek.present

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

// ───────────────────────── Urge surfing

private val surfSteps = listOf(
    0 to "Notice the urge. Where do you feel it — hands, chest, head?",
    10 to "Breathe into that spot. Don't fight it, don't feed it.",
    22 to "Urges are waves. They build… peak… and fall on their own.",
    36 to "Ride it. You're the surfer, not the wave.",
    48 to "Feel it softening? Notice how strong it is right now.",
)

/**
 * A guided 60-second urge-surfing exercise (from mindfulness-based relapse prevention).
 * [onDone] gets true if the urge passed.
 */
@Composable
fun UrgeSurf(onDone: (passed: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val total = 60
    var t by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (t < total) {
            delay(1000)
            t++
        }
    }
    // Wave height follows the urge: rises to a peak around 25 s, then falls.
    val intensity = when {
        t < 25 -> 0.35f + 0.65f * t / 25f
        else -> 1f - 0.8f * ((t - 25f) / 35f).coerceAtMost(1f)
    }
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(
        0f, (2 * PI).toFloat(), infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "p",
    )

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(Icons.Rounded.Waves, P.Sky, 64.dp)
        Spacer(Modifier.height(10.dp))
        Text("Surf the urge", color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka)
        Spacer(Modifier.height(12.dp))
        Canvas(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(24.dp)).background(P.TintSky)) {
            val mid = size.height * 0.62f
            listOf(1f to P.Sky.copy(alpha = 0.35f), 0.7f to P.Sky).forEach { (scale, col) ->
                val amp = size.height * 0.38f * intensity * scale
                val path = Path().apply {
                    moveTo(0f, size.height)
                    var x = 0f
                    while (x <= size.width) {
                        val y = mid - amp * sin(x / size.width * 2 * PI.toFloat() * 1.3f + phase * scale).toFloat().let { (it + 1f) / 2f }
                        lineTo(x, y)
                        x += 6f
                    }
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(path, col)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (t < total) {
            Text("${total - t}s", color = P.Sky, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka)
            Spacer(Modifier.height(6.dp))
            val msg = surfSteps.last { t >= it.first }.second
            Text(msg, color = P.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka, textAlign = TextAlign.Center, lineHeight = 27.sp)
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = { onDone(false) }) { Text("Stop", color = P.Muted) }
        } else {
            Text("Did the urge pass?", color = P.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka)
            Spacer(Modifier.height(16.dp))
            ChunkyButton("Yes, it passed", onClick = { onDone(true) }, color = P.Sky, icon = Icons.Rounded.Surfing)
            Spacer(Modifier.height(10.dp))
            ChunkyOutline("It's still strong", onClick = { onDone(false) })
        }
        Science("Urge surfing comes from mindfulness-based relapse prevention (Bowen & Marlatt): cravings peak and pass within minutes if you don't act on them.")
    }
}

@Composable
fun UrgeSurfScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
        TextButton(onClick = onBack) { Text("← Back", color = P.Leaf, fontWeight = FontWeight.Bold) }
        val celebrate = LocalCelebrate.current
        UrgeSurf(onDone = { passed ->
            if (passed) {
                Prefs.choseLife(c)
                celebrate(Game.award(c, Game.Act.SURF), "Urge surfed!")
            }
            onBack()
        })
    }
}

// ───────────────────────── If-then plans

private val planTemplates = listOf(
    "I'm in bed" to "read two pages of a book",
    "I'm bored" to "text a friend or step outside",
    "I'm waiting in a queue" to "notice three things around me",
    "I just woke up" to "drink water and stretch first",
    "I'm avoiding work" to "do just two minutes of it",
    "I'm eating" to "put the phone face-down and taste the food",
)

fun planText(c: android.content.Context, p: Prefs.Plan): String {
    val app = if (p.pkg == "any") "my phone" else GateActivity.appLabel(c, p.pkg)
    return "If I reach for $app when ${p.situation.lowercase()}, then I'll ${p.action.lowercase()}."
}

@Composable
fun PlansScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    var plans by remember { mutableStateOf(Prefs.plans(c)) }
    val celebrate = LocalCelebrate.current
    var pkg by remember { mutableStateOf("any") }
    var situation by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("") }
    val apps = remember {
        listOf("any" to "Any app") + Prefs.guarded(c).map { it to GateActivity.appLabel(c, it) }
            .filter { it.second != "this app" }.sortedBy { it.second.lowercase() }
    }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = P.Leaf, unfocusedBorderColor = P.Line,
        focusedTextColor = P.Text, unfocusedTextColor = P.Text,
        focusedContainerColor = P.Surface, unfocusedContainerColor = P.Surface,
    )

    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
        TextButton(onClick = onBack) { Text("← Back", color = P.Leaf, fontWeight = FontWeight.Bold) }
        IconTitle(Icons.Rounded.EditNote, P.Orange, "If-then plans")
        Text(
            "Decide now what you'll do instead. When you reach for a feed, Present shows you your plan.",
            color = P.Muted, fontSize = 14.sp, lineHeight = 20.sp,
        )
        Science("Implementation intentions: a meta-analysis of 94 studies (Gollwitzer & Sheeran, 2006) found that spelling out \"if X, then Y\" gives a medium-to-large boost to reaching goals.")
        Spacer(Modifier.height(16.dp))

        plans.forEach { p ->
            Card(color = P.SurfaceHi) {
                Text(planText(c, p), color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                TextButton(onClick = { Prefs.deletePlan(c, p.id); plans = Prefs.plans(c) }) {
                    Text("Delete", color = P.Sun)
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        Section(if (plans.isEmpty()) "Make your first plan" else "Add another")
        Card {
            Text("If I reach for…", color = P.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                apps.forEach { (p, label) ->
                    val on = p == pkg
                    Text(
                        label,
                        color = if (on) P.OnPrimary else P.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) P.Primary else P.SurfaceHi)
                            .clickable { pkg = p }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = situation, onValueChange = { situation = it },
                label = { Text("…when (e.g. I'm in bed)") }, singleLine = true,
                colors = fieldColors, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = action, onValueChange = { action = it },
                label = { Text("…then I'll (e.g. read two pages)") }, singleLine = true,
                colors = fieldColors, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Text("Ideas:", color = P.Muted, fontSize = 13.sp)
            planTemplates.forEach { (s, a) ->
                Text(
                    "• when $s → $a",
                    color = P.Leaf, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().clickable { situation = s; action = a }.padding(vertical = 5.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            ChunkyButton(
                "Save plan",
                enabled = situation.isNotBlank() && action.isNotBlank(),
                onClick = {
                    Prefs.addPlan(c, pkg, situation, action)
                    celebrate(Game.award(c, Game.Act.PLAN_MADE), "Plan made!")
                    plans = Prefs.plans(c)
                    situation = ""
                    action = ""
                },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ───────────────────────── Phone-diet guide

private data class GuideItem(val id: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val how: String, val why: String)

private val guide = listOf(
    GuideItem(
        "gray", Icons.Rounded.Contrast, "Turn on greyscale",
        "Settings → Accessibility → Vision (or Visibility) enhancements → Colour adjustment → Greyscale. " +
            "Names vary a little by phone. Tip: add it to the Accessibility shortcut so you can flip it on and off fast.",
        "Bright colours make feeds more rewarding. In a study by Holte & Ferraro, switching phones to greyscale noticeably cut daily screen time.",
    ),
    GuideItem(
        "home", Icons.Rounded.HideSource, "Move feed apps off your home screen",
        "Long-press each feed app → remove from Home (it stays installed), or put them in a folder on your last page.",
        "Habits are triggered by cues (Wood & Neal). If you don't see the icon, the automatic tap happens less.",
    ),
    GuideItem(
        "bedroom", Icons.Rounded.BatteryChargingFull, "Charge your phone outside the bedroom",
        "Pick a spot in another room tonight. Use a cheap alarm clock if you need one.",
        "Screens in bed delay sleep and cut its quality; removing the phone removes the temptation entirely.",
    ),
)

@Composable
fun GuideScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    val apps = remember {
        Prefs.guarded(c).map { it to GateActivity.appLabel(c, it) }.filter { it.second != "this app" }
            .sortedBy { it.second.lowercase() }
    }
    val ids = guide.map { it.id } + apps.map { "notif_${it.first}" }
    val checks = remember { mutableStateMapOf<String, Boolean>().apply { ids.forEach { put(it, Prefs.checked(c, it)) } } }
    fun toggle(id: String) {
        val v = !(checks[id] ?: false)
        checks[id] = v
        Prefs.setChecked(c, id, v)
        Game.checkBadges(c)
    }
    val done = ids.count { checks[it] == true }

    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
        TextButton(onClick = onBack) { Text("← Back", color = P.Leaf, fontWeight = FontWeight.Bold) }
        IconTitle(Icons.Rounded.Contrast, P.Primary, "Phone diet")
        Text("Make your phone less tempting, once, so you need less willpower every day.", color = P.Muted, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        FatBar(if (ids.isEmpty()) 0f else done.toFloat() / ids.size, P.LeafDeep)
        Text("$done of ${ids.size} done", color = P.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(16.dp))

        guide.forEach { g ->
            GuideCard(g.icon, g.title, g.how, g.why, checks[g.id] == true, onToggle = { toggle(g.id) }) {
                if (g.id == "gray") {
                    TextButton(onClick = { c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                        Text("Open Accessibility settings →", color = P.Leaf, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        SectionIcon(Icons.Rounded.NotificationsOff, P.Purple, "Notification diet")
        Card {
            Text(
                "Turn off notifications for your feed apps. Tap each one, switch notifications off, then come back and tick it.",
                color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            )
            Science("Kushlev, Proulx & Dunn (2016): a week with notifications off made people less inattentive and hyperactive.")
            Spacer(Modifier.height(8.dp))
            apps.forEach { (pkg, label) ->
                val id = "notif_$pkg"
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CheckDot(checks[id] == true) { toggle(id) }
                    Spacer(Modifier.width(10.dp))
                    Text(label, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        try {
                            c.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                            )
                        } catch (_: Exception) {
                        }
                    }) { Text("Open →", color = P.Leaf, fontWeight = FontWeight.Bold) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun GuideCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, how: String, why: String, done: Boolean,
    onToggle: () -> Unit, extra: @Composable () -> Unit,
) {
    Card(color = if (done) P.SurfaceHi else P.Surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CheckDot(done, onToggle)
            Spacer(Modifier.width(10.dp))
            IconBadge(icon, P.Primary, 34.dp)
            Spacer(Modifier.width(10.dp))
            Text(title, color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Text(how, color = P.Text, fontSize = 14.sp, lineHeight = 20.sp)
        extra()
        Science(why)
    }
}

@Composable
fun CheckDot(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(50))
            .background(if (on) P.LeafDeep else P.Surface)
            .border(3.dp, if (on) P.LeafDeep.darker() else P.Line, RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, contentDescription = "Done", tint = P.OnPrimary, modifier = Modifier.size(20.dp)) }
}
