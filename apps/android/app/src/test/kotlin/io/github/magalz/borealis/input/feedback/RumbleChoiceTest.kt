package io.github.magalz.borealis.input.feedback

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What the handler decides at each rumble, and not once for the stream: the settings of the phone's
 * vibrator are read when the rumble comes, and a rumble is sent however often it repeats.
 */
@RunWith(RobolectricTestRunner::class)
class RumbleChoiceTest : FeedbackTestBase() {
    private val phone = Hardware.vibrator()

    private fun played() =
        Hardware.calls(phone).filterIsInstance<VibratorCall.Play>().map { it.effect }

    @Test
    fun `the fallback to the phone and its strength follow the settings of the moment of a rumble`() {
        val rig = rig(phoneVibrator = phone)
        rig.wake(rig.connectPad())

        rig.rumble(0x6400, 0x6400)
        assertThat(played()).isEmpty()

        rig.prefs.vibrateFallbackToDevice = true
        rig.prefs.vibrateFallbackToDeviceStrength = 100
        rig.rumble(0x6400, 0x6400)
        rig.prefs.vibrateFallbackToDeviceStrength = 50
        rig.rumble(0x6400, 0x6400)

        assertThat(played()).containsExactly(Effects.oneShot(113), Effects.oneShot(56)).inOrder()
    }

    @Test
    fun `the on-screen rule follows the settings of the moment of a rumble`() {
        val rig = rig(phoneVibrator = phone)

        rig.rumble(0x6400, 0x6400)
        assertThat(played()).isEmpty()

        rig.prefs.onscreenController = true
        rig.prefs.vibrateOsc = true
        rig.rumble(0x6400, 0x6400)
        rig.prefs.onlyL3R3 = true
        rig.rumble(0x6400, 0x6400)

        assertThat(played()).containsExactly(Effects.oneShot(113))
    }

    @Test
    fun `the fallback setting alone does not vibrate the phone while no pad has the number`() {
        val rig =
            rig(phoneVibrator = phone) {
                vibrateFallbackToDevice = true
                vibrateFallbackToDeviceStrength = 100
            }

        rig.rumble(0x6400, 0x6400)

        assertThat(Hardware.calls(phone)).isEmpty()
    }

    @Test
    fun `a rumble that repeats the last one is sent again to each pad`() {
        val own = Hardware.vibrator()
        val rig = rig()
        val usb = RecordingUsbController(1, rig.handler)
        rig.handler.deviceAdded(usb)
        usb.report(1)
        rig.wake(rig.connectPad(features = DeviceFeatures(vibrator = own)))

        rig.rumble(0x6400, 0x6400)
        rig.rumble(0x6400, 0x6400)

        assertThat(Hardware.calls(own).filterIsInstance<VibratorCall.Play>()).hasSize(2)
        assertThat(usb.rumbles).hasSize(2)
    }
}
