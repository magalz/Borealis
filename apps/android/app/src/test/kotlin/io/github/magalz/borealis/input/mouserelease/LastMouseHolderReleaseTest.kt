package io.github.magalz.borealis.input.mouserelease

import android.view.KeyEvent.KEYCODE_BUTTON_A
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.ControllerPacket
import io.github.magalz.borealis.input.ControllerHandlerRig
import io.github.magalz.borealis.input.FakeUsbController
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A pad that Android reports with device id 0 shares the default context with the on-screen
 * controller, and a USB pad in mouse mode shares its controller number. Both hold A in mouse mode
 * and the default context ends its mouse with a Start hold: its A is a gamepad A from then on, as
 * the on-screen controller's is, and only a context still in mouse mode holds the click. The click
 * goes up once, when the last pad in mouse mode lets go of A, with no later report needed.
 */
@RunWith(RobolectricTestRunner::class)
class LastMouseHolderReleaseTest {
    @get:Rule val rig = ControllerHandlerRig()
    private val a = ControllerPacket.A_FLAG

    // Each context sends the change of its own last state, so two contexts that press A send two
    // downs (D11); the one up is what the release sends
    private val clickedTwiceThenUp = arrayOf("down 1", "down 1", "up 1")

    /** The default context, turned to mouse mode with a Start hold, and a USB pad in mouse mode. */
    private fun defaultContextAndUsbPadInMouseMode(): FakeUsbController {
        rig.holdStartOnSystemPadAndLetGo()
        return rig.usbPadInMouseMode()
    }

    /** Both hold A, then the default context ends its mouse with a Start hold. */
    private fun bothHoldAThenDefaultContextEndsItsMouse() =
        defaultContextAndUsbPadInMouseMode().also { pad ->
            rig.press(KEYCODE_BUTTON_A)
            pad.report(a)
            assertThat(rig.connection.buttonEvents()).containsExactly("down 1", "down 1")

            rig.holdStartOnSystemPadAndLetGo()

            // The pad in mouse mode still holds the click
            assertThat(rig.connection.buttonEvents()).containsExactly("down 1", "down 1")
        }

    @Test
    fun `a gamepad A of the default context holds no click, so the last pad in mouse mode lets it go`() {
        val pad = bothHoldAThenDefaultContextEndsItsMouse()

        pad.report(0)

        assertThat(rig.connection.buttonEvents()).containsExactly(*clickedTwiceThenUp).inOrder()

        // The default context's release is a gamepad packet: no second up
        rig.release(KEYCODE_BUTTON_A)

        assertThat(rig.connection.buttonEvents()).containsExactly(*clickedTwiceThenUp).inOrder()
    }

    @Test
    fun `the click goes up once when the pad lets go after the default context did`() {
        val pad = bothHoldAThenDefaultContextEndsItsMouse()

        rig.release(KEYCODE_BUTTON_A)

        assertThat(rig.connection.buttonEvents()).containsExactly("down 1", "down 1")

        pad.report(0)

        assertThat(rig.connection.buttonEvents()).containsExactly(*clickedTwiceThenUp).inOrder()
    }

    @Test
    fun `the click stays down while the pad in mouse mode holds A and the default context lets go`() {
        val pad = bothHoldAThenDefaultContextEndsItsMouse()

        pad.report(a, leftStickX = 0.5f)
        rig.release(KEYCODE_BUTTON_A)
        pad.report(a, leftStickX = 0.25f)

        assertThat(rig.connection.buttonEvents()).containsExactly("down 1", "down 1")
    }

    @Test
    fun `a pad in mouse mode does not click again for the A the default context held when its mouse ended`() {
        val pad = defaultContextAndUsbPadInMouseMode()
        rig.press(KEYCODE_BUTTON_A)
        assertThat(rig.connection.buttonEvents()).containsExactly("down 1")

        rig.holdStartOnSystemPadAndLetGo()

        assertThat(rig.connection.buttonEvents()).containsExactly("down 1", "up 1").inOrder()

        pad.report(0, leftStickX = 0.5f)

        assertThat(rig.connection.buttonEvents()).containsExactly("down 1", "up 1").inOrder()
    }

    @Test
    fun `an A the default context presses after its mouse ended clicks for a pad in mouse mode`() {
        val pad = defaultContextAndUsbPadInMouseMode()
        rig.holdStartOnSystemPadAndLetGo()
        assertThat(rig.handler.isMouseEmulationOnAnyPad).isTrue()

        rig.press(KEYCODE_BUTTON_A)
        pad.report(0, leftStickX = 0.5f)

        assertThat(rig.connection.buttonEvents()).containsExactly("down 1")
    }

    @Test
    fun `an A held over the end of the mouse, let go and pressed again, clicks for a pad in mouse mode`() {
        val pad = defaultContextAndUsbPadInMouseMode()
        rig.press(KEYCODE_BUTTON_A)
        rig.holdStartOnSystemPadAndLetGo()

        rig.release(KEYCODE_BUTTON_A)
        rig.press(KEYCODE_BUTTON_A)
        pad.report(0, leftStickX = 0.5f)

        assertThat(rig.connection.buttonEvents())
            .containsExactly("down 1", "up 1", "down 1")
            .inOrder()
    }

    @Test
    fun `an A still held when the default context turns its mouse on again clicks again`() {
        defaultContextAndUsbPadInMouseMode()
        rig.press(KEYCODE_BUTTON_A)
        rig.holdStartOnSystemPadAndLetGo()
        assertThat(rig.connection.buttonEvents()).containsExactly("down 1", "up 1").inOrder()

        rig.holdStartOnSystemPadAndLetGo()

        assertThat(rig.connection.buttonEvents())
            .containsExactly("down 1", "up 1", "down 1")
            .inOrder()

        rig.release(KEYCODE_BUTTON_A)

        assertThat(rig.connection.buttonEvents())
            .containsExactly("down 1", "up 1", "down 1", "up 1")
            .inOrder()
    }
}
