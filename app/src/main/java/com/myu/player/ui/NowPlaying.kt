package com.myu.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lens
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.AudioOutputs
import com.myu.player.core.Id3
import com.myu.player.core.Library
import com.myu.player.core.PlayerState
import com.myu.player.core.RepeatMode
import com.myu.player.core.Track
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NowPlayingActions(
    val toggle: () -> Unit,
    val next: () -> Unit,
    val prev: () -> Unit,
    val seek: (Long) -> Unit,
    val openFixer: (Track) -> Unit,
    val toggleFavorite: (Track) -> Unit,
    val isFavorite: (Track) -> Boolean,
    val setOutput: (Int) -> Unit
)

@Composable
fun NowPlayingScreen(actions: NowPlayingActions, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    // Item 9: the system back gesture steps back inside the app first.
    BackHandler { onBack() }
    var showOutputs by remember { mutableStateOf(false) }
    val track = PlayerState.current

    // Swipe-down to minimize (Spotify / YT Music behavior): a vertical
    // drag on the non-scrollable regions — header, cover, title, the
    // empty middle, the control rows — pulls the whole screen down
    // with the finger. Past ~27% of the screen height, or on a fast
    // downward fling, releasing dismisses to the Library (the existing
    // slide-down exit transition takes over from the dragged offset);
    // below the threshold it springs back. The seek slider and the
    // scrollable lyrics panel deliberately carry NO drag handler, so
    // scrubbing and lyric scrolling never fight the gesture. The back
    // button / predictive back path is untouched.
    val dismissScope = rememberCoroutineScope()
    val dismissOffset = remember { Animatable(0f) }
    val density = LocalDensity.current
    val screenHeightPx = with(density) {
        LocalConfiguration.current.screenHeightDp.dp.toPx()
    }
    val dismissThresholdPx = screenHeightPx * 0.27f
    fun springBack() {
        dismissScope.launch {
            dismissOffset.animateTo(
                0f,
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }
    val dismissDrag = Modifier.pointerInput(Unit) {
        val samples = mutableListOf<Pair<Long, Float>>()
        detectVerticalDragGestures(
            onDragStart = { samples.clear() },
            onDragEnd = {
                // Downward velocity over the last ~120ms of the drag.
                val now = samples.lastOrNull()?.first ?: 0L
                val window = samples.filter { now - it.first <= 120 }
                val velocity = if (window.size >= 2) {
                    val dt = (window.last().first - window.first().first).coerceAtLeast(1)
                    (window.last().second - window.first().second) / dt * 1000f
                } else {
                    0f
                }
                if (dismissOffset.value > dismissThresholdPx ||
                    (velocity > 1400f && dismissOffset.value > 60f)
                ) {
                    onBack()
                } else {
                    springBack()
                }
                samples.clear()
            },
            onDragCancel = {
                springBack()
                samples.clear()
            },
            onVerticalDrag = { change, dragAmount ->
                val target = (dismissOffset.value + dragAmount).coerceAtLeast(0f)
                dismissScope.launch { dismissOffset.snapTo(target) }
                samples += change.uptimeMillis to target
                if (samples.size > 24) samples.removeAt(0)
            }
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .offset { IntOffset(0, dismissOffset.value.roundToInt()) }
            .background(Tokens.Bg)
    ) {
        if (track != null) {
            // ambient backdrop: the cover, blurred and darkened
            CoverImage(
                track, 800.dp, rounded = false, crossfade = true,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        renderEffect = androidx.compose.ui.graphics.BlurEffect(64f, 64f)
                    }
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
            )
        }
        Column(Modifier.fillMaxSize()) {
            // Items 8 + 10: proper 48dp circle buttons, inset from the edges —
            // back on the left, Settings gear on the right, reachable without
            // leaving the player.
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp)
                    .then(dismissDrag),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = onBack)
                Spacer(Modifier.weight(1f))
                CircleIconButton(
                    icon = Icons.Filled.Speaker,
                    contentDescription = "Audio output",
                    onClick = { showOutputs = true }
                )
                Spacer(Modifier.width(10.dp))
                CircleIconButton(
                    icon = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings
                )
            }
            if (track == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nothing playing.", color = Tokens.TextMuted)
                }
                return
            }
            var showLyrics by remember(track.path) { mutableStateOf(false) }
            val context = androidx.compose.ui.platform.LocalContext.current
            var boxMode by remember {
                mutableStateOf(
                    context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
                        .getBoolean("box_mode", false)
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(8.dp))
                // Continuous disc rotation: the angle is seeded from (and
                // written back to) PlayerState.discAngle, so it NEVER
                // restarts from zero — pausing freezes it in place, track
                // changes keep it, and leaving/re-entering this screen
                // resumes exactly where it stopped.
                var angle by remember { mutableFloatStateOf(PlayerState.discAngle) }
                LaunchedEffect(PlayerState.isPlaying) {
                    if (!PlayerState.isPlaying) return@LaunchedEffect
                    var last = -1L
                    while (true) {
                        withFrameMillis { ms ->
                            if (last >= 0L) {
                                angle = (angle + (ms - last).toFloat() * 360f / 14000f) % 360f
                                PlayerState.discAngle = angle
                            }
                            last = ms
                        }
                    }
                }
                // Item 1: with lyrics open the cover shrinks SMALL so the
                // lyrics board gets the room; closed, it claims the space.
                val coverSize by androidx.compose.animation.core.animateDpAsState(
                    targetValue = if (showLyrics) 104.dp else 304.dp,
                    label = "coverSize"
                )
                if (boxMode) {
                    CoverImage(
                        track, coverSize, crossfade = true,
                        modifier = Modifier
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                            .then(dismissDrag)
                    )
                } else {
                    Box(
                        Modifier
                            .size(coverSize)
                            .clip(CircleShape)
                            .background(Tokens.Surface)
                            .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                            .then(dismissDrag),
                        contentAlignment = Alignment.Center
                    ) {
                        CoverImage(
                            track, coverSize, rounded = false, crossfade = true,
                            modifier = Modifier
                                .clip(CircleShape)
                                .graphicsLayer { rotationZ = angle }
                        )
                        // spindle hole, like a real record
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Tokens.Bg)
                                .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        )
                    }
                }
                Spacer(Modifier.height(if (showLyrics) 10.dp else 18.dp))
                // Item 7: the Disc/Box toggle lives BY THE COVER now — a
                // labeled pill naming the current style, tap to switch.
                // (Same control also exists in Settings → Appearance.)
                Row(
                    Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            boxMode = !boxMode
                            context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("box_mode", boxMode).apply()
                        }
                        .padding(horizontal = 14.dp)
                        .then(dismissDrag),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (boxMode) Icons.Filled.Album else Icons.Filled.Lens,
                        contentDescription = null, tint = Tokens.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (boxMode) "Box cover" else "Disc cover",
                        color = Tokens.TextPrimary, fontSize = 13.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false
                    )
                }
                Spacer(Modifier.height(if (showLyrics) 10.dp else 16.dp))
                Text(
                    track.title, color = Tokens.TextPrimary, fontSize = 22.sp,
                    fontWeight = FontWeight.Bold, maxLines = if (showLyrics) 1 else 2,
                    textAlign = TextAlign.Center, modifier = dismissDrag
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    track.artist, color = Tokens.TextSecondary, fontSize = 15.sp,
                    maxLines = 1, textAlign = TextAlign.Center, modifier = dismissDrag
                )
                // Item 2: the seek bar sits up here under the title (the
                // pre-v0.3 placement) so the lyrics board below gets every
                // remaining pixel of vertical room.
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
                        thumbColor = Tokens.TextPrimary,
                        activeTrackColor = Tokens.TextPrimary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth().then(dismissDrag)) {
                    Text(formatTime(PlayerState.positionMs), color = Tokens.TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(dur), color = Tokens.TextSecondary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(8.dp))
                if (showLyrics) {
                    // No drag handler here — the panel scrolls its text.
                    LyricsPanel(track, Modifier.weight(1f))
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth().then(dismissDrag))
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = dismissDrag, verticalAlignment = Alignment.CenterVertically) {
                    // State tints ease between muted and lit instead of snapping.
                    val shuffleTint by androidx.compose.animation.animateColorAsState(
                        targetValue = if (PlayerState.shuffle) Tokens.TextPrimary else Tokens.TextMuted,
                        animationSpec = tween(180), label = "shuffleTint"
                    )
                    IconButton(onClick = {
                        PlayerState.shuffle = !PlayerState.shuffle
                        context.getSharedPreferences("playback", android.content.Context.MODE_PRIVATE)
                            .edit().putBoolean("shuffle", PlayerState.shuffle).apply()
                    }) {
                        Icon(
                            Icons.Filled.Shuffle, contentDescription = "Shuffle",
                            tint = shuffleTint
                        )
                    }
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .clickableScale { actions.prev() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.SkipPrevious, contentDescription = "Previous",
                            tint = Tokens.TextPrimary, modifier = Modifier.size(34.dp)
                        )
                    }
                    Box(
                        Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Tokens.TextPrimary)
                            .clickableScale { actions.toggle() },
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = PlayerState.isPlaying,
                            transitionSpec = {
                                (fadeIn(tween(140)) + scaleIn(initialScale = 0.75f, animationSpec = tween(140))) togetherWith
                                    fadeOut(tween(90))
                            },
                            label = "playIcon"
                        ) { playing ->
                            Icon(
                                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Play or pause", tint = Tokens.Bg,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .clickableScale { actions.next() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.SkipNext, contentDescription = "Next",
                            tint = Tokens.TextPrimary, modifier = Modifier.size(34.dp)
                        )
                    }
                    // 3-state loop: OFF (dim Repeat) → ALL (lit Repeat) →
                    // ONE (lit RepeatOne) → OFF. Same slot in the row; the
                    // icon crossfades and the tint eases on every change.
                    val repeatTint by androidx.compose.animation.animateColorAsState(
                        targetValue = if (PlayerState.repeatMode == RepeatMode.OFF) {
                            Tokens.TextMuted
                        } else {
                            Tokens.TextPrimary
                        },
                        animationSpec = tween(180), label = "repeatTint"
                    )
                    IconButton(onClick = {
                        PlayerState.repeatMode = when (PlayerState.repeatMode) {
                            RepeatMode.OFF -> RepeatMode.ALL
                            RepeatMode.ALL -> RepeatMode.ONE
                            RepeatMode.ONE -> RepeatMode.OFF
                        }
                        context.getSharedPreferences("playback", android.content.Context.MODE_PRIVATE)
                            .edit().putString("repeat_mode", PlayerState.repeatMode.name).apply()
                    }) {
                        AnimatedContent(
                            targetState = PlayerState.repeatMode,
                            transitionSpec = {
                                fadeIn(tween(140)) togetherWith fadeOut(tween(90))
                            },
                            label = "repeatIcon"
                        ) { mode ->
                            Icon(
                                if (mode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                contentDescription = when (mode) {
                                    RepeatMode.OFF -> "Repeat off"
                                    RepeatMode.ALL -> "Repeat all"
                                    RepeatMode.ONE -> "Repeat one"
                                },
                                tint = repeatTint
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                // Item 3: one row of equal-weight, fixed-height chips —
                // nothing stretches, nothing wraps, nothing overflows.
                Row(
                    Modifier.fillMaxWidth().then(dismissDrag),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActionChip(
                        modifier = Modifier.weight(1f),
                        icon = { Icon(Icons.Filled.Lyrics, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)) },
                        label = if (showLyrics) "Hide lyrics" else "Lyrics",
                        onClick = { showLyrics = !showLyrics }
                    )
                    ActionChip(
                        modifier = Modifier.weight(1f),
                        icon = {
                            Icon(
                                if (actions.isFavorite(track)) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)
                            )
                        },
                        label = "Favorite",
                        onClick = { actions.toggleFavorite(track) }
                    )
                    ActionChip(
                        modifier = Modifier.weight(1f),
                        icon = { Icon(Icons.Filled.Edit, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)) },
                        label = "Fix file",
                        onClick = { actions.openFixer(track) }
                    )
                    if (PlayerState.sleepMinutesLeft > 0) {
                        ActionChip(
                            modifier = Modifier.weight(1f),
                            icon = { Icon(Icons.Filled.Timer, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)) },
                            label = "${PlayerState.sleepMinutesLeft}m",
                            onClick = { }
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
        if (showOutputs) {
            OutputPickerDialog(
                onDismiss = { showOutputs = false },
                onPick = { id ->
                    actions.setOutput(id)
                    showOutputs = false
                }
            )
        }
    }
}

/**
 * Audio output picker: phone speaker, wired (while connected), and
 * Bluetooth devices. Enumerated fresh on every open; the active row is
 * marked from PlayerState.routedDeviceId, which the service keeps
 * current via its routing listener — so a route changed outside the
 * app (unplug, Bluetooth drop) shows correctly next open.
 */
@Composable
private fun OutputPickerDialog(onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val outputs = remember { AudioOutputs.list(context) }
    val btBlocked = remember { AudioOutputs.bluetoothNamesBlocked(context) }
    val activeId = PlayerState.routedDeviceId
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio output") },
        text = {
            Column {
                if (outputs.isEmpty()) {
                    Text("No outputs found.", color = Tokens.TextMuted)
                }
                outputs.forEach { out ->
                    val active = out.id == activeId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                            .clickable { onPick(out.id) }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            when (out.kind) {
                                AudioOutputs.Kind.SPEAKER -> Icons.Filled.Speaker
                                AudioOutputs.Kind.WIRED -> Icons.Filled.Headphones
                                AudioOutputs.Kind.BLUETOOTH -> Icons.Filled.Bluetooth
                            },
                            contentDescription = null,
                            tint = if (active) Tokens.TextPrimary else Tokens.TextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            out.name,
                            color = if (active) Tokens.TextPrimary else Tokens.TextSecondary,
                            fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        if (active) {
                            Icon(
                                Icons.Filled.Check, contentDescription = "Active",
                                tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                if (btBlocked && outputs.any { it.kind == AudioOutputs.Kind.BLUETOOTH }) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Bluetooth names stay hidden without the Nearby devices " +
                            "permission, so devices show generic labels.",
                        color = Tokens.TextMuted, fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun ActionChip(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit
) {
    // Item 3: fixed height, single-line label — the old wrap-content chips
    // could stretch into tall pills when a sibling set the row height.
    Row(
        modifier
            .height(44.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(Modifier.size(6.dp))
        Text(
            label, color = Tokens.TextPrimary, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false
        )
    }
}

@Composable
private fun LyricsPanel(track: Track, modifier: Modifier = Modifier) {
    var entries by remember(track.path, PlayerState.trackVersion) { mutableStateOf<List<Id3.Lyrics>?>(null) }
    LaunchedEffect(track.path, PlayerState.trackVersion) {
        entries = withContext(Dispatchers.IO) { Library.embeddedLyrics(track) }
    }
    val list = entries
    Box(
        modifier
            .fillMaxWidth()
            .clip(Tokens.CardShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        when {
            list == null -> Text("Loading lyrics…", color = Tokens.TextMuted)
            // Item 1: the empty state scrolls if space ever gets tight, so
            // the card can never clip the message mid-sentence again.
            list.isEmpty() -> Text(
                "No embedded lyrics in this file.\nOpen “Fix file” to add them — by lookup or by hand.",
                color = Tokens.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
            else -> {
                var sel by remember(track.path) { mutableStateOf(0) }
                Column {
                    if (list.size > 1) {
                        TabRow(
                            selectedTabIndex = sel.coerceAtMost(list.size - 1),
                            containerColor = Color.Transparent,
                            contentColor = Tokens.TextPrimary,
                            indicator = { positions ->
                                TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(positions[sel.coerceAtMost(list.size - 1)]),
                                    color = Tokens.TextPrimary
                                )
                            }
                        ) {
                            list.forEachIndexed { i, l ->
                                Tab(selected = sel == i, onClick = { sel = i }, text = {
                                    Text(
                                        lyricsLabel(l), fontSize = 12.sp,
                                        color = if (sel == i) Tokens.TextPrimary else Tokens.TextMuted
                                    )
                                })
                            }
                        }
                    }
                    Text(
                        list[sel.coerceAtMost(list.size - 1)].text,
                        color = Tokens.TextPrimary, fontSize = 15.sp,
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
