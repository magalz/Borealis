package io.github.magalz.borealis.stream.game.motion

import android.view.InputDevice
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * What a pen event takes from the pointer that it is for, when the event has two styluses with
 * different values on every axis, and the limits of the stream view that the values are held to.
 */
internal class PenPointersTest : MotionTestBase() {
    private val source = InputDevice.SOURCE_STYLUS

    private val pen =
        inputDeviceOf(
            PEN_ID,
            source,
            Range(Axes.ORIENTATION, source, -3.14f, 3.14f),
            Range(Axes.TILT, source, 0f, 1.57f),
            Range(Axes.DISTANCE, source, 0f, 2f),
        )

    private val first =
        mapOf(
            Axes.PRESSURE to 0.2f,
            Axes.DISTANCE to 0.5f,
            Axes.ORIENTATION to 0f,
            Axes.TILT to 0.5f,
            Axes.TOUCH_MAJOR to 32f,
            Axes.TOUCH_MINOR to 18f,
            Axes.TOOL_MAJOR to 32f,
            Axes.TOOL_MINOR to 18f,
        )

    private val second =
        mapOf(
            Axes.PRESSURE to 0.8f,
            Axes.DISTANCE to 1.5f,
            Axes.ORIENTATION to 1f,
            Axes.TILT to 1.5f,
            Axes.TOUCH_MAJOR to 64f,
            Axes.TOUCH_MINOR to 36f,
            Axes.TOOL_MAJOR to 96f,
            Axes.TOOL_MINOR to 54f,
        )

    private fun twoPens(action: Int, index: Int = 0) =
        motionEventOf(source, action) {
            device = pen
            pointer(32f, 18f, MotionEvent.TOOL_TYPE_STYLUS, first)
            pointer(160f, 90f, MotionEvent.TOOL_TYPE_STYLUS, second)
            actionIndex = index
        }

    private fun send(event: MotionEvent): Boolean = rig.game.onGenericMotion(streamView, event)

    private fun PenCall.assertValues(
        at: Float,
        pressure: Float,
        area: Pair<Float, Float>,
        angles: Pair<Int, Int>,
    ) {
        assertThat(x).isWithin(EPSILON).of(at)
        assertThat(y).isWithin(EPSILON).of(at)
        assertThat(this.pressure).isWithin(EPSILON).of(pressure)
        assertThat(major).isWithin(EPSILON).of(area.first)
        assertThat(minor).isWithin(EPSILON).of(area.second)
        assertThat(rotation to tilt).isEqualTo(angles)
    }

    @Test
    fun `a move gives each pen its own place, pressure, contact area, rotation and tilt`() {
        streaming()

        send(twoPens(MotionEvent.ACTION_MOVE))

        val (one, two) = pens()
        one.assertValues(at = 0.1f, pressure = 0.2f, area = 0.1f to 0.1f, angles = 0 to 28)
        two.assertValues(at = 0.5f, pressure = 0.8f, area = SECOND_TOUCH, angles = 57 to 85)
    }

    @Test
    fun `an action for the second pen takes every value from the second pen`() {
        streaming()

        send(twoPens(MotionEvent.ACTION_POINTER_DOWN, index = 1))

        pens()
            .single()
            .assertValues(at = 0.5f, pressure = 0.8f, area = SECOND_TOUCH, angles = 57 to 85)
    }

    @Test
    fun `a hover for the second pen takes its distance and tool size from the second pen`() {
        streaming()

        send(twoPens(MotionEvent.ACTION_HOVER_MOVE, index = 1))

        // The distance is 1.5 of a range of 2, and the tool is bigger than the touch.
        pens()
            .single()
            .assertValues(at = 0.5f, pressure = 0.75f, area = SECOND_TOOL, angles = 57 to 85)
    }

    @Test
    fun `a stylus is consumed and nothing is sent while the stream view has no width or no height`() {
        streaming()
        for ((width, height) in listOf(0 to STREAM_HEIGHT, STREAM_WIDTH to 0)) {
            streamView.layout(0, STREAM_TOP, width, STREAM_TOP + height)

            val handled = send(twoPens(MotionEvent.ACTION_MOVE))

            assertWithMessage("$width by $height").that(handled).isTrue()
            assertWithMessage("$width by $height").that(sent()).isEmpty()
        }
    }

    @Test
    fun `each side of a contact area is held to the view, on whichever side of zero it points`() {
        streaming()

        // At these orientations each axis is longer than the view in x and in y, and between them
        // every one of the four sides is negative once: held to the view, each is its whole size.
        for (orientation in listOf(2f, -2f)) {
            forgetSent()
            val huge =
                mapOf(
                    Axes.TOUCH_MAJOR to 1000f,
                    Axes.TOUCH_MINOR to 1000f,
                    Axes.ORIENTATION to orientation,
                )
            send(
                motionEventOf(source, MotionEvent.ACTION_DOWN) {
                    device = pen
                    pointer(160f, 90f, MotionEvent.TOOL_TYPE_STYLUS, huge)
                }
            )

            val call = pens().single()
            assertWithMessage("major at $orientation").that(call.major).isWithin(EPSILON).of(WHOLE)
            assertWithMessage("minor at $orientation").that(call.minor).isWithin(EPSILON).of(WHOLE)
        }
    }

    private companion object {
        const val PEN_ID = 10
        const val EPSILON = 1e-6f

        // The length of the diagonal of a square of side one.
        const val WHOLE = 1.4142135f

        // 64 by 36 at 1 radian, and 96 by 54 at 1 radian, over a view of 320 by 180.
        val SECOND_TOUCH = 0.31810615f to 0.14366148f
        val SECOND_TOOL = 0.47715923f to 0.21549221f
    }
}
