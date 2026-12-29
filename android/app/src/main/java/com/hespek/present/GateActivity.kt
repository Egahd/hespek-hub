package com.hespek.present

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The pause that appears in front of a guarded app. */
class GateActivity : ComponentActivity() {

    private lateinit var pkg: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.apply(this)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_NORMAL
        val fresh = savedInstanceState == null

        if (fresh) {
            Prefs.inc(this, Prefs.kGates())
            if (mode != MODE_TIME_UP) Prefs.log(this, pkg, Prefs.ATTEMPT)
        }
        val attempts = Prefs.attempts24h(this, pkg).coerceAtLeast(1)
        val quick = Prefs.style(this) == "quick"
        val overGoal = Allowance.overDailyGoal(this)

        // Quick: short fixed breath. Deep: +3 s per attempt in 24 h (max 30 s). Over the daily goal: +5 s.
        val breathSecs = when (mode) {
            MODE_FOCUS -> 0
            MODE_ALLOWANCE -> 20
            MODE_BEDTIME -> 15
            MODE_TIME_UP -> 8
            else -> (if (quick) Prefs.quickSeconds(this) else (5 + 3 * (attempts - 1)).coerceAtMost(30)) +
                (if (overGoal) 5 else 0)
        }
        val label = appLabel(this, pkg)
        val limit = Prefs.allowance(this, pkg)
        val used = Allowance.usedMinutes(this, pkg)
        val goal = Prefs.dailyGoal(this)
        val notes = listOfNotNull(
            if (limit > 0 && used != null) "$used of $limit min of $label today" else null,
            if (overGoal) "You're past today's $goal-minute phone goal" else null,
        )
        val plan = Prefs.planFor(this, pkg)?.let { planText(this, it) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                record(Game.Act.BACK)
                goHome()
            }
        })

        setContent {
            PresentTheme {
                GateScreen(
                    label = label,
                    attempts = attempts,
                    breathSecs = breathSecs,
                    mode = mode,
                    notes = notes,
                    plan = plan,
                    focusEnd = Prefs.focusEnd(this),
                    bedEnd = Prefs.bedEnd(this),
                    quick = quick,
                    askDuration = Prefs.askDuration(this),
                    strict = Prefs.strict(this),
                    aim = Prefs.aim(this),
                    emergenciesLeft = Prefs.emergenciesLeft(this),
                    onEmergency = {
                        Prefs.useEmergency(this)
                        allow(5)
                    },
                    onLife = ::record,
                    onFinish = ::goHome,
                    onAllow = ::allow,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    /** Counts a healthy choice and awards XP; the screen then celebrates before going home. */
    private fun record(act: Game.Act): Game.Reward {
        Prefs.choseLife(this, pkg)
        return Game.award(this, act, pkg)
    }

    private fun goHome() {
        if (intent.getStringExtra(EXTRA_MODE) == MODE_SHORTS) {
            // Stay in the app, just leave Shorts/Reels.
            finish()
            PresenceAccessibility.backOut()
            return
        }
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    /** minutes == 0 means "until I leave the app". */
    private fun allow(minutes: Int) {
        val shorts = intent.getStringExtra(EXTRA_MODE) == MODE_SHORTS
        // Shorts passes are always timed (default 5 min) so "until I leave" can't become unlimited scrolling.
        val until = when {
            shorts -> System.currentTimeMillis() + (if (minutes <= 0) 5 else minutes) * 60_000L
            minutes <= 0 -> Detector.SESSION
            else -> System.currentTimeMillis() + minutes * 60_000L
        }
        Prefs.setPassUntil(this, if (shorts) "shorts:$pkg" else pkg, until)
        if (shorts) {
            Prefs.inc(this, Prefs.kMinutes(), if (minutes <= 0) 5 else minutes)
            Prefs.log(this, pkg, Prefs.OPENED)
            finish()
            return
        }
        if (minutes > 0) Prefs.inc(this, Prefs.kMinutes(), minutes)
        Prefs.log(this, pkg, Prefs.OPENED)
        PresenceWidget.refresh(this)
        packageManager.getLaunchIntentForPackage(pkg)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_MODE = "mode"
        const val MODE_NORMAL = "normal"
        const val MODE_TIME_UP = "time_up"
        const val MODE_FOCUS = "focus"
        const val MODE_ALLOWANCE = "allowance"
        const val MODE_BEDTIME = "bedtime"
        const val MODE_SHORTS = "shorts"

        fun appLabel(c: Context, pkg: String): String = try {
            val pm = c.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            "this app"
        }
    }
}

private enum class Step { BREATHE, QUICK, ASK, QUEST, AVOID, TIME, TIME_UP, FOCUS, ALLOWANCE, BEDTIME, URGE, EMERGENCY }

@Composable
private fun GateScreen(
    label: String,
    attempts: Int,
    breathSecs: Int,
    mode: String,
    notes: List<String>,
    plan: String?,
    focusEnd: Int,
    bedEnd: Int,
    quick: Boolean,
    askDuration: Boolean,
    strict: Boolean,
    aim: String,
    emergenciesLeft: Int,
    onEmergency: () -> Unit,
    onLife: (Game.Act) -> Game.Reward,
    onFinish: () -> Unit,
    onAllow: (Int) -> Unit,
) {
    var reward by remember { mutableStateOf<Game.Reward?>(null) }
    var rewardTitle by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    fun life(act: Game.Act) {
        if (done) return
        done = true
        val r = onLife(act)
        // An adult saying no doesn't need a party: go straight home, where the seed drops into
        // the garden. Only a real milestone (level-up or a new badge) gets a celebration.
        if (r.leveledUp || r.badges.isNotEmpty()) {
            rewardTitle = act.label
            reward = r
        } else {
            onFinish()
        }
    }
    val held = when (mode) {
        GateActivity.MODE_FOCUS -> Game.Act.FOCUS_HELD
        GateActivity.MODE_BEDTIME -> Game.Act.BEDTIME_HELD
        else -> Game.Act.BACK
    }

    var step by rememberSaveable {
        mutableStateOf(if (mode == GateActivity.MODE_FOCUS) Step.FOCUS else Step.BREATHE)
    }
    var remaining by rememberSaveable { mutableStateOf(breathSecs) }
    var questIdx by rememberSaveable { mutableStateOf(Content.quests.indices.random()) }
    val affirmation = remember { Content.affirmations.random() }

    LaunchedEffect(step) {
        if (step == Step.BREATHE) {
            while (remaining > 0) {
                delay(1000)
                remaining--
            }
            step = when (mode) {
                GateActivity.MODE_ALLOWANCE -> Step.ALLOWANCE
                GateActivity.MODE_BEDTIME -> Step.BEDTIME
                GateActivity.MODE_TIME_UP -> Step.TIME_UP
                else -> if (quick) Step.QUICK else Step.ASK
            }
        }
    }

    val bg = when (mode) {
        GateActivity.MODE_FOCUS -> P.TintSky
        GateActivity.MODE_ALLOWANCE -> P.TintYellow
        GateActivity.MODE_BEDTIME -> P.TintLavender
        else -> P.Bg
    }
    // In strict mode every way in goes through the typed emergency pass instead.
    val goTime: () -> Unit = { step = if (strict) Step.EMERGENCY else Step.TIME }
    val letIn: (Int) -> Unit = { m ->
        if (strict) {
            step = Step.EMERGENCY
        } else {
            onAllow(m)
        }
    }
    val stepAfterContinue: () -> Unit = {
        if (strict) {
            step = Step.EMERGENCY
        } else if (askDuration) {
            step = Step.TIME
        } else {
            onAllow(0)
        }
    }

    Surface(Modifier.fillMaxSize(), color = bg) {
        if (mode == GateActivity.MODE_NORMAL || mode == GateActivity.MODE_SHORTS) {
            // Morning-air wash behind the seed (night garden in dark mode).
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                if (P.dark) listOf(Color(0xFF141A33), Color(0xFF2B2E52)) else listOf(Color(0xFFE9F4EE), Color(0xFFFFF6E4)),
            )))
        }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Present", P.Surface, icon = Icons.Rounded.Spa, iconTint = P.Leaf)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when (mode) {
                    GateActivity.MODE_TIME_UP -> "Your $label time is up"
                    GateActivity.MODE_FOCUS -> "Focus hours · $label is paused"
                    GateActivity.MODE_ALLOWANCE -> "Today's $label allowance is used up"
                    GateActivity.MODE_BEDTIME -> "Wind-down time · $label is paused"
                    GateActivity.MODE_SHORTS -> if (label == "Instagram") "You're heading into Reels" else "You're heading into $label Shorts"
                    else -> "You're opening $label"
                },
                color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            notes.forEach { Text(it, color = P.Sun, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }

            AnimatedContent(
                targetState = step,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "step",
            ) { s ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    when (s) {
                        Step.BREATHE -> {
                            // P2 "seed in your hand": the seed grows while you breathe (one leaf per breath).
                            val elapsed = breathSecs - remaining
                            val breaths = ((breathSecs + 7) / 8).coerceAtLeast(1)
                            SeedGrowing(if (breathSecs <= 0) 1f else elapsed / breathSecs.toFloat(), Modifier.size(240.dp, 260.dp))
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                repeat(breaths) { i ->
                                    val done = elapsed >= (i + 1) * 8 || (i == breaths - 1 && remaining == 0)
                                    Box(Modifier.size(16.dp).clip(RoundedCornerShape(50)).background(if (done) P.LeafDeep else P.Line))
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                if ((elapsed / 4) % 2 == 0) "Breathe in…" else "…and out",
                                color = P.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Each breath grows a leaf. Choose life and it goes into your garden.",
                                color = P.Muted, fontSize = 16.sp, textAlign = TextAlign.Center, lineHeight = 22.sp,
                            )
                        }

                        Step.QUICK -> {
                            // Two choices, and an aim: what you said you'd rather be doing.
                            SeedGrowing(1f, Modifier.size(180.dp, 190.dp))
                            Spacer(Modifier.height(8.dp))
                            if (aim.isNotBlank()) {
                                Text("You said you'd rather", color = P.Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                Text(
                                    aim, color = P.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka,
                                    textAlign = TextAlign.Center, lineHeight = 34.sp,
                                )
                            } else {
                                Text(
                                    "Your seed is ready", color = P.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "${ordinal(attempts)} try at $label in the last 24 hours",
                                color = if (attempts >= 5) P.Sun else P.Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(20.dp))
                            // If you made an if-then plan for this moment, planting it *is* following the plan.
                            ChunkyButton(
                                "Plant it",
                                onClick = { life(if (plan != null) Game.Act.PLAN else held) },
                                icon = Icons.Rounded.Spa,
                            )
                            if (plan != null) {
                                Text(plan, color = P.Muted, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 19.sp,
                                    modifier = Modifier.padding(top = 8.dp))
                            }
                            if (attempts >= 3) {
                                Spacer(Modifier.height(10.dp))
                                ChunkyOutline("Strong urge? Surf it (60 s)", onClick = { step = Step.URGE }, icon = Icons.Rounded.Waves)
                            }
                            TextButton(onClick = stepAfterContinue, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(if (strict) "Emergency…" else "Open $label anyway", color = P.Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Step.ASK -> {
                            Title("What are you here for?")
                            Spacer(Modifier.height(16.dp))
                            PlanCard(plan, onFollow = { life(Game.Act.PLAN) })
                            Spacer(Modifier.height(8.dp))
                            ChoiceTile(Icons.Rounded.TrackChanges, "Something specific", P.Sky) { goTime() }
                            ChoiceTile(Icons.Rounded.SentimentNeutral, "Bored / pure habit", P.Yellow, P.Ink) { step = Step.QUEST }
                            ChoiceTile(Icons.Rounded.VisibilityOff, "Avoiding something", P.Purple) { step = Step.AVOID }
                            ChoiceTile(Icons.Rounded.Waves, "It's a strong urge", P.Primary) { step = Step.URGE }
                        }

                        Step.URGE -> UrgeSurf(
                            onDone = { passed ->
                                if (passed) {
                                    life(Game.Act.SURF)
                                } else {
                                    step = if (quick) Step.QUICK else Step.ASK
                                }
                            },
                        )

                        Step.QUEST -> {
                            Chip("Try this instead", P.Yellow, icon = Icons.Rounded.Casino)
                            Spacer(Modifier.height(14.dp))
                            Title(Content.quests[questIdx])
                            Spacer(Modifier.height(28.dp))
                            ChunkyButton("I'll do it", onClick = { life(Game.Act.QUEST) }, icon = Icons.Rounded.Spa)
                            Spacer(Modifier.height(10.dp))
                            ChunkyOutline("Give me another", icon = Icons.Rounded.Casino, onClick = {
                                questIdx = (questIdx + 1 + (0 until Content.quests.size - 1).random()) % Content.quests.size
                            })
                            TextButton(onClick = goTime) { Text("I still want in", color = P.Muted) }
                        }

                        Step.AVOID -> {
                            Chip("That's honest", P.TintLavender, icon = Icons.Rounded.Favorite, iconTint = P.Purple)
                            Spacer(Modifier.height(14.dp))
                            Content.avoiding.forEach {
                                Text(
                                    it, color = P.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 6.dp),
                                )
                            }
                            Spacer(Modifier.height(28.dp))
                            ChunkyButton("I'll face it", onClick = { life(held) }, color = P.Purple, icon = Icons.Rounded.FitnessCenter)
                            TextButton(onClick = goTime) { Text("Not now, let me in", color = P.Muted) }
                        }

                        Step.TIME -> {
                            Title("How long do you need?")
                            Text("I'll tap you on the shoulder when it's up.", color = P.Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf(2, 5, 10).forEach { m ->
                                    ChunkyButton("$m min", onClick = { onAllow(m) }, color = P.Sky, modifier = Modifier.weight(1f))
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { onAllow(0) }) { Text("Until I close it", color = P.Muted) }
                            ChunkyOutline("Actually, never mind", onClick = { life(held) })
                        }

                        Step.EMERGENCY -> {
                            IconBadge(Icons.Rounded.Lock, P.Orange, 84.dp)
                            Spacer(Modifier.height(16.dp))
                            Title("Strict mode is on")
                            Spacer(Modifier.height(8.dp))
                            if (emergenciesLeft <= 0) {
                                Text(
                                    "No emergency passes left today. That's the deal you made with yourself.",
                                    color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(24.dp))
                                ChunkyButton("OK, I'm out", onClick = { life(held) }, icon = Icons.Rounded.Check)
                            } else {
                                val phrase = "I am choosing this on purpose"
                                var typed by remember { mutableStateOf("") }
                                Text(
                                    "For a real emergency, type the sentence below to get 5 minutes. " +
                                        "$emergenciesLeft left today.",
                                    color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(12.dp))
                                Text("\"$phrase\"", color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(12.dp))
                                androidx.compose.material3.OutlinedTextField(
                                    value = typed, onValueChange = { typed = it }, singleLine = true,
                                    placeholder = { Text("Type it here", color = P.Muted) },
                                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = P.Leaf, unfocusedBorderColor = P.Line,
                                        focusedTextColor = P.Text, unfocusedTextColor = P.Text,
                                    ),
                                )
                                Spacer(Modifier.height(16.dp))
                                ChunkyButton("Back to my life", onClick = { life(held) }, icon = Icons.Rounded.Spa)
                                Spacer(Modifier.height(10.dp))
                                ChunkyOutline(
                                    "Use an emergency pass",
                                    onClick = { if (typed.trim().equals(phrase, ignoreCase = true)) onEmergency() },
                                    icon = Icons.Rounded.LockOpen,
                                )
                            }
                        }

                        Step.TIME_UP -> {
                            IconBadge(Icons.Rounded.Alarm, P.Orange, 84.dp)
                            Spacer(Modifier.height(16.dp))
                            Title("Did you get what you came for?")
                            Spacer(Modifier.height(28.dp))
                            ChunkyButton("Yes, I'm done", onClick = { life(held) })
                            TextButton(onClick = { letIn(2) }) { Text(if (strict) "Emergency…" else "2 more minutes", color = P.Muted) }
                        }

                        Step.FOCUS -> {
                            IconBadge(Icons.Rounded.CenterFocusStrong, P.Sky, 84.dp)
                            Spacer(Modifier.height(16.dp))
                            Title("Focus hours until ${"%02d".format(focusEnd)}:00")
                            Spacer(Modifier.height(8.dp))
                            Text("You set this up for a reason. $label will still be there later.", color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(16.dp))
                            PlanCard(plan, onFollow = { life(Game.Act.PLAN) })
                            Spacer(Modifier.height(16.dp))
                            ChunkyButton("Back to what matters", onClick = { life(held) }, color = P.Sky)
                            Spacer(Modifier.height(16.dp))
                            if (strict) {
                                TextButton(onClick = { step = Step.EMERGENCY }) { Text("Emergency…", color = P.Muted) }
                            } else {
                                HoldToUnlock("Hold 5 s for 2 minutes (emergency)") { onAllow(2) }
                            }
                        }

                        Step.ALLOWANCE -> {
                            IconBadge(Icons.Rounded.HourglassBottom, P.Yellow, 84.dp, tint = P.Ink)
                            Spacer(Modifier.height(16.dp))
                            Title("That's your $label time for today")
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "You chose this limit when you were thinking clearly. Trust that version of you.",
                                color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(28.dp))
                            ChunkyButton("I'm done for today", onClick = { life(held) })
                            TextButton(onClick = { letIn(5) }) { Text(if (strict) "Emergency…" else "5 more minutes", color = P.Muted) }
                        }

                        Step.BEDTIME -> {
                            IconBadge(Icons.Rounded.Bedtime, P.Purple, 84.dp)
                            Spacer(Modifier.height(16.dp))
                            Title("It's wind-down time")
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Feeds are paused until ${"%02d".format(bedEnd)}:00. Screens in bed push sleep later; tomorrow-you will feel the difference.",
                                color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(28.dp))
                            ChunkyButton("Put the phone down", onClick = { life(held) }, color = P.Purple, icon = Icons.Rounded.Bedtime)
                            TextButton(onClick = { letIn(5) }) { Text(if (strict) "Emergency…" else "5 minutes, then sleep", color = P.Muted) }
                        }
                    }
                }
            }
        }
        reward?.let { CelebrationOverlay(it, rewardTitle, onDone = onFinish, autoCloseMs = 2600) }
    }
}

@Composable
private fun PlanCard(plan: String?, onFollow: () -> Unit) {
    if (plan == null) return
    Card(color = P.SurfaceHi) {
        Chip("Your plan", P.Orange, icon = Icons.Rounded.EditNote)
        Spacer(Modifier.height(4.dp))
        Spacer(Modifier.height(4.dp))
        Text(plan, color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp)
        Spacer(Modifier.height(10.dp))
        ChunkyButton("Follow my plan", onClick = onFollow, color = P.Orange, contentColor = P.Ink, height = 48.dp, icon = Icons.Rounded.Check)
    }
}

@Composable
private fun ChoiceTile(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color, textColor: Color = P.OnPrimary, onClick: () -> Unit) {
    ChunkyButton(text, onClick = onClick, color = color, contentColor = textColor, modifier = Modifier.padding(vertical = 5.dp), icon = icon)
}

private fun ordinal(n: Int): String = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

/** P2: a seed in soil that grows with [progress] 0..1 (sprout → leafy → flowering). */
@Composable
private fun SeedGrowing(progress: Float, modifier: Modifier = Modifier) {
    val shown by androidx.compose.animation.core.animateFloatAsState(
        progress.coerceIn(0f, 1f), androidx.compose.animation.core.tween(900), label = "seed",
    )
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val base = androidx.compose.ui.geometry.Offset(w / 2, h * 0.82f)
        drawOval(Color(0x22000000), androidx.compose.ui.geometry.Offset(w * 0.12f, h * 0.84f), androidx.compose.ui.geometry.Size(w * 0.76f, h * 0.1f))
        drawOval(if (P.dark) Color(0xFF3A2618) else Color(0xFF6B4428), androidx.compose.ui.geometry.Offset(w * 0.14f, h * 0.76f), androidx.compose.ui.geometry.Size(w * 0.72f, h * 0.14f))
        drawOval(if (P.dark) Color(0xFF4A3322) else Color(0xFF8A5C3A), androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.775f), androidx.compose.ui.geometry.Size(w * 0.56f, h * 0.08f))
        val kind = when {
            shown < 0.45f -> 0
            shown < 0.85f -> 1
            else -> 2
        }
        plant(base, (0.35f + 0.65f * shown) * (h / 120f), kind, wilting = false, night = P.dark, sway = 0f)
    }
}

/** A button that has to be held down for [seconds]: friction for overriding focus hours. */
@Composable
private fun HoldToUnlock(text: String, seconds: Int = 5, onUnlocked: () -> Unit) {
    var pressing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(pressing) {
        if (pressing) {
            while (progress < 1f) {
                delay(50)
                progress = (progress + 0.05f / seconds).coerceAtMost(1f)
            }
            onUnlocked()
        } else {
            progress = 0f
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(P.Surface)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressing = true
                    tryAwaitRelease()
                    pressing = false
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(progress)
                .background(P.Yellow)
        )
        Text(text, color = P.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Title(text: String) = Text(
    text, color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Fredoka,
    textAlign = TextAlign.Center, lineHeight = 33.sp,
)
