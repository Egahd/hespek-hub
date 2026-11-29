package com.hespek.present

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Over-the-air update UI.
 * [inSettings] = false: checks quietly and only appears when an update exists (home screen).
 * [inSettings] = true: always shows the current version and a "Check for updates" button.
 */
@Composable
fun UpdateCard(inSettings: Boolean) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<Updater.Info?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(-1f) }
    val blocked = remember { Updater.lastError(c) }

    fun check() {
        busy = true
        status = null
        scope.launch {
            try {
                info = Updater.check()
                if (info == null && inSettings) status = "You're on the latest version ✓"
            } catch (e: Exception) {
                if (inSettings) status = "Couldn't check right now. Are you online?"
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { if (!inSettings) check() }

    val found = info
    if (!inSettings && found == null) return

    Card(color = if (found != null) P.TintLavender else P.Surface) {
        if (found != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.SystemUpdate, P.Purple, 46.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("New version ready", color = P.Text, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Text(found.notes.ifBlank { found.name }, color = P.Muted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (progress >= 0f) {
                FatBar(progress, P.Purple, animate = false)
                Text(
                    if (progress < 1f) "Downloading… ${(progress * 100).toInt()}%" else "Installing. Confirm if Android asks.",
                    color = P.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp),
                )
            } else if (blocked != null) {
                // The phone refused the in-app install (usually Play Protect); the browser route works.
                Text(
                    "Your phone blocked the in-app install. Get it through the browser instead: tap below, then open the download.",
                    color = P.Text, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(10.dp))
                ChunkyButton("Download in browser", onClick = { c.startActivity(Updater.browserIntent()) }, color = P.Purple, icon = Icons.Rounded.OpenInBrowser)
            } else {
                ChunkyButton(
                    "Update now",
                    icon = Icons.Rounded.Download,
                    onClick = {
                        if (!Updater.canInstall(c)) {
                            status = "Allow \"Install unknown apps\" for Present, then come back and tap Update again."
                            c.startActivity(Updater.allowInstallIntent(c))
                        } else {
                            progress = 0f
                            status = null
                            scope.launch {
                                try {
                                    Updater.install(c, found.code) { progress = it }
                                    progress = 1f
                                } catch (e: Exception) {
                                    progress = -1f
                                    status = "Download failed. Check your connection and try again."
                                }
                            }
                        }
                    },
                    color = P.Purple,
                )
                TextButton(onClick = { c.startActivity(Updater.browserIntent()) }) {
                    Text("Or download in browser", color = P.Muted, fontSize = 13.sp)
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Version ${BuildConfig.VERSION_NAME}", color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.Black)
                    Text(if (BuildConfig.FLAVOR == "lite") "Lite edition" else "Full edition", color = P.Muted, fontSize = 13.sp)
                }
                ChunkyOutline(if (busy) "Checking…" else "Check", onClick = { if (!busy) check() }, modifier = Modifier.width(120.dp), height = 44.dp)
            }
        }
        status?.let { Text(it, color = P.Sun, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
    }
}
