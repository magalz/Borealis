package io.github.magalz.borealis.stream.game.motion

import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.FingerTouch
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.stream.TouchMode
import io.github.magalz.borealis.stream.game.GameIntent
import io.github.magalz.borealis.stream.game.keys.closeChrome
import io.github.magalz.borealis.stream.game.keys.openChrome
import io.github.magalz.borealis.stream.game.session
import org.junit.Test

/**
 * What a finger holds on the host goes up when the input is let go and when the on-screen pad is
 * being configured: the touch of the Native mode and the mouse button of the other modes.
 */
internal class ReleaseFingersTest : MotionTestBase() {
    private val left = MouseButtonPacket.BUTTON_LEFT
    private val right = MouseButtonPacket.BUTTON_RIGHT
    private val cancelAll = MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL.toInt()
    private val downType = MoonBridge.LI_TOUCH_EVENT_DOWN.toInt()
    private val moveType = MoonBridge.LI_TOUCH_EVENT_MOVE.toInt()
    private val upType = MoonBridge.LI_TOUCH_EVENT_UP.toInt()

    private var now = TIME
    private val gesture = Gesture()

    private fun pass(millis: Long) {
        idle(millis)
        now += millis
    }

    private fun one(action: Int, x: Float = 100f, y: Float = 90f) =
        touch(streamView, finger(action, x, y, now) { downTime = gesture.downTime(action) })

    private fun two(action: Int, index: Int, first: Float, second: Float, y: Float = 90f) =
        touch(
            streamView,
            fingerEvent(action, listOf(first to y, second to y), index) {
                eventTime = now
                downTime = gesture.downTime(action)
            },
        )

    private fun touches() =
        ShadowRecordingBridge.named("sendTouchEvent").map { (it.args[0] as Byte).toInt() }

    private fun stream(mode: TouchMode, pad: Boolean = false) {
        if (pad) rig.preference("checkbox_show_onscreen_controls", true)
        streaming()
        rig.session.setTouchMode(mode)
        pass(10)
        forgetSent()
    }

    private fun tap(hold: Long = 50) {
        one(MotionEvent.ACTION_DOWN)
        pass(hold)
        one(MotionEvent.ACTION_UP)
    }

    /** Trackpad: a tap, then a press that is held until it is a drag. */
    private fun drag() {
        tap()
        pass(50)
        one(MotionEvent.ACTION_DOWN)
        pass(300)
    }

    private fun directButtonDown(hold: Long) {
        one(MotionEvent.ACTION_DOWN)
        pass(hold)
        forgetSent()
    }

    // ----- Native -----

    @Test
    fun `the input let go with a Native finger down sends one cancel of the touches`() {
        stream(TouchMode.NATIVE)
        one(MotionEvent.ACTION_DOWN)
        forgetSent()

        rig.toggleGrab()

        assertThat(touches()).containsExactly(cancelAll)
    }

    @Test
    fun `the pad that enters Move with a Native finger down sends one cancel, Resize none`() {
        stream(TouchMode.NATIVE, pad = true)
        one(MotionEvent.ACTION_DOWN)
        forgetSent()

        rig.configurePad()
        assertThat(touches()).containsExactly(cancelAll)
        forgetSent()
        rig.configurePad()

        assertThat(touches()).isEmpty()
    }

    @Test
    fun `a cancelled Native finger sends nothing when the input is back, and a new one works`() {
        stream(TouchMode.NATIVE)
        one(MotionEvent.ACTION_DOWN)
        rig.toggleGrab()
        rig.toggleGrab()
        forgetSent()

        one(MotionEvent.ACTION_MOVE, x = 200f)
        one(MotionEvent.ACTION_UP, x = 200f)
        assertThat(touches()).isEmpty()
        assertThat(buttons()).isEmpty()

        one(MotionEvent.ACTION_DOWN)
        one(MotionEvent.ACTION_MOVE, x = 200f)
        one(MotionEvent.ACTION_UP, x = 200f)
        assertThat(touches()).containsExactly(downType, moveType, upType).inOrder()
    }

    @Test
    fun `after a cancel a hover and a cancel of the gesture still reach the host`() {
        stream(TouchMode.NATIVE)
        one(MotionEvent.ACTION_DOWN)
        rig.openChrome()
        rig.closeChrome()
        forgetSent()

        one(MotionEvent.ACTION_HOVER_MOVE)
        one(MotionEvent.ACTION_HOVER_EXIT)
        one(MotionEvent.ACTION_CANCEL)

        assertThat(touches())
            .containsExactly(
                MoonBridge.LI_TOUCH_EVENT_HOVER.toInt(),
                MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE.toInt(),
                cancelAll,
            )
            .inOrder()
    }

    @Test
    fun `a cancel by a change of mode does no harm when Native comes back`() {
        stream(TouchMode.NATIVE)
        one(MotionEvent.ACTION_DOWN)
        rig.session.setTouchMode(TouchMode.DIRECT)
        one(MotionEvent.ACTION_UP)
        pass(500)
        tap()
        pass(500)
        rig.session.setTouchMode(TouchMode.NATIVE)
        forgetSent()

        one(MotionEvent.ACTION_DOWN)
        one(MotionEvent.ACTION_MOVE, x = 200f)
        one(MotionEvent.ACTION_UP, x = 200f)

        assertThat(touches()).containsExactly(downType, moveType, upType).inOrder()
    }

    @Test
    fun `two fingers that move after a cancelled Native gesture send nothing at all`() {
        stream(TouchMode.NATIVE)
        one(MotionEvent.ACTION_DOWN)
        rig.openChrome()
        rig.closeChrome()
        forgetSent()

        two(MotionEvent.ACTION_POINTER_DOWN, 1, 100f, 200f)
        for (y in listOf(110f, 130f, 150f)) {
            pass(10)
            two(MotionEvent.ACTION_MOVE, 0, 100f, 200f, y)
        }
        two(MotionEvent.ACTION_POINTER_UP, 1, 100f, 200f, 150f)
        one(MotionEvent.ACTION_UP, y = 150f)
        pass(1000)

        assertThat(sent()).isEmpty()
    }

    // ----- Direct -----

    @Test
    fun `the input let go releases the button of a Direct finger once, and no timer presses`() {
        stream(TouchMode.DIRECT)
        directButtonDown(120)

        rig.toggleGrab()
        pass(2000)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `the pad that enters Move releases the right button of a long press once`() {
        stream(TouchMode.DIRECT, pad = true)
        directButtonDown(700)

        rig.configurePad()
        rig.configurePad()
        pass(2000)

        assertThat(buttons()).containsExactly(release(right))
    }

    @Test
    fun `the pad that enters Move before the timers of a Direct finger presses nothing`() {
        stream(TouchMode.DIRECT, pad = true)
        one(MotionEvent.ACTION_DOWN)
        forgetSent()

        rig.configurePad()
        pass(2000)

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `a quick tap in Direct that the menu cancels has one release, at the cancel`() {
        stream(TouchMode.DIRECT)
        tap()

        rig.openChrome()
        assertThat(buttons()).containsExactly(press(left), release(left)).inOrder()
        pass(1000)

        assertThat(buttons()).containsExactly(press(left), release(left)).inOrder()
    }

    @Test
    fun `a new finger within 100 ms of a quick tap that is cancelled releases the tap at once`() {
        stream(TouchMode.DIRECT, pad = true)
        tap()
        one(MotionEvent.ACTION_DOWN)
        forgetSent()

        rig.configurePad()
        assertThat(buttons()).containsExactly(release(left))
        pass(1000)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `a Direct finger released this way presses nothing when the input is back, a new one does`() {
        stream(TouchMode.DIRECT)
        directButtonDown(120)
        rig.toggleGrab()
        rig.toggleGrab()
        forgetSent()

        one(MotionEvent.ACTION_MOVE, x = 200f)
        pass(1000)
        one(MotionEvent.ACTION_UP, x = 200f)
        assertThat(buttons()).isEmpty()

        pass(500)
        tap()
        pass(500)
        assertThat(buttons()).containsExactly(press(left), release(left)).inOrder()
    }

    // ----- Trackpad -----

    @Test
    fun `the input let go releases a Trackpad drag once`() {
        stream(TouchMode.TRACKPAD)
        drag()
        forgetSent()

        rig.toggleGrab()
        assertThat(buttons()).containsExactly(release(left))
        rig.toggleGrab()
        one(MotionEvent.ACTION_UP)
        pass(1000)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `the pad that enters Move releases a Trackpad drag once`() {
        stream(TouchMode.TRACKPAD, pad = true)
        drag()
        forgetSent()

        rig.configurePad()
        rig.configurePad()
        pass(1000)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `a Trackpad drag and a second finger give one release and no click as both lift`() {
        stream(TouchMode.TRACKPAD)
        drag()
        forgetSent()

        two(MotionEvent.ACTION_POINTER_DOWN, 1, 100f, 200f)
        pass(20)
        two(MotionEvent.ACTION_POINTER_UP, 0, 100f, 200f)
        pass(20)
        one(MotionEvent.ACTION_UP, x = 200f)
        pass(1000)
        rig.openChrome()

        assertThat(buttons()).containsExactly(release(left))
    }

    /** Trackpad: a drag, whose first finger lifts after a second one landed, then a third. */
    private fun thirdFingerAfterSwap() {
        stream(TouchMode.TRACKPAD)
        drag()
        two(MotionEvent.ACTION_POINTER_DOWN, 1, 100f, 200f)
        pass(20)
        two(MotionEvent.ACTION_POINTER_UP, 0, 100f, 200f)
        pass(20)
        forgetSent()
        two(MotionEvent.ACTION_POINTER_DOWN, 1, 200f, 280f)
    }

    private fun assertNoPressAndNoScroll() {
        pass(1000)
        assertThat(buttons()).containsNoneOf(press(left), press(right))
        assertThat(ShadowRecordingBridge.named("sendMouseHighResScroll")).isEmpty()
    }

    @Test
    fun `after a swap in a drag, two moving fingers neither press nor scroll`() {
        thirdFingerAfterSwap()

        for (y in listOf(110f, 130f, 150f)) {
            pass(10)
            two(MotionEvent.ACTION_MOVE, 0, 200f, 280f, y)
        }
        two(MotionEvent.ACTION_POINTER_UP, 1, 200f, 280f, 150f)
        one(MotionEvent.ACTION_UP, x = 200f, y = 150f)

        assertNoPressAndNoScroll()
    }

    @Test
    fun `after a swap in a drag, a two finger tap that the swapped finger ends first presses nothing`() {
        thirdFingerAfterSwap()

        pass(20)
        two(MotionEvent.ACTION_POINTER_UP, 0, 200f, 280f)
        pass(20)
        one(MotionEvent.ACTION_UP, x = 280f)

        assertNoPressAndNoScroll()
    }

    @Test
    fun `after a swap in a drag, a two finger tap that the new finger ends first right clicks`() {
        thirdFingerAfterSwap()

        pass(20)
        two(MotionEvent.ACTION_POINTER_UP, 1, 200f, 280f)
        pass(20)
        one(MotionEvent.ACTION_UP, x = 200f)
        pass(1000)

        assertThat(buttons()).containsAtLeast(press(right), release(right)).inOrder()
        assertThat(buttons()).doesNotContain(press(left))
    }

    // ----- The menu over a held button, and nothing held -----

    @Test
    fun `the menu over a Direct finger that holds a button releases it once`() {
        stream(TouchMode.DIRECT)
        directButtonDown(120)

        rig.openChrome()
        pass(2000)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `the menu over a Trackpad drag releases it once`() {
        stream(TouchMode.TRACKPAD)
        drag()
        forgetSent()

        rig.openChrome()
        pass(2000)

        assertThat(buttons()).containsExactly(release(left))
    }

    private fun assertNothingIsReleased() {
        pass(1000)
        forgetSent()
        rig.openChrome()
        pass(1000)
        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `after a Direct tap that ended, the menu releases nothing`() {
        stream(TouchMode.DIRECT)
        tap()

        assertNothingIsReleased()
    }

    @Test
    fun `after a Direct long press that ended, the menu releases nothing`() {
        stream(TouchMode.DIRECT)
        tap(hold = 700)

        assertNothingIsReleased()
    }

    @Test
    fun `after a Trackpad drag that ended, the menu releases nothing`() {
        stream(TouchMode.TRACKPAD)
        drag()
        one(MotionEvent.ACTION_UP)

        assertNothingIsReleased()
    }

    @Test
    fun `after a Direct finger that held the button lifted, the menu releases nothing`() {
        stream(TouchMode.DIRECT)
        tap(hold = 200)

        assertNothingIsReleased()
    }

    // ----- Owners that are not there -----

    @Test
    fun `the input let go before the touch contexts are filled fails nothing`() {
        stream(TouchMode.DIRECT)
        rig.field<FingerTouch>("fingerTouch").touchContextMap.fill(null)

        rig.toggleGrab()

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `a pause of an activity that ended for want of an app id fails nothing`() {
        rig.create(GameIntent(appId = null))

        rig.pause()

        assertThat(sent()).isEmpty()
    }
}
