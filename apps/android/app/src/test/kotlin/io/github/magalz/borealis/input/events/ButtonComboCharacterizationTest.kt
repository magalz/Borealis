package io.github.magalz.borealis.input.events

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.KEYCODE_BUTTON_A
import android.view.KeyEvent.KEYCODE_BUTTON_B
import android.view.KeyEvent.KEYCODE_BUTTON_L1
import android.view.KeyEvent.KEYCODE_BUTTON_R1
import android.view.KeyEvent.KEYCODE_BUTTON_SELECT
import android.view.KeyEvent.KEYCODE_BUTTON_START
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.ControllerPacket.BACK_FLAG
import com.limelight.nvstream.input.ControllerPacket.B_FLAG
import com.limelight.nvstream.input.ControllerPacket.LB_FLAG
import com.limelight.nvstream.input.ControllerPacket.LEFT_FLAG
import com.limelight.nvstream.input.ControllerPacket.PLAY_FLAG
import com.limelight.nvstream.input.ControllerPacket.SPECIAL_BUTTON_FLAG
import com.limelight.nvstream.input.ControllerPacket.TOUCHPAD_FLAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The ends of the buttons the handler makes out of others, when the keys that made them are in the
 * buttons again through their repeats, the keys that meet a capture by the chrome, and what is read
 * at each key: the settings and the hat of the pad.
 */
@RunWith(RobolectricTestRunner::class)
class ButtonComboCharacterizationTest {
    @get:Rule val rig = EventsRig()

    /**
     * The bumper and [partner] become one button, then a repeat of each puts both keys back beside
     * it.
     */
    private fun emulateThenRepeat(pad: Pad, partner: Int) {
        pad.press(KEYCODE_BUTTON_L1)
        pad.press(partner)
        pad.press(partner, KeyDetail(repeat = 1))
        pad.press(KEYCODE_BUTTON_L1, KeyDetail(repeat = 1))
        rig.advanceBy(100)
    }

    private fun clickpad() =
        rig.addPad(7, fields = mapOf("hasSelect" to true, "needsClickpadEmulation" to true))

    @Test
    fun `the emulated Select stays through another key up while Start and the bumper are both held`() {
        val pad = rig.addPad(7)
        emulateThenRepeat(pad, KEYCODE_BUTTON_START)

        pad.press(KEYCODE_BUTTON_A)
        rig.advanceBy(100)
        pad.release(KEYCODE_BUTTON_A)

        assertThat(pad.inputMap).isEqualTo(BACK_FLAG or PLAY_FLAG or LB_FLAG)
        assertThat(pad.getInt("emulatingButtonFlags")).isEqualTo(2)
    }

    @Test
    fun `the emulated Select goes up with Start while the bumper is still held`() {
        val pad = rig.addPad(7)
        emulateThenRepeat(pad, KEYCODE_BUTTON_START)

        pad.release(KEYCODE_BUTTON_START)

        assertThat(rig.buttons().last()).isEqualTo(LB_FLAG)
        assertThat(pad.getInt("emulatingButtonFlags")).isEqualTo(0)
    }

    @Test
    fun `the emulated touchpad button stays through another key up while Select and the bumper are both held`() {
        val pad = clickpad()
        emulateThenRepeat(pad, KEYCODE_BUTTON_SELECT)

        pad.press(KEYCODE_BUTTON_A)
        rig.advanceBy(100)
        pad.release(KEYCODE_BUTTON_A)

        assertThat(pad.inputMap).isEqualTo(TOUCHPAD_FLAG or BACK_FLAG or LB_FLAG)
        assertThat(pad.getInt("emulatingButtonFlags")).isEqualTo(4)
    }

    @Test
    fun `the emulated touchpad button goes up with Select while the bumper is still held`() {
        val pad = clickpad()
        emulateThenRepeat(pad, KEYCODE_BUTTON_SELECT)

        pad.release(KEYCODE_BUTTON_SELECT)

        assertThat(rig.buttons().last()).isEqualTo(LB_FLAG)
        assertThat(pad.getInt("emulatingButtonFlags")).isEqualTo(0)
    }

    @Test
    fun `the Guide button of Start and the right bumper leaves no emulating flag when it ends`() {
        val pad = rig.addPad(7)
        pad.press(KEYCODE_BUTTON_R1)
        pad.press(KEYCODE_BUTTON_START)
        assertThat(rig.buttons().last()).isEqualTo(SPECIAL_BUTTON_FLAG)
        rig.advanceBy(100)

        pad.release(KEYCODE_BUTTON_START)

        assertThat(rig.buttons().last()).isEqualTo(0)
        assertThat(pad.getInt("emulatingButtonFlags")).isEqualTo(0)
    }

    @Test
    fun `a key that went down while the chrome had the input is not held after it is let go`() {
        val pad = rig.addPad(7)
        rig.handler.setCaptured(true)
        pad.press(KEYCODE_BUTTON_A)
        rig.advanceBy(100)
        rig.handler.setCaptured(false)
        rig.advanceBy(100)

        pad.release(KEYCODE_BUTTON_A)
        pad.press(KEYCODE_BUTTON_B)

        assertThat(rig.buttons().last()).isEqualTo(B_FLAG)
        assertThat(pad.inputMap).isEqualTo(B_FLAG)
    }

    @Test
    fun `a Start held through the capture does not end Back standing in for Start`() {
        val pad = rig.addPad(7, fields = mapOf("backIsStart" to true))
        val downTime = rig.now
        rig.handler.setCaptured(true)
        rig.advanceBy(100)
        rig.handler.setCaptured(false)

        rig.handler.handleButtonDown(
            pad.keyEvent(
                downTime,
                rig.now,
                ACTION_DOWN,
                KEYCODE_BUTTON_START,
                KeyDetail(repeat = 1),
            )
        )

        assertThat(pad.getBoolean("backIsStart")).isTrue()
    }

    @Test
    fun `Start right after both bumpers went up is Select, not the Guide button`() {
        val pad = rig.addPad(7)
        pad.press(KEYCODE_BUTTON_L1)
        pad.press(KEYCODE_BUTTON_R1)
        rig.advanceBy(100)
        pad.release(KEYCODE_BUTTON_L1)
        pad.release(KEYCODE_BUTTON_R1)
        rig.advanceBy(50)

        pad.press(KEYCODE_BUTTON_START)

        assertThat(rig.buttons().last()).isEqualTo(BACK_FLAG)
    }

    @Test
    fun `a D-pad key up leaves the direction that the hat of the pad holds`() {
        val pad = rig.addPad(7, fields = mapOf("hatXAxisUsed" to true))
        pad.set("inputMap", LEFT_FLAG)

        val taken = pad.release(KEYCODE_DPAD_LEFT, downTime = rig.now - 100)

        assertThat(taken).isTrue()
        assertThat(pad.inputMap).isEqualTo(LEFT_FLAG)
        assertThat(rig.packets).isEmpty()
    }

    @Test
    fun `the flip of the face buttons is read at each key, so a change applies to a connected pad`() {
        val pad = rig.addPad(7)

        rig.prefs.flipFaceButtons = true
        pad.press(KEYCODE_BUTTON_A)

        assertThat(rig.buttons().last()).isEqualTo(B_FLAG)
    }

    @Test
    fun `the Start hold reads the mouse setting when Start goes up`() {
        val pad = rig.addPad(7)
        pad.press(KEYCODE_BUTTON_START)
        rig.advanceBy(800)

        rig.prefs.mouseEmulation = false
        pad.release(KEYCODE_BUTTON_START)

        assertThat(pad.getBoolean("mouseEmulationActive")).isFalse()
    }
}
