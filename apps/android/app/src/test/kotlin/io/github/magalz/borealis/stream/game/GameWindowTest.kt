package io.github.magalz.borealis.stream.game

import android.content.res.Configuration
import android.view.View
import com.google.common.truth.Truth.assertThat
import com.limelight.R
import com.limelight.binding.input.virtual_controller.VirtualController
import com.limelight.nvstream.jni.MoonBridge
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/** How the stream activity follows its window: the pointer grab, focus and PiP mode. */
internal class GameWindowTest : GameTestBase() {
    private fun idle(millis: Long) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    @Test
    fun `the pointer is grabbed half a second after the stream connected, whoever held it before`() {
        rig.create()
        // The user had let the pointer go before the chrome took the input: the chrome gives
        // nothing back, and only the timer of the connection grabs.
        ReflectionHelpers.setField(rig.game, "grabbedBeforeCapture", false)
        rig.game.connectionStarted()
        rig.firstFrame()
        // The clock moves a few milliseconds with each frame of the chrome, so the check keeps a
        // margin.
        idle(GRAB_DELAY_MS - MARGIN_MS)
        assertThat(rig.field<Boolean>("grabbedInput")).isFalse()

        idle(2 * MARGIN_MS)

        assertThat(rig.field<Boolean>("grabbedInput")).isTrue()
    }

    @Test
    fun `focus that changes forgets the modifier keys that were held`() {
        rig.create()
        ReflectionHelpers.setField(rig.game, "modifierFlags", MODIFIERS_HELD)

        rig.game.onWindowFocusChanged(false)

        assertThat(rig.field<Int>("modifierFlags")).isEqualTo(0)
    }

    @Test
    fun `in picture in picture the overlays are hidden`() {
        rig.preference("checkbox_show_onscreen_controls", true)
        rig.streaming()
        val configure =
            ReflectionHelpers.getField<View>(
                rig.field<VirtualController>("virtualController"),
                "buttonConfigure",
            )
        val notifications = rig.game.findViewById<View>(R.id.notificationOverlay)
        notifications.visibility = View.VISIBLE

        rig.game.enterPictureInPictureMode()
        rig.game.onConfigurationChanged(Configuration())

        assertThat(rig.field<Boolean>("isHidingOverlays")).isTrue()
        assertThat(configure.visibility).isEqualTo(View.INVISIBLE)
        assertThat(notifications.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun `out of picture in picture the overlays come back as they were asked for`() {
        rig.preference("checkbox_show_onscreen_controls", true)
        rig.streaming()
        val configure =
            ReflectionHelpers.getField<View>(
                rig.field<VirtualController>("virtualController"),
                "buttonConfigure",
            )
        rig.game.connectionStatusUpdate(MoonBridge.CONN_STATUS_POOR)
        rig.game.enterPictureInPictureMode()
        rig.game.onConfigurationChanged(Configuration())
        assertThat(configure.visibility).isEqualTo(View.INVISIBLE)

        // The activity left picture in picture: the platform tells it with a configuration change.
        ReflectionHelpers.setField(shadowOf(rig.game), "isInPictureInPictureMode", false)
        rig.game.onConfigurationChanged(Configuration())

        assertThat(rig.field<Boolean>("isHidingOverlays")).isFalse()
        assertThat(configure.visibility).isEqualTo(View.VISIBLE)
        assertThat(rig.game.findViewById<View>(R.id.notificationOverlay).visibility)
            .isEqualTo(View.VISIBLE)
    }

    private companion object {
        const val MARGIN_MS = 50L
        const val MODIFIERS_HELD = 7
    }
}
