package com.hespek.present

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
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

    fun check() {
        busy = true
        status = null
        scope.launch {
            try {
                info = Updater.check()
                if (info == null && inSettings) status = "You're on the latest version ✓"
            } catch (e: Exception) {
                if (inSettings) status = "Couldn't check: ${e.message ?: "no connection"}"
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { if (!inSettings) check() }

    val found = info
    if (!inSettings && found == null) return

    Card {
        if (found != null) {
            Text("Update available · ${found.name}", color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            if (found.notes.isNotBlank()) Text(found.notes, color = P.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            if (progress >= 0f) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = P.Leaf, trackColor = P.SurfaceHi,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (progress < 1f) "Downloading… ${(progress * 100).toInt()}%" else "Installing — confirm if Android asks.",
                    color = P.Muted, fontSize = 12.sp,
                )
            } else {
                Button(
                    onClick = {
                        if (!Updater.canInstall(c)) {
                            status = "Allow \"Install unknown apps\" for Present, then come back and tap Update again."
                            c.startActivity(Updater.allowInstallIntent(c))
                        } else {
                            progress = 0f
                            status = null
                            scope.launch {
                                try {
                                    Updater.install(c) { progress = it }
                                    progress = 1f
                                } catch (e: Exception) {
                                    progress = -1f
                                    status = "Update failed: ${e.message ?: "unknown error"}"
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = P.Leaf, contentColor = P.Bg),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Update") }
            }
        } else {
            Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})", color = P.Text, fontSize = 15.sp)
            TextButton(onClick = { check() }, enabled = !busy) {
                Text(if (busy) "Checking…" else "Check for updates", color = P.Leaf)
            }
        }
        val lastError = remember {
            c.getSharedPreferences("present_update", android.content.Context.MODE_PRIVATE).getString("last_error", null)
        }
        (status ?: lastError?.let { if (inSettings) "Last update attempt: $it" else null })?.let {
            Text(it, color = P.Sun, fontSize = 12.sp)
        }
    }
}
