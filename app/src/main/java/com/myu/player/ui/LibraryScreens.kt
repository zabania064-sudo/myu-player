package com.myu.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.Library
import com.myu.player.core.PlayerState
import com.myu.player.core.PlaylistStore
import com.myu.player.core.Track

/** Actions the library screens can ask the activity to perform. */
class LibraryActions(
    val playQueue: (List<Track>, Int) -> Unit,
    val openFixer: (Track) -> Unit,
    val store: PlaylistStore,
    val favoritesChanged: () -> Unit
)

@Composable
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    actions: LibraryActions
) {
    var menu by remember { mutableStateOf(false) }
    var playlistPicker by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverImage(track, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (isCurrent) Color.White else Color(0xFFE8E8E8),
                fontSize = 15.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1
            )
            Text(
                "${track.artist} · ${formatTime(track.durationMs)}",
                color = Color.Gray, fontSize = 12.sp, maxLines = 1
            )
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) Color.White else Color.Gray
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = Color.Gray)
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
            }
        }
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
    var query by remember { mutableStateOf("") }
    var favOnly by remember { mutableStateOf(false) }
    val all = Library.tracks
    val shown = all.filter {
        (!favOnly || favorites.contains(it.path)) &&
            (query.isBlank() || it.title.contains(query, true) || it.artist.contains(query, true))
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search tracks", color = Color.Gray) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Color.Gray) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF141416),
                    unfocusedContainerColor = Color(0xFF141416),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { favOnly = !favOnly }) {
                Icon(
                    if (favOnly) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Favorites only",
                    tint = if (favOnly) Color.White else Color.Gray
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { if (shown.isNotEmpty()) actions.playQueue(shown.shuffled(), 0) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Shuffle, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(10.dp))
            Text("Shuffle · ${shown.size} track(s)", color = Color.White, fontSize = 15.sp)
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (all.isEmpty()) "No tracks found yet.\nGrant audio access, then rescan in Settings."
                    else "Nothing matches.",
                    color = Color.Gray, fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.path }) { track ->
                    TrackRow(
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
            TextButton(onClick = { open = null }) { Text("‹ All", color = Color.White) }
            Text(
                current, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.path }) { track ->
                    TrackRow(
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
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(emptyText, color = Color.Gray, fontSize = 14.sp)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(groups.entries.sortedBy { it.key.lowercase() }.toList(), key = { it.key }) { (name, list) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { open = name }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverImage(list.first(), 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = Color.White, fontSize = 15.sp, maxLines = 1)
                    Text("${list.size} track(s)", color = Color.Gray, fontSize = 12.sp)
                }
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.Gray)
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
            TextButton(onClick = { openName = null }) { Text("‹ Playlists", color = Color.White) }
            Text(
                openList.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            if (tracks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Empty — add tracks from any list's ⋮ menu.", color = Color.Gray, fontSize = 14.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(tracks, key = { it.path }) { track ->
                        TrackRow(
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
        TextButton(onClick = { creating = true }) {
            Text("+ New playlist", color = Color.White, fontSize = 15.sp)
        }
        if (lists.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("The playlists you create will be here.\nYours only — no recommendations.", color = Color.Gray, fontSize = 14.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(lists, key = { it.name }) { pl ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { openName = pl.name }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, color = Color.White, fontSize = 15.sp)
                            Text("${pl.paths.size} track(s)", color = Color.Gray, fontSize = 12.sp)
                        }
                        TextButton(onClick = {
                            lists = lists.filter { it.name != pl.name }
                            actions.store.setPlaylists(lists)
                        }) { Text("Delete", color = Color.Gray) }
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
