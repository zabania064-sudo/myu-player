package com.myu.player.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Loop mode for automatic advance when a track ends. */
enum class RepeatMode { OFF, ALL, ONE }

/**
 * The one shared playback state. The service writes it, the UI and the
 * widget read it. Deliberately boring: a personal app doesn't need a
 * flow graph to know which song is playing.
 */
object PlayerState {
    var queue: List<Track> by mutableStateOf(emptyList())
    var index: Int by mutableStateOf(-1)
    var isPlaying: Boolean by mutableStateOf(false)
    var positionMs: Long by mutableStateOf(0)
    var durationMs: Long by mutableStateOf(0)
    var shuffle: Boolean by mutableStateOf(false)

    /** 3-state loop mode (replaces the old repeatOne boolean). Default ALL
     *  preserves the shipped behavior: the queue used to loop forever. */
    var repeatMode: RepeatMode by mutableStateOf(RepeatMode.ALL)
    var sleepMinutesLeft: Int by mutableStateOf(0) // 0 = timer off

    /**
     * The track actually playing when it came from the user queue: a
     * user-queued track plays WITHOUT moving [index] — the natural
     * list keeps its place (the "anchor") so that when the user queue
     * drains, playback resumes the list right after the anchor. Null
     * while a natural-list track is playing.
     */
    var currentOverride: Track? by mutableStateOf(null)

    val current: Track? get() = currentOverride ?: queue.getOrNull(index)

    /**
     * The user-managed UP NEXT queue ("Play next" / "Add to queue"),
     * in the order the tracks will play. It takes priority over the
     * natural list order AND over shuffle; repeat-one still replays
     * the current track on auto-advance (the queue advances on manual
     * Next or when repeat is ALL/OFF). Persisted by the service
     * (ordered paths) so it survives process death.
     */
    var userQueue: List<Track> by mutableStateOf(emptyList())

    /** Human label of the list the natural queue came from ("Tracks",
     *  an album or playlist name…) — the Up Next view's divider. */
    var queueSource: String by mutableStateOf("")

    /** Bumped whenever the track changes so cover/lyrics views reload. */
    var trackVersion: Int by mutableStateOf(0)

    /** MediaPlayer audio session, for the equalizer. 0 = none yet. */
    var audioSessionId: Int by mutableStateOf(0)

    /**
     * AudioDeviceInfo id of the device playback is actually routed to
     * right now (-1 = unknown). Written by the service's routing
     * listener, so it also tracks changes made outside the app
     * (headphones unplugged, Bluetooth dropped). The Now Playing
     * output picker reads it to mark the active output.
     */
    var routedDeviceId: Int by mutableStateOf(-1)

    /**
     * Now Playing disc rotation, kept OUTSIDE the composable so it never
     * restarts from zero: the screen can leave and re-enter composition,
     * the track can change, playback can pause — the angle just carries
     * on from here. Plain var on purpose: it is read in the draw phase
     * (graphicsLayer), not in composition.
     */
    var discAngle: Float = 0f

    /** Widget "open the app" taps bump this when something is playing;
     *  the UI watches it and jumps to Now Playing. */
    var nowPlayingRequests: Int by mutableStateOf(0)
}
