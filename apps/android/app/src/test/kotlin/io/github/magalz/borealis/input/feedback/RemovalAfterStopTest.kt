package io.github.magalz.borealis.input.feedback

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.input.ControllerPacket
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog

/**
 * The USB driver service stops after the stream does, so it reports its pads removed to a handler
 * that has stopped and whose thread has quit.
 */
@RunWith(RobolectricTestRunner::class)
class RemovalAfterStopTest : FeedbackTestBase() {
    @Test
    fun `a pad removed after the stream ended posts nothing to the handler's thread`() {
        val rig = rig { multiController = true }
        val usb = RecordingUsbController(1, rig.handler)
        rig.handler.deviceAdded(usb)
        usb.report(ControllerPacket.A_FLAG)
        rig.handler.stop()
        rig.destroy()
        ShadowLog.clear()

        rig.handler.deviceRemoved(usb)

        assertThat(ShadowLog.getLogs().map { it.msg }.filter { "dead thread" in it }).isEmpty()
    }
}
