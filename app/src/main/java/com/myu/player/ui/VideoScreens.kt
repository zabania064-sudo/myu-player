package com.myu.player.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.HistoryEntry
import com.myu.player.core.IptvChannel
import com.myu.player.core.IptvPlaylist
import com.myu.player.core.IptvStore
import com.myu.player.core.M3u
import com.myu.player.core.VideoFile
import com.myu.player.core.VideoLibrary
import com.myu.player.core.VideoPlaylist
import com.myu.player.core.VideoPrefs
import com.myu.player.core.VideoStore
import com.myu.player.core.VideoThumbs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hoisted video-home state (survives tab switches and mode flips). */
class VideoUiState {
    var tab by mutableStateOf(0)
    var openFolder by mutableStateOf<String?>(null)
    var openPlaylist by mutableStateOf<String?>(null)
    var showStreamForm by mutableStateOf(false)
    val videosList = LazyListState()
    val foldersList = LazyListState()
    val historyList = LazyListState()
    val iptvList = LazyListState()
}

class VideoActions(
    val playVideos: (List<VideoFile>, Int) -> Unit,
    val playChannels: (List<IptvChannel>, Int) -> Unit,
    val playNetwork: (url: String, title: String, headers: Map<String, String>, userAgent: String?, subUrl: String?, subLabel: String?) -> Unit,
    val playSingle: (url: String, title: String, subline: String) -> Unit
)

/** Async video thumbnail with crossfade — same feel as music covers.
 *  Loading is pipelined inside VideoThumbs (disk cache + a bounded,
 *  cancellable extraction gate), so scrolling never queues an
 *  extraction storm the way the old per-row IO launches did. */
@Composable
fun VideoThumb(path: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bmp by remember(path) { mutableStateOf(VideoThumbs.get(path)) }
    LaunchedEffect(path) {
        if (bmp == null) {
            bmp = VideoThumbs.load(context, path)
        }
    }
    Box(
        modifier
            .clip(Tokens.ThumbShape)
            .background(Tokens.SurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(targetState = bmp, animationSpec = tween(Tokens.AnimMedMs), label = "vthumb") { b ->
            if (b != null) {
                Image(
                    bitmap = b.asImageBitmap(), contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Movie, contentDescription = null,
                        tint = Tokens.TextMuted, modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

private object LogoCache {
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Bitmap>
        ): Boolean = size > 48
    }

    fun get(url: String): Bitmap? = synchronized(lock) { cache[url] }
    fun load(url: String): Bitmap? {
        get(url)?.let { return it }
        val bmp = try {
            val bytes = java.net.URL(url).openConnection().apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Music/0.4.2 (Myu Player)")
            }.getInputStream().use { it.readBytes() }
            VideoThumbs.decodeSampled(bytes)
        } catch (e: Exception) {
            null
        }
        if (bmp != null) synchronized(lock) { cache[url] = bmp }
        return bmp
    }
}

@Composable
private fun ChannelLogo(url: String) {
    var bmp by remember(url) { mutableStateOf(LogoCache.get(url)) }
    LaunchedEffect(url) {
        if (bmp == null && url.isNotBlank()) {
            bmp = withContext(Dispatchers.IO) { LogoCache.load(url) }
        }
    }
    Box(
        Modifier
            .size(44.dp)
            .clip(Tokens.ChipShape)
            .background(Tokens.SurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!.asImageBitmap(), contentDescription = null,
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Filled.LiveTv, contentDescription = null, tint = Tokens.TextMuted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun VideoHome(
    ui: VideoUiState,
    actions: VideoActions,
    videoStore: VideoStore,
    iptvStore: IptvStore,
    scanVersion: Int,
    scanned: Boolean,
    refreshKey: Int = 0,
    onSwitchToMusic: () -> Unit,
    onOpenSettings: () -> Unit,
    onTabChange: (Int) -> Unit = { ui.tab = it }
) {
    val context = LocalContext.current
    val showHistory = VideoPrefs.showHistory(context)
    val tabs = mutableListOf("Videos", "Folders", "Playlists")
    if (showHistory) tabs.add("History")
    tabs.add("IPTV")
    var tab by ui::tab
    if (tab > tabs.size - 1) tab = tabs.size - 1

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 16.dp, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Video", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${VideoLibrary.videos.size} videos · built by Myu 🔷",
                    color = Tokens.TextMuted, fontSize = 12.sp
                )
            }
            // Mode switch back to music (symmetric with the music header).
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Tokens.SurfaceHigh)
                    .clickableScale { onSwitchToMusic() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.MusicNote, contentDescription = "Switch to music",
                    tint = Color.White, modifier = Modifier.size(21.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Tokens.SurfaceHigh)
                    .clickableScale { onOpenSettings() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Settings, contentDescription = "Video settings",
                    tint = Color.White, modifier = Modifier.size(21.dp)
                )
            }
        }
        ScrollableTabRow(
            selectedTabIndex = tab,
            containerColor = Color.Black,
            contentColor = Color.White,
            edgePadding = 8.dp,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(positions[tab]),
                    color = Color.White
                )
            },
            divider = { }
        ) {
            val icons = listOf(
                Icons.Filled.Movie, Icons.Filled.Folder, Icons.Filled.PlaylistPlay,
                Icons.Filled.History, Icons.Filled.LiveTv
            )
            tabs.forEachIndexed { i, name ->
                val icon = when (name) {
                    "Videos" -> icons[0]
                    "Folders" -> icons[1]
                    "Playlists" -> icons[2]
                    "History" -> icons[3]
                    else -> icons[4]
                }
                Tab(
                    selected = tab == i,
                    onClick = { onTabChange(i) },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                icon, contentDescription = null,
                                tint = if (tab == i) Color.White else Tokens.TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                name, fontSize = 13.sp, softWrap = false, maxLines = 1,
                                color = if (tab == i) Color.White else Tokens.TextMuted
                            )
                        }
                    }
                )
            }
        }
        Box(Modifier.weight(1f)) {
            val v = scanVersion
            when (tabs[tab]) {
                "Videos" -> VideosTab(ui, actions, videoStore, scanned, refreshKey)
                "Folders" -> VideoFoldersTab(ui, actions, videoStore, refreshKey)
                "Playlists" -> VideoPlaylistsTab(ui, actions, videoStore, refreshKey)
                "History" -> HistoryTab(ui, actions, videoStore, refreshKey)
                else -> IptvTab(ui, actions, iptvStore)
            }
        }
    }
}

// ---- Videos ---------------------------------------------------------------

/**
 * Resume positions as one snapshot map for list rendering (v0.4.2).
 * v0.4.1 wrapped each LazyColumn in key(refreshKey) to pick up the
 * player's writes: every ON_RESUME disposed the WHOLE list — scroll
 * state, row compositions and every thumbnail effect restarted, which
 * read as a stutter/hang on return. Now the map is re-read (off the
 * main thread) when refreshKey bumps and rows simply look their value
 * up; the list itself is never torn down, and only rows whose value
 * actually changed recompose. The first read is synchronous so the
 * lines are correct on the very first frame (the store file is tiny).
 */
@Composable
private fun rememberResumeMap(
    videoStore: VideoStore,
    refreshKey: Int
): Map<String, Long> {
    var map by remember { mutableStateOf(videoStore.resumeMap()) }
    LaunchedEffect(refreshKey) {
        map = withContext(Dispatchers.IO) { videoStore.resumeMap() }
    }
    return map
}

@Composable
private fun VideosTab(
    ui: VideoUiState,
    actions: VideoActions,
    videoStore: VideoStore,
    scanned: Boolean,
    refreshKey: Int = 0
) {
    var query by remember { mutableStateOf("") }
    val searchScope = rememberCoroutineScope()
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    var sortMode by remember { mutableStateOf(0) } // 0 title, 1 recent, 2 duration
    var sortMenu by remember { mutableStateOf(false) }
    val all = VideoLibrary.videos
    val filtered = remember(query, sortMode, all) {
        var list = if (query.isBlank()) all else all.filter {
            it.title.contains(query, ignoreCase = true) || it.folder.contains(query, ignoreCase = true)
        }
        list = when (sortMode) {
            1 -> list.sortedByDescending { it.addedSec }
            2 -> list.sortedByDescending { it.durationMs }
            else -> list
        }
        list
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(Tokens.SurfaceHigh)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = Tokens.TextMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Tokens.TextPrimary, fontSize = 14.sp),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text("Search videos", color = Tokens.TextMuted, fontSize = 14.sp)
                        }
                        inner()
                    }
                )
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            query = ""
                            searchScope.launch { ui.videosList.scrollToItem(0) }
                        },
                        modifier = Modifier.size(Tokens.TouchTarget)
                    ) {
                        Icon(
                            Icons.Filled.Close, contentDescription = "Clear search",
                            tint = Tokens.TextSecondary, modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Box {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Tokens.SurfaceHigh)
                        .clickableScale { sortMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Sort, contentDescription = "Sort", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf("Title", "Recently added", "Duration").forEachIndexed { i, label ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { sortMode = i; sortMenu = false }
                        )
                    }
                }
            }
        }
        if (!scanned) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Scanning your videos…", color = Color.Gray)
            }
            return
        }
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (all.isEmpty()) "No videos found.\nCheck the folder filter in Video settings."
                    else "Nothing matches that search.",
                    color = Tokens.TextMuted, fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            return
        }
        // Resume lines come from a snapshot map refreshed on
        // ON_RESUME (rememberResumeMap) — the list is NOT torn down
        // and rebuilt the way the v0.4.1 key(refreshKey) wrap did.
        val resumeMap = rememberResumeMap(videoStore, refreshKey)
        LazyColumn(
            Modifier.fillMaxSize(),
            state = ui.videosList,
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(filtered, key = { it.path }) { video ->
                VideoRow(
                    video = video,
                    resumePos = resumeMap[video.path] ?: 0L,
                    resumeVersion = refreshKey,
                    videoStore = videoStore,
                    onClick = { actions.playVideos(filtered, filtered.indexOf(video)) }
                )
            }
        }
    }
}

@Composable
private fun VideoRow(
    video: VideoFile,
    resumePos: Long,
    resumeVersion: Int = 0,
    videoStore: VideoStore,
    onClick: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    var playlistPicker by remember { mutableStateOf(false) }
    // "Reset resume position" writes to the store, but the row renders
    // from the parent's snapshot map — hide the line locally until the
    // next map refresh (keyed on resumeVersion) takes over.
    var resumeCleared by remember(video.path, resumeVersion) { mutableStateOf(false) }
    val shownResume = if (resumeCleared) 0L else resumePos
    val context = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(Tokens.CardShape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            VideoThumb(
                video.path,
                Modifier
                    .width(104.dp)
                    .aspectRatio(16f / 9f)
            )
            // Watched-progress line (fix #6): a thin line along the
            // thumbnail's bottom edge — faint track across the full
            // width, solid white for the watched fraction. Hidden for
            // unwatched videos and for finished ones (>= 95% counts
            // as finished; the store clears those bookmarks anyway).
            if (shownResume > 0 && video.durationMs > 0) {
                val frac = shownResume.toFloat() / video.durationMs
                if (frac < 0.95f) {
                    Box(
                        Modifier
                            .width(104.dp)
                            .aspectRatio(16f / 9f),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color.White.copy(alpha = 0.18f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(frac.coerceIn(0f, 1f))
                                    .height(3.dp)
                                    .background(Color.White)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                video.title, color = Tokens.TextPrimary, fontSize = 15.sp,
                fontWeight = FontWeight.Medium, maxLines = 2
            )
            val subline = remember(video) {
                val bits = mutableListOf<String>()
                if (video.folder.isNotBlank()) bits.add(video.folder)
                if (video.durationMs > 0) bits.add(formatTime(video.durationMs))
                if (video.width > 0) bits.add("${video.width}×${video.height}")
                bits.joinToString(" · ")
            }
            Text(
                subline, color = Tokens.TextMuted, fontSize = 12.sp, maxLines = 1
            )
            if (shownResume > 0) {
                Text(
                    "Resume at ${formatTime(shownResume)}",
                    color = Tokens.TextSecondary, fontSize = 12.sp
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = Tokens.TextSecondary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Play") },
                    onClick = { menu = false; onClick() }
                )
                DropdownMenuItem(
                    text = { Text("Add to playlist") },
                    onClick = { menu = false; playlistPicker = true }
                )
                if (shownResume > 0) {
                    DropdownMenuItem(
                        text = { Text("Reset resume position") },
                        onClick = {
                            menu = false
                            videoStore.setResume(video.path, 0, 0)
                            resumeCleared = true
                        }
                    )
                }
            }
        }
    }
    if (playlistPicker) {
        PlaylistPickerDialog(
            videoStore = videoStore,
            video = video,
            onDismiss = { playlistPicker = false }
        )
    }
}

@Composable
private fun PlaylistPickerDialog(
    videoStore: VideoStore,
    video: VideoFile,
    onDismiss: () -> Unit
) {
    var lists by remember { mutableStateOf(videoStore.playlists()) }
    var newName by remember { mutableStateOf("") }
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column {
                for (pl in lists) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(Tokens.ThumbShape)
                            .clickable {
                                val updated = lists.map {
                                    if (it.name == pl.name) {
                                        VideoPlaylist(it.name, (it.paths + video.path).distinct().toMutableList())
                                    } else it
                                }
                                videoStore.setPlaylists(updated)
                                android.widget.Toast.makeText(
                                    context, "Added to ${pl.name}", android.widget.Toast.LENGTH_SHORT
                                ).show()
                                onDismiss()
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.PlaylistPlay, contentDescription = null, tint = Tokens.TextSecondary)
                        Spacer(Modifier.width(12.dp))
                        Text(pl.name, color = Tokens.TextPrimary, fontSize = 15.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (newName.isNotBlank()) {
                        val updated = lists + VideoPlaylist(newName.trim(), mutableListOf(video.path))
                        videoStore.setPlaylists(updated)
                        lists = updated
                        newName = ""
                        onDismiss()
                    }
                }
            ) { Text("Create + add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// ---- Folders ---------------------------------------------------------------

@Composable
private fun VideoFoldersTab(
    ui: VideoUiState,
    actions: VideoActions,
    videoStore: VideoStore,
    refreshKey: Int = 0
) {
    val open = ui.openFolder
    if (open != null) {
        BackHandler { ui.openFolder = null }
        val inFolder = VideoLibrary.videos.filter { it.folderPath == open }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { ui.openFolder = null })
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        File(open).name.ifBlank { open }, color = Tokens.TextPrimary,
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1
                    )
                    Text("${inFolder.size} videos", color = Tokens.TextMuted, fontSize = 12.sp)
                }
            }
            val resumeMap = rememberResumeMap(videoStore, refreshKey)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(inFolder, key = { it.path }) { video ->
                    VideoRow(
                        video = video,
                        resumePos = resumeMap[video.path] ?: 0L,
                        resumeVersion = refreshKey,
                        videoStore = videoStore,
                        onClick = { actions.playVideos(inFolder, inFolder.indexOf(video)) }
                    )
                }
            }
        }
        return
    }
    val folders = remember(VideoLibrary.videos) {
        VideoLibrary.videos.groupBy { it.folderPath }.toList().sortedBy { it.first.lowercase() }
    }
    if (folders.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No video folders found.", color = Tokens.TextMuted, fontSize = 14.sp)
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = ui.foldersList,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(folders, key = { it.first }) { (path, list) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(Tokens.CardShape)
                    .background(Tokens.Surface)
                    .clickable { ui.openFolder = path }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Folder, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        File(path).name.ifBlank { path }, color = Tokens.TextPrimary,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1
                    )
                    Text(path, color = Tokens.TextMuted, fontSize = 11.sp, maxLines = 1)
                    Text("${list.size} videos", color = Tokens.TextSecondary, fontSize = 12.sp)
                }
            }
        }
    }
}

// ---- Playlists -------------------------------------------------------------

@Composable
private fun VideoPlaylistsTab(
    ui: VideoUiState,
    actions: VideoActions,
    videoStore: VideoStore,
    refreshKey: Int = 0
) {
    val context = LocalContext.current
    var lists by remember { mutableStateOf(videoStore.playlists()) }
    var newName by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    val open = ui.openPlaylist

    if (open != null) {
        BackHandler { ui.openPlaylist = null }
        val pl = lists.firstOrNull { it.name == open }
        val byPath = VideoLibrary.videos.associateBy { it.path }
        val items = pl?.paths?.mapNotNull { byPath[it] } ?: emptyList()
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { ui.openPlaylist = null })
                Spacer(Modifier.width(8.dp))
                Text(
                    open, color = Tokens.TextPrimary, fontSize = 18.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    val updated = lists.filter { it.name != open }
                    videoStore.setPlaylists(updated)
                    lists = updated
                    ui.openPlaylist = null
                }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete playlist", tint = Tokens.Danger)
                }
            }
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No videos in this playlist yet.", color = Tokens.TextMuted, fontSize = 14.sp)
                }
            } else {
                val resumeMap = rememberResumeMap(videoStore, refreshKey)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(items, key = { it.path }) { video ->
                        VideoRow(
                            video = video,
                            resumePos = resumeMap[video.path] ?: 0L,
                            resumeVersion = refreshKey,
                            videoStore = videoStore,
                            onClick = { actions.playVideos(items, items.indexOf(video)) }
                        )
                    }
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .padding(16.dp)
                .height(Tokens.ButtonHeight)
                .clip(CircleShape)
                .background(Tokens.TextPrimary)
                .clickableScale { showCreate = true }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = Tokens.Bg, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("New playlist", color = Tokens.Bg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (lists.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No video playlists yet.\nAdd videos from the Videos tab (⋮ → Add to playlist).",
                    color = Tokens.TextMuted, fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp)) {
                items(lists, key = { it.name }) { pl ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(Tokens.CardShape)
                            .background(Tokens.Surface)
                            .clickable { ui.openPlaylist = pl.name }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.PlaylistPlay, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, color = Tokens.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text("${pl.paths.size} videos", color = Tokens.TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank() && lists.none { it.name == newName.trim() }) {
                        val updated = lists + VideoPlaylist(newName.trim(), mutableListOf())
                        videoStore.setPlaylists(updated)
                        lists = updated
                    }
                    newName = ""
                    showCreate = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }
}

// ---- History ---------------------------------------------------------------

@Composable
private fun HistoryTab(
    ui: VideoUiState,
    actions: VideoActions,
    videoStore: VideoStore,
    refreshKey: Int = 0
) {
    var history by remember { mutableStateOf(videoStore.history()) }
    // Re-read on every return to the app (fix #5): the player writes
    // history from its own activity, so this tab must not sit on the
    // snapshot it took when it was first composed.
    LaunchedEffect(refreshKey) {
        history = videoStore.history()
    }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${history.size} watched", color = Tokens.TextMuted, fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            // "Hide all" (Grimm, v0.4.2): a first-class button in the
            // tab itself — one tap hides EVERY history entry in one
            // go (same store effect as clear-all: the list is empty
            // afterwards). Always visible; dimmed when there's
            // nothing to hide. Per-item remove stays in each row.
            val hasHistory = history.isNotEmpty()
            Box(
                Modifier
                    .height(Tokens.ButtonHeight)
                    .clip(CircleShape)
                    .background(Tokens.SurfaceHighest)
                    .then(
                        if (hasHistory) {
                            Modifier.clickableScale {
                                videoStore.clearHistory()
                                history = emptyList()
                            }
                        } else Modifier
                    )
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.VisibilityOff, contentDescription = "Hide all history",
                        tint = if (hasHistory) Tokens.TextPrimary else Tokens.TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Hide all", fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        color = if (hasHistory) Tokens.TextPrimary else Tokens.TextMuted
                    )
                }
            }
        }
        if (history.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing watched yet.", color = Tokens.TextMuted, fontSize = 14.sp)
            }
            return
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = ui.historyList,
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(history, key = { it.key + it.ts }) { e ->
                HistoryRow(e, actions)
            }
        }
    }
}

@Composable
private fun HistoryRow(e: HistoryEntry, actions: VideoActions) {
    val context = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(Tokens.CardShape)
            .clickable {
                if (e.isStream) {
                    actions.playSingle(e.key, e.title, e.subtitle)
                } else {
                    val list = VideoLibrary.videos
                    val idx = list.indexOfFirst { it.path == e.key }
                    if (idx >= 0) {
                        actions.playVideos(list, idx)
                    } else if (File(e.key).exists()) {
                        actions.playSingle(e.key, e.title, e.subtitle)
                    } else {
                        android.widget.Toast.makeText(
                            context, "That file is gone.", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (e.isStream) {
            Box(
                Modifier
                    .width(104.dp)
                    .aspectRatio(16f / 9f)
                    .clip(Tokens.ThumbShape)
                    .background(Tokens.SurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.LiveTv, contentDescription = null, tint = Tokens.TextMuted)
            }
        } else {
            VideoThumb(e.key, Modifier.width(104.dp).aspectRatio(16f / 9f))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title, color = Tokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2)
            val whenText = remember(e.ts) { relativeTime(e.ts) }
            val bits = mutableListOf<String>()
            if (e.subtitle.isNotBlank()) bits.add(e.subtitle)
            bits.add(whenText)
            if (e.durMs > 0 && e.posMs > 0) {
                bits.add("left at ${formatTime(e.posMs)}")
            }
            Text(bits.joinToString(" · "), color = Tokens.TextMuted, fontSize = 12.sp, maxLines = 1)
        }
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Tokens.TextSecondary)
    }
}

private fun relativeTime(ts: Long): String {
    val diff = System.currentTimeMillis() - ts
    val mins = diff / 60_000
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "${mins}m ago"
        mins < 60 * 24 -> "${mins / 60}h ago"
        else -> "${mins / (60 * 24)}d ago"
    }
}

// ---- IPTV ------------------------------------------------------------------

@Composable
private fun IptvTab(
    ui: VideoUiState,
    actions: VideoActions,
    iptvStore: IptvStore
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf(iptvStore.playlists()) }
    var favorites by remember { mutableStateOf(iptvStore.favorites()) }
    var selectedName by remember { mutableStateOf(playlists.firstOrNull()?.name) }
    var group by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    BackHandler(enabled = query.isNotEmpty() || group != null) {
        if (query.isNotEmpty()) query = "" else group = null
    }
    var showAdd by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            busy = "Importing playlist…"
            scope.launch {
                val parsed = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (e: Exception) {
                    }
                    try {
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText() ?: ""
                        M3u.parse(text)
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
                busy = ""
                if (parsed.isEmpty()) {
                    android.widget.Toast.makeText(
                        context, "No channels found in that file.", android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    val name = "Playlist ${playlists.size + 1}"
                    val pl = IptvPlaylist(name, uri.toString(), true, parsed)
                    val updated = playlists + pl
                    iptvStore.setPlaylists(updated)
                    playlists = updated
                    selectedName = name
                }
            }
        }
    }

    if (ui.showStreamForm) {
        BackHandler { ui.showStreamForm = false }
        NetworkStreamForm(
            onBack = { ui.showStreamForm = false },
            onPlay = { url, title, headers, ua, subUrl, subLabel ->
                ui.showStreamForm = false
                actions.playNetwork(url, title, headers, ua, subUrl, subLabel)
            }
        )
        return
    }

    fun refreshPlaylist(pl: IptvPlaylist) {
        busy = "Refreshing ${pl.name}…"
        scope.launch {
            val parsed = withContext(Dispatchers.IO) { fetchPlaylist(context, pl) }
            busy = ""
            if (parsed == null) {
                android.widget.Toast.makeText(
                    context, "Refresh failed — keeping the old list.", android.widget.Toast.LENGTH_SHORT
                ).show()
            } else {
                val updated = playlists.map {
                    if (it.name == pl.name) it.copy(channels = parsed) else it
                }
                iptvStore.setPlaylists(updated)
                playlists = updated
                android.widget.Toast.makeText(
                    context, "${pl.name}: ${parsed.size} channels", android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Playlist management row.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PillButton("Add URL", Modifier.weight(1f)) { showAdd = true }
            PillButton("Import file", Modifier.weight(1f)) {
                filePicker.launch(arrayOf("*/*"))
            }
            PillButton("Network stream", Modifier.weight(1f)) { ui.showStreamForm = true }
        }
        if (busy.isNotBlank()) {
            Text(
                busy, color = Tokens.TextSecondary, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (playlists.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No IPTV playlists yet.\nAdd one by URL (your GitHub playlist link works)\nor import an .m3u file.",
                    color = Tokens.TextMuted, fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        } else {
            // Playlist selector chips.
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (pl in playlists) {
                    val selected = pl.name == selectedName
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (selected) Tokens.TextPrimary else Tokens.SurfaceHighest)
                            .clickable {
                                selectedName = pl.name
                                group = null
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "${pl.name} (${pl.channels.size})",
                            color = if (selected) Tokens.Bg else Tokens.TextSecondary,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1
                        )
                    }
                }
            }
            val current = playlists.firstOrNull { it.name == selectedName } ?: playlists.first()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    current.source.take(60), color = Tokens.TextMuted, fontSize = 11.sp,
                    maxLines = 1, modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { refreshPlaylist(current) }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh playlist", tint = Tokens.TextSecondary)
                }
                IconButton(onClick = {
                    val updated = playlists.filter { it.name != current.name }
                    iptvStore.setPlaylists(updated)
                    playlists = updated
                    selectedName = updated.firstOrNull()?.name
                }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete playlist", tint = Tokens.Danger)
                }
            }

            // Favourites across all playlists.
            val allChannels = playlists.flatMap { it.channels }
            val favChannels = allChannels.filter { it.favKey in favorites }
            // Search.
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(CircleShape)
                    .background(Tokens.SurfaceHigh)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = Tokens.TextMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Tokens.TextPrimary, fontSize = 14.sp),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text("Search channels", color = Tokens.TextMuted, fontSize = 14.sp)
                        }
                        inner()
                    }
                )
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            query = ""
                            scope.launch { ui.iptvList.scrollToItem(0) }
                        },
                        modifier = Modifier.size(Tokens.TouchTarget)
                    ) {
                        Icon(
                            Icons.Filled.Close, contentDescription = "Clear search",
                            tint = Tokens.TextSecondary, modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            // Group chips.
            val groups = remember(current) {
                current.channels.map { it.group }.distinct().sorted()
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GroupChip("All", group == null) { group = null }
                for (g in groups) {
                    GroupChip(g, group == g) { group = g }
                }
            }
            val shown = current.channels.filter {
                (group == null || it.group == group) &&
                    (query.isBlank() || it.name.contains(query, ignoreCase = true))
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = ui.iptvList,
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                if (favChannels.isNotEmpty() && query.isBlank() && group == null) {
                    item {
                        Text(
                            "FAVOURITES", color = Tokens.TextMuted, fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
                        )
                    }
                    itemsIndexed(favChannels, key = { i, ch -> "fav-$i-" + ch.favKey }) { _, ch ->
                        ChannelRow(ch, true, favorites, { updated ->
                            favorites = updated
                            iptvStore.setFavorites(updated)
                        }, {
                            val mates = favChannels
                            actions.playChannels(mates, mates.indexOf(ch))
                        })
                    }
                    item {
                        Text(
                            "ALL CHANNELS", color = Tokens.TextMuted, fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
                        )
                    }
                }
                itemsIndexed(shown.take(600), key = { i, ch -> "$i-" + ch.favKey + ch.url }) { _, ch ->
                    ChannelRow(ch, ch.favKey in favorites, favorites, { updated ->
                        favorites = updated
                        iptvStore.setFavorites(updated)
                    }, {
                        val mates = if (group != null) {
                            current.channels.filter { it.group == ch.group }
                        } else {
                            current.channels
                        }
                        actions.playChannels(mates, mates.indexOf(ch))
                    })
                }
                if (shown.size > 600) {
                    item {
                        Text(
                            "Showing the first 600 of ${shown.size} — use search or a group to narrow down.",
                            color = Tokens.TextMuted, fontSize = 12.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add playlist by URL") },
            text = {
                Column {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = url, onValueChange = { url = it },
                        label = { Text("Playlist URL (.m3u)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val u = url.trim()
                    if (u.isNotBlank()) {
                        showAdd = false
                        busy = "Downloading playlist…"
                        scope.launch {
                            val parsed = withContext(Dispatchers.IO) {
                                try {
                                    val text = java.net.URL(u).openConnection().apply {
                                        connectTimeout = 15000
                                        readTimeout = 30000
                                        setRequestProperty("User-Agent", "Music/0.4.2 (Myu Player)")
                                    }.getInputStream().bufferedReader().readText()
                                    M3u.parse(text)
                                } catch (e: Exception) {
                                    emptyList()
                                }
                            }
                            busy = ""
                            if (parsed.isEmpty()) {
                                android.widget.Toast.makeText(
                                    context, "Couldn't read channels from that URL.",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                val pl = IptvPlaylist(
                                    name.ifBlank { "Playlist ${playlists.size + 1}" },
                                    u, false, parsed
                                )
                                val updated = playlists + pl
                                iptvStore.setPlaylists(updated)
                                playlists = updated
                                selectedName = pl.name
                            }
                        }
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

private fun fetchPlaylist(context: android.content.Context, pl: IptvPlaylist): List<IptvChannel>? {
    return try {
        val text = if (pl.isFile) {
            context.contentResolver.openInputStream(Uri.parse(pl.source))
                ?.bufferedReader()?.readText() ?: return null
        } else {
            java.net.URL(pl.source).openConnection().apply {
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", "Music/0.4.2 (Myu Player)")
            }.getInputStream().bufferedReader().readText()
        }
        M3u.parse(text).ifEmpty { null }
    } catch (e: Exception) {
        null
    }
}

@Composable
private fun PillButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(Tokens.ButtonHeight)
            .clip(CircleShape)
            .background(Tokens.SurfaceHighest)
            .clickableScale { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = Tokens.TextPrimary, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false
        )
    }
}

@Composable
private fun GroupChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (selected) Tokens.TextPrimary else Tokens.SurfaceHighest)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            label, color = if (selected) Tokens.Bg else Tokens.TextSecondary,
            fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1
        )
    }
}

@Composable
private fun ChannelRow(
    ch: IptvChannel,
    isFav: Boolean,
    favorites: Set<String>,
    onFavorites: (MutableSet<String>) -> Unit,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(Tokens.CardShape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChannelLogo(ch.logo)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(ch.name, color = Tokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(ch.group, color = Tokens.TextMuted, fontSize = 12.sp, maxLines = 1)
        }
        IconButton(onClick = {
            val next = favorites.toMutableSet()
            if (!next.add(ch.favKey)) next.remove(ch.favKey)
            onFavorites(next)
        }) {
            Icon(
                if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = "Favourite",
                tint = if (isFav) Tokens.TextPrimary else Tokens.TextMuted
            )
        }
    }
}

// ---- Network stream form (modelled on the VLC screenshot) ------------------

@Composable
private fun NetworkStreamForm(
    onBack: () -> Unit,
    onPlay: (url: String, title: String, headers: Map<String, String>, userAgent: String?, subUrl: String?, subLabel: String?) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var subUrl by remember { mutableStateOf("") }
    var subLabel by remember { mutableStateOf("") }
    var referer by remember { mutableStateOf("") }
    var ua by remember { mutableStateOf("") }
    var extraHeaders by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text("Network stream", color = Tokens.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScrollState()
        ) {
            StreamField("Stream URL", url) { url = it }
            StreamField("Title (optional)", title) { title = it }
            StreamField("Subtitle URL (optional)", subUrl) { subUrl = it }
            StreamField("Subtitle label (optional)", subLabel) { subLabel = it }
            StreamField("Referer header", referer) { referer = it }
            StreamField("User-Agent header", ua) { ua = it }
            OutlinedTextField(
                value = extraHeaders,
                onValueChange = { extraHeaders = it },
                label = { Text("Additional headers (one per line, Name: value)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                minLines = 3,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Tokens.Surface,
                    unfocusedContainerColor = Tokens.Surface
                )
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp)
                .height(Tokens.ButtonHeight)
                .clip(CircleShape)
                .background(if (url.isNotBlank()) Tokens.TextPrimary else Tokens.SurfaceHighest)
                .clickableScale {
                    if (url.isNotBlank()) {
                        val headers = mutableMapOf<String, String>()
                        if (referer.isNotBlank()) headers["Referer"] = referer.trim()
                        for (line in extraHeaders.lines()) {
                            val sep = line.indexOf(':')
                            if (sep > 0) {
                                headers[line.substring(0, sep).trim()] =
                                    line.substring(sep + 1).trim()
                            }
                        }
                        onPlay(
                            url.trim(),
                            title.ifBlank { url.trim().substringAfterLast('/') },
                            headers,
                            ua.ifBlank { null },
                            subUrl.ifBlank { null },
                            subLabel.ifBlank { null }
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Play stream",
                color = if (url.isNotBlank()) Tokens.Bg else Tokens.TextMuted,
                fontSize = 16.sp, fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun StreamField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Tokens.Surface,
            unfocusedContainerColor = Tokens.Surface
        )
    )
}

@Composable
private fun Modifier.verticalScrollState(): Modifier {
    return this.then(
        Modifier.verticalScroll(
            androidx.compose.foundation.rememberScrollState()
        )
    )
}
