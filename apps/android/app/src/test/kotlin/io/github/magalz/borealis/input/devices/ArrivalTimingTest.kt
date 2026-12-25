package io.github.magalz.borealis.input.devices

import android.app.Activity
import android.content.res.Resources
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.KeyEvent.KEYCODE_BUTTON_A
import com.google.common.truth.Truth.assertThat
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

/** A handler that tells [onPost] of each runnable that the thread which made it posts to it. */
class PostRecordingHandler(looper: Looper, private val onPost: (Runnable?) -> Unit) :
    Handler(looper) {
    private val poster = Thread.currentThread()

    override fun sendMessageAtTime(msg: Message, uptimeMillis: Long): Boolean {
        if (Thread.currentThread() === poster) {
            onPost(msg.callback)
        }
        return super.sendMessageAtTime(msg, uptimeMillis)
    }
}

/**
 * When the parts of an arrival report happen: the mask of the controllers is read as the report is
 * sent, after the notice of a changed type, and the battery poll is posted once it has gone out.
 */
class ArrivalTimingTest : DevicesTestBase() {
    @Test
    fun `a change to the initial controllers while the report is made is in its mask`() {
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
        try {
            // The notice of the changed type reads the resources, late in the making of the report
            activity.onResources = {
                setField(rig.handler, "initialControllers", 0b100000.toShort())
            }

            rig.press(device, KEYCODE_BUTTON_A)

            activity.onResources = null
            assertThat(rig.connection.arrivals.single().activeMask).isEqualTo(0b100001)
        } finally {
            activity.onResources = null
            rig.close()
        }
    }

    @Test
    fun `the battery poll is posted after the report has gone out, inside the input lock`() {
        val device = pad(1)
        val rig = rig(devices = listOf(device))
        val inputLock = checkNotNull(field(rig.handler, "inputLock"))
        val background = field(rig.handler, "backgroundThreadHandler") as Handler
        // The report and each post to the handler's thread, in order, with whether the lock is held
        val steps = mutableListOf<Pair<Any?, Boolean>>()
        setField(
            rig.handler,
            "backgroundThreadHandler",
            PostRecordingHandler(background.looper) { steps += it to Thread.holdsLock(inputLock) },
        )
        rig.connection.onArrival = { steps += "report" to Thread.holdsLock(inputLock) }

        rig.press(device, KEYCODE_BUTTON_A)

        val poll = rig.context(device)["batteryStateUpdateRunnable"]
        assertThat(steps.filter { it.first == "report" || it.first === poll })
            .containsExactly("report" to true, poll to true)
            .inOrder()
    }
}
