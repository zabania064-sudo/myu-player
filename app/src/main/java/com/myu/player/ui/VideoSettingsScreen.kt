package com.myu.player.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.runtime.rememberCoroutineScope
import com.myu.player.core.Backup
import com.myu.player.core.VideoLibrary
import com.myu.player.core.VideoPrefs
import com.myu.player.core.VideoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun VideoSettingsScreen(onBack: () -> Unit, onRescan: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val store = remember { VideoStore(context) }
    var tick by remember { mutableStateOf(0) }
    fun refresh() { tick++ }
    val scope = rememberCoroutineScope()
    var backupStatus by remember { mutableStateOf("") }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            Backup.saveTree(context, uri)
            backupStatus = "Backup folder set."
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text("Video settings", color = Tokens.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        val t = tick // re-read prefs on change

        VSectionCard(Icons.Filled.PlayCircle, "Internal player") {
            SettingLabel("Custom skip button")
            ChipRow(
                options = listOf(15, 30, 60, 80, 90, 120).map { "${it}s" },
                selected = listOf(15, 30, 60, 80, 90, 120).indexOf(VideoPrefs.skipSeconds(context)),
                onPick = { i ->
                    VideoPrefs.putInt(context, "skip_seconds", listOf(15, 30, 60, 80, 90, 120)[i])
                    refresh()
                }
            )
            SettingLabel("Double-tap seek")
            ChipRow(
                options = listOf(5, 10, 15, 30).map { "${it}s" },
                selected = listOf(5, 10, 15, 30).indexOf(VideoPrefs.doubleTapSeconds(context)),
                onPick = { i ->
                    VideoPrefs.putInt(context, "doubletap_seconds", listOf(5, 10, 15, 30)[i])
                    refresh()
                }
            )
            SwitchRow("Resume where you left off", VideoPrefs.resumeEnabled(context)) {
                VideoPrefs.putBool(context, "resume_enabled", it)
                refresh()
            }
            SwitchRow("Autoplay next video in folder", VideoPrefs.autoplayNext(context)) {
                VideoPrefs.putBool(context, "autoplay_next", it)
                refresh()
            }
            SettingLabel("Default screen adjustment")
            ChipRow(
                options = listOf("Fit", "Fill", "Zoom"),
                selected = VideoPrefs.defaultAspect(context),
                onPick = { VideoPrefs.putInt(context, "default_aspect", it); refresh() }
            )
        }

        VSectionCard(Icons.Filled.Gesture, "Gestures") {
            SwitchRow("Swipe to seek", VideoPrefs.swipeSeek(context)) {
                VideoPrefs.putBool(context, "swipe_seek", it)
                refresh()
            }
            SwitchRow("Swipe brightness / volume", VideoPrefs.swipeBrightVol(context)) {
                VideoPrefs.putBool(context, "swipe_brightvol", it)
                refresh()
            }
        }

        VSectionCard(Icons.Filled.Memory, "Decoder") {
            SwitchRow(
                "Fast decoder (hardware decoding preferred)",
                VideoPrefs.hwDecoder(context)
            ) {
                VideoPrefs.putBool(context, "hw_decoder", it)
                refresh()
            }
            Text(
                "Off = software decoders first (slower, can help with odd files). Applies to newly opened videos.",
                color = Tokens.TextMuted, fontSize = 12.sp
            )
        }

        VSectionCard(Icons.Filled.Subtitles, "Subtitles") {
            SettingLabel("Text size")
            ChipRow(
                options = listOf(50, 75, 100, 125, 150, 200).map { "$it%" },
                selected = listOf(50, 75, 100, 125, 150, 200).indexOf(VideoPrefs.subSizePct(context)),
                onPick = { i ->
                    VideoPrefs.putInt(context, "sub_size_pct", listOf(50, 75, 100, 125, 150, 200)[i])
                    refresh()
                }
            )
            SettingLabel("Text colour")
            val colors = listOf(
                0xFFFFFFFF.toInt() to "White",
                0xFFFFFF00.toInt() to "Yellow",
                0xFF00FFFF.toInt() to "Cyan",
                0xFF000000.toInt() to "Black"
            )
            ChipRow(
                options = colors.map { it.second },
                selected = colors.indexOfFirst { it.first == VideoPrefs.subColor(context) },
                onPick = { i ->
                    VideoPrefs.putInt(context, "sub_color", colors[i].first)
                    refresh()
                }
            )
            SwitchRow("Background behind subtitles", VideoPrefs.subBg(context)) {
                VideoPrefs.putBool(context, "sub_bg", it)
                refresh()
            }
            SettingLabel("Font")
            ChipRow(
                options = listOf("Default", "Sans", "Serif", "Mono"),
                selected = VideoPrefs.subFont(context),
                onPick = { VideoPrefs.putInt(context, "sub_font", it); refresh() }
            )
            LangField("Preferred subtitle language (e.g. en, ja — blank = auto)", VideoPrefs.subLang(context)) {
                VideoPrefs.putString(context, "sub_lang", it)
            }
        }

        VSectionCard(Icons.Filled.Audiotrack, "Audio") {
            SettingLabel("Audio channels")
            ChipRow(
                options = listOf("Auto", "Stereo", "Mono"),
                selected = VideoPrefs.channelMode(context),
                onPick = { VideoPrefs.putInt(context, "channel_mode", it); refresh() }
            )
            Text(
                "Auto leaves the audio untouched. Stereo mixes down to 2 channels; Mono folds everything into one. Applies to newly opened videos.",
                color = Tokens.TextMuted, fontSize = 12.sp
            )
            LangField("Preferred audio language (e.g. ja, en — blank = auto)", VideoPrefs.audioLang(context)) {
                VideoPrefs.putString(context, "audio_lang", it)
            }
        }

        VSectionCard(Icons.Filled.Folder, "Library") {
            Text(
                "The video library rescans automatically every time you switch into video mode. Pick which folders appear — everything else stays hidden.",
                color = Tokens.TextMuted, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            val selected = VideoPrefs.selectedFolders(context)
            val all = VideoLibrary.allFolders
            if (all.isEmpty()) {
                Text("No video folders discovered yet.", color = Tokens.TextMuted, fontSize = 13.sp)
            } else {
                for (folder in all) {
                    val checked = selected == null || folder in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(Tokens.ThumbShape)
                            .clickable {
                                val cur = VideoPrefs.selectedFolders(context)
                                val next = if (cur == null) {
                                    // first narrowing: start from all, drop this one
                                    all.toSet() - folder
                                } else if (folder in cur) {
                                    cur - folder
                                } else {
                                    cur + folder
                                }
                                VideoPrefs.setSelectedFolders(
                                    context,
                                    if (next.size == all.size) null else next
                                )
                                onRescan()
                                refresh()
                            }
                            .padding(vertical = 8.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(Tokens.ChipShape)
                                .background(if (checked) Tokens.TextPrimary else Tokens.SurfaceHighest),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Icon(
                                    Icons.Filled.Check, contentDescription = null,
                                    tint = Tokens.Bg, modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                File(folder).name.ifBlank { folder },
                                color = Tokens.TextPrimary, fontSize = 14.sp, maxLines = 1
                            )
                            Text(folder, color = Tokens.TextMuted, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                if (selected != null) {
                    Spacer(Modifier.height(8.dp))
                    ActionButton("Show all folders") {
                        VideoPrefs.setSelectedFolders(context, null)
                        onRescan()
                        refresh()
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            ActionButton("Rescan now") { onRescan() }
        }

        VSectionCard(Icons.Filled.History, "History") {
            SwitchRow("Show History section", VideoPrefs.showHistory(context)) {
                VideoPrefs.putBool(context, "show_history", it)
                refresh()
            }
            ActionButton("Clear history") {
                store.clearHistory()
                Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
            }
        }

        VSectionCard(Icons.Filled.Settings, "Advanced") {
            ActionButton("Clear resume data") {
                store.clearResume()
                Toast.makeText(context, "Resume positions cleared", Toast.LENGTH_SHORT).show()
            }
            Text(
                "Removes every saved playback position. Videos will start from the beginning again.",
                color = Tokens.TextMuted, fontSize = 12.sp
            )
        }

        VSectionCard(Icons.Filled.CloudUpload, "Backup & restore") {
            Text(
                "The same app-data backup as the music settings: one file in your picked folder (a Drive folder works) covering both modes — playlists, favorites, IPTV lists, resume positions and settings.",
                color = Tokens.TextMuted, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            ActionButton("Choose backup folder") { pickTree.launch(null) }
            ActionButton("Back up app data") {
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
            }
            ActionButton("Restore app data") {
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
                            (context as? android.app.Activity)?.recreate()
                        } else {
                            backupStatus = outcome
                        }
                    }
                }
            }
            if (backupStatus.isNotEmpty()) {
                Text(backupStatus, color = Tokens.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun VSectionCard(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(Tokens.CardShape)
            .background(Tokens.Surface)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, color = Tokens.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(
        text, color = Tokens.TextSecondary, fontSize = 14.sp,
        modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Tokens.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ChipRow(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEachIndexed { i, label ->
            val isSel = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(Tokens.ButtonHeight)
                    .clip(CircleShape)
                    .background(if (isSel) Tokens.TextPrimary else Tokens.SurfaceHighest)
                    .clickable { onPick(i) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (isSel) Tokens.Bg else Tokens.TextSecondary,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, softWrap = false
                )
            }
        }
    }
}

@Composable
private fun ActionButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(Tokens.ButtonHeight)
            .clip(CircleShape)
            .background(Tokens.SurfaceHighest)
            .clickableScale { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Tokens.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun LangField(label: String, initial: String, onSet: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    SettingLabel(label)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .height(Tokens.ButtonHeight)
                .clip(CircleShape)
                .background(Tokens.TextPrimary)
                .clickableScale { onSet(value.trim()) }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Set", color = Tokens.Bg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}
