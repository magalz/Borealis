package com.limelight.binding.video

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogSink
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.concurrent.thread
import org.junit.Assert.assertThrows
import org.junit.Test
import org.robolectric.util.ReflectionHelpers

/**
 * A second request for a codec recovery, while one is pending (BORE-157). The thread that asks
 * finds the compare-and-set of its request failed, and then reads which recovery is pending. The
 * stream can end between the two steps, and a recovery can end between them too: the thread must
 * not take either for an impossible state.
 *
 * The two steps are two calls on one `AtomicInteger`, whose methods are final, so a test cannot
 * come between them by replacing the field: it uses the hook that the renderer runs there.
 */
class RendererRecoveryStopRaceTest : RendererTestBase() {
    private val stateFailure = { IllegalStateException("codec state") }
    private val recoverable = { codecException(errorCode = -1, actionCode = ACTION_RECOVERABLE) }
    private val unrecoverable = { codecException(errorCode = -2, actionCode = ACTION_NONE) }

    /** A renderer whose renderer thread makes a pass only when the test steps it. */
    private fun stepped(): MediaCodecDecoderRenderer {
        install(codec("vendor.test.avc.decoder") { mime = "video/avc" })
        val renderer = renderer()
        assertThat(renderer.prepare(MoonBridge.VIDEO_FORMAT_H264)).isEqualTo(0)
        renderer.beginStepped()
        return renderer
    }

    /** A renderer that is set up and has no thread, so that nothing meets the failures but us. */
    private fun prepared(): MediaCodecDecoderRenderer {
        install(codec("vendor.test.avc.decoder") { mime = "video/avc" })
        val renderer = renderer()
        assertThat(renderer.prepare(MoonBridge.VIDEO_FORMAT_H264)).isEqualTo(0)
        return renderer
    }

    private fun MediaCodecDecoderRenderer.recoveryType() =
        ReflectionHelpers.getField<AtomicInteger>(this, "codecRecoveryType")

    /** Makes the renderer run [action] once, at the step between a failed request and its read. */
    private fun MediaCodecDecoderRenderer.onceAfterFailedRequest(action: () -> Unit) {
        val armed = AtomicBoolean(true)
        val hook: () -> Unit = { if (armed.getAndSet(false)) action() }
        ReflectionHelpers.setField(this, "afterFailedRecoveryRequest", hook)
    }

    /** What `handleDecoderException` answers for [failure]; a crash comes out as an exception. */
    private fun MediaCodecDecoderRenderer.decide(failure: IllegalStateException): Boolean =
        ReflectionHelpers.callInstanceMethod(
            this,
            "handleDecoderException",
            ReflectionHelpers.ClassParameter.from(IllegalStateException::class.java, failure),
        )

    // A stop between the failed request and its read

    /**
     * The input thread meets [failure] while [pending] is asked for, and the stream is stopped at
     * the step between its failed request and its read. Checks that the input thread did not throw,
     * that the request was dropped, and that the renderer thread ended.
     */
    private fun stopDuringRequest(pending: Int, failure: () -> Throwable) {
        val renderer = stepped()
        renderer.recoveryType().set(pending)
        renderer.onceAfterFailedRequest { renderer.prepareForStop() }
        ShadowRecordingVideoCodec.failNext(CodecPoint.DEQUEUE_INPUT, 1, failure)

        val input = InputCall { renderer.submit(pFrame(1)) }
        val outcome = input.outcome()

        assertWithMessage("what the input thread met")
            .that(outcome.result.exceptionOrNull())
            .isNull()
        assertThat(outcome.result.getOrNull()).isEqualTo(MoonBridge.DR_NEED_IDR)
        assertWithMessage("the recovery after the stop")
            .that(renderer.recoveryType().get())
            .isEqualTo(NONE)
        // A request made again after the stop would be asked for, and the threads that are left
        // would either do the recovery or wait for ever for the ones that ended.
        assertWithMessage("the recoveries asked for after the stop")
            .that(recoveriesAsked())
            .isEmpty()
        assertWithMessage("the recoveries done after the stop")
            .that(log.lines().filter { it.startsWith("INFO: Codec recovery attempt") })
            .isEmpty()
        await("the renderer thread to end") { threadNamed(RENDERER_THREAD_NAME) == null }
        assertThat(crashes).isEmpty()
    }

    @Test
    fun `a stop between a failed restart request and its read ends the stream`() {
        stopDuringRequest(RESTART, recoverable)
    }

    @Test
    fun `a stop between a failed reset request and its read ends the stream`() {
        stopDuringRequest(RESTART, stateFailure)
    }

    @Test
    fun `a stop between a failed reset request on a pending reset and its read ends the stream`() {
        stopDuringRequest(RESET, unrecoverable)
    }

    // A recovery that ends between the failed request and its read

    @Test
    fun `a restart asked for while a recovery ends is not lost`() {
        val renderer = prepared()
        renderer.recoveryType().set(RESTART)
        renderer.onceAfterFailedRequest { renderer.recoveryType().set(NONE) }

        assertThat(renderer.decide(recoverable())).isFalse()

        assertThat(renderer.recoveryType().get()).isEqualTo(RESTART)
    }

    @Test
    fun `a reset asked for while a recovery ends is not lost`() {
        val renderer = prepared()
        renderer.recoveryType().set(RESTART)
        renderer.onceAfterFailedRequest { renderer.recoveryType().set(NONE) }

        assertThat(renderer.decide(unrecoverable())).isFalse()

        assertThat(renderer.recoveryType().get()).isEqualTo(RESET)
    }

    // A recovery that is still needed

    @Test
    fun `a second error while a restart is pending promotes it to a reset and the codec is reset`() {
        val renderer = stepped()
        renderer.recoveryType().set(RESTART)
        ShadowRecordingVideoCodec.failNext(CodecPoint.DEQUEUE_INPUT, 1, stateFailure)

        val result = recoveredByRendererThread { renderer.submit(pFrame(1)) }

        assertThat(result).isEqualTo(MoonBridge.DR_NEED_IDR)
        assertThat(events<CodecEvent.Reset>()).hasSize(1)
        assertThat(renderer.recoveryType().get()).isEqualTo(NONE)
        assertThat(recoveriesAsked())
            .contains(
                LogLevel.WARN to "Decoder restart promoted to reset for IllegalStateException"
            )
    }

    @Test
    fun `a pending reset is not lowered to a restart by a recoverable error`() {
        val renderer = prepared()
        renderer.recoveryType().set(RESET)

        assertThat(renderer.decide(recoverable())).isFalse()

        assertThat(renderer.recoveryType().get()).isEqualTo(RESET)
    }

    @Test
    fun `a recovery type that no failure leaves behind still fails loudly with its number`() {
        val renderer = prepared()

        for (failure in listOf(recoverable(), unrecoverable(), stateFailure())) {
            renderer.recoveryType().set(UNKNOWN)

            val thrown =
                assertThrows(IllegalStateException::class.java) { renderer.decide(failure) }

            assertThat(thrown)
                .hasMessageThat()
                .isEqualTo("Unexpected codec recovery type: $UNKNOWN")
        }
    }

    // A stop that lands between the check of `stopping` and the first request. The renderer logs
    // between the two (the codec error as SEVERE, the HDR restart), and the tests stop it there.

    /**
     * Runs [action] once, on the thread that logs the first record of [level] that [startsWith].
     */
    private class LogTrigger(
        private val level: Level,
        private val startsWith: String,
        private val action: () -> Unit,
    ) : Handler() {
        private val armed = AtomicBoolean(true)

        override fun publish(record: LogRecord) {
            if (
                record.level == level &&
                    record.message.startsWith(startsWith) &&
                    armed.getAndSet(false)
            ) {
                action()
            }
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    private fun <T> withTriggers(vararg triggers: LogTrigger, block: () -> T): T {
        val limeLog = Logger.getLogger("com.limelight.LimeLog")
        triggers.forEach { limeLog.addHandler(it) }
        try {
            return block()
        } finally {
            triggers.forEach { limeLog.removeHandler(it) }
        }
    }

    /**
     * The input thread meets [failure] with no recovery pending, and the renderer is stopped after
     * the check of `stopping` and before the first request, which then wins. The request is made
     * after the stop: the type must be NONE when it is logged, and nobody may wait for it.
     */
    private fun stopBeforeFirstRequest(failure: () -> Throwable, requested: String) {
        val renderer = stepped()
        val atRequest = AtomicInteger(UNSEEN)
        val request =
            object : LogSink {
                override fun write(record: io.github.magalz.borealis.logging.LogRecord) {
                    if (record.message.startsWith(requested)) {
                        atRequest.compareAndSet(UNSEEN, renderer.recoveryType().get())
                    }
                }
            }
        // The request is a record, not a line: the sink that reads it comes beside the collector.
        BorealisLog.initialize(listOf(recorded, request), LogLevel.VERBOSE)
        withTriggers(LogTrigger(Level.SEVERE, "") { renderer.prepareForStop() }) {
            ShadowRecordingVideoCodec.failNext(CodecPoint.DEQUEUE_INPUT, 1, failure)
            val input = InputCall { renderer.submit(pFrame(1)) }
            await("the request that follows the stop") { atRequest.get() != UNSEEN }
            assertWithMessage("the recovery type when the request after the stop was made")
                .that(atRequest.get())
                .isEqualTo(NONE)

            val outcome = input.outcome()
            assertWithMessage("what the input thread met")
                .that(outcome.result.exceptionOrNull())
                .isNull()
            val stopper = thread(name = "stopper") { renderer.stop() }
            stopper.join(STOP_BOUND_MS)
            assertWithMessage("stop() still waits").that(stopper.isAlive).isFalse()
            assertThat(renderer.recoveryType().get()).isEqualTo(NONE)
            assertThat(threadNamed(RENDERER_THREAD_NAME)).isNull()
            assertThat(log.lines().filter { it.startsWith("INFO: Codec recovery attempt") })
                .isEmpty()
            assertThat(crashes).isEmpty()
        }
    }

    @Test
    fun `a stop between the stopping check and the first restart request ends the stream`() {
        stopBeforeFirstRequest(recoverable, "Decoder requires restart")
    }

    @Test
    fun `a stop between the stopping check and the first reset request ends the stream`() {
        stopBeforeFirstRequest(unrecoverable, "Decoder requires reset")
    }

    @Test
    fun `a stop between the stopping check and the first request leaves no recovery type behind`() {
        val renderer = prepared()
        withTriggers(LogTrigger(Level.SEVERE, "") { renderer.prepareForStop() }) {
            assertThat(renderer.decide(unrecoverable())).isFalse()
        }

        assertThat(renderer.recoveryType().get()).isEqualTo(NONE)
    }

    @Test
    fun `a pending restart promoted after a stop leaves no recovery type behind`() {
        val renderer = prepared()
        renderer.recoveryType().set(RESTART)
        // Another thread's request, which wins after the stop: it is what the promotion finds.
        renderer.onceAfterFailedRequest {
            renderer.prepareForStop()
            renderer.recoveryType().set(RESTART)
        }

        assertThat(renderer.decide(unrecoverable())).isFalse()

        assertThat(renderer.recoveryType().get()).isEqualTo(NONE)
    }

    @Test
    fun `new HDR metadata that arrives while the stream is stopped leaves no restart behind`() {
        val renderer = prepared()
        val sink =
            object : LogSink {
                override fun write(record: io.github.magalz.borealis.logging.LogRecord) {
                    if (record.message.startsWith("Restarting the decoder")) {
                        renderer.prepareForStop()
                    }
                }
            }
        BorealisLog.initialize(listOf(sink), LogLevel.DEBUG)
        try {
            renderer.setHdrMode(true, ByteArray(HDR_METADATA_BYTES) { it.toByte() })
        } finally {
            BorealisLog.shutdown()
        }

        assertThat(renderer.recoveryType().get()).isEqualTo(NONE)
    }

    private companion object {
        const val UNSEEN = -1
        const val STOP_BOUND_MS = 30_000L
        const val HDR_METADATA_BYTES = 24
        const val NONE = 0
        const val RESTART = 2
        const val RESET = 3
        const val UNKNOWN = 7
    }
}
