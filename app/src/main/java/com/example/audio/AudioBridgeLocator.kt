package com.example.audio

import android.content.Context

class AudioBridgeLocator private constructor(context: Context) {
    private val appContext = context.applicationContext
    val preferencesRepository = PreferencesRepository(appContext)
    val discoveryService = MdnsDiscoveryService(appContext)
    val outputMonitor = AudioOutputMonitor(appContext)
    val receiverEngine = ReceiverBridgeEngine()
    val senderService = SenderService(appContext)
    val webSyncServer = LocalWebSyncServer(appContext)

    companion object {
        @Volatile
        private var instance: AudioBridgeLocator? = null

        fun getInstance(context: Context): AudioBridgeLocator =
            instance ?: synchronized(this) {
                instance ?: AudioBridgeLocator(context.applicationContext).also { instance = it }
            }
    }
}
