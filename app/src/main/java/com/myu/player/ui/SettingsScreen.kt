package com.myu.player.ui

import android.content.Intent
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
    // Item 9: back gesture returns to the previous screen, not out of the app.
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupStatus by remember { mutableStateOf("") }
    var showEq by remember { mutableStateOf(false) }
    var sleepSel by remember { mutableStateOf(0) }

    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            Backup.saveTree(context, uri)
            backupStatus = "Backup folder set. Tap “Back up now” when ready."
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        // Item 8: circle back button, inset, level with the title.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text("Settings", color = Tokens.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))

        SectionCard(Icons.Filled.Timer, "Sleep timer") {
            // Item 5: equal-weight chips, fixed height, labels never wrap.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
            ) {
                listOf(0, 15, 30, 45, 60).forEach { mins ->
                    val selected = sleepSel == mins
                    Box(
                        Modifier
                            .weight(1f)
                            .height(Tokens.ButtonHeight)
                            .clip(CircleShape)
                            .background(if (selected) Tokens.TextPrimary else Tokens.SurfaceHighest)
                            .clickable {
                                sleepSel = mins
                                val intent = Intent(context, com.myu.player.core.PlaybackService::class.java)
                                    .setAction(com.myu.player.core.PlaybackService.ACTION_SLEEP)
                                    .putExtra(com.myu.player.core.PlaybackService.EXTRA_MINUTES, mins)
                                context.startService(intent)
                                Toast.makeText(
                                    context,
                                    if (mins == 0) "Sleep timer off" else "Sleep in $mins min",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (mins == 0) "Off" else "$mins min",
                            color = if (selected) Tokens.Bg else Tokens.TextSecondary,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, softWrap = false
                        )
                    }
                }
            }
            if (PlayerState.sleepMinutesLeft > 0) {
                Text(
                    "${PlayerState.sleepMinutesLeft} min left",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        SectionCard(Icons.Filled.GraphicEq, "Equalizer") {
            if (PlayerState.audioSessionId == 0) {
                Text("Play any track first — the equalizer attaches to the player.", color = Tokens.TextMuted, fontSize = 13.sp)
            } else if (!showEq) {
                OutlinedButton(onClick = { showEq = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open equalizer")
                }
            } else {
                EqualizerPanel(PlayerState.audioSessionId)
            }
        }

        SectionCard(Icons.Filled.Album, "Appearance") {
            // Item 7: the same Disc/Box cover switch that sits by the cover
            // in Now Playing — one pref ("ui"/box_mode), two doors to it.
            val uiPrefs = remember {
                context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
            }
            var boxMode by remember { mutableStateOf(uiPrefs.getBoolean("box_mode", false)) }
            Text(
                "Now Playing cover style",
                color = Tokens.TextSecondary, fontSize = 14.sp
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
            ) {
                listOf(false to "Disc", true to "Box").forEach { (box, label) ->
                    val selected = boxMode == box
                    Box(
                        Modifier
                            .weight(1f)
                            .height(Tokens.ButtonHeight)
                            .clip(CircleShape)
                            .background(if (selected) Tokens.TextPrimary else Tokens.SurfaceHighest)
                            .clickable {
                                boxMode = box
                                uiPrefs.edit().putBoolean("box_mode", box).apply()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            color = if (selected) Tokens.Bg else Tokens.TextSecondary,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, softWrap = false
                        )
                    }
                }
            }
        }

        SectionCard(Icons.Filled.BatterySaver, "Background playback") {
            // ColorOS (OPPO) kills background apps aggressively — the
            // usual reason playback "randomly closes" with the screen
            // off. The battery-optimization exemption is the lifeline;
            // offer it in-app so it takes one tap to grant.
            val powerManager = remember {
                context.getSystemService(android.content.Context.POWER_SERVICE) as? PowerManager
            }
            var exempt by remember {
                mutableStateOf(
                    powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
                )
            }
            // Re-check when returning from the system exemption dialog.
            val batteryLifecycle = LocalLifecycleOwner.current
            DisposableEffect(batteryLifecycle) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        exempt = powerManager
                            ?.isIgnoringBatteryOptimizations(context.packageName) ?: false
                    }
                }
                batteryLifecycle.lifecycle.addObserver(observer)
                onDispose { batteryLifecycle.lifecycle.removeObserver(observer) }
            }
            if (exempt) {
                Text(
                    "Exempt from battery optimization — the system will " +
                        "leave background playback alone.",
                    color = Tokens.TextSecondary, fontSize = 13.sp
                )
            } else {
                Text(
                    "Not exempt. On OPPO/ColorOS the system can kill the " +
                        "app while music plays in the background — the usual " +
                        "cause of playback stopping with the screen off. " +
                        "Grant the exemption so background playback survives.",
                    color = Tokens.TextSecondary, fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:" + context.packageName)
                                )
                            )
                        } catch (e: Exception) {
                            try {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                )
                            } catch (e2: Exception) {
                                Toast.makeText(
                                    context,
                                    "Open Settings → Battery → Music → Don't optimize",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Allow background playback")
                }
            }
        }

        SectionCard(Icons.Filled.Widgets, "Widget") {
            val widgetPrefs = remember {
                context.getSharedPreferences("widget", android.content.Context.MODE_PRIVATE)
            }
            var showLyrics by remember { mutableStateOf(widgetPrefs.getBoolean("show_lyrics", false)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show lyrics on widget", color = Tokens.TextPrimary, fontSize = 14.sp)
                    Text(
                        "One lyric line under the artist on the home-screen widget, " +
                            "estimated from playback progress — the embedded lyrics aren't " +
                            "time-synced, so treat it as a mood, not a teleprompter.",
                        color = Tokens.TextMuted, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = showLyrics, onCheckedChange = {
                    showLyrics = it
                    widgetPrefs.edit().putBoolean("show_lyrics", it).apply()
                    com.myu.player.core.MusicWidget.refresh(context)
                })
            }
        }

        SectionCard(Icons.Filled.LibraryMusic, "Library") {
            Text("${Library.tracks.size} tracks indexed", color = Tokens.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRescan, modifier = Modifier.fillMaxWidth()) {
                Text("Rescan folders")
            }
            var hiddenCount by remember { mutableStateOf(Library.hiddenPaths(context).size) }
            Spacer(Modifier.height(12.dp))
            Text(
                "Removed from library: $hiddenCount tracks",
                color = Tokens.TextSecondary, fontSize = 14.sp
            )
            if (hiddenCount > 0) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        Library.restoreAllHidden(context)
                        hiddenCount = 0
                        onRescan()
                        Toast.makeText(context, "Removed tracks restored", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Restore all") }
                Text(
                    "Their files were never deleted — restoring brings them back into the library.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text("Scan scope", color = Tokens.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            val libPrefs = remember {
                context.getSharedPreferences("library", android.content.Context.MODE_PRIVATE)
            }
            var folderMode by remember { mutableStateOf(libPrefs.getString("folder_mode", "all") ?: "all") }
            var folderPath by remember { mutableStateOf(libPrefs.getString("folder_path", "") ?: "") }
            val pickLibraryFolder = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri != null) {
                    val path = Library.pathFromTreeUri(uri)
                    if (path != null) {
                        libPrefs.edit()
                            .putString("folder_mode", "folder")
                            .putString("folder_path", path)
                            .apply()
                        folderMode = "folder"
                        folderPath = path
                        onRescan()
                        Toast.makeText(context, "Library limited to that folder", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Couldn't read that folder", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Row {
                listOf("all" to "All storage", "folder" to "One folder").forEach { (mode, label) ->
                    val selected = folderMode == mode
                    Box(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(CircleShape)
                            .background(if (selected) Tokens.TextPrimary else Tokens.SurfaceHighest)
                            .clickable {
                                folderMode = mode
                                libPrefs.edit().putString("folder_mode", mode).apply()
                                onRescan()
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            label,
                            color = if (selected) Tokens.Bg else Tokens.TextSecondary,
                            fontSize = 14.sp, fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            if (folderMode == "folder") {
                Spacer(Modifier.height(12.dp))
                Text(
                    if (folderPath.isBlank()) "No folder chosen yet — the whole storage is still shown."
                    else "Only: $folderPath",
                    color = Tokens.TextMuted, fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { pickLibraryFolder.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Choose library folder")
                }
                Text(
                    "Works for internal storage and the SD card.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            if (!Environment.isExternalStorageManager()) {
                Text(
                    "The fixer needs all-files access to rewrite tags in every folder.",
                    color = Tokens.TextMuted, fontSize = 13.sp
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        try {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:" + context.packageName)
                            )
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Grant all-files access") }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Folder, contentDescription = null, tint = Tokens.TextMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("All-files access granted — the fixer can write anywhere.", color = Tokens.TextMuted, fontSize = 13.sp)
                }
            }
        }

        SectionCard(Icons.Filled.CloudUpload, "Google Drive backup") {
            Text(
                "Pick a folder (a Drive folder works) once; “Back up now” copies every song that isn't already there. “App data” saves one small file with both modes' playlists, favorites, IPTV lists, resume positions and settings — restore brings them all back. Manual on purpose.",
                color = Tokens.TextMuted, fontSize = 13.sp
            )
            Spacer(Modifier.height(12.dp))
            Row {
                OutlinedButton(onClick = { pickTree.launch(null) }, modifier = Modifier.weight(1f)) {
                    Text("Choose folder")
                }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(
                    onClick = {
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
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Back up now") }
            }
            Spacer(Modifier.height(12.dp))
            Row {
                OutlinedButton(
                    onClick = {
                        if (Backup.savedTree(context) == null) {
                            backupStatus = "Choose a backup folder first."
                        } else {
                            backupStatus = "Saving app data…"
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { Backup.writeDataBackup(context) }
                                backupStatus = if (ok) {
                                    "App data saved to the backup folder."
                                } else {
                                    "Couldn't save app data — check the backup folder."
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Back up app data") }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(
                    onClick = {
                        if (Backup.savedTree(context) == null) {
                            backupStatus = "Choose a backup folder first."
                        } else {
                            backupStatus = "Restoring app data…"
                            scope.launch {
                                val outcome = withContext(Dispatchers.IO) {
                                    val json = Backup.readDataBackup(context)
                                    when {
                                        json == null -> "No app-data backup found in that folder."
                                        else -> Backup.restoreData(context, json)
                                    }
                                }
                                if (outcome == null) {
                                    backupStatus = "App data restored."
                                    // Rebuild the UI so every screen
                                    // re-reads the restored stores/prefs.
                                    (context as? android.app.Activity)?.recreate()
                                } else {
                                    backupStatus = outcome
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Restore app data") }
            }
            if (backupStatus.isNotEmpty()) {
                Text(backupStatus, color = Tokens.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }

        SectionCard(Icons.Filled.Info, "About") {
            Text("Music — built by Myu 🔷 for Grimm", color = Tokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                "No ads. No recommendations. No sign-in.\nYour files, your lyrics, your covers — embedded where they belong.",
                color = Tokens.TextMuted, fontSize = 13.sp
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionCard(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(Tokens.CardShape)
            .background(Tokens.Surface)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Tokens.SurfaceHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(title, color = Tokens.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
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
        Text("Equalizer unavailable on this device.", color = Tokens.TextMuted, fontSize = 13.sp)
        return
    }
    // Item 4: compact panel — frequency label and slider share one tight
    // row per band; presets are a single horizontally scrolling chip strip.
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Enabled", color = Tokens.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$freq Hz", color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.width(52.dp), maxLines = 1, softWrap = false
                )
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
                        thumbColor = Tokens.TextPrimary,
                        activeTrackColor = Tokens.TextPrimary,
                        inactiveTrackColor = Tokens.SurfaceHighest
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
        ) {
            val presets = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) }
            presets.take(6).forEachIndexed { i, name ->
                Box(
                    Modifier
                        .height(Tokens.ChipHeight)
                        .clip(CircleShape)
                        .background(Tokens.SurfaceHighest)
                        .clickable {
                            try {
                                e.usePreset(i.toShort())
                                bands = (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()) }
                            } catch (ex: Exception) {
                            }
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        name, color = Tokens.TextSecondary, fontSize = 12.sp,
                        maxLines = 1, softWrap = false
                    )
                }
            }
        }
    }
}
