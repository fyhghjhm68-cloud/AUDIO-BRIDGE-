package com.example.audio

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.audioBridgeDataStore: DataStore<Preferences> by preferencesDataStore(name = "audiobridge_prefs")

data class AudioBridgePreferences(
    val latencyMode: LatencyMode = LatencyMode.GAMING_VIDEO_LOW_LATENCY,
    val lastTargetIp: String = "",
    val streamPort: Int = AudioProtocol.DEFAULT_STREAM_PORT,
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val LATENCY_MODE = stringPreferencesKey("latency_mode")
        val LAST_TARGET_IP = stringPreferencesKey("last_target_ip")
        val STREAM_PORT = intPreferencesKey("stream_port")
    }

    val preferencesFlow: Flow<AudioBridgePreferences> =
        context.audioBridgeDataStore.data.map { prefs ->
            val modeName = prefs[Keys.LATENCY_MODE]
            val mode =
                LatencyMode.entries.firstOrNull { it.name == modeName }
                    ?: LatencyMode.GAMING_VIDEO_LOW_LATENCY
            val lastIp = prefs[Keys.LAST_TARGET_IP] ?: ""
            val port = prefs[Keys.STREAM_PORT] ?: AudioProtocol.DEFAULT_STREAM_PORT
            AudioBridgePreferences(
                latencyMode = mode,
                lastTargetIp = lastIp,
                streamPort = port,
            )
        }

    suspend fun setLatencyMode(mode: LatencyMode) {
        context.audioBridgeDataStore.edit { prefs ->
            prefs[Keys.LATENCY_MODE] = mode.name
        }
    }

    suspend fun setLastTargetIp(ip: String) {
        context.audioBridgeDataStore.edit { prefs ->
            prefs[Keys.LAST_TARGET_IP] = ip.trim()
        }
    }
}
