package com.myu.player.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Local-only listening stats persistence (v0.5.2, threading fixed v0.5.3).
 *
 * Play events live in the "stats" SharedPreferences file as one JSON
 * array — which also puts them in the app-data backup payload for
 * free (Backup.SETTINGS_FILES includes "stats"; schema stays 2,
 * additive). Capped at [MAX_EVENTS] sessions, oldest dropped first.
 *
 * Threading (checker sev2): an upsert re-parses and re-serializes up
 * to 20k sessions, so it NEVER runs on the caller's thread — the
 * service's ticker/pause/next paths only enqueue. Writes drain on
 * one bounded background thread, coalesced by session id (a 15s
 * flush superseded by a newer snapshot of the same session is
 * replaced, not queued behind it). Genre lookups run on their own
 * single thread with a small bounded queue (oldest dropped on a
 * skip-spree — its callback simply never fires, and the service
 * already ignores genres for sessions that have moved on). The
 * genre file IO happens OUTSIDE [lock] and reads only the ID3 tag
 * region (Id3.readGenre seeks past frame bodies); the lock is held
 * only for the brief cache check/store, so a slow file can no
 * longer stall stats writes or the recap read.
 */
object StatsStore {

    private const val MAX_EVENTS = 20_000
    private val lock = Any()

    private fun daemonFactory(name: String) = ThreadFactory { r ->
        Thread(r, name).apply { isDaemon = true }
    }

    /** Single writer: upserts stay in submission order per session. */
    private val writeExecutor =
        Executors.newSingleThreadExecutor(daemonFactory("stats-write"))

    /** Single genre reader, queue of 4, oldest dropped when full. */
    private val genreExecutor = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(4),
        daemonFactory("stats-genre"),
        ThreadPoolExecutor.DiscardOldestPolicy()
    )

    // Coalescing queue for writes: latest snapshot per session id.
    private val pendingLock = Any()
    private val pending = LinkedHashMap<String, PlayEvent>()
    private var writeScheduled = false

    private fun prefs(context: Context) =
        context.getSharedPreferences("stats", Context.MODE_PRIVATE)

    /** BLOCKING full parse — call off the main thread. */
    fun events(context: Context): List<PlayEvent> = synchronized(lock) {
        val raw = prefs(context).getString("events", null) ?: return emptyList()
        try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                try {
                    val o = arr.getJSONObject(i)
                    val hours = mutableMapOf<Int, Long>()
                    o.optJSONObject("hourMs")?.let { h ->
                        val keys = h.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            k.toIntOrNull()?.let { hours[it] = h.optLong(k) }
                        }
                    }
                    PlayEvent(
                        id = o.getString("id"),
                        startMs = o.getLong("startMs"),
                        path = o.optString("path"),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        album = o.optString("album"),
                        genre = o.optString("genre").ifBlank { null },
                        listenedMs = o.getLong("listenedMs"),
                        durationMs = o.optLong("durationMs"),
                        completed = o.optBoolean("completed"),
                        skipped = o.optBoolean("skipped"),
                        hourMs = hours
                    )
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Insert or replace a session (periodic flush upserts by id).
     * Returns immediately; the parse/serialize/write happens on the
     * single background writer, coalesced per session id.
     */
    fun upsert(context: Context, event: PlayEvent) {
        if (event.listenedMs < 1_000) return
        val appContext = context.applicationContext
        synchronized(pendingLock) {
            pending[event.id] = event
            if (writeScheduled) return
            writeScheduled = true
        }
        writeExecutor.execute { drainWrites(appContext) }
    }

    private fun drainWrites(context: Context) {
        while (true) {
            val batch = synchronized(pendingLock) {
                if (pending.isEmpty()) {
                    writeScheduled = false
                    return
                }
                val values = pending.values.toList()
                pending.clear()
                values
            }
            for (event in batch) {
                try {
                    upsertBlocking(context, event)
                } catch (e: Exception) {
                    // A failed stats write must never take playback down.
                }
            }
        }
    }

    private fun upsertBlocking(context: Context, event: PlayEvent) {
        synchronized(lock) {
            val current = events(context).toMutableList()
            val idx = current.indexOfFirst { it.id == event.id }
            if (idx >= 0) current[idx] = event else current.add(event)
            val capped = if (current.size > MAX_EVENTS) {
                current.takeLast(MAX_EVENTS)
            } else {
                current
            }
            val arr = JSONArray()
            for (e in capped) {
                val hours = JSONObject()
                for ((h, ms) in e.hourMs) hours.put(h.toString(), ms)
                arr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("startMs", e.startMs)
                        .put("path", e.path)
                        .put("title", e.title)
                        .put("artist", e.artist)
                        .put("album", e.album)
                        .put("genre", e.genre ?: "")
                        .put("listenedMs", e.listenedMs)
                        .put("durationMs", e.durationMs)
                        .put("completed", e.completed)
                        .put("skipped", e.skipped)
                        .put("hourMs", hours)
                )
            }
            prefs(context).edit().putString("events", arr.toString()).apply()
        }
    }

    /**
     * Genre for a track from its ID3 TCON tag, cached by path
     * ("" = checked, none). Runs on the bounded genre thread; the
     * tag-region file read happens outside [lock]. [callback] fires
     * on that background thread (post to main if touching UI), or
     * not at all if the request was dropped from a full queue.
     */
    fun requestGenre(context: Context, track: Track, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        genreExecutor.execute {
            val genre = try {
                genreBlocking(appContext, track)
            } catch (e: Exception) {
                null
            }
            callback(genre)
        }
    }

    private fun genreBlocking(context: Context, track: Track): String? {
        synchronized(lock) {
            val cache = readGenreCache(context)
            if (cache.has(track.path)) {
                return cache.optString(track.path).ifBlank { null }
            }
        }
        // File IO with NO lock held, tag region only.
        val genre = normalizeGenre(
            try {
                Id3.readGenre(File(track.path))
            } catch (e: Exception) {
                null
            }
        )
        synchronized(lock) {
            val cache = readGenreCache(context)
            // Another lookup may have filled it while we read; keep
            // whichever landed first, they read the same file.
            if (!cache.has(track.path)) {
                cache.put(track.path, genre ?: "")
                prefs(context).edit()
                    .putString("genre_cache", cache.toString()).apply()
            }
        }
        return genre
    }

    private fun readGenreCache(context: Context): JSONObject = try {
        JSONObject(prefs(context).getString("genre_cache", "{}") ?: "{}")
    } catch (e: Exception) {
        JSONObject()
    }

    /** "J-Pop; Anime" -> "J-Pop"; ID3v1 "(17)" codes -> null (unknown). */
    fun normalizeGenre(raw: String?): String? {
        val first = raw?.split(';', ',', '/')?.firstOrNull()?.trim()
            ?.takeIf { it.isNotBlank() } ?: return null
        if (first.matches(Regex("""\(\d+\)"""))) return null
        return first.replace(Regex("""^\(\d+\)\s*"""), "").trim()
            .ifBlank { null }
    }
}
