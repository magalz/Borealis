package io.github.magalz.borealis.stream.game.session

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.testing.ANDROID_10
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/** How the stream activity hides the system bars again while it streams, before Android 11. */
@Config(sdk = [ANDROID_10])
@Suppress("DEPRECATION") // The system bars are hidden with the system UI flags.
internal class GameWindowSessionOldAndroidTest : GameTestBase() {
    private val immersive =
        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

    private val systemBarsShown = View.SYSTEM_UI_FLAG_LAYOUT_STABLE

    private val decorView: View
        get() = rig.game.window.decorView

    @Before
    fun grantTheReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application)
            .grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    private fun idle(millis: Long) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    /**
     * Shows the system bars the way the system does, without telling the listener of the window.
     */
    private fun barsShown(flags: Int) {
        ReflectionHelpers.setField(decorView, "mSystemUiVisibility", flags)
    }

    private fun listener(): View.OnSystemUiVisibilityChangeListener {
        val info = ReflectionHelpers.getField<Any>(decorView, "mListenerInfo")
        return ReflectionHelpers.getField(info, "mOnSystemUiVisibilityChangeListener")
    }

    /** Tells the listener of the window what the system tells it when the bars change. */
    private fun visibilityChanged(flags: Int) = listener().onSystemUiVisibilityChange(flags)

    @Test
    fun `a request to hide the bars again starts the time over`() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        barsShown(systemBarsShown)
        visibilityChanged(systemBarsShown)
        idle(BARS_BACK_DELAY_MS - 500)

        visibilityChanged(systemBarsShown)
        idle(BARS_BACK_DELAY_MS - 1)

        // The first request would have hidden the bars by now; the second one waits its own time.
        assertThat(decorView.systemUiVisibility).isEqualTo(systemBarsShown)
        idle(1)
        assertThat(decorView.systemUiVisibility).isEqualTo(immersive)
    }

    @Test
    fun `in multi-window mode the bars are hidden without the layout flags of the full screen`() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        shadowOf(rig.game).setInMultiWindowMode(true)

        rig.game.onMultiWindowModeChanged(true, Configuration())
        idle(MULTI_WINDOW_DELAY_MS)

        assertThat(decorView.systemUiVisibility).isEqualTo(systemBarsShown)
    }

    @Test
    fun `a window that leaves multi-window mode is full screen again, and the bars are hidden as before`() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        shadowOf(rig.game).setInMultiWindowMode(true)
        rig.game.onMultiWindowModeChanged(true, Configuration())
        idle(MULTI_WINDOW_DELAY_MS)
        assertThat(decorView.systemUiVisibility).isEqualTo(systemBarsShown)

        shadowOf(rig.game).setInMultiWindowMode(false)
        rig.game.onMultiWindowModeChanged(false, Configuration())
        // The bars come back after the two seconds that a report of shown bars waits, not after
        // the 50 milliseconds of the request that leaving the mode makes.
        idle(BARS_BACK_DELAY_MS + FRAME_MARGIN_MS)

        assertThat(decorView.systemUiVisibility).isEqualTo(immersive)
        assertThat(rig.game.window.attributes.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN)
            .isNotEqualTo(0)
    }

    private companion object {
        const val HIDE_DELAY_MS = 1000L
        const val BARS_BACK_DELAY_MS = 2000L
        const val MULTI_WINDOW_DELAY_MS = 50L
        const val FRAME_MARGIN_MS = 500L
    }
}
