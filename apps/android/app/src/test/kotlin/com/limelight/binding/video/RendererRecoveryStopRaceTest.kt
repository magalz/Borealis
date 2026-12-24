package com.limelight.binding.video

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.limelight.nvstream.jni.MoonBridge
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
        assertWithMessage("the recoveries asked for or done after the stop")
            .that(
                log.lines().filter {
                    it.startsWith("INFO: Decoder requires") ||
                        it.startsWith("INFO: Decoder restart promoted") ||
                        it.startsWith("INFO: Codec recovery attempt")
                }
            )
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
        assertThat(log.lines())
            .contains("INFO: Decoder restart promoted to reset for IllegalStateException")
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

    private companion object {
        const val NONE = 0
        const val RESTART = 2
        const val RESET = 3
        const val UNKNOWN = 7
    }
}
