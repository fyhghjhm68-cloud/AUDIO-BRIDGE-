package com.example.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

object AudioProtocol {
    const val DEFAULT_STREAM_PORT = 49150
    const val DISCOVERY_UDP_PORT = 49152
    const val MDNS_SERVICE_TYPE = "_audiobridge._udp."
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 2
    const val BYTES_PER_SAMPLE = 2 // 16-bit PCM
    const val BYTES_PER_FRAME = CHANNELS * BYTES_PER_SAMPLE // 4 bytes per stereo sample
    const val SAMPLES_PER_MS = SAMPLE_RATE / 1000 // 48 samples per ms
    const val BYTES_PER_MS = SAMPLES_PER_MS * BYTES_PER_FRAME // 192 bytes per ms

    private const val MAGIC_BYTE_0: Byte = 0xAB.toByte()
    private const val MAGIC_BYTE_1: Byte = 0x51.toByte()
    const val HEADER_SIZE = 22
    const val PROTOCOL_VERSION: Byte = 1

    const val FLAG_AUDIO_PCM: Byte = 0x01
    const val FLAG_HEARTBEAT_PING: Byte = 0x02
    const val FLAG_HEARTBEAT_PONG: Byte = 0x03
    const val FLAG_AUTH_REQUEST: Byte = 0x04
    const val FLAG_AUTH_RESPONSE: Byte = 0x05

    data class DecodedPacket(
        val flags: Byte,
        val sequence: Int,
        val timestampMicros: Long,
        val sampleRate: Int,
        val channels: Int,
        val frameDurationMs: Int,
        val pcmPayload: ByteArray,
    )

    fun encodeAuthRequest(
        sequence: Int,
        roomCode: String,
        securityPin: String,
    ): ByteArray {
        val payload = "${roomCode.trim()}|${securityPin.trim()}".toByteArray(Charsets.UTF_8)
        val packet = ByteArray(HEADER_SIZE + payload.size)
        val buffer = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MAGIC_BYTE_0)
        buffer.put(MAGIC_BYTE_1)
        buffer.put(PROTOCOL_VERSION)
        buffer.put(FLAG_AUTH_REQUEST)
        buffer.putInt(sequence)
        buffer.putLong(System.nanoTime() / 1_000L)
        buffer.putInt(SAMPLE_RATE)
        buffer.put(CHANNELS.toByte())
        buffer.put(0.toByte())
        buffer.put(payload)
        return packet
    }

    fun encodeAuthResponse(
        sequence: Int,
        accepted: Boolean,
        message: String,
    ): ByteArray {
        val statusPrefix = if (accepted) "OK" else "ERR"
        val payload = "$statusPrefix|$message".toByteArray(Charsets.UTF_8)
        val packet = ByteArray(HEADER_SIZE + payload.size)
        val buffer = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MAGIC_BYTE_0)
        buffer.put(MAGIC_BYTE_1)
        buffer.put(PROTOCOL_VERSION)
        buffer.put(FLAG_AUTH_RESPONSE)
        buffer.putInt(sequence)
        buffer.putLong(System.nanoTime() / 1_000L)
        buffer.putInt(SAMPLE_RATE)
        buffer.put(CHANNELS.toByte())
        buffer.put(0.toByte())
        buffer.put(payload)
        return packet
    }

    fun encodeAudioPacket(
        sequence: Int,
        timestampMicros: Long,
        pcmPayload: ByteArray,
        frameDurationMs: Int,
        sampleRate: Int = SAMPLE_RATE,
        channels: Int = CHANNELS,
    ): ByteArray {
        val packet = ByteArray(HEADER_SIZE + pcmPayload.size)
        val buffer = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MAGIC_BYTE_0)
        buffer.put(MAGIC_BYTE_1)
        buffer.put(PROTOCOL_VERSION)
        buffer.put(FLAG_AUDIO_PCM)
        buffer.putInt(sequence)
        buffer.putLong(timestampMicros)
        buffer.putInt(sampleRate)
        buffer.put(channels.toByte())
        buffer.put(frameDurationMs.coerceIn(1, 100).toByte())
        buffer.put(pcmPayload)
        return packet
    }

    fun encodeControlPacket(
        flags: Byte,
        sequence: Int,
        timestampMicros: Long,
    ): ByteArray {
        val packet = ByteArray(HEADER_SIZE)
        val buffer = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MAGIC_BYTE_0)
        buffer.put(MAGIC_BYTE_1)
        buffer.put(PROTOCOL_VERSION)
        buffer.put(flags)
        buffer.putInt(sequence)
        buffer.putLong(timestampMicros)
        buffer.putInt(SAMPLE_RATE)
        buffer.put(CHANNELS.toByte())
        buffer.put(0.toByte())
        return packet
    }

    fun decodePacket(
        data: ByteArray,
        length: Int,
        fallbackSequence: Int,
    ): DecodedPacket? {
        if (length <= 0) return null

        val hasHeader =
            length >= HEADER_SIZE &&
                data[0] == MAGIC_BYTE_0 &&
                data[1] == MAGIC_BYTE_1 &&
                data[2] == PROTOCOL_VERSION

        if (hasHeader) {
            val buffer = ByteBuffer.wrap(data, 0, length).order(ByteOrder.BIG_ENDIAN)
            buffer.position(3)
            val flags = buffer.get()
            val sequence = buffer.int
            val timestampMicros = buffer.long
            val sampleRate = buffer.int.takeIf { it in 8000..192000 } ?: SAMPLE_RATE
            val channels = buffer.get().toInt().and(0xFF).takeIf { it in 1..2 } ?: CHANNELS
            val frameDurationMs = buffer.get().toInt().and(0xFF).coerceAtLeast(1)
            val payloadSize = length - HEADER_SIZE
            val payload = ByteArray(payloadSize)
            if (payloadSize > 0) {
                System.arraycopy(data, HEADER_SIZE, payload, 0, payloadSize)
            }
            return DecodedPacket(
                flags = flags,
                sequence = sequence,
                timestampMicros = timestampMicros,
                sampleRate = sampleRate,
                channels = channels,
                frameDurationMs = frameDurationMs,
                pcmPayload = payload,
            )
        }

        // Raw 16-bit stereo PCM fallback (allows direct ffmpeg/desktop UDP PCM piping)
        val alignedLen = length - (length % BYTES_PER_FRAME)
        if (alignedLen <= 0) return null
        val payload = ByteArray(alignedLen)
        System.arraycopy(data, 0, payload, 0, alignedLen)
        val durationMs = (alignedLen / BYTES_PER_MS).coerceAtLeast(1)
        return DecodedPacket(
            flags = FLAG_AUDIO_PCM,
            sequence = fallbackSequence,
            timestampMicros = System.nanoTime() / 1_000L,
            sampleRate = SAMPLE_RATE,
            channels = CHANNELS,
            frameDurationMs = durationMs,
            pcmPayload = payload,
        )
    }

    fun computeRmsLevel(pcmBytes: ByteArray): Float {
        if (pcmBytes.size < 2) return 0f
        var sumSquares = 0.0
        val sampleCount = pcmBytes.size / 2
        var i = 0
        while (i + 1 < pcmBytes.size) {
            val low = pcmBytes[i].toInt() and 0xFF
            val high = pcmBytes[i + 1].toInt()
            val sample = ((high shl 8) or low).toShort().toDouble() / 32768.0
            sumSquares += sample * sample
            i += 2
        }
        val rms = sqrt(sumSquares / sampleCount.coerceAtLeast(1))
        return (rms * 2.4).toFloat().coerceIn(0f, 1f)
    }

    fun extractWaveformBars(pcmBytes: ByteArray, barCount: Int = 32): List<Float> {
        if (pcmBytes.size < 4 || barCount <= 0) return List(barCount.coerceAtLeast(1)) { 0f }
        val totalSamples = pcmBytes.size / 2
        val step = (totalSamples / barCount).coerceAtLeast(1)
        return List(barCount) { bar ->
            val startSample = bar * step
            val endSample = ((bar + 1) * step).coerceAtMost(totalSamples)
            var peak = 0f
            for (s in startSample until endSample) {
                val idx = s * 2
                if (idx + 1 < pcmBytes.size) {
                    val low = pcmBytes[idx].toInt() and 0xFF
                    val high = pcmBytes[idx + 1].toInt()
                    val sample = abs(((high shl 8) or low).toShort().toFloat() / 32768f)
                    if (sample > peak) peak = sample
                }
            }
            (peak * 1.4f).coerceIn(0.04f, 1f)
        }
    }
}
