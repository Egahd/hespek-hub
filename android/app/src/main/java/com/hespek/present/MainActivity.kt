package com.hespek.present

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var refresh by mutableIntStateOf(0)

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Weekly.schedule(this)
        val start = if (intent.getStringExtra(EXTRA_SCREEN) == "insights") Screen.INSIGHTS else Screen.HOME
        setContent {
            PresentTheme {
                Surface(Modifier.fillMaxSize(), color = P.Bg) {
                    App(
                        start = start,
                        refresh = refresh,
                        onChanged = { refresh++ },
                        askNotifications = {
                            if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh++
        if (Prefs.isEnabled(this) && Perms.ready(this)) GuardService.start(this)
        PresenceWidget.refresh(this)
    }

    companion object {
        const val EXTRA_SCREEN = "screen"
    }
}

internal enum class Screen { HOME, APPS, GROUND, INSIGHTS, SETTINGS, LIMITS }

@Composable
private fun App(start: Screen, refresh: Int, onChanged: () -> Unit, askNotifications: () -> Unit) {
    var screen by remember { mutableStateOf(start) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
    when (screen) {
        Screen.HOME -> Home(refresh, onChanged, askNotifications, go = { screen = it })
        Screen.APPS -> AppPicker(onDone = { onChanged(); screen = Screen.HOME })
        Screen.GROUND -> Grounding(onDone = { onChanged(); screen = Screen.HOME })
        Screen.INSIGHTS -> Insights(onBack = { screen = Screen.HOME })
        Screen.SETTINGS -> SettingsScreen(onBack = { onChanged(); screen = Screen.HOME })
        Screen.LIMITS -> LimitsScreen(onBack = { onChanged(); screen = Screen.HOME })
    }
}

@Composable
private fun Home(refresh: Int, onChanged: () -> Unit, askNotifications: () -> Unit, go: (Screen) -> Unit) {
    val c = LocalContext.current
    // Re-read everything whenever the activity resumes or something changes.
    val back = remember(refresh) { Prefs.get(c, Prefs.kBack()) }
    val gates = remember(refresh) { Prefs.get(c, Prefs.kGates()) }
    val minutes = remember(refresh) { Prefs.get(c, Prefs.kMinutes()) }
    val total = remember(refresh) { Prefs.get(c, Prefs.K_BACK_TOTAL) }
    val stage = remember(refresh) { Prefs.stage(c) }
    val wilting = remember(refresh) { Prefs.wilting(c) }
    val battery = remember(refresh) { Perms.ignoresBatteryLimits(c) }
    val streak = remember(refresh) { Prefs.streak(c) }
    val usage = remember(refresh) { Perms.hasUsage(c) }
    val overlay = remember(refresh) { Perms.hasOverlay(c) }
    val notif = remember(refresh) { Perms.hasNotifications(c) }
    val instant = remember(refresh) { Perms.hasAccessibility(c) }
    // Lite build has no instant mode, so there's nothing to set up for it.
    val instantDone = instant || !BuildConfig.INSTANT
    val enabled = remember(refresh) { Prefs.isEnabled(c) }
    val guardedCount = remember(refresh) { Prefs.guarded(c).size }
    val ready = (usage || instant) && overlay

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("PRESENT", color = P.Muted, fontSize = 12.sp, letterSpacing = 4.sp, fontWeight = FontWeight.SemiBold)
        Text(greeting(back), color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.Medium, lineHeight = 32.sp)
        Spacer(Modifier.height(8.dp))
        UpdateCard(inSettings = false)

        Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
                .height(260.dp)
                .background(P.Surface, RoundedCornerShape(24.dp)),
        ) {
            PresencePlant(stage, back, wilting, Modifier.fillMaxSize().padding(top = 36.dp, bottom = 8.dp))
            Column(
                Modifier.align(Alignment.TopCenter).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val next = Prefs.nextStageAt(stage)
                Text(
                    Prefs.STAGES[stage] + (next?.let { " · ${it - total} more to ${Prefs.STAGES[stage + 1]}" } ?: " · fully grown"),
                    color = P.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                )
                Text(
                    when {
                        wilting -> "It's thirsty — today you let more through than you turned back."
                        back == 0 -> "It grows each time you choose life over the feed."
                        else -> "$back today · $total all time"
                    },
                    color = if (wilting) P.Sun else P.Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Pauses", "$gates", Modifier.weight(1f))
            Stat("Chose life", "$back", Modifier.weight(1f))
            Stat("Mins allowed", "$minutes", Modifier.weight(1f))
        }
        if (streak > 1) {
            Spacer(Modifier.height(8.dp))
            Text("🔥 $streak-day presence streak", color = P.Sun, fontSize = 14.sp)
        }

        Spacer(Modifier.height(20.dp))
        if (!usage || !overlay || !notif || !instantDone || !battery) {
            Section("Set up (one time)")
            Card {
                Text(
                    "Present needs to see which app is open, and to show the pause screen on top of it. " +
                        "Nothing leaves your phone.",
                    color = P.Muted, fontSize = 14.sp,
                )
                Spacer(Modifier.height(10.dp))
                PermRow("1. Usage access", usage) { c.startActivity(Perms.usageIntent()) }
                PermRow("2. Display over other apps", overlay) { c.startActivity(Perms.overlayIntent(c)) }
                PermRow("3. Notifications (optional)", notif) { askNotifications() }
                PermRow("4. Battery: unrestricted", battery) {
                    try {
                        c.startActivity(Perms.batteryIntent(c))
                    } catch (_: Exception) {
                        c.startActivity(Perms.appInfoIntent(c))
                    }
                }
                if (!battery) {
                    Text(
                        "Samsung and other phones put background apps to sleep, which silently stops the pause. " +
                            "Allow this so Present keeps watching. On Samsung, also check Settings → Battery → " +
                            "Background usage limits and make sure Present isn't in \"Sleeping apps\".",
                        color = P.Muted, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                }
                if (BuildConfig.INSTANT) {
                    PermRow("5. Instant pause (recommended)", instant) { c.startActivity(Perms.accessibilityIntent()) }
                }
                if (!instantDone) {
                    Text(
                        "Catches apps the moment they open, like a bouncer at the door. In Accessibility, " +
                            "find \"Present instant pause\" and switch it on. If it's greyed out, open App info, " +
                            "tap ⋮ → Allow restricted settings, then try again.",
                        color = P.Muted, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                    TextButton(onClick = { c.startActivity(Perms.appInfoIntent(c)) }) {
                        Text("Open App info", color = P.Leaf, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mindful gate", color = P.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (!ready) "Finish setup to turn on"
                        else if (enabled) "Watching $guardedCount apps${if (instant) " · instant" else ""}"
                        else "Off",
                        color = P.Muted, fontSize = 13.sp,
                    )
                }
                Switch(
                    checked = enabled && ready,
                    enabled = ready,
                    onCheckedChange = { on ->
                        Prefs.setEnabled(c, on)
                        if (on) GuardService.start(c) else GuardService.stop(c)
                        onChanged()
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = P.Leaf, checkedThumbColor = P.Bg),
                )
            }
            Row {
                TextButton(onClick = { go(Screen.APPS) }, modifier = Modifier.weight(1f)) { Text("Apps →", color = P.Leaf) }
                TextButton(onClick = { go(Screen.LIMITS) }, modifier = Modifier.weight(1f)) { Text("Focus & limits →", color = P.Leaf) }
            }
            Row {
                TextButton(onClick = { go(Screen.SETTINGS) }, modifier = Modifier.weight(1f)) { Text("Settings →", color = P.Leaf) }
                TextButton(onClick = { go(Screen.INSIGHTS) }, modifier = Modifier.weight(1f)) { Text("Insights →", color = P.Leaf) }
            }
        }

        Spacer(Modifier.height(20.dp))
        Section("Right now")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("🖐️", "Ground me", "5-4-3-2-1 senses", Modifier.weight(1f)) { go(Screen.GROUND) }
            Action("🎲", "Give me a quest", "Something real", Modifier.weight(1f)) {
                QuestHolder.next()
                onChanged()
            }
        }
        val quest = remember(refresh) { QuestHolder.current }
        if (quest != null) {
            Spacer(Modifier.height(10.dp))
            Card { Text(quest, color = P.Text, fontSize = 17.sp, lineHeight = 24.sp) }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "How it works: when you open a feed app, Present steps in. You breathe first — longer each time " +
                "you come back today — then decide on purpose: get in for a set time, or go live a little.",
            color = P.Muted, fontSize = 13.sp, lineHeight = 19.sp,
        )
        Spacer(Modifier.height(24.dp))
    }
}

private object QuestHolder {
    var current: String? = null
    fun next() {
        current = Content.quests.filter { it != current }.random()
    }
}

private fun greeting(back: Int): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val part = when (h) {
        in 5..11 -> "Good morning."
        in 12..17 -> "Good afternoon."
        in 18..22 -> "Good evening."
        else -> "It's late. Rest?"
    }
    return if (back >= 5) "$part\nYou're really here today." else "$part\nBe where your feet are."
}

@Composable
internal fun Section(text: String) = Text(
    text.uppercase(), color = P.Muted, fontSize = 12.sp, letterSpacing = 2.sp,
    modifier = Modifier.padding(bottom = 8.dp),
)

@Composable
internal fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(P.Surface, RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(
        modifier
            .background(P.Surface, RoundedCornerShape(18.dp))
            .padding(vertical = 14.dp, horizontal = 12.dp),
    ) {
        Text(value, color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = P.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun PermRow(label: String, granted: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !granted, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = P.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(if (granted) "✓ Done" else "Grant →", color = if (granted) P.Leaf else P.Sun, fontSize = 14.sp)
    }
}

@Composable
private fun Action(emoji: String, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .background(P.SurfaceHi, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Text(emoji, fontSize = 26.sp)
        Spacer(Modifier.height(6.dp))
        Text(title, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(sub, color = P.Muted, fontSize = 12.sp)
    }
}

// ───────────────────────── App picker

private data class AppEntry(val pkg: String, val label: String)

@Composable
private fun AppPicker(onDone: () -> Unit) {
    val c = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var selected by remember { mutableStateOf(Prefs.guarded(c)) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { loadApps(c) }
            .sortedWith(compareByDescending<AppEntry> { it.pkg in selected }.thenBy { it.label.lowercase() })
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(20.dp)) {
        Text("Which apps pull you in?", color = P.Text, fontSize = 24.sp, fontWeight = FontWeight.Medium)
        Text("Present pauses you before these open.", color = P.Muted, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        val list = apps
        if (list == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = P.Leaf)
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(list, key = { it.pkg }) { app ->
                    val on = app.pkg in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { selected = if (on) selected - app.pkg else selected + app.pkg }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = on,
                            onCheckedChange = { selected = if (on) selected - app.pkg else selected + app.pkg },
                            colors = CheckboxDefaults.colors(checkedColor = P.Leaf, checkmarkColor = P.Bg),
                        )
                        Text(app.label, color = P.Text, fontSize = 16.sp)
                    }
                }
            }
        }
        Button(
            onClick = { Prefs.setGuarded(c, selected); onDone() },
            colors = ButtonDefaults.buttonColors(containerColor = P.Leaf, contentColor = P.Bg),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) { Text("Save (${selected.size})", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
    }
}

private fun loadApps(c: Context): List<AppEntry> {
    val pm = c.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    @Suppress("DEPRECATION")
    return pm.queryIntentActivities(intent, 0)
        .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { it.pkg != c.packageName }
        .distinctBy { it.pkg }
}

// ───────────────────────── 5-4-3-2-1 grounding

private data class Sense(val count: Int, val verb: String, val hint: String)

private val senses = listOf(
    Sense(5, "you can SEE", "Look slowly around. Name them in your head."),
    Sense(4, "you can FEEL", "Clothes on skin, the chair, the air, your feet."),
    Sense(3, "you can HEAR", "Near and far. Even the quiet ones."),
    Sense(2, "you can SMELL", "Lean in close to something if you need to."),
    Sense(1, "you can TASTE", "Or one thing you're grateful for."),
)

@Composable
private fun Grounding(onDone: () -> Unit) {
    val c = LocalContext.current
    var idx by remember { mutableIntStateOf(0) }
    var taps by remember { mutableIntStateOf(0) }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (idx >= senses.size) {
            Text("🌿", fontSize = 56.sp)
            Spacer(Modifier.height(12.dp))
            Text("You're here.", color = P.Text, fontSize = 30.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text("Notice how your body feels now compared to a minute ago.",
                color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = { Prefs.choseLife(c); onDone() },
                colors = ButtonDefaults.buttonColors(containerColor = P.Leaf, contentColor = P.Bg),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Grow a leaf & finish", fontSize = 17.sp) }
        } else {
        val s = senses[idx]
        Text("${idx + 1} / ${senses.size}", color = P.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        Text("${s.count}", color = P.Sun, fontSize = 88.sp, fontWeight = FontWeight.Bold)
        Text("things ${s.verb}", color = P.Text, fontSize = 24.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(s.hint, color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(36.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(s.count) { i ->
                Box(
                    Modifier
                        .size(44.dp)
                        .then(
                            if (i < taps) Modifier.background(P.Leaf, CircleShape)
                            else Modifier.border(2.dp, P.Leaf.copy(alpha = 0.5f), CircleShape)
                        )
                )
            }
        }
        Spacer(Modifier.height(36.dp))
        Button(
            onClick = {
                taps++
                if (taps >= s.count) { idx++; taps = 0 }
            },
            colors = ButtonDefaults.buttonColors(containerColor = P.SurfaceHi, contentColor = P.Text),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.width(220.dp).height(64.dp),
        ) { Text("Found one", fontSize = 18.sp) }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onDone) { Text("Exit", color = P.Muted) }
        }
    }
}
