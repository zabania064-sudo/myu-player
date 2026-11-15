package com.myu.player.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.Id3
import com.myu.player.core.Library
import com.myu.player.core.PlayerState
import com.myu.player.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NowPlayingActions(
    val toggle: () -> Unit,
    val next: () -> Unit,
    val prev: () -> Unit,
    val seek: (Long) -> Unit,
    val openFixer: (Track) -> Unit,
    val toggleFavorite: (Track) -> Unit,
    val isFavorite: (Track) -> Boolean
)

@Composable
fun NowPlayingScreen(actions: NowPlayingActions, onBack: () -> Unit) {
    val track = PlayerState.current
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        TextButton(onClick = onBack) { Text("‹ Library", color = Color.White) }
        if (track == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing playing.", color = Color.Gray)
            }
            return
        }
        var showLyrics by remember(track.path) { mutableStateOf(false) }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))
            // spinning-disc cover, like his widget reference
            val spin = rememberInfiniteTransition(label = "spin")
            val angle by spin.animateFloat(
                initialValue = 0f, targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing)),
                label = "angle"
            )
            Box(
                Modifier
                    .size(240.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1A1A1E)),
                contentAlignment = Alignment.Center
            ) {
                CoverImage(
                    track, 240.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .rotate(if (PlayerState.isPlaying) angle else 0f)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(track.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(track.artist, color = Color.Gray, fontSize = 15.sp, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            if (showLyrics) {
                LyricsPanel(track, Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(1f))
            }
            // seek
            val dur = if (PlayerState.durationMs > 0) PlayerState.durationMs else track.durationMs
            var scrub by remember { mutableStateOf<Float?>(null) }
            Slider(
                value = scrub ?: if (dur > 0) PlayerState.positionMs.toFloat() / dur else 0f,
                onValueChange = { scrub = it },
                onValueChangeFinished = {
                    scrub?.let { actions.seek((it * dur).toLong()) }
                    scrub = null
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color(0xFF333338)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(PlayerState.positionMs), color = Color.Gray, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(formatTime(dur), color = Color.Gray, fontSize = 12.sp)
            }
            // transport
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { PlayerState.shuffle = !PlayerState.shuffle }) {
                    Icon(
                        Icons.Filled.Shuffle, contentDescription = "Shuffle",
                        tint = if (PlayerState.shuffle) Color.White else Color.Gray
                    )
                }
                IconButton(onClick = actions.prev) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                }
                IconButton(onClick = actions.toggle, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (PlayerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = "Play or pause", tint = Color.White,
                        modifier = Modifier.size(44.dp)
                    )
                }
                IconButton(onClick = actions.next) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White)
                }
                IconButton(onClick = { PlayerState.repeatOne = !PlayerState.repeatOne }) {
                    Icon(
                        if (PlayerState.repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = "Repeat",
                        tint = if (PlayerState.repeatOne) Color.White else Color.Gray
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showLyrics = !showLyrics }) {
                    Text(if (showLyrics) "Hide lyrics" else "Lyrics", color = Color.White)
                }
                IconButton(onClick = { actions.toggleFavorite(track) }) {
                    Icon(
                        if (actions.isFavorite(track)) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (actions.isFavorite(track)) Color.White else Color.Gray
                    )
                }
                IconButton(onClick = { actions.openFixer(track) }) {
                    Icon(Icons.Filled.Edit, contentDescription = "Fix tags", tint = Color.White)
                }
            }
            if (PlayerState.sleepMinutesLeft > 0) {
                Text(
                    "Sleep timer: ${PlayerState.sleepMinutesLeft} min left",
                    color = Color.Gray, fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun LyricsPanel(track: Track, modifier: Modifier = Modifier) {
    var entries by remember(track.path, PlayerState.trackVersion) { mutableStateOf<List<Id3.Lyrics>?>(null) }
    LaunchedEffect(track.path, PlayerState.trackVersion) {
        entries = withContext(Dispatchers.IO) { Library.embeddedLyrics(track) }
    }
    val list = entries
    Box(modifier.fillMaxWidth()) {
        when {
            list == null -> Text("Loading lyrics…", color = Color.Gray)
            list.isEmpty() -> Text(
                "No embedded lyrics in this file.\nOpen the fixer (pencil) to add them — by lookup or by hand.",
                color = Color.Gray, fontSize = 14.sp
            )
            else -> {
                var sel by remember(track.path) { mutableStateOf(0) }
                Column {
                    if (list.size > 1) {
                        TabRow(
                            selectedTabIndex = sel.coerceAtMost(list.size - 1),
                            containerColor = Color.Black,
                            contentColor = Color.White,
                            indicator = { positions ->
                                TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(positions[sel.coerceAtMost(list.size - 1)]),
                                    color = Color.White
                                )
                            }
                        ) {
                            list.forEachIndexed { i, l ->
                                Tab(selected = sel == i, onClick = { sel = i }, text = {
                                    Text(
                                        lyricsLabel(l), fontSize = 12.sp,
                                        color = if (sel == i) Color.White else Color.Gray
                                    )
                                })
                            }
                        }
                    }
                    Text(
                        list[sel.coerceAtMost(list.size - 1)].text,
                        color = Color(0xFFE8E8E8), fontSize = 15.sp,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 12.dp)
                    )
                }
            }
        }
    }
}

fun lyricsLabel(l: Id3.Lyrics): String {
    val d = l.desc.trim()
    return when {
        d.equals("Romaji", true) || d.equals("Rōmaji", true) -> "Rōmaji"
        l.lang.startsWith("jpn") || l.lang.startsWith("ja") -> if (d.isBlank()) "Japanese" else d
        l.lang.startsWith("eng") || l.lang.startsWith("en") -> if (d.isBlank()) "English" else d
        d.isNotBlank() -> d
        l.lang.isNotBlank() -> l.lang.uppercase()
        else -> "Lyrics"
    }
}
