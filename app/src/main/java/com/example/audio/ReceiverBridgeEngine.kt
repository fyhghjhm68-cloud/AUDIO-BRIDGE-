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
import java.net.InetSocketAddress
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Core low-latency UDP PCM receiver engine powered by [AdaptiveJitterBuffer] and
 * [AudioTrack] (`PERFORMANCE_MODE_LOW_LATENCY`).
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

    fun updateLatencyMode(mode: LatencyMode) {
        jitterBuffer.updateMode(mode)
        _state.update { it.copy(jitterStats = jitterBuffer.snapshotStats()) }
    }

    fun setForegroundActive(active: Boolean) {
        _state.update { it.copy(isForegroundActive = active) }
    }

    fun start(port: Int = AudioProtocol.DEFAULT_STREAM_PORT) {
        if (_state.value.status == StreamStatus.LISTENING || _state.value.status == StreamStatus.STREAMING) {
            return
        }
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
                    jitterStats = jitterBuffer.snapshotStats(),
                    errorMessage = "Failed to initialize low-latency AudioTrack output.",
                )
            return
        }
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
                waveformSamples = List(32) { 0.04f },
                jitterStats = jitterBuffer.snapshotStats(),
                isLoopbackDemoActive = false,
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
                        val sampleShort = (sampleFloat * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        val lo = (sampleShort.toInt() and 0xFF).toByte()
                        val hi = ((sampleShort.toInt() shr 8) and 0xFF).toByte()
                        // Left
                        pcm[byteIdx++] = lo
                        pcm[byteIdx++] = hi
                        // Right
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

                    // Inject tiny realistic micro-jitter (~0-3ms) to showcase live adaptive tracking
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

                        if (decoded.flags == AudioProtocol.FLAG_HEARTBEAT_PING) {
                            val pong =
                                AudioProtocol.encodeControlPacket(
                                    flags = AudioProtocol.FLAG_HEARTBEAT_PONG,
                                    sequence = decoded.sequence,
                                    timestampMicros = decoded.timestampMicros,
                                )
                            runCatching {
                                datagramSocket.send(
                                    DatagramPacket(pong, pong.size, packet.address, packet.port)
                                )
                            }
                            continue
                        }

                        if (decoded.flags == AudioProtocol.FLAG_AUDIO_PCM && decoded.pcmPayload.isNotEmpty()) {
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

        // Keep hardware buffer tight (20 ms minimum or minBufferSize) for low-latency bridging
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
