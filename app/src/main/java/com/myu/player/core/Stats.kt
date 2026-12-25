package com.myu.player.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Listening stats aggregation (v0.5.2) — pure logic, no Android, so
 * the JVM test harness in tools/stats-test can exercise it directly.
 *
 * One [PlayEvent] = one play session of one track, recorded by
 * PlaybackService: actual listened time (pauses excluded, seeks do
 * not inflate it), whether it completed (>=90% or reached the end)
 * or was skipped (manual change before that), and listened ms split
 * by hour of day for the heatmap. Everything is local-only; there
 * were no pre-existing play counts in the app to backfill, so
 * tracking honestly starts with this version.
 */
data class PlayEvent(
    val id: String,
    val startMs: Long,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String?,
    val listenedMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val skipped: Boolean,
    /** Listened ms by hour of day (0..23), local time at playback. */
    val hourMs: Map<Int, Long> = emptyMap()
)

enum class StatsPeriod { TODAY, WEEK, MONTH, YEAR, ALL }

data class NamedStat(
    val name: String,
    val detail: String,
    val plays: Int,
    val listenedMs: Long
)

data class StatsSummary(
    val totalMs: Long,
    val plays: Int,
    val skips: Int,
    val completions: Int,
    /** completions / (completions + skips), 0 when neither happened. */
    val completionRate: Float,
    val topSongs: List<NamedStat>,
    val topArtists: List<NamedStat>,
    val topAlbums: List<NamedStat>,
    val topGenres: List<NamedStat>,
    /** All-time heatmap: [weekday Mon=0..Sun=6][hour 0..23] listened ms. */
    val heatmap: List<List<Long>>,
    /** Period time-of-day: night 0-5, morning 6-11, afternoon 12-17, evening 18-23. */
    val timeOfDayMs: List<Long>,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    val activeDays: Int
)

object Stats {

    fun periodStartMs(period: StatsPeriod, nowMs: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val start: LocalDate = when (period) {
            StatsPeriod.TODAY -> today
            StatsPeriod.WEEK -> today.with(
                TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)
            )
            StatsPeriod.MONTH -> today.withDayOfMonth(1)
            StatsPeriod.YEAR -> today.withDayOfYear(1)
            StatsPeriod.ALL -> return 0L
        }
        return start.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    fun summarize(
        events: List<PlayEvent>,
        period: StatsPeriod,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        topN: Int = 5
    ): StatsSummary {
        val from = periodStartMs(period, nowMs, zone)
        val inPeriod = events.filter { it.startMs >= from && it.listenedMs > 0 }
        val completions = inPeriod.count { it.completed }
        val skips = inPeriod.count { it.skipped }

        fun top(key: (PlayEvent) -> Pair<String, String>?): List<NamedStat> {
            val byKey = LinkedHashMap<Pair<String, String>, NamedStat>()
            for (e in inPeriod) {
                val k = key(e) ?: continue
                val cur = byKey[k]
                byKey[k] = NamedStat(
                    name = k.first, detail = k.second,
                    plays = (cur?.plays ?: 0) + 1,
                    listenedMs = (cur?.listenedMs ?: 0L) + e.listenedMs
                )
            }
            return byKey.values
                .sortedWith(
                    compareByDescending<NamedStat> { it.listenedMs }
                        .thenByDescending { it.plays }
                        .thenBy { it.name.lowercase() }
                )
                .take(topN)
        }

        // All-time heatmap + streaks (labelled as such in the UI).
        val heat = Array(7) { LongArray(24) }
        val activeDates = sortedSetOf<LocalDate>()
        for (e in events) {
            if (e.listenedMs <= 0) continue
            val date = Instant.ofEpochMilli(e.startMs).atZone(zone).toLocalDate()
            activeDates.add(date)
            val row = date.dayOfWeek.value - 1 // Mon=0
            if (e.hourMs.isEmpty()) {
                val hour = Instant.ofEpochMilli(e.startMs).atZone(zone).hour
                heat[row][hour] += e.listenedMs
            } else {
                for ((hour, ms) in e.hourMs) {
                    if (hour in 0..23) heat[row][hour] += ms
                }
            }
        }
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        var longest = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in activeDates) {
            run = if (prev != null && d == prev.plusDays(1)) run + 1 else 1
            if (run > longest) longest = run
            prev = d
        }
        var current = 0
        var cursor = when {
            today in activeDates -> today
            today.minusDays(1) in activeDates -> today.minusDays(1)
            else -> null
        }
        while (cursor != null && cursor in activeDates) {
            current++
            cursor = cursor.minusDays(1)
        }

        val tod = LongArray(4)
        for (e in inPeriod) {
            if (e.hourMs.isEmpty()) {
                val hour = Instant.ofEpochMilli(e.startMs).atZone(zone).hour
                tod[hour / 6] += e.listenedMs
            } else {
                for ((hour, ms) in e.hourMs) {
                    if (hour in 0..23) tod[hour / 6] += ms
                }
            }
        }

        return StatsSummary(
            totalMs = inPeriod.sumOf { it.listenedMs },
            plays = inPeriod.size,
            skips = skips,
            completions = completions,
            completionRate = if (completions + skips > 0) {
                completions.toFloat() / (completions + skips)
            } else 0f,
            topSongs = top { it.title to it.artist },
            topArtists = top { it.artist to "" },
            topAlbums = top { it.album to it.artist },
            topGenres = top { e ->
                e.genre?.takeIf { it.isNotBlank() }?.let { it to "" }
            },
            heatmap = heat.map { it.toList() },
            timeOfDayMs = tod.toList(),
            currentStreakDays = current,
            longestStreakDays = longest,
            activeDays = activeDates.size
        )
    }

    /** "3h 12m" / "45m" / "30s" for recap labels. */
    fun formatListened(ms: Long): String {
        val totalMin = ms / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            totalMin > 0 -> "${totalMin}m"
            else -> "${ms / 1000}s"
        }
    }
}
