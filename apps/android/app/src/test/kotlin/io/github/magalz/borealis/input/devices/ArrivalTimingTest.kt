package io.github.magalz.borealis.input.devices

import android.app.Activity
import android.content.res.Resources
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import android.view.KeyEvent.KEYCODE_BUTTON_A
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.SensorBuilder

/** An activity that runs [onResources] each time its resources are asked for. */
class ResourcesHookActivity : Activity() {
    var onResources: (() -> Unit)? = null

    override fun getResources(): Resources {
        onResources?.invoke()
        return super.getResources()
    }
}

/**
 * When the parts of an arrival report happen: the mask of the controllers is read as the report is
 * sent, after the notice of a changed type, and the battery poll is posted once it has gone out.
 */
class ArrivalTimingTest : DevicesTestBase() {
    @Test
    fun `a number taken while the report is made is in the mask it carries`() {
        val sensors =
            RuntimeEnvironment.getApplication().getSystemService(SensorManager::class.java)
        shadowOf(sensors)
            .addSensor(SensorBuilder.newBuilder().setType(Sensor.TYPE_ACCELEROMETER).build())
        val activity = Robolectric.buildActivity(ResourcesHookActivity::class.java).create().get()
        val device = pad(1) { vendorId = 0x045e }
        val rig =
            DevicesRig(
                multiController = true,
                devices = listOf(device),
                configure = { gamepadMotionSensorsFallbackToDevice = true },
                activityOf = { activity },
            )
        // The notice of the changed type reads the resources, late in the making of the report
        activity.onResources = {
            setField(rig.handler, "initialControllers", 0b100000.toShort())
        }

        rig.press(device, KEYCODE_BUTTON_A)

        activity.onResources = null
        assertThat(rig.connection.arrivals.single().activeMask).isEqualTo(0b100001)
        rig.close()
    }

    @Test
    fun `the battery poll is posted after the report has gone out, inside the input lock`() {
        val device = pad(1)
        val rig = rig(devices = listOf(device))
        val background = field(rig.handler, "backgroundThreadHandler") as Handler
        val inputLock = checkNotNull(field(rig.handler, "inputLock"))
        val poll = { rig.context(device)["batteryStateUpdateRunnable"] as Runnable }
        // Held, so that a poll that is posted stays in the queue for the test to see
        val release = CountDownLatch(1)
        background.post { check(release.await(10, TimeUnit.SECONDS)) }
        var queuedAtArrival: Boolean? = null
        var lockedAtArrival = false
        rig.connection.onArrival = {
            queuedAtArrival = background.hasCallbacks(poll())
            lockedAtArrival = Thread.holdsLock(inputLock)
        }

        rig.press(device, KEYCODE_BUTTON_A)
        val queuedAfterwards = background.hasCallbacks(poll())
        release.countDown()

        assertThat(queuedAtArrival).isFalse()
        assertThat(queuedAfterwards).isTrue()
        assertThat(lockedAtArrival).isTrue()
    }
}
