package com.myu.player.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRouting
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.myu.player.MainActivity
import com.myu.player.R
import java.io.File
import kotlin.random.Random
import org.json.JSONArray

/**
 * Playback engine: MediaPlayer + framework MediaSession (so Bluetooth and
 * wired headset buttons work), a media-style notification, audio focus,
 * shuffle / repeat modes, and a sleep timer. Widget buttons arrive as
 * service intents with ACTION_* extras.
 */
class PlaybackService : Service(), AudioManager.OnAudioFocusChangeListener {

    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private val handler = Handler(Looper.getMainLooper())
    private var sleepDeadline = 0L

    // The output device the user picked in Now Playing. Kept here (not
    // just pushed into the player) because playAt() resets the player
    // per track and the pick must survive track changes.
    private var preferredDevice: AudioDeviceInfo? = null

    // Mirrors the player's real routed device into PlayerState so the
    // output picker can mark what's actually playing — including
    // changes made outside the app (unplug, Bluetooth drop).
    private val routingListener = AudioRouting.OnRoutingChangedListener { router ->
        val device = try { router.routedDevice } catch (e: Exception) { null }
        PlayerState.routedDeviceId = device?.id ?: -1
        // Per-device EQ memory: earpods tuning loads on Bluetooth,
        // speaker tuning when it drops back (v0.5.0).
        val kind = when (device?.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET -> "wired"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
            else -> null
        }
        if (kind != null) {
            EqStore.onDeviceKind(this, kind)?.let { applyEq(it) }
        }
    }

    /** Push the persisted EQ state into the effect chain + channel gains. */
    private fun applyEq(state: EqState = EqStore.load(this)) {
        val session = PlayerState.audioSessionId
        if (session != 0) EqEngine.apply(session, state)
        val (left, right) = EqStore.channelVolumes(state)
        try { player?.setVolume(left, right) } catch (e: Exception) { }
    }

    // Widget lyric line: refreshed on a light ~4s tick, only while playing
    // and only when the user turned "Show lyrics on widget" on.
    private var lastWidgetLyricMs = 0L
    private var lyricTrackPath: String? = null
    private var lyricTrackHasLyrics = false

    // User-queue paths restored from prefs whose tracks can't be
    // resolved yet because the library scan hasn't run in this
    // process. Resolution is retried whenever the queue is touched.
    private var pendingUserPaths: List<String> = emptyList()

    // ---- Listening stats session (v0.5.2, local-only) ----------------
    // One session per track start. Listened time accumulates in the
    // 500ms ticker only while actually playing (pauses excluded,
    // seeks cannot inflate it), split by hour for the heatmap, and
    // flushes to StatsStore every ~15s so a killed process loses at
    // most that much. Completion = reached the end / >=90% listened;
    // skip = manual change before that.
    private var statsId: String? = null
    private var statsTrack: Track? = null
    private var statsStartMs = 0L
    private var statsListenedMs = 0L
    private var statsGenre: String? = null
    private val statsHourMs = mutableMapOf<Int, Long>()
    private var statsLastTickMs = 0L
    private var statsLastFlushMs = 0L

    private fun statsSnapshot(completed: Boolean, skipped: Boolean): PlayEvent? {
        val track = statsTrack ?: return null
        val id = statsId ?: return null
        return PlayEvent(
            id = id, startMs = statsStartMs, path = track.path,
            title = track.title, artist = track.artist, album = track.album,
            genre = statsGenre, listenedMs = statsListenedMs,
            durationMs = track.durationMs,
            completed = completed, skipped = skipped,
            hourMs = statsHourMs.toMap()
        )
    }

    private fun flushStats() {
        statsSnapshot(completed = false, skipped = false)?.let {
            StatsStore.upsert(this, it)
        }
        statsLastFlushMs = System.currentTimeMillis()
    }

    /** End the current session. [completed]/[skipped] as defined above;
     *  a session already >=90% listened counts completed either way. */
    private fun finishStats(completed: Boolean, skipped: Boolean) {
        val track = statsTrack ?: return
        val done = completed ||
            (track.durationMs > 0 && statsListenedMs >= track.durationMs * 9 / 10)
        statsSnapshot(completed = done, skipped = skipped && !done)?.let {
            StatsStore.upsert(this, it)
        }
        statsId = null
        statsTrack = null
        statsListenedMs = 0L
        statsGenre = null
        statsHourMs.clear()
    }

    private fun startStats(track: Track) {
        // A direct tap / queue jump away from a playing track is a
        // skip of that track (unless it was basically finished).
        if (statsTrack != null) finishStats(completed = false, skipped = true)
        statsTrack = track
        statsStartMs = System.currentTimeMillis()
        statsId = "$statsStartMs-${track.path.hashCode()}"
        statsListenedMs = 0L
        statsGenre = null
        statsHourMs.clear()
        statsLastTickMs = statsStartMs
        statsLastFlushMs = statsStartMs
        val id = statsId
        // Bounded genre thread inside StatsStore (no thread per track,
        // tag-region read only); callback lands on that thread.
        StatsStore.requestGenre(this, track) { genre ->
            handler.post {
                if (statsId == id) statsGenre = genre
            }
        }
    }

    private fun tickStats() {
        val now = System.currentTimeMillis()
        if (statsTrack != null && PlayerState.isPlaying) {
            val delta = (now - statsLastTickMs).coerceIn(0L, 1_500L)
            if (delta > 0) {
                statsListenedMs += delta
                val hour = java.util.Calendar.getInstance()
                    .get(java.util.Calendar.HOUR_OF_DAY)
                statsHourMs[hour] = (statsHourMs[hour] ?: 0L) + delta
            }
            if (now - statsLastFlushMs >= 15_000L) flushStats()
        }
        statsLastTickMs = now
    }

    private val ticker = object : Runnable {
        override fun run() {
            player?.let {
                if (it.isPlaying) PlayerState.positionMs = it.currentPosition.toLong()
            }
            tickStats()
            maybeRefreshWidgetLyrics()
            if (sleepDeadline > 0) {
                val left = ((sleepDeadline - System.currentTimeMillis()) / 60000).toInt() + 1
                PlayerState.sleepMinutesLeft = maxOf(0, left)
                if (System.currentTimeMillis() >= sleepDeadline) {
                    sleepDeadline = 0
                    PlayerState.sleepMinutesLeft = 0
                    pause()
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Persisted playback modes (written by the Now Playing toggles).
        // Repeat defaults to ALL — the pre-v0.3.3 queue always looped, and
        // there was never a persisted repeatOne pref to migrate.
        val modePrefs = getSharedPreferences("playback", MODE_PRIVATE)
        PlayerState.shuffle = modePrefs.getBoolean("shuffle", false)
        PlayerState.repeatMode = try {
            RepeatMode.valueOf(modePrefs.getString("repeat_mode", "ALL") ?: "ALL")
        } catch (e: Exception) {
            RepeatMode.ALL
        }
        // The user queue survives process death: its ordered paths
        // were persisted on every mutation. Resolve them against the
        // library as soon as a scan has run in this process.
        pendingUserPaths = loadPersistedUserPaths()
        tryResolveUserQueue()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW)
        )
        audioManager = getSystemService(AudioManager::class.java)
        session = MediaSession(this, "MyuPlayer").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onSkipToNext() = next()
                override fun onSkipToPrevious() = prev()
                override fun onSeekTo(pos: Long) = seekTo(pos)
                override fun onStop() = stopPlayback()
            })
            isActive = true
        }
        player = MediaPlayer().apply {
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            setOnCompletionListener { onTrackEnded() }
            setOnPreparedListener {
                PlayerState.durationMs = it.duration.toLong()
                PlayerState.audioSessionId = it.audioSessionId
                // Sync per-device EQ memory with the device actually
                // routed right now (covers BT connected before play,
                // where no routing-change callback may have fired).
                val routedKind = when (try { it.routedDevice?.type } catch (e: Exception) { null }) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth"
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> "wired"
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
                    else -> null
                }
                if (routedKind != null) EqStore.onDeviceKind(this@PlaybackService, routedKind)
                applyEq()
                PlayerState.routedDeviceId = try {
                    it.routedDevice?.id ?: -1
                } catch (e: Exception) {
                    -1
                }
                it.start()
                PlayerState.isPlaying = true
                pushState()
            }
            try {
                addOnRoutingChangedListener(routingListener, handler)
            } catch (e: Exception) {
            }
        }
        handler.post(ticker)
    }

    // ---- User queue (UP NEXT) -------------------------------------------
    // PlayerState.userQueue is the pending list, in play order. It is
    // persisted as an ordered JSON array of paths on EVERY mutation,
    // so it survives process death; on create the paths are resolved
    // back to Tracks once the library has been scanned.

    private fun loadPersistedUserPaths(): List<String> {
        val raw = getSharedPreferences("queue", MODE_PRIVATE)
            .getString("user_queue_paths", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persistUserQueue() {
        try {
            val arr = JSONArray()
            for (t in PlayerState.userQueue) arr.put(t.path)
            getSharedPreferences("queue", MODE_PRIVATE).edit()
                .putString("user_queue_paths", arr.toString()).apply()
        } catch (e: Exception) {
        }
    }

    private fun setUserQueue(list: List<Track>) {
        PlayerState.userQueue = list
        persistUserQueue()
    }

    /** Resolve restored paths once the library exists in this process. */
    private fun tryResolveUserQueue() {
        if (pendingUserPaths.isEmpty()) return
        if (Library.tracks.isEmpty()) return
        val byPath = Library.tracks.associateBy { it.path }
        // Files deleted while we were dead drop out here — the queue
        // never holds ghosts.
        setUserQueue(pendingUserPaths.mapNotNull { byPath[it] })
        pendingUserPaths = emptyList()
    }

    /** Resolve intent paths to tracks, skipping anything unindexed. */
    private fun resolvePaths(paths: List<String>): List<Track> {
        tryResolveUserQueue()
        if (paths.isEmpty()) return emptyList()
        val byPath = Library.tracks.associateBy { it.path }
        return paths.mapNotNull { byPath[it] }
    }

    /**
     * Pop the head of the user queue and play it. Missing files are
     * skipped gracefully — the queue drains past them until something
     * playable is found; if nothing is, natural advance takes over.
     * Returns true when a user track started.
     */
    private fun consumeUserHead(): Boolean {
        tryResolveUserQueue()
        var q = PlayerState.userQueue
        while (q.isNotEmpty()) {
            val head = q.first()
            q = q.drop(1)
            if (File(head.path).exists()) {
                setUserQueue(q)
                playUserTrack(head)
                return true
            }
        }
        setUserQueue(q)
        return false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService() demands a notification within seconds —
        // always post one, even for a bare toggle with nothing loaded yet.
        try {
            val t = PlayerState.current ?: Track("", "Music", "built by Myu", "", 0)
            startForeground(NOTIF_ID, buildNotification(t))
        } catch (e: Exception) {
        }
        when (intent?.action) {
            ACTION_PLAY_QUEUE -> {
                val paths = intent.getStringArrayExtra(EXTRA_PATHS)?.toList() ?: emptyList()
                val start = intent.getIntExtra(EXTRA_INDEX, 0)
                val byPath = Library.tracks.associateBy { it.path }
                PlayerState.queue = paths.mapNotNull { byPath[it] }
                PlayerState.queueSource = intent.getStringExtra(EXTRA_SOURCE) ?: ""
                // A fresh natural list supersedes any user-queue
                // detour that was playing; the pending user queue
                // itself is kept and will play after this list's
                // first track.
                PlayerState.currentOverride = null
                tryResolveUserQueue()
                if (PlayerState.queue.isNotEmpty()) {
                    playAt(start.coerceIn(0, PlayerState.queue.size - 1))
                }
            }
            ACTION_PLAY_NEXT -> {
                val tracks = resolvePaths(
                    intent.getStringArrayExtra(EXTRA_PATHS)?.toList() ?: emptyList()
                )
                if (tracks.isNotEmpty()) {
                    setUserQueue(tracks + PlayerState.userQueue)
                }
            }
            ACTION_ADD_TO_QUEUE -> {
                val tracks = resolvePaths(
                    intent.getStringArrayExtra(EXTRA_PATHS)?.toList() ?: emptyList()
                )
                if (tracks.isNotEmpty()) {
                    setUserQueue(PlayerState.userQueue + tracks)
                }
            }
            ACTION_REMOVE_USER_ITEM -> {
                val pos = intent.getIntExtra(EXTRA_POSITION, -1)
                val q = PlayerState.userQueue
                if (pos in q.indices) {
                    setUserQueue(q.filterIndexed { i, _ -> i != pos })
                }
            }
            ACTION_MOVE_USER_ITEM -> {
                val pos = intent.getIntExtra(EXTRA_POSITION, -1)
                val to = pos + intent.getIntExtra(EXTRA_DELTA, 0)
                val q = PlayerState.userQueue.toMutableList()
                if (pos in q.indices && to in q.indices) {
                    val item = q.removeAt(pos)
                    q.add(to, item)
                    setUserQueue(q)
                }
            }
            ACTION_CLEAR_USER_QUEUE -> setUserQueue(emptyList())
            ACTION_PLAY_USER_ITEM -> {
                val pos = intent.getIntExtra(EXTRA_POSITION, -1)
                val q = PlayerState.userQueue
                if (pos in q.indices) {
                    val item = q[pos]
                    setUserQueue(q.filterIndexed { i, _ -> i != pos })
                    if (File(item.path).exists()) {
                        playUserTrack(item)
                    } else {
                        // ghost entry — fall back to a normal advance
                        next()
                    }
                }
            }
            ACTION_JUMP_TO -> {
                val i = intent.getIntExtra(EXTRA_INDEX, -1)
                if (i in PlayerState.queue.indices) playAt(i)
            }
            ACTION_REMOVE_FROM_QUEUE -> {
                val path = intent.getStringExtra(EXTRA_PATH) ?: ""
                if (path.isNotEmpty()) removeFromQueue(path)
            }
            ACTION_TOGGLE_FAVORITE -> {
                val path = intent.getStringExtra(EXTRA_PATH) ?: ""
                if (path.isNotEmpty()) {
                    val store = PlaylistStore(this)
                    val favs = store.favorites()
                    if (!favs.add(path)) favs.remove(path)
                    store.setFavorites(favs)
                    MusicWidget.refresh(this)
                }
            }
            ACTION_TOGGLE_SHUFFLE -> {
                PlayerState.shuffle = !PlayerState.shuffle
                getSharedPreferences("playback", MODE_PRIVATE).edit()
                    .putBoolean("shuffle", PlayerState.shuffle).apply()
                MusicWidget.refresh(this)
            }
            ACTION_CYCLE_REPEAT -> {
                PlayerState.repeatMode = when (PlayerState.repeatMode) {
                    RepeatMode.OFF -> RepeatMode.ALL
                    RepeatMode.ALL -> RepeatMode.ONE
                    RepeatMode.ONE -> RepeatMode.OFF
                }
                getSharedPreferences("playback", MODE_PRIVATE).edit()
                    .putString("repeat_mode", PlayerState.repeatMode.name).apply()
                MusicWidget.refresh(this)
            }
            ACTION_TOGGLE_WIDGET_LYRICS -> {
                // The widget's own expand/collapse chevron — flips the
                // same "widget/show_lyrics" pref the Settings toggle
                // uses, so the two stay in sync both ways.
                val prefs = getSharedPreferences("widget", MODE_PRIVATE)
                prefs.edit()
                    .putBoolean("show_lyrics", !prefs.getBoolean("show_lyrics", false))
                    .apply()
                MusicWidget.refresh(this)
            }
            ACTION_CYCLE_WIDGET_LYRICS -> {
                // Advance the widget lyrics version to the next one the
                // CURRENT track actually has, persisted as a chip label
                // in "widget/lyrics_lang".
                val track = PlayerState.current
                if (track != null) {
                    val versions = MusicWidget.lyricsVersions(track)
                    if (versions.size >= 2) {
                        val labels = versions.map { MusicWidget.lyricsChipLabel(it) }
                        val prefs = getSharedPreferences("widget", MODE_PRIVATE)
                        val idx = labels.indexOf(prefs.getString("lyrics_lang", null))
                        val next = labels[((if (idx < 0) 0 else idx) + 1) % labels.size]
                        prefs.edit().putString("lyrics_lang", next).apply()
                    }
                }
                MusicWidget.refresh(this)
            }
            ACTION_SET_OUTPUT -> setOutput(intent.getIntExtra(EXTRA_DEVICE_ID, -1))
            ACTION_APPLY_EQ -> applyEq()
            ACTION_STOP -> stopPlayback()
            ACTION_TOGGLE -> if (PlayerState.isPlaying) pause() else play()
            ACTION_NEXT -> next()
            ACTION_PREV -> prev()
            ACTION_SEEK -> seekTo(intent.getLongExtra(EXTRA_POSITION, 0))
            ACTION_SLEEP -> {
                val mins = intent.getIntExtra(EXTRA_MINUTES, 0)
                sleepDeadline = if (mins > 0) System.currentTimeMillis() + mins * 60000L else 0
                PlayerState.sleepMinutesLeft = mins
            }
        }
        return START_STICKY
    }

    /** Load and start a track file — the shared core of playAt/playUserTrack. */
    private fun playPath(track: Track) {
        startStats(track)
        PlayerState.trackVersion++
        requestFocus()
        try {
            player?.reset()
            player?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            applyPreferredOutput()
            player?.setDataSource(track.path)
            player?.prepareAsync()
        } catch (e: Exception) {
            next()
            return
        }
        startForeground(NOTIF_ID, buildNotification(track))
        MusicWidget.refresh(this)
    }

    /** Play the natural-list track at [i]; ends any user-queue detour. */
    fun playAt(i: Int) {
        val track = PlayerState.queue.getOrNull(i) ?: return
        PlayerState.index = i
        PlayerState.currentOverride = null
        playPath(track)
    }

    /**
     * Play a user-queued track WITHOUT moving the natural index: the
     * list's place (the anchor) is preserved, so when the user queue
     * drains, natural advance resumes right after the anchor.
     */
    private fun playUserTrack(track: Track) {
        PlayerState.currentOverride = track
        playPath(track)
    }

    /**
     * A track's file was deleted from the library: drop it from the queue.
     * If it was the current track, skip to the next one — or stop cleanly
     * when nothing is left.
     */
    private fun removeFromQueue(path: String) {
        // A deleted/hidden file also leaves the user queue — it can
        // never be played again, so it must not linger as a ghost.
        if (PlayerState.userQueue.any { it.path == path }) {
            setUserQueue(PlayerState.userQueue.filter { it.path != path })
        }
        // If the file being removed is the user-queued track that is
        // PLAYING right now, skip to whatever comes next.
        if (PlayerState.currentOverride?.path == path) {
            PlayerState.currentOverride = null
            if (!consumeUserHead()) {
                val q = PlayerState.queue
                if (q.isEmpty()) {
                    stopCleanly()
                } else {
                    playAt(PlayerState.index.coerceIn(0, q.size - 1))
                }
            }
            MusicWidget.refresh(this)
            return
        }
        val q = PlayerState.queue
        val idx = q.indexOfFirst { it.path == path }
        if (idx < 0) return
        val wasCurrent = idx == PlayerState.index && PlayerState.currentOverride == null
        val newQ = q.filterIndexed { i, _ -> i != idx }
        PlayerState.queue = newQ
        when {
            newQ.isEmpty() -> stopCleanly()
            wasCurrent -> playAt(idx.coerceAtMost(newQ.size - 1))
            idx < PlayerState.index -> PlayerState.index -= 1
        }
        MusicWidget.refresh(this)
    }

    /** Nothing left to play: reset the player and drop the notification. */
    private fun stopCleanly() {
        finishStats(completed = false, skipped = false)
        PlayerState.index = -1
        PlayerState.currentOverride = null
        PlayerState.isPlaying = false
        PlayerState.positionMs = 0
        PlayerState.durationMs = 0
        try { player?.reset() } catch (e: Exception) { }
        pushState()
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) { }
    }

    /**
     * Switch playback to the output device with this AudioDeviceInfo
     * id, live — setPreferredDevice re-routes the running player
     * without restarting the track or losing the position. An unknown
     * or vanished id clears the preference back to system default
     * routing.
     */
    private fun setOutput(deviceId: Int) {
        val am = audioManager ?: return
        val device = try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.id == deviceId }
        } catch (e: Exception) {
            null
        }
        preferredDevice = device
        try {
            player?.setPreferredDevice(device)
        } catch (e: Exception) {
        }
    }

    /** Re-apply the picked output after a player reset (per track). */
    private fun applyPreferredOutput() {
        val pref = preferredDevice ?: return
        val am = audioManager ?: return
        val alive = try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.id == pref.id }
        } catch (e: Exception) {
            false
        }
        if (!alive) {
            // The picked device went away (unplugged / disconnected) —
            // forget it and let the system route by default.
            preferredDevice = null
            return
        }
        try {
            player?.setPreferredDevice(pref)
        } catch (e: Exception) {
        }
    }

    fun play() {
        if (PlayerState.current == null) return
        statsLastTickMs = System.currentTimeMillis()
        requestFocus()
        player?.start()
        PlayerState.isPlaying = true
        pushState()
        PlayerState.current?.let { startForeground(NOTIF_ID, buildNotification(it)) }
        MusicWidget.refresh(this)
    }

    fun pause() {
        flushStats()
        player?.pause()
        PlayerState.isPlaying = false
        pushState()
        PlayerState.current?.let {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(it))
        }
        MusicWidget.refresh(this)
    }

    fun stopPlayback() {
        finishStats(completed = false, skipped = false)
        player?.stop()
        PlayerState.isPlaying = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Manual Next: the user queue always wins — its head plays next,
     * in the user's order, even with shuffle on. Only when the user
     * queue is empty does the natural list advance (shuffle jump or
     * index+1, wrapping — unchanged from before).
     */
    fun next() {
        finishStats(completed = false, skipped = true)
        if (consumeUserHead()) return
        val q = PlayerState.queue
        if (q.isEmpty()) return
        val n = if (PlayerState.shuffle && q.size > 1) {
            var r = Random.nextInt(q.size)
            if (r == PlayerState.index) r = (r + 1) % q.size
            r
        } else (PlayerState.index + 1) % q.size
        playAt(n)
    }

    /**
     * Natural advance only (no user queue): used when the user queue
     * has drained at a track end. [wrap] follows the repeat mode —
     * ALL wraps, OFF stops at the end of the list.
     */
    private fun advanceNatural(wrap: Boolean) {
        val q = PlayerState.queue
        if (q.isEmpty()) return
        if (PlayerState.shuffle && q.size > 1) {
            // Shuffle has no meaningful "end of list": OFF + shuffle
            // keeps the long-standing simple rule (a track ending at
            // the last position ends playback), otherwise jump.
            if (!wrap && PlayerState.currentOverride == null &&
                PlayerState.index >= q.size - 1
            ) {
                stopAtEnd()
                return
            }
            var r = Random.nextInt(q.size)
            if (r == PlayerState.index) r = (r + 1) % q.size
            playAt(r)
            return
        }
        val atLast = PlayerState.currentOverride == null &&
            PlayerState.index >= q.size - 1
        when {
            PlayerState.currentOverride != null -> {
                // A user detour just ended: resume the list right
                // after the anchor (wrapping only if repeat wraps).
                val n = PlayerState.index + 1
                if (n in q.indices) playAt(n)
                else if (wrap) playAt(0)
                else stopAtEnd()
            }
            atLast && !wrap -> stopAtEnd()
            else -> playAt((PlayerState.index + 1) % q.size)
        }
    }

    fun prev() {
        val q = PlayerState.queue
        if (q.isEmpty()) return
        if ((player?.currentPosition ?: 0) > 3000) {
            seekTo(0)
            return
        }
        finishStats(completed = false, skipped = true)
        // From a user-queued track, Prev returns to the anchor — the
        // natural track the detour started from. (Simple, predictable
        // rule: the user queue is a detour, Prev steps out of it.)
        if (PlayerState.currentOverride != null) {
            playAt(PlayerState.index.coerceIn(0, q.size - 1))
            return
        }
        playAt((PlayerState.index - 1 + q.size) % q.size)
    }

    fun seekTo(pos: Long) {
        player?.seekTo(pos.toInt())
        PlayerState.positionMs = pos
        // a seek moves the estimated widget lyric line — refresh it now
        if (MusicWidget.widgetLyricsOn(this)) MusicWidget.refresh(this)
    }

    /**
     * Widget lyric tick: while playing, with the lyrics toggle on, push a
     * fresh widget build every ~4s so the estimated line advances. Tracks
     * without embedded lyrics never trigger refreshes.
     */
    private fun maybeRefreshWidgetLyrics() {
        if (!PlayerState.isPlaying) return
        val track = PlayerState.current ?: return
        if (!MusicWidget.widgetLyricsOn(this)) return
        if (lyricTrackPath != track.path) {
            lyricTrackPath = track.path
            lyricTrackHasLyrics = Library.embeddedLyrics(track).any { it.text.isNotBlank() }
            lastWidgetLyricMs = 0L
        }
        if (!lyricTrackHasLyrics) return
        val now = System.currentTimeMillis()
        if (now - lastWidgetLyricMs >= 4000) {
            lastWidgetLyricMs = now
            MusicWidget.refresh(this)
        }
    }

    private fun onTrackEnded() {
        finishStats(completed = true, skipped = false)
        when (PlayerState.repeatMode) {
            // ONE replays the track that just ended — including a
            // user-queued one. The user queue does NOT advance on
            // repeat-one: it advances on manual Next (or ALL/OFF).
            RepeatMode.ONE -> {
                val cur = PlayerState.current
                if (cur != null) {
                    if (PlayerState.currentOverride != null) playUserTrack(cur)
                    else playAt(PlayerState.index)
                }
            }
            // ALL: the user queue drains first (in user order), then
            // the natural list continues after the anchor, wrapping.
            RepeatMode.ALL -> if (!consumeUserHead()) advanceNatural(wrap = true)
            // OFF: user queue drains first; then the list continues
            // after the anchor WITHOUT wrapping — at the end of the
            // list playback stops.
            RepeatMode.OFF -> {
                if (consumeUserHead()) return
                val q = PlayerState.queue
                when {
                    q.isEmpty() -> stopAtEnd()
                    PlayerState.currentOverride != null -> advanceNatural(wrap = false)
                    PlayerState.index >= q.size - 1 -> stopAtEnd()
                    else -> advanceNatural(wrap = false)
                }
            }
        }
    }

    /** End of the queue with repeat OFF: pause and rewind to the start. */
    private fun stopAtEnd() {
        pause()
        seekTo(0)
    }

    private fun requestFocus() {
        val am = audioManager ?: return
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .build()
        am.requestAudioFocus(focusRequest!!)
    }

    override fun onAudioFocusChange(focus: Int) {
        when (focus) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.2f, 0.2f)
            AudioManager.AUDIOFOCUS_GAIN -> applyEq()
        }
    }

    private fun pushState() {
        val t = PlayerState.current
        val state = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
            )
            .setState(
                if (PlayerState.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                PlayerState.positionMs, 1f
            )
            .build()
        session?.setPlaybackState(state)
        if (t != null) {
            val md = android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, t.title)
                .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, t.artist)
                .putString(android.media.MediaMetadata.METADATA_KEY_ALBUM, t.album)
                .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, PlayerState.durationMs)
            Library.embeddedCover(t)?.let { bytes ->
                // Sampled decode: HD covers full-size are ~16 MB bitmaps.
                Library.decodeCoverSampled(bytes, 512)?.let {
                    md.putBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART, it)
                }
            }
            session?.setMetadata(md.build())
        }
    }

    private fun buildNotification(track: Track): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun action(code: Int, actionName: String, icon: Int, label: String): Notification.Action {
            val pi = PendingIntent.getService(
                this, code,
                Intent(this, PlaybackService::class.java).setAction(actionName),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            return Notification.Action.Builder(icon, label, pi).build()
        }
        val builder = Notification.Builder(this, CHANNEL)
            .setContentTitle(track.title)
            .setContentText(track.artist)
            .setSmallIcon(R.drawable.ic_music)
            .setContentIntent(open)
            .setOngoing(PlayerState.isPlaying)
            .addAction(action(1, ACTION_PREV, android.R.drawable.ic_media_previous, "Previous"))
            .addAction(
                action(
                    2, ACTION_TOGGLE,
                    if (PlayerState.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (PlayerState.isPlaying) "Pause" else "Play"
                )
            )
            .addAction(action(3, ACTION_NEXT, android.R.drawable.ic_media_next, "Next"))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        Library.embeddedCover(track)?.let { bytes ->
            Library.decodeCoverSampled(bytes, 512)?.let { builder.setLargeIcon(it) }
        }
        return builder.build()
    }

    /**
     * Swiping the app off Recents must NOT kill playback — standard
     * music-player behavior. The foreground service keeps running;
     * re-assert its notification so it stays a proper mediaPlayback
     * FGS while it plays.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        try {
            val track = PlayerState.current
            if (track != null && PlayerState.isPlaying) {
                startForeground(NOTIF_ID, buildNotification(track))
            }
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        try {
            player?.removeOnRoutingChangedListener(routingListener)
        } catch (e: Exception) {
        }
        player?.release()
        player = null
        session?.release()
        session = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL = "playback"
        const val NOTIF_ID = 42
        const val ACTION_PLAY_QUEUE = "com.myu.player.PLAY_QUEUE"
        const val ACTION_STOP = "com.myu.player.STOP"
        const val ACTION_TOGGLE = "com.myu.player.TOGGLE"
        const val ACTION_NEXT = "com.myu.player.NEXT"
        const val ACTION_PREV = "com.myu.player.PREV"
        const val ACTION_SLEEP = "com.myu.player.SLEEP"
        const val ACTION_SEEK = "com.myu.player.SEEK"
        const val ACTION_REMOVE_FROM_QUEUE = "com.myu.player.REMOVE_FROM_QUEUE"
        const val ACTION_TOGGLE_FAVORITE = "com.myu.player.TOGGLE_FAVORITE"
        const val ACTION_TOGGLE_SHUFFLE = "com.myu.player.TOGGLE_SHUFFLE"
        const val ACTION_CYCLE_REPEAT = "com.myu.player.CYCLE_REPEAT"
        const val ACTION_TOGGLE_WIDGET_LYRICS = "com.myu.player.TOGGLE_WIDGET_LYRICS"
        const val ACTION_CYCLE_WIDGET_LYRICS = "com.myu.player.CYCLE_WIDGET_LYRICS"
        const val ACTION_SET_OUTPUT = "com.myu.player.SET_OUTPUT"
        const val ACTION_PLAY_NEXT = "com.myu.player.PLAY_NEXT"
        const val ACTION_ADD_TO_QUEUE = "com.myu.player.ADD_TO_QUEUE"
        const val ACTION_REMOVE_USER_ITEM = "com.myu.player.REMOVE_USER_ITEM"
        const val ACTION_MOVE_USER_ITEM = "com.myu.player.MOVE_USER_ITEM"
        const val ACTION_CLEAR_USER_QUEUE = "com.myu.player.CLEAR_USER_QUEUE"
        const val ACTION_PLAY_USER_ITEM = "com.myu.player.PLAY_USER_ITEM"
        const val ACTION_JUMP_TO = "com.myu.player.JUMP_TO"
        const val ACTION_APPLY_EQ = "com.myu.player.APPLY_EQ"
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_POSITION = "position"
        const val EXTRA_DELTA = "delta"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_PATH = "path"
        const val EXTRA_PATHS = "paths"
        const val EXTRA_INDEX = "index"
        const val EXTRA_MINUTES = "minutes"
    }
}
