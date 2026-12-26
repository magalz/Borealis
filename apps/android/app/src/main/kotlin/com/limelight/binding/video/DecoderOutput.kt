package com.limelight.binding.video

import android.media.MediaCodec
import android.media.MediaFormat
import com.limelight.LimeLog
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.host.video.FirstFrameSignal
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import java.util.concurrent.LinkedBlockingQueue

private const val OUTPUT_BUFFER_QUEUE_LIMIT = 2
private const val OUTPUT_BUFFER_TIMEOUT_US = 50000L

// Within 80% of the next frame, in nanoseconds of a second.
private const val FRAME_DUE_NUMERATOR_NS = 800000000

/** The decoded frames on their way to the screen. */
internal class DecoderOutput(
    private val prefs: PreferenceConfiguration,
    private val stats: VideoStatsWindows,
    private val decodeTimings: DecodeTimings,
    private val firstFrameSignal: FirstFrameSignal,
    private val decoder: () -> MediaCodec,
    private val handleDecoderException: (IllegalStateException) -> Boolean,
) {
    private val outputBufferQueue = LinkedBlockingQueue<Int>()
    private var lastRenderedFrameTimeNanos = 0L

    var outputFormat: MediaFormat? = null
        private set

    var numFramesOut = 0
        private set

    // One pass: try to output a frame. Answers false when the thread must end.
    fun processOutput(info: MediaCodec.BufferInfo): Boolean {
        val outIndex = decoder().dequeueOutputBuffer(info, OUTPUT_BUFFER_TIMEOUT_US)
        if (outIndex >= 0) {
            return handleOutputFrame(outIndex, info)
        } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            // INFO_TRY_AGAIN_LATER and any other negative index need nothing.
            LimeLog.info("Output format changed")
            outputFormat = decoder().outputFormat
            LimeLog.info("New output format: $outputFormat")
        }
        return true
    }

    // The frame in [outIndex] is out, and [info] describes it. Answers false when the thread must
    // end.
    private fun handleOutputFrame(outIndex: Int, info: MediaCodec.BufferInfo): Boolean {
        var presentationTimeUs = info.presentationTimeUs
        // BOREALIS: stream.perf
        var matchedDecodeUs = decodeTimings.matchOutput(presentationTimeUs)
        var lastIndex = outIndex

        numFramesOut++

        // Render the latest frame now if frame pacing isn't in balanced mode
        if (prefs.framePacing != PreferenceConfiguration.FRAME_PACING_BALANCED) {
            // Get the last output buffer in the queue
            while (true) {
                val nextIndex = decoder().dequeueOutputBuffer(info, 0)
                if (nextIndex < 0) {
                    break
                }
                decoder().releaseOutputBuffer(lastIndex, false)

                numFramesOut++

                lastIndex = nextIndex
                presentationTimeUs = info.presentationTimeUs
                // BOREALIS: stream.perf
                matchedDecodeUs = decodeTimings.matchOutput(presentationTimeUs)
            }

            showNewestFrame(lastIndex)
        } else if (!queueForFramePacing(lastIndex)) {
            return false
        }

        stats.addDecodeTime(matchedDecodeUs, presentationTimeUs)
        return true
    }

    private fun showNewestFrame(lastIndex: Int) {
        if (
            prefs.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                prefs.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS
        ) {
            // In max smoothness or cap FPS mode, we want to never drop frames. Use a PTS that will
            // cause this frame to never be dropped
            decoder().releaseOutputBuffer(lastIndex, 0L)
        } else {
            // Use a PTS that will cause this frame to be dropped if another comes in within the
            // same V-sync period
            decoder().releaseOutputBuffer(lastIndex, System.nanoTime())
        }

        stats.countRendered()
        // BOREALIS: first-frame signal
        firstFrameSignal.frameRendered()
    }

    // For the balanced frame pacing case, the Choreographer callback will handle rendering. We just
    // put all frames into the output buffer queue and let it handle things. Answers false when the
    // thread was interrupted while it took the oldest buffer, and must end.
    private fun queueForFramePacing(lastIndex: Int): Boolean {
        // Discard the oldest buffer if we've exceeded our limit.
        //
        // NB: We have to do this on the producer side because the consumer may not run for a while
        // (if there is a huge mismatch between stream FPS and display refresh rate).
        if (outputBufferQueue.size == OUTPUT_BUFFER_QUEUE_LIMIT) {
            try {
                decoder().releaseOutputBuffer(outputBufferQueue.take(), false)
            } catch (e: InterruptedException) {
                // We're shutting down, so we can just drop this buffer on the floor and it will be
                // reclaimed when the codec is released.
                return false
            }
        }

        // Add this buffer
        outputBufferQueue.add(lastIndex)
        return true
    }

    fun releaseDueFrame(frameTime: Long, refreshRate: Int) {
        // Don't render unless a new frame is due. This prevents microstutter when streaming
        // at a frame rate that doesn't match the display (such as 60 FPS on 120 Hz).
        val actualFrameTimeDeltaNs = frameTime - lastRenderedFrameTimeNanos
        val expectedFrameTimeDeltaNs = (FRAME_DUE_NUMERATOR_NS / refreshRate).toLong()
        if (actualFrameTimeDeltaNs >= expectedFrameTimeDeltaNs) {
            // Render up to one frame when in frame pacing mode.
            //
            // NB: Since the queue limit is 2, we won't starve the decoder of output buffers
            // by holding onto them for too long. This also ensures we will have that 1 extra
            // frame of buffer to smooth over network/rendering jitter.
            val nextOutputBuffer = outputBufferQueue.poll()
            if (nextOutputBuffer != null) {
                try {
                    decoder().releaseOutputBuffer(nextOutputBuffer, frameTime)

                    lastRenderedFrameTimeNanos = frameTime
                    stats.countRendered()
                    // BOREALIS: first-frame signal
                    firstFrameSignal.frameRendered()
                } catch (ignored: IllegalStateException) {
                    try {
                        // Try to avoid leaking the output buffer by releasing it without rendering
                        decoder().releaseOutputBuffer(nextOutputBuffer, false)
                    } catch (e: IllegalStateException) {
                        // This will leak nextOutputBuffer, but there's really nothing else we can
                        // do
                        BorealisLog.log(
                            LogLevel.DEBUG,
                            LogTag.VIDEO,
                            "Could not release an output buffer, it is leaked",
                            throwable = e,
                        )
                        handleDecoderException(e)
                    }
                }
            }
        }
    }

    fun dropBuffers() {
        outputBufferQueue.clear()
    }
}
