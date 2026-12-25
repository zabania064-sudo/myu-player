package com.myu.player.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.myu.player.core.NamedStat
import com.myu.player.core.PlayEvent
import com.myu.player.core.Stats
import com.myu.player.core.StatsPeriod
import com.myu.player.core.StatsStore
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stats & recap (v0.5.2), reached from the Settings icon row.
 * Local-only: events recorded by PlaybackService, aggregated by
 * [Stats]. Same monochrome tokens, icon rows + hairlines, no boxes
 * or pills. Tracking starts with this version — there were no
 * earlier play counts to backfill, and the empty state says so.
 */
@Composable
fun RecapScreen(onBack: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    // Parse up to 20k stored sessions off the main thread.
    var events by remember { mutableStateOf<List<PlayEvent>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        events = withContext(Dispatchers.IO) { StatsStore.events(context) }
        loaded = true
    }
    var period by remember { mutableStateOf(StatsPeriod.WEEK) }
    val summary = remember(events, period) {
        Stats.summarize(events, period, System.currentTimeMillis())
    }
    val periods = listOf(
        StatsPeriod.TODAY to "Today",
        StatsPeriod.WEEK to "Week",
        StatsPeriod.MONTH to "Month",
        StatsPeriod.YEAR to "Year",
        StatsPeriod.ALL to "All"
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text(
                "Stats & recap", color = Tokens.TextPrimary, fontSize = 26.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
            )
            CircleIconButton(
                Icons.Filled.Share, "Share recap image",
                onClick = { shareRecapImage(context, period, summary) }
            )
        }
        Spacer(Modifier.height(12.dp))

        TabRow(
            selectedTabIndex = periods.indexOfFirst { it.first == period },
            containerColor = Color.Transparent,
            contentColor = Tokens.TextPrimary,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(
                        positions[periods.indexOfFirst { it.first == period }]
                    ),
                    color = Tokens.TextPrimary
                )
            },
            divider = { }
        ) {
            periods.forEach { (p, label) ->
                Tab(
                    selected = period == p,
                    onClick = { period = p },
                    text = {
                        Text(
                            label, fontSize = 13.sp, maxLines = 1, softWrap = false,
                            color = if (period == p) Tokens.TextPrimary else Tokens.TextMuted
                        )
                    }
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        if (!loaded) {
            Text(
                "Loading stats…",
                color = Tokens.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp
            )
            Spacer(Modifier.height(24.dp))
            return@Column
        }
        if (events.isEmpty()) {
            Text(
                "No listening stats yet.\n\nTracking starts with this version — " +
                    "play some music and your totals, top songs, heatmap " +
                    "and streaks will build up here. Everything stays on " +
                    "this phone.",
                color = Tokens.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp
            )
            Spacer(Modifier.height(24.dp))
            return@Column
        }

        Text(
            Stats.formatListened(summary.totalMs),
            color = Tokens.TextPrimary, fontSize = 40.sp, fontWeight = FontWeight.Bold
        )
        Text(
            "listened · ${periods.first { it.first == period }.second.lowercase()}",
            color = Tokens.TextMuted, fontSize = 13.sp
        )
        Spacer(Modifier.height(16.dp))

        StatRow(Icons.Filled.MusicNote, "Plays", "${summary.plays}")
        StatRow(Icons.Filled.CheckCircle, "Completions", "${summary.completions}")
        StatRow(Icons.Filled.SkipNext, "Skips", "${summary.skips}")
        StatRow(
            Icons.Filled.BarChart, "Completion rate",
            "${(summary.completionRate * 100).toInt()}%"
        )
        StatRow(
            Icons.Filled.LocalFireDepartment, "Streak (all time)",
            "${summary.currentStreakDays} day${if (summary.currentStreakDays == 1) "" else "s"}" +
                " · longest ${summary.longestStreakDays}" +
                " · ${summary.activeDays} active days"
        )

        SectionTitle("Time of day")
        val todLabels = listOf("Night 0–5", "Morning 6–11", "Afternoon 12–17", "Evening 18–23")
        val todMax = summary.timeOfDayMs.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        todLabels.forEachIndexed { i, label ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = Tokens.TouchTarget),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    label, color = Tokens.TextSecondary, fontSize = 13.sp,
                    modifier = Modifier.width(118.dp)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(Tokens.ChipShape)
                        .background(Tokens.SurfaceHighest)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(summary.timeOfDayMs[i].toFloat() / todMax)
                            .height(8.dp)
                            .background(Tokens.TextPrimary)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    Stats.formatListened(summary.timeOfDayMs[i]),
                    color = Tokens.TextPrimary, fontSize = 13.sp
                )
            }
        }

        TopSection(Icons.Filled.MusicNote, "Top songs", summary.topSongs)
        TopSection(Icons.Filled.Person, "Top artists", summary.topArtists)
        TopSection(Icons.Filled.Album, "Top albums", summary.topAlbums)
        if (summary.topGenres.isEmpty()) {
            SectionTitle("Top genres")
            Text(
                "No genre tags on the tracks played in this period.",
                color = Tokens.TextMuted, fontSize = 13.sp
            )
        } else {
            TopSection(Icons.Filled.Category, "Top genres", summary.topGenres)
        }

        SectionTitle("Listening heatmap (all time)")
        Heatmap(summary.heatmap)
        Text(
            "Rows Mon–Sun, columns 0–23h. Brighter = more listening.",
            color = Tokens.TextMuted, fontSize = 12.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(20.dp))
    Text(
        text.uppercase(), color = Tokens.TextMuted, fontSize = 11.sp,
        fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun StatRow(icon: ImageVector, label: String, value: String) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.TouchTarget)
                .padding(horizontal = 4.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon, contentDescription = null, tint = Tokens.TextPrimary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Text(label, color = Tokens.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(value, color = Tokens.TextSecondary, fontSize = 14.sp)
        }
        Hairline()
    }
}

@Composable
private fun TopSection(icon: ImageVector, title: String, items: List<NamedStat>) {
    SectionTitle(title)
    if (items.isEmpty()) {
        Text("Nothing in this period yet.", color = Tokens.TextMuted, fontSize = 13.sp)
        return
    }
    items.forEachIndexed { i, item ->
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.TouchTarget)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${i + 1}", color = Tokens.TextMuted, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp)
                )
                Icon(
                    icon, contentDescription = null, tint = Tokens.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.name, color = Tokens.TextPrimary, fontSize = 15.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1
                    )
                    if (item.detail.isNotBlank()) {
                        Text(item.detail, color = Tokens.TextMuted, fontSize = 12.sp, maxLines = 1)
                    }
                }
                Text(
                    "${Stats.formatListened(item.listenedMs)} · ${item.plays}×",
                    color = Tokens.TextSecondary, fontSize = 13.sp
                )
            }
            Hairline()
        }
    }
}

@Composable
private fun Heatmap(heat: List<List<Long>>) {
    val max = heat.maxOfOrNull { row -> row.maxOrNull() ?: 0L }?.coerceAtLeast(1L) ?: 1L
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    Column {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(36.dp))
            listOf("0", "6", "12", "18").forEach { h ->
                Text(
                    h, color = Tokens.TextMuted, fontSize = 10.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        heat.forEachIndexed { day, row ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    days[day], color = Tokens.TextMuted, fontSize = 11.sp,
                    modifier = Modifier.width(36.dp)
                )
                row.forEach { ms ->
                    val alpha = if (ms == 0L) 0.08f else {
                        0.25f + 0.75f * (ms.toFloat() / max)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(16.dp)
                            .padding(horizontal = 1.dp)
                            .clip(Tokens.ChipShape)
                            .background(Color.White.copy(alpha = alpha))
                    )
                }
            }
        }
    }
}

/** Render a monochrome recap card and hand it to the share sheet. */
private fun shareRecapImage(
    context: Context,
    period: StatsPeriod,
    summary: com.myu.player.core.StatsSummary
) {
    try {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(android.graphics.Color.BLACK)
        val title = Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 64f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val big = Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 150f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val body = Paint().apply {
            color = android.graphics.Color.rgb(184, 184, 192)
            textSize = 44f
            isAntiAlias = true
        }
        val label = Paint().apply {
            color = android.graphics.Color.rgb(122, 122, 133)
            textSize = 36f
            isAntiAlias = true
        }
        val periodName = when (period) {
            StatsPeriod.TODAY -> "Today"
            StatsPeriod.WEEK -> "This week"
            StatsPeriod.MONTH -> "This month"
            StatsPeriod.YEAR -> "This year"
            StatsPeriod.ALL -> "All time"
        }
        var y = 150f
        canvas.drawText("Music recap", 80f, y, title); y += 70f
        canvas.drawText(periodName, 80f, y, label); y += 190f
        canvas.drawText(Stats.formatListened(summary.totalMs), 80f, y, big); y += 70f
        canvas.drawText("listened", 80f, y, label); y += 110f
        fun line(name: String, value: String?) {
            if (value.isNullOrBlank()) return
            canvas.drawText(name, 80f, y, label); y += 58f
            val text = if (value.length > 34) value.take(33) + "…" else value
            canvas.drawText(text, 80f, y, body); y += 90f
        }
        line("Top song", summary.topSongs.firstOrNull()?.name)
        line("Top artist", summary.topArtists.firstOrNull()?.name)
        line("Top album", summary.topAlbums.firstOrNull()?.name)
        line("Top genre", summary.topGenres.firstOrNull()?.name)
        y += 20f
        canvas.drawText(
            "${summary.plays} plays · ${summary.completions} completions · " +
                "${summary.skips} skips",
            80f, y, body
        ); y += 70f
        canvas.drawText(
            "${summary.currentStreakDays}-day streak · built by Myu",
            80f, y, label
        )

        val dir = File(context.cacheDir, "recap").apply { mkdirs() }
        val file = File(dir, "music-recap.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Must match the hardcoded manifest authority exactly (the
        // manual build does no ${applicationId} substitution).
        val uri = FileProvider.getUriForFile(
            context, "com.myu.player.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share recap"))
    } catch (e: Exception) {
        Toast.makeText(context, "Couldn't create recap image.", Toast.LENGTH_SHORT).show()
    }
}
