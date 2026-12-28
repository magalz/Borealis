package io.github.magalz.borealis.stream.game.motion

import android.view.InputDevice
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.stream.TouchMode
import io.github.magalz.borealis.stream.game.keys.closeChrome
import io.github.magalz.borealis.stream.game.keys.openChrome
import io.github.magalz.borealis.stream.game.session
import org.junit.Test

/**
 * After the app cancelled a Native finger, only the rest of that gesture is dropped: a later
 * gesture reaches the host, also when the app did not see it begin.
 */
internal class ReleaseGateTest : MotionTestBase() {
    private val downType = MoonBridge.LI_TOUCH_EVENT_DOWN.toInt()
    private val moveType = MoonBridge.LI_TOUCH_EVENT_MOVE.toInt()
    private val cancelAll = MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL.toInt()

    private val gesture = Gesture()

    private fun one(
        action: Int,
        x: Float = 100f,
        downTime: Long = gesture.downTime(action),
    ) = touch(streamView, finger(action, x, 90f) { this.downTime = downTime })

    /** A finger and, beside it, a second pointer of the tool [second]. */
    private fun two(
        action: Int,
        index: Int = 1,
        second: Int = MotionEvent.TOOL_TYPE_FINGER,
    ) =
        touch(
            streamView,
            motionEventOf(InputDevice.SOURCE_TOUCHSCREEN, action) {
                pointer(100f, 90f, MotionEvent.TOOL_TYPE_FINGER)
                pointer(200f, 90f, second)
                actionIndex = index
                downTime = gesture.downTime(action)
            },
        )

    private fun touches() =
        ShadowRecordingBridge.named("sendTouchEvent").map { (it.args[0] as Byte).toInt() }

    private fun stream(pad: Boolean = false) {
        if (pad) rig.preference("checkbox_show_onscreen_controls", true)
        streaming()
        rig.session.setTouchMode(TouchMode.NATIVE)
        idle(10)
        forgetSent()
    }

    private fun menuOpensAndCloses() {
        rig.openChrome()
        rig.closeChrome()
    }

    @Test
    fun `a finger that landed in Direct after a cancel does not keep a second one from the host`() {
        stream()
        one(MotionEvent.ACTION_DOWN)
        rig.session.setTouchMode(TouchMode.DIRECT)
        one(MotionEvent.ACTION_UP)
        one(MotionEvent.ACTION_DOWN)
        rig.session.setTouchMode(TouchMode.NATIVE)
        forgetSent()

        two(MotionEvent.ACTION_POINTER_DOWN)

        assertThat(touches()).containsExactly(downType)
    }

    @Test
    fun `a finger that landed while the pad was in Move reaches the host when it moves`() {
        stream(pad = true)
        one(MotionEvent.ACTION_DOWN)
        rig.configurePad()
        one(MotionEvent.ACTION_UP)
        one(MotionEvent.ACTION_DOWN)
        rig.configurePad()
        rig.configurePad()
        forgetSent()

        one(MotionEvent.ACTION_MOVE, x = 200f)

        assertThat(touches()).containsExactly(moveType)
    }

    // A second finger that a view group gives to the stream view, while a thumb rests on a pad
    // button, comes as a down with the down time of the thumb's gesture
    @Test
    fun `a new first finger with the down time of the cancelled one is sent`() {
        val thumb = 100L
        stream()
        one(MotionEvent.ACTION_DOWN, downTime = thumb)
        menuOpensAndCloses()
        one(MotionEvent.ACTION_UP, downTime = thumb)
        forgetSent()

        one(MotionEvent.ACTION_DOWN, downTime = thumb)

        assertThat(touches()).containsExactly(downType)
    }

    @Test
    fun `a pen beside a cancelled finger that presses again is dropped until all lift`() {
        stream()
        one(MotionEvent.ACTION_DOWN)
        two(MotionEvent.ACTION_POINTER_DOWN, second = MotionEvent.TOOL_TYPE_STYLUS)
        menuOpensAndCloses()
        forgetSent()

        two(MotionEvent.ACTION_POINTER_UP, second = MotionEvent.TOOL_TYPE_STYLUS)
        two(MotionEvent.ACTION_POINTER_DOWN, second = MotionEvent.TOOL_TYPE_STYLUS)
        two(MotionEvent.ACTION_MOVE, index = 0, second = MotionEvent.TOOL_TYPE_STYLUS)
        assertThat(sent()).isEmpty()
        two(MotionEvent.ACTION_POINTER_UP, second = MotionEvent.TOOL_TYPE_STYLUS)
        one(MotionEvent.ACTION_UP)
        one(MotionEvent.ACTION_DOWN)

        assertThat(touches()).containsExactly(downType)
    }

    // ----- A finger that the host has only from a move -----

    private fun landInDirectThenMoveInNative() {
        rig.session.setTouchMode(TouchMode.DIRECT)
        one(MotionEvent.ACTION_DOWN)
        rig.session.setTouchMode(TouchMode.NATIVE)
        one(MotionEvent.ACTION_MOVE, x = 200f)
        forgetSent()
    }

    private fun assertDroppedUntilANewFinger() {
        forgetSent()
        one(MotionEvent.ACTION_MOVE, x = 220f)
        one(MotionEvent.ACTION_UP, x = 220f)
        assertThat(touches()).isEmpty()
        one(MotionEvent.ACTION_DOWN)
        assertThat(touches()).containsExactly(downType)
    }

    @Test
    fun `the menu cancels a finger that landed in Direct and moved in Native`() {
        stream()
        landInDirectThenMoveInNative()

        rig.openChrome()

        assertThat(touches()).containsExactly(cancelAll)
        rig.closeChrome()
        assertDroppedUntilANewFinger()
    }

    @Test
    fun `the input let go cancels a finger that landed while the pad was in Move and moved`() {
        stream(pad = true)
        rig.configurePad()
        one(MotionEvent.ACTION_DOWN)
        rig.configurePad()
        rig.configurePad()
        one(MotionEvent.ACTION_MOVE, x = 200f)
        forgetSent()

        rig.toggleGrab()

        assertThat(touches()).containsExactly(cancelAll)
        rig.toggleGrab()
        assertDroppedUntilANewFinger()
    }

    @Test
    fun `a finger that landed in Direct and never moved in Native is not cancelled`() {
        stream()
        rig.session.setTouchMode(TouchMode.DIRECT)
        one(MotionEvent.ACTION_DOWN)
        rig.session.setTouchMode(TouchMode.NATIVE)
        forgetSent()

        rig.openChrome()

        assertThat(touches()).isEmpty()
    }

    @Test
    fun `a move that the gate drops leaves nothing for the menu to cancel`() {
        stream()
        one(MotionEvent.ACTION_DOWN)
        menuOpensAndCloses()
        one(MotionEvent.ACTION_MOVE, x = 200f)
        forgetSent()

        rig.openChrome()

        assertThat(touches()).isEmpty()
    }

    @Test
    fun `a move that was not sent, for want of a view size, is not cancelled`() {
        streaming(width = 0)
        rig.session.setTouchMode(TouchMode.DIRECT)
        one(MotionEvent.ACTION_DOWN)
        rig.session.setTouchMode(TouchMode.NATIVE)
        one(MotionEvent.ACTION_MOVE, x = 200f)
        forgetSent()

        rig.openChrome()

        assertThat(touches()).isEmpty()
    }
}
