package com.example.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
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
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Low-latency UDP audio sender service.
 * Does NOT request or require Bluetooth permissions.
 * Generates 4-digit Room Code and editable 4-digit Security PIN, verifying
 * receiver auth requests before streaming audio.
 */
class SenderService(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val jitterBuffer = AdaptiveJitterBuffer(LatencyMode.GAMING_VIDEO_LOW_LATENCY)

    private val _state = MutableStateFlow(SenderStreamState())
    val state: StateFlow<SenderStreamState> = _state.asStateFlow()

    private val verifiedReceivers = ConcurrentHashMap.newKeySet<String>()
    private val blockedReceivers = ConcurrentHashMap.newKeySet<String>()

    private var sendJob: Job? = null
    private var pingJob: Job? = null
    private var pongListenerJob: Job? = null
    private var telemetryJob: Job? = null
    private var socket: DatagramSocket? = null
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var bytesSentWindow: Long = 0L

    @Volatile
    private var latestRttMs: Int = 0

    @Volatile
    private var recentAudioLevel: Float = 0f

    @Volatile
    private var recentWaveform: List<Float> = List(32) { 0.04f }

    fun regenerateRoomCode() {
        val next = RoomSecurityHelper.generateFourDigitCode()
        verifiedReceivers.clear()
        blockedReceivers.clear()
        _state.update {
            it.copy(
                roomCode = next,
                authorizedReceiverCount = 0,
                lastAuthAlert = null,
            )
        }
    }

    fun regenerateSecurityPin() {
        val next = RoomSecurityHelper.generateFourDigitCode()
        verifiedReceivers.clear()
        blockedReceivers.clear()
        _state.update {
            it.copy(
                securityPin = next,
                authorizedReceiverCount = 0,
                lastAuthAlert = null,
            )
        }
    }

    fun updateSecurityPin(newPin: String) {
        val digitsOnly = newPin.filter { it.isDigit() }.take(4)
        verifiedReceivers.clear()
        blockedReceivers.clear()
        _state.update {
            it.copy(
                securityPin = digitsOnly,
                authorizedReceiverCount = 0,
                lastAuthAlert = null,
            )
        }
    }

    fun updateLatencyMode(mode: LatencyMode) {
        jitterBuffer.updateMode(mode)
        _state.update {
            it.copy(
                sendIntervalMs = jitterBuffer.recommendedSenderFrameDurationMs(),
                jitterStats = jitterBuffer.snapshotStats(),
            )
        }
    }

    fun updateSourceMode(sourceMode: SenderSourceMode) {
        val wasStreaming = _state.value.status == StreamStatus.STREAMING
        val host = _state.value.targetHost
        val port = _state.value.targetPort
        val name = _state.value.targetDeviceName
        _state.update { it.copy(sourceMode = sourceMode) }
        if (wasStreaming && host.isNotBlank()) {
            startStreaming(host, port, name, sourceMode)
        }
    }

    fun startStreaming(
        targetHost: String,
        targetPort: Int = AudioProtocol.DEFAULT_STREAM_PORT,
        targetDeviceName: String? = null,
        sourceMode: SenderSourceMode = _state.value.sourceMode,
    ) {
        val cleanHost = targetHost.trim()
        if (!NetworkUtils.isValidIpv4(cleanHost)) {
            _state.update {
                it.copy(
                    status = StreamStatus.ERROR,
                    errorMessage = "Enter a valid IPv4 address (e.g. 192.168.1.42).",
                )
            }
            return
        }

        if (!RoomSecurityHelper.isValidFourDigitCode(_state.value.securityPin)) {
            _state.update {
                it.copy(
                    status = StreamStatus.ERROR,
                    errorMessage = "Security PIN must be 4 digits before starting stream.",
                )
            }
            return
        }

        if (sourceMode == SenderSourceMode.MICROPHONE_LINE_IN) {
            val hasMicPermission =
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            if (!hasMicPermission) {
                _state.update {
                    it.copy(
                        status = StreamStatus.ERROR,
                        errorMessage = "Microphone permission required for Mic/Line-In capture.",
                    )
                }
                return
            }
        }

        stop()
        jitterBuffer.reset()
        bytesSentWindow = 0L
        latestRttMs = 0
        blockedReceivers.remove(cleanHost)

        val openedSocket =
            runCatching {
                DatagramSocket().apply { soTimeout = 1000 }
            }.getOrElse { err ->
                _state.update {
                    it.copy(
                        status = StreamStatus.ERROR,
                        errorMessage = "Socket open failed: ${err.localizedMessage}",
                    )
                }
                return
            }
        socket = openedSocket

        val targetInet =
            runCatching { InetAddress.getByName(cleanHost) }.getOrElse {
                runCatching { openedSocket.close() }
                socket = null
                _state.update {
                    it.copy(
                        status = StreamStatus.ERROR,
                        errorMessage = "Could not resolve host $cleanHost",
                    )
                }
                return
            }

        _state.update {
            it.copy(
                status = StreamStatus.STREAMING,
                targetHost = cleanHost,
                targetPort = targetPort,
                targetDeviceName = targetDeviceName,
                sourceMode = sourceMode,
                sendIntervalMs = jitterBuffer.recommendedSenderFrameDurationMs(),
                jitterStats = jitterBuffer.snapshotStats(),
                lastAuthAlert = null,
                errorMessage = null,
            )
        }

        startControlListener(openedSocket)
        startHeartbeatPing(openedSocket, targetInet, targetPort)
        startAudioStreamLoop(openedSocket, targetInet, targetPort, cleanHost, sourceMode)
        startTelemetryLoop()
    }

    fun stop() {
        sendJob?.cancel()
        sendJob = null
        pingJob?.cancel()
        pingJob = null
        pongListenerJob?.cancel()
        pongListenerJob = null
        telemetryJob?.cancel()
        telemetryJob = null

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        runCatching { socket?.close() }
        socket = null
        jitterBuffer.reset()

        _state.update {
            it.copy(
                status = StreamStatus.IDLE,
                networkRttMs = 0,
                bitrateKbps = 0,
                audioLevel = 0f,
                waveformSamples = List(32) { 0.04f },
                jitterStats = jitterBuffer.snapshotStats(),
                errorMessage = null,
            )
        }
    }

    private fun startAudioStreamLoop(
        datagramSocket: DatagramSocket,
        targetInet: InetAddress,
        targetPort: Int,
        targetHost: String,
        sourceMode: SenderSourceMode,
    ) {
        sendJob =
            scope.launch {
                val recorder =
                    if (sourceMode == SenderSourceMode.MICROPHONE_LINE_IN) {
                        createAudioRecord()
                    } else {
                        null
                    }
                if (sourceMode == SenderSourceMode.MICROPHONE_LINE_IN && recorder == null) {
                    _state.update {
                        it.copy(
                            status = StreamStatus.ERROR,
                            errorMessage = "Unable to initialize AudioRecord hardware capture.",
                        )
                    }
                    return@launch
                }
                audioRecord = recorder
                recorder?.startRecording()

                var sequence = 1
                var phaseL = 0.0
                var phaseR = 0.0
                val twoPi = 2.0 * PI
                var beatMs = 0

                while (isActive && _state.value.status == StreamStatus.STREAMING) {
                    val frameMs = jitterBuffer.recommendedSenderFrameDurationMs()
                    val frameSamples = AudioProtocol.SAMPLES_PER_MS * frameMs
                    val pcmBytes =
                        if (recorder != null) {
                            val monoShorts = ShortArray(frameSamples)
                            val read = recorder.read(monoShorts, 0, frameSamples, AudioRecord.READ_BLOCKING)
                            if (read > 0) {
                                val stereo = ByteArray(read * AudioProtocol.BYTES_PER_FRAME)
                                var idx = 0
                                for (i in 0 until read) {
                                    val s = monoShorts[i].toInt()
                                    val lo = (s and 0xFF).toByte()
                                    val hi = ((s shr 8) and 0xFF).toByte()
                                    stereo[idx++] = lo
                                    stereo[idx++] = hi
                                    stereo[idx++] = lo
                                    stereo[idx++] = hi
                                }
                                stereo
                            } else {
                                ByteArray(frameSamples * AudioProtocol.BYTES_PER_FRAME)
                            }
                        } else {
                            val stereo = ByteArray(frameSamples * AudioProtocol.BYTES_PER_FRAME)
                            val baseFreq = if ((beatMs / 500) % 2 == 0) 440.0 else 554.37
                            var idx = 0
                            for (i in 0 until frameSamples) {
                                val l = (sin(phaseL) * 0.24 * Short.MAX_VALUE).roundToInt().toShort()
                                val r = (sin(phaseR) * 0.24 * Short.MAX_VALUE).roundToInt().toShort()
                                stereo[idx++] = (l.toInt() and 0xFF).toByte()
                                stereo[idx++] = ((l.toInt() shr 8) and 0xFF).toByte()
                                stereo[idx++] = (r.toInt() and 0xFF).toByte()
                                stereo[idx++] = ((r.toInt() shr 8) and 0xFF).toByte()
                                phaseL = (phaseL + twoPi * baseFreq / AudioProtocol.SAMPLE_RATE) % twoPi
                                phaseR = (phaseR + twoPi * (baseFreq * 1.25) / AudioProtocol.SAMPLE_RATE) % twoPi
                            }
                            beatMs += frameMs
                            stereo
                        }

                    recentAudioLevel = AudioProtocol.computeRmsLevel(pcmBytes)
                    recentWaveform = AudioProtocol.extractWaveformBars(pcmBytes, 32)

                    if (!blockedReceivers.contains(targetHost)) {
                        val nowMicros = System.nanoTime() / 1_000L
                        val encoded =
                            AudioProtocol.encodeAudioPacket(
                                sequence = sequence++,
                                timestampMicros = nowMicros,
                                pcmPayload = pcmBytes,
                                frameDurationMs = frameMs,
                            )
                        runCatching {
                            datagramSocket.send(
                                DatagramPacket(encoded, encoded.size, targetInet, targetPort),
                            )
                            bytesSentWindow += pcmBytes.size
                            jitterBuffer.recordSentPacket()
                        }
                    }

                    if (recorder == null) {
                        delay(frameMs.toLong())
                    }
                }
            }
    }

    private fun startHeartbeatPing(
        datagramSocket: DatagramSocket,
        targetInet: InetAddress,
        targetPort: Int,
    ) {
        pingJob =
            scope.launch {
                var pingSeq = 1
                while (isActive && _state.value.status == StreamStatus.STREAMING) {
                    val ping =
                        AudioProtocol.encodeControlPacket(
                            flags = AudioProtocol.FLAG_HEARTBEAT_PING,
                            sequence = pingSeq++,
                            timestampMicros = System.nanoTime() / 1_000L,
                        )
                    runCatching {
                        datagramSocket.send(DatagramPacket(ping, ping.size, targetInet, targetPort))
                    }
                    delay(1_000L)
                }
            }
    }

    private fun startControlListener(datagramSocket: DatagramSocket) {
        pongListenerJob =
            scope.launch {
                val buf = ByteArray(256)
                while (isActive && _state.value.status == StreamStatus.STREAMING) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        datagramSocket.receive(packet)
                        val peerIp = packet.address?.hostAddress ?: continue
                        val decoded = AudioProtocol.decodePacket(packet.data, packet.length, 0) ?: continue

                        if (decoded.flags == AudioProtocol.FLAG_AUTH_REQUEST) {
                            val parts = String(decoded.pcmPayload, Charsets.UTF_8).split("|")
                            val reqRoom = parts.getOrNull(0).orEmpty().trim()
                            val reqPin = parts.getOrNull(1).orEmpty().trim()
                            val current = _state.value
                            val valid =
                                RoomSecurityHelper.constantTimeEquals(reqRoom, current.roomCode) &&
                                    RoomSecurityHelper.constantTimeEquals(reqPin, current.securityPin)
                            val response =
                                if (valid) {
                                    blockedReceivers.remove(peerIp)
                                    verifiedReceivers.add(peerIp)
                                    _state.update {
                                        it.copy(
                                            authorizedReceiverCount = verifiedReceivers.size,
                                            lastAuthAlert = null,
                                        )
                                    }
                                    AudioProtocol.encodeAuthResponse(decoded.sequence, true, "PIN Verified")
                                } else {
                                    verifiedReceivers.remove(peerIp)
                                    blockedReceivers.add(peerIp)
                                    _state.update {
                                        it.copy(
                                            authorizedReceiverCount = verifiedReceivers.size,
                                            lastAuthAlert = "Blocked $peerIp: Incorrect Security PIN",
                                        )
                                    }
                                    AudioProtocol.encodeAuthResponse(
                                        decoded.sequence,
                                        false,
                                        "Incorrect Security PIN",
                                    )
                                }
                            runCatching {
                                datagramSocket.send(
                                    DatagramPacket(response, response.size, packet.address, packet.port),
                                )
                            }
                            continue
                        }

                        if (decoded.flags == AudioProtocol.FLAG_HEARTBEAT_PONG && decoded.timestampMicros > 0L) {
                            val nowMicros = System.nanoTime() / 1_000L
                            val rttMs = ((nowMicros - decoded.timestampMicros) / 1_000L).toInt().coerceIn(1, 999)
                            latestRttMs = rttMs
                            jitterBuffer.recordSentPacket(observedJitterMs = rttMs / 2f)
                        }
                    } catch (_: Exception) {
                        // Timeout or socket closed
                    }
                }
            }
    }

    private fun startTelemetryLoop() {
        telemetryJob =
            scope.launch {
                while (isActive) {
                    delay(250L)
                    val kbps = ((bytesSentWindow * 8L) / 250L).toInt()
                    bytesSentWindow = 0L
                    _state.update {
                        it.copy(
                            networkRttMs = latestRttMs,
                            sendIntervalMs = jitterBuffer.recommendedSenderFrameDurationMs(),
                            bitrateKbps = kbps,
                            audioLevel = recentAudioLevel,
                            waveformSamples = recentWaveform,
                            jitterStats = jitterBuffer.snapshotStats(),
                        )
                    }
                }
            }
    }

    @Suppress("MissingPermission")
    private fun createAudioRecord(): AudioRecord? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val minBuf =
            AudioRecord.getMinBufferSize(
                AudioProtocol.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (minBuf <= 0) return null
        return runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                AudioProtocol.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, AudioProtocol.BYTES_PER_MS * 20),
            )
        }.getOrNull()
    }
}
