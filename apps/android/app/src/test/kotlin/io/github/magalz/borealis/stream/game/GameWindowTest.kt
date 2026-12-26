package io.github.magalz.borealis.stream.game

import android.content.res.Configuration
import android.view.View
import android.widget.Button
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

    private fun switchPictureInPicture(on: Boolean) {
        if (on) {
            rig.game.enterPictureInPictureMode()
        } else {
            // The platform tells that the activity left it with a configuration change alone.
            ReflectionHelpers.setField(shadowOf(rig.game), "isInPictureInPictureMode", false)
        }
        rig.game.onConfigurationChanged(Configuration())
    }

    @Test
    fun `the pointer is grabbed half a second after the stream connected, whoever held it before`() {
        rig.create()
        // The user had let the pointer go before the chrome took the input: the chrome gives
        // nothing back, and only the timer of the connection grabs.
        rig.put("grabbedBeforeCapture", false)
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
        rig.put("modifierFlags", MODIFIERS_HELD)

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

    @Test
    fun `a poor connection that comes in picture in picture shows its notice only on the return`() {
        rig.streaming()
        val notice = rig.game.findViewById<View>(R.id.notificationOverlay)
        switchPictureInPicture(on = true)

        rig.game.connectionStatusUpdate(MoonBridge.CONN_STATUS_POOR)

        assertThat(notice.visibility).isEqualTo(View.GONE)
        switchPictureInPicture(on = false)
        assertThat(notice.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun `a connection that is okay again in picture in picture has no notice on the return`() {
        rig.streaming()
        val notice = rig.game.findViewById<View>(R.id.notificationOverlay)
        rig.game.connectionStatusUpdate(MoonBridge.CONN_STATUS_POOR)
        switchPictureInPicture(on = true)

        rig.game.connectionStatusUpdate(MoonBridge.CONN_STATUS_OKAY)
        switchPictureInPicture(on = false)

        assertThat(notice.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun `a switch of picture in picture notes it, then changes the controller, then the notice`() {
        rig.preference("checkbox_show_onscreen_controls", true)
        rig.streaming()
        val notice = rig.game.findViewById<View>(R.id.notificationOverlay)
        rig.game.connectionStatusUpdate(MoonBridge.CONN_STATUS_POOR)
        // Whether the overlays are held and what the notice shows, each time the on-screen
        // controller changes the visibility of its button.
        val seen = mutableListOf<Pair<Boolean, Int>>()
        val configure =
            object : Button(rig.game) {
                override fun setVisibility(visibility: Int) {
                    seen += rig.field<Boolean>("isHidingOverlays") to notice.visibility
                    super.setVisibility(visibility)
                }
            }
        ReflectionHelpers.setField(
            rig.field<VirtualController>("virtualController"),
            "buttonConfigure",
            configure,
        )

        switchPictureInPicture(on = true)
        switchPictureInPicture(on = false)

        assertThat(seen).containsExactly(true to View.VISIBLE, false to View.GONE).inOrder()
    }

    private companion object {
        const val MARGIN_MS = 50L
        const val MODIFIERS_HELD = 7
    }
}
