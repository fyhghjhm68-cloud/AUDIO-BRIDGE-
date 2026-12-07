package com.example.audio

enum class LatencyMode(
    val displayName: String,
    val shortLabel: String,
    val baseTargetMs: Int,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val frameDurationMs: Int,
    val description: String,
) {
    GAMING_VIDEO_LOW_LATENCY(
        displayName = "Gaming/Video (Low Latency)",
        shortLabel = "Gaming / Video",
        baseTargetMs = 18,
        minBufferMs = 10,
        maxBufferMs = 45,
        frameDurationMs = 5,
        description = "Minimizes lip-sync delay (10–45 ms adaptive window) with 5 ms micro-frames.",
    ),
    MUSIC_STABILITY_FOCUS(
        displayName = "Music (Stability Focus)",
        shortLabel = "Music Focus",
        baseTargetMs = 85,
        minBufferMs = 55,
        maxBufferMs = 180,
        frameDurationMs = 20,
        description = "Smooths Wi-Fi & Bluetooth A2DP jitter spikes (55–180 ms adaptive window).",
    ),
}

enum class RouteType {
    BLUETOOTH_A2DP,
    WIRED_OR_USB,
    PHONE_SPEAKER,
}

data class AudioOutputRoute(
    val routeType: RouteType,
    val deviceName: String,
    val label: String,
)

enum class DeviceRole(val label: String) {
    DESKTOP_HOST("Desktop Host"),
    MOBILE_BRIDGE("Mobile Bridge"),
}

enum class DiscoverySource(val badge: String) {
    MDNS_NSD("mDNS / Bonjour"),
    UDP_BROADCAST("LAN Broadcast"),
}

data class DiscoveredDevice(
    val id: String,
    val name: String,
    val hostAddress: String,
    val port: Int,
    val role: DeviceRole,
    val discoverySource: DiscoverySource,
    val latencyEstimateMs: Int? = null,
    val lastSeenEpochMs: Long = System.currentTimeMillis(),
)

data class JitterBufferStats(
    val mode: LatencyMode = LatencyMode.GAMING_VIDEO_LOW_LATENCY,
    val targetDelayMs: Int = mode.baseTargetMs,
    val currentFillMs: Int = 0,
    val measuredJitterMs: Float = 0f,
    val packetsReceived: Long = 0L,
    val packetsSent: Long = 0L,
    val packetsLost: Long = 0L,
    val underruns: Long = 0L,
    val overflows: Long = 0L,
    val isPriming: Boolean = true,
) {
    val packetLossPercent: Float
        get() {
            val total = packetsReceived + packetsLost
            return if (total == 0L) 0f else (packetsLost.toFloat() / total.toFloat()) * 100f
        }
}

enum class StreamStatus {
    IDLE,
    LISTENING,
    STREAMING,
    ERROR,
}

enum class SenderSourceMode(val label: String, val subtitle: String) {
    MICROPHONE_LINE_IN(
        label = "Mic / Line-In Capture",
        subtitle = "Live low-latency PCM capture from phone mic or audio interface",
    ),
    CALIBRATION_SYNTH(
        label = "Calibration Tone & Pulse",
        subtitle = "Built-in 48kHz stereo test chime to verify bridge & Bluetooth sync",
    ),
}

data class ReceiverBridgeState(
    val status: StreamStatus = StreamStatus.IDLE,
    val listenPort: Int = AudioProtocol.DEFAULT_STREAM_PORT,
    val connectedPeerAddress: String? = null,
    val networkLatencyMs: Int = 0,
    val totalBridgeLatencyMs: Int = 0,
    val bitrateKbps: Int = 0,
    val audioLevel: Float = 0f,
    val waveformSamples: List<Float> = List(32) { 0f },
    val jitterStats: JitterBufferStats = JitterBufferStats(),
    val isForegroundActive: Boolean = false,
    val isLoopbackDemoActive: Boolean = false,
    val errorMessage: String? = null,
)

data class SenderStreamState(
    val status: StreamStatus = StreamStatus.IDLE,
    val targetHost: String = "",
    val targetPort: Int = AudioProtocol.DEFAULT_STREAM_PORT,
    val targetDeviceName: String? = null,
    val sourceMode: SenderSourceMode = SenderSourceMode.CALIBRATION_SYNTH,
    val networkRttMs: Int = 0,
    val sendIntervalMs: Int = LatencyMode.GAMING_VIDEO_LOW_LATENCY.frameDurationMs,
    val bitrateKbps: Int = 0,
    val audioLevel: Float = 0f,
    val waveformSamples: List<Float> = List(32) { 0f },
    val jitterStats: JitterBufferStats = JitterBufferStats(),
    val errorMessage: String? = null,
)
