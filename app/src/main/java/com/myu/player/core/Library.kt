package com.myu.player.core

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Track(
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    /** File's last-modified time on disk — drives the "Recently added" sort. */
    val modifiedMs: Long = 0
) {
    val folder: String get() = File(path).parentFile?.name ?: ""
    val folderPath: String get() = File(path).parent ?: ""
    val fileName: String get() = File(path).name
}

/**
 * Library = every audio file MediaStore knows about, enriched with the
 * file's own embedded tags where MediaStore is thin. Folder grouping comes
 * from real paths, so recup_dir-style stashes show up as their own folders.
 */
object Library {

    private val rescanMutex = kotlinx.coroutines.sync.Mutex()

    @Volatile
    var tracks: List<Track> = emptyList()
        private set

    /**
     * Force MediaStore to index audio files dropped into common
     * folders (Downloads/Music, or the scoped library folder) that
     * the system scanner has not seen yet, then rescan. Without
     * this, Rescan queried a stale MediaStore and newly pushed
     * files only appeared after an app restart / system scan.
     */
    suspend fun rescanWithMediaScan(context: Context): List<Track> =
        rescanMutex.withLock { rescanWithMediaScanLocked(context) }

    private suspend fun rescanWithMediaScanLocked(context: Context): List<Track> {
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        val roots = mutableListOf<File>()
        if (prefs.getString("folder_mode", "all") == "folder") {
            (prefs.getString("folder_path", "") ?: "").takeIf { it.isNotBlank() }
                ?.let { roots.add(File(it)) }
        }
        if (roots.isEmpty()) {
            listOf(
                Environment.DIRECTORY_DOWNLOADS,
                Environment.DIRECTORY_MUSIC
            ).forEach { dir ->
                try {
                    Environment.getExternalStoragePublicDirectory(dir)
                        ?.let { roots.add(it) }
                } catch (e: Exception) {
                }
            }
            // Explicit primary-volume paths: getExternalStoragePublicDirectory
            // can resolve oddly on some OEM builds, and fixtures pushed to
            // Downloads must be found without an app restart.
            roots.add(File("/storage/emulated/0/Download"))
            roots.add(File("/storage/emulated/0/Music"))
        }
        val exts = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "m4b", "amr")
        val discovered = LinkedHashMap<String, File>()
        for (root in roots.distinctBy {
            try { it.canonicalPath } catch (e: Exception) { it.absolutePath }
        }) {
            try {
                root.walkTopDown().maxDepth(4)
                    .onEnter { dir ->
                        // Respect MediaStore exclusions: .nomedia folders,
                        // hidden/trash dirs never enter via direct merge.
                        !dir.name.startsWith(".") &&
                            !File(dir, ".nomedia").exists()
                    }
                    .forEach { f ->
                        if (f.isFile && f.extension.lowercase() in exts &&
                            !f.name.startsWith(".") && discovered.size < 10000
                        ) {
                            val key = try {
                                f.canonicalPath
                            } catch (e: Exception) {
                                f.absolutePath
                            }
                            discovered[key] = f
                        }
                    }
            } catch (e: Exception) {
            }
        }
        // Baseline first so we only ask the scanner about unknown files.
        var scanned = scan(context)
        fun canon(path: String): String =
            try { File(path).canonicalPath } catch (e: Exception) { path }
        val known = scanned.map { canon(it.path) }.toHashSet()
        val hiddenCanon = hiddenPaths(context).map { canon(it) }.toHashSet()
        val candidates = discovered.keys
            .filter { it !in known && it !in hiddenCanon }
            .take(2000)
        if (candidates.isNotEmpty()) {
            // MediaScannerConnection callbacks are async and unreliable as a
            // completion signal: they can fire before the row is queryable
            // in MediaStore, or not fire at all for pushed files. Wait for
            // callbacks with a short cap, then POLL MediaStore until the
            // candidates appear; whatever still is not indexed gets merged
            // directly from disk below, so Rescan never needs a restart.
            kotlinx.coroutines.withTimeoutOrNull(6000) {
                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
                    val remaining = java.util.concurrent.atomic.AtomicInteger(candidates.size)
                    val resumed = java.util.concurrent.atomic.AtomicBoolean(false)
                    fun finish() {
                        if (resumed.compareAndSet(false, true) && cont.isActive) {
                            cont.resumeWith(Result.success(Unit))
                        }
                    }
                    try {
                        MediaScannerConnection.scanFile(
                            context, candidates.toTypedArray(), null
                        ) { _, _ ->
                            if (remaining.decrementAndGet() <= 0) finish()
                        }
                    } catch (e: Exception) {
                        finish()
                    }
                }
            }
            val deadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < deadline) {
                scanned = scan(context)
                val paths = scanned.map { canon(it.path) }.toHashSet()
                if (candidates.all { it in paths }) break
                kotlinx.coroutines.delay(500)
            }
            scanned = scan(context)
        }
        // Direct-merge fallback: readable files the scanner still has not
        // indexed (scoped-storage Downloads pushes are the classic case)
        // join the library from their own tags right now.
        val scannedPaths = scanned.map { canon(it.path) }.toHashSet()
        val extra = discovered.entries
            .filter { (key, _) -> key !in scannedPaths && key !in hiddenCanon }
            .mapNotNull { (_, f) -> trackFromFile(f) }
        if (extra.isNotEmpty()) {
            // Persist merged paths so plain scan() (startup, edits) keeps
            // them instead of vanishing until the next manual Rescan.
            val mergedPrefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
            val stored = mergedPrefs.getStringSet("merged_paths", emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            stored.addAll(extra.map { it.path })
            mergedPrefs.edit().putStringSet("merged_paths", stored).apply()
            val merged = (scanned + extra).sortedBy { it.title.lowercase() }
            tracks = merged
            return merged
        }
        return scanned
    }

    /** Build a Track straight from a file's tags (MediaStore-free). */
    private fun trackFromFile(f: File): Track? {
        if (!f.exists() || !f.canRead()) return null
        val tag = try { Id3.read(f) } catch (e: Exception) { null }
        var duration = 0L
        var mmrTitle: String? = null
        var mmrArtist: String? = null
        var mmrAlbum: String? = null
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(f.absolutePath)
            duration = mmr.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            mmrTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            mmrArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            mmrAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
        } catch (e: Exception) {
        } finally {
            try { mmr.release() } catch (e: Exception) { }
        }
        if (duration <= 0L) return null
        return Track(
            path = f.absolutePath,
            title = tag?.title ?: mmrTitle ?: f.nameWithoutExtension,
            artist = tag?.artist ?: mmrArtist ?: "Unknown artist",
            album = tag?.album ?: mmrAlbum ?: "Unknown album",
            durationMs = duration,
            modifiedMs = try { f.lastModified() } catch (e: Exception) { 0L }
        )
    }

    fun scan(context: Context): List<Track> {
        val out = mutableListOf<Track>()
        // every external volume: internal storage AND the SD card
        val uris = mutableListOf<android.net.Uri>()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                for (vol in MediaStore.getExternalVolumeNames(context)) {
                    uris.add(MediaStore.Audio.Media.getContentUri(vol))
                }
            } catch (e: Exception) {
            }
        }
        if (uris.isEmpty()) uris.add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        val proj = arrayOf(
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION
        )
        val seenPaths = mutableSetOf<String>()
        for (uri in uris) {
            try {
                context.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                val iPath = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (c.moveToNext()) {
                    val path = c.getString(iPath) ?: continue
                    if (!seenPaths.add(path)) continue
                    if (!File(path).exists()) continue
                    var title = c.getString(iTitle)?.takeIf { it.isNotBlank() }
                    var artist = c.getString(iArtist)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    var album = c.getString(iAlbum)?.takeIf { it.isNotBlank() }
                    if (title == null) {
                        // fall back to the file's own tags, then the file name
                        val tag = try { Id3.read(File(path)) } catch (e: Exception) { null }
                        title = tag?.title ?: File(path).nameWithoutExtension
                        artist = artist ?: tag?.artist
                        album = album ?: tag?.album
                    }
                    out.add(
                        Track(
                            path = path,
                            title = title,
                            artist = artist ?: "Unknown artist",
                            album = album ?: "Unknown album",
                            durationMs = c.getLong(iDur),
                            modifiedMs = try { File(path).lastModified() } catch (e: Exception) { 0L }
                        )
                    )
                }
                }
            } catch (e: Exception) {
                // volume unavailable — keep scanning the others
            }
        }
        // folder-scoped mode: only one folder tree belongs in the library
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        val scoped = if (prefs.getString("folder_mode", "all") == "folder") {
            val prefix = prefs.getString("folder_path", "") ?: ""
            if (prefix.isNotBlank()) out.filter { it.path.startsWith(prefix) } else out
        } else out
        // tracks the user removed from the library stay hidden across rescans
        val hidden = hiddenPaths(context)
        val filtered = if (hidden.isEmpty()) scoped else scoped.filter { it.path !in hidden }
        // Direct-merged (unindexed) tracks persist across plain scans.
        val mergedPaths = prefs.getStringSet("merged_paths", emptySet()) ?: emptySet()
        val present = filtered.map {
            try { File(it.path).canonicalPath } catch (e: Exception) { it.path }
        }.toHashSet()
        val extras = mergedPaths
            .filter { path ->
                val key = try {
                    File(path).canonicalPath
                } catch (e: Exception) {
                    path
                }
                key !in present && path !in hidden &&
                    (prefs.getString("folder_mode", "all") != "folder" ||
                        path.startsWith(prefs.getString("folder_path", "") ?: ""))
            }
            .mapNotNull { trackFromFile(File(it)) }
        val sorted = (filtered + extras).sortedBy { it.title.lowercase() }
        tracks = sorted
        return sorted
    }

    // ---- Removed-from-library (hidden) tracks ------------------------------
    // The file stays on disk; only the path is remembered here so scans
    // filter it out until the user restores it from Settings.

    fun hiddenPaths(context: Context): Set<String> {
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        return prefs.getStringSet("hidden_paths", emptySet())?.toSet() ?: emptySet()
    }

    fun hideTrack(context: Context, track: Track) {
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        val next = hiddenPaths(context).toMutableSet()
        next.add(track.path)
        prefs.edit().putStringSet("hidden_paths", next).apply()
        tracks = tracks.filter { it.path != track.path }
    }

    fun restoreAllHidden(context: Context) {
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        prefs.edit().remove("hidden_paths").apply()
    }

    private fun unhide(context: Context, path: String) {
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        val next = hiddenPaths(context).toMutableSet()
        if (next.remove(path)) {
            prefs.edit().putStringSet("hidden_paths", next).apply()
        }
    }

    fun removeFromTracks(path: String) {
        tracks = tracks.filter { it.path != path }
    }

    /**
     * Stale-track sweep: drop in-memory tracks whose files no longer
     * exist on disk (deleted outside the app — file manager, another
     * player, a cable sync). Stat-only, so it stays fast for ~450
     * tracks. Hidden (removed-from-library) tracks are not in [tracks]
     * and their hidden-set entries are deliberately left alone.
     * Returns the dropped paths so callers can clean the queue too.
     */
    fun pruneMissing(): List<String> {
        val before = tracks
        if (before.isEmpty()) return emptyList()
        val kept = ArrayList<Track>(before.size)
        val dropped = ArrayList<String>()
        for (t in before) {
            if (File(t.path).exists()) kept.add(t) else dropped.add(t.path)
        }
        if (dropped.isNotEmpty()) tracks = kept
        return dropped
    }

    /**
     * Delete a track's file from the device. Plain file delete first (the
     * app can hold all-files access), MediaStore delete as the fallback.
     * Also drops the path from the in-memory library and the hidden set.
     * Returns true when the file is gone afterwards.
     */
    fun deleteFile(context: Context, track: Track): Boolean {
        val f = File(track.path)
        if (f.exists()) {
            try { f.delete() } catch (e: Exception) { }
        }
        if (f.exists()) {
            try {
                context.contentResolver.delete(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    "${MediaStore.Audio.Media.DATA} = ?",
                    arrayOf(track.path)
                )
            } catch (e: Exception) { }
        }
        val gone = !f.exists()
        if (gone) {
            removeFromTracks(track.path)
            unhide(context, track.path)
        }
        return gone
    }

    /** Filesystem path for a document-tree URI (primary volume or an SD card volume). */
    fun pathFromTreeUri(uri: android.net.Uri): String? {
        val docId = try {
            android.provider.DocumentsContract.getTreeDocumentId(uri)
        } catch (e: Exception) {
            return null
        }
        val sep = docId.indexOf(':')
        if (sep < 0) return null
        val volume = docId.substring(0, sep)
        val rest = docId.substring(sep + 1).trim('/')
        val base = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
        return if (rest.isEmpty()) "$base/" else "$base/$rest/"
    }

    /** Embedded cover bytes for a track, straight from the file (never MediaStore's thumbnail). */
    fun embeddedCover(track: Track): ByteArray? {
        val f = File(track.path)
        try {
            Id3.read(f)?.cover?.let { return it }
        } catch (e: Exception) {
        }
        return try {
            val mmr = MediaMetadataRetriever()
            mmr.setDataSource(track.path)
            val pic = mmr.embeddedPicture
            mmr.release()
            pic
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Decode cover bytes DOWNSAMPLED so the larger dimension is at
     * most [maxPx]. Embedded covers are HD now (up to 2000px ≈ 16 MB
     * as a bitmap); decoding them full-size in lists, the widget, or
     * the playback service is an OOM risk on a 4 GB phone. Every
     * decode site goes through here.
     */
    fun decodeCoverSampled(bytes: ByteArray, maxPx: Int): android.graphics.Bitmap? {
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > maxPx) sample *= 2
            android.graphics.BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (e: Exception) {
            null
        }
    }

    fun embeddedLyrics(track: Track): List<Id3.Lyrics> {
        return try {
            Id3.read(File(track.path))?.lyrics ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/** Playlists + favorites, stored as one small JSON file in app storage. */
class PlaylistStore(context: Context) {
    private val file = File(context.filesDir, "playlists.json")
    private val root: JSONObject = if (file.exists()) {
        try { JSONObject(file.readText()) } catch (e: Exception) { JSONObject() }
    } else JSONObject()

    /** [cover] is a base64 JPEG thumbnail (square, <=512px) chosen by
     *  the user, or null for the default queue icon. Stored inline so
     *  it travels with playlists.json and the app-data backup. */
    data class Playlist(
        val name: String,
        val paths: MutableList<String>,
        var cover: String? = null
    )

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

    fun playlists(): List<Playlist> {
        val arr = root.optJSONArray("playlists") ?: JSONArray()
        val out = mutableListOf<Playlist>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val paths = mutableListOf<String>()
            val pa = o.optJSONArray("paths") ?: JSONArray()
            for (j in 0 until pa.length()) paths.add(pa.getString(j))
            out.add(
                Playlist(
                    o.getString("name"), paths,
                    o.optString("cover").takeIf { it.isNotBlank() }
                )
            )
        }
        return out
    }

    fun setPlaylists(lists: List<Playlist>) {
        val arr = JSONArray()
        for (p in lists) {
            val o = JSONObject().put("name", p.name).put("paths", JSONArray(p.paths.toList()))
            p.cover?.let { o.put("cover", it) }
            arr.put(o)
        }
        root.put("playlists", arr)
        save()
    }

    private fun save() {
        try { file.writeText(root.toString()) } catch (e: Exception) { }
    }
}
