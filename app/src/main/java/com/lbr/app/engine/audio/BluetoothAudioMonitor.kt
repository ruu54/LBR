package com.lbr.app.engine.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

data class HeadsetStatus(
    val connected: Boolean,
    val deviceNames: List<String>
)

/**
 * Detects connected Bluetooth TWS / LE Audio / wired headsets for safe private routing.
 */
class BluetoothAudioMonitor(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun currentHeadsetStatus(): HeadsetStatus {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val headsets = outputs.filter { info ->
            when (info.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET -> true
                else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
        val names = headsets.map { it.productName?.toString().orEmpty().ifBlank { "Headset" } }.distinct()
        return HeadsetStatus(connected = headsets.isNotEmpty(), deviceNames = names)
    }
}
