package com.myu.player.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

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
    var repeatOne: Boolean by mutableStateOf(false)
    var sleepMinutesLeft: Int by mutableStateOf(0) // 0 = timer off

    val current: Track? get() = queue.getOrNull(index)

    /** Bumped whenever the track changes so cover/lyrics views reload. */
    var trackVersion: Int by mutableStateOf(0)

    /** MediaPlayer audio session, for the equalizer. 0 = none yet. */
    var audioSessionId: Int by mutableStateOf(0)
}
