package com.limelight.binding.video

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.stream.DecodeTimeTracker
import io.github.magalz.borealis.stream.PerfSnapshot
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Test
import org.robolectric.util.ReflectionHelpers

/**
 * Characterizes how the threads of the renderer share the tracker of the frames in the decoder:
 * each call of the tracker waits for its monitor and reads the clock only once it has it, and an
 * input is recorded before its frame is queued. The call of a recovery is in
 * [RendererRecoveryTest].
 */
class RendererDecodeTrackerTest : RendererTestBase() {
    private val snapshots = CopyOnWriteArrayList<PerfSnapshot>()

    /** A renderer for H.264 whose overlay feed collects into [snapshots]. */
    private fun counting(): MediaCodecDecoderRenderer {
        install(codec("vendor.test.avc.decoder") { mime = "video/avc" })
        val renderer = renderer()
        assertThat(renderer.prepare(MoonBridge.VIDEO_FORMAT_H264)).isEqualTo(0)
        renderer.setPerfEnabled(true)
        renderer.setPerfSink { snapshots += it }
        return renderer
    }

    private fun MediaCodecDecoderRenderer.tracker(): DecodeTimeTracker =
        readMember("decodeTimeTracker")

    @Test
    fun `an input is recorded before its frame is queued, at a time read under the lock`() {
        val renderer = counting()
        val tracker = renderer.tracker()
        var releasedAt = 0L

        callWhileHolding(tracker, { renderer.submit(pFrame(1)) }) {
            assertThat(events<CodecEvent.Queued>()).isEmpty()
            releasedAt = System.nanoTime()
        }

        val pts = events<CodecEvent.Queued>().single().ptsUs
        val decodeUs = synchronized(tracker) { tracker.onOutput(pts, releasedAt) }
        assertThat(decodeUs).isNotEqualTo(DecodeTimeTracker.NO_MATCH)
        // The queue time is not before this thread gave the tracker back.
        assertThat(decodeUs).isAtMost(0)
    }

    @Test
    fun `an output is matched under the lock of the tracker, at a time read under it`() {
        val renderer = counting()
        // The start of the thread and its first pass, which finds the change of the output format,
        // come before the frame is queued: they are no part of the decode time.
        renderer.beginStepped()
        ShadowRecordingVideoCodec.stepOutput()
        ShadowRecordingVideoCodec.awaitParked()
        assertThat(log.lines()).contains("INFO: Output format changed")
        assertThat(renderer.submit(pFrame(1))).isEqualTo(MoonBridge.DR_OK)
        val queuedBy = System.nanoTime()
        val rendererThread = checkNotNull(threadNamed(RENDERER_THREAD_NAME))
        val tracker = renderer.tracker()
        var releasedAt = 0L

        synchronized(tracker) {
            ShadowRecordingVideoCodec.stepOutput()
            await("the renderer thread to stop at the tracker") {
                isBlockedOn(rendererThread, tracker) || events<CodecEvent.Output>().isNotEmpty()
            }
            // A clock read before the lock was given back is at least this much too early.
            Thread.sleep(CLOCK_GAP_MS)
            assertThat(events<CodecEvent.Output>()).isEmpty()
            releasedAt = System.nanoTime()
        }
        ShadowRecordingVideoCodec.awaitParked()
        advanceClock(1_000)
        renderer.submit(pFrame(2))

        // The time runs from the queue to a moment after this thread gave the tracker back.
        val atLeastMs = (releasedAt - queuedBy) / NANOS_PER_MS
        assertThat(checkNotNull(snapshots.single().decodeMs)).isAtLeast(atLeastMs - 1f)
    }

    @Test
    fun `a window that closes takes the counts of the tracker under its lock, then is added up`() {
        val renderer = counting()
        renderer.submit(pFrame(1))
        advanceClock(1_000)
        val global = renderer.readMember<Any>("globalVideoStats")
        fun received() = ReflectionHelpers.getField<Int>(global, "totalFramesReceived")

        // A parameter set closes the window and is held, with no call of the tracker of its own.
        callWhileHolding(renderer.tracker(), { renderer.submit(h264Pps(2)) }) {
            assertThat(snapshots).hasSize(1)
            assertThat(received()).isEqualTo(0)
        }

        assertThat(received()).isEqualTo(1)
    }

    private companion object {
        const val CLOCK_GAP_MS = 50L
        const val NANOS_PER_MS = 1_000_000L
    }
}
