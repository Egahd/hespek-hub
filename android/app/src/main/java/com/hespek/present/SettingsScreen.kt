package com.hespek.present

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    var style by remember { mutableStateOf(Prefs.style(c)) }
    var secs by remember { mutableFloatStateOf(Prefs.quickSeconds(c).toFloat()) }
    var ask by remember { mutableStateOf(Prefs.askDuration(c)) }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Back", color = P.Leaf) }
        Text("Pause style", color = P.Text, fontSize = 26.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(16.dp))

        StyleOption(
            title = "Quick pause",
            body = "A short breath, then the count of how many times you've tried to open the app in the last 24 hours. " +
                "Choose \"I don't want to open it\" or continue.",
            selected = style == "quick",
        ) { style = "quick"; Prefs.setStyle(c, "quick") }
        Spacer(Modifier.height(10.dp))
        StyleOption(
            title = "Deep pause",
            body = "The breath gets 3 seconds longer every attempt. Then: why are you here? " +
                "Bored gets a real-world quest, avoiding gets a nudge, purposeful gets a timer.",
            selected = style == "deep",
        ) { style = "deep"; Prefs.setStyle(c, "deep") }

        if (style == "quick") {
            Spacer(Modifier.height(20.dp))
            Card {
                Text("Breath length: ${secs.toInt()} s", color = P.Text, fontSize = 16.sp)
                Slider(
                    value = secs,
                    onValueChange = { secs = it },
                    onValueChangeFinished = { Prefs.setQuickSeconds(c, secs.toInt()) },
                    valueRange = 1f..15f,
                    steps = 13,
                    colors = SliderDefaults.colors(thumbColor = P.Leaf, activeTrackColor = P.Leaf),
                )
                Text("Even one second is enough to break the autopilot.", color = P.Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(12.dp))
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ask how long when I continue", color = P.Text, fontSize = 16.sp)
                        Text(
                            if (ask) "Pick 2 / 5 / 10 min; you'll be paused again when it's up."
                            else "Continue lets you in until you leave the app.",
                            color = P.Muted, fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = ask,
                        onCheckedChange = { ask = it; Prefs.setAskDuration(c, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = P.Leaf, checkedThumbColor = P.Bg),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StyleOption(title: String, body: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (selected) P.SurfaceHi else P.Surface, shape)
            .border(2.dp, if (selected) P.Leaf else P.Surface, shape)
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Text((if (selected) "● " else "○ ") + title, color = P.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(body, color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
