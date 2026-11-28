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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The mindful pause that appears in front of a guarded app. */
class GateActivity : ComponentActivity() {

    private lateinit var pkg: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }
        val timeUp = intent.getBooleanExtra(EXTRA_TIME_UP, false)
        val fresh = savedInstanceState == null

        if (fresh) {
            Prefs.inc(this, Prefs.kGates())
            if (!timeUp) Prefs.log(this, pkg, Prefs.ATTEMPT)
        }
        val attempts = Prefs.attempts24h(this, pkg).coerceAtLeast(1)
        val quick = Prefs.style(this) == "quick"

        // Quick: a short fixed breath. Deep: friction escalates +3s per attempt in 24h (max 30s).
        val breathSecs = when {
            timeUp -> 8
            quick -> Prefs.quickSeconds(this)
            else -> (5 + 3 * (attempts - 1)).coerceAtMost(30)
        }
        val askDuration = Prefs.askDuration(this)
        val label = appLabel(this, pkg)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = chooseLife()
        })

        setContent {
            PresentTheme {
                Surface(Modifier.fillMaxSize(), color = P.Bg) {
                    GateScreen(
                        label = label,
                        attempts = attempts,
                        breathSecs = breathSecs,
                        timeUp = timeUp,
                        quick = quick,
                        askDuration = askDuration,
                        onLife = ::chooseLife,
                        onAllow = ::allow,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    private fun chooseLife() {
        Prefs.choseLife(this, pkg)
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    /** minutes == 0 means "until I leave the app". */
    private fun allow(minutes: Int) {
        val until = if (minutes <= 0) Detector.SESSION else System.currentTimeMillis() + minutes * 60_000L
        Prefs.setPassUntil(this, pkg, until)
        if (minutes > 0) Prefs.inc(this, Prefs.kMinutes(), minutes)
        Prefs.log(this, pkg, Prefs.OPENED)
        packageManager.getLaunchIntentForPackage(pkg)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_TIME_UP = "time_up"

        fun appLabel(c: Context, pkg: String): String = try {
            val pm = c.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            "this app"
        }
    }
}

private enum class Step { BREATHE, QUICK, ASK, QUEST, AVOID, TIME, TIME_UP }

@Composable
private fun GateScreen(
    label: String,
    attempts: Int,
    breathSecs: Int,
    timeUp: Boolean,
    quick: Boolean,
    askDuration: Boolean,
    onLife: () -> Unit,
    onAllow: (Int) -> Unit,
) {
    var step by rememberSaveable { mutableStateOf(Step.BREATHE) }
    var remaining by rememberSaveable { mutableStateOf(breathSecs) }
    var questIdx by rememberSaveable { mutableStateOf(Content.quests.indices.random()) }
    val affirmation = remember { Content.affirmations.random() }

    LaunchedEffect(step) {
        if (step == Step.BREATHE) {
            while (remaining > 0) {
                delay(1000)
                remaining--
            }
            step = when {
                timeUp -> Step.TIME_UP
                quick -> Step.QUICK
                else -> Step.ASK
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "PRESENT",
            color = P.Muted, fontSize = 12.sp, letterSpacing = 4.sp, fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (timeUp) "Your $label time is up" else "You're opening $label",
            color = P.Text, fontSize = 15.sp, textAlign = TextAlign.Center,
        )
        if (!timeUp && step != Step.QUICK) {
            Text(
                "Attempt #$attempts in the last 24 hours",
                color = if (attempts >= 5) P.Sun else P.Muted, fontSize = 13.sp,
            )
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "step",
        ) { s ->
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when (s) {
                    Step.BREATHE -> {
                        val elapsed = breathSecs - remaining
                        BreathingOrb(240.dp) {
                            Text("$remaining", color = P.Bg, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(28.dp))
                        Text(
                            if ((elapsed / 4) % 2 == 0) "Breathe in…" else "…and out",
                            color = P.Text, fontSize = 24.sp, fontWeight = FontWeight.Light,
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(affirmation, color = P.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
                    }

                    Step.QUICK -> {
                        Text(
                            "$attempts", color = if (attempts >= 5) P.Sun else P.Leaf,
                            fontSize = 96.sp, fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "${if (attempts == 1) "attempt" else "attempts"} to open $label\nin the last 24 hours",
                            color = P.Text, fontSize = 20.sp, textAlign = TextAlign.Center, lineHeight = 28.sp,
                        )
                        Spacer(Modifier.height(40.dp))
                        Primary("I don't want to open $label", onLife)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { if (askDuration) step = Step.TIME else onAllow(0) }) {
                            Text("Continue to $label", color = P.Muted, fontSize = 15.sp)
                        }
                    }

                    Step.ASK -> {
                        Title("What are you here for?")
                        Spacer(Modifier.height(24.dp))
                        Choice("Something specific") { step = Step.TIME }
                        Choice("Bored / pure habit") { step = Step.QUEST }
                        Choice("Avoiding something") { step = Step.AVOID }
                        Choice("Honestly? I don't know") { step = Step.QUEST }
                    }

                    Step.QUEST -> {
                        Text("TRY THIS INSTEAD", color = P.Sun, fontSize = 12.sp, letterSpacing = 3.sp)
                        Spacer(Modifier.height(14.dp))
                        Title(Content.quests[questIdx])
                        Spacer(Modifier.height(32.dp))
                        Primary("I'll do it 🌱", onLife)
                        TextButton(onClick = {
                            questIdx = (questIdx + 1 + (0 until Content.quests.size - 1).random()) % Content.quests.size
                        }) { Text("Give me another", color = P.Leaf) }
                        TextButton(onClick = { step = Step.TIME }) {
                            Text("I still want in", color = P.Muted)
                        }
                    }

                    Step.AVOID -> {
                        Text("THAT'S HONEST", color = P.Sun, fontSize = 12.sp, letterSpacing = 3.sp)
                        Spacer(Modifier.height(14.dp))
                        Content.avoiding.forEach {
                            Text(
                                it, color = P.Text, fontSize = 19.sp, textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 6.dp),
                            )
                        }
                        Spacer(Modifier.height(32.dp))
                        Primary("I'll face it 💪", onLife)
                        TextButton(onClick = { step = Step.TIME }) {
                            Text("Not now — let me in", color = P.Muted)
                        }
                    }

                    Step.TIME -> {
                        Title("How long do you need?")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "I'll tap you on the shoulder when it's up.",
                            color = P.Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(24.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            listOf(2, 5, 10).forEach { m ->
                                OutlinedButton(
                                    onClick = { onAllow(m) },
                                    shape = RoundedCornerShape(16.dp),
                                ) { Text("$m min", color = P.Text, fontSize = 16.sp) }
                            }
                        }
                        TextButton(onClick = { onAllow(0) }) {
                            Text("Until I close it", color = P.Muted)
                        }
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = onLife) { Text("Actually, never mind", color = P.Leaf) }
                    }

                    Step.TIME_UP -> {
                        Title("Did you get what you came for?")
                        Spacer(Modifier.height(32.dp))
                        Primary("Yes — I'm done", onLife)
                        TextButton(onClick = { onAllow(2) }) {
                            Text("2 more minutes", color = P.Muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(
    text, color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.Medium,
    textAlign = TextAlign.Center, lineHeight = 34.sp,
)

@Composable
private fun Choice(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).height(56.dp),
    ) { Text(text, color = P.Text, fontSize = 17.sp) }
}

@Composable
private fun Primary(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = P.Leaf, contentColor = P.Bg),
        modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
    ) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
}
