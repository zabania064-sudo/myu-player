package com.myu.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.Library
import com.myu.player.core.PlayerState
import com.myu.player.core.PlaylistStore
import com.myu.player.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Actions the library screens can ask the activity to perform. */
class LibraryActions(
    val playQueue: (List<Track>, Int) -> Unit,
    val openFixer: (Track) -> Unit,
    val store: PlaylistStore,
    val favoritesChanged: () -> Unit,
    /** Track hidden via "Remove from library" (file kept on disk). */
    val onTrackHidden: (Track) -> Unit = {},
    /** Track's file deleted via "Delete file" (already gone from disk). */
    val onTrackDeleted: (Track) -> Unit = {}
)

@Composable
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    actions: LibraryActions,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val rowScope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var playlistPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) Tokens.SurfaceHigh else Tokens.Bg)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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

@Composable
fun TracksTab(actions: LibraryActions, favorites: Set<String>, onFavorites: (Set<String>) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val uiPrefs = remember {
        context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
    }
    var query by remember { mutableStateOf("") }
    var favOnly by remember { mutableStateOf(false) }
    // Sort choice: "title" (default) / "artist" / "recent" — persisted so
    // it survives restarts and rescans.
    var sort by remember { mutableStateOf(uiPrefs.getString("track_sort", "title") ?: "title") }
    var sortMenu by remember { mutableStateOf(false) }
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
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search your library", color = Tokens.TextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Tokens.TextMuted) },
                trailingIcon = {
                    IconButton(onClick = { favOnly = !favOnly }) {
                        Icon(
                            if (favOnly) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = "Favorites only",
                            tint = if (favOnly) Tokens.TextPrimary else Tokens.TextMuted
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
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
                .clip(RoundedCornerShape(28.dp))
                .background(Tokens.TextPrimary)
                .clickable { if (shown.isNotEmpty()) actions.playQueue(shown.shuffled(), 0) }
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Shuffle, contentDescription = null, tint = Tokens.Bg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Shuffle · ${shown.size} tracks",
                color = Tokens.Bg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            EmptyState(
                if (all.isEmpty()) "No tracks found yet.\nGrant audio access, then rescan in Settings."
                else "Nothing matches."
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(shown, key = { it.path }) { track ->
                    TrackRow(
                        modifier = Modifier.animateItem(),
                        track = track,
                        isCurrent = PlayerState.current?.path == track.path,
                        isFavorite = favorites.contains(track.path),
                        onClick = { actions.playQueue(shown, shown.indexOf(track)) },
                        onToggleFavorite = {
                            val next = favorites.toMutableSet()
                            if (!next.add(track.path)) next.remove(track.path)
                            onFavorites(next)
                        },
                        actions = actions
                    )
                }
            }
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
    onFavorites: (Set<String>) -> Unit
) {
    var open by remember { mutableStateOf<String?>(null) }
    val current = open
    if (current != null) {
        val list = groups[current] ?: emptyList()
        Column(Modifier.fillMaxSize()) {
            TextButton(onClick = { open = null }) { Text("‹ All", color = Tokens.TextPrimary) }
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
            Spacer(Modifier.height(6.dp))
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(list, key = { it.path }) { track ->
                    TrackRow(
                        modifier = Modifier.animateItem(),
                        track = track,
                        isCurrent = PlayerState.current?.path == track.path,
                        isFavorite = favorites.contains(track.path),
                        onClick = { actions.playQueue(list, list.indexOf(track)) },
                        onToggleFavorite = {
                            val next = favorites.toMutableSet()
                            if (!next.add(track.path)) next.remove(track.path)
                            onFavorites(next)
                        },
                        actions = actions
                    )
                }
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
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                Spacer(Modifier.height(10.dp))
                Text(name, color = Tokens.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("${list.size} tracks", color = Tokens.TextMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun AlbumsTab(actions: LibraryActions, favorites: Set<String>, onFavorites: (Set<String>) -> Unit) =
    GroupTab(Library.tracks.groupBy { it.album }, "No albums yet.", actions, favorites, onFavorites)

@Composable
fun ArtistsTab(actions: LibraryActions, favorites: Set<String>, onFavorites: (Set<String>) -> Unit) =
    GroupTab(Library.tracks.groupBy { it.artist }, "No artists yet.", actions, favorites, onFavorites)

@Composable
fun FoldersTab(actions: LibraryActions, favorites: Set<String>, onFavorites: (Set<String>) -> Unit) =
    GroupTab(
        Library.tracks.groupBy { it.folder.ifBlank { it.folderPath } },
        "No folders yet.", actions, favorites, onFavorites
    )

@Composable
fun PlaylistsTab(actions: LibraryActions, favorites: Set<String>, onFavorites: (Set<String>) -> Unit) {
    var lists by remember { mutableStateOf(actions.store.playlists()) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var openName by remember { mutableStateOf<String?>(null) }
    val byPath = remember(Library.tracks) { Library.tracks.associateBy { it.path } }

    val openList = lists.find { it.name == openName }
    if (openList != null) {
        val tracks = openList.paths.mapNotNull { byPath[it] }
        Column(Modifier.fillMaxSize()) {
            TextButton(onClick = { openName = null }) { Text("‹ Playlists", color = Tokens.TextPrimary) }
            Text(
                openList.name, color = Tokens.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            if (tracks.isEmpty()) {
                EmptyState("Empty — add tracks from any list's ⋮ menu.")
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                    items(tracks, key = { it.path }) { track ->
                        TrackRow(
                            modifier = Modifier.animateItem(),
                            track = track,
                            isCurrent = PlayerState.current?.path == track.path,
                            isFavorite = favorites.contains(track.path),
                            onClick = { actions.playQueue(tracks, tracks.indexOf(track)) },
                            onToggleFavorite = {
                                val next = favorites.toMutableSet()
                                if (!next.add(track.path)) next.remove(track.path)
                                onFavorites(next)
                            },
                            actions = actions
                        )
                    }
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Tokens.SurfaceHigh)
                .clickable { creating = true }
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("New playlist", color = Tokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        if (lists.isEmpty()) {
            EmptyState("The playlists you create will be here.\nYours only — no recommendations.")
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(lists, key = { it.name }) { pl ->
                    Row(
                        Modifier
                            .animateItem()
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Tokens.Surface)
                            .clickable { openName = pl.name }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(52.dp)
                                .clip(Tokens.ThumbShape)
                                .background(Tokens.SurfaceHighest),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.QueueMusic, contentDescription = null, tint = Tokens.TextSecondary)
                        }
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
