package io.github.magalz.borealis.stream.game.motion

import android.view.InputDevice
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import org.junit.Test

/**
 * A host that does not take pen events: the activity tries each pen event once and, when the host
 * answers that it is not supported, treats the stylus as a mouse. A stylus is the left button, an
 * eraser the right button, and the pointer keeps away from the place where a stylus just touched.
 */
internal class PenFallbackTest : MotionTestBase() {
    private val left = MouseButtonPacket.BUTTON_LEFT
    private val right = MouseButtonPacket.BUTTON_RIGHT

    private fun hostWithoutPens() {
        ShadowRecordingBridge.intResult = MoonBridge.LI_ERR_UNSUPPORTED
    }

    private fun tool(
        toolType: Int,
        action: Int,
        x: Float,
        y: Float,
        build: MotionSpec.() -> Unit = {},
    ) =
        motionEventOf(InputDevice.SOURCE_STYLUS, action) {
            pointer(x, y, toolType)
            build()
        }

    private fun stylus(action: Int, x: Float = 100f, y: Float = 100f, at: Long = TIME) =
        tool(MotionEvent.TOOL_TYPE_STYLUS, action, x, y) { eventTime = at }

    private fun eraser(action: Int, x: Float = 100f, y: Float = 100f, at: Long = TIME) =
        tool(MotionEvent.TOOL_TYPE_ERASER, action, x, y) { eventTime = at }

    /** What the activity does with [event] besides asking the host for a pen: a call or none. */
    private fun mouseCallsOf(event: MotionEvent): List<Sent> {
        forgetSent()
        assertThat(rig.game.onGenericMotion(streamView, event)).isTrue()
        return sentBesidesPens()
    }

    // ----- One try for each event -----

    @Test
    fun `every event is offered to the host as a pen first, and the host is asked again each time`() {
        hostWithoutPens()
        streaming()

        rig.game.onGenericMotion(streamView, stylus(MotionEvent.ACTION_HOVER_MOVE))
        rig.game.onGenericMotion(
            streamView,
            stylus(MotionEvent.ACTION_HOVER_MOVE, at = TIME + 1000),
        )

        assertThat(pens()).hasSize(2)
        assertThat(sentBesidesPens()).containsExactly(position(100, 100), position(100, 100))
    }

    @Test
    fun `a move of two styluses is tried once, and the host that says no is not asked again`() {
        hostWithoutPens()
        streaming()
        val move =
            motionEventOf(InputDevice.SOURCE_STYLUS, MotionEvent.ACTION_MOVE) {
                pointer(100f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                pointer(200f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                eventTime = TIME
            }

        val calls = mouseCallsOf(move)

        assertThat(pens()).hasSize(1)
        assertThat(calls).containsExactly(position(100, 100))
    }

    // ----- Stylus and eraser as buttons -----

    @Test
    fun `a stylus that touches is the left button, and goes up with it`() {
        hostWithoutPens()
        streaming()

        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_DOWN)))
            .containsExactly(position(100, 100), press(left))
            .inOrder()
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_UP, at = TIME + 500)))
            .containsExactly(position(100, 100), release(left))
            .inOrder()
    }

    @Test
    fun `an eraser that touches is the right button, and goes up with it`() {
        hostWithoutPens()
        streaming()

        assertThat(mouseCallsOf(eraser(MotionEvent.ACTION_DOWN)))
            .containsExactly(position(100, 100), press(right))
            .inOrder()
        assertThat(mouseCallsOf(eraser(MotionEvent.ACTION_UP, at = TIME + 500)))
            .containsExactly(position(100, 100), release(right))
            .inOrder()
    }

    @Test
    fun `a cancel of the gesture lets the stylus button go too`() {
        hostWithoutPens()
        streaming()

        val calls = mouseCallsOf(stylus(MotionEvent.ACTION_CANCEL, at = TIME + 500))

        assertThat(calls).containsExactly(position(100, 100), release(left)).inOrder()
        // The host was asked for a cancel of every pen before.
        assertThat(pens().single().type).isEqualTo(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL.toInt())
    }

    @Test
    fun `a stylus that hovers or moves with no button down is a pointer and nothing else`() {
        hostWithoutPens()
        streaming()

        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_HOVER_MOVE, 30f, 40f)))
            .containsExactly(position(30, 40))
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, 50f, 60f, at = TIME + 500)))
            .containsExactly(position(50, 60))
    }

    @Test
    fun `a stylus that the host refuses as a pen keeps its button down while it moves`() {
        hostWithoutPens()
        streaming()
        fun held(action: Int, at: Long) =
            tool(MotionEvent.TOOL_TYPE_STYLUS, action, 100f, 100f) {
                buttonState = MotionEvent.BUTTON_STYLUS_PRIMARY
                eventTime = at
            }
        mouseCallsOf(held(MotionEvent.ACTION_HOVER_MOVE, TIME))

        // Only a pen event that the host takes and cancels lets the buttons go.
        assertThat(mouseCallsOf(held(MotionEvent.ACTION_HOVER_MOVE, TIME + 500)))
            .containsExactly(position(100, 100))
    }

    @Test
    fun `the buttons of the stylus come before the touch of the stylus`() {
        hostWithoutPens()
        streaming()
        val down =
            tool(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.ACTION_DOWN, 100f, 100f) {
                buttonState = MotionEvent.BUTTON_STYLUS_PRIMARY
            }

        // The primary button of the stylus is the right button; the touch is the left one.
        assertThat(mouseCallsOf(down))
            .containsExactly(position(100, 100), press(right), press(left))
            .inOrder()
    }

    @Test
    fun `a stylus among other pointers is not a button, the touch is the one of a stylus alone`() {
        hostWithoutPens()
        streaming()
        fun twoStyluses(action: Int, index: Int) =
            motionEventOf(InputDevice.SOURCE_STYLUS, action) {
                pointer(100f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                pointer(200f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                actionIndex = index
                eventTime = TIME
            }

        // A second pointer goes down; and the gesture of both is cancelled, which is the lift of a
        // stylus only when it is alone.
        assertThat(mouseCallsOf(twoStyluses(MotionEvent.ACTION_POINTER_DOWN, 1)))
            .containsExactly(position(100, 100))
        assertThat(mouseCallsOf(twoStyluses(MotionEvent.ACTION_CANCEL, 0)))
            .containsExactly(position(100, 100))
    }

    // ----- The dead zone after a touch down -----

    @Test
    fun `the dead zone is the one of a stylus alone, a stylus with a mate places the pointer`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN))
        fun twoStyluses(action: Int, x: Float, at: Long) =
            motionEventOf(InputDevice.SOURCE_STYLUS, action) {
                pointer(x, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                pointer(200f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                eventTime = at
            }

        // The lone stylus is held still 10 pixels from its touch, 50 milliseconds after it.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, 110f, 100f, TIME + 50))).isEmpty()
        // With a second pointer on the screen the same place and time are no dead zone.
        assertThat(mouseCallsOf(twoStyluses(MotionEvent.ACTION_MOVE, 110f, TIME + 50)))
            .containsExactly(position(110, 100))
    }

    @Test
    fun `an event whose action index is not the first is no lone stylus, whatever its pointer count`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN))
        val offIndex =
            motionEventOf(InputDevice.SOURCE_STYLUS, MotionEvent.ACTION_MOVE) {
                pointer(110f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                actionIndex = 1
                eventTime = TIME + 50
            }

        assertThat(mouseCallsOf(offIndex)).containsExactly(position(110, 100))
    }

    @Test
    fun `the dead zone is cut around the place on the screen, not the place held to the view`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN, -5f, 100f))

        // 25 pixels from the touch, though only 0 from it once held to the border of the view.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, -30f, 100f, TIME + 50)))
            .containsExactly(position(0, 100))
    }

    @Test
    fun `a stylus that has just touched down does not move the pointer for a hundred milliseconds within 20 pixels`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN))

        // Inside: the time is 100 and the distance 20, both limits included.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, 120f, 100f, TIME + 100))).isEmpty()
        // The distance is the straight one: 19.8 is inside and 21.2 is outside.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, 114f, 114f, TIME + 100))).isEmpty()
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, 115f, 115f, TIME + 100)))
            .containsExactly(position(115, 115))
        // Outside: a millisecond later, or a pixel further.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, 120f, 100f, TIME + 101)))
            .containsExactly(position(120, 100))
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_MOVE, 121f, 100f, TIME + 100)))
            .containsExactly(position(121, 100))
    }

    @Test
    fun `the lift of a stylus in the dead zone of its touch sends the button but not the position`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN))

        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_UP, 110f, 100f, TIME + 50)))
            .containsExactly(release(left))
    }

    @Test
    fun `the dead zone of a touch is the same for an eraser, and does not hold a hover`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(eraser(MotionEvent.ACTION_DOWN))

        assertThat(mouseCallsOf(eraser(MotionEvent.ACTION_MOVE, 110f, 100f, TIME + 50))).isEmpty()
        // A hover is held by the dead zone of a lift, not by the one of a touch.
        assertThat(mouseCallsOf(eraser(MotionEvent.ACTION_HOVER_MOVE, 110f, 100f, TIME + 50)))
            .containsExactly(position(110, 100))
    }

    // ----- The dead zone after a lift -----

    private fun touchAndLift() {
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN))
        mouseCallsOf(stylus(MotionEvent.ACTION_UP, at = TIME + 500))
    }

    @Test
    fun `a stylus that has just lifted does not place the pointer for 150 milliseconds within 50 pixels`() {
        hostWithoutPens()
        streaming()
        touchAndLift()
        val lifted = TIME + 500

        // Inside: the time is 150 and the distance 50, both limits included.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_HOVER_ENTER, 150f, 100f, lifted + 150)))
            .isEmpty()
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_HOVER_MOVE, 100f, 50f, lifted + 150)))
            .isEmpty()
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_HOVER_EXIT, 100f, 150f, lifted + 150)))
            .isEmpty()
        // Outside: a millisecond later, or a pixel further.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_HOVER_MOVE, 150f, 100f, lifted + 151)))
            .containsExactly(position(150, 100))
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_HOVER_MOVE, 151f, 100f, lifted + 150)))
            .containsExactly(position(151, 100))
    }

    @Test
    fun `the dead zone of a lift is around the lift, not around the earlier touch`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN))
        mouseCallsOf(stylus(MotionEvent.ACTION_UP, 130f, 130f, TIME + 500))

        // 42 pixels from the lift, 85 from the touch, and 67 from the mix of the two.
        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_HOVER_MOVE, 160f, 160f, TIME + 600)))
            .isEmpty()
    }

    @Test
    fun `an eraser that has just lifted does not place the pointer either`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(eraser(MotionEvent.ACTION_DOWN))
        mouseCallsOf(eraser(MotionEvent.ACTION_UP, at = TIME + 500))
        val lifted = TIME + 500

        // Inside: 150 milliseconds and 50 pixels after the lift, both limits included.
        assertThat(mouseCallsOf(eraser(MotionEvent.ACTION_HOVER_MOVE, 150f, 100f, lifted + 150)))
            .isEmpty()
        // Outside: a millisecond later.
        assertThat(mouseCallsOf(eraser(MotionEvent.ACTION_HOVER_MOVE, 150f, 100f, lifted + 151)))
            .containsExactly(position(150, 100))
    }

    @Test
    fun `a stylus that touches down in the dead zone of its lift presses the button where the pointer is`() {
        hostWithoutPens()
        streaming()
        touchAndLift()

        assertThat(mouseCallsOf(stylus(MotionEvent.ACTION_DOWN, 130f, 100f, TIME + 600)))
            .containsExactly(press(left))
    }

    @Test
    fun `with the stream view offset a touch that reaches the activity is noted on the stream view`() {
        hostWithoutPens()
        streaming(left = offset)
        val origin = IntArray(2).also { streamView.getLocationInWindow(it) }
        fun inWindow(action: Int, x: Float, at: Long): List<Sent> {
            forgetSent()
            val event = stylus(action, origin[0] + x, origin[1] + 100f, at)
            assertThat(rig.game.onGenericMotionEvent(event)).isTrue()
            return sentBesidesPens()
        }
        inWindow(MotionEvent.ACTION_DOWN, 100f, TIME)

        assertThat(inWindow(MotionEvent.ACTION_MOVE, 120f, TIME + 100)).isEmpty()
        assertThat(inWindow(MotionEvent.ACTION_MOVE, 121f, TIME + 100))
            .containsExactly(position(121, 100))
    }

    @Test
    fun `a mouse has no dead zone, whatever the stylus did before`() {
        hostWithoutPens()
        streaming()
        mouseCallsOf(stylus(MotionEvent.ACTION_DOWN))

        val calls = mouseCallsOf(mouseEvent(MotionEvent.ACTION_MOVE, 105f, 100f))

        assertThat(calls).containsExactly(position(105, 100))
    }

    // ----- The dead zones with the stream view offset in the window -----

    private val offset = 40

    /** A stylus at ([x], [y]) of the stream view, as the background view reports it. */
    private fun onBackground(action: Int, x: Float, y: Float, at: Long): MotionEvent =
        stylus(action, x + offset, y + STREAM_TOP, at)

    /** What the activity does with [event] that the background view got, besides the pen. */
    private fun backgroundCallsOf(event: MotionEvent): List<Sent> {
        forgetSent()
        assertThat(rig.game.onGenericMotion(backgroundView, event)).isTrue()
        return sentBesidesPens()
    }

    @Test
    fun `with the stream view offset a stylus held still after its touch does not move the pointer`() {
        hostWithoutPens()
        streaming(left = offset)
        backgroundCallsOf(onBackground(MotionEvent.ACTION_DOWN, 100f, 100f, TIME))

        // Inside: the time is 100 and the distance 20, both limits included.
        assertThat(backgroundCallsOf(onBackground(MotionEvent.ACTION_MOVE, 120f, 100f, TIME + 100)))
            .isEmpty()
        assertThat(backgroundCallsOf(onBackground(MotionEvent.ACTION_MOVE, 114f, 114f, TIME + 100)))
            .isEmpty()
    }

    @Test
    fun `with the stream view offset a stylus outside the dead zone of its touch moves the pointer`() {
        hostWithoutPens()
        streaming(left = offset)
        backgroundCallsOf(onBackground(MotionEvent.ACTION_DOWN, 100f, 100f, TIME))

        // Outside: a millisecond later, or a pixel further. The offset is taken from the position.
        assertThat(backgroundCallsOf(onBackground(MotionEvent.ACTION_MOVE, 120f, 100f, TIME + 101)))
            .containsExactly(position(120, 100))
        assertThat(backgroundCallsOf(onBackground(MotionEvent.ACTION_MOVE, 121f, 100f, TIME + 100)))
            .containsExactly(position(121, 100))
    }

    @Test
    fun `with the stream view offset a lift in the dead zone of the touch sends the button, not the position`() {
        hostWithoutPens()
        streaming(left = offset)
        backgroundCallsOf(onBackground(MotionEvent.ACTION_DOWN, 100f, 100f, TIME))

        assertThat(backgroundCallsOf(onBackground(MotionEvent.ACTION_UP, 110f, 100f, TIME + 50)))
            .containsExactly(release(left))
    }

    @Test
    fun `with the stream view offset a stylus that has just lifted does not place the pointer within 50 pixels`() {
        hostWithoutPens()
        streaming(left = offset)
        backgroundCallsOf(onBackground(MotionEvent.ACTION_DOWN, 100f, 100f, TIME))
        backgroundCallsOf(onBackground(MotionEvent.ACTION_UP, 100f, 100f, TIME + 500))
        val lifted = TIME + 500

        // Inside: the time is 150 and the distance 50, both limits included.
        assertThat(
                backgroundCallsOf(
                    onBackground(MotionEvent.ACTION_HOVER_MOVE, 150f, 100f, lifted + 150)
                )
            )
            .isEmpty()
        assertThat(
                backgroundCallsOf(
                    onBackground(MotionEvent.ACTION_HOVER_MOVE, 100f, 50f, lifted + 150)
                )
            )
            .isEmpty()
        // Outside: a millisecond later, or a pixel further.
        assertThat(
                backgroundCallsOf(
                    onBackground(MotionEvent.ACTION_HOVER_MOVE, 150f, 100f, lifted + 151)
                )
            )
            .containsExactly(position(150, 100))
        assertThat(
                backgroundCallsOf(
                    onBackground(MotionEvent.ACTION_HOVER_MOVE, 151f, 100f, lifted + 150)
                )
            )
            .containsExactly(position(151, 100))
    }

    @Test
    fun `with the stream view offset a hover that reaches the activity keeps away from the lift`() {
        hostWithoutPens()
        streaming(left = offset)
        backgroundCallsOf(onBackground(MotionEvent.ACTION_DOWN, 100f, 100f, TIME))
        backgroundCallsOf(onBackground(MotionEvent.ACTION_UP, 100f, 100f, TIME + 500))
        val lifted = TIME + 500
        val origin = IntArray(2).also { streamView.getLocationInWindow(it) }
        fun hoverInWindow(x: Float, at: Long): List<Sent> {
            forgetSent()
            assertThat(
                    rig.game.onGenericMotionEvent(
                        stylus(MotionEvent.ACTION_HOVER_MOVE, origin[0] + x, origin[1] + 100f, at)
                    )
                )
                .isTrue()
            return sentBesidesPens()
        }

        assertThat(hoverInWindow(150f, lifted + 150)).isEmpty()
        assertThat(hoverInWindow(151f, lifted + 150)).containsExactly(position(151, 100))
    }
}
