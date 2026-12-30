package com.kabukabu.balancebar.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.kabukabu.balancebar.R

enum class PlaybackDeviceKind { SPEAKER, USB, BLUETOOTH, WIRED, HDMI, OTHER }

data class PlaybackDevice(
    val key: String,
    val displayName: String,
    val kind: PlaybackDeviceKind,
    val type: Int
)

/**
 * 現在のメディア再生先デバイスを検知する。
 *
 * - API 34+: AudioManager.getAudioDevicesForAttributes(USAGE_MEDIA) で実際のルーティング先を取得
 * - それ以外 / 取得失敗時: 出力デバイス一覧から優先順位 (BT > USB > 有線 > HDMI > 本体) で推定
 *
 * Bluetooth は productName (+取得できれば address) でデバイスごとに区別する。
 * 追加権限は要求しない (address が取れない端末では名前で区別)。
 */
object PlaybackDeviceDetector {

    fun currentDevice(context: Context): PlaybackDevice? {
        // 起動経路から呼ばれるので、OEM の AudioService 例外で落とさない
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return null
            val routed = routedDevice(am)
            val device = routed ?: fallbackDevice(am) ?: return null
            toPlaybackDevice(context, device)
        } catch (_: Throwable) {
            null
        }
    }

    private fun routedDevice(am: AudioManager): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            @Suppress("NewApi")
            am.getAudioDevicesForAttributes(attrs).firstOrNull { it.isSink }
        } catch (_: Throwable) {
            null
        }
    }

    private fun fallbackDevice(am: AudioManager): AudioDeviceInfo? {
        val outputs = try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }
        } catch (_: Throwable) {
            emptyList()
        }
        if (outputs.isEmpty()) return null
        // 接続中の外部デバイスを本体スピーカーより優先する推定
        val priority = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
        )
        for (type in priority) {
            outputs.firstOrNull { it.type == type }?.let { return it }
        }
        return outputs.first()
    }

    fun kindOf(type: Int): PlaybackDeviceKind = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> PlaybackDeviceKind.SPEAKER
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> PlaybackDeviceKind.USB
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_HEARING_AID -> PlaybackDeviceKind.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_DOCK -> PlaybackDeviceKind.WIRED
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        AudioDeviceInfo.TYPE_HDMI_EARC -> PlaybackDeviceKind.HDMI
        else -> PlaybackDeviceKind.OTHER
    }

    private fun toPlaybackDevice(context: Context, info: AudioDeviceInfo): PlaybackDevice {
        val kind = kindOf(info.type)
        val product = info.productName?.toString()?.trim().orEmpty()
        val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                info.address?.trim().orEmpty()
            } catch (_: Throwable) {
                ""
            }
        } else {
            ""
        }
        val displayName = when {
            kind == PlaybackDeviceKind.SPEAKER -> context.getString(R.string.device_builtin_speaker)
            product.isNotBlank() -> product
            else -> context.getString(kindLabelRes(kind))
        }
        // 本体スピーカーは機種名が入っても同一キーに寄せる。
        // BT/USB は名前+アドレスで個体を区別する。
        val key = when (kind) {
            PlaybackDeviceKind.SPEAKER -> "speaker:builtin"
            else -> "${kind.name.lowercase()}:${info.type}:${product.lowercase()}:${address.lowercase()}"
        }
        return PlaybackDevice(key = key, displayName = displayName, kind = kind, type = info.type)
    }

    fun kindLabelRes(kind: PlaybackDeviceKind): Int = when (kind) {
        PlaybackDeviceKind.SPEAKER -> R.string.device_kind_speaker
        PlaybackDeviceKind.USB -> R.string.device_kind_usb
        PlaybackDeviceKind.BLUETOOTH -> R.string.device_kind_bluetooth
        PlaybackDeviceKind.WIRED -> R.string.device_kind_wired
        PlaybackDeviceKind.HDMI -> R.string.device_kind_hdmi
        PlaybackDeviceKind.OTHER -> R.string.device_kind_other
    }

    /** デバイスの追加/削除を監視する。戻り値を保持し、不要になったら unregister すること。 */
    fun registerCallback(context: Context, onChanged: () -> Unit): AudioDeviceCallback? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = onChanged()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = onChanged()
        }
        return try {
            am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            callback
        } catch (_: Throwable) {
            null
        }
    }
}
