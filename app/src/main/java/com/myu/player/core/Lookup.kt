package com.myu.player.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Online lookups for the embed-fixer. Lyrics from LRCLib (free, no key),
 * cover art from the iTunes Search API (600x600 swap, same standard as
 * the big library rebuild). Both are strictly best-effort: when they find
 * nothing, the fixer's manual mode is the answer — by design.
 */
object Lookup {

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /**
     * Duration tolerance (checker sev2): a candidate whose duration
     * differs from the track's by more than 10s is a different cut —
     * its timings/lyrics would drift, so reject it. Unknown durations
     * (0 on either side) cannot be judged and pass.
     */
    private fun durationOk(candidateSec: Int, trackSec: Int): Boolean =
        trackSec <= 0 || candidateSec <= 0 ||
            kotlin.math.abs(candidateSec - trackSec) <= 10

    private fun getJson(url: String): String? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", "MyuPlayer/1.0")
            if (conn.responseCode != 200) {
                conn.disconnect()
                return null
            }
            val text = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            text
        } catch (e: Exception) {
            null
        }
    }

    /** Plain (unsynced) lyrics for a track, or null. Synced LRC text is returned as-is when plain is absent. */
    fun lyrics(artist: String, title: String, durationSec: Int): String? {
        val exact = getJson(
            "https://lrclib.net/api/get?artist_name=${enc(artist)}&track_name=${enc(title)}&duration=$durationSec"
        )
        if (exact != null) {
            try {
                val o = JSONObject(exact)
                if (!durationOk(o.optInt("duration", 0), durationSec)) {
                    // wrong cut — fall through to search
                } else {
                val plain = o.optString("plainLyrics")
                if (plain.isNotBlank()) return plain
                val synced = o.optString("syncedLyrics")
                if (synced.isNotBlank()) return stripTimestamps(synced)
                }
            } catch (e: Exception) {
            }
        }
        val search = getJson(
            "https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}"
        ) ?: return null
        return try {
            val arr = JSONArray(search)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (!durationOk(o.optInt("duration", 0), durationSec)) continue
                val plain = o.optString("plainLyrics")
                if (plain.isNotBlank()) return plain
                val synced = o.optString("syncedLyrics")
                if (synced.isNotBlank()) return stripTimestamps(synced)
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Synced LRC text from LRCLIB, or null. Exact match first, then
     * search, preferring the candidate whose duration is closest to
     * the track's (a wrong-duration LRC drifts). Used by the synced
     * lyrics panel; the result is cached by LyricsSync.
     */
    fun syncedLyrics(artist: String, title: String, durationSec: Int): String? {
        val exact = getJson(
            "https://lrclib.net/api/get?artist_name=${enc(artist)}&track_name=${enc(title)}&duration=$durationSec"
        )
        if (exact != null) {
            try {
                val o = JSONObject(exact)
                val synced = o.optString("syncedLyrics")
                if (synced.isNotBlank() &&
                    durationOk(o.optInt("duration", 0), durationSec)
                ) return synced
            } catch (e: Exception) {
            }
        }
        val search = getJson(
            "https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}"
        ) ?: return null
        return try {
            val arr = JSONArray(search)
            var best: String? = null
            var bestDelta = Int.MAX_VALUE
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val synced = o.optString("syncedLyrics")
                if (synced.isBlank()) continue
                if (!durationOk(o.optInt("duration", 0), durationSec)) continue
                val delta = kotlin.math.abs(o.optInt("duration", durationSec) - durationSec)
                if (delta < bestDelta) { bestDelta = delta; best = synced }
            }
            best
        } catch (e: Exception) {
            null
        }
    }

    private fun stripTimestamps(lrc: String): String =
        lrc.lines().joinToString("\n") { it.replace(Regex("^\\[\\d+:\\d+[.:]\\d+\\]\\s?"), "") }.trim()

    /** 600x600 cover art bytes from iTunes, or null. */
    fun cover(artist: String, title: String): ByteArray? {
        val term = enc("$artist $title")
        val json = getJson("https://itunes.apple.com/search?term=$term&entity=song&limit=3") ?: return null
        return try {
            val results = JSONObject(json).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val art = results.getJSONObject(i).optString("artworkUrl100")
                if (art.isNotBlank()) {
                    val big = art.replace("100x100bb.jpg", "600x600bb.jpg")
                    val conn = URL(big).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10000
                    conn.readTimeout = 15000
                    if (conn.responseCode == 200) {
                        val bytes = conn.inputStream.readBytes()
                        conn.disconnect()
                        if (bytes.size > 2000) return bytes
                    } else {
                        conn.disconnect()
                    }
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }
}
