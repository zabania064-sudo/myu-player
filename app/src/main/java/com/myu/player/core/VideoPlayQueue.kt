package com.myu.player.core

/**
 * In-memory handoff for the video player's play queue.
 *
 * Why this exists (v0.4.3 fix): the queue used to travel inside the
 * player activity's Intent extras as three string arrays. An IPTV
 * playlist is one index link with ~12,000 channels, and tapping a
 * channel parceled its whole group's URLs/titles/sublines into one
 * Intent — past Android's ~1 MB Binder limit, so the app died on the
 * tap with TransactionTooLargeException. Lists now stay in memory;
 * the Intent carries only the start index plus a flag.
 *
 * The holder is written immediately before startActivity and read by
 * VideoPlayerActivity.onCreate. If the process died in between, the
 * holder is empty and the activity falls back to its Intent extras
 * (still used by the small single-item launches), then exits
 * gracefully if those are empty too.
 */
object VideoPlayQueue {
    var urls: List<String> = emptyList()
        private set
    var titles: List<String> = emptyList()
        private set
    var sublines: List<String> = emptyList()
        private set

    val isEmpty: Boolean get() = urls.isEmpty()

    fun set(urls: List<String>, titles: List<String>, sublines: List<String>) {
        this.urls = urls
        this.titles = titles
        this.sublines = sublines
    }

    fun clear() {
        urls = emptyList()
        titles = emptyList()
        sublines = emptyList()
    }
}
