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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lens
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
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
import com.myu.player.core.LyricsSync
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
fun NowPlayingScreen(
    actions: NowPlayingActions,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQueue: () -> Unit
) {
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

    // v0.4.4: horizontal swipe ON THE COVER changes track — left is
    // next, right is previous, the standard player move. It lives in
    // its own pointerInput with a horizontal-only detector, so it runs
    // alongside the vertical dismiss drag without fighting it: the
    // dismiss detector only ever locks onto vertical movement, this
    // one only onto horizontal. Attached to the cover only — the seek
    // slider, lyrics panel and control rows stay swipe-free.
    val coverSwipe = Modifier.pointerInput(Unit) {
        var totalX = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalX = 0f },
            onDragEnd = {
                val threshold = 72.dp.toPx()
                if (totalX <= -threshold) actions.next()
                else if (totalX >= threshold) actions.prev()
                totalX = 0f
            },
            onDragCancel = { totalX = 0f },
            onHorizontalDrag = { _, dragAmount -> totalX += dragAmount }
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
                    icon = Icons.Filled.QueueMusic,
                    contentDescription = "Up next",
                    onClick = onOpenQueue
                )
                Spacer(Modifier.width(12.dp))
                CircleIconButton(
                    icon = Icons.Filled.Speaker,
                    contentDescription = "Audio output",
                    onClick = { showOutputs = true }
                )
                Spacer(Modifier.width(12.dp))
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
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(4.dp))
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
                // Item 1: with lyrics open the cover shrinks so the
                // lyrics board gets the room; closed, it claims the space.
                // v0.3.9: cover goes BIG — closed is responsive-large
                // (min of width-32 and 42% of screen height, floored at
                // the old 304dp), open is 176dp instead of the old 104dp
                // postage stamp.
                val config = LocalConfiguration.current
                // v0.4.4: on short screens (a phone in landscape is only
                // ~360dp tall) the 304dp floor below would push the
                // controls off the bottom of this non-scrolling column.
                // Short screens get a 160dp floor so the 42%-of-height
                // share governs and everything fits; portrait keeps the
                // v0.3.9 big-cover floor untouched.
                val coverFloor = if (config.screenHeightDp < 500) 160.dp else 304.dp
                val closedCoverSize = minOf(
                    (config.screenWidthDp - 32).dp,
                    (config.screenHeightDp * 0.42f).dp
                ).coerceAtLeast(coverFloor)
                val coverSize by androidx.compose.animation.core.animateDpAsState(
                    targetValue = if (showLyrics) 104.dp else closedCoverSize,
                    label = "coverSize"
                )
                if (boxMode) {
                    CoverImage(
                        track, coverSize, crossfade = true,
                        modifier = Modifier
                            .clip(Tokens.SheetShape)
                            .then(dismissDrag)
                            .then(coverSwipe)
                    )
                } else {
                    Box(
                        Modifier
                            .size(coverSize)
                            .clip(CircleShape)
                            .background(Tokens.Surface)
                            .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                            .then(dismissDrag)
                            .then(coverSwipe),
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
                Spacer(Modifier.height(if (showLyrics) Tokens.SpaceSm else Tokens.SpaceMd))
                // Item 7: the Disc/Box toggle lives BY THE COVER now — a
                // labeled pill naming the current style, tap to switch.
                // (Same control also exists in Settings → Appearance.)
                if (!showLyrics) Row(
                    Modifier
                        .height(Tokens.ChipHeight)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            boxMode = !boxMode
                            context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("box_mode", boxMode).apply()
                        }
                        .padding(horizontal = 16.dp)
                        .then(dismissDrag),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (boxMode) Icons.Filled.Album else Icons.Filled.Lens,
                        contentDescription = null, tint = Tokens.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (boxMode) "Box cover" else "Disc cover",
                        color = Tokens.TextPrimary, fontSize = 13.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false
                    )
                }
                Spacer(Modifier.height(if (showLyrics) Tokens.SpaceSm else Tokens.SpaceMd))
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
                    LyricsPanel(track, Modifier.weight(1f).fillMaxWidth(), onSeek = actions.seek)
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth().then(dismissDrag))
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = dismissDrag, verticalAlignment = Alignment.CenterVertically) {
                    // State tints ease between muted and lit instead of snapping.
                    val shuffleTint by androidx.compose.animation.animateColorAsState(
                        targetValue = if (PlayerState.shuffle) Tokens.TextPrimary else Tokens.TextMuted,
                        animationSpec = tween(Tokens.AnimFastMs), label = "shuffleTint"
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
                                (fadeIn(tween(Tokens.AnimFastMs)) + scaleIn(initialScale = 0.75f, animationSpec = tween(Tokens.AnimFastMs))) togetherWith
                                    fadeOut(tween(Tokens.AnimFastMs))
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
                        animationSpec = tween(Tokens.AnimFastMs), label = "repeatTint"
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
                                fadeIn(tween(Tokens.AnimFastMs)) togetherWith fadeOut(tween(Tokens.AnimFastMs))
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
                Spacer(Modifier.height(8.dp))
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
                        label = if (showLyrics) "Hide" else "Lyrics",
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
                Spacer(Modifier.height(12.dp))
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
                            .clip(Tokens.ThumbShape)
                            .clickable { onPick(out.id) }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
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
            .height(Tokens.ButtonHeight)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(Modifier.size(6.dp))
        Text(
            label, color = Tokens.TextPrimary, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LyricsPanel(
    track: Track,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var entries by remember(track.path, PlayerState.trackVersion) {
        mutableStateOf<List<Id3.Lyrics>?>(null)
    }
    var synced by remember(track.path, PlayerState.trackVersion) {
        mutableStateOf<LyricsSync.Resolved?>(null)
    }
    var syncChecked by remember(track.path, PlayerState.trackVersion) {
        mutableStateOf(false)
    }
    var offsetMs by remember(track.path) {
        mutableStateOf(LyricsSync.offsetMs(context, track))
    }
    LaunchedEffect(track.path, PlayerState.trackVersion) {
        entries = withContext(Dispatchers.IO) { Library.embeddedLyrics(track) }
        // Sidecar .lrc first, then embedded timestamps, cache, LRCLIB.
        synced = withContext(Dispatchers.IO) { LyricsSync.resolve(context, track) }
        syncChecked = true
    }
    val list = entries
    Box(
        modifier
            .fillMaxSize()
            .fillMaxWidth()
            .clip(Tokens.CardShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        when {
            list == null -> Text("Loading lyrics…", color = Tokens.TextMuted)
            list.isEmpty() && synced == null && !syncChecked ->
                Text("Loading lyrics…", color = Tokens.TextMuted)
            list.isEmpty() && synced == null -> Text(
                "No embedded lyrics in this file, and no synced lyrics found.\n" +
                    "Open “Fix file” to add them — by lookup or by hand.",
                color = Tokens.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
            else -> {
                // Tabs: embedded variants (JP / Romaji / EN as tagged).
                // A variant whose line count matches the synced lines
                // inherits the timings; if none matches, the synced
                // original gets its own tab. No embedded lyrics at all
                // = just the synced view.
                // Checker sev3: a TIMED embedded entry is the synced
                // source itself, not a variant — exclude it from the
                // variant tabs so raw "[mm:ss.xx]" text never shows;
                // the clean parsed lines get the Synced tab instead.
                val variants = if (synced != null) {
                    list.filter { !LyricsSync.hasTimestamps(it.text) }
                } else {
                    list
                }
                val aligned = variants.map { entry ->
                    synced?.let { LyricsSync.alignVariant(entry.text, it.lines) }
                }
                val showSyncedTab = synced != null &&
                    (variants.isEmpty() || aligned.all { it == null })
                val tabCount = variants.size + if (showSyncedTab) 1 else 0
                var sel by remember(track.path) {
                    mutableStateOf(LyricsSync.variantChoice(context, track))
                }
                val selClamped = sel.coerceIn(0, maxOf(0, tabCount - 1))
                val syncedLines: List<LyricsSync.Line>? = when {
                    showSyncedTab && selClamped == variants.size -> synced?.lines
                    selClamped < aligned.size -> aligned[selClamped]
                    else -> null
                }
                Column(Modifier.fillMaxSize()) {
                    if (tabCount > 1) {
                        TabRow(
                            selectedTabIndex = selClamped,
                            containerColor = Color.Transparent,
                            contentColor = Tokens.TextPrimary,
                            indicator = { positions ->
                                TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(positions[selClamped]),
                                    color = Tokens.TextPrimary
                                )
                            }
                        ) {
                            variants.forEachIndexed { i, l ->
                                Tab(
                                    selected = selClamped == i,
                                    onClick = {
                                        sel = i
                                        LyricsSync.setVariantChoice(context, track, i)
                                    },
                                    text = {
                                        Text(
                                            lyricsLabel(l), fontSize = 12.sp,
                                            color = if (selClamped == i) {
                                                Tokens.TextPrimary
                                            } else {
                                                Tokens.TextMuted
                                            }
                                        )
                                    }
                                )
                            }
                            if (showSyncedTab) {
                                Tab(
                                    selected = selClamped == variants.size,
                                    onClick = {
                                        sel = variants.size
                                        LyricsSync.setVariantChoice(
                                            context, track, variants.size
                                        )
                                    },
                                    text = {
                                        Text(
                                            "Synced", fontSize = 12.sp,
                                            color = if (selClamped == variants.size) {
                                                Tokens.TextPrimary
                                            } else {
                                                Tokens.TextMuted
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                    if (syncedLines != null) {
                        SyncedLyricsList(
                            lines = syncedLines,
                            offsetMs = offsetMs,
                            onSeek = onSeek,
                            modifier = Modifier.weight(1f)
                        )
                        // Offset nudge + source, honest and small.
                        // Two rows: the source label gets the full width
                        // (single line, ellipsized) so it never wraps or
                        // squeezes the offset buttons into truncation.
                        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Text(
                                when (synced?.source) {
                                    "sidecar" -> "Synced · .lrc file"
                                    "embedded" -> "Synced · embedded"
                                    "cache" -> "Synced · LRCLIB (cached)"
                                    "lrclib" -> "Synced · LRCLIB"
                                    else -> "Synced"
                                },
                                color = Tokens.TextMuted, fontSize = 11.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End
                            ) {
                                listOf(-500L to "−0.5", -100L to "−", 100L to "+", 500L to "+0.5")
                                    .forEach { (delta, label) ->
                                        TextButton(onClick = {
                                            offsetMs += delta
                                            LyricsSync.setOffsetMs(context, track, offsetMs)
                                        }) {
                                            Text(
                                                label, color = Tokens.TextSecondary,
                                                fontSize = 13.sp, maxLines = 1, softWrap = false
                                            )
                                        }
                                    }
                                Text(
                                    "%+.1fs".format(offsetMs / 1000f),
                                    color = Tokens.TextMuted, fontSize = 11.sp,
                                    maxLines = 1, softWrap = false
                                )
                            }
                        }
                    } else {
                        Text(
                            variants[selClamped.coerceAtMost(variants.size - 1)].text,
                            color = Tokens.TextPrimary, fontSize = 15.sp,
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Synced line list: current line highlighted, auto-scroll keeps it in
 * view, tap a line to seek there. Highlight follows
 * PlayerState.positionMs (500 ms service ticker) + the per-track offset.
 */
@Composable
private fun SyncedLyricsList(
    lines: List<LyricsSync.Line>,
    offsetMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val position = PlayerState.positionMs
    val current = lines.indexOfLast { it.timeMs + offsetMs <= position }
    LaunchedEffect(current) {
        if (current >= 0) {
            listState.animateScrollToItem(maxOf(0, current - 2))
        }
    }
    LazyColumn(
        modifier.fillMaxWidth(),
        state = listState,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp)
    ) {
        itemsIndexed(lines, key = { i, line -> "$i-${line.timeMs}" }) { i, line ->
            val isCurrent = i == current
            // 48dp minimum tap target per line (checker sev2): the row
            // is at least Tokens.TouchTarget tall, text centred in it.
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.TouchTarget)
                    .clip(Tokens.ChipShape)
                    .clickable { onSeek(maxOf(0L, line.timeMs + offsetMs)) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    line.text.ifBlank { "♪" },
                    color = when {
                        isCurrent -> Tokens.TextPrimary
                        i < current -> Tokens.TextSecondary
                        else -> Tokens.TextMuted
                    },
                    fontSize = if (isCurrent) 17.sp else 15.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    lineHeight = 22.sp,
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth()
                )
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

/** Actions the Up Next view asks the activity to perform on the service. */
class UpNextActions(
    /** Play the natural-list track at this queue index now. */
    val jumpTo: (Int) -> Unit,
    /** Play the user-queued item at this position now. */
    val playUserItem: (Int) -> Unit,
    /** Remove the user-queued item at this position. */
    val removeUserItem: (Int) -> Unit,
    /** Move the user-queued item at this position by delta (-1/+1). */
    val moveUserItem: (Int, Int) -> Unit,
    /** Drop the whole user queue. */
    val clearUserQueue: () -> Unit
)

/**
 * UP NEXT: what's playing, then the user-managed queue (from "Play
 * next" / "Add to queue" in the track menus), then the natural
 * continuation of the list playback came from. User items can be
 * reordered with the ↑/↓ buttons, removed with ✕, cleared wholesale,
 * or tapped to play immediately.
 */
@Composable
fun UpNextScreen(actions: UpNextActions, onBack: () -> Unit) {
    BackHandler { onBack() }
    val current = PlayerState.current
    val userQueue = PlayerState.userQueue
    val queue = PlayerState.queue
    val anchor = PlayerState.index
    val continuation = if (queue.isNotEmpty() && anchor >= 0) {
        (anchor + 1).coerceAtMost(queue.size)..minOf(anchor + 5, queue.size - 1)
    } else {
        IntRange.EMPTY
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text(
                "Up next", color = Tokens.TextPrimary, fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (current == null && userQueue.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Nothing queued.\nUse ⋮ → Play next / Add to queue on any track.",
                    color = Tokens.TextMuted, fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
            return
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)
        ) {
            if (current != null) {
                item(key = "now") {
                    SectionLabel("Now playing")
                    QueueRow(
                        track = current,
                        highlighted = true,
                        onClick = null,
                        trailing = {}
                    )
                }
            }
            if (userQueue.isNotEmpty()) {
                item(key = "userhead") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "UP NEXT · ${userQueue.size}",
                            color = Tokens.TextMuted, fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { actions.clearUserQueue() }) {
                            Text("Clear", color = Tokens.TextSecondary, fontSize = 13.sp)
                        }
                    }
                }
                itemsIndexed(userQueue, key = { pos, t -> "u$pos-" + t.path }) { pos, track ->
                    QueueRow(
                        track = track,
                        highlighted = false,
                        onClick = { actions.playUserItem(pos) },
                        trailing = {
                            IconButton(
                                onClick = { actions.moveUserItem(pos, -1) },
                                enabled = pos > 0,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Filled.ArrowUpward, contentDescription = "Move up",
                                    tint = if (pos > 0) Tokens.TextSecondary else Tokens.SurfaceHighest,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { actions.moveUserItem(pos, 1) },
                                enabled = pos < userQueue.size - 1,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Filled.ArrowDownward, contentDescription = "Move down",
                                    tint = if (pos < userQueue.size - 1) {
                                        Tokens.TextSecondary
                                    } else {
                                        Tokens.SurfaceHighest
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { actions.removeUserItem(pos) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Close, contentDescription = "Remove",
                                    tint = Tokens.TextMuted, modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                }
            }
            if (!continuation.isEmpty()) {
                item(key = "nathead") {
                    SectionLabel(
                        "From " + PlayerState.queueSource.ifBlank { "the list" }
                    )
                }
                itemsIndexed(
                    continuation.toList(),
                    key = { _, idx -> "n" + queue[idx].path + idx }
                ) { _, idx ->
                    QueueRow(
                        track = queue[idx],
                        highlighted = false,
                        onClick = { actions.jumpTo(idx) },
                        trailing = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        color = Tokens.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun QueueRow(
    track: Track,
    highlighted: Boolean,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(Tokens.CardShape)
            .background(if (highlighted) Tokens.SurfaceHigh else Tokens.Bg)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverImage(track, 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = Tokens.TextPrimary, fontSize = 15.sp,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
            Text(track.artist, color = Tokens.TextMuted, fontSize = 13.sp, maxLines = 1)
        }
        Text(formatTime(track.durationMs), color = Tokens.TextMuted, fontSize = 12.sp)
        trailing()
    }
}
