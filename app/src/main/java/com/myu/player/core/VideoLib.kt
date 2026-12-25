package com.myu.player.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class VideoFile(
    val path: String,
    val title: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val addedSec: Long
) {
    val folder: String get() = File(path).parentFile?.name ?: ""
    val folderPath: String get() = File(path).parent ?: ""
    val fileName: String get() = File(path).name
    val isStream: Boolean get() = path.startsWith("http://") || path.startsWith("https://")
}

/** All video-mode settings in one place ("video" SharedPreferences). */
object VideoPrefs {
    private fun p(context: Context) =
        context.getSharedPreferences("video", Context.MODE_PRIVATE)

    fun skipSeconds(c: Context) = p(c).getInt("skip_seconds", 80)
    fun doubleTapSeconds(c: Context) = p(c).getInt("doubletap_seconds", 10)
    fun resumeEnabled(c: Context) = p(c).getBoolean("resume_enabled", true)
    fun autoplayNext(c: Context) = p(c).getBoolean("autoplay_next", false)
    /** 0 = Fit, 1 = Fill, 2 = Zoom */
    fun defaultAspect(c: Context) = p(c).getInt("default_aspect", 0)
    fun swipeSeek(c: Context) = p(c).getBoolean("swipe_seek", true)
    fun swipeBrightVol(c: Context) = p(c).getBoolean("swipe_brightvol", true)
    /** Orientation lock, persisted across videos and sessions (v0.4.4). */
    fun orientationLocked(c: Context) = p(c).getBoolean("orientation_locked", false)
    fun setOrientationLocked(c: Context, v: Boolean) = putBool(c, "orientation_locked", v)
    fun hwDecoder(c: Context) = p(c).getBoolean("hw_decoder", true)
    /** Subtitle text size as a percentage of the standard size. */
    fun subSizePct(c: Context) = p(c).getInt("sub_size_pct", 100)
    fun subColor(c: Context) = p(c).getInt("sub_color", 0xFFFFFFFF.toInt())
    fun subBg(c: Context) = p(c).getBoolean("sub_bg", true)
    /** 0 = Default, 1 = Sans, 2 = Serif, 3 = Mono */
    fun subFont(c: Context) = p(c).getInt("sub_font", 0)
    fun subLang(c: Context) = p(c).getString("sub_lang", "") ?: ""
    fun audioLang(c: Context) = p(c).getString("audio_lang", "") ?: ""
    /** 0 = Auto, 1 = Stereo, 2 = Mono */
    fun channelMode(c: Context) = p(c).getInt("channel_mode", 0)
    fun showHistory(c: Context) = p(c).getBoolean("show_history", true)

    /** Folder filter: null = every discovered folder shows. */
    fun selectedFolders(c: Context): Set<String>? {
        val prefs = p(c)
        if (!prefs.getBoolean("folders_customized", false)) return null
        return prefs.getStringSet("folders_selected", emptySet())?.toSet() ?: emptySet()
    }

    fun setSelectedFolders(c: Context, folders: Set<String>?) {
        val e = p(c).edit()
        if (folders == null) {
            e.putBoolean("folders_customized", false).remove("folders_selected")
        } else {
            e.putBoolean("folders_customized", true).putStringSet("folders_selected", folders)
        }
        e.apply()
    }

    fun putInt(c: Context, key: String, v: Int) = p(c).edit().putInt(key, v).apply()
    fun putBool(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean(key, v).apply()
    fun putString(c: Context, key: String, v: String) = p(c).edit().putString(key, v).apply()
}

/**
 * Video library = MediaStore.Video across every external volume
 * (internal + SD card), ONLY video files, folder-filtered by the
 * user's Video Settings choice. Mirrors the music Library's pattern.
 * [scan] is also the autoscan: entering video mode re-runs it, and
 * because it re-queries MediaStore and stats every file, deleted
 * videos prune themselves out of the list automatically.
 */
object VideoLibrary {

    @Volatile
    var videos: List<VideoFile> = emptyList()
        private set

    @Volatile
    var allFolders: List<String> = emptyList()
        private set

    fun scan(context: Context): List<VideoFile> {
        val out = mutableListOf<VideoFile>()
        val uris = mutableListOf<Uri>()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                for (vol in MediaStore.getExternalVolumeNames(context)) {
                    uris.add(MediaStore.Video.Media.getContentUri(vol))
                }
            } catch (e: Exception) {
            }
        }
        if (uris.isEmpty()) uris.add(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        val proj = arrayOf(
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED
        )
        val seen = mutableSetOf<String>()
        for (uri in uris) {
            try {
                context.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                    val iPath = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                    val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val iW = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                    val iH = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                    val iSize = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val iAdded = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    while (c.moveToNext()) {
                        val path = c.getString(iPath) ?: continue
                        if (!seen.add(path)) continue
                        if (!File(path).exists()) continue
                        val name = c.getString(iName)?.takeIf { it.isNotBlank() }
                            ?: File(path).name
                        out.add(
                            VideoFile(
                                path = path,
                                title = name.substringBeforeLast('.'),
                                durationMs = c.getLong(iDur),
                                width = c.getInt(iW),
                                height = c.getInt(iH),
                                sizeBytes = c.getLong(iSize),
                                addedSec = c.getLong(iAdded)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                // volume unavailable — keep scanning the others
            }
        }
        allFolders = out.map { it.folderPath }.distinct().sortedBy { it.lowercase() }
        val selected = VideoPrefs.selectedFolders(context)
        val filtered = if (selected == null) out else out.filter { it.folderPath in selected }
        val sorted = filtered.sortedBy { it.title.lowercase() }
        videos = sorted
        return sorted
    }
}

/**
 * Sampled, bounded thumbnail cache — same OOM discipline as CoverCache.
 *
 * v0.4.2 pipeline rework (the video list "stutters a bit" fix):
 * MediaMetadataRetriever frame extraction is SLOW (100ms+ per file on
 * a Snapdragon 6) and BLOCKING — a load started for a row that has
 * since scrolled off-screen runs to completion anyway. The old code
 * fired one load per row onto the unbounded Dispatchers.IO pool, so a
 * fling through ~265 videos queued dozens of simultaneous extractions
 * and the 32-entry memory LRU meant scrolling back re-extracted
 * everything. Now:
 *  - a DISK CACHE (cacheDir/vthumbs, keyed by path+mtime+size) makes
 *    every repeat visit a fast JPEG decode instead of an extraction;
 *  - extraction itself runs behind a 2-permit gate whose acquire is
 *    cancellable — rows that leave composition while QUEUED never
 *    start extracting at all, and at most 2 extractions run at once;
 *  - the memory LRU stays in front for the visible window.
 */
object VideoThumbs {
    private const val MAX_PX = 320
    private const val MAX_ENTRIES = 32
    private const val DISK_CAP_BYTES = 24L * 1024 * 1024
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Bitmap>
        ): Boolean = size > MAX_ENTRIES
    }
    private val missing = ConcurrentHashMap<String, Boolean>()

    // Bounds concurrent MMR extractions; acquire() is cancellable, so
    // a queued load whose row left the screen is skipped, not run.
    private val extractGate = Semaphore(2)

    fun get(path: String): Bitmap? = synchronized(lock) { cache[path] }
    fun isMissing(path: String): Boolean = missing.containsKey(path)

    suspend fun load(context: Context, path: String): Bitmap? {
        get(path)?.let { return it }
        if (missing.containsKey(path)) return null
        // Disk cache first — a ≤320px JPEG decode is ~10ms, cheap
        // enough to run ungated even with many rows composing at once.
        val fromDisk = withContext(Dispatchers.IO) {
            diskRead(context, path)
        }
        if (fromDisk != null) {
            synchronized(lock) { cache[path] = fromDisk }
            return fromDisk
        }
        if (missing.containsKey(path)) return null
        return extractGate.withPermit {
            // A twin load for this path may have landed while queued.
            get(path)?.let { return@withPermit it }
            if (missing.containsKey(path)) return@withPermit null
            // Row left composition while waiting for a permit: skip.
            if (!currentCoroutineContext().isActive) return@withPermit null
            val bmp = withContext(Dispatchers.IO) {
                extractFrame(path)
            }
            if (bmp != null) {
                synchronized(lock) { cache[path] = bmp }
                withContext(Dispatchers.IO) {
                    diskWrite(context, path, bmp)
                }
            } else {
                missing[path] = true
            }
            bmp
        }
    }

    private fun extractFrame(path: String): Bitmap? {
        return try {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(path)
                val frame = mmr.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.frameAtTime
                frame?.let { scaleDown(it) }
            } finally {
                mmr.release()
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---- Disk cache (cacheDir/vthumbs) --------------------------------
    // Keyed by path + mtime + size, so a replaced file re-extracts.

    private fun diskFile(context: Context, path: String): File? {
        val f = File(path)
        if (!f.exists()) return null
        val raw = "$path|${f.lastModified()}|${f.length()}"
        val digest = try {
            java.security.MessageDigest.getInstance("MD5").digest(raw.toByteArray())
                .joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            return null
        }
        val dir = File(context.cacheDir, "vthumbs")
        return File(dir, "$digest.jpg")
    }

    private fun diskRead(context: Context, path: String): Bitmap? {
        val df = diskFile(context, path) ?: return null
        if (!df.exists()) return null
        return try {
            BitmapFactory.decodeFile(df.path)
        } catch (e: Exception) {
            null
        }
    }

    private fun diskWrite(context: Context, path: String, bmp: Bitmap) {
        try {
            val df = diskFile(context, path) ?: return
            df.parentFile?.mkdirs()
            val tmp = File(df.parentFile, df.name + ".tmp")
            java.io.FileOutputStream(tmp).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
            }
            tmp.renameTo(df)
            pruneDisk(df.parentFile!!)
        } catch (e: Exception) {
            // cache is best-effort — a failed write just means the
            // next visit extracts again
        }
    }

    private fun pruneDisk(dir: File) {
        try {
            val files = dir.listFiles() ?: return
            var total = files.sumOf { it.length() }
            if (total <= DISK_CAP_BYTES) return
            for (f in files.sortedBy { it.lastModified() }) {
                if (total <= DISK_CAP_BYTES) break
                total -= f.length()
                f.delete()
            }
        } catch (e: Exception) {
        }
    }

    private fun scaleDown(src: Bitmap): Bitmap {
        val maxDim = maxOf(src.width, src.height)
        if (maxDim <= MAX_PX) return src
        val scale = MAX_PX.toFloat() / maxDim
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        return try {
            Bitmap.createScaledBitmap(src, w, h, true)
        } catch (e: Exception) {
            src
        }
    }

    /** Decode an arbitrary bitmap (e.g. an IPTV channel logo) sampled. */
    fun decodeSampled(bytes: ByteArray): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > MAX_PX) sample *= 2
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (e: Exception) {
            null
        }
    }
}

// ---- Persistent video data: resume positions, history, playlists --------

data class HistoryEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val ts: Long,
    val posMs: Long,
    val durMs: Long,
    val isStream: Boolean
)

data class VideoPlaylist(val name: String, val paths: MutableList<String>)

class VideoStore(context: Context) {
    private val file = File(context.filesDir, "video_data.json")
    private var root: JSONObject = loadFromDisk()
    private var diskStamp: String = stamp()

    private fun loadFromDisk(): JSONObject =
        if (file.exists()) {
            try { JSONObject(file.readText()) } catch (e: Exception) { JSONObject() }
        } else JSONObject()

    private fun stamp(): String =
        if (file.exists()) "${file.lastModified()}:${file.length()}" else ""

    /**
     * Several components hold their OWN VideoStore instance over the
     * same file: MainActivity creates one at startup and keeps it for
     * the process lifetime, the player activity creates another. The
     * v0.4.0 bug: each instance parsed the file ONCE at construction
     * and never looked again, so the History tab read MainActivity's
     * startup snapshot ("0 watched" forever, resume lines never
     * appeared) — and any write from the stale instance overwrote the
     * file with that snapshot, wiping what the player had saved.
     * Fix: re-read the file whenever it changed on disk, before every
     * read AND every write, so instances merge instead of clobbering.
     */
    private fun refresh() {
        val s = stamp()
        if (s != diskStamp) {
            root = loadFromDisk()
            diskStamp = s
        }
    }

    private fun save() {
        try {
            file.writeText(root.toString())
            diskStamp = stamp()
        } catch (e: Exception) { }
    }

    // Resume positions, keyed by file path or stream URL.
    fun resumePos(key: String): Long {
        synchronized(LOCK) {
            refresh()
            val o = root.optJSONObject("resume") ?: return 0L
            return o.optLong(key, 0L)
        }
    }

    fun setResume(key: String, posMs: Long, durMs: Long) {
        synchronized(LOCK) {
            refresh()
            val o = root.optJSONObject("resume") ?: JSONObject().also { root.put("resume", it) }
            // Basically unwatched = no bookmark. Finished — under 5s
            // left, or past 95% — also clears the bookmark, so the
            // video starts fresh next time and lists draw no line.
            val finished = durMs > 0 && (durMs - posMs < 5_000 || posMs > durMs * 0.95)
            if (posMs < 5_000 || finished) {
                o.remove(key)
            } else {
                o.put(key, posMs)
            }
            save()
        }
    }

    fun clearResume() {
        synchronized(LOCK) {
            refresh()
            root.remove("resume")
            save()
        }
    }

    /** Replace every resume position at once (backup restore, v0.4.3).
     *  One save for the whole map instead of a write per entry. */
    fun replaceResumeMap(map: Map<String, Long>) {
        synchronized(LOCK) {
            refresh()
            val o = JSONObject()
            for ((k, v) in map) o.put(k, v)
            root.put("resume", o)
            save()
        }
    }

    /** Every resume position at once — lists render from this snapshot
     *  instead of a per-row store read during composition. */
    fun resumeMap(): Map<String, Long> {
        synchronized(LOCK) {
            refresh()
            val o = root.optJSONObject("resume") ?: return emptyMap()
            val out = HashMap<String, Long>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = o.optLong(k, 0L)
            }
            return out
        }
    }

    // External subtitle/audio files the user attached to a video from
    // inside the player, keyed by video path/URL. Values are
    // content:// URI strings (persistable grant taken at pick time).
    // kind is "sub" or "audio".
    fun extTrack(key: String, kind: String): String? {
        synchronized(LOCK) {
            refresh()
            val all = root.optJSONObject("exttracks") ?: return null
            val o = all.optJSONObject(key) ?: return null
            return o.optString(kind).ifBlank { null }
        }
    }

    fun setExtTrack(key: String, kind: String, uri: String?) {
        synchronized(LOCK) {
            refresh()
            val all = root.optJSONObject("exttracks")
                ?: JSONObject().also { root.put("exttracks", it) }
            val o = all.optJSONObject(key) ?: JSONObject().also { all.put(key, it) }
            if (uri.isNullOrBlank()) o.remove(kind) else o.put(kind, uri)
            if (o.length() == 0) all.remove(key)
            save()
        }
    }

    // Per-video subtitle sync offset in ms, keyed by path/URL.
    // Positive = subtitles appear later, negative = earlier.
    // 0 (in sync) is stored as absence.
    fun subOffsetMs(key: String): Long {
        synchronized(LOCK) {
            refresh()
            val o = root.optJSONObject("suboffsets") ?: return 0L
            return o.optLong(key, 0L)
        }
    }

    fun setSubOffsetMs(key: String, offsetMs: Long) {
        synchronized(LOCK) {
            refresh()
            val o = root.optJSONObject("suboffsets")
                ?: JSONObject().also { root.put("suboffsets", it) }
            if (offsetMs == 0L) o.remove(key) else o.put(key, offsetMs)
            save()
        }
    }

    fun history(): List<HistoryEntry> {
        synchronized(LOCK) {
            refresh()
            val arr = root.optJSONArray("history") ?: return emptyList()
            val out = mutableListOf<HistoryEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    HistoryEntry(
                        key = o.optString("key"),
                        title = o.optString("title"),
                        subtitle = o.optString("subtitle"),
                        ts = o.optLong("ts"),
                        posMs = o.optLong("pos"),
                        durMs = o.optLong("dur"),
                        isStream = o.optBoolean("stream")
                    )
                )
            }
            return out
        }
    }

    fun addHistory(e: HistoryEntry) {
        synchronized(LOCK) {
            refresh()
            val kept = history().filter { it.key != e.key }.take(99)
            val arr = JSONArray()
            arr.put(entryJson(e))
            for (h in kept) arr.put(entryJson(h))
            root.put("history", arr)
            save()
        }
    }

    private fun entryJson(e: HistoryEntry): JSONObject = JSONObject()
        .put("key", e.key).put("title", e.title).put("subtitle", e.subtitle)
        .put("ts", e.ts).put("pos", e.posMs).put("dur", e.durMs).put("stream", e.isStream)

    fun clearHistory() {
        synchronized(LOCK) {
            refresh()
            root.remove("history")
            save()
        }
    }

    fun playlists(): List<VideoPlaylist> {
        synchronized(LOCK) {
            refresh()
            val arr = root.optJSONArray("playlists") ?: return emptyList()
            val out = mutableListOf<VideoPlaylist>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val paths = mutableListOf<String>()
                val pa = o.optJSONArray("paths") ?: JSONArray()
                for (j in 0 until pa.length()) paths.add(pa.getString(j))
                out.add(VideoPlaylist(o.optString("name"), paths))
            }
            return out
        }
    }

    fun setPlaylists(lists: List<VideoPlaylist>) {
        synchronized(LOCK) {
            refresh()
            val arr = JSONArray()
            for (pl in lists) {
                arr.put(JSONObject().put("name", pl.name).put("paths", JSONArray(pl.paths.toList())))
            }
            root.put("playlists", arr)
            save()
        }
    }

    companion object {
        // One lock for every instance in the process (see refresh()).
        private val LOCK = Any()
    }
}

// ---- IPTV -----------------------------------------------------------------

data class IptvChannel(
    val name: String,
    val url: String,
    val group: String,
    val logo: String,
    val tvgId: String
) {
    val favKey: String get() = if (tvgId.isNotBlank()) "id:$tvgId" else "nu:$name|$url"
}

data class IptvPlaylist(
    val name: String,
    /** Playlist URL, or a content:// URI string for an imported file. */
    val source: String,
    val isFile: Boolean,
    val channels: List<IptvChannel>
)

object M3u {
    private val extinfRegex = Regex("""#EXTINF:-?\d+\s*(.*?),(.+)""")
    private val attrRegex = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(text: String): List<IptvChannel> {
        val out = mutableListOf<IptvChannel>()
        var pending: IptvChannel? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF") -> {
                    val m = extinfRegex.find(line)
                    if (m != null) {
                        val attrs = attrRegex.findAll(m.groupValues[1])
                            .associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                        pending = IptvChannel(
                            name = m.groupValues[2].trim(),
                            url = "",
                            group = attrs["group-title"]?.trim()?.ifBlank { "Ungrouped" } ?: "Ungrouped",
                            logo = attrs["tvg-logo"] ?: "",
                            tvgId = attrs["tvg-id"] ?: ""
                        )
                    }
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    val p = pending
                    if (p != null) {
                        out.add(p.copy(url = line))
                        pending = null
                    } else {
                        out.add(
                            IptvChannel(
                                name = line.substringAfterLast('/').substringBeforeLast('.'),
                                url = line, group = "Ungrouped", logo = "", tvgId = ""
                            )
                        )
                    }
                }
            }
        }
        return out
    }
}

class IptvStore(context: Context) {
    private val file = File(context.filesDir, "iptv_data.json")
    private val root: JSONObject = if (file.exists()) {
        try { JSONObject(file.readText()) } catch (e: Exception) { JSONObject() }
    } else JSONObject()

    private fun save() {
        try { file.writeText(root.toString()) } catch (e: Exception) { }
    }

    fun favorites(): MutableSet<String> {
        val arr = root.optJSONArray("favorites") ?: JSONArray()
        val out = mutableSetOf<String>()
        for (i in 0 until arr.length()) out.add(arr.getString(i))
        return out
    }

    fun setFavorites(favs: Set<String>) {
        root.put("favorites", JSONArray(favs.toList()))
        save()
    }

    fun playlists(): List<IptvPlaylist> {
        val arr = root.optJSONArray("playlists") ?: return emptyList()
        val out = mutableListOf<IptvPlaylist>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val chans = mutableListOf<IptvChannel>()
            val ca = o.optJSONArray("channels") ?: JSONArray()
            for (j in 0 until ca.length()) {
                val co = ca.optJSONObject(j) ?: continue
                chans.add(
                    IptvChannel(
                        name = co.optString("name"), url = co.optString("url"),
                        group = co.optString("group"), logo = co.optString("logo"),
                        tvgId = co.optString("tvgId")
                    )
                )
            }
            out.add(
                IptvPlaylist(
                    name = o.optString("name"), source = o.optString("source"),
                    isFile = o.optBoolean("isFile"), channels = chans
                )
            )
        }
        return out
    }

    fun setPlaylists(lists: List<IptvPlaylist>) {
        val arr = JSONArray()
        for (pl in lists) {
            val ca = JSONArray()
            for (ch in pl.channels) {
                ca.put(
                    JSONObject().put("name", ch.name).put("url", ch.url)
                        .put("group", ch.group).put("logo", ch.logo).put("tvgId", ch.tvgId)
                )
            }
            arr.put(
                JSONObject().put("name", pl.name).put("source", pl.source)
                    .put("isFile", pl.isFile).put("channels", ca)
            )
        }
        root.put("playlists", arr)
        save()
    }
}
