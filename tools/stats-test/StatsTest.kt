import com.myu.player.core.*
import java.time.*

fun check(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError("FAIL: $msg")
    println("ok: $msg")
}

fun main() {
    val zone = ZoneId.of("Asia/Manila")
    // Fixed "now": Wed 2026-12-23 20:00 Manila (matches repo dates; weekday verified by java.time itself)
    val now = LocalDateTime.of(2026, 12, 23, 20, 0).atZone(zone).toInstant().toEpochMilli()
    fun at(y:Int,mo:Int,d:Int,h:Int): Long =
        LocalDateTime.of(y,mo,d,h,0).atZone(zone).toInstant().toEpochMilli()
    val events = listOf(
        // today, completed, evening
        PlayEvent("1", at(2026,12,23,19), "/a.mp3", "Song A", "Artist X", "Album 1", "J-Pop",
            180_000, 200_000, completed = true, skipped = false, hourMs = mapOf(19 to 180_000L)),
        // today, skipped after 30s, morning
        PlayEvent("2", at(2026,12,23,8), "/b.mp3", "Song B", "Artist Y", "Album 2", null,
            30_000, 240_000, completed = false, skipped = true, hourMs = mapOf(8 to 30_000L)),
        // yesterday, completed
        PlayEvent("3", at(2026,12,22,21), "/a.mp3", "Song A", "Artist X", "Album 1", "J-Pop",
            200_000, 200_000, completed = true, skipped = false, hourMs = mapOf(21 to 200_000L)),
        // 2 days ago (Mon) completed -> streak 3 (Mon Tue Wed)
        PlayEvent("4", at(2026,12,21,12), "/c.mp3", "Song C", "Artist X", "Album 3", "Rock",
            120_000, 130_000, completed = true, skipped = false, hourMs = mapOf(12 to 120_000L)),
        // last month: in YEAR/ALL only
        PlayEvent("5", at(2026,11,15,23), "/d.mp3", "Song D", "Artist Z", "Album 4", "Rock",
            600_000, 600_000, completed = true, skipped = false, hourMs = mapOf(23 to 600_000L)),
        // last year: ALL only
        PlayEvent("6", at(2025,6,1,10), "/e.mp3", "Song E", "Artist Z", "Album 5", null,
            60_000, 60_000, completed = true, skipped = false, hourMs = mapOf(10 to 60_000L)),
    )
    val today = Stats.summarize(events, StatsPeriod.TODAY, now, zone)
    check(today.totalMs == 210_000L, "today total ${today.totalMs}")
    check(today.plays == 2 && today.skips == 1 && today.completions == 1, "today counts")
    check(today.completionRate == 0.5f, "today completion rate")
    check(today.topSongs.first().name == "Song A", "today top song")
    check(today.topGenres.map { it.name } == listOf("J-Pop"), "today genres exclude unknown")
    check(today.timeOfDayMs == listOf(0L, 30_000L, 0L, 180_000L), "time of day ${today.timeOfDayMs}")

    val week = Stats.summarize(events, StatsPeriod.WEEK, now, zone)
    check(week.totalMs == 530_000L, "week (Mon start) total ${week.totalMs}")
    val month = Stats.summarize(events, StatsPeriod.MONTH, now, zone)
    check(month.totalMs == 530_000L, "month total ${month.totalMs}")
    val year = Stats.summarize(events, StatsPeriod.YEAR, now, zone)
    check(year.totalMs == 1_130_000L, "year total ${year.totalMs}")
    val all = Stats.summarize(events, StatsPeriod.ALL, now, zone)
    check(all.totalMs == 1_190_000L && all.plays == 6, "all total/plays")
    check(all.topArtists.first().name == "Artist Z" && all.topArtists.first().plays == 2, "top artist")
    check(all.topAlbums.first().name == "Album 4", "top album by listened")
    check(all.currentStreakDays == 3, "current streak ${all.currentStreakDays}")
    check(all.longestStreakDays == 3, "longest streak")
    check(all.activeDays == 5, "active days ${all.activeDays}")
    // heatmap: Wed row (2) hour19, Mon row(0) hour12
    check(all.heatmap[2][19] == 180_000L, "heatmap Wed 19h")
    check(all.heatmap[0][12] == 120_000L, "heatmap Mon 12h")
    check(all.heatmap.sumOf { it.sum() } == all.totalMs, "heatmap sums to total")
    check(Stats.formatListened(3_720_000) == "1h 2m", "format h/m")
    check(Stats.formatListened(45_000) == "0s" || Stats.formatListened(45_000) == "45s", "format s")
    val empty = Stats.summarize(emptyList(), StatsPeriod.ALL, now, zone)
    check(empty.totalMs == 0L && empty.currentStreakDays == 0 && empty.completionRate == 0f, "empty safe")
    genreTests()
    println("ALL STATS TESTS PASSED")
}

/** Id3.readGenre: tag-region-only TCON walk (v0.5.3 checker fix). */
fun genreTests() {
    fun synchsafe(v: Int) = byteArrayOf(
        ((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(),
        ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte()
    )
    fun frame(id: String, body: ByteArray, v4: Boolean): ByteArray {
        val size = if (v4) synchsafe(body.size) else byteArrayOf(
            (body.size shr 24).toByte(), (body.size shr 16).toByte(),
            (body.size shr 8).toByte(), body.size.toByte()
        )
        return id.toByteArray(Charsets.ISO_8859_1) + size + byteArrayOf(0, 0) + body
    }
    fun mp3(version: Int, frames: ByteArray, audioBytes: Long): java.io.File {
        val f = java.io.File.createTempFile("genre-test", ".mp3")
        f.deleteOnExit()
        java.io.RandomAccessFile(f, "rw").use { raf ->
            raf.write("ID3".toByteArray(Charsets.ISO_8859_1))
            raf.write(byteArrayOf(version.toByte(), 0, 0))
            raf.write(synchsafe(frames.size))
            raf.write(frames)
            // Sparse audio tail: proves the reader never needs the body.
            raf.setLength(10L + frames.size + audioBytes)
        }
        return f
    }
    val tcon = frame("TCON", byteArrayOf(3) + "J-Pop".toByteArray(Charsets.UTF_8), false)
    // 2 MB APIC before TCON + 64 MB sparse audio: genre still found by seeking.
    val apic = frame("APIC", ByteArray(2_000_000), false)
    check(Id3.readGenre(mp3(3, apic + tcon, 64_000_000)) == "J-Pop", "genre past APIC, v2.3")
    val tcon4 = frame("TCON", byteArrayOf(3) + "Rock".toByteArray(Charsets.UTF_8), true)
    check(Id3.readGenre(mp3(4, tcon4, 1_000_000)) == "Rock", "genre v2.4 synchsafe size")
    check(Id3.readGenre(mp3(3, frame("TIT2", byteArrayOf(3) + "x".toByteArray(), false), 1000)) == null,
        "no TCON -> null")
    val plain = java.io.File.createTempFile("genre-plain", ".mp3").apply {
        deleteOnExit(); writeBytes(ByteArray(4096))
    }
    check(Id3.readGenre(plain) == null, "no ID3 header -> null")
    // TCON header claims a body past the tag end: corrupt, not a crash/read.
    val lying = "TCON".toByteArray(Charsets.ISO_8859_1) +
        byteArrayOf(0, 0x10, 0, 0) + byteArrayOf(0, 0) + byteArrayOf(3)
    check(Id3.readGenre(mp3(3, lying, 1000)) == null, "oversized TCON -> null")
}
