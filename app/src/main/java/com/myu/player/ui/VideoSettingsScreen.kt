package com.myu.player.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.myu.player.core.Backup
import com.myu.player.core.VideoLibrary
import com.myu.player.core.VideoPrefs
import com.myu.player.core.VideoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Video settings, Settings-like (v0.5.1): the old section boxes and
 * pill chips are gone — a root list of icon rows with hairlines,
 * each opening a sub-page of choice/action/switch icon rows, the
 * same shape as the music Settings. Same settings, same order, same
 * colours. Back steps sub-page -> root -> previous screen, never
 * out of the app.
 */
private enum class VPage {
    ROOT, PLAYER, GESTURES, DECODER, SUBTITLES, AUDIO, LIBRARY, HISTORY,
    ADVANCED, BACKUP
}

@Composable
fun VideoSettingsScreen(onBack: () -> Unit, onRescan: () -> Unit) {
    var page by remember { mutableStateOf(VPage.ROOT) }
    BackHandler {
        if (page == VPage.ROOT) onBack() else page = VPage.ROOT
    }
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
    val t = tick // re-read prefs on change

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
            BackButton(onClick = {
                if (page == VPage.ROOT) onBack() else page = VPage.ROOT
            })
            Spacer(Modifier.width(12.dp))
            Text(
                when (page) {
                    VPage.ROOT -> "Video settings"
                    VPage.PLAYER -> "Internal player"
                    VPage.GESTURES -> "Gestures"
                    VPage.DECODER -> "Decoder"
                    VPage.SUBTITLES -> "Subtitles"
                    VPage.AUDIO -> "Audio"
                    VPage.LIBRARY -> "Library"
                    VPage.HISTORY -> "History"
                    VPage.ADVANCED -> "Advanced"
                    VPage.BACKUP -> "Backup & restore"
                },
                color = Tokens.TextPrimary,
                fontSize = if (page == VPage.ROOT) 26.sp else 22.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(12.dp))

        when (page) {
            VPage.ROOT -> {
                VSettingsRow(
                    Icons.Filled.PlayCircle, "Internal player",
                    "+${VideoPrefs.skipSeconds(context)}s skip · " +
                        listOf("Fit", "Fill", "Zoom")[VideoPrefs.defaultAspect(context)]
                ) { page = VPage.PLAYER }
                VSettingsRow(
                    Icons.Filled.Gesture, "Gestures",
                    "Swipe to seek / brightness / volume"
                ) { page = VPage.GESTURES }
                VSettingsRow(
                    Icons.Filled.Memory, "Decoder",
                    if (VideoPrefs.hwDecoder(context)) {
                        "Hardware decoding preferred"
                    } else {
                        "Software decoders first"
                    }
                ) { page = VPage.DECODER }
                VSettingsRow(
                    Icons.Filled.Subtitles, "Subtitles",
                    "${VideoPrefs.subSizePct(context)}% · " +
                        listOf("Default", "Sans", "Serif", "Mono")[VideoPrefs.subFont(context)] +
                        " font"
                ) { page = VPage.SUBTITLES }
                VSettingsRow(
                    Icons.Filled.Audiotrack, "Audio",
                    listOf("Auto", "Stereo", "Mono")[VideoPrefs.channelMode(context)] +
                        " channels"
                ) { page = VPage.AUDIO }
                VSettingsRow(
                    Icons.Filled.Folder, "Library",
                    "${VideoLibrary.videos.size} videos indexed"
                ) { page = VPage.LIBRARY }
                VSettingsRow(
                    Icons.Filled.History, "History",
                    if (VideoPrefs.showHistory(context)) "Shown" else "Hidden"
                ) { page = VPage.HISTORY }
                VSettingsRow(
                    Icons.Filled.Settings, "Advanced",
                    "Resume data"
                ) { page = VPage.ADVANCED }
                VSettingsRow(
                    Icons.Filled.CloudUpload, "Backup & restore",
                    if (Backup.savedTree(context) != null) "Folder set" else "No folder chosen"
                ) { page = VPage.BACKUP }
            }

            VPage.PLAYER -> {
                SettingLabel("Custom skip button")
                listOf(15, 30, 60, 80, 90, 120).forEach { sec ->
                    VChoiceRow("${sec}s", VideoPrefs.skipSeconds(context) == sec) {
                        VideoPrefs.putInt(context, "skip_seconds", sec)
                        refresh()
                    }
                }
                SettingLabel("Double-tap seek")
                listOf(5, 10, 15, 30).forEach { sec ->
                    VChoiceRow("${sec}s", VideoPrefs.doubleTapSeconds(context) == sec) {
                        VideoPrefs.putInt(context, "doubletap_seconds", sec)
                        refresh()
                    }
                }
                VSwitchRow("Resume where you left off", VideoPrefs.resumeEnabled(context)) {
                    VideoPrefs.putBool(context, "resume_enabled", it)
                    refresh()
                }
                VSwitchRow("Autoplay next video in folder", VideoPrefs.autoplayNext(context)) {
                    VideoPrefs.putBool(context, "autoplay_next", it)
                    refresh()
                }
                SettingLabel("Default screen adjustment")
                listOf("Fit", "Fill", "Zoom").forEachIndexed { i, label ->
                    VChoiceRow(label, VideoPrefs.defaultAspect(context) == i) {
                        VideoPrefs.putInt(context, "default_aspect", i)
                        refresh()
                    }
                }
            }

            VPage.GESTURES -> {
                VSwitchRow("Swipe to seek", VideoPrefs.swipeSeek(context)) {
                    VideoPrefs.putBool(context, "swipe_seek", it)
                    refresh()
                }
                VSwitchRow("Swipe brightness / volume", VideoPrefs.swipeBrightVol(context)) {
                    VideoPrefs.putBool(context, "swipe_brightvol", it)
                    refresh()
                }
            }

            VPage.DECODER -> {
                VSwitchRow(
                    "Fast decoder (hardware decoding preferred)",
                    VideoPrefs.hwDecoder(context)
                ) {
                    VideoPrefs.putBool(context, "hw_decoder", it)
                    refresh()
                }
                Text(
                    "Off = software decoders first (slower, can help with odd files). " +
                        "Applies to newly opened videos.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
                Text(
                    "AV1 note: this phone's Snapdragon 6 Gen 1 has no AV1 " +
                        "hardware decoder, so AV1 videos decode in software " +
                        "and can lag even at 720p. The player labels AV1 " +
                        "software decode, and prefers H.264 / H.265 / VP9 " +
                        "when a stream offers a choice — but an AV1-only " +
                        "file cannot be made hardware-fast.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            VPage.SUBTITLES -> {
                SettingLabel("Text size")
                listOf(50, 75, 100, 125, 150, 200).forEach { pct ->
                    VChoiceRow("$pct%", VideoPrefs.subSizePct(context) == pct) {
                        VideoPrefs.putInt(context, "sub_size_pct", pct)
                        refresh()
                    }
                }
                SettingLabel("Text colour")
                val colors = listOf(
                    0xFFFFFFFF.toInt() to "White",
                    0xFFFFFF00.toInt() to "Yellow",
                    0xFF00FFFF.toInt() to "Cyan",
                    0xFF000000.toInt() to "Black"
                )
                colors.forEach { (value, label) ->
                    VChoiceRow(label, VideoPrefs.subColor(context) == value) {
                        VideoPrefs.putInt(context, "sub_color", value)
                        refresh()
                    }
                }
                VSwitchRow("Background behind subtitles", VideoPrefs.subBg(context)) {
                    VideoPrefs.putBool(context, "sub_bg", it)
                    refresh()
                }
                SettingLabel("Font")
                listOf("Default", "Sans", "Serif", "Mono").forEachIndexed { i, label ->
                    VChoiceRow(label, VideoPrefs.subFont(context) == i) {
                        VideoPrefs.putInt(context, "sub_font", i)
                        refresh()
                    }
                }
                LangField("Preferred subtitle language (e.g. en, ja — blank = auto)", VideoPrefs.subLang(context)) {
                    VideoPrefs.putString(context, "sub_lang", it)
                }
                Text(
                    "Sync offset is per video: open the subtitle sheet in " +
                        "the player and nudge ±0.1s / ±0.5s. It is " +
                        "remembered for that video.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            VPage.AUDIO -> {
                SettingLabel("Audio channels")
                listOf("Auto", "Stereo", "Mono").forEachIndexed { i, label ->
                    VChoiceRow(label, VideoPrefs.channelMode(context) == i) {
                        VideoPrefs.putInt(context, "channel_mode", i)
                        refresh()
                    }
                }
                Text(
                    "Auto leaves the audio untouched. Stereo mixes down to 2 channels; Mono folds everything into one. Applies to newly opened videos.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
                LangField("Preferred audio language (e.g. ja, en — blank = auto)", VideoPrefs.audioLang(context)) {
                    VideoPrefs.putString(context, "audio_lang", it)
                }
            }

            VPage.LIBRARY -> {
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
                        Column {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Tokens.TouchTarget)
                                    .clip(Tokens.ChipShape)
                                    .clickable {
                                        val cur = VideoPrefs.selectedFolders(context)
                                        val next = if (cur == null) {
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
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.Folder, contentDescription = null,
                                    tint = Tokens.TextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        File(folder).name.ifBlank { folder },
                                        color = Tokens.TextPrimary, fontSize = 14.sp, maxLines = 1
                                    )
                                    Text(folder, color = Tokens.TextMuted, fontSize = 11.sp, maxLines = 1)
                                }
                                SelectedCheck(checked)
                            }
                            Hairline()
                        }
                    }
                    if (selected != null) {
                        VActionRow(Icons.Filled.Visibility, "Show all folders") {
                            VideoPrefs.setSelectedFolders(context, null)
                            onRescan()
                            refresh()
                        }
                    }
                }
                VActionRow(Icons.Filled.Refresh, "Rescan now") { onRescan() }
            }

            VPage.HISTORY -> {
                VSwitchRow("Show History section", VideoPrefs.showHistory(context)) {
                    VideoPrefs.putBool(context, "show_history", it)
                    refresh()
                }
                VActionRow(Icons.Filled.Delete, "Clear history") {
                    store.clearHistory()
                    Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
                }
            }

            VPage.ADVANCED -> {
                VActionRow(Icons.Filled.Delete, "Clear resume data") {
                    store.clearResume()
                    Toast.makeText(context, "Resume positions cleared", Toast.LENGTH_SHORT).show()
                }
                Text(
                    "Removes every saved playback position. Videos will start from the beginning again.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            VPage.BACKUP -> {
                Text(
                    "The same app-data backup as the music settings: one file in your picked folder (a Drive folder works) covering both modes — playlists, favorites, IPTV lists, resume positions and settings.",
                    color = Tokens.TextMuted, fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                VActionRow(Icons.Filled.FolderOpen, "Choose backup folder") {
                    pickTree.launch(null)
                }
                VActionRow(Icons.Filled.CloudUpload, "Back up app data") {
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
                VActionRow(Icons.Filled.CloudDownload, "Restore app data") {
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
                    Text(
                        backupStatus, color = Tokens.TextSecondary, fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** One root icon row: icon circle, label + status, chevron, hairline. */
@Composable
private fun VSettingsRow(
    icon: ImageVector,
    title: String,
    status: String,
    onClick: () -> Unit
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.TouchTarget)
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

/** Selectable label row with check + hairline (replaces pill chips). */
@Composable
private fun VChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.TouchTarget)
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

/** Action icon row with hairline (replaces full-width pill buttons). */
@Composable
private fun VActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.TouchTarget)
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
            Text(label, color = Tokens.TextPrimary, fontSize = 15.sp)
        }
        Hairline()
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(
        text, color = Tokens.TextSecondary, fontSize = 14.sp,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun VSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.TouchTarget)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = Tokens.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
        Hairline()
    }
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
                .size(Tokens.TouchTarget)
                .clip(CircleShape)
                .background(Tokens.TextPrimary)
                .clickableScale { onSet(value.trim()) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Check, contentDescription = "Set language",
                tint = Tokens.Bg, modifier = Modifier.size(22.dp)
            )
        }
    }
}
