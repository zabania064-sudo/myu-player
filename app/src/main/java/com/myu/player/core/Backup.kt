package com.myu.player.core

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Google Drive backup, v1 style: the user picks a folder once with the
 * system picker (a Drive folder works — Drive is a documents provider),
 * and "Back up now" copies every library file that isn't already there
 * at the same size. Manual, honest, no account plumbing.
 */
object Backup {

    private const val PREFS = "backup"
    private const val KEY_URI = "tree_uri"

    fun savedTree(context: Context): Uri? {
        val s = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URI, null)
        return s?.let { Uri.parse(it) }
    }

    fun saveTree(context: Context, uri: Uri) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_URI, uri.toString()).apply()
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) {
        }
    }

    data class Result(val copied: Int, val skipped: Int, val failed: Int)

    fun runBackup(context: Context, onProgress: (Int, Int) -> Unit): Result? {
        val uri = savedTree(context) ?: return null
        val tree = DocumentFile.fromTreeUri(context, uri) ?: return null
        var copied = 0
        var skipped = 0
        var failed = 0
        val all = Library.tracks
        all.forEachIndexed { idx, track ->
            val src = File(track.path)
            val existing = tree.findFile(src.name)
            if (existing != null && existing.length() == src.length()) {
                skipped++
            } else {
                try {
                    val dest = existing ?: tree.createFile("audio/mpeg", src.name)
                    if (dest == null) {
                        failed++
                    } else {
                        context.contentResolver.openOutputStream(dest.uri, "wt")?.use { out ->
                            src.inputStream().use { it.copyTo(out) }
                        }
                        copied++
                    }
                } catch (e: Exception) {
                    failed++
                }
            }
            onProgress(idx + 1, all.size)
        }
        return Result(copied, skipped, failed)
    }

    // ---- App-data backup (v0.4.3) --------------------------------------
    //
    // runBackup above copies the media FILES. This half covers the
    // app's DATA: one versioned JSON file (myu-player-backup.json) in
    // the same user-picked SAF folder, holding music playlists +
    // favorites, video playlists + resume positions, IPTV playlists +
    // favorites, and both modes' settings (typed SharedPreferences
    // dumps). The file only ever lands in the SAF tree the user picked
    // — never in a local folder the library scans — so a backup can
    // never feed back into the library as media.

    const val DATA_FILE_NAME = "myu-player-backup.json"

    /** Data-backup schema. v1 was a music-only first cut; the restorer
     *  accepts v1 and v2, and any section a file lacks is left
     *  untouched on restore. */
    const val DATA_SCHEMA = 2

    /** Settings files that make up "the app settings for both modes".
     *  Deliberately excluded: "queue" (transient playback state),
     *  "crashlog", and "backup" itself (it holds THIS device's picked
     *  folder URI — restoring it elsewhere would be wrong). */
    // "eq" (bands/presets/per-device/shaping/custom presets) and
    // "lyrics" (LRCLIB cache, per-track offsets, variant choices)
    // joined in v0.5.0; "stats" (listening events + genre cache) in
    // v0.5.2. Schema stays 2: the new sections are additive and older
    // restorers simply ignore prefs files they don't know.
    private val SETTINGS_FILES =
        listOf("ui", "widget", "video", "library", "playback", "app", "eq", "lyrics", "stats")

    fun buildDataJson(context: Context): JSONObject {
        val root = JSONObject()
        root.put("app", "com.myu.player")
        root.put("schema", DATA_SCHEMA)
        root.put("created", System.currentTimeMillis())

        val musicStore = PlaylistStore(context)
        val music = JSONObject()
        val mps = JSONArray()
        for (p in musicStore.playlists()) {
            val o = JSONObject().put("name", p.name).put("paths", JSONArray(p.paths.toList()))
            p.cover?.let { o.put("cover", it) }
            mps.put(o)
        }
        music.put("playlists", mps)
        music.put("favorites", JSONArray(musicStore.favorites().toList()))
        root.put("music", music)

        val videoStore = VideoStore(context)
        val video = JSONObject()
        val vps = JSONArray()
        for (p in videoStore.playlists()) {
            vps.put(JSONObject().put("name", p.name).put("paths", JSONArray(p.paths.toList())))
        }
        video.put("playlists", vps)
        val resume = JSONObject()
        for ((k, v) in videoStore.resumeMap()) resume.put(k, v)
        video.put("resume", resume)
        root.put("video", video)

        val iptvStore = IptvStore(context)
        val iptv = JSONObject()
        val ips = JSONArray()
        for (pl in iptvStore.playlists()) {
            val chans = JSONArray()
            for (ch in pl.channels) {
                chans.put(
                    JSONObject().put("name", ch.name).put("url", ch.url)
                        .put("group", ch.group).put("logo", ch.logo).put("tvgId", ch.tvgId)
                )
            }
            ips.put(
                JSONObject().put("name", pl.name).put("source", pl.source)
                    .put("isFile", pl.isFile).put("channels", chans)
            )
        }
        iptv.put("playlists", ips)
        iptv.put("favorites", JSONArray(iptvStore.favorites().toList()))
        root.put("iptv", iptv)

        val settings = JSONObject()
        for (name in SETTINGS_FILES) settings.put(name, dumpPrefs(context, name))
        root.put("settings", settings)
        return root
    }

    private fun dumpPrefs(context: Context, name: String): JSONObject {
        val out = JSONObject()
        val all = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
        for ((key, value) in all) {
            val entry = JSONObject()
            when (value) {
                is String -> { entry.put("t", "s"); entry.put("v", value) }
                is Boolean -> { entry.put("t", "b"); entry.put("v", value) }
                is Int -> { entry.put("t", "i"); entry.put("v", value) }
                is Long -> { entry.put("t", "l"); entry.put("v", value) }
                is Float -> { entry.put("t", "f"); entry.put("v", value.toDouble()) }
                is Set<*> -> {
                    entry.put("t", "ss")
                    entry.put("v", JSONArray(value.filterIsInstance<String>()))
                }
                else -> continue
            }
            out.put(key, entry)
        }
        return out
    }

    /** Write the data backup into the picked folder. False = no folder
     *  picked, folder gone, or the write failed. */
    fun writeDataBackup(context: Context): Boolean {
        return try {
            val uri = savedTree(context) ?: return false
            val tree = DocumentFile.fromTreeUri(context, uri) ?: return false
            val dest = tree.findFile(DATA_FILE_NAME)
                ?: tree.createFile("application/json", DATA_FILE_NAME)
                ?: return false
            val bytes = buildDataJson(context).toString().toByteArray(Charsets.UTF_8)
            context.contentResolver.openOutputStream(dest.uri, "wt")?.use { it.write(bytes) }
                ?: return false
            true
        } catch (e: Exception) {
            false
        }
    }

    /** The parsed data backup from the picked folder, or null when
     *  there is none or it doesn't parse. */
    fun readDataBackup(context: Context): JSONObject? {
        return try {
            val uri = savedTree(context) ?: return null
            val tree = DocumentFile.fromTreeUri(context, uri) ?: return null
            val file = tree.findFile(DATA_FILE_NAME) ?: return null
            val text = context.contentResolver.openInputStream(file.uri)
                ?.bufferedReader()?.readText() ?: return null
            JSONObject(text)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Restore a data backup. EVERYTHING is parsed and validated into
     * local values first; only when the whole file checks out is
     * anything applied, so a malformed file changes nothing. Sections
     * a file doesn't carry are left as they are. Returns null on
     * success, or a short error message.
     */
    fun restoreData(context: Context, root: JSONObject): String? {
        val schema = root.optInt("schema", 1)
        if (schema < 1 || schema > DATA_SCHEMA) {
            return "That backup was made by a newer app version."
        }
        // ---- Validate phase: parse into locals, apply nothing yet. ----
        var musicPlaylists: List<PlaylistStore.Playlist>? = null
        var musicFavorites: Set<String>? = null
        var videoPlaylists: List<VideoPlaylist>? = null
        var videoResume: Map<String, Long>? = null
        var iptvPlaylists: List<IptvPlaylist>? = null
        var iptvFavorites: Set<String>? = null
        var settingsPlan: List<Pair<String, List<Triple<String, String, Any>>>>? = null
        try {
            root.optJSONObject("music")?.let { m ->
                m.optJSONArray("playlists")?.let { arr ->
                    val out = mutableListOf<PlaylistStore.Playlist>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        out.add(
                            PlaylistStore.Playlist(
                                o.getString("name"),
                                stringList(o.getJSONArray("paths")).toMutableList(),
                                o.optString("cover").takeIf { it.isNotBlank() }
                            )
                        )
                    }
                    musicPlaylists = out
                }
                m.optJSONArray("favorites")?.let { musicFavorites = stringList(it).toSet() }
            }
            root.optJSONObject("video")?.let { v ->
                v.optJSONArray("playlists")?.let { arr ->
                    val out = mutableListOf<VideoPlaylist>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        out.add(
                            VideoPlaylist(
                                o.getString("name"),
                                stringList(o.getJSONArray("paths")).toMutableList()
                            )
                        )
                    }
                    videoPlaylists = out
                }
                v.optJSONObject("resume")?.let { r ->
                    val out = HashMap<String, Long>()
                    val keys = r.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        out[k] = r.getLong(k)
                    }
                    videoResume = out
                }
            }
            root.optJSONObject("iptv")?.let { ip ->
                ip.optJSONArray("playlists")?.let { arr ->
                    val out = mutableListOf<IptvPlaylist>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val chans = mutableListOf<IptvChannel>()
                        val ca = o.getJSONArray("channels")
                        for (j in 0 until ca.length()) {
                            val co = ca.getJSONObject(j)
                            chans.add(
                                IptvChannel(
                                    name = co.getString("name"),
                                    url = co.getString("url"),
                                    group = co.optString("group"),
                                    logo = co.optString("logo"),
                                    tvgId = co.optString("tvgId")
                                )
                            )
                        }
                        out.add(
                            IptvPlaylist(
                                name = o.getString("name"),
                                source = o.getString("source"),
                                isFile = o.getBoolean("isFile"),
                                channels = chans
                            )
                        )
                    }
                    iptvPlaylists = out
                }
                ip.optJSONArray("favorites")?.let { iptvFavorites = stringList(it).toSet() }
            }
            root.optJSONObject("settings")?.let { s ->
                val plan = mutableListOf<Pair<String, List<Triple<String, String, Any>>>>()
                for (file in SETTINGS_FILES) {
                    val fo = s.optJSONObject(file) ?: continue
                    val entries = mutableListOf<Triple<String, String, Any>>()
                    val keys = fo.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val e = fo.getJSONObject(key)
                        val value: Any = when (val t = e.getString("t")) {
                            "s" -> e.getString("v")
                            "b" -> e.getBoolean("v")
                            "i" -> e.getInt("v")
                            "l" -> e.getLong("v")
                            "f" -> e.getDouble("v")
                            "ss" -> stringList(e.getJSONArray("v")).toSet()
                            else -> throw IllegalArgumentException("unknown type $t")
                        }
                        entries.add(Triple(key, e.getString("t"), value))
                    }
                    plan.add(file to entries)
                }
                settingsPlan = plan
            }
        } catch (e: Exception) {
            return "That backup file is damaged or isn't a Myu backup — nothing was changed."
        }
        // ---- Apply phase: the whole file validated, now swap it in. ----
        try {
            musicPlaylists?.let { PlaylistStore(context).setPlaylists(it) }
            musicFavorites?.let { PlaylistStore(context).setFavorites(it) }
            videoPlaylists?.let { VideoStore(context).setPlaylists(it) }
            videoResume?.let { VideoStore(context).replaceResumeMap(it) }
            iptvPlaylists?.let { IptvStore(context).setPlaylists(it) }
            iptvFavorites?.let { IptvStore(context).setFavorites(it) }
            settingsPlan?.let { plan ->
                for ((file, entries) in plan) {
                    val editor = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
                    editor.clear()
                    for ((key, type, value) in entries) {
                        when (type) {
                            "s" -> editor.putString(key, value as String)
                            "b" -> editor.putBoolean(key, value as Boolean)
                            "i" -> editor.putInt(key, value as Int)
                            "l" -> editor.putLong(key, value as Long)
                            "f" -> editor.putFloat(key, (value as Double).toFloat())
                            "ss" -> editor.putStringSet(key, (value as Set<*>).filterIsInstance<String>().toSet())
                        }
                    }
                    editor.apply()
                }
            }
        } catch (e: Exception) {
            return "Restore failed partway — check your data and try again."
        }
        return null
    }

    private fun stringList(arr: JSONArray): List<String> {
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) out.add(arr.getString(i))
        return out
    }
}
