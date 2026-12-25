package com.myu.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.myu.player.core.IptvStore
import com.myu.player.core.Library
import com.myu.player.core.VideoLibrary
import com.myu.player.core.VideoPlayQueue
import com.myu.player.core.VideoStore
import com.myu.player.core.MusicWidget
import com.myu.player.core.PlaybackService
import com.myu.player.core.PlayerState
import com.myu.player.core.PlaylistStore
import com.myu.player.core.Track
import com.myu.player.ui.AlbumsTab
import com.myu.player.ui.ArtistsTab
import com.myu.player.ui.CoverImage
import com.myu.player.ui.clickableScale
import com.myu.player.ui.FixerScreen
import com.myu.player.ui.FoldersTab
import com.myu.player.ui.LibraryActions
import com.myu.player.ui.LibraryUiState
import com.myu.player.ui.NowPlayingActions
import com.myu.player.ui.NowPlayingScreen
import com.myu.player.ui.Tokens
import com.myu.player.ui.PlaylistsTab
import com.myu.player.ui.SettingsScreen
import com.myu.player.ui.TracksTab
import com.myu.player.ui.UpNextActions
import com.myu.player.ui.UpNextScreen
import com.myu.player.ui.VideoActions
import com.myu.player.ui.VideoHome
import com.myu.player.ui.VideoSettingsScreen
import com.myu.player.ui.VideoUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleWidgetIntent(intent)
        setContent {
            androidx.compose.material3.MaterialTheme(
                colorScheme = androidx.compose.material3.darkColorScheme(
                    primary = Color.White,
                    onPrimary = Color.Black,
                    primaryContainer = Color(0xFF2A2A33),
                    onPrimaryContainer = Color.White,
                    secondary = Color(0xFFB8B8C0),
                    onSecondary = Color.Black,
                    background = Color.Black,
                    onBackground = Color.White,
                    surface = Color(0xFF16161B),
                    onSurface = Color.White,
                    surfaceVariant = Color(0xFF1F1F26),
                    onSurfaceVariant = Color(0xFFB8B8C0),
                    outline = Color(0xFF3A3A44),
                    outlineVariant = Color(0xFF26262E),
                    error = Color(0xFFE06565)
                )
            ) {
                MusicApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    /** Widget card taps ask for Now Playing; MusicApp honors the request
     *  when something is actually loaded. */
    private fun handleWidgetIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(
                com.myu.player.core.MusicWidget.EXTRA_OPEN_NOW_PLAYING, false
            ) == true
        ) {
            PlayerState.nowPlayingRequests++
        }
    }
}

private sealed class Screen {
    object LibraryScreen : Screen()
    object NowPlaying : Screen()
    object UpNext : Screen()
    object Settings : Screen()
    data class Fixer(val track: Track) : Screen()
}

private val TABS = listOf("Tracks", "Albums", "Playlists", "Artists", "Folders")

@Composable
fun MusicApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PlaylistStore(context) }
    val appPrefs = remember {
        context.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
    }
    var screen by remember { mutableStateOf<Screen>(Screen.LibraryScreen) }
    // Item 9: Settings and the Fixer return to wherever they were opened
    // from (Library or Now Playing), for both taps and the back gesture.
    var settingsFrom by remember { mutableStateOf<Screen>(Screen.LibraryScreen) }
    var fixerFrom by remember { mutableStateOf<Screen>(Screen.LibraryScreen) }
    var favorites by remember { mutableStateOf<Set<String>>(store.favorites()) }
    var scanVersion by remember { mutableStateOf(0) }
    var scanned by remember { mutableStateOf(false) }
    // Library tab + per-tab scroll/selection state, hoisted HERE
    // (MusicApp is never disposed) so list positions survive the Now
    // Playing round-trip and tab switches — both used to reset every
    // list to the top because the state lived in disposed screens.
    val libraryUi = remember {
        LibraryUiState().also { it.tab = appPrefs.getInt("music_tab", 0) }
    }

    fun rescan(forceMediaScan: Boolean = false) {
        scope.launch {
            withContext(Dispatchers.IO) {
                if (forceMediaScan) Library.rescanWithMediaScan(context)
                else Library.scan(context)
            }
            scanned = true
            scanVersion++
        }
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    // Permission prompts run ONE AT A TIME from a queue (v0.5.4 fix):
    // firing three launch() calls on one launcher in the same frame
    // overwrote each other, so first launch showed a broken stack of
    // audio/photos prompts and the grant callback rescanned before
    // the real grant landed. Each result pops the next prompt.
    var permQueue by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    // Self-reference holder: the result callback launches the next
    // prompt on the same launcher.
    val permLauncherRef = remember {
        mutableStateOf<androidx.activity.result.ActivityResultLauncher<String>?>(null)
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Rescan after every answer: if audio was just granted the
        // library fills immediately, no stale empty state.
        rescan()
        val next = permQueue.firstOrNull()
        permQueue = permQueue.drop(1)
        if (next != null) {
            try {
                permLauncherRef.value?.launch(next)
            } catch (e: Exception) {
            }
        }
    }
    permLauncherRef.value = permLauncher

    LaunchedEffect(Unit) {
        val wanted = mutableListOf<String>()
        // Audio first: it is the library. Video second, notifications
        // last (least important, never blocks the library prompt).
        // Photos/images is never requested: the cover picker uses
        // GetContent, which needs no permission.
        if (ContextCompat.checkSelfPermission(context, audioPermission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            wanted += audioPermission
        }
        val videoPermission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (videoPermission !in wanted &&
            ContextCompat.checkSelfPermission(context, videoPermission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            wanted += videoPermission
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            wanted += Manifest.permission.POST_NOTIFICATIONS
        }
        if (wanted.isEmpty()) {
            rescan()
        } else {
            permQueue = wanted.drop(1)
            try {
                permLauncher.launch(wanted.first())
            } catch (e: Exception) {
                rescan()
            }
        }
    }

    fun sendService(action: String, extras: (Intent) -> Unit = {}) {
        val intent = Intent(context, PlaybackService::class.java).setAction(action)
        extras(intent)
        ContextCompat.startForegroundService(context, intent)
    }

    // ---- App mode: music / video -------------------------------------------
    // The mode switch flips the whole app. Entering video mode STOPS the
    // music (the service's existing stop path) and AUTOSCANS the video
    // library (MediaStore.Video re-query + prune), so new and deleted
    // videos show up with no manual refresh — the same auto-refresh
    // behaviour the music library has on resume. Mode and the last
    // section in each mode persist across process restarts.
    var mode by remember { mutableStateOf(appPrefs.getString("mode", "music") ?: "music") }
    val videoUi = remember {
        VideoUiState().also { it.tab = appPrefs.getInt("video_tab", 0) }
    }
    var videoScanVersion by remember { mutableStateOf(0) }
    var videoScanned by remember { mutableStateOf(false) }
    var videoScreen by remember { mutableStateOf("home") }
    // Back-stack tab history (v0.5.0): back pops detail -> list ->
    // previous tab -> stays in app. It never exits; Home/Recents do.
    var tabHistory by remember { mutableStateOf<List<Int>>(emptyList()) }
    var videoTabHistory by remember { mutableStateOf<List<Int>>(emptyList()) }
    // Checker sev2: tab history is capped at the PREVIOUS tab only —
    // back goes detail -> list -> previous tab -> stay, it does not
    // walk an ever-growing trail of every tab ever visited.
    fun changeMusicTab(next: Int) {
        if (next in TABS.indices && next != libraryUi.tab) {
            tabHistory = listOf(libraryUi.tab)
            libraryUi.tab = next
        }
    }
    fun changeVideoTab(next: Int) {
        if (next != videoUi.tab) {
            videoTabHistory = listOf(videoUi.tab)
            videoUi.tab = next
        }
    }
    val videoStore = remember { VideoStore(context) }
    val iptvStore = remember { IptvStore(context) }

    fun rescanVideos() {
        scope.launch {
            withContext(Dispatchers.IO) { VideoLibrary.scan(context) }
            videoScanned = true
            videoScanVersion++
        }
    }

    fun switchMode(next: String) {
        if (next == mode) return
        if (next == "video") {
            if (PlayerState.current != null) {
                sendService(PlaybackService.ACTION_STOP)
            }
            rescanVideos()
        }
        mode = next
        appPrefs.edit().putString("mode", next).apply()
    }

    LaunchedEffect(videoUi.tab) {
        appPrefs.edit().putInt("video_tab", videoUi.tab).apply()
    }
    LaunchedEffect(libraryUi.tab) {
        appPrefs.edit().putInt("music_tab", libraryUi.tab).apply()
    }

    // Cold start restored into video mode: run the autoscan once.
    LaunchedEffect(Unit) {
        if (mode == "video") rescanVideos()
    }

    val videoActions = remember {
        VideoActions(
            playVideos = { list, index ->
                // Queue travels in memory (VideoPlayQueue); the Intent
                // carries only the start index. Parceling the whole
                // list into extras crashed on big lists (Binder limit).
                VideoPlayQueue.set(
                    urls = list.map { it.path },
                    titles = list.map { it.title },
                    sublines = list.map { it.folder }
                )
                context.startActivity(
                    VideoPlayerActivity.intentFromQueue(context, index)
                )
            },
            playChannels = { list, index ->
                VideoPlayQueue.set(
                    urls = list.map { it.url },
                    titles = list.map { it.name },
                    sublines = list.map { it.group }
                )
                context.startActivity(
                    VideoPlayerActivity.intentFromQueue(context, index)
                )
            },
            playNetwork = { url, title, headers, ua, subUrl, subLabel ->
                context.startActivity(
                    VideoPlayerActivity.intent(
                        context,
                        urls = listOf(url),
                        titles = listOf(title),
                        headers = headers,
                        userAgent = ua,
                        subUrl = subUrl,
                        subLabel = subLabel
                    )
                )
            },
            playSingle = { url, title, subline ->
                context.startActivity(
                    VideoPlayerActivity.intent(
                        context,
                        urls = listOf(url),
                        titles = listOf(title),
                        sublines = listOf(subline)
                    )
                )
            }
        )
    }

    // --- Resume sweep -------------------------------------------------------
    // Every time the app comes back to the foreground, drop indexed tracks
    // whose files were deleted outside the app (stat-only, fast), reload
    // favorites (the widget heart writes the same store), and clean any
    // stale queue entries through the service.
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(resumeTick) {
        if (resumeTick == 0) return@LaunchedEffect
        val dropped = withContext(Dispatchers.IO) { Library.pruneMissing() }
        favorites = store.favorites()
        if (dropped.isNotEmpty()) {
            for (path in dropped) {
                if (PlayerState.queue.any { it.path == path } ||
                    PlayerState.userQueue.any { it.path == path }
                ) {
                    sendService(PlaybackService.ACTION_REMOVE_FROM_QUEUE) { intent ->
                        intent.putExtra(PlaybackService.EXTRA_PATH, path)
                    }
                }
            }
            scanVersion++
        }
    }

    // Widget taps ask for Now Playing — honor it when something is loaded.
    LaunchedEffect(PlayerState.nowPlayingRequests) {
        if (PlayerState.nowPlayingRequests > 0 && PlayerState.current != null) {
            screen = Screen.NowPlaying
        }
    }

    // The widget heart mirrors favorites — keep it in sync with in-app changes.
    LaunchedEffect(favorites) { MusicWidget.refresh(context) }

    // The widget also shows shuffle / repeat state — same treatment.
    LaunchedEffect(PlayerState.shuffle, PlayerState.repeatMode) { MusicWidget.refresh(context) }

    val libraryActions = remember {
        LibraryActions(
            playQueue = { list, index, source ->
                sendService(PlaybackService.ACTION_PLAY_QUEUE) { intent ->
                    intent.putExtra(
                        PlaybackService.EXTRA_PATHS,
                        list.map { it.path }.toTypedArray()
                    )
                    intent.putExtra(PlaybackService.EXTRA_INDEX, index)
                    intent.putExtra(PlaybackService.EXTRA_SOURCE, source)
                }
                screen = Screen.NowPlaying
            },
            playNext = { tracks ->
                if (tracks.isNotEmpty()) {
                    sendService(PlaybackService.ACTION_PLAY_NEXT) { intent ->
                        intent.putExtra(
                            PlaybackService.EXTRA_PATHS,
                            tracks.map { it.path }.toTypedArray()
                        )
                    }
                    android.widget.Toast.makeText(
                        context,
                        if (tracks.size == 1) "Plays next: ${tracks.first().title}"
                        else "${tracks.size} tracks play next",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            addToQueue = { tracks ->
                if (tracks.isNotEmpty()) {
                    sendService(PlaybackService.ACTION_ADD_TO_QUEUE) { intent ->
                        intent.putExtra(
                            PlaybackService.EXTRA_PATHS,
                            tracks.map { it.path }.toTypedArray()
                        )
                    }
                    android.widget.Toast.makeText(
                        context,
                        if (tracks.size == 1) "Queued: ${tracks.first().title}"
                        else "${tracks.size} tracks queued",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            openFixer = { track ->
                fixerFrom = Screen.LibraryScreen
                screen = Screen.Fixer(track)
            },
            store = store,
            favoritesChanged = { },
            onTrackHidden = {
                // Library.tracks already dropped it in-memory — recompose
                // now, then run a real rescan so the lists are re-derived
                // from disk truth (the track is verifiably gone).
                scanVersion++
                rescan()
            },
            onTrackDeleted = { track ->
                if (favorites.contains(track.path)) {
                    val next = favorites - track.path
                    favorites = next
                    store.setFavorites(next)
                }
                // if it was playing or queued, the service drops it and
                // skips/stops sanely
                sendService(PlaybackService.ACTION_REMOVE_FROM_QUEUE) { intent ->
                    intent.putExtra(PlaybackService.EXTRA_PATH, track.path)
                }
                scanVersion++
                rescan()
            },
            // Batch variants: same per-track cleanup, but the rescan
            // runs ONCE for the whole batch instead of once per track.
            onTracksHidden = {
                scanVersion++
                rescan()
            },
            onTracksDeleted = { tracks ->
                val next = favorites.toMutableSet()
                var favsChanged = false
                for (track in tracks) {
                    if (next.remove(track.path)) favsChanged = true
                    if (PlayerState.queue.any { it.path == track.path }) {
                        sendService(PlaybackService.ACTION_REMOVE_FROM_QUEUE) { intent ->
                            intent.putExtra(PlaybackService.EXTRA_PATH, track.path)
                        }
                    }
                }
                if (favsChanged) {
                    favorites = next
                    store.setFavorites(next)
                }
                scanVersion++
                rescan()
            },
            onTracksEdited = {
                scanVersion++
                rescan()
            }
        )
    }

    val nowPlayingActions = remember {
        NowPlayingActions(
            toggle = { sendService(PlaybackService.ACTION_TOGGLE) },
            next = { sendService(PlaybackService.ACTION_NEXT) },
            prev = { sendService(PlaybackService.ACTION_PREV) },
            seek = { pos ->
                sendService(PlaybackService.ACTION_SEEK) { intent ->
                    intent.putExtra(PlaybackService.EXTRA_POSITION, pos)
                }
            },
            openFixer = { track ->
                fixerFrom = Screen.NowPlaying
                screen = Screen.Fixer(track)
            },
            toggleFavorite = { track ->
                val next = favorites.toMutableSet()
                if (!next.add(track.path)) next.remove(track.path)
                favorites = next
                store.setFavorites(next)
            },
            isFavorite = { track -> favorites.contains(track.path) },
            setOutput = { deviceId ->
                sendService(PlaybackService.ACTION_SET_OUTPUT) { intent ->
                    intent.putExtra(PlaybackService.EXTRA_DEVICE_ID, deviceId)
                }
            }
        )
    }

    val upNextActions = remember {
        UpNextActions(
            jumpTo = { index ->
                sendService(PlaybackService.ACTION_JUMP_TO) { intent ->
                    intent.putExtra(PlaybackService.EXTRA_INDEX, index)
                }
            },
            playUserItem = { pos ->
                sendService(PlaybackService.ACTION_PLAY_USER_ITEM) { intent ->
                    intent.putExtra(PlaybackService.EXTRA_POSITION, pos)
                }
            },
            removeUserItem = { pos ->
                sendService(PlaybackService.ACTION_REMOVE_USER_ITEM) { intent ->
                    intent.putExtra(PlaybackService.EXTRA_POSITION, pos)
                }
            },
            moveUserItem = { pos, delta ->
                sendService(PlaybackService.ACTION_MOVE_USER_ITEM) { intent ->
                    intent.putExtra(PlaybackService.EXTRA_POSITION, pos)
                    intent.putExtra(PlaybackService.EXTRA_DELTA, delta)
                }
            },
            clearUserQueue = {
                sendService(PlaybackService.ACTION_CLEAR_USER_QUEUE)
            }
        )
    }

    // Root back handler: registered FIRST so every inner handler
    // (selection, search, detail, Settings sub-page, Now Playing…)
    // wins while it is enabled. Whatever reaches here pops one level
    // of the stack — and at the root it simply stays. Back never
    // exits the app.
    BackHandler {
        if (mode == "video") {
            when {
                videoScreen == "settings" -> videoScreen = "home"
                videoUi.showStreamForm -> videoUi.showStreamForm = false
                videoUi.openFolder != null -> videoUi.openFolder = null
                videoUi.openPlaylist != null -> videoUi.openPlaylist = null
                videoTabHistory.isNotEmpty() -> {
                    videoUi.tab = videoTabHistory.last()
                    videoTabHistory = videoTabHistory.dropLast(1)
                }
                else -> Unit // root: stay in app
            }
        } else {
            when (screen) {
                Screen.Settings -> screen = settingsFrom
                is Screen.Fixer -> screen = fixerFrom
                Screen.NowPlaying -> screen = Screen.LibraryScreen
                Screen.UpNext -> screen = Screen.NowPlaying
                Screen.LibraryScreen -> {
                    // Selection/search/detail clear in their own inner
                    // handlers first; this is the tab-level pop.
                    if (tabHistory.isNotEmpty()) {
                        libraryUi.tab = tabHistory.last()
                        tabHistory = tabHistory.dropLast(1)
                    }
                    // else root tab: stay in app, never exit
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Mode transition: flipping music <-> video slides/fades as one
        // motion — no jarring cut (Grimm's polish mandate).
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                (slideInHorizontally(tween(Tokens.AnimMedMs)) { it / 3 } + fadeIn(tween(Tokens.AnimMedMs))) togetherWith
                    (slideOutHorizontally(tween(Tokens.AnimMedMs)) { -it / 4 } + fadeOut(tween(Tokens.AnimMedMs)))
            },
            label = "modeTransition"
        ) { m ->
        if (m == "video") {
            if (videoScreen == "settings") {
                VideoSettingsScreen(
                    onBack = { videoScreen = "home" },
                    onRescan = { rescanVideos() }
                )
            } else {
                VideoHome(
                    ui = videoUi,
                    actions = videoActions,
                    videoStore = videoStore,
                    iptvStore = iptvStore,
                    scanVersion = videoScanVersion,
                    scanned = videoScanned,
                    // Bumped on every ON_RESUME: returning from the
                    // player refreshes History + resume lines (the
                    // player writes them from its own activity).
                    refreshKey = resumeTick,
                    onSwitchToMusic = { switchMode("music") },
                    onTabChange = { changeVideoTab(it) },
                    onOpenSettings = { videoScreen = "settings" }
                )
            }
        } else {
        // Screen transitions: Now Playing rises from the bottom (the
        // mini-player "expands" into it), everything else crossfades.
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                when {
                    targetState is Screen.NowPlaying ->
                        (slideInVertically(tween(Tokens.AnimMedMs)) { it / 3 } + fadeIn(tween(Tokens.AnimMedMs))) togetherWith
                            fadeOut(tween(Tokens.AnimFastMs))
                    initialState is Screen.NowPlaying ->
                        fadeIn(tween(Tokens.AnimMedMs)) togetherWith
                            (slideOutVertically(tween(Tokens.AnimMedMs)) { it / 3 } + fadeOut(tween(Tokens.AnimMedMs)))
                    else -> fadeIn(tween(Tokens.AnimMedMs)) togetherWith fadeOut(tween(Tokens.AnimFastMs))
                }
            },
            label = "screenTransition"
        ) { s ->
        when (s) {
            is Screen.Fixer -> FixerScreen(
                track = s.track,
                onBack = { screen = fixerFrom },
                onSaved = { rescan() }
            )
            Screen.Settings -> SettingsScreen(
                onBack = { screen = settingsFrom },
                onRescan = { rescan(forceMediaScan = true) }
            )
            Screen.NowPlaying -> NowPlayingScreen(
                actions = nowPlayingActions,
                onBack = { screen = Screen.LibraryScreen },
                onOpenSettings = {
                    settingsFrom = Screen.NowPlaying
                    screen = Screen.Settings
                },
                onOpenQueue = { screen = Screen.UpNext }
            )
            Screen.UpNext -> UpNextScreen(
                actions = upNextActions,
                onBack = { screen = Screen.NowPlaying }
            )
            Screen.LibraryScreen -> {
                var tab by libraryUi::tab
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 16.dp, end = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Music", color = Color.White, fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${Library.tracks.size} tracks · built by Myu 🔷",
                                color = Color(0xFF7A7A85), fontSize = 12.sp
                            )
                        }
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1F1F26))
                                .clickable { switchMode("video") },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Movie, contentDescription = "Switch to video",
                                tint = Color.White, modifier = Modifier.size(21.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1F1F26))
                                .clickable {
                                    settingsFrom = Screen.LibraryScreen
                                    screen = Screen.Settings
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Settings, contentDescription = "Settings",
                                tint = Color.White, modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    androidx.compose.material3.ScrollableTabRow(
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
                            Icons.Filled.MusicNote, Icons.Filled.Album, Icons.Filled.QueueMusic,
                            Icons.Filled.Person, Icons.Filled.Folder
                        )
                        TABS.forEachIndexed { i, name ->
                            Tab(
                                selected = tab == i,
                                onClick = { changeMusicTab(i) },
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            icons[i], contentDescription = null,
                                            tint = if (tab == i) Color.White else Color(0xFF7A7A85),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            name, fontSize = 13.sp, softWrap = false, maxLines = 1,
                                            color = if (tab == i) Color.White else Color(0xFF7A7A85)
                                        )
                                    }
                                }
                            )
                        }
                    }
                    // Swipe left/right on the library content switches
                    // tab (tap on the tab row still works — the gesture
                    // is only an accelerator). Disabled inside a detail
                    // or while selecting, so it never fights those.
                    val swipeEnabled = !libraryUi.tracks.selection.active &&
                        !libraryUi.albums.selection.active &&
                        !libraryUi.artists.selection.active &&
                        !libraryUi.folders.selection.active &&
                        !libraryUi.playlists.selection.active &&
                        libraryUi.albums.open == null &&
                        libraryUi.artists.open == null &&
                        libraryUi.folders.open == null &&
                        libraryUi.playlists.openName == null
                    Box(
                        Modifier
                            .weight(1f)
                            .pointerInput(tab, swipeEnabled) {
                                if (!swipeEnabled) return@pointerInput
                                // Observe in the Initial pass (v0.5.4):
                                // child rows/grids (Artists cards,
                                // Playlists rows) consumed the drag
                                // before the parent detector saw it on
                                // some tabs but not others. Watching
                                // first, without consuming vertical
                                // scroll, makes every tab identical.
                                // Fire once per gesture at 56dp of
                                // clearly-horizontal travel.
                                awaitPointerEventScope {
                                    while (true) {
                                        val down = awaitFirstDown(
                                            pass = PointerEventPass.Initial
                                        )
                                        var totalX = 0f
                                        var totalY = 0f
                                        var fired = false
                                        var up = false
                                        while (!up) {
                                            val event = awaitPointerEvent(
                                                PointerEventPass.Initial
                                            )
                                            val change = event.changes
                                                .firstOrNull { it.id == down.id }
                                            if (change == null || !change.pressed) {
                                                up = true
                                            } else {
                                                val delta = change.positionChange()
                                                totalX += delta.x
                                                totalY += delta.y
                                                if (!fired &&
                                                    kotlin.math.abs(totalX) >= 56.dp.toPx() &&
                                                    kotlin.math.abs(totalX) >
                                                    kotlin.math.abs(totalY) * 1.5f
                                                ) {
                                                    fired = true
                                                    change.consume()
                                                    if (totalX < 0) {
                                                        changeMusicTab(tab + 1)
                                                    } else {
                                                        changeMusicTab(tab - 1)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                    ) {
                        // scanVersion read so a rescan recomposes the lists
                        val v = scanVersion
                        if (!scanned && v == 0) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Scanning your music…", color = Color.Gray)
                            }
                        } else {
                            // Tab switches crossfade instead of cutting.
                            AnimatedContent(
                                targetState = tab,
                                transitionSpec = {
                                    fadeIn(tween(Tokens.AnimFastMs)) togetherWith fadeOut(tween(Tokens.AnimFastMs))
                                },
                                label = "tabTransition"
                            ) { t ->
                                val onFav = { next: Set<String> ->
                                    favorites = next
                                    store.setFavorites(next)
                                }
                                when (t) {
                                    0 -> TracksTab(libraryActions, favorites, onFav, libraryUi.tracks)
                                    1 -> AlbumsTab(libraryActions, favorites, onFav, libraryUi.albums)
                                    2 -> PlaylistsTab(libraryActions, favorites, onFav, libraryUi.playlists)
                                    3 -> ArtistsTab(libraryActions, favorites, onFav, libraryUi.artists)
                                    else -> FoldersTab(libraryActions, favorites, onFav, libraryUi.folders)
                                }
                            }
                        }
                    }
                    if (screen == Screen.LibraryScreen && PlayerState.current != null) {
                        MiniPlayer(
                            onOpen = { screen = Screen.NowPlaying },
                            onToggle = { sendService(PlaybackService.ACTION_TOGGLE) },
                            onNext = { sendService(PlaybackService.ACTION_NEXT) }
                        )
                    }
                }
            }
        }
        }
        }
        }
    }
}

@Composable
private fun MiniPlayer(onOpen: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    val track = PlayerState.current ?: return
    val dur = if (PlayerState.durationMs > 0) PlayerState.durationMs else track.durationMs
    val frac = if (dur > 0) (PlayerState.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .clip(Tokens.CardShape)
            .background(Color(0xFF1F1F26))
            .clickable { onOpen() }
    ) {
        // progress hairline
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0xFF2A2A33))) {
            Box(
                Modifier
                    .fillMaxWidth(frac)
                    .height(3.dp)
                    .background(Color.White)
            )
        }
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverImage(track, 46.dp, crossfade = true, modifier = Modifier.clip(CircleShape))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Color.White, fontSize = 14.sp, maxLines = 1, fontWeight = FontWeight.Medium)
                Text(track.artist, color = Color(0xFF7A7A85), fontSize = 12.sp, maxLines = 1)
            }
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickableScale { onToggle() },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = PlayerState.isPlaying,
                    transitionSpec = {
                        (fadeIn(tween(Tokens.AnimFastMs)) + scaleIn(initialScale = 0.75f, animationSpec = tween(Tokens.AnimFastMs))) togetherWith
                            fadeOut(tween(Tokens.AnimFastMs))
                    },
                    label = "miniPlayIcon"
                ) { playing ->
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = "Play or pause", tint = Color.Black,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White)
            }
        }
    }
}
