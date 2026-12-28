package io.github.magalz.borealis.stream.game.session

import android.app.Application
import android.view.Surface
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.stream.game.DisplayMode
import io.github.magalz.borealis.stream.game.FrameRateRequest
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.stream.game.RecordingSurfaceHolder
import io.github.magalz.borealis.testing.ANDROID_10
import io.github.magalz.borealis.testing.ANDROID_11
import io.github.magalz.borealis.testing.ANDROID_12
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The two sides of the Android version checks of what the stream asks of the display: the change of
 * the refresh rate alone, the frame rate of the surface and the layout under a notch.
 */
@Config(sdk = [ANDROID_11])
internal class GameDisplayAndroidLevelsTest : GameTestBase() {
    private val holder = RecordingSurfaceHolder()

    @Before
    fun grantTheReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application)
            .grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    private fun aRateOnlyChange() {
        rig.preference("list_resolution", "1920x1080")
        rig.preference("list_fps", "120")
        rig.displayModes(DisplayMode(0, 1920, 1080, 60f), DisplayMode(2, 1920, 1080, 120f))
        rig.create()
    }

    @Test
    fun `a change of the refresh rate alone is asked for through the window on Android 11`() {
        aRateOnlyChange()

        assertThat(rig.game.window.attributes.preferredDisplayModeId).isEqualTo(2)
    }

    @Test
    @Config(sdk = [ANDROID_12])
    fun `a change of the refresh rate alone is left to the surface from Android 12`() {
        aRateOnlyChange()
        rig.game.surfaceCreated(holder)

        assertThat(rig.game.window.attributes.preferredDisplayModeId).isEqualTo(0)
        assertThat(holder.recordingSurface.frameRates)
            .containsExactly(
                FrameRateRequest(
                    120f,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS,
                )
            )
    }

    @Test
    fun `a created surface is asked for the frame rate with no change strategy on Android 11`() {
        rig.create()

        rig.game.surfaceCreated(holder)

        assertThat(holder.recordingSurface.frameRates)
            .containsExactly(
                FrameRateRequest(60f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, null)
            )
    }

    @Test
    @Config(sdk = [ANDROID_10])
    fun `a created surface is asked for no frame rate before Android 11`() {
        rig.create()

        rig.game.surfaceCreated(holder)

        assertThat(holder.recordingSurface.frameRates).isEmpty()
    }

    @Test
    fun `a window under a notch lays out under every cutout from Android 11`() {
        rig.preference("checkbox_stretch_video", true)

        rig.create()

        assertThat(rig.game.window.attributes.layoutInDisplayCutoutMode)
            .isEqualTo(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS)
    }
}
