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
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.myu.player.core.HistoryEntry
import com.myu.player.core.VideoPrefs
import com.myu.player.core.VideoStore
import com.myu.player.ui.Tokens
import com.myu.player.ui.clickableScale
import com.myu.player.ui.formatTime
import java.io.File
import kotlinx.coroutines.delay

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

@OptIn(UnstableApi::class)
private class VideoRenderersFactory(
    context: Context,
    hwPreferred: Boolean,
    private val channelMode: Int
) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        if (!hwPreferred) setMediaCodecSelector(SoftwareFirstSelector)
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
    }

    private var player: ExoPlayer? = null
    private var inPip by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        val urls = intent.getStringArrayExtra(EXTRA_URLS)?.toList() ?: emptyList()
        val titles = intent.getStringArrayExtra(EXTRA_TITLES)?.toList() ?: urls
        val sublines = intent.getStringArrayExtra(EXTRA_SUBLINES)?.toList() ?: emptyList()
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
    var orientationLocked by remember { mutableStateOf(false) }

    val player = remember {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent?.ifBlank { null } ?: "Music/0.4.0 (Myu Player)")
            .setAllowCrossProtocolRedirects(true)
        if (headers.isNotEmpty()) httpFactory.setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val exo = ExoPlayer.Builder(context)
            .setRenderersFactory(
                VideoRenderersFactory(
                    context,
                    VideoPrefs.hwDecoder(context),
                    VideoPrefs.channelMode(context)
                )
            )
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
        exo.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        val subLang = VideoPrefs.subLang(context)
        val audioLang = VideoPrefs.audioLang(context)
        if (subLang.isNotBlank() || audioLang.isNotBlank()) {
            var params = exo.trackSelectionParameters.buildUpon()
            if (subLang.isNotBlank()) params = params.setPreferredTextLanguage(subLang)
            if (audioLang.isNotBlank()) params = params.setPreferredAudioLanguage(audioLang)
            exo.trackSelectionParameters = params.build()
        }
        exo
    }

    fun key(): String = urls[index]
    fun isStreamItem(): Boolean =
        urls[index].startsWith("http://") || urls[index].startsWith("https://")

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

    fun loadItem(i: Int, autoplay: Boolean = true) {
        index = i
        val url = urls[i]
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
        if (subs.isNotEmpty()) builder.setSubtitleConfigurations(subs)
        player.setMediaItem(builder.build())
        player.prepare()
        if (resumeEnabled) {
            val saved = store.resumePos(url)
            if (saved > 0) player.seekTo(saved)
        }
        player.playWhenReady = autoplay
        errorText = null
        store.addHistory(
            HistoryEntry(
                key = url,
                title = titles.getOrNull(i) ?: url,
                subtitle = sublines.getOrNull(i) ?: "",
                ts = System.currentTimeMillis(),
                posMs = if (resumeEnabled) store.resumePos(url) else 0L,
                durMs = 0L,
                isStream = url.startsWith("http")
            )
        )
    }

    LaunchedEffect(Unit) {
        onPlayerReady(player)
        loadItem(startIndex)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && autoplayNext && index < urls.size - 1) {
                    saveProgress()
                    loadItem(index + 1)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                errorText = error.message ?: "Playback error"
            }
        }
        player.addListener(listener)
        onDispose {
            saveProgress()
            player.removeListener(listener)
        }
    }

    // Position polling + periodic resume save.
    LaunchedEffect(player) {
        var lastSaved = -1L
        while (true) {
            isPlaying = player.isPlaying
            if (scrub == null) positionMs = player.currentPosition.coerceAtLeast(0)
            durationMs = if (player.duration > 0) player.duration else 0L
            val pos = player.currentPosition
            if (player.isPlaying && kotlin.math.abs(pos - lastSaved) > 5_000) {
                lastSaved = pos
                saveProgress()
            }
            delay(250)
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

    BackHandler { onBack() }

    val resizeMode = when (aspectMode) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                    subtitleView?.let { sv ->
                        val pct = VideoPrefs.subSizePct(ctx)
                        sv.setFractionalTextSize(0.0533f * (pct / 100f))
                        val fg = VideoPrefs.subColor(ctx)
                        val bg = if (VideoPrefs.subBg(ctx)) 0xA6000000.toInt() else 0
                        val typeface = when (VideoPrefs.subFont(ctx)) {
                            1 -> Typeface.SANS_SERIF
                            2 -> Typeface.SERIF
                            3 -> Typeface.MONOSPACE
                            else -> null
                        }
                        sv.setStyle(
                            CaptionStyleCompat(
                                fg, bg, 0,
                                if (VideoPrefs.subBg(ctx)) CaptionStyleCompat.EDGE_TYPE_NONE
                                else CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                android.graphics.Color.BLACK, typeface
                            )
                        )
                    }
                }
            },
            update = { view ->
                view.player = player
                view.resizeMode = resizeMode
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
                                            (player.currentPosition - dtSeconds * 1000L).coerceAtLeast(0)
                                        )
                                        seekFlash = "−${dtSeconds}s"
                                        seekFlashSide = -1
                                    }
                                    offset.x > third * 2 -> {
                                        player.seekTo(player.currentPosition + dtSeconds * 1000L)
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
                                if (verticalMode == 0 && VideoPrefs.swipeSeek(context) &&
                                    durationMs > 0 && kotlin.math.abs(accumX) > 24f
                                ) {
                                    val deltaMs = (accumX / size.width * durationMs * 0.5f).toLong()
                                    player.seekTo((startPos + deltaMs).coerceIn(0, durationMs))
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
                                    val deltaMs = (accumX / size.width * durationMs * 0.5f).toLong()
                                    val target = (startPos + deltaMs).coerceIn(0, durationMs)
                                    dragPreview = formatTime(target) + " / " + formatTime(durationMs)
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
                modifier = Modifier.padding(horizontal = 40.dp)
            )
        }
        if (dragPreview != null) {
            Box(Modifier.align(Alignment.Center)) {
                Text(
                    dragPreview!!, color = Color.White, fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        if (errorText != null && !inPip) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(errorText!!, color = Tokens.Danger, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Tokens.TextPrimary)
                        .clickable {
                            errorText = null
                            loadItem(index)
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text("Retry", color = Tokens.Bg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
                            .padding(20.dp)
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
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayerIconButton(Icons.Filled.ArrowBack, "Back") { onBack() }
                            Spacer(Modifier.width(6.dp))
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
                                horizontalArrangement = Arrangement.spacedBy(28.dp)
                            ) {
                                PlayerIconButton(
                                    Icons.Filled.SkipPrevious, "Previous",
                                    size = 56.dp, iconSize = 32.dp, enabled = index > 0
                                ) {
                                    saveProgress()
                                    loadItem(index - 1)
                                }
                                Box(
                                    Modifier
                                        .size(68.dp)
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
                                        tint = Color.Black, modifier = Modifier.size(38.dp)
                                    )
                                }
                                PlayerIconButton(
                                    Icons.Filled.SkipNext, "Next",
                                    size = 56.dp, iconSize = 32.dp, enabled = index < urls.size - 1
                                ) {
                                    saveProgress()
                                    loadItem(index + 1)
                                }
                            }
                        }

                        // Bottom controls + seekbar.
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    formatTime((scrub?.times(durationMs.toFloat())?.toLong()) ?: positionMs),
                                    color = Color.White, fontSize = 13.sp
                                )
                                Spacer(Modifier.width(10.dp))
                                Slider(
                                    value = scrub
                                        ?: if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
                                    onValueChange = { scrub = it },
                                    onValueChangeFinished = {
                                        scrub?.let { player.seekTo((it * durationMs).toLong()) }
                                        scrub = null
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.White,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(10.dp))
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
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlayerIconButton(Icons.Filled.Lock, "Lock") { locked = true }
                                PlayerIconButton(Icons.Filled.Fullscreen, "Orientation") {
                                    val act = context as? android.app.Activity
                                    if (act != null) {
                                        orientationLocked = !orientationLocked
                                        act.requestedOrientation = if (orientationLocked) {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                                        }
                                    }
                                }
                                // Speed pill.
                                Box(
                                    Modifier
                                        .height(48.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            val steps = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                            val next = steps[(steps.indexOf(speed) + 1) % steps.size]
                                            speed = next
                                            player.setPlaybackSpeed(next)
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "%.2fx".format(speed), color = Color.White,
                                        fontSize = 14.sp, fontWeight = FontWeight.Medium
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                // Custom skip pill (+XXs).
                                Box(
                                    Modifier
                                        .height(44.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .clickableScale {
                                            player.seekTo(player.currentPosition + skipSeconds * 1000L)
                                        }
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "+${skipSeconds}s", color = Color.Black,
                                        fontSize = 14.sp, fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                PlayerIconButton(Icons.Filled.PictureInPictureAlt, "Picture in picture") {
                                    onEnterPip()
                                }
                                // Aspect / screen adjustment cycles Fit → Fill → Zoom.
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickableScale { aspectMode = (aspectMode + 1) % 3 }
                                        .padding(4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        when (aspectMode) { 1 -> "Fill"; 2 -> "Zoom"; else -> "Fit" },
                                        color = Color.White, fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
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
            onDismiss = { showSubs = false }
        )
    }
    if (showAudio) {
        TrackSheet(
            title = "Audio",
            player = player,
            trackType = C.TRACK_TYPE_AUDIO,
            allowOff = false,
            onDismiss = { showAudio = false }
        )
    }
    if (showMenu) {
        Dialog(onDismissRequest = { showMenu = false }) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Tokens.Surface)
                    .padding(18.dp)
            ) {
                Text("Player", color = Tokens.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                val items = listOf(
                    "Aspect: " + when (aspectMode) { 1 -> "Fill"; 2 -> "Zoom"; else -> "Fit" } to {
                        aspectMode = (aspectMode + 1) % 3
                    },
                    "Resume bookmark: " + formatTime(store.resumePos(key())) to { },
                    "Restart from beginning" to {
                        player.seekTo(0)
                        showMenu = false
                    }
                )
                for ((label, act) in items) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { act() }
                            .padding(vertical = 12.dp, horizontal = 6.dp)
                    ) {
                        Text(label, color = Tokens.TextPrimary, fontSize = 15.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Close", color = Tokens.TextSecondary, fontSize = 14.sp,
                    modifier = Modifier.clickable { showMenu = false }.padding(6.dp)
                )
            }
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

@OptIn(UnstableApi::class)
@Composable
private fun TrackSheet(
    title: String,
    player: ExoPlayer,
    trackType: Int,
    allowOff: Boolean,
    onDismiss: () -> Unit
) {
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
                .clip(RoundedCornerShape(16.dp))
                .background(Tokens.Surface)
                .padding(18.dp)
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
                    modifier = Modifier.padding(vertical = 10.dp)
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
            Spacer(Modifier.height(6.dp))
            Text(
                "Close", color = Tokens.TextSecondary, fontSize = 14.sp,
                modifier = Modifier.clickable { onDismiss() }.padding(6.dp)
            )
        }
    }
}

@Composable
private fun TrackRowItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 12.dp, horizontal = 6.dp),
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
