package io.github.magalz.borealis.stream.game.motion

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.MouseButtonPacket
import io.github.magalz.borealis.stream.Panel
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.game.phase
import io.github.magalz.borealis.stream.game.session
import org.junit.Test

/**
 * What a side button of the mouse remembers after a press or a chord, and the keys of a mouse that
 * are no side button.
 */
internal class MouseSideEdgesTest : MotionTestBase() {
    private val right = MouseButtonPacket.BUTTON_RIGHT
    private val back = MouseButtonPacket.BUTTON_X1
    private val forward = MouseButtonPacket.BUTTON_X2
    private val backState = MotionEvent.BUTTON_BACK
    private val forwardState = MotionEvent.BUTTON_FORWARD

    private fun tap(buttons: Int, millis: Long) {
        mouse(MotionEvent.ACTION_DOWN, buttons)
        idle(millis)
        mouse(MotionEvent.ACTION_UP, 0)
    }

    private fun pulse(buttons: Int) = tap(buttons, PULSE_MS)

    private fun keyDown(code: Int) {
        rig.game.dispatchKeyEvent(
            mouseSideKey(KeyEvent.ACTION_DOWN, code, SystemClock.uptimeMillis())
        )
    }

    private fun streamingWithNavigationButtons() {
        rig.preference("checkbox_mouse_nav_buttons", true)
        streaming()
    }

    private fun panel(): Panel = (rig.phase as StreamPhase.Streaming).panel

    private fun buttonsSent() = sent().filter { it.name == "sendMouseButton" }

    @Test
    fun `a pulse that went to the host is not sent again with the next press`() {
        streamingWithNavigationButtons()
        pulse(backState)
        idle(WINDOW_MS)
        forgetSent()

        tap(backState, SETTLE_MS)

        assertThat(buttonsSent()).containsExactly(press(back), release(back)).inOrder()
    }

    @Test
    fun `a second pulse waits its own 250 ms, not the rest of the first window`() {
        streamingWithNavigationButtons()
        pulse(backState)
        idle(100)
        pulse(backState)
        forgetSent()

        idle(WINDOW_MS - PULSE_MS - 1)
        assertThat(buttonsSent()).isEmpty()
        idle(1)

        assertThat(buttonsSent()).containsExactly(press(back), release(back)).inOrder()
    }

    @Test
    fun `after a chord of two pulses the next press of the first button is sent`() {
        streamingWithNavigationButtons()
        // In picture-in-picture the chrome takes nothing, so only the chord itself ends the press.
        rig.session.onPip(true)
        pulse(backState)
        idle(100)
        pulse(forwardState)
        assertThat(panel()).isEqualTo(Panel.MENU)
        forgetSent()

        tap(backState, SETTLE_MS)

        assertThat(buttonsSent()).containsExactly(press(back), release(back)).inOrder()
    }

    @Test
    fun `the repeats of a Back key that Forward joined are not a new press`() {
        streaming()
        rig.session.onPip(true)
        keyDown(KeyEvent.KEYCODE_BACK)
        keyDown(KeyEvent.KEYCODE_FORWARD)
        assertThat(panel()).isEqualTo(Panel.MENU)
        forgetSent()

        keyDown(KeyEvent.KEYCODE_BACK)
        idle(1_000)

        assertThat(buttonsSent()).doesNotContain(press(right))
    }

    @Test
    fun `a right button that the Back key holds is let go when the window loses the focus`() {
        streaming()
        forgetSent()
        keyDown(KeyEvent.KEYCODE_BACK)
        idle(SETTLE_MS)

        rig.game.onWindowFocusChanged(false)

        assertThat(buttonsSent()).containsExactly(press(right), release(right)).inOrder()
    }

    @Test
    fun `a key of a mouse that is neither Back nor Forward is a key like any other`() {
        streaming()
        forgetSent()

        keyDown(KeyEvent.KEYCODE_ENTER)

        assertThat(sent().map { it.name }).containsExactly("sendKeyboardInput")
    }

    @Test
    fun `a release stamped 25 ms after the press is no pulse, though the timer is late`() {
        streamingWithNavigationButtons()
        mouse(MotionEvent.ACTION_DOWN, forwardState)
        forgetSent()

        rig.game.onGenericMotion(
            streamView,
            mouseEvent(MotionEvent.ACTION_UP, 10f, 20f, 0, SystemClock.uptimeMillis() + SETTLE_MS),
        )

        assertThat(buttonsSent()).containsExactly(press(forward), release(forward)).inOrder()
    }

    private companion object {
        const val PULSE_MS = 1L
        const val WINDOW_MS = 250L
    }
}
