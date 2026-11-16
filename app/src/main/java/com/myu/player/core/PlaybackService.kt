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
import kotlin.random.Random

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
        PlayerState.routedDeviceId = try {
            router.routedDevice?.id ?: -1
        } catch (e: Exception) {
            -1
        }
    }

    // Widget lyric line: refreshed on a light ~4s tick, only while playing
    // and only when the user turned "Show lyrics on widget" on.
    private var lastWidgetLyricMs = 0L
    private var lyricTrackPath: String? = null
    private var lyricTrackHasLyrics = false

    private val ticker = object : Runnable {
        override fun run() {
            player?.let {
                if (it.isPlaying) PlayerState.positionMs = it.currentPosition.toLong()
            }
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
                if (PlayerState.queue.isNotEmpty()) {
                    playAt(start.coerceIn(0, PlayerState.queue.size - 1))
                }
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

    fun playAt(i: Int) {
        val track = PlayerState.queue.getOrNull(i) ?: return
        PlayerState.index = i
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

    /**
     * A track's file was deleted from the library: drop it from the queue.
     * If it was the current track, skip to the next one — or stop cleanly
     * when nothing is left.
     */
    private fun removeFromQueue(path: String) {
        val q = PlayerState.queue
        val idx = q.indexOfFirst { it.path == path }
        if (idx < 0) return
        val wasCurrent = idx == PlayerState.index
        val newQ = q.filterIndexed { i, _ -> i != idx }
        PlayerState.queue = newQ
        when {
            newQ.isEmpty() -> {
                PlayerState.index = -1
                PlayerState.isPlaying = false
                PlayerState.positionMs = 0
                PlayerState.durationMs = 0
                try { player?.reset() } catch (e: Exception) { }
                pushState()
                try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) { }
            }
            wasCurrent -> playAt(idx.coerceAtMost(newQ.size - 1))
            idx < PlayerState.index -> PlayerState.index -= 1
        }
        MusicWidget.refresh(this)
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
        requestFocus()
        player?.start()
        PlayerState.isPlaying = true
        pushState()
        PlayerState.current?.let { startForeground(NOTIF_ID, buildNotification(it)) }
        MusicWidget.refresh(this)
    }

    fun pause() {
        player?.pause()
        PlayerState.isPlaying = false
        pushState()
        PlayerState.current?.let {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(it))
        }
        MusicWidget.refresh(this)
    }

    fun stopPlayback() {
        player?.stop()
        PlayerState.isPlaying = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun next() {
        val q = PlayerState.queue
        if (q.isEmpty()) return
        val n = if (PlayerState.shuffle && q.size > 1) {
            var r = Random.nextInt(q.size)
            if (r == PlayerState.index) r = (r + 1) % q.size
            r
        } else (PlayerState.index + 1) % q.size
        playAt(n)
    }

    fun prev() {
        val q = PlayerState.queue
        if (q.isEmpty()) return
        if ((player?.currentPosition ?: 0) > 3000) {
            seekTo(0)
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
        val q = PlayerState.queue
        if (q.isEmpty()) return
        when (PlayerState.repeatMode) {
            RepeatMode.ONE -> playAt(PlayerState.index)
            // ALL: advance with wrap (next() wraps, or jumps randomly
            // when shuffle is on) — the queue loops forever.
            RepeatMode.ALL -> next()
            RepeatMode.OFF -> {
                // Advance WITHOUT wrapping; at the last queue position
                // the playback stops. With shuffle on this stays the
                // simple rule: a track that ends while sitting at the
                // last queue position ends playback; otherwise next()
                // jumps randomly as usual.
                if (PlayerState.index >= q.size - 1) {
                    stopAtEnd()
                } else if (PlayerState.shuffle) {
                    next()
                } else {
                    playAt(PlayerState.index + 1)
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
            AudioManager.AUDIOFOCUS_GAIN -> player?.setVolume(1f, 1f)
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
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let {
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
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { builder.setLargeIcon(it) }
        }
        return builder.build()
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
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_POSITION = "position"
        const val EXTRA_PATH = "path"
        const val EXTRA_PATHS = "paths"
        const val EXTRA_INDEX = "index"
        const val EXTRA_MINUTES = "minutes"
    }
}
