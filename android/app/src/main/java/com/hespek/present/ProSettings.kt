package com.hespek.present

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun ToggleRow(icon: ImageVector, color: Color, title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
        IconBadge(icon, color, 38.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
            Text(sub, color = P.Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = P.LeafDeep, checkedThumbColor = P.OnPrimary),
        )
    }
}

/** Pro options: strict mode, feel, buddy, and (full edition) Shorts/Reels-only. */
@Composable
fun ProSettings() {
    val c = LocalContext.current
    var strict by remember { mutableStateOf(Prefs.strict(c)) }
    var haptics by remember { mutableStateOf(Prefs.haptics(c)) }
    var sounds by remember { mutableStateOf(Prefs.sounds(c)) }
    var buddy by remember { mutableStateOf(Prefs.buddy(c)) }
    var shorts by remember { mutableStateOf(Prefs.shortsOnly(c)) }

    SectionIcon(Icons.Rounded.WorkspacePremium, P.Yellow, "Pro")
    Card {
        val endsAt = remember(strict) { Prefs.strictEndsAt(c) }
        ToggleRow(
            Icons.Rounded.Lock, P.Orange, "Strict mode",
            if (endsAt > 0) "Ends ${java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.getDefault()).format(java.util.Date(endsAt))}. Switch on again to keep it."
            else "No \"continue\" or timers, only a typed emergency pass twice a day. Turning it off takes 24 hours.",
            strict && endsAt == 0L,
        ) {
            Prefs.setStrict(c, it)
            strict = Prefs.strict(c) && Prefs.strictEndsAt(c) == 0L
        }
        ToggleRow(Icons.Rounded.Vibration, P.Sky, "Haptics", "A little buzz on presses and wins.", haptics) {
            haptics = it; Prefs.setHaptics(c, it); if (it) Feedback.tick(c)
        }
        ToggleRow(Icons.Rounded.MusicNote, P.Purple, "Win sounds", "A soft chime on milestones (not in silent mode).", sounds) {
            sounds = it; Prefs.setSounds(c, it); if (it) Feedback.win(c, big = false)
        }
    }
    Spacer(Modifier.height(12.dp))
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Groups, P.Primary, 38.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Accountability buddy", color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    "Each Sunday's summary gets a \"Send to…\" button. You share it through your own apps; Present never sends anything itself.",
                    color = P.Muted, fontSize = 12.sp, lineHeight = 16.sp,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = buddy, onValueChange = { buddy = it; Prefs.setBuddy(c, it) },
            singleLine = true, placeholder = { Text("Their name, e.g. Ada", color = P.Muted) },
            shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = P.Leaf, unfocusedBorderColor = P.Line,
                focusedTextColor = P.Text, unfocusedTextColor = P.Text,
            ),
        )
        Spacer(Modifier.height(10.dp))
        ChunkyOutline("Send my week now", onClick = { c.startActivity(Weekly.shareIntent(c)) }, icon = Icons.Rounded.Share, height = 46.dp)
    }
    Spacer(Modifier.height(12.dp))

    if (BuildConfig.INSTANT) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.SmartDisplay, P.Sky, 38.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Shorts & Reels only", color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Keep these apps usable for search and messages; pause only the short-video feed. Needs Instant pause on.",
                        color = P.Muted, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                }
            }
            PresenceAccessibility.SHORTS_VIEWS.keys.forEach { pkg ->
                val name = GateActivity.appLabel(c, pkg)
                if (name != "this app") {
                    val on = pkg in shorts
                    ToggleRow(
                        if (pkg.contains("youtube")) Icons.Rounded.SmartDisplay else Icons.Rounded.PhotoCamera,
                        if (pkg.contains("youtube")) P.Orange else P.Purple,
                        name, if (on) "Only ${if (pkg.contains("youtube")) "Shorts" else "Reels"} are paused" else "The whole app is paused", on,
                    ) {
                        Prefs.setShortsOnly(c, pkg, it)
                        shorts = Prefs.shortsOnly(c)
                    }
                }
            }
        }
    } else {
        // Lite edition: explain how to get the full-power build.
        Card(color = P.TintLavender) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.Bolt, P.Purple, 42.dp)
                Spacer(Modifier.width(12.dp))
                Text("Get full power", color = P.Text, fontSize = 18.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "The full edition pauses apps the instant they open (before the feed loads) and can pause only " +
                    "YouTube Shorts and Instagram Reels. It uses Accessibility, so Play Protect blocks it when installed from a browser.",
                color = P.Text, fontSize = 13.sp, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(8.dp))
            listOf(
                "1. Play Store → your profile picture → Play Protect → ⚙ → turn off \"Scan apps with Play Protect\".",
                "2. Tap Download below and install it. It updates this app in place; your progress stays.",
                "3. Turn Play Protect scanning back on.",
                "4. Settings → Accessibility → Present instant pause → On. If it's greyed out: App info → ⋮ → Allow restricted settings.",
            ).forEach { Text(it, color = P.Text, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 2.dp)) }
            Spacer(Modifier.height(10.dp))
            ChunkyButton(
                "Download full edition",
                onClick = {
                    c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Egahd/hespek-hub/releases/download/present-latest/Present.apk")))
                },
                color = P.Purple, icon = Icons.Rounded.Download,
            )
        }
    }
}

/** The one thing the reclaimed time is for. Shown on every pause instead of a generic message. */
@Composable
fun AimCard() {
    val c = LocalContext.current
    var aim by remember { mutableStateOf(Prefs.aim(c)) }
    WoodSign {
        Text("What would you rather be doing?", color = Color(0xFFFFF6E4), fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
        Text(
            "One concrete thing. It appears on every pause, so the choice is between the feed and this.",
            color = Color(0xFFFFF6E4).copy(alpha = 0.92f), fontSize = 14.sp, lineHeight = 19.sp,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = aim, onValueChange = { aim = it.take(60); Prefs.setAim(c, aim.trim()) },
            singleLine = true, placeholder = { Text("e.g. finish the Hespek report", color = P.Muted) },
            shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = P.Gold, unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = P.Surface, unfocusedContainerColor = P.Surface,
                focusedTextColor = P.Text, unfocusedTextColor = P.Text,
            ),
        )
    }
}

@Composable
fun AboutCard() {
    SectionIcon(Icons.Rounded.Info, P.Sky, "About")
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Spa, P.Primary, 52.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Present", color = P.Text, fontSize = 20.sp, fontWeight = FontWeight.Black, fontFamily = Fredoka)
                    Spacer(Modifier.width(6.dp))
                    Chip("Pro", P.Yellow, icon = Icons.Rounded.WorkspacePremium)
                }
                Text(
                    "Version ${BuildConfig.VERSION_NAME} · ${if (BuildConfig.INSTANT) "Full" else "Lite"} edition",
                    color = P.Muted, fontSize = 13.sp,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Be where your feet are.", color = P.Text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        Text("Everything stays on this phone. No accounts, no ads, no tracking.", color = P.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Text("Built on research", color = P.Text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
        listOf(
            "Grüning et al. (2023), PNAS: brief friction before opening apps",
            "Gollwitzer & Sheeran (2006): implementation intentions",
            "Bowen & Marlatt (2009): urge surfing",
            "Kushlev, Proulx & Dunn (2016): notifications and attention",
            "Holte & Ferraro: greyscale and screen time",
        ).forEach { Text("• $it", color = P.Muted, fontSize = 12.sp, lineHeight = 17.sp) }
        Spacer(Modifier.height(8.dp))
        Text("Font: Nunito (SIL Open Font License). Icons: Material Symbols (Apache 2.0).", color = P.Muted, fontSize = 11.sp)
    }
}
