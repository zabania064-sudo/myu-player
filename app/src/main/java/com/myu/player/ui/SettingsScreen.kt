package com.myu.player.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.myu.player.core.EqStore
import com.myu.player.core.Library
import com.myu.player.core.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings without the bullshit: sleep timer, equalizer, library scan,
 * file access for the fixer, Drive backup, and the about line.
 * No ads, no recommendations, no sign-in. Ever.
 *
 * v0.5.0 (minimal-diff redesign): the SectionCard boxes and pill chips
 * are gone from THIS screen only — icon rows with hairlines, same
 * settings in the same order, each opening its sub-screen (EQ opens
 * the full equalizer screen). Colors/typography unchanged.
 */
private enum class SettingsPage {
    ROOT, SLEEP, EQ, STATS, APPEARANCE, BACKGROUND, WIDGET, LIBRARY, BACKUP, ABOUT
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onRescan: () -> Unit) {
    var page by remember { mutableStateOf(SettingsPage.ROOT) }
    // Back steps to the settings list first, then out to the previous
    // screen — never out of the app.
    BackHandler {
        if (page == SettingsPage.ROOT) onBack() else page = SettingsPage.ROOT
    }
    when (page) {
        SettingsPage.EQ -> {
            EqualizerScreen(onBack = { page = SettingsPage.ROOT })
            return
        }
        SettingsPage.STATS -> {
            RecapScreen(onBack = { page = SettingsPage.ROOT })
            return
        }
        SettingsPage.ROOT -> SettingsRoot(
            onBack = onBack,
            open = { page = it }
        )
        else -> SettingsSubPage(
            page = page,
            onBack = { page = SettingsPage.ROOT },
            onRescan = onRescan
        )
    }
}

@Composable
private fun SettingsRoot(onBack: () -> Unit, open: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val uiPrefs = remember {
        context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
    }
    val widgetPrefs = remember {
        context.getSharedPreferences("widget", android.content.Context.MODE_PRIVATE)
    }
    val eq = remember { EqStore.load(context) }
    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text("Settings", color = Tokens.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))

        SettingsRow(
            Icons.Filled.Timer, "Sleep timer",
            if (PlayerState.sleepMinutesLeft > 0) {
                "${PlayerState.sleepMinutesLeft} min left"
            } else {
                "Off"
            }
        ) { open(SettingsPage.SLEEP) }
        SettingsRow(
            Icons.Filled.GraphicEq, "Equalizer",
            if (eq.enabled) eq.preset else "${eq.preset} · bypassed"
        ) { open(SettingsPage.EQ) }
        SettingsRow(
            Icons.Filled.BarChart, "Stats & recap",
            "Listening time, top songs, heatmap, streaks"
        ) { open(SettingsPage.STATS) }
        SettingsRow(
            Icons.Filled.Album, "Appearance",
            if (uiPrefs.getBoolean("box_mode", false)) "Box cover" else "Disc cover"
        ) { open(SettingsPage.APPEARANCE) }
        SettingsRow(
            Icons.Filled.BatterySaver, "Background playback",
            "Battery-optimization exemption"
        ) { open(SettingsPage.BACKGROUND) }
        SettingsRow(
            Icons.Filled.Widgets, "Widget",
            if (widgetPrefs.getBoolean("show_lyrics", false)) {
                "Lyrics on widget: on"
            } else {
                "Lyrics on widget: off"
            }
        ) { open(SettingsPage.WIDGET) }
        SettingsRow(
            Icons.Filled.LibraryMusic, "Library",
            "${Library.tracks.size} tracks indexed"
        ) { open(SettingsPage.LIBRARY) }
        SettingsRow(
            Icons.Filled.CloudUpload, "Google Drive backup",
            if (Backup.savedTree(context) != null) "Folder set" else "No folder chosen"
        ) { open(SettingsPage.BACKUP) }
        SettingsRow(
            Icons.Filled.Info, "About",
            "Music — built by Myu 🔷 for Grimm"
        ) { open(SettingsPage.ABOUT) }
        Spacer(Modifier.height(24.dp))
    }
}

/** One icon row: icon, label + one-line status, chevron, hairline. */
@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    status: String,
    onClick: () -> Unit
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Tokens.ChipShape)
                .clickable { onClick() }
                .padding(horizontal = 4.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Tokens.SurfaceHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon, contentDescription = null, tint = Tokens.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title, color = Tokens.TextPrimary, fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(status, color = Tokens.TextMuted, fontSize = 13.sp, maxLines = 1)
            }
            Icon(
                Icons.Filled.ChevronRight, contentDescription = null,
                tint = Tokens.TextMuted, modifier = Modifier.size(22.dp)
            )
        }
        Hairline()
    }
}

/** Selectable icon+label row (replaces the old pill chips in Settings). */
@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Tokens.ChipShape)
                .clickable { onClick() }
                .padding(horizontal = 4.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                color = if (selected) Tokens.TextPrimary else Tokens.TextSecondary,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f)
            )
            SelectedCheck(selected)
        }
        Hairline()
    }
}

/** Action icon row (replaces full-width outlined buttons in Settings). */
@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    label: String,
    status: String? = null,
    onClick: () -> Unit
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Tokens.ChipShape)
                .clickable { onClick() }
                .padding(horizontal = 4.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon, contentDescription = null, tint = Tokens.TextPrimary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(label, color = Tokens.TextPrimary, fontSize = 15.sp)
                if (status != null) {
                    Text(status, color = Tokens.TextMuted, fontSize = 12.sp)
                }
            }
        }
        Hairline()
    }
}

@Composable
private fun SettingsSubPage(
    page: SettingsPage,
    onBack: () -> Unit,
    onRescan: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = when (page) {
        SettingsPage.SLEEP -> "Sleep timer"
        SettingsPage.APPEARANCE -> "Appearance"
        SettingsPage.BACKGROUND -> "Background playback"
        SettingsPage.WIDGET -> "Widget"
        SettingsPage.LIBRARY -> "Library"
        SettingsPage.BACKUP -> "Google Drive backup"
        SettingsPage.ABOUT -> "About"
        else -> "Settings"
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text(title, color = Tokens.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))

        when (page) {
            SettingsPage.SLEEP -> {
                var sleepSel by remember { mutableStateOf(0) }
                listOf(0, 15, 30, 45, 60).forEach { mins ->
                    ChoiceRow(
                        if (mins == 0) "Off" else "$mins min",
                        selected = sleepSel == mins
                    ) {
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
                    }
                }
                if (PlayerState.sleepMinutesLeft > 0) {
                    Text(
                        "${PlayerState.sleepMinutesLeft} min left",
                        color = Tokens.TextMuted, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }

            SettingsPage.APPEARANCE -> {
                val uiPrefs = remember {
                    context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
                }
                var boxMode by remember { mutableStateOf(uiPrefs.getBoolean("box_mode", false)) }
                Text(
                    "Now Playing cover style",
                    color = Tokens.TextSecondary, fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                listOf(false to "Disc", true to "Box").forEach { (box, label) ->
                    ChoiceRow(label, selected = boxMode == box) {
                        boxMode = box
                        uiPrefs.edit().putBoolean("box_mode", box).apply()
                    }
                }
            }

            SettingsPage.BACKGROUND -> {
                val powerManager = remember {
                    context.getSystemService(android.content.Context.POWER_SERVICE) as? PowerManager
                }
                var exempt by remember {
                    mutableStateOf(
                        powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
                    )
                }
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
                        color = Tokens.TextSecondary, fontSize = 14.sp
                    )
                } else {
                    Text(
                        "Not exempt. On OPPO/ColorOS the system can kill the " +
                            "app while music plays in the background — the usual " +
                            "cause of playback stopping with the screen off. " +
                            "Grant the exemption so background playback survives.",
                        color = Tokens.TextSecondary, fontSize = 14.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingsActionRow(
                        Icons.Filled.BatterySaver, "Allow background playback"
                    ) {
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
                    }
                }
            }

            SettingsPage.WIDGET -> {
                val widgetPrefs = remember {
                    context.getSharedPreferences("widget", android.content.Context.MODE_PRIVATE)
                }
                var showLyrics by remember {
                    mutableStateOf(widgetPrefs.getBoolean("show_lyrics", false))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Show lyrics on widget", color = Tokens.TextPrimary, fontSize = 15.sp)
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
                Hairline()
            }

            SettingsPage.LIBRARY -> {
                Text(
                    "${Library.tracks.size} tracks indexed",
                    color = Tokens.TextSecondary, fontSize = 14.sp
                )
                Spacer(Modifier.height(8.dp))
                SettingsActionRow(Icons.Filled.Refresh, "Rescan folders") { onRescan() }
                var hiddenCount by remember { mutableStateOf(Library.hiddenPaths(context).size) }
                Text(
                    "Removed from library: $hiddenCount tracks",
                    color = Tokens.TextSecondary, fontSize = 14.sp,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                )
                if (hiddenCount > 0) {
                    SettingsActionRow(
                        Icons.Filled.Restore, "Restore all",
                        "Their files were never deleted — restoring brings them back."
                    ) {
                        Library.restoreAllHidden(context)
                        hiddenCount = 0
                        onRescan()
                        Toast.makeText(
                            context, "Removed tracks restored", Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "Scan scope", color = Tokens.TextPrimary, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                val libPrefs = remember {
                    context.getSharedPreferences("library", android.content.Context.MODE_PRIVATE)
                }
                var folderMode by remember {
                    mutableStateOf(libPrefs.getString("folder_mode", "all") ?: "all")
                }
                var folderPath by remember {
                    mutableStateOf(libPrefs.getString("folder_path", "") ?: "")
                }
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
                            Toast.makeText(
                                context, "Library limited to that folder",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(
                                context, "Couldn't read that folder", Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                listOf("all" to "All storage", "folder" to "One folder").forEach { (mode, label) ->
                    ChoiceRow(label, selected = folderMode == mode) {
                        folderMode = mode
                        libPrefs.edit().putString("folder_mode", mode).apply()
                        onRescan()
                    }
                }
                if (folderMode == "folder") {
                    Text(
                        if (folderPath.isBlank()) {
                            "No folder chosen yet — the whole storage is still shown."
                        } else {
                            "Only: $folderPath"
                        },
                        color = Tokens.TextMuted, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                    )
                    SettingsActionRow(
                        Icons.Filled.FolderOpen, "Choose library folder",
                        "Works for internal storage and the SD card."
                    ) { pickLibraryFolder.launch(null) }
                }
                Spacer(Modifier.height(16.dp))
                // isExternalStorageManager() is API 30+; below that the
                // all-files concept does not exist and legacy storage
                // rules apply, so report granted and never launch the
                // (nonexistent) system screen — that was one blank-page
                // path.
                fun readAllFilesGranted(): Boolean =
                    Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
                var allFilesGranted by remember { mutableStateOf(readAllFilesGranted()) }
                // Debounce + loading state: a second tap while the system
                // screen is opening used to stack another Settings
                // activity, and backing out landed on a blank white page
                // with no obvious return. One launch at a time, switch
                // disabled with a spinner until ON_RESUME.
                var allFilesOpening by remember { mutableStateOf(false) }
                var lastAllFilesTapMs by remember { mutableStateOf(0L) }
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            allFilesGranted = readAllFilesGranted()
                            allFilesOpening = false
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                // Timeout toast: if we never actually left (still RESUMED)
                // the launch silently failed — reset so the user can retry
                // and say so. If the system screen is foreground but blank
                // (some OEM builds render it white), tell the user how to
                // get back instead of leaving them staring at it.
                LaunchedEffect(allFilesOpening) {
                    if (allFilesOpening) {
                        delay(20_000)
                        if (allFilesOpening) {
                            if (lifecycleOwner.lifecycle.currentState
                                    .isAtLeast(Lifecycle.State.RESUMED)
                            ) {
                                allFilesOpening = false
                                Toast.makeText(
                                    context,
                                    "System settings didn't open — try again, or " +
                                        "Settings > Special app access > All files access",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    "If that screen is blank, press Back and try again",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
                // All-files access as a real toggle row, always visible:
                // flipping it opens the system grant/revoke screen (the
                // permission itself can only change there), and ON_RESUME
                // above re-reads the true state when the user returns.
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Folder, contentDescription = null,
                        tint = Tokens.TextMuted, modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "All-files access",
                            color = Tokens.TextPrimary, fontSize = 15.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            when {
                                allFilesOpening -> "Opening system settings…"
                                allFilesGranted && Build.VERSION.SDK_INT >= 30 ->
                                    "Granted — the fixer can write anywhere."
                                allFilesGranted ->
                                    "Not needed on this Android version."
                                else ->
                                    "The fixer needs this to rewrite tags in every folder."
                            },
                            color = Tokens.TextMuted, fontSize = 12.sp
                        )
                    }
                    if (allFilesOpening) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Switch(
                        checked = allFilesGranted,
                        enabled = !allFilesOpening,
                        onCheckedChange = {
                            val nowMs = SystemClock.elapsedRealtime()
                            if (allFilesOpening || nowMs - lastAllFilesTapMs < 1_500) {
                                return@Switch
                            }
                            lastAllFilesTapMs = nowMs
                            if (Build.VERSION.SDK_INT < 30) {
                                Toast.makeText(
                                    context,
                                    "All-files access isn't needed on this Android version",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@Switch
                            }
                            allFilesOpening = true
                            // Same-task launch (no NEW_TASK flag) so Back
                            // from the system screen returns here.
                            val opened = try {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:" + context.packageName)
                                    )
                                )
                                true
                            } catch (e: Exception) {
                                try {
                                    context.startActivity(
                                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                    )
                                    true
                                } catch (e2: Exception) {
                                    false
                                }
                            }
                            if (!opened) {
                                allFilesOpening = false
                                try {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:" + context.packageName)
                                        )
                                    )
                                    Toast.makeText(
                                        context,
                                        "Settings > Special app access > All files access",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } catch (e: Exception) {
                                    Toast.makeText(
                                        context,
                                        "Couldn't open system settings",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    )
                }
            }

            SettingsPage.BACKUP -> {
                var backupStatus by remember { mutableStateOf("") }
                val pickTree = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) {
                        Backup.saveTree(context, uri)
                        backupStatus = "Backup folder set. Tap “Back up now” when ready."
                    }
                }
                Text(
                    "Pick a folder (a Drive folder works) once; “Back up now” copies " +
                        "every song that isn't already there. “App data” saves one " +
                        "small file with both modes' playlists (with covers), " +
                        "favorites, IPTV lists, resume positions, settings, the " +
                        "full equalizer (presets, per-device, shaping) and the " +
                        "synced-lyrics cache — restore brings them all back. " +
                        "Manual on purpose.",
                    color = Tokens.TextMuted, fontSize = 13.sp
                )
                Spacer(Modifier.height(8.dp))
                SettingsActionRow(Icons.Filled.FolderOpen, "Choose folder") {
                    pickTree.launch(null)
                }
                SettingsActionRow(Icons.Filled.CloudUpload, "Back up now") {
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
                                "Done: ${result.copied} copied, ${result.skipped} " +
                                    "already there, ${result.failed} failed."
                            }
                        }
                    }
                }
                SettingsActionRow(Icons.Filled.Save, "Back up app data") {
                    if (Backup.savedTree(context) == null) {
                        backupStatus = "Choose a backup folder first."
                    } else {
                        backupStatus = "Saving app data…"
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                Backup.writeDataBackup(context)
                            }
                            backupStatus = if (ok) {
                                "App data saved to the backup folder."
                            } else {
                                "Couldn't save app data — check the backup folder."
                            }
                        }
                    }
                }
                SettingsActionRow(Icons.Filled.CloudDownload, "Restore app data") {
                    if (Backup.savedTree(context) == null) {
                        backupStatus = "Choose a backup folder first."
                    } else {
                        backupStatus = "Restoring app data…"
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                val json = Backup.readDataBackup(context)
                                when {
                                    json == null ->
                                        "No app-data backup found in that folder."
                                    else -> Backup.restoreData(context, json)
                                }
                            }
                            if (outcome == null) {
                                backupStatus = "App data restored."
                                (context as? android.app.Activity)?.recreate()
                            } else {
                                backupStatus = outcome
                            }
                        }
                    }
                }
                if (backupStatus.isNotEmpty()) {
                    Text(
                        backupStatus, color = Tokens.TextSecondary, fontSize = 13.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }

            SettingsPage.ABOUT -> {
                Text(
                    "Music — built by Myu 🔷 for Grimm",
                    color = Tokens.TextPrimary, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "No ads. No recommendations. No sign-in.\n" +
                        "Your files, your lyrics, your covers — embedded where they belong.",
                    color = Tokens.TextMuted, fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                Text("Version 0.5.0", color = Tokens.TextMuted, fontSize = 13.sp)
            }

            else -> Unit
        }
        Spacer(Modifier.height(24.dp))
    }
}
