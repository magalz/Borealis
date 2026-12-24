package io.github.magalz.borealis.stream.game

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.testing.ANDROID_11
import io.github.magalz.borealis.testing.ANDROID_15
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/**
 * The full screen of the stream activity on Android 11 and later, where the window insets
 * controller hides the system bars. A test shows a bar the way the system does: with a request to
 * the controller, which reaches the window as new insets. Each test runs at the level of
 * `robolectric.properties` unless it names others.
 */
@Suppress("DEPRECATION") // The tests read that the flags of older Android are not set.
internal class GameWindowInsetsTest : GameTestBase() {
    private val statusBar = WindowInsets.Type.statusBars()

    private val navigationBar = WindowInsets.Type.navigationBars()

    private val decorView: View
        get() = rig.game.window.decorView

    private val controller: WindowInsetsController
        get() = checkNotNull(decorView.windowInsetsController)

    @Before
    fun grantTheReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application)
            .grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    private fun idle(millis: Long = 0) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    private fun shown(bar: Int): Boolean {
        idle()
        return checkNotNull(decorView.rootWindowInsets).isVisible(bar)
    }

    private fun show(bars: Int) {
        controller.show(bars)
        idle()
    }

    private fun insetsArriveAgain() {
        decorView.requestApplyInsets()
        idle()
    }

    /** Whether a change of the bars waits for its time. */
    private fun asked(): Boolean {
        idle()
        return decorView.handler.hasCallbacks(rig.field<Runnable>("hideSystemUi"))
    }

    /** A connected stream whose bars are hidden. */
    private fun fullScreen() {
        rig.streaming()
        idle(HIDE_DELAY_MS)
        assertThat(shown(statusBar)).isFalse()
        assertThat(shown(navigationBar)).isFalse()
    }

    private fun multiWindow(on: Boolean) {
        shadowOf(rig.game).setInMultiWindowMode(on)
        rig.game.onMultiWindowModeChanged(on, Configuration())
    }

    private fun fitsSystemWindows(): Boolean =
        ReflectionHelpers.getField(rig.game.window, "mDecorFitsSystemWindows")

    @Test
    @Config(sdk = [ANDROID_11, ANDROID_15])
    fun `the activity starts with only the status bar asked to hide, through the controller`() {
        rig.create()

        assertThat(shown(statusBar)).isFalse()
        assertThat(shown(navigationBar)).isTrue()
        assertThat(controller.systemBarsBehavior)
            .isEqualTo(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE)
        val flags = rig.game.window.attributes.flags
        assertThat(flags and WindowManager.LayoutParams.FLAG_FULLSCREEN).isEqualTo(0)
        assertThat(decorView.systemUiVisibility).isEqualTo(0)
    }

    // Android 15 ignores the request to fit the window, so the layout is read on Android 11.
    @Test
    @Config(sdk = [ANDROID_11])
    fun `the picture uses the whole window, except in multi-window mode`() {
        rig.streaming()
        assertThat(fitsSystemWindows()).isFalse()

        multiWindow(true)
        idle(MULTI_WINDOW_DELAY_MS)
        assertThat(fitsSystemWindows()).isTrue()

        multiWindow(false)
        idle(MULTI_WINDOW_DELAY_MS)
        assertThat(fitsSystemWindows()).isFalse()
    }

    @Test
    fun `both bars are asked to hide a second after the stream connected`() {
        rig.streaming()
        assertThat(shown(navigationBar)).isTrue()

        idle(HIDE_DELAY_MS)

        assertThat(shown(statusBar)).isFalse()
        assertThat(shown(navigationBar)).isFalse()
        assertThat(decorView.systemUiVisibility).isEqualTo(0)
    }

    @Test
    fun `insets that change no bar do not put off the hide of the connection`() {
        rig.streaming()
        insetsArriveAgain()

        idle(HIDE_DELAY_MS - GRAB_DELAY_MS + MARGIN_MS)

        assertThat(shown(navigationBar)).isFalse()
    }

    @Test
    fun `a status bar that comes back is hidden again after two seconds`() {
        fullScreen()

        show(statusBar)
        idle(BARS_BACK_DELAY_MS - MARGIN_MS)
        assertThat(shown(statusBar)).isTrue()
        idle(2 * MARGIN_MS)

        assertThat(shown(statusBar)).isFalse()
        assertThat(shown(navigationBar)).isFalse()
    }

    @Test
    fun `a navigation bar that comes back alone is hidden again too`() {
        fullScreen()

        show(navigationBar)
        idle(BARS_BACK_DELAY_MS - MARGIN_MS)
        assertThat(shown(navigationBar)).isTrue()
        idle(2 * MARGIN_MS)

        assertThat(shown(navigationBar)).isFalse()
    }

    @Test
    fun `another bar that comes back starts the two seconds over`() {
        fullScreen()
        show(statusBar)
        idle(BARS_BACK_DELAY_MS - HALF_SECOND_MS)

        show(navigationBar)
        idle(BARS_BACK_DELAY_MS - MARGIN_MS)
        // The first request would have hidden the bars by now; the second one waits its own time.
        assertThat(shown(statusBar)).isTrue()
        idle(2 * MARGIN_MS)

        assertThat(shown(statusBar)).isFalse()
        assertThat(shown(navigationBar)).isFalse()
    }

    @Test
    fun `before the stream connected a bar that comes back is left alone`() {
        rig.create()

        show(statusBar)

        assertThat(asked()).isFalse()
    }

    @Test
    fun `insets of hidden bars ask for nothing and reach the content unconsumed`() {
        fullScreen()
        val received = mutableListOf<WindowInsets>()
        rig.game.findViewById<View>(android.R.id.content).setOnApplyWindowInsetsListener { _, insets
            ->
            received += insets
            insets
        }

        insetsArriveAgain()

        assertThat(asked()).isFalse()
        assertThat(received).isNotEmpty()
        assertThat(received.last().isConsumed).isFalse()
    }

    @Test
    fun `multi-window mode shows the bars and leaves them, and leaving it hides them`() {
        fullScreen()

        multiWindow(true)
        idle(MULTI_WINDOW_DELAY_MS - 1)
        assertThat(shown(statusBar)).isFalse()
        idle(MARGIN_MS)
        assertThat(shown(statusBar)).isTrue()
        assertThat(shown(navigationBar)).isTrue()
        insetsArriveAgain()
        assertThat(asked()).isFalse()
        assertThat(decorView.systemUiVisibility).isEqualTo(0)

        multiWindow(false)
        idle(MARGIN_MS + MULTI_WINDOW_DELAY_MS)

        assertThat(shown(statusBar)).isFalse()
        assertThat(shown(navigationBar)).isFalse()
        // Leaving the mode sets none of the flags of older Android either
        val flags = rig.game.window.attributes.flags
        assertThat(flags and WindowManager.LayoutParams.FLAG_FULLSCREEN).isEqualTo(0)
        assertThat(decorView.systemUiVisibility).isEqualTo(0)
    }

    private companion object {
        const val HIDE_DELAY_MS = 1000L
        const val BARS_BACK_DELAY_MS = 2000L
        const val MULTI_WINDOW_DELAY_MS = 50L
        const val HALF_SECOND_MS = 500L
        const val MARGIN_MS = 50L
    }
}
