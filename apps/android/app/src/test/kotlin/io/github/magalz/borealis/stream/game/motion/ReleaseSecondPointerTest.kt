package io.github.magalz.borealis.stream.game.motion

import android.view.InputDevice
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import org.junit.Test

/**
 * On a host that takes no pen events, the button that a pen pressed goes up when the pen lifts or
 * the gesture is cancelled with a second pointer on the screen.
 */
internal class ReleaseSecondPointerTest : MotionTestBase() {
    private val left = MouseButtonPacket.BUTTON_LEFT
    private val gesture = Gesture()

    /** A pen that touches, alone, and then a finger that joins it. */
    private fun penAndFinger() {
        ShadowRecordingBridge.intResult = MoonBridge.LI_ERR_UNSUPPORTED
        streaming()
        touch(
            streamView,
            motionEventOf(InputDevice.SOURCE_STYLUS, MotionEvent.ACTION_DOWN) {
                pointer(100f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                downTime = gesture.downTime(MotionEvent.ACTION_DOWN)
            },
        )
        both(MotionEvent.ACTION_POINTER_DOWN, index = 1)
        forgetSent()
    }

    private fun both(action: Int, index: Int = 0) =
        touch(
            streamView,
            motionEventOf(InputDevice.SOURCE_STYLUS, action) {
                pointer(100f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                pointer(200f, 100f, MotionEvent.TOOL_TYPE_FINGER)
                actionIndex = index
                downTime = gesture.downTime(action)
            },
        )

    @Test
    fun `a pen that lifts beside a finger releases its button once`() {
        penAndFinger()

        both(MotionEvent.ACTION_POINTER_UP, index = 0)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `a cancel of a gesture of a pen and a finger releases the button of the pen once`() {
        penAndFinger()

        both(MotionEvent.ACTION_CANCEL)

        assertThat(buttons()).containsExactly(release(left))
    }

    @Test
    fun `a second stylus that lifts releases nothing of the first one`() {
        ShadowRecordingBridge.intResult = MoonBridge.LI_ERR_UNSUPPORTED
        streaming()
        touch(
            streamView,
            motionEventOf(InputDevice.SOURCE_STYLUS, MotionEvent.ACTION_DOWN) {
                pointer(100f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                downTime = gesture.downTime(MotionEvent.ACTION_DOWN)
            },
        )
        forgetSent()

        for (action in listOf(MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP)) {
            touch(
                streamView,
                motionEventOf(InputDevice.SOURCE_STYLUS, action) {
                    pointer(100f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                    pointer(200f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                    actionIndex = 1
                    downTime = gesture.downTime(action)
                },
            )
        }

        assertThat(buttons()).isEmpty()
    }

    @Test
    fun `a finger that lifts beside the pen releases nothing, and the pen still lifts`() {
        penAndFinger()

        both(MotionEvent.ACTION_POINTER_UP, index = 1)
        assertThat(buttons()).isEmpty()
        touch(
            streamView,
            motionEventOf(InputDevice.SOURCE_STYLUS, MotionEvent.ACTION_UP) {
                pointer(100f, 100f, MotionEvent.TOOL_TYPE_STYLUS)
                downTime = gesture.downTime(MotionEvent.ACTION_UP)
            },
        )

        assertThat(buttons()).containsExactly(release(left))
    }
}
