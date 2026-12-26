package com.limelight.binding.video

import android.os.SystemClock
import com.limelight.LimeLog
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.stream.DecodeTimeLog
import io.github.magalz.borealis.stream.DecodeTimeTracker
import io.github.magalz.borealis.stream.PerfSnapshotSink
import io.github.magalz.borealis.stream.PerfSnapshots
import io.github.magalz.borealis.stream.PerfWindow

// BOREALIS: logs what the decoder did per window (stream.perf)
// BOREALIS: structured performance numbers (stream.perf)

private const val STATS_WINDOW_MS = 1000
private const val HALF_MILLI_US = 500
private const val MAX_DECODE_TIME_US = 1000000L

/** The three windows of statistics, and the snapshot of them for the overlay. */
internal class VideoStatsWindows(
    private val decodeTimings: DecodeTimings,
    private val decoderName: () -> String?,
) {
    // BOREALIS: the in-game overlay asks for structured numbers at runtime, whatever the preference
    // says (stream.perf)
    @Volatile var perfEnabled = false
    @Volatile var perfSink: PerfSnapshotSink? = null
    // BOREALIS: the audio delay for the overlay, asked when a snapshot is built; the stream
    // activity sets the source of its audio renderer (stream.perf)
    @Volatile var audioDelaySource: () -> Int? = { null }
    private var audioDelayFailureLogged = false

    private val activeWindowVideoStats = VideoStats()
    private val lastWindowVideoStats = VideoStats()
    val globalVideoStats = VideoStats()

    private var gotFrameNumber = false
    private var lastFrameNumber = 0

    // BOREALIS: the source belongs to the stream activity and runs on the native video submit
    // thread: one that throws has no delay to show, and its failure is logged once, not thrown into
    // the JNI callback (stream.perf)
    @Suppress("TooGenericExceptionCaught")
    private fun audioDelayOrNull(): Int? =
        try {
            audioDelaySource()
        } catch (e: Exception) {
            if (!audioDelayFailureLogged) {
                audioDelayFailureLogged = true
                LimeLog.warning("The audio delay source failed, the overlay has no audio delay: $e")
            }
            null
        }

    // BOREALIS: builds the snapshot of the last two windows, the same numbers the text overlay
    // shows (stream.perf)
    private fun pushPerfSnapshot() {
        val sink = perfSink ?: return
        val lastTwo = VideoStats()
        lastTwo.add(lastWindowVideoStats)
        lastTwo.add(activeWindowVideoStats)
        val elapsedMs = SystemClock.uptimeMillis() - lastTwo.measurementStartTimestamp
        sink.onPerf(
            PerfSnapshots.from(
                PerfWindow(
                    lastTwo.totalFrames,
                    lastTwo.totalFramesReceived,
                    lastTwo.totalFramesRendered,
                    lastTwo.framesLost,
                    lastTwo.decoderTimeUs, // BOREALIS: stream.perf
                    lastTwo.framesWithHostProcessingLatency,
                    lastTwo.minHostProcessingLatency.code,
                    lastTwo.maxHostProcessingLatency.code,
                    lastTwo.totalHostProcessingLatency,
                    lastTwo.totalBytes,
                    elapsedMs,
                ),
                MoonBridge.getEstimatedRttInfo(),
                audioDelayOrNull(),
            )
        )
    }

    fun countRendered() {
        activeWindowVideoStats.totalFramesRendered++
    }

    // Add delta time to the totals (excluding probable outliers)
    // BOREALIS: stream.perf: from the queue time when the output matched an input, else from the
    // timestamp as before
    fun addDecodeTime(matchedDecodeUs: Long, presentationTimeUs: Long) {
        val decodeUs = // BOREALIS: stream.perf
            if (matchedDecodeUs != DecodeTimeTracker.NO_MATCH) {
                matchedDecodeUs
            } else {
                (SystemClock.uptimeMillis() - (presentationTimeUs / MICROS_PER_MILLI)) *
                    MICROS_PER_MILLI
            }
        // BOREALIS: stream.perf
        if (decodeUs >= 0 && decodeUs < MAX_DECODE_TIME_US) {
            // BOREALIS: stream.perf
            val delta = (decodeUs + HALF_MILLI_US) / MICROS_PER_MILLI
            // BOREALIS: stream.perf
            activeWindowVideoStats.decoderTimeUs += decodeUs
            activeWindowVideoStats.decoderTimeMs += delta
            activeWindowVideoStats.totalTimeMs += delta
        }
    }

    fun countLoss(frameNumber: Int) {
        if (!gotFrameNumber) {
            // The first frame, whatever its number (it may be 0), starts the first window
            activeWindowVideoStats.measurementStartTimestamp = SystemClock.uptimeMillis()
            gotFrameNumber = true
        } else if (frameNumber != lastFrameNumber && frameNumber != lastFrameNumber + 1) {
            // We can receive the same "frame" multiple times if it's an IDR frame.
            // In that case, each frame start NALU is submitted independently.
            activeWindowVideoStats.framesLost += frameNumber - lastFrameNumber - 1
            activeWindowVideoStats.totalFrames += frameNumber - lastFrameNumber - 1
            activeWindowVideoStats.frameLossEvents++
        }
    }

    fun isNewFrame(frameNumber: Int): Boolean = lastFrameNumber != frameNumber

    fun countBytes(frameNumber: Int, length: Int) {
        lastFrameNumber = frameNumber
        // BOREALIS: stream.perf
        activeWindowVideoStats.totalBytes += length

        // Flip stats windows roughly every second
        if (
            SystemClock.uptimeMillis() >=
                activeWindowVideoStats.measurementStartTimestamp + STATS_WINDOW_MS
        ) {
            if (perfEnabled) {
                // BOREALIS: stream.perf
                pushPerfSnapshot()
            }
            // BOREALIS: stream.perf
            DecodeTimeLog.window(decoderName(), decodeTimings.drainDecodeWindow())

            globalVideoStats.add(activeWindowVideoStats)
            lastWindowVideoStats.copy(activeWindowVideoStats)
            activeWindowVideoStats.clear()
            activeWindowVideoStats.measurementStartTimestamp = SystemClock.uptimeMillis()
        }
    }

    /** Counts the host latency, the received frame and the receive time of one decode unit. */
    fun countHostLatency(latency: Char, receiveTimeUs: Long, enqueueTimeUs: Long) {
        if (latency.code != 0) {
            if (activeWindowVideoStats.minHostProcessingLatency.code != 0) {
                activeWindowVideoStats.minHostProcessingLatency =
                    minOf(
                            activeWindowVideoStats.minHostProcessingLatency.code,
                            latency.code,
                        )
                        .toChar()
            } else {
                activeWindowVideoStats.minHostProcessingLatency = latency
            }
            activeWindowVideoStats.framesWithHostProcessingLatency += 1
        }
        activeWindowVideoStats.maxHostProcessingLatency =
            maxOf(
                    activeWindowVideoStats.maxHostProcessingLatency.code,
                    latency.code,
                )
                .toChar()
        activeWindowVideoStats.totalHostProcessingLatency += latency.code

        activeWindowVideoStats.totalFramesReceived++
        activeWindowVideoStats.totalFrames++

        // Count time from first packet received to enqueue time as receive time
        // We will count DU queue time as part of decoding, because it is directly
        // caused by a slow decoder.
        activeWindowVideoStats.totalTimeMs += (enqueueTimeUs - receiveTimeUs) / MICROS_PER_MILLI
    }

    fun getAverageEndToEndLatency(): Int {
        if (globalVideoStats.totalFramesReceived == 0) {
            return 0
        }
        return (globalVideoStats.totalTimeMs / globalVideoStats.totalFramesReceived).toInt()
    }

    fun getAverageDecoderLatency(): Int {
        if (globalVideoStats.totalFramesReceived == 0) {
            return 0
        }
        return (globalVideoStats.decoderTimeMs / globalVideoStats.totalFramesReceived).toInt()
    }
}
