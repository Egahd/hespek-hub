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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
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
        AppTheme.apply(this)
        Weekly.schedule(this)
        Bedtime.schedule(this)
        Watchdog.schedule(this)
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
        AppTheme.apply(this)
        refresh++
        if (Prefs.isEnabled(this) && Perms.ready(this)) GuardService.start(this)
        PresenceWidget.refresh(this)
    }

    companion object {
        const val EXTRA_SCREEN = "screen"
    }
}

/** The four tabs, plus sub-screens that open on top of a tab. */
internal enum class Screen(val tab: Screen? = null) {
    HOME, INSIGHTS, TOOLS, SETTINGS,
    APPS(SETTINGS), LIMITS(SETTINGS), GROUND(TOOLS), URGE(TOOLS), PLANS(TOOLS), GUIDE(TOOLS), BADGES(INSIGHTS);

    val isTab get() = tab == null
    val parent get() = tab ?: HOME
}

@Composable
private fun App(start: Screen, refresh: Int, onChanged: () -> Unit, askNotifications: () -> Unit) {
    var screen by remember { mutableStateOf(start) }
    val go: (Screen) -> Unit = { screen = it; onChanged() }
    BackHandler(enabled = screen != Screen.HOME) { go(if (screen.isTab) Screen.HOME else screen.parent) }
    val back = { go(screen.parent) }
    var reward by remember { mutableStateOf<Game.Reward?>(null) }
    var rewardTitle by remember { mutableStateOf("") }
    val celebrate: (Game.Reward, String) -> Unit = { r, t -> rewardTitle = t; reward = r }

    CompositionLocalProvider(LocalCelebrate provides celebrate) {
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (screen) {
                Screen.HOME -> GardenHome(refresh, onChanged, go)
                Screen.INSIGHTS -> Insights(onBadges = { go(Screen.BADGES) })
                Screen.TOOLS -> ToolsTab(go)
                Screen.SETTINGS -> SettingsScreen(go = go, refresh = refresh, onChanged = onChanged, askNotifications = askNotifications)
                Screen.APPS -> AppPicker(onDone = back)
                Screen.LIMITS -> LimitsScreen(onBack = back)
                Screen.GROUND -> Grounding(onDone = back)
                Screen.URGE -> UrgeSurfScreen(onBack = back)
                Screen.PLANS -> PlansScreen(onBack = back)
                Screen.GUIDE -> GuideScreen(onBack = back)
                Screen.BADGES -> BadgesScreen(onBack = back)
            }
        }
        if (screen.isTab) BottomBar(screen, go)
    }
    reward?.let { CelebrationOverlay(it, rewardTitle, onDone = { reward = null; onChanged() }) }
    }
    }
}

@Composable
private fun BottomBar(current: Screen, go: (Screen) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(P.Surface)
            .drawBehind { drawRect(P.Line, size = androidx.compose.ui.geometry.Size(size.width, 3.dp.toPx())) }
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        listOf(
            Triple(Screen.HOME, Icons.Rounded.Yard, "Garden"),
            Triple(Screen.INSIGHTS, Icons.Rounded.BarChart, "Insights"),
            Triple(Screen.TOOLS, Icons.Rounded.Handyman, "Tools"),
            Triple(Screen.SETTINGS, Icons.Rounded.Settings, "Settings"),
        ).forEach { (s, icon, label) ->
            val on = s == current
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { go(s) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Selected tab: icon sits in a sun-gold pill.
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(if (on) P.Gold else Color.Transparent)
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                ) { Icon(icon, contentDescription = label, tint = if (on) P.Ink else P.Muted, modifier = Modifier.size(24.dp)) }
                Spacer(Modifier.height(3.dp))
                Text(label, color = if (on) P.Text else P.Muted, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

internal object QuestHolder {
    var current: String? = null
    fun next() {
        current = Content.quests.filter { it != current }.random()
    }
}

// ───────────────────────── Tools tab

@Composable
private fun ToolsTab(go: (Screen) -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text("Tools", color = P.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka)
        Text("Science-backed ways to need your phone less.", color = P.Muted, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(Icons.Rounded.Waves, "Urge surfing", "Ride out a craving", P.Sky, Modifier.weight(1f)) { go(Screen.URGE) }
            Tile(Icons.Rounded.EditNote, "If-then plans", "Decide in advance", P.Orange, Modifier.weight(1f), textColor = P.Ink) { go(Screen.PLANS) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(Icons.Rounded.Contrast, "Phone diet", "Greyscale & notifications", P.Primary, Modifier.weight(1f)) { go(Screen.GUIDE) }
            Tile(Icons.Rounded.SelfImprovement, "Grounding", "5-4-3-2-1 senses", P.Purple, Modifier.weight(1f)) { go(Screen.GROUND) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(Icons.Rounded.Flag, "Goal & bedtime", "Focus, limits, wind-down", P.Yellow, Modifier.weight(1f), textColor = P.Ink) { go(Screen.LIMITS) }
            Tile(Icons.Rounded.Apps, "Guarded apps", "Choose what to pause", P.SurfaceHi, Modifier.weight(1f), textColor = P.Text) { go(Screen.APPS) }
        }
        Spacer(Modifier.height(10.dp))
        val c = LocalContext.current
        val celebrate = LocalCelebrate.current
        var quest by remember { mutableStateOf(QuestHolder.current) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(Icons.Rounded.Casino, "Real-world quest", "Something to do instead", P.Gold, Modifier.weight(1f)) {
                QuestHolder.next(); quest = QuestHolder.current
            }
            Tile(Icons.Rounded.WorkspacePremium, "Badges", "Your collection", P.Purple, Modifier.weight(1f)) { go(Screen.BADGES) }
        }
        quest?.let { q ->
            Spacer(Modifier.height(10.dp))
            Card(color = P.TintYellow) {
                Text("Your quest", color = P.Sun, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(q, color = P.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 25.sp)
                Spacer(Modifier.height(10.dp))
                ChunkyButton("I did it", icon = Icons.Rounded.Check, height = 48.dp, onClick = {
                    QuestHolder.current = null
                    quest = null
                    celebrate(Game.award(c, Game.Act.QUEST), "Quest done!")
                })
            }
        }
        Spacer(Modifier.height(20.dp))
        Card(color = P.SurfaceHi) {
            IconTitle(Icons.Rounded.Science, P.Purple, "What the research says")
            Spacer(Modifier.height(6.dp))
            listOf(
                "A short pause before opening an app breaks autopilot: in a 2023 study (Grüning et al., PNAS), a one-second delay app cut opening attempts substantially.",
                "If-then plans are among the best-supported habit techniques (Gollwitzer & Sheeran meta-analysis).",
                "Removing cues (icons, notifications, colour) works better than willpower.",
                "Urges peak and pass. Riding them out weakens the habit loop.",
            ).forEach { Text("• $it", color = P.Text, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 3.dp)) }
        }
        Spacer(Modifier.height(24.dp))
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
        Text("Which apps pull you in?", color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka)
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
                    val toggle = { selected = if (on) selected - app.pkg else selected + app.pkg }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (on) P.SurfaceHi else P.Surface)
                            .clickable { toggle() }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CheckDot(on) { toggle() }
                        Spacer(Modifier.width(12.dp))
                        Text(app.label, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        ChunkyButton("Save (${selected.size})", onClick = { Prefs.setGuarded(c, selected); onDone() })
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

private data class Sense(val count: Int, val verb: String, val hint: String, val color: Color)

private val senses = listOf(
    Sense(5, "you can SEE", "Look slowly around. Name them in your head.", P.Sky),
    Sense(4, "you can FEEL", "Clothes on skin, the chair, the air, your feet.", P.Purple),
    Sense(3, "you can HEAR", "Near and far. Even the quiet ones.", P.Primary),
    Sense(2, "you can SMELL", "Lean in close to something if you need to.", P.Orange),
    Sense(1, "you can TASTE", "Or one thing you're grateful for.", P.Yellow),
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
            IconBadge(Icons.Rounded.Spa, P.LeafDeep, 96.dp)
            Spacer(Modifier.height(12.dp))
            Text("You're here.", color = P.Text, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka)
            Spacer(Modifier.height(8.dp))
            Text("Notice how your body feels now compared to a minute ago.", color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            val celebrate = LocalCelebrate.current
            ChunkyButton("Grow a leaf & finish", icon = Icons.Rounded.Spa, onClick = {
                Prefs.choseLife(c)
                celebrate(Game.award(c, Game.Act.GROUND), "Grounded!")
                onDone()
            })
        } else {
            val s = senses[idx]
            Chip("${idx + 1} / ${senses.size}", P.SurfaceHi)
            Spacer(Modifier.height(16.dp))
            Text("${s.count}", color = if (P.dark) s.color else s.color.darker(0.85f), fontSize = 110.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka)
            Text("things ${s.verb}", color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(s.hint, color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(s.count) { i ->
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (i < taps) s.color else P.Surface)
                            .border(3.dp, if (i < taps) s.color.darker() else P.Line, CircleShape)
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
            ChunkyButton(
                "Found one",
                icon = Icons.Rounded.Visibility,
                onClick = {
                    taps++
                    if (taps >= s.count) { idx++; taps = 0 }
                },
                color = s.color,
                contentColor = if (s.color == P.Yellow || s.color == P.Orange) P.Ink else P.OnPrimary,
            )
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onDone) { Text("Exit", color = P.Muted) }
        }
    }
}
