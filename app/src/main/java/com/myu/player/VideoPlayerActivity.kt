package com.myu.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.myu.player.core.HistoryEntry
import com.myu.player.core.VideoPlayQueue
import com.myu.player.core.VideoPrefs
import com.myu.player.core.VideoStore
import com.myu.player.ui.Tokens
import com.myu.player.ui.clickableScale
import com.myu.player.ui.formatTime
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Software-first codec selector for the "hardware decoding off" setting. */
@OptIn(UnstableApi::class)
private object SoftwareFirstSelector : MediaCodecSelector {
    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): MutableList<MediaCodecInfo> {
        val infos = try {
            MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        } catch (e: Exception) {
            return mutableListOf()
        }
        return infos.sortedWith(compareBy { if (it.softwareOnly) 0 else 1 }).toMutableList()
    }
}

/**
 * Hardware-first codec selector for the default "fast decoder"
 * setting: explicitly sorts hardware-accelerated decoders ahead of
 * software ones instead of trusting platform order. On the
 * Snapdragon 6 Gen 1 there is NO AV1 hardware decoder, so AV1 still
 * falls back to software (decoder fallback stays enabled) — that is
 * labelled in the player, not hidden. This only guarantees that
 * when a hardware decoder exists for a codec, it is tried first.
 */
@OptIn(UnstableApi::class)
private object HardwareFirstSelector : MediaCodecSelector {
    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): MutableList<MediaCodecInfo> {
        val infos = try {
            MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        } catch (e: Exception) {
            return mutableListOf()
        }
        return infos.sortedWith(
            compareBy<MediaCodecInfo> { if (it.hardwareAccelerated) 0 else 1 }
                .thenBy { if (it.softwareOnly) 1 else 0 }
        ).toMutableList()
    }
}

/** Shared subtitle sync offset (ms). Positive = subtitles later. */
private class SubtitleOffset {
    @Volatile var offsetMs: Long = 0L
}

/**
 * Subtitle sync offset by shifting the position the text renderer
 * renders at: render(position - offset) shows cues later for a
 * positive offset and earlier for a negative one (the renderer
 * reads cue samples ahead, so earlier-than-tagged display works for
 * embedded and sidecar subtitles alike). Media3 has no native
 * subtitle-offset API; this wraps only the text renderer and
 * delegates everything else untouched.
 */
@OptIn(UnstableApi::class)
private class OffsetTextRenderer(
    private val delegate: TextRenderer,
    private val offset: SubtitleOffset
) : Renderer by delegate {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        delegate.render(
            (positionUs - offset.offsetMs * 1000L).coerceAtLeast(0L),
            elapsedRealtimeUs
        )
    }

    override fun resetPosition(positionUs: Long, joining: Boolean) {
        delegate.resetPosition(
            (positionUs - offset.offsetMs * 1000L).coerceAtLeast(0L),
            joining
        )
    }
}

@OptIn(UnstableApi::class)
private class VideoRenderersFactory(
    context: Context,
    hwPreferred: Boolean,
    private val channelMode: Int,
    private val subtitleOffset: SubtitleOffset
) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        setMediaCodecSelector(
            if (hwPreferred) HardwareFirstSelector else SoftwareFirstSelector
        )
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>
    ) {
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        for (i in out.indices) {
            val r = out[i]
            if (r is TextRenderer) out[i] = OffsetTextRenderer(r, subtitleOffset)
        }
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val builder = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        if (channelMode != 0) {
            val processor = ChannelMixingAudioProcessor()
            try {
                when (channelMode) {
                    1 -> { // Stereo: mono sources duplicated, surround downmixed
                        processor.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(1, 2))
                        processor.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(6, 2))
                    }
                    2 -> { // Mono: everything folded to one channel
                        processor.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(2, 1))
                        processor.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(6, 1))
                        processor.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(1, 1))
                    }
                }
            } catch (e: Exception) {
            }
            builder.setAudioProcessors(arrayOf(processor))
        }
        return builder.build()
    }
}

class VideoPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URLS = "urls"
        const val EXTRA_TITLES = "titles"
        const val EXTRA_SUBLINES = "sublines"
        const val EXTRA_INDEX = "index"
        const val EXTRA_HEADER_NAMES = "header_names"
        const val EXTRA_HEADER_VALUES = "header_values"
        const val EXTRA_SUB_URL = "sub_url"
        const val EXTRA_SUB_LABEL = "sub_label"
        const val EXTRA_USER_AGENT = "user_agent"

        /** Set when the queue travels in [VideoPlayQueue] instead of the
         * extras — the only safe way to hand over a list that can hold
         * thousands of entries (Binder's ~1 MB transaction limit). */
        const val EXTRA_FROM_QUEUE = "from_queue"

        fun intent(
            context: Context,
            urls: List<String>,
            titles: List<String>,
            sublines: List<String> = emptyList(),
            index: Int = 0,
            headers: Map<String, String> = emptyMap(),
            userAgent: String? = null,
            subUrl: String? = null,
            subLabel: String? = null
        ): Intent {
            return Intent(context, VideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_URLS, urls.toTypedArray())
                putExtra(EXTRA_TITLES, titles.toTypedArray())
                putExtra(EXTRA_SUBLINES, sublines.toTypedArray())
                putExtra(EXTRA_INDEX, index)
                putExtra(EXTRA_HEADER_NAMES, headers.keys.toTypedArray())
                putExtra(EXTRA_HEADER_VALUES, headers.values.toTypedArray())
                putExtra(EXTRA_USER_AGENT, userAgent)
                putExtra(EXTRA_SUB_URL, subUrl)
                putExtra(EXTRA_SUB_LABEL, subLabel)
            }
        }

        /**
         * Launch with the queue already placed in [VideoPlayQueue] by
         * the caller. The Intent itself carries only the start index,
         * so a queue of any size fits — no Binder limit to hit.
         */
        fun intentFromQueue(context: Context, index: Int = 0): Intent {
            return Intent(context, VideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_FROM_QUEUE, true)
                putExtra(EXTRA_INDEX, index)
            }
        }
    }

    private var player: ExoPlayer? = null
    private var inPip by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v0.4.4: a persisted orientation lock survives recreation
        // and applies to the next video too. SCREEN_ORIENTATION_LOCKED
        // freezes whatever the current orientation is — portrait stays
        // portrait, landscape stays landscape — it never forces the
        // landscape flip the old SENSOR_LANDSCAPE toggle did.
        requestedOrientation = if (VideoPrefs.orientationLocked(this)) {
            ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        // Queue handoff: prefer the in-memory VideoPlayQueue when this
        // launch says the queue lives there; fall back to the Intent
        // extras (single-item launches, or a queue launch whose process
        // died and took the holder with it). Both empty -> finish()
        // below, gracefully.
        val fromQueue = intent.getBooleanExtra(EXTRA_FROM_QUEUE, false)
        val urls: List<String>
        val titles: List<String>
        val sublines: List<String>
        if (fromQueue && !VideoPlayQueue.isEmpty) {
            urls = VideoPlayQueue.urls
            titles = VideoPlayQueue.titles.ifEmpty { urls }
            sublines = VideoPlayQueue.sublines
        } else {
            urls = intent.getStringArrayExtra(EXTRA_URLS)?.toList() ?: emptyList()
            titles = intent.getStringArrayExtra(EXTRA_TITLES)?.toList() ?: urls
            sublines = intent.getStringArrayExtra(EXTRA_SUBLINES)?.toList() ?: emptyList()
        }
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (urls.size - 1).coerceAtLeast(0))
        val headerNames = intent.getStringArrayExtra(EXTRA_HEADER_NAMES)?.toList() ?: emptyList()
        val headerValues = intent.getStringArrayExtra(EXTRA_HEADER_VALUES)?.toList() ?: emptyList()
        val headers = headerNames.zip(headerValues).toMap()
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT)
        val subUrl = intent.getStringExtra(EXTRA_SUB_URL)
        val subLabel = intent.getStringExtra(EXTRA_SUB_LABEL)

        if (urls.isEmpty()) {
            finish()
            return
        }
        setContent {
            androidx.compose.material3.MaterialTheme(
                colorScheme = androidx.compose.material3.darkColorScheme(
                    primary = Color.White, onPrimary = Color.Black,
                    background = Color.Black, onBackground = Color.White,
                    surface = Color(0xFF16161B), onSurface = Color.White
                )
            ) {
                PlayerScreen(
                    urls = urls, titles = titles, sublines = sublines,
                    startIndex = startIndex, headers = headers,
                    userAgent = userAgent, subUrl = subUrl, subLabel = subLabel,
                    onPlayerReady = { player = it },
                    inPip = inPip,
                    onEnterPip = { enterPip() },
                    onBack = { finish() }
                )
            }
        }
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT < 26) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val p = player ?: return
        val format = p.videoFormat
        val rational = if (format != null && format.width > 0 && format.height > 0) {
            Rational(format.width, format.height)
        } else {
            Rational(16, 9)
        }
        try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(rational)
                .build()
            enterPictureInPictureMode(params)
        } catch (e: Exception) {
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val p = player
        if (p != null && p.isPlaying) enterPip()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}

/** Applies the persisted subtitle styling (VideoPrefs) to a
 * PlayerView's subtitle view. Called at creation and on every
 * recomposition, so style changes made in the in-player subtitle
 * sheet take effect immediately (fix #4). */
@OptIn(UnstableApi::class)
private fun applySubtitleStyle(view: PlayerView, ctx: Context) {
    view.subtitleView?.let { sv ->
        val pct = VideoPrefs.subSizePct(ctx)
        sv.setFractionalTextSize(0.0533f * (pct / 100f))
        val fg = VideoPrefs.subColor(ctx)
        val bgOn = VideoPrefs.subBg(ctx)
        val bg = if (bgOn) 0xA6000000.toInt() else 0
        val typeface = when (VideoPrefs.subFont(ctx)) {
            1 -> Typeface.SANS_SERIF
            2 -> Typeface.SERIF
            3 -> Typeface.MONOSPACE
            else -> null
        }
        sv.setStyle(
            CaptionStyleCompat(
                fg, bg, 0,
                if (bgOn) CaptionStyleCompat.EDGE_TYPE_NONE
                else CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                android.graphics.Color.BLACK, typeface
            )
        )
    }
}

private data class TrackOption(
    val group: Tracks.Group,
    val index: Int,
    val label: String,
    val selected: Boolean
)

@OptIn(UnstableApi::class)
@Composable
private fun PlayerScreen(
    urls: List<String>,
    titles: List<String>,
    sublines: List<String>,
    startIndex: Int,
    headers: Map<String, String>,
    userAgent: String?,
    subUrl: String?,
    subLabel: String?,
    onPlayerReady: (ExoPlayer) -> Unit,
    inPip: Boolean,
    onEnterPip: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { VideoStore(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val skipSeconds = remember { VideoPrefs.skipSeconds(context) }
    val dtSeconds = remember { VideoPrefs.doubleTapSeconds(context) }
    val resumeEnabled = remember { VideoPrefs.resumeEnabled(context) }
    val autoplayNext = remember { VideoPrefs.autoplayNext(context) }

    var index by remember { mutableStateOf(startIndex) }
    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var speed by remember { mutableStateOf(1.0f) }
    var aspectMode by remember { mutableStateOf(VideoPrefs.defaultAspect(context)) }
    var showRemaining by remember { mutableStateOf(false) }
    var showSubs by remember { mutableStateOf(false) }
    var showAudio by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var seekFlash by remember { mutableStateOf<String?>(null) }
    var seekFlashSide by remember { mutableStateOf(0) } // -1 left, +1 right
    var dragPreview by remember { mutableStateOf<String?>(null) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var orientationLocked by remember { mutableStateOf(VideoPrefs.orientationLocked(context)) }
    // Short screens (landscape on a phone, ~360–430dp tall): the centre
    // transport shrinks so top bar + transport + bottom rows fit.
    val shortScreen = LocalConfiguration.current.screenHeightDp < 450
    var bufferedMs by remember { mutableStateOf(0L) }
    // External tracks attached from inside the player (fix #3).
    var extSubName by remember { mutableStateOf<String?>(null) }
    var extAudioName by remember { mutableStateOf<String?>(null) }
    // Bumped when subtitle styling changes inside the player, so the
    // PlayerView re-applies the caption style live (fix #4).
    var subStyleTick by remember { mutableStateOf(0) }
    // Subtitle sync offset for the current video (per-video, persisted
    // in VideoStore; positive = subtitles later). The holder is read
    // by OffsetTextRenderer on the playback thread.
    val subtitleOffset = remember { SubtitleOffset() }
    var subOffsetMs by remember { mutableStateOf(0L) }
    // True when the playing video is AV1 with only a software decoder
    // available (Snapdragon 6 Gen 1 has no AV1 hardware decode) —
    // labelled in the player so 720p lag is explained, not a mystery.
    var av1Software by remember { mutableStateOf(false) }
    // Recoverable-error auto-retry bookkeeping (fix #7).
    var retryCount by remember { mutableStateOf(0) }
    var retryNonce by remember { mutableStateOf(0) }
    var errorPosMs by remember { mutableStateOf(0L) }
    var errorWasPlaying by remember { mutableStateOf(true) }

    val mediaSourceFactory = remember {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent?.ifBlank { null } ?: "Music/0.4.2 (Myu Player)")
            .setAllowCrossProtocolRedirects(true)
        if (headers.isNotEmpty()) httpFactory.setDefaultRequestProperties(headers)
        DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
    }

    val player = remember {
        val exo = ExoPlayer.Builder(context)
            .setRenderersFactory(
                VideoRenderersFactory(
                    context,
                    VideoPrefs.hwDecoder(context),
                    VideoPrefs.channelMode(context),
                    subtitleOffset
                )
            )
            .setMediaSourceFactory(mediaSourceFactory)
            // v0.4.2 buffer tuning: the stock DefaultLoadControl
            // targets a 50s/50s buffer — a heavy memory + IO appetite
            // for high-bitrate local files on a 4GB phone — and its
            // 2.5s/5s playback-start thresholds make IPTV/HLS feel
            // sluggish. 15s floor / 45s ceiling is plenty for local
            // files and streams here; start fast, recover fast.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 45_000, 1_500, 3_000)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
            .build()
        // Land seeks on the nearest sync frame instead of forcing the
        // extractor to resolve an exact position — precise seeks into
        // downloaded files with sparse/missing seek indexes (WebM/MKV
        // without cues, partial MP4 indexes) were a source-error path.
        exo.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        exo.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        val subLang = VideoPrefs.subLang(context)
        val audioLang = VideoPrefs.audioLang(context)
        var params = exo.trackSelectionParameters.buildUpon()
        // Prefer hardware-decodable codecs when a stream offers a
        // choice (adaptive HLS/DASH): H.264, then H.265, then VP9 —
        // AV1 last, since it software-decodes on this phone and lags
        // at 720p. A single-track local file is unaffected.
        params = params.setPreferredVideoMimeTypes(
            MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_VP9
        )
        if (subLang.isNotBlank()) params = params.setPreferredTextLanguage(subLang)
        if (audioLang.isNotBlank()) params = params.setPreferredAudioLanguage(audioLang)
        exo.trackSelectionParameters = params.build()
        exo
    }

    fun key(): String = urls[index]

    /**
     * Cycle the screen adjustment Fit → Fill → Zoom. The in-player
     * button and the overflow-menu entry write the SAME
     * "default_aspect" pref the video settings ChipRow edits — before
     * v0.4.3 they kept separate state and could disagree with the
     * setting. One source of truth; resizeMode applies it to the
     * playing video immediately.
     */
    fun cycleAspect() {
        val next = (aspectMode + 1) % 3
        aspectMode = next
        VideoPrefs.putInt(context, "default_aspect", next)
    }
    fun isStreamItem(): Boolean =
        urls[index].startsWith("http://") || urls[index].startsWith("https://")

    /**
     * Every seek in the player goes through here (fix #7): the target
     * is clamped into [0, duration − 500ms] whenever the duration is
     * known. v0.4.0 let the seekbar seek to exactly `duration` and let
     * double-tap seek past the end unclamped; on files whose extractor
     * can't resolve the end position that surfaced as a fatal
     * "Source error".
     */
    fun clampedSeek(targetMs: Long): Long {
        val dur = player.duration
        return if (dur > 0) {
            targetMs.coerceIn(0, (dur - 500).coerceAtLeast(0))
        } else {
            targetMs.coerceAtLeast(0)
        }
    }

    fun displayNameOf(uriString: String): String {
        val uri = Uri.parse(uriString)
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            } catch (e: Exception) {
            }
            return "External file"
        }
        return File(uri.path ?: uriString).name
    }

    fun subMimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.APPLICATION_SUBRIP
    }

    fun saveProgress() {
        try {
        val p = player
        val pos = p.currentPosition.coerceAtLeast(0)
        val dur = if (p.duration > 0) p.duration else 0L
        store.setResume(key(), pos, dur)
        store.addHistory(
            HistoryEntry(
                key = key(),
                title = titles.getOrNull(index) ?: key(),
                subtitle = sublines.getOrNull(index) ?: "",
                ts = System.currentTimeMillis(),
                posMs = pos, durMs = dur,
                isStream = isStreamItem()
            )
        )
        } catch (e: Exception) {
        }
    }

    /**
     * The polling loop's variant of saveProgress (v0.4.2): the values
     * are captured on the main thread (player calls belong there) but
     * the store writes — JSON serialize + file write — run on IO, so
     * the periodic save never hitches playback UI. Pause/exit saves
     * keep using the synchronous saveProgress() above, where the write
     * must land before the screen goes away.
     */
    fun saveProgressAsync() {
        try {
            val p = player
            val pos = p.currentPosition.coerceAtLeast(0)
            val dur = if (p.duration > 0) p.duration else 0L
            val k = key()
            val entry = HistoryEntry(
                key = k,
                title = titles.getOrNull(index) ?: k,
                subtitle = sublines.getOrNull(index) ?: "",
                ts = System.currentTimeMillis(),
                posMs = pos, durMs = dur,
                isStream = isStreamItem()
            )
            scope.launch(Dispatchers.IO) {
                store.setResume(k, pos, dur)
                store.addHistory(entry)
            }
        } catch (e: Exception) {
        }
    }

    fun loadItem(
        i: Int,
        autoplay: Boolean = true,
        seekOverride: Long? = null,
        fromRetry: Boolean = false
    ) {
        if (!fromRetry) retryCount = 0
        index = i
        val url = urls[i]
        subOffsetMs = store.subOffsetMs(url)
        subtitleOffset.offsetMs = subOffsetMs
        av1Software = false
        val builder = MediaItem.Builder().setUri(Uri.parse(url))
        val subs = mutableListOf<MediaItem.SubtitleConfiguration>()
        // Sidecar subtitles sitting next to a local file (same name).
        if (!url.startsWith("http")) {
            val f = File(url)
            val base = f.nameWithoutExtension
            val parent = f.parentFile
            if (parent != null) {
                for (ext in listOf("srt", "vtt", "ass", "ssa")) {
                    val side = File(parent, "$base.$ext")
                    if (side.exists()) {
                        val mime = when (ext) {
                            "srt" -> MimeTypes.APPLICATION_SUBRIP
                            "vtt" -> MimeTypes.TEXT_VTT
                            else -> MimeTypes.TEXT_SSA
                        }
                        subs.add(
                            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(side))
                                .setMimeType(mime)
                                .setLanguage("und")
                                .setLabel("$base.$ext")
                                .build()
                        )
                    }
                }
            }
        }
        if (i == startIndex && !subUrl.isNullOrBlank()) {
            subs.add(
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                    .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("und")
                    .setLabel(subLabel?.ifBlank { null } ?: "Subtitle URL")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            )
        }
        // External subtitle the user attached to this video earlier
        // (fix #3) — re-attached automatically on every open.
        val extSubUri = store.extTrack(url, "sub")
        extSubName = extSubUri?.let { displayNameOf(it) }
        if (!extSubUri.isNullOrBlank()) {
            subs.add(
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(extSubUri))
                    .setMimeType(subMimeFor(extSubName ?: ""))
                    .setLanguage("und")
                    .setLabel(extSubName ?: "External subtitle")
                    .build()
            )
        }
        if (subs.isNotEmpty()) builder.setSubtitleConfigurations(subs)
        val item = builder.build()
        // External audio (fix #3): merge a second source carrying the
        // chosen audio file alongside the video source, in sync. It
        // shows up in the Audio sheet as an extra audio track.
        val extAudioUri = store.extTrack(url, "audio")
        extAudioName = extAudioUri?.let { displayNameOf(it) }
        var merged = false
        if (!extAudioUri.isNullOrBlank()) {
            try {
                val videoSource = mediaSourceFactory.createMediaSource(item)
                val audioSource = mediaSourceFactory.createMediaSource(
                    MediaItem.fromUri(Uri.parse(extAudioUri))
                )
                player.setMediaSource(MergingMediaSource(videoSource, audioSource))
                merged = true
            } catch (e: Exception) {
                merged = false
            }
        }
        if (!merged) player.setMediaItem(item)
        player.prepare()
        val startAt = seekOverride ?: if (resumeEnabled) store.resumePos(url) else 0L
        // Direct seek, NOT clampedSeek: at this point player.duration
        // still describes the PREVIOUS item (the new one isn't ready),
        // so clamping could truncate a valid resume point. ExoPlayer
        // resolves the pending seek against the real duration itself.
        if (startAt > 0) player.seekTo(startAt)
        player.playWhenReady = autoplay
        errorText = null
        // History is written the moment an item loads (fix #5) and
        // kept fresh by saveProgress() on pause/exit/completion.
        store.addHistory(
            HistoryEntry(
                key = url,
                title = titles.getOrNull(i) ?: url,
                subtitle = sublines.getOrNull(i) ?: "",
                ts = System.currentTimeMillis(),
                posMs = startAt,
                durMs = 0L,
                isStream = url.startsWith("http")
            )
        )
    }

    /** Rebuild the current item in place (after attaching/removing an
     * external track), keeping the position and play state. */
    fun reloadCurrent() {
        val pos = player.currentPosition.coerceAtLeast(0)
        val wasPlaying = player.playWhenReady
        loadItem(index, autoplay = wasPlaying, seekOverride = pos)
    }

    // "Add subtitle / audio file…" pickers (fix #3). The association
    // is persisted per video, so it re-attaches on the next open.
    val subPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: Exception) {
            }
            store.setExtTrack(key(), "sub", uri.toString())
            showSubs = false
            reloadCurrent()
        }
    }
    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: Exception) {
            }
            store.setExtTrack(key(), "audio", uri.toString())
            showAudio = false
            reloadCurrent()
        }
    }

    LaunchedEffect(Unit) {
        onPlayerReady(player)
        loadItem(startIndex)
    }

    // Auto-recovery for transient source errors (fix #7): rebuild the
    // item and seek back to where playback died, a few times, before
    // giving up and showing the error overlay.
    LaunchedEffect(retryNonce) {
        if (retryNonce > 0) {
            delay(500)
            loadItem(
                index,
                autoplay = errorWasPlaying,
                seekOverride = errorPosMs,
                fromRetry = true
            )
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            // Event-driven play state (v0.4.2): the polling loop below
            // no longer has to spin fast just to keep the play/pause
            // icon honest, so it can idle at 1s whenever the controls
            // are not on screen.
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                val format = player.videoFormat
                val isAv1 = format?.sampleMimeType == MimeTypes.VIDEO_AV1 ||
                    (format?.codecs?.startsWith("av01") == true)
                av1Software = if (!isAv1) {
                    false
                } else {
                    // Label only when AV1 really is software-decoded
                    // here (no hardware AV1 decoder on this device).
                    try {
                        MediaCodecUtil.getDecoderInfos(
                            MimeTypes.VIDEO_AV1, false, false
                        ).none { it.hardwareAccelerated }
                    } catch (e: Exception) {
                        true
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && autoplayNext && index < urls.size - 1) {
                    saveProgress()
                    loadItem(index + 1)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Fix #7: a "Source error" (IO class) is usually
                // TRANSIENT — a seek landing where the extractor
                // stumbles, a stream hiccup — and other players
                // recover silently. Rebuild + seek back a few times;
                // only genuinely unrecoverable errors (or a 4th
                // failure) reach the fatal overlay.
                val code = error.errorCode
                val recoverable = code == PlaybackException.ERROR_CODE_UNSPECIFIED ||
                    code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                    code in 2000..2999
                if (recoverable && retryCount < 3) {
                    retryCount++
                    // After an error the player may report position 0;
                    // the polling loop's last position is the reliable
                    // "where it died" point to resume from.
                    errorPosMs = maxOf(player.currentPosition.coerceAtLeast(0), positionMs)
                    errorWasPlaying = player.playWhenReady
                    retryNonce++
                } else {
                    errorText = error.message ?: "Playback error"
                }
            }
        }
        player.addListener(listener)
        onDispose {
            saveProgress()
            player.removeListener(listener)
        }
    }

    // Position polling + periodic resume save. v0.4.2: the interval
    // adapts — 250ms only while the controls are actually on screen
    // (that's when the seekbar/time labels are composed and reading
    // these states); 1s otherwise and in PiP, which is plenty for the
    // resume-save bookkeeping. isPlaying itself is event-driven now
    // (see the listener), so a slow tick never leaves a stale icon.
    // The states this loop writes are read almost exclusively by the
    // seekbar row, so recomposition stays scoped to that row.
    LaunchedEffect(player) {
        var lastSaved = -1L
        while (true) {
            isPlaying = player.isPlaying
            if (scrub == null) positionMs = player.currentPosition.coerceAtLeast(0)
            durationMs = if (player.duration > 0) player.duration else 0L
            bufferedMs = player.bufferedPosition.coerceAtLeast(0)
            val pos = player.currentPosition
            // Playback is progressing well past the error point: the
            // recovery worked, so re-arm the retry budget.
            if (retryCount > 0 && player.isPlaying && pos > errorPosMs + 2_000) {
                retryCount = 0
            }
            if (player.isPlaying && kotlin.math.abs(pos - lastSaved) > 5_000) {
                lastSaved = pos
                saveProgressAsync()
            }
            delay(if (controlsVisible && !inPip) 250 else 1_000)
        }
    }

    // Controls auto-hide.
    LaunchedEffect(controlsVisible, isPlaying, locked, inPip) {
        if (controlsVisible && isPlaying && !locked) {
            delay(3_500)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFlash) {
        if (seekFlash != null) {
            delay(650)
            seekFlash = null
        }
    }

    // Back precedence in the player: locked -> unlock first;
    // immersive fullscreen (controls hidden) -> exit fullscreen
    // viewing first by bringing the controls back; only then does
    // back leave the player (to the list, never out of the app).
    // Sheets/menus are Dialogs and consume back themselves.
    BackHandler {
        when {
            locked -> locked = false
            !controlsVisible -> controlsVisible = true
            else -> onBack()
        }
    }

    val resizeMode = when (aspectMode) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    // Reading this state here means a subtitle-style change made in
    // the in-player sheet recomposes this screen and the AndroidView
    // update below re-applies the style without leaving the player.
    val styleTickSnapshot = subStyleTick
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                    applySubtitleStyle(this, ctx)
                }
            },
            update = { view ->
                view.player = player
                view.resizeMode = resizeMode
                applySubtitleStyle(view, context)
            },
            modifier = Modifier.fillMaxSize()
        )

        // Gesture layer (disabled while locked except the unlock tap).
        if (!inPip) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(locked) {
                        detectTapGestures(
                            onTap = {
                                if (!locked) controlsVisible = !controlsVisible
                            },
                            onDoubleTap = { offset ->
                                if (locked) return@detectTapGestures
                                val third = size.width / 3f
                                when {
                                    offset.x < third -> {
                                        player.seekTo(
                                            clampedSeek(player.currentPosition - dtSeconds * 1000L)
                                        )
                                        seekFlash = "−${dtSeconds}s"
                                        seekFlashSide = -1
                                    }
                                    offset.x > third * 2 -> {
                                        player.seekTo(
                                            clampedSeek(player.currentPosition + dtSeconds * 1000L)
                                        )
                                        seekFlash = "+${dtSeconds}s"
                                        seekFlashSide = 1
                                    }
                                    else -> {
                                        if (player.isPlaying) player.pause() else player.play()
                                    }
                                }
                                controlsVisible = true
                            }
                        )
                    }
                    .pointerInput(locked) {
                        var startPos = 0L
                        var verticalMode = 0 // 0 none, 1 brightness, 2 volume
                        var startBrightness = 0f
                        var startVolume = 0
                        var accumX = 0f
                        // Scrub mapping (v0.4.3): drag distance maps
                        // continuously to time — a full-width drag is
                        // worth min(duration, 180s), so the same swipe
                        // always means the same seconds on any video:
                        // a short drag is a few seconds, a full swipe
                        // is minutes on a long video and the whole
                        // clip on a short one. The seek itself applies
                        // on release only; during the drag the player
                        // just shows where it will land.
                        fun seekDeltaMs(): Long {
                            if (durationMs <= 0 || size.width <= 0) return 0L
                            val windowMs = minOf(durationMs, 180_000L)
                            return (accumX / size.width * windowMs).toLong()
                        }
                        detectDragGestures(
                            onDragStart = { offset ->
                                startPos = player.currentPosition
                                accumX = 0f
                                verticalMode = 0
                                val act = context as? android.app.Activity
                                startBrightness = act?.window?.attributes?.screenBrightness ?: -1f
                                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                startVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                            },
                            onDragEnd = {
                                if (verticalMode == 0 && VideoPrefs.swipeSeek(context)) {
                                    val deltaMs = seekDeltaMs()
                                    if (kotlin.math.abs(deltaMs) >= 1_000L) {
                                        player.seekTo(clampedSeek(startPos + deltaMs))
                                    }
                                }
                                dragPreview = null
                                verticalMode = 0
                            },
                            onDragCancel = {
                                dragPreview = null
                                verticalMode = 0
                            },
                            onDrag = { change, dragAmount ->
                                if (locked) return@detectDragGestures
                                val horizontal = kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y)
                                if (verticalMode == 0 && kotlin.math.abs(change.position.y - change.previousPosition.y) > 0f &&
                                    kotlin.math.abs(dragAmount.y) > kotlin.math.abs(dragAmount.x) &&
                                    VideoPrefs.swipeBrightVol(context)
                                ) {
                                    verticalMode = if (change.position.x < size.width / 2) 1 else 2
                                }
                                if (verticalMode != 0) {
                                    val frac = -dragAmount.y / size.height
                                    val act = context as? android.app.Activity
                                    if (verticalMode == 1 && act != null) {
                                        val cur = if (startBrightness < 0) 0.5f else startBrightness
                                        val next = (cur + frac * 1.5f).coerceIn(0.01f, 1f)
                                        val attrs = act.window.attributes
                                        attrs.screenBrightness = next
                                        act.window.attributes = attrs
                                        startBrightness = next
                                        dragPreview = "Brightness ${(next * 100).toInt()}%"
                                    } else if (verticalMode == 2) {
                                        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                        val next = (startVolume + (frac * max * 1.5f).toInt()).coerceIn(0, max)
                                        am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                        startVolume = next
                                        dragPreview = "Volume ${(next * 100 / max.coerceAtLeast(1))}%"
                                    }
                                } else if (horizontal && VideoPrefs.swipeSeek(context) && durationMs > 0) {
                                    accumX += dragAmount.x
                                    if (kotlin.math.abs(accumX) > 12f) {
                                        val deltaMs = seekDeltaMs()
                                        val target = (startPos + deltaMs).coerceIn(0, durationMs)
                                        val absDelta = kotlin.math.abs(deltaMs)
                                        val deltaText = if (absDelta < 60_000L) {
                                            "${absDelta / 1000}s"
                                        } else {
                                            formatTime(absDelta)
                                        }
                                        dragPreview = (if (deltaMs >= 0) "+" else "−") + deltaText +
                                            " · " + formatTime(target) + " / " + formatTime(durationMs)
                                    }
                                }
                            }
                        )
                    }
            )
        }

        // Double-tap seek flash + drag preview.
        AnimatedVisibility(
            visible = seekFlash != null,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(
                if (seekFlashSide < 0) Alignment.CenterStart else Alignment.CenterEnd
            )
        ) {
            Text(
                seekFlash ?: "", color = Color.White, fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        if (dragPreview != null) {
            Box(Modifier.align(Alignment.Center)) {
                Text(
                    dragPreview!!, color = Color.White, fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(Tokens.ThumbShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // AV1 software-decode label: honest warning, not a fix claim.
        // Snapdragon 6 Gen 1 has no AV1 hardware decoder, so AV1
        // (even 720p) can lag; H.264/H.265 copies play smoothly.
        if (av1Software && !inPip) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
                    .clip(Tokens.ThumbShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Warning, contentDescription = null,
                    tint = Tokens.Danger, modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "AV1 · software decode — may lag",
                    color = Color.White, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (errorText != null && !inPip) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(errorText!!, color = Tokens.Danger, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .height(Tokens.TouchTarget)
                        .clip(Tokens.ThumbShape)
                        .clickable {
                            errorText = null
                            loadItem(index)
                        }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Refresh, contentDescription = null,
                        tint = Tokens.TextPrimary, modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Retry", color = Tokens.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Controls overlay.
        AnimatedVisibility(
            visible = (controlsVisible || locked) && !inPip,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
            ) {
                if (locked) {
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(16.dp)
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Tokens.SurfaceHighest)
                            .clickableScale { locked = false },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = "Unlock", tint = Color.White)
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        // Top bar: back, title, subtitle/audio buttons, overflow.
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayerIconButton(Icons.Filled.ArrowBack, "Back") { onBack() }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    titles.getOrNull(index) ?: "",
                                    color = Color.White, fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium, maxLines = 1
                                )
                                val sub = sublines.getOrNull(index)
                                if (!sub.isNullOrBlank()) {
                                    Text(sub, color = Tokens.TextSecondary, fontSize = 12.sp, maxLines = 1)
                                }
                            }
                            PlayerIconButton(Icons.Filled.Subtitles, "Subtitles") { showSubs = true }
                            PlayerIconButton(Icons.Filled.Audiotrack, "Audio track") { showAudio = true }
                            PlayerIconButton(Icons.Filled.MoreVert, "More") { showMenu = true }
                        }

                        // Centre transport.
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            Row(
                                Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (shortScreen) 16.dp else 24.dp)
                            ) {
                                PlayerIconButton(
                                    Icons.Filled.SkipPrevious, "Previous",
                                    size = if (shortScreen) 48.dp else 56.dp,
                                    iconSize = if (shortScreen) 28.dp else 32.dp,
                                    enabled = index > 0
                                ) {
                                    saveProgress()
                                    loadItem(index - 1)
                                }
                                Box(
                                    Modifier
                                        .size(if (shortScreen) 56.dp else 68.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .clickableScale {
                                            if (player.isPlaying) player.pause() else player.play()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = "Play or pause",
                                        tint = Color.Black,
                                        modifier = Modifier.size(if (shortScreen) 32.dp else 38.dp)
                                    )
                                }
                                PlayerIconButton(
                                    Icons.Filled.SkipNext, "Next",
                                    size = if (shortScreen) 48.dp else 56.dp,
                                    iconSize = if (shortScreen) 28.dp else 32.dp,
                                    enabled = index < urls.size - 1
                                ) {
                                    saveProgress()
                                    loadItem(index + 1)
                                }
                            }
                        }

                        // Bottom area (fixes #1 + #2), modelled on the
                        // AniTail reference: a clean control row —
                        // left cluster lock / orientation / speed,
                        // right cluster skip / PiP / aspect icon
                        // controls, right-aligned — and BELOW it
                        // the seekbar row with a simple thin track.
                        // Nothing overlaps the seekbar or the centre
                        // transport buttons.
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlayerIconButton(Icons.Filled.Lock, "Lock") { locked = true }
                                // v0.4.4 orientation lock: freezes the
                                // orientation the user is in RIGHT NOW
                                // (portrait or landscape) instead of the
                                // old forced flip to landscape. The choice
                                // persists, so the next video opens the
                                // same way; unlocking returns to the
                                // full-sensor behaviour.
                                PlayerIconButton(
                                    if (orientationLocked) Icons.Filled.ScreenLockRotation else Icons.Filled.ScreenRotation,
                                    "Orientation lock"
                                ) {
                                    val act = context as? android.app.Activity
                                    if (act != null) {
                                        orientationLocked = !orientationLocked
                                        VideoPrefs.setOrientationLocked(context, orientationLocked)
                                        act.requestedOrientation = if (orientationLocked) {
                                            ActivityInfo.SCREEN_ORIENTATION_LOCKED
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                                        }
                                    }
                                }
                                // Speed: icon control, value as a
                                // tiny label under the glyph (no pill).
                                PlayerIconValueButton(
                                    icon = Icons.Filled.Speed,
                                    desc = "Playback speed",
                                    value = "%.2fx".format(speed)
                                ) {
                                    val steps = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                    val next = steps[(steps.indexOf(speed) + 1) % steps.size]
                                    speed = next
                                    player.setPlaybackSpeed(next)
                                }
                                Spacer(Modifier.weight(1f))
                                // Custom skip: icon control in the
                                // same white circle, seconds as a tiny
                                // label under the glyph (no pill).
                                PlayerIconValueButton(
                                    icon = Icons.Filled.FastForward,
                                    desc = "Skip forward $skipSeconds seconds",
                                    value = "+${skipSeconds}s",
                                    filled = true
                                ) {
                                    player.seekTo(
                                        clampedSeek(player.currentPosition + skipSeconds * 1000L)
                                    )
                                }
                                PlayerIconButton(Icons.Filled.PictureInPictureAlt, "Picture in picture") {
                                    onEnterPip()
                                }
                                // Aspect / screen adjustment cycles Fit → Fill → Zoom.
                                PlayerIconValueButton(
                                    icon = Icons.Filled.AspectRatio,
                                    desc = "Screen adjustment",
                                    value = when (aspectMode) {
                                        1 -> "Fill"; 2 -> "Zoom"; else -> "Fit"
                                    }
                                ) { cycleAspect() }
                            }
                            // Seekbar row: elapsed | thin track | total⇄remaining.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    formatTime((scrub?.times(durationMs.toFloat())?.toLong()) ?: positionMs),
                                    color = Color.White, fontSize = 13.sp
                                )
                                Spacer(Modifier.width(12.dp))
                                ThinSeekBar(
                                    fraction = if (durationMs > 0) {
                                        positionMs.toFloat() / durationMs
                                    } else 0f,
                                    bufferedFraction = if (durationMs > 0) {
                                        bufferedMs.toFloat() / durationMs
                                    } else 0f,
                                    onScrub = { scrub = it },
                                    onSeek = { f ->
                                        if (durationMs > 0) {
                                            player.seekTo(clampedSeek((f * durationMs).toLong()))
                                        }
                                        scrub = null
                                    },
                                    onScrubCancel = { scrub = null },
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    if (showRemaining) {
                                        val rem = (durationMs - positionMs).coerceAtLeast(0)
                                        "−" + formatTime(rem)
                                    } else {
                                        formatTime(durationMs)
                                    },
                                    color = Color.White, fontSize = 13.sp,
                                    modifier = Modifier.clickable { showRemaining = !showRemaining }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSubs) {
        TrackSheet(
            title = "Subtitles",
            player = player,
            trackType = C.TRACK_TYPE_TEXT,
            allowOff = true,
            extFileLabel = extSubName,
            addFileLabel = "Add subtitle file…",
            onAddFile = { subPicker.launch(arrayOf("*/*")) },
            onRemoveFile = if (extSubName != null) {
                {
                    store.setExtTrack(key(), "sub", null)
                    showSubs = false
                    reloadCurrent()
                }
            } else null,
            showSubSettings = true,
            onSubStyleChanged = { subStyleTick++ },
            subOffsetMs = subOffsetMs,
            onSubOffsetChange = { next ->
                subOffsetMs = next
                subtitleOffset.offsetMs = next
                store.setSubOffsetMs(key(), next)
            },
            onDismiss = { showSubs = false }
        )
    }
    if (showAudio) {
        TrackSheet(
            title = "Audio",
            player = player,
            trackType = C.TRACK_TYPE_AUDIO,
            allowOff = false,
            extFileLabel = extAudioName,
            addFileLabel = "Add audio file…",
            onAddFile = { audioPicker.launch(arrayOf("*/*")) },
            onRemoveFile = if (extAudioName != null) {
                {
                    store.setExtTrack(key(), "audio", null)
                    showAudio = false
                    reloadCurrent()
                }
            } else null,
            onDismiss = { showAudio = false }
        )
    }
    if (showMenu) {
        Dialog(onDismissRequest = { showMenu = false }) {
            Column(
                Modifier
                    .clip(Tokens.CardShape)
                    .background(Tokens.Surface)
                    .padding(16.dp)
            ) {
                Text("Player", color = Tokens.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                val items = listOf(
                    Triple(
                        Icons.Filled.AspectRatio,
                        "Aspect: " + when (aspectMode) {
                            1 -> "Fill"; 2 -> "Zoom"; else -> "Fit"
                        }
                    ) { cycleAspect() },
                    Triple(
                        Icons.Filled.Bookmark,
                        "Resume bookmark: " + formatTime(store.resumePos(key()))
                    ) { },
                    Triple(Icons.Filled.RestartAlt, "Restart from beginning") {
                        player.seekTo(0)
                        showMenu = false
                    }
                )
                for ((icon, label, act) in items) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Tokens.TouchTarget)
                            .clip(Tokens.ThumbShape)
                            .clickable { act() }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            icon, contentDescription = null,
                            tint = Tokens.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(label, color = Tokens.TextPrimary, fontSize = 15.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.TouchTarget)
                        .clip(Tokens.ThumbShape)
                        .clickable { showMenu = false }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Close, contentDescription = null,
                        tint = Tokens.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("Close", color = Tokens.TextSecondary, fontSize = 14.sp)
                }
            }
        }
    }
}

/**
 * Simple thin seekbar (fix #2), like the AniTail reference: a ~3dp
 * track, small thumb, played portion solid white, buffered portion a
 * subtle lighter line ahead of it. Seeks fire on drag END (with the
 * position label previewing during the drag) — never continuously
 * during the drag (fix #7). A tap is just a zero-distance drag, so it
 * seeks on release too. The touch target is 28dp tall even though
 * the drawn track is thin.
 */
@Composable
private fun ThinSeekBar(
    fraction: Float,
    bufferedFraction: Float,
    onScrub: (Float) -> Unit,
    onSeek: (Float) -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    val shown = if (dragging) dragFraction else fraction
    Box(
        modifier
            .height(28.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        onScrub(dragFraction)
                    },
                    onDrag = { change, _ ->
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        onScrub(dragFraction)
                    },
                    onDragEnd = {
                        dragging = false
                        onSeek(dragFraction)
                    },
                    onDragCancel = {
                        dragging = false
                        onScrubCancel()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val trackH = 3.dp.toPx()
            val cy = size.height / 2
            val played = (size.width * shown.coerceIn(0f, 1f)).coerceIn(0f, size.width)
            // Base track.
            drawLine(
                Color.White.copy(alpha = 0.25f),
                Offset(0f, cy), Offset(size.width, cy), trackH, StrokeCap.Round
            )
            // Buffered portion — subtle lighter line (only meaningful
            // for streams; local files buffer ~instantly).
            val buffered = (size.width * bufferedFraction.coerceIn(0f, 1f))
                .coerceIn(played, size.width)
            if (buffered > played) {
                drawLine(
                    Color.White.copy(alpha = 0.45f),
                    Offset(played, cy), Offset(buffered, cy), trackH, StrokeCap.Round
                )
            }
            // Played portion, solid.
            if (played > 0f) {
                drawLine(
                    Color.White,
                    Offset(0f, cy), Offset(played, cy), trackH, StrokeCap.Round
                )
            }
            // Small thumb.
            drawCircle(
                Color.White,
                radius = if (dragging) 7.dp.toPx() else 5.dp.toPx(),
                center = Offset(played, cy)
            )
        }
    }
}

@Composable
private fun PlayerIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    size: androidx.compose.ui.unit.Dp = 48.dp,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .then(if (enabled) Modifier.clickableScale { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription = desc,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
            modifier = Modifier.size(iconSize)
        )
    }
}

/** Icon control with a tiny value label under the glyph — the
 *  pill-free replacement for the old speed / skip / aspect pills.
 *  48dp target, same colours as the other player controls. */
@Composable
private fun PlayerIconValueButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    value: String,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .size(Tokens.TouchTarget)
            .clip(CircleShape)
            .then(
                if (filled) Modifier.background(Color.White) else Modifier
            )
            .clickableScale { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            icon, contentDescription = desc,
            tint = if (filled) Color.Black else Color.White,
            modifier = Modifier.size(20.dp)
        )
        Text(
            value,
            color = if (filled) Color.Black else Color.White,
            fontSize = 9.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TrackSheet(
    title: String,
    player: ExoPlayer,
    trackType: Int,
    allowOff: Boolean,
    extFileLabel: String? = null,
    addFileLabel: String? = null,
    onAddFile: (() -> Unit)? = null,
    onRemoveFile: (() -> Unit)? = null,
    showSubSettings: Boolean = false,
    onSubStyleChanged: () -> Unit = {},
    subOffsetMs: Long = 0L,
    onSubOffsetChange: (Long) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val options = remember(tick) {
        val out = mutableListOf<TrackOption>()
        for (group in player.currentTracks.groups) {
            if (group.type != trackType) continue
            for (i in 0 until group.length) {
                val f = group.getTrackFormat(i)
                val parts = mutableListOf<String>()
                f.label?.let { parts.add(it) }
                if (f.language != null && f.language != "und") parts.add(f.language!!)
                if (trackType == C.TRACK_TYPE_AUDIO && f.channelCount > 0) {
                    parts.add("${f.channelCount}ch")
                }
                if (parts.isEmpty()) parts.add("Track ${out.size + 1}")
                out.add(TrackOption(group, i, parts.joinToString(" · "), group.isTrackSelected(i)))
            }
        }
        out
    }
    val anySelected = options.any { it.selected }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(Tokens.CardShape)
                .background(Tokens.Surface)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(title, color = Tokens.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (allowOff) {
                TrackRowItem("Off", !anySelected) {
                    var params = player.trackSelectionParameters.buildUpon()
                    params = params.setDisabledTrackTypes(setOf(trackType))
                    player.trackSelectionParameters = params.build()
                    tick++
                }
            }
            if (options.isEmpty()) {
                Text(
                    "No ${title.lowercase()} tracks in this video.",
                    color = Tokens.TextMuted, fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
            for (opt in options) {
                TrackRowItem(opt.label, opt.selected) {
                    var params = player.trackSelectionParameters.buildUpon()
                    params = params.setDisabledTrackTypes(emptySet())
                    params = params.setOverrideForType(
                        TrackSelectionOverride(opt.group.mediaTrackGroup, listOf(opt.index))
                    )
                    player.trackSelectionParameters = params.build()
                    tick++
                }
            }
            // External file attached from inside the player (fix #3).
            if (extFileLabel != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Attached file: $extFileLabel",
                    color = Tokens.TextSecondary, fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
                )
                if (onRemoveFile != null) {
                    SheetActionRow(Icons.Filled.Delete, "Remove attached file") { onRemoveFile() }
                }
            }
            if (onAddFile != null && addFileLabel != null) {
                SheetActionRow(Icons.Filled.Add, addFileLabel) { onAddFile() }
            }
            // Subtitle styling without leaving the player (fix #4) —
            // same persisted prefs as Video Settings.
            if (showSubSettings && options.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "Sync offset", color = Tokens.TextPrimary,
                    fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Text(
                    "Positive = subtitles later, negative = earlier. " +
                        "Remembered for this video.",
                    color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp)
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OffsetStepButton(
                        Icons.Filled.KeyboardDoubleArrowLeft, "0.5s earlier"
                    ) {
                        onSubOffsetChange((subOffsetMs - 500L).coerceAtLeast(-5_000L))
                    }
                    OffsetStepButton(
                        Icons.Filled.ChevronLeft, "0.1s earlier"
                    ) {
                        onSubOffsetChange((subOffsetMs - 100L).coerceAtLeast(-5_000L))
                    }
                    Text(
                        "%+.1fs".format(subOffsetMs / 1000f),
                        color = Tokens.TextPrimary, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    OffsetStepButton(
                        Icons.Filled.ChevronRight, "0.1s later"
                    ) {
                        onSubOffsetChange((subOffsetMs + 100L).coerceAtMost(5_000L))
                    }
                    OffsetStepButton(
                        Icons.Filled.KeyboardDoubleArrowRight, "0.5s later"
                    ) {
                        onSubOffsetChange((subOffsetMs + 500L).coerceAtMost(5_000L))
                    }
                }
                if (subOffsetMs != 0L) {
                    SheetActionRow(Icons.Filled.RestartAlt, "Reset sync offset") {
                        onSubOffsetChange(0L)
                    }
                }
            }
            if (showSubSettings) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "Subtitle settings", color = Tokens.TextPrimary,
                    fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Text(
                    "Text size", color = Tokens.TextSecondary, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp, start = 8.dp, end = 8.dp)
                )
                val sizes = listOf(50, 75, 100, 125, 150, 200)
                SheetChoiceRows(
                    options = sizes.map { "$it%" },
                    selected = sizes.indexOf(VideoPrefs.subSizePct(context)),
                    onPick = { i ->
                        VideoPrefs.putInt(context, "sub_size_pct", sizes[i])
                        tick++
                        onSubStyleChanged()
                    }
                )
                Text(
                    "Text colour", color = Tokens.TextSecondary, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp, start = 8.dp, end = 8.dp)
                )
                val colors = listOf(
                    0xFFFFFFFF.toInt() to "White",
                    0xFFFFFF00.toInt() to "Yellow",
                    0xFF00FFFF.toInt() to "Cyan",
                    0xFF000000.toInt() to "Black"
                )
                SheetChoiceRows(
                    options = colors.map { it.second },
                    selected = colors.indexOfFirst { it.first == VideoPrefs.subColor(context) },
                    onPick = { i ->
                        VideoPrefs.putInt(context, "sub_color", colors[i].first)
                        tick++
                        onSubStyleChanged()
                    }
                )
                Spacer(Modifier.height(8.dp))
                TrackRowItem("Background behind subtitles", VideoPrefs.subBg(context)) {
                    VideoPrefs.putBool(context, "sub_bg", !VideoPrefs.subBg(context))
                    tick++
                    onSubStyleChanged()
                }
                Text(
                    "Font", color = Tokens.TextSecondary, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp, start = 8.dp, end = 8.dp)
                )
                SheetChoiceRows(
                    options = listOf("Default", "Sans", "Serif", "Mono"),
                    selected = VideoPrefs.subFont(context),
                    onPick = { i ->
                        VideoPrefs.putInt(context, "sub_font", i)
                        tick++
                        onSubStyleChanged()
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            SheetActionRow(Icons.Filled.Close, "Close") { onDismiss() }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.TouchTarget)
            .clip(Tokens.ThumbShape)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon, contentDescription = null, tint = Tokens.TextPrimary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(label, color = Tokens.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun OffsetStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(Tokens.TouchTarget)
            .clip(CircleShape)
            .background(Tokens.SurfaceHighest)
            .clickableScale { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription = desc, tint = Tokens.TextPrimary,
            modifier = Modifier.size(24.dp)
        )
    }
}

/** Settings-like choice rows (label + check + hairline) — replaces
 *  the old pill chips in the subtitle sheet. */
@Composable
private fun SheetChoiceRows(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, label ->
            TrackRowItem(label, i == selected) { onPick(i) }
        }
    }
}

@Composable
private fun TrackRowItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.TouchTarget)
            .clip(Tokens.ThumbShape)
            .clickable { onClick() }
            .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, color = if (selected) Tokens.TextPrimary else Tokens.TextSecondary,
            fontSize = 15.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = Tokens.TextPrimary, modifier = Modifier.size(18.dp))
        }
    }
}
