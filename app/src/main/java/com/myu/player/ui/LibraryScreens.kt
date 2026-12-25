package com.myu.player.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.Id3
import com.myu.player.core.Library
import com.myu.player.core.PlayerState
import com.myu.player.core.PlaylistStore
import com.myu.player.core.Track
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Actions the library screens can ask the activity to perform. */
class LibraryActions(
    /** Start a natural playback list; the third arg labels its source
     *  ("Tracks", an album/playlist name…) for the Up Next view. */
    val playQueue: (List<Track>, Int, String) -> Unit,
    val openFixer: (Track) -> Unit,
    /** "Play next": the tracks jump the UP NEXT user queue's front. */
    val playNext: (List<Track>) -> Unit = {},
    /** "Add to queue": the tracks append to the UP NEXT user queue. */
    val addToQueue: (List<Track>) -> Unit = {},
    val store: PlaylistStore,
    val favoritesChanged: () -> Unit,
    /** Track hidden via "Remove from library" (file kept on disk). */
    val onTrackHidden: (Track) -> Unit = {},
    /** Track's file deleted via "Delete file" (already gone from disk). */
    val onTrackDeleted: (Track) -> Unit = {},
    /** Batch remove: files already hidden via Library.hideTrack; the
     *  activity applies the auto-refresh/rescan ONCE for the batch. */
    val onTracksHidden: (List<Track>) -> Unit = { list -> list.forEach(onTrackHidden) },
    /** Batch delete: files already deleted via Library.deleteFile; the
     *  activity cleans favorites + queue per track, rescans once. */
    val onTracksDeleted: (List<Track>) -> Unit = { list -> list.forEach(onTrackDeleted) },
    /** Batch tag edit finished; the activity rescans once. */
    val onTracksEdited: () -> Unit = {}
)

/**
 * Multi-select state for a track list: long-press enters the mode,
 * taps toggle membership, back / the close button leaves it. Held per
 * tab so each list keeps its own selection.
 */
class SelectionState {
    var active by mutableStateOf(false)
    var selected by mutableStateOf<Set<String>>(emptySet())

    fun enter(path: String) {
        active = true
        selected = setOf(path)
    }

    fun toggle(path: String) {
        selected = if (path in selected) selected - path else selected + path
    }

    fun exit() {
        active = false
        selected = emptySet()
    }
}

// ---- Library UI state holders -------------------------------------------
// These live in MainActivity's composition (remembered in MusicApp,
// which is never disposed), NOT inside the tab composables. Before
// v0.3.7 the tab state was plain `remember` inside screens that the
// Now Playing switch — and the tab switch — DISPOSED, so every list
// scroll position reset to the top on return. Hoisting the
// LazyListState/LazyGridState (plus open-detail and selection) into
// these holders makes scroll survive both round-trips.

class TracksTabState {
    val listState = LazyListState()
    val selection = SelectionState()
    var query by mutableStateOf("")
    var favOnly by mutableStateOf(false)
}

class GroupTabState {
    var open by mutableStateOf<String?>(null)
    val gridState = LazyGridState()
    val detailState = LazyListState()
    val selection = SelectionState()
}

class PlaylistsTabState {
    var openName by mutableStateOf<String?>(null)
    val listState = LazyListState()
    val detailState = LazyListState()
    val selection = SelectionState()
}

/** One holder per Library tab, plus the selected tab itself. */
class LibraryUiState {
    var tab by mutableStateOf(0)
    val tracks = TracksTabState()
    val albums = GroupTabState()
    val artists = GroupTabState()
    val folders = GroupTabState()
    val playlists = PlaylistsTabState()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onLongClick: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val rowScope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var playlistPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(Tokens.CardShape)
            .background(
                when {
                    selected -> Tokens.SurfaceHighest
                    isCurrent -> Tokens.SurfaceHigh
                    else -> Tokens.Bg
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            // Selection checkbox: filled white circle + check when
            // picked, hollow ring otherwise — the app's monochrome
            // treatment, no new accent color.
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (selected) Tokens.TextPrimary else Tokens.Bg)
                    .border(
                        1.5.dp,
                        if (selected) Tokens.TextPrimary else Tokens.TextMuted,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        Icons.Filled.Check, contentDescription = "Selected",
                        tint = Tokens.Bg, modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        CoverImage(track, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = Tokens.TextPrimary,
                fontSize = 15.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
            Text(
                track.artist,
                color = Tokens.TextMuted, fontSize = 13.sp, maxLines = 1
            )
        }
        if (isCurrent && PlayerState.isPlaying) {
            Icon(
                Icons.Filled.PlayArrow, contentDescription = "Now playing",
                tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(formatTime(track.durationMs), color = Tokens.TextMuted, fontSize = 12.sp)
        if (!selectionMode) {
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(40.dp)) {
            Icon(
                if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) Tokens.TextPrimary else Tokens.TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = Tokens.TextMuted)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Play next") },
                    onClick = { menu = false; actions.playNext(listOf(track)) }
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    onClick = { menu = false; actions.addToQueue(listOf(track)) }
                )
                DropdownMenuItem(
                    text = { Text("Fix tags / lyrics / cover") },
                    onClick = { menu = false; actions.openFixer(track) }
                )
                DropdownMenuItem(
                    text = { Text("Add to playlist") },
                    onClick = { menu = false; playlistPicker = true }
                )
                DropdownMenuItem(
                    text = { Text("Remove from library") },
                    onClick = {
                        menu = false
                        Library.hideTrack(context, track)
                        actions.onTrackHidden(track)
                        android.widget.Toast.makeText(
                            context, "Removed from library — file kept on device",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Delete file", color = Tokens.Danger) },
                    onClick = { menu = false; confirmDelete = true }
                )
            }
        }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete file?") },
            text = {
                Text("Delete “${track.title}” from the device? This can't be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    rowScope.launch {
                        val deleted = withContext(Dispatchers.IO) {
                            Library.deleteFile(context, track)
                        }
                        if (deleted) {
                            // drop dead references: playlists keep no ghosts
                            val all = actions.store.playlists()
                            var changed = false
                            for (pl in all) {
                                if (pl.paths.remove(track.path)) changed = true
                            }
                            if (changed) actions.store.setPlaylists(all)
                            actions.onTrackDeleted(track)
                            android.widget.Toast.makeText(
                                context, "File deleted",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            android.widget.Toast.makeText(
                                context, "Couldn't delete the file",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }) { Text("Delete", color = Tokens.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
    if (playlistPicker) {
        val lists = actions.store.playlists()
        AlertDialog(
            onDismissRequest = { playlistPicker = false },
            title = { Text("Add to playlist") },
            text = {
                Column {
                    if (lists.isEmpty()) Text("No playlists yet — create one in the Playlists tab.")
                    lists.forEach { pl ->
                        TextButton(onClick = {
                            val all = actions.store.playlists()
                            all.find { it.name == pl.name }?.paths?.add(track.path)
                            actions.store.setPlaylists(all)
                            playlistPicker = false
                        }) { Text(pl.name) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPicker = false }) { Text("Close") }
            }
        )
    }
}

/** Header shown while selecting: close, count, select-all, clear. */
@Composable
private fun SelectionHeader(selection: SelectionState, shownPaths: List<String>) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { selection.exit() }) {
            Icon(
                Icons.Filled.Close, contentDescription = "Exit selection",
                tint = Tokens.TextPrimary
            )
        }
        Text(
            "${selection.selected.size} selected",
            color = Tokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { selection.selected = shownPaths.toSet() }) {
            Text("Select all", color = Tokens.TextPrimary)
        }
        TextButton(onClick = { selection.selected = emptySet() }) {
            Text("Clear", color = Tokens.TextMuted)
        }
    }
}

@Composable
private fun BatchAction(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier
            .clip(Tokens.ThumbShape)
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            icon, contentDescription = label,
            tint = if (enabled) Tokens.TextPrimary else Tokens.TextMuted,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label, fontSize = 11.sp, maxLines = 1,
            color = if (enabled) Tokens.TextPrimary else Tokens.TextMuted
        )
    }
}

/**
 * The batch action bar pinned under a list while selecting: Delete
 * (remove-from-library or delete-file, same two choices as the
 * per-track menu), Add to playlist, Favorite/Unfavorite, and Batch
 * edit (shared Artist / Album / cover via the Id3 writer, MP3 only).
 * Remove/delete run the activity's rescan ONCE for the whole batch.
 */
@Composable
private fun BatchBar(
    selection: SelectionState,
    favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit,
    actions: LibraryActions,
    shown: List<Track>
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // The selection acts in the order the tracks are SHOWN on screen
    // (sort order / group order), not raw library order — that is
    // what "Play next" inserting a block must respect.
    val selectedTracks = remember(selection.selected, shown) {
        shown.filter { it.path in selection.selected }
    }
    val count = selection.selected.size
    var deleteChoice by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var playlistPicker by remember { mutableStateOf(false) }
    var creatingPlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var editSheet by remember { mutableStateOf(false) }
    var editArtist by remember { mutableStateOf("") }
    var editAlbum by remember { mutableStateOf("") }
    var editCover by remember { mutableStateOf<ByteArray?>(null) }

    val pickCover = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.readBytes()
                    } catch (e: Exception) {
                        null
                    }
                }
                if (bytes != null) editCover = bytes
            }
        }
    }

    fun toast(msg: String) =
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()

    fun addToPlaylist(pl: PlaylistStore.Playlist, all: List<PlaylistStore.Playlist>) {
        var added = 0
        for (t in selectedTracks) {
            if (t.path !in pl.paths) {
                pl.paths.add(t.path)
                added++
            }
        }
        actions.store.setPlaylists(all)
        toast(if (added > 0) "Added $added to ${pl.name}" else "Already in ${pl.name}")
        selection.exit()
    }

    val allFav = count > 0 && selectedTracks.all { it.path in favorites }
    Row(
        Modifier
            .fillMaxWidth()
            .background(Tokens.Surface)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BatchAction(Modifier.weight(1f), Icons.Filled.SkipNext, "Next", count > 0) {
            actions.playNext(selectedTracks)
            selection.exit()
        }
        BatchAction(Modifier.weight(1f), Icons.Filled.Add, "Queue", count > 0) {
            actions.addToQueue(selectedTracks)
            selection.exit()
        }
        BatchAction(Modifier.weight(1f), Icons.Filled.Delete, "Delete", count > 0) {
            deleteChoice = true
        }
        BatchAction(Modifier.weight(1f), Icons.Filled.QueueMusic, "Playlist", count > 0) {
            playlistPicker = true
        }
        BatchAction(
            Modifier.weight(1f),
            if (allFav) Icons.Filled.FavoriteBorder else Icons.Filled.Favorite,
            if (allFav) "Unfavorite" else "Favorite",
            count > 0
        ) {
            val paths = selection.selected
            onFavorites(if (allFav) favorites - paths else favorites + paths)
            selection.exit()
        }
        BatchAction(Modifier.weight(1f), Icons.Filled.Edit, "Edit", count > 0) {
            editSheet = true
        }
    }

    if (deleteChoice) {
        AlertDialog(
            onDismissRequest = { deleteChoice = false },
            title = { Text("$count tracks selected") },
            text = {
                Column {
                    Text(
                        "Remove them from the library only, or delete the files themselves?",
                        color = Tokens.TextSecondary, fontSize = 14.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        deleteChoice = false
                        val sel = selectedTracks
                        sel.forEach { Library.hideTrack(context, it) }
                        actions.onTracksHidden(sel)
                        toast("Removed ${sel.size} from library")
                        selection.exit()
                    }) { Text("Remove from library", color = Tokens.TextPrimary) }
                    TextButton(onClick = {
                        deleteChoice = false
                        confirmDelete = true
                    }) { Text("Delete files…", color = Tokens.Danger) }
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteChoice = false }) { Text("Cancel") }
            }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete $count files?") },
            text = { Text("Delete $count files from the device? This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val sel = selectedTracks
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            sel.forEach { Library.deleteFile(context, it) }
                        }
                        // queue entries + favorites are cleaned by the
                        // activity callback, then one rescan for the batch
                        actions.onTracksDeleted(sel)
                        toast("Deleted ${sel.size} files")
                        selection.exit()
                    }
                }) { Text("Delete", color = Tokens.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
    if (playlistPicker) {
        val lists = actions.store.playlists()
        AlertDialog(
            onDismissRequest = { playlistPicker = false },
            title = { Text("Add $count tracks to…") },
            text = {
                Column {
                    if (lists.isEmpty()) Text("No playlists yet.")
                    lists.forEach { pl ->
                        TextButton(onClick = {
                            playlistPicker = false
                            addToPlaylist(pl, lists)
                        }) { Text(pl.name) }
                    }
                    TextButton(onClick = {
                        playlistPicker = false
                        creatingPlaylist = true
                    }) { Text("New playlist…") }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPicker = false }) { Text("Close") }
            }
        )
    }
    if (creatingPlaylist) {
        AlertDialog(
            onDismissRequest = { creatingPlaylist = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName, onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Name") }, singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newPlaylistName.trim()
                    if (name.isNotEmpty()) {
                        val all = actions.store.playlists()
                        if (all.none { it.name == name }) {
                            val pl = PlaylistStore.Playlist(name, mutableListOf())
                            addToPlaylist(pl, all + pl)
                        }
                    }
                    newPlaylistName = ""
                    creatingPlaylist = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { creatingPlaylist = false }) { Text("Cancel") }
            }
        )
    }
    if (editSheet) {
        AlertDialog(
            onDismissRequest = { editSheet = false },
            title = { Text("Edit $count tracks") },
            text = {
                Column {
                    Text(
                        "Only the fields you fill in are overwritten — blank keeps " +
                            "each track's own value. Applies to MP3 files only.",
                        color = Tokens.TextMuted, fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = editArtist, onValueChange = { editArtist = it },
                        label = { Text("Artist") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editAlbum, onValueChange = { editAlbum = it },
                        label = { Text("Album") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { pickCover.launch("image/*") }) {
                            Text("Choose cover image", color = Tokens.TextPrimary)
                        }
                        if (editCover != null) {
                            Icon(
                                Icons.Filled.Check, contentDescription = null,
                                tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Cover set", color = Tokens.TextSecondary, fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = editArtist.isNotBlank() || editAlbum.isNotBlank() || editCover != null,
                    onClick = {
                        editSheet = false
                        val sel = selectedTracks
                        val artist = editArtist.trim().ifBlank { null }
                        val album = editAlbum.trim().ifBlank { null }
                        val cover = editCover
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                var ok = 0
                                var skipped = 0
                                var failed = 0
                                for (t in sel) {
                                    if (!t.path.endsWith(".mp3", ignoreCase = true)) {
                                        skipped++
                                        continue
                                    }
                                    val done = Id3.write(
                                        File(t.path),
                                        artist = artist, album = album, cover = cover
                                    )
                                    if (done) ok++ else failed++
                                }
                                Triple(ok, skipped, failed)
                            }
                            sel.forEach { CoverCache.invalidate(it.path) }
                            actions.onTracksEdited()
                            val parts = mutableListOf("Edited ${res.first}")
                            if (res.second > 0) parts += "${res.second} skipped (not MP3)"
                            if (res.third > 0) parts += "${res.third} failed"
                            toast(parts.joinToString(" · "))
                            editArtist = ""
                            editAlbum = ""
                            editCover = null
                            selection.exit()
                        }
                    }
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { editSheet = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun TracksTab(
    actions: LibraryActions,
    favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit,
    state: TracksTabState
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val uiPrefs = remember {
        context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
    }
    // Query / favorites-only / selection / scroll live in the hoisted
    // state holder so they survive Now Playing and tab switches.
    var query by state::query
    var favOnly by state::favOnly
    // Sort choice: "title" (default) / "artist" / "recent" — persisted so
    // it survives restarts and rescans.
    var sort by remember { mutableStateOf(uiPrefs.getString("track_sort", "title") ?: "title") }
    var sortMenu by remember { mutableStateOf(false) }
    // Multi-select: long-press a row to enter, taps toggle, back exits.
    val selection = state.selection
    val listScope = rememberCoroutineScope()
    // Back clears selection first, then the search, before any tab pop
    // (the root handler in MainActivity owns the tab stack).
    BackHandler(enabled = selection.active || query.isNotEmpty()) {
        if (selection.active) selection.exit() else query = ""
    }
    val all = Library.tracks
    val filtered = all.filter {
        (!favOnly || favorites.contains(it.path)) &&
            (query.isBlank() || it.title.contains(query, true) || it.artist.contains(query, true))
    }
    val shown = when (sort) {
        "artist" -> filtered.sortedWith(
            compareBy({ it.artist.lowercase() }, { it.title.lowercase() })
        )
        "recent" -> filtered.sortedByDescending { it.modifiedMs }
        else -> filtered.sortedBy { it.title.lowercase() }
    }
    Column(Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionHeader(selection, shown.map { it.path })
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search your library", color = Tokens.TextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Tokens.TextMuted) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = {
                                query = ""
                                listScope.launch { state.listState.scrollToItem(0) }
                            }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Clear search",
                                    tint = Tokens.TextSecondary
                                )
                            }
                        }
                        IconButton(onClick = { favOnly = !favOnly }) {
                            Icon(
                                if (favOnly) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = "Favorites only",
                                tint = if (favOnly) Tokens.TextPrimary else Tokens.TextMuted
                            )
                        }
                    }
                },
                singleLine = true,
                shape = Tokens.SheetShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Tokens.Surface,
                    unfocusedContainerColor = Tokens.Surface,
                    focusedTextColor = Tokens.TextPrimary,
                    unfocusedTextColor = Tokens.TextPrimary,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Box {
                IconButton(
                    onClick = { sortMenu = true },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Tokens.Surface)
                ) {
                    Icon(
                        Icons.Filled.Sort, contentDescription = "Sort tracks",
                        tint = Tokens.TextPrimary, modifier = Modifier.size(22.dp)
                    )
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf(
                        "title" to "Title (A–Z)",
                        "artist" to "Artist",
                        "recent" to "Recently added"
                    ).forEach { (key, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            leadingIcon = {
                                if (sort == key) {
                                    Icon(
                                        Icons.Filled.Check, contentDescription = "Selected",
                                        tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onClick = {
                                sort = key
                                uiPrefs.edit().putString("track_sort", key).apply()
                                sortMenu = false
                            }
                        )
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(Tokens.SheetShape)
                .background(Tokens.TextPrimary)
                .clickable { if (shown.isNotEmpty()) actions.playQueue(shown.shuffled(), 0, "Tracks") }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Shuffle, contentDescription = null, tint = Tokens.Bg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                "Shuffle · ${shown.size} tracks",
                color = Tokens.Bg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Box(Modifier.weight(1f)) {
                EmptyState(
                    if (all.isEmpty()) {
                        // Copy follows the ACTUAL grant state (v0.5.4):
                        // after granting, this used to keep telling the
                        // user to grant access they already gave.
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) {
                            android.Manifest.permission.READ_MEDIA_AUDIO
                        } else {
                            android.Manifest.permission.READ_EXTERNAL_STORAGE
                        }
                        val granted = androidx.core.content.ContextCompat
                            .checkSelfPermission(ctx, perm) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            "No tracks found yet.\nAdd music to this device, then rescan in Settings."
                        } else {
                            "No tracks found yet.\nGrant audio access, then rescan in Settings."
                        }
                    }
                    else "Nothing matches."
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                state = state.listState,
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(shown, key = { it.path }) { track ->
                    TrackRow(
                        modifier = Modifier.animateItem(),
                        track = track,
                        isCurrent = PlayerState.current?.path == track.path,
                        isFavorite = favorites.contains(track.path),
                        onClick = {
                            if (selection.active) {
                                selection.toggle(track.path)
                            } else {
                                actions.playQueue(shown, shown.indexOf(track), "Tracks")
                            }
                        },
                        onToggleFavorite = {
                            val next = favorites.toMutableSet()
                            if (!next.add(track.path)) next.remove(track.path)
                            onFavorites(next)
                        },
                        actions = actions,
                        selectionMode = selection.active,
                        selected = track.path in selection.selected,
                        onLongClick = { if (!selection.active) selection.enter(track.path) }
                    )
                }
            }
        }
        if (selection.active) {
            BatchBar(selection, favorites, onFavorites, actions, shown)
        }
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Tokens.TextMuted, fontSize = 14.sp)
    }
}

@Composable
private fun GroupTab(
    groups: Map<String, List<Track>>,
    emptyText: String,
    actions: LibraryActions,
    favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit,
    state: GroupTabState
) {
    var open by state::open
    val selection = state.selection
    val current = open
    if (current != null) {
        val list = groups[current] ?: emptyList()
        BackHandler {
            if (selection.active) selection.exit() else open = null
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = {
                    selection.exit()
                    open = null
                })
            }
            if (selection.active) {
                SelectionHeader(selection, list.map { it.path })
            }
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (list.isNotEmpty()) CoverImage(list.first(), 56.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(current, color = Tokens.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    Text("${list.size} tracks", color = Tokens.TextMuted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                Modifier.weight(1f),
                state = state.detailState,
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(list, key = { it.path }) { track ->
                    TrackRow(
                        modifier = Modifier.animateItem(),
                        track = track,
                        isCurrent = PlayerState.current?.path == track.path,
                        isFavorite = favorites.contains(track.path),
                        onClick = {
                            if (selection.active) {
                                selection.toggle(track.path)
                            } else {
                                actions.playQueue(list, list.indexOf(track), current)
                            }
                        },
                        onToggleFavorite = {
                            val next = favorites.toMutableSet()
                            if (!next.add(track.path)) next.remove(track.path)
                            onFavorites(next)
                        },
                        actions = actions,
                        selectionMode = selection.active,
                        selected = track.path in selection.selected,
                        onLongClick = { if (!selection.active) selection.enter(track.path) }
                    )
                }
            }
            if (selection.active) {
                BatchBar(selection, favorites, onFavorites, actions, list)
            }
        }
        return
    }
    if (groups.isEmpty()) {
        EmptyState(emptyText)
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = state.gridState,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        gridItems(groups.entries.sortedBy { it.key.lowercase() }.toList(), key = { it.key }) { (name, list) ->
            Column(
                Modifier
                    .animateItem()
                    .clip(Tokens.CardShape)
                    .background(Tokens.Surface)
                    .clickable { open = name }
                    .padding(12.dp)
            ) {
                CoverImage(list.first(), 132.dp)
                Spacer(Modifier.height(12.dp))
                Text(name, color = Tokens.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("${list.size} tracks", color = Tokens.TextMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun AlbumsTab(
    actions: LibraryActions, favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit, state: GroupTabState
) = GroupTab(Library.tracks.groupBy { it.album }, "No albums yet.", actions, favorites, onFavorites, state)

@Composable
fun ArtistsTab(
    actions: LibraryActions, favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit, state: GroupTabState
) = GroupTab(Library.tracks.groupBy { it.artist }, "No artists yet.", actions, favorites, onFavorites, state)

@Composable
fun FoldersTab(
    actions: LibraryActions, favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit, state: GroupTabState
) = GroupTab(
    Library.tracks.groupBy { it.folder.ifBlank { it.folderPath } },
    "No folders yet.", actions, favorites, onFavorites, state
)

/** Decode a stored playlist cover (base64 JPEG) for display. */
@Composable
private fun rememberPlaylistCover(cover: String?): android.graphics.Bitmap? =
    remember(cover) {
        if (cover.isNullOrBlank()) {
            null
        } else {
            try {
                val bytes = android.util.Base64.decode(cover, android.util.Base64.DEFAULT)
                Library.decodeCoverSampled(bytes, 256)
            } catch (e: Exception) {
                null
            }
        }
    }

/** Centre-crop square, cap at 512px, JPEG -> base64 for storage. */
private fun encodePlaylistCover(src: android.graphics.Bitmap): String? {
    return try {
        val side = minOf(src.width, src.height)
        val cropped = android.graphics.Bitmap.createBitmap(
            src, (src.width - side) / 2, (src.height - side) / 2, side, side
        )
        val scaled = if (side > 512) {
            android.graphics.Bitmap.createScaledBitmap(cropped, 512, 512, true)
        } else {
            cropped
        }
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    } catch (e: Exception) {
        null
    }
}

/**
 * The playlist cover slot (52dp in the list): the chosen picture, or
 * the queue icon when none is set, with a small camera badge. Tap (or
 * long-press the row) opens add/change/remove.
 */
@Composable
private fun PlaylistCoverSlot(
    pl: PlaylistStore.Playlist,
    size: androidx.compose.ui.unit.Dp = 52.dp,
    onClick: () -> Unit
) {
    val bmp = rememberPlaylistCover(pl.cover)
    Box(Modifier.size(size)) {
        Box(
            Modifier
                .size(size)
                .clip(Tokens.ThumbShape)
                .background(Tokens.SurfaceHighest)
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Playlist cover",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size).clip(Tokens.ThumbShape)
                )
            } else {
                Icon(
                    Icons.Filled.QueueMusic, contentDescription = "Add playlist cover",
                    tint = Tokens.TextSecondary
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 4.dp, y = 4.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(Tokens.TextPrimary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.PhotoCamera, contentDescription = null,
                tint = Tokens.Bg, modifier = Modifier.size(12.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistsTab(
    actions: LibraryActions,
    favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit,
    state: PlaylistsTabState
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf(actions.store.playlists()) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var openName by state::openName
    val selection = state.selection
    val byPath = remember(Library.tracks) { Library.tracks.associateBy { it.path } }
    // Playlist whose cover is being added/changed/removed.
    var coverTarget by remember { mutableStateOf<String?>(null) }

    fun setCover(name: String, cover: String?) {
        val updated = lists.map {
            if (it.name == name) it.copy(cover = cover) else it
        }
        lists = updated
        actions.store.setPlaylists(updated)
    }

    val pickCover = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val target = coverTarget
        coverTarget = null
        if (uri != null && target != null) {
            scope.launch {
                val encoded = withContext(Dispatchers.IO) {
                    try {
                        val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
                        val bmp = bytes?.let { Library.decodeCoverSampled(it, 1024) }
                        bmp?.let { encodePlaylistCover(it) }
                    } catch (e: Exception) {
                        null
                    }
                }
                if (encoded != null) {
                    setCover(target, encoded)
                } else {
                    android.widget.Toast.makeText(
                        context, "Couldn't read that image",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }
    val takeCover = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        val target = coverTarget
        coverTarget = null
        if (bmp != null && target != null) {
            encodePlaylistCover(bmp)?.let { setCover(target, it) }
        }
    }

    @Composable
    fun CoverDialog() {
        val target = coverTarget ?: return
        val pl = lists.find { it.name == target } ?: return
        AlertDialog(
            onDismissRequest = { coverTarget = null },
            title = { Text("Playlist cover") },
            text = {
                Column {
                    TextButton(onClick = { pickCover.launch("image/*") }) {
                        Text("Choose from gallery", color = Tokens.TextPrimary)
                    }
                    TextButton(onClick = {
                        // Guard the camera intent (v0.5.4): with no
                        // camera app installed (ApkRunner), the bare
                        // TakePicturePreview launch fell through to
                        // Chrome and dumped the user out of the app.
                        // Resolve first; no camera = honest toast,
                        // stay in the dialog. External camera needs
                        // no CAMERA permission.
                        val intent = android.content.Intent(
                            android.provider.MediaStore.ACTION_IMAGE_CAPTURE
                        )
                        val resolved = context.packageManager
                            .resolveActivity(intent, 0)
                        // Reject browser fallthrough handlers by
                        // identity, not just existence (checker).
                        val pkg = resolved?.activityInfo?.packageName ?: ""
                        val isBrowser = pkg.contains("chrome") ||
                            pkg.contains("browser") ||
                            pkg == "android"
                        if (resolved == null || isBrowser) {
                            android.widget.Toast.makeText(
                                context,
                                "No camera app on this device",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            try {
                                takeCover.launch(null)
                            } catch (e: Exception) {
                                android.widget.Toast.makeText(
                                    context,
                                    "Couldn't open the camera",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }) {
                        Text("Take photo", color = Tokens.TextPrimary)
                    }
                    if (pl.cover != null) {
                        TextButton(onClick = {
                            setCover(target, null)
                            coverTarget = null
                        }) { Text("Remove cover", color = Tokens.Danger) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { coverTarget = null }) { Text("Cancel") }
            }
        )
    }

    val openList = lists.find { it.name == openName }
    if (openList != null) {
        val tracks = openList.paths.mapNotNull { byPath[it] }
        BackHandler {
            if (selection.active) selection.exit() else openName = null
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = {
                    selection.exit()
                    openName = null
                })
            }
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaylistCoverSlot(openList, 56.dp) { coverTarget = openList.name }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        openList.name, color = Tokens.TextPrimary, fontSize = 19.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2
                    )
                    Text(
                        "${tracks.size} tracks",
                        color = Tokens.TextMuted, fontSize = 13.sp
                    )
                }
            }
            if (selection.active) {
                SelectionHeader(selection, tracks.map { it.path })
            }
            if (tracks.isEmpty()) {
                EmptyState("Empty — add tracks from any list's ⋮ menu.")
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    state = state.detailState,
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(tracks, key = { it.path }) { track ->
                        TrackRow(
                            modifier = Modifier.animateItem(),
                            track = track,
                            isCurrent = PlayerState.current?.path == track.path,
                            isFavorite = favorites.contains(track.path),
                            onClick = {
                                if (selection.active) {
                                    selection.toggle(track.path)
                                } else {
                                    actions.playQueue(tracks, tracks.indexOf(track), openList.name)
                                }
                            },
                            onToggleFavorite = {
                                val next = favorites.toMutableSet()
                                if (!next.add(track.path)) next.remove(track.path)
                                onFavorites(next)
                            },
                            actions = actions,
                            selectionMode = selection.active,
                            selected = track.path in selection.selected,
                            onLongClick = { if (!selection.active) selection.enter(track.path) }
                        )
                    }
                }
            }
            if (selection.active) {
                BatchBar(selection, favorites, onFavorites, actions, tracks)
            }
        }
        CoverDialog()
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .clip(Tokens.SheetShape)
                .background(Tokens.SurfaceHigh)
                .clickable { creating = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text("New playlist", color = Tokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        if (lists.isEmpty()) {
            EmptyState("The playlists you create will be here.\nYours only — no recommendations.")
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = state.listState,
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(lists, key = { it.name }) { pl ->
                    Row(
                        Modifier
                            .animateItem()
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clip(Tokens.CardShape)
                            .background(Tokens.Surface)
                            .combinedClickable(
                                onClick = { openName = pl.name },
                                onLongClick = { coverTarget = pl.name }
                            )
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlaylistCoverSlot(pl) { coverTarget = pl.name }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, color = Tokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text("${pl.paths.size} tracks", color = Tokens.TextMuted, fontSize = 13.sp)
                        }
                        IconButton(onClick = {
                            lists = lists.filter { it.name != pl.name }
                            actions.store.setPlaylists(lists)
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete playlist", tint = Tokens.TextMuted)
                        }
                    }
                }
            }
        }
    }
    CoverDialog()
    if (creating) {
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    placeholder = { Text("Name") }, singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newName.trim()
                    if (name.isNotEmpty() && lists.none { it.name == name }) {
                        lists = lists + PlaylistStore.Playlist(name, mutableListOf())
                        actions.store.setPlaylists(lists)
                    }
                    newName = ""
                    creating = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { creating = false }) { Text("Cancel") }
            }
        )
    }
}
