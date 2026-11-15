package com.myu.player.ui

import android.content.Intent
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.Backup
import com.myu.player.core.Library
import com.myu.player.core.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings without the bullshit: sleep timer, equalizer, library scan,
 * file access for the fixer, Drive backup, and the about line.
 * No ads, no recommendations, no sign-in. Ever.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, onRescan: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupStatus by remember { mutableStateOf("") }
    var showEq by remember { mutableStateOf(false) }

    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            Backup.saveTree(context, uri)
            backupStatus = "Backup folder set. Tap “Back up now” when ready."
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹ Back", color = Color.White) }
        Text("Settings", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        SectionTitle("Sleep timer")
        Row {
            listOf(0, 15, 30, 45, 60).forEach { mins ->
                TextButton(onClick = {
                    val intent = Intent(context, com.myu.player.core.PlaybackService::class.java)
                        .setAction(com.myu.player.core.PlaybackService.ACTION_SLEEP)
                        .putExtra(com.myu.player.core.PlaybackService.EXTRA_MINUTES, mins)
                    context.startService(intent)
                    Toast.makeText(
                        context,
                        if (mins == 0) "Sleep timer off" else "Sleep in $mins min",
                        Toast.LENGTH_SHORT
                    ).show()
                }) {
                    Text(
                        if (mins == 0) "Off" else "$mins",
                        color = if (PlayerState.sleepMinutesLeft == mins && mins > 0) Color.White else Color.Gray
                    )
                }
            }
        }
        if (PlayerState.sleepMinutesLeft > 0) {
            Text("${PlayerState.sleepMinutesLeft} min left", color = Color.Gray, fontSize = 12.sp)
        }

        SectionTitle("Equalizer")
        if (PlayerState.audioSessionId == 0) {
            Text("Play any track first — the equalizer attaches to the player.", color = Color.Gray, fontSize = 13.sp)
        } else if (!showEq) {
            OutlinedButton(onClick = { showEq = true }) { Text("Open equalizer") }
        } else {
            EqualizerPanel(PlayerState.audioSessionId)
        }

        SectionTitle("Library")
        Text("${Library.tracks.size} track(s) indexed", color = Color.Gray, fontSize = 13.sp)
        OutlinedButton(onClick = onRescan) { Text("Rescan folders") }
        Spacer(Modifier.height(6.dp))
        if (!Environment.isExternalStorageManager()) {
            Text(
                "The fixer needs all-files access to rewrite tags in every folder.",
                color = Color.Gray, fontSize = 13.sp
            )
            OutlinedButton(onClick = {
                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + context.packageName)
                    )
                    context.startActivity(intent)
                } catch (e: Exception) {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }) { Text("Grant all-files access") }
        } else {
            Text("All-files access: granted — the fixer can write anywhere.", color = Color.Gray, fontSize = 13.sp)
        }

        SectionTitle("Google Drive backup")
        Text(
            "Pick a folder (a Drive folder works) once; “Back up now” copies every song that isn't already there. Manual on purpose.",
            color = Color.Gray, fontSize = 13.sp
        )
        Spacer(Modifier.height(6.dp))
        Row {
            OutlinedButton(onClick = { pickTree.launch(null) }) { Text("Choose backup folder") }
            Spacer(Modifier.padding(horizontal = 4.dp))
            OutlinedButton(onClick = {
                if (Backup.savedTree(context) == null) {
                    backupStatus = "Choose a backup folder first."
                } else {
                    backupStatus = "Backing up…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            Backup.runBackup(context) { done, total ->
                                backupStatus = "Backing up… $done / $total"
                            }
                        }
                        backupStatus = if (result == null) {
                            "Backup folder unavailable — pick it again."
                        } else {
                            "Done: ${result.copied} copied, ${result.skipped} already there, ${result.failed} failed."
                        }
                    }
                }
            }) { Text("Back up now") }
        }
        if (backupStatus.isNotEmpty()) {
            Text(backupStatus, color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }

        SectionTitle("About")
        Text("Music — built by Myu 🔷 for Grimm", color = Color.White, fontSize = 14.sp)
        Text(
            "No ads. No recommendations. No sign-in.\nYour files, your lyrics, your covers — embedded where they belong.",
            color = Color.Gray, fontSize = 13.sp
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(22.dp))
    Text(
        text.uppercase(), color = Color(0xFF7A7A85), fontSize = 12.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun EqualizerPanel(sessionId: Int) {
    var eq by remember { mutableStateOf<Equalizer?>(null) }
    var enabled by remember { mutableStateOf(false) }
    var bands by remember { mutableStateOf<List<Short>>(emptyList()) }
    var range by remember { mutableStateOf(0 to 0) }
    DisposableEffect(sessionId) {
        val e = try {
            Equalizer(0, sessionId)
        } catch (ex: Exception) {
            null
        }
        if (e != null) {
            enabled = e.enabled
            bands = (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()) }
            val r = e.bandLevelRange
            range = r[0].toInt() to r[1].toInt()
            e.enabled = enabled
        }
        eq = e
        onDispose { e?.release() }
    }
    val e = eq
    if (e == null) {
        Text("Equalizer unavailable on this device.", color = Color.Gray, fontSize = 13.sp)
        return
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Enabled", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = {
                enabled = it
                e.enabled = it
            })
        }
        bands.forEachIndexed { i, level ->
            val freq = try {
                e.getCenterFreq(i.toShort()) / 1000
            } catch (ex: Exception) {
                0
            }
            Text("${freq} Hz", color = Color.Gray, fontSize = 12.sp)
            Slider(
                value = level.toFloat(),
                onValueChange = {
                    val v = it.toInt().toShort()
                    try {
                        e.setBandLevel(i.toShort(), v)
                    } catch (ex: Exception) {
                    }
                    bands = bands.toMutableList().also { l -> l[i] = v }
                },
                valueRange = range.first.toFloat()..range.second.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color(0xFF333338)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row {
            val presets = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) }
            presets.take(6).forEachIndexed { i, name ->
                TextButton(onClick = {
                    try {
                        e.usePreset(i.toShort())
                        bands = (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()) }
                    } catch (ex: Exception) {
                    }
                }) { Text(name, fontSize = 12.sp) }
            }
        }
    }
}
