package com.hespek.present

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Arrangement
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
internal fun SettingsScreen(go: (Screen) -> Unit) {
    val c = LocalContext.current
    var style by remember { mutableStateOf(Prefs.style(c)) }
    var secs by remember { mutableFloatStateOf(Prefs.quickSeconds(c).toFloat()) }
    var ask by remember { mutableStateOf(Prefs.askDuration(c)) }
    var message by remember { mutableStateOf<String?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        message = try {
            c.contentResolver.openOutputStream(uri)?.use { it.write(Prefs.exportJson(c).toByteArray()) }
            "Backed up ✓"
        } catch (e: Exception) {
            "Backup failed: ${e.message}"
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        message = try {
            val text = c.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                ?: error("Couldn't read the file")
            Prefs.importJson(c, text)
            style = Prefs.style(c)
            secs = Prefs.quickSeconds(c).toFloat()
            ask = Prefs.askDuration(c)
            PresenceWidget.refresh(c)
            "Restored ✓ — your plant and stats are back."
        } catch (e: Exception) {
            "Restore failed: ${e.message}"
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("Settings", color = P.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("📱", "Guarded apps", "What gets paused", P.Sky, Modifier.weight(1f)) { go(Screen.APPS) }
            Tile("🎯", "Limits", "Goal, focus, bedtime", P.Yellow, Modifier.weight(1f), textColor = P.Text) { go(Screen.LIMITS) }
        }
        Spacer(Modifier.height(20.dp))
        Section("Pause style")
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
                    colors = SliderDefaults.colors(thumbColor = P.Leaf, activeTrackColor = P.LeafDeep, inactiveTrackColor = P.SurfaceHi),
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
                        colors = SwitchDefaults.colors(checkedTrackColor = P.LeafDeep, checkedThumbColor = P.OnPrimary),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Section("Updates")
        UpdateCard(inSettings = true)
        Spacer(Modifier.height(24.dp))
        Section("Backup & restore")
        Card {
            Text(
                "Save your plant, stats and settings to a file (e.g. in Drive) so a new phone or reinstall " +
                    "doesn't start from zero.",
                color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row {
                TextButton(onClick = {
                    val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                    exporter.launch("present-backup-$day.json")
                }) { Text("Back up now", color = P.Leaf) }
                TextButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                    Text("Restore…", color = P.Leaf)
                }
            }
            if (message != null) Text(message!!, color = P.Sun, fontSize = 13.sp)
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
        Text((if (selected) "✅ " else "⚪ ") + title, color = P.Text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(4.dp))
        Text(body, color = P.Muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
