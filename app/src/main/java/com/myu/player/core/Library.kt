package com.myu.player.core

import android.content.Context
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Track(
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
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

    @Volatile
    var tracks: List<Track> = emptyList()
        private set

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
                            durationMs = c.getLong(iDur)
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
        val filtered = if (prefs.getString("folder_mode", "all") == "folder") {
            val prefix = prefs.getString("folder_path", "") ?: ""
            if (prefix.isNotBlank()) out.filter { it.path.startsWith(prefix) } else out
        } else out
        val sorted = filtered.sortedBy { it.title.lowercase() }
        tracks = sorted
        return sorted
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

    data class Playlist(val name: String, val paths: MutableList<String>)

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
            out.add(Playlist(o.getString("name"), paths))
        }
        return out
    }

    fun setPlaylists(lists: List<Playlist>) {
        val arr = JSONArray()
        for (p in lists) {
            arr.put(JSONObject().put("name", p.name).put("paths", JSONArray(p.paths.toList())))
        }
        root.put("playlists", arr)
        save()
    }

    private fun save() {
        try { file.writeText(root.toString()) } catch (e: Exception) { }
    }
}
