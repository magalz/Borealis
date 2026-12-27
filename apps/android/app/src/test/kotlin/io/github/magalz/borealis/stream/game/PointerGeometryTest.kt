package io.github.magalz.borealis.stream.game

import android.view.InputDevice
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import com.limelight.PointerGeometry
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.ui.StreamView
import io.github.magalz.borealis.stream.game.motion.motionEventOf
import org.junit.Test

/** What the geometry of the pointer answers that no call of the activity to the host shows. */
internal class PointerGeometryTest : GameTestBase() {
    @Test
    fun `a cancel of the gesture is the touch that cancels all`() {
        val geometry = PointerGeometry(StreamView(rig.application))
        val cancel =
            motionEventOf(InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.ACTION_CANCEL) {
                pointer(0f, 0f)
            }

        val type = geometry.getLiTouchTypeFromEvent(cancel)

        assertThat(type).isEqualTo(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL)
    }
}
