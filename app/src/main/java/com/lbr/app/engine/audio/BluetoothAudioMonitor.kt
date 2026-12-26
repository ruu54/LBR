package com.lbr.app.engine.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

data class HeadsetStatus(
    val connected: Boolean,
    val deviceNames: List<String>,
    val isBluetooth: Boolean = false
)

/**
 * Detects any connected Bluetooth audio device (TWS, headphones, car audio, BT speaker, LE Audio)
 * or wired/USB headset for private audio routing.
 */
class BluetoothAudioMonitor(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun currentHeadsetStatus(): HeadsetStatus {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val btTypes = mutableSetOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            btTypes.add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            btTypes.add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            btTypes.add(AudioDeviceInfo.TYPE_BLE_BROADCAST)
        }
        val wiredTypes = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET
        )
        val matched = outputs.filter { info -> info.type in btTypes || info.type in wiredTypes }
        val hasBluetooth = matched.any { it.type in btTypes }
        val names = matched.map { info ->
            info.productName?.toString().orEmpty().ifBlank {
                if (info.type in btTypes) "Bluetooth Audio" else "Headset"
            }
        }.distinct()
        return HeadsetStatus(
            connected = matched.isNotEmpty(),
            deviceNames = names,
            isBluetooth = hasBluetooth
        )
    }
}
