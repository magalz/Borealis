package com.limelight.binding.video

import android.media.MediaCodec
import android.os.Build
import android.view.Display
import androidx.core.content.ContextCompat
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.stream.PerfSnapshot
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLog
import org.robolectric.util.ReflectionHelpers

/**
 * Characterizes what the renderer does with the frames the codec has decoded: which of them it
 * shows, which it drops, and when, for each frame pacing mode. The fake codec turns every queued
 * input into an output at once, so frames queued before `start` are all waiting when the renderer
 * thread begins.
 */
class RendererOutputTest : RendererTestBase() {
    private val snapshots = CopyOnWriteArrayList<PerfSnapshot>()
    private val frameSignals = AtomicInteger()

    /** A renderer set up for H.264 with the frame pacing [pacing] and [frames] frames queued. */
    private fun withFrames(
        pacing: Int,
        frames: Int,
        fps: Int = 60,
    ): MediaCodecDecoderRenderer {
        install(codec("vendor.test.avc.decoder") { mime = "video/avc" })
        val renderer = renderer(prefs { framePacing = pacing })
        assertThat(renderer.prepare(MoonBridge.VIDEO_FORMAT_H264, fps = fps)).isEqualTo(0)
        renderer.firstFrameSignal.listener = Runnable { frameSignals.incrementAndGet() }
        renderer.setPerfEnabled(true)
        renderer.setPerfSink { snapshots += it }
        for (number in 1..frames) assertThat(renderer.submit(pFrame(number))).isEqualTo(0)
        return renderer
    }

    private fun outputs() = events<CodecEvent.Output>()

    private fun queuedIndexes() = events<CodecEvent.Queued>().map { it.index }

    /** Waits until the renderer thread has released [count] frames and is waiting for more. */
    private fun awaitReleases(count: Int) {
        await("$count releases") { outputs().size >= count }
        val polls = ShadowRecordingVideoCodec.dequeueOutputCalls.get()
        await("the renderer thread to ask for more") {
            ShadowRecordingVideoCodec.dequeueOutputCalls.get() > polls
        }
    }

    // The frame pacing modes that show the newest frame

    @Test
    fun `with minimum latency only the newest waiting frame is shown and the older ones are dropped`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 3)

        renderer.begin()
        awaitReleases(3)

        val (first, second, third) = outputs()
        assertThat(first.render).isFalse()
        assertThat(first.index).isEqualTo(queuedIndexes()[0])
        assertThat(second.render).isFalse()
        assertThat(second.index).isEqualTo(queuedIndexes()[1])
        // The newest is shown at the time the thread took it, so that a newer one may replace it.
        assertThat(third.index).isEqualTo(queuedIndexes()[2])
        assertThat(third.render).isNull()
        assertThat(third.atNs).isGreaterThan(0L)
    }

    @Test
    fun `with capped frame rate or maximum smoothness no frame is ever dropped by the display`() {
        for (pacing in
            listOf(
                PreferenceConfiguration.FRAME_PACING_CAP_FPS,
                PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS,
            )) {
            ShadowRecordingVideoCodec.forgetEverything()
            val renderer = withFrames(pacing, frames = 2)

            renderer.begin()
            awaitReleases(2)

            val (older, newest) = outputs()
            assertThat(older.render).isFalse()
            assertThat(newest.atNs).isEqualTo(0L)
            renderer.stop()
        }
    }

    @Test
    fun `a single waiting frame is shown and nothing is dropped`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 1)

        renderer.begin()
        awaitReleases(1)

        assertThat(outputs()).hasSize(1)
        assertThat(outputs().single().atNs).isGreaterThan(0L)
    }

    @Test
    fun `the renderer counts the frames it shows, not the frames it drops`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 3)
        renderer.begin()
        awaitReleases(3)
        advanceClock(1_000)

        renderer.submit(pFrame(4))

        val snapshot = snapshots.single()
        assertThat(snapshot.receivedFps).isEqualTo(3f)
        assertThat(snapshot.renderedFps).isEqualTo(1f)
    }

    @Test
    fun `the first frame signal is raised once, when the first frame is shown`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 1)
        assertThat(frameSignals.get()).isEqualTo(0)

        renderer.begin()
        awaitReleases(1)
        renderer.submit(pFrame(2))
        awaitReleases(2)

        assertThat(frameSignals.get()).isEqualTo(1)
    }

    @Test
    fun `the renderer thread logs the change of the output format once`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 1)

        renderer.begin()
        awaitReleases(1)

        assertThat(log.lines().filter { it == "INFO: Output format changed" }).hasSize(1)
        assertThat(log.lines().filter { it.startsWith("INFO: New output format: {") }).hasSize(1)
    }

    @Suppress("DEPRECATION") // The renderer ignores this answer, which is no longer sent.
    @Test
    fun `a codec answer that is neither a frame nor a known change is ignored`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 1)
        // The deprecated "output buffers changed" answer, then the format change.
        ShadowRecordingVideoCodec.answerNextOutputDequeue(MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED)

        renderer.begin()
        awaitReleases(1)

        assertThat(outputs()).hasSize(1)
    }

    // Balanced frame pacing

    private val vsyncOffset: Long
        get() = ContextCompat.getDisplayOrDefault(activity).appVsyncOffsetNanos

    @Test
    fun `balanced pacing keeps the two newest frames and drops the older ones`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 4)

        renderer.begin()
        awaitReleases(2)

        val (first, second) = outputs()
        assertThat(first.render).isFalse()
        assertThat(first.index).isEqualTo(queuedIndexes()[0])
        assertThat(second.render).isFalse()
        assertThat(second.index).isEqualTo(queuedIndexes()[1])
    }

    @Test
    fun `balanced pacing shows one waiting frame for each frame time that is due`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)

        renderer.doFrame(FRAME_TIME)
        renderer.doFrame(FRAME_TIME + DUE)

        val shown = outputs().drop(1)
        assertThat(shown.map { it.index })
            .containsExactly(queuedIndexes()[1], queuedIndexes()[2])
            .inOrder()
        assertThat(shown.map { it.atNs })
            .containsExactly(FRAME_TIME - vsyncOffset, FRAME_TIME + DUE - vsyncOffset)
            .inOrder()
    }

    @Test
    fun `a frame is shown at its frame time less the offset of the app vsync of the display`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)
        setAppVsyncOffset(APP_VSYNC_OFFSET)

        renderer.doFrame(FRAME_TIME)

        assertThat(outputs().last().atNs).isEqualTo(FRAME_TIME - APP_VSYNC_OFFSET)
    }

    // The display is read through the context from Android 11, through the window manager before.
    @Test
    @Config(sdk = [Build.VERSION_CODES.Q, Build.VERSION_CODES.R])
    fun `the offset of the app vsync is taken from the frame time on both sides of Android 11`() {
        val level = RuntimeEnvironment.getApiLevel()
        device(DeviceBuild(sdk = level))
        // A real activity has its display from Android 11; Robolectric's one has to be told.
        if (level >= Build.VERSION_CODES.R) {
            ReflectionHelpers.setField(activity.baseContext, "mIsAssociatedWithDisplay", true)
        }
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)
        setAppVsyncOffset(APP_VSYNC_OFFSET)

        renderer.doFrame(FRAME_TIME)

        assertThat(outputs().last().atNs).isEqualTo(FRAME_TIME - APP_VSYNC_OFFSET)
        // ContextCompat warns when it falls back from the context's own display.
        assertThat(ShadowLog.getLogsForTag("ContextCompat")).isEmpty()
    }

    @Test
    fun `a frame time that comes too soon after the last shown frame shows nothing`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)
        renderer.doFrame(FRAME_TIME)

        renderer.doFrame(FRAME_TIME + DUE - 1)

        assertThat(outputs()).hasSize(2)
    }

    @Test
    fun `a frame time exactly 80 percent of a frame after the last one shows a frame`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)
        renderer.doFrame(FRAME_TIME)

        renderer.doFrame(FRAME_TIME + DUE)

        assertThat(outputs()).hasSize(3)
    }

    @Test
    fun `the due time follows the frame rate of the setup`() {
        val renderer =
            withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3, fps = 120)
        renderer.begin()
        awaitReleases(1)
        renderer.doFrame(FRAME_TIME)

        renderer.doFrame(FRAME_TIME + DUE_AT_120 - 1)
        assertThat(outputs()).hasSize(2)
        renderer.doFrame(FRAME_TIME + DUE_AT_120)

        assertThat(outputs()).hasSize(3)
    }

    @Test
    fun `a frame time with nothing waiting shows nothing and fails nowhere`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 0)
        renderer.begin()

        renderer.doFrame(FRAME_TIME)

        assertThat(outputs()).isEmpty()
    }

    @Test
    fun `a frame time after the renderer was told to stop shows nothing`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)
        renderer.prepareForStop()

        renderer.doFrame(FRAME_TIME)

        assertThat(outputs()).hasSize(1)
    }

    @Test
    fun `a frame shown by a frame time raises the first frame signal and is counted`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)
        assertThat(frameSignals.get()).isEqualTo(0)

        renderer.doFrame(FRAME_TIME)
        renderer.doFrame(FRAME_TIME + DUE)

        assertThat(frameSignals.get()).isEqualTo(1)
        advanceClock(1_000)
        renderer.submit(pFrame(4))
        assertThat(snapshots.single().renderedFps).isEqualTo(2f)
    }

    @Test
    fun `a frame whose release fails is dropped without being shown`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        renderer.begin()
        awaitReleases(1)
        ShadowRecordingVideoCodec.failNext(CodecPoint.RELEASE_OUTPUT) {
            IllegalStateException("surface gone")
        }

        renderer.doFrame(FRAME_TIME)

        val dropped = outputs().last()
        assertThat(dropped.render).isFalse()
        assertThat(dropped.index).isEqualTo(queuedIndexes()[1])
        assertThat(frameSignals.get()).isEqualTo(0)
        // The failed frame did not count as shown, so the next frame time is due at once.
        renderer.doFrame(FRAME_TIME + 1)
        assertThat(outputs().last().index).isEqualTo(queuedIndexes()[2])
        advanceClock(1_000)
        renderer.submit(pFrame(4))
        assertThat(snapshots.single().renderedFps).isEqualTo(1f)
    }

    // One pass of the renderer thread at a time: it waits at the codec until the test steps it. The
    // first pass finds only the change of the output format, and the next takes what is waiting.

    /** Lets the parked renderer thread make one pass, and waits until it is parked again. */
    private fun step() {
        ShadowRecordingVideoCodec.stepOutput()
        ShadowRecordingVideoCodec.awaitParked()
    }

    private fun MediaCodecDecoderRenderer.framesOut() = readMember<Int>("numFramesOut")

    private fun MediaCodecDecoderRenderer.waitingForFrameTime() =
        readMember<LinkedBlockingQueue<Int>>("outputBufferQueue").toList()

    @Test
    fun `a pass counts the frame it takes and each one it takes after it`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 3)
        renderer.beginStepped()
        step()
        assertThat(renderer.framesOut()).isEqualTo(0)

        step()

        assertThat(outputs()).hasSize(3)
        assertThat(renderer.framesOut()).isEqualTo(3)
    }

    @Test
    fun `balanced pacing takes one frame a pass and counts it`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 2)
        renderer.beginStepped()
        step()

        step()
        assertThat(renderer.framesOut()).isEqualTo(1)
        step()

        assertThat(renderer.framesOut()).isEqualTo(2)
        assertThat(outputs()).isEmpty()
    }

    @Test
    fun `balanced pacing drops the oldest waiting frame only when a third one comes`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 4)
        renderer.beginStepped()
        step()

        step()
        step()

        // Two frames wait for their frame times, which is the limit: nothing is dropped yet.
        assertThat(outputs()).isEmpty()
        assertThat(renderer.waitingForFrameTime())
            .containsExactly(queuedIndexes()[0], queuedIndexes()[1])
            .inOrder()
        step()

        // The third frame comes: the oldest is dropped and the new one waits behind the other.
        assertThat(outputs().map { it.index to it.render })
            .containsExactly(queuedIndexes()[0] to false)
        assertThat(renderer.waitingForFrameTime())
            .containsExactly(queuedIndexes()[1], queuedIndexes()[2])
            .inOrder()
        step()

        assertThat(outputs().map { it.index to it.render })
            .containsExactly(queuedIndexes()[0] to false, queuedIndexes()[1] to false)
            .inOrder()
        assertThat(renderer.waitingForFrameTime())
            .containsExactly(queuedIndexes()[2], queuedIndexes()[3])
            .inOrder()
    }

    @Suppress("DEPRECATION") // The renderer ignores this answer, which is no longer sent.
    @Test
    fun `a codec answer that is neither a frame nor a change of the format stores no format`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 1)
        ShadowRecordingVideoCodec.answerNextOutputDequeue(MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED)
        ShadowRecordingVideoCodec.answerNextOutputDequeue(MediaCodec.INFO_TRY_AGAIN_LATER)
        renderer.beginStepped()

        step()
        step()

        assertThat(log.lines()).doesNotContain("INFO: Output format changed")
        assertThat(renderer.readMember<Any?>("outputFormat")).isNull()
        step()
        assertThat(log.lines().filter { it == "INFO: Output format changed" }).hasSize(1)
        assertThat(renderer.readMember<Any?>("outputFormat")).isNotNull()
    }

    @Test
    fun `the frame pacing is read at each frame, also when it changes during the stream`() {
        install(codec("vendor.test.avc.decoder") { mime = "video/avc" })
        val chosen = prefs { framePacing = PreferenceConfiguration.FRAME_PACING_MIN_LATENCY }
        val renderer = renderer(chosen)
        assertThat(renderer.prepare(MoonBridge.VIDEO_FORMAT_H264)).isEqualTo(0)
        renderer.beginStepped()
        step()
        fun decode(pacing: Int, number: Int) {
            chosen.framePacing = pacing
            renderer.submit(pFrame(number))
            step()
        }

        decode(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, 1)
        assertThat(outputs().last().atNs).isGreaterThan(0L)
        decode(PreferenceConfiguration.FRAME_PACING_CAP_FPS, 2)
        assertThat(outputs().last().atNs).isEqualTo(0L)
        decode(PreferenceConfiguration.FRAME_PACING_BALANCED, 3)
        assertThat(outputs()).hasSize(2)
        assertThat(renderer.waitingForFrameTime()).containsExactly(queuedIndexes()[2])
        decode(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, 4)

        assertThat(outputs()).hasSize(3)
        assertThat(outputs().last().atNs).isGreaterThan(0L)
    }

    @Test
    fun `a pass takes every waiting frame, also the one in the first buffer of the codec`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 2)
        renderer.beginStepped()
        step()
        step()
        // The two buffers that are free again come after the eight that were never used.
        for (number in 3..11) assertThat(renderer.submit(pFrame(number))).isEqualTo(0)
        assertThat(queuedIndexes().last()).isEqualTo(0)

        step()

        assertThat(outputs()).hasSize(11)
        assertThat(outputs().last().index).isEqualTo(0)
        assertThat(outputs().last().atNs).isGreaterThan(0L)
    }

    @Test
    fun `a newest frame whose release fails is not counted and raises no signal`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, frames = 1)
        renderer.beginStepped()
        step()
        // A transient failure, which asks for no recovery.
        ShadowRecordingVideoCodec.failNext(CodecPoint.RELEASE_OUTPUT) {
            codecException(0, ACTION_TRANSIENT)
        }

        step()

        assertThat(frameSignals.get()).isEqualTo(0)
        advanceClock(1_000)
        renderer.submit(pFrame(2))
        assertThat(snapshots.single().renderedFps).isEqualTo(0f)
    }

    @Test
    fun `the oldest frame is dropped by the codec that was there before the queue gave it`() {
        val renderer = withFrames(PreferenceConfiguration.FRAME_PACING_BALANCED, frames = 3)
        val replacement = MediaCodec.createByCodecName("vendor.test.avc.decoder")
        renderer.writeMember(
            "outputBufferQueue",
            object : LinkedBlockingQueue<Int>() {
                override fun take(): Int {
                    renderer.writeMember("videoDecoder", replacement)
                    return super.take()
                }
            },
        )
        renderer.beginStepped()

        // The change of the output format, two frames that wait, and the one that is too many.
        repeat(4) { step() }

        assertThat(outputs().single().codec).isEqualTo(events<CodecEvent.Started>().single().codec)
    }

    /** Makes the default display report [nanos] as the offset of the vsync that the app gets. */
    private fun setAppVsyncOffset(nanos: Long) {
        val global =
            ReflectionHelpers.callStaticMethod<Any>(
                Class.forName("android.hardware.display.DisplayManagerGlobal"),
                "getInstance",
            )
        val manager = ReflectionHelpers.getField<Any>(Shadow.extract<Any>(global), "mDm")
        val infos = ReflectionHelpers.getField<Map<Int, Any>>(manager, "displayInfos")
        ReflectionHelpers.setField(
            infos.getValue(Display.DEFAULT_DISPLAY),
            "appVsyncOffsetNanos",
            nanos,
        )
    }

    private companion object {
        const val APP_VSYNC_OFFSET = 4_000_000L
        const val FRAME_TIME = 1_000_000_000L

        // 80 percent of a frame at 60 FPS and at 120 FPS, in whole nanoseconds.
        const val DUE = 13_333_333L
        const val DUE_AT_120 = 6_666_666L
    }
}
