package io.github.magalz.borealis.stream.game.motion

import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.MouseButtonPacket
import io.github.magalz.borealis.stream.Panel
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.TouchMode
import io.github.magalz.borealis.stream.game.keys.androidKeyboardShown
import io.github.magalz.borealis.stream.game.phase
import io.github.magalz.borealis.stream.game.session
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/**
 * The gesture of three fingers: it cancels the touches of the first two fingers, and a tap of three
 * fingers that is over within 300 milliseconds opens the keyboard of the stream.
 */
internal class ThreeFingerTest : MotionTestBase() {
    private val three = listOf(10f to 10f, 20f to 20f, 30f to 30f)

    private fun thirdFingerDown(at: Long) =
        fingerEvent(MotionEvent.ACTION_POINTER_DOWN, three, index = 2) { eventTime = at }

    private fun lastFingerUp(at: Long, flags: Int = 0) =
        fingerEvent(MotionEvent.ACTION_UP, listOf(30f to 30f)) {
            eventTime = at
            this.flags = flags
        }

    private fun panel(): Panel = (rig.phase as StreamPhase.Streaming).panel

    private fun touch(event: MotionEvent) = rig.game.onTouch(backgroundView, event)

    // ----- The tap opens the keyboard -----

    @Test
    fun `a tap of three fingers opens the keyboard of the stream`() {
        streaming()

        assertThat(touch(thirdFingerDown(TIME))).isTrue()
        assertThat(panel()).isEqualTo(Panel.NONE)
        assertThat(touch(lastFingerUp(TIME + 100))).isTrue()

        assertThat(panel()).isEqualTo(Panel.KEYBOARD)
        assertThat(sent()).isEmpty()
    }

    @Test
    fun `the keyboard that opens is the one of Borealis, not the one of Android`() {
        streaming()

        touch(thirdFingerDown(TIME))
        touch(lastFingerUp(TIME + 100))

        val input = rig.application.getSystemService(InputMethodManager::class.java)
        assertThat(shadowOf(input).isSoftInputVisible).isFalse()
        assertThat(panel()).isEqualTo(Panel.KEYBOARD)
    }

    @Test
    fun `a tap of three fingers hides the keyboard of Android when it shows, and opens nothing`() {
        streaming()
        val decor = rig.game.window.decorView
        val input = rig.application.getSystemService(InputMethodManager::class.java)
        input.showSoftInput(decor, 0)
        rig.androidKeyboardShown(true)
        assertThat(shadowOf(input).isSoftInputVisible).isTrue()

        touch(thirdFingerDown(TIME))
        touch(lastFingerUp(TIME + 100))

        assertThat(shadowOf(input).isSoftInputVisible).isFalse()
        assertThat(panel()).isEqualTo(Panel.NONE)
    }

    @Test
    fun `a tap is over within 300 milliseconds, and one that lasts 300 is a lift like any other`() {
        streaming()

        touch(thirdFingerDown(TIME))
        touch(lastFingerUp(TIME + 300))
        assertThat(panel()).isEqualTo(Panel.NONE)

        touch(thirdFingerDown(TIME + 1000))
        touch(lastFingerUp(TIME + 1299))
        assertThat(panel()).isEqualTo(Panel.KEYBOARD)
    }

    @Test
    fun `a lift of a single finger that has not followed three fingers opens nothing`() {
        streaming()

        touch(fingerEvent(MotionEvent.ACTION_DOWN, listOf(30f to 30f)) { eventTime = TIME })
        touch(lastFingerUp(TIME + 100))

        assertThat(panel()).isEqualTo(Panel.NONE)
    }

    @Test
    fun `the lift of a finger while others stay is not the end of the tap`() {
        streaming()
        touch(thirdFingerDown(TIME))

        val liftOfTwoFingers =
            fingerEvent(MotionEvent.ACTION_POINTER_UP, listOf(10f to 10f, 20f to 20f), index = 0) {
                eventTime = TIME + 50
            }
        assertThat(touch(liftOfTwoFingers)).isTrue()

        assertThat(panel()).isEqualTo(Panel.NONE)
    }

    @Test
    fun `a lift that Android cancelled is not a tap`() {
        streaming()
        touch(thirdFingerDown(TIME))

        assertThat(touch(lastFingerUp(TIME + 100, MotionEvent.FLAG_CANCELED))).isTrue()

        assertThat(panel()).isEqualTo(Panel.NONE)
    }

    @Test
    fun `a gesture that Android cancelled is over, and a lift right after it opens nothing`() {
        streaming()
        touch(thirdFingerDown(TIME))
        touch(fingerEvent(MotionEvent.ACTION_CANCEL, three) { eventTime = TIME + 50 })

        touch(lastFingerUp(TIME + 100))

        assertThat(panel()).isEqualTo(Panel.NONE)
    }

    @Test
    fun `a touch screen that is off does not take the gesture`() {
        streaming()
        rig.session.setTouchMode(TouchMode.OFF)

        touch(thirdFingerDown(TIME))
        touch(lastFingerUp(TIME + 100))

        assertThat(panel()).isEqualTo(Panel.NONE)
    }

    @Test
    fun `a third finger on a touch screen that is off does not start the gesture, whatever the mode after`() {
        streaming()
        rig.session.setTouchMode(TouchMode.OFF)
        assertThat(touch(thirdFingerDown(TIME))).isTrue()
        rig.session.setTouchMode(TouchMode.DIRECT)

        // Within 300 milliseconds of the third finger, but that finger was not the gesture: a tap.
        touch(fingerEvent(MotionEvent.ACTION_DOWN, listOf(30f to 30f)) { eventTime = TIME + 50 })
        assertThat(touch(lastFingerUp(TIME + 100))).isTrue()

        assertThat(panel()).isEqualTo(Panel.NONE)
        assertThat(sent()).contains(press(MouseButtonPacket.BUTTON_LEFT))
    }

    // ----- A quick tap after a third finger is a click -----

    private fun tapAt(downTime: Long, upTime: Long) {
        touch(fingerEvent(MotionEvent.ACTION_DOWN, listOf(30f to 200f)) { eventTime = downTime })
        touch(fingerEvent(MotionEvent.ACTION_UP, listOf(30f to 200f)) { eventTime = upTime })
    }

    private fun assertClickedOnce(mode: TouchMode) {
        idle(300)
        val buttons = sent().filter { it.name == "sendMouseButton" }
        assertThat(buttons)
            .containsExactly(
                press(MouseButtonPacket.BUTTON_LEFT),
                release(MouseButtonPacket.BUTTON_LEFT),
            )
            .inOrder()
        assertThat(panel()).isEqualTo(Panel.NONE)
        if (mode == TouchMode.DIRECT) {
            assertThat(sent()).contains(position(30, 55))
        }
    }

    private fun aFingerThatTapsSoonAfterTheThirdIsAClick(mode: TouchMode) {
        streaming()
        rig.session.setTouchMode(mode)
        touch(thirdFingerDown(TIME))

        tapAt(downTime = TIME + 50, upTime = TIME + 100)

        assertClickedOnce(mode)
    }

    @Test
    fun `a finger that taps soon after the third went down is a click in direct mode`() =
        aFingerThatTapsSoonAfterTheThirdIsAClick(TouchMode.DIRECT)

    @Test
    fun `a finger that taps soon after the third went down is a click in trackpad mode`() =
        aFingerThatTapsSoonAfterTheThirdIsAClick(TouchMode.TRACKPAD)

    private fun aTapSoonAfterATapOfThreeFingersIsAClick(mode: TouchMode) {
        streaming()
        rig.session.setTouchMode(mode)
        touch(thirdFingerDown(TIME))
        touch(lastFingerUp(TIME + 100))
        assertThat(panel()).isEqualTo(Panel.KEYBOARD)
        rig.game.toggleKeyboard()
        assertThat(panel()).isEqualTo(Panel.NONE)
        forgetSent()

        tapAt(downTime = TIME + 150, upTime = TIME + 200)

        assertClickedOnce(mode)
    }

    @Test
    fun `a tap soon after a tap of three fingers is a click in direct mode`() =
        aTapSoonAfterATapOfThreeFingersIsAClick(TouchMode.DIRECT)

    @Test
    fun `a tap soon after a tap of three fingers is a click in trackpad mode`() =
        aTapSoonAfterATapOfThreeFingersIsAClick(TouchMode.TRACKPAD)

    private fun aTapOfThreeFingersOpensTheKeyboardAndSendsNothing(mode: TouchMode) {
        streaming()
        rig.session.setTouchMode(mode)

        touch(thirdFingerDown(TIME))
        touch(lastFingerUp(TIME + 100))
        idle(1000)

        assertThat(panel()).isEqualTo(Panel.KEYBOARD)
        assertThat(sent()).isEmpty()
    }

    @Test
    fun `a tap of three fingers opens the keyboard and sends nothing in direct mode`() =
        aTapOfThreeFingersOpensTheKeyboardAndSendsNothing(TouchMode.DIRECT)

    @Test
    fun `a tap of three fingers opens the keyboard and sends nothing in trackpad mode`() =
        aTapOfThreeFingersOpensTheKeyboardAndSendsNothing(TouchMode.TRACKPAD)

    @Test
    fun `the end of a tap of three fingers cancels the timers of a touch that began in it`() {
        streaming()
        rig.session.setTouchMode(TouchMode.DIRECT)
        touch(thirdFingerDown(TIME))
        // A finger lands again as the first of two: its touch starts timers of its own.
        val two = listOf(10f to 200f, 20f to 200f)
        touch(
            fingerEvent(MotionEvent.ACTION_POINTER_DOWN, two, index = 0) { eventTime = TIME + 50 }
        )

        touch(lastFingerUp(TIME + 100))
        assertThat(panel()).isEqualTo(Panel.KEYBOARD)
        idle(2000)

        assertThat(sent()).isEmpty()
    }

    // ----- The first two touches are cancelled -----

    @Test
    fun `the third finger cancels the touches of the first two, and is not a touch itself`() {
        streaming()
        rig.session.setTouchMode(TouchMode.DIRECT)
        touch(fingerEvent(MotionEvent.ACTION_DOWN, listOf(10f to 200f)) { eventTime = TIME })
        idle(100)
        assertThat(sent())
            .containsExactly(position(10, 55), press(MouseButtonPacket.BUTTON_LEFT))
            .inOrder()
        forgetSent()

        assertThat(touch(thirdFingerDown(TIME + 200))).isTrue()

        // The click of the first finger ends; nothing starts for the third.
        assertThat(sent()).containsExactly(release(MouseButtonPacket.BUTTON_LEFT))
    }

    @Test
    fun `the third finger cancels the touch of the second too, which scrolls no more`() {
        streaming()
        rig.session.setTouchMode(TouchMode.DIRECT)
        touch(fingerEvent(MotionEvent.ACTION_DOWN, listOf(10f to 200f)) { eventTime = TIME })
        val two = listOf(10f to 200f, 20f to 200f)
        touch(
            fingerEvent(MotionEvent.ACTION_POINTER_DOWN, two, index = 1) { eventTime = TIME + 10 }
        )
        val threeDown = listOf(10f to 200f, 20f to 200f, 30f to 200f)
        touch(
            fingerEvent(MotionEvent.ACTION_POINTER_DOWN, threeDown, index = 2) {
                eventTime = TIME + 20
            }
        )
        forgetSent()

        // The second finger slides down 10 pixels with the others: it would scroll by 30.
        val slide = listOf(10f to 200f, 20f to 210f, 30f to 200f)
        assertThat(touch(fingerEvent(MotionEvent.ACTION_MOVE, slide) { eventTime = TIME + 30 }))
            .isTrue()

        assertThat(sent()).isEmpty()
    }

    @Test
    fun `a gesture of four fingers is not the gesture of three`() {
        streaming()
        val four = three + (40f to 40f)

        val handled =
            touch(
                fingerEvent(MotionEvent.ACTION_POINTER_DOWN, four, index = 3) { eventTime = TIME }
            )
        touch(lastFingerUp(TIME + 100))

        assertThat(handled).isFalse()
        assertThat(panel()).isEqualTo(Panel.NONE)
    }
}
