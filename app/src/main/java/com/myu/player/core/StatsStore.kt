package com.myu.player.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local-only listening stats persistence (v0.5.2).
 *
 * Play events live in the "stats" SharedPreferences file as one JSON
 * array — which also puts them in the app-data backup payload for
 * free (Backup.SETTINGS_FILES includes "stats"; schema stays 2,
 * additive). Capped at [MAX_EVENTS] sessions, oldest dropped first.
 * Genre comes from the file's own ID3 TCON tag, read once per track
 * on a background thread (Id3.read loads the whole file) and cached
 * by path; untagged/non-MP3 tracks simply have no genre.
 */
object StatsStore {

    private const val MAX_EVENTS = 20_000
    private val lock = Any()

    private fun prefs(context: Context) =
        context.getSharedPreferences("stats", Context.MODE_PRIVATE)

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

    /** Insert or replace a session (periodic flush upserts by id). */
    fun upsert(context: Context, event: PlayEvent) {
        if (event.listenedMs < 1_000) return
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
     * ("" = checked, none). BLOCKING and reads the whole file via
     * Id3 — call on a background thread only.
     */
    fun genreFor(context: Context, track: Track): String? {
        synchronized(lock) {
            val cache = try {
                JSONObject(prefs(context).getString("genre_cache", "{}") ?: "{}")
            } catch (e: Exception) {
                JSONObject()
            }
            if (cache.has(track.path)) {
                return cache.optString(track.path).ifBlank { null }
            }
            val raw = try {
                Id3.read(File(track.path))?.genre
            } catch (e: Exception) {
                null
            }
            val genre = normalizeGenre(raw)
            cache.put(track.path, genre ?: "")
            prefs(context).edit().putString("genre_cache", cache.toString()).apply()
            return genre
        }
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
