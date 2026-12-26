package com.limelight.binding.video

import io.github.magalz.borealis.stream.DecodeTimeCounts
import io.github.magalz.borealis.stream.DecodeTimeTracker

// BOREALIS: pairs outputs with inputs by timestamp (stream.perf)

/** The tracker of the frames in the decoder, and its lock. */
internal class DecodeTimings {
    // BOREALIS: input timestamps of the frames in the decoder, guarded by its own monitor
    // (stream.perf)
    private val decodeTimeTracker = DecodeTimeTracker()

    // BOREALIS: the tracker is not thread-safe, and the input and the output run on different
    // threads (stream.perf)
    fun drainDecodeWindow(): DecodeTimeCounts { // BOREALIS: stream.perf
        return synchronized(decodeTimeTracker) { // BOREALIS: stream.perf
            decodeTimeTracker.drainWindow()
        }
    }

    fun matchOutput(presentationTimeUs: Long): Long { // BOREALIS: stream.perf
        return synchronized(decodeTimeTracker) { // BOREALIS: stream.perf
            decodeTimeTracker.onOutput(presentationTimeUs, System.nanoTime())
        }
    }

    fun clear() {
        synchronized(decodeTimeTracker) { decodeTimeTracker.clear() }
    }

    fun onInput(timestampUs: Long) {
        synchronized(decodeTimeTracker) {
            decodeTimeTracker.onInput(timestampUs, System.nanoTime())
        }
    }
}
