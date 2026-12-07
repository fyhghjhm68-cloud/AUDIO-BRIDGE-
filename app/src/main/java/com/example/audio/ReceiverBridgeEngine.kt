package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Core low-latency UDP PCM receiver engine powered by [AdaptiveJitterBuffer] and
 * [AudioTrack] (`PERFORMANCE_MODE_LOW_LATENCY`), now including volume control and
 * 4-digit Room Code + Security PIN verification gating.
 */
class ReceiverBridgeEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val jitterBuffer = AdaptiveJitterBuffer(LatencyMode.GAMING_VIDEO_LOW_LATENCY)

    private val _state = MutableStateFlow(ReceiverBridgeState())
    val state: StateFlow<ReceiverBridgeState> = _state.asStateFlow()

    private var socket: DatagramSocket? = null
    private var receiveJob: Job? = null
    private var playbackJob: Job? = null
    private var telemetryJob: Job? = null
    private var loopbackJob: Job? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var lastPacketReceivedEpochMs: Long = 0L

    @Volatile
    private var recentAudioLevel: Float = 0f

    @Volatile
    private var recentWaveform: List<Float> = List(32) { 0.04f }

    @Volatile
    private var bytesReceivedWindow: Long = 0L

    @Volatile
    private var currentVolume: Float = 1.0f

    @Volatile
    private var authSeq: Int = 1

    fun updateLatencyMode(mode: LatencyMode) {
        jitterBuffer.updateMode(mode)
        _state.update { it.copy(jitterStats = jitterBuffer.snapshotStats()) }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        currentVolume = clamped
        runCatching { audioTrack?.setVolume(clamped) }
        _state.update { it.copy(volume = clamped) }
    }

    fun updateRoomCredentials(roomCode: String, securityPin: String) {
        val cleanRoom = roomCode.filter { it.isDigit() }.take(4)
        val cleanPin = securityPin.filter { it.isDigit() }.take(4)
        _state.update {
            it.copy(
                enteredRoomCode = cleanRoom,
                enteredSecurityPin = cleanPin,
                pinErrorAlert = null,
                pinAuthStatus =
                    if (it.pinAuthStatus == PinAuthStatus.REJECTED_INCORRECT_PIN) {
                        PinAuthStatus.UNVERIFIED
                    } else {
                        it.pinAuthStatus
                    },
            )
        }
    }

    fun dismissPinAlert() {
        _state.update { it.copy(pinErrorAlert = null) }
    }

    /**
     * Verifies the 4-digit Room Code and 4-digit Security PIN with a remote Sender host
     * before allowing audio frames to play. If a local Sender instance is unreachable or
     * responds with rejection, blocks audio streaming and triggers the "Incorrect Security PIN" alert.
     */
    fun verifyPinWithSender(
        senderHost: String,
        senderPort: Int = AudioProtocol.DEFAULT_STREAM_PORT,
        expectedLocalRoom: String? = null,
        expectedLocalPin: String? = null,
    ) {
        val room = _state.value.enteredRoomCode.trim()
        val pin = _state.value.enteredSecurityPin.trim()
        if (!RoomSecurityHelper.isValidFourDigitCode(room) || !RoomSecurityHelper.isValidFourDigitCode(pin)) {
            _state.update {
                it.copy(
                    pinAuthStatus = PinAuthStatus.REJECTED_INCORRECT_PIN,
                    pinErrorAlert = "Enter both a 4-digit Room Code and a 4-digit Security PIN.",
                )
            }
            return
        }

        _state.update {
            it.copy(
                pinAuthStatus = PinAuthStatus.VERIFYING,
                pinErrorAlert = null,
            )
        }

        // If verifying against local/same-device session or without remote peer IP, validate directly
        if (senderHost.isBlank() && expectedLocalRoom != null && expectedLocalPin != null) {
            val matched =
                RoomSecurityHelper.constantTimeEquals(room, expectedLocalRoom) &&
                    RoomSecurityHelper.constantTimeEquals(pin, expectedLocalPin)
            if (matched) {
                _state.update {
                    it.copy(
                        pinAuthStatus = PinAuthStatus.VERIFIED,
                        pinErrorAlert = null,
                    )
                }
            } else {
                jitterBuffer.reset()
                _state.update {
                    it.copy(
                        pinAuthStatus = PinAuthStatus.REJECTED_INCORRECT_PIN,
                        pinErrorAlert = "Incorrect Security PIN",
                    )
                }
            }
            return
        }

        scope.launch {
            val sock = socket
            if (sock == null || sock.isClosed || !NetworkUtils.isValidIpv4(senderHost)) {
                _state.update {
                    it.copy(
                        pinAuthStatus = PinAuthStatus.REJECTED_INCORRECT_PIN,
                        pinErrorAlert = "Start Bridge and enter a valid Sender IP to verify PIN.",
                    )
                }
                return@launch
            }
            runCatching {
                val packetBytes = AudioProtocol.encodeAuthRequest(authSeq++, room, pin)
                val inet = InetAddress.getByName(senderHost.trim())
                sock.send(DatagramPacket(packetBytes, packetBytes.size, inet, senderPort))
            }.onFailure {
                _state.update { state ->
                    state.copy(
                        pinAuthStatus = PinAuthStatus.REJECTED_INCORRECT_PIN,
                        pinErrorAlert = "Unable to reach Sender at $senderHost:$senderPort",
                    )
                }
            }
        }
    }

    fun setForegroundActive(active: Boolean) {
        _state.update { it.copy(isForegroundActive = active) }
    }

    fun start(port: Int = AudioProtocol.DEFAULT_STREAM_PORT) {
        if (_state.value.status == StreamStatus.LISTENING || _state.value.status == StreamStatus.STREAMING) {
            return
        }
        val preservedRoom = _state.value.enteredRoomCode
        val preservedPin = _state.value.enteredSecurityPin
        val preservedVolume = currentVolume

        stop()
        jitterBuffer.reset()
        lastPacketReceivedEpochMs = 0L
        bytesReceivedWindow = 0L

        val openedSocket =
            runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = 1000
                    receiveBufferSize = 256 * 1024
                    bind(InetSocketAddress(port))
                }
            }.getOrElse { error ->
                _state.value =
                    ReceiverBridgeState(
                        status = StreamStatus.ERROR,
                        listenPort = port,
                        volume = preservedVolume,
                        enteredRoomCode = preservedRoom,
                        enteredSecurityPin = preservedPin,
                        jitterStats = jitterBuffer.snapshotStats(),
                        errorMessage = "Unable to bind UDP port $port: ${error.localizedMessage ?: "Port busy"}",
                    )
                return
            }
        socket = openedSocket

        val track = createLowLatencyAudioTrack()
        if (track == null) {
            runCatching { openedSocket.close() }
            socket = null
            _state.value =
                ReceiverBridgeState(
                    status = StreamStatus.ERROR,
                    listenPort = port,
                    volume = preservedVolume,
                    enteredRoomCode = preservedRoom,
                    enteredSecurityPin = preservedPin,
                    jitterStats = jitterBuffer.snapshotStats(),
                    errorMessage = "Failed to initialize low-latency AudioTrack output.",
                )
            return
        }
        track.setVolume(preservedVolume)
        audioTrack = track
        track.play()

        _state.update {
            it.copy(
                status = StreamStatus.LISTENING,
                listenPort = port,
                connectedPeerAddress = null,
                networkLatencyMs = 0,
                totalBridgeLatencyMs = jitterBuffer.snapshotStats().targetDelayMs,
                bitrateKbps = 0,
                audioLevel = 0f,
                volume = preservedVolume,
                waveformSamples = List(32) { 0.04f },
                jitterStats = jitterBuffer.snapshotStats(),
                isLoopbackDemoActive = false,
                enteredRoomCode = preservedRoom,
                enteredSecurityPin = preservedPin,
                pinAuthStatus = PinAuthStatus.UNVERIFIED,
                pinErrorAlert = null,
                errorMessage = null,
            )
        }

        startReceiveLoop(openedSocket)
        startPlaybackLoop(track)
        startTelemetryLoop()
    }

    fun stop() {
        stopLoopbackDemo()
        receiveJob?.cancel()
        receiveJob = null
        playbackJob?.cancel()
        playbackJob = null
        telemetryJob?.cancel()
        telemetryJob = null

        runCatching { socket?.close() }
        socket = null

        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        }
        audioTrack = null

        jitterBuffer.reset()
        _state.update {
            ReceiverBridgeState(
                status = StreamStatus.IDLE,
                listenPort = it.listenPort,
                volume = currentVolume,
                enteredRoomCode = it.enteredRoomCode,
                enteredSecurityPin = it.enteredSecurityPin,
                jitterStats = jitterBuffer.snapshotStats(),
                isForegroundActive = false,
                isLoopbackDemoActive = false,
            )
        }
    }

    /**
     * Generates a real 48kHz stereo PCM ambient chord & pulse sequence pushed directly
     * through [AdaptiveJitterBuffer] -> [AudioTrack], allowing single-device verification of
     * live jitter adaptation, waveform telemetry, and Bluetooth A2DP / speaker routing.
     */
    fun toggleLoopbackDemo() {
        if (_state.value.isLoopbackDemoActive) {
            stopLoopbackDemo()
            return
        }
        if (_state.value.status == StreamStatus.IDLE || _state.value.status == StreamStatus.ERROR) {
            start(_state.value.listenPort)
        }
        loopbackJob?.cancel()
        _state.update { it.copy(isLoopbackDemoActive = true) }

        loopbackJob =
            scope.launch {
                var seq = 1
                var phaseA = 0.0
                var phaseB = 0.0
                val twoPi = 2.0 * PI
                val freqs = doubleArrayOf(261.63, 329.63, 392.00, 493.88) // Cmaj7 arpeggio
                var stepIdx = 0
                var framesInNote = 0

                while (isActive && _state.value.isLoopbackDemoActive) {
                    val frameMs = jitterBuffer.recommendedSenderFrameDurationMs()
                    val samplesPerChannel = AudioProtocol.SAMPLES_PER_MS * frameMs
                    val pcm = ByteArray(samplesPerChannel * AudioProtocol.BYTES_PER_FRAME)
                    val freqA = freqs[stepIdx % freqs.size]
                    val freqB = freqA * 1.5

                    var byteIdx = 0
                    for (i in 0 until samplesPerChannel) {
                        val env =
                            when {
                                framesInNote < 4 -> (framesInNote * samplesPerChannel + i) / (4.0 * samplesPerChannel)
                                else -> 1.0
                            }
                        val sampleFloat =
                            (sin(phaseA) * 0.22 + sin(phaseB) * 0.12) * env
                        val sampleShort =
                            (sampleFloat * Short.MAX_VALUE)
                                .roundToInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                .toShort()
                        val lo = (sampleShort.toInt() and 0xFF).toByte()
                        val hi = ((sampleShort.toInt() shr 8) and 0xFF).toByte()
                        pcm[byteIdx++] = lo
                        pcm[byteIdx++] = hi
                        pcm[byteIdx++] = lo
                        pcm[byteIdx++] = hi

                        phaseA = (phaseA + twoPi * freqA / AudioProtocol.SAMPLE_RATE) % twoPi
                        phaseB = (phaseB + twoPi * freqB / AudioProtocol.SAMPLE_RATE) % twoPi
                    }

                    framesInNote += frameMs
                    if (framesInNote >= 450) {
                        framesInNote = 0
                        stepIdx++
                    }

                    val nowMicros = System.nanoTime() / 1_000L
                    jitterBuffer.pushFrame(
                        sequence = seq++,
                        senderTimestampMicros = nowMicros,
                        pcmData = pcm,
                        durationMs = frameMs,
                    )
                    lastPacketReceivedEpochMs = System.currentTimeMillis()
                    bytesReceivedWindow += pcm.size
                    recentAudioLevel = AudioProtocol.computeRmsLevel(pcm)
                    recentWaveform = AudioProtocol.extractWaveformBars(pcm, 32)
                    _state.update {
                        if (it.connectedPeerAddress == null) {
                            it.copy(
                                status = StreamStatus.STREAMING,
                                connectedPeerAddress = "Local Calibration Loopback",
                                networkLatencyMs = 1,
                            )
                        } else {
                            it
                        }
                    }

                    val jitterSim = if (seq % 17 == 0) 2L else 0L
                    delay(frameMs.toLong() + jitterSim)
                }
            }
    }

    fun stopLoopbackDemo() {
        loopbackJob?.cancel()
        loopbackJob = null
        _state.update {
            val wasDemoPeer = it.connectedPeerAddress == "Local Calibration Loopback"
            it.copy(
                isLoopbackDemoActive = false,
                connectedPeerAddress = if (wasDemoPeer) null else it.connectedPeerAddress,
                status =
                    if (wasDemoPeer && it.status == StreamStatus.STREAMING) {
                        StreamStatus.LISTENING
                    } else {
                        it.status
                    },
            )
        }
    }

    private fun startReceiveLoop(datagramSocket: DatagramSocket) {
        receiveJob =
            scope.launch {
                val receiveBuffer = ByteArray(8192)
                var fallbackSeq = 1
                while (isActive) {
                    try {
                        val packet = DatagramPacket(receiveBuffer, receiveBuffer.size)
                        datagramSocket.receive(packet)
                        val senderAddress = packet.address?.hostAddress ?: continue
                        val decoded =
                            AudioProtocol.decodePacket(
                                data = packet.data,
                                length = packet.length,
                                fallbackSequence = fallbackSeq++,
                            ) ?: continue

                        if (decoded.flags == AudioProtocol.FLAG_AUTH_RESPONSE) {
                            val text = String(decoded.pcmPayload, Charsets.UTF_8)
                            val accepted = text.startsWith("OK|")
                            if (accepted) {
                                _state.update {
                                    it.copy(
                                        pinAuthStatus = PinAuthStatus.VERIFIED,
                                        pinErrorAlert = null,
                                    )
                                }
                            } else {
                                jitterBuffer.reset()
                                _state.update {
                                    it.copy(
                                        pinAuthStatus = PinAuthStatus.REJECTED_INCORRECT_PIN,
                                        pinErrorAlert = text.substringAfter("|", "Incorrect Security PIN"),
                                    )
                                }
                            }
                            continue
                        }

                        if (decoded.flags == AudioProtocol.FLAG_HEARTBEAT_PING) {
                            val pong =
                                AudioProtocol.encodeControlPacket(
                                    flags = AudioProtocol.FLAG_HEARTBEAT_PONG,
                                    sequence = decoded.sequence,
                                    timestampMicros = decoded.timestampMicros,
                                )
                            runCatching {
                                datagramSocket.send(
                                    DatagramPacket(pong, pong.size, packet.address, packet.port),
                                )
                            }
                            continue
                        }

                        if (decoded.flags == AudioProtocol.FLAG_AUDIO_PCM && decoded.pcmPayload.isNotEmpty()) {
                            // If PIN verification was explicitly rejected, block incoming audio frames
                            if (_state.value.pinAuthStatus == PinAuthStatus.REJECTED_INCORRECT_PIN) {
                                continue
                            }
                            lastPacketReceivedEpochMs = System.currentTimeMillis()
                            bytesReceivedWindow += decoded.pcmPayload.size
                            jitterBuffer.pushFrame(
                                sequence = decoded.sequence,
                                senderTimestampMicros = decoded.timestampMicros,
                                pcmData = decoded.pcmPayload,
                                durationMs = decoded.frameDurationMs,
                            )
                            recentAudioLevel = AudioProtocol.computeRmsLevel(decoded.pcmPayload)
                            recentWaveform = AudioProtocol.extractWaveformBars(decoded.pcmPayload, 32)
                            _state.update {
                                it.copy(
                                    status = StreamStatus.STREAMING,
                                    connectedPeerAddress = senderAddress,
                                )
                            }
                        }
                    } catch (_: Exception) {
                        // Timeout or socket closed
                    }
                }
            }
    }

    private fun startPlaybackLoop(track: AudioTrack) {
        playbackJob =
            scope.launch {
                while (isActive) {
                    val frame = jitterBuffer.popFrame()
                    if (frame != null && frame.isNotEmpty()) {
                        track.write(frame, 0, frame.size, AudioTrack.WRITE_BLOCKING)
                    } else {
                        delay(3L)
                    }
                }
            }
    }

    private fun startTelemetryLoop() {
        telemetryJob =
            scope.launch {
                while (isActive) {
                    delay(250L)
                    val now = System.currentTimeMillis()
                    val stats = jitterBuffer.snapshotStats()
                    val streamActive =
                        lastPacketReceivedEpochMs > 0L && (now - lastPacketReceivedEpochMs) < 2500L
                    val kbps = ((bytesReceivedWindow * 8L) / 250L).toInt()
                    bytesReceivedWindow = 0L

                    val networkEstimate =
                        if (streamActive) {
                            stats.measuredJitterMs.roundToInt().coerceAtLeast(1)
                        } else {
                            0
                        }
                    val totalBridgeMs =
                        if (streamActive) {
                            stats.targetDelayMs + networkEstimate
                        } else {
                            stats.targetDelayMs
                        }

                    if (!streamActive) {
                        recentAudioLevel = 0f
                        recentWaveform = List(32) { 0.04f }
                    }

                    _state.update { current ->
                        val nextStatus =
                            when {
                                current.status == StreamStatus.ERROR -> StreamStatus.ERROR
                                streamActive -> StreamStatus.STREAMING
                                current.status != StreamStatus.IDLE -> StreamStatus.LISTENING
                                else -> StreamStatus.IDLE
                            }
                        current.copy(
                            status = nextStatus,
                            connectedPeerAddress = if (streamActive) current.connectedPeerAddress else null,
                            networkLatencyMs = networkEstimate,
                            totalBridgeLatencyMs = totalBridgeMs,
                            bitrateKbps = kbps,
                            audioLevel = recentAudioLevel,
                            waveformSamples = recentWaveform,
                            jitterStats = stats,
                        )
                    }
                }
            }
    }

    private fun createLowLatencyAudioTrack(): AudioTrack? {
        val minBufferSize =
            AudioTrack.getMinBufferSize(
                AudioProtocol.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (minBufferSize <= 0) return null

        val targetHwBuffer = maxOf(minBufferSize, AudioProtocol.BYTES_PER_MS * 20)
        val attributes =
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        val format =
            AudioFormat.Builder()
                .setSampleRate(AudioProtocol.SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

        val builder =
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(targetHwBuffer)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setSessionId(AudioManager.AUDIO_SESSION_ID_GENERATE)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        return runCatching { builder.build() }.getOrNull()
    }
}
