package com.myu.player.core

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Synced lyrics (LRC) resolution, in priority order (v0.5.0):
 *  1. Sidecar `.lrc` beside the audio file (same basename) — this is
 *     where CloneDL will drop fetched LRC at download time; Music
 *     reads it first and never writes next to the user's files.
 *  2. Embedded lyrics text that already carries LRC timestamps.
 *  3. App-private cache of a previous LRCLIB fetch.
 *  4. LRCLIB fetch (network; INTERNET already declared for Lookup),
 *     cached in app data and included in the backup payload.
 *
 * Per-track timing offset (+/-) and the JP/Romaji/EN tab choice are
 * remembered in the same "lyrics" prefs file (also backed up).
 * Untimed embedded variants (JP / Romaji / EN) stay as they were;
 * when a synced line list exists and a variant's non-blank line count
 * matches it, the variant inherits the timings (LYRICS_SYNC_SPEC rule).
 */
object LyricsSync {

    data class Line(val timeMs: Long, val text: String)

    data class Resolved(
        val lines: List<Line>,
        /** "sidecar" | "embedded" | "cache" | "lrclib" */
        val source: String
    )

    private val TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun hasTimestamps(text: String): Boolean = TAG.containsMatchIn(text)

    /** Parse LRC text. Multiple time tags per line expand to multiple
     *  lines; metadata tags ([ti:], [ar:], [offset:]…) are ignored —
     *  the per-track user offset is the one timing adjustment. */
    fun parse(lrc: String): List<Line> {
        val out = mutableListOf<Line>()
        for (raw in lrc.lines()) {
            val tags = TAG.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val text = raw.replace(TAG, "").trim()
            for (tag in tags) {
                val min = tag.groupValues[1].toLongOrNull() ?: continue
                val sec = tag.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = tag.groupValues[3]
                val fracMs = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100
                    2 -> fracRaw.toLong() * 10
                    else -> fracRaw.take(3).toLong()
                }
                out += Line(min * 60_000 + sec * 1000 + fracMs, text)
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** Sidecar .lrc beside the audio file, or null. Read-only. */
    fun sidecar(track: Track): File? {
        val audio = File(track.path)
        val dir = audio.parentFile ?: return null
        val base = audio.nameWithoutExtension
        for (ext in listOf("lrc", "LRC")) {
            val f = File(dir, "$base.$ext")
            if (f.isFile && f.length() > 0) return f
        }
        return null
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("lyrics", Context.MODE_PRIVATE)

    private fun jsonMap(context: Context, key: String): JSONObject =
        try { JSONObject(prefs(context).getString(key, "{}") ?: "{}") }
        catch (e: Exception) { JSONObject() }

    fun cachedLrc(context: Context, track: Track): String? =
        jsonMap(context, "cache").optString(track.path).takeIf { it.isNotBlank() }

    fun cacheLrc(context: Context, track: Track, lrc: String) {
        val cache = jsonMap(context, "cache")
        cache.put(track.path, lrc)
        val misses = jsonMap(context, "misses")
        misses.remove(track.path)
        prefs(context).edit()
            .putString("cache", cache.toString())
            .putString("misses", misses.toString())
            .apply()
    }

    /** A recent LRCLIB miss is remembered for a week so opening the
     *  lyrics panel doesn't refetch on every play. */
    private fun recentlyMissed(context: Context, track: Track): Boolean {
        val ts = jsonMap(context, "misses").optLong(track.path, 0L)
        return ts > 0 && System.currentTimeMillis() - ts < 7L * 24 * 3600 * 1000
    }

    private fun rememberMiss(context: Context, track: Track) {
        val misses = jsonMap(context, "misses")
        misses.put(track.path, System.currentTimeMillis())
        prefs(context).edit().putString("misses", misses.toString()).apply()
    }

    fun offsetMs(context: Context, track: Track): Long =
        jsonMap(context, "offsets").optLong(track.path, 0L)

    fun setOffsetMs(context: Context, track: Track, offsetMs: Long) {
        val offsets = jsonMap(context, "offsets")
        if (offsetMs == 0L) offsets.remove(track.path) else offsets.put(track.path, offsetMs)
        prefs(context).edit().putString("offsets", offsets.toString()).apply()
    }

    /** Remembered lyrics-variant tab (JP/Romaji/EN), per track. */
    fun variantChoice(context: Context, track: Track): Int =
        jsonMap(context, "variants").optInt(track.path, 0)

    fun setVariantChoice(context: Context, track: Track, index: Int) {
        val variants = jsonMap(context, "variants")
        variants.put(track.path, index)
        prefs(context).edit().putString("variants", variants.toString()).apply()
    }

    /**
     * Resolve synced lines for a track. Blocking (file + maybe network)
     * — call on IO. [allowFetch] false = local sources only.
     */
    fun resolve(context: Context, track: Track, allowFetch: Boolean = true): Resolved? {
        sidecar(track)?.let { f ->
            val text = try { f.readText() } catch (e: Exception) { null }
            if (text != null) {
                val lines = parse(text)
                if (lines.isNotEmpty()) return Resolved(lines, "sidecar")
            }
        }
        for (entry in Library.embeddedLyrics(track)) {
            if (hasTimestamps(entry.text)) {
                val lines = parse(entry.text)
                if (lines.isNotEmpty()) return Resolved(lines, "embedded")
            }
        }
        cachedLrc(context, track)?.let { lrc ->
            val lines = parse(lrc)
            if (lines.isNotEmpty()) return Resolved(lines, "cache")
        }
        if (!allowFetch || recentlyMissed(context, track)) return null
        val fetched = Lookup.syncedLyrics(
            track.artist, track.title, (track.durationMs / 1000).toInt()
        )
        if (fetched.isNullOrBlank() || parse(fetched).isEmpty()) {
            rememberMiss(context, track)
            return null
        }
        cacheLrc(context, track, fetched)
        return Resolved(parse(fetched), "lrclib")
    }

    /**
     * Map an untimed variant's lines onto synced timings when the
     * non-blank line counts match exactly; null otherwise (no guessing).
     */
    fun alignVariant(variantText: String, synced: List<Line>): List<Line>? {
        val texts = variantText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val timed = synced.filter { it.text.isNotBlank() }
        if (texts.isEmpty() || texts.size != timed.size) return null
        return timed.mapIndexed { i, line -> Line(line.timeMs, texts[i]) }
    }
}
