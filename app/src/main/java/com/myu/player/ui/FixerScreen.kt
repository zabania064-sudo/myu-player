package com.myu.player.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.Id3
import com.myu.player.core.Library
import com.myu.player.core.Lookup
import com.myu.player.core.PlayerState
import com.myu.player.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The embed-fixer: everything here writes INTO the audio file itself —
 * title/artist/album, cover art, and lyrics in as many languages as the
 * file carries. Auto-lookup is a convenience; manual add/edit/delete is
 * the guarantee, because lookup can't find everything.
 */
@Composable
fun FixerScreen(track: Track, onBack: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember(track.path) { mutableStateOf(track.title) }
    var artist by remember(track.path) { mutableStateOf(track.artist) }
    var album by remember(track.path) { mutableStateOf(track.album) }
    var lyrics by remember(track.path) { mutableStateOf<List<Id3.Lyrics>?>(null) }
    var coverBytes by remember(track.path) { mutableStateOf<ByteArray?>(null) }
    var coverLoaded by remember(track.path) { mutableStateOf(false) }
    var removeCover by remember(track.path) { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Id3.Lyrics?>(null) }
    var adding by remember { mutableStateOf(false) }

    LaunchedEffect(track.path) {
        val tag = withContext(Dispatchers.IO) { Id3.read(File(track.path)) }
        lyrics = tag?.lyrics ?: emptyList()
        coverBytes = tag?.cover
        coverLoaded = true
        if (tag != null) {
            tag.title?.let { title = it }
            tag.artist?.let { artist = it }
            tag.album?.let { album = it }
        }
    }

    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.readBytes()
                    } catch (e: Exception) {
                        null
                    }
                }
                if (bytes != null) {
                    coverBytes = bytes
                    removeCover = false
                }
            }
        }
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun save() {
        busy = "Saving into the file…"
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                Id3.write(
                    File(track.path),
                    title = title.trim(),
                    artist = artist.trim(),
                    album = album.trim(),
                    lyrics = lyrics ?: emptyList(),
                    cover = if (removeCover) null else coverBytes,
                    removeCover = removeCover
                )
            }
            busy = ""
            if (ok) {
                CoverCache.invalidate(track.path)
                PlayerState.trackVersion++
                toast("Saved into ${track.fileName}")
                onSaved()
                onBack()
            } else {
                toast("Save failed — the file may be read-only or in a protected folder")
            }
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
        Text("Fix this file", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(track.fileName, color = Color.Gray, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))

        TagField("Title", title) { title = it }
        TagField("Artist", artist) { artist = it }
        TagField("Album", album) { album = it }

        Spacer(Modifier.height(18.dp))
        Text("Cover art", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Row {
            if (!removeCover && coverBytes != null) {
                CoverImage(track, 84.dp)
            } else {
                Box(
                    Modifier
                        .height(84.dp)
                        .fillMaxWidth(0.4f)
                        .background(Color(0xFF26262B))
                ) {
                    Text(
                        if (removeCover) "Removed" else "No cover",
                        color = Color.Gray, modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
        if (coverBytes != null && !removeCover) {
            Text("New cover picked — it replaces the old one on save.", color = Color.Gray, fontSize = 12.sp)
        }
        Row {
            OutlinedButton(onClick = { pickCover.launch("image/*") }) { Text("Pick from gallery") }
            Spacer(Modifier.padding(horizontal = 4.dp))
            OutlinedButton(onClick = {
                busy = "Looking up cover…"
                scope.launch {
                    val found = withContext(Dispatchers.IO) {
                        Lookup.cover(artist.trim(), title.trim())
                    }
                    busy = ""
                    if (found != null) {
                        coverBytes = found
                        removeCover = false
                        toast("Cover found — save to embed it")
                    } else {
                        toast("No cover found online — pick one from your gallery")
                    }
                }
            }) { Text("Auto-find") }
            Spacer(Modifier.padding(horizontal = 4.dp))
            OutlinedButton(onClick = { removeCover = true; coverBytes = null }) { Text("Remove") }
        }

        Spacer(Modifier.height(18.dp))
        Text("Lyrics in this file", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        val list = lyrics
        if (list == null) {
            Text("Loading…", color = Color.Gray)
        } else if (list.isEmpty()) {
            Text("None embedded yet.", color = Color.Gray, fontSize = 13.sp)
        } else {
            list.forEach { entry ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(lyricsLabel(entry), color = Color.White, fontSize = 14.sp)
                        Text(
                            entry.text.lines().firstOrNull() ?: "",
                            color = Color.Gray, fontSize = 12.sp, maxLines = 1
                        )
                    }
                    TextButton(onClick = { editing = entry }) { Text("Edit") }
                    TextButton(onClick = {
                        lyrics = list.filter { it !== entry }
                    }) { Text("Delete", color = Color(0xFFCC6666)) }
                }
            }
        }
        Row {
            OutlinedButton(onClick = { adding = true }) { Text("Add manually") }
            Spacer(Modifier.padding(horizontal = 4.dp))
            OutlinedButton(onClick = {
                busy = "Looking up lyrics…"
                scope.launch {
                    val found = withContext(Dispatchers.IO) {
                        Lookup.lyrics(artist.trim(), title.trim(), (track.durationMs / 1000).toInt())
                    }
                    busy = ""
                    if (found != null) {
                        val entry = Id3.Lyrics("eng", "", found)
                        lyrics = (lyrics ?: emptyList()) + entry
                        toast("Lyrics found — check them, then save")
                    } else {
                        toast("Not found online — that's what Add manually is for")
                    }
                }
            }) { Text("Auto-lookup") }
        }

        Spacer(Modifier.height(22.dp))
        Button(
            onClick = { save() },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Save into the file") }
        if (busy.isNotEmpty()) {
            Text(busy, color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Text(
            "Saving rewrites the file's tag in place. The song itself is never re-encoded.",
            color = Color.DarkGray, fontSize = 11.sp, modifier = Modifier.padding(vertical = 12.dp)
        )
    }

    if (adding) {
        LyricsEditor(
            initial = Id3.Lyrics("jpn", "", ""),
            onDismiss = { adding = false },
            onDone = { entry ->
                lyrics = (lyrics ?: emptyList()) + entry
                adding = false
            }
        )
    }
    editing?.let { entry ->
        LyricsEditor(
            initial = entry,
            onDismiss = { editing = null },
            onDone = { updated ->
                lyrics = (lyrics ?: emptyList()).map { if (it === entry) updated else it }
                editing = null
            }
        )
    }
}

@Composable
private fun TagField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color(0xFF141416),
            unfocusedContainerColor = Color(0xFF141416),
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedLabelColor = Color.White,
            unfocusedLabelColor = Color.Gray
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    )
}

@Composable
private fun LyricsEditor(
    initial: Id3.Lyrics,
    onDismiss: () -> Unit,
    onDone: (Id3.Lyrics) -> Unit
) {
    var lang by remember { mutableStateOf(initial.lang) }
    var desc by remember { mutableStateOf(initial.desc) }
    var text by remember { mutableStateOf(initial.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lyrics") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row {
                    listOf(
                        Triple("jpn", "", "Japanese"),
                        Triple("jpn", "Romaji", "Rōmaji"),
                        Triple("eng", "", "English")
                    ).forEach { (l, d, label) ->
                        TextButton(onClick = { lang = l; desc = d }) { Text(label) }
                    }
                }
                OutlinedTextField(
                    value = lang, onValueChange = { lang = it },
                    label = { Text("Language code (jpn / eng)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc, onValueChange = { desc = it },
                    label = { Text("Label (e.g. Romaji)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("Lyrics text") },
                    minLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (text.isNotBlank()) onDone(Id3.Lyrics(lang.trim().lowercase(), desc.trim(), text.trim()))
                else onDismiss()
            }) { Text("Done") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
