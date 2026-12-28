package io.github.magalz.borealis.stream.game.motion

import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.MouseButtonPacket
import io.github.magalz.borealis.stream.game.keys.closeChrome
import io.github.magalz.borealis.stream.game.keys.openChrome
import org.junit.Test

/** A mouse button that the host has down goes up when the input is let go. */
internal class ReleaseMouseTest : MotionTestBase() {
    private val left = MouseButtonPacket.BUTTON_LEFT

    private fun held(buttons: Int = MotionEvent.BUTTON_PRIMARY) {
        streaming()
        mouse(MotionEvent.ACTION_DOWN, buttons)
        forgetSent()
    }

    @Test
    fun `the input let go releases a held button once, and its up while away sends nothing`() {
        held()

        rig.toggleGrab()
        assertThat(buttons()).containsExactly(release(left))
        forgetSent()
        mouse(MotionEvent.ACTION_UP, 0)

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `the input let go releases the left, right and middle buttons`() {
        held(
            MotionEvent.BUTTON_PRIMARY or
                MotionEvent.BUTTON_SECONDARY or
                MotionEvent.BUTTON_TERTIARY
        )

        rig.toggleGrab()

        assertThat(buttons())
            .containsExactly(
                release(left),
                release(MouseButtonPacket.BUTTON_RIGHT),
                release(MouseButtonPacket.BUTTON_MIDDLE),
            )
    }

    @Test
    fun `the input let go with no button down releases nothing`() {
        streaming()
        mouse(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_PRIMARY)
        mouse(MotionEvent.ACTION_UP, 0)
        forgetSent()

        rig.toggleGrab()

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `the next event after the input is back presses a button still held, its up releases it`() {
        held()
        rig.toggleGrab()
        rig.toggleGrab()
        forgetSent()

        mouse(MotionEvent.ACTION_MOVE, MotionEvent.BUTTON_PRIMARY)
        mouse(MotionEvent.ACTION_UP, 0)

        assertThat(buttons()).containsExactly(press(left), release(left)).inOrder()
    }

    @Test
    fun `the menu over a held button releases it once`() {
        held()

        rig.openChrome()
        rig.closeChrome()

        assertThat(buttons()).containsExactly(release(left))
    }
}
