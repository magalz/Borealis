package io.github.magalz.borealis.input.events

import android.view.MotionEvent.AXIS_RZ
import android.view.MotionEvent.AXIS_X
import android.view.MotionEvent.AXIS_Y
import android.view.MotionEvent.AXIS_Z
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The stick deadzones of a pad whose two sticks do not have the same radius. */
@RunWith(RobolectricTestRunner::class)
class StickDeadzoneCharacterizationTest {
    @get:Rule val rig = EventsRig { deadzonePercentage = 15 }

    @Test
    fun `a stick is zeroed by its own deadzone radius, not by that of the other stick`() {
        val uneven =
            rig.addPad(
                7,
                fields =
                    mapOf(
                        "leftStickXAxis" to AXIS_X,
                        "leftStickYAxis" to AXIS_Y,
                        "rightStickXAxis" to AXIS_Z,
                        "rightStickYAxis" to AXIS_RZ,
                        "leftStickDeadzoneRadius" to 0.5f,
                        "rightStickDeadzoneRadius" to 0.1f,
                    ),
            )

        uneven.motion(mapOf(AXIS_X to 0.3f, AXIS_Z to 0.3f))

        assertThat(rig.packets.last()).isEqualTo(Sent(0, 1, 0, rightStickX = 9829))
    }
}
