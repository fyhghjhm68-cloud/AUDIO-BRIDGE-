package com.example.audio

import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Thread-safe adaptive jitter buffer supporting both receiver playback buffering
 * and dynamic sender packet pacing.
 *
 * Implements RFC 3550 exponential moving average jitter estimation and adjusts
 * target buffer depth dynamically inside the active [LatencyMode] bounds without
 * interrupting live streaming when the user switches modes.
 */
class AdaptiveJitterBuffer(
    initialMode: LatencyMode = LatencyMode.GAMING_VIDEO_LOW_LATENCY,
) {
    private data class BufferedFrame(
        val sequence: Int,
        val pcmData: ByteArray,
        val durationMs: Int,
    )

    private val lock = Any()
    private val queue = TreeMap<Int, BufferedFrame>()

    private var mode: LatencyMode = initialMode
    private var targetDelayMs: Int = initialMode.baseTargetMs
    private var measuredJitterMs: Float = 0f

    private var lastSenderTimestampMicros: Long? = null
    private var lastArrivalNanos: Long? = null
    private var nextExpectedSequence: Int? = null

    private var bufferedDurationMs: Int = 0
    private var isPriming: Boolean = true
    private var packetsSinceAdapt: Int = 0
    private var stableWindows: Int = 0

    private var packetsReceived: Long = 0L
    private var packetsSent: Long = 0L
    private var packetsLost: Long = 0L
    private var underruns: Long = 0L
    private var overflows: Long = 0L

    fun getMode(): LatencyMode = synchronized(lock) { mode }

    /**
     * Dynamically updates latency mode during active streaming without clearing
     * valid queued frames, only trimming excess tail frames if switching from
     * Music Stability down to Gaming/Video Low Latency.
     */
    fun updateMode(newMode: LatencyMode) {
        synchronized(lock) {
            if (mode == newMode) return
            mode = newMode
            targetDelayMs = targetDelayMs.coerceIn(newMode.minBufferMs, newMode.maxBufferMs)
            // If switching to Low Latency, converge immediately toward base target
            if (newMode == LatencyMode.GAMING_VIDEO_LOW_LATENCY) {
                targetDelayMs =
                    (newMode.baseTargetMs + (measuredJitterMs * 2f).roundToInt())
                        .coerceIn(newMode.minBufferMs, newMode.maxBufferMs)
            } else {
                targetDelayMs =
                    maxOf(targetDelayMs, newMode.baseTargetMs)
                        .coerceIn(newMode.minBufferMs, newMode.maxBufferMs)
            }
            trimOverflowLocked()
        }
    }

    /**
     * Enqueues a received PCM audio frame and updates inter-arrival jitter & adaptive target delay.
     */
    fun pushFrame(
        sequence: Int,
        senderTimestampMicros: Long,
        pcmData: ByteArray,
        durationMs: Int = (pcmData.size / AudioProtocol.BYTES_PER_MS).coerceAtLeast(1),
        arrivalNanos: Long = System.nanoTime(),
    ) {
        if (pcmData.isEmpty()) return
        synchronized(lock) {
            packetsReceived++

            // RFC 3550 inter-arrival jitter calculation
            val prevArrival = lastArrivalNanos
            val prevSender = lastSenderTimestampMicros
            if (prevArrival != null && prevSender != null && senderTimestampMicros > 0L) {
                val arrivalDeltaMs = (arrivalNanos - prevArrival) / 1_000_000f
                val senderDeltaMs = (senderTimestampMicros - prevSender) / 1_000f
                val transitDiffMs = abs(arrivalDeltaMs - senderDeltaMs).coerceAtMost(250f)
                measuredJitterMs += (transitDiffMs - measuredJitterMs) / 16f
            }
            lastArrivalNanos = arrivalNanos
            if (senderTimestampMicros > 0L) {
                lastSenderTimestampMicros = senderTimestampMicros
            }

            // Initialize sequence tracking on first packet or large jump (stream restart)
            val expected = nextExpectedSequence
            if (expected == null || abs(sequence - expected) > 250) {
                nextExpectedSequence = sequence
                queue.clear()
                bufferedDurationMs = 0
                isPriming = true
            } else if (sequence < expected) {
                // Late packet arrived after its playback slot already passed
                packetsLost++
                return
            }

            if (!queue.containsKey(sequence)) {
                queue[sequence] = BufferedFrame(sequence, pcmData, durationMs)
                bufferedDurationMs += durationMs
            }

            trimOverflowLocked()

            if (isPriming && bufferedDurationMs >= targetDelayMs) {
                isPriming = false
            }

            packetsSinceAdapt++
            if (packetsSinceAdapt >= 12) {
                packetsSinceAdapt = 0
                adaptTargetDelayLocked()
            }
        }
    }

    /**
     * Pops the next sequenced PCM frame for AudioTrack playback.
     * Returns null while priming or waiting for sufficient buffered audio.
     */
    fun popFrame(): ByteArray? {
        synchronized(lock) {
            if (isPriming) {
                if (bufferedDurationMs < targetDelayMs) {
                    return null
                }
                isPriming = false
            }

            val expected = nextExpectedSequence ?: return null
            val exactFrame = queue.remove(expected)
            if (exactFrame != null) {
                bufferedDurationMs = (bufferedDurationMs - exactFrame.durationMs).coerceAtLeast(0)
                nextExpectedSequence = expected + 1
                return exactFrame.pcmData
            }

            // Expected packet missing: check if future packets are waiting
            val nextEntry = queue.firstEntry()
            if (nextEntry != null) {
                val gap = nextEntry.key - expected
                if (gap in 1..3) {
                    // Single/short packet loss concealment (muted micro-frame) so timing stays intact
                    packetsLost++
                    nextExpectedSequence = expected + 1
                    return ByteArray(nextEntry.value.pcmData.size)
                } else {
                    // Larger gap: jump forward to next available frame
                    packetsLost += gap.toLong().coerceAtLeast(1L)
                    queue.remove(nextEntry.key)
                    bufferedDurationMs = (bufferedDurationMs - nextEntry.value.durationMs).coerceAtLeast(0)
                    nextExpectedSequence = nextEntry.key + 1
                    return nextEntry.value.pcmData
                }
            }

            // Queue completely empty -> buffer underrun
            underruns++
            isPriming = true
            // Bump target delay slightly inside current mode bounds to absorb future jitter
            targetDelayMs = (targetDelayMs + 6).coerceIn(mode.minBufferMs, mode.maxBufferMs)
            return null
        }
    }

    /**
     * Used by SenderService to record outgoing packets and compute dynamic frame duration
     * based on the active mode and observed RTT/jitter feedback.
     */
    fun recordSentPacket(observedJitterMs: Float? = null) {
        synchronized(lock) {
            packetsSent++
            if (observedJitterMs != null) {
                measuredJitterMs += (observedJitterMs.coerceIn(0f, 200f) - measuredJitterMs) / 8f
                adaptTargetDelayLocked()
            }
        }
    }

    fun recommendedSenderFrameDurationMs(): Int {
        synchronized(lock) {
            return when (mode) {
                LatencyMode.GAMING_VIDEO_LOW_LATENCY -> {
                    if (measuredJitterMs > 14f) 10 else mode.frameDurationMs
                }
                LatencyMode.MUSIC_STABILITY_FOCUS -> {
                    mode.frameDurationMs
                }
            }
        }
    }

    fun snapshotStats(): JitterBufferStats {
        synchronized(lock) {
            return JitterBufferStats(
                mode = mode,
                targetDelayMs = targetDelayMs,
                currentFillMs = bufferedDurationMs,
                measuredJitterMs = measuredJitterMs,
                packetsReceived = packetsReceived,
                packetsSent = packetsSent,
                packetsLost = packetsLost,
                underruns = underruns,
                overflows = overflows,
                isPriming = isPriming,
            )
        }
    }

    fun reset() {
        synchronized(lock) {
            queue.clear()
            lastSenderTimestampMicros = null
            lastArrivalNanos = null
            nextExpectedSequence = null
            bufferedDurationMs = 0
            isPriming = true
            measuredJitterMs = 0f
            targetDelayMs = mode.baseTargetMs
            packetsSinceAdapt = 0
            stableWindows = 0
            packetsReceived = 0L
            packetsSent = 0L
            packetsLost = 0L
            underruns = 0L
            overflows = 0L
        }
    }

    private fun adaptTargetDelayLocked() {
        val safetyMultiplier =
            when (mode) {
                LatencyMode.GAMING_VIDEO_LOW_LATENCY -> 2.0f
                LatencyMode.MUSIC_STABILITY_FOCUS -> 3.0f
            }
        val desired =
            (mode.baseTargetMs + (measuredJitterMs * safetyMultiplier).roundToInt())
                .coerceIn(mode.minBufferMs, mode.maxBufferMs)

        if (desired > targetDelayMs) {
            // Expand rapidly to avoid underruns
            val step = if (mode == LatencyMode.GAMING_VIDEO_LOW_LATENCY) 4 else 8
            targetDelayMs = minOf(desired, targetDelayMs + step).coerceIn(mode.minBufferMs, mode.maxBufferMs)
            stableWindows = 0
        } else if (desired < targetDelayMs) {
            // Shrink conservatively only after consecutive stable windows
            stableWindows++
            val requiredStable = if (mode == LatencyMode.GAMING_VIDEO_LOW_LATENCY) 2 else 5
            if (stableWindows >= requiredStable) {
                val step = if (mode == LatencyMode.GAMING_VIDEO_LOW_LATENCY) 2 else 3
                targetDelayMs = maxOf(desired, targetDelayMs - step).coerceIn(mode.minBufferMs, mode.maxBufferMs)
                stableWindows = 0
            }
        }
    }

    private fun trimOverflowLocked() {
        val ceilingMs = mode.maxBufferMs + 25
        while (bufferedDurationMs > ceilingMs && queue.isNotEmpty()) {
            val oldest = queue.pollFirstEntry() ?: break
            bufferedDurationMs = (bufferedDurationMs - oldest.value.durationMs).coerceAtLeast(0)
            nextExpectedSequence = oldest.key + 1
            overflows++
        }
    }
}
