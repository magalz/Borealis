package io.github.magalz.borealis.stream.game.motion

import android.view.InputDevice
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.stream.game.keys.closeChrome
import io.github.magalz.borealis.stream.game.keys.openChrome
import org.junit.Test

/**
 * On a host that takes no pen events, the mouse button that a pen has down goes up when the menu
 * opens or the input is let go.
 */
internal class ReleasePenMouseTest : MotionTestBase() {
    private val left = MouseButtonPacket.BUTTON_LEFT
    private val right = MouseButtonPacket.BUTTON_RIGHT

    private val gesture = Gesture()

    private fun hostWithoutPens() {
        ShadowRecordingBridge.intResult = MoonBridge.LI_ERR_UNSUPPORTED
        streaming()
    }

    private fun pen(action: Int, tool: Int = MotionEvent.TOOL_TYPE_STYLUS) =
        touch(
            streamView,
            motionEventOf(InputDevice.SOURCE_STYLUS, action) {
                pointer(100f, 100f, tool)
                downTime = gesture.downTime(action)
            },
        )

    @Test
    fun `the menu releases the button of a pen that touches, once`() {
        hostWithoutPens()
        pen(MotionEvent.ACTION_DOWN)
        forgetSent()

        rig.openChrome()
        assertThat(buttons()).containsExactly(release(left))
        rig.closeChrome()
        forgetSent()
        pen(MotionEvent.ACTION_MOVE)
        pen(MotionEvent.ACTION_UP)

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `a released pen on a host without pens still moves the pointer`() {
        hostWithoutPens()
        pen(MotionEvent.ACTION_DOWN)
        rig.openChrome()
        rig.closeChrome()
        forgetSent()

        // Away from the press: a move at the same place is in the dead zone of the pen
        touch(
            streamView,
            motionEventOf(InputDevice.SOURCE_STYLUS, MotionEvent.ACTION_MOVE) {
                pointer(250f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                downTime = gesture.downTime(MotionEvent.ACTION_MOVE)
            },
        )

        assertThat(sentBesidesPens()).containsExactly(position(250, 100))
    }

    @Test
    fun `a released pen that stays down is not released again`() {
        hostWithoutPens()
        pen(MotionEvent.ACTION_DOWN)
        forgetSent()

        rig.openChrome()
        rig.closeChrome()
        rig.openChrome()

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `the input let go releases the button of an eraser that touches, once`() {
        hostWithoutPens()
        pen(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_ERASER)
        forgetSent()

        rig.toggleGrab()
        assertThat(buttons()).containsExactly(release(right))
        rig.toggleGrab()
        forgetSent()
        pen(MotionEvent.ACTION_UP, MotionEvent.TOOL_TYPE_ERASER)

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `a pen that lifted leaves nothing for the menu to release`() {
        hostWithoutPens()
        pen(MotionEvent.ACTION_DOWN)
        pen(MotionEvent.ACTION_UP)
        forgetSent()

        rig.openChrome()

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `the next press of a released pen works as before`() {
        hostWithoutPens()
        pen(MotionEvent.ACTION_DOWN)
        rig.openChrome()
        rig.closeChrome()
        pen(MotionEvent.ACTION_UP)
        forgetSent()

        pen(MotionEvent.ACTION_DOWN)
        pen(MotionEvent.ACTION_UP)

        assertThat(buttons()).containsExactly(press(left), release(left)).inOrder()
    }
}
