package com.myu.player.core

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.log10
import kotlin.math.pow

/**
 * Full equalizer state + engine (v0.5.0).
 *
 * The UI works in a fixed 10-band curve (31 Hz .. 16 kHz, -12..+12 dB).
 * The device's audiofx.Equalizer may expose fewer bands (5 is common on
 * OPPO/ColorOS); each hardware band is driven by interpolating the
 * 10-band curve (log-frequency) at the hardware band's centre, so the
 * curve the user drew is the curve they hear, at hardware resolution.
 *
 * Shaping honesty (audiofx limits, labelled the same way in the UI):
 *  - Bass boost  -> audiofx.BassBoost strength.
 *  - Vocal       -> additive presence lift on the 500 Hz..4 kHz curve
 *                   points before interpolation (no separate effect).
 *  - Stereo width-> audiofx.Virtualizer strength.
 *  - Balance     -> MediaPlayer per-channel volume (service applies).
 *  - Mono        -> equal L/R gain only. audiofx/MediaPlayer expose no
 *                   true mono downmix; the UI says so.
 *  - Loudness    -> audiofx.LoudnessEnhancer target gain.
 *  - Limiter     -> anti-clip headroom: positive preamp/band peaks are
 *                   pulled back by channel gain. There is no true
 *                   limiter/compressor in audiofx; the UI says so.
 *  - Preamp      -> positive part via LoudnessEnhancer, negative part
 *                   via channel gain.
 *
 * Persistence: SharedPreferences "eq" (in the app-data backup payload).
 * Per-device memory: the whole state is remembered per output kind
 * (speaker / bluetooth / wired / other) and auto-loaded when the routed
 * device kind changes.
 */
data class EqState(
    val bands: List<Float> = List(10) { 0f },
    val preset: String = "Flat",
    val enabled: Boolean = true,
    val bass: Float = 0f,        // 0..1
    val vocal: Float = 0f,       // 0..1
    val width: Float = 0f,       // 0..1
    val balance: Float = 0f,     // -1 (left) .. +1 (right)
    val mono: Boolean = false,
    val loudnessDb: Float = 0f,  // 0..12
    val limiter: Boolean = false,
    val preampDb: Float = 0f     // -12..+6
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("bands", JSONArray(bands.map { it.toDouble() }))
        o.put("preset", preset)
        o.put("enabled", enabled)
        o.put("bass", bass.toDouble())
        o.put("vocal", vocal.toDouble())
        o.put("width", width.toDouble())
        o.put("balance", balance.toDouble())
        o.put("mono", mono)
        o.put("loudnessDb", loudnessDb.toDouble())
        o.put("limiter", limiter)
        o.put("preampDb", preampDb.toDouble())
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): EqState {
            val arr = o.optJSONArray("bands")
            val bands = (0 until 10).map { i ->
                (arr?.optDouble(i, 0.0) ?: 0.0).toFloat().coerceIn(-12f, 12f)
            }
            return EqState(
                bands = bands,
                preset = o.optString("preset", "Custom"),
                enabled = o.optBoolean("enabled", true),
                bass = o.optDouble("bass", 0.0).toFloat().coerceIn(0f, 1f),
                vocal = o.optDouble("vocal", 0.0).toFloat().coerceIn(0f, 1f),
                width = o.optDouble("width", 0.0).toFloat().coerceIn(0f, 1f),
                balance = o.optDouble("balance", 0.0).toFloat().coerceIn(-1f, 1f),
                mono = o.optBoolean("mono", false),
                loudnessDb = o.optDouble("loudnessDb", 0.0).toFloat().coerceIn(0f, 12f),
                limiter = o.optBoolean("limiter", false),
                preampDb = o.optDouble("preampDb", 0.0).toFloat().coerceIn(-12f, 6f)
            )
        }
    }
}

object EqStore {
    val FREQS = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    val FREQ_LABELS = listOf("31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K")

    /** Built-in presets, dB per band in FREQS order. */
    val PRESETS: Map<String, List<Float>> = linkedMapOf(
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        // Grimm's earpod tuning, 2026-12-25 (accepted OReality config).
        "Grimm" to listOf(2f, 4f, 3f, 0f, 1f, 2f, 3f, 1f, -2f, -1f),
        "Bass" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 1f, 1f),
        "Vocal" to listOf(-2f, -1f, 0f, 1f, 3f, 4f, 4f, 3f, 1f, 0f),
        "Phonk" to listOf(7f, 6f, 3f, 0f, -2f, -1f, 1f, 3f, 4f, 3f),
        "Japanese Pop" to listOf(2f, 2f, 1f, 0f, 1f, 2f, 3f, 4f, 3f, 2f)
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences("eq", Context.MODE_PRIVATE)

    fun load(context: Context): EqState {
        val raw = prefs(context).getString("state", null) ?: return EqState()
        return try { EqState.fromJson(JSONObject(raw)) } catch (e: Exception) { EqState() }
    }

    /** Save as the current state AND under the current device kind. */
    fun save(context: Context, state: EqState) {
        val p = prefs(context)
        val device = p.getString("device_key", "speaker") ?: "speaker"
        val devices = try {
            JSONObject(p.getString("device_states", "{}") ?: "{}")
        } catch (e: Exception) { JSONObject() }
        devices.put(device, state.toJson())
        p.edit()
            .putString("state", state.toJson().toString())
            .putString("device_states", devices.toString())
            .apply()
    }

    fun deviceKey(context: Context): String =
        prefs(context).getString("device_key", "speaker") ?: "speaker"

    /**
     * The routed output kind changed: remember the outgoing state under
     * the old kind, then load the incoming kind's remembered state.
     * Returns the state to use now, or null when the kind did not change.
     * A kind with no memory yet inherits the current state (first visit
     * should not silently reset the user's tuning).
     */
    fun onDeviceKind(context: Context, kind: String): EqState? {
        val p = prefs(context)
        val old = p.getString("device_key", "speaker") ?: "speaker"
        if (old == kind) return null
        val current = load(context)
        val devices = try {
            JSONObject(p.getString("device_states", "{}") ?: "{}")
        } catch (e: Exception) { JSONObject() }
        devices.put(old, current.toJson())
        val next = devices.optJSONObject(kind)?.let {
            try { EqState.fromJson(it) } catch (e: Exception) { null }
        } ?: current
        devices.put(kind, next.toJson())
        p.edit()
            .putString("device_key", kind)
            .putString("device_states", devices.toString())
            .putString("state", next.toJson().toString())
            .apply()
        return next
    }

    fun customPresets(context: Context): Map<String, List<Float>> {
        val raw = prefs(context).getString("custom_presets", null) ?: return emptyMap()
        return try {
            val o = JSONObject(raw)
            val out = linkedMapOf<String, List<Float>>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = o.optJSONArray(k) ?: continue
                out[k] = (0 until 10).map { arr.optDouble(it, 0.0).toFloat() }
            }
            out
        } catch (e: Exception) { emptyMap() }
    }

    fun saveCustomPreset(context: Context, name: String, bands: List<Float>) {
        val all = customPresets(context).toMutableMap()
        all[name] = bands
        val o = JSONObject()
        for ((k, v) in all) o.put(k, JSONArray(v.map { it.toDouble() }))
        prefs(context).edit().putString("custom_presets", o.toString()).apply()
    }

    fun deleteCustomPreset(context: Context, name: String) {
        val all = customPresets(context).toMutableMap()
        all.remove(name)
        val o = JSONObject()
        for ((k, v) in all) o.put(k, JSONArray(v.map { it.toDouble() }))
        prefs(context).edit().putString("custom_presets", o.toString()).apply()
    }

    /** Curve actually applied: bands + vocal presence lift. */
    fun effectiveBands(state: EqState): List<Float> {
        val vocalLift = listOf(0f, 0f, 0f, 0.5f, 1f, 1.5f, 1.5f, 1f, 0.5f, 0f)
        return state.bands.mapIndexed { i, db ->
            (db + vocalLift[i] * state.vocal * 4f).coerceIn(-12f, 12f)
        }
    }

    /** Interpolate the 10-band curve at an arbitrary frequency (dB). */
    fun gainAtDb(bands: List<Float>, freqHz: Float): Float {
        if (freqHz <= FREQS.first()) return bands.first()
        if (freqHz >= FREQS.last()) return bands.last()
        for (i in 0 until FREQS.size - 1) {
            val f0 = FREQS[i].toFloat()
            val f1 = FREQS[i + 1].toFloat()
            if (freqHz in f0..f1) {
                val t = (log10(freqHz) - log10(f0)) / (log10(f1) - log10(f0))
                return bands[i] + (bands[i + 1] - bands[i]) * t
            }
        }
        return 0f
    }

    /**
     * Per-channel MediaPlayer volume for balance / mono / negative
     * preamp / limiter headroom. 1f = untouched.
     */
    fun channelVolumes(state: EqState): Pair<Float, Float> {
        if (!state.enabled) return 1f to 1f
        var gain = 1f
        if (state.preampDb < 0f) gain *= 10f.pow(state.preampDb / 20f)
        if (state.limiter) {
            val peak = (effectiveBands(state).maxOrNull() ?: 0f) +
                maxOf(0f, state.preampDb)
            if (peak > 0f) gain *= 10f.pow(-peak / 20f)
        }
        if (state.mono) return gain to gain
        val left = gain * (1f - maxOf(0f, state.balance))
        val right = gain * (1f - maxOf(0f, -state.balance))
        return left.coerceIn(0f, 1f) to right.coerceIn(0f, 1f)
    }
}

/**
 * Owns the audiofx effect chain for the current audio session.
 * apply() is idempotent and safe to call on every slider move; effects
 * are recreated only when the session id changes.
 */
object EqEngine {
    private var sessionId = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null

    /** Hardware band count of the live Equalizer, 0 when unavailable. */
    var hardwareBands: Int = 0
        private set

    @Synchronized
    fun apply(session: Int, state: EqState) {
        if (session == 0) return
        if (session != sessionId) {
            releaseLocked()
            sessionId = session
            equalizer = try { Equalizer(0, session) } catch (e: Exception) { null }
            bassBoost = try { BassBoost(0, session) } catch (e: Exception) { null }
            virtualizer = try { Virtualizer(0, session) } catch (e: Exception) { null }
            loudness = try { LoudnessEnhancer(session) } catch (e: Exception) { null }
            hardwareBands = try { equalizer?.numberOfBands?.toInt() ?: 0 } catch (e: Exception) { 0 }
        }
        val on = state.enabled
        try {
            equalizer?.let { eq ->
                val range = eq.bandLevelRange
                val bands = EqStore.effectiveBands(state)
                for (b in 0 until eq.numberOfBands) {
                    val freqHz = eq.getCenterFreq(b.toShort()) / 1000f
                    val mb = (EqStore.gainAtDb(bands, freqHz) * 100f).toInt()
                        .coerceIn(range[0].toInt(), range[1].toInt())
                    eq.setBandLevel(b.toShort(), mb.toShort())
                }
                eq.enabled = on
            }
        } catch (e: Exception) { }
        try {
            bassBoost?.let {
                if (it.strengthSupported) {
                    it.setStrength((state.bass * 1000f).toInt().toShort())
                }
                it.enabled = on && state.bass > 0f
            }
        } catch (e: Exception) { }
        try {
            virtualizer?.let {
                if (it.strengthSupported) {
                    it.setStrength((state.width * 1000f).toInt().toShort())
                }
                it.enabled = on && state.width > 0f
            }
        } catch (e: Exception) { }
        try {
            loudness?.let {
                val gainDb = state.loudnessDb + maxOf(0f, state.preampDb)
                it.setTargetGain((gainDb * 100f).toInt())
                it.enabled = on && gainDb > 0f
            }
        } catch (e: Exception) { }
    }

    @Synchronized
    fun release() {
        releaseLocked()
        sessionId = 0
        hardwareBands = 0
    }

    private fun releaseLocked() {
        try { equalizer?.release() } catch (e: Exception) { }
        try { bassBoost?.release() } catch (e: Exception) { }
        try { virtualizer?.release() } catch (e: Exception) { }
        try { loudness?.release() } catch (e: Exception) { }
        equalizer = null; bassBoost = null; virtualizer = null; loudness = null
    }
}
