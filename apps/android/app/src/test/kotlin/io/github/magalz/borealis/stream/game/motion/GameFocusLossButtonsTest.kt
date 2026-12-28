package io.github.magalz.borealis.stream.game.motion

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.stream.game.keys.openChrome
import org.junit.Test

/**
 * The window that takes the focus, such as the notification shade, gets the up of a mouse button
 * that is held, so the host gets its release when the focus is lost.
 */
internal class GameFocusLossButtonsTest : MotionTestBase() {
    private val left = MouseButtonPacket.BUTTON_LEFT
    private val gesture = Gesture()

    // The pointer is captured: the events of the mouse reach the listener of the stream view.
    private fun captured(action: Int, buttons: Int, dx: Float = 0f, dy: Float = 0f) =
        dispatchCapturedPointer(
            motionEventOf(InputDevice.SOURCE_MOUSE_RELATIVE, action) {
                pointer(dx, dy)
                buttonState = buttons
                eventTime = SystemClock.uptimeMillis()
                downTime = gesture.downTime(action)
            }
        )

    private fun held(buttons: Int = MotionEvent.BUTTON_PRIMARY) {
        streaming()
        captured(MotionEvent.ACTION_DOWN, buttons)
        forgetSent()
    }

    private fun focus(hasFocus: Boolean) = rig.game.onWindowFocusChanged(hasFocus)

    private fun loseFocusAndForgetItsRelease() {
        focus(false)
        assertThat(buttons()).containsExactly(release(left))
        forgetSent()
    }

    @Test
    fun `the loss of the window focus releases the left, right and middle buttons, once each`() {
        held(
            MotionEvent.BUTTON_PRIMARY or
                MotionEvent.BUTTON_SECONDARY or
                MotionEvent.BUTTON_TERTIARY
        )

        focus(false)

        assertThat(buttons())
            .containsExactly(
                release(left),
                release(MouseButtonPacket.BUTTON_RIGHT),
                release(MouseButtonPacket.BUTTON_MIDDLE),
            )
    }

    @Test
    fun `a button of a mouse that is not captured is released when the focus is lost`() {
        streaming()
        touch(
            backgroundView,
            mouseEvent(MotionEvent.ACTION_DOWN, 10f, 20f, MotionEvent.BUTTON_PRIMARY),
        )
        forgetSent()

        focus(false)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `after the button lifted elsewhere, a move with no button sends nothing for it`() {
        held()
        focus(false)
        forgetSent()
        focus(true)

        captured(MotionEvent.ACTION_MOVE, 0, dx = 3f, dy = 4f)

        assertSent(moveBy(3, 4))
    }

    @Test
    fun `a button still held when the focus returns is pressed again, and its up releases it`() {
        held()
        focus(false)
        forgetSent()
        focus(true)

        captured(MotionEvent.ACTION_MOVE, MotionEvent.BUTTON_PRIMARY)
        captured(MotionEvent.ACTION_UP, 0)

        assertThat(buttons()).containsExactly(press(left), release(left)).inOrder()
    }

    @Test
    fun `the loss of the focus with no button held sends nothing`() {
        streaming()
        captured(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_PRIMARY)
        captured(MotionEvent.ACTION_UP, 0)
        forgetSent()

        focus(false)

        assertThat(sent()).isEmpty()
    }

    @Test
    fun `a window that gains the focus releases nothing`() {
        held()

        focus(true)

        assertThat(sent()).isEmpty()
    }

    @Test
    fun `a side button that the host has down goes up once when the focus is lost`() {
        rig.preference("checkbox_mouse_nav_buttons", true)
        held(MotionEvent.BUTTON_FORWARD)
        idle(SETTLE_MS)
        forgetSent()

        focus(false)
        idle(1_000)

        assertThat(buttons()).containsExactly(release(MouseButtonPacket.BUTTON_X2))
    }

    @Test
    fun `the menu and then the loss of the focus release a held button once`() {
        held()

        rig.openChrome()
        focus(false)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `the loss of the focus and then the menu release a held button once`() {
        held()
        loseFocusAndForgetItsRelease()

        rig.openChrome()

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `the loss of the focus and then a pause that finishes release a held button once`() {
        held()
        loseFocusAndForgetItsRelease()

        rig.game.finish()
        rig.pause()

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `the loss of the focus and then the end of the stream release a held button once`() {
        held()
        loseFocusAndForgetItsRelease()

        rig.game.connectionTerminated(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION)
        idle(0)

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `the end of the stream and then the loss of the focus release a held button once`() {
        held()

        rig.game.connectionTerminated(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION)
        idle(0)
        focus(false)

        assertThat(buttons()).containsExactly(release(left))
    }
}
