package com.limelight

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.annotation.RequiresApi

internal class SystemBars(
    private val activity: Activity,
    private val connected: () -> Boolean,
) {
    // BOREALIS: which of the status and navigation bars the last insets of the window showed
    // (Android 11 and later)
    private var shownSystemBars = 0

    fun startFullScreen() {
        // Full-screen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startFullScreenWithInsets()
        } else {
            startFullScreenWithFlags()
        }
    }

    // The status bar is hidden from the start; the navigation bar waits for the connection.
    @RequiresApi(Build.VERSION_CODES.R)
    private fun startFullScreenWithInsets() {
        // The picture takes the whole window, under where the bars are
        fitWindowToSystemBars(false)

        val decorView = activity.window.decorView
        val controller = checkNotNull(decorView.windowInsetsController)
        controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsets.Type.statusBars())

        decorView.setOnApplyWindowInsetsListener(::onSystemBarsInsets)
    }

    // Kept (BORE-183): Android 11 to 14 fit the window to the system bars only as this says; later
    // versions ignore it.
    @RequiresApi(Build.VERSION_CODES.R)
    @Suppress("DEPRECATION")
    private fun fitWindowToSystemBars(fit: Boolean) {
        activity.window.setDecorFitsSystemWindows(fit)
    }

    // Kept (BORE-183): before Android 11 only these flags hide the bars and tell when they are
    // back.
    @Suppress("DEPRECATION")
    private fun startFullScreenWithFlags() {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        // If we're going to use immersive mode, we want to have
        // the entire screen
        activity.window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        // Listen for UI visibility events
        activity.window.decorView.setOnSystemUiVisibilityChangeListener { visibility ->
            // Don't do anything if we're not connected. The first flag is set for all devices.
            if (
                connected() &&
                    (visibility and View.SYSTEM_UI_FLAG_FULLSCREEN == 0 ||
                        visibility and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION == 0)
            ) {
                hideSystemUi(HIDE_UI_AFTER_UI_CHANGE_MS)
            }
        }
    }

    // Bars that come back during the stream are hidden again. The system also sends insets that
    // change no bar, which must not put off a hide that waits.
    @RequiresApi(Build.VERSION_CODES.R)
    private fun onSystemBarsInsets(view: View, insets: WindowInsets): WindowInsets {
        val shown =
            intArrayOf(WindowInsets.Type.statusBars(), WindowInsets.Type.navigationBars())
                .filter(insets::isVisible)
                .sum()
        if (shown != shownSystemBars) {
            shownSystemBars = shown
            if (shown != 0 && connected() && !activity.isInMultiWindowMode) {
                hideSystemUi(HIDE_UI_AFTER_UI_CHANGE_MS)
            }
        }
        // Nothing is consumed: the stream chrome reads these insets
        return view.onApplyWindowInsets(insets)
    }

    private val hideSystemUi = Runnable {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applySystemBarsWithInsets()
        } else {
            applySystemBarsWithFlags()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun applySystemBarsWithInsets() {
        // In multi-window mode the window is fitted again, or the picture is drawn under the system
        // bars. Android 15 and later ignore this, and draw under them.
        fitWindowToSystemBars(activity.isInMultiWindowMode)

        val controller = checkNotNull(activity.window.decorView.windowInsetsController)
        val bars = WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
        if (activity.isInMultiWindowMode) controller.show(bars) else controller.hide(bars)
    }

    // Kept (BORE-183): before Android 11 only these flags hide the bars.
    @Suppress("DEPRECATION")
    private fun applySystemBarsWithFlags() {
        // In multi-window mode on N+, we need to drop our layout flags or we'll
        // be drawing underneath the system UI.
        if (activity.isInMultiWindowMode) {
            activity.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        } else {
            // Use immersive mode
            activity.window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    fun hideSystemUi(delay: Int) {
        val h = activity.window.decorView.handler
        if (h != null) {
            h.removeCallbacks(hideSystemUi)
            h.postDelayed(hideSystemUi, delay.toLong())
        }
    }

    fun multiWindowModeChanged(isInMultiWindowMode: Boolean) {
        // This function will also be called for PiP so we can cover
        // that case here too.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            setFullScreenFlag(!isInMultiWindowMode)
        }

        // Show or hide the system bars for the new mode
        hideSystemUi(HIDE_UI_AFTER_MULTI_WINDOW_MS)
    }

    // In multi-window, we don't want to use the full-screen layout flag. It will cause us to
    // collide with the system UI.
    // Kept (BORE-183): before Android 11 only this flag does that.
    @Suppress("DEPRECATION")
    private fun setFullScreenFlag(fullScreen: Boolean) {
        if (fullScreen) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    private companion object {
        const val HIDE_UI_AFTER_MULTI_WINDOW_MS = 50
        const val HIDE_UI_AFTER_UI_CHANGE_MS = 2000
    }
}
