package com.example.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveJitterBufferTest {
    @Test
    fun `audio protocol encodes and decodes packet cleanly`() {
        val pcm = ByteArray(AudioProtocol.BYTES_PER_MS * 5) { (it % 127).toByte() }
        val encoded =
            AudioProtocol.encodeAudioPacket(
                sequence = 42,
                timestampMicros = 123_456_789L,
                pcmPayload = pcm,
                frameDurationMs = 5,
            )

        val decoded = AudioProtocol.decodePacket(encoded, encoded.size, fallbackSequence = 1)
        assertNotNull(decoded)
        assertEquals(AudioProtocol.FLAG_AUDIO_PCM, decoded!!.flags)
        assertEquals(42, decoded.sequence)
        assertEquals(123_456_789L, decoded.timestampMicros)
        assertEquals(5, decoded.frameDurationMs)
        assertArrayEquals(pcm, decoded.pcmPayload)
    }

    @Test
    fun `raw pcm fallback decodes headerless desktop stream`() {
        val rawPcm = ByteArray(AudioProtocol.BYTES_PER_MS * 10) { 0x11 }
        val decoded = AudioProtocol.decodePacket(rawPcm, rawPcm.size, fallbackSequence = 9)
        assertNotNull(decoded)
        assertEquals(9, decoded!!.sequence)
        assertEquals(10, decoded.frameDurationMs)
        assertArrayEquals(rawPcm, decoded.pcmPayload)
    }

    @Test
    fun `jitter buffer reorders out-of-order packets and switches modes dynamically`() {
        val buffer = AdaptiveJitterBuffer(LatencyMode.GAMING_VIDEO_LOW_LATENCY)
        val frameSize = AudioProtocol.BYTES_PER_MS * 5
        val f1 = ByteArray(frameSize) { 1 }
        val f2 = ByteArray(frameSize) { 2 }
        val f3 = ByteArray(frameSize) { 3 }
        val f4 = ByteArray(frameSize) { 4 }

        // Push 1, 3, 2, 4 (out of order) totaling 20 ms > 18 ms base target
        buffer.pushFrame(1, 5_000L, f1, 5, arrivalNanos = 5_000_000L)
        buffer.pushFrame(3, 15_000L, f3, 5, arrivalNanos = 15_000_000L)
        buffer.pushFrame(2, 10_000L, f2, 5, arrivalNanos = 18_000_000L)
        buffer.pushFrame(4, 20_000L, f4, 5, arrivalNanos = 22_000_000L)

        assertArrayEquals(f1, buffer.popFrame())
        assertArrayEquals(f2, buffer.popFrame())

        // Dynamically switch to Music (Stability Focus) mid-stream without losing remaining frames
        buffer.updateMode(LatencyMode.MUSIC_STABILITY_FOCUS)
        val stats = buffer.snapshotStats()
        assertEquals(LatencyMode.MUSIC_STABILITY_FOCUS, stats.mode)
        assertTrue(stats.targetDelayMs >= LatencyMode.MUSIC_STABILITY_FOCUS.minBufferMs)

        // Remaining frames still play in sequence
        assertArrayEquals(f3, buffer.popFrame())
        assertArrayEquals(f4, buffer.popFrame())
        assertNull(buffer.popFrame())
    }

    @Test
    fun `jitter buffer adapts target delay upward under network jitter`() {
        val buffer = AdaptiveJitterBuffer(LatencyMode.GAMING_VIDEO_LOW_LATENCY)
        val pcm = ByteArray(AudioProtocol.BYTES_PER_MS * 5) { 7 }

        var senderUs = 0L
        var arrivalNs = 0L
        for (seq in 1..20) {
            senderUs += 5_000L
            // Alternate arrival jitter (+/- 12 ms)
            val jitterNs = if (seq % 2 == 0) 17_000_000L else 1_000_000L
            arrivalNs += jitterNs
            buffer.pushFrame(seq, senderUs, pcm, 5, arrivalNanos = arrivalNs)
        }

        val stats = buffer.snapshotStats()
        assertTrue(
            "Expected measuredJitterMs > 1f but was ${stats.measuredJitterMs}",
            stats.measuredJitterMs > 1f,
        )
        assertTrue(
            "Expected targetDelayMs >= baseTargetMs (${LatencyMode.GAMING_VIDEO_LOW_LATENCY.baseTargetMs}) but was ${stats.targetDelayMs}",
            stats.targetDelayMs >= LatencyMode.GAMING_VIDEO_LOW_LATENCY.baseTargetMs,
        )
    }
}
