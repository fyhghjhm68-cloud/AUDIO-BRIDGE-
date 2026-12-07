package com.example.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors active Android audio output hardware in real time via [AudioDeviceCallback]
 * so the UI always displays whether audio routes to a Bluetooth A2DP speaker (e.g. boAt, JBL),
 * wired headphones/USB DAC, or the phone's built-in speaker.
 */
class AudioOutputMonitor(context: Context) {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _activeRoute = MutableStateFlow(resolveCurrentRoute())
    val activeRoute: StateFlow<AudioOutputRoute> = _activeRoute.asStateFlow()

    private val deviceCallback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                refreshRoute()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                refreshRoute()
            }
        }

    init {
        audioManager.registerAudioDeviceCallback(
            deviceCallback,
            Handler(Looper.getMainLooper()),
        )
    }

    fun refreshRoute() {
        _activeRoute.value = resolveCurrentRoute()
    }

    fun release() {
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
    }

    private fun resolveCurrentRoute(): AudioOutputRoute {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

        val bluetoothA2dp =
            outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                        (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
            }
        if (bluetoothA2dp != null) {
            val deviceName =
                bluetoothA2dp.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth Speaker"
            return AudioOutputRoute(
                routeType = RouteType.BLUETOOTH_A2DP,
                deviceName = deviceName,
                label = "Routing to Bluetooth Audio • $deviceName",
            )
        }

        val wiredOrUsb =
            outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE
            }
        if (wiredOrUsb != null) {
            val deviceName =
                wiredOrUsb.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Wired Headphones"
            return AudioOutputRoute(
                routeType = RouteType.WIRED_OR_USB,
                deviceName = deviceName,
                label = "Routing to Wired / USB Audio • $deviceName",
            )
        }

        return AudioOutputRoute(
            routeType = RouteType.PHONE_SPEAKER,
            deviceName = "Built-in Speaker",
            label = "Routing to Phone Speaker",
        )
    }
}
