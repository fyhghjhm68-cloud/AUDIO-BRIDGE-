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

enum class PinAuthStatus {
    UNVERIFIED,
    VERIFYING,
    VERIFIED,
    REJECTED_INCORRECT_PIN,
}

data class RoomSecurityState(
    val roomCode: String = "",
    val securityPin: String = "",
    val pinAuthStatus: PinAuthStatus = PinAuthStatus.UNVERIFIED,
    val authErrorMessage: String? = null,
)

data class ReceiverBridgeState(
    val status: StreamStatus = StreamStatus.IDLE,
    val listenPort: Int = AudioProtocol.DEFAULT_STREAM_PORT,
    val connectedPeerAddress: String? = null,
    val networkLatencyMs: Int = 0,
    val totalBridgeLatencyMs: Int = 0,
    val bitrateKbps: Int = 0,
    val audioLevel: Float = 0f,
    val volume: Float = 1.0f,
    val waveformSamples: List<Float> = List(32) { 0f },
    val jitterStats: JitterBufferStats = JitterBufferStats(),
    val isForegroundActive: Boolean = false,
    val isLoopbackDemoActive: Boolean = false,
    val enteredRoomCode: String = "",
    val enteredSecurityPin: String = "",
    val pinAuthStatus: PinAuthStatus = PinAuthStatus.UNVERIFIED,
    val pinErrorAlert: String? = null,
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
    val roomCode: String = RoomSecurityHelper.generateFourDigitCode(),
    val securityPin: String = RoomSecurityHelper.generateFourDigitCode(),
    val authorizedReceiverCount: Int = 0,
    val lastAuthAlert: String? = null,
    val errorMessage: String? = null,
)

data class WebSyncServerState(
    val isRunning: Boolean = false,
    val port: Int = 8080,
    val activeRoomsCount: Int = 0,
    val errorMessage: String? = null,
)

object RoomSecurityHelper {
    private val FOUR_DIGIT_REGEX = Regex("^\\d{4}$")

    fun generateFourDigitCode(): String = (1000..9999).random().toString()

    fun isValidFourDigitCode(value: String): Boolean = FOUR_DIGIT_REGEX.matches(value.trim())

    fun constantTimeEquals(a: String, b: String): Boolean {
        val bytesA = a.toByteArray(Charsets.UTF_8)
        val bytesB = b.toByteArray(Charsets.UTF_8)
        return java.security.MessageDigest.isEqual(bytesA, bytesB)
    }
}
