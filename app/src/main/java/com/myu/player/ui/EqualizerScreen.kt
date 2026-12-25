package com.myu.player.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myu.player.core.AudioOutputs
import com.myu.player.core.EqEngine
import com.myu.player.core.EqState
import com.myu.player.core.EqStore
import com.myu.player.core.PlaybackService
import com.myu.player.core.PlayerState

/**
 * Full equalizer screen (v0.5.0), reached from the Settings icon row.
 * Same tokens/slider style as the old compact panel; flat colors only.
 * Every change persists immediately (per output-device kind) and is
 * pushed into the live effect chain + the service's channel gains.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(onBack: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    // Sync device_key from the CURRENT routing on open before loading
    // state — but only when routing is actually known (a routed
    // device id from the service). Unknown routing returns null and
    // leaves device_key untouched; presence is never guessed as
    // routing, or merely connecting earpods would hijack the tuning
    // the user saved for the speaker they picked.
    var state by remember {
        AudioOutputs.currentKind(context, PlayerState.routedDeviceId)?.let {
            EqStore.onDeviceKind(context, it)
        }
        mutableStateOf(EqStore.load(context))
    }
    var custom by remember { mutableStateOf(EqStore.customPresets(context)) }
    var saving by remember { mutableStateOf(false) }
    var saveName by remember { mutableStateOf("") }

    // If the output device kind flips while this screen is open, the
    // service swaps in that device's remembered tuning — mirror it.
    LaunchedEffect(PlayerState.routedDeviceId) {
        AudioOutputs.currentKind(context, PlayerState.routedDeviceId)?.let {
            EqStore.onDeviceKind(context, it)
        }
        state = EqStore.load(context)
    }

    fun update(next: EqState) {
        state = next
        EqStore.save(context, next)
        if (PlayerState.audioSessionId != 0) {
            EqEngine.apply(PlayerState.audioSessionId, next)
        }
        try {
            context.startService(
                Intent(context, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_APPLY_EQ)
            )
        } catch (e: Exception) {
        }
    }

    val deviceKind = EqStore.deviceKey(context)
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
                "Equalizer", color = Tokens.TextPrimary, fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(8.dp))

        // Bypass / enable.
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.GraphicEq, contentDescription = null,
                tint = Tokens.TextPrimary, modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (state.enabled) "Equalizer on" else "Bypassed",
                    color = Tokens.TextPrimary, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "Off = A/B bypass, tuning kept",
                    color = Tokens.TextMuted, fontSize = 12.sp
                )
            }
            Switch(
                checked = state.enabled,
                onCheckedChange = { update(state.copy(enabled = it)) }
            )
        }
        Hairline()

        // Per-device memory status.
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                when (deviceKind) {
                    "bluetooth" -> Icons.Filled.Bluetooth
                    "wired" -> Icons.Filled.Headphones
                    else -> Icons.Filled.Speaker
                },
                contentDescription = null, tint = Tokens.TextSecondary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Tuning for: " + when (deviceKind) {
                        "bluetooth" -> "Bluetooth"
                        "wired" -> "Wired"
                        else -> "Phone speaker"
                    },
                    color = Tokens.TextPrimary, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "Speaker and Bluetooth each remember their own preset, " +
                        "loaded automatically on connect.",
                    color = Tokens.TextMuted, fontSize = 12.sp
                )
            }
        }
        Hairline()
        Spacer(Modifier.height(12.dp))

        // Presets: flat rectangular cells, no pills.
        Text(
            "PRESETS", color = Tokens.TextMuted, fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val all = EqStore.PRESETS + custom
            for ((name, bands) in all) {
                val selected = state.preset == name
                Box(
                    Modifier
                        .height(Tokens.TouchTarget)
                        .clip(Tokens.ChipShape)
                        .background(if (selected) Tokens.TextPrimary else Tokens.Surface)
                        .border(
                            1.dp,
                            if (selected) Tokens.TextPrimary else Tokens.Border,
                            Tokens.ChipShape
                        )
                        .combinedClickable(
                            onClick = {
                                update(state.copy(bands = bands, preset = name))
                            },
                            onLongClick = {
                                if (name in custom) {
                                    EqStore.deleteCustomPreset(context, name)
                                    custom = EqStore.customPresets(context)
                                    Toast.makeText(
                                        context, "Deleted preset $name",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        name,
                        color = if (selected) Tokens.Bg else Tokens.TextSecondary,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, softWrap = false
                    )
                }
            }
        }
        if (custom.isNotEmpty()) {
            Text(
                "Long-press a custom preset to delete it.",
                color = Tokens.TextMuted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        Spacer(Modifier.height(16.dp))

        // Curve.
        EqCurve(EqStore.effectiveBands(state))
        Spacer(Modifier.height(8.dp))
        if (PlayerState.audioSessionId == 0) {
            Text(
                "Play any track first — the equalizer attaches to the player. " +
                    "Changes here are saved either way.",
                color = Tokens.TextMuted, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
        } else if (EqEngine.hardwareBands in 1..9) {
            Text(
                "This device exposes ${EqEngine.hardwareBands} hardware bands; " +
                    "the 10-band curve is interpolated onto them.",
                color = Tokens.TextMuted, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
        }

        // 10 bands.
        state.bands.forEachIndexed { i, db ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    EqStore.FREQ_LABELS[i], color = Tokens.TextMuted, fontSize = 12.sp,
                    modifier = Modifier.width(36.dp), maxLines = 1, softWrap = false
                )
                BipolarSlider(
                    value = db,
                    range = -12f..12f,
                    onValueChange = { v ->
                        val next = state.bands.toMutableList()
                        next[i] = (v * 2).toInt() / 2f
                        update(state.copy(bands = next, preset = "Custom"))
                    },
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "%+.0f".format(db), color = Tokens.TextSecondary, fontSize = 12.sp,
                    modifier = Modifier.width(32.dp), maxLines = 1, softWrap = false
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActionRow(
                icon = Icons.Filled.Save, label = "Save as custom preset",
                modifier = Modifier.weight(1f)
            ) { saving = true }
            ActionRow(
                icon = Icons.Filled.RestartAlt, label = "Reset",
                modifier = Modifier.weight(1f)
            ) {
                update(
                    EqState(enabled = state.enabled)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Hairline()
        Spacer(Modifier.height(12.dp))
        Text(
            "SHAPING", color = Tokens.TextMuted, fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))

        ShapingSlider("Bass boost", state.bass, 0f..1f, "${(state.bass * 100).toInt()}%") {
            update(state.copy(bass = it))
        }
        ShapingSlider(
            "Vocal presence", state.vocal, 0f..1f, "${(state.vocal * 100).toInt()}%"
        ) { update(state.copy(vocal = it)) }
        ShapingSlider(
            "Stereo width (Virtualizer)", state.width, 0f..1f,
            "${(state.width * 100).toInt()}%"
        ) { update(state.copy(width = it)) }
        ShapingSlider(
            "Balance", state.balance, -1f..1f,
            when {
                state.balance < -0.05f -> "L ${(-state.balance * 100).toInt()}"
                state.balance > 0.05f -> "R ${(state.balance * 100).toInt()}"
                else -> "Centre"
            }
        ) { update(state.copy(balance = it)) }
        SwitchRow(
            "Mono",
            "Equal L/R gain only — Android audiofx has no true mono downmix.",
            state.mono
        ) { update(state.copy(mono = it)) }
        ShapingSlider(
            "Loudness (LoudnessEnhancer)", state.loudnessDb, 0f..12f,
            "%+.0f dB".format(state.loudnessDb)
        ) { update(state.copy(loudnessDb = it)) }
        SwitchRow(
            "Limiter / anti-clip",
            "Headroom pull-back on peaks — no true limiter exists in audiofx.",
            state.limiter
        ) { update(state.copy(limiter = it)) }
        ShapingSlider(
            "Preamp", state.preampDb, -12f..6f, "%+.0f dB".format(state.preampDb)
        ) { update(state.copy(preampDb = it)) }

        Spacer(Modifier.height(24.dp))
    }

    if (saving) {
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Save custom preset") },
            text = {
                OutlinedTextField(
                    value = saveName, onValueChange = { saveName = it },
                    placeholder = { Text("Preset name") }, singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = saveName.trim()
                    if (name.isNotEmpty() && name !in EqStore.PRESETS) {
                        EqStore.saveCustomPreset(context, name, state.bands)
                        custom = EqStore.customPresets(context)
                        update(state.copy(preset = name))
                    }
                    saveName = ""
                    saving = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { saving = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Bipolar slider (v0.5.4): fill grows from the CENTER zero tick to
 * the thumb, never from the left edge. The stock Material slider
 * filled from -12, so a -2 dB band looked almost full and the sign
 * was unreadable at a glance. Zero tick is a tall white mark;
 * positive fill white, negative fill muted.
 */
@Composable
private fun BipolarSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val span = range.endInclusive - range.start
    val frac = ((value - range.start) / span).coerceIn(0f, 1f)
    val zeroFrac = ((0f - range.start) / span).coerceIn(0f, 1f)
    Box(
        modifier
            .height(Tokens.TouchTarget)
            .pointerInputBipolar(range, onValueChange)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val x0 = 12.dp.toPx()
            val x1 = size.width - 12.dp.toPx()
            val zeroX = x0 + (x1 - x0) * zeroFrac
            val thumbX = x0 + (x1 - x0) * frac
            // Track.
            drawLine(
                color = Tokens.SurfaceHighest,
                start = Offset(x0, cy), end = Offset(x1, cy),
                strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round
            )
            // Center-zero fill.
            if (thumbX != zeroX) {
                drawLine(
                    color = if (value >= 0f) Tokens.TextPrimary
                    else Tokens.TextMuted,
                    start = Offset(zeroX, cy), end = Offset(thumbX, cy),
                    strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round
                )
            }
            // Zero tick.
            drawLine(
                color = Tokens.TextPrimary,
                start = Offset(zeroX, cy - 9.dp.toPx()),
                end = Offset(zeroX, cy + 9.dp.toPx()),
                strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
            )
            // Thumb.
            drawCircle(
                color = Tokens.TextPrimary, radius = 10.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = Tokens.Bg, radius = 4.dp.toPx(),
                center = Offset(thumbX, cy)
            )
        }
    }
}

@Composable
private fun Modifier.pointerInputBipolar(
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
): Modifier {
    // Checker sev1: pointerInput(range) + while(true) captured the
    // FIRST onValueChange forever, reverting other bands. Always
    // call the latest lambda; never key pointerInput on it (state
    // changes per move would cancel the active drag).
    val latest by rememberUpdatedState(onValueChange)
    return this.then(
        Modifier.pointerInput(range) {
            val span = range.endInclusive - range.start
            fun valueAt(x: Float): Float {
                val x0 = 12.dp.toPx()
                val x1 = size.width - 12.dp.toPx()
                val f = ((x - x0) / (x1 - x0)).coerceIn(0f, 1f)
                return range.start + f * span
            }
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFirstDown()
                    var totalX = 0f
                    var totalY = 0f
                    var claimed = false
                    var aborted = false
                    var up = false
                    while (!up) {
                        val event = awaitPointerEvent()
                        val change = event.changes
                            .firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) {
                            // Tap (never claimed, never aborted):
                            // jump to the tapped position.
                            if (!claimed && !aborted) {
                                latest(valueAt(down.position.x))
                            }
                            up = true
                        } else if (!aborted) {
                            val delta = change.position - change.previousPosition
                            totalX += delta.x
                            totalY += delta.y
                            if (!claimed) {
                                val slop = viewConfiguration.touchSlop
                                when {
                                    // Checker sev2: vertical scroll
                                    // wins; do not consume, do not
                                    // jump the band.
                                    kotlin.math.abs(totalY) > slop &&
                                        kotlin.math.abs(totalY) >=
                                        kotlin.math.abs(totalX) -> aborted = true
                                    kotlin.math.abs(totalX) > slop &&
                                        kotlin.math.abs(totalX) >
                                        kotlin.math.abs(totalY) -> {
                                        claimed = true
                                        change.consume()
                                        latest(valueAt(change.position.x))
                                    }
                                }
                            } else {
                                change.consume()
                                latest(valueAt(change.position.x))
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun eqSliderColors() = SliderDefaults.colors(
    thumbColor = Tokens.TextPrimary,
    activeTrackColor = Tokens.TextPrimary,
    inactiveTrackColor = Tokens.SurfaceHighest
)

@Composable
fun Hairline() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Tokens.Border)
    )
}

@Composable
private fun EqCurve(bands: List<Float>) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(120.dp)
            .clip(Tokens.CardShape)
            .background(Tokens.Surface)
            .padding(12.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val midY = h / 2f
            // zero line
            drawLine(
                color = Tokens.Border,
                start = Offset(0f, midY), end = Offset(w, midY),
                strokeWidth = 1.5f
            )
            val points = bands.mapIndexed { i, db ->
                Offset(
                    x = if (bands.size == 1) w / 2f else w * i / (bands.size - 1),
                    y = midY - (db / 12f) * (h / 2f)
                )
            }
            for (i in 0 until points.size - 1) {
                drawLine(
                    color = Tokens.TextPrimary,
                    start = points[i], end = points[i + 1],
                    strokeWidth = 3f, cap = StrokeCap.Round
                )
            }
            for (point in points) {
                drawCircle(color = Tokens.TextPrimary, radius = 5f, center = point)
            }
        }
    }
}

@Composable
private fun ShapingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onChange: (Float) -> Unit
) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, color = Tokens.TextPrimary, fontSize = 14.sp,
                modifier = Modifier.weight(1f)
            )
            Text(valueLabel, color = Tokens.TextSecondary, fontSize = 12.sp)
        }
        if (range.start < 0f && range.endInclusive > 0f) {
            BipolarSlider(value, range, onChange, Modifier.fillMaxWidth())
        } else {
            Slider(
                value = value, onValueChange = onChange, valueRange = range,
                colors = eqSliderColors(), modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    sub: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Tokens.TextPrimary, fontSize = 14.sp)
            Text(sub, color = Tokens.TextMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .clip(Tokens.ChipShape)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon, contentDescription = null, tint = Tokens.TextPrimary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            label, color = Tokens.TextPrimary, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false
        )
    }
}

/** Selected-row check used by the Settings sub-screens. */
@Composable
fun SelectedCheck(selected: Boolean) {
    if (selected) {
        Icon(
            Icons.Filled.Check, contentDescription = "Selected",
            tint = Tokens.TextPrimary, modifier = Modifier.size(20.dp)
        )
    } else {
        Spacer(Modifier.size(20.dp))
    }
}
