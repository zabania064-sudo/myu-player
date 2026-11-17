package com.myu.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myu.player.core.Library
import com.myu.player.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Design tokens — OLED monochrome system (Grimm's aesthetic):
 * true-black background, stepped elevated surfaces, white primary,
 * one muted gray for secondary text. Color comes from cover art only.
 */
object Tokens {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF16161B)
    val SurfaceHigh = Color(0xFF1F1F26)
    val SurfaceHighest = Color(0xFF2A2A33)
    val Border = Color(0xFF26262E)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB8B8C0)
    val TextMuted = Color(0xFF7A7A85)
    val Danger = Color(0xFFE06565)

    // -- Spacing scale (v0.4.3 polish): every padding, spacer and gap
    // in the app is one of these steps — 4 / 8 / 12 / 16 / 24. The
    // off-scale literals (6, 10, 14, 18, 20…) that made screens feel
    // uneven are gone.
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    val SpaceMd = 12.dp
    val SpaceLg = 16.dp
    val SpaceXl = 24.dp

    /** Horizontal inset for screen-level content. */
    val ScreenPadding = SpaceLg

    // -- Corner-radius language: chip 8, thumbnail 12, card 16, sheet 24.
    val ChipShape = RoundedCornerShape(8.dp)
    val ThumbShape = RoundedCornerShape(12.dp)
    val CardShape = RoundedCornerShape(16.dp)
    val SheetShape = RoundedCornerShape(24.dp)

    // -- Touch targets: primary controls 48dp, compact inline chips 40dp.
    val TouchTarget = 48.dp
    val ButtonHeight = 48.dp
    val ChipHeight = 40.dp

    // -- Icon sizes: small 18, standard 22, large 28.
    val IconSm = 18.dp
    val IconMd = 22.dp
    val IconLg = 28.dp

    // -- Motion: one language. Cheap alpha/scale only — press feedback
    // 150 ms, content transitions 200 ms, a single easing curve.
    const val AnimFastMs = 150
    const val AnimMedMs = 200
    val Easing = FastOutSlowInEasing
}

object CoverCache {
    // Covers are HD now (up to 2000px). A full-size decode is ~16 MB
    // of bitmap; the old cache decoded full-size and kept EVERY cover
    // forever — scrolling the library could pile up hundreds of MB
    // and get the process OOM-killed (a prime suspect for the app
    // "randomly closing" in the background). Now: decode sampled to
    // <=1024px (still sharp for the Now Playing cover/backdrop) and
    // keep at most MAX_ENTRIES bitmaps in an access-ordered LRU.
    private const val MAX_PX = 1024
    private const val MAX_ENTRIES = 24

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Bitmap>
        ): Boolean = size > MAX_ENTRIES
    }
    private val missing = ConcurrentHashMap<String, Boolean>()

    // v0.4.2: same pile-up shape as the old video thumbnails — every
    // row fired its own decode onto the unbounded IO pool during a
    // fling, and cancelled rows' decodes ran to completion anyway.
    // A 2-permit gate with a cancellable acquire means at most 2
    // cover reads/decodes run at once and rows that scrolled away
    // while queued are skipped entirely.
    private val decodeGate = Semaphore(2)

    fun get(path: String): Bitmap? = synchronized(lock) { cache[path] }
    fun isMissing(path: String): Boolean = missing.containsKey(path)

    suspend fun load(track: Track): Bitmap? {
        get(track.path)?.let { return it }
        if (missing.containsKey(track.path)) return null
        return decodeGate.withPermit {
            get(track.path)?.let { return@withPermit it }
            if (missing.containsKey(track.path)) return@withPermit null
            if (!currentCoroutineContext().isActive) return@withPermit null
            val bmp = withContext(Dispatchers.IO) {
                val bytes = Library.embeddedCover(track) ?: return@withContext null
                Library.decodeCoverSampled(bytes, MAX_PX)
            }
            if (bmp != null) {
                synchronized(lock) { cache[track.path] = bmp }
            } else {
                missing[track.path] = true
            }
            bmp
        }
    }

    fun invalidate(path: String) {
        synchronized(lock) { cache.remove(path) }
        missing.remove(path)
    }
}

/**
 * A clickable with gentle press feedback: the control scales down a
 * touch while pressed and eases back on release. No ripple — the
 * scale IS the feedback, which suits the filled-circle controls.
 * Uses the shared motion language (Tokens.AnimFastMs + Tokens.Easing)
 * so every press in the app feels the same.
 */
@Composable
fun Modifier.clickableScale(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(Tokens.AnimFastMs, easing = Tokens.Easing),
        label = "pressScale"
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
}

@Composable
fun CoverImage(
    track: Track,
    size: Dp,
    modifier: Modifier = Modifier,
    rounded: Boolean = true,
    crossfade: Boolean = false
) {
    val shape = if (rounded) Tokens.ThumbShape else RoundedCornerShape(0.dp)
    if (crossfade) {
        // Keep the previous cover on screen until the new track's cover
        // has loaded, then fade between them — no pop on track change.
        var displayed by remember { mutableStateOf(CoverCache.get(track.path)) }
        LaunchedEffect(track.path) {
            displayed = CoverCache.load(track)
        }
        Box(modifier.size(size)) {
            Crossfade(
                targetState = displayed,
                animationSpec = tween(Tokens.AnimMedMs, easing = Tokens.Easing),
                label = "coverCrossfade"
            ) { bmp ->
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(size)
                            .clip(shape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(size)
                            .clip(shape)
                            .background(Tokens.SurfaceHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Tokens.TextMuted)
                    }
                }
            }
        }
        return
    }
    var bmp by remember(track.path) { mutableStateOf(CoverCache.get(track.path)) }
    LaunchedEffect(track.path) {
        if (bmp == null) bmp = CoverCache.load(track)
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(shape)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(Tokens.SurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Tokens.TextMuted)
        }
    }
}

/**
 * The one icon-button style for headers (fix list items 8 + 10): a filled
 * circle, 48dp tap target, white glyph. Callers inset it from the screen
 * edge — no more tiny edge-hugging text buttons.
 */
@Composable
fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .size(Tokens.TouchTarget)
            .clip(CircleShape)
            .background(Tokens.SurfaceHighest)
            .clickableScale { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription = contentDescription,
            tint = Tokens.TextPrimary, modifier = Modifier.size(Tokens.IconMd)
        )
    }
}

/** Item 8: the same back button on Now Playing, Settings and the Fixer. */
@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    CircleIconButton(
        icon = Icons.Filled.ArrowBack,
        contentDescription = "Back",
        onClick = onClick,
        modifier = modifier
    )
}

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
