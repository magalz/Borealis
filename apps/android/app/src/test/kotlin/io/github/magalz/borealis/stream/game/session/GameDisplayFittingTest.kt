package io.github.magalz.borealis.stream.game.session

import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.SurfaceView
import android.view.Window
import com.google.common.truth.Truth.assertThat
import com.limelight.R
import io.github.magalz.borealis.stream.game.DisplayMode
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.stream.game.RecordingSurfaceHolder
import io.github.magalz.borealis.testing.LimeLogCapture
import java.util.logging.Level
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSurfaceView
import org.robolectric.util.ReflectionHelpers

/**
 * What `Game` asks of the display beyond the pick of its mode: the fixed size of the surface, the
 * orientation after a change of configuration and the frame rate that the pacing ends with.
 */
internal class GameDisplayFittingTest : GameTestBase() {
    @get:Rule val limeLog = LimeLogCapture()

    /** A surface holder that remembers the fixed sizes that it was asked for. */
    private class SizedSurfaceHolder : ShadowSurfaceView.FakeSurfaceHolder() {
        val sizes = mutableListOf<Pair<Int, Int>>()

        override fun setFixedSize(width: Int, height: Int) {
            sizes += width to height
        }
    }

    /**
     * Gives the stream view [holder] as soon as the activity has its content: `onCreate` sizes the
     * surface in the same call that makes the view, so there is no later moment before it.
     */
    private fun holdSurfaceWith(holder: SizedSurfaceHolder) {
        rig.application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                    val inner = activity.window.callback
                    activity.window.callback =
                        object : Window.Callback by inner {
                            override fun onContentChanged() {
                                inner.onContentChanged()
                                val view = activity.findViewById<SurfaceView>(R.id.surfaceView)
                                ReflectionHelpers.setField(
                                    shadowOf(view),
                                    "fakeSurfaceHolder",
                                    holder,
                                )
                            }
                        }
                }

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) =
                    Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            }
        )
    }

    @Test
    fun `the stretch setting fixes the surface at the size of the stream`() {
        val holder = SizedSurfaceHolder()
        holdSurfaceWith(holder)
        rig.preference("checkbox_stretch_video", true)
        rig.preference("list_resolution", "1920x1080")

        rig.create()

        assertThat(holder.sizes).containsExactly(1920 to 1080)
    }

    @Test
    fun `a change of configuration asks for the orientation again`() {
        rig.create()
        rig.game.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        rig.game.onConfigurationChanged(Configuration())

        assertThat(rig.game.requestedOrientation)
            .isEqualTo(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE)
    }

    @Test
    fun `a surface gets the picked refresh rate after the cap turned into dropped frames`() {
        rig.preference("list_resolution", "1920x1080")
        rig.preference("list_fps", "90")
        rig.preference("frame_pacing", "cap-fps")
        rig.displayModes(DisplayMode(0, 1920, 1080, 60f), DisplayMode(2, 1920, 1080, 120f))
        rig.create()
        val holder = RecordingSurfaceHolder()

        rig.game.surfaceCreated(holder)

        // With the cap still in place the surface would be asked for the 90 frames of the stream.
        assertThat(holder.recordingSurface.frameRates.map { it.frameRate }).containsExactly(120f)
    }

    private fun cappedLog(fps: Int, hz: Float, expected: String) {
        rig.preference("frame_pacing", "cap-fps")
        rig.preference("list_fps", fps.toString())
        rig.displayModes(DisplayMode(0, 1280, 720, hz))

        rig.create()

        assertThat(limeLog.messages(Level.INFO)).contains(expected)
    }

    @Test
    fun `a cap that turns into dropped frames is written to the log`() {
        cappedLog(90, 60f, "Using drop mode for FPS > Hz")
    }

    @Test
    fun `a refresh rate that is taken as bogus is written to the log`() {
        cappedLog(50, 49f, "Bogus refresh rate: 49")
    }

    @Test
    fun `the frame rate that the cap asks for is written to the log`() {
        cappedLog(60, 60f, "Adjusting FPS target for screen to 59")
    }
}
