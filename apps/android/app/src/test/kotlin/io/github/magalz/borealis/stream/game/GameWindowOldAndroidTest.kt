package io.github.magalz.borealis.stream.game

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.testing.ANDROID_9
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/**
 * The full screen of the stream activity before Android 11, where window flags and system UI flags
 * hide the system bars.
 */
@Config(sdk = [ANDROID_9])
@Suppress("DEPRECATION") // The system bars are hidden with the system UI flags.
internal class GameWindowOldAndroidTest : GameTestBase() {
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
    fun `the activity is full screen`() {
        rig.create()

        val flags = rig.game.window.attributes.flags
        assertThat(flags and WindowManager.LayoutParams.FLAG_FULLSCREEN).isNotEqualTo(0)
    }

    @Test
    fun `the window starts under the system bars and in the layout of the whole screen`() {
        rig.create()

        val flags = decorView.systemUiVisibility
        assertThat(flags and View.SYSTEM_UI_FLAG_LAYOUT_STABLE).isNotEqualTo(0)
        assertThat(flags and View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION).isNotEqualTo(0)
        assertThat(flags and View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN).isNotEqualTo(0)
        assertThat(flags and View.SYSTEM_UI_FLAG_FULLSCREEN).isEqualTo(0)
    }

    @Test
    fun `the activity listens to the visibility of the system bars of its window`() {
        rig.create()

        assertThat(listener()).isNotNull()
    }

    @Test
    fun `the system bars go away a second after the stream connected`() {
        rig.streaming()
        assertThat(decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN).isEqualTo(0)

        idle(HIDE_DELAY_MS)

        assertThat(decorView.systemUiVisibility).isEqualTo(immersive)
    }

    @Test
    fun `system bars that come back during the stream are hidden again after two seconds`() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        barsShown(systemBarsShown)

        visibilityChanged(systemBarsShown)
        idle(BARS_BACK_DELAY_MS - 1)
        assertThat(decorView.systemUiVisibility).isEqualTo(systemBarsShown)
        idle(1)

        assertThat(decorView.systemUiVisibility).isEqualTo(immersive)
    }

    @Test
    fun `a navigation bar that comes back alone is hidden again too`() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        val onlyFullScreen = immersive and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION.inv()
        barsShown(onlyFullScreen)

        visibilityChanged(onlyFullScreen)
        idle(BARS_BACK_DELAY_MS)

        assertThat(decorView.systemUiVisibility).isEqualTo(immersive)
    }

    @Test
    fun `hidden system bars are left alone`() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        barsShown(systemBarsShown)

        visibilityChanged(immersive)
        idle(BARS_BACK_DELAY_MS)

        assertThat(decorView.systemUiVisibility).isEqualTo(systemBarsShown)
    }

    @Test
    fun `before the stream connected the system bars are left alone`() {
        rig.create()
        barsShown(systemBarsShown)

        visibilityChanged(systemBarsShown)
        idle(BARS_BACK_DELAY_MS)

        assertThat(decorView.systemUiVisibility).isEqualTo(systemBarsShown)
    }

    @Test
    fun `a window in multi-window mode is no longer full screen and hides the bars again`() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        barsShown(systemBarsShown)

        rig.game.onMultiWindowModeChanged(true, Configuration())
        assertThat(rig.game.window.attributes.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN)
            .isEqualTo(0)
        idle(MULTI_WINDOW_DELAY_MS)

        assertThat(decorView.systemUiVisibility).isEqualTo(immersive)
    }

    @Test
    fun `a window that leaves multi-window mode is full screen again`() {
        rig.create()
        rig.game.onMultiWindowModeChanged(true, Configuration())

        rig.game.onMultiWindowModeChanged(false, Configuration())

        assertThat(rig.game.window.attributes.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN)
            .isNotEqualTo(0)
    }

    private companion object {
        const val HIDE_DELAY_MS = 1000L
        const val BARS_BACK_DELAY_MS = 2000L
        const val MULTI_WINDOW_DELAY_MS = 50L
    }
}
