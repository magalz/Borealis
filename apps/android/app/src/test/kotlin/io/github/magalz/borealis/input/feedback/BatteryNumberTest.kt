package io.github.magalz.borealis.input.feedback

import android.hardware.BatteryState
import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.jni.MoonBridge
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What the pads on one controller number, or on two, say about the battery the host keeps for the
 * number, and what is left of it when the number is freed.
 */
@RunWith(RobolectricTestRunner::class)
class BatteryNumberTest : FeedbackTestBase() {
    private fun features(present: Boolean) =
        DeviceFeatures(
            batteryState = Hardware.battery(present, BatteryState.STATUS_DISCHARGING, 0.5f)
        )

    private fun padWith(
        rig: FeedbackRig,
        present: Boolean,
        id: Int,
        external: Boolean = true,
    ): Pad {
        val pad = rig.connectPad(id = id, external = external, features = features(present))
        rig.wake(pad)
        rig.awaitBackground()
        return pad
    }

    private fun events() = batteryEvents.toList()

    @Test
    fun `a touchpad left without its joystick does not say that the number has no battery`() {
        val rig = rig()
        val joystick =
            rig.connectPad(vendorId = FeedbackRig.SONY_VENDOR, features = features(present = true))
        rig.wake(rig.connectTouchpad(joystick))
        rig.awaitBackground()

        rig.handler.onInputDeviceRemoved(joystick.id)
        rig.advanceBackgroundBy(POLL_MS)
        rig.awaitBackground()

        assertThat(events()).containsExactly(HALF_FULL)
    }

    @Test
    fun `a pad that said it has none does not keep a later pad on its number from saying so`() {
        val rig = rig()
        padWith(rig, present = false, id = 5)
        val withBattery = padWith(rig, present = true, id = 6)
        rig.handler.onInputDeviceRemoved(withBattery.id)

        // No time passes, so the first pad has not polled again
        padWith(rig, present = false, id = 7)

        assertThat(events()).containsExactly(NO_BATTERY, HALF_FULL, NO_BATTERY).inOrder()
    }

    @Test
    fun `a built-in pad with a battery does not keep an external pad without one from saying so`() {
        val rig = rig()
        padWith(rig, present = true, id = 5, external = false)

        padWith(rig, present = false, id = 6)

        assertThat(events()).containsExactly(HALF_FULL, NO_BATTERY).inOrder()
    }

    @Test
    fun `a battery on another number does not keep a pad from saying that it has none`() {
        val rig = rig { multiController = true }
        padWith(rig, present = true, id = 5)

        padWith(rig, present = false, id = 6)

        assertThat(events()).containsExactly(HALF_FULL, NO_BATTERY.copy(controller = 1)).inOrder()
    }

    @Test
    fun `a pad that leaves while its poll reports none leaves no memory of it on the number`() {
        val rig = rig { multiController = true }
        val first = rig.connectPad(id = 5, features = features(present = false))
        val reporting = CountDownLatch(1)
        val go = CountDownLatch(1)
        // The poll walks the pads before it sends and remembers: hold the handler's thread there
        rig.handler.deviceListStep = Runnable {
            if (Thread.currentThread() === rig.backgroundThread && reporting.count > 0) {
                reporting.countDown()
                check(go.await(WAIT_SECONDS, TimeUnit.SECONDS)) { "The poll was never let go" }
            }
        }
        try {
            rig.press(first, KeyEvent.KEYCODE_BUTTON_A)
            check(reporting.await(WAIT_SECONDS, TimeUnit.SECONDS)) { "No poll walked the pads" }

            // The number is freed while the poll is still to remember what it reports
            rig.handler.onInputDeviceRemoved(first.id)
        } finally {
            go.countDown()
        }
        rig.awaitBackground()
        val before = events().size

        padWith(rig, present = false, id = 6)

        assertThat(events().drop(before)).containsExactly(NO_BATTERY)
    }

    private companion object {
        const val POLL_MS = 120_000L
        const val WAIT_SECONDS = 10L
        val NO_BATTERY = BatteryEvent(0, MoonBridge.LI_BATTERY_STATE_NOT_PRESENT.toInt(), -1)
        val HALF_FULL = BatteryEvent(0, MoonBridge.LI_BATTERY_STATE_DISCHARGING.toInt(), 50)
    }
}
