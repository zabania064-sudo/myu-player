package com.myu.player.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Audio output enumeration for the Now Playing output picker.
 *
 * Lists exactly what Grimm asked for: the phone speaker, wired
 * headphones/headset (only while connected), and connected Bluetooth
 * audio devices. The service does the actual routing switch
 * (MediaPlayer.setPreferredDevice); this object is just the catalog
 * both sides read device ids from.
 *
 * Android 12+ withholds Bluetooth device names from apps that don't
 * hold BLUETOOTH_CONNECT. The app declares the permission but never
 * nags for it at runtime — when it isn't granted, Bluetooth entries
 * simply get a generic label (see [bluetoothNamesBlocked]).
 */
object AudioOutputs {

    enum class Kind { SPEAKER, WIRED, BLUETOOTH }

    data class Output(val id: Int, val name: String, val kind: Kind)

    /** True when Android 12+ is hiding real Bluetooth device names. */
    fun bluetoothNamesBlocked(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED

    /** Current output devices, speaker first, then wired, then Bluetooth. */
    fun list(context: Context): List<Output> {
        val am = context.getSystemService(AudioManager::class.java) ?: return emptyList()
        val devices = try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        } catch (e: Exception) {
            return emptyList()
        }
        val btBlocked = bluetoothNamesBlocked(context)
        val out = mutableListOf<Output>()
        for (d in devices) {
            val kind = when (d.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Kind.SPEAKER
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET -> Kind.WIRED
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> Kind.BLUETOOTH
                else -> null
            } ?: continue
            if (out.any { it.id == d.id }) continue
            out += Output(d.id, deviceName(d, kind, btBlocked), kind)
        }
        return out.sortedBy { it.kind.ordinal }
    }

    /**
     * The output kind audio is actually routed to right now, as the
     * EQ per-device key ("speaker" / "wired" / "bluetooth"), or null
     * when it cannot be told. [routedDeviceId] (the service's mirror
     * of MediaPlayer.routedDevice) is the truth when known; before
     * anything has played it is -1, and the best available signal is
     * a connected Bluetooth/wired output. Used to sync the EQ
     * device_key when the EQ screen opens (checker sev2) — the
     * persisted key can be stale if routing changed while nothing
     * was playing and no routing callback fired.
     */
    fun currentKind(context: Context, routedDeviceId: Int): String? {
        val outputs = list(context)
        if (routedDeviceId >= 0) {
            outputs.firstOrNull { it.id == routedDeviceId }?.let {
                return it.kind.name.lowercase()
            }
        }
        return when {
            outputs.any { it.kind == Kind.BLUETOOTH } -> "bluetooth"
            outputs.any { it.kind == Kind.WIRED } -> "wired"
            outputs.any { it.kind == Kind.SPEAKER } -> "speaker"
            else -> null
        }
    }

    private fun deviceName(d: AudioDeviceInfo, kind: Kind, btBlocked: Boolean): String {
        val fallback = when (kind) {
            Kind.SPEAKER -> "Phone speaker"
            Kind.WIRED -> "Wired headphones"
            Kind.BLUETOOTH -> "Bluetooth device"
        }
        if (kind == Kind.SPEAKER) return fallback
        // Without BLUETOOTH_CONNECT the system name is off-limits on
        // Android 12+ — don't even ask for it, just use the generic label.
        if (kind == Kind.BLUETOOTH && btBlocked) return fallback
        val name = try {
            d.productName?.toString()?.trim().orEmpty()
        } catch (e: Exception) {
            ""
        }
        return if (name.isBlank()) fallback else name
    }
}
