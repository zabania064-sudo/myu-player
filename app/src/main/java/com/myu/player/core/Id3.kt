package com.myu.player.core

import java.io.File
import java.io.RandomAccessFile

/**
 * Minimal, careful ID3v2 reader/writer for MP3 files.
 *
 * Read: TIT2/TPE1/TALB text, every USLT lyrics frame (lang + descriptor),
 * the first APIC cover. Write: rebuild the tag as ID3v2.3, preserving every
 * frame we do not own byte-for-byte, replacing USLT/APIC on request.
 * Audio bytes are never touched; the file is rewritten via temp + rename.
 */
object Id3 {

    data class Lyrics(val lang: String, val desc: String, val text: String)

    data class Tag(
        val title: String?,
        val artist: String?,
        val album: String?,
        val lyrics: List<Lyrics>,
        val cover: ByteArray?,
        val year: String? = null,
        val genre: String? = null,
        val trackNo: String? = null,
        val composer: String? = null,
        val albumArtist: String? = null,
        val comment: String? = null,
        val location: String? = null
    )

    private class RawFrame(val id: String, val data: ByteArray)

    private class Parsed(
        val version: Int,
        val frames: List<RawFrame>,
        val audioStart: Int
    )

    // ---------- low-level helpers ----------

    private fun synchsafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or (b[off + 3].toInt() and 0x7F)

    private fun be32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun decodeText(enc: Int, data: ByteArray, off: Int, len: Int): String {
        if (len <= 0) return ""
        return try {
            when (enc) {
                0 -> String(data, off, len, Charsets.ISO_8859_1)
                1 -> String(data, off, len, Charsets.UTF_16)
                2 -> String(data, off, len, Charsets.UTF_16BE)
                else -> String(data, off, len, Charsets.UTF_8)
            }.trimEnd('\u0000').trim()
        } catch (e: Exception) {
            ""
        }
    }

    /** Offset just past a null-terminated string in [data] starting at [off], per encoding. */
    private fun afterTerminator(enc: Int, data: ByteArray, off: Int): Int {
        if (enc == 1 || enc == 2) {
            var i = off
            while (i + 1 < data.size) {
                if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) return i + 2
                i += 2
            }
            return data.size
        }
        var i = off
        while (i < data.size) {
            if (data[i].toInt() == 0) return i + 1
            i++
        }
        return data.size
    }

    private fun parse(file: File): Parsed? {
        val bytes = file.readBytes()
        if (bytes.size < 10 || bytes[0] != 'I'.code.toByte() ||
            bytes[1] != 'D'.code.toByte() || bytes[2] != '3'.code.toByte()
        ) return null
        val version = bytes[3].toInt() and 0xFF
        if (version != 3 && version != 4) return null
        val tagSize = synchsafe(bytes, 6)
        val audioStart = 10 + tagSize
        val frames = mutableListOf<RawFrame>()
        var pos = 10
        // skip extended header if flagged
        if (bytes[5].toInt() and 0x40 != 0) {
            pos += if (version == 3) 4 + be32(bytes, 10) else synchsafe(bytes, 10)
        }
        while (pos + 10 <= 10 + tagSize && pos + 10 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.ISO_8859_1)
            if (!id.all { it.isLetterOrDigit() }) break
            val size = if (version == 4) synchsafe(bytes, pos + 4) else be32(bytes, pos + 4)
            if (size < 0 || pos + 10 + size > bytes.size) break
            frames.add(RawFrame(id, bytes.copyOfRange(pos + 10, pos + 10 + size)))
            pos += 10 + size
        }
        return Parsed(version, frames, audioStart)
    }

    // ---------- reading ----------

    fun read(file: File): Tag? {
        val p = try {
            parse(file)
        } catch (e: Exception) {
            null
        } ?: return null
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var year: String? = null
        var genre: String? = null
        var trackNo: String? = null
        var composer: String? = null
        var albumArtist: String? = null
        var comment: String? = null
        var location: String? = null
        val lyrics = mutableListOf<Lyrics>()
        var cover: ByteArray? = null
        fun text(f: RawFrame): String? =
            if (f.data.isNotEmpty()) decodeText(f.data[0].toInt(), f.data, 1, f.data.size - 1).ifBlank { null } else null
        for (f in p.frames) {
            when (f.id) {
                "TIT2" -> title = text(f) ?: title
                "TPE1" -> artist = text(f) ?: artist
                "TALB" -> album = text(f) ?: album
                "TDRC", "TYER" -> year = text(f) ?: year
                "TCON" -> genre = text(f) ?: genre
                "TRCK" -> trackNo = text(f) ?: trackNo
                "TCOM" -> composer = text(f) ?: composer
                "TPE2" -> albumArtist = text(f) ?: albumArtist
                "COMM" -> if (comment == null) comment = parseComment(f.data)
                "TXXX" -> if (location == null) location = parseTxxx(f.data, "Location")
                "USLT" -> parseUslt(f.data)?.let { lyrics.add(it) }
                "APIC" -> if (cover == null) cover = parseApic(f.data)
            }
        }
        return Tag(title, artist, album, lyrics, cover, year, genre, trackNo, composer, albumArtist, comment, location)
    }

    /**
     * Genre (TCON) only, reading just the tag region: frame headers
     * are walked with seeks, non-TCON frame bodies (a multi-MB APIC
     * cover included) are never read, and the audio bytes past the
     * tag are never touched. Unlike [read] this never loads the
     * whole file. TCON bodies over 64 KiB are treated as corrupt.
     */
    fun readGenre(file: File): String? {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val fileLen = raf.length()
                if (fileLen < 10) return null
                val header = ByteArray(10)
                raf.readFully(header)
                if (header[0] != 'I'.code.toByte() ||
                    header[1] != 'D'.code.toByte() ||
                    header[2] != '3'.code.toByte()
                ) return null
                val version = header[3].toInt() and 0xFF
                if (version != 3 && version != 4) return null
                // Clamp a lying tag size to the real file length.
                val tagEnd = minOf(fileLen, 10L + synchsafe(header, 6))
                var pos = 10L
                if (header[5].toInt() and 0x40 != 0) {
                    if (pos + 4 > tagEnd) return null
                    val ext = ByteArray(4)
                    raf.seek(pos); raf.readFully(ext)
                    pos += if (version == 3) 4L + be32(ext, 0) else synchsafe(ext, 0).toLong()
                }
                val frameHeader = ByteArray(10)
                while (pos + 10 <= tagEnd) {
                    raf.seek(pos); raf.readFully(frameHeader)
                    val id = String(frameHeader, 0, 4, Charsets.ISO_8859_1)
                    if (!id.all { it.isLetterOrDigit() }) break
                    val size = if (version == 4) {
                        synchsafe(frameHeader, 4)
                    } else {
                        be32(frameHeader, 4)
                    }
                    if (size < 0 || pos + 10L + size > tagEnd) break
                    if (id == "TCON") {
                        if (size == 0 || size > 64 * 1024) return null
                        val data = ByteArray(size)
                        raf.readFully(data)
                        return decodeText(
                            data[0].toInt(), data, 1, data.size - 1
                        ).ifBlank { null }
                    }
                    pos += 10L + size // seek past the body, never read it
                }
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** COMM frame: same envelope as USLT (enc, lang, descriptor, text). */
    private fun parseComment(data: ByteArray): String? {
        if (data.size < 5) return null
        val enc = data[0].toInt()
        val textStart = afterTerminator(enc, data, 4)
        val t = decodeText(enc, data, textStart, data.size - textStart)
        return t.ifBlank { null }
    }

    /** TXXX frame: enc, descriptor, value. Returns the value when the descriptor matches. */
    private fun parseTxxx(data: ByteArray, wantDesc: String): String? {
        if (data.size < 2) return null
        val enc = data[0].toInt()
        val valueStart = afterTerminator(enc, data, 1)
        val desc = decodeText(enc, data, 1, maxOf(0, valueStart - 1 - if (enc == 1 || enc == 2) 2 else 1))
        if (!desc.equals(wantDesc, ignoreCase = true)) return null
        val v = decodeText(enc, data, valueStart, data.size - valueStart)
        return v.ifBlank { null }
    }

    /** Descriptor of a TXXX frame, for filtering on write. */
    private fun txxxDesc(data: ByteArray): String {
        if (data.size < 2) return ""
        val enc = data[0].toInt()
        val valueStart = afterTerminator(enc, data, 1)
        return decodeText(enc, data, 1, maxOf(0, valueStart - 1 - if (enc == 1 || enc == 2) 2 else 1))
    }

    private fun parseUslt(data: ByteArray): Lyrics? {
        if (data.size < 5) return null
        val enc = data[0].toInt()
        val lang = String(data, 1, 3, Charsets.ISO_8859_1).lowercase()
        val textStart = afterTerminator(enc, data, 4)
        val desc = decodeText(enc, data, 4, maxOf(0, textStart - 4 - if (enc == 1 || enc == 2) 2 else 1))
        val text = decodeText(enc, data, textStart, data.size - textStart)
        if (text.isBlank()) return null
        return Lyrics(lang, desc, text)
    }

    private fun parseApic(data: ByteArray): ByteArray? {
        if (data.size < 4) return null
        val enc = data[0].toInt()
        val mimeEnd = afterTerminator(0, data, 1)
        if (mimeEnd + 1 >= data.size) return null
        val descEnd = afterTerminator(enc, data, mimeEnd + 1)
        if (descEnd >= data.size) return null
        return data.copyOfRange(descEnd, data.size)
    }

    // ---------- writing ----------

    private fun textFrame(id: String, value: String): RawFrame {
        val body = value.toByteArray(Charsets.UTF_8)
        val data = ByteArray(1 + body.size)
        data[0] = 3
        body.copyInto(data, 1)
        return RawFrame(id, data)
    }

    private fun usltFrame(l: Lyrics): RawFrame {
        val descBytes = l.desc.toByteArray(Charsets.UTF_8)
        val textBytes = l.text.toByteArray(Charsets.UTF_8)
        val lang = (l.lang + "   ").substring(0, 3).toByteArray(Charsets.ISO_8859_1)
        val data = ByteArray(1 + 3 + descBytes.size + 1 + textBytes.size)
        data[0] = 3
        lang.copyInto(data, 1)
        descBytes.copyInto(data, 4)
        data[4 + descBytes.size] = 0
        textBytes.copyInto(data, 5 + descBytes.size)
        return RawFrame("USLT", data)
    }

    private fun commentFrame(text: String): RawFrame {
        val body = text.toByteArray(Charsets.UTF_8)
        val data = ByteArray(1 + 3 + 1 + body.size)
        data[0] = 3
        "eng".toByteArray(Charsets.ISO_8859_1).copyInto(data, 1)
        data[4] = 0 // empty descriptor
        body.copyInto(data, 5)
        return RawFrame("COMM", data)
    }

    private fun txxxFrame(desc: String, value: String): RawFrame {
        val d = desc.toByteArray(Charsets.UTF_8)
        val v = value.toByteArray(Charsets.UTF_8)
        val data = ByteArray(1 + d.size + 1 + v.size)
        data[0] = 3
        d.copyInto(data, 1)
        data[1 + d.size] = 0
        v.copyInto(data, 2 + d.size)
        return RawFrame("TXXX", data)
    }

    private fun apicFrame(image: ByteArray, mime: String): RawFrame {
        val mimeBytes = mime.toByteArray(Charsets.ISO_8859_1)
        val data = ByteArray(1 + mimeBytes.size + 1 + 1 + 1 + image.size)
        data[0] = 3
        mimeBytes.copyInto(data, 1)
        var i = 1 + mimeBytes.size
        data[i++] = 0
        data[i++] = 3 // picture type: cover (front)
        data[i++] = 0 // empty descriptor terminator
        image.copyInto(data, i)
        return RawFrame("APIC", data)
    }

    private fun synchsafeBytes(v: Int): ByteArray = byteArrayOf(
        ((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(),
        ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte()
    )

    /**
     * Rewrite [file]'s tag. Any parameter left null keeps the existing frames
     * of that kind untouched; pass an explicit value (possibly empty) to replace.
     */
    fun write(
        file: File,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        lyrics: List<Lyrics>? = null,
        cover: ByteArray? = null,
        removeCover: Boolean = false,
        year: String? = null,
        genre: String? = null,
        trackNo: String? = null,
        composer: String? = null,
        albumArtist: String? = null,
        comment: String? = null,
        location: String? = null
    ): Boolean {
        return try {
            val original = file.readBytes()
            val p = parse(file)
            val kept = mutableListOf<RawFrame>()
            if (p != null) {
                for (f in p.frames) {
                    val owned = when (f.id) {
                        "TIT2" -> title != null
                        "TPE1" -> artist != null
                        "TALB" -> album != null
                        "TDRC", "TYER" -> year != null
                        "TCON" -> genre != null
                        "TRCK" -> trackNo != null
                        "TCOM" -> composer != null
                        "TPE2" -> albumArtist != null
                        "COMM" -> comment != null
                        "TXXX" -> location != null &&
                            txxxDesc(f.data).equals("Location", ignoreCase = true)
                        "USLT" -> lyrics != null
                        "APIC" -> cover != null || removeCover
                        else -> false
                    }
                    if (!owned) kept.add(f)
                }
            }
            val out = mutableListOf<RawFrame>()
            // keep a sane frame order: text first, then kept, then ours
            if (title != null) out.add(textFrame("TIT2", title))
            if (artist != null) out.add(textFrame("TPE1", artist))
            if (album != null) out.add(textFrame("TALB", album))
            if (year != null && year.isNotBlank()) out.add(textFrame("TDRC", year))
            if (genre != null && genre.isNotBlank()) out.add(textFrame("TCON", genre))
            if (trackNo != null && trackNo.isNotBlank()) out.add(textFrame("TRCK", trackNo))
            if (composer != null && composer.isNotBlank()) out.add(textFrame("TCOM", composer))
            if (albumArtist != null && albumArtist.isNotBlank()) out.add(textFrame("TPE2", albumArtist))
            if (comment != null && comment.isNotBlank()) out.add(commentFrame(comment))
            if (location != null && location.isNotBlank()) out.add(txxxFrame("Location", location))
            out.addAll(kept)
            if (lyrics != null) lyrics.forEach { out.add(usltFrame(it)) }
            if (cover != null) {
                val mime = if (cover.size > 2 && cover[0] == 0x89.toByte()) "image/png" else "image/jpeg"
                out.add(apicFrame(cover, mime))
            }
            var framesSize = 0
            for (f in out) framesSize += 10 + f.data.size
            val padding = 1024
            val header = ByteArray(10)
            header[0] = 'I'.code.toByte(); header[1] = 'D'.code.toByte(); header[2] = '3'.code.toByte()
            header[3] = 3; header[4] = 0; header[5] = 0
            synchsafeBytes(framesSize + padding).copyInto(header, 6)
            val audioStart = p?.audioStart ?: 0
            val tmp = File(file.parentFile, file.name + ".myutmp")
            RandomAccessFile(tmp, "rw").use { raf ->
                raf.setLength(0)
                raf.write(header)
                for (f in out) {
                    raf.write(f.id.toByteArray(Charsets.ISO_8859_1))
                    raf.writeInt(f.data.size)
                    raf.writeShort(0)
                    raf.write(f.data)
                }
                raf.write(ByteArray(padding))
                raf.write(original, audioStart, original.size - audioStart)
            }
            if (!tmp.renameTo(file)) {
                // rename across filesystems can fail; fall back to copy
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
