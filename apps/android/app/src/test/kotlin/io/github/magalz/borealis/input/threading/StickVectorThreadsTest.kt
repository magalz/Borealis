package io.github.magalz.borealis.input.threading

import android.view.MotionEvent
import com.google.common.truth.Truth.assertWithMessage
import com.limelight.utils.Vector2d
import io.github.magalz.borealis.input.FakeUsbController
import io.github.magalz.borealis.input.events.EventsRig
import io.github.magalz.borealis.input.events.Sent
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers.ClassParameter

private const val WAIT_SECONDS = 10L
private const val ANDROID_PAD = 7
private const val ANDROID_PAD_NUMBER = 3

/**
 * A pad that Android handles reports on the main thread and each pad of the USB driver on a thread
 * of its own, at the same time. A pad is held here between the moment its stick is put in a vector
 * and the moment the vector is read, while the other pad reports from end to end: the packet of the
 * held pad must still carry its own sticks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [HoldingVector2d::class])
class StickVectorThreadsTest {
    @get:Rule val rig = EventsRig(multiController = true)
    private val handler = rig.handler

    @After fun disarm() = HoldingVector2d.disarm()

    private fun usbPad(id: Int) =
        FakeUsbController(id, handler).also {
            handler.deviceAdded(it)
            it.report(0)
        }

    private fun androidPad() =
        rig.addPad(
            ANDROID_PAD,
            ANDROID_PAD_NUMBER,
            mapOf(
                "leftStickXAxis" to MotionEvent.AXIS_X,
                "leftStickYAxis" to MotionEvent.AXIS_Y,
                "rightStickXAxis" to MotionEvent.AXIS_Z,
                "rightStickYAxis" to MotionEvent.AXIS_RZ,
            ),
        )

    private fun FakeUsbController.move(sticks: Sticks) =
        report(0, sticks.leftX, sticks.leftY, sticks.rightX, sticks.rightY)

    /**
     * Runs [held] on this thread and, after it has filled its vector for the [fill]th time, runs
     * [other] from end to end on a second thread before [held] reads the vector.
     */
    private fun holdAtFill(fill: Int, held: () -> Unit, other: () -> Unit) {
        var failure: Throwable? = null
        var ran = false
        HoldingVector2d.arm(fill) {
            val thread = Thread {
                try {
                    other()
                    ran = true
                } catch (e: Throwable) {
                    failure = e
                }
            }
            thread.start()
            thread.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
            check(!thread.isAlive) { "The other pad did not end its report" }
        }
        held()
        check(failure == null) { "The other pad failed: $failure" }
        check(ran) { "The held pad did not fill its vector $fill times" }
    }

    /** The sticks of the last packet of each controller number. */
    private fun sticksSent(): Map<Int, List<Int>> =
        rig.packets.groupBy(Sent::controller).mapValues { (_, sent) ->
            sent.last().run { listOf(leftStickX, leftStickY, rightStickX, rightStickY) }
        }

    @Test
    fun `a pad that Android handles keeps its sticks when a USB pad moves at the same time`() {
        val android = androidPad()
        val usb = usbPad(1)

        for (fill in 1..2) {
            holdAtFill(
                fill,
                held = { android.motion(FIRST.axes()) },
                other = { usb.move(SECOND) },
            )

            assertWithMessage("held at fill $fill")
                .that(sticksSent())
                .containsExactly(ANDROID_PAD_NUMBER, FIRST.sent, 0, SECOND.sent)
        }
    }

    @Test
    fun `a USB pad keeps its sticks when a pad that Android handles moves at the same time`() {
        val android = androidPad()
        val usb = usbPad(1)

        for (fill in 1..2) {
            holdAtFill(
                fill,
                held = { usb.move(FIRST) },
                other = { android.motion(SECOND.axes()) },
            )

            assertWithMessage("held at fill $fill")
                .that(sticksSent())
                .containsExactly(0, FIRST.sent, ANDROID_PAD_NUMBER, SECOND.sent)
        }
    }

    @Test
    fun `two USB pads that move at the same time keep their own sticks`() {
        val first = usbPad(1)
        val second = usbPad(2)

        for (fill in 1..2) {
            holdAtFill(fill, held = { first.move(FIRST) }, other = { second.move(SECOND) })

            assertWithMessage("held at fill $fill")
                .that(sticksSent())
                .containsExactly(0, FIRST.sent, 1, SECOND.sent)
        }
    }

    /**
     * Where the sticks of a pad are, past the dead zone, and what a packet carries for that: the Y
     * axes point down on the pad and up in the packet.
     */
    private class Sticks(
        val leftX: Float,
        val leftY: Float,
        val rightX: Float,
        val rightY: Float,
        val sent: List<Int>,
    ) {
        fun axes() =
            mapOf(
                MotionEvent.AXIS_X to leftX,
                MotionEvent.AXIS_Y to leftY,
                MotionEvent.AXIS_Z to rightX,
                MotionEvent.AXIS_RZ to rightY,
            )
    }

    private companion object {
        val FIRST = Sticks(0.5f, -0.25f, 0.3f, -0.8f, listOf(16383, 8191, 9829, 26212))
        val SECOND = Sticks(-1f, 1f, -0.6f, 0.999f, listOf(-32766, -32766, -19659, -32733))
    }
}

/**
 * Runs a callback once, after the thread that armed it has initialized vectors a given number of
 * times: that is after a pad's stick is in the vector and before the handler reads it.
 */
@Implements(Vector2d::class)
class HoldingVector2d {
    // Robolectric sets the field when it makes the shadow, so it cannot be a val.
    @Suppress("VarCouldBeVal") @RealObject private lateinit var vector: Vector2d

    @Suppress("unused")
    @Implementation
    fun initialize(x: Float, y: Float) {
        Shadow.directlyOn<Any?, Vector2d>(
            vector,
            Vector2d::class.java,
            "initialize",
            ClassParameter.from(Float::class.javaPrimitiveType!!, x),
            ClassParameter.from(Float::class.javaPrimitiveType!!, y),
        )
        if (Thread.currentThread() === armedThread && --fillsLeft == 0) {
            val callback = checkNotNull(afterFill)
            disarm()
            callback()
        }
    }

    companion object {
        @Volatile private var armedThread: Thread? = null
        private var fillsLeft = 0
        private var afterFill: (() -> Unit)? = null

        fun arm(fill: Int, callback: () -> Unit) {
            fillsLeft = fill
            afterFill = callback
            armedThread = Thread.currentThread()
        }

        fun disarm() {
            armedThread = null
            afterFill = null
        }
    }
}
