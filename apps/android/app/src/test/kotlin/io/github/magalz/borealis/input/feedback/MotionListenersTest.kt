package io.github.magalz.borealis.input.feedback

import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.testing.contextField
import io.github.magalz.borealis.testing.inputDeviceContexts
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * Which pad of a controller number holds the sensor listener, and what is left of it when the pad
 * stops being the one, turns the sensor off or goes away.
 */
@RunWith(RobolectricTestRunner::class)
class MotionListenersTest : FeedbackTestBase() {
    private val padSensors = sensors()

    private fun sensors(): SensorManager =
        Hardware.sensorManager(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)

    private fun log(manager: SensorManager) = Hardware.sensors(manager).log

    private fun FeedbackRig.wakeWith(manager: SensorManager, id: Int): Pad =
        connectPad(id = id, features = DeviceFeatures(sensorManager = manager)).also { wake(it) }

    private fun FeedbackRig.field(context: Any, name: String): Any? =
        ReflectionHelpers.getField(context, name)

    @Test
    fun `the first pad that borrows the phone's sensors keeps them when the second goes away`() {
        val rig = rig { gamepadMotionSensorsFallbackToDevice = true }
        rig.wake(rig.connectPad(id = 5))
        val second = rig.connectPad(id = 6).also { rig.wake(it) }
        rig.motionState(GYRO, 100)

        rig.handler.onInputDeviceRemoved(second.id)
        rig.awaitBackground()

        assertThat(log(rig.phoneSensors)).containsExactly("register 4 10000")
    }

    @Test
    fun `a pad that stops being the source of a sensor gives its listener back`() {
        val rig = rig {
            gamepadMotionSensors = true
            gamepadMotionSensorsFallbackToDevice = true
        }
        rig.wake(rig.connectPad(id = 5))
        rig.motionState(GYRO, 100)
        rig.wakeWith(padSensors, id = 6)

        rig.motionState(GYRO, 100)

        assertThat(log(rig.phoneSensors))
            .containsExactly("register 4 10000", "unregister 4")
            .inOrder()
        assertThat(log(padSensors)).containsExactly("register 4 10000")
    }

    @Test
    fun `disabling sends the zero of the gyroscope to the controller number of its pad`() {
        val rig = rig {
            gamepadMotionSensors = true
            multiController = true
        }
        rig.wakeWith(sensors(), id = 5)
        rig.wakeWith(padSensors, id = 6)
        rig.motionState(GYRO, 100, controller = 1)

        rig.handler.disableSensors()

        assertThat(rig.connection.motions).containsExactly(Motion(1, GYRO, 0f, 0f, 0f))
    }

    @Test
    fun `a pad that goes away keeps no sensor listener`() {
        val rig = rig { gamepadMotionSensors = true }
        val pad = rig.wakeWith(padSensors, id = 5)
        rig.motionState(GYRO, 100)
        rig.motionState(ACCEL, 100)
        val context = checkNotNull(rig.handler.inputDeviceContexts().get(pad.id))

        rig.handler.onInputDeviceRemoved(pad.id)

        assertThat(rig.field(context, "gyroListener")).isNull()
        assertThat(rig.field(context, "accelListener")).isNull()
    }

    @Test
    fun `a sensor that is turned off leaves the pad without its listener`() {
        val rig = rig { gamepadMotionSensors = true }
        val pad = rig.wakeWith(padSensors, id = 5)
        rig.motionState(GYRO, 100)
        rig.motionState(ACCEL, 100)

        rig.motionState(GYRO, 0)
        rig.motionState(ACCEL, 0)

        assertThat(rig.handler.contextField(pad.id, "gyroListener")).isNull()
        assertThat(rig.handler.contextField(pad.id, "accelListener")).isNull()
    }

    @Test
    fun `a pad that goes away leaves the sensors of another controller number as they are`() {
        val rig = rig {
            gamepadMotionSensors = true
            multiController = true
        }
        val leaving = rig.wakeWith(sensors(), id = 5)
        val joystick =
            rig.connectPad(
                id = 8,
                vendorId = FeedbackRig.SONY_VENDOR,
                features = DeviceFeatures(sensorManager = padSensors),
            )
        rig.wake(joystick)
        // It has no sensors and shares the number of its joystick, so it holds the rate and no
        // listener
        rig.wake(rig.connectTouchpad(joystick))
        rig.motionState(GYRO, 100, controller = 0)
        rig.motionState(GYRO, 100, controller = 1)

        rig.handler.onInputDeviceRemoved(leaving.id)
        rig.awaitBackground()

        assertThat(log(padSensors)).containsExactly("register 4 10000")
    }

    @Test
    fun `an enabling that runs after the stop registers nothing`() {
        val rig = rig { gamepadMotionSensors = true }
        val pad = rig.wakeWith(padSensors, id = 5)
        rig.motionState(GYRO, 100)
        val enable = rig.handler.contextField(pad.id, "enableSensorRunnable") as Runnable
        rig.handler.stop()

        enable.run()

        assertThat(log(padSensors)).containsExactly("register 4 10000", "unregister 4").inOrder()
    }

    @Test
    fun `a pad without a number is neither asked for a sensor nor the source of one`() {
        val idleSensors = sensors()
        val rig = rig { gamepadMotionSensors = true }
        // It has the lower id, so the search and the loop of a request reach it first
        val idle = rig.connectPad(id = 3, features = DeviceFeatures(sensorManager = idleSensors))
        rig.press(idle, KeyEvent.KEYCODE_A)
        rig.wakeWith(padSensors, id = 5)

        rig.motionState(GYRO, 100)

        assertThat(log(padSensors)).containsExactly("register 4 10000")
        assertThat(log(idleSensors)).isEmpty()
        assertThat(rig.handler.contextField(idle.id, "gyroReportRateHz")).isEqualTo(0.toShort())
    }

    private companion object {
        const val ACCEL = 1
        const val GYRO = 2
    }
}
